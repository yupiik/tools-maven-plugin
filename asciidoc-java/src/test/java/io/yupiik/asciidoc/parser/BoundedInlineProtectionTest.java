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
package io.yupiik.asciidoc.parser;

import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BoundedInlineProtectionTest {
    @Test
    void failedCandidatesKeepLiteralCountsAndStillReplaceUnprotectedAttributes() {
        final var sibling = new ParserSibling(Map.of("name", "VALUE"), new TextScanner());
        for (final int size : new int[]{64, 256, 1024, 4096}) {
            for (final var token : List.of(" +a", " pass:x", " pass:[", "`+a` ")) {
                final var failed = token.repeat(size);
                assertEquals("++{name}++ " + failed + " VALUE",
                        sibling.earlyAttributeReplacement("++{name}++ " + failed + " {name}", Map.of()));
            }
        }
    }

    @Test
    void fullParserKeepsUnmatchedTextExactlyAtGrowingSizes() {
        final var parser = new Parser();
        for (final int size : new int[]{64, 256, 1024}) {
            for (final var token : List.of(" +a", " pass:x", " pass:[")) {
                final var source = "Text" + token.repeat(size) + " end.";
                assertEquals(List.of(new Text(List.of(), source, Map.of())),
                        parser.parseBody(source, new Parser.ParserContext(null)).children());
            }
        }
    }

    @Test
    void substitutionsAndEscapesStayObservableAfterFailedMacroPrefixes() {
        final var sibling = new ParserSibling(Map.of("name", "VALUE"), new TextScanner());
        final var prefix = " pass:x".repeat(256) + " ";
        // Explicit pass contents wait for their ordered plan, including the attributes family.
        // End-to-end Ruby observations are asserted by PassOriginCompatibilityTest.
        assertEquals(prefix + "pass:c[{name}\\]still] pass:a[+{name}+] `+{name}+` \\+VALUE+ VALUE",
                sibling.earlyAttributeReplacement(prefix +
                        "pass:c[{name}\\]still] pass:a[+{name}+] `+{name}+` \\+{name}+ {name}", Map.of()));
    }
}
