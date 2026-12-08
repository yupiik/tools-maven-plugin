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
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.yupiik.regex.api.Matcher;
import io.yupiik.regex.api.Regex;
import io.yupiik.regex.internal.MatchSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

public class AuthorCaptureRegressionTest {
    private static final String AUTHOR = "^(?<first>\\w[\\w\\-'.]*)(?: +(?<second>\\w[\\w\\-'.]*))?"
            + "(?: +(?<third>\\w[\\w\\-'.]*))?(?: +<(?<mail>[^>]+)>)?$";
    private static final List<String> AUTHOR_INPUTS = List.of(
            "Jane Doe <jane@example.org>",
            "John Q Public",
            "Solo",
            "\u00c9mile Zola <e@example.fr>",
            "\u674e \u660e",
            "Jane Doe <unclosed",
            "Too Many Separate Name Parts",
            "Jane Doe\r\n");

    @Test
    public void exactProductionCorpusCapturesAndEndState() throws Exception {
        final var definition = "package authorcapture; public interface Patterns {"
                + "@io.yupiik.regex.api.GeneratedPattern(value=" + Codegen.stringLiteral(AUTHOR)
                + ", flags=io.yupiik.regex.api.RegexFlags.UNICODE_CHARACTER_CLASS)"
                + " io.yupiik.regex.api.Regex p0();}";
        try (final var compiled = Compiler.compile(Map.of("authorcapture.Patterns", definition), "--release", "17")) {
            assertTrue(compiled.success(), compiled.errors());
            final var generated = compiled.generated("authorcapture.PatternsImpl");
            assertTrue(generated.contains("MatchSupport.isUnicodeWord(cp)"));
            assertFalse(generated.contains("cp < 128 ? MatchSupport.isAsciiWord(cp)"));
            assertFalse(generated.contains("caps.clone()"), "Four captures must retain scalar optional snapshots");
            final var regex = regex(compiled, 0);
            final var jdk = Pattern.compile(AUTHOR, Pattern.UNICODE_CHARACTER_CLASS);
            for (final var input : AUTHOR_INPUTS) {
                assertEquals(jdk.matcher(input).matches(), regex.matches(input), input);
                for (var operation = 0; operation < 3; operation++) {
                    assertEquals(
                            snapshot(jdk.matcher(input), operation), snapshot(regex.matcher(input), operation), input);
                }
                final var expected = jdk.matcher(input);
                final var actual = regex.matcher(input);
                if (expected.matches()) {
                    assertTrue(actual.matches());
                    for (final var name : List.of("first", "second", "third", "mail")) {
                        assertEquals(expected.group(name), actual.group(name), name);
                        assertEquals(expected.start(name), actual.start(name), name);
                        assertEquals(expected.end(name), actual.end(name), name);
                    }
                }
            }
        }
    }

