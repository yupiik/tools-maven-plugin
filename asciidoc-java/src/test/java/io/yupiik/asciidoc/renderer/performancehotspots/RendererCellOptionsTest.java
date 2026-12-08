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
package io.yupiik.asciidoc.renderer.performancehotspots;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class RendererCellOptionsTest {
    @Test
    void everySubsetOfCellOptionsLeavesEmptyTextAndParagraphCellsEmpty() {
        final var keys = List.of("colspan", "rowspan", "halign", "valign", "role");
        final var values = List.of("2", "3", "right", "bottom", "header");
        for (int mask = 0; mask < 32; mask++) {
            final var options = new HashMap<String, String>();
            for (int i = 0; i < keys.size(); i++) {
                if ((mask & (1 << i)) != 0) {
                    options.put(keys.get(i), values.get(i));
                }
            }
            for (final var cell : List.<Element>of(text(" \t", options), new Paragraph(List.of(), options))) {
                final var renderer = new AsciidoctorLikeHtmlRenderer();
                renderer.visitTable(table(List.of(List.of(cell)), false, List.of()));
                final var tag = (mask & 16) != 0 ? "th" : "td";
                final var attributes = ((mask & 1) != 0 ? " colspan=\"2\"" : "") +
                        ((mask & 2) != 0 ? " rowspan=\"3\"" : "");
                final var expected = cell(tag, (mask & 4) != 0 ? "right" : "left",
                        (mask & 8) != 0 ? "bottom" : "top", attributes, "");
                assertEquals(html(1, "", row(expected)), renderer.result(), "mask=" + mask + ", cell=" + cell);
            }
        }
    }

    @Test
    void blankStyledTextWithCustomRoleAndIdIsNotSuppressed() {
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visitTable(table(List.of(List.of(new Text(List.of(Text.Style.BOLD), "",
                Map.of("role", "custom", "id", "empty", "colspan", "2", "halign", "right")))), false, List.of()));
        assertEquals(html(1, "", row(cell("td", "right", "top", " colspan=\"2\"",
                "<p class=\"tableblock\"><strong class=\"custom\" id=\"empty\"></strong></p>"))), renderer.result());
    }

    @Test
    void arbitraryEntriesIncludingNullValuesStillDispatchEmptyContentHooks() {
        for (final var key : List.of("id", "role", "custom", "table-cell-style")) {
            final var options = new HashMap<String, String>();
            options.put("colspan", "2");
            options.put(key, null);
            final var seen = new ArrayList<Map<String, String>>();
            final var renderer = new AsciidoctorLikeHtmlRenderer() {
                @Override
                public void visitText(final Text text) {
                    seen.add(text.options());
                    builder.append("<i>text</i>");
                }

                @Override
                public void visitParagraph(final Paragraph paragraph) {
                    seen.add(paragraph.options());
                    builder.append("<i>paragraph</i>");
                }
            };
            renderer.visitTable(table(List.of(List.of(text("", options), new Paragraph(List.of(), options))), false, List.of()));
            assertEquals(2, seen.size(), key);
            final var expectedOptions = new HashMap<String, String>();
            expectedOptions.put(key, null);
            assertEquals(List.of(expectedOptions, expectedOptions), seen, key);
            assertEquals(html(2, "", row(
                    cell("td", "left", "top", " colspan=\"2\"", "<p class=\"tableblock\"><i>text</i></p>") +
                    cell("td", "left", "top", " colspan=\"2\"", "<div class=\"content\">\n<i>paragraph</i></div>\n"))),
                    renderer.result(), key);
        }
    }

    @Test
    void parserMetadataDoesNotCountAsAnEntryAndExistingContentProjectionIsUnchanged() {
        final var empty = ParsingOptions.retainLayout(Map.of(), ParsingOptions.Layout.QUOTE);
        final var cellOnly = ParsingOptions.retainLayout(Map.of("role", "header", "rowspan", "2"), ParsingOptions.Layout.VERSE);
        final var untouched = ParsingOptions.retainLayout(Map.of("id", "keep"), ParsingOptions.Layout.QUOTE);
        final var stripped = ParsingOptions.retainLayout(Map.of("id", "strip", "halign", "right"), ParsingOptions.Layout.VERSE);
        final var seen = new ArrayList<Map<String, String>>();
        final var renderer = new AsciidoctorLikeHtmlRenderer() {
            @Override
            public void visitText(final Text text) {
                seen.add(text.options());
                builder.append("<i>").append(text.value()).append("</i>");
            }
        };
        renderer.visitTable(table(List.of(List.of(text("", empty), new Paragraph(List.of(), cellOnly),
                text("keep", untouched), text("strip", stripped))), false, List.of()));
        assertEquals(2, seen.size());
        assertSame(untouched, seen.get(0));
        assertEquals(ParsingOptions.Layout.QUOTE, ParsingOptions.layout(seen.get(0)));
        // Filtering cell attributes already loses private metadata via a plain HashMap copy. Do not change that here.
        assertEquals(Map.of("id", "strip"), seen.get(1));
        assertNull(ParsingOptions.layout(seen.get(1)));
        assertEquals(html(4, "", row(cell("td", "left", "top", "", "") +
                cell("th", "left", "top", " rowspan=\"2\"", "") +
                cell("td", "left", "top", "", "<p class=\"tableblock\"><i>keep</i></p>") +
                cell("td", "right", "top", "", "<p class=\"tableblock\"><i>strip</i></p>"))), renderer.result());
        assertEquals(ParsingOptions.Layout.VERSE, ParsingOptions.layout(stripped));
        assertEquals(Map.of("id", "strip", "halign", "right"), stripped);
    }

    @Test
    void columnLookupAndProtectedHooksKeepPerCellIndexingAndUnusualMultipliers() {
        final var normal = List.of(spec(2, "right", "bottom"), spec(1, "center", "middle"));
        final var unusual = List.of(spec(0, "center", "middle"), spec(-2, "right", "bottom"),
                spec(3, "center", "middle"), spec(1, "right", "bottom"));
        final var overflow = List.of(spec(-1, "center", "middle"), spec(Integer.MIN_VALUE, "right", "bottom"));
        for (final var columns : List.of(List.<Table.ColumnSpec>of(), normal, unusual, overflow)) {
            final var first = List.<Element>of(text("H1", Map.of("colspan", "2")), text("H2", Map.of()),
                    text("H3", Map.of()), text("H4", Map.of()));
            final var body = List.<Element>of(text("B1", Map.of("rowspan", "2")), text("B2", Map.of()),
                    text("B3", Map.of("role", "header")), text("B4", Map.of("halign", "left", "valign", "top")));
            final var table = table(List.of(first, body, body), true, columns);
            final var calls = new ArrayList<String>();
            final var renderer = new AsciidoctorLikeHtmlRenderer() {
                private int cellIndex;

                @Override
                protected String cellHalign(final Element cell, final Table.ColumnSpec column) {
                    assertSame(table.column(cellIndex % 4), column);
                    calls.add("horizontal");
                    return super.cellHalign(cell, column);
                }

                @Override
                protected String cellValign(final Element cell, final Table.ColumnSpec column) {
                    assertSame(table.column(cellIndex % 4), column);
                    calls.add("vertical");
                    return super.cellValign(cell, column);
                }

                @Override
                protected String alignmentClasses(final String horizontal, final String vertical) {
                    calls.add("classes");
                    return super.alignmentClasses(horizontal, vertical);
                }

                @Override
                protected void writeTableCell(final String tag, final Element cell, final String horizontal, final String classes) {
                    assertSame(table.elements().get(cellIndex / 4).get(cellIndex % 4), cell);
                    calls.add("cell");
                    cellIndex++;
                    super.writeTableCell(tag, cell, horizontal, classes);
                }

                @Override
                protected boolean isInline(final Element element) {
                    calls.add("inline");
                    return super.isInline(element);
                }
            };
            renderer.visitTable(table);
            final var expectedHeader = new StringBuilder();
            final var expectedBody = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                // Explicit expected boundaries, independent of Table.column's implementation.
                final var column = columns == normal ? (i < 2 ? normal.get(0) : i == 2 ? normal.get(1) : null) :
                        columns == unusual ? (i == 0 ? unusual.get(2) : i == 1 ? unusual.get(3) : null) :
                                columns == overflow ? overflow.get(1) : null;
                final var horizontal = column == null ? "left" : column.halign();
                final var vertical = column == null ? "top" : column.valign();
                expectedHeader.append(cell("th", horizontal, vertical, i == 0 ? " colspan=\"2\"" : "", "H" + (i + 1)));
                expectedBody.append(cell(i == 2 ? "th" : "td", i == 3 ? "left" : horizontal, i == 3 ? "top" : vertical,
                        i == 0 ? " rowspan=\"2\"" : "", "<p class=\"tableblock\">B" + (i + 1) + "</p>"));
            }
            assertEquals(html(4, "  <thead>\n" + row(expectedHeader.toString()) + "  </thead>\n",
                    row(expectedBody.toString()).repeat(2)), renderer.result());
            final var expectedCalls = new ArrayList<String>();
            for (int i = 0; i < 12; i++) {
                expectedCalls.addAll(List.of("horizontal", "vertical", "classes", "cell", "inline"));
            }
            assertEquals(expectedCalls, calls);
        }
    }

    private static Text text(final String value, final Map<String, String> options) {
        return new Text(List.of(), value, options);
    }

    private static Table.ColumnSpec spec(final int multiplier, final String horizontal, final String vertical) {
        return new Table.ColumnSpec(multiplier, horizontal, vertical, 1, null);
    }

    private static Table table(final List<List<Element>> rows, final boolean header, final List<Table.ColumnSpec> columns) {
        return new Table(rows, header ? Map.of("autowidth", "", "opts", "header") : Map.of("autowidth", ""), columns);
    }

    private static String html(final int columns, final String header, final String body) {
        return " <table class=\"tableblock frame-all grid-all fit-content\">\n  <colgroup>\n" +
                "   <col>\n".repeat(columns) + "  </colgroup>\n" + header + "  <tbody>\n" + body + "  </tbody>\n </table>\n";
    }

    private static String row(final String cells) {
        return "   <tr>\n" + cells + "   </tr>\n";
    }

    private static String cell(final String tag, final String horizontal, final String vertical,
                               final String attributes, final String content) {
        return "    <" + tag + " class=\"tableblock halign-" + horizontal + " valign-" + vertical + '"' + attributes +
                '>' + content + "</" + tag + ">\n";
    }
}
