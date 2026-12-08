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
package io.yupiik.asciidoc.parser.descriptionboundary;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.block.BlockClassifier;
import io.yupiik.asciidoc.parser.block.ListParser;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.engine.SourceStream;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.preprocessor.ConditionalParser;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class IncludedDescriptionBoundaryTest {
    private static final Path FILE = Path.of("virtual", "description.adoc");
    private static final String PHYSICAL = "term:: desc\n+\n----\na\n  ----\nb\n----\n\nafter\n\n== S\n\nbody";

    @Test
    void exactRuby2026ReproKeepsAllSiblingTreesAndPhysicalOrigins() {
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final RelativeContentResolver resolver = (parent, ref, charset) -> Optional.of(
                new RelativeContentResolver.Resolved(FILE, PHYSICAL.lines().toList()));
        final var actual = new Parser().parseBody("include::description.adoc[]", new Parser.ParserContext(resolver,
                (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span))).children();
        final List<Element> expected = List.of(new DescriptionList(Map.of(text("term"), new Paragraph(List.of(
                        paragraph("desc"), new Code("a\n  ----\nb\n", Map.of(), false, List.of())), Map.of())), Map.of()),
                text("after"), new Section(2, text("S"), List.of(text("body")), Map.of()));
        // The include adapter's neutral envelope is public behavior, not list-item ownership.
        assertEquals(List.of(new Paragraph(expected, Map.of())), actual);
        final var envelope = assertInstanceOf(Paragraph.class, actual.get(0));
        final var list = assertInstanceOf(DescriptionList.class, envelope.children().get(0));
        final var item = assertInstanceOf(Paragraph.class, list.children().get(text("term")));
        assertEquals(List.of(new SourceSpan(FILE, 3, 7, "----\na\n  ----\nb\n----")), events.get(item.children().get(1)));
        assertEquals(List.of(new SourceSpan(FILE, 9, 9, "after")), events.get(envelope.children().get(1)));
        assertEquals(List.of(new SourceSpan(FILE, 11, 13, "== S\n\nbody")), events.get(envelope.children().get(2)));
    }

    @Test
    void completedIncludedItemStopsCollectionAtBlankWithoutLosingOffsetsOrListOptions() {
        final var reader = included(PHYSICAL);
        final var captured = new ArrayList<ListParser.Content>();
        final var options = Map.of("id", "terms", "role", "compact");
        final var list = parser().description(reader, context(captured), ":: ", options);
        assertEquals(new DescriptionList(Map.of(text("term"), paragraph("captured")), options), list);
        assertEquals(List.of(new ListParser.Content(List.of("desc", "", "----", "a", "  ----", "b", "----"),
                List.of(0, 1, 2, 3, 4, 5, 6))), captured);
        assertEquals(7, reader.getLineOffset());
        assertEquals("", reader.nextLine());
        assertEquals("after", reader.nextLine());
        assertEquals("", reader.nextLine());
        assertEquals("== S", reader.nextLine());
    }

    @Test
    void includedPlainDescriptionAlsoStopsBeforeExternalParagraph() {
        final var reader = included("term:: desc\nwrapped\n\nafter\n\n== S\n\nbody");
        final var captured = new ArrayList<ListParser.Content>();
        parser().description(reader, context(captured), ":: ", Map.of());
        assertEquals(List.of(new ListParser.Content(List.of("desc", "wrapped"), List.of(0, 1))), captured);
        assertEquals(2, reader.getLineOffset());
        assertEquals("", reader.nextLine());
        assertEquals("after", reader.nextLine());
    }

    @Test
    void emptyDescriptionAndExplicitContinuationStillAcceptFirstBlockAcrossBlank() {
        for (final var source : List.of("term::\n\n[source,java]\n----\nx\n----\n\nafter",
                "term:: desc\n+\n\n[source,java]\n----\nx\n----\n\nafter")) {
            final var reader = included(source);
            final var captured = new ArrayList<ListParser.Content>();
            parser().description(reader, context(captured), ":: ", Map.of());
            final boolean empty = source.startsWith("term::\n");
            assertEquals(List.of(new ListParser.Content(empty ?
                    List.of("", "", "[source,java]", "----", "x", "----") :
                    List.of("desc", "", "", "[source,java]", "----", "x", "----"), empty ?
                    List.of(0, 1, 2, 3, 4, 5) : List.of(0, 1, 2, 3, 4, 5, 6))), captured);
            assertEquals("", reader.nextLine());
            assertEquals("after", reader.nextLine());
        }
    }

    @Test
    void distinctTermsAcrossBlankRemainOneOrderedPublicMapWithOriginalOptions() {
        final var captured = new ArrayList<ListParser.Content>();
        final var reader = included("first:: one\n\nsecond:: two\n\nafter");
        final var options = Map.of("role", "terms");
        final var list = parser().description(reader, context(captured), ":: ", options);
        assertEquals(options, list.options());
        assertEquals(List.of(text("first"), text("second")), List.copyOf(list.children().keySet()));
        assertEquals(Map.of(text("first"), paragraph("captured"), text("second"), paragraph("captured")), list.children());
        assertEquals(List.of(new ListParser.Content(List.of("one"), List.of(0)),
                new ListParser.Content(List.of("two"), List.of(2))), captured);
        assertEquals("", reader.nextLine());
        assertEquals("after", reader.nextLine());
    }

    @Test
    void unorderedItemDoesNotOwnSiblingParagraphsInItsOwnIncludedFragment() {
        final var reader = included("* item\n\nfragment paragraph\n\nlast");
        assertEquals("* item", reader.nextLine());
        final var buffer = new ListParser.ItemContent("item", 0);
        parser().readContinuation(reader, line -> line.startsWith("* "), buffer, true);
        assertEquals(new ListParser.Content(List.of("item"), List.of(0)), buffer.content());
        assertEquals("", reader.nextLine());
        assertEquals("fragment paragraph", reader.nextLine());
    }

    private Reader included(final String physical) {
        final var scanner = new TextScanner();
        final var sibling = new ParserSibling(Map.of(), scanner);
        final var conditional = new ConditionalParser(scanner, sibling, Map.of(), warning -> {});
        final var includes =
                new io.yupiik.asciidoc.parser.preprocessor.IncludeParser(
                        scanner,
                        sibling,
                        new OptionsParser(scanner),
                        new io.yupiik.asciidoc.parser.internal.IncludeConfiguration(Map.of()),
                        conditional,
                Map.of(), warning -> {},
                        true,
                        null);
        return includes.sourceReader(new Reader(List.of("include::description.adoc[]"), FILE, null),
                (name, charset) -> java.util.Optional.of(physical.lines().toList()),
                new IncludeState(0, true),
                Map.of(),
                reader -> Map.of());
    }

    private ListParser parser() {
        final var scanner = new TextScanner();
        final var sibling = new ParserSibling(Map.of(), scanner);
        return new ListParser(scanner, sibling, new OptionsParser(scanner), new BlockClassifier(scanner, sibling));
    }

    private ListParser.Context context(final List<ListParser.Content> captured) {
        return new ListParser.Context(content -> {
            captured.add(content);
            return List.of(text("captured"));
        }, lines -> List.of(), term -> List.of(text(term)), element -> element, true);
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private Paragraph paragraph(final String value) {
        return new Paragraph(List.of(text(value)), Map.of());
    }
}
