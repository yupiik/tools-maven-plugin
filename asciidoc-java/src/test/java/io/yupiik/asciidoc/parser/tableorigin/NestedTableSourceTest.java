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
package io.yupiik.asciidoc.parser.tableorigin;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.OpenBlock;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NestedTableSourceTest {
    // These exact inputs were converted independently with Ruby Asciidoctor 2.0.26 before expectations.
    // Source coordinates below test the Java listener contract, not Ruby source-coordinate parity.
    private static final String NESTED = "[cols=\"1a\"]\n|===\n|!===\n!A !B\n!C !D\n!===\n|===";
    private static final String CSV = "[format=csv,cols=\"1,1\"]\n|===\n\"*first*\nsecond\",end\n\"_third_\nfourth\",last\n|===";
    private static final String BLOCKS = "[cols=\"1a\"]\n|===\n|\nintro\n\n--\n* first\n* second\n--\n\n!===\n!A !B\n!C !D\n!===\n|===";

    @Test
    void nestedTableUsesBangSeparatorOnlyInAsciiDocCellScope() {
        final var parser = new Parser();
        final var outer = assertInstanceOf(Table.class, parser.parseBody(NESTED, new Parser.ParserContext(null)).children().get(0));
        final var inner = assertInstanceOf(Table.class, outer.elements().get(0).get(0));
        assertEquals(List.of(List.of(text("A"), text("B")), List.of(text("C"), text("D"))), inner.elements());
        assertEquals(1, outer.elements().size());
        assertFalse(parser.parseBody("!===\n!A !B\n!C !D\n!===", new Parser.ParserContext(null)).children().stream().anyMatch(Table.class::isInstance),
                "this is scoped dispatch, not a top-level bang-table extension (Ruby's top-level recovery differs)");
        final var ordinary = assertInstanceOf(Table.class, parser.parseBody(NESTED.replace("1a", "1"), new Parser.ParserContext(null)).children().get(0));
        assertFalse(ordinary.elements().get(0).get(0) instanceof Table);
    }

    @Test
    void richMultilineCsvPublishesPhysicalSourceBeforeEveryCallbackAndKeepsDocumentedDoubleReport() {
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var body = new Parser().parseBody(CSV, context(events));
        final var table = assertInstanceOf(Table.class, body.children().get(0));
        assertEquals(2, table.elements().size());
        assertEquals(2, table.elements().get(0).size());
        final var first = assertInstanceOf(Paragraph.class, table.elements().get(0).get(0));
        assertEquals(new Text(List.of(Text.Style.BOLD), "first", Map.of()), first.children().get(0));
        assertPhysicalEvents(events, first, 2, new SourceSpan(null, 3, 4, "*first*\nsecond"));
        final var third = assertInstanceOf(Paragraph.class, table.elements().get(1).get(0));
        assertEquals(new Text(List.of(Text.Style.ITALIC), "third", Map.of()), third.children().get(0));
        assertPhysicalEvents(events, third, 2, new SourceSpan(null, 5, 6, "_third_\nfourth"));
        assertPhysicalEvents(events, table.elements().get(0).get(1), 1, new SourceSpan(null, 4, 4, "end"));
        assertPhysicalEvents(events, table.elements().get(1).get(1), 1, new SourceSpan(null, 6, 6, "last"));
    }

    @Test
    void asciiDocCellMapsNestedBlocksListItemsAndNestedTableBeforePublication() {
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var table = assertInstanceOf(Table.class, new Parser().parseBody(BLOCKS, context(events)).children().get(0));
        final var cell = assertInstanceOf(Paragraph.class, table.elements().get(0).get(0));
        assertEquals(3, cell.children().size());
        assertPhysicalEvents(events, cell.children().get(0), 1, new SourceSpan(null, 4, 4, "intro"));
        final var open = assertInstanceOf(OpenBlock.class, cell.children().get(1));
        assertPhysicalEvents(events, open, 1, new SourceSpan(null, 6, 9, "--\n* first\n* second\n--"));
        final var list = assertInstanceOf(UnOrderedList.class, open.children().get(0));
        assertPhysicalEvents(events, list, 1, new SourceSpan(null, 7, 8, "* first\n* second"));
        assertPhysicalEvents(events, list.children().get(0), 1, new SourceSpan(null, 7, 7, "first"));
        assertPhysicalEvents(events, list.children().get(1), 1, new SourceSpan(null, 8, 8, "second"));
        final var nested = assertInstanceOf(Table.class, cell.children().get(2));
        assertEquals(List.of(List.of(text("A"), text("B")), List.of(text("C"), text("D"))), nested.elements());
        assertPhysicalEvents(events, nested, 1, new SourceSpan(null, 11, 14, "!===\n!A !B\n!C !D\n!==="));
        assertPhysicalEvents(events, nested.elements().get(0).get(0), 1, new SourceSpan(null, 12, 12, "A"));
        assertPhysicalEvents(events, nested.elements().get(1).get(1), 1, new SourceSpan(null, 13, 13, "D"));
        assertPhysicalEvents(events, cell, 1, new SourceSpan(null, 3, 14, "intro\n\n--\n* first\n* second\n--\n\n!===\n!A !B\n!C !D\n!==="));
    }

    @Test
    void nestedRootRetainsDoubleNotificationButNeitherEventHasSyntheticCoordinates() {
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var outer = assertInstanceOf(Table.class, new Parser().parseBody(NESTED, context(events)).children().get(0));
        final var inner = assertInstanceOf(Table.class, outer.elements().get(0).get(0));
        assertPhysicalEvents(events, inner, 2, new SourceSpan(null, 3, 6, "!===\n!A !B\n!C !D\n!==="));
        assertPhysicalEvents(events, inner.elements().get(1).get(0), 1, new SourceSpan(null, 5, 5, "C"));
    }

    @Test
    void richMultilinePsvUsesTheSamePhysicalFirstCallbackPolicy() {
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var source = "[cols=\"1,1\"]\n|===\n|*first*\nsecond |end\n|_third_\nfourth |last\n|===";
        final var table = assertInstanceOf(Table.class, new Parser().parseBody(source, context(events)).children().get(0));
        assertEquals(2, table.elements().size());
        assertEquals(2, table.elements().get(1).size());
        assertPhysicalEvents(events, table.elements().get(0).get(0), 2, new SourceSpan(null, 3, 4, "*first*\nsecond"));
        assertPhysicalEvents(events, table.elements().get(1).get(0), 2, new SourceSpan(null, 5, 6, "_third_\nfourth"));
    }

    @Test
    void emptyCellsDoNotProjectTheSyntheticTerminalLinePastThePhysicalTable() {
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var table = assertInstanceOf(Table.class, new Parser().parseBody("[cols=\"1,1\"]\n|===\n| |\n|===", context(events)).children().get(0));
        assertEquals(List.of(List.of(new Paragraph(List.of(), Map.of()), new Paragraph(List.of(), Map.of()))), table.elements());
        for (final var cell : table.elements().get(0)) {
            assertPhysicalEvents(events, cell, 1, new SourceSpan(null, 3, 3, ""));
        }
    }

    @Test
    void nestedProjectionKeepsScopedDispatchAndPhysicalCallbacks() {
        final var parser = new Parser();
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var outer = assertInstanceOf(Table.class, parser.parseBody(NESTED, context(events)).children().get(0));
        final var inner = assertInstanceOf(Table.class, outer.elements().get(0).get(0));
        assertPhysicalEvents(events, inner, 2, new SourceSpan(null, 3, 6, "!===\n!A !B\n!C !D\n!==="));
        assertPhysicalEvents(events, inner.elements().get(1).get(1), 1, new SourceSpan(null, 5, 5, "D"));
    }

    @Test
    void commentsAndConditionalGapsAreMappedWithoutMatchingRepeatedText() {
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var source = ":on:\n[cols=\"1a\"]\n|===\n|\nsame\n\n// removed\nifdef::on[]\n--\nsame\n--\nendif::[]\n|===";
        final var outer = assertInstanceOf(Table.class, new Parser().parseBody(source, context(events)).children().get(0));
        final var cell = assertInstanceOf(Paragraph.class, outer.elements().get(0).get(0));
        assertPhysicalEvents(events, cell.children().get(0), 1, new SourceSpan(null, 5, 5, "same"));
        final var open = assertInstanceOf(OpenBlock.class, cell.children().get(1));
        assertPhysicalEvents(events, open.children().get(0), 1, new SourceSpan(null, 10, 10, "same"));
    }

    @Test
    void includedTableKeepsFileAndPhysicalOffsetsForRichAndNestedContent() {
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var file = Path.of("virtual", "table.adoc");
        final RelativeContentResolver resolver = (parent, ref, charset) -> Optional.of(
                new RelativeContentResolver.Resolved(file, List.of(":cell: a", "", NESTED.replace("1a", "1{cell}").split("\n")[0],
                        "|===", "|!===", "!A !B", "!C !D", "!===", "|===")));
        final var body = new Parser().parseBody("include::table.adoc[]", new Parser.ParserContext(resolver,
                (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span)));
        final var outer = assertInstanceOf(Table.class, body.children().get(0));
        final var inner = assertInstanceOf(Table.class, outer.elements().get(0).get(0));
        assertPhysicalEvents(events, inner, 2, new SourceSpan(file, 5, 8, "!===\n!A !B\n!C !D\n!==="));
        assertPhysicalEvents(events, inner.elements().get(0).get(1), 1, new SourceSpan(file, 6, 6, "B"));
    }

    private Parser.ParserContext context(final IdentityHashMap<Element, List<SourceSpan>> events) {
        return new Parser.ParserContext(null, (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span));
    }

    private void assertPhysicalEvents(final IdentityHashMap<Element, List<SourceSpan>> events, final Element element,
                                      final int count, final SourceSpan expected) {
        assertTrue(events.containsKey(element), () -> "No source for " + element + ": " + events);
        assertEquals(count, events.get(element).size(), () -> "Unexpected notification policy for " + element);
        for (final var event : events.get(element)) {
            assertEquals(expected, event, "physical map must be installed before the first callback, not just the last");
        }
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }
}
