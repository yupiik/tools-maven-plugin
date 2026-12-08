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
package io.yupiik.regex.compiler;

import io.yupiik.regex.api.Regex;

import java.util.ArrayList;
import java.util.List;

import static io.yupiik.regex.compiler.ProductionWorkload.Operation.ESCAPED_LOOKING_AT;
import static io.yupiik.regex.compiler.ProductionWorkload.Operation.FIND_CAPTURES;
import static io.yupiik.regex.compiler.ProductionWorkload.Operation.FIND_FROM;
import static io.yupiik.regex.compiler.ProductionWorkload.Operation.FUNCTIONAL_REPLACE;
import static io.yupiik.regex.compiler.ProductionWorkload.Operation.MATCHES;
import static io.yupiik.regex.compiler.ProductionWorkload.Operation.MATCH_CAPTURES;
import static io.yupiik.regex.compiler.ProductionWorkload.Operation.REGION_LOOKING_AT;
import static io.yupiik.regex.compiler.ProductionWorkload.Operation.REGION_MATCHES;
import static io.yupiik.regex.compiler.ProductionWorkload.Operation.REPLACE_ALL;
import static io.yupiik.regex.compiler.ProductionWorkload.Operation.SPLIT;
import static io.yupiik.regex.compiler.ProductionWorkload.Operation.NATIVE_PREFIX_FIND;

/**
 * Operation workloads for all 40 fixed AsciiDoc pattern definitions.
 * Each workload has eight unscaled seeds; length scaling belongs to the common harness.
 * Source paths below are relative to asciidoc-java/src/main/java/io/yupiik/asciidoc/.
 * These are regex-operation measurements, not end-to-end parser/renderer measurements.
 */
public final class ProductionAsciiDocCases {
    private ProductionAsciiDocCases() {
        // no instance
    }

