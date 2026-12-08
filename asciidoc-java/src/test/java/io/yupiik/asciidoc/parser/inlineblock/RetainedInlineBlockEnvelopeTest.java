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
package io.yupiik.asciidoc.parser.inlineblock;

import io.yupiik.asciidoc.conformance.reference.FixtureSet;
import io.yupiik.asciidoc.conformance.structure.HtmlStructure;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Envelope ownership observed with Ruby 2.0.26 and pinned AsciiDoc.py 10.2.1 before this correction. */
class RetainedInlineBlockEnvelopeTest {
    @Test
    void retainedAnchorTableUsesParagraphIdNotLinkId() {
        assertRetainedFixture("pr268-anchor-table");
    }

    @Test
    void retainedFirstItemHasNoTrailingTextChildAfterLinkParagraph() {
        assertRetainedFixture("pr264-first-item");
    }

    @Test
    void titleBelongsToParagraphForSingleLinkCodeAndInlineImage() {
        for (final var source : List.of("https://example.org[Example]", "`code`", "image:example.png[Example]")) {
            final var document = new Parser().parse(".Title\n" + source, new Parser.ParserContext(null));
            final var paragraph = assertInstanceOf(Paragraph.class, document.body().children().get(0));
            assertEquals(Map.of("title", "Title"), paragraph.options());
            assertEquals(1, paragraph.children().size());
            final var child = paragraph.children().get(0);
            final String content;
            if (child instanceof Link link) {
                assertFalse(link.options().containsKey("title"));
                content = "<a href=\"https://example.org\">Example</a>";
            } else if (child instanceof Code code) {
                assertTrue(code.inline());
                assertFalse(code.options().containsKey("title"));
                content = "<code>code</code>";
            } else {
                final var image = assertInstanceOf(Macro.class, child);
                assertTrue(image.inline());
                assertEquals("image", image.name());
                assertFalse(image.options().containsKey("title"));
                content = "<span class=\"image\"><img src=\"example.png\" alt=\"Example\"></span>";
            }
            final var renderer = renderer();
            renderer.visit(document);
            assertStructure("<div class=\"paragraph\"><div class=\"title\">Title</div><p>" + content + "</p></div>", renderer.result());
        }
    }

    @Test
    void metadataEnvelopeSurvivesSingleBlockAndMultipleBlockProjection() {
        for (final var suffix : List.of("", "\n\nafter", "\n|===\n|cell\n|===")) {
            final var document = new Parser().parse("[[anchor]]\nhttps://example.org[Example]" + suffix, new Parser.ParserContext(null));
            final var paragraph = assertInstanceOf(Paragraph.class, document.body().children().get(0));
            assertEquals("anchor", paragraph.options().get("id"));
            final var link = assertInstanceOf(Link.class, paragraph.children().get(0));
            assertFalse(link.options().containsKey("id"));
        }
    }

    @Test
    void sourceCallbackReportsTheRetainedParagraphWithItsPhysicalMetadata() {
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var reader = new Reader(List.of("[[anchor]]", "https://example.org[Example]", "|===", "|cell", "|==="), null, spans::put);
        final var body = new Parser().parseBody(reader, null, new HashMap<>());
        final var paragraph = assertInstanceOf(Paragraph.class, body.children().get(0));
        final var span = spans.get(paragraph);
        assertEquals(2, span.startLine());
        assertEquals(2, span.endLine());
        assertEquals("https://example.org[Example]", span.source());
    }

    @Test
    void blockRoleAndInlineLinkRoleHaveSeparateOwners() {
        final var document = new Parser().parse("[.block]\nhttps://example.org[Example,role=inline]", new Parser.ParserContext(null));
        final var paragraph = assertInstanceOf(Paragraph.class, document.body().children().get(0));
        assertEquals("block", paragraph.options().get("role"));
        assertEquals("inline", assertInstanceOf(Link.class, paragraph.children().get(0)).options().get("role"));
        final var renderer = renderer();
        renderer.visit(document);
        assertStructure("<div class=\"paragraph block\"><p><a href=\"https://example.org\" class=\"inline\">Example</a></p></div>", renderer.result());
    }

    @Test
    void inlineRoleDoesNotBecomeABlockEnvelope() {
        final var renderer = renderer();
        renderer.visit(new Parser().parse("before [.inline]#https://example.org[Example]# after", new Parser.ParserContext(null)));
        assertStructure("<div class=\"paragraph\"><p>before <span class=\"inline\"><a href=\"https://example.org\">Example</a></span> after</p></div>", renderer.result());
    }

    @Test
    void metadataFreePublicAstAndManualInlineVisitorsStayCompact() {
        assertInstanceOf(Link.class, new Parser().parse("https://example.org[Example]", new Parser.ParserContext(null)).body().children().get(0));
        assertInstanceOf(Code.class, new Parser().parse("`code`", new Parser.ParserContext(null)).body().children().get(0));
        assertInstanceOf(Macro.class, new Parser().parse("image:example.png[Example]", new Parser.ParserContext(null)).body().children().get(0));
        final var renderer = renderer();
        renderer.visitLink(new Link("https://example.org", new Text(List.of(), "Example", Map.of()), Map.of("id", "inline")));
        assertEquals(" <a href=\"https://example.org\" id=\"inline\">Example</a>\n", renderer.result());
        final var macroRenderer = renderer();
        macroRenderer.visitMacro(new Macro("pass", "<b>raw</b>", Map.of(), true));
        assertEquals("<b>raw</b>", macroRenderer.result());
        final var imageRenderer = renderer();
        imageRenderer.visitMacro(new Macro("image", "example.png", Map.of("", "Example"), true));
        assertEquals(" <span class=\"image\"><img src=\"example.png\" alt=\"Example\"></span>\n", imageRenderer.result());
    }

    @Test
    void parsedStandalonePassStillOwnsItsParagraph() {
        final var document = new Parser().parse("pass:[<b>raw</b>]", new Parser.ParserContext(null));
        assertInstanceOf(Paragraph.class, document.body().children().get(0));
        final var renderer = renderer();
        renderer.visit(document);
        assertStructure("<div class=\"paragraph\"><p><b>raw</b></p></div>", renderer.result());
    }

    @Test
    void listLinksInsideAnExplicitParagraphDoNotCreateNestedParagraphs() {
        final var document = new Parser().parse("* before https://example.org[Example] after\n* https://example.org[Example]", new Parser.ParserContext(null));
        final var renderer = renderer();
        renderer.visit(document);
        assertStructure("<div class=\"ulist\"><ul><li><p>before <a href=\"https://example.org\">Example</a> after</p></li>\n<li><p><a href=\"https://example.org\">Example</a></p>\n</li></ul></div>", renderer.result());
    }

    private void assertRetainedFixture(final String id) {
        final var fixture = FixtureSet.load("conformance/reference").stream().filter(it -> id.equals(it.id())).findFirst().orElseThrow();
        fixture.verifyIntegrity();
        assertStructure(fixture.expected(), fixture.candidate());
    }

    private void assertStructure(final String expected, final String actual) {
        final var comparison = HtmlStructure.compare(expected, actual);
        assertEquals(HtmlStructure.Status.MATCH, comparison.status(), comparison.detail() + "\n" + actual);
    }

    private AsciidoctorLikeHtmlRenderer renderer() {
        return new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
    }
}
