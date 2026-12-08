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
package io.yupiik.asciidoc.parser.passcompat;

import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Ruby 2.0.26 observations captured before expectations; no claim about Ruby's internal AST. */
class PassOriginCompatibilityTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("observations")
    void originalRangesAndDeferredStagesRemainObservable(final String id, final String source, final String expected) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(new Parser().parse(source, new Parser.ParserContext(null)));
        // Retain the renderer's existing paragraph indentation, independently of Ruby's serialization.
        assertEquals(" <div class=\"paragraph\">\n <p>Before " + expected + " after</p>\n </div>\n", renderer.result());
    }

    private static Stream<Arguments> observations() {
        return Stream.of(
                Arguments.of("mixed", ":name: +*raw* ...+\n\nBefore pass:a,m[+original+ {name}] after", "original +*raw* ...+"),
                Arguments.of("mixed-quotes", ":name: +*raw* ...+\n\nBefore pass:a,q,m[+original+ {name}] after", "original +<strong>raw</strong> ...+"),
                Arguments.of("spanning-quotes", ":name: +*raw* ...+\n\nBefore pass:a,q,m[*left +original+ {name} right*] after", "<strong>left original +*raw</strong> ...+ right*"),
                Arguments.of("repeat-original", ":name: +same+\n\nBefore pass:a,m[+same+ {name} +same+] after", "same +same+ same"),
                Arguments.of("widths", ":name: +*raw* ...+\n\nBefore pass:a,q,m[++<x>++ {name} +++<b>raw</b>+++] after", "&lt;x&gt; +<strong>raw</strong> ...+ <b>raw</b>"),
                Arguments.of("replacements", ":name: +raw ...+\n\nBefore pass:a,r,m[+original ...+ {name}] after", "original ... +raw &#8230;&#8203;+"),
                Arguments.of("no-original", ":name: +*raw* ...+\n\nBefore pass:a,q,m[{name}] after", "+<strong>raw</strong> ...+"),
                Arguments.of("ordered-a-q", ":name: *bold*\n\nBefore pass:a,q[{name}] after", "<strong>bold</strong>"),
                Arguments.of("ordered-q-a", ":name: *bold*\n\nBefore pass:q,a[{name}] after", "*bold*"),
                Arguments.of("macro-then-attribute", ":name: VALUE\n\nBefore pass:m,a[https://example.org/{name}] after", "<a href=\"https://example.org/VALUE\" class=\"bare\">https://example.org/VALUE</a>"),
                Arguments.of("attribute-then-macro", ":name: VALUE\n\nBefore pass:a,m[https://example.org/{name}] after", "<a href=\"https://example.org/VALUE\" class=\"bare\">https://example.org/VALUE</a>"),
                Arguments.of("stage-protection", ":name: VALUE\n\nBefore pass:c[{name}\\]still] pass:a[+{name}+] `+{name}+` \\+{name}+ {name} after", "{name}]still +VALUE+ <code>{name}</code> +VALUE+ VALUE"),
                Arguments.of("escaped-brackets", "Before pass:[a\\]b] pass:c[a\\]b] pass:q[a\\]b] after", "a]b a]b a]b"),
                Arguments.of("code-origin", ":name: VALUE\n\nBefore pass:q,a,m[`+{name}+` +{name}+ {name}] after", "<code>{name}</code> {name} VALUE"),
                Arguments.of("code-mixed", ":name: +{word}+\n:word: VALUE\n\nBefore pass:a,q,m[`+original+ {name}`] after", "<code>original +{word}+</code>"),
                Arguments.of("escaped-attribute-stage", ":name: VALUE\n\nBefore pass:a[\\{name} +\\{name}+ +{name}+] after", "{name} +{name}+ +VALUE+"),
                Arguments.of("generated-special", ":name: +<x>+\n\nBefore pass:a,c,m[+original+ {name}] after", "original +&amp;lt;x&amp;gt;+"));
    }
}
