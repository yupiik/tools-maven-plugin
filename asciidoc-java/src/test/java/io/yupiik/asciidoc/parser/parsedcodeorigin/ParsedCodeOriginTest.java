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
package io.yupiik.asciidoc.parser.parsedcodeorigin;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParsedCodeOriginTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void parsedCodeRetainsTypedIdentityWithoutVisibleOptions(final Parser.SyntaxProfile profile) {
        for (final boolean decline : List.of(false, true)) {
            for (final String suffix : List.of("", "{counter2:originprobe}")) {
                final var document = parse(profile, "Value `a \"quote\" &quot;` end." + suffix, decline, new ArrayList<>());
                final var code = (Code) paragraph(document).children().get(1);
                assertNotNull(ParsingOptions.lexical(code.options()));
                assertEquals(Map.of(), code.options());
                assertEquals(code.options(), Map.of());
                assertEquals(Map.of().hashCode(), code.options().hashCode());
                assertEquals(new Code(code.value(), Map.of(), true, List.of()), code);
                assertEquals(htmlParagraph("Value <code>a \"quote\" &quot;</code> end."), html(document));
                assertEquals("Value `a \"quote\" &quot;` end.\n", markdown(document));
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void protectedPassChildrenRemainDistinctThroughFinishing(final Parser.SyntaxProfile profile) {
        final var examples = Map.of(
                "+<b>*x*</b>+", "&lt;b&gt;*x*&lt;/b&gt;",
                "+++<b>*x*</b>+++", "<b>*x*</b>",
                "pass:[<b>*x*</b>]", "<b>*x*</b>",
                "pass:specialcharacters[<b>*x*</b>]", "&lt;b&gt;*x*&lt;/b&gt;");
        for (final var example : examples.entrySet()) {
            for (final String delimiter : List.of("`", "``")) {
                for (final String suffix : List.of("", "{counter2:originprobe}")) {
                    final var source = "Value " + delimiter + example.getKey() + delimiter + " end." + suffix;
                    final var plainSpans = new ArrayList<SourceSpan>();
                    final var declineSpans = new ArrayList<SourceSpan>();
                    final var plain = parse(profile, source, false, plainSpans);
                    final var decline = parse(profile, source, true, declineSpans);
                    final var quoted = (Paragraph) paragraph(plain).children().get(1);
                    assertEquals("true", quoted.options().get(InlineSource.QUOTED_CODE));
                    assertNull(ParsingOptions.from(quoted.options()));
                    final var pass = (Macro) quoted.children().get(0);
                    assertEquals("pass", pass.name());
                    assertNotNull(ParsingOptions.lexical(pass.options()));
                    assertEquals(example.getValue().contains("&lt;") ? "specialcharacters" : null,
                            pass.options().get("pass-subs"));
                    assertEquals(htmlParagraph("Value <code>" + example.getValue() + "</code> end."), html(plain), source);
                    assertEquals(html(plain), html(decline), source);
                    assertEquals(markdown(plain), markdown(decline), source);
                    assertEquals(plainSpans, declineSpans, source);
                    assertFalse(plainSpans.isEmpty());
                }
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void markdownProtectionAcceptance(final Parser.SyntaxProfile profile) {
        final var examples = Map.of(
                "+<b>*x*</b>+", "&lt;b&gt;*x*&lt;/b&gt;",
                "+++<b>*x*</b>+++", "<b>*x*</b>",
                "pass:[<b>*x*</b>]", "<b>*x*</b>",
                "pass:specialcharacters[<b>*x*</b>]", "&lt;b&gt;*x*&lt;/b&gt;");
        final var checks = new ArrayList<Executable>();
        for (final var example : examples.entrySet()) {
            for (final String delimiter : List.of("`", "``")) {
                for (final String suffix : List.of("", "{counter2:originprobe}")) {
                    for (final boolean decline : List.of(false, true)) {
                        final var source = "Value " + delimiter + example.getKey() + delimiter + " end." + suffix;
                        checks.add(() -> assertEquals("Value `" + example.getValue() + "` end.\n",
                                markdown(parse(profile, source, decline, new ArrayList<>())), source));
                    }
                }
            }
        }
        assertAll(checks);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void escapedReferencesAndRolesKeepOriginAndSourceCallbacks(final Parser.SyntaxProfile profile) {
        for (final String suffix : List.of("", "{counter2:originprobe}")) {
            final var source = "Value [.sample]`\\<<missing>>` end." + suffix;
            final var plainSpans = new ArrayList<SourceSpan>();
            final var declineSpans = new ArrayList<SourceSpan>();
            final var plain = parse(profile, source, false, plainSpans);
            final var decline = parse(profile, source, true, declineSpans);
            final var code = (Code) paragraph(plain).children().get(1);
            assertNotNull(ParsingOptions.lexical(code.options()));
            assertEquals(Map.of("role", "sample"), code.options());
            assertEquals(htmlParagraph("Value <code class=\"sample\">&lt;&lt;missing&gt;&gt;</code> end."), html(plain));
            assertEquals("Value `<<missing>>` end.\n", markdown(plain));
            assertEquals(html(plain), html(decline));
            assertEquals(markdown(plain), markdown(decline));
            assertEquals(plainSpans, declineSpans);
            assertEquals(List.of(new SourceSpan(Path.of("code-origin.adoc"), 1, 1, source)), plainSpans);
        }
    }

    @Test
    void manualCodeWithTheSameVisibleOptionsKeepsLegacySerialization() {
        final var value = "<raw> \\<<missing>> \"quote\" &quot; `nested`";
        final var code = new Code(value, Map.of(), true, List.of());
        assertNull(ParsingOptions.lexical(code.options()));
        final var document = new Document(new Header("", List.of(), null, Map.of()),
                new Body(List.of(new Paragraph(List.of(code), Map.of()))));
        assertEquals("`` " + value + " ``\n", markdown(document));
        assertEquals(htmlParagraph("<code>&lt;raw&gt; \\&lt;&lt;missing&gt;&gt; &quot;quote&quot; &quot; `nested`</code>"), html(document));
    }

    private Document parse(final Parser.SyntaxProfile profile, final String source, final boolean decline,
                           final List<SourceSpan> spans) {
        final var calls = new int[1];
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        if (decline) {
            configuration.registerInlineParser("origin-quotes", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS,
                    () -> input -> { calls[0]++; return ParseAttempt.decline(); });
            configuration.registerInlineParser("origin-macros", InlineStage.MACROS, Precedence.AFTER_BUILTINS,
                    () -> input -> { calls[0]++; return ParseAttempt.decline(); });
        }
        final var result = new Parser(configuration).parse(Path.of("code-origin.adoc"), source.lines().toList(),
                new Parser.ParserContext(null, (element, span) -> spans.add(span)));
        if (decline) {
            assertTrue(calls[0] > 0);
        }
        return result;
    }

    private Paragraph paragraph(final Document document) {
        return (Paragraph) document.body().children().get(0);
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
