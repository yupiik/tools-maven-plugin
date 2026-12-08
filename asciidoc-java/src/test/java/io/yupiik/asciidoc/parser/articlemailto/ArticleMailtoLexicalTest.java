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
package io.yupiik.asciidoc.parser.articlemailto;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Mailto boundaries observed with Ruby Asciidoctor 2.0.26 before changing native code. */
class ArticleMailtoLexicalTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void unbracketedMailtoIsNotABareUrlOrAnEmbeddedBareEmail(final Parser.SyntaxProfile profile) {
        final var examples = Map.of(
                "mailto:a@b.c foo", "mailto:a@b.c foo",
                "mailto:a@example.org foo", "mailto:a@example.org foo",
                "mailto:a@example.org", "mailto:a@example.org",
                "<mailto:a@example.org>", "&lt;mailto:a@example.org&gt;",
                "(mailto:a@example.org)", "(mailto:a@example.org)",
                "xmailto:a@example.org", "xmailto:a@example.org");
        for (final var ticks : List.of("", "`", "``")) {
            examples.forEach((source, expected) -> assertVariants(profile, ticks, source, expected));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void bracketedMailtoAndBareUrlsStillExecute(final Parser.SyntaxProfile profile) {
        final var examples = Map.of(
                "mailto:a@example.org[]", "<a href=\"mailto:a@example.org\">a@example.org</a>",
                "mailto:a@example.org[Mail]", "<a href=\"mailto:a@example.org\">Mail</a>",
                "https://example.org foo", "<a href=\"https://example.org\">https://example.org</a> foo",
                "mailto:a@example.org https://example.org", "mailto:a@example.org <a href=\"https://example.org\">https://example.org</a>");
        for (final var ticks : List.of("", "`", "``")) {
            examples.forEach((source, expected) -> {
                // The standalone single-tick Link fast path has a separate legacy CSS class.
                // Exercise bracketed mailto in ordinary and retained code without changing that policy.
                final var tail = !ticks.isEmpty() && source.startsWith("mailto:") && source.endsWith("]") ? " foo" : "";
                assertVariants(profile, ticks, source + tail, expected + tail);
            });
        }
        // Independent bare email recognition must not be disabled to fix the prefixed address.
        assertVariants(profile, "", "a@example.org", "<a href=\"mailto:a@example.org\">a@example.org</a>");
        assertVariants(profile, "", "mailto:a@example.org, b@example.net",
                "mailto:a@example.org, <a href=\"mailto:b@example.net\">b@example.net</a>");
        assertVariants(profile, "", "mailto: a@example.org",
                "mailto: <a href=\"mailto:a@example.org\">a@example.org</a>");
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void authoredPlusAndPassStillProtectValidMailtoMacros(final Parser.SyntaxProfile profile) {
        for (final var ticks : List.of("`", "``")) {
            for (final var payload : List.of("mailto:a@example.org[]", "mailto:a@example.org")) {
                assertVariants(profile, ticks, "+" + payload + "+", payload);
                assertVariants(profile, ticks, "pass:[" + payload + "]", payload);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void ordinaryLiteralMailtoKeepsTheRawCodeModel(final Parser.SyntaxProfile profile) {
        for (final var ticks : List.of("`", "``")) {
            final var document = parse(profile, "Value " + ticks + "mailto:a@b.c foo" + ticks + " end.", false, new ArrayList<>());
            assertEquals(List.of(new Paragraph(List.of(new Text(List.of(), "Value ", Map.of()),
                    new Code("mailto:a@b.c foo", Map.of(), true, List.of()),
                    new Text(List.of(), " end.", Map.of())), Map.of())), document.body().children());
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void decliningRegistryRetainsPhysicalSourceCallbacks(final Parser.SyntaxProfile profile) {
        final var source = "Value `mailto:a@example.org foo` and ``mailto:a@example.org[]`` end.";
        final var plainSpans = new ArrayList<SourceSpan>();
        final var decliningSpans = new ArrayList<SourceSpan>();
        assertEquals(html(parse(profile, source, false, plainSpans)), html(parse(profile, source, true, decliningSpans)));
        assertEquals(plainSpans, decliningSpans);
        assertFalse(plainSpans.isEmpty());
    }

    @Test
    void manualCodeStillDoesNotExecuteMailtoOrBareEmailOrUrls() {
        final var payload = "mailto:a@example.org[] a@example.org https://example.org";
        final var document = new Document(new Header("", List.of(), null, Map.of()),
                new Body(List.of(new Paragraph(List.of(new Code(payload, Map.of(), true, List.of())), Map.of()))));
        assertEquals(paragraph("<code>" + payload + "</code>"), html(document));
        final var markdown = new GithubFlavoredMarkdownRenderer();
        markdown.visit(document);
        assertEquals("`" + payload + "`\n", markdown.result());
    }

    private void assertVariants(final Parser.SyntaxProfile profile, final String ticks, final String payload, final String expected) {
        final var source = "Value " + ticks + payload + ticks + " end.";
        final var result = paragraph("Value " + (ticks.isEmpty() ? expected : "<code>" + expected + "</code>") + " end.");
        for (final boolean decline : List.of(false, true)) {
            for (final boolean counter : List.of(false, true)) {
                assertEquals(result, html(parse(profile, source + (counter ? "{counter2:mailto-lexical}" : ""), decline, new ArrayList<>())),
                        () -> profile + " decline=" + decline + " counter=" + counter + " source=" + source);
            }
        }
    }

    private Document parse(final Parser.SyntaxProfile profile, final String source, final boolean decline, final List<SourceSpan> spans) {
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        if (decline) {
            configuration.registerInlineParser("quotes", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, () -> input -> ParseAttempt.decline());
            configuration.registerInlineParser("macros", InlineStage.MACROS, Precedence.AFTER_BUILTINS, () -> input -> ParseAttempt.decline());
        }
        return new Parser(configuration).parse(Path.of("mailto-lexical.adoc"), source.lines().toList(),
                new Parser.ParserContext(null, (element, span) -> spans.add(span)));
    }

    private static String paragraph(final String content) {
        return " <div class=\"paragraph\">\n <p>" + content + "</p>\n </div>\n";
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")).setSkipGlobalContentWrapper(true));
        renderer.visit(document);
        return renderer.result();
    }
}
