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
package io.yupiik.asciidoc.parser.descriptioncompat;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.Reader;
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

/** Exact ASCII input agrees in both references; U+3000 is Ruby policy, a real Python conflict. */
class DescriptionRawListingTest {
    @Test
    void asciiIndentedFenceIsRawCodeInLegacyReaderAndSourceStream() {
        assertDirect("  ----");
    }

    @Test
    void rubyWideSpaceFenceIsRawCodeWithoutClaimingPythonParity() {
        assertDirect("----\u3000");
    }

    @Test
    void trailingAsciiWhitespaceClosesAtThePhysicalColumnZeroFence() {
        final var source = source("  ----").replace("b\n----\n", "b\n---- \t\n");
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var body = new Parser().parseBody(source, context(events));
        assertEquals(expected("  ----"), body.children());
        assertCodeOrigin(body.children(), events, null, 3, 7, "----\na\n  ----\nb\n---- \t");
    }

    @Test
    void includedDescriptionRetainsItsPhysicalFileAndListingColumns() {
        final var file = Path.of("virtual", "description.adoc");
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        // One included description keeps the same physical cell and listing coordinates.
        final var physical = "term:: desc\n+\n----\na\n  ----\nb\n----";
        final RelativeContentResolver resolver = (parent, ref, charset) -> Optional.of(
                new RelativeContentResolver.Resolved(file, physical.lines().toList()));
        final var body = new Parser().parseBody("include::description.adoc[]", new Parser.ParserContext(resolver,
                (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span)));
        assertEquals(List.of(expected("  ----").get(0)), body.children());
        assertCodeOrigin(body.children(), events, file, 3, 7, "----\na\n  ----\nb\n----");
    }

    @Test
    void includedDescriptionDoesNotAbsorbFollowingParagraphAndSection() {
        final var file = Path.of("virtual", "description.adoc");
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final RelativeContentResolver resolver = (parent, ref, charset) -> Optional.of(
                new RelativeContentResolver.Resolved(file, source("  ----").lines().toList()));
        final var body = new Parser().parseBody("include::description.adoc[]", new Parser.ParserContext(resolver,
                (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span)));
        // The established neutral include envelope does not make its sibling blocks list-item children.
        final var envelope = assertInstanceOf(Paragraph.class, body.children().get(0));
        assertEquals(List.of(new Paragraph(expected("  ----"), Map.of())), body.children());
        assertCodeOrigin(envelope.children(), events, file, 3, 7, "----\na\n  ----\nb\n----");
        assertEquals(List.of(new SourceSpan(file, 9, 9, "after")), events.get(envelope.children().get(1)));
        assertEquals(List.of(new SourceSpan(file, 11, 13, "== S\n\nbody")), events.get(envelope.children().get(2)));
    }

    @Test
    void descriptionInAsciiDocCellRetainsTablePhysicalMapping() {
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var body = new Parser().parseBody("[cols=1a]\n|===\n|\n" + source("  ----") + "\n|===", context(events));
        // AsciiDoc cells intentionally keep Paragraph envelopes for sibling paragraphs.
        final var cell = new Paragraph(List.of(expected("  ----").get(0),
                new Paragraph(List.of(text("after")), Map.of()),
                new Section(2, text("S"), List.of(text("body")), Map.of())), Map.of());
        assertEquals(List.of(new Table(List.of(List.of(cell)), Map.of("cols", "1a"),
                List.of(new Table.ColumnSpec(1, null, null, 1, "a")))), body.children());
        final var actualTable = assertInstanceOf(Table.class, body.children().get(0));
        final var actualCell = assertInstanceOf(Paragraph.class, actualTable.elements().get(0).get(0));
        assertCodeOrigin(actualCell.children(), events, null, 6, 10, "----\na\n  ----\nb\n----");
    }

    private void assertDirect(final String inner) {
        final var physical = source(inner);
        final var legacyEvents = new IdentityHashMap<Element, List<SourceSpan>>();
        final var legacy = new Parser().parseBody(new Reader(physical.lines().toList(), null,
                (element, span) -> legacyEvents.computeIfAbsent(element, key -> new ArrayList<>()).add(span)), null);
        assertEquals(expected(inner), legacy.children());
        assertCodeOrigin(legacy.children(), legacyEvents, null, 3, 7, "----\na\n" + inner + "\nb\n----");
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var streamed = new Parser().parseBody(physical, context(events));
        assertEquals(expected(inner), streamed.children());
        assertCodeOrigin(streamed.children(), events, null, 3, 7, "----\na\n" + inner + "\nb\n----");
        assertEquals(List.of(new SourceSpan(null, 9, 9, "after")), events.get(streamed.children().get(1)));
        assertEquals(List.of(new SourceSpan(null, 11, 13, "== S\n\nbody")), events.get(streamed.children().get(2)));
    }

    private void assertCodeOrigin(final List<Element> children, final IdentityHashMap<Element, List<SourceSpan>> events,
                                  final Path file, final int start, final int end, final String raw) {
        final var list = assertInstanceOf(DescriptionList.class, children.get(0));
        final var item = assertInstanceOf(Paragraph.class, list.children().get(text("term")));
        final var code = assertInstanceOf(Code.class, item.children().get(1));
        assertEquals(List.of(new SourceSpan(file, start, end, raw)), events.get(code));
    }

    private Parser.ParserContext context(final IdentityHashMap<Element, List<SourceSpan>> events) {
        return new Parser.ParserContext(null,
                (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span));
    }

    private String source(final String inner) {
        return "term:: desc\n+\n----\na\n" + inner + "\nb\n----\n\nafter\n\n== S\n\nbody";
    }

    private List<Element> expected(final String inner) {
        return List.of(new DescriptionList(Map.of(text("term"), new Paragraph(List.of(
                        new Paragraph(List.of(text("desc")), Map.of()),
                        new Code("a\n" + inner + "\nb\n", Map.of(), false, List.of())), Map.of())), Map.of()),
                text("after"), new Section(2, text("S"), List.of(text("body")), Map.of()));
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }
}
