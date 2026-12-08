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
package io.yupiik.asciidoc.parser.performanceresolver;

import io.yupiik.asciidoc.parser.internal.LocalContextResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_16;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaterializedIncludeLinesTest {
    @Test
    void lineBoundariesAndEncodingsMatchBufferedReading(@TempDir final Path directory) throws Exception {
        final var resolver = new LocalContextResolver(directory);
        final var inputs = List.of("", "\n", "\r", "\r\n", "first\r\nsecond\rthird\nfourth\n\n",
                "café\u0085after\u2028text", "a".repeat(20000) + "\r\n" + "b".repeat(20000));
        for (final Charset charset : List.of(UTF_8, UTF_16, ISO_8859_1)) {
            for (int i = 0; i < inputs.size(); i++) {
                final var file = directory.resolve("input-" + charset.name() + '-' + i + ".adoc");
                // ISO-8859-1 intentionally exercises its actual encoded replacement spelling.
                Files.write(file, inputs.get(i).getBytes(charset));
                final var expected = new ArrayList<String>();
                try (final var reader = Files.newBufferedReader(file, charset)) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        expected.add(line);
                    }
                }
                final var result = resolver.resolve(null, file.getFileName().toString(), charset).orElseThrow();
                assertEquals(file, result.path());
                assertEquals(expected, result.content());
                result.content().add("caller mutation");
                assertEquals(expected, resolver.resolve(null, file.getFileName().toString(), charset).orElseThrow().content());
            }
        }
    }

    @Test
    void currentFileContentAndRelativeRootsStayIndependent(@TempDir final Path directory) throws Exception {
        final var child = Files.createDirectories(directory.resolve("child"));
        final var file = child.resolve("part.adoc");
        Files.writeString(file, "first\n");
        final var resolver = new LocalContextResolver(directory);
        final var first = resolver.resolve(child.resolve("root.adoc"), "part.adoc", null).orElseThrow();
        Files.writeString(file, "second\n");
        final var second = resolver.resolve(null, file.toString(), null).orElseThrow();
        assertEquals(List.of("first"), first.content());
        assertEquals(List.of("second"), second.content());
        assertNotSame(first.content(), second.content());
        assertTrue(resolver.resolve(null, "missing.adoc", null).isEmpty());
    }

    @Test
    void malformedEncodingKeepsUncheckedIoFailure(@TempDir final Path directory) throws Exception {
        Files.write(directory.resolve("invalid.adoc"), new byte[]{(byte) 0xc3, (byte) 0x28});
        assertThrows(UncheckedIOException.class,
                () -> new LocalContextResolver(directory).resolve(null, "invalid.adoc", UTF_8));
    }
}
