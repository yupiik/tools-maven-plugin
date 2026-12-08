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
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

public class RequiredOffsetScanTest {
    private static final List<String> PATTERNS = List.of(
            ".literal$",
            ".literal",
            "(.)literal",
            "(.literal)$",
            "[\\s\\S]literal",
            "([^a])literal$",
            "[\\uD800-\\uDFFF]literal",
            "[\\x{1f600}]literal",
            "(?s)(.)literal$",
            "(?d).literal$",
            "(?m).literal$",
            "(?dm).literal$",
            "(?U)[\\w]literal",
            "(?u).literal",
            ".literal(?<tail>x*)",
            ".literal(?:x|y)?",
            ".literal(?=x)x",
            ".literal\\z",
            ".literalx|\\?",
            "(?i).literal",
            "(?iu).literal",
            ".lit(?i)eral");

    @Test
    public void jdkMatrixAcrossClippedBoundsFromIndicesAndReuse() throws Exception {
        final var inputs = new ArrayList<>(List.of(
                "",
                "literal",
                "xliteral",
                "xliteralx",
                "xliteralyliteral",
                "!literal?literalx",
                "\nliteral",
                "\rliteral\r\n",
                "\u0085literal\u2028",
                "xliteral\n",
                "\ud83d\ude00literal",
                "\ud800literal",
                "\udc00literal",
                "\ud800\ud800literal",
                "\udc00\ud800literal",
                "\ud800\udc00literalxliteral",
                "LITERAL xliteral",
                "\u212aliteral",
                "\ud801\udc00literal"));
        final var ascii = new StringBuilder();
        for (var cp = 0; cp < 128; cp++) {
            ascii.append((char) cp).append("literal;");
        }
        inputs.add(ascii.toString());
        try (final var compiled = compile(PATTERNS)) {
            assertTrue(compiled.success(), compiled.errors());
            for (var index = 0; index < PATTERNS.size(); index++) {
                final var pattern = PATTERNS.get(index);
                final var expected = Pattern.compile(pattern).matcher("");
                final var actual = regex(compiled, index).matcher("");
                for (final var input : inputs) {
                    final var label = pattern + " input=" + Codegen.stringLiteral(input);
                    // The long ASCII sample checks every code unit without a quadratic region matrix.
                    if (input.length() < 64) {
                        for (var from = 0; from <= input.length(); from++) {
                            for (var to = from; to <= input.length(); to++) {
                                for (final var transparent : List.of(false, true)) {
                                    for (final var anchoring : List.of(false, true)) {
                                        expected.reset(input)
                                                .region(from, to)
                                                .useTransparentBounds(transparent)
                                                .useAnchoringBounds(anchoring);
                                        actual.reset(new StringBuilder(input))
                                                .region(from, to)
                                                .useTransparentBounds(transparent)
                                                .useAnchoringBounds(anchoring);
                                        final var bounds = label + " region=" + from + ":" + to + " transparent="
                                                + transparent + " anchoring=" + anchoring;
                                        compareFinds(expected, actual, bounds);
                                        assertThrows(IllegalStateException.class, actual::group, bounds);
                                        expected.reset().region(from, to);
                                        actual.reset().region(from, to);
                                        assertEquals(expected.lookingAt(), actual.lookingAt(), bounds + " lookingAt");
                                        compareState(expected, actual, bounds);
                                        expected.reset().region(from, to);
                                        actual.reset().region(from, to);
                                        assertEquals(expected.matches(), actual.matches(), bounds + " matches");
                                        compareState(expected, actual, bounds);
                                    }
                                }
                            }
                        }
                    }
                    for (var from = 0; from <= input.length(); from++) {
                        expected.reset(input);
                        actual.reset(input);
                        assertEquals(expected.find(from), actual.find(from), label + " from=" + from);
                        compareState(expected, actual, label + " from=" + from);
                        compareFinds(expected, actual, label);
                    }
                    assertEquals(
                            Pattern.compile(pattern).matcher(input).replaceFirst("!"),
                            actual.reset(input).replaceFirst("!"),
                            label + " replaceFirst");
                }
            }
        }
    }

