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
package io.yupiik.asciidoc.parser.navigationtable;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Link;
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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exact table AST and cell HTML assertions, not a normalized-output or browser-parity assertion.
 * Ruby Asciidoctor 2.0.26 captures for these cases: .yca/outputs/remaining-table-parity/ruby/.
 * Monospace span AST tests specify the renderer handoff, not completed monospace HTML parity.
 */
class NavigationTableParityTest {
    private static final Pattern CELL = Pattern.compile("<t[dh] class=\"tableblock [^\"]*\"[^>]*>.*?</t[dh]>", Pattern.DOTALL);

    @Test
    void emphasisAndStrongEncloseInlineCodeAndLinksAsAWholeParagraph() {
        final var source = "[cols=\"1,1\",%noheader]\n|===\ne|alpha `code` link:https://example.org[site]\ns|alpha `code` link:https://example.org[site]\n|===";
        final var inline = List.<Element>of(text("alpha "), code("code"), text(" "), new Link("https://example.org", "site", Map.of("nowrap", "true", "", "site")));
        final var table = table(source);
        assertEquals(List.of(List.of(new Paragraph(inline, Map.of("EMPHASIS", "")), new Paragraph(inline, Map.of("BOLD", "")))), table.elements());
        assertEquals(List.of(cell("<em>alpha <code>code</code> <a href=\"https://example.org\">site</a></em>"),
                cell("<strong>alpha <code>code</code> <a href=\"https://example.org\">site</a></strong>")), htmlCells(table));
    }

    @Test
    void plainParagraphsRemainDistinctInsteadOfBeingMergedIntoOneInlineCell() {
        final var table = table("[%noheader]\n|===\n|alpha\n\nbeta\n|===");
        assertEquals(List.of(List.of(new Paragraph(List.of(paragraph(text("alpha")), paragraph(text("beta"))), Map.of()))), table.elements());
        assertEquals(List.of("<td class=\"tableblock halign-left valign-top\"><p class=\"tableblock\">alpha</p>\n<p class=\"tableblock\">beta</p></td>"), htmlCells(table));
    }

    @Test
    void duplicatedCellUsesEachDestinationColumnStyleAcrossParagraphBoundaries() {
        final var table = table("[cols=\"1e,1s,1m\",%noheader]\n|===\n3*|alpha `code`\n\nbeta\n|===");
        final var inline = List.<Element>of(text("alpha "), code("code"));
        assertEquals(List.of(List.of(
                group(new Paragraph(inline, Map.of("EMPHASIS", "")), new Text(List.of(Text.Style.EMPHASIS), "beta", Map.of())),
                group(new Paragraph(inline, Map.of("BOLD", "")), new Text(List.of(Text.Style.BOLD), "beta", Map.of())),
                group(new Paragraph(inline, Map.of("table-cell-style", "m")), new Paragraph(List.of(text("beta")), Map.of("table-cell-style", "m"))))), table.elements());
        assertNotSame(table.elements().get(0).get(0), table.elements().get(0).get(1));
    }

    @Test
    void richMonospaceKeepsTypedInlineMarkupAndNormalSubstitutions() {
        final var table = table("[%noheader]\n|===\nm|alpha *bold* link:https://example.org[site]\n\nIt's beta.\n|===");
        assertEquals(List.of(List.of(group(new Paragraph(List.of(text("alpha "),
                        new Text(List.of(Text.Style.BOLD), "bold", Map.of()), text(" "), new Link("https://example.org", "site", Map.of("nowrap", "true", "", "site"))), Map.of("table-cell-style", "m")),
                new Paragraph(List.of(text("It\u2019s beta.")), Map.of("table-cell-style", "m"))))), table.elements());
        assertEquals(code("alpha\nomega"), table("[cols=\"1m\"]\n|===\n|alpha\n// skip\nomega\n|===").elements().get(0).get(0));
    }

