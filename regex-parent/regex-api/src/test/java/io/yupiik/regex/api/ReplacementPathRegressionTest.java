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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

public class ReplacementPathRegressionTest {
    private static final Regex CAPTURES = new PrimitiveRegex("a", true, false);
    private static volatile String consumed;

    @Test
    public void literalsPreserveOutputGroupsAppendPositionBoundsAndEndFlags() {
        for (final var regex : List.of(CAPTURES, new PrimitiveRegex("a", false, true))) {
            final var jdk = Pattern.compile(regex.pattern());
            for (final var value : List.of("", "none", "a", "aaa!a", "xaaya!tail", "a!aaa!", "\u6f22a!\ud800a")) {
                for (final var mutable : List.of(false, true)) {
                    for (final var replacement :
                            List.of("", "a", " ", "long replacement ".repeat(20), "\u6f22\ud800")) {
                        for (final var firstOnly : List.of(false, true)) {
                            final CharSequence input = mutable ? new StringBuilder(value) : value;
                            final var expected = jdk.matcher(input);
                            final var actual = regex.matcher(input);
                            // Replacement resets the region, but must retain bounds settings.
                            expected.region(0, 0).useTransparentBounds(true).useAnchoringBounds(false);
                            actual.region(0, 0).useTransparentBounds(true).useAnchoringBounds(false);
                            assertEquals(
                                    firstOnly ? expected.replaceFirst(replacement) : expected.replaceAll(replacement),
                                    firstOnly ? actual.replaceFirst(replacement) : actual.replaceAll(replacement));
                            state(expected, actual);
                            assertEquals(
                                    expected.appendTail(new StringBuilder("tail:"))
                                            .toString(),
                                    actual.appendTail(new StringBuilder("tail:"))
                                            .toString());
                            // A successful replaceFirst leaves the match available for appending again.
                            same(
                                    () -> {
                                        final var buffer = new StringBuilder();
                                        expected.appendReplacement(buffer, "next");
                                        return buffer.toString();
                                    },
                                    () -> {
                                        final var buffer = new StringBuilder();
                                        actual.appendReplacement(buffer, "next");
                                        return buffer.toString();
                                    });
                            assertEquals(expected.find(), actual.find());
                            state(expected, actual);
                            expected.reset("a!a");
                            actual.reset("a!a");
                            assertEquals(expected.replaceAll(replacement), actual.replaceAll(replacement));
                            state(expected, actual);
                        }
                    }
                }
            }
        }
    }

    @Test
    public void zeroWidthReplacementPreservesExistingExhaustionContract() {
        final var regex = new PrimitiveRegex("", false, false);
        final var jdk = Pattern.compile(regex.pattern());
        for (final var value : List.of("", "abc", "\ud83d\ude00")) {
            for (final var replacement : List.of("", "x", "long replacement")) {
                final var expected = jdk.matcher(value);
                final var actual = regex.matcher(value);
                assertEquals(expected.replaceFirst(replacement), actual.replaceFirst(replacement));
                state(expected, actual);
                assertEquals(expected.replaceAll(replacement), actual.replaceAll(replacement));
                assertEquals(
                        expected.appendTail(new StringBuilder()).toString(),
                        actual.appendTail(new StringBuilder()).toString());
                assertEquals(expected.hitEnd(), actual.hitEnd());
                assertEquals(expected.requireEnd(), actual.requireEnd());
                // Existing API contract: an exhausted find invalidates the last match.
                // JDK retains it when the zero-width advancement goes beyond the input.
                assertEquals(value.length(), expected.start());
                assertThrows(IllegalStateException.class, actual::start);
                assertEquals(expected.find(), actual.find());
            }
        }
    }

    @Test
    public void unchangedPrefixesStayLazyAndCopyExactlyOnceWhenAChangeArrives() {
        for (final var input : List.of("a", "aaa", "xaaya", "a".repeat(8192), "a".repeat(8192) + "a!tail")) {
            final var expected = Pattern.compile(CAPTURES.pattern()).matcher(input);
            final var actual = CAPTURES.matcher(input);
            assertEquals(expected.replaceAll("a"), actual.replaceAll("a"));
            state(expected, actual);
            if (!input.contains("!")) {
                assertSame(input, actual.replaceAll("a"));
                assertSame(input, actual.replaceFirst("a"));
            }
        }
        final var empty = new PrimitiveRegex("", false, false);
        assertSame("abc", empty.matcher("abc").replaceAll(""));
        assertSame("abc", empty.matcher("abc").replaceFirst(""));
    }

