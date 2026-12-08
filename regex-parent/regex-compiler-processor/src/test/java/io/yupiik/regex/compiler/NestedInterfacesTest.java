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
import org.junit.jupiter.api.Test;

class NestedInterfacesTest {
    @Test
    void accessibleMembersIncludingDeeplyNestedInterfaces() throws Exception {
        try (final var result = Compiler.compile(Map.of("nested.Outer", """
                package nested;
                import io.yupiik.regex.api.GeneratedPattern;
                import io.yupiik.regex.api.Regex;
                public class Outer<T> {
                    public interface Public {
                        Public INSTANCE = Outer_PublicImpl.INSTANCE;
                        @GeneratedPattern("abc") Regex word();
                        @GeneratedPattern("abc") boolean accepts(String input);
                    }
                    protected interface Protected { @GeneratedPattern("abc") Regex word(); }
                    interface Package { @GeneratedPattern("abc") Regex word(); }
                    public class Inner {
                        public interface Deep { @GeneratedPattern("abc") Regex word(); }
                    }
                }
                class Other {
                    interface Public { @GeneratedPattern("xyz") Regex word(); }
                }
                """))) {
            assertTrue(result.success(), result.errors());
            assertEquals(5, result.sources().size());
            for (final var member : new String[] {"Public", "Protected", "Package", "Inner_Deep"}) {
                final var implementation = "nested.Outer_" + member + "Impl";
                final var instance = result.classLoader()
                        .loadClass(implementation)
                        .getField("INSTANCE")
                        .get(null);
                final var regex = (Regex) instance.getClass().getMethod("word").invoke(instance);
                assertTrue(regex.matches("abc"));
                assertFalse(regex.matches("xyz"));
                final var contract = result.classLoader().loadClass("nested.Outer$" + member.replace('_', '$'));
                assertTrue(contract.isInstance(instance));
            }
            final var publicInstance = result.classLoader()
                    .loadClass("nested.Outer_PublicImpl")
                    .getField("INSTANCE")
                    .get(null);
            assertEquals(
                    Boolean.TRUE,
                    publicInstance.getClass().getMethod("accepts", String.class).invoke(publicInstance, "abc"));
            final var other = result.classLoader()
                    .loadClass("nested.Other_PublicImpl")
                    .getField("INSTANCE")
                    .get(null);
            assertTrue(((Regex) other.getClass().getMethod("word").invoke(other)).matches("xyz"));
        }
    }

    @Test
    void unnamedPackageAndCustomSuffix() throws Exception {
        try (final var result = Compiler.compile(Map.of("Container", """
                import io.yupiik.regex.api.GeneratedPattern;
                public class Container {
                    public interface Patterns {
                        @GeneratedPattern("a+") boolean accepts(CharSequence input);
                    }
                }
                """), "-Aregex.implSuffix=Compiled")) {
            assertTrue(result.success(), result.errors());
            final var implementation = result.classLoader().loadClass("Container_PatternsCompiled");
            final var instance = implementation.getField("INSTANCE").get(null);
            assertEquals(
                    Boolean.TRUE,
                    implementation.getMethod("accepts", CharSequence.class).invoke(instance, "aaa"));
            assertEquals(
                    Boolean.FALSE,
                    implementation.getMethod("accepts", CharSequence.class).invoke(instance, "bbb"));
        }
    }

    @Test
    void privateMembersAndPrivateEnclosingTypesAreRejected() {
        for (final var member : new String[] {
            "private interface Patterns { @GeneratedPattern(\"a\") Regex word(); }",
            "private static class Hidden { public interface Patterns { @GeneratedPattern(\"a\") Regex word(); } }"
        }) {
            try (final var result = Compiler.compile(Map.of("nested.PrivateOuter", """
                    package nested;
                    import io.yupiik.regex.api.GeneratedPattern;
                    import io.yupiik.regex.api.Regex;
                    public class PrivateOuter { %s }
                    """.formatted(member)))) {
                assertFalse(result.success());
                assertTrue(result.errors().contains("accessible from its package"), result.errors());
                assertTrue(result.sources().isEmpty());
            }
        }
    }

    @Test
    void genericMemberInterfacesRemainRejected() {
        try (final var result = Compiler.compile(Map.of("nested.GenericOuter", """
                package nested;
                import io.yupiik.regex.api.GeneratedPattern;
                import io.yupiik.regex.api.Regex;
                public class GenericOuter {
                    public interface Patterns<T> { @GeneratedPattern("a") Regex word(); }
                }
                """))) {
            assertFalse(result.success());
            assertTrue(result.errors().contains("non-generic"), result.errors());
        }
    }
}
