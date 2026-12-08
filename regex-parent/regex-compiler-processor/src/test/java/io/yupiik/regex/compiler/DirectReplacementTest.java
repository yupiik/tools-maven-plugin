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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.sun.management.ThreadMXBean;
import io.yupiik.regex.api.Matcher;
import io.yupiik.regex.api.Regex;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

public class DirectReplacementTest {
    private static final List<String> PATTERNS = List.of(
            "[\"\n]",
            "a",
            "[a-cx-z]",
            "[\u00e9\u0301]",
            "[a-p]",
            "[aa-cb]",
            "([\"\n])",
            "(?i)[a]",
            "[^a]",
            "[\\x{1f600}]",
            "[\\uD800]",
            "[a-q]",
            "[\\p{Digit}]",
            "[a-z&&[abc]]",
            "[a]+",
            "(?=a)a",
            "ab",
            "(?m)[a]",
            "[[ab]c]",
            "[a]",
            "[a]$",
            "\\x{1f600}",
            "\\uD800",
            "[a-pq]");
    private static Compiler.Result compiled;
    private static List<Regex> regexes;

    @BeforeAll
    public static void generate() throws Exception {
        final var source = new StringBuilder("package directreplacement; public interface Patterns {\n");
        for (var i = 0; i < PATTERNS.size(); i++) {
            source.append("@io.yupiik.regex.api.GeneratedPattern(")
                    .append(Codegen.stringLiteral(PATTERNS.get(i)))
                    .append(") io.yupiik.regex.api.Regex p")
                    .append(i)
                    .append("();\n");
        }
        source.append("@io.yupiik.regex.api.GeneratedPattern(value=\"[a]\", flags=")
                .append("io.yupiik.regex.api.RegexFlags.CASE_INSENSITIVE) io.yupiik.regex.api.Regex flagged();\n}");
        compiled = Compiler.compile(Map.of("directreplacement.Patterns", source.toString()));
        assertTrue(compiled.success(), compiled.errors());
        final var instance = compiled.classLoader()
                .loadClass("directreplacement.PatternsImpl")
                .getField("INSTANCE")
                .get(null);
        regexes = new ArrayList<>();
        for (var i = 0; i < PATTERNS.size(); i++) {
            regexes.add((Regex) instance.getClass().getMethod("p" + i).invoke(instance));
        }
        regexes.add((Regex) instance.getClass().getMethod("flagged").invoke(instance));
    }

    @AfterAll
    public static void close() {
        if (compiled != null) {
            compiled.close();
        }
    }

    @Test
    public void onlyCompleteSmallExplicitSetsOptIn() {
        final var source = compiled.generated("directreplacement.PatternsImpl");
        for (var i = 0; i < PATTERNS.size(); i++) {
            final var start = source.indexOf("class p" + i + "$Regex extends Regex");
            final var end = source.indexOf(" extends Regex", start + 35);
            final var body = source.substring(start, end < 0 ? source.length() : end);
            assertEquals(
                    i < 6 || i == 19, body.contains("protected String directReplacementCharacters()"), PATTERNS.get(i));
        }
        assertFalse(source.substring(source.indexOf("class flagged$Regex extends Regex"))
                .contains("protected String directReplacementCharacters()"));
    }

    @Test
    public void titleSeedsAndTheirThousandFoldVersionsMatchJdkOutputAndState() {
        final var seeds = List.of(
                "A plain title",
                "A \"quoted\" title",
                "A title\non two lines",
                "\"Title\"\n",
                "\n\"\n\"",
                "",
                "\u00e9\u0301\u4e2d\ud83d\ude00\"\n",
                "\ud800x\udc00\n\"");
        for (final var seed : seeds) {
            for (final var repeat : List.of(1, 1000)) {
                final var input = seed.repeat(repeat);
                for (final var replacement : List.of("", " ", "title", "\"", "\n", "\ud800")) {
                    compareReplacement(0, input, replacement);
                }
            }
        }
    }

    @Test
    public void sparseDenseAbsentAndUnicodeInputsMatchJdk() {
        final var inputs = List.of(
                "",
                "a",
                "z",
                "abcxyz",
                "abc\u00e9\u0301xyz",
                "a".repeat(20000),
                "x".repeat(20000),
                "x".repeat(10000) + "\"" + "x".repeat(10000),
                "\n".repeat(20000),
                "\"".repeat(20000),
                "\ud800a\udc00\ud83d\ude00\u00e9\u0301\"\n");
        for (var pattern = 0; pattern < 6; pattern++) {
            for (final var input : inputs) {
                for (final var replacement : List.of("", "a", "longer", "\u00e9\udc00")) {
                    compareReplacement(pattern, input, replacement);
                }
            }
        }
    }