    @Test
    public void nullAndInvalidReplacementTimingLeavesTheSameObservableState() {
        final var jdk = Pattern.compile(CAPTURES.pattern());
        for (final var input : List.of("none", "xa!a")) {
            for (final var replacement : new String[] {null, "$", "\\", "$9", "${missing}", "$1/$2", "\\$1"}) {
                for (final var firstOnly : List.of(false, true)) {
                    final var expected = jdk.matcher(input);
                    final var actual = CAPTURES.matcher(input);
                    expected.find();
                    actual.find();
                    same(
                            () -> firstOnly ? expected.replaceFirst(replacement) : expected.replaceAll(replacement),
                            () -> firstOnly ? actual.replaceFirst(replacement) : actual.replaceAll(replacement));
                    state(expected, actual);
                    assertEquals(
                            expected.appendTail(new StringBuilder()).toString(),
                            actual.appendTail(new StringBuilder()).toString());
                }
            }
        }
    }

    @Test
    public void functionalReplacementStillExpandsAgainstLiveMutableInput() {
        for (final var firstOnly : List.of(false, true)) {
            final var et = new StringBuilder("a!a");
            final var at = new StringBuilder(et);
            final var expected = Pattern.compile(CAPTURES.pattern()).matcher(et);
            final var actual = CAPTURES.matcher(at);
            final Function<java.util.regex.MatchResult, String> ef = match -> {
                assertSame(expected, match);
                et.setCharAt(match.start(), 'z');
                return "$1/$2";
            };
            final Function<MatchResult, String> af = match -> {
                assertSame(actual, match);
                at.setCharAt(match.start(), 'z');
                return "$1/$2";
            };
            assertEquals(
                    firstOnly ? expected.replaceFirst(ef) : expected.replaceAll(ef),
                    firstOnly ? actual.replaceFirst(af) : actual.replaceAll(af));
            state(expected, actual);
            actual.reset("a!a");
            assertThrows(
                    ConcurrentModificationException.class,
                    () -> actual.replaceAll(match -> {
                        actual.reset();
                        return "$";
                    }));
        }
    }

    @Test
    public void unchangedLiteralScratchRemainsIndependentOfInputLengthAndMatchCount() {
        final var bean = ManagementFactory.getThreadMXBean();
        assumeTrue(bean instanceof ThreadMXBean);
        final var allocations = (ThreadMXBean) bean;
        assumeTrue(allocations.isThreadAllocatedMemorySupported() && allocations.isThreadAllocatedMemoryEnabled());
        final var input = "a".repeat(8192);
        final var matcher = CAPTURES.matcher(input);
        for (var i = 0; i < 500; i++) {
            consumed = matcher.replaceAll("a");
            consumed = matcher.replaceFirst("a");
        }
        final var id = Thread.currentThread().getId();
        final var before = allocations.getThreadAllocatedBytes(id);
        for (var i = 0; i < 100; i++) {
            consumed = matcher.replaceAll("a");
            consumed = matcher.replaceFirst("a");
        }
        final var bytes = allocations.getThreadAllocatedBytes(id) - before;
        assertSame(input, consumed);
        assertTrue(bytes < 4096, "unchanged replacement allocated " + bytes + " bytes");
    }

    @Test
    public void wholeInputRemovalDoesNotPreallocateInputSizedScratch() {
        final var bean = ManagementFactory.getThreadMXBean();
        assumeTrue(bean instanceof ThreadMXBean);
        final var allocations = (ThreadMXBean) bean;
        assumeTrue(allocations.isThreadAllocatedMemorySupported() && allocations.isThreadAllocatedMemoryEnabled());
        final var input = "a".repeat(65536);
        final var matcher = new PrimitiveRegex(input, false, false).matcher(input);
        for (var i = 0; i < 500; i++) {
            consumed = matcher.replaceAll("");
            consumed = matcher.replaceFirst("");
        }
        final var id = Thread.currentThread().getId();
        final var before = allocations.getThreadAllocatedBytes(id);
        for (var i = 0; i < 128; i++) {
            consumed = matcher.replaceAll("");
            consumed = matcher.replaceFirst("");
        }
        final var bytes = allocations.getThreadAllocatedBytes(id) - before;
        assertEquals("", consumed);
        // Fixed builder/result overhead is allowed; an input-sized backing array
        // on each of the 256 operations would allocate more than 16 MiB here.
        assertTrue(bytes < 65536, "whole-input removal allocated " + bytes + " bytes");
    }

