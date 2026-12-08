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
package io.yupiik.asciidoc.parser.passrestorationcompletion;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrdinaryPassRestorationTest {
    private static final String PASS = "pass:m[footnote:[Pass \\] note.]]";
    private static final String EXACT = PASS + " then footnote:[Normal note.]";
    private static final Pattern HTML_DEFINITION = Pattern.compile(
            "<div class=\"footnote\" id=\"_footnotedef_(\\d+)\">\\s*<a[^>]+>\\d+</a>\\. (.*?)\\s*</div>", Pattern.DOTALL);
    private static final Pattern MARKDOWN_DEFINITION = Pattern.compile("^\\[\\^([^]]+)]: (.*)$", Pattern.MULTILINE);

    private static Stream<Arguments> invocations() {
        final var sources = List.of(
                Arguments.of("default", EXACT, List.of("Normal note.", "Pass")),
                Arguments.of("before", "footnote:[Before.] " + EXACT, List.of("Before.", "Normal note.", "Pass")),
                Arguments.of("after", EXACT + " after footnote:[Last.]", List.of("Normal note.", "Last.", "Pass")),
                Arguments.of("macros", "[subs=macros]\n" + EXACT, List.of("Normal note.", "Pass")),
                Arguments.of("normal", "[subs=normal]\n" + EXACT, List.of("Normal note.", "Pass")),
                Arguments.of("macros-attributes", "[subs=\"macros,attributes\"]\n" + EXACT, List.of("Normal note.", "Pass")),
                Arguments.of("normal-pass", EXACT.replace("pass:m[", "pass:n["), List.of("Normal note.", "Pass")),
                Arguments.of("named", "pass:m[footnote:n[Pass \\] discarded.]] then footnote:n[Normal note.]", List.of("Normal note.")),
                Arguments.of("named-before", "footnote:n[First.] pass:m[footnote:n[Pass \\] discarded.]] then footnote:n[Last.]", List.of("First.")),
                Arguments.of("raw", EXACT.replace("pass:m[", "pass:["), List.of("Normal note.")),
                Arguments.of("disabled-pass", EXACT.replace("pass:m[", "pass:n,-m["), List.of("Normal note.")),
                Arguments.of("no-macros", "[subs=-macros]\n" + EXACT, List.of()),
                Arguments.of("unclosed-field", "pass:m[unterminated then footnote:[Normal note.]", List.of()),
                Arguments.of("unclosed-pass", "pass:m[unterminated\n\nfootnote:[Normal note.]", List.of("Normal note.")),
                Arguments.of("cancel-before", ":attribute-missing: drop-line\n\n" + EXACT + " {missing}\nkept footnote:[Kept.]", List.of("Kept.")),
                Arguments.of("cancel-after", ":attribute-missing: drop-line\n\n[subs=\"macros,attributes\"]\n" + EXACT + " {missing}\nkept footnote:[Kept.]", List.of("Normal note.", "Kept.")),
                Arguments.of("role", "See [.marked]#" + PASS + "# then footnote:[Normal note.]", List.of("Normal note.", "Pass")),
                Arguments.of("code", "`" + PASS + "` then footnote:[Normal note.]", List.of("Normal note.", "Pass")),
                Arguments.of("link", "https://x.test[" + PASS + "] then footnote:[Normal note.]", List.of("Normal note.", "Pass")),
                Arguments.of("strong", "*" + PASS + "* then footnote:[Normal note.]", List.of("Normal note.", "Pass")));
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> sources.stream().map(args ->
                Arguments.of(profile, args.get()[0], args.get()[1], args.get()[2])));
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("invocations")
    void actualDefinitionsUseMacroStageBeforeOutsideRestoration(final Parser.SyntaxProfile profile, final String name,
                                                                final String source, final List<String> expected) {
        final var parser = parser(profile);
        final var document = parser.parse(source, new Parser.ParserContext(null));
        final var html = html(document);
        final var markdown = markdown(document);
        assertEquals(expected, definitions(html, HTML_DEFINITION), html);
        assertEquals(expected, definitions(markdown, MARKDOWN_DEFINITION), markdown);
        final var reused = parser.parse(source, new Parser.ParserContext(null));
        assertEquals(html, html(reused));
        assertEquals(markdown, markdown(reused));
        if ("default".equals(name)) {
            assertTrue(html.indexOf("id=\"_footnoteref_2\"") < html.indexOf("id=\"_footnoteref_1\""), html);
            assertTrue(markdown.startsWith("[^2] note.\\] then [^1]"), markdown);
            assertFalse(html.contains("pass:m["), html);
        }
        if ("named".equals(name)) {
            assertFalse(html.contains(". Pass"), html);
            assertTrue(markdown.contains("[^n]: Normal note."), markdown);
        }
        if ("cancel-before".equals(name) || "cancel-after".equals(name)) {
            assertFalse(html.contains("note.] then"), html);
            assertFalse(markdown.contains("note.\\] then"), markdown);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void physicalAstMapsCallbacksAndFreshReusedWritersAreUnchanged(final Parser.SyntaxProfile profile) {
        final var parser = parser(profile);
        final var callbacks = new IdentityHashMap<Element, SourceSpan>();
        final var document = parser.parse(EXACT, new Parser.ParserContext(null, callbacks::put));
        final var saved = new IdentityHashMap<>(callbacks);
        final var paragraph = (Paragraph) document.body().children().get(0);
        assertEquals(Map.of(), paragraph.options());
        assertEquals(Map.of().hashCode(), paragraph.options().hashCode());
        assertEquals(List.of(), new ArrayList<>(paragraph.options().entrySet()));
        assertTrue(paragraph.children().get(0) instanceof Macro);
        final var pass = (Macro) paragraph.children().get(0);
        assertEquals("pass", pass.name());
        assertEquals("footnote:[Pass ] note.", pass.label());
        final var html = new AsciidoctorLikeHtmlRenderer(configuration());
        html.visit(document);
        final var first = html.result();
        html.visit(document);
        assertEquals(first + first, html.result());
        assertEquals(first, html(document));
        final var markdown = new GithubFlavoredMarkdownRenderer();
        markdown.visit(document);
        final var firstMarkdown = markdown.result();
        markdown.visit(document);
        assertEquals(firstMarkdown, markdown.result());
        assertEquals(firstMarkdown, markdown(document));
        assertEquals(saved, callbacks);
        assertFalse(saved.isEmpty());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void manuallyConstructedOrdinaryMacrosKeepTheirExistingVisitOrder(final Parser.SyntaxProfile profile) {
        // No retained source carrier: a manual AST is an ordinary visitation contract.
        final var parsed = parser(profile).parse("seed", new Parser.ParserContext(null));
        final var pass = new Macro("pass", "footnote:[Pass]", Map.of("pass-subs", "macros"), true);
        final var normal = new Macro("footnote", "", Map.of("", "Normal note."), true);
        final var document = new Document(parsed.header(), new Body(
                List.of(new Paragraph(List.of(pass, normal), Map.of()))));
        assertEquals(List.of("Pass", "Normal note."), definitions(html(document), HTML_DEFINITION));
        assertEquals(List.of("Pass", "Normal note."), definitions(markdown(document), MARKDOWN_DEFINITION));
    }

    private static List<String> definitions(final String output, final Pattern pattern) {
        final var result = new ArrayList<String>();
        final var matcher = pattern.matcher(output);
        while (matcher.find()) {
            result.add(matcher.group(2).strip());
        }
        return result;
    }

    private static Parser parser(final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile));
    }

    private static AsciidoctorLikeHtmlRenderer.Configuration configuration() {
        return new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true"));
    }

    private static String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration());
        renderer.visit(document);
        return renderer.result();
    }

    private static String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }
}
