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

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;

class LiteralSplitRegressionTest {
    private static final int[] LIMITS = {Integer.MIN_VALUE, -2, -1, 0, 1, 2, 3, 4, Integer.MAX_VALUE};

    @Test
    void literalCharactersAndEscapedMetacharactersAvoidMatchers() {
        for (final var literal :
                List.of(",", ";", ":", "=", "_", "a", " ", "\n", "\u0000", "\u00e9", "\u4e2d", "\uffff")) {
            assertSplits(new PrimitiveRegex(literal, literal, Set.of()), true);
        }
        for (final var literal : ".\\[]{}()*+-?^$|".toCharArray()) {
            assertSplits(new PrimitiveRegex("\\" + literal, String.valueOf(literal), Set.of()), true);
        }
    }

    @Test
    void noMatchAndEmptyInputRetainStringIdentity() {
        final var regex = new PrimitiveRegex(";", ";", Set.of());
        for (final var input : List.of(new String("no separator"), new String(""))) {
            for (final var limit : LIMITS) {
                final var result = regex.split(input, limit);
                assertEquals(1, result.length);
                assertSame(input, result[0]);
            }
        }
        final var input = new String("a;b;");
        assertSame(input, regex.split(input, 1)[0]);
        assertEquals(0, regex.matcherCalls);
        assertThrows(NullPointerException.class, () -> regex.split(null));
        assertThrows(NullPointerException.class, () -> regex.split(null, 1));
    }

    @Test
    void flagsEscapesEmptyPatternsAndSurrogatesRetainGenericPath() {
        for (final var regex : List.of(
                new PrimitiveRegex(";", ";", Set.of(RegexFlags.LITERAL)),
                new PrimitiveRegex(".", ".", Set.of(RegexFlags.LITERAL)),
                new PrimitiveRegex(" ", "", Set.of(RegexFlags.COMMENTS)),
                new PrimitiveRegex("a", "a", Set.of(RegexFlags.CASE_INSENSITIVE)),
                new PrimitiveRegex("\\n", "\n", Set.of()),
                new PrimitiveRegex("\\t", "\t", Set.of()),
                new PrimitiveRegex("\\Q;\\E", ";", Set.of()),
                new PrimitiveRegex("ab", "ab", Set.of()),
                new PrimitiveRegex("", "", Set.of()),
                new PrimitiveRegex("|", "", Set.of()),
                new PrimitiveRegex(".", ".", Set.of()),
                new PrimitiveRegex("\ud83d", "\ud83d", Set.of()),
                new PrimitiveRegex("\ude00", "\ude00", Set.of()),
                new PrimitiveRegex("\ud83d\ude00", "\ud83d\ude00", Set.of()))) {
            assertSplits(regex, false);
        }
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void delimiterPreservingSplitRetainsGenericPath() throws ReflectiveOperationException {
        final var method = Pattern.class.getMethod("splitWithDelimiters", CharSequence.class, int.class);
        final var regex = new PrimitiveRegex(";", ";", Set.of());
        final var jdk = Pattern.compile(regex.pattern());
        for (final var input : inputs(";")) {
            for (final var limit : LIMITS) {
                regex.matcherCalls = 0;
                assertArrayEquals((String[]) method.invoke(jdk, input, limit), regex.splitWithDelimiters(input, limit));
                assertEquals(limit == 1 ? 0 : 1, regex.matcherCalls);
            }
        }
    }

    private static void assertSplits(final PrimitiveRegex regex, final boolean fast) {
        final var flags = regex.flags().stream().mapToInt(RegexFlags::mask).reduce(0, (a, b) -> a | b);
        final var jdk = Pattern.compile(regex.pattern(), flags);
        for (final var input : inputs(regex.literal)) {
            assertArrayEquals(jdk.split(input), regex.split(input), regex.pattern());
            for (final var limit : LIMITS) {
                final var message = regex.pattern() + " limit=" + limit;
                regex.matcherCalls = 0;
                assertArrayEquals(jdk.split(input, limit), regex.split(input, limit), message);
                assertEquals(fast || limit == 1 ? 0 : 1, regex.matcherCalls, message);
                regex.matcherCalls = 0;
                final var sequence = new StringBuilder(input);
                assertArrayEquals(jdk.split(sequence, limit), regex.split(sequence, limit), message);
                assertEquals(limit == 1 ? 0 : 1, regex.matcherCalls, message);
            }
        }
    }

    private static List<String> inputs(final String separator) {
        return List.of(
                "",
                "xyz",
                separator,
                separator.repeat(3),
                separator + "x",
                "x" + separator,
                "x" + separator + separator + "y" + separator.repeat(3),
                "x" + separator + "y" + separator + "z",
                "\ud83d\ude00" + separator + "\ud83d\ude00" + separator,
                "\ud83d" + separator + "\ude00",
                "aAaaA",
                "\n.\t");
    }

    // Hand-written matching primitives, not an adapter to a JDK matcher.
    private static final class PrimitiveRegex extends Regex {
        private final String literal;
        private int matcherCalls;

        private PrimitiveRegex(final String pattern, final String literal, final Set<RegexFlags> flags) {
            super(pattern, flags, 0, Map.of());
            this.literal = literal;
        }

        @Override
        public Matcher matcher(final CharSequence input) {
            matcherCalls++;
            return new Matcher(this, input) {
                @Override
                protected boolean matchAt(final int position) {
                    var end = position + literal.length();
                    if (PrimitiveRegex.this.pattern().equals(".") && flags().isEmpty()) {
                        if (position == regionEnd()) {
                            return false;
                        }
                        final var c = input().charAt(position);
                        if (c == '\n' || c == '\r' || c == '\u0085' || c == '\u2028' || c == '\u2029') {
                            return false;
                        }
                        end = position + Character.charCount(Character.codePointAt(input(), position));
                    } else {
                        if (end > regionEnd()) {
                            return false;
                        }
                        for (var i = 0; i < literal.length(); i++) {
                            final var actual = input().charAt(position + i);
                            final var expected = literal.charAt(i);
                            if (actual != expected
                                    && !(flags().contains(RegexFlags.CASE_INSENSITIVE)
                                            && Character.toLowerCase(actual) == Character.toLowerCase(expected))) {
                                return false;
                            }
                        }
                        if (literal.length() == 1
                                && Character.isHighSurrogate(literal.charAt(0))
                                && end < regionEnd()
                                && Character.isLowSurrogate(input().charAt(end))) {
                            return false;
                        }
                        if (literal.length() == 1
                                && Character.isLowSurrogate(literal.charAt(0))
                                && position > regionStart()
                                && Character.isHighSurrogate(input().charAt(position - 1))) {
                            return false;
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
