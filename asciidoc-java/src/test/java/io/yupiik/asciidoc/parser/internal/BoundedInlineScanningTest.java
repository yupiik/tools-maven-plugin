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
package io.yupiik.asciidoc.parser.internal;

import io.yupiik.asciidoc.parser.inline.InlineProtection;
import org.junit.jupiter.api.Test;

import java.util.BitSet;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BoundedInlineScanningTest {
    private final TextScanner scanner = new TextScanner();

    @Test
    void failedScansTerminateWithExactProtectionAtGrowingSizes() {
        for (final int size : new int[]{64, 256, 1024, 4096, 16384}) {
            assertNull(scanner.codeSpanPassthroughs("`plain` ".repeat(size) + "+"));
            for (final var token : List.of(" +a", " pass:x", " pass:[", "`+a` ")) {
                final var prefix = token.repeat(size);
                assertNull(InlineProtection.attributeProtection(prefix, scanner), token + size);
                final var protectedText = "++{name}++";
                final var line = protectedText + " " + prefix;
                final var expected = new BitSet();
                expected.set(0, protectedText.length());
                assertEquals(expected, InlineProtection.attributeProtection(line, scanner), token + size);
            }
        }
    }

    @Test
    void escapedRunsConstraintsAndFallbackWidthsKeepExactRanges() {
        assertEquals(new TextScanner.InlinePassthrough(0, 2, 4), scanner.passthroughMatcher("++++").at(0, 4));
        assertEquals(new TextScanner.InlinePassthrough(0, 2, 4), scanner.passthroughMatcher("+++++").at(0, 5));
        assertEquals(new TextScanner.InlinePassthrough(0, 3, 6), scanner.passthroughMatcher("++++++").at(0, 6));
        assertEquals(new TextScanner.InlinePassthrough(0, 2, 6), scanner.passthroughMatcher("+++x++").at(0, 6));
        for (final var line : List.of("+x+", "++x++", "+++x+++", "++++", "+++++", "++++++",
                "\\+++x+++", "\\\\++x++", "x+{a}+y", " +a +b", "++x+", "+++x++", "++ x ++",
                "`+++a`b+++`", "+x\\+y+", "+x+\u00e9", "+x\t+", "+x+\n")) {
            compareProbes(line);
        }
        final var random = new Random(846139);
        final var alphabet = "+ +a_\\`\t;:}\u00e9";
        for (int sample = 0; sample < 1000; sample++) {
            final var line = new StringBuilder();
            for (int i = 0; i < 32; i++) {
                line.append(alphabet.charAt(random.nextInt(alphabet.length())));
            }
            compareProbes(line.toString());
        }
    }

    @Test
    void boundedCodeContentUsesOriginalClosingContextAndDoesNotBorrowLaterSigns() {
        assertEquals(List.of(), scanner.passthroughs("`+x+z` ++tail++", 1, 4, null));
        assertEquals(List.of(), scanner.passthroughs("`++x` tail++", 1, 4, null));
        final var unit = "`+{name}+` ";
        final var line = unit.repeat(4096);
        for (int i = 0; i < line.length(); i += unit.length()) {
            assertEquals(List.of(new TextScanner.InlinePassthrough(i + 1, 1, i + 9)),
                    scanner.passthroughs(line, i + 1, i + 9, null));
        }
    }

    @Test
    void codePassAndExplicitSubstitutionsKeepTheirIndependentProtection() {
        final var line = "`+++a`{name}+++` pass:a[+{name}+] pass:c[{name}\\]still] +{name}+ {name}";
        final var bits = InlineProtection.attributeProtection(line, scanner);
        assertTrue(bits.get(line.indexOf("{name}")));
        // This is early-stage protection, not a reference processor AST assertion.
        // pass:a resolves later; see PassOriginCompatibilityTest's observable ordered-plan cases.
        assertTrue(bits.get(line.indexOf("{name}", line.indexOf("pass:a"))));
        assertTrue(bits.get(line.indexOf("{name}", line.indexOf("pass:c"))));
        assertTrue(bits.get(line.lastIndexOf("+{name}+") + 1));
        assertFalse(bits.get(line.lastIndexOf("{name}")));
        final var expected = new BitSet();
        expected.set(1, line.indexOf("+++", 4) + 3);
        assertEquals(expected, scanner.codeSpanPassthroughs(line));
    }

    @Test
    void scannerOverridesAreNotBypassed() {
        final var custom = new TextScanner() {
            @Override
            public InlinePassthrough passthroughAt(final String line, final int start, final int limit) {
                return null;
            }
        };
        assertNull(InlineProtection.attributeProtection("++{name}++ `+{name}+`", custom));
        final var constrained = new TextScanner() {
            @Override
            protected boolean opensPassthrough(final char previous) {
                return false;
            }
        };
        assertNull(InlineProtection.attributeProtection(" +{name}+", constrained));
        final var whitespace = new TextScanner() {
            @Override
            public boolean holdsWhitespace(final String text) {
                return true;
            }
        };
        assertNull(InlineProtection.attributeProtection("pass:c[{name}]", whitespace));
        final var codeHooks = new TextScanner() {
            @Override
            public InlinePassthrough openingPassthrough(final String line, final int backtick) {
                return null;
            }

            @Override
            public List<InlinePassthrough> passthroughs(final String line, final int from, final int to,
                                                       final InlinePassthrough opening) {
                return List.of();
            }
        };
        assertNull(codeHooks.codeSpanPassthroughs("`+{name}+`"));
    }

    private void compareProbes(final String line) {
        final var matcher = scanner.passthroughMatcher(line);
        for (int start = 0; start < line.length(); start++) {
            if (line.charAt(start) != '+') {
                continue;
            }
            for (int limit = start + 1; limit <= line.length(); limit++) {
                assertEquals(scanner.passthroughAt(line, start, limit), matcher.at(start, limit),
                        line + " at " + start + " before " + limit);
            }
        }
    }
}
