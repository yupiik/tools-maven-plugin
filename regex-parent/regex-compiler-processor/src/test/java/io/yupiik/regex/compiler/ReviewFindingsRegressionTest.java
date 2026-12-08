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

import static org.junit.jupiter.api.Assertions.*;

import io.yupiik.regex.api.Regex;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

public class ReviewFindingsRegressionTest {
    @Test
    public void unicodeSingletonMembersCloseOverCaseEquivalenceBeforeNegation() throws Exception {
        final var patterns = new ArrayList<String>();
        for (final var member : List.of("\u212a", "\u0130", "\u03c2", "\u00b5", "\u03d0", "\u017f", "\u212b")) {
            for (final var mode : List.of("(?iu)", "(?i)", "")) {
                for (final var body : List.of(member, member + "abc", "[" + member + "]&&[^z]")) {
                    patterns.add(mode + "[" + body + "]");
                    patterns.add(mode + "[^" + body + "]");
                }
                patterns.add(mode + "[" + member + "]+");
            }
        }
        // Ranges and properties have their own JDK folding rules, not singleton closure.
        patterns.addAll(List.of("(?iu)[\u212a-\u212b]", "(?iu)[a-z]", "(?iu)[^a-z]", "(?iu)[\\p{Lu}&&[^K]]"));
        parity(patterns, List.of("", "k", "K", "i", "I", "\u0131", "\u03c3", "\u03a3", "\u03bc", "\u039c",
                "\u03b2", "\u0392", "s", "S", "\u00e5", "\u00c5", "a", "z", "kk", "!k!"));
    }

    @Test
    public void crlfRetriesSingleCrAfterContinuationFailure() throws Exception {
        parity(List.of("\\R\\n", "(\\R)(\\n)", "\\R?\\n", "\\R{1,2}\\n", "(?:\\R)?\\n", "(?:\\R){1,2}\\n",
                        "\\R(?=(\\n))\\1", "\\R", "\\R\\n?"),
                List.of("", "\r", "\n", "\r\n", "\r\n\n", "!\r\n!", "\u0085\n", "\u2028\n"));
    }

    @Test
    public void assertionCapturesSurviveFailedOptionalRepetitionsAndSearchCandidates() throws Exception {
        final var patterns = new ArrayList<String>();
        for (final var quantifier : List.of("?", "{0,1}", "{0,2}", "??", "{0,2}?")) {
            patterns.add("(?:(?=(a))b)" + quantifier + "\\1");
            patterns.add("(?:(?=(a))b)" + quantifier + "a");
            patterns.add("()(?:(?=(a))b)" + quantifier + "\\2");
            // Five assertion captures plus ordinary captures/work slots force the array path.
            patterns.add("()(?:(?=(a)()()()())b)" + quantifier + "\\2");
            patterns.add("()(?:(?=(a)()()()())b)" + quantifier + "a");
        }
        patterns.addAll(List.of("(?!(a))b\\1", "(?!(a)()()()())b\\1", "(?!(a){0,4}?b)a*",
                "(?!(a(?=)){0,4}?b)a*", "(?:(a)b)?a", "(?:(a)b){0,2}a", "(?:(?=(a))b|a)\\1",
                "(?=(a))a", "(?!(a))b", "(?:(?=(a))b)*\\1"));
        parity(patterns, List.of("", "a", "aa", "b", "ba", "ab", "aba", "aaba", "abba", "!a!"));
    }

    @Test
    public void scalarAndArraySnapshotsKeepAssertionCapturesButRestoreOrdinaryCaptures() throws Exception {
        final var scalar = "()(?:(?=(a))b)?\\2";
        final var array = "()(?:(?=(a)()()()())b){0,2}\\2";
        try (final var compiled = compile(List.of(scalar))) {
            assertTrue(compiled.success(), compiled.errors());
            final var source = compiled.generated("reviewprobe.PatternsImpl");
            assertTrue(source.contains("final var saved2 ="));
            assertFalse(source.contains("caps.clone()"));
        }
        try (final var compiled = compile(List.of(array))) {
            assertTrue(compiled.success(), compiled.errors());
            assertTrue(compiled.generated("reviewprobe.PatternsImpl").contains("caps.clone()"));
        }
        parity(List.of(scalar, array, "(?:(a)b)?a", "(?:(a)b){0,2}a", "(ab){0,2}a",
                        "(?:(a)b){0,2}?a", "(?:(a)b)*a", "(?:(?=(a))b){0,2}a"),
                List.of("", "a", "aa", "ab", "aba", "ababa", "b", "aaba"));
    }

    @Test
    public void generatedCommentsCannotIntroduceJavaUnicodeEscapes() throws Exception {
        final var patterns = new ArrayList<String>();
        for (final var suffix : List.of("u000a", "u000d", "uu000a", "u002a", "u005c", "u0022")) {
            patterns.add("[" + "\\\\" + suffix + "]");
            patterns.add("[^" + "\\\\" + suffix + "]+");
        }
        parity(patterns, List.of("", "a", "u", "0", "d", "\\", "*", "\n", "x", "abc"));
    }

