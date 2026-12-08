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

import io.yupiik.asciidoc.conformance.reference.FixtureSet;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.stream.Stream;

import static io.yupiik.asciidoc.conformance.structure.HtmlStructure.Status.DIFFERENT;
import static io.yupiik.asciidoc.conformance.structure.HtmlStructure.Status.MATCH;
import static io.yupiik.asciidoc.conformance.structure.HtmlStructure.Status.UNSUPPORTED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

class HtmlStructureTest {
    @TestFactory
    Stream<DynamicTest> narrowFormattingEquivalences() {
        return Stream.of(
                new Pair("block indentation", "\n<div class='paragraph'>\n  <p>Hello <b>world</b>.</p>\n</div>\n", "<div class=paragraph><p>Hello <b>world</b>.</p></div>"),
                new Pair("attributes unordered, case insensitive names", "<DIV ID='x' class=paragraph><P title='a > b'>text</P></DIV>", "<div class=paragraph id=x><p title=\"a > b\">text</p></div>"),
                new Pair("void tags do not need XML syntax", "<p>x<br>y<img src='image.png'></p><hr>", "<p>x<br/>y<img src=\"image.png\" /></p><hr/>"),
                new Pair("character references", "<p title='&quot;x&quot;'>&lt;&amp;&gt;&#x1f600;&#160;</p>", "<p title='\"x\"'>&#60;&#38;&#62;&#128512;&nbsp;</p>"),
                new Pair("list nesting", "<ul>\n<li>\n<p>x</p>\n<div><p>y</p></div>\n</li>\n</ul>", "<ul><li><p>x</p><div><p>y</p></div></li></ul>"),
                new Pair("table structure", "<table>\n<colgroup>\n<col style='width: 100%;'>\n</colgroup>\n<tbody>\n<tr>\n<td>\n<p>x</p>\n</td>\n</tr>\n</tbody>\n</table>", "<table><colgroup><col style='width: 100%;'></colgroup><tbody><tr><td><p>x</p></td></tr></tbody></table>"),
                new Pair("boolean attributes", "<p><input disabled checked></p>", "<p><input checked='' disabled=''></p>"),
                new Pair("fragment edge indentation", " <div>\n <p>x</p>\n </div> ", "<div><p>x</p></div>"),
                new Pair("accent named reference", "<p>Di&aacute;taxis</p>", "<p>Di&#225;taxis</p>"),
                new Pair("explicit newline reference in text", "<p>&#10;x</p>", "<p>\nx</p>"),
                new Pair("literal ampersand", "<p>a &amp; b</p>", "<p>a & b</p>"),
                new Pair("one entity decoding pass", "<p>&amp;lt;</p>", "<p>&#38;lt;</p>"),
                new Pair("identical pre CRLF retained", "<pre>a\r\nb</pre>", "<pre>a\r\nb</pre>"))
                .map(pair -> dynamicTest(pair.name, () -> assertComparison(MATCH, pair.expected, pair.actual)));
    }

