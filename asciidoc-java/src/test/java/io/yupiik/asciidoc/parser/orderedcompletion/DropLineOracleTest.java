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
package io.yupiik.asciidoc.parser.orderedcompletion;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DropLineOracleTest {
    private record Case(String name, String source, Map<String, String> attributes, String first, String next) {
        private Case(final String name, final String source, final String first, final String next) {
            this(name, source, Map.of("attribute-missing", "drop-line"), first, next);
        }
    }

    private static String p(final String value) {
        return " <div class=\"paragraph\">\n <p>" + value + "</p>\n </div>\n";
    }

    // Independently recaptured with Ruby Asciidoctor 2.0.26, not candidate-generated output.
    private List<Case> cases() {
        return List.of(
                new Case("counter-before", "{counter:seq} {missing}", "", "next 2"),
                new Case("counter-after", "{missing} {counter:seq}", "", "next 2"),
                new Case("silent-counter", "{missing} {counter2:seq}", "", "next 2 current 2"),
                new Case("multiline", "first\nbad {missing} {counter:seq}\nlast", "first\nlast", "next 2"),
                new Case("all-suppressed", "{missing} {counter:seq}\n{missing} {counter:seq}", "", "next 3"),
                new Case("edge-lines", "{missing}\ncenter\n{missing}", "center", null),
                new Case("empty-defined", "a {empty} b", Map.of("attribute-missing", "drop-line", "empty", ""), "a  b", null),
                new Case("escaped", "\\{missing} {counter:seq}\n{missing\\} {counter:seq}", "{missing} 1\n{missing} 2", "next 3"),
                new Case("link-target", "link:https://example.invalid/{missing}[ok] {counter:seq}", "", "next 2"),
                new Case("link-label-counter", "link:https://example.invalid/[{missing} {counter:seq}]", "", "next 2"),
                new Case("link-counter-missing", "link:https://example.invalid/{counter:seq}[ok] {missing}", "", "next 2"),
                new Case("quote", "*before {missing} {counter:seq} after*", "", "next 2"),
                new Case("wrapped-quote", "*first\nbad {missing} {counter:seq}\nlast*", "<strong>first\nlast</strong>", "next 2"),
                new Case("wrapped-quote-open-dropped", "*first {missing} {counter:seq}\nlast*", "last</strong>", "next 2"),
                new Case("code", "`before {missing} {counter:seq} after`", "", "next 2"),
                new Case("wrapped-code", "`first\nbad {missing} {counter:seq}\nlast`", "<code>first\nlast</code>", "next 2"),
                new Case("plus-pass", "+{missing} {counter:seq}+\n++{missing} {counter:seq}++\n+++{missing} {counter:seq}+++",
                        "{missing} {counter:seq}\n{missing} {counter:seq}\n{missing} {counter:seq}", "next 1"),
                new Case("pass-none", "pass:[{missing} {counter:seq}]", "{missing} {counter:seq}", "next 1"),
                new Case("pass-attributes", "pass:attributes[{missing} {counter:seq}]", "", "next 2"),
                new Case("pass-attributes-middle", "before pass:attributes[{missing} {counter:seq}] after", "before  after", "next 2"),
                new Case("pass-attributes-order", "{missing} pass:attributes[{counter:seq}] {counter:seq}", "", "next 2"),
                new Case("listing-default", "----\n{missing} {counter:seq}\n----", "{missing} {counter:seq}", "next 1"),
                new Case("listing-attributes", "[subs=attributes]\n----\n{missing} {counter:seq}\n----", "", "next 2"),
                new Case("header-policy", ":attribute-missing: drop-line\n\n{missing} {counter:seq}", Map.of(), "", "next 2"),
                new Case("body-policy", "intro\n\n:attribute-missing: drop-line\n\n{missing} {counter:seq}", Map.of(), "", "next 2"),
                new Case("soft-global-header-skip", ":attribute-missing: skip\n\n{missing} {counter:seq}", Map.of("attribute-missing", "drop-line@"), "{missing} 1", "next 2"),
                new Case("header-policy-global-defined", ":attribute-missing: drop-line\n\n{missing} {counter:seq}", Map.of("missing", "present"), "present 1", "next 2"),
                new Case("hardbreaks", "[%hardbreaks]\nfirst\nbad {missing} {counter:seq}\nlast", "first<br>\nlast", "next 2"),
                new Case("explicit-break", "first +\nbad {missing} {counter:seq} +\nlast", "first<br>\nlast", "next 2"),
                new Case("list", "* {missing} {counter:seq}\n* next {counter:seq}", "", null),
                new Case("attribute-value-missing", "{value}", Map.of("attribute-missing", "drop-line", "value", "{missing} {counter:seq}"), "{missing} {counter:seq}", "next 1"),
                new Case("attribute-value-lf", "before {value} after\nlast", Map.of("attribute-missing", "drop-line", "value", "X\n{missing} {counter:seq}\nY"), "before X\n{missing} {counter:seq}\nY after\nlast", "next 1"),
                new Case("header-value-missing", ":value: {missing} {counter:seq}\n\nbefore {value} after", "before  after", "next 2"),
                new Case("pass-lf", "first pass:attributes[inside\n{missing} {counter:seq}\nend] last", "first inside\nend last", "next 2"),
                new Case("pass-missing-outer-counter", "pass:attributes[{missing}] {counter:seq}", " 1", "next 2"),
                new Case("two-missing-counters", "{missing} {counter:seq} {missing2} {counter:seq}", "", "next 3"),
                new Case("generated-lf-direct-missing-after", "before {value} {missing} {counter:seq}\nlast", Map.of("attribute-missing", "drop-line", "value", "X\nY"), "before X\nlast", "next 2"),
                new Case("generated-lf-direct-missing-before", "before {missing} {value} {counter:seq}\nlast", Map.of("attribute-missing", "drop-line", "value", "X\nY"), "Y 1\nlast", "next 2"),
                new Case("outer-counter-before-pass", "pass:attributes[{counter:seq}] then {counter:seq}", "2 then 1", "next 3"),
                new Case("pass-hidden-physical-lf", "first pass:[hidden\n{missing}] after {missing} {counter:seq}\nlast", "last", "next 2")
        );
    }

    private Document document(final Case test, final Parser.SyntaxProfile profile) {
        final var tail = test.next() == null ? "" : "\n\nnext {counter:seq}" + (test.name().equals("silent-counter") ? " current {seq}" : "");
        return new Parser(new Parser.Configuration().setGlobalAttributes(test.attributes()).setSyntaxProfile(profile))
                .parse(test.source() + tail, new Parser.ParserContext(null));
    }

    private String expected(final Case test) {
        final var next = test.next() == null ? "" : p(test.next());
        if (test.name().startsWith("listing-")) {
            return " <div class=\"listingblock\">\n <div class=\"content\">\n <pre>" + test.first() + "</pre>\n </div>\n </div>\n" + next;
        }
        if (test.name().equals("list")) {
            return " <div class=\"ulist\">\n <ul>\n  <li>\n   <p></p>\n  </li>\n  <li>\n   <p>next 2</p>\n  </li>\n </ul>\n </div>\n";
        }
        return (test.name().equals("body-policy") ? p("intro") : "") + p(test.first()) + next;
    }

    private String markdownExpected(final Case test) {
        if (test.name().equals("list")) {
            return "- \n- next 2\n";
        }
        final var next = test.next() == null ? "" : test.next() + '\n';
        if (test.name().startsWith("listing-")) {
            return "```\n" + test.first() + "\n```\n\n" + next;
        }
        final var first = switch (test.name()) {
            case "wrapped-quote" -> "**first\nlast**";
            case "wrapped-quote-open-dropped" -> "last**";
            case "wrapped-code" -> "`first\nlast`";
            case "pass-missing-outer-counter" -> "1";
            case "hardbreaks", "explicit-break" -> "first\\\nlast";
            default -> test.first();
        };
        return (test.name().equals("body-policy") ? "intro\n\n" : "") +
                (first.isEmpty() ? "" : first + '\n' + (next.isEmpty() ? "" : "\n")) + next;
    }

    @TestFactory
    Stream<DynamicTest> htmlOracleCases() {
        return cases().stream().map(test -> DynamicTest.dynamicTest(test.name(),
                () -> assertRenderings(test, Parser.SyntaxProfile.BROAD)));
    }

    @TestFactory
    Stream<DynamicTest> configuredAttributesRemainOverridableDefaultsInBothProfiles() {
        // Explicit Java contract: configuration values are defaults, unlike Ruby's locked external attributes.
        final var defaults = List.of(
                new Case("header-overrides-configured-policy", ":attribute-missing: skip\n\n{missing} {counter:seq}", "{missing} 1", "next 2"),
                new Case("header-unsets-configured-policy", ":attribute-missing!:\n\n{missing} {counter:seq}", "{missing} 1", "next 2"));
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> defaults.stream().map(test ->
                DynamicTest.dynamicTest(profile + ":" + test.name(), () -> assertRenderings(test, profile))));
    }

    private void assertRenderings(final Case test, final Parser.SyntaxProfile profile) {
        final var document = document(test, profile);
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        assertEquals(expected(test), renderer.result());
        renderer.visit(document);
        assertEquals(expected(test) + expected(test), renderer.result());
        final var markdown = new GithubFlavoredMarkdownRenderer();
        markdown.visit(document);
        final var first = markdown.result();
        assertEquals(markdownExpected(test), first);
        markdown.visit(document);
        assertEquals(first, markdown.result());
    }
}
