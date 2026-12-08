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
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StyledCellProducerBoundaryTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void wholePhysicalDropPrecedesPresentationInBothWriters(final Parser.SyntaxProfile profile) {
        for (final var style : List.of("a", "e", "s", "m")) {
            for (final boolean declining : List.of(false, true)) {
                final var calls = declining ? new AtomicInteger() : null;
                final var document = parse(profile, ":attribute-missing: drop-line\n\n" + cell(style, "first\n{missing}\nlast"), calls);
                final var html = html(document);
                final var markdown = markdown(document);
                final var tag = switch (style) {
                    case "e" -> "em";
                    case "s" -> "strong";
                    case "m" -> "code";
                    default -> null;
                };
                final var marker = switch (style) {
                    case "e" -> "*";
                    case "s" -> "**";
                    case "m" -> "`";
                    default -> "";
                };
                assertFalse(html.contains("missing"), html);
                assertFalse(markdown.contains("missing"), markdown);
                assertTrue(html.contains(tag == null ? "first\nlast" : '<' + tag + ">first\nlast</" + tag + '>'), html);
                assertTrue(markdown.contains(marker + "first<br>last" + marker), markdown);
                if (declining) {
                    assertTrue(calls.get() > 0);
                }
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void monospaceEnclosesMixedNativeChildrenInBothWriters(final Parser.SyntaxProfile profile) {
        for (final boolean declining : List.of(false, true)) {
            final var document = parse(profile, cell("m", "plain *bold* `code` https://example.test[x]"), declining ? new AtomicInteger() : null);
            assertTrue(html(document).contains("<code>plain <strong>bold</strong> <code>code</code> <a href=\"https://example.test\">x</a></code>"));
            assertTrue(markdown(document).contains("`` plain **bold** `code` [x](https://example.test) ``"));
            for (final var source : List.of("*bold*", "_italic_", "https://example.test[x]", "pass:[<b>x</b>]")) {
                final var nativeCell = parse(profile, cell("m", source), declining ? new AtomicInteger() : null);
                final var rendered = markdown(nativeCell);
                assertTrue(rendered.startsWith("| `"), rendered);
                assertTrue(html(nativeCell).contains("<p class=\"tableblock\"><code>"));
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void provenanceIsProducerOwnedAndInvisibleToMapAndModelContracts(final Parser.SyntaxProfile profile) {
        final var calls = new AtomicInteger();
        final var document = parse(profile, cell("e", "plain *bold* `code`"), calls);
        final var table = assertInstanceOf(Table.class, document.body().children().get(0));
        final var paragraph = assertInstanceOf(Paragraph.class, table.elements().get(0).get(0));
        final var options = paragraph.options();
        final var body = ParsingOptions.from(options);
        assertNotNull(body, "The whole BODY must survive the style producer's visible option projection");
        assertEquals(ParsingOptions.CellStyle.EMPHASIS, ParsingOptions.cellStyle(options));
        assertEquals(Map.of("EMPHASIS", ""), options);
        assertEquals(new Paragraph(paragraph.children(), Map.of("EMPHASIS", "")), paragraph);
        final var projected = ParsingOptions.project(Map.of("role", "test", "EMPHASIS", ""), options);
        final var merged = ParsingOptions.merge(Map.of("role", "test"), options);
        for (final var retained : List.of(projected, merged, ParsingOptions.bindLexical(options, ParsingOptions.lexical(options)))) {
            assertSame(body, ParsingOptions.from(retained));
            assertEquals(ParsingOptions.CellStyle.EMPHASIS, ParsingOptions.cellStyle(retained));
        }
        final var generic = new HashMap<>(options);
        assertNull(ParsingOptions.cellStyle(generic));
        assertNull(ParsingOptions.from(generic));
        assertTrue(calls.get() > 0);
        final var sameStyle = parse(profile, cell("e", "_native_"), new AtomicInteger());
        final var nativeCell = assertInstanceOf(Table.class, sameStyle.body().children().get(0)).elements().get(0).get(0);
        final var text = assertInstanceOf(Text.class, nativeCell);
        assertNull(ParsingOptions.cellStyle(text.options()), "Deduplication adds no external style provenance");
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void validExtensionsStillApplyBeforeCellPresentation(final Parser.SyntaxProfile profile) {
        for (final var style : List.of("e", "s", "m")) {
            for (final var stage : InlineStage.values()) {
                for (final var precedence : Precedence.values()) {
                    final var calls = new AtomicInteger();
                    final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile)
                            .registerInlineParser("cell-production", stage, precedence, () -> input -> {
                                calls.incrementAndGet();
                                return input.text().startsWith("custom") ? ParseAttempt.match(6,
                                        accepted -> List.of(new Text(List.of(), "ACCEPTED", Map.of()))) : ParseAttempt.decline();
                            }));
                    final var document = parser.parse(cell(style, "plain custom `code`"), new Parser.ParserContext(null));
                    assertTrue(html(document).contains("ACCEPTED"));
                    assertTrue(markdown(document).contains("ACCEPTED"));
                    assertTrue(calls.get() > 0);
                }
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void dropKeepsNativeRunsWithoutNestedIdenticalMarkdownEmphasis(final Parser.SyntaxProfile profile) {
        for (final boolean declining : List.of(false, true)) {
            final var document = parse(profile, ":attribute-missing: drop-line\n\n" +
                    cell("e", "first _italic_ `code`\n{missing}\nlast"), declining ? new AtomicInteger() : null);
            final var output = markdown(document);
            assertEquals("| *first* *italic* *`code`*<br>*last* |\n| --- |\n", output);
            assertFalse(html(document).contains("missing"));
            final var edgeDocument = parse(profile, ":attribute-missing: drop-line\n\n" +
                    cell("e", "*{missing}\nafter*"), declining ? new AtomicInteger() : null);
            final var edgeOutput = markdown(edgeDocument);
            assertTrue(edgeOutput.contains("*after*"), edgeOutput);
            assertTrue(edgeOutput.contains("<em>**</em>"), edgeOutput);
            assertFalse(edgeOutput.contains("missing"), edgeOutput);
        }
    }

    private static String cell(final String style, final String content) {
        return "[cols=\"1" + style + "\"]\n|===\n|" + content + "\n|===\n";
    }

    private static Document parse(final Parser.SyntaxProfile profile, final String source, final AtomicInteger calls) {
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        if (calls != null) {
            for (final var stage : InlineStage.values()) {
                for (final var precedence : Precedence.values()) {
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
