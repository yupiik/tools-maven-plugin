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
package io.yupiik.asciidoc.parser.paragraphcompat;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.model.OpenBlock;
import io.yupiik.asciidoc.model.Quote;
import io.yupiik.asciidoc.model.Admonition;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.block.CalloutParser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.IdentityHashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

class PhysicalParagraphLinesTest {
    @Test
    void asciidocCellsKeepTheirBlockParagraphEnvelope() {
        for (final var source : List.of("[cols=a]\n|===\n|text\n|===", "|===\na|text\n|===")) {
            final var rendered = html(source);
            assertTrue(rendered.contains("<div class=\"content\">\n"), rendered);
            assertTrue(rendered.contains("<div class=\"paragraph\">"), rendered);
            assertTrue(rendered.contains("<p>text</p>"), rendered);
        }
    }

    @Test
    void richMonospaceCellsRetainInlineMarkupInsideCode() {
        final var rendered = html("[cols=m,options=noheader]\n|===\n|*bold*\n\n_italic_\n|===");
        assertTrue(rendered.contains("<p class=\"tableblock\"><code><strong>bold</strong></code></p>"), rendered);
        assertTrue(rendered.contains("<p class=\"tableblock\"><code><em>italic</em></code></p>"), rendered);
    }

    @Test
    void plainCellFastPathsStillRunNormalReplacements() {
        final var plain = html("|===\n|It's ...\n|===");
        assertTrue(plain.contains("It&rsquo;s &hellip;&#8203;"), plain);
        final var monospace = html("[cols=m]\n|===\n|It's ...\n|===");
        assertTrue(monospace.contains("It&rsquo;s &hellip;&#8203;"), monospace);
        final var literal = html("[cols=l]\n|===\n|It's ...\n|===");
        assertTrue(literal.contains("It's ..."), literal);
    }

    @Test
    void xmlCalloutOriginsDoNotChangeTheMarkerFreeCodeContract() {
        final var document = new Parser().parse("[source,xml]\n----\n<a/> <!--1--> <2>\n----\n<1> one\n<2> two", new Parser.ParserContext(null));
        final var code = assertInstanceOf(Code.class, document.body().children().get(0));
        assertEquals("<a/>\n", code.value());
        final var references = assertInstanceOf(CalloutParser.MarkerList.class, code.lineCallOuts().get(0));
        assertEquals(2, references.size());
        assertTrue(references.xml(0));
        assertFalse(references.xml(1));
        assertEquals(List.copyOf(references), references);
        final var plain = html("[source,xml]\n----\n<a/> <!--1-->\n----\n<1> one");
        assertTrue(plain.contains("&lt;a/&gt; &lt;!--<b class=\"conum\">(1)</b>--&gt;"), plain);
        final var font = html(":icons: font\n\n[source,xml]\n----\n<a/> <!--1-->\n----\n<1> one");
        assertFalse(font.contains("&lt;!--"), font);
    }

    @Test
    void omittedStyleRetainsThePositionalSourceLanguage() {
        final var document = new Parser().parse("[,ruby]\n----\nputs 'hello'\n----", new Parser.ParserContext(null));
        assertEquals("ruby", assertInstanceOf(Code.class, document.body().children().get(0)).options().get("language"));
        assertTrue(html("[,ruby]\n----\nputs 'hello'\n----").contains("<pre class=\"highlight\"><code class=\"language-ruby\""));
        final var named = new Parser().parse("[opts=ruby]\n----\nx\n----", new Parser.ParserContext(null));
        assertEquals(null, assertInstanceOf(Code.class, named.body().children().get(0)).options().get("language"));
    }

    @Test
    void wrappedListPrincipalTextDiscardsContinuationIndentOnly() {
        assertTrue(html("* first\n  second\n  third").contains("<p>first\nsecond\nthird</p>"));
        assertTrue(html("* first\n+\n  literal\n  continued").contains("<pre>literal\ncontinued</pre>"));
    }

    @Test
    void nestedExampleFencesUseExactRunLength() {
        final var source = "====\nbefore\n\n.Inner\n======\ninside\n======\n\nafter\n====\n\noutside";
        final var document = new Parser().parse(source, new Parser.ParserContext(null));
        assertEquals(2, document.body().children().size());
        final var outer = assertInstanceOf(OpenBlock.class, document.body().children().get(0));
        assertEquals(3, outer.children().size());
        final var inner = assertInstanceOf(OpenBlock.class, outer.children().get(1));
        assertEquals("Inner", inner.options().get("title"));
        assertEquals("inside", assertInstanceOf(Text.class, inner.children().get(0)).value());
        assertEquals("outside", assertInstanceOf(Text.class, document.body().children().get(1)).value());
    }