    @Test
    public void repeatedChunkRemovalDoesNotPreallocateTheUnmatchedSuffix() {
        final var bean = ManagementFactory.getThreadMXBean();
        assumeTrue(bean instanceof ThreadMXBean);
        final var allocations = (ThreadMXBean) bean;
        assumeTrue(allocations.isThreadAllocatedMemorySupported() && allocations.isThreadAllocatedMemoryEnabled());
        final var chunk = "a".repeat(4096);
        final var input = chunk.repeat(64);
        final var regex = new PrimitiveRegex(chunk, false, false);
        final var matcher = regex.matcher(input);
        final var expected = Pattern.compile(Pattern.quote(chunk));
        assertEquals(expected.matcher(input).replaceAll(""), matcher.replaceAll(""));
        assertEquals(expected.matcher(input).replaceAll("b"), matcher.replaceAll("b"));
        assertEquals(expected.matcher(input).replaceFirst(""), matcher.replaceFirst(""));
        for (var i = 0; i < 128; i++) {
            consumed = matcher.replaceAll("");
        }
        final var id = Thread.currentThread().getId();
        final var before = allocations.getThreadAllocatedBytes(id);
        for (var i = 0; i < 32; i++) {
            consumed = matcher.replaceAll("");
        }
        final var bytes = allocations.getThreadAllocatedBytes(id) - before;
        assertEquals("", consumed);
        // Allow bounded scratch, but not the approximately 8 MiB caused by
        // preallocating the first unmatched suffix on all 32 operations.
        assertTrue(bytes < 262144, "chunk removal allocated " + bytes + " bytes");
    }

    private static void state(final java.util.regex.Matcher expected, final Matcher actual) {
        same(expected::start, actual::start);
        same(expected::end, actual::end);
        for (var i = 0; i <= expected.groupCount(); i++) {
            final var group = i;
            same(() -> expected.group(group), () -> actual.group(group));
        }
        assertEquals(expected.hitEnd(), actual.hitEnd(), "hitEnd");
        assertEquals(expected.requireEnd(), actual.requireEnd(), "requireEnd");
        assertEquals(expected.regionStart(), actual.regionStart());
        assertEquals(expected.regionEnd(), actual.regionEnd());
        assertEquals(expected.hasAnchoringBounds(), actual.hasAnchoringBounds());
        assertEquals(expected.hasTransparentBounds(), actual.hasTransparentBounds());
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

    // Handwritten primitives isolate replacement behavior from the compiler and its scratch state.
    private static final class PrimitiveRegex extends Regex {
        private final String literal;
        private final boolean captures;
        private final boolean endAnchor;

        private PrimitiveRegex(final String literal, final boolean captures, final boolean endAnchor) {
            super(
                    captures ? "(?<letter>a)(?<suffix>!)?" : Pattern.quote(literal) + (endAnchor ? "$" : ""),
                    Set.of(),
                    captures ? 2 : 0,
                    captures ? Map.of("letter", 1, "suffix", 2) : Map.of());
            this.literal = literal;
            this.captures = captures;
            this.endAnchor = endAnchor;
        }

        @Override
        public Matcher matcher(final CharSequence input) {
            return new Matcher(this, input) {
                @Override
                protected boolean matchAt(final int position) {
                    if (position + literal.length() > regionEnd()) {
                        markHitEnd();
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
                        if (end == regionEnd()) {
                            markHitEnd();
                        } else if (input().charAt(end) == '!') {
                            groups()[4] = end;
                            groups()[5] = ++end;
                        }
                    }
                    if (endAnchor) {
                        if (end != regionEnd()) {
                            return false;
                        }
                        markHitEnd();
                        markRequireEnd();
                    }
                    groups()[0] = position;
                    groups()[1] = end;
                    return true;
                }
            };
        }
    }
}
