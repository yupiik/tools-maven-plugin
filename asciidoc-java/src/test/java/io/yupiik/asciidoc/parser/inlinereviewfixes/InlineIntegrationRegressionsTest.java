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
package io.yupiik.asciidoc.parser.inlinereviewfixes;

import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InlineIntegrationRegressionsTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void keyboardDelimitersDoNotOpenAPassInTheNextLabel(final Parser.SyntaxProfile profile) {
        final var document = parser(profile).parse(":experimental:\n\nPress kbd:[Ctrl++], kbd:[+] and kbd:[Ctrl+T].",
                new Parser.ParserContext(null));
        final var html = html(document);
        assertTrue(html.contains("<kbd>Ctrl</kbd> + <kbd>+</kbd>"), html);
        assertTrue(html.contains("<kbd>Ctrl</kbd> + <kbd>T</kbd>"), html);
        final var markdown = new GithubFlavoredMarkdownRenderer();
        markdown.visit(document);
        assertTrue(markdown.result().contains("<kbd>Ctrl</kbd>+<kbd>+</kbd>, <kbd>+</kbd> and <kbd>Ctrl</kbd>+<kbd>T</kbd>"), markdown.result());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void opaqueBracketsCannotCloseNativeLabelWindows(final Parser.SyntaxProfile profile) {
        final var rendered = html(parser(profile).parse(":experimental:\n\nBefore kbd:[pass:[a\\]b]] after",
                new Parser.ParserContext(null)));
        assertTrue(rendered.contains("<kbd>a]b</kbd>"), rendered);
        assertTrue(rendered.contains("after"), rendered);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void opaqueMathBracketCannotCloseMarkdownLink(final Parser.SyntaxProfile profile) {
        final var rendered = html(parser(profile).parse("[stem:[*]()", new Parser.ParserContext(null)));
        assertTrue(rendered.contains("<p>[\\$*\\$()</p>"), rendered);
    }

    @ParameterizedTest
    @EnumSource(value = Parser.SyntaxProfile.class, names = "BROAD")
    void markdownLinkLabelKeepsOpaqueMathAndFormatting(final Parser.SyntaxProfile profile) {
        final var rendered = html(parser(profile).parse("[*Math* stem:[x](y)](https://example.test)", new Parser.ParserContext(null)));
        assertTrue(rendered.contains("<a href=\"https://example.test\"><strong>Math</strong> \\$x\\$(y)</a>"), rendered);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void nativeMathAfterLeadingHyphensKeepsItsOpaquePayload(final Parser.SyntaxProfile profile) {
        final var rendered = html(parser(profile).parse("-stem:[#]#", new Parser.ParserContext(null)));
        assertTrue(rendered.contains("<p>-\\$#\\$#</p>"), rendered);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void blockCaptionDoesNotBecomeAnImageTooltip(final Parser.SyntaxProfile profile) {
        final var rendered = html(parser(profile).parse(".Caption\nimage::a.png[A]\n\nimage:b.png[alt=\"  \"]",
                new Parser.ParserContext(null)));
        assertFalse(rendered.contains("title=\"Caption\""), rendered);
        assertTrue(rendered.contains("alt=\"b\""), rendered);
        assertTrue(rendered.contains("Figure 1. Caption"), rendered);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void typedAltDoesNotReplaceTheImageInItsWrapperLink(final Parser.SyntaxProfile profile) {
        final var rendered = html(parser(profile).parse("image::a.png[\"*Alt*\",link=https://example.test]",
                new Parser.ParserContext(null)));
        assertTrue(rendered.contains("<a href=\"https://example.test\""), rendered);
        assertTrue(rendered.contains("<img src=\"a.png\" alt=\"<strong>Alt</strong>\""), rendered);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void orderedNativeFieldsRetainEscapes(final Parser.SyntaxProfile profile) {
        final var document = parser(profile).parse(":name: value\n\nBefore \\image:a.png[] and stem:[x\\]y] " +
                "image:b.png[link=\\{name}]", new Parser.ParserContext(null));
        final var rendered = html(document);
        assertTrue(rendered.contains("image:a.png[]"), rendered);
        assertFalse(rendered.contains("src=\"a.png\""), rendered);
        assertTrue(rendered.contains("x\\]y"), rendered);
        final var markdown = new GithubFlavoredMarkdownRenderer();
        markdown.visit(document);
        assertTrue(markdown.result().contains("]({name})"), markdown.result());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void nativeBlockTitleIsACaptionEvenWhenTheImageHasALink(final Parser.SyntaxProfile profile) {
        for (final var link : new String[]{"", ",link=https://example.test"}) {
            final var rendered = html(parser(profile).parse("image::a.png[A,title=\"*Caption*\"" + link + "]",
                    new Parser.ParserContext(null)));
            assertFalse(rendered.contains(" title=\""), rendered);
            assertTrue(rendered.contains("Figure 1. <strong>Caption</strong>"), rendered);
        }
    }

    @ParameterizedTest
    @EnumSource(value = Parser.SyntaxProfile.class, names = "ASCIIDOCTOR")
    void suffixedMathMacroRetainsItsOpaquePayload(final Parser.SyntaxProfile profile) {
        final var rendered = html(parser(profile).parse("x_stem:[`s`]", new Parser.ParserContext(null)));
        assertTrue(rendered.contains("x_\\$`s`\\$"), rendered);
        assertFalse(rendered.contains("<code>"), rendered);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void quoteCrossingLinkLabelDoesNotDropTheTail(final Parser.SyntaxProfile profile) {
        final var rendered = html(parser(profile).parse(":url: https://example.test\n\n{url}[a *b] and *c*.",
                new Parser.ParserContext(null)));
        assertTrue(rendered.contains("<a href=\"https://example.test\">a <strong>b</a> and *c</strong>."), rendered);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void standaloneReferenceKeepsItsFormattedLabel(final Parser.SyntaxProfile profile) {
        final var rendered = html(parser(profile).parse("<<x,*Quick*>>", new Parser.ParserContext(null)));
        assertTrue(rendered.contains("href=\"#x\"><strong>Quick</strong></a>"), rendered);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void referenceInRunningTextKeepsItsFormattedLabel(final Parser.SyntaxProfile profile) {
        final var rendered = html(parser(profile).parse("see <<x,*Quick*>> now", new Parser.ParserContext(null)));
        assertTrue(rendered.contains("see <a href=\"#x\"><strong>Quick</strong></a> now"), rendered);
    }
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void escapedReferencesAreLiteralWithoutSuppressingLabelFormatting(final Parser.SyntaxProfile profile) {
        final var rendered = html(parser(profile).parse("a \\<<x,Quick>> b \\<<x>> c \\<<x,*Quick*>> d",
                new Parser.ParserContext(null)));
        assertTrue(rendered.contains("a &lt;&lt;x,Quick&gt;&gt; b &lt;&lt;x&gt;&gt; c &lt;&lt;x,<strong>Quick</strong>&gt;&gt; d"), rendered);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void escapedReferencesStayLiteralInCodeSpans(final Parser.SyntaxProfile profile) {
        final var rendered = html(parser(profile).parse("`\\<<x,Q>>` and `\\<<x>>`", new Parser.ParserContext(null)));
        assertTrue(rendered.contains("<code>&lt;&lt;x,Q&gt;&gt;</code> and <code>&lt;&lt;x&gt;&gt;</code>"), rendered);
    }


    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void escapedBareUrlDropsOnlyTheBackslash(final Parser.SyntaxProfile profile) {
        final var rendered = html(parser(profile).parse("Before \\https://example.test after", new Parser.ParserContext(null)));
        assertTrue(rendered.contains("Before <a href=\"https://example.test\""), rendered);
        assertTrue(rendered.contains("</a> after"), rendered);
    }

    private static Parser parser(final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile));
    }

    private static String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "nofooter", "true")));
        renderer.visit(document);
        return renderer.result();
    }
}