    @Test
    void longSidebarAndQuoteFencesDoNotConsumeFollowingBlocks() {
        for (final var fence : List.of("******", "______")) {
            final var document = new Parser().parse(fence + "\ninside\n" + fence + "\n\noutside", new Parser.ParserContext(null));
            assertEquals(2, document.body().children().size());
            assertTrue(document.body().children().get(0) instanceof OpenBlock || document.body().children().get(0) instanceof Quote);
            assertEquals("outside", assertInstanceOf(Text.class, document.body().children().get(1)).value());
        }
    }

    @Test
    void longAdmonitionFenceClosesOnItsOwnRunLength() {
        final var document = new Parser().parse("[NOTE]\n======\ninside\n======\n\noutside", new Parser.ParserContext(null));
        assertEquals(2, document.body().children().size());
        assertInstanceOf(Admonition.class, document.body().children().get(0));
        assertEquals("outside", assertInstanceOf(Text.class, document.body().children().get(1)).value());
    }

    @Test
    void spacedMarkdownThematicBreaksAreNotLists() {
        for (final var source : List.of("- - -", "* * *", "_ _ _", "-  -  -")) {
            assertTrue(html(source).contains("<hr>"), source);
        }
        assertTrue(html("- - - -").contains("<ul>"));
        assertTrue(html("' ' '").contains("<p>' ' '</p>"));
    }

    @Test
    void emptyDescriptionPrincipalCanContainABlankSeparatedList() {
        final var document = new Parser().parse("Dairy::\n\n  * Milk\n  * Eggs\n\nBakery::\n\n  * Bread", new Parser.ParserContext(null));
        assertEquals(1, document.body().children().size());
        final var description = assertInstanceOf(DescriptionList.class, document.body().children().get(0));
        assertEquals(2, description.children().size());
        final var values = description.children().values().stream().toList();
        assertEquals(2, assertInstanceOf(UnOrderedList.class, values.get(0)).children().size());
        assertEquals(1, assertInstanceOf(UnOrderedList.class, values.get(1)).children().size());
    }

    @Test
    void plainLinesRetainTheirPhysicalLineFeeds() {
        final var document = new Parser().parse("first\nsecond\nthird", new Parser.ParserContext(null));
        assertEquals("first\nsecond\nthird", assertInstanceOf(Text.class, document.body().children().get(0)).value());
        assertTrue(html("first\nsecond\nthird").contains("<p>first\nsecond\nthird</p>"));
    }

    @Test
    void linksAndFormattingRetainLineBoundaries() {
        assertTrue(html("first\nhttps://x.test[X]\n*third*").contains(
                "<p>first\n<a href=\"https://x.test\">X</a>\n<strong>third</strong></p>"));
    }

    @Test
    void wrappedSpansRetainLineFeedsAndIndentation() {
        assertTrue(html("*bold\n  continued*").contains("<strong>bold\n  continued</strong>"));
        assertTrue(html("`code\ncontinued`").contains("<code>code\ncontinued</code>"));
    }

    @Test
    void lineCommentsDoNotLeaveEmptyPhysicalLines() {
        assertTrue(html("first\n// comment\nsecond").contains("<p>first\nsecond</p>"));
    }

    @Test
    void explicitHardbreaksDoNotGainAnExtraSoftBreak() {
        assertTrue(html("first +\nsecond\nthird").contains("<p>first<br>\nsecond\nthird</p>"));
    }

    @Test
    void nestedBlockParagraphsRetainTheirLines() {
        for (final var fence : List.of("--", "====", "****", "____")) {
            final var rendered = html(fence + "\nfirst\nsecond\n" + fence);
            assertTrue(rendered.contains("<p>first\nsecond</p>"), rendered);
        }
    }

    @Test
    void physicalSourceCoordinatesRemainUnchanged() {
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var body = new Parser().parseBody(new Reader(List.of("first", "second", "", "third"), null, spans::put), null);
        final var first = body.children().get(0);
        assertEquals("first\nsecond", assertInstanceOf(Text.class, first).value());
        assertEquals(1, spans.get(first).startLine());
        assertEquals(2, spans.get(first).endLine());
        assertEquals("first\nsecond", spans.get(first).source());
        assertEquals(4, spans.get(body.children().get(1)).startLine());
    }

    private String html(final String source) {
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visit(new Parser().parse(source, new Parser.ParserContext(null)));
        return renderer.result();
    }
}
