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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Checks that the invalid declarations and the unsupported constructs fail the build with a
 * message which points at the offending member.
 */
class DiagnosticsTest {
    private static Compiler.Result compile(final String members, final String... options) {
        return Compiler.compile(Map.of("com.acme.Broken", """
                package com.acme;

                import io.yupiik.regex.api.GeneratedPattern;
                import io.yupiik.regex.api.Regex;

                public interface Broken {
                %s
                }
                """.formatted(members)), options);
    }

    @Test
    void invalidPattern() {
        final var result = compile("    @GeneratedPattern(\"(abc\")\n    Regex invalid();");
        try (result) {
            assertFalse(result.success());
            assertTrue(result.errors().contains("Unclosed group"), result.errors());
        }
    }

    @Test
    void numericFlagsAreRejected() {
        final var result = compile("    @GeneratedPattern(value = \"abc\", flags = 2)\n    Regex numeric();");
        try (result) {
            assertFalse(result.success());
            assertTrue(result.errors().contains("incompatible types"), result.errors());
        }
    }

    @Test
    void unknownPropertyIsRejected() {
        final var result = compile("    @GeneratedPattern(\"\\\\p{NotAProperty}\")\n    Regex property();");
        try (result) {
            assertFalse(result.success());
            assertTrue(result.errors().contains("property"), result.errors());
        }
    }

    @Test
    void backReferenceToAnUnknownGroupIsRejected() {
        final var result = compile("    @GeneratedPattern(\"\\\\k<missing>\")\n    Regex backReference();");
        try (result) {
            assertFalse(result.success());
            assertTrue(result.errors().contains("missing"), result.errors());
        }
    }

    @Test
    void parametersAreRejected() {
        final var result = compile("    @GeneratedPattern(\"a\")\n    Regex withParameter(String value);");
        try (result) {
            assertFalse(result.success());
            assertTrue(result.errors().contains("requires Regex method()"), result.errors());
        }
    }

    @Test
    void unsupportedReturnTypeIsRejected() {
        final var result = compile("    @GeneratedPattern(\"a\")\n    String wrong();");
        try (result) {
            assertFalse(result.success());
            assertTrue(result.errors().contains("must return io.yupiik.regex.api.Regex or boolean"), result.errors());
        }
    }

    @Test
    void errorsPointAtThePattern() {
        final var result = compile("    @GeneratedPattern(\"a(b\")\n    Regex invalid();");
        try (result) {
            assertFalse(result.success());
            // the message contains the caret under the offending character
            assertTrue(result.errors().contains("near index"), result.errors());
            assertTrue(result.errors().contains("^"), result.errors());
        }
    }
}
