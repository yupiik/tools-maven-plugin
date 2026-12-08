/*
 * Copyright (c) 2020 - present - Yupiik SAS - https://www.yupiik.com
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package io.yupiik.asciidoc.parser.registration.markdowntransparency;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DecliningMarkdownTransparencyTest {
    private static final Parser.ParserContext NO_SOURCE = new Parser.ParserContext(null);

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void entireNativeCodeUrlKeepsOrdinaryMarkdown(final Parser.SyntaxProfile profile) {
        assertDeclining(profile, "* a landing page on `http://localhost:8080` after starting",
                "- a landing page on `http://localhost:8080` after starting\n");
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void bareBodyUrlStopsAtPhysicalLf(final Parser.SyntaxProfile profile) {
        assertDeclining(profile, "Try http://localhost:8080/hello.\nThen, refresh.",
                "Try <http://localhost:8080/hello>.\nThen, refresh.\n");
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void bareUrlsWithSurroundingCodeTextStayLiteral(final Parser.SyntaxProfile profile) {
        assertDeclining(profile, "Value `https://example.org more` end.",
                "Value `https://example.org more` end.\n");
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void defaultCodeKeepsRawCharactersAndAuthoredEntities(final Parser.SyntaxProfile profile) {
        assertDeclining(profile, "Value `< &lt; &amp; >` end.", "Value `< &lt; &amp; >` end.\n");
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void explicitStagesAndCrossQuoteEdgesKeepTheirExistingBytes(final Parser.SyntaxProfile profile) {
        for (final var source : List.of(
                "[subs=specialchars,quotes]\nValue `< &lt; &amp; >` end.",
                "[subs=macros]\nhttps://example.org[label]",
                "[subs=normal]\nValue `https://example.org more` end.",
                "Value *link:https://example.org[label* more] {counter:n}\n\nnext {counter:n}")) {
            final var expected = markdown(new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source, NO_SOURCE));
            assertDeclining(profile, source, expected);
        }
    }
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void disabledFamiliesAreNotForcedByTheMarkdownWriter(final Parser.SyntaxProfile profile) {
        final var calls = new AtomicInteger();
        final var config = new Parser.Configuration().setSyntaxProfile(profile);
        register(config, calls, List.of(InlineStage.values()), List.of(Precedence.values()));
        final var document = new Parser(config).parse("[subs=specialchars]\n< &lt; *bold* https://example.org", NO_SOURCE);
        final int before = calls.get();
        final var expected = markdown(new Parser(new Parser.Configuration().setSyntaxProfile(profile))
                .parse("[subs=specialchars]\n< &lt; *bold* https://example.org", NO_SOURCE));
        assertEquals(expected, markdown(document));
        assertEquals(before, calls.get(), "Disabled QUOTES and MACROS must not execute while rendering");
    }


    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void beforeMayOverrideNativeWhileAfterRemainsFallback(final Parser.SyntaxProfile profile) {
        for (final var stage : InlineStage.values()) {
            for (final var precedence : Precedence.values()) {
                final var nativeSource = stage == InlineStage.QUOTES ? "*native*" : "https://example.org";
                final var calls = new AtomicInteger();
                final var config = new Parser.Configuration().setSyntaxProfile(profile)
                        .registerInlineParser("override", stage, precedence, () -> input -> {
                            calls.incrementAndGet();
                            final var match = input.text().startsWith(nativeSource) ? nativeSource : "fallback";
                            return input.text().startsWith(match) ? ParseAttempt.match(match.length(),
                                    accepted -> List.of(new Text(List.of(), "OVERRIDE", Map.of()))) : ParseAttempt.decline();
                        });
                final var document = new Parser(config).parse(nativeSource, NO_SOURCE);
                assertEquals(precedence == Precedence.BEFORE_BUILTINS ? "OVERRIDE\n" :
                        stage == InlineStage.QUOTES ? "**native**\n" : "<https://example.org>\n", markdown(document));
                assertEquals("OVERRIDE\n", markdown(new Parser(config).parse("fallback", NO_SOURCE)));
                assertTrue(calls.get() > 0, "The fallback must be offered when no builtin matches");
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void plainTableCellsKeepLegacyContentAndCellNotificationsOnTheRetainedIdentity(final Parser.SyntaxProfile profile) {
        final var file = Path.of("markdown-transparency.adoc");
        final var source = "[cols=\"1,1\",options=\"header\"]\n|===\n|Syntax |Description\n|`{{name}}` |Outputs the name.\n|===\n";
        for (final boolean declining : List.of(false, true)) {
            final var callbacks = new ArrayList<Element>();
            final var spans = new ArrayList<SourceSpan>();
            final var config = new Parser.Configuration().setSyntaxProfile(profile);
            if (declining) {
                register(config, new AtomicInteger(), List.of(InlineStage.values()), List.of(Precedence.values()));
            }
            final var document = new Parser(config).parse(file, source.lines().toList(), new Parser.ParserContext(null, (element, span) -> {
                callbacks.add(element);
                spans.add(span);
            }));
            final var table = (Table) document.body().children().get(0);
            final var cells = List.of(table.elements().get(0).get(0), table.elements().get(0).get(1),
                    table.elements().get(1).get(0), table.elements().get(1).get(1));
            final var expectedSpans = List.of(new SourceSpan(file, 3, 3, "Syntax"), new SourceSpan(file, 3, 3, "Description"),
                    new SourceSpan(file, 4, 4, "`{{name}}`"), new SourceSpan(file, 4, 4, "Outputs the name."));
            int cursor = 0;
            for (int i = 0; i < cells.size(); i++) {
                final int notifications = declining || i == 2 ? 2 : 1;
                for (int j = 0; j < notifications; j++) {
                    assertSame(cells.get(i), callbacks.get(cursor));
                    assertEquals(expectedSpans.get(i), spans.get(cursor++));
                }
            }
            assertSame(table, callbacks.get(cursor));
            assertEquals(new SourceSpan(file, 2, 5, "|===\n|Syntax |Description\n|`{{name}}` |Outputs the name.\n|==="), spans.get(cursor));
            assertEquals(cursor + 1, callbacks.size());
            final int count = callbacks.size();
            assertEquals("| Syntax | Description |\n| --- | --- |\n| `{{name}}` | Outputs the name. |\n", markdown(document));
            html(document);
            assertEquals(count, callbacks.size(), "Rendering must not manufacture source notifications");
        }
    }

    private void assertDeclining(final Parser.SyntaxProfile profile, final String source, final String expected) {
        final var ordinary = new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source, NO_SOURCE);
        assertEquals(expected, markdown(ordinary), "ordinary output is the unchanged control");
        for (final var stages : List.of(List.of(InlineStage.QUOTES), List.of(InlineStage.MACROS), List.of(InlineStage.values()))) {
            for (final var orders : List.of(List.of(Precedence.BEFORE_BUILTINS), List.of(Precedence.AFTER_BUILTINS), List.of(Precedence.values()))) {
                final var calls = new AtomicInteger();
                final var config = new Parser.Configuration().setSyntaxProfile(profile);
                register(config, calls, stages, orders);
                final var parser = new Parser(config);
                for (int i = 0; i < 2; i++) {
                    final var document = parser.parse(source, NO_SOURCE);
                    final int parsedCalls = calls.get();
                    final var renderer = new GithubFlavoredMarkdownRenderer();
                    renderer.visit(document);
                    assertEquals(expected, renderer.result(), source + " " + stages + " " + orders);
                    renderer.visit(document);
                    assertEquals(expected, renderer.result(), "Repeated rendering is stable");
                    if (!source.startsWith("[subs=")) {
                        assertTrue(calls.get() > parsedCalls, "Retained execution must still call registered hooks");
                    }
                    assertEquals(html(ordinary), html(document));
                }
                if (!source.startsWith("[subs=")) {
                    assertFalse(calls.get() == 0);
                }
            }
        }
    }

    private void register(final Parser.Configuration config, final AtomicInteger calls,
                          final List<InlineStage> stages, final List<Precedence> orders) {
        for (final var stage : stages) {
            for (final var order : orders) {
                config.registerInlineParser(stage.name() + order.name(), stage, order, () -> input -> {
                    calls.incrementAndGet();
                    return ParseAttempt.decline();
                });
            }
        }
    }

    private String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "nofooter", "true")));
        renderer.visit(document);
        return renderer.result();
    }
}