    @Test
    public void fallbackReplacementSyntaxAndMutableInputsMatchJdk() {
        for (var pattern = 0; pattern < PATTERNS.size(); pattern++) {
            for (final var input : List.of("", "nothing", "aAabc\"\n\ud83d\ude00\ud800")) {
                for (final var replacement : new String[] {null, "\\$", "\\\\", "$0", "$1", "$", "\\", "${bad}"}) {
                    compareReplacement(pattern, input, replacement);
                }
                compareReplacement(pattern, new StringBuilder(input), "literal");
                final var stringActual = regexes.get(pattern).matcher(input);
                final var stringExpected =
                        Pattern.compile(PATTERNS.get(pattern)).matcher(input);
                assertEquals(
                        stringExpected.replaceAll(match -> "<" + match.group() + ">"),
                        stringActual.replaceAll(match -> "<" + match.group() + ">"));
                state(stringExpected, stringActual);
                final var actual = regexes.get(pattern).matcher(new StringBuilder(input));
                final var expected = Pattern.compile(PATTERNS.get(pattern)).matcher(new StringBuilder(input));
                assertEquals(
                        expected.replaceAll(match -> "<" + match.group() + ">"),
                        actual.replaceAll(match -> "<" + match.group() + ">"));
                state(expected, actual);
            }
        }
        final var flagged = regexes.get(regexes.size() - 1).matcher("Aa");
        assertEquals(
                Pattern.compile("[a]", Pattern.CASE_INSENSITIVE).matcher("Aa").replaceAll("x"),
                flagged.replaceAll("x"));
    }

    @Test
    public void replacementResetsRegionAndPreservesBoundsAndSnapshots() {
        for (var pattern = 0; pattern < 6; pattern++) {
            final var input = "abc\"\nx\u00e9";
            final var expected = Pattern.compile(PATTERNS.get(pattern)).matcher(input);
            final var actual = regexes.get(pattern).matcher(input);
            assertEquals(expected.find(), actual.find());
            if (actual.hasMatch()) {
                final var snapshot = actual.toMatchResult();
                final var jdkSnapshot = expected.toMatchResult();
                actual.appendReplacement(new StringBuilder(), "before");
                expected.appendReplacement(new StringBuilder(), "before");
                actual.region(1, 2).useTransparentBounds(true).useAnchoringBounds(false);
                expected.region(1, 2).useTransparentBounds(true).useAnchoringBounds(false);
                assertEquals(expected.replaceAll("after"), actual.replaceAll("after"));
                assertEquals(jdkSnapshot.group(), snapshot.group());
                assertEquals(jdkSnapshot.start(), snapshot.start());
                state(expected, actual);
                assertEquals(0, actual.regionStart());
                assertEquals(input.length(), actual.regionEnd());
            }
        }
    }

    @Test
    public void identicalOutputRetainsExistingStringIdentity() {
        final var absent = new String("nothing");
        assertSame(absent, regexes.get(0).matcher(absent).replaceAll(""));
        final var identical = new String("_aaa_");
        assertSame(identical, regexes.get(1).matcher(identical).replaceAll("a"));
        assertSame(identical, regexes.get(2).matcher(identical).replaceAll("a"));
        // Earlier unchanged matches must be copied when a later match changes.
        assertEquals("aaat", regexes.get(2).matcher("abct").replaceAll("a"));
    }

    @Test
    public void deletingLargeChunksDoesNotPreallocateTheInputLength() {
        final var bean = ManagementFactory.getThreadMXBean();
        assumeTrue(bean instanceof ThreadMXBean);
        final var allocations = (ThreadMXBean) bean;
        assumeTrue(allocations.isThreadAllocatedMemorySupported() && allocations.isThreadAllocatedMemoryEnabled());
        final var matcher = regexes.get(0).matcher("\n".repeat(1_000_000) + "tail");
        for (var warmup = 0; warmup < 10; warmup++) {
            assertEquals("tail", matcher.replaceAll(""));
        }
        final var id = Thread.currentThread().getId();
        final var before = allocations.getThreadAllocatedBytes(id);
        final var output = matcher.replaceAll("");
        final var bytes = allocations.getThreadAllocatedBytes(id) - before;
        assertEquals("tail", output);
        assertTrue(bytes < 65536, "Chunk deletion allocated " + bytes + " bytes");
    }

