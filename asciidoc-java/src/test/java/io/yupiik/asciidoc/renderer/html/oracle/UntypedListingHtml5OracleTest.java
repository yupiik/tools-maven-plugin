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

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Classification contracts checked independently with Ruby Asciidoctor 2.0.26,
 * html5 secure fragments, before recording these expectations.
 */
public final class UntypedListingHtml5OracleTest {
    @Test
    public void bareListingDoesNotBecomeLiteralOrSource() throws Exception {
        final var html = dom(render("----\n<sample>\n----"));
        assertEquals("1", value(html, "count(/root/div[@class='listingblock']/div[@class='content']/pre[text()='<sample>'])"));
        assertEquals("0", value(html, "count(//code | //pre/@class | //div[@class='literalblock'])"));
    }
    @Test
    public void bareListingRetainsItsTitleIdRoleAndNowrap() throws Exception {
        final var html = dom(render(".Commands\n[id=commands,role=accent,options=nowrap]\n----\n<sample>\n----"));
        assertEquals("1", value(html, "count(/root/div[@class='listingblock accent'][@id='commands'])"));
        assertEquals("Commands", value(html, "string(/root/div/div[@class='title'])"));
        assertEquals("1", value(html, "count(/root/div/div[@class='content']/pre[@class='nowrap'][text()='<sample>'])"));
        assertEquals("0", value(html, "count(//code | //pre/@id | //div[@class='content']/@id)"));
    }

    @Test
    public void literalOriginsAndExplicitLiteralStyleStayLiteral() throws Exception {
        for (final var source : List.of("....\n<sample>\n....", " <sample>",
                "[literal]\n----\n<sample>\n----", "[literal]\n....\n<sample>\n....", "[]\n....\n<sample>\n....")) {
            final var html = dom(render(source));
            assertEquals("1", value(html, "count(/root/div[@class='literalblock']/div[@class='content']/pre)"), source);
            assertEquals("0", value(html, "count(//code | //div[@class='listingblock'])"), source);
        }
        final var listing = dom(render("[listing]\n....\n<sample>\n...."));
        assertEquals("1", value(listing, "count(/root/div[@class='listingblock']/div/pre[text()='<sample>'])"));
        final var custom = dom(render("[custom,role=accent]\n....\n<sample>\n...."));
        assertEquals("1", value(custom, "count(/root/div[@class='literalblock accent']/div/pre[text()='<sample>'])"));
    }

    @Test
    public void retainedCommentsMetadataSelectsBareListingWithoutInventedMetadata() throws Exception {
        final var html = dom(render(resource("/conformance/reference/pr280-comments-metadata.adoc")));
        assertEquals("1", value(html, "count(/root/div[@class='listingblock']/div/pre[text()='<project/>'])"));
        assertEquals("0", value(html, "count(//code | //div[@class='literalblock'] | //div[@class='title'] | //@id | //div[@class='listingblock primary'])"));
        assertEquals("2", value(html, "count(/root/div[@class='ulist'])"));
        assertEquals("1", value(html, "count(/root/div[@class='ulist'][2]//li/p[text()='Sibling'])"));
    }

    @Test
    public void retainedDiagramPreservesSourceStyleWithoutInventingALanguage() throws Exception {
        final var html = dom(render(resource("/corpus/tools/tools-diagram.adoc")));
        assertEquals("1", value(html, "count(/root/div[@class='listingblock']/div/pre[@class='highlight']/code)"));
        assertEquals("0", value(html, "count(//code/@data-lang | //code/@class)"));
        assertEquals("0", value(html, "count(//div[@class='literalblock'])"));
        assertEquals("For example:", value(html, "string(/root/div[@class='paragraph']/p)"));
        assertTrue(value(html, "string(/root/div[@class='listingblock']/div/pre)").endsWith("[Blue Box]: {\"fill\":\"#ccccff\"}"));
    }

    @Test
    public void manualModelsKeepSourceLiteralAndInlineDistinctions() throws Exception {
        final var codeOptions = Map.of("", "source");
        final var source = dom(render(new Code("<sample>\n", codeOptions, false, List.of())));
        assertEquals("1", value(source, "count(/root/div[@class='listingblock']/div/pre[@class='highlight']/code[text()='<sample>'])"));
        final var literalOptions = Map.of("role", "accent");
        final var literal = dom(render(new Listing("<sample>", literalOptions)));
        assertEquals("1", value(literal, "count(/root/div[@class='literalblock accent']/div/pre[text()='<sample>'])"));
        assertEquals(Map.of("role", "accent"), literalOptions);
        assertEquals("<code>&lt;sample&gt;</code>", render(new Code("<sample>", Map.of(), true, List.of())));
        final var bare = dom(render(new Code("<sample>\n", Map.of(), false, List.of())));
        assertEquals("1", value(bare, "count(/root/div[@class='listingblock']/div/pre[text()='<sample>'])"));
        assertEquals(" <div class=\"listingblock\">\n <div class=\"content\">\n <pre>code</pre>\n </div>\n </div>\n",
                render(new Code("code\n", Map.of(), false, List.of())));
        final var explicitLiteral = dom(render(new Code("<sample>", Map.of("", "literal"), false, List.of())));
        assertEquals("1", value(explicitLiteral, "count(/root/div[@class='literalblock']/div/pre[text()='<sample>'])"));
        final var blankLiteral = dom(render(new Listing("<sample>", Map.of("", ""))));
        assertEquals("1", value(blankLiteral, "count(/root/div[@class='literalblock']/div/pre[text()='<sample>'])"));
        final var listingSource = dom(render(new Listing("<sample>", codeOptions)));
        assertEquals("1", value(listingSource, "count(/root/div[@class='listingblock']/div/pre[@class='highlight']/code[text()='<sample>'])"));
    }

    @Test
    public void tableBlockClassificationDoesNotChangeInlineCellContent() throws Exception {
        final var html = dom(render("[cols=\"l,m,a\"]\n|===\n|<literal>\n|<mono>\n|\n----\n<sample>\n----\n|==="));
        assertEquals("1", value(html, "count(//td[2]/p[@class='tableblock']/code[text()='<mono>'])"));
        assertEquals("0", value(html, "count(//td[position()<3]//div[@class='listingblock'])"));
        assertEquals("1", value(html, "count(//td[3]/div[@class='content']/div[@class='listingblock']/div/pre[text()='<sample>'])"));
        final var literal = dom(render("[cols=\"a\"]\n|===\n|\n....\n<sample>\n....\n|==="));
        assertEquals("1", value(literal, "count(//td/div[@class='content']/div[@class='literalblock']/div/pre[text()='<sample>'])"));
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

    private static String resource(final String name) throws Exception {
        try (final var stream = UntypedListingHtml5OracleTest.class.getResourceAsStream(name)) {
            if (stream == null) {
                throw new IllegalArgumentException(name);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Document dom(final String html) throws Exception {
        final var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(new InputSource(new StringReader("<root>" + html.replace("%;\">", "%;\"/>") + "</root>")));
    }

    private static String value(final Document html, final String xpath) throws Exception {
        return XPathFactory.newInstance().newXPath().evaluate(xpath, html);
    }
}
