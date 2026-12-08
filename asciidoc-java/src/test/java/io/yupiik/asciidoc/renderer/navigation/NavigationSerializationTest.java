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

import io.yupiik.asciidoc.conformance.structure.HtmlStructure;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Ruby Asciidoctor 2.0.26 HTML5 secure-fragment contracts. Exact strings deliberately
 * retain the renderer's historical outer/container indentation where it is insignificant;
 * mixed content and style-bearing table descendants have Ruby's exact whitespace.
 */
public class NavigationSerializationTest {
    @Test
    public void titleInMixedContentDoesNotIntroduceTextIndentation() {
        assertEquals(" <div class=\"sidebarblock\">\n<div class=\"content\">\n<div class=\"title\">Mint</div>\n" +
                        "Mint grows.\nNext line.\n</div>\n </div>\n",
                render(".Mint\n[sidebar]\nMint grows.\nNext line."));
    }

    @Test
    public void attributionAndQuoteClosingHaveNoGeneratedMixedContentSpaces() {
        assertEquals(" <div class=\"quoteblock\">\n<blockquote>\nQuoted.\n</blockquote>\n" +
                        "<div class=\"attribution\">\n&#8212; Author<br>\n<cite>Book</cite>\n</div>\n</div>\n",
                render("[quote,Author,Book]\nQuoted."));
    }

    @Test
    public void collapsibleSummaryAndContentKeepExactRubyWhitespace() {
        assertEquals(" <details>\n<summary class=\"title\">A <strong>bold</strong> title</summary>\n" +
                        "<div class=\"content\">\nHidden.\n</div>\n</details>\n",
                render(".A *bold* title\n[example%collapsible]\nHidden."));
    }

    @Test
    public void percentageTableDescendantsAreNotIndentedUnderStyle() {
        assertEquals(table(" style=\"width: 75%;\"", "A", "B"), render("[width=75%]\n|===\n|A |B\n|==="));
    }

    @Test
    public void interactivePercentOptionProducesCheckedAndUncheckedInputs() {
        assertEquals(" <div class=\"ulist checklist\">\n <ul class=\"checklist\">\n" +
                        "  <li>\n   <p><input type=\"checkbox\" data-item-complete=\"1\" checked> checked</p>\n  </li>\n" +
                        "  <li>\n   <p><input type=\"checkbox\" data-item-complete=\"1\" checked> also checked</p>\n  </li>\n" +
                        "  <li>\n   <p><input type=\"checkbox\" data-item-complete=\"0\"> not checked</p>\n  </li>\n" +
                        "  <li>\n <p>normal list item</p>\n  </li>\n </ul>\n </div>\n",
                render("[%interactive]\n* [*] checked\n* [x] also checked\n* [ ] not checked\n* normal list item"));
    }

    @Test
    public void interactiveDoesNotLeakIntoFollowingOrNestedLists() {
        assertEquals(list("<input type=\"checkbox\" data-item-complete=\"1\" checked> done") + list("&#10063; static"),
                render("[%interactive]\n* [x] done\n\n// separate\n\n* [ ] static"));
        assertEquals(" <div class=\"ulist checklist\">\n <ul class=\"checklist\">\n  <li>\n" +
                        "   <p><input type=\"checkbox\" data-item-complete=\"1\" checked> outer</p>\n" +
                        list("&#10063; inner") + "  </li>\n  <li>\n" +
                        "   <p><input type=\"checkbox\" data-item-complete=\"0\"> next</p>\n  </li>\n </ul>\n </div>\n",
                render("[%interactive]\n* [x] outer\n** [ ] inner\n* [ ] next"));
    }

    @Test
    public void manualInteractiveOptionKeepsItsContract() {
        final var checked = new Paragraph(List.of(text("done")), Map.of("checkbox", "true", "checked", "true"));
        assertEquals(list("<input type=\"checkbox\" data-item-complete=\"1\" checked> done"),
                render(new UnOrderedList(List.of(checked), Map.of("checklist", "true", "interactive", "true"))));

    }

    @Test
    public void nestedFormattingStaysInsideCodeAndRetainsCodeRole() {
        assertEquals(paragraph("Before <code><strong>bold</strong> <em>italic</em></code> after."),
                render("Before `*bold* _italic_` after."));
        assertEquals(paragraph("Before <code class=\"code\">a <strong>bold</strong> word</code> after."),
                render("Before [.code]`a *bold* word` after."));
        assertEquals(paragraph("Before <code class=\"code\">plain</code> after."),
                render("Before [.code]`plain` after."));
        assertEquals(paragraph("<code><strong>bold</strong></code>") + paragraph("After."), render("`*bold*`\n\nAfter."));
    }