    @Test
    public void commentsTerminatorsFollowLineModeButAreNotAllIgnoredWhitespace() throws Exception {
        final var patterns = new ArrayList<String>();
        final var inputs = new ArrayList<>(List.of("", "a", "ab", "a b", "a#b"));
        for (final var separator : List.of("\r", "\n", "\r\n", "\u0085", "\u2028", "\u2029")) {
            inputs.add("a" + separator + "b");
            for (final var mode : List.of("(?x)", "(?dx)", "(?x-d:)", "(?dx)(?-d)")) {
                patterns.add(mode + "a# ignored" + separator + "b");
                patterns.add(mode + "[a# ignored" + separator + "b]");
            }
        }
        // In UNIX_LINES mode a comment can swallow the closing class bracket.
        final var valid = new ArrayList<String>();
        for (final var pattern : patterns) {
            try {
                Pattern.compile(pattern);
                valid.add(pattern);
            } catch (final java.util.regex.PatternSyntaxException expected) {
                try (final var compiled = compile(List.of(pattern))) {
                    assertFalse(compiled.success(), pattern);
                }
            }
        }
        parity(valid, inputs);
    }

    @Test
    public void commentsWhitespaceIsGrammarAwareInsideCountsAndHexEscapes() throws Exception {
        parity(List.of("(?x)a{2, 3}", "(?x)a{2 , 3}", "(?x)a{2 3}", "(?x)a{2,3 }", "(?x)a{2,# hi\n3}",
                        "(?x)a{2 , }", "(?x)\\x{ 61}", "(?x)\\x{6 1}", "(?x)\\x{61 }", "(?x)\\x {61}",
                        "(?x)\\x 61", "(?x)\\x6 1", "(?x)\\u0 061", "(?x)\\u 0061", "(?x)\\u0# hi\n061",
                        "(?x)[\\x{ 61}\\u0 062]", "(?x)\\uD83D\\u DE00", "(?x)\\Q a # b \\E",
                        "(?x)a\\ b", "(?x)\\N{LATIN SMALL LETTER A}", "(?x:a{2, 3})(?-x: )"),
                List.of("", "a", "b", "aa", "aaa", "aaaa", "a".repeat(23), "aa ", "\ud83d\ude00", " a # b ", "a b"));
        for (final var invalid : List.of("(?x)a{ 2 }", "a{2, 3}", "(?x)a{2, 1}", "(?x)\\x{ }", "(?x)\\x{110000}",
                "(?x)\\x{61g}", "(?x)\\u0 06g", "(?x)\\x6", "(?x)a{2147483648}")) {
            assertThrows(java.util.regex.PatternSyntaxException.class, () -> Pattern.compile(invalid), invalid);
            try (final var compiled = compile(List.of(invalid))) {
                assertFalse(compiled.success(), invalid);
            }
        }
    }

    private static void parity(final List<String> patterns, final List<String> inputs) throws Exception {
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            final var instance = compiled.classLoader().loadClass("reviewprobe.PatternsImpl").getField("INSTANCE").get(null);
            for (var index = 0; index < patterns.size(); index++) {
                final var text = patterns.get(index);
                final var pattern = Pattern.compile(text);
                final var regex = (Regex) instance.getClass().getMethod("p" + index).invoke(instance);
                for (final var input : inputs) {
                    assertEquals(pattern.matcher(input).matches(), regex.matches(input), text + " boolean " + input);
                    for (final CharSequence sequence : List.<CharSequence>of(input, new StringBuilder(input))) {
                        for (var operation = 0; operation < 3; operation++) {
                            final var expected = pattern.matcher(sequence);
                            final var actual = regex.matcher(sequence);
                            final var label = text + " input=" + input + " op=" + operation;
                            var steps = 0;
                            while (true) {
                                final var e = operation == 0 ? expected.matches() : operation == 1 ? expected.lookingAt() : expected.find();
                                final var a = operation == 0 ? actual.matches() : operation == 1 ? actual.lookingAt() : actual.find();
                                assertEquals(e, a, label);
                                assertEquals(expected.hitEnd(), actual.hitEnd(), label + " hitEnd");
                                assertEquals(expected.requireEnd(), actual.requireEnd(), label + " requireEnd");
                                if (e) {
                                    for (var group = 0; group <= expected.groupCount(); group++) {
                                        assertEquals(expected.group(group), actual.group(group), label + " group " + group);
                                        assertEquals(expected.start(group), actual.start(group), label + " start " + group);
                                        assertEquals(expected.end(group), actual.end(group), label + " end " + group);
                                    }
                                }
                                if (operation != 2 || !e) {
                                    break;
                                }
                                assertTrue(++steps <= input.length() + 1, label);
                            }
                        }
                    }
                }
            }
        }
    }

    private static Compiler.Result compile(final List<String> patterns) {
        final var source = new StringBuilder("package reviewprobe; public interface Patterns {");
        for (var index = 0; index < patterns.size(); index++) {
            source.append("@io.yupiik.regex.api.GeneratedPattern(").append(Codegen.stringLiteral(patterns.get(index)))
                    .append(") io.yupiik.regex.api.Regex p").append(index).append("();");
        }
        return Compiler.compile(Map.of("reviewprobe.Patterns", source.append("}").toString()),
                "--release", "17", "-Aregex.report=false");
    }
}
