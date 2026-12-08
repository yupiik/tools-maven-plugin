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
package io.yupiik.asciidoc.parser.registration.styledcelltransparency;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Strict desired behavior: known baseline failures must remain red until actually repaired. */
class StyledCellTransparencyTest {
    private static final String EXACT = "[cols=\"1,1e,1m\"]\n|===\n|plain |.title |{counter:n}\n|===\n";

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void originalThreeColumnHtmlReproducer(final Parser.SyntaxProfile profile) {
        final var calls = new AtomicInteger();
        final var ordinary = parse(profile, EXACT, null);
        final var registered = parse(profile, EXACT, calls);
        final var expected = html(ordinary);
        final var actual = html(registered);
        assertTrue(calls.get() > 0, "Declining recognizers must really run");
        assertTrue(expected.contains("<em>.title</em>"), expected);
        assertAll(() -> assertTrue(actual.contains("<em>.title</em>"), actual),
                () -> assertEquals(expected, actual));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void originalThreeColumnMarkdownReproducer(final Parser.SyntaxProfile profile) {
        final var calls = new AtomicInteger();
        final var ordinary = parse(profile, EXACT, null);
        final var registered = parse(profile, EXACT, calls);
        final var expected = markdown(ordinary);
        final var actual = markdown(registered);
        assertTrue(calls.get() > 0, "Declining recognizers must really run");
        assertTrue(expected.contains("*.title*"), expected);
        assertAll(() -> assertTrue(actual.contains("*.title*"), actual),
                () -> assertEquals(expected, actual));
    }

    @ParameterizedTest(name = "{0}: style={1}, content={2}")
    @MethodSource("matrix")
    void allDecliningRegistrationsAreTransparent(final Parser.SyntaxProfile profile, final String style, final String content) {
        final var calls = new AtomicInteger();
        final var source = (content.contains("{missing}") ? ":attribute-missing: drop-line\n\n" : "") + cell(style, content);
        final var ordinary = parse(profile, source, null);
        final var registered = parse(profile, source, calls);
        final var expectedHtml = html(ordinary);
        final var actualHtml = html(registered);
        final var expectedMarkdown = markdown(ordinary);
        final var actualMarkdown = markdown(registered);
        assertTrue(calls.get() > 0, "No registry bypass is allowed");
        assertAll(() -> assertEquals(expectedHtml, actualHtml, "HTML"),
                () -> assertEquals(expectedMarkdown, actualMarkdown, "Markdown"));
    }

    private static Stream<Object[]> matrix() {
        final var cases = new ArrayList<Object[]>();
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final var style : List.of("a", "e", "s", "m")) {
                for (final var content : List.of("plain", ".title", "*bold*", "_italic_", "*_both_*", "`code`",
                        "https://example.test[x]", "plain *bold* `code` https://example.test[x]", "first\nsecond",
                        "{counter:n}", "*before\n{missing}\nafter*", "pass:[<b>x</b>]")) {
                    cases.add(new Object[]{profile, style, content});
                }
            }
        }
        return cases.stream();
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void publicTextModelOptionsAndGenericMapCopyContractsStayUnchanged(final Parser.SyntaxProfile profile) {
        for (final boolean declining : List.of(false, true)) {
            final var calls = declining ? new AtomicInteger() : null;
            final var document = parse(profile, EXACT, calls);
            final var table = assertInstanceOf(Table.class, document.body().children().get(0));
            final var text = assertInstanceOf(Text.class, table.elements().get(0).get(1));
            assertEquals(new Text(List.of(Text.Style.EMPHASIS), ".title", Map.of()), text);
            assertEquals(Map.of(), text.options());
            assertEquals(Map.of().hashCode(), text.options().hashCode());
            assertTrue(text.options().entrySet().isEmpty());
            final var program = NormalSubstitutionProgram.from(text.options());
            if (declining) {
                assertTrue(calls.get() > 0);
                assertNotNull(program);
                assertSame(program, ParsingOptions.from(text.options()));
                assertSame(program, ParsingOptions.from(NormalSubstitutionProgram.project(text.options(), text.options())));
            }
            final var generic = new HashMap<>(text.options());
            assertEquals(generic, text.options());
            assertNull(NormalSubstitutionProgram.from(generic), "Generic Map copies intentionally drop private provenance");
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void nativeSameStyleMustNotBeDoubleWrapped(final Parser.SyntaxProfile profile) {
        for (final boolean declining : List.of(false, true)) {
            final var calls = declining ? new AtomicInteger() : null;
            final var strong = parse(profile, cell("s", "*bold*"), calls);
            final var emphasis = parse(profile, cell("e", "_italic_"), calls);
            final var htmlStrong = html(strong);
            final var htmlEmphasis = html(emphasis);
            assertTrue(htmlStrong.contains("<strong>bold</strong>"), htmlStrong);
            assertFalse(htmlStrong.contains("<strong><strong>"), htmlStrong);
            assertTrue(htmlEmphasis.contains("<em>italic</em>"), htmlEmphasis);
            assertFalse(htmlEmphasis.contains("<em><em>"), htmlEmphasis);
            assertTrue(markdown(strong).contains("**bold**"));
            assertTrue(markdown(emphasis).contains("*italic*"));
            if (declining) {
                assertTrue(calls.get() > 0);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void counterAndDropExecutionStillRetainExternallyAppliedStyle(final Parser.SyntaxProfile profile) {
        for (final boolean declining : List.of(false, true)) {
            final var calls = declining ? new AtomicInteger() : null;
            final var counter = parse(profile, cell("e", "{counter:n} {counter:n}"), calls);
            final var output = html(counter);
            assertAll(() -> assertTrue(output.contains("<em>1 2</em>"), output),
                    () -> assertTrue(markdown(counter).contains("*1* *2*"), markdown(counter)));
            final var drop = parse(profile, ":attribute-missing: drop-line\n\n" + cell("e", "first\n{missing}\nlast"), calls);
            final var dropHtml = html(drop);
            assertAll(() -> assertTrue(dropHtml.contains("<em>first\nlast</em>"), dropHtml),
                    () -> assertFalse(dropHtml.contains("missing"), dropHtml));
            if (declining) {
                assertTrue(calls.get() > 0);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void validBeforeAndAfterExtensionsRemainReachableInsideCells(final Parser.SyntaxProfile profile) {
        for (final var stage : InlineStage.values()) {
            for (final var precedence : Precedence.values()) {
                final var nativeSource = stage == InlineStage.QUOTES ? "*native*" : "https://example.org";
                final var calls = new AtomicInteger();
                final var configuration = new Parser.Configuration().setSyntaxProfile(profile)
                        .registerInlineParser("override", stage, precedence, () -> input -> {
                            calls.incrementAndGet();
                            final var match = input.text().startsWith(nativeSource) ? nativeSource : "fallback";
                            return input.text().startsWith(match) ? ParseAttempt.match(match.length(),
                                    accepted -> List.of(new Text(List.of(), "OVERRIDE", Map.of()))) : ParseAttempt.decline();
                        });
                final var parser = new Parser(configuration);
                final var nativeOutput = markdown(parser.parse(cell("a", nativeSource), new Parser.ParserContext(null)));
                assertTrue(nativeOutput.contains(precedence == Precedence.BEFORE_BUILTINS ? "OVERRIDE" :
                        stage == InlineStage.QUOTES ? "**native**" : "<https://example.org>"), nativeOutput);
                final var fallback = markdown(parser.parse(cell("a", "fallback"), new Parser.ParserContext(null)));
                assertTrue(fallback.contains("OVERRIDE"), fallback);
                assertTrue(calls.get() > 0, "Valid extension must not be skipped");
            }
        }
    }

    private static String cell(final String style, final String content) {
        return "[cols=\"1" + style + "\"]\n|===\n|" + content + "\n|===\n";
    }

    private static Document parse(final Parser.SyntaxProfile profile, final String source, final AtomicInteger calls) {
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        if (calls != null) {
            for (final var precedence : Precedence.values()) {
                configuration.registerBlockParser("block-" + precedence, precedence, () -> input -> {
                    calls.incrementAndGet();
                    return ParseAttempt.decline();
                });
                for (final var stage : InlineStage.values()) {
                    configuration.registerInlineParser(stage.name() + precedence.name(), stage, precedence, () -> input -> {
                        calls.incrementAndGet();
                        return ParseAttempt.decline();
                    });
                }
            }
        }
        return new Parser(configuration).parse(source, new Parser.ParserContext(null));
    }

    private static String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "nofooter", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private static String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }
}
