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

import java.util.List;
import java.util.ArrayList;
import java.util.regex.Matcher;

import static io.yupiik.regex.compiler.ProductionWorkload.Operation.FIND_CAPTURES;
import static io.yupiik.regex.compiler.ProductionWorkload.Operation.FUNCTIONAL_REPLACE;
import static io.yupiik.regex.compiler.ProductionWorkload.Operation.MATCHES;
import static io.yupiik.regex.compiler.ProductionWorkload.Operation.MATCH_CAPTURES;
import static io.yupiik.regex.compiler.ProductionWorkload.Operation.REPLACE_ALL;
import static io.yupiik.regex.compiler.ProductionWorkload.Operation.REPLACE_FIRST;
import static io.yupiik.regex.compiler.ProductionWorkload.Operation.SPLIT;

/**
 * Eight-seed, fresh-call regex workloads, not end-to-end application benchmarks.
 * Expressions and flags come from ProductionOtherPatterns; the harness must use regex.flags().
 * Normalization inputs are already decomposed where appropriate: NFD/lowercasing, URL parsing,
 * SDKMAN strip(), version '-' to '.' conversion, and application guards are not measured.
 *
 * <p>Production image replacement builds a figure using groups 1 and 2. The shared functional
 * operation always returns quoteReplacement(group(1)), so it cannot model that callback.
 * The image case instead measures captured replacement with $2, plus capture scanning.
 * The Javadoc group-1 functional case is explicitly a synthetic identity-content variant,
 * not the production backtick-wrapped named replacement. It exercises literal dollar/backslash
 * handling in the universal functional callback without changing the production pattern.</p>
 *
 * <p>Default String.split and Pattern.split calls use limit 0. Additional -1, 1, 2 and 3
 * cases are labelled semantic variants, not claims about production call sites.
 * The additional .stringApi variants also measure String.split's literal-separator fast paths.</p>
 *
 * <p>Also includes AsciiDoc's greater-than and [,;] String.split call sites.
 * Excludes tokenizer patterns, arbitrary user patterns, platform-dependent pathSeparator, JavaScript/TypeScript,
 * Maven globs and full codec/rendering/replacement pipelines. Configured-pattern samples
 * carry representative- names; they do not establish coverage of arbitrary configuration.
 * PREAMBLE is declaration-only coverage, since no production use was identified.
 * No result on these small reused corpora establishes a universal engine speedup.</p>
 */
public final class ProductionOtherCases {
    private ProductionOtherCases() {
        // No instances.
    }

