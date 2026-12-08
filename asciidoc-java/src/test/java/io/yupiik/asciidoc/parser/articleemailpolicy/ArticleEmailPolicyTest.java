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
package io.yupiik.asciidoc.parser.articleemailpolicy;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.Link;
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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exact HTML boundaries probed first with Ruby Asciidoctor 2.0.26; Markdown is a native contract. */
class ArticleEmailPolicyTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void standaloneMailtoHasNoParserInjectedLinkRole(final Parser.SyntaxProfile profile) {
        for (final var ticks : List.of("`", "``")) {
            assertVariants(profile, ticks, "mailto:a@example.org[]", email("a@example.org"));
            assertVariants(profile, ticks, "mailto:a@example.org[Mail]", "<a href=\"mailto:a@example.org\">Mail</a>");
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void codeEmailUsesLexicalBoundariesNotALoneEmailSpecialCase(final Parser.SyntaxProfile profile) {
        final var examples = Map.ofEntries(
                Map.entry("a@example.org", "a@example.org"),
                Map.entry("a@example.org tail", "a@example.org tail"),
                Map.entry("a@example.org[]", "a@example.org[]"),
                Map.entry("a@example.org.", "a@example.org."),
                Map.entry("a@example.org, b@example.net", "a@example.org, " + email("b@example.net")),
                Map.entry("prefix a@example.org", "prefix " + email("a@example.org")),
                Map.entry("(a@example.org)", "(" + email("a@example.org") + ")"),
                Map.entry("<a@example.org>", "&lt;" + email("a@example.org") + "&gt;"),
                Map.entry("[a@example.org]", "[" + email("a@example.org") + "]"),
                Map.entry(",a@example.org", "," + email("a@example.org")),
                Map.entry("=a@example.org", "=" + email("a@example.org")),
                Map.entry("!a@example.org", "!" + email("a@example.org")),
                Map.entry(":a@example.org", ":a@example.org"),
                Map.entry("/a@example.org", "/a@example.org"),
                Map.entry("x:a@example.org", "x:a@example.org"),
                Map.entry("x/a@example.org", "x/a@example.org"),
                Map.entry("x a@example.org_next", "x a@example.org_next"),
                Map.entry("x a@example.org0z", "x a@example.org0z"),
                Map.entry("x a@example.org:foo", "x " + email("a@example.org") + ":foo"),
                Map.entry("x a@example.org/foo", "x " + email("a@example.org") + "/foo"),
                Map.entry("mailto: a@example.org", "mailto: " + email("a@example.org")));
        assertAll(examples.entrySet().stream().map(example -> () -> {
            for (final var ticks : List.of("`", "``")) {
                assertVariants(profile, ticks, example.getKey(), example.getValue());
            }
        }));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void proseAndProtectedCodeAndUnbracketedMailtoKeepTheirContracts(final Parser.SyntaxProfile profile) {
        assertVariants(profile, "", "a@example.org", email("a@example.org"));
        assertVariants(profile, "", "prefix a@example.org", "prefix " + email("a@example.org"));
        for (final var ticks : List.of("", "`", "``")) {
            assertVariants(profile, ticks, "mailto:a@example.org foo", "mailto:a@example.org foo");
            assertVariants(profile, ticks, "mailto:a@b.c foo", "mailto:a@b.c foo");
            assertVariants(profile, ticks, "mailto:a@example.org, b@example.net", "mailto:a@example.org, " + email("b@example.net"));
            assertVariants(profile, ticks, "+a@example.org+", "a@example.org");
            assertVariants(profile, ticks, "pass:[a@example.org]", "a@example.org");
            assertVariants(profile, ticks, "+mailto:a@example.org[]+", "mailto:a@example.org[]");
            assertVariants(profile, ticks, "pass:[mailto:a@example.org[]]", "mailto:a@example.org[]");
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void quotedCodeKeepsTypedEdgesAndNeighboringMacrosTransparent(final Parser.SyntaxProfile profile) {
        for (final var ticks : List.of("`", "``")) {
            assertVariants(profile, ticks, "*a@example.org*", "<strong>a@example.org</strong>");
            assertVariants(profile, ticks, "*x a@example.org*", "<strong>x " + email("a@example.org") + "</strong>");
            assertVariants(profile, ticks, "pass:[x]a@example.org", "x" + email("a@example.org"));
            assertVariants(profile, ticks, "mailto:b@example.net[]a@example.org", email("b@example.net") + "a@example.org");
            assertVariants(profile, ticks, "https://example.org foo", "<a href=\"https://example.org\">https://example.org</a> foo");
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void literalCodePublicModelStaysRaw(final Parser.SyntaxProfile profile) {
        for (final var ticks : List.of("`", "``")) {
            final var parsed = parse(profile, "Value " + ticks + "a@example.org" + ticks + " end.", false, new ArrayList<>());
            assertEquals(List.of(new Paragraph(List.of(new Text(List.of(), "Value ", Map.of()),
                    new Code("a@example.org", Map.of(), true, List.of()),
                    new Text(List.of(), " end.", Map.of())), Map.of())), parsed.body().children());
        }
    }

    @Test
    void manualCodeAndManualLinkStylesAreNotReinterpreted() {
        final var payload = "mailto:a@example.org[] a@example.org https://example.org";
        final var code = document(new Code(payload, Map.of(), true, List.of()));
        assertEquals(paragraph("<code>" + payload + "</code>"), html(code));
        assertEquals("`" + payload + "`\n", markdown(code));
        final var manual = document(new Link("mailto:a@example.org", new Text(List.of(), "Mail", Map.of()), Map.of("role", "inline-code")));
        assertEquals(paragraph("<code><a href=\"mailto:a@example.org\" class=\"inline-code\">Mail</a></code>"), html(manual));
        assertEquals("[`Mail`](mailto:a@example.org)\n", markdown(manual));
    }

    private void assertVariants(final Parser.SyntaxProfile profile, final String ticks, final String payload, final String expected) {
        final var source = "Value " + ticks + payload + ticks + " end.";
        final var result = paragraph("Value " + (ticks.isEmpty() ? expected : "<code>" + expected + "</code>") + " end.");
        for (final boolean counter : List.of(false, true)) {
            final var physical = source + (counter ? "{counter2:email-policy}" : "");
            final var ordinarySpans = new ArrayList<SourceSpan>();
            final var decliningSpans = new ArrayList<SourceSpan>();
            final var ordinary = parse(profile, physical, false, ordinarySpans);
            final var declining = parse(profile, physical, true, decliningSpans);
            assertAll(profile + " source=" + physical,
                    () -> assertEquals(result, html(ordinary), "ordinary"),
                    () -> assertEquals(result, html(declining), "declining"),
                    () -> assertEquals(markdown(ordinary), markdown(declining), "Markdown transparency"),
                    () -> assertEquals(ordinarySpans, decliningSpans, "physical callbacks"),
                    () -> assertFalse(ordinarySpans.isEmpty()));
        }
    }

    private Document parse(final Parser.SyntaxProfile profile, final String source, final boolean decline, final List<SourceSpan> spans) {
        final var calls = new int[1];
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        if (decline) {
            configuration.registerInlineParser("email-quotes", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, () -> input -> {
                calls[0]++;
                return ParseAttempt.decline();
            });
            configuration.registerInlineParser("email-macros", InlineStage.MACROS, Precedence.AFTER_BUILTINS, () -> input -> {
                calls[0]++;
                return ParseAttempt.decline();
            });
        }
        final var result = new Parser(configuration).parse(Path.of("email-policy.adoc"), source.lines().toList(),
                new Parser.ParserContext(null, (element, span) -> spans.add(span)));
        if (decline) {
            assertTrue(calls[0] > 0);
        }
        return result;
    }

    private Document document(final Element element) {
        return new Document(new Header("", List.of(), null, Map.of()), new Body(List.of(new Paragraph(List.of(element), Map.of()))));
    }

    private static String email(final String address) {
        return "<a href=\"mailto:" + address + "\">" + address + "</a>";
    }

    private static String paragraph(final String content) {
        return " <div class=\"paragraph\">\n <p>" + content + "</p>\n </div>\n";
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
}
