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
package io.yupiik.asciidoc.parser.tablecompat;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.table.TableParser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static java.util.stream.Collectors.joining;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Data and cell HTML observations independently captured with Asciidoctor 2.0.26.
 * Java HTML expectations explicitly retain its &quot; serialization, unlike Ruby's literal quote.
 * The legacy span extension is a Java preservation assertion, not a Ruby parity assertion.
 * Only COMMON_CSV and STANDARD_SPANS also have executed AsciiDoc.py 10.2.1 evidence,
 * in conformance/python (table-csv-quoted-separator and table-header-span-alignment).
 * Additional Ruby-only captures/provenance: .yca/outputs/table-data-completion/.
 */
class TableDataCompletionTest {
    private static final Pattern HTML_CELL = Pattern.compile("<t[dh] class=\"tableblock [^\"]*\"[^>]*>.*?</t[dh]>", Pattern.DOTALL);
    private static final String COMMON_CSV = """
            [format="csv",cols="1,1",options="header"]
            |===
            A,B
            "x,y",z
            last,
            |===
            """;
    private static final String STANDARD_SPANS = """
            [cols="1,1",options="header"]
            |===
            |A |B
            2+|wide
            .2+|tall |one
            |two
            |===
            """;
    private static final String CSV_RECORDS = """
            [format=csv,cols="1,1"]
            |===
            "x,y","say ""hi""\"
            "first
            second",end
            last,
            |===
            """;
    private static final String TSV_RECORDS = "[format=tsv,cols=\"1,1\"]\n|===\n\"x\ty\"\tz\na\tb\n|===";
    private static final String DSV_RECORDS = "[format=dsv,cols=\"1,1\"]\n|===\nx\\:y:z\nlast:\n|===";
    private static final String HEADER_LINK = """
            [cols="1,1"]
            |===
            h|[[cfg]]link:#cfg[Configuration property] |Value
            |===
            """;

    @Test
    void commonCsvQuotedSeparatorAndTerminalEmptyCell() {
        final var table = table(COMMON_CSV);
        assertEquals(List.of(List.of("A", "B"), List.of("x,y", "z"), List.of("last", "")), values(table));
        assertEquals(List.of(header("A"), header("B"), body("x,y"), body("z"), body("last"), body("")), cellsHtml(table));
    }

    @Test
    void standardColspanAndRowspanRetainGridGeometry() {
        final var table = table(STANDARD_SPANS);
        assertEquals(List.of(List.of("A", "B"), List.of("wide"), List.of("tall", "one"), List.of("two")), values(table));
        assertEquals("2", options(table.elements().get(1).get(0)).get("colspan"));
        assertEquals("2", options(table.elements().get(2).get(0)).get("rowspan"));
        assertEquals(List.of(header("A"), header("B"),
                body("wide").replace("valign-top\"", "valign-top\" colspan=\"2\""),
                body("tall").replace("valign-top\"", "valign-top\" rowspan=\"2\""), body("one"), body("two")), cellsHtml(table));
    }

    @Test
    void csvUnquotesEscapedQuotesAndKeepsMultilineFieldInOneCell() {
        // Check the decoded grammar independently, then the actual facade and renderer with the same input.
        final var table = rawData(CSV_RECORDS, Map.of("format", "csv", "cols", "1,1"), null);
        assertEquals(List.of(List.of("x,y", "say \"hi\""), List.of("first\nsecond", "end"), List.of("last", "")), values(table));
        assertEquals(List.of(body("x,y"), body("say &quot;hi&quot;"), body("first\nsecond"), body("end"), body("last"), body("")), cellsHtml(table));
        final var throughFacade = table(CSV_RECORDS);
        assertEquals(values(table), values(throughFacade));
        assertEquals(cellsHtml(table), cellsHtml(throughFacade));
    }

    @Test
    void tsvUsesCsvQuotingRatherThanSplittingTabsInsideQuotes() {
        assertEquals(List.of(List.of("x\ty", "z"), List.of("a", "b")), values(table(TSV_RECORDS)));
        assertEquals(List.of(body("x\ty"), body("z"), body("a"), body("b")), cellsHtml(table(TSV_RECORDS)));
    }

    @Test
    void dsvUsesEscapingNotCsvQuoting() {
        assertEquals(List.of(List.of("x:y", "z"), List.of("last", "")), values(table(DSV_RECORDS)));
        assertEquals(List.of(body("x:y"), body("z"), body("last"), body("")), cellsHtml(table(DSV_RECORDS)));
        final var quoted = "[format=dsv,cols=\"1,1,1\"]\n|===\n\"x:y\":z\n|===";
        assertEquals(List.of(List.of("\"x", "y\"", "z")), values(table(quoted)));
    }

