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
package io.yupiik.regex.api;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;

class TextProcessingAllocationTest {
    private static final Regex WORD = new TextRegex("a", true);
    private static final Pattern JDK_WORD = Pattern.compile(WORD.pattern());
    private static final String[] REPLACEMENTS = {
        "",
        "literal",
        "long literal ".repeat(100),
        "$0",
        "$1/$2/${word}/${suffix}",
        "$01-$12-$00-$02",
        "\\$1",
        "\\\\",
        "\\x",
        "x$1y",
        "$",
        "\\",
        "$3",
        "$9",
        "$x",
        "${}",
        "${missing}",
        "${1word}",
        "${word",
        "${wo-rd}",
        "prefix$1$",
        null
    };

    @Test
    void replacementOutputsAndValidationTiming() {
        for (final var input : List.of("", "none", "a", "xa!ya", "a!a".repeat(200))) {
            for (final var replacement : REPLACEMENTS) {
                same(
                        () -> JDK_WORD.matcher(input).replaceAll(replacement),
                        () -> WORD.matcher(input).replaceAll(replacement));
                same(
                        () -> JDK_WORD.matcher(input).replaceFirst(replacement),
                        () -> WORD.matcher(input).replaceFirst(replacement));
            }
        }
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void failedExpansionBufferRollbackAndAppendPositionFollowJdk() {
        for (final var replacement : REPLACEMENTS) {
            final var expected = JDK_WORD.matcher("xa!ya");
            final var actual = WORD.matcher("xa!ya");
            assertEquals(expected.find(), actual.find());
            final var expectedBuffer = new StringBuilder("prefix:");
            final var actualBuffer = new StringBuilder("prefix:");
            same(
                    () -> {
                        expected.appendReplacement(expectedBuffer, replacement);
                        return expectedBuffer.toString();
                    },
                    () -> {
                        actual.appendReplacement(actualBuffer, replacement);
                        return actualBuffer.toString();
                    });
            assertEquals(expectedBuffer.toString(), actualBuffer.toString());
            same(
                    () -> {
                        expected.appendReplacement(expectedBuffer, "recovery");
                        return expectedBuffer.toString();
                    },
                    () -> {
                        actual.appendReplacement(actualBuffer, "recovery");
                        return actualBuffer.toString();
                    });
            assertEquals(
                    expected.appendTail(expectedBuffer).toString(),
                    actual.appendTail(actualBuffer).toString());
        }
    }

    @Test
    void appendNullAndMissingMatchValidation() {
        for (final var found : List.of(false, true)) {
            for (final var nullBuffer : List.of(false, true)) {
                for (final var replacement : new String[] {null, "literal", "$"}) {
                    final var expected = JDK_WORD.matcher("a");
                    final var actual = WORD.matcher("a");
                    if (found) {
                        assertEquals(expected.find(), actual.find());
                    }
                    final var eb = nullBuffer ? null : new StringBuilder();
                    final var ab = nullBuffer ? null : new StringBuilder();
                    if (found && nullBuffer && "$".equals(replacement)) {
                        // JDK 17 expands the invalid replacement before dereferencing the buffer.
                        // Our null-buffer contract follows JDK 21+, also when running on Java 17.
                        assertThrows(NullPointerException.class, () -> actual.appendReplacement(ab, replacement));
                        if (Runtime.version().feature() >= 21) {
                            assertThrows(NullPointerException.class, () -> expected.appendReplacement(eb, replacement));
                        }
                        continue;
                    }
                    same(
                            () -> {
                                expected.appendReplacement(eb, replacement);
                                return "ok";
                            },
                            () -> {
                                actual.appendReplacement(ab, replacement);
                                return "ok";
                            });
                }
            }
        }
    }

    @Test
    void functionalExpansionNullsAndLiveReferences() {
        for (final var input : List.of("none", "a!a")) {
            for (final var replacement : REPLACEMENTS) {
                for (final var firstOnly : List.of(false, true)) {
                    final var expected = JDK_WORD.matcher(input);
                    final var actual = WORD.matcher(input);
                    final var expectedRefs = new ArrayList<java.util.regex.MatchResult>();
                    final var actualRefs = new ArrayList<MatchResult>();
                    final Function<java.util.regex.MatchResult, String> ef = match -> {
                        assertSame(expected, match);
                        expectedRefs.add(match);
                        return replacement;
                    };
                    final Function<MatchResult, String> af = match -> {
                        assertSame(actual, match);
                        actualRefs.add(match);
                        return replacement;
                    };
                    same(
                            () -> firstOnly ? expected.replaceFirst(ef) : expected.replaceAll(ef),
                            () -> firstOnly ? actual.replaceFirst(af) : actual.replaceAll(af));
                    assertEquals(expectedRefs.size(), actualRefs.size());
                    if (!actualRefs.isEmpty()) {
                        same(expectedRefs.get(0)::group, actualRefs.get(0)::group);
                        same(expectedRefs.get(0)::start, actualRefs.get(0)::start);
                    }
                    same(
                            () -> expected.replaceAll((Function<java.util.regex.MatchResult, String>) null),
                            () -> actual.replaceAll((Function<MatchResult, String>) null));
                    same(
                            () -> expected.replaceFirst((Function<java.util.regex.MatchResult, String>) null),
                            () -> actual.replaceFirst((Function<MatchResult, String>) null));
                }
            }
        }
    }

    @Test
    void functionalMutationChecksPrecedeReplacementValidation() {
        for (var operation = 0; operation < 4; operation++) {
            final var op = operation;
            for (final var firstOnly : List.of(false, true)) {
                final var expected = JDK_WORD.matcher("aa");
                final var actual = WORD.matcher("aa");
                final Function<java.util.regex.MatchResult, String> ef = match -> {
                    switch (op) {
                        case 0 -> expected.reset();
                        case 1 -> expected.find();
                        case 2 -> expected.region(0, 1);
                        default -> expected.useTransparentBounds(true);
                    }
                    return "$";
                };
                final Function<MatchResult, String> af = match -> {
                    switch (op) {
                        case 0 -> actual.reset();
                        case 1 -> actual.find();
                        case 2 -> actual.region(0, 1);
                        default -> actual.useTransparentBounds(true);
                    }
                    return "$";
                };
                same(
                        () -> firstOnly ? expected.replaceFirst(ef) : expected.replaceAll(ef),
                        () -> firstOnly ? actual.replaceFirst(af) : actual.replaceAll(af));
            }
        }
    }

    @Test
    void mutableInputIsNotSnapshottedByFunctionalReplacement() {
        final var et = new StringBuilder("a!a");
        final var at = new StringBuilder(et);
        final var expected = JDK_WORD.matcher(et);
        final var actual = WORD.matcher(at);
        same(
                () -> expected.replaceAll(match -> {
                    et.setCharAt(match.start(), 'z');
                    return "$1/$2";
                }),
                () -> actual.replaceAll(match -> {
                    at.setCharAt(match.start(), 'z');
                    return "$1/$2";
                }));
    }

    @Test
    void noMatchPreservesStringIdentityAndDoesNotCallReplacer() {
        final var input = new String(new char[] {'n', 'o', 'n', 'e'});
        assertSame(input, WORD.matcher(input).replaceAll("literal"));
        assertSame(input, WORD.matcher(input).replaceAll((String) null));
        assertSame(input, WORD.matcher(input).replaceAll(match -> {
            throw new AssertionError("no match");
        }));
        assertSame(input, WORD.matcher(input).replaceFirst("literal"));
        assertSame(input, WORD.split(input)[0]);
        assertSame(input, WORD.splitWithDelimiters(input, 0)[0]);
    }

    @Test
    void unchangedLiteralReplacementsPreserveInputAndMatcherState() {
        for (final var value : List.of("a", "xaaya", "a".repeat(4096))) {
            final var input = new String(value.toCharArray());
            final var expected = JDK_WORD.matcher(input);
            final var actual = WORD.matcher(input);
            assertEquals(expected.replaceAll("a"), actual.replaceAll("a"));
            assertSame(input, actual.replaceAll("a"));
            same(expected::group, actual::group);
            assertEquals(
                    expected.appendTail(new StringBuilder()).toString(),
                    actual.appendTail(new StringBuilder()).toString());
            assertEquals(expected.find(), actual.find());
            assertEquals(expected.replaceFirst("a"), actual.replaceFirst("a"));
            assertSame(input, actual.replaceFirst("a"));
            assertEquals(expected.start(), actual.start());
            assertEquals(expected.end(), actual.end());
            assertEquals(expected.group(), actual.group());
            assertEquals(
                    expected.appendTail(new StringBuilder()).toString(),
                    actual.appendTail(new StringBuilder()).toString());
        }
    }

    @Test
    void unchangedPrefixesBeforeChangedLiteralReplacementsAreCopiedOnce() {
        for (final var input : List.of("aaa!a", "xaaya!za", "a!aaa!", "a".repeat(256) + "a!tail")) {
            assertEquals(
                    JDK_WORD.matcher(input).replaceAll("a"), WORD.matcher(input).replaceAll("a"));
            assertEquals(
                    JDK_WORD.matcher(new StringBuilder(input)).replaceAll("a"),
                    WORD.matcher(new StringBuilder(input)).replaceAll("a"));
        }
        final var empty = new TextRegex("", false);
        for (final var input : List.of("", "abc", "\ud83d\ude00")) {
            assertSame(input, empty.matcher(input).replaceAll(""));
            assertSame(input, empty.matcher(input).replaceFirst(""));
        }
    }

    @Test
    void unchangedReplacementScratchDoesNotScaleWithInputOrMatchCount() {
        final var bean = ManagementFactory.getThreadMXBean();
        assumeTrue(bean instanceof ThreadMXBean);
        final var allocations = (ThreadMXBean) bean;
        assumeTrue(allocations.isThreadAllocatedMemorySupported() && allocations.isThreadAllocatedMemoryEnabled());
        final var input = "a".repeat(4096);
        final var matcher = WORD.matcher(input);
        for (var i = 0; i < 200; i++) {
            assertSame(input, matcher.replaceAll("a"));
        }
        final var id = Thread.currentThread().getId();
        final var before = allocations.getThreadAllocatedBytes(id);
        for (var i = 0; i < 100; i++) {
            assertSame(input, matcher.replaceAll("a"));
        }
        final var bytes = allocations.getThreadAllocatedBytes(id) - before;
        assertTrue(bytes < 4096, "unchanged replacement scratch allocated " + bytes + " bytes");
    }

    @Test
    void splitLimitsZeroWidthAndMutableInputs() {
        for (final var literal : List.of(",", "", "ab")) {
            final var regex = new TextRegex(literal, false);
            final var jdk = Pattern.compile(regex.pattern());
            for (final var value : List.of("", ",", ",,", ",a,,b,,,", "abxab", "plain", "a".repeat(200))) {
                for (final CharSequence input : List.of(value, new StringBuilder(value))) {
                    for (final var limit : new int[] {Integer.MIN_VALUE, -1, 0, 1, 2, 3, Integer.MAX_VALUE}) {
                        assertArrayEquals(jdk.split(input, limit), regex.split(input, limit));
                    }
                }
            }
            same(() -> jdk.split(null, 1), () -> regex.split(null, 1));
        }
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void splitDelimiterLimits() throws ReflectiveOperationException {
        final var method = Pattern.class.getMethod("splitWithDelimiters", CharSequence.class, int.class);
        for (final var literal : List.of(",", "", "ab")) {
            final var regex = new TextRegex(literal, false);
            final var jdk = Pattern.compile(regex.pattern());
            for (final var input : List.of("", ",", ",,", ",a,,b,,,", "abxab", "plain")) {
                for (final var limit : new int[] {Integer.MIN_VALUE, -1, 0, 1, 2, 3, Integer.MAX_VALUE}) {
                    assertArrayEquals(
                            (String[]) method.invoke(jdk, input, limit), regex.splitWithDelimiters(input, limit));
                }
            }
        }
    }

    @Test
    void splitLimitOneDoesNotCreateMatcherOrReadCharacters() {
        final var regex = new Regex(",", Set.of(), 0, Map.of()) {
            @Override
            public Matcher matcher(final CharSequence input) {
                throw new AssertionError("limit one needs no matcher");
            }
        };
        final var input = new String("unchanged");
        assertSame(input, regex.split(input, 1)[0]);
        assertSame(input, regex.splitWithDelimiters(input, 1)[0]);
    }

    private static void same(final Supplier<?> expected, final Supplier<?> actual) {
        assertEquals(outcome(expected), outcome(actual));
    }

    private static Object outcome(final Supplier<?> action) {
        try {
            return action.get();
        } catch (final RuntimeException failure) {
            return failure.getClass();
        }
    }

    // Fixed matching state: API tests must not depend on generated engine allocations.
    private static final class TextRegex extends Regex {
        private final String literal;
        private final boolean captures;

        private TextRegex(final String literal, final boolean captures) {
            super(
                    captures ? "(?<word>a)(?<suffix>!)?" : Pattern.quote(literal),
                    Set.of(),
                    captures ? 2 : 0,
                    captures ? Map.of("word", 1, "suffix", 2) : Map.of());
            this.literal = literal;
            this.captures = captures;
        }

        @Override
        public Matcher matcher(final CharSequence input) {
            return new Matcher(this, input) {
                @Override
                protected boolean matchAt(final int position) {
                    if (position + literal.length() > regionEnd()) {
                        return false;
                    }
                    for (var i = 0; i < literal.length(); i++) {
                        if (input().charAt(position + i) != literal.charAt(i)) {
                            return false;
                        }
                    }
                    var end = position + literal.length();
                    if (captures) {
                        groups()[2] = position;
                        groups()[3] = end;
                        if (end < regionEnd() && input().charAt(end) == '!') {
                            groups()[4] = end;
                            groups()[5] = ++end;
                        }
                    }
                    groups()[0] = position;
                    groups()[1] = end;
                    return true;
                }
            };
        }
    }
}
