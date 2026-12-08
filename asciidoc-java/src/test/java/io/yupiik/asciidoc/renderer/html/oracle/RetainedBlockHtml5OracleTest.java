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
package io.yupiik.asciidoc.renderer.html.oracle;

import io.yupiik.asciidoc.model.Quote;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;
import java.io.StringReader;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Observable HTML5 contracts independently checked with Ruby Asciidoctor 2.0.26,
 * secure fragments, for these identical inputs. No source reconstruction or Ruby runtime is needed here.
 */
public final class RetainedBlockHtml5OracleTest {
    private static final String SIDEBAR_PARAGRAPH = ".Small sidebar\n[sidebar]\nInside.";
    private static final String NOTE_PARAGRAPH = "[NOTE]\nRemember.";
    private static final String LISTING_PARAGRAPH = "[listing]\nsudo install asciidoc";
    private static final String OPEN = "[role=accent]\n--\nInside.\n--";
    private static final String EXAMPLE = ".A sample\n====\nInside.\n====";
    private static final String SIDEBAR = ".A sidebar\n[sidebar,role=accent]\n****\nInside.\n****";
    private static final String QUOTE = ".A quote\n[quote, Ada, Notes]\n____\nQuoted.\n____";
    private static final String VERSE = ".A verse\n[verse, Ada, Notes]\n____\nOne line.\n____";
    private static final String PARAGRAPH = "[id=intro,role=lead]\nLead.";
    private static final String STYLED = "[.lead]\n*Bold.*";
    private static final String BREAK = "Before.\n\n<<<\n\nAfter.";
    private static final String ORDERED = ". One\n. Two";
    private static final String UNNUMBERED = "= Numbering\n:sectnums:\n:toc:\n\n== One\n\nFirst.\n\n[unnumbered]\n== Break\n\nMiddle.\n\n== Two\n\nLast.";
    private static final String ADMONITION = ".Remember\n[NOTE]\n====\nFirst.\n\nSecond.\n====\n\nNOTE: Inline.";
    private static final String MANUAL_VERSE = "[verse]\n____\nFirst\nSecond\n____";
    private static final String SECTIONS = "= Sections\n:sectnums:\n:sectnumlevels: 1\n:toc:\n\n== First\n\n=== Child\n\nText.\n\n== Second\n\nLast.";

    @Test
    public void explicitRetainedParagraphStylesSelectBlockConverters() throws Exception {
        final var sidebar = dom(render(SIDEBAR_PARAGRAPH));
        assertEquals("Small sidebar", value(sidebar, "string(/root/div[@class='sidebarblock']/div/div[@class='title'])"));
        assertEquals("Inside.", value(sidebar, "normalize-space(/root/div/div/text()[last()])"));
        assertEquals("0", value(sidebar, "count(//div[@class='paragraph'])"));
        final var note = dom(render(NOTE_PARAGRAPH));
        assertEquals("Remember.", value(note, "normalize-space(/root/div[@class='admonitionblock note']/table/tr/td[@class='content'])"));
        final var listing = dom(render(LISTING_PARAGRAPH));
        assertEquals("sudo install asciidoc", value(listing, "string(/root/div[@class='listingblock']/div[@class='content']/pre)"));
    }

    @Test
    public void openBlockRetainsParagraphAndOuterRole() throws Exception {
        final var html = dom(render(OPEN));
        assertEquals("1", value(html, "count(/root/div[@class='openblock accent']/div[@class='content']/div[@class='paragraph']/p[text()='Inside.'])"));
        assertEquals("0", value(html, "count(//p/@class | //div[@class='content']/@id)"));
    }

    @Test
    public void captionedExampleAndSidebarKeepBlockContent() throws Exception {
        final var example = dom(render(EXAMPLE));
        assertEquals("Example 1. A sample", value(example, "string(/root/div/div[@class='title'])"));
        assertEquals("1", value(example, "count(/root/div/div[@class='content']/div[@class='paragraph']/p[text()='Inside.'])"));
        final var sidebar = dom(render(SIDEBAR));
        assertEquals("1", value(sidebar, "count(/root/div[@class='sidebarblock accent']/div[@class='content']/div[@class='title'][text()='A sidebar'])"));
        assertEquals("1", value(sidebar, "count(/root/div/div[@class='content']/div[@class='paragraph']/p[text()='Inside.'])"));
    }