    @Test
    void navigationDuplicateGridAndStyledParagraphsMatchTheExactCorpus() throws IOException {
        final var table = table(corpus("examples/tables-duplicate-cells-example-1.adoc"));
        assertEquals(List.of(3, 3, 3, 3), table.elements().stream().map(List::size).toList());
        final var first = table.elements().get(2).get(2);
        assertEquals(first, table.elements().get(3).get(0));
        assertEquals(first, table.elements().get(3).get(1));
        final var group = assertInstanceOf(Paragraph.class, first);
        assertEquals(2, group.children().size());
        final var firstParagraph = assertInstanceOf(Paragraph.class, group.children().get(0));
        assertEquals(Map.of("EMPHASIS", ""), assertInstanceOf(Paragraph.class, firstParagraph.children().get(0)).options());
        assertEquals(List.of(cell("<em>This cell specifier contains the duplication <code>3*</code> and style operator <code>e</code>.</em>",
                        "<em>The cell&rsquo;s text is italicized and duplicated in column 3, row 3 and columns 1 and 2 on row 4.</em>")),
                List.of(htmlCells(table).get(8)));
    }

    @Test
    void navigationFormattedCellsKeepParagraphsSpansAlignmentAndGrid() throws IOException {
        final var table = table(corpus("examples/tables-format-cell-content-example-1.adoc"));
        assertEquals(List.of(2, 2, 2, 1, 1), table.elements().stream().map(List::size).toList());
        final var mono = assertInstanceOf(Paragraph.class, table.elements().get(1).get(0));
        assertEquals(Map.of("halign", "right"), mono.options());
        assertEquals(2, mono.children().size());
        assertEquals(table.elements().get(1).get(0), table.elements().get(1).get(1));
        final var first = assertInstanceOf(Paragraph.class, assertInstanceOf(Paragraph.class, mono.children().get(0)).children().get(0));
        assertEquals(Map.of("table-cell-style", "m"), first.options());
        assertEquals(List.of(text("This content is duplicated across two columns (2*) and aligned to the right side of the cell (>).")), first.children());
        final var second = assertInstanceOf(Paragraph.class, assertInstanceOf(Paragraph.class, mono.children().get(1)).children().get(0));
        assertEquals(List.of(text("It\u2019s rendered using a monospace font (m).")), second.children());
        final var spanning = assertInstanceOf(Paragraph.class, table.elements().get(2).get(0));
        assertEquals(Map.of("BOLD", "", "rowspan", "3", "halign", "center", "valign", "bottom"), spanning.options());
    }

    @Test
    void sourceNotificationsUsePhysicalOriginsBeforeStyleProjectionAndForEveryDuplicate() {
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var source = "[cols=\"1,1\",%noheader]\n|===\n2*e|alpha `code`\n\n// skipped\nbeta\n|===";
        final var table = assertInstanceOf(Table.class, new Parser().parseBody(source, new Parser.ParserContext(null,
                (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span))).children().get(0));
        for (final var cell : table.elements().get(0)) {
            assertEquals(List.of(new SourceSpan(null, 3, 6, "alpha `code`\n\nbeta")), events.get(cell));
        }
        assertTrue(events.values().stream().anyMatch(spans -> spans.equals(List.of(new SourceSpan(null, 3, 3, "alpha `code`")))));
        assertTrue(events.values().stream().anyMatch(spans -> spans.equals(List.of(new SourceSpan(null, 6, 6, "beta")))));
        assertTrue(events.values().stream().flatMap(List::stream).allMatch(span -> span.startLine() >= 1 && span.endLine() <= 7));
    }

    @Test
    void nestedTablesRetainRelativeWeightsWithoutChangingThePublicNumericModel() throws IOException {
        final var outer = table(corpus("examples/tables-nested-example-1.adoc"));
        assertEquals(List.of(new Table.ColumnSpec(1, null, null, 1, null), new Table.ColumnSpec(1, null, null, 2, "a")), outer.columns());
        final var content = assertInstanceOf(Paragraph.class, outer.elements().get(2).get(1));
        final var inner = assertInstanceOf(Table.class, content.children().get(1));
        assertEquals(List.of(new Table.ColumnSpec(1, null, null, 2, null), new Table.ColumnSpec(1, null, null, 1, null)), inner.columns());
        assertEquals(List.of(List.of(text("Col1"), text("Col2")), List.of(text("C11"), text("C12"))), inner.elements());
        assertEquals("75%", table(corpus("examples/tables-width-example-1.adoc")).options().get("width"));
    }