    @Test
    public void everyUtf16ValueAndBothStartsOfSupplementaryPrefixes() throws Exception {
        final var patterns = List.of(".(ab)", "([\\s\\S])ab", "[\\uD800-\\uDFFF]ab", "(?s)(.)ab$");
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            for (var index = 0; index < patterns.size(); index++) {
                final var expected = Pattern.compile(patterns.get(index)).matcher("");
                final var actual = regex(compiled, index).matcher("");
                for (var cp = 0; cp <= Character.MAX_VALUE; cp++) {
                    final var input = Character.toString((char) cp) + "ab";
                    for (var from = 0; from <= input.length(); from++) {
                        expected.reset(input);
                        actual.reset(input);
                        final var label = patterns.get(index) + " UTF16=" + cp + " from=" + from;
                        assertEquals(expected.find(from), actual.find(from), label);
                        compareState(expected, actual, label);
                    }
                }
                for (final var input : List.of("\ud800\udc00ab", "\ud83d\ude00ab", "\ud800\udc00aab")) {
                    for (var from = 0; from <= input.length(); from++) {
                        expected.reset(input);
                        actual.reset(input);
                        final var label = patterns.get(index) + " pair from=" + from;
                        assertEquals(expected.find(from), actual.find(from), label);
                        compareState(expected, actual, label);
                    }
                }
            }
        }
    }

    @Test
    public void unknownVariableAssertionAndCaseFoldedPrefixesFallBack() throws Exception {
        final var patterns = List.of(
                ".literalx|\\?",
                "(?i).literal",
                "(?iu).literal",
                ".lit(?i)eral",
                "(?i:[ab])literal",
                "(?=x).literal",
                "(?<=(a)).literal",
                "\\b.literal",
                ".?literal",
                ".+literal",
                "\\Rliteral",
                ".\\x{1f600}",
                ".\\uD800",
                "(?>.)literal");
        for (final var pattern : patterns) {
            try (final var compiled = compile(List.of(pattern))) {
                assertTrue(compiled.success(), compiled.errors());
                assertFalse(
                        compiled.generated("offsetscan.PatternsImpl").contains("final var preceding = found - 1"),
                        pattern);
            }
        }
    }

    @Test
    public void sparseSearchReadsOneCharacterPerRejectedPositionAndKeepsMutableInputsLive() throws Exception {
        final var patterns = List.of(".adoc$", ".literal", "([\\s\\S])literal");
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            assertTrue(compiled.generated("offsetscan.PatternsImpl").contains("from + 1, to, \"adoc\""));
            for (var index = 0; index < patterns.size(); index++) {
                final var regex = regex(compiled, index);
                final var tail = index == 0 ? ".adoc" : "\ud83d\ude00literal";
                for (final var size : List.of(1024, 65536)) {
                    for (final var ending : List.of("", tail, tail + "!")) {
                        final var text = "q".repeat(size) + ending;
                        final var counted = new CountingInput(text);
                        compareFinds(
                                Pattern.compile(patterns.get(index)).matcher(text),
                                regex.matcher(counted),
                                "sparse " + size);
                        assertTrue(counted.reads <= size + 160, "character reads=" + counted.reads + " size=" + size);
                    }
                }
                final var input = new StringBuilder("no match");
                final var matcher = regex.matcher(input);
                assertFalse(matcher.find());
                input.setLength(0);
                input.append(tail);
                compareFinds(Pattern.compile(patterns.get(index)).matcher(input), matcher.reset(), "mutated input");
            }
        }
    }

    private static Compiler.Result compile(final List<String> patterns) {
        final var source = new StringBuilder("package offsetscan; public interface Patterns {\n");
        for (var index = 0; index < patterns.size(); index++) {
            source.append("@io.yupiik.regex.api.GeneratedPattern(")
                    .append(Codegen.stringLiteral(patterns.get(index)))
                    .append(") io.yupiik.regex.api.Regex p")
                    .append(index)
                    .append("();\n");
        }
        return Compiler.compile(
                Map.of("offsetscan.Patterns", source.append("}\n").toString()), "--release", "17");
    }

    private static Regex regex(final Compiler.Result compiled, final int index) throws Exception {
        final var type = compiled.classLoader().loadClass("offsetscan.PatternsImpl");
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
        private int reads;

        private CountingInput(final String text) {
            this.text = text;
        }

        @Override
        public int length() {
            return text.length();
        }

        @Override
        public char charAt(final int index) {
            reads++;
            return text.charAt(index);
        }

        @Override
        public CharSequence subSequence(final int start, final int end) {
            return text.subSequence(start, end);
        }
    }
}
