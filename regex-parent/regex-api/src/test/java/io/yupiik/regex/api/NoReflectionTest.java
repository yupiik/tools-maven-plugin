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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class NoReflectionTest {
    @Test
    void runtimeSourcesDoNotUseReflectionOrMethodHandleLookup() throws IOException {
        final var forbidden = List.of(
                "java.lang.reflect",
                "java.lang.invoke",
                "Class.forName(",
                ".getDeclaredMethod(",
                ".getMethod(",
                ".getDeclaredField(",
                ".getField(",
                ".getDeclaredConstructor(",
                ".getConstructor(");
        final var offenders = new ArrayList<String>();
        try (final var files = Files.walk(Path.of("src/main"))) {
            for (final var file :
                    files.filter(path -> path.toString().endsWith(".java")).toList()) {
                final var source = Files.readString(file);
                for (final var needle : forbidden) {
                    if (source.contains(needle)) {
                        offenders.add(file + ": " + needle);
                    }
                }
            }
        }
        assertTrue(offenders.isEmpty(), "Runtime reflection requires native-image configuration: " + offenders);
    }
}
