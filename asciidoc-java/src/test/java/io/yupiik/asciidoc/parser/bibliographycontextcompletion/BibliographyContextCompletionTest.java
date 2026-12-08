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
package io.yupiik.asciidoc.parser.bibliographycontextcompletion;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.substitution.SelectedFieldProgram;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import io.yupiik.asciidoc.renderer.pdf.FoRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BibliographyContextCompletionTest {
    private static final String LINK = "https://x.org/[X]";
    private static final String OUTSIDE = "[<a id=\"a\"></a>]";
    private static final String INSIDE = "<a id=\"a\"></a>[a]";

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void exactB09AndFirstEightRubyControls(final Parser.SyntaxProfile profile) {
        final var sources = List.of("* [[[a]]] " + LINK, "[bibliography]\n* [[[a]]] " + LINK,
                "[bibliography]\n== References\n\n* [[[a]]] " + LINK, "Before [[[a]]] " + LINK,
                "[[[a]]]\n\nnext", "* [[[a, Custom]]] " + LINK,
                "[bibliography]\n* [[[a, Custom]]] " + LINK, "* [[a]] " + LINK);
        final var expected = List.of(OUTSIDE, INSIDE, INSIDE, OUTSIDE, OUTSIDE, OUTSIDE,
                "<a id=\"a\"></a>[Custom]", "<a id=\"a\"></a>");
        for (int i = 0; i < sources.size(); i++) {
            final var doc = parse(sources.get(i), profile);
            final var html = html(doc);
            assertTrue(html.contains(expected.get(i)), sources.get(i) + "\n" + html);
            if (i != 1 && i != 2 && i != 6) {
                assertFalse(html.contains("</a>[a]"), html);
            }
            final var markdown = markdown(doc);
            final var fo = fo(doc);
            if (i == 1 || i == 2) {
                assertTrue(markdown.contains("</a>\\[a\\]"), markdown);
                assertTrue(fo.contains(">[a]</fo:inline>"), fo);
            } else if (i == 6) {
                assertTrue(markdown.contains("</a>\\[Custom\\]"), markdown);
                assertTrue(fo.contains(">[Custom]</fo:inline>"), fo);
            } else if (i != 7) {
                assertTrue(markdown.contains("\\[<a id=\"a\"></a>\\]"), markdown);
                assertTrue(fo.contains(">[]</fo:inline>"), fo);
            } else {
                assertFalse(markdown.contains("\\["), markdown);
                assertFalse(fo.contains(">[]</fo:inline>"), fo);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void enclosingScopeDoesNotLeakIntoLaterListsOrSections(final Parser.SyntaxProfile profile) {
        for (final var source : List.of(
                "[bibliography]\n* [[[a]]] A\n\nparagraph\n\n* [[[b]]] B",
                "[bibliography]\n== References\n\n* [[[a]]] A\n\n== Ordinary\n\n* [[[b]]] B")) {
            final var doc = parse(source, profile);
            assertTrue(html(doc).contains(INSIDE), html(doc));
            assertTrue(html(doc).contains("[<a id=\"b\"></a>]"), html(doc));
            assertTrue(markdown(doc).contains("</a>\\[a\\]"), markdown(doc));
            assertTrue(markdown(doc).contains("\\[<a id=\"b\"></a>\\]"), markdown(doc));
            assertTrue(fo(doc).contains(">[a]</fo:inline>"), fo(doc));
            assertTrue(fo(doc).contains(">[]</fo:inline>"), fo(doc));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void sectionStyleIsNotAUniversalBibliographyFlag(final Parser.SyntaxProfile profile) {
        for (final var tail : List.of("Before [[[a]]] after", ". [[[a]]] A")) {
            final var doc = parse("[bibliography]\n== References\n\n" + tail, profile);
            assertTrue(html(doc).contains(OUTSIDE), html(doc));
            assertTrue(markdown(doc).contains("\\[<a id=\"a\"></a>\\]"), markdown(doc));
            assertTrue(fo(doc).contains(">[]</fo:inline>"), fo(doc));
        }
        final var ordered = parse("[bibliography]\n. [[[a]]] A", profile);
        assertTrue(html(ordered).contains(INSIDE), html(ordered));
        assertTrue(markdown(ordered).contains("</a>\\[a\\]"), markdown(ordered));
        assertTrue(fo(ordered).contains(">[a]</fo:inline>"), fo(ordered));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void nestedOrdinaryListDoesNotInheritOuterListStyle(final Parser.SyntaxProfile profile) {
        for (final var prefix : List.of("[bibliography]\n", "[bibliography]\n== References\n\n")) {
            final var doc = parse(prefix + "* [[[a]]] A\n** [[[b]]] B", profile);
            assertTrue(html(doc).contains(INSIDE), html(doc));
            assertTrue(html(doc).contains("[<a id=\"b\"></a>]"), html(doc));
            assertTrue(markdown(doc).contains("\\[<a id=\"b\"></a>\\]"), markdown(doc));
            assertTrue(fo(doc).contains(">[]</fo:inline>"), fo(doc));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void tableAndDeferredAttributeUseTheSameLexicalProvenance(final Parser.SyntaxProfile profile) {
        for (final var source : List.of("|===\n|Before [[[a]]] after\n|===",
                ":entry: [[[a]]]\n\n* {entry} " + LINK)) {
            final var doc = parse(source, profile);
            assertTrue(html(doc).contains(OUTSIDE), html(doc));
            assertTrue(markdown(doc).contains("\\[<a id=\"a\"></a>\\]"), markdown(doc));
            assertTrue(fo(doc).contains(">[]</fo:inline>"), fo(doc));
        }
        final var inside = parse(":entry: [[[a]]]\n\n[bibliography]\n* {entry} " + LINK, profile);
        assertTrue(html(inside).contains(INSIDE), html(inside));
        assertTrue(markdown(inside).contains("</a>\\[a\\]"), markdown(inside));
        assertTrue(fo(inside).contains(">[a]</fo:inline>"), fo(inside));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void includeAndCallbacksAreNotReplayedByAnyConsumer(final Parser.SyntaxProfile profile) {
        final var calls = new ArrayList<String>();
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var doc = parser.parse("include::part.adoc[]", new Parser.ParserContext((ref, charset) -> {
            calls.add(ref);
            return Optional.of(List.of("* [[[a]]] " + LINK));
        }, (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span)));
        assertEquals(List.of("part.adoc"), calls);
        assertFalse(events.isEmpty());
        final var snapshot = new IdentityHashMap<>(events);
        for (int i = 0; i < 2; i++) {
            assertTrue(html(doc).contains(OUTSIDE), html(doc));
            assertTrue(markdown(doc).contains("\\[<a id=\"a\"></a>\\]"), markdown(doc));
            assertTrue(fo(doc).contains(">[]</fo:inline>"), fo(doc));
        }
        assertEquals(snapshot, events);
        assertEquals(List.of("part.adoc"), calls);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void identicalVisibleManualAstKeepsItsExplicitBibliographyContract(final Parser.SyntaxProfile profile) {
        final var parsed = parse("* [[[a]]] " + LINK, profile);
        final var list = assertInstanceOf(UnOrderedList.class, parsed.body().children().get(0));
        final var paragraph = assertInstanceOf(Paragraph.class, list.children().get(0));
        final var anchor = assertInstanceOf(Text.class, paragraph.children().get(0));
        final var visible = Map.of("id", "a", "bibliography", "");
        assertEquals(new Text(List.of(), "", visible), anchor);
        assertEquals(visible, anchor.options());
        assertEquals(anchor.options(), visible);
        assertEquals(visible.hashCode(), anchor.options().hashCode());
        assertEquals(visible.entrySet(), anchor.options().entrySet());
        assertEquals(ParsingOptions.AnchorSyntax.BIBLIOGRAPHY, ParsingOptions.anchorSyntax(anchor.options()));
        assertThrows(UnsupportedOperationException.class, () -> anchor.options().put("role", "fake"));
        final var manual = new Text(List.of(), "", visible);
        final var children = new ArrayList<>(paragraph.children());
        children.set(0, manual);
        final var manualDoc = new Document(parsed.header(), new Body(List.of(new UnOrderedList(
                List.of(new Paragraph(children, paragraph.options())), list.options()))));
        assertEquals(parsed, manualDoc);
        assertNull(ParsingOptions.anchorSyntax(manual.options()));
        assertTrue(html(parsed).contains(OUTSIDE), html(parsed));
        assertTrue(html(manualDoc).contains(INSIDE), html(manualDoc));
        assertTrue(markdown(manualDoc).contains("</a>\\[a\\]"), markdown(manualDoc));
        assertTrue(fo(manualDoc).contains(">[a]</fo:inline>"), fo(manualDoc));
        for (final var retained : List.of(ParsingOptions.retain(anchor.options(), null),
                ParsingOptions.retainLayout(anchor.options(), ParsingOptions.Layout.QUOTE),
                ParsingOptions.retainField(anchor.options(), "title",
                        new SelectedFieldProgram("title", 0)),
                ParsingOptions.retainInlineField(anchor.options(), "label", manual),
                ParsingOptions.lowerInlineField(ParsingOptions.retainInlineField(anchor.options(), "label", manual), null, List.of()),
                ParsingOptions.project(new HashMap<>(visible), anchor.options()),
                ParsingOptions.merge(anchor.options(), Map.of("title", "title")))) {
            assertEquals(ParsingOptions.AnchorSyntax.BIBLIOGRAPHY, ParsingOptions.anchorSyntax(retained));
        }
        assertNull(ParsingOptions.anchorSyntax(new HashMap<>(anchor.options())));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void normalBlockAnchorAndStandaloneTripleStayDistinct(final Parser.SyntaxProfile profile) {
        final var regular = parse("[[a]]\nnext", profile);
        assertTrue(html(regular).contains("id=\"a\""), html(regular));
        assertFalse(html(regular).contains(OUTSIDE), html(regular));
        final var standalone = parse("[[[a]]]\n\nnext", profile);
        assertTrue(html(standalone).contains("<p>" + OUTSIDE + "</p>"), html(standalone));
        assertFalse(html(standalone).contains("id=\"[a\""), html(standalone));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void customReftextLeavesReferenceDestinationUsable(final Parser.SyntaxProfile profile) {
        final var doc = parse("[bibliography]\n* [[[a, Custom]]] " + LINK + "\n\nSee <<a>> and <<a,Alias>>.", profile);
        final var html = html(doc);
        assertTrue(html.contains("<a id=\"a\"></a>[Custom]"), html);
        assertTrue(html.contains("href=\"#a\">[Custom]</a>"), html);
        assertTrue(html.contains(">Alias</a>"), html);
        assertFalse(html.contains("id=\"a, Custom\""), html);
        assertTrue(markdown(doc).contains("[\\[Custom\\]](#a)"), markdown(doc));
        assertTrue(fo(doc).contains("internal-destination=\"a\">[Custom]</fo:basic-link>"), fo(doc));
        final var outside = parse("* [[[a, Custom]]] " + LINK + "\n\nSee <<a>> and <<a,Alias>>.", profile);
        assertTrue(html(outside).contains("href=\"#a\">Custom</a>"), html(outside));
        assertTrue(html(outside).contains(">Alias</a>"), html(outside));
        assertTrue(markdown(outside).contains("[Custom](#a)"), markdown(outside));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void bibliographyDoesNotEscapeItemHeadsOrDirectSectionChildren(final Parser.SyntaxProfile profile) {
        for (final var source : List.of(
                "[bibliography]\n* item\n+\nBefore [[[a]]] after",
                "[bibliography]\n* item\n+\n|===\n|Before [[[a]]] after\n|===",
                "[bibliography]\n== Refs\n\n--\n* [[[a]]] A\n--",
                "[bibliography]\n== Refs\n\n[cols=\"a\"]\n|===\n|\n* [[[a]]] A\n|===")) {
            final var doc = parse(source, profile);
            assertTrue(html(doc).contains(OUTSIDE), source + "\n" + html(doc));
            assertTrue(markdown(doc).contains("\\[<a id=\"a\"></a>\\]"), source + "\n" + markdown(doc));
            assertTrue(fo(doc).contains(">[]</fo:inline>"), source + "\n" + fo(doc));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void selectedTitleProgramRetainsTheParsedAnchorLeaf(final Parser.SyntaxProfile profile) {
        final var doc = parse(".[[[a]]]\n* X", profile);
        assertTrue(html(doc).contains("<div class=\"title\">" + OUTSIDE + "</div>"), html(doc));
        assertTrue(markdown(doc).contains("**\\[<a id=\"a\"></a>\\]**"), markdown(doc));
        final var options = assertInstanceOf(UnOrderedList.class, doc.body().children().get(0)).options();
        assertEquals(Map.of("title", "[[[a]]]"), options);
        assertTrue(ParsingOptions.fieldFrom(options, "title") != null);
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
