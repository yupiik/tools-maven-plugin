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
package io.yupiik.asciidoc.parser.inline;

import io.yupiik.asciidoc.parser.internal.TextScanner;

import java.util.BitSet;

/** Passthrough extraction precedes attribute substitution, including outside code spans. */
public final class InlineProtection {
    private InlineProtection() {
        // no state
    }

    public static BitSet attributeProtection(final String line, final TextScanner scanner) {
        if (scanner.getClass() == TextScanner.class && line.indexOf('+') < 0 && !line.contains("pass:")) {
            return null;
        }
        var protectedIndices = scanner.codeSpanPassthroughs(line);
        final var matcher = scanner.passthroughMatcher(line);
        // All requests move forwards. A failed search is remembered as length, not retried on each prefix.
        final boolean indexed = scanner.getClass() == TextScanner.class;
        int bracket = -1;
        int close = -1;
        int whitespace = -1;
        for (int i = 0; i < line.length(); i++) {
            if (protectedIndices != null && protectedIndices.get(i)) {
                continue;
            }
            int end = -1;
            if (line.charAt(i) == '+') {
                final var span = matcher.at(i, line.length());
                if (span != null) {
                    end = span.end();
                }
            } else if (line.startsWith("pass:", i) && !scanner.isEscaped(line, i) &&
                    (i == 0 || !scanner.isMacroNameChar(line.charAt(i - 1)))) {
                if (bracket < i + 5) {
                    bracket = line.indexOf('[', i + 5);
                    if (bracket < 0) {
                        bracket = line.length();
                    }
                }
                if (indexed && whitespace < i + 5) {
                    whitespace = i + 5;
                    while (whitespace < line.length() && !Character.isWhitespace(line.charAt(whitespace))) {
                        whitespace++;
                    }
                }
                if (bracket < line.length() && (indexed ? whitespace >= bracket :
                        !scanner.holdsWhitespace(line.substring(i + 5, bracket)))) {
                    if (!indexed || close < bracket + 1) {
                        close = scanner.nextUnescaped(line, ']', bracket + 1);
                        if (close < 0) {
                            close = line.length();
                        }
                    }
                    if (close < line.length()) {
                        // Inline pass attributes are deferred to their declared position in the plan.
                        // This also keeps counter evaluation renderer-owned and repeatable.
                        end = close + 1;
                    }
                }
            }
            if (end > i) {
                if (protectedIndices == null) {
                    protectedIndices = new BitSet(line.length());
                }
                protectedIndices.set(i, end);
                i = end - 1;
            }
        }
        return protectedIndices;
    }
}
