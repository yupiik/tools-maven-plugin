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
package io.yupiik.tools.minisite.stem;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Locks the Java search indexer's stemming against a shared corpus. The browser query stemmer
 * embedded in {@code minisite.js} must produce exactly the same stems (otherwise indexed terms
 * never match their queries); the JS side is verified by
 * {@code src/test/js/porter-stemmer-parity.js} against the same corpus file.
 */
class PorterStemmerTest {
    @TestFactory
    Stream<DynamicTest> corpus() throws IOException {
        final var stemmer = new PorterStemmer();
        final var tests = new ArrayList<DynamicTest>();
        try (final var in = PorterStemmerTest.class.getResourceAsStream("/stem-corpus.txt");
                final var reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.trim().isEmpty() || line.startsWith("#")) {
                    continue;
                }
                final var tab = line.indexOf('\t');
                final var word = line.substring(0, tab);
                final var expected = line.substring(tab + 1);
                tests.add(DynamicTest.dynamicTest(word, () -> assertEquals(expected, stemmer.stem(word))));
            }
        }
        return tests.stream();
    }
}