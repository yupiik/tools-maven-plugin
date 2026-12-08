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

/** Exact sources and HTML independently captured from installed Ruby Asciidoctor 2.0.26 before implementation. */
class AdvancedPassCompatibilityTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("observations")
    void rendersOnlyDeclaredSubstitutions(final String id, final String source, final String expected) {
        final var document = new Parser().parse(source, new Parser.ParserContext(null));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        assertEquals(expected, renderer.result());
    }

    private static Stream<Arguments> observations() {
        return Stream.of(
                Arguments.of("attribute-escapes", ":name: VALUE\n\nBefore pass:a[\\{name} {name\\} {name}] after", " <div class=\"paragraph\">\n <p>Before {name} {name} VALUE after</p>\n </div>\n"),
                Arguments.of("plus-inside-quotes", "Before pass:normal[*before +*opaque* ...+ after*] after", " <div class=\"paragraph\">\n <p>Before <strong>before *opaque* ... after</strong> after</p>\n </div>\n"),
                Arguments.of("triple-plus-inside-quotes", "Before pass:normal[*before +++<b>*opaque* ...</b>+++ after*] after", " <div class=\"paragraph\">\n <p>Before <strong>before <b>*opaque* ...</b> after</strong> after</p>\n </div>\n"),
                Arguments.of("r-c-orders", "Before pass:r,c[<x> ... ->] / pass:c,r[<x> ... ->] after", " <div class=\"paragraph\">\n <p>Before &lt;x&gt; &amp;#8230;&amp;#8203; -&gt; / &lt;x&gt; &#8230;&#8203; &#8594; after</p>\n </div>\n"),
                Arguments.of("m-q-orders", "Before pass:m,q[https://example.org *bold* ...] / pass:q,m[https://example.org *bold* ...] after", " <div class=\"paragraph\">\n <p>Before <a href=\"https://example.org\" class=\"bare\">https://example.org</a> <strong>bold</strong> ... / <a href=\"https://example.org\" class=\"bare\">https://example.org</a> <strong>bold</strong> ... after</p>\n </div>\n"),
                Arguments.of("no-side-effects", "Before pass:q[include::missing.adoc[]] pass:r[{counter:x} ...] / pass:a[{counter:x}] after", " <div class=\"paragraph\">\n <p>Before include::missing.adoc[] {counter:x} &#8230;&#8203; / 1 after</p>\n </div>\n"),
                Arguments.of("literal-entities", "Before pass:r,q[&#169; *bold* ...] after", " <div class=\"paragraph\">\n <p>Before &#169; <strong>bold</strong> &#8230;&#8203; after</p>\n </div>\n"),
                Arguments.of("plus-r-disabled", "Before pass:q[+*bold*+ ...] / pass:r[+*bold*+ ...] after", " <div class=\"paragraph\">\n <p>Before +<strong>bold</strong>+ ... / +*bold*+ &#8230;&#8203; after</p>\n </div>\n"),
                Arguments.of("temporal-attribute", ":name: *ONE* <one>\n\nBefore pass:a,q[{name}] after\n\n:name: *TWO* <two>\n\nBefore pass:q,a[{name}] after", " <div class=\"paragraph\">\n <p>Before <strong>ONE</strong> &lt;one&gt; after</p>\n </div>\n <div class=\"paragraph\">\n <p>Before *TWO* &lt;two&gt; after</p>\n </div>\n"),
                Arguments.of("temporal-unset", ":name: ONE\n\nBefore pass:a[{name}] after\n\n:name!:\n\nBefore pass:a[{name}] after", " <div class=\"paragraph\">\n <p>Before ONE after</p>\n </div>\n <div class=\"paragraph\">\n <p>Before {name} after</p>\n </div>\n"),
                Arguments.of("temporal-undefined-then-defined", "Before pass:a[{later}] after\n\n:later: TWO\n\nBefore pass:a[{later}] after", " <div class=\"paragraph\">\n <p>Before {later} after</p>\n </div>\n <div class=\"paragraph\">\n <p>Before TWO after</p>\n </div>\n"),
                Arguments.of("attribute-introduced-plus", ":name: +*raw* ...+\n\nBefore pass:a,m[{name}] after", " <div class=\"paragraph\">\n <p>Before +*raw* ...+ after</p>\n </div>\n"));
    }
}
