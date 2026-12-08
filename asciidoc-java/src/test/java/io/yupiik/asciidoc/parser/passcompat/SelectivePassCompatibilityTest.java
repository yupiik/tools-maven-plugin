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
class SelectivePassCompatibilityTest {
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
                Arguments.of("q", "Before pass:q[<b>*bold*</b> {name} ... https://example.org +plus+ `code`] after", " <div class=\"paragraph\">\n <p>Before <b><strong>bold</strong></b> {name} ... https://example.org +plus+ <code>code</code> after</p>\n </div>\n"),
                Arguments.of("m", "Before pass:m[<b>*bold*</b> {name} ... https://example.org +plus+ `code`] after", " <div class=\"paragraph\">\n <p>Before <b>*bold*</b> {name} ... <a href=\"https://example.org\" class=\"bare\">https://example.org</a> plus `code` after</p>\n </div>\n"),
                Arguments.of("r", "Before pass:r[<b>*bold*</b> {name} ... (C) word--word -> => <- <=] after", " <div class=\"paragraph\">\n <p>Before <b>*bold*</b> {name} &#8230;&#8203; &#169; word&#8212;&#8203;word -> => <- <= after</p>\n </div>\n"),
                Arguments.of("a", ":name: <i>*value* ...</i>\n\nBefore pass:a[<b>{name}</b> {missing} ...] after", " <div class=\"paragraph\">\n <p>Before <b>&lt;i&gt;*value* ...&lt;/i&gt;</b> {missing} ... after</p>\n </div>\n"),
                Arguments.of("c", "Before pass:c[<b>\"x\" & &#169;</b> *bold* {name} ...] after", " <div class=\"paragraph\">\n <p>Before &lt;b&gt;\"x\" &amp; &amp;#169;&lt;/b&gt; *bold* {name} ... after</p>\n </div>\n"),
                Arguments.of("orders", ":name: *value* <x> ...\n\nBefore pass:a,q[{name}] / pass:q,a[{name}] / pass:a,c[{name}] / pass:c,a[{name}] after", " <div class=\"paragraph\">\n <p>Before <strong>value</strong> &lt;x&gt; ... / *value* &lt;x&gt; ... / *value* &amp;lt;x&amp;gt; ... / *value* &lt;x&gt; ... after</p>\n </div>\n"),
                Arguments.of("qr", "Before pass:q,r[<x>*Wait...* (C) ->] / pass:r,q[<x>*Wait...* (C) ->] after", " <div class=\"paragraph\">\n <p>Before <x><strong>Wait&#8230;&#8203;</strong> &#169; -> / <x><strong>Wait&#8230;&#8203;</strong> &#169; -> after</p>\n </div>\n"),
                Arguments.of("normal", ":name: value\n\nBefore pass:normal[<x>*Wait...* {name} https://example.org `code...` +<i>raw</i>+] after", " <div class=\"paragraph\">\n <p>Before &lt;x&gt;*Wait&#8230;&#8203;* value <a href=\"https://example.org\" class=\"bare\">https://example.org</a> <code>code&#8230;&#8203;</code> &lt;i&gt;raw&lt;/i&gt; after</p>\n </div>\n"),
                Arguments.of("verbatim", "Before pass:v[<x>*Wait...* {name}] / pass:verbatim[<x>*Wait...* {name}] after", " <div class=\"paragraph\">\n <p>Before &lt;x&gt;*Wait...* {name} / &lt;x&gt;*Wait...* {name} after</p>\n </div>\n"),
                Arguments.of("commas", "Before pass:m[link:https://example.org[\"one, two\"]] after", " <div class=\"paragraph\">\n <p>Before link:https://example.org[\"one, two\"] after</p>\n </div>\n"),
                Arguments.of("escapes", "Before pass:q[\\*bold* \\... \\{name} \\https://example.org] / pass:r[\\... \\(C) \\->] / pass:m[\\link:https://example.org[label]] after", " <div class=\"paragraph\">\n <p>Before *bold* \\... \\{name} \\https://example.org / ... (C) \\-> / \\link:https://example.org[label] after</p>\n </div>\n"),
                Arguments.of("nested", "Before pass:q[before pass:[<i>*raw*</i>] after] / pass:m[before pass:q[*bold*] after] after", " <div class=\"paragraph\">\n <p>Before before pass:[<i><strong>raw</strong></i> after] / before pass:q[*bold* after] after</p>\n </div>\n"),
                Arguments.of("plus", "Before pass:q[+*bold*+ ++<x>++ +++<i>raw</i>+++] / pass:m[+*bold*+] after", " <div class=\"paragraph\">\n <p>Before +<strong>bold</strong>+ ++<x>++ +++<i>raw</i>+++ / *bold* after</p>\n </div>\n"),
                Arguments.of("invalid", "Before pass:bogus,q[*bold* ...] / pass:callouts[<x>] / pass:normal,-quotes[*bold*] after", " <div class=\"paragraph\">\n <p>Before <strong>bold</strong> ... / <x> / *bold* after</p>\n </div>\n"),
                Arguments.of("raw", "Before pass:[<b>*bold* {name} ...</b>] / +<b>*bold*</b>+ / ++<b>*bold*</b>++ / +++<b>*bold*</b>+++ after", " <div class=\"paragraph\">\n <p>Before <b>*bold* {name} ...</b> / &lt;b&gt;*bold*&lt;/b&gt; / &lt;b&gt;*bold*&lt;/b&gt; / <b>*bold*</b> after</p>\n </div>\n"),
                Arguments.of("code", "Before pass:q[`code... <x> {name}`] / pass:m[`code... <x> {name}`] / `normal code` after", " <div class=\"paragraph\">\n <p>Before <code>code... <x> {name}</code> / `code... <x> {name}` / <code>normal code</code> after</p>\n </div>\n"),
                Arguments.of("alias", "Before pass:specialchars[<x>] / pass:n[*bold* ...] / pass:none[<x>] after", " <div class=\"paragraph\">\n <p>Before &lt;x&gt; / <strong>bold</strong> &#8230;&#8203; / <x> after</p>\n </div>\n"));
    }
}
