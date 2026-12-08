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
package io.yupiik.asciidoc.parser.oraclereplacements;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exact inputs independently executed by .yca/outputs/oracle-inline-replacements/capture.rb before expectations. */
class OracleInlineReplacementsTest {
    private static final Parser.ParserContext CONTEXT = new Parser.ParserContext(null);
    private static final String ELLIPSIS = "\u2026\u200b";
    private static final String HTML_ELLIPSIS = "&hellip;&#8203;";
    private static final String NORMAL = "Text (C) (R) (TM) ... word--word word -- word can't -> => <- <=.";
    private static final String REPLACED = "Text \u00a9 \u00ae \u2122 " + ELLIPSIS + " word\u2014\u200bword word\u2009\u2014\u2009word can\u2019t \u2192 \u21d2 \u2190 \u21d0.";

    @Test
    void normalReplacementsAreParserOutputVisibleInBothRenderers() {
        assertTrue(html(NORMAL).contains("Text &copy; &reg; &trade; " + HTML_ELLIPSIS + " word&mdash;&#8203;word word&thinsp;&mdash;&thinsp;word can&rsquo;t &rarr; &rArr; &larr; &lArr;."));
        assertEquals(REPLACED, markdown(NORMAL).strip());
    }

    @Test
    void replacementsAlsoApplyInsideQuotedSpans() {
        final var source = "*Wait...* _word--word_ #can't#";
        final var html = html(source);
        assertTrue(html.contains("<strong>Wait" + HTML_ELLIPSIS + "</strong>"), html);
        assertTrue(html.contains("<em>word&mdash;&#8203;word</em>"), html);
        assertTrue(html.contains("<mark>can&rsquo;t</mark>"), html);
        assertTrue(markdown(source).contains("**Wait" + ELLIPSIS + "**"));
    }

    @Test
    void retainedHandlebarsCodeHasTheActualRubyEllipsisAndZeroWidthSpace() throws IOException {
        final var source = "`{{#if cond}}...{{else}}...{{/if}}`";
        final var expected = "{{#if cond}}" + ELLIPSIS + "{{else}}" + ELLIPSIS + "{{/if}}";
        final var htmlExpected = "{{#if cond}}" + HTML_ELLIPSIS + "{{else}}" + HTML_ELLIPSIS + "{{/if}}";
        final var code = assertInstanceOf(Code.class, new Parser().parseBody(source, CONTEXT).children().get(0));
        assertEquals(expected, code.value());
        assertTrue(html(source).contains("<code>" + htmlExpected + "</code>"));
        assertTrue(markdown(source).contains('`' + expected + '`'));
        final var fixture = Files.readString(Path.of("src/test/resources/corpus/fusion/fusion-handlebars.adoc"));
        assertTrue(html(fixture).contains("<code>" + htmlExpected + "</code>"));
        assertTrue(markdown(fixture).contains(expected));
    }

    @Test
    void singleAndDoubleBackticksUseNormalReplacementsButNotInsidePlusContent() {
        final var expected = "\u00a9 " + ELLIPSIS + " word\u2014\u200bword can\u2019t \u2192";
        final var htmlExpected = "&copy; " + HTML_ELLIPSIS + " word&mdash;&#8203;word can&rsquo;t &rarr;";
        for (final var delimiter : new String[]{"`", "``"}) {
            final var source = delimiter + "(C) ... word--word can't ->" + delimiter;
            assertTrue(html(source).contains("<code>" + htmlExpected + "</code>"));
            assertTrue(markdown(source).contains(expected));
            final var protectedSource = delimiter + "before... +(C) ... word--word+ after..." + delimiter;
            final var protectedExpected = "before" + ELLIPSIS + " (C) ... word--word after" + ELLIPSIS;
            assertTrue(html(protectedSource).contains("<code>before" + HTML_ELLIPSIS + " (C) ... word--word after" + HTML_ELLIPSIS + "</code>"), html(protectedSource));
            assertTrue(markdown(protectedSource).contains(protectedExpected));
        }
    }

    @Test
    void plusAndRawAndSpecialcharsPassesDoNotReceiveNormalReplacements() {
        final var source = "+(C) ... word--word can't <x>+ / ++(C) ... word--word can't <x>++ / +++(C) ... word--word can't <x>+++";
        assertTrue(html(source).contains("(C) ... word--word can't &lt;x&gt; / (C) ... word--word can't &lt;x&gt; / (C) ... word--word can't <x>"));
        final var passes = "pass:[<b>... -- (C)</b>] / pass:c[<b>... -- (C)</b>]";
        assertTrue(html(passes).contains("<b>... -- (C)</b> / &lt;b&gt;... -- (C)&lt;/b&gt;"));
        assertFalse(markdown(passes).contains(ELLIPSIS));
    }

