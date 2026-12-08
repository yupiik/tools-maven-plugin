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
package io.yupiik.asciidoc.parser.dataedge;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static java.util.stream.Collectors.joining;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Independent Ruby Asciidoctor 2.0.26 observations: .yca/outputs/data-table-edge-completion/ruby/.
 * Tests named broad... preserve Java policy, NOT Ruby equivalence or diagnostic parity.
 * Source assertions verify Java's listener contract, not Ruby source-coordinate parity.
 */
class TableDataEdgeTest {
    @Test
    void tsvTrimsTerminalTabsAndDropsTheIncompleteFinalRow() {
        for (final var ending : List.of("\t", "\t   ")) {
            assertEquals(List.of(List.of("a", "b")),
                    values(table("tsv", "a\tb\nlast" + ending)));
        }
        // Approved Ruby 2.0.26 contract in both profiles; diagnostics are not part of this assertion.
        assertEquals(List.of(List.of("a", "b")),
                values(table("tsv", "a\tb\nlast\t\t")));
    }

    @Test
    void quotedEmptyTsvFieldIsACompleteRecordInBothObservedProcessors() {
        assertEquals(List.of(List.of("a", "b"), List.of("last", "")),
                values(table("tsv", "a\tb\nlast\t\"\"")));
    }

    @Test
    void tsvTrimsCellBoundarySpacesButDoesNotTurnQuotedTabsIntoSeparators() {
        assertEquals(List.of(List.of("first", "second")),
                values(table("tsv", "\"first \"\t\"second \"  ")));
        assertEquals(List.of(List.of("first\tsecond", "end")),
                values(table("tsv", "\"first\tsecond\"\tend")));
    }

    @Test
    void tsvTrimsPhysicalLineEndsInsideMultilineQuotedField() {
        // Installed Ruby 2.0.26 capture: finite-table-completion/evidence/quoted-tab-multiline.
        assertEquals(List.of(List.of("first\nsecond", "end")),
                values(table("tsv", "\"first\t\nsecond\"\tend")));
    }

    @Test
    void broadCsvRetainsIncompleteFinalRowWithoutRubyDroppingDiagnostic() {
        final var warnings = new ArrayList<String>();
        final var parser = new Parser(new Parser.Configuration().setWarning(warnings::add));
        final var table = assertInstanceOf(Table.class, parser.parseBody(source("csv", "a,b\nlast"),
                new Parser.ParserContext(null)).children().get(0));
        assertEquals(List.of(List.of("a", "b"), List.of("last")), values(table));
        assertTrue(warnings.isEmpty(), "Java does not promise Ruby's incomplete-row ERROR diagnostic");
    }

    @Test
    void csvShortPhysicalRecordsFillTheSameLogicalRow() {
        assertEquals(List.of(List.of("a", "b"), List.of("last", "end")),
                values(table("csv", "a,b\nlast\nend")));
    }

    @Test
    void broadCsvOverflowRetainsTheFinalCellInsteadOfDroppingIt() {
        assertEquals(List.of(List.of("a", "b"), List.of("c", "d"), List.of("e")),
                values(table("csv", "a,b,c\nd,e")));
    }

    @Test
    void broadCsvUnclosedQuoteRecoveryRetainsTheUnfinishedField() {
        assertEquals(List.of(List.of("a", "b"), List.of("last,end")),
                values(table("csv", "a,b\n\"last,end")));
        assertEquals(List.of(List.of("last,end")), values(table("csv", "\"last,end")));
        assertEquals(List.of(List.of("a", "b"), List.of("first\nsecond,end")),
                values(table("csv", "a,b\n\"first\nsecond,end")));
    }

    @Test
    void broadCsvAcceptsTextAfterClosingQuoteRatherThanDiscardingFollowingRecords() {
        // Ruby retains no rows and emits an incomplete-row ERROR for this exact input.
        assertEquals(List.of(List.of("xtail", "y"), List.of("a", "b")),
                values(table("csv", "\"x\"tail,y\na,b")));
    }

    @Test
    void quoteInUnquotedFieldIsLiteralAndLeadingSpaceBeforeQuoteIsAccepted() {
        assertEquals(List.of(List.of("x\"y", "z"), List.of("a", "b")),
                values(table("csv", "x\"y,z\na,b")));
        assertEquals(List.of(List.of("x,y", "z")), values(table("csv", "  \"x,y\",z")));
    }

    @Test
    void broadCsvDecodesDoubledQuotesWithoutRubyQuoteRunSqueezing() {
        // Six quotes encode two literal quotes here; Ruby 2.0.26 returns only one.
        assertEquals(List.of(List.of("\"\"", "z")), values(table("csv", "\"\"\"\"\"\",z")));
    }