    @Test
    public void quoteTextIsABlockParagraphButVerseIsNot() throws Exception {
        final var quote = dom(render(QUOTE));
        assertEquals("1", value(quote, "count(/root/div[@class='quoteblock']/blockquote/div[@class='paragraph']/p[text()='Quoted.'])"));
        assertEquals("A quote", value(quote, "string(/root/div/div[@class='title'])"));
        assertEquals("Notes", value(quote, "string(/root/div/div[@class='attribution']/cite)"));
        final var verse = dom(render(VERSE));
        assertEquals("One line.", value(verse, "string(/root/div[@class='verseblock']/pre[@class='content'])"));
        assertEquals("0", value(verse, "count(//pre//p | //pre//div)"));
        assertEquals("Notes", value(verse, "string(/root/div/div[@class='attribution']/cite)"));
    }

    @Test
    public void manualVerseKeepsRetainedNewlinesWithoutGeneratedPadding() {
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visitElement(new Quote(List.of(new Text(List.of(), "First\nSecond", Map.of())), Map.of("role", "verseblock")));
        assertEquals(" <div class=\"verseblock\">\n  <pre class=\"content\">First\nSecond</pre>\n </div>\n", renderer.result());
    }

    @Test
    public void standaloneTextMetadataBelongsToParagraphContainerOnly() throws Exception {
        final var html = dom(render(PARAGRAPH));
        assertEquals("1", value(html, "count(/root/div[@class='paragraph lead'][@id='intro']/p[text()='Lead.'])"));
        assertEquals("0", value(html, "count(//p/@class | //p/@id)"));
        final var styled = dom(render(STYLED));
        assertEquals("1", value(styled, "count(/root/div[@class='paragraph lead']/p/strong[text()='Bold.'])"));
        assertEquals("0", value(styled, "count(//strong/@class | //p/@class)"));
    }

    @Test
    public void pageBreakAndDefaultOrderedStyleHaveRubySemantics() throws Exception {
        final var page = dom(render(BREAK));
        assertEquals("1", value(page, "count(/root/div[@style='page-break-after: always;'])"));
        final var ordered = dom(render(ORDERED));
        assertEquals("2", value(ordered, "count(/root/div[@class='olist arabic']/ol[@class='arabic']/li/p)"));
    }

    @Test
    public void nestedSectionsHaveNoExtraBodyAndTocSharesNumberingDepth() throws Exception {
        final var html = dom(render(SECTIONS));
        assertEquals("2", value(html, "count(//div[@class='sectionbody'])"));
        assertEquals("0", value(html, "count(//div[@class='sect2']/div[@class='sectionbody'])"));
        assertEquals("1. First", value(html, "string(//h2[@id='_first'])"));
        assertEquals("2. Second", value(html, "string(//h2[@id='_second'])"));
        assertEquals("Child", value(html, "string(//h3[@id='_child'])"));
        assertEquals("1. First", value(html, "string(//div[@id='toc']//a[@href='#_first'])"));
        assertEquals("Child", value(html, "string(//div[@id='toc']//a[@href='#_child'])"));
    }

    @Test
    public void unnumberedSectionDoesNotConsumeANumberInHeadingsOrToc() throws Exception {
        final var html = dom(render(UNNUMBERED));
        assertEquals("Break", value(html, "string(//h2[@id='_break'])"));
        assertEquals("2. Two", value(html, "string(//h2[@id='_two'])"));
        assertEquals("Break", value(html, "string(//div[@id='toc']//a[@href='#_break'])"));
        assertEquals("2. Two", value(html, "string(//div[@id='toc']//a[@href='#_two'])"));
        assertEquals("3", value(html, "count(/root/div[@class='sect1'])"));
    }

    @Test
    public void retainedAdmonitionGroupsStayBlocksAndInlineNoteStaysInline() throws Exception {
        final var html = dom(render(ADMONITION));
        assertEquals("2", value(html, "count(/root/div[@class='admonitionblock note'])"));
        assertEquals("2", value(html, "count(/root/div[1]/table/tr/td[@class='content']/div[@class='paragraph']/p)"));
        assertEquals("Remember", value(html, "string(/root/div[1]/table/tr/td[@class='content']/div[@class='title'])"));
        assertEquals("Inline.", value(html, "normalize-space(/root/div[2]/table/tr/td[@class='content'])"));
        assertEquals("0", value(html, "count(/root/div[2]/table/tr/td[@class='content']/div)"));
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

    private static Document dom(final String html) throws Exception {
        final var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(new InputSource(new StringReader("<root>" + html.replace("<br>", "<br/>") + "</root>")));
    }

    private static String value(final Document html, final String xpath) throws Exception {
        return XPathFactory.newInstance().newXPath().evaluate(xpath, html);
    }
}
