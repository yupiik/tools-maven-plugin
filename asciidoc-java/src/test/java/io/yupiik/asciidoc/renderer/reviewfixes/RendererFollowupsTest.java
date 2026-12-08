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
package io.yupiik.asciidoc.renderer.reviewfixes;

import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RendererFollowupsTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void listMarkersInsideJoinedParagraphsRemainInline(final Parser.SyntaxProfile profile) {
        for (final var marker : List.of("::", ";;")) {
            final var source = "The *main* options:\n`--in`" + marker + " the input\n`--out`" + marker + " the output";
            final var html = html(profile, source, Map.of("noheader", "true"));
            assertTrue(html.contains("<p>The <strong>main</strong> options:\n<code>--in</code>" + marker +
                    " the input\n<code>--out</code>" + marker + " the output</p>"), html);
            final var markdown = markdown(profile, source, Map.of());
            assertTrue(markdown.contains("The **main** options:\n`--in`" + marker +
                    " the input\n`--out`" + marker + " the output"), markdown);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void ordinaryLinkLabelsEscapeMarkupAndPreserveAuthoredEntities(final Parser.SyntaxProfile profile) {
        final var html = html(profile, ":v: 1\n\nlink:u.html[`List<String>` & co] {v}\n\nlink:u[R&amp;D &lt;b&gt;]",
                Map.of("noheader", "true"));
        assertTrue(html.contains("<a href=\"u.html\"><code>List&lt;String&gt;</code> &amp; co</a> 1"), html);
        assertTrue(html.contains("<a href=\"u\">R&amp;D &lt;b&gt;</a>"), html);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void inlineCodeDoesNotParseDollarMath(final Parser.SyntaxProfile profile) {
        final var source = "Use `${file:parent}/.done/${file:onlyname}`.";
        final var html = html(profile, source, Map.of());
        assertTrue(html.contains("Use <code>${file:parent}/.done/${file:onlyname}</code>."), html);
        assertFalse(html.contains("MathJax"), html);
        final var markdown = markdown(profile, source, Map.of());
        assertTrue(markdown.contains(source), markdown);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void spacedThematicBreaksRequireEqualGaps(final Parser.SyntaxProfile profile) {
        for (final var source : List.of("- --", "* **", "-  - -")) {
            final var html = html(profile, source, Map.of("noheader", "true"));
            assertTrue(html.contains("<ul>"), html);
            assertFalse(html.contains("<hr"), html);
        }
        final var html = html(profile, "-  -  -\n\n* * *", Map.of("noheader", "true"));
        assertEquals(2, html.split("<hr", -1).length - 1, html);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void cancelledLineCancelsItsAnchorWithoutReplayingCounters(final Parser.SyntaxProfile profile) {
        final var source = ":attribute-missing: drop-line\n\n" + block("+attributes",
                "{counter:seq} {missing} <1>\nkeep {counter:seq} <2>") + "\n\nAfter {counter:seq}.";
        final var markdown = markdown(profile, source, Map.of());
        assertTrue(markdown.contains("```java\nkeep 2 <2>\n```"), markdown);
        assertTrue(markdown.contains("After 3."), markdown);
        final var html = html(profile, source, Map.of());
        assertTrue(html.contains("keep 2 <b class=\"conum\">(2)</b></code>"), html);
        assertFalse(html.contains("<b class=\"conum\">(1)</b>"), html);
        assertTrue(html.contains("After 3."), html);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void insertedNewlineKeepsAnchorOnLastFragmentAndExecutesPassOnce(final Parser.SyntaxProfile profile) {
        final var source = block("+attributes,+macros",
                "{counter:seq} {value} pass:a[{counter:seq}] <1>\nlast {counter:seq} <2>") +
                "\n\nAfter {counter:seq}.";
        final var attributes = Map.of("value", "first\nsecond");
        final var markdown = markdown(profile, source, attributes);
        assertTrue(markdown.contains("1 first\nsecond 3 <1>\nlast 2 <2>\n```"), markdown);
        assertTrue(markdown.contains("After 4."), markdown);
        final var html = html(profile, source, attributes);
        assertTrue(html.contains("1 first\nsecond 3 <b class=\"conum\">(1)</b>\nlast 2 <b class=\"conum\">(2)</b>"), html);
        assertTrue(html.contains("After 4."), html);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void exactReviewCancellationCase(final Parser.SyntaxProfile profile) {
        final var source = ":attribute-missing: drop-line\n\n" + block("+attributes", "{missing} <1>\nkeep <2>");
        assertTrue(markdown(profile, source, Map.of()).contains("```java\nkeep <2>\n```"));
        assertTrue(html(profile, source, Map.of()).contains("keep <b class=\"conum\">(2)</b></code>"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void replacementEligibilityBelongsToEachOrigin(final Parser.SyntaxProfile profile) {
        for (final var marker : List.of("", " <1>")) {
            for (final var example : Map.of(
                    "specialcharacters,attributes,replacements", "\u2192 ->",
                    "attributes,specialcharacters,replacements", "\u2192 \u2192",
                    "attributes,replacements,specialcharacters", "-> ->").entrySet()) {
                final var source = ":value: ->\n\n" + block(example.getKey(), "-> {value}" + marker);
                final var actual = markdown(profile, source, Map.of());
                assertTrue(actual.contains("```java\n" + example.getValue() + marker + "\n```"), example.getKey() + actual);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void authoredAndInsertedEntitiesStayDistinctFromGeneratedEscaping(final Parser.SyntaxProfile profile) {
        final var source = ":value: -> &gt; &amp;lt; &#62;\n\n" + block("specialcharacters,attributes,replacements",
                "-> &gt; &amp;lt; &#62; {value}");
        assertEquals("```java\n\u2192 &gt; &amp;lt; &#62; -> &gt; &lt; &#62;\n```\n", markdown(profile, source, Map.of()));
    }

    @Test
    void softLineMarkersRespectZeroToThreeSpaceIndentationAndFourSpaceBoundary() {
        for (int spaces = 0; spaces <= 4; spaces++) {
            final var indentation = " ".repeat(spaces);
            for (final var example : Map.of("# heading", "\\# heading", "> quote", "\\> quote",
                    "- item", "\\- item", "+ item", "\\+ item", "1) item", "1\\) item", "---", "\\---").entrySet()) {
                final var renderer = new GithubFlavoredMarkdownRenderer();
                renderer.visitParagraph(new Paragraph(List.of(new Text(List.of(),
                        "Intro\n" + indentation + example.getKey(), Map.of())), Map.of()));
                assertEquals("Intro\n" + indentation + (spaces == 4 ? example.getKey() : example.getValue()) + "\n",
                        renderer.result(), spaces + ": " + example.getKey());
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void explicitReplacementsCanConsumeAuthoredEncodedArrows(final Parser.SyntaxProfile profile) {
        final var value = "-&gt; &lt;- \\-&gt; \\&lt;-";
        assertEquals("```java\n\u2192 \u2190 -&gt; &lt;-\n```\n",
                markdown(profile, block("replacements", value), Map.of()));
        assertEquals("```java\n" + value + "\n```\n",
                markdown(profile, block("specialcharacters,replacements", value), Map.of()));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void anchorsDoNotSplitMultilineQuoteGrammar(final Parser.SyntaxProfile profile) {
        final var source = block("+quotes,+attributes", "*first <1>\nsecond* {counter:seq} <2>") +
                "\n\nAfter {counter:seq}.";
        final var html = html(profile, source, Map.of());
        assertTrue(html.contains("<strong>first <b class=\"conum\">(1)</b>\nsecond</strong> 1 <b class=\"conum\">(2)</b>"), html);
        assertTrue(html.contains("After 2."), html);
        final var markdown = markdown(profile, source, Map.of());
        assertTrue(markdown.contains("**first <1>\nsecond** 1 <2>"), markdown);
        assertTrue(markdown.contains("After 2."), markdown);
    }

    private String block(final String subs, final String body) {
        return "[source,java,subs=\"" + subs + "\"]\n----\n" + body + "\n----" +
                (body.contains("<1>") ? "\n<1> Removed or first line." : "") +
                (body.contains("<2>") ? "\n<2> Surviving or second line." : "");
    }

    private String markdown(final Parser.SyntaxProfile profile, final String source, final Map<String, String> attributes) {
        final var renderer = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration().setAttributes(attributes));
        renderer.visit(new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source, new Parser.ParserContext(null)));
        return renderer.result();
    }

    private String html(final Parser.SyntaxProfile profile, final String source, final Map<String, String> attributes) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(attributes));
        renderer.visit(new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source, new Parser.ParserContext(null)));
        return renderer.result();
    }
}