    @Test
    void dsvEscapedTerminalSeparatorContinuesThePhysicalRecord() {
        final var source = "[format=dsv,cols=\"1,1\"]\n|===\nx\\:\ny:z\n|===";
        assertEquals(List.of(List.of("x:\ny", "z")), values(rawData(source, Map.of("format", "dsv", "cols", "1,1"), null)));
    }

    @Test
    void customCsvSeparatorStillHonorsQuotedFieldsAndEscapedQuotes() {
        final var source = "[format=csv,separator=\";\",cols=\"1,1\"]\n|===\n\"x;y\";\"say \"\"hi\"\"\"\nlast;\n|===";
        assertEquals(List.of(List.of("x;y", "say \"hi\""), List.of("last", "")), values(table(source)));
        assertEquals(List.of(body("x;y"), body("say &quot;hi&quot;"), body("last"), body("")), cellsHtml(table(source)));
    }

    @Test
    void escapedTabSeparatorOptionUsesCsvGrammar() {
        final var source = "[format=csv,separator=\"\\t\",cols=\"1,1\"]\n|===\n\"x\ty\"\tz\n|===";
        assertEquals(List.of(List.of("x\ty", "z")), values(table(source)));
    }

    @Test
    void customPsvSeparatorPreservesPipeTextAndCellSpecifiers() {
        final var source = "[separator=\"!\",cols=\"1,1\"]\n|===\n!x|y !z\\!w\n2+!wide\n|===";
        final var table = table(source);
        assertEquals(List.of(List.of("x|y", "z!w"), List.of("wide")), values(table));
        assertEquals("2", options(table.elements().get(1).get(0)).get("colspan"));
    }

    @Test
    void defaultPsvEscapedPipeAndStandardSpanRemainAvailable() {
        final var table = table("[cols=\"1,1\"]\n|===\n|x\\|y |z\n2+|wide\n|===");
        assertEquals(List.of(List.of("x|y", "z"), List.of("wide")), values(table));
        assertEquals("2", options(table.elements().get(1).get(0)).get("colspan"));
    }

    @Test
    void spanSpellingsAfterLeadingPipeArePlainCellsNotSpans() {
        for (final var spelling : List.of("2+", ".2+")) {
            final var source = "[cols=\"1,1\"]\n|===\n|" + spelling + "|text\n|left |right\n|===";
            // Check table grammar independently of the default cell parser's dot-title interpretation.
            final var raw = rawData(source, Map.of("cols", "1,1"), null);
            assertEquals(List.of(List.of(spelling, "text"), List.of("left", "right")), values(raw));
            final var table = table(source);
            assertEquals(2, table.elements().size());
            assertEquals(2, table.elements().get(0).size());
            assertEquals("text", text(table.elements().get(0).get(1)));
            assertEquals(List.of("left", "right"), values(table).get(1));
            for (final var row : table.elements()) {
                for (final var cell : row) {
                    assertFalse(options(cell).containsKey("colspan"));
                    assertFalse(options(cell).containsKey("rowspan"));
                }
            }
        }
    }

    @Test
    void f07ExactSameLineHeaderAnchorAndLinkSurviveTheCurrentFacade() {
        final var table = table(HEADER_LINK);
        assertEquals("header", options(table.elements().get(0).get(0)).get("role"));
        assertEquals(List.of(header("<p class=\"tableblock\"><a id=\"cfg\"></a><a href=\"#cfg\">Configuration property</a></p>"),
                body("Value")), cellsHtml(table));
    }

    @Test
    void physicalHeaderBoundariesAndNoheaderAreNotRegressed() {
        for (final var format : List.of("psv", "csv")) {
            final var row = "psv".equals(format) ? "|A |B" : "A,B";
            final var next = "psv".equals(format) ? "|C |D" : "C,D";
            final var prefix = "[format=" + format + "]\n|===\n";
            assertTrue(table(prefix + row + "\n\n" + next + "\n|===").options().containsKey("header-option"));
            assertFalse(table(prefix + "\n" + row + "\n\n" + next + "\n|===").options().containsKey("header-option"));
            assertFalse(table(prefix + row + "\n" + next + "\n|===").options().containsKey("header-option"));
            assertFalse(cellsHtml(table("[format=" + format + ",%noheader]\n|===\n" + row + "\n\n" + next + "\n|===")).stream().anyMatch(cell -> cell.startsWith("<th ")));
        }
        final var multiline = "[format=csv,cols=\"1,1\"]\n|===\n\"first\n\nlast\",end\n|===";
        assertFalse(table(multiline).options().containsKey("header-option"));
    }

