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
package io.yupiik.asciidoc.conformance.structure;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static io.yupiik.asciidoc.conformance.structure.HtmlStructure.Status.DIFFERENT;
import static io.yupiik.asciidoc.conformance.structure.HtmlStructure.Status.MATCH;
import static io.yupiik.asciidoc.conformance.structure.HtmlStructure.Status.UNSUPPORTED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

class HtmlStructureEntityTest {
    // Independent WHATWG named-character-reference codepoints, not candidate/golden output.
    private static final List<Entity> ENTITIES = List.of(
            new Entity("copy", 0x00a9), new Entity("reg", 0x00ae), new Entity("trade", 0x2122),
            new Entity("hellip", 0x2026), new Entity("ndash", 0x2013), new Entity("mdash", 0x2014),
            new Entity("lsquo", 0x2018), new Entity("rsquo", 0x2019),
            new Entity("ldquo", 0x201c), new Entity("rdquo", 0x201d), new Entity("thinsp", 0x2009),
            new Entity("larr", 0x2190), new Entity("rarr", 0x2192),
            new Entity("lArr", 0x21d0), new Entity("rArr", 0x21d2));
    private static final List<String> CONTEXTS = List.of(
            "<p>%s</p>", "<p title='%s'>text</p>", "<p title=\"%s\">text</p>",
            "<p title=%s>text</p>", "<pre><code> %s\n</code></pre>",
            "<p><a href='index.html#%s'>index</a></p>");

    @TestFactory
    Stream<DynamicTest> standardCharacterIdentitiesInTextCodeAndAttributes() {
        return ENTITIES.stream().flatMap(entity -> CONTEXTS.stream().map(context ->
                dynamicTest(entity.name + " in " + context, () -> {
                    final var literal = new String(Character.toChars(entity.codepoint));
                    final var named = "&" + entity.name + ";";
                    final var decimal = "&#" + entity.codepoint + ";";
                    final var hex = "&#x" + Integer.toHexString(entity.codepoint) + ";";
                    final var upperHex = "&#X" + Integer.toHexString(entity.codepoint).toUpperCase(Locale.ROOT) + ";";
                    final var forms = List.of(literal, decimal, hex, upperHex, named);
                    for (final var left : forms) {
                        for (final var right : forms) {
                            assertComparison(MATCH, context.formatted(left), context.formatted(right));
                        }
                    }
                })));
    }

    @TestFactory
    Stream<DynamicTest> namesRequireTheirExactSpellingAndSemicolon() {
        return ENTITIES.stream().flatMap(entity -> Stream.of(
                "&" + entity.name, "&" + entity.name + "0;", "&" + entity.name + "=1;",
                "&" + entity.name + " ;", "&" + entity.name + "&amp;"))
                .flatMap(reference -> CONTEXTS.stream().map(context -> dynamicTest(reference + " in " + context,
                        () -> assertUnsupported(context.formatted(reference)))));
    }

    @TestFactory
    Stream<DynamicTest> malformedUnknownAndBrowserReplacementCasesStayUnsupported() {
        return Stream.of("&unknown;", "&index;", "&index=1", "&Hellip;", "&RSQUO;", "&Thinsp;",
                        "&rarr", "&rArr", "&rarrx;", "&NotEqualTilde;", // Standard, but outside this bounded vocabulary.
                        "&#;", "&#x;", "&#X;", "&#-1;", "&#+169;", "&#x+2192;", "&#169", "&#x2192",
                        "&#0;", "&#13;", "&#128;", "&#x9f;", "&#xD800;", "&#x110000;", "&#999999999999;")
                .flatMap(reference -> CONTEXTS.stream().map(context -> dynamicTest(reference + " in " + context,
                        () -> assertUnsupported(context.formatted(reference)))));
    }

    @TestFactory
    Stream<DynamicTest> differentCharactersAndStructureRemainDifferent() {
        return Stream.of(
                new Pair("<p>&hellip;</p>", "<p>...</p>"),
                new Pair("<p>&ndash;</p>", "<p>&mdash;</p>"),
                new Pair("<p>&lsquo;</p>", "<p>&rsquo;</p>"),
                new Pair("<p>&ldquo;</p>", "<p>&rdquo;</p>"),
                new Pair("<p>&rsquo;</p>", "<p>'</p>"),
                new Pair("<p>&copy;</p>", "<p>&reg;</p>"),
                new Pair("<p>&larr;</p>", "<p>&rarr;</p>"),
                new Pair("<p>&larr;</p>", "<p>&lArr;</p>"),
                new Pair("<p>&rarr;</p>", "<p>&rArr;</p>"),
                new Pair("<p>&thinsp;</p>", "<p> </p>"),
                new Pair("<p>&thinsp;</p>", "<p>&nbsp;</p>"),
                new Pair("<p>&hellip;</p>", "<p>&hellip;\u200b</p>"),
                new Pair("<p>&amp;hellip;</p>", "<p>&hellip;</p>"),
                new Pair("<p title='&amp;rarr;'>x</p>", "<p title='&rarr;'>x</p>"),
                new Pair("<p><a href='index.html#&rarr;'>x</a></p>", "<p><a href='index.html#&larr;'>x</a></p>"),
                new Pair("<p id='&rarr;'>&hellip;</p>", "<p id='&rArr;'>&hellip;</p>"),
                new Pair("<p class='&rarr; x'>&hellip;</p>", "<p class='x &rarr;'>&hellip;</p>"),
                new Pair("<div><p>&hellip;</p></div>", "<p>&hellip;</p>"),
                new Pair("<p>&hellip; <em>x</em></p>", "<p>&hellip;<em>x</em></p>"),
                new Pair("<pre><code> &hellip;\n</code></pre>", "<pre><code>&hellip;\n</code></pre>"),
                new Pair("<div><p>a</p>&thinsp;<p>b</p></div>", "<div><p>a</p><p>b</p></div>"))
                .map(pair -> dynamicTest(pair.expected + " != " + pair.actual,
                        () -> assertComparison(DIFFERENT, pair.expected, pair.actual)));
    }

    @TestFactory
    Stream<DynamicTest> decodingIsOnePassAndPreservesTheExistingBareAmpersandBoundary() {
        return Stream.of(
                new Pair("<p>a & b &! &</p>", "<p>a &amp; b &amp;! &amp;</p>"),
                new Pair("<p title='a & b &! &'>x</p>", "<p title='a &amp; b &amp;! &amp;'>x</p>"),
                new Pair("<p>&amp;hellip;</p>", "<p>&#38;hellip;</p>"),
                new Pair("<p title='&amp;index=1'>x</p>", "<p title='&#38;index=1'>x</p>"),
                new Pair("<p>0&hellip;1&rarr;2</p>", "<p>0\u20261\u21922</p>"),
                new Pair("<p>&hellip;tail</p>", "<p>\u2026tail</p>"),
                new Pair("<p>&hellip;\u200b</p>", "<p>&#8230;&#8203;</p>"))
                .map(pair -> dynamicTest(pair.expected, () -> assertComparison(MATCH, pair.expected, pair.actual)));
    }

    private void assertUnsupported(final String html) {
        assertComparison(UNSUPPORTED, html, html);
        assertComparison(UNSUPPORTED, "<p>valid</p>", html);
        assertComparison(UNSUPPORTED, html, "<p>valid</p>");
    }

    private void assertComparison(final HtmlStructure.Status status, final String expected, final String actual) {
        final var result = HtmlStructure.compare(expected, actual);
        assertEquals(status, result.status(), result.detail());
    }

    private record Entity(String name, int codepoint) {
    }

    private record Pair(String expected, String actual) {
    }
}
