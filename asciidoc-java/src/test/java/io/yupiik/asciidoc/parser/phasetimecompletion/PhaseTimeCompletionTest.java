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
package io.yupiik.asciidoc.parser.phasetimecompletion;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PhaseTimeCompletionTest {
    private static final String ORDER = "[subs=\"macros,attributes\"]\n{counter:seq} footnote:[rich *note* {counter:seq} pass:a[{counter:seq}]]\n\nafter {counter:seq}";
    private static final String CANCEL = ":attribute-missing: drop-line\n\n[subs=\"macros,attributes\"]\n{counter:seq} footnote:[rich *gone* {missing} pass:a[{counter:seq}]]\nkept {counter:seq}\n\nafter {counter:seq}";

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void selectedMacrosActuallyPrepareBeforeAttributes(final Parser.SyntaxProfile profile) {
        final var document = parse(ORDER, profile);
        final var html = html(document);
        assertTrue(html.contains("<p>2 "), html);
        assertTrue(html.contains("rich *note* {counter:seq} 1"), html);
        assertTrue(html.contains("after 3"), html);
        assertEquals(1, count(html, "id=\"_footnotedef_1\""));
        final var markdown = markdown(document);
        assertTrue(markdown.contains("2 [^1]"), markdown);
        assertTrue(markdown.contains("rich \\*note\\* {counter:seq} 1"), markdown);
        assertTrue(markdown.contains("after 3"), markdown);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void selectedNoteFieldIsOpaqueToLaterMissingAttributeCancellation(final Parser.SyntaxProfile profile) {
        final var document = parse(CANCEL, profile);
        for (final var output : List.of(html(document), markdown(document))) {
            assertTrue(output.contains("2 "), output);
            assertTrue(output.contains("kept 3"), output);
            assertTrue(output.contains("{missing} 1"), output);
            assertTrue(output.contains("after 4"), output);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void laterOuterCancellationDoesNotUndoMacroPhaseEffects(final Parser.SyntaxProfile profile) {
        final var source = ":attribute-missing: drop-line\n\n[subs=\"macros,attributes\"]\n{counter:seq} footnote:[note pass:a[{counter:seq}]] {missing}\nkept {counter:seq}\n\nafter {counter:seq}";
        final var document = parse(source, profile);
        final var html = html(document);
        assertFalse(html.contains("id=\"_footnoteref_1\""), html);
        assertTrue(html.contains("id=\"_footnotedef_1\""), html);
        assertTrue(html.contains(". note 1"), html);
        assertTrue(html.contains("kept 3"), html);
        assertTrue(html.contains("after 4"), html);
        final var markdown = markdown(document);
        assertTrue(markdown.contains("[^1]: note 1"), markdown);
        assertTrue(markdown.contains("kept 3"), markdown);
        assertTrue(markdown.contains("after 4"), markdown);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void defaultCancellationNeverReachesMacroPhase(final Parser.SyntaxProfile profile) {
        final var source = ":attribute-missing: drop-line\n\n{counter:seq} footnote:[note pass:a[{counter:seq}]] {missing}\nkept {counter:seq}\n\nafter {counter:seq}";
        final var document = parse(source, profile);
        for (final var output : List.of(html(document), markdown(document))) {
            assertTrue(output.contains("kept 2"), output);
            assertTrue(output.contains("after 3"), output);
            assertFalse(output.contains("note 1"), output);
            assertFalse(output.contains("_footnotedef_"), output);
            assertFalse(output.contains("[^1]"), output);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void defaultInsideOutsideRestorationOrderIsUnchanged(final Parser.SyntaxProfile profile) {
        final var document = parse("{counter:seq} pass:a[{counter:seq}] footnote:[rich *note* pass:a[{counter:seq}] pass:a[{counter:seq}]] pass:a[{counter:seq}]\n\nafter {counter:seq}", profile);
        final var html = html(document);
        assertTrue(html.contains("<p>1 4"), html);
        assertTrue(html.contains("rich <strong>note</strong> 2 3"), html);
        assertTrue(html.contains(" 5</p>"), html);
        assertTrue(html.contains("after 6"), html);
        final var md = markdown(document);
        assertTrue(md.contains("1 4"), md);
        assertTrue(md.contains("[^1]: rich **note** 2 3"), md);
        assertTrue(md.contains("after 6"), md);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void nativePassProducerOwnsItsOriginalBracketWithoutBecomingANote(final Parser.SyntaxProfile profile) {
        final var document = parse("pass:m[footnote:[Pass note.]] then footnote:[Normal note.]", profile);
        final var html = html(document);
        assertTrue(html.contains("<p>footnote:[Pass note.] then"), html);
        assertFalse(html.contains("pass:m["), html);
        assertEquals(1, count(html, "id=\"_footnotedef_1\""));
        assertFalse(html.contains("id=\"_footnotedef_2\""), html);
        assertTrue(html.contains(". Normal note."), html);
        final var md = markdown(document);
        assertTrue(md.contains("footnote:[Pass note.\\] then [^1]"), md);
        assertEquals(1, count(md, "[^1]: Normal note."));
        assertFalse(md.contains("pass:m["), md);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void actualAttributeWriterRunsOnceInPhaseOrder(final Parser.SyntaxProfile profile) {
        final var htmlCalls = new ArrayList<String>();
        final var html = new AsciidoctorLikeHtmlRenderer(configuration()) {
            @Override
            public void visitAttribute(final Attribute attribute) {
                htmlCalls.add(attribute.attribute());
                super.visitAttribute(attribute);
            }
        };
        final var document = parse(ORDER.replace("{counter:seq}]]", "{counter:note}]]"), profile);
        html.visit(document);
        assertEquals(List.of("counter:note", "counter:seq", "counter:seq"), htmlCalls);
        final var markdownCalls = new ArrayList<String>();
        final var markdown = new GithubFlavoredMarkdownRenderer() {
            @Override
            public void visitAttribute(final Attribute attribute) {
                markdownCalls.add(attribute.attribute());
                super.visitAttribute(attribute);
            }
        };
        markdown.visit(document);
        assertEquals(htmlCalls, markdownCalls);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void physicalIdentitiesAndFreshReusedSessionsAreStable(final Parser.SyntaxProfile profile) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        for (final var source : List.of(ORDER, CANCEL, "pass:m[footnote:[Pass note.]] then footnote:[Normal note.]")) {
            final var callbacks = new IdentityHashMap<Element, SourceSpan>();
            final var document = parser.parse(source, new Parser.ParserContext(null, callbacks::put));
            final var saved = new IdentityHashMap<>(callbacks);
            final var html = new AsciidoctorLikeHtmlRenderer(configuration());
            html.visit(document);
            final var first = html.result();
            html.visit(document);
            assertEquals(first + first, html.result());
            assertEquals(first, html(document));
            final var md = new GithubFlavoredMarkdownRenderer();
            md.visit(document);
            final var firstMarkdown = md.result();
            md.visit(document);
            assertEquals(firstMarkdown, md.result());
            assertEquals(firstMarkdown, markdown(document));
            assertEquals(saved, callbacks);
            final var reused = parser.parse(source, new Parser.ParserContext(null));
            assertEquals(first, html(reused));
            assertEquals(firstMarkdown, markdown(reused));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void originalSixSourcesKeepNativeBuiltinsAndSeparateHeadingNoteDomain(final Parser.SyntaxProfile profile) {
        final var sources = List.of(
                "Text footnote:[A *bold* note.] end.",
                "Text footnote:n[See https://x.test[X].] again footnote:n[].",
                ":toc:\n\n== Heading footnote:[Title note.]\n\nBody footnote:[Body note.]",
                ".Title footnote:[Caption note.]\nBody footnote:[Body note.]",
                "pass:m[footnote:[Pass note.]] then footnote:[Normal note.]",
                "footnote:[Count {counter:n}.] then {counter:n}");
        for (final var source : sources) {
            final var document = parse(source, profile);
            assertEquals(html(parse(source, Parser.SyntaxProfile.BROAD)), html(document));
            assertEquals(markdown(parse(source, Parser.SyntaxProfile.BROAD)), markdown(document));
        }
        final var heading = html(parse(sources.get(2), profile));
        assertEquals(2, count(heading, "id=\"_footnotedef_1\""), heading);
        assertFalse(heading.contains("id=\"_footnotedef_2\""), heading);
        assertTrue(heading.contains(". Title note."), heading);
        assertTrue(heading.contains(". Body note."), heading);
        final var caption = html(parse(sources.get(3), profile));
        assertTrue(caption.contains(". Caption note."), caption);
        assertTrue(caption.contains("id=\"_footnotedef_2\""), caption);
        final var counter = html(parse(sources.get(5), profile));
        assertTrue(counter.contains(". Count 1."), counter);
        assertTrue(counter.contains("then 2"), counter);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void namedDefinitionEffectsSurviveLaterDropWithoutReexecutingThePass(final Parser.SyntaxProfile profile) {
        final var document = parse(":attribute-missing: drop-line\n\n[subs=\"macros,attributes\"]\nfootnote:n[first pass:a[{counter:seq}]] {missing}\nfootnote:n[later pass:a[{counter:seq}]]\n\nafter {counter:seq}", profile);
        final var html = html(document);
        assertEquals(1, count(html, "id=\"_footnotedef_1\""), html);
        assertTrue(html.contains(". first 1"), html);
        assertFalse(html.contains("later"), html);
        assertTrue(html.contains("after 2"), html);
        final var markdown = markdown(document);
        assertEquals(1, count(markdown, "[^n]: first 1"), markdown);
        assertFalse(markdown.contains("later"), markdown);
        assertTrue(markdown.contains("after 2"), markdown);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void titleThenMacroFieldThenBodyAttributesUseTheSameCounterSession(final Parser.SyntaxProfile profile) {
        final var document = parse(".Title {counter:seq}\n[subs=\"macros,attributes\"]\n{counter:seq} footnote:[note pass:a[{counter:seq}]]\n\nafter {counter:seq}", profile);
        final var html = html(document);
        assertTrue(html.contains(">Title 1</div>"), html);
        assertTrue(html.contains("<p>3 "), html);
        assertTrue(html.contains(". note 2"), html);
        assertTrue(html.contains("after 4"), html);
        final var markdown = markdown(document);
        assertTrue(markdown.contains("Title 1"), markdown);
        assertTrue(markdown.contains("3 [^1]"), markdown);
        assertTrue(markdown.contains("[^1]: note 2"), markdown);
        assertTrue(markdown.contains("after 4"), markdown);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void originalPassProducerRetainsEscapedClosingBracketAndMalformedLiteral(final Parser.SyntaxProfile profile) {
        final var escaped = parse("pass:a[value \\] {counter:seq}] then {counter:seq}", profile);
        final var html = html(escaped);
        assertTrue(html.contains("value ] 2 then 1"), html);
        assertFalse(html.contains("pass:a["), html);
        final var markdown = markdown(escaped);
        assertTrue(markdown.contains("value ] 2 then 1"), markdown);
        final var malformed = parse("pass:a[unterminated {counter:seq}\n\nafter {counter:seq}", profile);
        final var malformedHtml = html(malformed);
        assertTrue(malformedHtml.contains("pass:a[unterminated 1"), malformedHtml);
        assertTrue(malformedHtml.contains("after 2"), malformedHtml);
        final var malformedMarkdown = markdown(malformed);
        assertTrue(malformedMarkdown.contains("pass:a\\[unterminated 1"), malformedMarkdown);
        assertTrue(malformedMarkdown.contains("after 2"), malformedMarkdown);
    }

    private Document parse(final String source, final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source, new Parser.ParserContext(null));
    }

    private AsciidoctorLikeHtmlRenderer.Configuration configuration() {
        return new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true"));
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration());
        renderer.visit(document);
        return renderer.result();
    }

    private String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }

    private int count(final String value, final String token) {
        int count = 0;
        for (int from = value.indexOf(token); from >= 0; from = value.indexOf(token, from + token.length())) {
            count++;
        }
        return count;
    }
}