    @Test
    void replacementEscapesAreLiteralInTextAndCode() {
        final var source = "Text \\(C) \\(R) \\(TM) \\... word\\--word can\\'t \\-> \\=> \\<- \\<=.";
        final var expected = "Text (C) (R) (TM) ... word--word can't -&gt; =&gt; &lt;- &lt;=.";
        assertTrue(html(source).contains(expected), html(source));
        assertFalse(markdown(source).contains(ELLIPSIS));
        final var code = "`\\(C) \\... word\\--word can\\'t \\->`";
        assertTrue(html(code).contains("<code>(C) ... word--word can't -&gt;</code>"), html(code));
        assertTrue(markdown(code).contains("(C) ... word--word can't ->"));
    }

    @Test
    void literalAndListingDefaultsStayVerbatim() {
        final var source = "----\n(C) ... word--word can't ->\n----\n\n....\n(C) ... word--word can't ->\n....";
        assertFalse(html(source).contains(ELLIPSIS));
        assertFalse(markdown(source).contains(ELLIPSIS));
        assertTrue(html(source).contains("(C) ... word--word can't -&gt;"));
    }

    @Test
    void footnoteTextIsNotAnAttributeListAndLegacyFormSplitsOnlyOnce() {
        final var source = "A footnote:[a, b = c, d] B footnote:id[\"a, b\", c] C footnote:id[]";
        final var html = html(source);
        assertTrue(html.contains(". a, b = c, d"), html);
        assertTrue(html.contains(". &quot;a, b&quot;, c"), html);
        assertTrue(markdown(source).contains("[^1]: a, b = c, d"));
        assertTrue(markdown(source).contains("[^id]: \"a, b\", c"));
        final var macro = assertInstanceOf(Macro.class, new Parser().parseBody("footnote:[a, b = c, d]", CONTEXT).children().get(0));
        assertEquals(Map.of("", "a, b = c, d"), macro.options());
        final var legacy = "A footnoteref:[note,a, b = c, d] B footnoteref:[note]";
        assertTrue(html(legacy).contains(". a, b = c, d"));
        assertTrue(markdown(legacy).contains("[^note]: a, b = c, d"));
        final var escaped = "A footnote:[a\\] b, c = d]";
        assertTrue(html(escaped).contains(". a] b, c = d"));
        assertTrue(markdown(escaped).contains("[^1]: a\\] b, c = d"));
    }

    @Test
    void punctuationBoundariesAreNotBlanketDashApostropheOrCaseInsensitiveSymbolRewrites() {
        final var source = "`a--b a---b 1's a'1 ... .... ..... ...... (c) (tm)`";
        final var expected = "a\u2014\u200bb a---b 1\u2019s a'1 " + ELLIPSIS + ' ' + ELLIPSIS + ". " + ELLIPSIS + ".. " + ELLIPSIS + ELLIPSIS + " (c) (tm)";
        final var code = assertInstanceOf(Code.class, new Parser().parseBody(source, CONTEXT).children().get(0));
        assertEquals(expected, code.value());
        assertTrue(markdown(source).contains(expected));
        assertTrue(html(source).contains("a&mdash;&#8203;b a---b 1&rsquo;s a'1 " + HTML_ELLIPSIS + ' ' + HTML_ELLIPSIS + ". " + HTML_ELLIPSIS + ".. " + HTML_ELLIPSIS + HTML_ELLIPSIS + " (c) (tm)"));
    }

    @Test
    void punctuationScansRemainBoundedWhenTrailingBlankPreventsConstrainedCode() {
        final var source = '`' + "word--word ... ".repeat(8192) + '`';
        final var text = assertInstanceOf(Text.class, new Parser().parseBody(source, CONTEXT).children().get(0));
        assertEquals(new Text(List.of(), '`' + "word\u2014\u200bword \u2026\u200b ".repeat(8192) + '`', Map.of()), text);
    }

    private String html(final String source) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
        renderer.visit(new Parser().parse(source, CONTEXT));
        return renderer.result();
    }

    private String markdown(final String source) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(new Parser().parse(source, CONTEXT));
        return renderer.result();
    }
}
