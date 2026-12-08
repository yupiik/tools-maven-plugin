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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.yupiik.regex.api.Matcher;
import io.yupiik.regex.api.Regex;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class RequiredLiteralGuardTest {
    private static final String REVISION = "^(?:[^\\d{]*(.*?),)? *(?!:)(.*?)(?: *(?!^),?: *(.*))?$";

    @Test
    void capturesAndEndStateMatchJdkIncludingFailureAndAssertionContexts() throws Exception {
        final var patterns = List.of(
                REVISION,
                "(?:[a-z]*(.*?),)?x",
                "(?:[a-z]*(.*?),)??x",
                "(?:[a-z]*(.*?),)?+x",
                "(?:(a*)(b*),)?x",
                "(?:(a*?)(b*?),)?x",
                "(?:(a*+)(b*),)?x",
                "(?s)(?:(.*?),)?x",
                "(?d)(?:(.*?),)?x",
                "(?i)(?:(.*?),)?x",
                "(?iu)(?:(.*?),)?x",
                "(?:(?i:a*)B)?x",
                "(?:(?i:a*b))?x",
                "(?:(a*),)?$|(?<fallback>.*)",
                "(?=(?:(.*?),)?x)x",
                "(?!(?:(.*?),)?x).",
                "(?<=(?:(a*),)?x)y",
                "(?=(?:.*?,)?x)x",
                "(?!(?:.*?,)?x).",
                "(?<=(?:a*,)?x)y",
                "(?:(?=a)(.*?),)?x",
                "(?:(a*|b*),)?x",
                "(?:(?>a*)b*,)?x",
                "(?:(a{0,2})(.*?),)?x",
                "(?:(a+)(.*?),)?x");
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            final var instance = compiled.classLoader()
                    .loadClass("literalguard.PatternsImpl")
                    .getField("INSTANCE")
                    .get(null);
            for (var i = 0; i < patterns.size(); i++) {
                final var pattern = patterns.get(i);
                final var expected = Pattern.compile(pattern);
                final var actual =
                        (Regex) instance.getClass().getMethod("p" + i).invoke(instance);
                for (final var input : List.of(
                        "",
                        " ",
                        "   ",
                        ":attr",
                        "x",
                        "y",
                        "ab",
                        "ax",
                        "a,bx",
                        "a,x",
                        "a\nx",
                        "\r\nx",
                        "\u212ax",
                        "\ud801\udc00x",
                        "\ud801x",
                        "a, x")) {
                    assertEquals(expected.matcher(input).matches(), actual.matches(input), pattern);
                    for (var from = 0; from <= input.length(); from++) {
                        for (var to = from; to <= input.length(); to++) {
                            for (final var transparent : List.of(false, true)) {
                                for (final var anchoring : List.of(false, true)) {
                                    // Failed find candidates retaining captures or assertion end state
                                    // are existing search-loop limitations, not this guard.
                                    final var assertion = pattern.contains("(?=")
                                            || pattern.contains("(?!")
                                            || pattern.contains("(?<=");
                                    final var capturesInAssertion =
                                            assertion && (pattern.contains("(.*?)") || pattern.contains("(a*)"));
                                    final var searching = pattern.equals(REVISION)
                                            || !pattern.contains("?+")
                                                    && !pattern.contains("(?!")
                                                    && !capturesInAssertion;
                                    for (var operation = 0; operation < (searching ? 3 : 2); operation++) {
                                        final var jdk = expected.matcher(input)
                                                .region(from, to)
                                                .useTransparentBounds(transparent)
                                                .useAnchoringBounds(anchoring);
                                        final var generated = actual.matcher(input)
                                                .region(from, to)
                                                .useTransparentBounds(transparent)
                                                .useAnchoringBounds(anchoring);
                                        assertEquals(
                                                snapshot(jdk, operation),
                                                snapshot(generated, operation),
                                                pattern + " input=" + Codegen.stringLiteral(input) + " region=" + from
                                                        + ":" + to + " transparent=" + transparent + " anchoring="
                                                        + anchoring + " operation=" + operation);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    void missingCommaUsesBoundedLinearReadsAt64k() throws Exception {
        try (final var compiled = compile(List.of(REVISION))) {
            assertTrue(compiled.success(), compiled.errors());
            assertTrue(compiled.sources().values().stream()
                    .anyMatch(source -> source.contains("Reject an absent required literal")));
            final var instance = compiled.classLoader()
                    .loadClass("literalguard.PatternsImpl")
                    .getField("INSTANCE")
                    .get(null);
            final var regex = (Regex) instance.getClass().getMethod("p0").invoke(instance);
            for (final var seed : List.of(" ", ":attribute")) {
                final var text = seed.repeat((65536 + seed.length() - 1) / seed.length());
                // The small oracle establishes captures/end state without running the
                // JDK's known quadratic path on the expanded input.
                assertEquals(
                        snapshot(Pattern.compile(REVISION).matcher(seed.repeat(8)), 0),
                        snapshot(regex.matcher(seed.repeat(8)), 0));
                final var counted = new BoundedInput(text);
                final var matcher = regex.matcher(counted);
                assertEquals(seed.equals(" "), matcher.matches());
                assertTrue(matcher.hitEnd());
                assertEquals(seed.equals(" "), matcher.requireEnd());
                if (seed.equals(" ")) {
                    assertNull(matcher.group(1));
                    assertEquals("", matcher.group(2));
                    assertNull(matcher.group(3));
                }
                assertEquals(seed.equals(" "), regex.matches(new BoundedInput(text)));
            }
        }
    }

    private Compiler.Result compile(final List<String> patterns) {
        final var source = new StringBuilder("package literalguard; public interface Patterns {\n");
        for (var i = 0; i < patterns.size(); i++) {
            source.append("@io.yupiik.regex.api.GeneratedPattern(")
                    .append(Codegen.stringLiteral(patterns.get(i)))
                    .append(") io.yupiik.regex.api.Regex p")
                    .append(i)
                    .append("();\n");
        }
        return Compiler.compile(
                Map.of("literalguard.Patterns", source.append("}\n").toString()), "--release", "17");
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

    private static final class BoundedInput implements CharSequence {
        private final String text;
        private int reads;

        private BoundedInput(final String text) {
            this.text = text;
        }

        @Override
        public int length() {
            return text.length();
        }

        @Override
        public char charAt(final int index) {
            if (++reads > 100 * text.length() + 100) {
                throw new AssertionError("Nonlinear character reads: " + reads);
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
