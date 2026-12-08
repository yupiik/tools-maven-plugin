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

import io.yupiik.regex.api.Regex;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import javax.tools.Diagnostic;
import org.junit.jupiter.api.Test;

/**
 * Compiles generated code and checks the excerpt included in the documentation.
 */
class GenerationTest {
    @Test
    void patternMembersCanUseSharedHelperNames() throws Exception {
        try (final var result = Compiler.compile(Map.of("com.acme.HelperNames", """
                package com.acme;
                import io.yupiik.regex.api.GeneratedPattern;
                import io.yupiik.regex.api.Regex;
                public interface HelperNames {
                    @GeneratedPattern(".") Regex codePointAt();
                    @GeneratedPattern("\\\\w+") Regex isAsciiWord();
                }
                """))) {
            assertTrue(result.success(), result.errors());
            final var instance = result.classLoader()
                    .loadClass("com.acme.HelperNamesImpl")
                    .getField("INSTANCE")
                    .get(null);
            final var dot = (Regex) instance.getClass().getMethod("codePointAt").invoke(instance);
            assertTrue(dot.matches("\ud83d\ude00"));
            final var word =
                    (Regex) instance.getClass().getMethod("isAsciiWord").invoke(instance);
            assertTrue(word.matches("abc_123"));
            assertFalse(word.matches("!"));
        }
    }

    @Test
    void simpleLiteral() throws Exception {
        final var result = Compiler.compile(Map.of("com.acme.LiteralPatterns", """
                package com.acme;

                import io.yupiik.regex.api.GeneratedPattern;
                import io.yupiik.regex.api.Regex;

                public interface LiteralPatterns {
                    LiteralPatterns INSTANCE = LiteralPatternsImpl.INSTANCE;

                    @GeneratedPattern("abc")
                    Regex literal();
                }
                """));
        try (result) {
            assertTrue(result.success(), result.errors());
            assertEquals(1, result.sources().size());
            assertTrue(
                    result.diagnostics().stream()
                            .noneMatch(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.WARNING
                                    || diagnostic.getKind() == Diagnostic.Kind.MANDATORY_WARNING),
                    () -> "Unexpected javac warning: " + result.diagnostics());
            final var generated = result.generated("com.acme.LiteralPatternsImpl");
            assertTrue(
                    generated.startsWith("package com.acme;\n"), "Generated sources must not carry a license header");
            assertTrue(generated.contains("import io.yupiik.regex.internal.MatchSupport;"));
            assertFalse(
                    generated.contains("static int codePointAt("),
                    "Common support must not be copied into generated code");
            try (final var stream = getClass().getResourceAsStream("/golden/LiteralMatcher.java")) {
                assertTrue(stream != null, "Missing generated source reference");
                final var reference = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                final var excerpt = reference.substring(
                        reference.indexOf("// tag::literal[]\n") + "// tag::literal[]\n".length(),
                        reference.indexOf("// end::literal[]"));
                assertTrue(generated.contains(excerpt), "Generated source differs from documented reference");
            }
            try (final var again = Compiler.compile(Map.of("com.acme.LiteralPatterns", """
                    package com.acme;
                    import io.yupiik.regex.api.GeneratedPattern;
                    import io.yupiik.regex.api.Regex;
                    public interface LiteralPatterns {
                        @GeneratedPattern("abc") Regex literal();
                    }
                    """))) {
                assertTrue(again.success(), again.errors());
                assertEquals(generated, again.generated("com.acme.LiteralPatternsImpl"));
            }
        }
    }

    @Test
    void overloadsCaseDistinctNamesAndManyNamedGroups() throws Exception {
        final var pattern = new StringBuilder();
        for (var i = 0; i < 12; i++) {
            pattern.append("(?<g").append(i).append(">a)");
        }
        try (final var result =
                Compiler.compile(Map.of("com.acme.Names", """
                package com.acme;
                import io.yupiik.regex.api.GeneratedPattern;
                import io.yupiik.regex.api.Regex;
                public interface Names {
                    @GeneratedPattern(%s) Regex groups();
                    @GeneratedPattern("abc") Regex word();
                    @GeneratedPattern("abc") boolean word(String input);
                    @GeneratedPattern("abc") boolean word(CharSequence input);
                    @GeneratedPattern("xyz") Regex Word();
                }
                """.formatted(Codegen.stringLiteral(pattern.toString()))))) {
            assertTrue(result.success(), result.errors());
            final var instance = result.classLoader()
                    .loadClass("com.acme.NamesImpl")
                    .getField("INSTANCE")
                    .get(null);
            final var regex = (Regex) instance.getClass().getMethod("groups").invoke(instance);
            assertEquals(12, regex.namedGroups().size());
            final var matcher = regex.matcher("a".repeat(12));
            assertTrue(matcher.matches());
            assertEquals("a", matcher.group("g11"));
            assertEquals(
                    Boolean.TRUE,
                    instance.getClass().getMethod("word", String.class).invoke(instance, "abc"));
            assertEquals(
                    Boolean.TRUE,
                    instance.getClass().getMethod("word", CharSequence.class).invoke(instance, "abc"));
        }
    }
}