    @Test
    void multilineDataSourceSpansUsePhysicalLinesAndPublishEachCellOnce() {
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var table = rawData(CSV_RECORDS, Map.of("format", "csv", "cols", "1,1"), spans);
        assertEquals(6, spans.size());
        assertEquals(new SourceSpan(null, 3, 3, "x,y"), spans.get(table.elements().get(0).get(0)));
        assertEquals(new SourceSpan(null, 3, 3, "say \"hi\""), spans.get(table.elements().get(0).get(1)));
        assertEquals(new SourceSpan(null, 4, 5, "first\nsecond"), spans.get(table.elements().get(1).get(0)));
        assertEquals(new SourceSpan(null, 5, 5, "end"), spans.get(table.elements().get(1).get(1)));
        assertEquals(new SourceSpan(null, 6, 6, ""), spans.get(table.elements().get(2).get(1)));
    }

    @Test
    void facadeSourceListenerReceivesRetainedDataCellsExactlyOnce() {
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var doc = new Parser().parse(COMMON_CSV, new Parser.ParserContext(null,
                (element, span) -> assertNull(spans.put(element, span), "duplicate source notification")));
        final var table = (Table) doc.body().children().get(0);
        for (final var row : table.elements()) {
            for (final var cell : row) {
                assertTrue(spans.containsKey(cell));
            }
        }
        assertEquals(new SourceSpan(null, 5, 5, ""), spans.get(table.elements().get(2).get(1)));
    }

    @Test
    void facadeMultilineCsvCellsKeepTheirPhysicalSourceRange() {
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var doc = new Parser().parse(CSV_RECORDS, new Parser.ParserContext(null,
                (element, span) -> assertNull(spans.put(element, span), "duplicate source notification")));
        final var table = (Table) doc.body().children().get(0);
        assertEquals(new SourceSpan(null, 4, 5, "first\nsecond"), spans.get(table.elements().get(1).get(0)));
        assertEquals(new SourceSpan(null, 5, 5, "end"), spans.get(table.elements().get(1).get(1)));
        assertEquals(new SourceSpan(null, 6, 6, ""), spans.get(table.elements().get(2).get(1)));
    }

    @Test
    void columnCountCanBeInferredFromTheFirstCompleteCsvRecord() {
        assertEquals(List.of(List.of("x,y", "z"), List.of("last", "")),
                values(table("[format=csv]\n|===\n\"x,y\",z\nlast,\n|===")));
    }

    @Test
    void alternateNestedDelimiterIsSupportedAtTableGrammarBoundary() {
        final var parser = new TableParser(new TextScanner());
        final var reader = new Reader(List.of("!A !B", "!C !D", "!==="));
        final var table = parser.parse(reader, Map.of(), "!===", rawContext(parser, null));
        assertEquals(List.of(List.of("A", "B"), List.of("C", "D")), values(table));
        // BlockClassifier currently dispatches only |===; nested facade dispatch belongs to its owner.
    }

    @Test
    void multiCharacterCustomDelimiterIsNotTreatedAsIndependentCharacters() {
        final var source = "[format=csv,separator=\";;\",cols=\"1,1\"]\n|===\n\"x;;y\";;z\nlast;;\n|===";
        assertEquals(List.of(List.of("x;;y", "z"), List.of("last", "")), values(table(source)));
    }

    @Test
    void escapedDsvRecordRetainsPhysicalSourceRange() {
        final var source = "[format=dsv,cols=\"1,1\"]\n|===\nx\\:\ny:z\n|===";
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var table = rawData(source, Map.of("format", "dsv", "cols", "1,1"), spans);
        assertEquals(new SourceSpan(null, 3, 4, "x:\ny"), spans.get(table.elements().get(0).get(0)));
        assertEquals(new SourceSpan(null, 4, 4, "z"), spans.get(table.elements().get(0).get(1)));
        assertEquals(2, spans.size());
    }

    @Test
    void csvSourceIndicesDoNotCollapseSkippedLeadingCommentLines() {
        final var source = "[format=csv,cols=\"1,1\"]\n|===\n// skip\n\"x\ny\",z\n|===";
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var table = rawData(source, Map.of("format", "csv", "cols", "1,1"), spans);
        assertEquals(new SourceSpan(null, 4, 5, "x\ny"), spans.get(table.elements().get(0).get(0)));
        assertEquals(new SourceSpan(null, 5, 5, "z"), spans.get(table.elements().get(0).get(1)));
    }

