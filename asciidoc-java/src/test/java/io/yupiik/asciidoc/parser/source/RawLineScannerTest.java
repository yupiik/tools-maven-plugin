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
package io.yupiik.asciidoc.parser.source;

import io.yupiik.asciidoc.parser.internal.TextScanner;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RawLineScannerTest {
    private final TextScanner scanner = new TextScanner();

    @Test
    void titleRecognitionUsesRawColumnOneAndNotAnOrderedListMarker() {
        for (final var line : List.of(".pom.xml", ".gitignore", ".A title", ".{title}")) {
            assertTrue(scanner.isBlockTitle(line), line);
        }
        for (final var line : List.of("", ".", "..", "...", ". item", ".\titem", " .title", "\t.title", "\u3000.title")) {
            assertFalse(scanner.isBlockTitle(line), line);
        }
    }

    @Test
    void singleAttributeListIsNotAnAnchorLinkOrAdjacentInlineMarkup() {
        for (final var line : List.of("[]", "[a]", "[source,xml,role=primary]", "[.role]", "[#id]",
                "[role=\"a]b\"]", "[title='[nested]']", "[title=a\\]b]", "[source]\t ")) {
            assertTrue(scanner.isBlockAttributeLine(line), line);
        }
        for (final var line : List.of("", "[", "[[id]]", "[[id,reference]]", "[[[ref]]]", "[a]b[c]",
                "[a][b]", "[label](url)", "link:target[label]", " [source]", "\u3000[source]",
                "[source]\u3000", "[title=\"unclosed]", "[unclosed", "[nested[list]]")) {
            assertFalse(scanner.isBlockAttributeLine(line), line);
        }
    }
}
