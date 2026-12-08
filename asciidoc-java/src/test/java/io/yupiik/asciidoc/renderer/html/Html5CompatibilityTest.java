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
package io.yupiik.asciidoc.renderer.html;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.ConditionalBlock;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import org.junit.jupiter.api.Test;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;
import java.io.StringReader;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Selected DOM contracts checked against Ruby Asciidoctor 2.0.26 (installed gem), not whitespace-normalized goldens.
 * No Ruby process is required by these tests.
 */
class Html5CompatibilityTest {
    @Test
    void admonitionRowsAndTextBoundariesMatchRubyWithoutBrowserRepair() {
        final var html = render("NOTE: Hello", Map.of());
        assertTrue(html.contains("<table>\n     <tr>"), html);
        assertTrue(html.contains("<td class=\"content\">\nHello\n</td>"), html);
        assertFalse(html.contains("<tbody>"), html);
    }

    @Test
    void abstractBoundariesDoNotGenerateTrailingSpacesOrSiblingText() {
        assertEquals(" <div class=\"quoteblock abstract\">\n<blockquote>\nAbstract text\n</blockquote>\n</div>\n",
                render("[abstract]\nAbstract text", Map.of()));
    }

    @Test
    void inlineAnchorsDoNotInsertWordSeparators() {
        assertEquals(" <div class=\"paragraph\">\n <p>Before <a id=\"top\"></a>after</p>\n </div>\n",
                render("Before [[top]]after", Map.of()));
    }

    @Test
    void defaultParagraphBoundariesDoNotAddTextWhitespace() {
        // Ruby 2.0.26: <p>Visible</p> and <p>First</p>, not newlines inside the p.
        assertEquals(" <div class=\"paragraph\">\n <p>Visible</p>\n </div>\n",
                render("Visible", Map.of()));
        assertEquals(" <div class=\"ulist\">\n <ul>\n  <li>\n <p>First</p>\n  </li>\n </ul>\n </div>\n",
                render("* First", Map.of()));
    }

    @Test
    void defaultCellBoundariesAndAlignmentMatchRuby() {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
        renderer.visitElement(new Table(List.of(
                List.of(new Text(List.of(), "Head", Map.of()), new Text(List.of(), "", Map.of())),
                List.of(new Text(List.of(), "Body", Map.of()), new Text(List.of(), "Last", Map.of("valign", "bottom")))), Map.of("header-option", "")));
        assertEquals(" <table class=\"tableblock frame-all grid-all stretch\">\n" +
                "  <colgroup>\n   <col style=\"width: 50%;\">\n   <col style=\"width: 50%;\">\n  </colgroup>\n  <thead>\n   <tr>\n" +
                "    <th class=\"tableblock halign-left valign-top\">Head</th>\n" +
                "    <th class=\"tableblock halign-left valign-top\"></th>\n" +
                "   </tr>\n  </thead>\n  <tbody>\n   <tr>\n" +
                "    <td class=\"tableblock halign-left valign-top\"><p class=\"tableblock\">Body</p></td>\n" +
                "    <td class=\"tableblock halign-left valign-bottom\"><p class=\"tableblock\">Last</p></td>\n" +
                "   </tr>\n  </tbody>\n </table>\n", renderer.result());
    }

    @Test
    void cellParagraphBoundariesKeepSourceWhitespaceAndInlineStyles() {
        // Manual AST isolates renderer-owned whitespace from the baseline parser's line folding.
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
        final var first = new Paragraph(List.of(new Text(List.of(), "  First\nline ", Map.of()),
                new Text(List.of(Text.Style.BOLD), "bold", Map.of()), new Text(List.of(), " end  ", Map.of())), Map.of());
        final var second = new Paragraph(List.of(new Text(List.of(), "Second", Map.of())), Map.of());
        renderer.visitElement(new Table(List.of(List.of(new Paragraph(List.of(first, second), Map.of()))), Map.of("noheader-option", "")));
        final var html = renderer.result();
        assertTrue(html.contains("<td class=\"tableblock halign-left valign-top\"><p class=\"tableblock\">  First\nline <strong>bold</strong> end  </p>\n" +
                "<p class=\"tableblock\">Second</p></td>"), html);
    }

