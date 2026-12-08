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
package io.yupiik.asciidoc.parser.astpolicy;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.OrderedList;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Quote;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/** Observable tree and HTML policy, reviewed against independent Ruby/Python source captures. */
class ReviewedAstPolicyTest {
    @Test
    void explicitHardBreakKeepsOneParagraphInTreeAndHtml() {
        final var body = new Parser().parseBody("Rubies are red, +\nTopazes are blue.", new Parser.ParserContext(null));
        assertEquals(List.of(new Paragraph(List.of(text("Rubies are red,"), new LineBreak(), text("Topazes are blue.")), Map.of())), body.children());
        assertEquals(" <div class=\"paragraph\">\n <p>Rubies are red,<br>\nTopazes are blue.</p>\n </div>\n", html(body.children()));
    }

    @Test
    void literalIndentationDoesNotApplyQuotesOrAttributes() {
        final var body = new Parser().parseBody(":marker: *\n\n not a list item\n\n *bold* text\n\n {marker} item", new Parser.ParserContext(null));
        assertEquals(List.of(new Listing("not a list item", Map.of()), new Listing("*bold* text", Map.of()), new Listing("{marker} item", Map.of())), body.children());
        assertEquals(literal("not a list item") + literal("*bold* text") + literal("{marker} item"), html(body.children()));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void repeatedDotMarkersAreRecognizedBeforeReplacementsWithoutInventedParents(final Parser.SyntaxProfile profile) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var styles = List.of("arabic", "loweralpha", "lowerroman", "upperalpha", "upperroman");
        final var types = List.of("", "a", "i", "A", "I");
        for (int depth = 1; depth <= 5; depth++) {
            final var style = styles.get(depth - 1);
            final var options = depth == 1 ? Map.<String, String>of() : Map.of("style", style);
            final var body = parser.parseBody(".".repeat(depth) + " foobar", new Parser.ParserContext(null));
            // Marker depth selects the style; a leading ... must not synthesize empty parent lists.
            assertEquals(List.of(new OrderedList(List.of(text("foobar")), options)), body.children());
            final var type = types.get(depth - 1);
            assertEquals(" <div class=\"olist " + style + "\">\n <ol class=\"" + style + "\"" +
                    (type.isEmpty() ? "" : " type=\"" + type + "\"") + ">\n  <li>\n <p>foobar</p>\n  </li>\n </ol>\n </div>\n", html(body.children()));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void establishedMarkerFamiliesStillDispatch(final Parser.SyntaxProfile profile) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var styles = Map.of("1.", "arabic", "a.", "loweralpha", "A.", "upperalpha", "i)", "lowerroman", "I)", "upperroman");
        styles.forEach((marker, style) -> assertEquals(List.of(new OrderedList(List.of(text("item")), Map.of("style", style))),
                parser.parseBody(marker + " item", new Parser.ParserContext(null)).children()));
    }

    @Test
    void repeatedDotItemRetainsItsFirstLogicalTextAndPhysicalSource() {
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var reader = new Reader(List.of("... .gitignore +", ".not-a-title", "... sibling", "", "after"), null, spans::put);
        final var body = new Parser().parseBody(reader, null);
        final var item = new Paragraph(List.of(text(".gitignore"), new LineBreak(), text(".not-a-title")), Map.of());
        final var list = new OrderedList(List.of(item, text("sibling")), Map.of("style", "lowerroman"));
        assertEquals(List.of(list, text("after")), body.children());
        assertEquals(new SourceSpan(null, 1, 3, "... .gitignore +\n.not-a-title\n... sibling"), spans.get(body.children().get(0)));
        final var retained = assertInstanceOf(OrderedList.class, body.children().get(0));
        assertEquals(".gitignore +\n.not-a-title", spans.get(retained.children().get(0)).source());
        assertEquals(5, spans.get(body.children().get(1)).startLine());
    }

    @Test
    void repeatedDotItemDoesNotReclassifyItsBracketTextAsMetadata() {
        final var body = new Parser().parseBody("... [a]\n... .gitignore", new Parser.ParserContext(null));
        assertEquals(List.of(new OrderedList(List.of(text("[a]"), text(".gitignore")), Map.of("style", "lowerroman"))), body.children());
    }

    @Test
    void ordinaryEllipsisIsStillAnInlineReplacement() {
        assertEquals(List.of(text("An ellipsis \u2026\u200b here")), new Parser().parseBody("An ellipsis ... here", new Parser.ParserContext(null)).children());
        assertEquals(List.of(text("... foobar")), new Parser().parseBody("\\... foobar", new Parser.ParserContext(null)).children());
    }

    @Test
    void parsedStandalonePassKeepsAParagraphButManualMacroStaysInline() {
        final var parser = new Parser();
        final var body = parser.parseBody("pass:q[*bold*]", new Parser.ParserContext(null));
        final var paragraph = assertInstanceOf(Paragraph.class, body.children().get(0));
        assertEquals(1, body.children().size());
        assertEquals(1, paragraph.children().size());
        final var macro = assertInstanceOf(Macro.class, paragraph.children().get(0));
        assertEquals("pass", macro.name());
        assertEquals("*bold*", macro.label());
        assertEquals(true, macro.inline());
        assertEquals("quotes", macro.options().get(Parser.PASS_SUBS_OPTION));
        assertEquals(" <div class=\"paragraph\">\n <p><strong>bold</strong></p>\n </div>\n", html(body.children()));
        final var documentRenderer = renderer();
        documentRenderer.visit(parser.parse("pass:q[*bold*]", new Parser.ParserContext(null)));
        assertEquals(" <div class=\"paragraph\">\n <p><strong>bold</strong></p>\n </div>\n", documentRenderer.result());
        final var manual = renderer();
        manual.visitMacro(new Macro("pass", "*bold*", Map.of(Parser.PASS_SUBS_OPTION, "quotes"), true));
        assertEquals("<strong>bold</strong>", manual.result());
    }

    @Test
    void unrelatedInlineMacrosKeepTheirExistingProjection() {
        final var body = new Parser().parseBody("icon:heart[size=2x]", new Parser.ParserContext(null));
        assertEquals(List.of(new Macro("icon", "heart", Map.of("size", "2x"), true)), body.children());
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    @Test
    void versePreservesPhysicalLinesAndCommentLookingContent() {
        final var body = new Parser().parseBody("[verse]\n____\nA line\n// hidden\nAnother line\n____", new Parser.ParserContext(null));
        final var quote = assertInstanceOf(Quote.class, body.children().get(0));
        assertEquals(List.of(text("A line\n// hidden\nAnother line")), quote.children());
        assertEquals(" <div class=\"verseblock\">\n  <pre class=\"content\">A line\n// hidden\nAnother line</pre>\n</div>\n", html(body.children()));
    }

    @Test
    void versePreservesIndentationBlankLinesAndInlineSubstitutions() {
        final var body = new Parser().parseBody(":person: Ada\n\n[verse]\n____\n  *Hello* {person}\n\n  Good-bye\n____", new Parser.ParserContext(null));
        assertEquals(" <div class=\"verseblock\">\n  <pre class=\"content\">  <strong>Hello</strong> Ada\n\n  Good-bye</pre>\n</div>\n", html(body.children()));
    }

    @Test
    void verseDoesNotDispatchItsContentAsBlocksAndRetainsRawChildSource() {
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var reader = new Reader(List.of("[verse]", "____", "* not a list", "== not a section", "____", "", "after"), null, spans::put);
        final var body = new Parser().parseBody(reader, null);
        final var quote = assertInstanceOf(Quote.class, body.children().get(0));
        assertEquals(List.of(text("* not a list\n== not a section")), quote.children());
        assertEquals("* not a list\n== not a section", spans.get(quote.children().get(0)).source());
        assertEquals(2, body.children().size());
        assertEquals(text("after"), body.children().get(1));
    }

    private String literal(final String value) {
        return " <div class=\"literalblock\">\n <div class=\"content\">\n <pre>" + value + "</pre>\n </div>\n </div>\n";
    }

    private AsciidoctorLikeHtmlRenderer renderer() {
        return new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
    }

    private String html(final List<Element> elements) {
        final var renderer = renderer();
        renderer.visitBody(new Body(elements));
        return renderer.result();
    }
}
