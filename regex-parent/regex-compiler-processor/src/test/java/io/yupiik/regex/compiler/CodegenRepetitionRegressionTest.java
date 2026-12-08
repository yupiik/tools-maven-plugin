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
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.yupiik.regex.api.Matcher;
import io.yupiik.regex.api.Regex;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class CodegenRepetitionRegressionTest {
    @Test
    void optionalBodiesRetainAlternativesAndRestoreCaptures() throws Exception {
        compare(
                List.of(
                        "[0-9]+(?:\\.[0-9]+)?(?:%|pt|pc|px|mm|cm|in|em)?",
                        "(?:ab|a)?b",
                        "(?:ab|a)??b",
                        "(?:ab|a)?+b",
                        "(?<value>ab|a)?b",
                        "(?<value>ab|a)??b",
                        "(?:(a)|ab)?\\1",
                        "(?:(a)|ab)??\\1",
                        "(?:(a)?b)+",
                        "(?:(a)??b)+",
                        "(?:(?<value>a)|b)?(?:ab|a)+b",
                        "(?:a?)(?=(?<value>a|b))\\k<value>",
                        "(?:a)??(?=(?<value>a|b))\\k<value>",
                        "(?:(?=a)a)?a",
                        "(?:(?<=a)b)?b",
                        "(?:(?<!a)b)??b",
                        "(?:(a?))?a",
                        "(?:(a?))??a",
                        "(?:(a)?b)?ab",
                        "(?:(a)?b)??ab"),
                List.of(
                        "", "a", "b", "ab", "aa", "bb", "aab", "abb", "abab", "ababab", "1", "12.5px", "12.", "12.px",
                        "12.5p", "12.5px!", "-12.5mm", "a\nb"),
                false,
                true);
        // Captures retained across failed find candidates are a separate search-loop concern.
        compare(
                List.of(
                        "(?<value>ab|a)?+b",
                        "(?:(a)|ab)?+\\1",
                        "(?:(a)?+b)+",
                        "(?:(a?))?+a",
                        "(?:(a)?b)?+ab",
                        "(?:(?!b)a)?b"),
                List.of("", "a", "b", "ab", "aa", "bb", "aab", "abb", "abab"),
                false,
                false);
    }

    @Test
    void terminalRepetitionsPreserveEndStateAndClippedPairs() throws Exception {
        compare(
                List.of(
                        "[+-]?[0-9]+",
                        "[0-9]{2,}",
                        "[0-9]{2,4}",
                        "[0-9]{2,4}?",
                        "[0-9]{2,4}+",
                        "[\\w.+-]+@[\\w.-]+\\.[a-zA-Z]{2,}",
                        "\\{(?<name>[^ }]+)}",
                        ".*",
                        ".+",
                        ".{1,2}",
                        ".{1,2}?",
                        ".{1,2}+",
                        "[^:]+",
                        "[^:]{1,2}",
                        "[\\uD801]+",
                        "[\\uD801]{1,2}",
                        "[\\x{10400}-\\x{10401}]+"),
                List.of(
                        "",
                        "1",
                        "12",
                        "12345",
                        "+123",
                        "-123x",
                        "1\n",
                        "a@b.co",
                        "a@b.c",
                        "a@b.co!",
                        "{name}",
                        "{a b}",
                        "{a}",
                        "a:b",
                        "a\nb",
                        "\ud801\udc00",
                        "a\ud801\udc00b",
                        "\ud801\udc00\ud801\udc01",
                        "\ud801",
                        "\udc00"),
                true,
                true);
    }

    @Test
    void simpleClassPredicatesRetainNegationFoldingAndIntersections() throws Exception {
        compare(
                List.of(
                        "[0-9]+",
                        "[^0-9]+",
                        "[a-zA-Z]+",
                        "[^a-zA-Z]+",
                        "[+-]+",
                        "[^ }]+",
                        "[^\\n\\t:]+",
                        "[a-z&&[^m-p]]+",
                        "[0-9a-f]+",
                        "[\\u0070-\\u0080]+",
                        "[^\\u0070-\\u0080]+"),
                List.of(
                        "",
                        "0",
                        "012x",
                        "+-",
                        " }",
                        "aAzZ",
                        "mnop",
                        "az09",
                        "\u007f\u0080\u0081",
                        "\u212a",
                        "\u0130\u0131",
                        "\u017f",
                        "a\ud801\udc00z",
                        "\ud801",
                        "\udc00"),
                true,
                true);
        compare(
                List.of("(?i)[a-z]+", "(?iu)[a-z]+", "(?iu)[^a-z]+", "(?iu)[k]+", "(?iu)[^k]+"),
                List.of("", "aAzZ", "0", "\u212a", "\u0130\u0131", "\u017f", "a\ud801\udc00z", "\ud801", "\udc00"),
                false,
                true);
    }

    private void compare(
            final List<String> patterns, final List<String> inputs, final boolean regions, final boolean searching)
            throws Exception {
        final var source = new StringBuilder("package repetition; public interface Patterns {\n");
        for (var i = 0; i < patterns.size(); i++) {
            source.append("@io.yupiik.regex.api.GeneratedPattern(")
                    .append(Codegen.stringLiteral(patterns.get(i)))
                    .append(") io.yupiik.regex.api.Regex p")
                    .append(i)
                    .append("();\n");
        }
        source.append("}\n");
        try (final var compiled =
                Compiler.compile(Map.of("repetition.Patterns", source.toString()), "--release", "17")) {
            assertTrue(compiled.success(), compiled.errors());
            final var instance = compiled.classLoader()
                    .loadClass("repetition.PatternsImpl")
                    .getField("INSTANCE")
                    .get(null);
            for (var i = 0; i < patterns.size(); i++) {
                final var pattern = patterns.get(i);
                final var expected = Pattern.compile(pattern);
                final var actual =
                        (Regex) instance.getClass().getMethod("p" + i).invoke(instance);
                for (final var input : inputs) {
                    assertEquals(
                            expected.matcher(input).matches(), actual.matches(input), pattern + " boolean matches");
                    for (var from = 0; from <= (regions ? input.length() : 0); from++) {
                        for (var to = regions ? from : input.length(); to <= input.length(); to++) {
                            for (final var transparent : List.of(false, true)) {
                                for (final var anchoring : List.of(false, true)) {
                                    for (var operation = 0; operation < (searching ? 3 : 2); operation++) {
                                        final var jdk = expected.matcher(input)
                                                .region(from, to)
                                                .useTransparentBounds(transparent)
                                                .useAnchoringBounds(anchoring);
                                        final var generated = actual.matcher(input)
                                                .region(from, to)
                                                .useTransparentBounds(transparent)
                                                .useAnchoringBounds(anchoring);
                                        final var label = pattern + " input=" + Codegen.stringLiteral(input)
                                                + " region=" + from + ":" + to + " transparent=" + transparent
                                                + " anchoring=" + anchoring + " operation=" + operation;
                                        assertEquals(snapshot(jdk, operation), snapshot(generated, operation), label);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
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
