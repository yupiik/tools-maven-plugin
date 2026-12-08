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
package io.yupiik.asciidoc.parser.blockreview;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.OrderedList;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Quote;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.engine.BlockEngine;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.internal.IncludeConfiguration;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.preprocessor.ConditionalParser;
import io.yupiik.asciidoc.parser.preprocessor.IncludeParser;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockOwnershipAndProgressTest {
    @Test
    void includedSectionsAndDelimitedBlocksRetainTheirOwnParagraphs() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var body = "Text one.\n\n* item\n\n----\ncode\n----\n\nText two.";
            final var parser = parser(profile);
            final var source = "include::part.adoc[]";
            for (final var opening : List.of("== Chapter", "=== Chapter", "====", "****", "____", "--")) {
                final var part = opening + "\n\n" + body + (opening.startsWith("== ") || opening.startsWith("=== ") ? "" : "\n\n" + opening);
                final var input = "=== Chapter".equals(opening) ? "== Parent\n\n" + source : source;
                final var context = new Parser.ParserContext((ref, charset) -> Optional.of(part.lines().toList()));
                final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
                renderer.visit(parser.parse(input, context));
                final var html = renderer.result();
                final int first = html.indexOf("<p>Text one.</p>");
                final int list = html.indexOf("<ul", first);
                final int code = html.indexOf("<pre", list);
                final int second = html.indexOf("<p>Text two.</p>", code);
                assertTrue(first >= 0 && list > first && code > list && second > code, profile + " " + opening + "\n" + html);
            }
        }
    }

    @Test
    void paragraphOnlyIncludeUnderAnEnclosingSectionKeepsItsCompatibilityEnvelope() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var context = new Parser.ParserContext((ref, charset) -> Optional.of(List.of("Text one.", "", "Text two.")));
            final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
            renderer.visit(parser(profile).parse("== Parent\n\ninclude::part.adoc[]", context));
            final var html = renderer.result();
            assertTrue(html.contains("<p>Text one. Text two.</p>"), html);
        }
    }

    @Test
    void includedListsDoNotOwnTheirFragmentsSiblingBlocks() {
        final var file = Path.of("parts", "list.adoc");
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final boolean full : List.of(false, true)) {
                for (final var marker : List.of("*", ".")) {
                    final var physical = marker + " item\n+\n----\ncode\n----\n\nsibling\n\n== Heading\n\nbody";
                    final var calls = new ArrayList<String>();
                    final var spans = new IdentityHashMap<Element, SourceSpan>();
                    final RelativeContentResolver resolver = (parent, ref, charset) -> {
                        calls.add(ref);
                        return Optional.of(new RelativeContentResolver.Resolved(file, physical.lines().toList()));
                    };
                    final var context = new Parser.ParserContext(resolver, spans::put);
                    final var parser = parser(profile);
                    final var elements = assertTimeoutPreemptively(Duration.ofSeconds(2), () ->
                            (full ? parser.parse("include::list.adoc[]", context).body() :
                                    parser.parseBody("include::list.adoc[]", context)).children());
                    final var fragment = assertInstanceOf(Paragraph.class, elements.get(0));
                    assertEquals(3, fragment.children().size());
                    final var list = fragment.children().get(0);
                    final var items = marker.equals("*") ? assertInstanceOf(UnOrderedList.class, list).children() :
                            assertInstanceOf(OrderedList.class, list).children();
                    assertEquals(1, items.size());
                    final var item = assertInstanceOf(Paragraph.class, items.get(0));
                    assertEquals(2, item.children().size());
                    assertEquals(new Code("code\n", Map.of(), false, List.of()), item.children().get(1));
                    assertEquals(text("sibling"), fragment.children().get(1));
                    assertInstanceOf(Section.class, fragment.children().get(2));
                    assertEquals(new SourceSpan(file, 7, 7, "sibling"), spans.get(fragment.children().get(1)));
                    assertEquals(new SourceSpan(file, 9, 11, "== Heading\n\nbody"), spans.get(fragment.children().get(2)));
                    assertEquals(List.of("list.adoc"), calls);
                }
            }
        }
    }

    @Test
    void sectionAfterAnIncludedListAppearsInTheTableOfContents() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var document = parser(profile).parse("= Document\n:toc:\n\ninclude::part.adoc[]",
                    new Parser.ParserContext((ref, charset) -> Optional.of(List.of("* item", "", "Paragraph", "", "=== Heading"))));
            final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
            renderer.visit(document);
            final var html = renderer.result();
            assertTrue(html.contains("<a href=\"#_heading\">Heading</a>"), html);
        }
    }

    @Test
    void fragmentEnteredByAnEnclosingItemStillOwnsItsMultipleBlocks() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final boolean full : List.of(false, true)) {
                final var context = new Parser.ParserContext((ref, charset) -> Optional.of(List.of("first", "", "second")));
                final var parser = parser(profile);
                final var source = "* item\n+\ninclude::part.adoc[]\n* next";
                final var elements = (full ? parser.parse(source, context).body() : parser.parseBody(source, context)).children();
                final var list = assertInstanceOf(UnOrderedList.class, elements.get(0));
                assertEquals(2, list.children().size());
                final var item = assertInstanceOf(Paragraph.class, list.children().get(0));
                assertEquals(new Paragraph(List.of(new Paragraph(List.of(text("first")), Map.of()),
                        new Paragraph(List.of(text("second")), Map.of())), Map.of()), item.children().get(1));
                assertEquals(text("next"), list.children().get(1));
            }
        }
    }

    @Test
    void whitespaceOnlyMarkerBodiesRemainTextInsteadOfStallingDuringListReprobe() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final boolean full : List.of(false, true)) {
                for (final var marker : List.of("*", "-", ".", "1.", "a.", "i)", "\u2022")) {
                    for (final var padding : List.of(" ", "  ", " \t", " \u3000")) {
                        final var elements = assertTimeoutPreemptively(Duration.ofSeconds(2), () ->
                                parse(profile, full, marker + padding + "\n\nafter"));
                        assertEquals(2, elements.size(), marker + padding);
                        assertInstanceOf(Text.class, elements.get(0));
                        assertEquals(marker, assertInstanceOf(Text.class, elements.get(0)).value().stripTrailing());
                        assertEquals(text("after"), elements.get(1));
                    }
                }
            }
        }
    }

    @Test
    void attachedDelimitedQuotesParseHeadingsInTheirOwnBlockScope() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final boolean full : List.of(false, true)) {
                for (final var marker : List.of("*", ".")) {
                    for (final var heading : List.of("== Heading", "## Heading")) {
                        final var elements = assertTimeoutPreemptively(Duration.ofSeconds(2), () ->
                                parse(profile, full, marker + " item\n+\n____\n" + heading + "\n\nbody\n____\n" + marker + " next"));
                        final var items = marker.equals("*") ? assertInstanceOf(UnOrderedList.class, elements.get(0)).children() :
                                assertInstanceOf(OrderedList.class, elements.get(0)).children();
                        assertEquals(2, items.size());
                        final var item = assertInstanceOf(Paragraph.class, items.get(0));
                        final var quote = assertInstanceOf(Quote.class, item.children().get(1));
                        final var section = assertInstanceOf(Section.class, quote.children().get(0));
                        assertEquals(2, section.level());
                        assertEquals(text("Heading"), section.title());
                        assertEquals(List.of(text("body")), section.children());
                    }
                }
            }
        }
    }

    @Test
    void nativeIndentedQuoteLikeParagraphsAreLiteralWithMetadataAndInsideCompoundBlocks() {
        for (final boolean full : List.of(false, true)) {
            for (final var indent : List.of(" ", "\t", "   ")) {
                final var literal = new Listing("> *raw*\n> {missing}", Map.of("title", "Title", "role", "sample"));
                assertEquals(List.of(literal), parse(Parser.SyntaxProfile.ASCIIDOCTOR, full,
                        ".Title\n[role=sample]\n" + indent + "> *raw*\n" + indent + "> {missing}"));
                final var quote = assertInstanceOf(Quote.class, parse(Parser.SyntaxProfile.ASCIIDOCTOR, full,
                        "____\n" + indent + "> *raw*\n____").get(0));
                assertEquals(List.of(new Listing("> *raw*", Map.of())), quote.children());
                final var list = assertInstanceOf(UnOrderedList.class, parse(Parser.SyntaxProfile.ASCIIDOCTOR, full,
                        "* item\n+\n" + indent + "> *raw*\n\nafter").get(0));
                final var item = assertInstanceOf(Paragraph.class, list.children().get(0));
                assertEquals(new Listing("> *raw*", Map.of()), item.children().get(1));
            }
        }
    }

    @Test
    void noProgressFailsAtTheIncludedPhysicalLineWithoutRequiringASourceListener() {
        final var scanner = new TextScanner();
        final var sibling = new ParserSibling(Map.of(), scanner);
        final var options = new OptionsParser(scanner);
        final var engine = new BlockEngine(scanner, sibling, options);
        final var conditionals = new ConditionalParser(scanner, sibling, Map.of(), warning -> {});
        final var includes = new IncludeParser(scanner, sibling, options, new IncludeConfiguration(Map.of()), conditionals,
                Map.of(), warning -> {}, true, engine);
        final RelativeContentResolver resolver = (parent, ref, charset) -> Optional.of(
                new RelativeContentResolver.Resolved(Path.of("parts", "stalled.adoc"), List.of("", "== Heading")));
        final var reader = includes.sourceReader(new Reader(List.of("include::stalled.adoc[]"), Path.of("root.adoc"), null),
                resolver, new IncludeState(0, true), Map.of(), source -> Map.of());
        // Deliberately inconsistent block/reader scopes exercise the fail-fast contract, not a builtin recovery.
        final var context = ParsingContext.blocks(Path.of("root.adoc"), reader, line -> true, resolver,
                new IncludeState(0, false), new HashMap<>(), true, false, false, false, true, true, false,
                engine, engine.sourceProjector());
        final var error = assertTimeoutPreemptively(Duration.ofSeconds(2), () ->
                assertThrows(IllegalStateException.class, () -> engine.blocks(context)));
        assertTrue(error.getMessage().contains("no progress"), error.getMessage());
        assertTrue(error.getMessage().contains("parts/stalled.adoc:2"), error.getMessage());
        assertTrue(error.getMessage().contains("== Heading"), error.getMessage());
    }

    private Parser parser(final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile));
    }

    private List<Element> parse(final Parser.SyntaxProfile profile, final boolean full, final String source) {
        final var parser = parser(profile);
        final var context = new Parser.ParserContext(null);
        return (full ? parser.parse(source, context).body() : parser.parseBody(source, context)).children();
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }
}
