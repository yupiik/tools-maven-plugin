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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.yupiik.regex.api.Matcher;
import io.yupiik.regex.api.Regex;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

public class OptimizationRegressionTest {
    @Test
    public void prefixPresenceProbeStillValidatesTheWholeLiteral() throws Exception {
        assertParity(
                List.of("abcdef", "abcdef$", "abcdef\\z", "abcdef\\b", "(abc)def[0-9]", "a[0-9]"),
                List.of(
                        "",
                        "a",
                        "abcde",
                        "xbcdef",
                        "xabcde",
                        "xabcdef",
                        "aXabcdef7",
                        "abcdef\n",
                        "abcdefabcdef",
                        "\ud800abcdef\udc00"));
    }

    @Test
    public void multiCharacterPrefixesHaveABoundedPresenceProbe() {
        try (final var compiled =
                Compiler.compile(Map.of("prefixpresence.Patterns", """
                        package prefixpresence;
                        public interface Patterns {
                            @io.yupiik.regex.api.GeneratedPattern("abcdef[0-9]")
                            io.yupiik.regex.api.Regex multi();
                            @io.yupiik.regex.api.GeneratedPattern("a[0-9]")
                            io.yupiik.regex.api.Regex single();
                            @io.yupiik.regex.api.GeneratedPattern(", ")
                            io.yupiik.regex.api.Regex completeLiteral();
                        }
                        """), "--release", "17", "-Aregex.report=false")) {
            assertTrue(compiled.success(), compiled.errors());
            final var source = compiled.generated("prefixpresence.PatternsImpl");
            assertTrue(source.contains("if (to - from < 6) { return -1; }"));
            assertTrue(source.contains("candidate = Strings.indexOf(text, from + 1, to, \"a\");"));
            assertTrue(source.contains("return Strings.indexOf(text, candidate, to, \"abcdef\");"));
            assertTrue(source.contains("return Strings.indexOf(input(), from, to, \"a\");"));
            assertTrue(source.contains("return Strings.indexOf(input(), from, to, \",\");"));
        }
    }

    @Test
    public void guaranteedLiteralPrefixesPreserveSearchAndCaptures() throws Exception {
        assertParity(
                List.of(
                        "abcdef[0-9]",
                        "(abc)def",
                        "a(?:bc)d(?:ef)[0-9]",
                        "ab?cd",
                        "(?:ab|ac)d",
                        "a(?:b[cd])ef",
                        "abc\\x{1f600}"),
                List.of(
                        "",
                        "abcdef7",
                        "abcdeg0",
                        "xabcdef7",
                        "abcde",
                        "abcdef7abcdef8",
                        "acd",
                        "abcd",
                        "abdef",
                        "abcef",
                        "abc\ud83d\ude00",
                        "\ud83d\ude00abcdef7",
                        "\ud800abcdef7",
                        "abcdef7\udc00"));
    }

    @Test
    public void disjointDispatchPreservesOrderContinuationsAndCaptureRollback() throws Exception {
        assertParity(
                List.of(
                        "(?:abc|def|ghi)[0-9]",
                        "(?:(a+)|(b+))c",
                        "(?:(a+)|(b+))a",
                        "(?:ab|a)b",
                        "(?:|a)b",
                        "(?:abc|abd)x",
                        "(?:[ab]x|[cd]y)z",
                        "(?:(a)|(b))+c"),
                List.of(
                        "",
                        "abc0",
                        "def1",
                        "ghi2",
                        "abcx",
                        "aac",
                        "bbc",
                        "aaa",
                        "ab",
                        "b",
                        "abdx",
                        "axz",
                        "dyz",
                        "abc",
                        "abbc",
                        "\ud83d\ude00abc0",
                        "\ud800"));
    }

    @Test
    public void fixedWidthOffsetProbesPreserveEarliestStartAndRegionSemantics() throws Exception {
        assertParity(
                List.of(
                        "[A-Z]{3}:[0-9]{2}",
                        "([A-Z][0-9])Q([A-Z])",
                        "(?:[A-Z][0-9]){2}QR[A-Z]",
                        "[\u0100-\u017f]{2}Q",
                        ".{2}Q",
                        "a?Q",
                        "[A-Z]{1,3}Q",
                        "[A-Z]{2}Q$",
                        "(?<prefix>[A-Z]{2})Q\\k<prefix>"),
                List.of(
                        "",
                        "ABC:12",
                        "AAA:xxABC:12",
                        "AA:12",
                        "AB:ABC:12",
                        "A1QB",
                        "B2QA1QC",
                        "A1B2QRC",
                        "\u0100\u0101Q",
                        "aaQ",
                        "Q",
                        "AQ",
                        "ABQ",
                        "ABQAB",
                        "ABQ\n",
                        "\ud83d\ude00Q",
                        "\ud83d\ude00ABC:12",
                        "\ud800ABC:12",
                        "\udc00"));
    }

