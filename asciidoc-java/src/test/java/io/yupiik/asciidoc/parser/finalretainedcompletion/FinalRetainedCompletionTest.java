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
package io.yupiik.asciidoc.parser.finalretainedcompletion;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Quote;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.util.IdentityHashMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class FinalRetainedCompletionTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void standaloneAndGroupedRichNoteConsumeTheSharedTapeOnce(final Parser.SyntaxProfile profile) {
        for (final var prefix : List.of("", "A::\nB:: ", "[qanda]\nA::\nB:: ", "[horizontal]\nA::\nB:: ")) {
            final var document = parse(prefix + "shared {counter:seq} footnote:[rich *note*]\n\nafter {counter:seq}", profile);
            final var html = html(document);
            assertTrue(html.contains("shared 1"), html);
            assertTrue(html.contains("after 2"), html);
            assertTrue(html.contains("rich <strong>note</strong>"), html);
            assertEquals(1, count(html, "id=\"_footnotedef_1\""), html);
            final var markdown = markdown(document);
            assertTrue(markdown.contains("shared 1"), markdown);
            assertTrue(markdown.contains("after 2"), markdown);
            assertEquals(1, count(markdown, "[^1]: rich **note**"), markdown);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void duplicateOpaquePassesInsideAndOutsideTheNoteAreDistinctAndOrdered(final Parser.SyntaxProfile profile) {
        final var document = parse("{counter:seq} pass:a[{counter:seq}] footnote:[rich *note* pass:a[{counter:seq}] pass:a[{counter:seq}]] pass:a[{counter:seq}]\n\nafter {counter:seq}", profile);
        final var html = html(document);
        assertTrue(html.contains("<p>1 4"), html);
        assertTrue(html.contains("rich <strong>note</strong> 2 3"), html);
        assertTrue(html.contains(" 5</p>"), html);
        assertTrue(html.contains("after 6"), html);
        final var markdown = markdown(document);
        assertTrue(markdown.contains("1 4"), markdown);
        assertTrue(markdown.contains("[^1]: rich **note** 2 3"), markdown);
        assertTrue(markdown.contains(" 5"), markdown);
        assertTrue(markdown.contains("after 6"), markdown);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void cancellationDropsSlotsAndRegistrationButKeepsEarlierOuterEffects(final Parser.SyntaxProfile profile) {
        final var document = parse(":attribute-missing: drop-line\n\n{counter:seq} footnote:[rich *gone* pass:a[{counter:seq}]] {missing}\nkept {counter:seq}\n\nafter {counter:seq}", profile);
        for (final var output : List.of(html(document), markdown(document))) {
            assertTrue(output.contains("kept 2"), output);
            assertTrue(output.contains("after 3"), output);
            assertFalse(output.contains("gone"), output);
            assertFalse(output.contains("_footnotedef_"), output);
            assertFalse(output.contains("[^1]"), output);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void namedDefinitionConsumesItsSlotsOnceAndLaterDefinitionsStayOpaque(final Parser.SyntaxProfile profile) {
        final var document = parse("{counter:seq} footnote:n[first *note* pass:a[{counter:seq}]] footnote:n[later *note* pass:a[{counter:seq}]] pass:a[{counter:seq}]\n\nafter {counter:seq}", profile);
        final var html = html(document);
        assertTrue(html.contains("first <strong>note</strong> 2"), html);
        assertFalse(html.contains("later"), html);
        assertTrue(html.contains(" 3</p>"), html);
        assertTrue(html.contains("after 4"), html);
        assertEquals(1, count(html, "id=\"_footnotedef_1\""));
        final var md = markdown(document);
        assertEquals(1, count(md, "[^n]: first **note** 2"), md);
        assertFalse(md.contains("later"), md);
        assertTrue(md.contains(" 3"), md);
        assertTrue(md.contains("after 4"), md);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void noteCommasEscapedBracketsAndLegacyFieldsKeepNativeBoundaries(final Parser.SyntaxProfile profile) {
        final var document = parse("{counter:seq} footnote:id[rich *note*, x=1] footnote:id[] footnoteref:[old, rich *old*, x=2]\n\nafter {counter:seq}", profile);
        final var html = html(document);
        assertTrue(html.contains("rich <strong>note</strong>, x=1"), html);
        assertTrue(html.contains("rich <strong>old</strong>, x=2"), html);
        assertEquals(1, count(html, "id=\"_footnotedef_1\""));
        assertEquals(1, count(html, "id=\"_footnotedef_2\""));
        final var markdown = markdown(document);
        assertTrue(markdown.contains("[^id]: rich **note**, x=1"), markdown);
        assertTrue(markdown.contains("[^old]: rich **old**, x=2"), markdown);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void sourceIdentityAndFreshReusedSessionsDoNotAcquireFieldCallbacks(final Parser.SyntaxProfile profile) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        for (final var source : List.of("shared {counter:seq} footnote:[rich *note*]\n\nafter {counter:seq}",
                "{counter:seq} pass:a[{counter:seq}] footnote:[rich *note* pass:a[{counter:seq}] pass:a[{counter:seq}]] pass:a[{counter:seq}]\n\nafter {counter:seq}")) {
            final var callbacks = new IdentityHashMap<Element, SourceSpan>();
            final var document = parser.parse(source, new Parser.ParserContext(null, callbacks::put));
            final var saved = new IdentityHashMap<>(callbacks);
            final var renderer = new AsciidoctorLikeHtmlRenderer(htmlConfiguration());
            renderer.visit(document);
            final var first = renderer.result();
            renderer.visit(document);
            assertEquals(first + first, renderer.result());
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
    void customVerseUsesNativeLayoutWithoutChangingVisibleOptions(final Parser.SyntaxProfile profile) throws Exception {
        for (final var options : List.of("verse.custom", "verse,role=custom", "verse")) {
            final var quote = (Quote) parse("[" + options + "]\n____\none\ntwo\n____", profile).body().children().get(0);
            final var visible = options.equals("verse.custom") ? Map.of("role", "verseblock custom") :
                    Map.of("role", options.equals("verse") ? "verseblock" : "custom");
            assertEquals(visible, quote.options());
            assertEquals(visible.keySet(), quote.options().keySet());
            assertEquals(visible.hashCode(), quote.options().hashCode());
            assertEquals(new Quote(quote.children(), visible), quote);
            assertEquals(ParsingOptions.Layout.VERSE, ParsingOptions.layout(quote.options()));
            final var renderer = new AsciidoctorLikeHtmlRenderer(htmlConfiguration());
            renderer.visitQuote(quote);
            final var dom = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new InputSource(new StringReader(renderer.result())));
            assertEquals(1, dom.getElementsByTagName("pre").getLength(), renderer.result());
            assertEquals(0, dom.getElementsByTagName("blockquote").getLength(), renderer.result());
            assertEquals(options.equals("verse") ? "verseblock" : "verseblock custom",
                    dom.getDocumentElement().getAttribute("class"));
            assertEquals("one\ntwo", dom.getElementsByTagName("pre").item(0).getTextContent());
        }
        final var quote = (Quote) parse("[quote.custom]\n____\none\ntwo\n____", profile).body().children().get(0);
        assertEquals(Map.of("role", "quoteblock custom"), quote.options());
        assertEquals(ParsingOptions.Layout.QUOTE, ParsingOptions.layout(quote.options()));
        assertTrue(html(parse("[quote.custom]\n____\none\ntwo\n____", profile)).contains("<blockquote>"));
    }

    @Test
    void manualQuoteWithVerseLookingCustomRoleDoesNotGainNativeLayout() {
        final var quote = new Quote(List.of(new Text(List.of(), "one\ntwo", Map.of())), Map.of("role", "verseblock custom"));
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visitQuote(quote);
        assertTrue(renderer.result().contains("<blockquote>"), renderer.result());
        assertFalse(renderer.result().contains("<pre"));
        assertNull(ParsingOptions.layout(quote.options()));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void retainedDetailsHasTheSameEnvelopeAsThePhysicalPlainParagraph(final Parser.SyntaxProfile profile) {
        final var plain = html(parse("[example%collapsible]\nshared 1", profile));
        final var retained = html(parse("[example%collapsible]\nshared {counter:seq}", profile));
        assertEquals(plain, retained);
        assertTrue(retained.contains("<details>\n<summary class=\"title\">Details</summary>\n<div class=\"content\">\nshared 1"), retained);
        assertFalse(retained.contains("<p>"), retained);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void detailsTitleExecutesBeforeBodyAndEffectsBeforeCancellationAreNotRepeated(final Parser.SyntaxProfile profile) {
        final var source = ".Title {counter:seq}\n[example%collapsible]\ntext {counter:seq}\n\nnext {counter:seq}";
        final var html = html(parse(source, profile));
        assertTrue(html.contains("<summary class=\"title\">Title 1</summary>"), html);
        assertTrue(html.contains("text 2"), html);
        assertTrue(html.contains("next 3"), html);
        final var dropped = html(parse(":attribute-missing: drop-line\n\n.Title {counter:seq}\n[example%collapsible]\n{counter:seq} {missing}\nkept {counter:seq}\n\nnext {counter:seq}", profile));
        assertTrue(dropped.contains("Title 1"), dropped);
        assertTrue(dropped.contains("kept 3"), dropped);
        assertTrue(dropped.contains("next 4"), dropped);
        final var md = markdown(parse(source, profile));
        assertTrue(md.contains("Title 1"), md);
        assertTrue(md.contains("text 2"), md);
        assertTrue(md.contains("next 3"), md);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void fieldProjectionUnescapesOnlyNativeClosingBracketsAndNeverReentersAttributes(final Parser.SyntaxProfile profile) {
        final var escaped = parse("{counter:seq} footnote:[rich *note* with \\] end]\n\nafter {counter:seq}", profile);
        final var html = html(escaped);
        assertTrue(html.contains("rich <strong>note</strong> with ] end"), html);
        assertFalse(html.contains("\\]"), html);
        assertTrue(markdown(escaped).contains("[^1]: rich **note** with \\] end"));

        final var document = parse(":value: *literal* {counter:seq}\n\n{counter:seq} footnote:[rich *note* {value}]\n\nafter {counter:seq}", profile);
        final var output = html(document);
        assertTrue(output.contains("<p>2 "), output);
        assertTrue(output.contains("rich <strong>note</strong> *literal* 1"), output);
        assertTrue(output.contains("after 3"), output);
        final var md = markdown(document);
        assertTrue(md.contains("[^1]: rich **note** \\*literal\\* 1"), md);
        assertTrue(md.contains("after 3"), md);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void protectedRawFieldIsConsumedWithoutSpecialCharacterOrMacroReentry(final Parser.SyntaxProfile profile) {
        final var document = parse("{counter:seq} footnote:[rich *note* pass:[<b>&raw</b>]]\n\nafter {counter:seq}", profile);
        final var html = html(document);
        assertTrue(html.contains("rich <strong>note</strong> <b>&raw</b>"), html);
        assertTrue(html.contains("after 2"), html);
        final var md = markdown(document);
        assertTrue(md.contains("[^1]: rich **note** <b>&raw</b>"), md);
        assertTrue(md.contains("after 2"), md);
    }

    @Test
    void inlineFieldMapProjectionUsesTheSelectedKeyNotEqualContent() {
        for (final var key : List.of("", "opts")) {
            final var entries = Map.of(key, "same");
            final var first = ParsingOptions.retainInlineField(entries, key, new Text(List.of(), "first", Map.of()));
            final var second = ParsingOptions.retainInlineField(entries, key, new Text(List.of(), "second", Map.of()));
            assertEquals(entries, first);
            assertEquals(first, second);
            assertEquals(entries.hashCode(), first.hashCode());
            assertEquals(entries.entrySet(), first.entrySet());
            assertSame(ParsingOptions.inlineField(first), ParsingOptions.inlineField(ParsingOptions.merge(first, second)));
            assertSame(ParsingOptions.inlineField(second), ParsingOptions.inlineField(ParsingOptions.merge(second, first)));
            assertSame(ParsingOptions.inlineField(first), ParsingOptions.inlineField(ParsingOptions.project(new HashMap<>(first), first)));
            assertNull(ParsingOptions.inlineField(ParsingOptions.merge(entries, first)));
            assertNull(ParsingOptions.inlineField(ParsingOptions.project(first, entries)));
            assertSame(ParsingOptions.inlineField(first), ParsingOptions.inlineField(ParsingOptions.project(first, second, Set.of())));
            assertNull(ParsingOptions.inlineField(ParsingOptions.project(Map.of(), first)));
            assertNull(ParsingOptions.inlineField(new HashMap<>(first)));
            assertThrows(UnsupportedOperationException.class, () -> first.put(key, "changed"));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void retainedDetailsRestoresInlineStateWhenBodyExecutionThrows(final Parser.SyntaxProfile profile) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(htmlConfiguration()) {
            private boolean fail = true;

            @Override
            public void visitAttribute(final Attribute attribute) {
                if (fail && attribute.attribute().startsWith("counter:")) {
                    fail = false;
                    throw new IllegalStateException("body failure");
                }
                super.visitAttribute(attribute);
            }
        };
        final var failure = assertThrows(IllegalStateException.class,
                () -> renderer.visit(parse("[example%collapsible]\nshared {counter:seq}", profile)));
        assertEquals("body failure", failure.getMessage());
        renderer.visitText(new Text(List.of(), "after failure", Map.of()));
        assertTrue(renderer.result().contains("<p>after failure</p>"), renderer.result());
    }

    private Document parse(final String source, final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source, new Parser.ParserContext(null));
    }

    private AsciidoctorLikeHtmlRenderer.Configuration htmlConfiguration() {
        return new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true"));
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(htmlConfiguration());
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
