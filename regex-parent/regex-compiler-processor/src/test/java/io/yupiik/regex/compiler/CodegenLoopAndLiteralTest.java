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
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class CodegenLoopAndLiteralTest {
    @Test
    void differentialBoundsFlagsCapturesAndEndState() throws Exception {
        differentialBoundsFlagsCapturesAndEndState(false);
    }

    @Test
    @Tag("regex-exhaustive")
    void exhaustiveDifferentialBoundsFlagsCapturesAndEndState() throws Exception {
        differentialBoundsFlagsCapturesAndEndState(true);
    }

    private void differentialBoundsFlagsCapturesAndEndState(final boolean exhaustive) throws Exception {
        final var patterns = List.of(
                "abcdef",
                "(?:abcdef|abc)x",
                "(abc)(def)?",
                "abc(?i:def)ghi",
                "(?i)abcdef",
                "(?iu)k\u0130s",
                "\u00e9\u212aZ",
                "ab\uD801\uDC00cd",
                "(?=abcdef)abc",
                "(?!(?=abc$)abc)abc",
                "(?=(a){0,4}?b)a*b",
                "(?!(a){0,4}?b)a*",
                "(?=(?=abc$)abc)abc",
                "(?<=(ab))cd",
                "(a){0,4}?b",
                "(a){2,4}?a",
                "(?<last>.){0,3}?b",
                "(?s)(.){1,3}?b",
                "(\\uD801){0,3}?x",
                "(\\x{10400}){0,3}?x",
                "([^x]){0,3}?x",
                "(?iu)(k){0,3}?x",
                "(a){0,3}?\\1",
                "(a){0,3}?(b)?a",
                "(?:(a){0,3}?b|a)c",
                "(?:(a){0,3}?b)+",
                "(?:(a){0,3}?b)?a",
                "(?:(a){0,3}?b)??a",
                "(a){0,3}?(?=(a?))\\2",
                "(a){0,3}?(b)(c)(d)(e)(f)(g)",
                "(?:(a){0,3}?b)+?c",
                "(a)+?b",
                "(a){2,4}?b",
                "(a){4,4}?b",
                "(a){0,0}?b",
                "(?>(a){0,3}?b)a",
                "(?<=(a){1,3}?)b",
                "((a){0,3}?b){1,3}",
                "(a){0,3}?(b){0,3}?a",
                "(?:(a){0,3}?b){1,3}+c");
        final var inputs = List.of(
                "",
                "a",
                "b",
                "ab",
                "aab",
                "aaab",
                "aaaab",
                "aaaaab",
                "abc",
                "abcx",
                "abcdef",
                "abcdefx",
                "abcdefghi",
                "abcDEFghi",
                "aac",
                "abab",
                "abababc",
                "abcdefg",
                "a\nb",
                "\u00e9\u212aZ",
                "\u212a\u0130s",
                "ab\uD801\uDC00cd",
                "\uD801\uDC00x",
                "ab\uD801cd",
                "ab\uDC00cd",
                "\uD801",
                "\uDC00");
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            for (var i = 0; i < patterns.size(); i++) {
                final var pattern = patterns.get(i);
                final var regex = regex(compiled, i);
                final var jdk = Pattern.compile(pattern);
                for (final var input : inputs) {
                    assertEquals(jdk.matcher(input).matches(), regex.matches(input), pattern);
                    for (final var region : regions(input, exhaustive)) {
                        final var from = region.from();
                        final var to = region.to();
                        for (final var transparent : List.of(false, true)) {
                            for (final var anchoring : List.of(false, true)) {
                                // These three assertion searches have retained capture/end-state
                                // differences, pinned with non-optimized controls below.
                                final var searching = !List.of(
                                                "(?!(?=abc$)abc)abc", "(?!(a){0,4}?b)a*", "(?=(?=abc$)abc)abc")
                                        .contains(pattern);
                                for (var operation = 0; operation < (searching ? 3 : 2); operation++) {
                                    final var expected = jdk.matcher(input)
                                            .region(from, to)
                                            .useTransparentBounds(transparent)
                                            .useAnchoringBounds(anchoring);
                                    final var actual = regex.matcher(input)
                                            .region(from, to)
                                            .useTransparentBounds(transparent)
                                            .useAnchoringBounds(anchoring);
                                    final var label = pattern + " input=" + Codegen.stringLiteral(input)
                                            + " region=" + from + ":" + to + " transparent=" + transparent
                                            + " anchoring=" + anchoring + " operation=" + operation;
                                    assertEquals(snapshot(expected, operation), snapshot(actual, operation), label);
                                    // A non-String must follow the same ordered literal comparisons.
                                    final var sequence = regex.matcher(new StringBuilder(input))
                                            .region(from, to)
                                            .useTransparentBounds(transparent)
                                            .useAnchoringBounds(anchoring);
                                    assertEquals(
                                            snapshot(
                                                    jdk.matcher(input)
                                                            .region(from, to)
                                                            .useTransparentBounds(transparent)
                                                            .useAnchoringBounds(anchoring),
                                                    operation),
                                            snapshot(sequence, operation),
                                            label + " CharSequence");
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private List<Region> regions(final String input, final boolean exhaustive) {
        final var length = input.length();
        if (exhaustive) {
            // Preserve the original matrix: every valid region, including all empty regions.
            final var regions = new ArrayList<Region>();
            for (var from = 0; from <= length; from++) {
                for (var to = from; to <= length; to++) {
                    regions.add(new Region(from, to));
                }
            }
            return regions;
        }

        // Default: full input, empty edges, one-unit prefix/suffix cuts and a representative interior.
        // Deduplicate short inputs while retaining deterministic iteration order.
        final var regions = new LinkedHashSet<Region>();
        regions.add(new Region(0, length));
        regions.add(new Region(0, 0));
        regions.add(new Region(length, length));
        if (length > 0) {
            regions.add(new Region(0, length - 1));
            regions.add(new Region(1, length));
            regions.add(new Region(length / 2, length / 2));
        }
        if (length > 1) {
            regions.add(new Region(1, length - 1));
        }
        // Clip both starts and ends at every surrogate-pair split, also testing an empty split region.
        for (var split = 1; split < length; split++) {
            if (Character.isHighSurrogate(input.charAt(split - 1)) && Character.isLowSurrogate(input.charAt(split))) {
                regions.add(new Region(0, split));
                regions.add(new Region(split, length));
                regions.add(new Region(split, split));
            }
        }
        return List.copyOf(regions);
    }

    private record Region(int from, int to) {}

    @Test
    void retainedAssertionSearchAndClippedCaseFoldingBehavior() throws Exception {
        // The atomic captured-repeat path observes clipped Unicode pairs like
        // the JDK; its non-atomic control retains the old discrepancy. Assertion
        // captures now survive failed search candidates. The final controls still
        // pin the independent transparent-bound requireEnd limitation explicitly.
        final var patterns = List.of(
                "(?iu)(k){0,3}?x",
                "(?iu)(k(?=)){0,3}?x",
                "(?!(a){0,4}?b)a*",
                "(?!(a(?=)){0,4}?b)a*",
                "(?!(?=abc$)abc)abc",
                "(?!(?=a(?:b)c$)a(?:b)c)a(?:b)c",
                "(?=(?=abc$)abc)abc",
                "(?=(?=a(?:b)c$)a(?:b)c)a(?:b)c");
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            for (var i = 0; i < 2; i++) {
                assertEquals(
                        List.of(false, i == 0, false),
                        snapshot(regex(compiled, i).matcher("\uD801\uDC00").region(0, 1), 0));
                assertEquals(
                        List.of(false, true, false),
                        snapshot(
                                Pattern.compile(patterns.get(i))
                                        .matcher("\uD801\uDC00")
                                        .region(0, 1),
                                0));
            }
            for (var i = 2; i < 4; i++) {
                final var expected = snapshot(Pattern.compile(patterns.get(i)).matcher("ab"), 2);
                assertEquals(List.of(true, true, true, "", 2, 2, "a", 0, 1, false, true, true), expected);
                assertEquals(expected, snapshot(regex(compiled, i).matcher("ab"), 2));
                // With no earlier failed search candidate, the two engines agree.
                assertEquals(
                        snapshot(Pattern.compile(patterns.get(i)).matcher("ab").region(2, 2), 2),
                        snapshot(regex(compiled, i).matcher("ab").region(2, 2), 2));
            }
            for (var i = 4; i < patterns.size(); i++) {
                assertEquals(
                        List.of(false, true, true),
                        snapshot(
                                regex(compiled, i)
                                        .matcher("abc")
                                        .region(0, 1)
                                        .useTransparentBounds(true)
                                        .useAnchoringBounds(false),
                                2));
                assertEquals(
                        List.of(false, true, false),
                        snapshot(
                                Pattern.compile(patterns.get(i))
                                        .matcher("abc")
                                        .region(0, 1)
                                        .useTransparentBounds(true)
                                        .useAnchoringBounds(false),
                                2));
                assertEquals(
                        snapshot(Pattern.compile(patterns.get(i)).matcher("abc"), 2),
                        snapshot(regex(compiled, i).matcher("abc"), 2));
            }
        }
    }

    @Test
    void literalRunsAcrossChunkBoundariesPreserveOrderedReadsAndCaptures() throws Exception {
        final var literal = "abc".repeat(86) + "\u00e9Z"; // 260 BMP atoms, spanning three chunks.
        final var patterns = List.of(
                "(" + literal + ")(x)?",
                "(?=" + literal + ")(" + literal + ")",
                "(?:" + literal + "x|" + literal + ")",
                "(?i:" + literal + ")");
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            for (var i = 0; i < patterns.size(); i++) {
                final var pattern = Pattern.compile(patterns.get(i));
                final var regex = regex(compiled, i);
                for (final var input : List.of(literal, literal + "x", "!" + literal + "!")) {
                    for (final var operation : List.of(0, 1, 2)) {
                        assertEquals(
                                snapshot(pattern.matcher(input), operation),
                                snapshot(regex.matcher(new CountedInput(input)), operation));
                        assertEquals(
                                snapshot(pattern.matcher(input), operation), snapshot(regex.matcher(input), operation));
                    }
                }
                for (final var boundary : List.of(0, 1, 127, 128, 129, 255, 256, 259)) {
                    final var clipped = regex.matcher(new CountedInput(literal)).region(0, boundary);
                    assertEquals(snapshot(pattern.matcher(literal).region(0, boundary), 0), snapshot(clipped, 0));
                    final var mismatch = literal.substring(0, boundary) + "!" + literal.substring(boundary + 1);
                    assertEquals(
                            snapshot(pattern.matcher(mismatch), 0),
                            snapshot(regex.matcher(new CountedInput(mismatch)), 0));
                    // A mismatch before a short region's end must not report hitEnd.
                    assertEquals(
                            snapshot(pattern.matcher(mismatch).region(0, boundary + 1), 0),
                            snapshot(regex.matcher(new CountedInput(mismatch)).region(0, boundary + 1), 0));
                }
            }
        }
    }

    @Test
    void largeReluctantCaptureUsesLinearReadsAndConstantStackIncludingSnapshotFallback() throws Exception {
        final var patterns = List.of(
                "(a){0,100000}?b",
                "(a){0,100000}?b(c)(d)(e)(f)(g)(h)",
                "(a){0,100000}?b|(?<fallback>a+)",
                "(?=(a){0,100000}?b)a+b");
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            assertTrue(compiled.sources().values().stream().anyMatch(it -> it.contains("caps.clone()")));
            for (var i = 0; i < patterns.size(); i++) {
                final var regex = regex(compiled, i);
                // The JDK also recursively handles some captured repetitions, so use
                // a small exact oracle and independently bounded large-input checks.
                for (final var suffix : List.of("", "b", "bcdefgh")) {
                    assertEquals(
                            snapshot(Pattern.compile(patterns.get(i)).matcher("a".repeat(16) + suffix), 0),
                            snapshot(regex.matcher("a".repeat(16) + suffix), 0));
                }
                final var suffix = i == 1 ? "bcdefgh" : "b";
                final var matcher = regex.matcher(new CountedInput("a".repeat(65536) + suffix));
                assertTrue(matcher.matches(), patterns.get(i));
                assertEquals("a", matcher.group(1));
                assertEquals(65535, matcher.start(1));
                assertEquals(65536, matcher.end(1));
                assertEquals(0, matcher.start());
                assertEquals(65536 + suffix.length(), matcher.end());
                assertEquals(false, matcher.requireEnd());
                if (i == 1) {
                    for (var group = 2; group <= 7; group++) {
                        assertEquals(String.valueOf((char) ('a' + group)), matcher.group(group));
                        assertEquals(65535 + group, matcher.start(group));
                        assertEquals(65536 + group, matcher.end(group));
                    }
                }
                assertTrue(regex.matches(new CountedInput("a".repeat(65536) + suffix)));
                final var failed = regex.matcher(new CountedInput("a".repeat(65536)));
                assertEquals(i == 2, failed.matches());
                assertTrue(failed.hitEnd());
                if (i == 2) {
                    assertEquals(null, failed.group(1));
                    assertEquals(-1, failed.start(1));
                    assertEquals("a".repeat(65536), failed.group("fallback"));
                    assertEquals(0, failed.start("fallback"));
                    assertEquals(65536, failed.end("fallback"));
                }
            }
        }
    }

    @Test
    void largeReluctantCaptureAdvancesByCodePointAndHonorsFiniteLimit() throws Exception {
        final var patterns =
                List.of("(.){1,32768}?b", "([^x]){1,32768}?b", "(\\x{10400}){1,32768}?b", "(.){1,32767}?b");
        final var pair = "\uD801\uDC00";
        final var input = pair.repeat(32768) + "b";
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            for (var i = 0; i < patterns.size(); i++) {
                final var regex = regex(compiled, i);
                final var matcher = regex.matcher(new CountedInput(input));
                assertEquals(i < 3, matcher.matches());
                assertEquals(i < 3, regex.matches(new CountedInput(input)));
                assertEquals(false, matcher.hitEnd());
                if (i < 3) {
                    assertEquals(pair, matcher.group(1));
                    assertEquals(65534, matcher.start(1));
                    assertEquals(65536, matcher.end(1));
                }
                final var clipped = regex.matcher(new CountedInput(input)).region(0, 65535);
                assertEquals(false, clipped.matches());
                assertEquals(i < 3, clipped.hitEnd());
            }
        }
    }

    private Compiler.Result compile(final List<String> patterns) {
        final var source = new StringBuilder("package loopliteral; public interface Patterns {\n");
        for (var i = 0; i < patterns.size(); i++) {
            source.append("@io.yupiik.regex.api.GeneratedPattern(")
                    .append(Codegen.stringLiteral(patterns.get(i)))
                    .append(") io.yupiik.regex.api.Regex p")
                    .append(i)
                    .append("();\n");
        }
        return Compiler.compile(
                Map.of("loopliteral.Patterns", source.append("}\n").toString()), "--release", "17");
    }

    private Regex regex(final Compiler.Result compiled, final int index) throws Exception {
        final var instance = compiled.classLoader()
                .loadClass("loopliteral.PatternsImpl")
                .getField("INSTANCE")
                .get(null);
        return (Regex) instance.getClass().getMethod("p" + index).invoke(instance);
    }

    private List<Object> snapshot(final java.util.regex.Matcher matcher, final int operation) {
        final var values = new ArrayList<Object>();
        do {
            final var found =
                    switch (operation) {
                        case 0 -> matcher.matches();
                        case 1 -> matcher.lookingAt();
                        default -> matcher.find();
                    };
            values.add(found);
            values.add(matcher.hitEnd());
            values.add(matcher.requireEnd());
            if (!found) {
                break;
            }
            for (var group = 0; group <= matcher.groupCount(); group++) {
                values.add(matcher.group(group));
                values.add(matcher.start(group));
                values.add(matcher.end(group));
            }
        } while (operation == 2);
        return values;
    }

    private List<Object> snapshot(final Matcher matcher, final int operation) {
        final var values = new ArrayList<Object>();
        do {
            final var found =
                    switch (operation) {
                        case 0 -> matcher.matches();
                        case 1 -> matcher.lookingAt();
                        default -> matcher.find();
                    };
            values.add(found);
            values.add(matcher.hitEnd());
            values.add(matcher.requireEnd());
            if (!found) {
                break;
            }
            for (var group = 0; group <= matcher.groupCount(); group++) {
                values.add(matcher.group(group));
                values.add(matcher.start(group));
                values.add(matcher.end(group));
            }
        } while (operation == 2);
        return values;
    }

    private static final class CountedInput implements CharSequence {
        private final String text;
        private int reads;

        private CountedInput(final String text) {
            this.text = text;
        }

        @Override
        public int length() {
            return text.length();
        }

        @Override
        public char charAt(final int index) {
            if (++reads > 20 * text.length() + 100) {
                throw new AssertionError("Nonlinear reads: " + reads);
            }
            return text.charAt(index);
        }

        @Override
        public CharSequence subSequence(final int start, final int end) {
            return text.subSequence(start, end);
        }

        @Override
        public String toString() {
            return text;
        }
    }
}
