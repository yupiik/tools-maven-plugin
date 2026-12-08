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

import io.yupiik.regex.api.Regex;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class RegionParityTest {
    @Test
    void matchingWithRegionsAndBounds() throws Exception {
        final var patterns = List.of(
                        "foo",
                        "^foo$",
                        "\\Afoo\\z",
                        "foo(?=bar)",
                        "(?<=foo)bar",
                        "foo(?!bar)",
                        "(?<!foo)bar",
                        "\\bfoo\\b",
                        "[a-z]+",
                        "(?:foo|fo)",
                        "\\G[a-z]",
                        "foo(?=$)",
                        "(?<=^)foo",
                        "(?<=f{1,3})oo",
                        "(?=^foo)foo",
                        "(?<=foo$)",
                        "foo(?!$)",
                        ".+",
                        "[a-z😀]+",
                        "\\X",
                        "\\b{g}",
                        "\\b",
                        "\\uDE00+")
                .stream()
                // Only grapheme matching requires Java 21; keep the rest of the matrix on Java 17.
                .filter(pattern ->
                        Runtime.version().feature() >= 21 || !(pattern.contains("\\X") || pattern.contains("\\b{g}")))
                .toList();
        final var declaration = new StringBuilder("package regions; public interface Patterns {\n");
        for (var i = 0; i < patterns.size(); i++) {
            declaration
                    .append("@io.yupiik.regex.api.GeneratedPattern(")
                    .append(Codegen.stringLiteral(patterns.get(i)))
                    .append(") io.yupiik.regex.api.Regex p")
                    .append(i)
                    .append("();\n");
        }
        declaration.append("}\n");
        try (final var result = Compiler.compile(Map.of("regions.Patterns", declaration.toString()))) {
            assertTrue(result.success(), result.errors());
            final var instance = result.classLoader()
                    .loadClass("regions.PatternsImpl")
                    .getField("INSTANCE")
                    .get(null);
            for (var i = 0; i < patterns.size(); i++) {
                final var pattern = patterns.get(i);
                final var generated =
                        (Regex) instance.getClass().getMethod("p" + i).invoke(instance);
                final var jdk = Pattern.compile(pattern);
                for (final var input : List.of("xfoobarx", "xfoox", "foo", "bar", "", "😀x", "a\u0301b", "🇫🇷")) {
                    for (var start = 0; start <= input.length(); start++) {
                        for (var end = start; end <= input.length(); end++) {
                            for (final var transparent : List.of(false, true)) {
                                for (final var anchoring : List.of(false, true)) {
                                    final var expected = jdk.matcher(input)
                                            .region(start, end)
                                            .useTransparentBounds(transparent)
                                            .useAnchoringBounds(anchoring);
                                    final var actual = generated
                                            .matcher(input)
                                            .region(start, end)
                                            .useTransparentBounds(transparent)
                                            .useAnchoringBounds(anchoring);
                                    final var label = pattern + " input=" + input + " region=" + start + ":" + end
                                            + " transparent=" + transparent + " anchoring=" + anchoring;
                                    assertEquals(expected.matches(), actual.matches(), label + " matches");
                                    assertEquals(expected.hitEnd(), actual.hitEnd(), label + " matches hitEnd");
                                    assertEquals(
                                            expected.requireEnd(), actual.requireEnd(), label + " matches requireEnd");
                                    assertEquals(
                                            expected.reset().region(start, end).lookingAt(),
                                            actual.reset().region(start, end).lookingAt(),
                                            label + " lookingAt");
                                    assertEquals(expected.hitEnd(), actual.hitEnd(), label + " lookingAt hitEnd");
                                    assertEquals(
                                            expected.requireEnd(),
                                            actual.requireEnd(),
                                            label + " lookingAt requireEnd");
                                    expected.reset().region(start, end);
                                    actual.reset().region(start, end);
                                    final var expectedOffsets = new ArrayList<String>();
                                    final var actualOffsets = new ArrayList<String>();
                                    while (expected.find()) {
                                        expectedOffsets.add(expected.start() + ":" + expected.end());
                                    }
                                    while (actual.find()) {
                                        actualOffsets.add(actual.start() + ":" + actual.end());
                                    }
                                    assertEquals(expectedOffsets, actualOffsets, label + " find");
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
