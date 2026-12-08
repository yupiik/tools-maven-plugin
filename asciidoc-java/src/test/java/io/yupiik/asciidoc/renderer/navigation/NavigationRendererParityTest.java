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
package io.yupiik.asciidoc.renderer.navigation;

import io.yupiik.asciidoc.model.CallOut;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Quote;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Observable HTML5 contracts independently checked with Ruby Asciidoctor 2.0.26,
 * secure fragments. Expected strings retain this renderer's indentation but assert
 * all inline whitespace, envelopes, classes, percentages and attributes exactly.
 */
public class NavigationRendererParityTest {
    @Test
    public void paragraphQuoteHasNoParagraphClassOrEnvelopeAndRetainsAttribution() {
        assertEquals(" <div class=\"quoteblock\" id=\"roads\">\n" +
                "<blockquote>\nRoads?\n</blockquote>\n" +
                "<div class=\"attribution\">\n&#8212; Author<br>\n<cite>Book</cite>\n</div>\n</div>\n",
                render("[quote#roads,Author,Book]\nRoads?"));
        assertEquals(" <div class=\"quoteblock\">\n<blockquote>\nA <strong>bold</strong> word.\n</blockquote>\n</div>\n",
                render("[quote]\nA *bold* word."));
        assertEquals(" <div class=\"quoteblock accent\" id=\"q\">\n<blockquote>\nQuoted.\n</blockquote>\n</div>\n",
                render("[quote#q.accent]\nQuoted."));
    }

    @Test
    public void paragraphCollapsibleUsesSummaryAndRawInlineContent() {
        assertEquals(" <details>\n<summary class=\"title\">Details</summary>\n<div class=\"content\">\nHidden.\n</div>\n</details>\n",
                render("[example%collapsible]\nHidden."));
        assertEquals(" <details class=\"accent\" id=\"sample\" open>\n" +
                "<summary class=\"title\">A <strong>bold</strong> &amp; title</summary>\n" +
                "<div class=\"content\">\nHidden.\n</div>\n</details>\n",
                render(".A *bold* & title\n[example%collapsible%open#sample.accent]\nHidden."));
        assertEquals(" <details>\n<summary class=\"title\">Details</summary>\n<div class=\"content\">\n" +
                "A <strong>bold</strong> word.\n</div>\n</details>\n",
                render("[example%collapsible]\nA *bold* word."));
    }

    @Test
    public void delimitedCollapsibleTitleUsesInlineSubstitutionsToo() {
        assertEquals(" <details>\n<summary class=\"title\">A <strong>bold</strong> &amp; title</summary>\n" +
                "<div class=\"content\">\n <div class=\"paragraph\">\n <p>Hidden.</p>\n </div>\n</div>\n</details>\n",
                render(".A *bold* & title\n[%collapsible]\n====\nHidden.\n===="));
    }

    @Test
    public void explicitPercentageWidthDoesNotStretchTheTable() {
        assertEquals("""
                 <table class="tableblock frame-all grid-all" style="width: 75%;">
                <colgroup>
                <col style="width: 50%;">
                <col style="width: 50%;">
                </colgroup>
                <tbody>
                <tr>
                <td class="tableblock halign-left valign-top"><p class="tableblock">A</p></td>
                <td class="tableblock halign-left valign-top"><p class="tableblock">B</p></td>
                </tr>
                </tbody>
                </table>
                """,
                render("[width=75%]\n|===\n|A |B\n|==="));
        assertEquals(table("tableblock frame-all grid-all stretch", "", "50", "50"),
                render("[width=100%]\n|===\n|A |B\n|==="));
    }

    @Test
    public void retainedColsProduceFourDecimalPercentagesAndLastColumnRemainder() {
        assertEquals(table("tableblock frame-all grid-all stretch", "", "33.3333", "66.6667"),
                render("[cols=\"1,2\"]\n|===\n|A |B\n|==="));
        assertEquals(table("tableblock frame-all grid-all stretch", "", "66.6666", "33.3334"),
                render("[cols=\"2,1\"]\n|===\n|A |B\n|==="));
        assertEquals(table("tableblock frame-all grid-all stretch", "", "37.5", "25", "37.5"),
                render("[cols=\"3,2,3\"]\n|===\n|A |B |C\n|==="));
        assertEquals(table("tableblock frame-all grid-all stretch", "", "33.3333", "33.3333", "33.3334"),
                render("[cols=\"3*\"]\n|===\n|A |B |C\n|==="));
        assertEquals(table("tableblock frame-all grid-all stretch", "", "1", "2", null),
                render("[cols=\"1,2,~\"]\n|===\n|A |B |C\n|==="));
    }

