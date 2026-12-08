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
package io.yupiik.asciidoc.parser.macroboundarycompletion;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static io.yupiik.asciidoc.parser.Parser.SyntaxProfile.ASCIIDOCTOR;
import static io.yupiik.asciidoc.parser.Parser.SyntaxProfile.BROAD;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MacroBoundaryCompletionTest {
    @Test
    void nativeSuffixesAreRecognizedByTheMacroProducer() {
        final var note = (Paragraph) parse("doublefootnote:[Twice.]", ASCIIDOCTOR).body().children().get(0);
        assertEquals(text("double"), note.children().get(0));
        assertEquals(new Macro("footnote", "", Map.of("", "Twice."), true), note.children().get(1));
        assertTrue(html(parse("doublefootnote:[Twice.]", ASCIIDOCTOR)).contains("<p>double<sup class=\"footnote\">"));

        final var link = (Paragraph) parse("hyperlink:https://x.test[X]", ASCIIDOCTOR).body().children().get(0);
        assertEquals(text("hyper"), link.children().get(0));
        assertEquals("https://x.test", assertInstanceOf(Link.class, link.children().get(1)).url());
        assertTrue(html(parse("hyperlink:https://x.test[X]", ASCIIDOCTOR)).contains("<p>hyper<a href=\"https://x.test\">X</a></p>"));
    }

    @Test
    void nativeAttributeGeneratedNoteRunsAtTheAttributesThenMacrosPhase() {
        final var doc = parse(":fn: footnote:[A note.]\n\nframework{fn}", ASCIIDOCTOR);
        final var paragraph = (Paragraph) doc.body().children().get(0);
        assertEquals(List.of(text("framework"), new Macro("footnote", "", Map.of("", "A note."), true)), paragraph.children());
        assertTrue(html(doc).contains("<p>framework<sup class=\"footnote\">"));
        assertTrue(html(parse(":fn: footnote:[A note.]\n\n[subs=\"attributes,macros\"]\nframework{fn}", ASCIIDOCTOR))
                .contains("<p>framework<sup class=\"footnote\">"));
        assertFalse(html(parse(":fn: footnote:[A note.]\n\n[subs=\"macros,attributes\"]\nframework{fn}", ASCIIDOCTOR))
                .contains("<sup class=\"footnote\">"));
    }

    @Test
    void broadKeepsGenericUnregisteredNamesIncludingNativeLookingSuffixes() {
        assertEquals(new Macro("doublefootnote", "", Map.of("", "Twice."), true), parse("doublefootnote:[Twice.]", BROAD).body().children().get(0));
        assertEquals(new Macro("hyperlink", "https://x.test", Map.of("", "X"), true), parse("hyperlink:https://x.test[X]", BROAD).body().children().get(0));
        assertEquals(new Macro("frameworkfootnote", "", Map.of("", "A note."), true),
                parse(":fn: footnote:[A note.]\n\nframework{fn}", BROAD).body().children().get(0));
        assertEquals(new Macro("unknown", "target", Map.of("", "Label"), true), parse("unknown:target[Label]", BROAD).body().children().get(0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"unknown:target[Label]", "unknownfootnoteX:[No note.]", "footnote:bad.target[No note.]", "kbd:target[No keys.]"})
    void nativeUnknownAndInvalidTargetsRemainLiteral(final String source) {
        assertEquals(text(source), parse(source, ASCIIDOCTOR).body().children().get(0));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void retainedProgramsPreserveTheOwningMacroProfile(final Parser.SyntaxProfile profile) {
        for (final var source : List.of("[subs=\"attributes,macros\"]\nunknown:target[Label]",
                "unknown:target[Label] {counter:seq}")) {
            final var missing = new ArrayList<String>();
            final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true"))) {
                @Override
                protected void onMissingMacro(final Macro macro) {
                    missing.add(macro.name());
                    super.onMissingMacro(macro);
                }
            };
            renderer.visit(parse(source, profile));
            renderer.result();
            assertEquals(profile == BROAD ? List.of("unknown") : List.of(), missing, source);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void nestedOpaquePassOwnsItsClosingBracketWithoutRunningEarly(final Parser.SyntaxProfile profile) {
        final var value = html(parse("link:https://x.org[pass:a[{counter:seq}],role=x] {counter:seq}\n\nnext {counter:seq}", profile));
        assertTrue(value.contains("<a href=\"https://x.org\" class=\"x\">2</a> 1"), value);
        assertTrue(value.contains("<p>next 3</p>"), value);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void dotNoteDoesNotInventEitherLeadingOrTrailingWhitespace(final Parser.SyntaxProfile profile) {
        final var html = html(parse("name.footnote:[A note.]", profile));
        assertTrue(html.contains("<p>name." + reference() + "</p>"), html);
        assertEquals(1, occurrences(html, "id=\"_footnotedef_1\""));
        assertTrue(html(parse("name. footnote:[A note.]", profile)).contains("<p>name.  <sup class=\"footnote\">"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void retainedAndStyledAdjacencyUseTheSameNoteSession(final Parser.SyntaxProfile profile) {
        assertTrue(html(parse("[subs=\"attributes,macros\"]\nname.footnote:[A note.]", profile)).contains("<p>name." + reference() + "</p>"));
        final var styled = html(parse("**name.**footnote:[A note.]", profile));
        assertTrue(styled.contains("<strong>name.</strong>" + reference()), styled);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void escapedAndDisabledMacrosDoNotCreateNotes(final Parser.SyntaxProfile profile) {
        assertFalse(html(parse("\\footnote:[No note.]", profile)).contains("<sup"));
        assertFalse(html(parse("[subs=-macros]\nname.footnote:[No note.]", profile)).contains("<sup"));
    }

    @Test
    void opaqueOriginsCannotSupplyAMacroNameOrItsTarget() {
        final var parser = new InlineLeafParser();
        final var source = new InlineSource("footnote:[No note.]", List.of(new InlineSource.OpaqueRange(0, 8, 0)));
        final var leaves = parser.parse(source, Family.MACROS, Map.of());
        assertFalse(leaves.stream().anyMatch(Macro.class::isInstance), leaves.toString());
        assertEquals(List.of(new Macro("footnote", "", Map.of("", "A note."), true)),
                parser.parse(InlineSource.literal("footnote:[A note.]"), Family.MACROS, Map.of()));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void nativeBibliographyLabelsAreVisibleWithoutChangingIds(final Parser.SyntaxProfile profile) {
        final var doc = parse("[bibliography]\n* [[[a]]] https://x.org/[X]", profile);
        assertTrue(html(doc).contains("<a id=\"a\"></a>[a] <a href=\"https://x.org/\">X</a>"));
        assertEquals("- <a id=\"a\"></a>\\[a\\] [X](https://x.org/)\n", markdown(doc));
        final var custom = new Document(doc.header(), new Body(List.of(new UnOrderedList(List.of(
                new Text(List.of(), "", Map.of("id", "a", "bibliography", "", "reftext", "Label"))), Map.of("", "bibliography")))));
        assertTrue(html(custom).contains("<a id=\"a\"></a>[Label]"));
        assertTrue(markdown(custom).contains("<a id=\"a\"></a>\\[Label\\]"));
        // Bibliography list scope does not leak into a subsequent document's triple-anchor text.
        assertEquals("\\[<a id=\"a\"></a>\\]\n\ntext\n", markdown(parse("[[[a]]]\n\ntext", profile)));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void renderingAndParserReuseDoNotCreateSourceWorkOrLeakNoteSessions(final Parser.SyntaxProfile profile) {
        final var spans = new ArrayList<SourceSpan>();
        final var resolutions = new ArrayList<String>();
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var context = new Parser.ParserContext((ref, charset) -> {
            resolutions.add(ref);
            return Optional.empty();
        }, (element, span) -> spans.add(span));
        final var doc = parser.parse("name.footnote:[A note.]", context);
        assertEquals(List.of(new SourceSpan(null, 1, 1, "name.footnote:[A note.]")), spans);
        final var before = List.copyOf(spans);
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
        renderer.visit(doc);
        final var first = renderer.result();
        renderer.visit(doc);
        assertEquals(first + first, renderer.result());
        assertFalse(renderer.result().contains("_footnotedef_2"));
        markdown(doc);
        assertEquals(before, spans);
        assertEquals(List.of(), resolutions);
        assertEquals(text("plain"), parser.parse("plain", context).body().children().get(0));
        assertEquals(2, spans.size());
    }

    private Document parse(final String source, final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source,
                new Parser.ParserContext((ref, charset) -> Optional.empty()));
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

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private String reference() {
        return "<sup class=\"footnote\">[<a id=\"_footnoteref_1\" class=\"footnote\" href=\"#_footnotedef_1\" title=\"View footnote.\">1</a>]</sup>";
    }

    private int occurrences(final String value, final String token) {
        int count = 0;
        for (int from = value.indexOf(token); from >= 0; from = value.indexOf(token, from + token.length())) {
            count++;
        }
        return count;
    }
}