    @Test
    void dataFormatCorpusUnescapesOnlyTheTableSeparatorBeforeInlineParsing() throws IOException {
        final var parser = new TableParser(new TextScanner());
        final var reader = new Reader(corpus("examples/tables-data-format-example-1.adoc").lines().skip(2).toList());
        final var table = parser.parse(reader, Map.of("cols", "2*"), "|===", new TableParser.Context(parser::columns,
                (style, lines) -> text(String.join("\n", lines)), (element, options) -> element, (elements, spans) -> { }));
        assertEquals(List.of(List.of(text("The default separator in PSV tables is the | character."),
                text("The | character is often referred to as a \"`pipe`\"."))), table.elements());
    }

    @Test
    void csvParagraphsRemainDistinctInsideOneQuotedField() {
        final var table = table("[format=csv,cols=\"1,1\",%noheader]\n|===\n\"alpha\n\nbeta\",end\n|===");
        assertEquals(List.of(List.of(new Paragraph(List.of(paragraph(text("alpha")), paragraph(text("beta"))), Map.of()), text("end"))), table.elements());
        assertEquals(List.of(cell("alpha", "beta"), cell("end")), htmlCells(table));
    }

    @Test
    void styledCellsResolveAttributesInTheEnclosingParseContext() {
        final var table = table(":word: shared\n[cols=\"1,1,1\",%noheader]\n|===\ne|{word} s|{word} m|{word}\n|===");
        assertEquals(List.of(List.of(new Text(List.of(Text.Style.EMPHASIS), "shared", Map.of()),
                new Text(List.of(Text.Style.BOLD), "shared", Map.of()),
                new Paragraph(List.of(text("shared")), Map.of("table-cell-style", "m")))), table.elements());
    }

    @Test
    void emptyStyledCellsStayEmptyAndAnAlreadyStyledWordIsNotStyledTwice() {
        final var empty = table("[cols=\"1,1,1\",%noheader]\n|===\ne| s| m|\n|===");
        assertEquals(List.of(List.of(new Paragraph(List.of(), Map.of()), new Paragraph(List.of(), Map.of()),
                new Paragraph(List.of(), Map.of()))), empty.elements());
        assertEquals(List.of("<td class=\"tableblock halign-left valign-top\"></td>",
                "<td class=\"tableblock halign-left valign-top\"></td>",
                "<td class=\"tableblock halign-left valign-top\"></td>"), htmlCells(empty));
        final var styled = table("[cols=\"1,1\",%noheader]\n|===\ne|_same_ s|*same*\n|===");
        assertEquals(List.of(cell("<em>same</em>"), cell("<strong>same</strong>")), htmlCells(styled));
    }

    private Table table(final String source) {
        return assertInstanceOf(Table.class, new Parser().parseBody(source, new Parser.ParserContext(null)).children().get(0));
    }

    private String corpus(final String relative) throws IOException {
        try (final var stream = getClass().getResourceAsStream("/corpus/asciidoc-full-navigation/" + relative)) {
            if (stream == null) {
                throw new IOException("Missing corpus resource: " + relative);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private Code code(final String value) {
        return new Code(value, Map.of(), true, List.of());
    }

    private Paragraph paragraph(final Element element) {
        return new Paragraph(List.of(element), Map.of());
    }

    private Paragraph group(final Element first, final Element second) {
        return new Paragraph(List.of(paragraph(first), paragraph(second)), Map.of());
    }

    private List<String> htmlCells(final Table table) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
        renderer.visitTable(table);
        return CELL.matcher(renderer.result()).results().map(result -> result.group()).toList();
    }

    private String cell(final String content) {
        return "<td class=\"tableblock halign-left valign-top\"><p class=\"tableblock\">" + content + "</p></td>";
    }

    private String cell(final String first, final String second) {
        return "<td class=\"tableblock halign-left valign-top\"><p class=\"tableblock\">" + first + "</p>\n<p class=\"tableblock\">" + second + "</p></td>";
    }
}
