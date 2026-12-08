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

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.MacroFields;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InlineReviewFindingsTest {
    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("nativeFields")
    void consumedNativeFieldsKeepTheirOrigins(final Parser.SyntaxProfile profile, final String macro) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var document = parser.parse(":experimental:\n:v: yes\n\nBefore " + macro + " {v}", new Parser.ParserContext(null));
        final var first = html(document);
        assertTrue(first.contains("yes"), macro + ": " + first);
        assertEquals(first, html(document), macro);
    }

    private static Stream<Arguments> nativeFields() {
        return profiles().flatMap(profile -> Stream.concat(Stream.of("kbd:[*bold*]", "stem:[x^2^]", "asciimath:[x^2^]",
                        "latexmath:[x^2^]", "image:pic.png[*bold*]", "icon:star[*bold*]", "btn:[*bold*]", "menu:File[*bold*]"),
                profile == Parser.SyntaxProfile.BROAD ? Stream.of("custom:[*bold*]") : Stream.empty())
                .map(macro -> Arguments.of(profile, macro)));
    }

    @ParameterizedTest(name = "{0}: {1} tail={3}")
    @MethodSource("nativeRendering")
    void nativeFieldsUseTheirOwnRenderingPolicy(final Parser.SyntaxProfile profile, final String macro,
                                                 final String expected, final String tail) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var document = parser.parse(":experimental:\n:v: yes\n\nBefore " + macro + tail, new Parser.ParserContext(null));
        final var rendered = html(document);
        assertTrue(rendered.contains(expected), rendered);
        assertEquals(rendered, html(document));
    }

    private static Stream<Arguments> nativeRendering() {
        return profiles().flatMap(profile -> Stream.of(
                        new String[]{"kbd:[*bold*]", "<kbd><strong>bold</strong></kbd>"},
                        new String[]{"kbd:[*Ctrl*+X]", "<kbd><strong>Ctrl</strong></kbd>+<kbd>X</kbd>"},
                        new String[]{"btn:[*bold*]", "<b class=\"button\"><strong>bold</strong></b>"},
                        new String[]{"menu:File[*bold*]", "<b class=\"menuitem\"><strong>bold</strong></b>"},
                        new String[]{"stem:[x^2^]", "\\$x^2^\\$"},
                        new String[]{"latexmath:[x^2^]", "\\(x^2^\\)"},
                        new String[]{"asciimath:[x^2^]", "\\$x^2^\\$"},
                        new String[]{"stem:[x^2^ < {v}]", "\\$x^2^ &lt; {v}\\$"},
                        new String[]{"image:pic.png[*bold*,title=\"*Title*\"]", "alt=\"<strong>bold</strong>\" title=\"<strong>Title</strong>\""},
                        new String[]{"image:pic.png[alt=\"*bold*\"]", "alt=\"<strong>bold</strong>\""},
                        new String[]{"image:pic.png[\"A & B < C\"]", "alt=\"A &amp; B &lt; C\""},
                        new String[]{"image:pic.png[\"*{empty}*\"]", "alt=\"<strong></strong>\""},
                        new String[]{"image:pic.png[\"+++A,B+++\"]", "alt=\"A,B\""},
                        new String[]{"image:pic.png[\"*same*\",title=\"*same*\"]", "alt=\"<strong>same</strong>\" title=\"<strong>same</strong>\""},
                        new String[]{"image:pic.png[alt=\"*named*\",title=\"*keep*\",title=None]", "alt=\"<strong>named</strong>\" title=\"<strong>keep</strong>\""},
                        new String[]{"kbd:[+++*raw*+++ *bold*]", "<kbd>*raw* <strong>bold</strong></kbd>"},
                        new String[]{"kbd:[*{empty}*]", "<kbd><strong></strong></kbd>"},
                        new String[]{"kbd:[*{v}*]", "<kbd><strong>yes</strong></kbd>"})
                .flatMap(pair -> Stream.of("", " {v}").map(tail -> Arguments.of(profile, pair[0], pair[1], tail))));
    }

    @ParameterizedTest
    @MethodSource("profiles")
    void nativeFieldsRespectExplicitPhaseOrder(final Parser.SyntaxProfile profile) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var ordered = html(parser.parse(":experimental:\n:v: yes\n\n[subs=\"specialcharacters,quotes,attributes,macros\"]\n" +
                "kbd:[*{v}*] stem:[x^2^] image:pic.png[*bold*]", new Parser.ParserContext(null)));
        assertTrue(ordered.contains("<kbd><strong>yes</strong></kbd>"), ordered);
        assertTrue(ordered.contains("\\$x^2^\\$"), ordered);
        assertTrue(ordered.contains("alt=\"<strong>bold</strong>\""), ordered);
        final var macrosFirst = html(parser.parse(":experimental:\n\n[subs=\"macros,quotes,attributes\"]\nkbd:[*bold*]",
                new Parser.ParserContext(null)));
        assertTrue(macrosFirst.contains("<kbd>*bold*</kbd>"), macrosFirst);
    }

    @ParameterizedTest
    @MethodSource("profiles")
    void nativeAndGenericFieldsKeepFormattingTypedNotEmbeddedInStrings(final Parser.SyntaxProfile profile) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var document = parser.parse(":experimental:\n:v: yes\n\nkbd:[*bold*] image:pic.png[*bold*] " +
                (profile == Parser.SyntaxProfile.BROAD ? "custom:[*bold*] " : "") + "{v}", new Parser.ParserContext(null));
        final var macros = document.body().children().stream().flatMap(InlineReviewFindingsTest::macros).toList();
        assertEquals(profile == Parser.SyntaxProfile.BROAD ? 3 : 2, macros.size());
        for (final var macro : macros) {
            assertTrue(!macro.label().contains("<strong>") && macro.options().values().stream().noneMatch(value -> value.contains("<strong>")), macro.toString());
            assertEquals(Map.copyOf(macro.options()), macro.options());
            assertEquals(Map.copyOf(macro.options()).hashCode(), macro.options().hashCode());
            if ("image".equals(macro.name())) {
                assertTrue(ParsingOptions.optionList(macro.options()) != null);
            } else {
                assertTrue(ParsingOptions.inlineField(macro.options()) != null);
            }
        }
    }

    private static Stream<Macro> macros(final Element element) {
        if (element instanceof Macro macro) {
            return Stream.of(macro);
        }
        if (element instanceof Paragraph paragraph) {
            return paragraph.children().stream().flatMap(InlineReviewFindingsTest::macros);
        }
        return Stream.empty();
    }

    @ParameterizedTest
    @MethodSource("profiles")
    void nativeLabelsDoNotReplayCountersOrRequoteLateValues(final Parser.SyntaxProfile profile) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var document = parser.parse(":experimental:\n:v: *late*\n\nBefore kbd:[{v} {counter:seq}] btn:[{counter:seq}] after {counter:seq}",
                new Parser.ParserContext(null));
        final var rendered = html(document);
        assertTrue(rendered.contains("*late* 1</kbd>"), rendered);
        assertTrue(rendered.contains(">2</b>"), rendered);
        assertTrue(rendered.contains("after 3"), rendered);
        assertEquals(rendered, html(document));
    }

    @ParameterizedTest
    @MethodSource("profiles")
    void markdownConsumesTypedNativeLabels(final Parser.SyntaxProfile profile) {
        final var document = new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(
                ":experimental:\n:v: yes\n\nBefore kbd:[*bold*] btn:[_go_] menu:File[*Open*] stem:[x^2^] {v}",
                new Parser.ParserContext(null));
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        final var rendered = renderer.result();
        assertTrue(rendered.contains("**bold**"), rendered);
        assertTrue(rendered.contains("*go*"), rendered);
        assertTrue(rendered.contains("$x^2^$"), rendered);
    }

    @ParameterizedTest(name = "{0}: {1} {2}")
    @MethodSource("registeredFields")
    void parsedFieldsRetainEmptyQuoteEdgesAtParseAndRenderTime(
            final Parser.SyntaxProfile profile, final MacroFields.Mode mode, final String content) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile)
                .registerInlineParser("wrap", InlineStage.MACROS, Precedence.BEFORE_BUILTINS, () -> input -> {
                    if (!input.text().startsWith("wrap:[")) {
                        return ParseAttempt.decline();
                    }
                    final int end = input.text().indexOf("]", 6);
                    if (end < 0) {
                        return ParseAttempt.decline();
                    }
                    return ParseAttempt.match(end + 1, commit -> List.of(commit.macroFields("client", List.of(
                            new MacroFields.Spec("body", 6, end, mode, "Wrapper label")))));
                }));
        final var document = parser.parse(":v:\n\nwrap:[" + content + "]", new Parser.ParserContext(null));
        final var result = registeredHtml(document);
        assertEquals(result, registeredHtml(document));
        // Exercise the default renderer's retained path as well as an explicit field consumer.
        assertEquals(html(document), html(document));
        if (mode == MacroFields.Mode.PARSED && content.equals("*{v}*")) {
            // The empty lexical value still owns both quote edges.
            assertTrue(result.contains("<strong></strong>"), result);
        } else if (content.equals("plain") || content.equals("*bold*")) {
            assertTrue(result.contains(content.equals("plain") ? "plain" : "bold"), result);
        }
        // Intrinsic-empty is a deferred lifecycle regression: rendering must succeed too.
    }

    private static Stream<Arguments> registeredFields() {
        return profiles().flatMap(profile -> Stream.of(MacroFields.Mode.PARSED, MacroFields.Mode.RAW)
                .flatMap(mode -> Stream.of("*{v}*", "*{empty}*", "*bold*", "plain", "")
                        .map(content -> Arguments.of(profile, mode, content))));
    }

    @ParameterizedTest(name = "{0}: {1} {2}")
    @MethodSource("disabledFamilies")
    void disabledNativeFamilyDoesNotSuppressAfterExtensions(
            final Parser.SyntaxProfile profile, final Precedence precedence, final InlineStage stage) {
        final var token = stage == InlineStage.MACROS ? "*token*" : "<token>";
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile)
                .registerInlineParser("punctuation", stage, precedence, () -> input ->
                        input.text().startsWith(token) ? ParseAttempt.match(token.length(), commit ->
                                List.of(new Text(List.of(), "EXT", Map.of()))) : ParseAttempt.decline()));
        final var result = html(parser.parse("[subs=" + stage.name().toLowerCase(Locale.ROOT) + "]\n" + token,
                new Parser.ParserContext(null)));
        assertTrue(result.contains(">EXT</p>"), result);
    }

    private static Stream<Arguments> disabledFamilies() {
        return profiles().flatMap(profile -> Arrays.stream(Precedence.values())
                .flatMap(precedence -> Stream.of(InlineStage.MACROS, InlineStage.QUOTES)
                        .map(stage -> Arguments.of(profile, precedence, stage))));
    }

    @ParameterizedTest(name = "{0}: trailing '{1}'")
    @MethodSource("warningSources")
    void stagedPassWarningsAreOnceOnlyAndParseOwned(final Parser.SyntaxProfile profile, final String tail) {
        final var warnings = new ArrayList<String>();
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile).setWarning(warnings::add));
        final var document = parser.parse(":v: yes\n\npass:bogus,q[*bold*] / pass:callouts[<x>]" + tail,
                new Parser.ParserContext(null));
        final var expected = List.of("invalid substitution type for passthrough macro: bogus",
                "invalid substitution type for passthrough macro: callouts");
        assertEquals(expected, warnings, tail);
        final var result = html(document);
        assertTrue(result.contains("<strong>bold</strong>"), result);
        assertEquals(result, html(document));
        assertEquals(expected, warnings, "Rendering must not repeat parser warnings");
    }

    private static Stream<Arguments> warningSources() {
        return profiles().flatMap(profile -> Stream.of("", " {v}", " {empty}")
                .map(tail -> Arguments.of(profile, tail)));
    }

    private static Stream<Parser.SyntaxProfile> profiles() {
        return Arrays.stream(Parser.SyntaxProfile.values());
    }

    private static String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private static String registeredHtml(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true"))) {
            @Override
            public void visitMacro(final Macro macro) {
                if ("client".equals(macro.name())) {
                    writeRegisteredField(macro, "body");
                } else {
                    super.visitMacro(macro);
                }
            }
        };
        renderer.visit(document);
        return renderer.result();
    }
}
