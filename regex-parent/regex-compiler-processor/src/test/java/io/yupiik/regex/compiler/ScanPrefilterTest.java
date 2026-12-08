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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.yupiik.regex.api.Matcher;
import io.yupiik.regex.api.Regex;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class ScanPrefilterTest {
    private static final List<String> PATTERNS = List.of(
            "(?U)(?<=\\w)\\\\?--(?=\\w)",
            "(?: |\\n|\\\\)--(?: |\\n|$)",
            "(?: |\\n|^|\\\\)--(?: |\\n)",
            "\\\\?-&gt;",
            "\\\\?&lt;=",
            "[\\p{InCombiningDiacriticalMarks}]",
            "[\\p{M}]+",
            "([ab]?)(?<tail>[xy]+)$",
            "(?:[ab]?|[cd])([xy])",
            "(?m)(?:^|[;,])([xy]+)$",
            "(?<![ab])\\\\?([xy]+)",
            "[a-z&&[^aeiou]]+",
            "[\\p{L}&&[^a-z]]+",
            "[\\p{Cc}\\p{Cf}]",
            "[\\D]+x",
            "(?U)[\\w]+x",
            "[\\h]+x",
            "[\\v]+x",
            "[\\S]+x",
            "[\\p{ASCII}]x",
            "[\\P{ASCII}]x",
            "[\\x{1f600}]x",
            "[\\uD800-\\uDFFF]x",
            "(?:[ab]{0,2})([xy]+)",
            "(?:[ab]??)([xy]+)",
            "(?:[ab]?+)([xy]+)",
            "(?>[ab]?)([xy]+)",
            // These deliberately retain the ordinary scanner: nullable, unknown,
            // case-folded or potentially end-state/capture-producing prefixes.
            "[ab]?",
            "(?i)[a-z]",
            "(?iu)[kx]",
            "(?=x)[xy]",
            "(?!z)[xy]",
            "(?<=(a))[xy]",
            "(?:[ab]?|[cd]?)");

    @Test
    void differentialFindsAcrossUnicodeBoundsAndMatcherReuse() throws Exception {
        final var inputs = new ArrayList<>(List.of(
                "",
                "x",
                "y",
                "ax",
                "bxy",
                "q--x",
                "q\\--x",
                " -- ",
                "-- ",
                " --",
                "a\n--\nb",
                "q-&gt;x &lt;= q\\-&gt;y",
                "xx\nxy\r\n",
                "\u0000\t\u000b\f\r\n!x",
                "cafe\u0301\u036f \u00e9 \u1ab0x",
                "\u212ax",
                "\ud801\udc00x",
                "a\ud83d\ude00x",
                "\ud800x",
                "\udc00x",
                "x\ud800",
                "\ud800\ud800x",
                "\ud83d\ude00\u0301x"));
        final var random = new Random(0x5caL);
        final var alphabet = new char[] {'a', 'x', '-', '\\', ' ', '\n', '\u0301', '\ud800', '\udc00'};
        for (var sample = 0; sample < 48; sample++) {
            final var text = new StringBuilder();
            for (var i = 0; i < 6; i++) {
                text.append(alphabet[random.nextInt(alphabet.length)]);
            }
            inputs.add(text.toString());
        }
        // Only admitted filters participate in the end-state oracle matrix.
        // Unsupported assertions have historical search-loop end-state differences;
        // below we independently verify that no filter is emitted for those patterns.
        final var admitted = PATTERNS.subList(0, 28);
        try (final var compiled = compile(admitted)) {
            assertTrue(compiled.success(), compiled.errors());
            for (var index = 0; index < admitted.size(); index++) {
                final var pattern = admitted.get(index);
                final var oracle = Pattern.compile(pattern);
                final var regex = regex(compiled, index);
                final var expected = oracle.matcher("");
                final var actual = regex.matcher("");
                for (final var input : inputs) {
                    for (var from = 0; from <= input.length(); from++) {
                        for (var to = from; to <= input.length(); to++) {
                            for (final var transparent : List.of(false, true)) {
                                for (final var anchoring : List.of(false, true)) {
                                    expected.reset(input)
                                            .region(from, to)
                                            .useTransparentBounds(transparent)
                                            .useAnchoringBounds(anchoring);
                                    actual.reset(input)
                                            .region(from, to)
                                            .useTransparentBounds(transparent)
                                            .useAnchoringBounds(anchoring);
                                    compareFinds(
                                            expected,
                                            actual,
                                            pattern + " input=" + Codegen.stringLiteral(input)
                                                    + " region=" + from + ":" + to + " transparent=" + transparent
                                                    + " anchoring=" + anchoring);
                                }
                            }
                        }
                        expected.reset(input);
                        actual.reset(input);
                        assertEquals(expected.find(from), actual.find(from), pattern + " find(int)");
                        compareState(expected, actual, pattern + " find(int)");
                    }
                }
            }
        }
    }

    @Test
    void endSensitiveAssertionsRemainUnfilteredWithExplicitHistoricalEndStateLimitations() throws Exception {
        // The frozen candidate-final processor has these same requireEnd divergences.
        // Keep them explicit rather than weakening the differential oracle for filtered patterns.
        final var patterns = List.of("(?=x$)[xy]", "(?!(?:x$))[xy]", "\\b[xy]");
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            assertFalse(compiled.generated("scanfilter.PatternsImpl").contains(">>> cp"));
            for (var index = 0; index < patterns.size(); index++) {
                final var input = index == 0 ? "x" : "";
                final var expected = Pattern.compile(patterns.get(index))
                        .matcher(input)
                        .region(0, 0)
                        .useTransparentBounds(true)
                        .useAnchoringBounds(false);
                final var actual = regex(compiled, index)
                        .matcher(input)
                        .region(0, 0)
                        .useTransparentBounds(true)
                        .useAnchoringBounds(false);
                assertFalse(expected.find());
                assertFalse(actual.find());
                assertTrue(expected.hitEnd());
                assertTrue(actual.hitEnd());
                assertFalse(expected.requireEnd());
                assertTrue(actual.requireEnd(), "Known general-engine limitation: " + patterns.get(index));
            }
        }
    }

    @Test
    void sideEffectingOrUnknownPrefixesDoNotGetBitmapFilters() throws Exception {
        final var patterns = List.of(
                "[ab]?",
                "(?i)[a-z]",
                "(?iu)[kx]",
                "(?=x)[xy]",
                "(?!z)[xy]",
                "(?<=(a))[xy]",
                "(?<!(a))[xy]",
                "\\b[xy]",
                "(?:[ab]?|[cd]?)");
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            assertFalse(compiled.generated("scanfilter.PatternsImpl").contains(">>> cp"));
        }
    }

    @Test
    void asciiMembershipIncludesBothBitmapHalvesAndPropertyComplements() throws Exception {
        final var patterns = List.of(
                "[\\p{ASCII}]x",
                "[\\P{ASCII}]x",
                "[\\p{Cc}\\p{Cf}]x",
                "[\\p{L}&&[^a-z]]x",
                "[a-z&&[^aeiou]]x",
                "(?U)[\\w]x",
                "[\\D]x",
                "[\\S]x",
                "[\\h]x",
                "[\\v]x",
                "[^a-z]x",
                "[\\x00\\x3f\\x40\\x7f]x",
                "[\\p{M}]x");
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            for (var index = 0; index < patterns.size(); index++) {
                final var pattern = patterns.get(index);
                final var expected = Pattern.compile(pattern).matcher("");
                final var actual = regex(compiled, index).matcher("");
                for (var cp = 0; cp < 128; cp++) {
                    final var text = Character.toString(cp) + "x";
                    compareFinds(expected.reset(text), actual.reset(text), pattern + " ASCII=" + cp);
                }
            }
        }
    }

    @Test
    void unsupportedPrefixesRetainTheOrdinaryScanner() throws Exception {
        for (final var pattern : PATTERNS.subList(28, PATTERNS.size())) {
            try (final var compiled = compile(List.of(pattern))) {
                assertTrue(compiled.success(), compiled.errors());
                assertFalse(compiled.generated("scanfilter.PatternsImpl").contains("protected int scan("), pattern);
            }
        }
    }

    @Test
    void java21OnlyPropertiesCanBeCompiledOnJava17WithoutEvaluatingThem() throws Exception {
        try (final var compiled = compile(List.of("[\\p{IsEmoji}]", "[\\p{IsExtended_Pictographic}]"))) {
            assertTrue(compiled.success(), compiled.errors());
            for (var index = 0; index < 2; index++) {
                final var matcher = regex(compiled, index).matcher("\ud83d\ude00");
                if (Runtime.version().feature() < 21) {
                    assertThrows(UnsupportedOperationException.class, matcher::find);
                } else {
                    assertTrue(matcher.find());
                    assertEquals("\ud83d\ude00", matcher.group());
                }
            }
        }
    }

    @Test
    void sparseAsciiSearchReadsOneCharacterPerRejectedPositionAt1kAnd64k() throws Exception {
        final var patterns = PATTERNS.subList(0, 7);
        final var tails = List.of("a--b", " -- ", " -- ", "-&gt;", "&lt;=", "\u0301", "\u0301\u036f");
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            for (var index = 0; index < patterns.size(); index++) {
                final var regex = regex(compiled, index);
                for (final var size : List.of(1024, 65536)) {
                    for (final var tail : List.of("", tails.get(index))) {
                        final var text = "q".repeat(size) + tail;
                        final var input = new CountingInput(text, size + 96);
                        compareFinds(
                                Pattern.compile(patterns.get(index)).matcher(text),
                                regex.matcher(input),
                                patterns.get(index) + " size=" + size);
                        assertTrue(input.reads <= size + 96, "reads=" + input.reads);
                    }
                }
            }
        }
    }

    @Test
    void filtersAreNotBakedFromTheProcessorJdkUnicodeTable() throws Exception {
        // Properties are evaluated only for ASCII. Non-ASCII positions must still
        // use the runtime matcher, including supplementary marks and split pairs.
        try (final var compiled = compile(List.of("[\\p{M}]", "[\\p{L}]", "[\\p{Cn}]"))) {
            assertTrue(compiled.success(), compiled.errors());
            for (var index = 0; index < 3; index++) {
                final var pattern = List.of("[\\p{M}]", "[\\p{L}]", "[\\p{Cn}]").get(index);
                for (final var cp : new int[] {0x0301, 0x1ab0, 0x1d185, 0x10400, 0x1fae8, 0x10ffff}) {
                    final var text = "abc" + new String(Character.toChars(cp)) + "xyz";
                    compareFinds(
                            Pattern.compile(pattern).matcher(text),
                            regex(compiled, index).matcher(text),
                            pattern);
                }
            }
        }
    }

    private static Compiler.Result compile(final List<String> patterns) {
        final var source = new StringBuilder("package scanfilter; public interface Patterns {\n");
        for (var index = 0; index < patterns.size(); index++) {
            source.append("@io.yupiik.regex.api.GeneratedPattern(")
                    .append(Codegen.stringLiteral(patterns.get(index)))
                    .append(") io.yupiik.regex.api.Regex p")
                    .append(index)
                    .append("();\n");
        }
        return Compiler.compile(
                Map.of("scanfilter.Patterns", source.append("}\n").toString()), "--release", "17");
    }

    private static Regex regex(final Compiler.Result compiled, final int index) throws Exception {
        final var type = compiled.classLoader().loadClass("scanfilter.PatternsImpl");
        return (Regex)
                type.getMethod("p" + index).invoke(type.getField("INSTANCE").get(null));
    }

    private static void compareFinds(final java.util.regex.Matcher expected, final Matcher actual, final String label) {
        while (true) {
            final var found = expected.find();
            assertEquals(found, actual.find(), label);
            compareState(expected, actual, label);
            if (!found) {
                return;
            }
        }
    }

    private static void compareState(final java.util.regex.Matcher expected, final Matcher actual, final String label) {
        assertEquals(expected.hitEnd(), actual.hitEnd(), label + " hitEnd");
        assertEquals(expected.requireEnd(), actual.requireEnd(), label + " requireEnd");
        if (actual.hasMatch()) {
            for (var group = 0; group <= actual.groupCount(); group++) {
                assertEquals(expected.start(group), actual.start(group), label + " start " + group);
                assertEquals(expected.end(group), actual.end(group), label + " end " + group);
                assertEquals(expected.group(group), actual.group(group), label + " group " + group);
            }
        }
    }

    private static final class CountingInput implements CharSequence {
        private final String text;
        private final int budget;
        private int reads;

        private CountingInput(final String text, final int budget) {
            this.text = text;
            this.budget = budget;
        }

        @Override
        public int length() {
            return text.length();
        }

        @Override
        public char charAt(final int index) {
            assertTrue(++reads <= budget, "character-read budget exceeded: " + budget);
            return text.charAt(index);
        }

        @Override
        public CharSequence subSequence(final int start, final int end) {
            return text.subSequence(start, end);
        }
    }
}
