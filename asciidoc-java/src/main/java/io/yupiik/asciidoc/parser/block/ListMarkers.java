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
package io.yupiik.asciidoc.parser.block;

/** Start-anchored list probes. Each inspects the marker only, never retries the line's suffix. */
public final class ListMarkers {
    private ListMarkers() {
        // no state
    }

    public record Match(String prefix, String marker) {
    }

    /** Ruby's Unicode unordered marker is exactly U+2022, not a punctuation category or a depth run. */
    public static Match unicodeUnordered(final String line) {
        return line.length() > 2 && line.charAt(0) == '\u2022' && !line.substring(2).isBlank() &&
                (line.charAt(1) == ' ' || line.charAt(1) == '\t') ? new Match("", "\u2022") : null;
    }

    /** List-looking physical lines cannot interrupt an already open ordinary paragraph. */
    public static boolean startsList(final String line) {
        final var dash = unordered(line, '-');
        return unordered(line, '*') != null || dash != null && dash.marker().length() == 1 ||
                unicodeUnordered(line) != null || ordered(line) != null || description(line) != null;
    }

    public static Match unordered(final String line) {
        final var unicode = unicodeUnordered(line);
        if (unicode != null) {
            return unicode;
        }
        final var star = unordered(line, '*');
        return star == null ? unordered(line, '-') : star;
    }

    public static Match unordered(final String line, final char marker) {
        int end = 0;
        while (end < line.length() && line.charAt(end) == marker) {
            end++;
        }
        return end > 0 && end + 1 < line.length() && line.charAt(end) == ' ' && !line.substring(end + 1).isBlank() ?
                new Match("", line.substring(0, end)) : null;
    }

    public static Match ordered(final String line) {
        int end = 0;
        boolean digits = true;
        boolean roman = true;
        while (end < line.length()) {
            final char c = line.charAt(end);
            if (!(c >= '0' && c <= '9' || c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z')) {
                break;
            }
            digits &= c >= '0' && c <= '9';
            roman &= c == 'i' || c == 'v' || c == 'x' || c == 'I' || c == 'V' || c == 'X';
            end++;
            if (end > 1 && !digits && !roman) {
                return null;
            }
        }
        final int prefixEnd = end;
        if (end < line.length() && line.charAt(end) == ')') {
            end++;
        } else {
            while (end < line.length() && line.charAt(end) == '.') {
                end++;
            }
        }
        return end > prefixEnd && end + 1 < line.length() && line.charAt(end) == ' ' && !line.substring(end + 1).isBlank() ?
                new Match(line.substring(0, prefixEnd), line.substring(prefixEnd, end)) : null;
    }

    public record Description(String name, String marker, String content) {
    }

    /** Keep the rightmost delimiter run, including the colon depth, in a single forward walk. */
    public static Description description(final String line) {
        if (line.startsWith("::")) {
            return null;
        }
        int marker = -1;
        int width = 0;
        int next = 0;
        while (next < line.length()) {
            final int colon = line.indexOf("::", next);
            final int semicolon = line.indexOf(";;", next);
            final int start = colon < 0 ? semicolon : semicolon < 0 ? colon : Math.min(colon, semicolon);
            if (start < 0) {
                break;
            }
            final char c = line.charAt(start);
            int end = start + 2;
            while (end < line.length() && line.charAt(end) == c) {
                end++;
            }
            width = Math.min(end - start, c == ':' ? 4 : 2);
            marker = end - width;
            next = end;
        }
        return marker < 0 ? null : new Description(line.substring(0, marker), line.substring(marker, marker + width), line.substring(marker + width));
    }

    public static String style(final String prefix, final String delimiter) {
        if (")".equals(delimiter)) {
            if (roman(prefix, false)) {
                return "lowerroman";
            }
            if (roman(prefix, true)) {
                return "upperroman";
            }
            return prefix.isEmpty() ? null : "arabic";
        }
        if (prefix.isEmpty()) {
            return switch (delimiter) {
                case ".." -> "loweralpha";
                case "..." -> "lowerroman";
                case "...." -> "upperalpha";
                case "....." -> "upperroman";
                default -> null;
            };
        }
        if (prefix.length() == 1) {
            final char c = prefix.charAt(0);
            if (c >= 'a' && c <= 'z') {
                return "loweralpha";
            }
            if (c >= 'A' && c <= 'Z') {
                return "upperalpha";
            }
        }
        return "arabic";
    }

    private static boolean roman(final String prefix, final boolean upper) {
        if (prefix.isEmpty()) {
            return false;
        }
        for (int i = 0; i < prefix.length(); i++) {
            final char c = prefix.charAt(i);
            if (upper ? c != 'I' && c != 'V' && c != 'X' : c != 'i' && c != 'v' && c != 'x') {
                return false;
            }
        }
        return true;
    }
}
