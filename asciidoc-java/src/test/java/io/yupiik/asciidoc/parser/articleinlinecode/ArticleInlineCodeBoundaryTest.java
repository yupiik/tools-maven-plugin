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
package io.yupiik.asciidoc.parser.articleinlinecode;

import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Asciidoctor 2.0.26 reductions of article inline-code and angle-URL boundaries. */
class ArticleInlineCodeBoundaryTest {
    private static Stream<Arguments> cases() {
        final var cases = List.of(
                Map.entry("`'/'`", "<code>'/'</code>"),
                Map.entry("`'word'`", "<code>'word'</code>"),
                Map.entry("`'foo`", "<code>'foo</code>"),
                Map.entry("`'foo *bold*`", "<code>'foo <strong>bold</strong></code>"),
                Map.entry("``'/'``", "<code>'/'</code>"),
                Map.entry("<https://quarkus.io/guides/writing-extensions>",
                        "<a href=\"https://quarkus.io/guides/writing-extensions\">https://quarkus.io/guides/writing-extensions</a>"),
                Map.entry("<https://maven.apache.org/surefire/maven-surefire-plugin/test-mojo.html#test>.",
                        "<a href=\"https://maven.apache.org/surefire/maven-surefire-plugin/test-mojo.html#test\">https://maven.apache.org/surefire/maven-surefire-plugin/test-mojo.html#test</a>."),
                Map.entry("&lt;https://example.org/a&gt;", "<a href=\"https://example.org/a\">https://example.org/a</a>"),
                Map.entry("`+xref:other.adoc[]+`", "<code>xref:other.adoc[]</code>"),
                Map.entry("pass:[`'/'`]", "`'/'`"));
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of(false, true).flatMap(decline ->
                Stream.of(false, true).flatMap(counter -> cases.stream().map(test ->
                        Arguments.of(profile, decline, counter, test.getKey(), test.getValue())))));
    }

    @ParameterizedTest
    @MethodSource("cases")
    void quoteAndMacroStageBoundariesAreTransparent(final Parser.SyntaxProfile profile, final boolean decline,
                                                    final boolean counter, final String input, final String expected) {
        final var source = "Value " + input + " end." + (counter ? " {counter:article}" : "");
        final var spans = new ArrayList<SourceSpan>();
        final var actual = render(source, profile, decline, spans);
        assertEquals(" <div class=\"paragraph\">\n <p>Value " + expected + " end." + (counter ? " 1" : "") + "</p>\n </div>\n", actual);
        final var otherSpans = new ArrayList<SourceSpan>();
        assertEquals(actual, render(source, profile, !decline, otherSpans));
        assertEquals(spans, otherSpans, "Declining lexical registration must not add source callbacks");
        assertEquals(List.of(new SourceSpan(null, 1, 1, source)), spans);
    }

    private static Stream<Arguments> modes() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of(false, true).map(decline -> Arguments.of(profile, decline)));
    }

    @ParameterizedTest
    @MethodSource("modes")
    void rightApostropheReplacementsCannotStealLaterCode(final Parser.SyntaxProfile profile, final boolean decline) {
        final var source = "The `'00s and werewolves`' desks. The ``class```' static methods, like ``glob``.";
        final var actual = render(source, profile, decline, new ArrayList<>());
        assertEquals(" <div class=\"paragraph\">\n <p>The &rsquo;00s and werewolves&rsquo; desks. The <code>class</code>&rsquo; static methods, like <code>glob</code>.</p>\n </div>\n", actual);
    }

    @ParameterizedTest
    @MethodSource("modes")
    void exactBuildItemsSentenceKeepsLiteralApostrophes(final Parser.SyntaxProfile profile, final boolean decline) {
        final var source = "The value of `endpoint` should be prefixed with `'/'` and reference a file (no trailing `/`).";
        final var actual = render(source, profile, decline, new ArrayList<>());
        assertEquals(" <div class=\"paragraph\">\n <p>The value of <code>endpoint</code> should be prefixed with <code>'/'</code> and reference a file (no trailing <code>/</code>).</p>\n </div>\n", actual);
    }

    private static String render(final String source, final Parser.SyntaxProfile profile, final boolean decline,
                                 final List<SourceSpan> spans) {
        final var config = new Parser.Configuration().setSyntaxProfile(profile);
        if (decline) {
            config.registerInlineParser("quotes", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, () -> input -> ParseAttempt.decline());
            config.registerInlineParser("macros", InlineStage.MACROS, Precedence.AFTER_BUILTINS, () -> input -> ParseAttempt.decline());
        }
        final var document = new Parser(config).parse(source, new Parser.ParserContext(null,
                (element, span) -> spans.add(span)));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")).setSkipGlobalContentWrapper(true));
        renderer.visit(document);
        return renderer.result();
    }
}
