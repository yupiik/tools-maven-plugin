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
package io.yupiik.asciidoc.parser.preprocessor;

import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTimeout;

class AttributeReferenceScannerTest {
    private static final Pattern LEGACY_REFERENCE = Pattern.compile("\\{(?<name>[^ }]+)}");
    private final TextScanner scanner = new TextScanner();
    private final ParserSibling sibling = new ParserSibling(Map.of("global", "global value"), scanner);

    @Test
    void scannerPreservesLegacyCandidateRangesIncludingMalformedNames() {
        final var random = new Random(264280268);
        final var alphabet = "{} a\\b\t\n+-_";
        for (int sample = 0; sample < 2000; sample++) {
            final var value = new StringBuilder();
            for (int i = 0, length = random.nextInt(160); i < length; i++) {
                value.append(alphabet.charAt(random.nextInt(alphabet.length())));
            }
            final var text = value.toString();
            final var expected = new ArrayList<TextScanner.AttributeReference>();
            final var matcher = LEGACY_REFERENCE.matcher(text);
            while (matcher.find()) {
                expected.add(new TextScanner.AttributeReference(matcher.start(), matcher.end()));
            }
            final var actual = new ArrayList<TextScanner.AttributeReference>();
            int next = 0;
            TextScanner.AttributeReference reference;
            while ((reference = scanner.nextAttributeReference(text, next)) != null) {
                actual.add(reference);
                next = reference.end();
            }
            assertEquals(expected, actual, text);
        }
    }

    @Test
    void replacementsPreserveEscapesPassthroughsUnknownsAndSinglePassSemantics() {
        final var attributes = Map.of("a", "A", "nested", "{a}", "self", "${self}");
        assertEquals("A global value {unknown} {a} {self}",
                sibling.earlyAttributeReplacement("{a} {global} {unknown} {nested} {self}", attributes));
        assertEquals("\\{a} \\{a} \\{a} `+{a}+` A",
                sibling.earlyAttributeReplacement("\\{a} {a\\} \\{a\\} `+{a}+` {a}", attributes));
        assertEquals("{a} {a} {a} {bad name\\}",
                sibling.unescapeAttributeReferences("\\{a} {a\\} \\{a\\} {bad name\\}"));
        final var unchanged = "plain {unknown}";
        assertSame(unchanged, sibling.earlyAttributeReplacement(unchanged, attributes));
    }

    @Test
    void matcherExtensionHookStillSeesNamesAndAbsoluteOffsetsInOrder() {
        final var calls = new ArrayList<String>();
        final var custom = new ParserSibling(Map.of(), scanner) {
            @Override
            protected String escapedReferenceName(final String value, final Matcher matcher) {
                calls.add(matcher.start() + ":" + matcher.end() + ":" + matcher.group("name"));
                return super.escapedReferenceName(value, matcher);
            }
        };
        assertEquals("p A A", custom.earlyAttributeReplacement("p {a} {a}", Map.of("a", "A")));
        assertEquals(List.of("2:5:a", "6:9:a"), calls);
    }

    @Test
    void unterminatedBraceRunsAreBoundedRatherThanRegexBacktracking() {
        final var text = "{".repeat(100_000) + "x";
        assertTimeout(Duration.ofSeconds(5), () -> {
            assertNull(scanner.nextAttributeReference(text, 0));
            assertSame(text, sibling.earlyAttributeReplacement(text, Map.of()));
            final var escaped = "\\" + text;
            assertSame(escaped, sibling.unescapeAttributeReferences(escaped));
        });
    }
}
