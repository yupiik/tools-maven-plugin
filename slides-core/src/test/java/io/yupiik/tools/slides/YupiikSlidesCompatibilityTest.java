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
package io.yupiik.tools.slides;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YupiikSlidesCompatibilityTest {
    @Test
    void titlePreambleSectionsAndIncludes(final @TempDir Path directory) throws IOException {
        final var source = directory.resolve("deck.adoc");
        final var output = directory.resolve("site/deck.html");
        Files.writeString(directory.resolve("example.adoc"), """
                [source,java]
                ----
                int answer = 42;
                ----
                """);
        Files.writeString(source, """
                = A parser deck
                Jane Doe

                A unique preamble.

                == First slide

                * First point
                * Second point

                == Code slide

                include::example.adoc[]
                """);
        try (final var renderer = new YupiikSlidesRenderer()) {
            renderer.render(new SlidesRenderer.Rendering(source, output, directory, directory,
                    output.getParent(), null, "bespoke", Map.of()));
        }
        final var html = Files.readString(output);
        assertTrue(html.contains("<section class=\"title\""), html);
        assertTrue(html.contains("<h1>A parser deck</h1>"), html);
        assertTrue(html.contains("A unique preamble."), html);
        assertEquals(html.indexOf("A unique preamble."), html.lastIndexOf("A unique preamble."));
        assertTrue(html.contains("First slide"), html);
        assertTrue(html.contains("Code slide"), html);
        assertTrue(html.contains("int answer = 42;"), html);
        assertTrue(html.contains("span class=\"primary\""), html);
        assertFalse(html.contains("include::"), html);
    }
}