    @Test
    void manualStyledCellsKeepRoleSpansAndSubSuperscript() {
        // Same inline contracts as Ruby cellStyles in the integration evidence, without relying on
        // parser shape: Paragraph is also the public AST's styled inline container.
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration(Map.of()));
        final var cell = new Paragraph(List.of(
                new Paragraph(List.of(new Text(List.of(Text.Style.BOLD), "bold", Map.of())),
                        Map.of("MARK", "", "role", "red")),
                new Text(List.of(), " H", Map.of()),
                new Paragraph(List.of(new Text(List.of(), "2", Map.of())), Map.of("SUB", "")),
                new Text(List.of(), "O x", Map.of()),
                new Paragraph(List.of(new Text(List.of(), "2", Map.of())), Map.of("SUP", ""))), Map.of());
        renderer.visitElement(new Table(List.of(List.of(cell), List.of(cell)), Map.of()));
        final var html = renderer.result();
        final var inline = "<span class=\"red\"><strong>bold</strong></span> H<sub>2</sub>O x<sup>2</sup>";
        assertEquals(2, count(html, inline), html); // header and body, no dropped style containers
        assertFalse(html.contains("<mark"), html);
    }

    @Test
    void styledCellAsTheWholeCellIsNotUnwrapped() {
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration(Map.of()));
        final var cell = new Paragraph(List.of(new Text(List.of(Text.Style.BOLD), "bold", Map.of())),
                Map.of("MARK", "", "role", "red", "valign", "middle"));
        renderer.visitElement(new Table(List.of(List.of(cell), List.of(cell)), Map.of()));
        final var html = renderer.result();
        assertEquals(2, count(html, "<span class=\"red\"><strong>bold</strong></span>"), html);
        assertEquals(2, count(html, "valign-middle"), html);
        assertFalse(html.contains("<span class=\"red\" valign"), html);
    }

    @Test
    void manualConditionalIsTransparentToPreambleBoundaries() throws Exception {
        final var parsed = new Parser().parse("= Title\n\nIntro\n\n== Section\n\nBody",
                new Parser.ParserContext((ref, charset) -> Optional.empty()));
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration(Map.of()));
        renderer.visit(new Document(parsed.header(), new Body(List.of(
                new ConditionalBlock(ctx -> true, parsed.body().children(), Map.of())))));
        final var html = renderer.result();
        final var dom = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new InputSource(new StringReader("<root>" + html + "</root>")));
        final var xpath = XPathFactory.newInstance().newXPath();
        assertEquals("1", xpath.evaluate("count(/root/div[@id='preamble'])", dom));
        assertEquals("0", xpath.evaluate("count(//div[@id='preamble']//div[@class='sect1'])", dom));
        assertEquals("1", xpath.evaluate("count(/root/div[@class='sect1'])", dom));
    }

    @Test
    void tabSelectorsFindAdjacentBlocksAndTheirTitleContentWrappers() throws Exception {
        final var html = render("[.primary]\n.Java\n[source,java]\n----\nprint();\n----\n\n[.secondary]\n.Properties\n****\ncontent\n****", Map.of());
        // This fixture is XML-compatible HTML; XPath checks DOM relationships without a new dependency.
        final var dom = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new InputSource(new StringReader("<root>" + html + "</root>")));
        final var xpath = XPathFactory.newInstance().newXPath();
        assertEquals("Java", xpath.evaluate("//div[@class='listingblock primary']/div[@class='title']", dom));
        assertEquals("print();", xpath.evaluate("//div[@class='listingblock primary']/div[@class='content']/pre/code", dom).strip());
        assertEquals("Properties", xpath.evaluate("//div[@class='listingblock primary']/following-sibling::*[1][@class='sidebarblock secondary']/div[@class='content']/div[@class='title']", dom));
    }

    @Test
    void roleSpanAndBareMarkRemainDifferent() {
        final var html = render("[red]#word# [.underline]#*bold*# #highlight#", Map.of());
        assertTrue(html.contains("<span class=\"red\">word</span>"), html);
        assertTrue(html.contains("<span class=\"underline\"><strong>bold</strong></span>"), html);
        assertTrue(html.contains("<mark>highlight</mark>"), html);
    }

    @Test
    void rendererOnlyNowrapDoesNotTurnAMarkIntoARoleSpan() {
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration(Map.of()));
        renderer.visitElement(new Text(List.of(Text.Style.MARK), "word", Map.of("nowrap", "true")));
        assertEquals("<mark>word</mark>", renderer.result());
        final var title = render(".A #marked# title\n[source,java]\n----\ncode\n----", Map.of());
        assertTrue(title.contains("<div class=\"title\">A <mark>marked</mark> title</div>"), title);
    }

    @Test
    void tocAndHeadingsShareNumbersWithoutAdvancingEachOthersCounters() {
        final var html = render(":toc:\n:sectnums:\n:sectnumlevels: 1\n\n== One\n\n=== Child\n\n== Two", Map.of());
        assertTrue(html.contains("href=\"#_one\">1. One</a>"), html);
        assertTrue(html.contains("href=\"#_two\">2. Two</a>"), html);
        assertTrue(html.contains("id=\"_one\">1. One</h2>"), html);
        assertTrue(html.contains("id=\"_two\">2. Two</h2>"), html);
        assertTrue(html.contains("href=\"#_child\">Child</a>"), html);
        assertTrue(html.contains("id=\"_child\">Child</h3>"), html);
        assertFalse(html.contains("id=\"toctitle\" class=\"title\""), html); // only macro TOCs have this class in Ruby
    }

    @Test
    void numberingResetsAtEachParentAndCountsOnlyRenderedBranches() {
        final var html = render(":toc:\n:sectnums:\n\n== One\n\n=== Child\n\nifdef::absent[]\n== Hidden\nendif::[]\n\n== Two\n\n=== Other", Map.of());
        assertTrue(html.contains("href=\"#_child\">1.1. Child</a>"), html);
        assertTrue(html.contains("href=\"#_other\">2.1. Other</a>"), html);
        assertTrue(html.contains("id=\"_other\">2.1. Other</h3>"), html);
        assertFalse(html.contains("Hidden"), html);
    }

    @Test
    void macroTocIsOnlyAtMacroAndHonorsLevels() {
        final var html = render(":toc: macro\n\nBefore\n\ntoc::[levels=1]\n\n== One\n\n=== Two\n\nHello", Map.of());
        assertEquals(1, count(html, "id=\"toc\""), html);
        assertTrue(html.indexOf("Before") < html.indexOf("id=\"toc\""), html);
        assertTrue(html.contains("<div id=\"toctitle\" class=\"title\">Table of Contents</div>"), html);
        assertTrue(html.contains("href=\"#_one\""), html);
        assertFalse(html.contains("href=\"#_two\""), html);
    }

    @Test
    void tocMacroNeedsExplicitPlacementInCompatibilityMode() {
        assertFalse(render("Before\n\ntoc::[]\n\n== One", Map.of()).contains("id=\"toc\""));
        final var html = render(":toc:\n\nBefore\n\ntoc::[]\n\n== One", Map.of());
        assertEquals(1, count(html, "id=\"toc\""), html);
        assertTrue(html.indexOf("id=\"toc\"") < html.indexOf("Before"), html);
    }

    @Test
    void imageAdmonitionIconsUseIconsdirNotTheModeAsADirectory() {
        final var html = render("NOTE: Hello", Map.of("icons", "", "imagesdir", "assets"));
        assertTrue(html.contains("<img src=\"assets/icons/note.png\" alt=\"Note\">"), html);
        final var custom = render("TIP: Hello", Map.of("icons", "image", "iconsdir", "symbols", "icontype", "svg"));
        assertTrue(custom.contains("<img src=\"symbols/tip.svg\" alt=\"Tip\">"), custom);
    }

    @Test
    void fontAndTextAdmonitionCaptionsFollowRubyCapitalization() {
        final var text = render("WARNING: Hello", Map.of());
        assertTrue(text.contains("<div class=\"title\">Warning</div>"), text);
        final var font = render("NOTE: Hello", Map.of("icons", "font"));
        assertTrue(font.contains("<i class=\"fa icon-note\" title=\"Note\"></i>"), font);
        final var localized = render("NOTE: Hello", Map.of("note-caption", "Remember"));
        assertTrue(localized.contains("<div class=\"title\">Remember</div>"), localized);
    }

    @Test
    void tableCaptionsAreNumberedOnlyForTitledTablesAndTitlesAreInline() {
        final var html = render(".A *bold* title\n|===\n|a\n|===\n\n|===\n|b\n|===\n\n.Second\n|===\n|c\n|===", Map.of());
        assertTrue(html.contains("<caption class=\"title\">Table 1. A <strong>bold</strong> title</caption>"), html);
        assertTrue(html.contains("<caption class=\"title\">Table 2. Second</caption>"), html);
        assertEquals(2, count(html, "<caption"), html);
        assertFalse(html.contains("<div class=\"paragraph\">\n<caption"), html);
        final var unnumbered = render(".Title\n|===\n|a\n|===", Map.of("table-caption", ""));
        assertTrue(unnumbered.contains("<caption class=\"title\">Title</caption>"), unnumbered);
    }

    @Test
    void formattedTitlesDoNotRepeatAttributeSubstitution() {
        final var html = render(":name: Actual\n\n.My \\{name} *title*\n[source,java]\n----\ncode\n----", Map.of());
        assertTrue(html.contains("<div class=\"title\">My {name} <strong>title</strong></div>"), html);
    }

    @Test
    void blockTitlesAreFormatted() {
        final var source = ".A *bold* title\n[source,java]\n----\ncode\n----";
        assertTrue(render(source, Map.of()).contains("<div class=\"title\">A <strong>bold</strong> title</div>"));

    }

    @Test
    void manualBibliographyAnchorGetsItsVisibleLabel() {
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration(Map.of()));
        renderer.visitElement(new Text(List.of(), "", Map.of("bibliography", "", "id", "book", "reftext", "Custom Label")));
        assertTrue(renderer.result().contains("<a id=\"book\"></a>[Custom Label]"), renderer.result());
        final var parsed = render("[bibliography]\n* [[[book]]] Author", Map.of());
        assertTrue(parsed.contains("<a id=\"book\"></a>[book]"), parsed);
    }

    @Test
    void tocUsesNestedCustomizationHookAndSharedSibling() {
        final var nestedCalls = new AtomicInteger();
        final var sibling = new VisitorSibling() {
            @Override
            public String sectionId(final Map<String, String> options, final Element title,
                                    final ConditionalBlock.Context context) {
                return "custom-id";
            }
        };
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration(Map.of("toc", "")), sibling) {
            @Override
            protected AsciidoctorLikeHtmlRenderer nested() {
                nestedCalls.incrementAndGet();
                return super.nested();
            }
        };
        renderer.visit(new Parser().parse("== Heading", new Parser.ParserContext((ref, charset) -> Optional.empty())));
        assertTrue(renderer.result().contains("href=\"#custom-id\""), renderer.result());
        assertTrue(renderer.result().contains("id=\"custom-id\""), renderer.result());
        assertEquals(2, nestedCalls.get()); // title in the TOC and title in the body
    }

    private String render(final String source, final Map<String, String> attributes) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration(attributes));
        renderer.visit(new Parser().parse(source, new Parser.ParserContext((ref, charset) -> Optional.empty())));
        return renderer.result();
    }

    private AsciidoctorLikeHtmlRenderer.Configuration configuration(final Map<String, String> attributes) {
        final var all = new HashMap<>(attributes);
        all.put("noheader", "true");
        return new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(all);
    }

    private int count(final String text, final String token) {
        int count = 0;
        for (int at = text.indexOf(token); at >= 0; at = text.indexOf(token, at + token.length())) {
            count++;
        }
        return count;
    }
}