    @Test
    public void failedCodeChildRestoresInlineScopeAndDispatchesTextHook() {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()) {
            private boolean fail = true;

            @Override
            public void visitText(final Text element) {
                if (fail) {
                    fail = false;
                    throw new IllegalStateException("child");
                }
                super.visitText(element);
            }
        };
        assertThrows(IllegalStateException.class, () -> renderer.visitParagraph(new Paragraph(List.of(text("child")),
                Map.of(InlineSource.QUOTED_CODE, "true"))));
        final var start = renderer.result().length();
        renderer.visitText(text("After."));
        assertEquals(paragraph("After."), renderer.result().substring(start));
    }

    @Test
    public void failedHeaderCellRestoresHeaderScopeAndKeepsCellHook() {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()) {
            private boolean fail = true;

            @Override
            protected void writeTableCell(final String tag, final Element cell, final String halign, final String classes) {
                if (fail) {
                    fail = false;
                    throw new IllegalStateException("header");
                }
                super.writeTableCell(tag, cell, halign, classes);
            }
        };
        final var rows = List.of(List.<Element>of(text("A"), text("B")));
        assertThrows(IllegalStateException.class, () -> renderer.visitTable(new Table(rows, Map.of("header", "true", "width", "75%"))));
        final var start = renderer.result().length();
        renderer.visitTable(new Table(rows, Map.of()));
        assertEquals(ordinaryTable(), renderer.result().substring(start));
        renderer.visitTable(new Table(rows, Map.of("width", "75%")));
        final var afterStyled = renderer.result().length();
        renderer.visitTable(new Table(rows, Map.of()));
        assertEquals(ordinaryTable(), renderer.result().substring(afterStyled));
    }

    @Test
    public void strictNavigationComparatorChecksTheUnmodifiedRubyGoldens() throws Exception {
        final var root = Path.of("asciidoc-java/src/test/resources/corpus/asciidoc-full-navigation");
        final var corpus = Files.isDirectory(root) ? root : Path.of("src/test/resources/corpus/asciidoc-full-navigation");
        for (final var id : List.of("blocks-add-title-example-4", "blocks-assign-id-example-3", "tables-width-example-1",
                "blocks-collapsible-example-2", "lists-checklist-example-2")) {
            final var comparison = HtmlStructure.compare(Files.readString(corpus.resolve("golden/" + id + ".html")),
                    render(Files.readString(corpus.resolve("examples/" + id + ".adoc"))));
            assertEquals("MATCH", comparison.status().name(), id + ": " + comparison.detail());
        }
    }

    private static String paragraph(final String content) {
        return " <div class=\"paragraph\">\n <p>" + content + "</p>\n </div>\n";
    }

    private static String list(final String... items) {
        final var result = new StringBuilder(" <div class=\"ulist checklist\">\n <ul class=\"checklist\">\n");
        for (final var item : items) {
            result.append("  <li>\n   <p>").append(item).append("</p>\n  </li>\n");
        }
        return result.append(" </ul>\n </div>\n").toString();
    }

    private static String table(final String style, final String first, final String second) {
        return " <table class=\"tableblock frame-all grid-all\"" + style + ">\n<colgroup>\n" +
                "<col style=\"width: 50%;\">\n<col style=\"width: 50%;\">\n</colgroup>\n<tbody>\n<tr>\n" +
                "<td class=\"tableblock halign-left valign-top\"><p class=\"tableblock\">" + first + "</p></td>\n" +
                "<td class=\"tableblock halign-left valign-top\"><p class=\"tableblock\">" + second + "</p></td>\n" +
                "</tr>\n</tbody>\n</table>\n";
    }

    private static String ordinaryTable() {
        return " <table class=\"tableblock frame-all grid-all stretch\">\n  <colgroup>\n" +
                "   <col style=\"width: 50%;\">\n   <col style=\"width: 50%;\">\n  </colgroup>\n  <tbody>\n   <tr>\n" +
                "    <td class=\"tableblock halign-left valign-top\"><p class=\"tableblock\">A</p></td>\n" +
                "    <td class=\"tableblock halign-left valign-top\"><p class=\"tableblock\">B</p></td>\n" +
                "   </tr>\n  </tbody>\n </table>\n";
    }

    private static Text text(final String value) {
        return new Text(List.of(), value, Map.of());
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
