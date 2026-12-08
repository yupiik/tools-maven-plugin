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
package io.yupiik.asciidoc.renderer.finalcompat;

import io.yupiik.asciidoc.conformance.structure.HtmlStructure;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.table.TableSource;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecoveryRendererContractTest {
    @Test
    void nestedAsciidocTableMatchesTheCapturedRubySerializedTree() {
        final var actual = html("""
                [cols="1,2a"]
                |===
                | Col 1 | Col 2

                | Cell 1.1
                | Cell 1.2

                | Cell 2.1
                | Cell 2.2

                [cols="2,1"]
                !===
                ! Col1 ! Col2

                ! C11
                ! C12

                !===

                |===
                """);
        // Ruby Asciidoctor 2.0.26 capture from renderer-final-contract-repair/nested-table.ruby.html.
        final var expected = """
                <table class="tableblock frame-all grid-all stretch">
                <colgroup>
                <col style="width: 33.3333%;">
                <col style="width: 66.6667%;">
                </colgroup>
                <thead>
                <tr>
                <th class="tableblock halign-left valign-top">Col 1</th>
                <th class="tableblock halign-left valign-top">Col 2</th>
                </tr>
                </thead>
                <tbody>
                <tr>
                <td class="tableblock halign-left valign-top"><p class="tableblock">Cell 1.1</p></td>
                <td class="tableblock halign-left valign-top"><div class="content"><div class="paragraph">
                <p>Cell 1.2</p>
                </div></div></td>
                </tr>
                <tr>
                <td class="tableblock halign-left valign-top"><p class="tableblock">Cell 2.1</p></td>
                <td class="tableblock halign-left valign-top"><div class="content"><div class="paragraph">
                <p>Cell 2.2</p>
                </div>
                <table class="tableblock frame-all grid-all stretch">
                <colgroup>
                <col style="width: 66.6666%;">
                <col style="width: 33.3334%;">
                </colgroup>
                <thead>
                <tr>
                <th class="tableblock halign-left valign-top">Col1</th>
                <th class="tableblock halign-left valign-top">Col2</th>
                </tr>
                </thead>
                <tbody>
                <tr>
                <td class="tableblock halign-left valign-top"><p class="tableblock">C11</p></td>
                <td class="tableblock halign-left valign-top"><p class="tableblock">C12</p></td>
                </tr>
                </tbody>
                </table></div></td>
                </tr>
                </tbody>
                </table>
                """;
        final var comparison = HtmlStructure.compare(expected, actual);
        assertEquals(HtmlStructure.Status.MATCH, comparison.status(), comparison.detail());
    }

    @Test
    void manualPlainCellKeepsItsInlineEnvelopeAndProtectedCellDispatch() {
        final var calls = new AtomicInteger();
        final var renderer = new AsciidoctorLikeHtmlRenderer() {
            @Override
            protected void writeTableCell(final String tag, final Element cell, final String halign, final String classes) {
                calls.incrementAndGet();
                assertEquals("td", tag);
                super.writeTableCell(tag, cell, halign, classes);
            }
        };
        final var cell = new Paragraph(List.of(new Text(List.of(), "manual", Map.of())), Map.of());
        renderer.visitTable(new Table(List.of(List.of(cell)), Map.of("noheader-option", "")));
        assertTrue(renderer.result().contains("<td class=\"tableblock halign-left valign-top\"><p class=\"tableblock\">manual</p></td>"));
        assertEquals(1, calls.get());
        assertEquals(Map.of(), cell.options());
    }

    @Test
    void broadPipeSourceProvenancePreservesIntegerWidthsWithoutChangingPsvWidths() {
        final var pipe = "| A | B | C |\n|---|---|---|\n| 1 | 2 | 3 |";
        final var psv = "[cols=\"1,1,1\",options=header]\n|===\n|A |B |C\n\n|1 |2 |3\n|===";
        final var parser = new Parser();
        final var pipeDocument = parser.parse(pipe, new Parser.ParserContext(null));
        final var psvDocument = parser.parse(psv, new Parser.ParserContext(null));
        assertEquals(pipeDocument, psvDocument);
        final var pipeTable = (Table) pipeDocument.body().children().get(0);
        final var psvTable = (Table) psvDocument.body().children().get(0);
        assertEquals(psvTable.options(), pipeTable.options());
        assertEquals(psvTable.options().hashCode(), pipeTable.options().hashCode());
        assertTrue(TableSource.isMarkdown(pipeTable.options()));
        assertFalse(TableSource.isMarkdown(psvTable.options()));
        assertThrows(UnsupportedOperationException.class, () -> pipeTable.options().put("cols", "2*"));
        assertThrows(UnsupportedOperationException.class,
                () -> pipeTable.options().entrySet().iterator().next().setValue("changed"));
        assertEquals("""
                  <colgroup>
                   <col style="width: 33%;">
                   <col style="width: 33%;">
                   <col style="width: 33%;">
                  </colgroup>
                """, colgroup(html(pipe)));
        assertEquals("""
                  <colgroup>
                   <col style="width: 33.3333%;">
                   <col style="width: 33.3333%;">
                   <col style="width: 33.3334%;">
                  </colgroup>
                """, colgroup(html(psv)));

        final var copied = new Table(pipeTable.elements(), Map.copyOf(pipeTable.options()), pipeTable.columns());
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visitTable(copied);
        assertFalse(TableSource.isMarkdown(copied.options()));
        assertEquals(colgroup(html(psv)), colgroup(renderer.result()));
    }

    private static String colgroup(final String html) {
        return html.substring(html.indexOf("  <colgroup>"), html.indexOf("  </colgroup>") + "  </colgroup>\n".length());
    }

    @Test
    void laterSourceParagraphDoesNotRetroactivelyChangeImageTitlePadding() {
        final var image = ":figure-caption: Art\n\n.Picture\nimage::a.png[]";
        assertTrue(html(image + "\n\n{figure-caption}").startsWith(html(image)));
    }

    private static String html(final String source) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(new Parser().parse(source, new Parser.ParserContext(null)));
        return renderer.result();
    }
}
