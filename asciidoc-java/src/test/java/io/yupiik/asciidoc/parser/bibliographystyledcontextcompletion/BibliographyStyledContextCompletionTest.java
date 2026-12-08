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
package io.yupiik.asciidoc.parser.bibliographystyledcontextcompletion;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import io.yupiik.asciidoc.renderer.pdf.FoRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BibliographyStyledContextCompletionTest {
    private static final String ANCHOR = "[<a id=\"ref\"></a>]";
    private static final Pattern PARAGRAPH = Pattern.compile("<p(?:\\s[^>]*)?>(.*?)</p>", Pattern.DOTALL);
    private static final Pattern TITLE = Pattern.compile("<div class=\"title\">(.*?)</div>", Pattern.DOTALL);
    private static final List<String> SOURCES = List.of("*[[[ref]]]*", "**[[[ref]]]**", "_[[[ref]]]_",
            "#[[[ref]]]#", "[.red]#[[[ref]]]#", "[red]#my [[[ref]]]#", "[.red]*[[[ref]]]*", "*_[[[ref]]]_*",
            "*see [[[ref]]] x `c`*", "[.red]##[[[ref]]]##", "[.red]**[[[ref]]]**");
    private static final List<String> EXPECTED = List.of("<strong>" + ANCHOR + "</strong>",
            "<strong>" + ANCHOR + "</strong>", "<em>" + ANCHOR + "</em>", "<mark>" + ANCHOR + "</mark>",
            "<span class=\"red\">" + ANCHOR + "</span>", "<span class=\"red\">my " + ANCHOR + "</span>",
            "<strong class=\"red\">" + ANCHOR + "</strong>", "<strong><em>" + ANCHOR + "</em></strong>",
            "<strong>see " + ANCHOR + " x <code>c</code></strong>",
            "<span class=\"red\">" + ANCHOR + "</span>", "<strong class=\"red\">" + ANCHOR + "</strong>");

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void bibliographyEntryAloneInAStyledRun(final Parser.SyntaxProfile profile) {
        // Exact physical input of the unedited old method, not an unstyled replacement candidate.
        assertEquals(" <div class=\"paragraph\">\n <p><strong>" + ANCHOR + "</strong> text</p>\n </div>\n",
                html(parse("*[[[ref]]]* text", profile)));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void strictRubyInlineProjectionsAcrossEnclosures(final Parser.SyntaxProfile profile) {
        for (int i = 0; i < SOURCES.size(); i++) {
            final var span = SOURCES.get(i);
            for (final var source : List.of(span + " text", "[bibliography]\n* " + span + " text",
                    "[bibliography]\n== Refs\n\n* " + span + " text", "|===\n|" + span + " text\n|===",
                    ":entry: [[[ref]]]\n\n" + span.replace("[[[ref]]]", "{entry}") + " text")) {
                final var rendered = html(parse(source, profile));
                assertEquals(List.of(EXPECTED.get(i) + " text"), captures(PARAGRAPH, rendered), source + "\n" + rendered);
            }
            assertEquals(List.of(EXPECTED.get(i)), captures(TITLE, html(parse("." + span + "\n* X", profile))));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void realProducerRetainsStyleRoleAndTypedProvenance(final Parser.SyntaxProfile profile) {
        final var doc = parse("[.red]*[[[ref]]]* text", profile);
        final var paragraph = assertInstanceOf(Paragraph.class, doc.body().children().get(0));
        final var anchor = assertInstanceOf(Text.class, paragraph.children().get(0));
        assertEquals(List.of(Text.Style.BOLD), anchor.style());
        assertEquals("", anchor.value());
        assertEquals(Map.of("id", "ref", "bibliography", "", "role", "red"), anchor.options());
        assertEquals(ParsingOptions.AnchorSyntax.BIBLIOGRAPHY, ParsingOptions.anchorSyntax(anchor.options()));
        assertEquals(anchor.options(), Map.of("id", "ref", "bibliography", "", "role", "red"));
        assertEquals("<strong class=\"red\">" + ANCHOR + "</strong> text", captures(PARAGRAPH, html(doc)).get(0));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void consumersKeepTypedLeafStylesButManualAndOrdinaryDispatchStayUnchanged(final Parser.SyntaxProfile profile) {
        final var template = parse("text", profile);
        final var visible = Map.of("id", "ref", "bibliography", "");
        final var typed = new Text(List.of(Text.Style.BOLD), "", ParsingOptions.retainAnchorSyntax(visible, ParsingOptions.AnchorSyntax.BIBLIOGRAPHY));
        final var doc = new Document(template.header(), new Body(List.of(new Paragraph(List.of(typed), Map.of()))));
        assertEquals(List.of("<strong>" + ANCHOR + "</strong>"), captures(PARAGRAPH, html(doc)));
        assertEquals("**\\[<a id=\"ref\"></a>\\]**\n", markdown(doc));
        assertTrue(fo(doc).contains("<fo:inline font-weight=\"bold\">[]</fo:inline>"));
        final var manual = new Document(template.header(), new Body(List.of(new Paragraph(List.of(new Text(
                List.of(Text.Style.BOLD), "", visible)), Map.of()))));
        assertTrue(html(manual).contains("<a id=\"ref\"></a>[ref]"));
        assertFalse(html(manual).contains("<strong>"));
        assertEquals("<a id=\"ref\"></a>\\[ref\\]\n", markdown(manual));
        final var ordinary = parse("[[ref]] text", profile);
        assertFalse(html(ordinary).contains("<strong>"), html(ordinary));
        assertFalse(html(ordinary).contains(ANCHOR), html(ordinary));
        assertTrue(html(ordinary).contains("<a id=\"ref\"></a>"));
        final var explicitOrdinary = new Document(template.header(), new Body(List.of(new Paragraph(List.of(new Text(
                List.of(Text.Style.BOLD), "", Map.of("id", "ref", "anchor", ""))), Map.of()))));
        assertTrue(html(explicitOrdinary).contains("<a id=\"ref\"></a>"));
        assertFalse(html(explicitOrdinary).contains("<strong>"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void markdownAndFoDoNotDiscardTheSameRealTextStyle(final Parser.SyntaxProfile profile) {
        for (final var prefix : List.of("", "[bibliography]\n* ", "[bibliography]\n== Refs\n\n* ")) {
            final var doc = parse(prefix + "*[[[ref]]]* text", profile);
            assertTrue(markdown(doc).contains("**\\[<a id=\"ref\"></a>\\]** text"), markdown(doc));
            assertTrue(fo(doc).contains("<fo:inline font-weight=\"bold\">[]</fo:inline>"), fo(doc));
            final var surrounding = parse(prefix + "*see [[[ref]]] x `c`*", profile);
            assertTrue(markdown(surrounding).contains("\\[<a id=\"ref\"></a>\\]"), markdown(surrounding));
            assertTrue(fo(surrounding).contains(">[]</fo:inline>"), fo(surrounding));
            assertFalse(fo(surrounding).contains(">[ref]</fo:inline>"), fo(surrounding));
        }
        final var selected = parse(".*[[[ref]]]*\n* X", profile);
        assertTrue(markdown(selected).contains("**\\[<a id=\"ref\"></a>\\]**"), markdown(selected));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void selectedFieldKeepsTypedLeafAndTheSharedOpaqueSlotOrder(final Parser.SyntaxProfile profile) {
        final var source = ".*[[[ref]]]* pass:[<i>A</i>] pass:[<b>B</b>]\n* X";
        final var doc = parse(source, profile);
        final var list = assertInstanceOf(UnOrderedList.class, doc.body().children().get(0));
        assertTrue(ParsingOptions.fieldFrom(list.options(), "title") != null);
        assertEquals(Map.of("title", "*[[[ref]]]* pass:[<i>A</i>] pass:[<b>B</b>]"), list.options());
        assertEquals(List.of("<strong>" + ANCHOR + "</strong> <i>A</i> <b>B</b>"), captures(TITLE, html(doc)));
        assertEquals(html(doc), html(doc));
        assertEquals(markdown(doc), markdown(doc));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void includeCallbacksAndConsumerReuseAreNotReplayed(final Parser.SyntaxProfile profile) {
        final var calls = new ArrayList<String>();
        final var spans = new ArrayList<String>();
        final var doc = new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse("include::part.adoc[]",
                new Parser.ParserContext((ref, charset) -> {
                    calls.add(ref);
                    return Optional.of(List.of("[.red]*[[[ref]]]* text"));
                }, (element, span) -> spans.add(element.type() + " " + span)));
        assertEquals(List.of("part.adoc"), calls);
        assertFalse(spans.isEmpty());
        final var before = List.copyOf(spans);
        for (int i = 0; i < 2; i++) {
            assertEquals(List.of("<strong class=\"red\">" + ANCHOR + "</strong> text"), captures(PARAGRAPH, html(doc)));
            assertTrue(markdown(doc).contains("**\\[<a id=\"ref\"></a>\\]**"));
            assertTrue(fo(doc).contains("font-weight=\"bold\">[]</fo:inline>"));
        }
        assertEquals(before, spans);
        assertEquals(List.of("part.adoc"), calls);
    }

    private List<String> captures(final Pattern pattern, final String html) {
        return pattern.matcher(html).results().map(match -> match.group(1)).toList();
    }

    private Document parse(final String source, final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source, new Parser.ParserContext(null));
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }

    private String fo(final Document document) {
        final var renderer = new FoRenderer();
        renderer.visit(document);
        return renderer.result();
    }
}
