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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

public class ConstantInterningTest {
    private static final Pattern FIELD = Pattern.compile(
            "(?m)^    private static final (long\\[\\]|java\\.util\\.function\\.IntPredicate) ([A-Za-z0-9_$]+) = (.*);$");

    @Test
    public void repeatedFieldsStayCompactWithoutChangingMatching() throws Exception {
        final var patterns = List.of(
                "[abc][cba]",
                "(?<value>[abc])(?<tail>[cba])?",
                "([abc])\\1",
                "\\p{Lu}\\p{Lu}",
                "(\\p{Lu})(\\p{Lu})?",
                "(\\p{Lu})\\1",
                "\\p{sc=Latin}\\p{script=Latin}",
                "\\p{Lower}(?U:\\p{Lower})",
                "(?i:[abc])(?-i:[cba])",
                "[^abc]+",
                "abc");
        final var inputs = List.of(
                "",
                "a",
                "aa",
                "ab",
                "abc",
                "!ab!",
                "AB",
                "Aa",
                "aA",
                "AA",
                "\u00c9\u00e9",
                "\ud801\udc00\ud801\udc00",
                "\ud801",
                "\udc00",
                "a\n");
        for (final var pattern : patterns) {
            final var declaration = "package constants; import io.yupiik.regex.api.*; public interface Sample {"
                    + " @GeneratedPattern(" + Codegen.stringLiteral(pattern) + ") Regex regex(); }";
            try (final var compiled = Compiler.compile(
                    Map.of("constants.Sample", declaration), "--release", "17", "-Aregex.report=false")) {
                assertTrue(compiled.success(), compiled.errors());
                final var generated = compiled.generated("constants.SampleImpl");
                final var fields = FIELD.matcher(generated);
                final var initializers = new HashSet<String>();
                while (fields.find()) {
                    assertTrue(initializers.add(fields.group(1) + "=" + fields.group(3)), pattern);
                }
                final var expectedFields =
                        pattern.contains("sc=Latin") || pattern.contains("(?U:") ? 2 : pattern.equals("abc") ? 0 : 1;
                assertEquals(expectedFields, initializers.size(), pattern);
                final var instance = compiled.classLoader()
                        .loadClass("constants.SampleImpl")
                        .getField("INSTANCE")
                        .get(null);
                final var regex = (Regex) instance.getClass().getMethod("regex").invoke(instance);
                final var oracle = Pattern.compile(pattern);
                final var reused = regex.matcher("");
                for (var round = 0; round < 2; round++) {
                    for (final var input : inputs) {
                        assertEquals(oracle.matcher(input).matches(), regex.matches(input), pattern);
                        for (var operation = 0; operation < 3; operation++) {
                            final var expected = oracle.matcher(input);
                            final var actual = reused.reset(new StringBuilder(input));
                            assertEquals(trace(expected, operation), trace(actual, operation), pattern + ": " + input);
                        }
                    }
                }
            }
        }
    }

    @Test
    public void invalidPropertiesStillFailCompilation() {
        final var declaration = """
                package constants;
                import io.yupiik.regex.api.*;
                public interface Invalid {
                    @GeneratedPattern("\\\\p{NotAProperty}\\\\p{NotAProperty}") Regex regex();
                }
                """;
        try (final var compiled = Compiler.compile(Map.of("constants.Invalid", declaration))) {
            assertFalse(compiled.success());
            assertFalse(compiled.errors().isEmpty());
        }
    }

    private static List<Object> trace(final Matcher matcher, final int operation) {
        final var trace = new ArrayList<Object>();
        do {
            final var matched =
                    switch (operation) {
                        case 0 -> matcher.matches();
                        case 1 -> matcher.lookingAt();
                        default -> matcher.find();
                    };
            trace.add(matched);
            trace.add(matcher.hitEnd());
            trace.add(matcher.requireEnd());
            if (!matched) {
                break;
            }
            for (var group = 0; group <= matcher.groupCount(); group++) {
                trace.add(matcher.start(group));
                trace.add(matcher.end(group));
                trace.add(matcher.group(group));
            }
        } while (operation == 2);
        return trace;
    }

    private static List<Object> trace(final java.util.regex.Matcher matcher, final int operation) {
        final var trace = new ArrayList<Object>();
        do {
            final var matched =
                    switch (operation) {
                        case 0 -> matcher.matches();
                        case 1 -> matcher.lookingAt();
                        default -> matcher.find();
                    };
            trace.add(matched);
            trace.add(matcher.hitEnd());
            trace.add(matcher.requireEnd());
            if (!matched) {
                break;
            }
            for (var group = 0; group <= matcher.groupCount(); group++) {
                trace.add(matcher.start(group));
                trace.add(matcher.end(group));
                trace.add(matcher.group(group));
            }
        } while (operation == 2);
        return trace;
    }
}
