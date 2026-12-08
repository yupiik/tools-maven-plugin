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
package io.yupiik.asciidoc.parser.githubblockcompositions;

import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Physical inputs and independent Ruby 2.0.26 evidence: .yca/outputs/issue142-block-compositions. */
class Issue142BlockCompositionsTest {
    private static final String DESCRIPTION = "A:: first\n+\nattached\n\nB:: second";
    private static final Parser.ParserContext CONTEXT = new Parser.ParserContext(null);

    @Test
    void exact047DescriptionContinuationAndBlankKeepOneListWithSeparateParagraphs() {
        final var document = parse(DESCRIPTION);
        assertEquals(1, document.body().children().size());
        final var list = assertInstanceOf(DescriptionList.class, document.body().children().get(0));
        assertEquals(List.of(text("A"), text("B")), List.copyOf(list.children().keySet()));
        assertEquals(new Paragraph(List.of(paragraph("first"), paragraph("attached")), Map.of()),
                list.children().get(text("A")));
        assertEquals(text("second"), list.children().get(text("B")));
        final var html = html(document);
        assertEquals(1, html.split("<dl>", -1).length - 1, html);
        assertTrue(html.contains("<p>first</p>"), html);
        assertTrue(html.contains("<p>attached</p>"), html);
        assertTrue(html.contains("<p>second</p>"), html);
        assertFalse(html.contains("first +"), html);
        assertTrue(html.indexOf("<p>attached</p>") < html.indexOf("<dt class=\"hdlist1\">B</dt>"), html);
    }

    @Test
    void exact047CallbacksKeepPhysicalDescriptionAndAttachmentOrigins() {
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var body = new Parser().parseBody(new Reader(DESCRIPTION.lines().toList(), null, spans::put), null);
        final var list = assertInstanceOf(DescriptionList.class, body.children().get(0));
        final var first = assertInstanceOf(Paragraph.class, list.children().get(text("A")));
        final var initial = spans.get(first.children().get(0));
        final var attached = spans.get(first.children().get(1));
        assertEquals(1, initial.startLine());
        assertEquals(1, initial.endLine());
        assertEquals("first", initial.source());
        assertEquals(3, attached.startLine());
        assertEquals(3, attached.endLine());
        assertEquals("attached", attached.source());
        assertEquals(1, spans.get(list).startLine());
        assertEquals(5, spans.get(list).endLine());
        assertEquals(DESCRIPTION, spans.get(list).source());
    }

    @Test
    void exact050TitledHardBreakIsOneParagraphInAstHtmlAndMarkdown() {
        final var document = parse(".Title\nLine one +\nLine two");
        assertEquals(List.of(new Paragraph(List.of(text("Line one"), new LineBreak(), text("Line two")),
                Map.of("title", "Title"))), document.body().children());
        final var html = html(document);
        assertTrue(html.contains("<div class=\"title\">Title</div>"), html);
        assertTrue(html.contains("<p>Line one<br>\nLine two</p>"), html);
        assertEquals(1, html.split("<p>", -1).length - 1, html);
        final var markdown = new GithubFlavoredMarkdownRenderer();
        markdown.visit(document);
        assertEquals("**Title**\n\nLine one\\\nLine two", markdown.result().strip());
    }

    @Test
    void exact060DashThenDoubleStarIsNestedNotFoldedText() {
        assertMixedList("- one\n** nested");
    }

    @Test
    void exact060StarThenDashIsNestedNotFoldedText() {
        assertMixedList("* one\n- nested");
    }

    private void assertMixedList(final String source) {
        final var document = parse(source);
        assertEquals(List.of(new UnOrderedList(List.of(new Paragraph(List.of(text("one"),
                new UnOrderedList(List.of(text("nested")), Map.of())), Map.of())), Map.of())),
                document.body().children());
        final var html = html(document);
        assertEquals(2, html.split("<ul>", -1).length - 1, html);
        assertEquals(2, html.split("<li>", -1).length - 1, html);
        assertTrue(html.contains("<p>one</p>"), html);
        assertTrue(html.contains("<p>nested</p>"), html);
        assertTrue(html.lastIndexOf("</ul>") > html.lastIndexOf("</li>"), html);
        assertTrue(html.indexOf("<p>nested</p>") < html.indexOf("</li>"), html);
    }

    private Document parse(final String source) {
        return new Parser().parse(source, CONTEXT);
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private Paragraph paragraph(final String value) {
        return new Paragraph(List.of(text(value)), Map.of());
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visit(document);
        return renderer.result();
    }
}
