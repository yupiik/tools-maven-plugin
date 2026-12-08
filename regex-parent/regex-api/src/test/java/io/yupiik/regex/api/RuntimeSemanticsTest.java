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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;

class RuntimeSemanticsTest {
    private static final List<String> INPUTS = List.of(
            "",
            "x",
            "a",
            ",",
            ",,",
            ",a",
            "a,",
            "a,,b,,,",
            "a,b,c",
            "ab",
            "abab",
            "xababy",
            "aaa",
            "\ud83d\ude00a\ud83d\ude00");
    private static final int[] LIMITS = {Integer.MIN_VALUE, -2, -1, 0, 1, 2, 3, 4, Integer.MAX_VALUE};

    @Test
    void splitLimitsAndEmptyElements() {
        for (final var literal : List.of(",", "a", "ab", "")) {
            final var regex = new LiteralRegex(literal);
            final var jdk = Pattern.compile(regex.pattern());
            for (final var input : INPUTS) {
                assertArrayEquals(jdk.split(input), regex.split(input), regex + " on " + input);
                for (final var limit : LIMITS) {
                    assertArrayEquals(
                            jdk.split(input, limit),
                            regex.split(input, limit),
                            regex + " on " + input + " limit=" + limit);
                }
            }
        }
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void splitWithDelimitersCountsMatchesNotArrayEntries() throws ReflectiveOperationException {
        final var split = Pattern.class.getMethod("splitWithDelimiters", CharSequence.class, int.class);
        for (final var literal : List.of(",", "a", "ab", "")) {
            final var regex = new LiteralRegex(literal);
            final var jdk = Pattern.compile(regex.pattern());
            for (final var input : INPUTS) {
                for (final var limit : LIMITS) {
                    assertArrayEquals(
                            (String[]) split.invoke(jdk, input, limit),
                            regex.splitWithDelimiters(input, limit),
                            regex + " on " + input + " limit=" + limit);
                }
            }
        }
    }

    @Test
    void splitStreamsKeepInteriorButNotTrailingEmptyElements() {
        for (final var literal : List.of(",", "a", "ab", "")) {
            final var regex = new LiteralRegex(literal);
            final var jdk = Pattern.compile(regex.pattern());
            for (final var input : INPUTS) {
                assertEquals(
                        jdk.splitAsStream(input).toList(),
                        regex.splitAsStream(input).toList(),
                        regex + " on " + input);
                assertEquals(
                        jdk.splitAsStream(input).limit(2).toList(),
                        regex.splitAsStream(input).limit(2).toList());
            }
        }
    }

    @Test
    void splitStreamIsLazyAndDoesNotRecurseOverEmptyFields() {
        final var regex = new LiteralRegex(",");
        final var reads = new AtomicInteger();
        final CharSequence input = new CharSequence() {
            @Override
            public int length() {
                return 100_000;
            }

            @Override
            public char charAt(final int index) {
                reads.incrementAndGet();
                return index == 1 ? ',' : 'a';
            }

            @Override
            public CharSequence subSequence(final int start, final int end) {
                return "a".repeat(end - start);
            }
        };
        try (final var stream = regex.splitAsStream(input)) {
            assertEquals(0, reads.get());
            assertEquals(List.of("a"), stream.limit(1).toList());
            assertTrue(reads.get() < 10, "short circuit must not scan the remaining input");
        }
        final var manyDelimiters = ",".repeat(20_000) + "x";
        final var jdk = Pattern.compile(regex.pattern());
        assertEquals(
                jdk.splitAsStream(manyDelimiters).toList(),
                regex.splitAsStream(manyDelimiters).toList());
        assertEquals(List.of(), regex.splitAsStream(",".repeat(20_000)).toList());
    }

    @Test
    void findStartResetsRegionAppendPositionAndMatchStateButValidatesFirst() {
        final var regex = new LiteralRegex("a");
        final var actual =
                regex.matcher("xa!ya").region(3, 5).useTransparentBounds(true).useAnchoringBounds(false);
        final var expected = Pattern.compile(regex.pattern())
                .matcher("xa!ya")
                .region(3, 5)
                .useTransparentBounds(true)
                .useAnchoringBounds(false);
        assertEquals(expected.find(), actual.find());
        for (final var start : new int[] {-1, 6, 0, 3, 5, 1}) {
            same(() -> expected.find(start), () -> actual.find(start));
            assertEquals(expected.regionStart(), actual.regionStart());
            assertEquals(expected.regionEnd(), actual.regionEnd());
            assertEquals(expected.hasTransparentBounds(), actual.hasTransparentBounds());
            assertEquals(expected.hasAnchoringBounds(), actual.hasAnchoringBounds());
            assertMatch(expected, actual);
        }
        assertEquals(expected.find(1), actual.find(1));
        final var expectedBuffer = new StringBuilder();
        final var actualBuffer = new StringBuilder();
        expected.appendReplacement(expectedBuffer, "$1");
        actual.appendReplacement(actualBuffer, "$1");
        assertEquals(
                expected.appendTail(expectedBuffer).toString(),
                actual.appendTail(actualBuffer).toString());
    }

    @Test
    void findRetainsRegionAndAdvancesAfterZeroWidthMatches() {
        for (final var literal : List.of("a", "")) {
            final var regex = new LiteralRegex(literal);
            final var actual = regex.matcher("xa!ya").region(1, 4);
            final var expected =
                    Pattern.compile(regex.pattern()).matcher("xa!ya").region(1, 4);
            for (var i = 0; i < 6; i++) {
                final var found = expected.find();
                assertEquals(found, actual.find());
                assertEquals(expected.regionStart(), actual.regionStart());
                assertEquals(expected.regionEnd(), actual.regionEnd());
                if (found) {
                    assertMatch(expected, actual);
                }
            }
        }
    }

    @Test
    void failuresInvalidateGroupsAndSnapshots() {
        final var regex = new LiteralRegex("a");
        final var actual = regex.matcher("xa!ya");
        final var expected = Pattern.compile(regex.pattern()).matcher("xa!ya");
        assertMatch(expected, actual);
        assertMatch(expected.toMatchResult(), actual.toMatchResult());
        assertEquals(expected.find(), actual.find());
        final var snapshot = actual.toMatchResult();
        final var jdkSnapshot = expected.toMatchResult();
        assertMatch(expected, actual);
        assertEquals(expected.matches(), actual.matches());
        assertFalse(actual.hasMatch());
        assertMatch(expected, actual);
        assertMatch(expected.toMatchResult(), actual.toMatchResult());
        assertEquals(expected.find(), actual.find());
        assertEquals(expected.lookingAt(), actual.lookingAt());
        assertMatch(expected, actual);
        assertEquals(expected.find(), actual.find());
        assertMatch(expected, actual);
        assertEquals(expected.find(), actual.find());
        assertMatch(expected, actual);
        assertMatch(jdkSnapshot, snapshot);
        actual.reset("a");
        expected.reset("a");
        assertMatch(expected, actual);
        assertEquals(expected.matches(), actual.matches());
        assertMatch(expected, actual);
        assertMatch(jdkSnapshot, snapshot);
    }

    @Test
    void namedGroupsValidateStateNamesAndUnmatchedGroups() {
        final var regex = new LiteralRegex("a");
        final var actual = regex.matcher("a!");
        final var expected = Pattern.compile(regex.pattern()).matcher("a!");
        for (var state = 0; state < 4; state++) {
            for (final var name : new String[] {null, "word", "suffix", "missing"}) {
                same(() -> expected.start(name), () -> actual.start(name));
                same(() -> expected.end(name), () -> actual.end(name));
                same(() -> expected.group(name), () -> actual.group(name));
            }
            if (state == 0) {
                assertEquals(expected.find(), actual.find());
            } else if (state == 1) {
                expected.reset("a");
                actual.reset("a");
                assertEquals(expected.find(), actual.find());
            } else {
                assertEquals(expected.find(), actual.find());
            }
        }
    }

    @Test
    void regionResetsAppendPositionAndRejectsInvalidRangesWithoutResetting() {
        final var regex = new LiteralRegex("a");
        final var actual = regex.matcher("xxa!yy").region(2, 4);
        final var expected = Pattern.compile(regex.pattern()).matcher("xxa!yy").region(2, 4);
        assertEquals(expected.find(), actual.find());
        for (final var range : new int[][] {{-1, 4}, {0, 7}, {4, 2}}) {
            same(() -> expected.region(range[0], range[1]), () -> actual.region(range[0], range[1]));
            assertMatch(expected, actual);
        }
        final var expectedBuffer = new StringBuilder();
        final var actualBuffer = new StringBuilder();
        expected.appendReplacement(expectedBuffer, "<$1>");
        actual.appendReplacement(actualBuffer, "<$1>");
        assertEquals(
                expected.appendTail(expectedBuffer).toString(),
                actual.appendTail(actualBuffer).toString());
    }

    @Test
    void replacementsExpandReferencesEscapesAndUnmatchedGroups() {
        final var regex = new LiteralRegex("a");
        final var jdk = Pattern.compile(regex.pattern());
        for (final var input : List.of("", "xx", "a", "a! a", "xaa!ya")) {
            for (final var replacement : List.of(
                    "",
                    "x",
                    "$0",
                    "$1/$2",
                    "${word}/${suffix}",
                    "$12",
                    "$01",
                    "$00",
                    "\\$1",
                    "\\\\",
                    "$999",
                    "$3",
                    "$",
                    "\\",
                    "${}",
                    "${missing}",
                    "${word",
                    "${1word}",
                    "${word-x}",
                    "$x",
                    "$\u0661")) {
                same(
                        () -> jdk.matcher(input).replaceAll(replacement),
                        () -> regex.matcher(input).replaceAll(replacement));
                same(
                        () -> jdk.matcher(input).replaceFirst(replacement),
                        () -> regex.matcher(input).replaceFirst(replacement));
                same(
                        () -> jdk.matcher(input).replaceAll(m -> replacement),
                        () -> regex.matcher(input).replaceAll(m -> replacement));
                same(
                        () -> jdk.matcher(input).replaceFirst(m -> replacement),
                        () -> regex.matcher(input).replaceFirst(m -> replacement));
            }
            same(
                    () -> jdk.matcher(input).replaceAll(m -> null),
                    () -> regex.matcher(input).replaceAll(m -> null));
            same(
                    () -> jdk.matcher(input).replaceFirst(m -> null),
                    () -> regex.matcher(input).replaceFirst(m -> null));
            assertEquals(
                    jdk.matcher(input).replaceAll(m -> "<" + m.start() + ":$1>"),
                    regex.matcher(input).replaceAll(m -> "<" + m.start() + ":$1>"));
        }
    }

    @Test
    void invalidReplacementLeavesBufferAndAppendPositionUntouched() {
        final var regex = new LiteralRegex("a");
        final var actual = regex.matcher("xa!");
        final var expected = Pattern.compile(regex.pattern()).matcher("xa!");
        assertEquals(expected.find(), actual.find());
        final var expectedBuffer = new StringBuilder("prefix");
        final var actualBuffer = new StringBuilder("prefix");
        same(
                () -> expected.appendReplacement(expectedBuffer, "text$"),
                () -> actual.appendReplacement(actualBuffer, "text$"));
        assertEquals(expectedBuffer.toString(), actualBuffer.toString());
        expected.appendReplacement(expectedBuffer, "$1");
        actual.appendReplacement(actualBuffer, "$1");
        assertEquals(
                expected.appendTail(expectedBuffer).toString(),
                actual.appendTail(actualBuffer).toString());
    }

    @Test
    void functionReplacementDetectsMatcherMutation() {
        final var regex = new LiteralRegex("a");
        final var jdk = Pattern.compile(regex.pattern());
        for (final var firstOnly : List.of(false, true)) {
            for (final var operation : List.of("find", "reset", "region", "lookingAt", "matches", "append")) {
                final var actual = regex.matcher("aa!");
                final var expected = jdk.matcher("aa!");
                final Function<java.util.regex.MatchResult, String> expectedFunction = m -> {
                    switch (operation) {
                        case "find" -> expected.find();
                        case "reset" -> expected.reset();
                        case "region" -> expected.region(0, 1);
                        case "lookingAt" -> expected.lookingAt();
                        case "matches" -> expected.matches();
                        case "append" -> expected.appendReplacement(new StringBuilder(), "x");
                        default -> throw new IllegalArgumentException(operation);
                    }
                    return "x";
                };
                final Function<MatchResult, String> actualFunction = m -> {
                    switch (operation) {
                        case "find" -> actual.find();
                        case "reset" -> actual.reset();
                        case "region" -> actual.region(0, 1);
                        case "lookingAt" -> actual.lookingAt();
                        case "matches" -> actual.matches();
                        case "append" -> actual.appendReplacement(new StringBuilder(), "x");
                        default -> throw new IllegalArgumentException(operation);
                    }
                    return "x";
                };
                same(
                        () -> firstOnly
                                ? expected.replaceFirst(expectedFunction)
                                : expected.replaceAll(expectedFunction),
                        () -> firstOnly ? actual.replaceFirst(actualFunction) : actual.replaceAll(actualFunction));
            }
        }
    }

    @Test
    void resultsContinueCurrentSearchAndPreserveSnapshots() {
        final var regex = new LiteralRegex("a");
        final var actual = regex.matcher("xa!yaaz").region(1, 6);
        final var expected = Pattern.compile(regex.pattern()).matcher("xa!yaaz").region(1, 6);
        assertEquals(expected.find(), actual.find());
        try (final var actualStream = actual.results();
                final var expectedStream = expected.results()) {
            assertMatch(expected, actual); // creating the stream must not reset or advance
            final var expectedResults = expectedStream.toList();
            final var actualResults = actualStream.toList();
            assertEquals(expectedResults.size(), actualResults.size());
            actual.reset("changed");
            expected.reset("changed");
            for (var i = 0; i < expectedResults.size(); i++) {
                assertMatch(expectedResults.get(i), actualResults.get(i));
            }
        }
    }

    @Test
    void resultsBindLazilyAndDetectChangesDuringTraversal() {
        final var regex = new LiteralRegex("a");
        final var actual = regex.matcher("aaaa");
        final var expected = Pattern.compile(regex.pattern()).matcher("aaaa");
        try (final var actualStream = actual.results();
                final var expectedStream = expected.results()) {
            assertEquals(expected.find(), actual.find()); // permitted before terminal traversal starts
            final var actualIterator = actualStream.iterator();
            final var expectedIterator = expectedStream.iterator();
            assertMatch(expectedIterator.next(), actualIterator.next());
            actual.reset();
            expected.reset();
            same(expectedIterator::hasNext, actualIterator::hasNext);
        }
        same(
                () -> expected.results().peek(m -> expected.reset()).toList(),
                () -> actual.results().peek(m -> actual.reset()).toList());
    }

    @Test
    void failedSearchCandidatesCannotLeakCapturesIntoSuccessfulMatch() {
        final var regex = new Regex("(a)?b", Set.of(), 1, Map.of()) {
            @Override
            public Matcher matcher(final CharSequence input) {
                return new Matcher(this, input) {
                    @Override
                    protected boolean matchAt(final int position) {
                        var end = position;
                        if (end < regionEnd() && input().charAt(end) == 'a') {
                            groups()[2] = end;
                            groups()[3] = ++end;
                        }
                        if (end == regionEnd() || input().charAt(end) != 'b') {
                            return false;
                        }
                        groups()[0] = position;
                        groups()[1] = end + 1;
                        return true;
                    }
                };
            }
        };
        final var expected = Pattern.compile(regex.pattern()).matcher("acb");
        final var actual = regex.matcher("acb");
        assertEquals(expected.find(), actual.find());
        assertMatch(expected, actual);
    }

    @Test
    void splitStreamBindsMutableInputOnTraversal() {
        final var regex = new LiteralRegex(",");
        final var input = new StringBuilder("a,");
        try (final var actual = regex.splitAsStream(input);
                final var expected = Pattern.compile(regex.pattern()).splitAsStream(input)) {
            input.append("b,c");
            assertEquals(expected.toList(), actual.toList());
        }
    }

    @Test
    void exhaustedZeroWidthSearchStaysInvalidUntilAnotherMatchOperation() {
        final var actual = new LiteralRegex("").matcher("");
        assertTrue(actual.find());
        for (var i = 0; i < 3; i++) {
            assertFalse(actual.find());
            assertFalse(actual.hasMatch());
            // Deliberately reject stale state even at this boundary, where the JDK retains first.
            assertThrows(IllegalStateException.class, actual::start);
            assertThrows(IllegalStateException.class, actual::end);
            assertThrows(IllegalStateException.class, actual::group);
            assertThrows(IllegalStateException.class, () -> actual.group("word"));
            assertThrows(IllegalStateException.class, actual.toMatchResult()::group);
        }
        assertTrue(actual.find(0));
        assertFalse(actual.find());
        assertTrue(actual.lookingAt());
        assertFalse(actual.find());
        assertTrue(actual.matches());
        assertFalse(actual.find());
        assertTrue(actual.reset().find());
    }

    @Test
    void endFlagsSurviveResetAndRegionButAreClearedByMatching() {
        final var regex = new Regex("$", Set.of(), 0, Map.of()) {
            @Override
            public Matcher matcher(final CharSequence input) {
                return new Matcher(this, input) {
                    @Override
                    protected boolean matchAt(final int position) {
                        if (position != regionEnd()) {
                            return false;
                        }
                        markHitEnd();
                        markRequireEnd();
                        groups()[0] = position;
                        groups()[1] = position;
                        return true;
                    }
                };
            }
        };
        final var actual = regex.matcher("x");
        final var expected = Pattern.compile(regex.pattern()).matcher("x");
        assertEquals(expected.find(), actual.find());
        assertEquals(expected.hitEnd(), actual.hitEnd());
        assertEquals(expected.requireEnd(), actual.requireEnd());
        expected.reset();
        actual.reset();
        assertEquals(expected.hitEnd(), actual.hitEnd());
        assertEquals(expected.requireEnd(), actual.requireEnd());
        expected.region(0, 1);
        actual.region(0, 1);
        assertEquals(expected.hitEnd(), actual.hitEnd());
        assertEquals(expected.requireEnd(), actual.requireEnd());
        assertEquals(expected.lookingAt(), actual.lookingAt());
        assertEquals(expected.hitEnd(), actual.hitEnd());
        assertEquals(expected.requireEnd(), actual.requireEnd());
    }

    @Test
    void exhaustedLiteralPrefilterMarksHitEnd() {
        final var regex = new Regex("a", Set.of(), 0, Map.of()) {
            @Override
            public Matcher matcher(final CharSequence input) {
                return new Matcher(this, input) {
                    @Override
                    protected int scan(final int from, final int to) {
                        return -1; // no literal in this test input
                    }

                    @Override
                    protected boolean matchAt(final int position) {
                        throw new AssertionError("the exhausted prefilter must not enter matching code");
                    }
                };
            }
        };
        final var actual = regex.matcher("xx");
        final var expected = Pattern.compile(regex.pattern()).matcher("xx");
        assertEquals(expected.find(), actual.find());
        assertEquals(expected.hitEnd(), actual.hitEnd());
        assertEquals(expected.requireEnd(), actual.requireEnd());
        assertMatch(expected, actual);
    }

    @Test
    void nullReplacementStringsFollowJdkValidationTiming() {
        final var regex = new LiteralRegex("a");
        final var jdk = Pattern.compile(regex.pattern());
        for (final var input : List.of("x", "a")) {
            same(
                    () -> jdk.matcher(input).replaceAll((String) null),
                    () -> regex.matcher(input).replaceAll((String) null));
            same(
                    () -> jdk.matcher(input).replaceFirst((String) null),
                    () -> regex.matcher(input).replaceFirst((String) null));
        }
    }

    @Test
    void shortCircuitResultsDoNotCheckForLaterInterference() {
        final var regex = new LiteralRegex("a");
        final var actual = regex.matcher("aaa");
        final var expected = Pattern.compile(regex.pattern()).matcher("aaa");
        assertEquals(
                expected.results()
                        .peek(m -> expected.reset())
                        .findFirst()
                        .orElseThrow()
                        .start(),
                actual.results()
                        .peek(m -> actual.reset())
                        .findFirst()
                        .orElseThrow()
                        .start());
    }

    private static void assertMatch(final java.util.regex.MatchResult expected, final MatchResult actual) {
        assertEquals(expected.groupCount(), actual.groupCount());
        same(expected::start, actual::start);
        same(expected::end, actual::end);
        same(expected::group, actual::group);
        for (var i = -1; i <= expected.groupCount() + 1; i++) {
            final var group = i;
            same(() -> expected.start(group), () -> actual.start(group));
            same(() -> expected.end(group), () -> actual.end(group));
            same(() -> expected.group(group), () -> actual.group(group));
        }
    }

    private static void same(final Supplier<?> expected, final Supplier<?> actual) {
        assertEquals(outcome(expected), outcome(actual));
    }

    private static Object outcome(final Supplier<?> action) {
        try {
            return action.get();
        } catch (final RuntimeException exception) {
            return exception.getClass();
        }
    }

    // Deliberately hand-written: only matching primitives, never a JDK matcher adapter.
    private static final class LiteralRegex extends Regex {
        private final String literal;

        private LiteralRegex(final String literal) {
            super("(?<word>" + Pattern.quote(literal) + ")(?<suffix>!)?", Set.of(), 2, Map.of("word", 1, "suffix", 2));
            this.literal = literal;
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
                    groups()[2] = position;
                    groups()[3] = end;
                    if (end < regionEnd() && input().charAt(end) == '!') {
                        groups()[4] = end;
                        groups()[5] = ++end;
                    } else if (end == regionEnd()) {
                        markHitEnd();
                    }
                    groups()[0] = position;
                    groups()[1] = end;
                    return true;
                }
            };
        }
    }
}
