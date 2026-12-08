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
package io.yupiik.regex.api;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;

/**
 * Guards the design boundary: the runtime must never depend on {@code java.util.regex}, so a
 * compiled pattern is really independent of the JDK engine.
 */
class NoJavaUtilRegexTest {
    @Test
    void sourcesDoNotReferenceJavaUtilRegex() throws IOException {
        final var sources = Path.of("src/main");
        try (final var files = Files.walk(sources)) {
            final var offenders = new ArrayList<String>();
            files.filter(file -> file.toString().endsWith(".java")).forEach(file -> {
                try {
                    // a doc comment may name java.util.regex, the code must not use it
                    if (stripComments(Files.readString(file)).contains("java.util.regex")) {
                        offenders.add(file.toString());
                    }
                } catch (final IOException e) {
                    throw new IllegalStateException(e);
                }
            });
            assertTrue(offenders.isEmpty(), "These sources must not reference java.util.regex: " + offenders);
        }
    }

    @Test
    void compiledClassesDoNotLinkJavaUtilRegex() throws IOException {
        final var classes = Path.of("target/classes");
        assertTrue(Files.isDirectory(classes), "run the tests after the compilation");
        final var offenders = new ArrayList<String>();
        try (final var files = Files.walk(classes)) {
            files.filter(file -> file.toString().endsWith(".class")).forEach(file -> {
                try (final var input = Files.newInputStream(file)) {
                    if (containsConstant(input, "java/util/regex")) {
                        offenders.add(file.toString());
                    }
                } catch (final IOException e) {
                    throw new IllegalStateException(e);
                }
            });
        }
        assertTrue(offenders.isEmpty(), "These classes must not link java.util.regex: " + offenders);
    }

    private static String stripComments(final String source) {
        final var out = new StringBuilder(source.length());
        var inLineComment = false;
        var inBlockComment = false;
        var inString = false;
        for (var i = 0; i < source.length(); i++) {
            final var current = source.charAt(i);
            final var next = i + 1 < source.length() ? source.charAt(i + 1) : 0;
            if (inLineComment) {
                if (current == '\n') {
                    inLineComment = false;
                    out.append(current);
                }
                continue;
            }
            if (inBlockComment) {
                if (current == '*' && next == '/') {
                    inBlockComment = false;
                    i++;
                }
                continue;
            }
            if (!inString && current == '/' && next == '/') {
                inLineComment = true;
                i++;
                continue;
            }
            if (!inString && current == '/' && next == '*') {
                inBlockComment = true;
                i++;
                continue;
            }
            if (current == '"' && (i == 0 || source.charAt(i - 1) != '\\')) {
                inString = !inString;
            }
            out.append(current);
        }
        return out.toString();
    }

    private static boolean containsConstant(final InputStream input, final String expected) throws IOException {
        final var content = new String(input.readAllBytes(), StandardCharsets.ISO_8859_1);
        return content.contains(expected);
    }
}
