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
package io.yupiik.asciidoc.parser.macrooptionoriginrecovery;

import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Original quoted-option phase boundary regression proof. */
class QuotedOptionPhaseTest {
    private record Case(String source, String html, String markdown) { }

    private static Stream<Arguments> cases() {
        final var cases = List.of(
                new Case("link:examples.adoc[`Wraps`,role=`other`,title=\"`tip`\"]",
                        "class=\"<code>other</code>\" title=\"\u201ctip\u201d\"><code>Wraps</code></a>", "[`Wraps`](examples.adoc)"),
                new Case("mailto:a@b.c[`Wraps`,role=`other`,title=\"`tip`\"]",
                        "class=\"<code>other</code>\" title=\"\u201ctip\u201d\"><code>Wraps</code></a>", "[`Wraps`](mailto:a@b.c)"),
                new Case("xref:examples.adoc[\"`Wraps`\",role=\"`other`\"]",
                        "class=\"\u201cother\u201d\">\u201cWraps\u201d</a>", "[\u201cWraps\u201d](examples.md)"));
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of(false, true).flatMap(registry ->
                Stream.of(false, true).flatMap(markdown -> cases.stream().map(c -> Arguments.of(profile, registry, markdown, c)))));
    }

    @ParameterizedTest(name = "{0} registry={1} markdown={2} {3}")
    @MethodSource("cases")
    void originalQuotesPrecedeOptionTokenization(final Parser.SyntaxProfile profile, final boolean registry,
                                                 final boolean markdown, final Case c) {
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        if (registry) {
            configuration.registerInlineParser("quoted-option-decliner", InlineStage.MACROS,
                    Precedence.BEFORE_BUILTINS, () -> input -> ParseAttempt.decline());
        }
        final var document = new Parser(configuration).parse(c.source(), new Parser.ParserContext(null));
        final String actual;
        if (markdown) {
            final var renderer = new GithubFlavoredMarkdownRenderer();
            renderer.visit(document);
            actual = renderer.result();
        } else {
            final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                    .setAttributes(Map.of("noheader", "true")).setSkipGlobalContentWrapper(true));
            renderer.visit(document);
            actual = renderer.result();
        }
        final var expected = markdown ? c.markdown() : c.html();
        // Java's existing serializer writes smart quotes literally; Ruby writes equivalent numeric entities.
        assertTrue(actual.contains(expected), () -> "expected " + expected + "\n" + actual);
    }
}
