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
package io.yupiik.asciidoc.parser.githubcompositions;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.PassthroughPolicy;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Independent Ruby 2.0.26 inputs and hashes: .yca/outputs/issue142-inline-compositions. */
class Issue142InlineCompositionsTest {
    private final InlineLeafParser leafParser = new InlineLeafParser();
    private static final Parser.ParserContext CONTEXT = new Parser.ParserContext(null);

    @Test
    void exactCommentCompositionRetainsBothContentWords() {
        final var source = "text\n// comment\nmore";
        assertEquals(List.of(new Text(List.of(), "text\nmore", Map.of())), new Parser().parseBody(source, CONTEXT).children());
        final var html = html(source);
        assertTrue(html.contains("<p>text\nmore</p>"), html);
        assertFalse(html.contains("comment"), html);
        assertEquals("text\nmore", markdown(source).strip());
    }

    @Test
    void exactUnquotedBlockValueRetainsEveryEquals() {
        final var paragraph = assertInstanceOf(Text.class, new Parser().parseBody("[foo=a=b]\nparagraph", CONTEXT).children().get(0));
        assertEquals("paragraph", paragraph.value());
        assertEquals("a=b", paragraph.options().get("foo"));
        assertTrue(html("[foo=a=b]\nparagraph").contains("<p>paragraph</p>"));
    }

    @Test
    void exactUnquotedLinkValueRetainsEveryEqualsAndItsLabel() {
        final var source = "link:url[text,foo=a=b]";
        final var link = assertInstanceOf(Link.class, new Parser().parseBody(source, CONTEXT).children().get(0));
        assertEquals("url", link.url());
        assertEquals("a=b", link.options().get("foo"));
        assertEquals("text", assertInstanceOf(Text.class, link.label()).value());
        assertTrue(html(source).contains("href=\"url\">text</a>"));
        assertEquals("[text](url)", markdown(source).strip());
    }

    @Test
    void exactVisibleAndHiddenIndextermsUseTheExistingSemanticMacros() {
        final var source = "((visible)) (((hidden)))";
        final var paragraph = assertInstanceOf(Paragraph.class, new Parser().parseBody(source, CONTEXT).children().get(0));
        assertEquals(List.of(new Macro("indexterm2", "", Map.of("", "visible"), true),
                new Text(List.of(), " ", Map.of()), new Macro("indexterm", "", Map.of("", "hidden"), true)), paragraph.children());
        assertEquals(new Parser().parseBody("indexterm2:[visible] indexterm:[hidden]", CONTEXT),
                new Parser().parseBody(source, CONTEXT));
        // HTML's existing macro adapter still needs its separate renderer-owner correction.
        assertEquals("visible", markdown(source).strip());
    }

    @Test
    void surroundingTextAndHiddenIndexLevelsAreNotLost() {
        final var source = "Before ((visible)) and (((hidden, secondary, tertiary))) after.";
        assertEquals(new Parser().parseBody("Before indexterm2:[visible] and indexterm:[hidden, secondary, tertiary] after.", CONTEXT),
                new Parser().parseBody(source, CONTEXT));
        assertEquals("Before visible and  after.", markdown(source).strip());
    }

    @Test
    void quotedVisibleTermsAndUnclosedParenthesesComposeWithoutConsumingOrdinaryText() {
        final var source = "*((bold))* ((two words)) (((hidden))) ((unclosed) (ordinary)";
        assertEquals("**bold** two words  ((unclosed) (ordinary)", markdown(source).strip());
    }

    @Test
    void escapedAndOpaqueIndexSyntaxStaysLiteral() {
        final var source = "\\((escaped)) +((literal))+ ++(((opaque)))++ pass:[((raw))] indexterm:[hidden] indexterm2:[visible]";
        assertEquals("((escaped)) ((literal)) (((opaque))) ((raw))  visible", markdown(source).strip());
        assertEquals("(hidden)", markdown("\\(((hidden)))").strip());
    }

