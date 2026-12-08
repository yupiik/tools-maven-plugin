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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.yupiik.regex.api.Regex;
import io.yupiik.regex.api.RegexFlags;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FlagsTest {
    @Test
    void enumFlagsControlMatchingAndExposeImmutableDeclaredMetadata() throws Exception {
        try (final var result = Compiler.compile(Map.of("flags.Patterns", """
                package flags;
                import io.yupiik.regex.api.GeneratedPattern;
                import io.yupiik.regex.api.Regex;
                import io.yupiik.regex.api.RegexFlags;
                public interface Patterns {
                    @GeneratedPattern("abc") Regex defaults();
                    @GeneratedPattern(value = "abc", flags = RegexFlags.CASE_INSENSITIVE) Regex single();
                    @GeneratedPattern(value = "a.c", flags = {RegexFlags.CASE_INSENSITIVE, RegexFlags.DOTALL})
                    Regex combined();
                    @GeneratedPattern(value = "abc", flags = {RegexFlags.CASE_INSENSITIVE, RegexFlags.CASE_INSENSITIVE})
                    Regex duplicate();
                    @GeneratedPattern(value = "(?i)k", flags = RegexFlags.UNICODE_CHARACTER_CLASS) Regex unicode();
                }
                """))) {
            assertTrue(result.success(), result.errors());
            final var instance = result.classLoader()
                    .loadClass("flags.PatternsImpl")
                    .getField("INSTANCE")
                    .get(null);
            final var defaults = pattern(instance, "defaults");
            assertEquals(Set.of(), defaults.flags());
            assertTrue(defaults.matches("abc"));
            final var single = pattern(instance, "single");
            assertEquals(Set.of(RegexFlags.CASE_INSENSITIVE), single.flags());
            assertTrue(single.matches("ABC"));
            final var combined = pattern(instance, "combined");
            assertEquals(Set.of(RegexFlags.CASE_INSENSITIVE, RegexFlags.DOTALL), combined.flags());
            assertTrue(combined.matches("A\nC"));
            assertThrows(
                    UnsupportedOperationException.class, () -> combined.flags().add(RegexFlags.MULTILINE));
            final var duplicate = pattern(instance, "duplicate");
            assertEquals(single.flags(), duplicate.flags());
            assertTrue(duplicate.matches("ABC"));
            final var unicode = pattern(instance, "unicode");
            assertEquals(Set.of(RegexFlags.UNICODE_CHARACTER_CLASS), unicode.flags());
            assertTrue(unicode.matches("\u212a"), "Unicode character classes imply Unicode case folding");
        }
    }

    private Regex pattern(final Object instance, final String name) throws ReflectiveOperationException {
        return (Regex) instance.getClass().getMethod(name).invoke(instance);
    }
}
