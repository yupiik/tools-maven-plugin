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
package io.yupiik.asciidoc.parser.codequotecompletion;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ruby 2.0.26 HTML witnesses; native Markdown deliberately retains authored raw angles. */
class CodeQuoteBoundaryTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void exactLiteralTagRowRetainsStarsAndTypedCodeOrigin(final Parser.SyntaxProfile profile) {
        checkCode(profile, "<b>*bold*</b>", "&lt;b&gt;*bold*&lt;/b&gt;", "<b>*bold*</b>");
        final var document = parse(profile, "Value `<b>*bold*</b>` end.", false, new ArrayList<>());
        final var code = (Code) ((Paragraph) document.body().children().get(0)).children().get(1);
        assertNotNull(ParsingOptions.lexical(code.options()));
        assertEquals(Map.of(), code.options());
        assertEquals("<b>*bold*</b>", code.value());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void boundariesAreCharacterGrammarNotTagRecognition(final Parser.SyntaxProfile profile) {
        assertAll(
                () -> checkCode(profile, "<node>_italic_</node>", "&lt;node&gt;_italic_&lt;/node&gt;", "<node>_italic_</node>"),
                () -> checkCode(profile, ">*bold*<", "&gt;*bold*&lt;", ">*bold*<"),
                () -> checkCode(profile, "<*bold*>", "&lt;*bold*&gt;", "<*bold*>"),
                () -> checkCode(profile, "&*bold*&", "&amp;*bold*&amp;", "&*bold*&"),
                () -> checkCode(profile, "&gt;*bold*&lt;", "&gt;*bold*&lt;", "&gt;*bold*&lt;"),
                () -> checkCode(profile, "<tag>#mark#</tag>", "&lt;tag&gt;#mark#&lt;/tag&gt;", "<tag>#mark#</tag>"),
                () -> checkCode(profile, "><*bold*>", "&gt;&lt;*bold*&gt;", "><*bold*>"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void legalUnconstrainedAndWhitespaceBoundariesStillOpen(final Parser.SyntaxProfile profile) {
        assertAll(
                () -> checkCode(profile, "<tag>**bold**</tag>", "&lt;tag&gt;<strong>bold</strong>&lt;/tag&gt;", "<tag>**bold**</tag>"),
                () -> checkCode(profile, "<tag>__italic__</tag>", "&lt;tag&gt;<em>italic</em>&lt;/tag&gt;", "<tag>*italic*</tag>"),
                () -> checkCode(profile, "<tag>##mark##</tag>", "&lt;tag&gt;<mark>mark</mark>&lt;/tag&gt;", "<tag><mark>mark</mark></tag>"),
                () -> checkCode(profile, "> *bold* <", "&gt; <strong>bold</strong> &lt;", "> **bold** <"),
                () -> checkCode(profile, ">*bold*< _yes_", "&gt;*bold*&lt; <em>yes</em>", ">*bold*< *yes*"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void rawPassSlotsAreNotLiteralTagText(final Parser.SyntaxProfile profile) {
        assertAll(
                () -> checkCode(profile, "+++<tag>+++*bold*+++</tag>+++", "<tag><strong>bold</strong></tag>", "<tag>**bold**</tag>"),
                () -> checkCode(profile, "+<tag>+*bold*+</tag>+", "&lt;tag&gt;<strong>bold</strong>&lt;/tag&gt;", "&lt;tag&gt;**bold**&lt;/tag&gt;"),
                () -> checkCode(profile, "pass:[<tag>]*bold*pass:[</tag>]", "<tag><strong>bold</strong></tag>", "<tag>**bold**</tag>"),
                () -> checkCode(profile, "+++<b>*bold*</b>+++", "<b>*bold*</b>", "<b>*bold*</b>"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void rolePrefixHasItsOwnConstrainedBoundary(final Parser.SyntaxProfile profile) {
        checkCode(profile, "<tag>[.red]*bold*</tag>", "&lt;tag&gt;[.red]<strong>bold</strong>&lt;/tag&gt;",
                "<tag>[.red]**bold**</tag>");
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void ordinaryProductionWithKnownAttributeUsesTheSameBoundary(final Parser.SyntaxProfile profile) {
        for (final boolean decline : List.of(false, true)) {
            final var configuration = configuration(profile, decline, new int[2]).setGlobalAttributes(Map.of("tail", "end"));
            final var document = new Parser(configuration).parse("Value `<b>*bold*</b>` {tail}.", new Parser.ParserContext(null));
            assertEquals(htmlParagraph("Value <code>&lt;b&gt;*bold*&lt;/b&gt;</code> end."), html(document));
            assertEquals("Value `<b>*bold*</b>` end.\n", markdown(document));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void selectedQuotesDoNotAcquireDefaultSpecialCharacterBoundaries(final Parser.SyntaxProfile profile) {
        for (final boolean decline : List.of(false, true)) {
            final var quotes = parse(profile, "[subs=quotes]\nValue `<b>*bold*</b>` end.", decline, new ArrayList<>());
            assertEquals(htmlParagraph("Value <code><b><strong>bold</strong></b></code> end."), html(quotes));
            assertEquals("Value `<b>**bold**</b>` end.\n", markdown(quotes));
            final var encoded = parse(profile, "[subs=\"specialcharacters,quotes\"]\nValue `<b>*bold*</b>` end.", decline, new ArrayList<>());
            assertEquals(htmlParagraph("Value <code>&lt;b&gt;*bold*&lt;/b&gt;</code> end."), html(encoded));
            assertEquals("Value `&lt;b&gt;*bold*&lt;/b&gt;` end.\n", markdown(encoded));
        }
    }

    private void checkCode(final Parser.SyntaxProfile profile, final String input, final String html, final String markdown) {
        for (final var delimiter : List.of("`", "``")) {
            for (final var suffix : List.of("", "{counter2:quoteboundary}")) {
                final var source = "Value " + delimiter + input + delimiter + " end." + suffix;
                final var plainSpans = new ArrayList<SourceSpan>();
                final var declinedSpans = new ArrayList<SourceSpan>();
                final var plain = parse(profile, source, false, plainSpans);
                final var declined = parse(profile, source, true, declinedSpans);
                assertAll(source,
                        () -> assertEquals(htmlParagraph("Value <code>" + html + "</code> end."), html(plain)),
                        () -> assertEquals(html(plain), html(declined)),
                        () -> assertEquals("Value `" + markdown + "` end.\n", markdown(plain)),
                        () -> assertEquals(markdown(plain), markdown(declined)),
                        () -> assertEquals(plainSpans, declinedSpans),
                        () -> assertEquals(List.of(new SourceSpan(Path.of("quote-boundary.adoc"), 1, 1, source)), plainSpans));
            }
        }
    }

    private Document parse(final Parser.SyntaxProfile profile, final String source, final boolean decline, final List<SourceSpan> spans) {
        final var calls = new int[2];
        final var document = new Parser(configuration(profile, decline, calls)).parse(Path.of("quote-boundary.adoc"), source.lines().toList(),
                new Parser.ParserContext(null, (element, span) -> spans.add(span)));
        if (decline) {
            // Registrations execute during retained rendering, not necessarily ordinary AST production.
            html(document);
            assertTrue(calls[0] > 0);
            if (!source.startsWith("[subs=")) {
                assertTrue(calls[1] > 0);
            }
        }
        return document;
    }

    private Parser.Configuration configuration(final Parser.SyntaxProfile profile, final boolean decline, final int[] calls) {
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        if (decline) {
            configuration.registerInlineParser("quote-boundary-quotes", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS,
                    () -> input -> { calls[0]++; return ParseAttempt.decline(); });
            configuration.registerInlineParser("quote-boundary-macros", InlineStage.MACROS, Precedence.AFTER_BUILTINS,
                    () -> input -> { calls[1]++; return ParseAttempt.decline(); });
        }
        return configuration;
    }

    private String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")).setSkipGlobalContentWrapper(true));
        renderer.visit(document);
        return renderer.result();
    }

    private String htmlParagraph(final String content) {
        return " <div class=\"paragraph\">\n <p>" + content + "</p>\n </div>\n";
    }
}