    public static List<ProductionWorkload> cases() {
        final var p = ProductionOtherPatternsImpl.INSTANCE;
        final var coordinates = seeds("12,34", "0 , 999", "123\t,\t456", "12,34\n", "-1,2", "1,", "\u0661,\u0662", "");
        final var encrypted = seeds("{YWJjZA==}", "prefix {a\nb} suffix", "${env.HOME}", "{a}{b}", "\\{escaped\\}", "{unclosed", "{\u6f22\u5b57}", "");
        final var dots = seeds("1.2.3", "17", ".1..2.", "...", "1.0-SNAPSHOT", "1\uff0e2", "1.2\n3", "");
        final var sdk = seeds("17.0.1  21.0.2", "8 11 17 21", " 17 ", "   ", "17\t21", "\u00a017\u00a021", "17\n21", "");
        final var titles = seeds("A \"quoted\" title", "first\nsecond", "\"\n\"", "plain title", "\u00c9tude \"\u6f22\u5b57\"", "line\r\nnext", "\ud800", "");
        final var normalized = seeds("cafe\u0301 re\u0301sume\u0301", "a\u0300\u0301\u036f", "\u00e9", "\u6f22\u5b57", "a\u1ab0b", "plain", "\ud800\u0301", "");
        final var controls = seeds("line\nnext\tword", "a\u0000b\u007fc", "a\u200db\u200ec", "\r\n", "\u00e9\u6f22\u5b57", "\ud83d\udc69\u200d\ud83d\udcbb", "\ud800", "");
        final var tokens = seeds("one, two;three!", " leading trailing ", "...", "one\ttwo\nthree", "caf\u00e9\u2014\u6f22\u5b57", "a_b-c/d", "\ud800", "");
        final var code = seeds("Use {@code value} here", "{@code a\nb}{@code c}", "{@code|pipe}", "{@code $1\\path}", "{@code \u6f22\u5b57}", "{@code\tno}", "{@code unclosed", "");
        final var images = seeds(
                "<div class=\"imageblock\"><div class=\"content\"><img src=\"a.png\"></div></div>",
                "<div class=\"imageblock wide\">\n<div class=\"content\">first\nsecond</div>\n</div>",
                "<div class=\"imageblock left right\"><div class=\"content\">$2\\path</div></div>",
                "<div class=\"imageblock\"><div class=\"content\">\u6f22\u5b57</div></div>",
                "<div class=\"imageblock\"><div class=\"content\"></div></div>",
                "<div class=\"imageblock\"><div class=\"content\">unclosed",
                "<div class=\"other\"><div class=\"content\">no</div></div>", "");
        final var preambles = seeds(
                "<div id=\"preamble\"><div class=\"sectionbody\">intro</div></div>",
                "<div id=\"preamble\">\n<div class=\"sectionbody\">a\nb</div>\n</div>",
                "before<div id=\"preamble\"><div class=\"sectionbody\">$1\\x</div></div>after",
                "<div id=\"preamble\"><div class=\"sectionbody\">\u6f22\u5b57</div></div>",
                "<div id=\"preamble\"><div class=\"sectionbody\"></div></div>",
                "<div id=\"preamble\"><div class=\"sectionbody\">unclosed",
                "<div id=\"other\">no</div>", "");
        final var links = seeds("link:https://example.org[Example]", "a link:a[] link:b[B] z", "link:a[$1\\x]", "link:\u6f22\u5b57[\u00c9tude]", "link:a[line\nbreak]", "link:a[unclosed", "link:bad path[no]", "");
        final var schemes = seeds("https://example.org", "mailto:a@example.org", "git+ssh:path\nnext", "x:", "1http:path", "/relative/path", "\u00e9:path", "");
        final var versions = seeds("1.2.3", "v12.34.567-RC1", "1.2.3-SNAPSHOT", "v0.0.0", "1.2", "1.2.3.4", "v\u0661.2.3", "");
        final var html = seeds("index.html", "guide/chapter.html", ".html", "\u6f22\u5b57.html", "index.HTML", "index.html.bak", "line\nnext.html", "");
        final var suffixes = seeds("slides.adoc", "slidesXadoc", ".adoc", "\u6f22\u5b57.adoc", "slides.adoc\n", "slides.adoc.bak", "adoc", "");
        final var configured = seeds("version=\"1.0\"", "a version=\"old\" version=\"next\"", "version=\"\"", "version=\"$1\\path\"", "version=\"\u6f22\u5b57\"", "version=\"unclosed", "VERSION=\"no\"", "");
        final var cases = List.of(
                workload("coordinates-match-captures", p.coordinates(), MATCH_CAPTURES, coordinates, "", 0),
                workload("codec-match-named-value", p.encrypted(), MATCH_CAPTURES, encrypted, "", 0),
                // Independent find coverage, not the production matches-then-conditional-find control flow.
                workload("codec-find-captures-variant", p.encrypted(), FIND_CAPTURES, encrypted, "", 0),
                workload("version-dot-split", p.versionDots(), SPLIT, dots, "", 0),
                workload("sdkman-space-split", p.sdkSpaces(), SPLIT, sdk, "", 0),
                workload("multi-release-path-matches", p.multiReleasePath(), MATCHES,
                        seeds("jar:file:/a.jar!/META-INF/versions/17/", "/META-INF/versions/9/", "a/META-INF/versions/001/", "\u6f22/META-INF/versions/21/", "META-INF/versions/17/", "a/META-INF/versions/17/X.class", "a/META-INF/versions/x/", ""), "", 0),
                workload("minisite-title-replace", p.linkTitle(), REPLACE_ALL, titles, " ", 0),
                workload("normalization-combining-marks", p.combiningMarks(), REPLACE_ALL, normalized, "", 0),
                workload("normalization-cc-cf", p.controls(), REPLACE_ALL, controls, " ", 0),
                workload("normalization-punctuation-split", p.punctuation(), SPLIT, tokens, "", 0),
                workload("javadoc-named-replacement", p.javadocCode(), REPLACE_ALL, code, "`${content}`", 0),
                workload("javadoc-find-captures-variant", p.javadocCode(), FIND_CAPTURES, code, "", 0),
                workload("javadoc-functional-group1-variant", p.javadocCode(), FUNCTIONAL_REPLACE, code, "", 0),
                workload("slide-image-find-captures", p.imageBlock(), FIND_CAPTURES, images, "", 0),
                workload("slide-image-captured-group2-variant", p.imageBlock(), REPLACE_ALL, images, "$2", 0),
                workload("slide-preamble-declaration-find-captures", p.preamble(), FIND_CAPTURES, preambles, "", 0),
                workload("slide-inline-link-find-captures", p.inlineLink(), FIND_CAPTURES, links, "", 0),
                workload("cli-maven-uri-scheme-matches", p.uriScheme(), MATCHES, schemes, "", 0),
                workload("version-default-matches", p.defaultVersion(), MATCHES, versions, "", 0),
                workload("version-default-captures-variant", p.defaultVersion(), MATCH_CAPTURES, versions, "", 0),
                workload("html-default-include-matches", p.defaultHtmlInclude(), MATCHES, html, "", 0),
                workload("index-token-split", p.indexTokens(), SPLIT,
                        seeds("abc123 def456", " leading trailing ", "a--b___c", "ABC", "caf\u00e9 \u6f22\u5b57", "123", "\ud800", ""), "", 0),
                workload("minisite-nonword-replace", p.nonWord(), REPLACE_ALL,
                        seeds("My Site!", "a_b-123", "caf\u00e9", "\u6f22\u5b57", "\n\t", "ASCII123", "\ud800", ""), "", 0),
                workload("minisite-leading-slash-first", p.leadingSlash(), REPLACE_FIRST,
                        seeds("/guide.html", "//guide", "/", "guide/path", "/\u6f22\u5b57", "\n/path", "\ud800/path", ""), "", 0),
                workload("json-schema-reference-first", p.schemaReference(), REPLACE_FIRST,
                        seeds("#/definitions/A", "prefix#/A#/B", "#/", "#//", "#/\u6f22\u5b57", "#A", "\ud800", ""), "", 0),
                workload("slide-mailto-prefix-first", p.mailtoPrefix(), REPLACE_FIRST,
                        seeds("mailto:a@example.org", "mailto:", "mailto:mailto:a", "mailto:\u6f22", "MAILTO:a", "xmailto:a", "\nmailto:a", ""), "", 0),
                workload("slide-scheme-prefix-first", p.schemePrefix(), REPLACE_FIRST, schemes, "", 0),
                workload("slide-details-first", p.detailsRemoval(), REPLACE_FIRST,
                        seeds(" <div class=\"details\">author</div>\nbody", "<div class=\"details\">a\nb</div>", "<div class=\"details\"></div><div class=\"details\">keep</div>", "<div class=\"details\">\u6f22</div>", "<div class=\"details\">unclosed", "<div class='details'>no</div>", "\ud800", ""), "", 0),
                workload("slide-preamble-first", p.preambleRemoval(), REPLACE_FIRST, preambles, "", 0),
                workload("slide-adoc-suffix-html-first", p.adocSuffix(), REPLACE_FIRST, suffixes, ".html", 0),
                workload("pdf-adoc-suffix-first", p.adocSuffix(), REPLACE_FIRST, suffixes, ".pdf", 0),
                workload("cucumber-id-replace", p.cucumberId(), REPLACE_ALL,
                        seeds("Feature: A scenario!", "abc_123-XYZ", "caf\u00e9", "\u6f22\u5b57", "a\nb\tc", "$1\\path", "\ud800", ""), "_", 0),
                workload("github-uri-template-replace", p.uriTemplate(), REPLACE_ALL,
                        seeds("https://host/upload{?name,label}", "a{x}b{y}", "{}", "{unclosed", "{\u6f22\u5b57}", "{a\nb}", "plain", ""), "", 0),
                workload("split-newline", p.newline(), SPLIT,
                        seeds("one\ntwo\n", "\none", "\n\n", "one\r\ntwo", "one", "\u6f22\n\u5b57", "\ud800\n", ""), "", 0),
                workload("split-comma", p.comma(), SPLIT, separated(","), "", 0),
                workload("split-semicolon", p.semicolon(), SPLIT, separated(";"), "", 0),
                workload("split-slash", p.slash(), SPLIT, separated("/"), "", 0),
                workload("split-pipe", p.pipe(), SPLIT, separated("|"), "", 0),
                workload("split-colon", p.colon(), SPLIT, separated(":"), "", 0),
                workload("split-ampersand", p.ampersand(), SPLIT, separated("&"), "", 0),
                workload("split-equals", p.equalsSign(), SPLIT, separated("="), "", 0),
                workload("split-underscore", p.underscore(), SPLIT, separated("_"), "", 0),
                workload("split-single-space", p.space(), SPLIT, separated(" "), "", 0),
                workload("split-comma-space", p.commaSpace(), SPLIT, separated(", "), "", 0),
                workload("split-dot-preserve-empty-variant", p.versionDots(), SPLIT, dots, "", -1),
                workload("split-comma-preserve-empty-variant", p.comma(), SPLIT, separated(","), "", -1),
                workload("split-equals-limit2-variant", p.equalsSign(), SPLIT, separated("="), "", 2),
                workload("split-colon-limit3-variant", p.colon(), SPLIT, separated(":"), "", 3),
                workload("split-pipe-limit1-variant", p.pipe(), SPLIT, separated("|"), "", 1),
                workload("representative-configured-page-filter", p.representativePageFilter(), MATCHES,
                        seeds("draft.html", "guide/private-page.html", "public.html", "draft.HTML", "private\npage.html", "draft-\u6f22.html", "draft.html.bak", ""), "", 0),
                workload("representative-configured-committer-email", p.representativeCommitterEmail(), MATCHES,
                        seeds("a@example.org", "first.last+tag@example.org", "\u6f22@example.org", "a@other.org", "a@example.org trailing", "a@@example.org", "@example.org", ""), "", 0),
                workload("representative-configured-property-find", p.representativePropertyKey(), FIND_CAPTURES,
                        seeds("db.password", "secret.token", "password", "PASSWORD", "public.key", "\u6f22token\u5b57", "pass\nword", ""), "", 0),
                workload("representative-configured-captured-replacement", p.representativeConfiguredReplacement(), REPLACE_ALL, configured, "version=\"$1-new\"", 0),
                workload("representative-configured-literal-replacement", p.representativeConfiguredReplacement(), REPLACE_ALL, configured, Matcher.quoteReplacement("$1\\path"), 0),
                workload("representative-confluence-href-replacement", p.representativeConfluenceHref(), REPLACE_ALL,
                        seeds("<a href=\"guide.page.html\">Guide</a>", "href=\"guideXpageYhtml\"", "href=\"guide.page.html\" href=\"guide.page.html\"", "href=\"guide\u6f22page.html\"", "href=\"guide\npage.html\"", "href='guide.page.html'", "href=\"unclosed", ""), "href=\"https://wiki.example/pages/123\"", 0));
        final var result = new ArrayList<>(cases);
        result.add(new ProductionWorkload("asciidoc.include.stringSplit", p.includeSeparators(),
                ProductionWorkload.Operation.STRING_SPLIT, separated(",;"), "", 0));
        result.add(new ProductionWorkload("asciidoc.menu.stringSplit", p.menuSeparator(),
                ProductionWorkload.Operation.STRING_SPLIT, separated(">"), "", 0));
        for (final var entry : cases) {
            if (entry.name().startsWith("split-") || entry.name().equals("index-token-split")) {
                result.add(new ProductionWorkload(entry.name() + ".stringApi", entry.regex(),
                        ProductionWorkload.Operation.STRING_SPLIT, entry.inputs(), entry.replacement(), entry.limit()));
            }
        }
        return List.copyOf(result);
    }

    private static ProductionWorkload workload(final String name, final Regex regex,
                                               final ProductionWorkload.Operation operation,
                                               final String[] inputs, final String replacement, final int limit) {
        return new ProductionWorkload(name, regex, operation, inputs, replacement, limit);
    }

    private static String[] seeds(final String... inputs) {
        if (inputs.length != 8) {
            throw new IllegalArgumentException("Expected exactly eight seeds, got " + inputs.length);
        }
        return inputs;
    }

    private static String[] separated(final String separator) {
        return seeds("one" + separator + "two" + separator + "three", separator + "leading",
                "trailing" + separator, separator + separator, "plain", "\u6f22" + separator + "\u5b57",
                "a" + separator + separator + "b" + separator + "\ud800", "");
    }
}
