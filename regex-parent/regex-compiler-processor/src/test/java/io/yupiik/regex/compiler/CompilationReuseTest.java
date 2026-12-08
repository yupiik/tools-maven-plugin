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
import java.util.Map;
import javax.tools.Diagnostic;
import org.junit.jupiter.api.Test;

public class CompilationReuseTest {
    @Test
    public void cachedPatternsDoNotBypassMemberValidation() {
        final var source = """
                package reuse;
                import io.yupiik.regex.api.*;
                public interface Invalid {
                    @GeneratedPattern("abc") Regex valid();
                    @GeneratedPattern("abc") default Regex concrete() { return null; }
                    @GeneratedPattern("abc") Regex argument(String input);
                    @GeneratedPattern("abc") <T> Regex generic();
                }
                """;
        try (final var compiled = Compiler.compile(Map.of("reuse.Invalid", source))) {
            assertFalse(compiled.success());
            assertTrue(compiled.errors().contains("methods must be abstract"), compiled.errors());
            assertTrue(compiled.errors().contains("requires Regex method()"), compiled.errors());
            assertTrue(compiled.errors().contains("methods must not be generic"), compiled.errors());
        }
    }

    @Test
    public void invalidDuplicatesKeepTheirOwnDiagnosticLocations() {
        final var source = """
                package reuse;
                import io.yupiik.regex.api.*;
                public interface InvalidPatterns {
                    @GeneratedPattern("[") Regex first();
                    @GeneratedPattern("[") Regex second();
                }
                """;
        try (final var compiled = Compiler.compile(Map.of("reuse.InvalidPatterns", source))) {
            assertFalse(compiled.success());
            final var errors = compiled.diagnostics().stream()
                    .filter(diagnostic -> diagnostic.getKind() == Diagnostic.Kind.ERROR)
                    .filter(diagnostic -> diagnostic.getMessage(null).contains("Invalid pattern:"))
                    .toList();
            assertEquals(2, errors.size(), compiled.errors());
            assertEquals(4, errors.get(0).getLineNumber());
            assertEquals(5, errors.get(1).getLineNumber());
        }
    }

    @Test
    public void separateTypesAndEquivalentFlagSetsPreserveTheirMetadata() throws Exception {
        final var first = """
                package reuse;
                import io.yupiik.regex.api.*;
                public interface First {
                    @GeneratedPattern(value="(?<name>a+)b", flags={RegexFlags.CASE_INSENSITIVE, RegexFlags.MULTILINE}) Regex one();
                    @GeneratedPattern(value="(?<name>a+)b", flags={RegexFlags.MULTILINE, RegexFlags.CASE_INSENSITIVE, RegexFlags.MULTILINE}) Regex two();
                    @GeneratedPattern("(?<name>a+)b") Regex sensitive();
                }
                """;
        final var second = """
                package reuse;
                import io.yupiik.regex.api.*;
                public interface Second {
                    @GeneratedPattern("(?<name>a+)b") Regex renamed();
                }
                """;
        try (final var compiled = Compiler.compile(
                Map.of("reuse.First", first, "reuse.Second", second), "--release", "17", "-Aregex.report=false")) {
            assertTrue(compiled.success(), compiled.errors());
            final var firstType = compiled.classLoader().loadClass("reuse.FirstImpl");
            final var secondType = compiled.classLoader().loadClass("reuse.SecondImpl");
            final var firstInstance = firstType.getField("INSTANCE").get(null);
            final var secondInstance = secondType.getField("INSTANCE").get(null);
            final var one = (Regex) firstType.getMethod("one").invoke(firstInstance);
            final var two = (Regex) firstType.getMethod("two").invoke(firstInstance);
            final var sensitive = (Regex) firstType.getMethod("sensitive").invoke(firstInstance);
            final var renamed = (Regex) secondType.getMethod("renamed").invoke(secondInstance);
            assertEquals(one.flags(), two.flags());
            assertEquals(one.namedGroups(), two.namedGroups());
            assertTrue(one.matches("AAB"));
            assertTrue(two.matches("AAB"));
            assertFalse(sensitive.matches("AAB"));
            assertFalse(renamed.matches("AAB"));
            for (final var regex : new Regex[] {one, two, sensitive, renamed}) {
                final var matcher = regex.matcher("aaab");
                assertTrue(matcher.matches());
                assertEquals("aaa", matcher.group("name"));
            }
        }
    }
}