    @Test
    void rubyTableCommentsAreRemovedBeforeLiteralAndAsciiDocCellGrammars() {
        // Ruby-only: Python 10.2.1 deliberately retains the literal-cell comment in the pinned capture.
        final var literal = "[cols=\"1l\"]\n|===\n|alpha\n// keep literal\nomega\n|===";
        assertEquals("alpha\nomega", ((Listing) table(literal).elements().get(0).get(0)).value());
        final var monospace = "[cols=\"1m\"]\n|===\n|alpha\n// keep literal\nomega\n|===";
        assertEquals("alpha\nomega", ((Code) table(monospace).elements().get(0).get(0)).value());
        final var source = "[cols=\"1a\"]\n|===\n|----\n// keep source\n----\n|===";
        assertEquals("", ((Code) table(source).elements().get(0).get(0)).value());
    }

    @Test
    void skippedInteriorCommentsDoNotCollapseLiteralCellSourceRange() {
        final var source = "[cols=\"1l\"]\n|===\n|alpha\n// keep literal\nomega\n|===";
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var doc = new Parser().parse(source, new Parser.ParserContext(null,
                (element, span) -> assertNull(spans.put(element, span))));
        final var cell = ((Table) doc.body().children().get(0)).elements().get(0).get(0);
        assertEquals(new SourceSpan(null, 3, 5, "alpha\nomega"), spans.get(cell));
    }

    @Test
    void literalCommentNegativeControlsRetainSameLineIndentedAndTripleSlashText() {
        final var source = "[cols=\"1l\"]\n|===\n|// keep inline\n // indented\n/// triple\n// drop\nlast\n|===";
        assertEquals("// keep inline\n // indented\n/// triple\nlast", ((Listing) table(source).elements().get(0).get(0)).value());
    }

    @Test
    void emptyFirstFieldQuotedEmptyFieldAndQuotedQuoteAtFieldStartAreNotLost() {
        final var source = "[format=csv,cols=\"1,1\"]\n|===\n,\"\"\n\"\"\"quoted\"\"\",tail\n|===";
        assertEquals(List.of(List.of("", ""), List.of("\"quoted\"", "tail")), values(table(source)));
    }

    private Table rawData(final String source, final Map<String, String> options, final IdentityHashMap<Element, SourceSpan> spans) {
        final var parser = new TableParser(new TextScanner());
        final var lines = source.lines().toList();
        final var reader = new Reader(lines, null, spans == null ? null : (element, span) -> { });
        reader.nextLine();
        reader.nextLine();
        return parser.parse(reader, options, "|===", rawContext(parser, spans));
    }

    private TableParser.Context rawContext(final TableParser parser, final IdentityHashMap<Element, SourceSpan> spans) {
        return new TableParser.Context(parser::columns,
                (style, lines) -> new Text(List.of(), String.join("\n", lines), Map.of()),
                (element, options) -> options.isEmpty() ? element : new Paragraph(List.of(element), options),
                (elements, sources) -> {
                    if (spans != null) {
                        for (int i = 0; i < elements.size(); i++) {
                            assertNull(spans.put(elements.get(i), sources.get(i)), "duplicate source notification");
                        }
                    }
                });
    }

    private Table table(final String source) {
        return (Table) new Parser().parse(source, new Parser.ParserContext(null)).body().children().get(0);
    }

    private List<List<String>> values(final Table table) {
        return table.elements().stream().map(row -> row.stream().map(this::text).toList()).toList();
    }

    private Map<String, String> options(final Element element) {
        return element instanceof Text text ? text.options() : ((Paragraph) element).options();
    }

    private String text(final Element element) {
        if (element instanceof Text text) {
            return text.value();
        }
        if (element instanceof Paragraph paragraph) {
            return paragraph.children().stream().map(this::text).collect(joining());
        }
        throw new IllegalArgumentException("Not a text cell: " + element);
    }

    private List<String> cellsHtml(final Table table) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
        renderer.visitTable(table);
        final var matcher = HTML_CELL.matcher(renderer.result());
        final var cells = new ArrayList<String>();
        while (matcher.find()) {
            cells.add(matcher.group());
        }
        return cells;
    }

    private String header(final String value) {
        return "<th class=\"tableblock halign-left valign-top\">" + value + "</th>";
    }

    private String body(final String value) {
        return "<td class=\"tableblock halign-left valign-top\">" +
                (value.isEmpty() ? "" : "<p class=\"tableblock\">" + value + "</p>") + "</td>";
    }
}