    @TestFactory
    Stream<DynamicTest> meaningfulDifferencesCannotBeNormalizedAway() {
        return Stream.of(
                new Pair("paragraph wrapper", "<div class=paragraph><p>x</p></div>", "<p>x</p>"),
                new Pair("sectionbody wrapper", "<div class=sect1><h2 id=x>X</h2><div class=sectionbody><p>y</p></div></div>", "<div class=sect1><h2 id=x>X</h2><p>y</p></div>"),
                new Pair("list nesting", "<ul><li><p>x</p><ul><li><p>y</p></li></ul></li></ul>", "<ul><li><p>x</p></li><li><p>y</p></li></ul>"),
                new Pair("table wrapper", "<table><tbody><tr><td><p>x</p></td></tr></tbody></table>", "<table><tbody><tr><td>x</td></tr></tbody></table>"),
                new Pair("no implicit tbody insertion", "<table><tr><td>x</td></tr></table>", "<table><tbody><tr><td>x</td></tr></tbody></table>"),
                new Pair("class missing", "<p class=paragraph>x</p>", "<p>x</p>"),
                new Pair("class changed", "<div class='listingblock primary'><pre>x</pre></div>", "<div class=listingblock><pre>x</pre></div>"),
                new Pair("class order kept for attribute selectors", "<p class='a b'>x</p>", "<p class='b a'>x</p>"),
                new Pair("ID changed", "<p id=one>x</p>", "<p id=two>x</p>"),
                new Pair("href changed", "<p><a href='one?a=1&amp;b=2'>x</a></p>", "<p><a href='two?a=1&amp;b=2'>x</a></p>"),
                new Pair("style changed", "<div style='white-space: pre'>x</div>", "<div style='white-space: normal'>x</div>"),
                new Pair("data language changed", "<pre><code data-lang=java>x</code></pre>", "<pre><code data-lang=xml>x</code></pre>"),
                new Pair("space before inline", "<p>Hello <strong>world</strong>.</p>", "<p>Hello<strong>world</strong>.</p>"),
                new Pair("space between inlines", "<p><em>a</em> <em>b</em></p>", "<p><em>a</em><em>b</em></p>"),
                new Pair("newline between inlines", "<p><em>a</em>\n<em>b</em></p>", "<p><em>a</em><em>b</em></p>"),
                new Pair("newline mixed div", "<div><span>a</span>\n<span>b</span></div>", "<div><span>a</span><span>b</span></div>"),
                new Pair("space next to mixed block", "<div>text\n<p>block</p></div>", "<div>text<p>block</p></div>"),
                new Pair("leading paragraph whitespace", "<p>\ntext</p>", "<p>text</p>"),
                new Pair("actual text newline", "<p>one\ntwo</p>", "<p>one two</p>"),
                new Pair("blank paragraph", "<p>\n</p>", "<p></p>"),
                new Pair("blank div", "<div>\n</div>", "<div></div>"),
                new Pair("space only between blocks", "<div><p>a</p> <p>b</p></div>", "<div><p>a</p><p>b</p></div>"),
                new Pair("non-breaking space", "<p>a&nbsp;b</p>", "<p>a b</p>"),
                new Pair("explicit reference is not source indentation", "<div><p>a</p>&#10;<p>b</p></div>", "<div><p>a</p><p>b</p></div>"),
                new Pair("fragment inline whitespace is text", " <span>x</span>", "<span>x</span>"),
                new Pair("fragment text boundary preserved", "text <div><p>x</p></div>", "text<div><p>x</p></div>"),
                new Pair("case-sensitive attribute values", "<p id=X>x</p>", "<p id=x>x</p>"),
                new Pair("pre CRLF is not source indentation", "<pre>a\r\nb</pre>", "<pre>a\nb</pre>"),
                new Pair("do not double-decode entities", "<p>&amp;lt;</p>", "<p>&lt;</p>"),
                new Pair("code indentation", "<pre><code> a\n  b\n</code></pre>", "<pre><code>a\nb\n</code></pre>"),
                new Pair("code trailing newline", "<pre><code>a\n</code></pre>", "<pre><code>a</code></pre>"),
                new Pair("inline code whitespace", "<p><code>a  b</code></p>", "<p><code>a b</code></p>"),
                new Pair("pre descendants", "<pre><div>\n<p>x</p>\n</div></pre>", "<pre><div><p>x</p></div></pre>"),
                new Pair("explicit style disables indentation tolerance", "<div style='white-space: pre'><p>a</p>\n<p>b</p></div>", "<div style='white-space: pre'><p>a</p><p>b</p></div>"),
                new Pair("comments retained", "<div><!--x--><p>x</p></div>", "<div><p>x</p></div>"),
                new Pair("attribute text spaces", "<p title='a  b'>x</p>", "<p title='a b'>x</p>"),
                new Pair("role span is not mark", "<p><span class=red>x</span></p>", "<p><mark class=red>x</mark></p>"))
                .map(pair -> dynamicTest(pair.name, () -> assertComparison(DIFFERENT, pair.expected, pair.actual)));
    }

    @TestFactory
    Stream<DynamicTest> unsupportedHtmlNeverCountsAsAMatchEvenAgainstItself() {
        return List.of("<p>x", "<div><p>x</div></p>", "</p>", "<span/>", "<p ID=x id=y>x</p>",
                        "<div x='unclosed></div>", "<p title=>x</p>", "<p x=y\"z>x</p>", "<p>&unknown;</p>",
                        "<p>&amp</p>", "<p>&#0;</p>", "<p>&#xD800;</p>", "<p>&#128;</p>", "<p>\0</p>",
                        "<p>&#+32;</p>", "<p>&#-32;</p>", "<p>&#x;</p>", "<p>&#x110000;</p>", "<p>&#13;</p>",
                        "<!--unclosed", "<!--bad--comment-->", "<!DOCTYPE html><p>x</p>", "<script>alert(1)</script>",
                        "<style>p { color: red }</style>", "<svg><path/></svg>", "<table><td>x</td></table>",
                        "<table>text</table>", "<ul><p>x</p></ul>", "<li>x</li>", "<p><div>x</div></p>", "<a><a>x</a></a>")
                .stream().map(html -> dynamicTest(html.replace('\0', '?'), () -> {
                    assertComparison(UNSUPPORTED, html, html);
                    final var actualUnsupported = HtmlStructure.compare("<p>valid</p>", html);
                    assertEquals(UNSUPPORTED, actualUnsupported.status(), actualUnsupported.detail());
                    assertTrue(actualUnsupported.detail().startsWith("actual:"));
                }));
    }

    @TestFactory
    Stream<DynamicTest> allRecordedRubyFragmentsAreInsideTheSupportedContract() {
        return FixtureSet.all().stream().filter(fixture -> !fixture.blocked())
                .map(fixture -> dynamicTest(fixture.id() + " [tokenizer coverage, NOT candidate parity]", () -> {
                    fixture.verifyIntegrity();
                    assertComparison(MATCH, fixture.expected(), fixture.expected());
                }));
    }

    @Test
    void differenceReportsTheTreeLocation() {
        final var result = HtmlStructure.compare("<div><p><code>a b</code></p></div>", "<div><p><code>ab</code></p></div>");
        assertEquals(DIFFERENT, result.status());
        assertTrue(result.detail().contains("/fragment/div[1]/p[1]/code[1]/text-or-comment[1]"), result.detail());
    }

    private void assertComparison(final HtmlStructure.Status status, final String expected, final String actual) {
        final var result = HtmlStructure.compare(expected, actual);
        assertEquals(status, result.status(), result.detail());
    }

    private record Pair(String name, String expected, String actual) {
    }
}