    @Test
    void indextermsRespectMacroFamilySelection() {
        assertEquals(List.of(new Text(List.of(), "Before ", Map.of()),
                        new Macro("indexterm2", "", Map.of("", "visible"), true),
                        new Text(List.of(), " and ", Map.of()),
                        new Macro("indexterm", "", Map.of("", "hidden"), true),
                        new Text(List.of(), " after.", Map.of())),
                leafParser.parse("Before ((visible)) and (((hidden))) after.", Family.MACROS, Map.of(), PassthroughPolicy.LITERAL));
        assertEquals(List.of(new Text(List.of(), "Before ((visible)) and (((hidden))) after.", Map.of())),
                leafParser.parse("Before ((visible)) and (((hidden))) after.", Family.QUOTES, Map.of(), PassthroughPolicy.LITERAL));
    }

    @Test
    void manyUnclosedIndexOpenersRemainOrdinaryText() {
        final var source = "before " + "((unclosed ".repeat(20_000) + "after";
        assertEquals(List.of(new Text(List.of(), source, Map.of())), new Parser().parseBody(source, CONTEXT).children());
    }

    @Test
    void exactVisibleBuiltinsAreRenderedAsCharactersNotTheirNames() {
        final var html = html("{plus} / {nbsp} / {empty}");
        assertTrue(html.contains("<p>&#43; / &#160; / </p>"), html);
        assertFalse(html.contains("{plus}"), html);
        assertFalse(html.contains("{nbsp}"), html);
        assertFalse(html.contains("{empty}"), html);
    }

    @Test
    void generatedPlusDoesNotBecomeAFormattingOrPassthroughDelimiter() {
        final var html = html("left{empty}right {plus}*bold*{plus} A{nbsp}B");
        assertTrue(html.contains("leftright &#43;*bold*&#43; A&#160;B"), html);
        assertFalse(html.contains("<strong>"), html);
    }

    @Test
    void escapedBuiltinsAndPassSubstitutionHooksKeepTheirBoundaries() {
        final var html = html("\\{plus} +{plus}+ pass:[{nbsp}] pass:a[{plus} / {nbsp} / {empty}]");
        assertTrue(html.contains("{plus} {plus} {nbsp} &#43; / &#160; / "), html);
    }

    @Test
    void explicitBuiltinValuesWinButUnsettingRestoresTheIntrinsicReplacement() {
        final var overridden = html(":plus: custom\n:nbsp: gap\n:empty: filled\n\n{plus} / {nbsp} / {empty} pass:a[{plus} / {nbsp} / {empty}]");
        assertTrue(overridden.contains("custom / gap / filled custom / gap / filled"), overridden);
        final var unset = html(":plus!:\n:nbsp!:\n:empty!:\n\n{plus} / {nbsp} / {empty} pass:a[{plus} / {nbsp} / {empty}]");
        assertTrue(unset.contains("&#43; / &#160; /  &#43; / &#160; / "), unset);
    }

    @Test
    void nonIconCalloutsRetainCommentPrefixesWithOrWithoutLanguage() {
        for (final var language : List.of("", ",java", ",sh")) {
            for (final var line : List.of("start(); // <1>", "key=value # <1>")) {
                final var source = "[source" + language + "]\n----\n" + line + "\n----\n<1> note";
                final var code = assertInstanceOf(Code.class, new Parser().parseBody(source, CONTEXT).children().get(0));
                assertEquals(line.substring(0, line.length() - 4) + "\n", code.value());
                assertEquals(1, code.lineCallOuts().size());
                assertEquals(1, code.lineCallOuts().get(0).get(0).number());
                final var html = html(source);
                assertTrue(html.contains(line.startsWith("start") ? "start(); //" : "key=value #"), html);
                assertTrue(html.contains("note"), html);
                assertFalse(html.contains("&lt;1&gt;"), html);
            }
        }
    }

    private String html(final String source) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(new Parser().parse(source, CONTEXT));
        return renderer.result();
    }

    private String markdown(final String source) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(new Parser().parse(source, CONTEXT));
        return renderer.result();
    }
}
