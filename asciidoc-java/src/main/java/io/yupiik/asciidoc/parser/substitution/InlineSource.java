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
package io.yupiik.asciidoc.parser.substitution;

import io.yupiik.asciidoc.parser.internal.TextScanner;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/** Text and original opaque ranges that survive in it; zero signs denotes a typed source slot. */
public record InlineSource(String text, List<OpaqueRange> opaqueRanges) {
    /** Internal leaf metadata, never emitted as an HTML attribute or inserted into source text. */
    public static final String OPAQUE_SIGNS = "yupiik-internal-pass-origin-signs";
    public static final String QUOTED_CODE = "yupiik-internal-pass-quoted-code";

    public InlineSource {
        opaqueRanges = List.copyOf(opaqueRanges);
        int end = 0;
        for (final var range : opaqueRanges) {
            if (range.start() < end || range.end() > text.length()) {
                throw new IllegalArgumentException("Unordered or out-of-bounds opaque range");
            }
            for (int i = 0; i < range.signs(); i++) {
                if (text.charAt(range.start() + i) != '+' || text.charAt(range.end() - i - 1) != '+') {
                    throw new IllegalArgumentException("Opaque range lost its delimiters");
                }
            }
            end = range.end();
        }
    }

    public record OpaqueRange(int start, int end, int signs) {
        public OpaqueRange {
            if (start < 0 || signs < 0 || signs > 3 || end < start || end - start < 2 * signs) {
                throw new IllegalArgumentException("Invalid opaque range");
            }
        }
    }

    public static InlineSource literal(final String text) {
        return new InlineSource(text, List.of());
    }

    /** Called once on original input, never on a stage's generated output. */
    public static InlineSource extract(final String text, final TextScanner scanner) {
        final var ranges = new ArrayList<OpaqueRange>();
        final var matcher = scanner.passthroughMatcher(text);
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) != '+') {
                continue;
            }
            final var span = matcher.at(i, text.length());
            if (span != null) {
                ranges.add(new OpaqueRange(i, span.end(), span.signs()));
                i = span.end() - 1;
            }
        }
        return new InlineSource(text, ranges);
    }

    /** Project by known source offsets, not a search for the substring's contents. */
    public InlineSource slice(final int from, final int to) {
        final var ranges = new ArrayList<OpaqueRange>();
        int low = 0;
        int high = opaqueRanges.size();
        while (low < high) {
            final int middle = (low + high) >>> 1;
            if (opaqueRanges.get(middle).end() <= from && opaqueRanges.get(middle).start() < from) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        for (int i = low; i < opaqueRanges.size(); i++) {
            final var range = opaqueRanges.get(i);
            if (range.start() > to || range.start() == to && range.end() > to) {
                break;
            }
            if (range.start() < from || range.end() > to) {
                throw new IllegalArgumentException("Cannot split an opaque range");
            }
            ranges.add(new OpaqueRange(range.start() - from, range.end() - from, range.signs()));
        }
        return new InlineSource(text.substring(from, to), ranges);
    }

    /**
     * Accepted prefix. Zero-width edges at its boundaries belong to the enclosing grammar:
     * Session emits the leading edge before dispatch and the trailing edge after consumption.
     * Nonempty intervals still pass through the strict whole-range projector.
     */
    public InlineSource matchPrefix(final int to) {
        final var projected = slice(0, to);
        return new InlineSource(projected.text(), projected.opaqueRanges().stream()
                .filter(range -> range.start() != range.end() || range.start() != 0 && range.start() != to)
                .toList());
    }

    /** Project characters selected by a lexical producer, retaining only whole opaque ranges. */
    public InlineSource project(final List<Integer> offsets) {
        return selection(offsets).source();
    }

    /** Lexical projection and original range ordinals, produced in the same traversal. */
    public record Selection(InlineSource source, List<Integer> ordinals) {
        public Selection {
            ordinals = List.copyOf(ordinals);
        }
    }

    public Selection selection(final List<Integer> offsets) {
        final var ordinals = new ArrayList<Integer>();
        final var value = new StringBuilder(offsets.size());
        final var ranges = new ArrayList<OpaqueRange>();
        int previous = -1;
        int rangeIndex = 0;
        for (int i = 0; i < offsets.size(); i++) {
            final int offset = offsets.get(i);
            if (offset <= previous || offset >= text.length()) {
                throw new IllegalArgumentException("Unordered or out-of-bounds lexical offset");
            }
            while (rangeIndex < opaqueRanges.size() && opaqueRanges.get(rangeIndex).end() <= offset &&
                    opaqueRanges.get(rangeIndex).start() < offset) {
                rangeIndex++;
            }
            while (rangeIndex < opaqueRanges.size() && opaqueRanges.get(rangeIndex).start() == offset &&
                    opaqueRanges.get(rangeIndex).end() == offset) {
                ordinals.add(rangeIndex);
                ranges.add(new OpaqueRange(value.length(), value.length(), 0));
                rangeIndex++;
            }
            if (rangeIndex < opaqueRanges.size()) {
                final var range = opaqueRanges.get(rangeIndex);
                if (offset >= range.start()) {
                    final int length = range.end() - range.start();
                    if (offset != range.start() || i + length > offsets.size()) {
                        throw new IllegalArgumentException("Cannot split an opaque range");
                    }
                    for (int j = 0; j < length; j++) {
                        if (offsets.get(i + j) != offset + j) {
                            throw new IllegalArgumentException("Cannot split an opaque range");
                        }
                    }
                    ordinals.add(rangeIndex);
                ranges.add(new OpaqueRange(value.length(), value.length() + length, range.signs()));
                    value.append(text, range.start(), range.end());
                    previous = range.end() - 1;
                    i += length - 1;
                    rangeIndex++;
                    continue;
                }
            }
            value.append(text.charAt(offset));
            previous = offset;
        }
        if (!offsets.isEmpty()) {
            final int end = offsets.get(offsets.size() - 1) + 1;
            while (rangeIndex < opaqueRanges.size() && opaqueRanges.get(rangeIndex).start() == end &&
                    opaqueRanges.get(rangeIndex).end() == end) {
                ordinals.add(rangeIndex);
                ranges.add(new OpaqueRange(value.length(), value.length(), 0));
                rangeIndex++;
            }
        }
        return new Selection(new InlineSource(value.toString(), ranges), ordinals);
    }

    /** Rebase retained ranges as each non-opaque chunk changes length. No output is rescanned. */
    public InlineSource mapOutside(final UnaryOperator<String> transform) {
        if (opaqueRanges.isEmpty()) {
            return literal(transform.apply(text));
        }
        final var out = new StringBuilder(text.length());
        final var ranges = new ArrayList<OpaqueRange>(opaqueRanges.size());
        int copied = 0;
        for (final var range : opaqueRanges) {
            out.append(transform.apply(text.substring(copied, range.start())));
            final int start = out.length();
            out.append(text, range.start(), range.end());
            ranges.add(new OpaqueRange(start, out.length(), range.signs()));
            copied = range.end();
        }
        out.append(transform.apply(text.substring(copied)));
        return new InlineSource(out.toString(), ranges);
    }

    public String restore() {
        final var out = new StringBuilder(text.length());
        int copied = 0;
        for (final var range : opaqueRanges) {
            out.append(text, copied, range.start());
            final var content = text.substring(range.start() + range.signs(), range.end() - range.signs());
            out.append(range.signs() == 0 || range.signs() == 3 ? content : InlineSubstitutionPlan.specialCharacters(content));
            copied = range.end();
        }
        return out.append(text, copied, text.length()).toString();
    }
}