    @Test
    public void sourceWithoutLanguageIsHighlightedWithoutInventedLanguage() {
        assertEquals(" <div class=\"listingblock\">\n <div class=\"content\">\n" +
                " <pre class=\"highlight\"><code>&lt;sample&gt;</code></pre>\n </div>\n </div>\n",
                render("[source]\n----\n<sample>\n----"));
        // opts is not a language origin: [,ruby] currently arrives this way from the parser.
        assertEquals(" <div class=\"listingblock\">\n <div class=\"content\">\n <pre>x</pre>\n </div>\n </div>\n",
                render(new Code("x\n", Map.of("opts", "ruby"), false, List.of())));
    }

    @Test
    public void adjacentCalloutsHaveASeparatorAndStillDispatchProtectedMarkerHook() {
        assertEquals(" <div class=\"listingblock\">\n <div class=\"content\">\n" +
                " <pre class=\"highlight\"><code class=\"language-ruby\" data-lang=\"ruby\">x <b class=\"conum\">(1)</b> <b class=\"conum\">(2)</b></code></pre>\n" +
                " </div>\n </div>\n <div class=\"colist arabic\">\n  <ol>\n" +
                "   <li>\n<p>One</p>\n   </li>\n   <li>\n<p>Two</p>\n   </li>\n  </ol>\n </div>\n",
                render("[source,ruby]\n----\nx <1> <2>\n----\n<1> One\n<2> Two"));
        final var calls = new AtomicInteger();
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()) {
            @Override
            protected String callOutMarker(final String icons, final int number, final boolean inList) {
                calls.incrementAndGet();
                return "[" + number + "]";
            }
        };
        renderer.visitCode(new Code("x\n", Map.of(), false, List.of(List.of(
                new CallOut(1, new Text(List.of(), "One", Map.of())),
                new CallOut(2, new Text(List.of(), "Two", Map.of()))))));
        assertEquals(" <div class=\"listingblock\">\n <div class=\"content\">\n <pre>x [1] [2]</pre>\n </div>\n </div>\n" +
                " <div class=\"colist arabic\">\n  <ol>\n   <li>\n<p>One</p>\n   </li>\n   <li>\n<p>Two</p>\n   </li>\n  </ol>\n </div>\n", renderer.result());
        assertEquals(2, calls.get());
    }

    @Test
    public void manualQuoteDispatchAndUndecoratedManualColumnsRemainCompatible() {
        final var calls = new AtomicInteger();
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()) {
            @Override
            public void visitQuote(final Quote quote) {
                calls.incrementAndGet();
                super.visitQuote(quote);
            }
        };
        final var options = Map.of("role", "quoteblock");
        renderer.visitParagraph(new Paragraph(List.of(new Text(List.of(), "Quoted.", Map.of())), options));
        assertEquals(" <div class=\"quoteblock\">\n  <blockquote>\nQuoted.\n</blockquote>\n </div>\n", renderer.result());
        assertEquals(1, calls.get());
        assertEquals(Map.of("role", "quoteblock"), options);
        final var row = List.<Element>of(new Text(List.of(), "A", Map.of()), new Text(List.of(), "B", Map.of()));
        assertEquals(table("tableblock frame-all grid-all stretch", "", "33", "66"),
                render(new Table(List.of(row), Map.of(), List.of(
                        new Table.ColumnSpec(1, null, null, 1, null),
                        new Table.ColumnSpec(1, null, null, 2, null)))));
    }

    private static String table(final String classes, final String style, final String... widths) {
        final var result = new StringBuilder(" <table class=\"").append(classes).append('"').append(style).append(">\n  <colgroup>\n");
        for (final var width : widths) {
            result.append(width == null ? "   <col>\n" : "   <col style=\"width: " + width + "%;\">\n");
        }
        result.append("  </colgroup>\n  <tbody>\n   <tr>\n");
        for (int i = 0; i < widths.length; i++) {
            result.append("    <td class=\"tableblock halign-left valign-top\"><p class=\"tableblock\">")
                    .append((char) ('A' + i)).append("</p></td>\n");
        }
        return result.append("   </tr>\n  </tbody>\n </table>\n").toString();
    }

    private static String render(final String source) {
        final var document = new Parser().parse(source, new Parser.ParserContext((ref, encoding) -> {
            throw new IllegalArgumentException("Unexpected include: " + ref);
        }));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private static String render(final Element element) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
        renderer.visitElement(element);
        return renderer.result();
    }
}