    @Test
    public void greedyGiveBackRespectsMinimumsAndNullableFallbacks() throws Exception {
        assertParity(
                List.of(
                        "[0-9]+0x",
                        "[0-9]{2,4}0x",
                        "([0-9]+)0x",
                        "([0-9]+0x)",
                        "[0-9]+0x?",
                        "[0-9]+0(?:x|)",
                        "a+ab",
                        "[ab]*[bc]",
                        "a+a",
                        "[0-9]+0x$"),
                List.of(
                        "",
                        "10x",
                        "1230x",
                        "1230y",
                        "0x",
                        "100x",
                        "12345",
                        "100",
                        "101010y",
                        "aab",
                        "aaab",
                        "aaaa",
                        "abc",
                        "1230x\n",
                        "\ud83d\ude0010x",
                        "\ud80010x",
                        "\udc00"));
    }

    private static void assertParity(final List<String> patterns, final List<String> inputs) throws Exception {
        final var source = new StringBuilder("package optimizationprobe; public interface Patterns {");
        for (var index = 0; index < patterns.size(); index++) {
            source.append("@io.yupiik.regex.api.GeneratedPattern(\"")
                    .append(patterns.get(index).replace("\\", "\\\\").replace("\"", "\\\""))
                    .append("\") io.yupiik.regex.api.Regex p")
                    .append(index)
                    .append("();");
        }
        try (final var compiled = Compiler.compile(
                Map.of("optimizationprobe.Patterns", source.append('}').toString()),
                "--release",
                "17",
                "-Aregex.report=false")) {
            assertTrue(compiled.success(), compiled.errors());
            final var instance = compiled.classLoader()
                    .loadClass("optimizationprobe.PatternsImpl")
                    .getField("INSTANCE")
                    .get(null);
            for (var index = 0; index < patterns.size(); index++) {
                final var pattern = Pattern.compile(patterns.get(index));
                final var regex =
                        (Regex) instance.getClass().getMethod("p" + index).invoke(instance);
                for (final var text : inputs) {
                    for (final CharSequence input : List.of(text, new StringBuilder(text))) {
                        assertEquals(
                                pattern.matcher(input).matches(),
                                regex.matches(input),
                                patterns.get(index) + " boolean");
                        for (var start = 0; start <= input.length(); start++) {
                            for (var end = start; end <= input.length(); end++) {
                                for (final var transparent : List.of(false, true)) {
                                    for (final var anchoring : List.of(false, true)) {
                                        for (var operation = 0; operation < 3; operation++) {
                                            final var expected = pattern.matcher(input)
                                                    .region(start, end)
                                                    .useTransparentBounds(transparent)
                                                    .useAnchoringBounds(anchoring);
                                            final var actual = regex.matcher(input)
                                                    .region(start, end)
                                                    .useTransparentBounds(transparent)
                                                    .useAnchoringBounds(anchoring);
                                            final var label = patterns.get(index) + " region=" + start + ":" + end
                                                    + " transparent=" + transparent + " anchoring=" + anchoring + " op="
                                                    + operation;
                                            var attempts = 0;
                                            while (true) {
                                                final var e = operation == 0
                                                        ? expected.matches()
                                                        : operation == 1 ? expected.lookingAt() : expected.find();
                                                final var a = operation == 0
                                                        ? actual.matches()
                                                        : operation == 1 ? actual.lookingAt() : actual.find();
                                                assertEquals(e, a, label);
                                                assertEquals(expected.hitEnd(), actual.hitEnd(), label + " hitEnd");
                                                assertEquals(
                                                        expected.requireEnd(),
                                                        actual.requireEnd(),
                                                        label + " requireEnd");
                                                if (e) {
                                                    assertCaptures(expected, actual, label);
                                                }
                                                if (!e || operation != 2) {
                                                    break;
                                                }
                                                assertTrue(++attempts <= input.length() + 1, label);
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private static void assertCaptures(
            final java.util.regex.Matcher expected, final Matcher actual, final String label) {
        assertEquals(expected.groupCount(), actual.groupCount(), label);
        for (var group = 0; group <= expected.groupCount(); group++) {
            assertEquals(expected.start(group), actual.start(group), label);
            assertEquals(expected.end(group), actual.end(group), label);
            assertEquals(expected.group(group), actual.group(group), label);
        }
    }
}