    @Test
    public void streamsDetectReplacementInterferenceAndReplacementLeavesNoResults() {
        for (final var input : List.of("\"x\n", "no matches")) {
            final var actual = regexes.get(0).matcher(input);
            final var expected = Pattern.compile(PATTERNS.get(0)).matcher(input);
            try (final var aStream = actual.results();
                    final var eStream = expected.results()) {
                final var aIterator = aStream.iterator();
                final var eIterator = eStream.iterator();
                assertEquals(eIterator.hasNext(), aIterator.hasNext());
                if (aIterator.hasNext()) {
                    assertEquals(eIterator.next().group(), aIterator.next().group());
                    assertEquals(expected.replaceAll(""), actual.replaceAll(""));
                    assertThrows(ConcurrentModificationException.class, aIterator::hasNext);
                    assertThrows(ConcurrentModificationException.class, eIterator::hasNext);
                }
            }
            assertEquals(expected.replaceAll(""), actual.replaceAll(""));
            try (final var aStream = actual.results();
                    final var eStream = expected.results()) {
                assertEquals(eStream.count(), aStream.count());
            }
        }
    }

    @Test
    public void ordinaryMatchingStillUsesGeneratedEngine() {
        for (var pattern = 0; pattern < 6; pattern++) {
            final var input = "abc\"\n\u00e9\u0301\ud800\ud83d\ude00xyz";
            final var expected = Pattern.compile(PATTERNS.get(pattern)).matcher(input);
            final var actual = regexes.get(pattern).matcher(input);
            while (expected.find()) {
                assertTrue(actual.find());
                assertEquals(expected.group(), actual.group());
                assertEquals(expected.start(), actual.start());
                assertEquals(expected.end(), actual.end());
            }
            assertFalse(actual.find());
            state(expected, actual);
            for (var start = 0; start <= input.length(); start++) {
                assertEquals(expected.find(start), actual.find(start));
                state(expected, actual);
            }
            actual.reset("a");
            expected.reset("a");
            assertEquals(expected.matches(), actual.matches());
            state(expected, actual);
        }
    }

    private void compareReplacement(final int pattern, final CharSequence input, final String replacement) {
        final var expected = Pattern.compile(PATTERNS.get(pattern)).matcher(input);
        final var actual = regexes.get(pattern).matcher(input);
        assertEquals(
                outcome(() -> expected.replaceAll(replacement)),
                outcome(() -> actual.replaceAll(replacement)),
                () -> "pattern=" + PATTERNS.get(pattern) + " length=" + input.length() + " replacement=" + replacement);
        state(expected, actual);
        assertEquals(
                expected.appendTail(new StringBuilder()).toString(),
                actual.appendTail(new StringBuilder()).toString());
        assertEquals(
                outcome(() -> expected.toMatchResult().group()),
                outcome(() -> actual.toMatchResult().group()));
        // Exercise the state left behind, rather than only testing a fresh matcher.
        assertEquals(expected.find(), actual.find());
        state(expected, actual);
        assertEquals(expected.matches(), actual.matches());
        state(expected, actual);
        assertEquals(expected.find(0), actual.find(0));
        state(expected, actual);
        expected.reset();
        actual.reset();
        assertEquals(expected.lookingAt(), actual.lookingAt());
        state(expected, actual);
    }

    private static void state(final java.util.regex.Matcher expected, final Matcher actual) {
        assertEquals(expected.hitEnd(), actual.hitEnd(), "hitEnd");
        assertEquals(expected.requireEnd(), actual.requireEnd(), "requireEnd");
        assertEquals(expected.regionStart(), actual.regionStart());
        assertEquals(expected.regionEnd(), actual.regionEnd());
        assertEquals(expected.hasAnchoringBounds(), actual.hasAnchoringBounds());
        assertEquals(expected.hasTransparentBounds(), actual.hasTransparentBounds());
        assertEquals(outcome(expected::group), outcome(actual::group));
        assertEquals(outcome(expected::start), outcome(actual::start));
        assertEquals(outcome(expected::end), outcome(actual::end));
    }

    private static Object outcome(final Supplier<?> operation) {
        try {
            return operation.get();
        } catch (final RuntimeException failure) {
            return failure.getClass();
        }
    }
}