    public static List<ProductionWorkload> cases() {
        final var patterns = ProductionAsciiDocPatternsImpl.INSTANCE;
        final var existing = AsciiDocPatternsImpl.INSTANCE;
        final var cases = new ArrayList<ProductionWorkload>();

        // parser/substitution/InlineReplacements.java:CHARACTER_REFERENCE, exact captured replacement.
        cases.add(new ProductionWorkload("asciidoc.inline.characterReference.replaceAll",
                patterns.inlineCharacterReference(), REPLACE_ALL, new String[]{
                "&amp;amp; &amp;lt; ", "text &amp;copy; end ", "&amp;#169; &amp;#x1F600; ",
                "&amp;A1; &amp;#0; ", "ordinary text &copy; ", "&amp;unclosed &amp;#xZZ; ",
                "\u6f22\u5b57 &amp;eacute;\r\n", "&amp;; &amp;#; &amp;#x; "}, "&$1", 0));

        // parser/substitution/InlineReplacements.java:REPLACEMENTS.
        // Production uses find/group and manual output, removing an escape instead of replacing it.
        // FIND_CAPTURES measures that scan/materialization, NOT manual output or literal preguards.
        // The replacement field records the exact unescaped production value; it is not applied here.
        // Each rule also participates in escapedEnd's transparent, nonanchoring suffix lookingAt.
        // Escaped suffix candidates are the actual backslash positions, including word interiors.
        typography(cases, "copyright", patterns.copyright(), "\u00a9",
                "(C) text ", "\\(C) escaped ", "(C)(C) ", "\u6f22 (C)\r\n",
                "(c) lower ", "(C missing ", "plain text ", "\\(C) (C) tail ");
        typography(cases, "registered", patterns.registered(), "\u00ae",
                "(R) text ", "\\(R) escaped ", "(R)(R) ", "\u00e9 (R)\r\n",
                "(r) lower ", "(R missing ", "plain text ", "\\(R) (R) tail ");
        typography(cases, "trademark", patterns.trademark(), "\u2122",
                "(TM) text ", "\\(TM) escaped ", "(TM)(TM) ", "\u6f22 (TM)\r\n",
                "(tm) lower ", "(TM missing ", "plain text ", "\\(TM) (TM) tail ");
        typography(cases, "boundaryDash", patterns.boundaryDash(), "\u2009\u2014\u2009",
                "-- text ", "text -- tail ", "\\-- escaped ", "line\n--\nnext ",
                "text--tail ", "text --\r\nnext ", "plain - text ", "text --");
        typography(cases, "wordDash", patterns.wordDash(), "\u2014\u200b",
                "one--two ", "one\\--two ", "\u00e9--\u6f22 ", "a_1--b2\r\n",
                "--leading ", "trailing-- ", "one- two ", "a--b c\\--d ");
        typography(cases, "ellipsis", patterns.ellipsis(), "\u2026\u200b",
                "wait... next ", "\\... literal ", "...... ", "\u6f22...\r\n",
                "two.. dots ", ". . . ", "plain text ", "... \\... tail ");
        typography(cases, "backtickApostrophe", patterns.backtickApostrophe(), "\u2019",
                "`' text ", "\\`' literal ", "`'`' ", "\u00e9`'\r\n",
                "` only ", "' only ", "plain text ", "`' \\`' tail ");
        typography(cases, "wordApostrophe", patterns.wordApostrophe(), "\u2019",
                "can't stop ", "can\\'t stop ", "l'\u00e9t\u00e9 ", "1'a\r\n",
                "'leading ", "trailing' ", "a'1 a_'b ", "a'b c\\'d ");
        typography(cases, "rightArrow", patterns.rightArrow(), "\u2192",
                "a->b ", "\\-> literal ", "->-> ", "\u6f22->\u00e9\r\n",
                "- > ", "- missing ", "plain text ", "-> \\-> tail ");
        typography(cases, "rightDoubleArrow", patterns.rightDoubleArrow(), "\u21d2",
                "a=>b ", "\\=> literal ", "=>=> ", "\u6f22=>\u00e9\r\n",
                "= > ", "= missing ", "plain text ", "=> \\=> tail ");
        typography(cases, "leftArrow", patterns.leftArrow(), "\u2190",
                "a<-b ", "\\<- literal ", "<-<- ", "\u6f22<-\u00e9\r\n",
                "< - ", "< missing ", "plain text ", "<- \\<- tail ");
        typography(cases, "leftDoubleArrow", patterns.leftDoubleArrow(), "\u21d0",
                "a<=b ", "\\<= literal ", "<=<= ", "\u6f22<=\u00e9\r\n",
                "< = ", "< missing ", "plain text ", "<= \\<= tail ");

        // parser/substitution/InlineReplacements.java:PASS_REPLACEMENTS.
        // Exact decimal-reference values produced by the production codePoints transformation.
        // These rules use find/group/manual output, not escapedEnd (which uses REPLACEMENTS only).
        cases.add(new ProductionWorkload("asciidoc.inline.encodedRightArrow.findCaptures",
                patterns.encodedRightArrow(), FIND_CAPTURES, new String[]{
                "a-&gt;b ", "\\-&gt; literal ", "-&gt;-&gt; ", "\u6f22-&gt;\r\n",
                "a->b ", "-&gt missing ", "plain text ", "-&gt; \\-&gt; tail "}, "&#8594;", 0));
        cases.add(new ProductionWorkload("asciidoc.inline.encodedRightDoubleArrow.findCaptures",
                patterns.encodedRightDoubleArrow(), FIND_CAPTURES, new String[]{
                "a=&gt;b ", "\\=&gt; literal ", "=&gt;=&gt; ", "\u00e9=&gt;\r\n",
                "a=>b ", "=&gt missing ", "plain text ", "=&gt; \\=&gt; tail "}, "&#8658;", 0));
        cases.add(new ProductionWorkload("asciidoc.inline.encodedLeftArrow.findCaptures",
                patterns.encodedLeftArrow(), FIND_CAPTURES, new String[]{
                "a&lt;-b ", "\\&lt;- literal ", "&lt;-&lt;- ", "\u6f22&lt;-\r\n",
                "a<-b ", "&lt- missing ", "plain text ", "&lt;- \\&lt;- tail "}, "&#8592;", 0));
        cases.add(new ProductionWorkload("asciidoc.inline.encodedLeftDoubleArrow.findCaptures",
                patterns.encodedLeftDoubleArrow(), FIND_CAPTURES, new String[]{
                "a&lt;=b ", "\\&lt;= literal ", "&lt;=&lt;= ", "\u00e9&lt;=\r\n",
                "a<=b ", "&lt= missing ", "plain text ", "&lt;= \\&lt;= tail "}, "&#8656;", 0));

        // parser/substitution/InlineReplacements.java:DASH_BOUNDARIES[0..2], applyEncoded scan.
        // Encoding is caller-supplied; no fixed replacement is implied by these three definitions.
        cases.add(new ProductionWorkload("asciidoc.inline.interiorDash.findCaptures",
                patterns.interiorDash(), FIND_CAPTURES, new String[]{
                "a -- b ", "a\n--\nb ", "\\-- b ", "\u6f22 -- \u00e9\r\n",
                "-- b ", "a --", "a--b ", "a --\r\nb "}, null, 0));
        cases.add(new ProductionWorkload("asciidoc.inline.endDash.findCaptures",
                patterns.endDash(), FIND_CAPTURES, new String[]{
                "a -- b ", "a\n--\nb ", "\\-- b ", "\u6f22 -- \u00e9\r\n",
                "-- b ", "a --", "a--b ", "a --\r\nb "}, null, 0));
        cases.add(new ProductionWorkload("asciidoc.inline.startDash.findCaptures",
                patterns.startDash(), FIND_CAPTURES, new String[]{
                "a -- b ", "a\n--\nb ", "\\-- b ", "\u6f22 -- \u00e9\r\n",
                "-- b ", "a --", "a--b ", "a --\r\nb "}, null, 0));

        // parser/block/HeaderParser.java:MAN_PAGE_TITLE, name and section capture materialization.
        cases.add(new ProductionWorkload("asciidoc.header.manPageTitle.matchCaptures",
                patterns.manPageTitle(), MATCH_CAPTURES, new String[]{
                "printf(3)", "git-status(1)", "\u00e9diteur(12)", "tool(0)",
                "tool(section)", "tool(1", "two words(1)", "tool(1)\r\n"}, null, 0));
        // parser/block/HeaderParser.java:AUTHOR_DELIMITER, default split limit discards trailing empties.
        cases.add(new ProductionWorkload("asciidoc.header.authorDelimiter.split",
                patterns.authorDelimiter(), SPLIT, new String[]{
                "Jane Doe; John Smith", "Jane; ", "; Jane; ; John;", "\u00c9mile; \u674e \u660e",
                "Jane;John", "Jane;\r\nJohn", "single_author", ""}, null, 0));
        // parser/block/HeaderParser.java:AUTHOR_INFO, Unicode flag and all four named captures.
        cases.add(new ProductionWorkload("asciidoc.header.authorInfo.matchCaptures",
                patterns.authorInfo(), MATCH_CAPTURES, new String[]{
                "Jane Doe <jane@example.org>", "John Q Public", "Solo", "\u00c9mile Zola <e@example.fr>",
                "\u674e \u660e", "Jane Doe <unclosed", "Too Many Separate Name Parts", "Jane Doe\r\n"}, null, 0));
        // parser/block/HeaderParser.java:WHITESPACES, both production operations and exact limits/value.
        final var whitespaceInputs = new String[]{
                "Jane Q Public Jr", "Jane\tDoe", "Jane  Q   Public", "Jane\r\nDoe ",
                "\u00c9mile\u00a0Zola", "single", "", " \t \r\n"};
        cases.add(new ProductionWorkload("asciidoc.header.whitespaces.split3",
                patterns.whitespaces(), SPLIT, whitespaceInputs, null, 3));
        cases.add(new ProductionWorkload("asciidoc.header.whitespaces.replaceAll",
                patterns.whitespaces(), REPLACE_ALL, whitespaceInputs, " ", 0));
        // parser/block/HeaderParser.java:REVISION_INFO, lazy captures and negative lookaheads.
        cases.add(new ProductionWorkload("asciidoc.header.revisionInfo.matchCaptures",
                patterns.revisionInfo(), MATCH_CAPTURES, new String[]{
                "v1.2, 2026-01-02: draft", "1.0, 2026-01-02", "2026-01-02", "v2: \u00e9dition",
                "", ":attribute: not a revision", "{revnumber}, {revdate}: pending", "v1, date\r\nnext"}, null, 0));
        // parser/block/HeaderParser.java:XML_TAG, exact empty replacement.
        cases.add(new ProductionWorkload("asciidoc.header.xmlTag.replaceAll",
                patterns.xmlTag(), REPLACE_ALL, new String[]{
                "Jane <jane@example.org>", "<b>Jane</b> Doe", "<a><b>name</b></a>", "\u00c9mile <e@x.fr>\r\n",
                "plain name", "name <unclosed", "<> name", "<x\r\ny>name"}, "", 0));

        // parser/inline/InlineParser.java:NATIVE_MACRO_PREFIX, retained matcher and transparent bounds.
        // Regions end immediately after each opening bracket, with default anchoring bounds.
        cases.add(new ProductionWorkload("asciidoc.inline.nativeMacroPrefix.boundedFind",
                patterns.nativeMacroPrefix(), NATIVE_PREFIX_FIND, new String[]{
                "text footnote:\u00e9_1[", "hyperlink:https://example.org[", "text pass:quotes,attributes[",
                "\u6f22\r\nmenu:File & Edit[", "text include::chapter.adoc[", "xinclude::chapter.adoc[",
                "image:target without bracket ", "link:target[not-at-end "}, null, 0));

        // renderer/pdf/FoRenderer.java:SCHEME, DOTALL matches (not URI validation).
        cases.add(new ProductionWorkload("asciidoc.pdf.scheme.matches",
                patterns.scheme(), MATCHES, new String[]{
                "file:/tmp/image.png", "https://example.org/a", "a+1.2-x:\r\npayload", "data:image/svg+xml,\u6f22",
                "relative/image.png", "1invalid:value", ":missing", ""}, null, 0));
        // renderer/pdf/FoRenderer.java:ENTITIES.
        // The shared callback quotes group(1), as required by the harness contract.
        // It measures functional replacement/captures, NOT production entity decoding/error recovery.
        cases.add(new ProductionWorkload("asciidoc.pdf.entities.functionalReplace",
                patterns.entities(), FUNCTIONAL_REPLACE, new String[]{
                "&amp;&lt;&gt;&quot;&apos; ", "&nbsp;&vert;&lbrack;&rbrack;&num; ", "&#169; &#x1F600; ",
                "\u6f22 &amp;\r\n", "ordinary text ", "&unknown; &#xZZ; &#; ",
                "&amp missing; &#12", "&#x110000; &#999999999999999999999; "}, null, 0));
        // renderer/html/HtmlEscaping.java:CHARACTER_REFERENCE, suffix region lookingAt.
        // Candidate regions begin at every '&', as in the renderer's guard.
        cases.add(new ProductionWorkload("asciidoc.html.characterReference.regionLookingAt",
                patterns.htmlCharacterReference(), REGION_LOOKING_AT, new String[]{
                "&amp; text ", "&copy; &frac12; ", "&#169; &#123456; ", "&#x1F600; \u6f22\r\n",
                "&a; &#12; &#x12; ", "&amp missing ", "plain text ", "&amp;&lt; tail "}, null, 0));
        // renderer/html/TocVisitor.java:DROP_ANCHOR_RX, exact empty replacement.
        cases.add(new ProductionWorkload("asciidoc.html.dropAnchor.replaceAll",
                patterns.dropAnchor(), REPLACE_ALL, new String[]{
                "<a href=\"#id\">Title</a> ", "<a id='x'></a><b>Title</b> ", "<a>one</a><a>two</a> ",
                "<a\r\nhref='x'>\u00e9</a> ", "plain title ", "<abbr>word</abbr> ",
                "<a href='unclosed' ", "<A>case</A> </a > "}, "", 0));
        // model/ConditionalBlock.java:OR_SEPARATOR and AND_SEPARATOR, preserving all empty fields.
        cases.add(new ProductionWorkload("asciidoc.conditional.orSeparator.splitKeepEmpty",
                patterns.orSeparator(), SPLIT, new String[]{
                "a,b,c", ",a,,b,", ",", "\u00e9,\u6f22", "a,\r\nb,", "a+b", "single", ""}, null, -1));
        cases.add(new ProductionWorkload("asciidoc.conditional.andSeparator.splitKeepEmpty",
                patterns.andSeparator(), SPLIT, new String[]{
                "a+b+c", "+a++b+", "+", "\u00e9+\u6f22", "a+\r\nb+", "a,b", "single", ""}, null, -1));

        // Existing seven definitions: reuse AsciiDocPatternsImpl rather than redeclaring them.
        // parser/attribute/HeaderAttributeEffects.java:INTEGER
        cases.add(new ProductionWorkload("asciidoc.attribute.integer.matches",
                existing.integer(), MATCHES, new String[]{
                "12345", "+42", "-17", "0", "123x", "+", "\u0661\u0662", "42\r\n"}, null, 0));
        // renderer/pdf/FoRenderer.java:LENGTH
        cases.add(new ProductionWorkload("asciidoc.pdf.length.matches",
                existing.length(), MATCHES, new String[]{
                "123px", "1.25em", "100%", "42", "12pixels", "1.", "\u0661pt", "12pt\r\n"}, null, 0));
        // parser/internal/ParserSibling.java:ATTRIBUTE_DEFINITION, named and optional captures.
        cases.add(new ProductionWorkload("asciidoc.attribute.definition.matchCaptures",
                existing.attributeDefinition(), MATCH_CAPTURES, new String[]{
                ":title: Document title", ":toc:", ":author: \u00c9mile Zola", ":name:\tvalue  ",
                "title: missing colon", ":broken", ":\tbad: x", ":title: value\r\n"}, null, 0));
        // parser/block/HeaderParser.java:HEADER_MACRO; contains("::") preguard is not modeled.
        cases.add(new ProductionWorkload("asciidoc.header.macro.matches",
                existing.headerMacro(), MATCHES, new String[]{
                "image::logo.png[Logo]", "include::chapter.adoc[]", "video::clip.mp4[width=640]  ",
                "image::\u6f22.png[\u00e9]\r\n", "image:logo.png[]", "image::logo.png[", "ordinary text", ""}, null, 0));
        // parser/internal/ParserSibling.java:ATTRIBUTE_VALUE, bounded matches and named name capture.
        // Tokens make complete candidate regions available to the common retained/reset matcher.
        // This is not TextScanner's full brace/escape/passthrough-protection algorithm.
        cases.add(new ProductionWorkload("asciidoc.attribute.reference.regionMatches",
                existing.attributeReference(), REGION_MATCHES, new String[]{
                "{docname} {title} ", "text {author} tail ", "{file-name} {\u00e9dition} ",
                "{name\\} {next}\r\n", "ordinary text ", "{unclosed text ", "{contains space} ", "{} {{nested}} "}, null, 0));
        // parser/inline/InlineParser.java:EMAIL_PATTERN, repeated find(start); '@' preguard not modeled.
        cases.add(new ProductionWorkload("asciidoc.inline.email.findFrom",
                existing.email(), FIND_FROM, new String[]{
                "text jane.doe@example.org tail ", "a@b.io c.d+tag@example.com ", "support@yupiik.com ",
                "\u6f22 first.last@sub.example.net\r\n", "ordinary text ", "invalid@example ",
                "invalid @ example . org ", "\u00e9@exemple.fr @x.io "}, null, 0));
        // renderer/pdf/FoRenderer.java:GRAPHEME, group(0) materialization including multi-unit clusters.
        cases.add(new ProductionWorkload("asciidoc.pdf.grapheme.findCaptures",
                existing.grapheme(), FIND_CAPTURES, new String[]{
                "Plain ASCII text. ", "Cafe\u0301 re\u0301sume\u0301 ",
                "\ud83d\udc69\u200d\ud83d\udcbb \ud83d\udc68\u200d\ud83d\udc69\u200d\ud83d\udc67 ",
                "\ud83c\uddeb\ud83c\uddf7 \ud83c\uddfa\ud83c\uddf8 ", "\ud83d\udc4d\ud83c\udffd ",
                "\u6f22\u5b57\u304b\u306a\r\n", "\ud800x\udc00\r\n", ""}, null, 0));
        return List.copyOf(cases);
    }

    private static void typography(final List<ProductionWorkload> cases, final String name,
                                   final Regex regex, final String replacement, final String... inputs) {
        cases.add(new ProductionWorkload("asciidoc.inline." + name + ".findCaptures",
                regex, FIND_CAPTURES, inputs, replacement, 0));
        cases.add(new ProductionWorkload("asciidoc.inline." + name + ".escapedLookingAt",
                regex, ESCAPED_LOOKING_AT, inputs, replacement, 0));
    }
}
