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

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.yupiik.regex.api.Matcher;
import io.yupiik.regex.api.Regex;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class EndStateParityTest {
    private static final List<String> PATTERNS = List.of(
                    "a",
                    "ab",
                    "a+",
                    "a*",
                    "a?",
                    "a{2}",
                    "a$",
                    "a\\z",
                    "a\\Z",
                    "a(?=b)",
                    "a(?!b)",
                    "\\b",
                    "\\B",
                    "\\G",
                    "\\Ga",
                    "^",
                    "$",
                    "\\A",
                    "\\z",
                    "\\Z",
                    "^a$",
                    "(?m)^a$",
                    "a|ab",
                    "ab|a",
                    "a$|ab",
                    "(?:ab|a)+",
                    "(a)+",
                    "(a?)*",
                    "\\R",
                    "\\X",
                    "\\b{g}",
                    "a\\b{g}",
                    "(?<=a*)b",
                    "(a)\\1",
                    "a*?",
                    "a{0,2}",
                    "a?+",
                    "a++")
            .stream()
            // Character.isExtendedPictographic is available since Java 21.
            .filter(pattern ->
                    Runtime.version().feature() >= 21 || !(pattern.contains("\\X") || pattern.contains("\\b{g}")))
            .toList();
    private static final List<String> INPUTS = List.of("", "a", "ab", "aa", "b", "a\n", "\r", "\r\n", "😀", "a\u0301");

    @Test
    void endStateMatchesJdk() throws Exception {
        final var source = new StringBuilder("package endstate; public interface Patterns {\n");
        for (var i = 0; i < PATTERNS.size(); i++) {
            source.append("@io.yupiik.regex.api.GeneratedPattern(")
                    .append(Codegen.stringLiteral(PATTERNS.get(i)))
                    .append(") io.yupiik.regex.api.Regex p")
                    .append(i)
                    .append("();\n");
        }
        source.append("}\n");
        try (final var result = Compiler.compile(Map.of("endstate.Patterns", source.toString()))) {
            assertTrue(result.success(), result.errors());
            final var instance = result.classLoader()
                    .loadClass("endstate.PatternsImpl")
                    .getField("INSTANCE")
                    .get(null);
            final var failures = new ArrayList<String>();
            for (var i = 0; i < PATTERNS.size(); i++) {
                final var pattern = PATTERNS.get(i);
                final var expected = Pattern.compile(pattern);
                final var actual =
                        (Regex) instance.getClass().getMethod("p" + i).invoke(instance);
                for (final var input : INPUTS) {
                    compare(pattern, input, expected, actual, failures);
                }
            }
            assertTrue(
                    failures.isEmpty(),
                    () -> failures.size() + " end-state parity failures:\n" + String.join("\n", failures));
        }
    }

    private void compare(
            final String pattern,
            final String input,
            final Pattern expected,
            final Regex actual,
            final List<String> failures) {
        final var label = "pattern=" + Codegen.stringLiteral(pattern) + " input=" + Codegen.stringLiteral(input);
        final var expectedMatches = expected.matcher(input);
        final var actualMatches = actual.matcher(input);
        compareState(
                label + " matches()",
                expectedMatches.matches(),
                actualMatches.matches(),
                expectedMatches,
                actualMatches,
                failures);

        final var expectedLookingAt = expected.matcher(input);
        final var actualLookingAt = actual.matcher(input);
        compareState(
                label + " lookingAt()",
                expectedLookingAt.lookingAt(),
                actualLookingAt.lookingAt(),
                expectedLookingAt,
                actualLookingAt,
                failures);

        final var expectedFind = expected.matcher(input);
        final var actualFind = actual.matcher(input);
        // At most length + 1 successful matches, then a failure and a repeated failure.
        // A fixed bound also keeps a broken zero-width find implementation from looping forever.
        for (var step = 0; step < input.length() + 3; step++) {
            final var expectedFound = expectedFind.find();
            final var actualFound = actualFind.find();
            compareState(
                    label + " find()[" + step + "]", expectedFound, actualFound, expectedFind, actualFind, failures);
            if (expectedFound
                    && actualFound
                    && (expectedFind.start() != actualFind.start() || expectedFind.end() != actualFind.end())) {
                failures.add(label + " find()[" + step + "] offsets expected="
                        + expectedFind.start() + ":" + expectedFind.end() + " actual="
                        + actualFind.start() + ":" + actualFind.end());
            }
        }
    }

    private void compareState(
            final String label,
            final boolean expectedResult,
            final boolean actualResult,
            final java.util.regex.Matcher expected,
            final Matcher actual,
            final List<String> failures) {
        final var expectedState = new EndState(expectedResult, expected.hitEnd(), expected.requireEnd());
        final var actualState = new EndState(actualResult, actual.hitEnd(), actual.requireEnd());
        if (!expectedState.equals(actualState)) {
            failures.add(label + " expected=" + expectedState + " actual=" + actualState);
        }
    }

    private record EndState(boolean result, boolean hitEnd, boolean requireEnd) {}
}