    @Test
    void includesInsideCsvTableKeepPhysicalOriginsAcrossRepeatedIncludesAndReturnToRoot() {
        final var file = Path.of("virtual", "records.adoc");
        final var calls = new ArrayList<String>();
        final RelativeContentResolver resolver = (parent, ref, charset) -> {
            calls.add(ref);
            return Optional.of(new RelativeContentResolver.Resolved(file,
                    List.of("// removed", "\"same", "same\",end", "last,")));
        };
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var input = source("csv", "root,begin\ninclude::records.adoc[]\ninclude::records.adoc[]\nroot,after");
        final var table = assertInstanceOf(Table.class, new Parser().parseBody(input, new Parser.ParserContext(resolver,
                (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span))).children().get(0));
        assertEquals(List.of("records.adoc", "records.adoc"), calls);
        assertEquals(List.of(List.of("root", "begin"), List.of("same\nsame", "end"), List.of("last", ""),
                List.of("same\nsame", "end"), List.of("last", ""), List.of("root", "after")), values(table));
        for (final int row : List.of(1, 3)) {
            assertEvents(events, table.elements().get(row).get(0), new SourceSpan(file, 2, 3, "same\nsame"));
            assertEvents(events, table.elements().get(row).get(1), new SourceSpan(file, 3, 3, "end"));
            assertEvents(events, table.elements().get(row + 1).get(1), new SourceSpan(file, 4, 4, ""));
        }
        assertEvents(events, table.elements().get(0).get(0), new SourceSpan(null, 3, 3, "root"));
        assertEvents(events, table.elements().get(5).get(1), new SourceSpan(null, 6, 6, "after"));
    }

    @Test
    void includesInsideTsvTableDropIncompleteTerminalRowAndKeepRetainedPhysicalLines() {
        final var file = Path.of("virtual", "records.tsv");
        final RelativeContentResolver resolver = (parent, ref, charset) -> Optional.of(
                new RelativeContentResolver.Resolved(file, List.of("// removed", "a\tb", "last\t")));
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var table = assertInstanceOf(Table.class, new Parser().parseBody(source("tsv", "include::records.tsv[]"),
                new Parser.ParserContext(resolver, (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span)))
                .children().get(0));
        assertEquals(List.of(List.of("a", "b")), values(table));
        assertEvents(events, table.elements().get(0).get(0), new SourceSpan(file, 2, 2, "a"));
        assertEvents(events, table.elements().get(0).get(1), new SourceSpan(file, 2, 2, "b"));
        assertEquals(List.of(new SourceSpan(file, 3, 3, "last")), events.entrySet().stream()
                .filter(entry -> entry.getKey() instanceof Text text && "last".equals(text.value()))
                .flatMap(entry -> entry.getValue().stream()).toList());
    }

    @Test
    void includesInsideCsvTableKeepBothRichRootNotificationsPhysical() {
        final var file = Path.of("virtual", "rich.csv");
        final RelativeContentResolver resolver = (parent, ref, charset) -> Optional.of(
                new RelativeContentResolver.Resolved(file, List.of("// removed", "\"*first*", "second\",end")));
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var input = source("csv", "root,begin\ninclude::rich.csv[]\nroot,after");
        final var table = assertInstanceOf(Table.class, new Parser().parseBody(input,
                new Parser.ParserContext(resolver, (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span)))
                .children().get(0));
        final var rich = assertInstanceOf(Paragraph.class, table.elements().get(1).get(0));
        assertEquals(new Text(List.of(Text.Style.BOLD), "first", Map.of()), rich.children().get(0));
        final var expected = new SourceSpan(file, 2, 3, "*first*\nsecond");
        // Existing rich-root double notification is retained; neither callback may use synthetic cell lines.
        assertEquals(List.of(expected, expected), events.get(rich));
        assertEvents(events, table.elements().get(1).get(1), new SourceSpan(file, 3, 3, "end"));
        assertEvents(events, table.elements().get(2).get(1), new SourceSpan(null, 5, 5, "after"));
        assertEquals(table, new Parser().parseBody(input, new Parser.ParserContext(resolver)).children().get(0),
                "source listeners must not change the retained model");
    }

    @Test
    void includesInsideDsvTableKeepContinuationAndSkippedCommentOrigins() {
        final var file = Path.of("virtual", "records.dsv");
        final RelativeContentResolver resolver = (parent, ref, charset) -> Optional.of(
                new RelativeContentResolver.Resolved(file, List.of("// removed", "x\\:", "y:z")));
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var table = assertInstanceOf(Table.class, new Parser().parseBody(source("dsv", "include::records.dsv[]"),
                new Parser.ParserContext(resolver, (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span)))
                .children().get(0));
        assertEquals(List.of(List.of("x:\ny", "z")), values(table));
        // The colon takes this value through the slow paragraph path, whose existing root policy reports twice.
        final var expected = new SourceSpan(file, 2, 3, "x:\ny");
        assertEquals(List.of(expected, expected), events.get(table.elements().get(0).get(0)));
        assertEvents(events, table.elements().get(0).get(1), new SourceSpan(file, 3, 3, "z"));
    }

    private void assertEvents(final IdentityHashMap<Element, List<SourceSpan>> events, final Element element,
                              final SourceSpan expected) {
        assertEquals(List.of(expected), events.get(element), "retained plain data cell must publish exactly once");
    }

    private Table table(final String format, final String body) {
        return assertInstanceOf(Table.class, new Parser().parseBody(source(format, body), new Parser.ParserContext(null)).children().get(0));
    }

    private String source(final String format, final String body) {
        return "[format=" + format + ",cols=\"1,1\"]\n|===\n" + body + "\n|===";
    }

    private List<List<String>> values(final Table table) {
        return table.elements().stream().map(row -> row.stream().map(this::text).toList()).toList();
    }

    private String text(final Element element) {
        if (element instanceof Text text) {
            return text.value();
        }
        return assertInstanceOf(Paragraph.class, element).children().stream().map(this::text).collect(joining());
    }
}
