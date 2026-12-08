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

import io.yupiik.regex.api.Regex;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class SupplementaryBoundaryParityTest {
    private static final List<String> PATTERNS = List.of(
            "(?U)(?<=\\w)\\\\?--(?=\\w)",
            "(?<=[\\p{L}\\p{N}])\\\\?'(?=\\p{L})",
            "^(?:[^\\d{]*(.*?),)? *(?!:)(.*?)(?: *(?!^),?: *(.*))?$",
            "(?<=(?<before>\\p{L}))(?<value>')(?=\\p{L})",
            "(?<!(?<before>\\p{L}))(?<value>')(?=\\p{L})",
            "(?<=(?<before>.))(?<value>x)",
            "(?<=(?<before>\\p{L}{1,2}))(?<value>x)",
            "(?<=(?<before>\\p{L}{2}))(?<value>x)",
            "(?<=(?<before>\ud801\udc00))(?<value>x)",
            "(?<=(?<before>\\x{10400}))(?<value>x)",
            "(?<=(?<before>\\p{L}))(?<value>\ud801\udc00)",
            "(?<=(?<before>\\p{L}))(?<value>\\x{10400})",
            "(?<=(?<before>[a-z]))(?<value>x)",
            "(?=(?<value>.))",
            "(?!.)",
            "(?<value>.)",
            "(?<value>[^:])",
            "(?<value>\\p{L})",
            "(?<value>.)*",
            "(?<value>.*)",
            "(?<value>.+)",
            "(?<value>.*?x)",
            "(?<value>.{1,2})",
            "(?<value>.{1,2}?)",
            "(?<value>.{1,2}+)",
            "(?<value>[^:]*x)",
            "(?<value>[^:]*?x)",
            "(?<value>[^:]*+)",
            "(?<value>\\uD801)",
            "(?<value>[\\uD801])",
            "(?<value>\\uDC00)",
            "(?<value>\\uD801*)",
            "(?<value>\\uD801*?)",
            "(?<value>\\uD801*+)",
            "(?<value>\\uD801{1,2})",
            "(?<value>\\uD801{1,})",
            "(?<value>.{0,2147483647})",
            "(?<value>.{0,})",
            "(?<value>\\uD801{0,2147483647})");
    private static final List<String> INPUTS = List.of(
            "",
            "x",
            "ax",
            "aax",
            "a'x",
            "a--x",
            "\u00e9'\u03b2",
            "\ud801\udc00'\ud801\udc01",
            "\ud801\udc00--a",
            "\ud801\udc00x",
            "a\ud801\udc00x",
            "\ud801\udc00\ud801\udc01x",
            "\ud801",
            "\udc00",
            "\ud801x",
            "\udc00x",
            "\ud801'\udc00",
            "\ud801\ud801\udc00x",
            "a:x",
            "a\nx");

    @Test
    void boundaryMatrix() throws Exception {
        final var source = new StringBuilder("""
                package supplementary;
                import io.yupiik.regex.api.GeneratedPattern;
                import io.yupiik.regex.api.Regex;
                public interface Patterns {
                """);
        for (var i = 0; i < PATTERNS.size(); i++) {
            source.append("@GeneratedPattern(")
                    .append(Codegen.stringLiteral(PATTERNS.get(i)))
                    .append(") Regex p")
                    .append(i)
                    .append("();\n");
        }
        source.append("}\n");
        try (final var compiled =
                Compiler.compile(Map.of("supplementary.Patterns", source.toString()), "--release", "17")) {
            assertTrue(compiled.success(), compiled.errors());
            final var instance = compiled.classLoader()
                    .loadClass("supplementary.PatternsImpl")
                    .getField("INSTANCE")
                    .get(null);
            final var failures = new ArrayList<String>();
            var checks = 0;
            var differences = 0;
            for (var i = 0; i < PATTERNS.size(); i++) {
                final var pattern = PATTERNS.get(i);
                final var previousDifferences = differences;
                final var expected = Pattern.compile(pattern);
                final var actual =
                        (Regex) instance.getClass().getMethod("p" + i).invoke(instance);
                for (final var input : INPUTS) {
                    for (var from = 0; from <= input.length(); from++) {
                        for (var to = from; to <= input.length(); to++) {
                            for (final var transparent : List.of(false, true)) {
                                for (final var anchoring : List.of(false, true)) {
                                    for (var operation = 0; operation < 3; operation++) {
                                        final var jdk = expected.matcher(input)
                                                .region(from, to)
                                                .useTransparentBounds(transparent)
                                                .useAnchoringBounds(anchoring);
                                        final var generated = actual.matcher(input)
                                                .region(from, to)
                                                .useTransparentBounds(transparent)
                                                .useAnchoringBounds(anchoring);
                                        final var left = snapshot(
                                                jdk,
                                                operation,
                                                actual.namedGroups().keySet().stream()
                                                        .sorted()
                                                        .toList());
                                        final var right = snapshot(generated, operation);
                                        checks++;
                                        if (!Objects.equals(left, right)) {
                                            differences++;
                                            if (differences - previousDifferences <= 3) {
                                                failures.add(pattern + " input=" + Codegen.stringLiteral(input)
                                                        + " region=" + from + ":" + to + " transparent=" + transparent
                                                        + " anchoring=" + anchoring + " operation=" + operation
                                                        + " JDK=" + left + " generated=" + right);
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            System.out.println("Supplementary boundary checks=" + checks + " differences=" + differences);
            assertTrue(differences == 0, String.join("\n", failures));
        }
    }

    private List<Object> snapshot(
            final java.util.regex.Matcher matcher, final int operation, final List<String> names) {
        final var out = new ArrayList<Object>();
        do {
            final var found =
                    switch (operation) {
                        case 0 -> matcher.matches();
                        case 1 -> matcher.lookingAt();
                        default -> matcher.find();
                    };
            out.add(found);
            out.add(matcher.hitEnd());
            out.add(matcher.requireEnd());
            if (!found) {
                break;
            }
            for (var group = 0; group <= matcher.groupCount(); group++) {
                out.add(matcher.group(group));
                out.add(matcher.start(group));
                out.add(matcher.end(group));
            }
            for (final var name : names) {
                out.add(matcher.group(name));
                out.add(matcher.start(name));
                out.add(matcher.end(name));
            }
        } while (operation == 2);
        return out;
    }

    private List<Object> snapshot(final io.yupiik.regex.api.Matcher matcher, final int operation) {
        final var out = new ArrayList<Object>();
        do {
            final var found =
                    switch (operation) {
                        case 0 -> matcher.matches();
                        case 1 -> matcher.lookingAt();
                        default -> matcher.find();
                    };
            out.add(found);
            out.add(matcher.hitEnd());
            out.add(matcher.requireEnd());
            if (!found) {
                break;
            }
            for (var group = 0; group <= matcher.groupCount(); group++) {
                out.add(matcher.group(group));
                out.add(matcher.start(group));
                out.add(matcher.end(group));
            }
            for (final var name :
                    matcher.namedGroups().keySet().stream().sorted().toList()) {
                out.add(matcher.group(name));
                out.add(matcher.start(name));
                out.add(matcher.end(name));
            }
        } while (operation == 2);
        return out;
    }
}