    @Test
    public void unicodeWordFamiliesAcrossAsciiUnicodeAndClippedBounds() throws Exception {
        final var patterns = List.of(
                "(?U)(\\w+)",
                "(?U)(\\W+?)",
                "(?U)([\\w\\-'.]+)",
                "(?U)([^\\w]*)x",
                "(?U)([\\W_]+)",
                "(?U)([\\w&&[^ae]]+)",
                "(?Ui)([\\wK]+)",
                "(?U)(\\w){0,3}?x",
                "(?U)(\\w+)(?: +(\\w+))?x?",
                "(?U)(\\w+?)x",
                "(?U)(?:(\\w+)x|([\\W]+))",
                "(?U)(\\w++)x");
        final var inputs = new ArrayList<>(List.of(
                "",
                "a",
                "x",
                "abc",
                "ab x",
                "a--x",
                "_x",
                " a!",
                "a\r\nx",
                "\u00c9x",
                "\u674e \u660e",
                "\u212a\u017fx",
                "a\u0301x",
                "\u200c\u200dx",
                "\u203fx",
                "\u0085x",
                "\u00a0x",
                "\uD801\uDC00x",
                "a\uD801\uDC00x",
                "\uD83D\uDE00x",
                "\uD801x",
                "\uDC00x"));
        // Every ASCII value exercises the branch, including punctuation, controls,
        // digits and the letters for which the Unicode predicate did redundant work.
        for (var cp = 0; cp < 128; cp++) {
            inputs.add(Character.toString((char) cp) + "x");
        }
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            for (var i = 0; i < patterns.size(); i++) {
                final var regex = regex(compiled, i);
                final var jdk = Pattern.compile(patterns.get(i));
                for (final var input : inputs) {
                    assertEquals(jdk.matcher(input).matches(), regex.matches(input), patterns.get(i));
                    for (var from = 0; from <= input.length(); from++) {
                        for (var to = from; to <= input.length(); to++) {
                            for (final var transparent : List.of(false, true)) {
                                for (final var anchoring : List.of(false, true)) {
                                    for (var operation = 0; operation < 3; operation++) {
                                        final var expected = jdk.matcher(input)
                                                .region(from, to)
                                                .useTransparentBounds(transparent)
                                                .useAnchoringBounds(anchoring);
                                        final var actual = regex.matcher(new StringBuilder(input))
                                                .region(from, to)
                                                .useTransparentBounds(transparent)
                                                .useAnchoringBounds(anchoring);
                                        assertEquals(
                                                snapshot(expected, operation),
                                                snapshot(actual, operation),
                                                patterns.get(i) + " input=" + Codegen.stringLiteral(input)
                                                        + " region=" + from + ":" + to + " operation=" + operation
                                                        + " transparent=" + transparent + " anchoring=" + anchoring);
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
    public void longRunsAndLargeSnapshotFallback() throws Exception {
        final var patterns = List.of("(?U)(\\w+)x", "(?U)(\\w+?)x", "(?U)(\\w){0,3}?(a)(b)(c)(d)(e)");
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            assertTrue(compiled.generated("authorcapture.PatternsImpl").contains("caps.clone()"));
            final var inputs = List.of("a".repeat(65536) + "x", "\uD801\uDC00".repeat(32768) + "x", "abcde", "zzabcde");
            for (var i = 0; i < patterns.size(); i++) {
                final var regex = regex(compiled, i);
                final var jdk = Pattern.compile(patterns.get(i));
                for (final var input : inputs) {
                    for (var operation = 0; operation < 2; operation++) {
                        assertEquals(
                                snapshot(jdk.matcher(input), operation), snapshot(regex.matcher(input), operation));
                    }
                }
            }
        }
    }

    @Test
    public void largeUnicodeWordUnionRemainsCompact() throws Exception {
        // Check the original 3500-member regression without feeding javac a deeply
        // nested OR tree on its default stack. Actual compilation below uses 500 members.
        for (final var member : List.of("\\w", "\\W")) {
            final var pattern = "(?U)[" + member.repeat(3500) + "]";
            final var parsed = Parser.parse(pattern, 0);
            final var body = Codegen.of(pattern, 0, parsed.ast(), parsed.groupCount(), parsed.namedGroups())
                    .body();
            assertTrue(body.contains("MatchSupport.isUnicodeWord(cp)"));
            assertFalse(body.contains("MatchSupport.isAsciiWord(cp)"));
            body.lines()
                    .forEach(line -> assertTrue(
                            line.length() < 150000, "Large union expression must retain compact helper calls"));
        }
        final var patterns = List.of("(?U)[" + "\\w".repeat(500) + "]", "(?U)[" + "\\W".repeat(500) + "]");
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            for (var i = 0; i < patterns.size(); i++) {
                final var actual = regex(compiled, i);
                final var expected = Pattern.compile(patterns.get(i));
                for (final var input : List.of("a", "_", "!", "\u00c9", "\u0301", "\u200c", "\uD801\uDC00", "")) {
                    assertEquals(expected.matcher(input).matches(), actual.matches(input), input);
                }
            }
        }
    }

    @Test
    public void unicodeWordHelperPreservesClassification() {
        for (var cp = -1; cp <= Character.MAX_CODE_POINT + 1; cp++) {
            final var type = Character.getType(cp);
            final var expected = Character.isAlphabetic(cp)
                    || Character.isDigit(cp)
                    || type == Character.NON_SPACING_MARK
                    || type == Character.COMBINING_SPACING_MARK
                    || type == Character.ENCLOSING_MARK
                    || type == Character.CONNECTOR_PUNCTUATION
                    || cp == 0x200C
                    || cp == 0x200D;
            assertEquals(expected, MatchSupport.isUnicodeWord(cp), () -> "Unicode word classification");
        }
    }

    private Compiler.Result compile(final List<String> patterns) {
        final var source = new StringBuilder("package authorcapture; public interface Patterns {\n");
        for (var i = 0; i < patterns.size(); i++) {
            source.append("@io.yupiik.regex.api.GeneratedPattern(")
                    .append(Codegen.stringLiteral(patterns.get(i)))
                    .append(") io.yupiik.regex.api.Regex p")
                    .append(i)
                    .append("();\n");
        }
        return Compiler.compile(
                Map.of("authorcapture.Patterns", source.append("}\n").toString()), "--release", "17");
    }

    private Regex regex(final Compiler.Result compiled, final int index) throws Exception {
        final var implementation = compiled.classLoader().loadClass("authorcapture.PatternsImpl");
        return (Regex) implementation
                .getMethod("p" + index)
                .invoke(implementation.getField("INSTANCE").get(null));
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
}
