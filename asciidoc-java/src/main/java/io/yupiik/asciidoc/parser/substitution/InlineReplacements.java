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

import io.yupiik.regex.api.GeneratedPattern;
import io.yupiik.regex.api.Regex;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static java.util.stream.Collectors.joining;

/** Normal text replacements, after quote recognition and outside extracted passthrough content. */
public final class InlineReplacements {
    private static final Regex CHARACTER_REFERENCE = InlineReplacements_PatternsImpl.INSTANCE.characterReference();

    // Package accessibility is required by the generated top-level implementation.
    interface Patterns {
        @GeneratedPattern("&amp;((?:[A-Za-z][A-Za-z0-9]*|#[0-9]+|#x[0-9A-Fa-f]+);)")
        Regex characterReference();

        @GeneratedPattern("\\\\?\\(C\\)")
        Regex copyright();

        @GeneratedPattern("\\\\?\\(R\\)")
        Regex registered();

        @GeneratedPattern("\\\\?\\(TM\\)")
        Regex trademark();

        @GeneratedPattern("(?: |\\n|^|\\\\)--(?: |\\n|$)")
        Regex spacedDash();

        @GeneratedPattern("(?U)(?<=\\w)\\\\?--(?=\\w)")
        Regex wordDash();

        @GeneratedPattern("\\\\?\\.\\.\\.")
        Regex ellipsis();

        @GeneratedPattern("\\\\?`'")
        Regex closingQuote();

        @GeneratedPattern("(?<=[\\p{L}\\p{N}])\\\\?'(?=\\p{L})")
        Regex apostrophe();

        @GeneratedPattern("\\\\?->")
        Regex rightArrow();

        @GeneratedPattern("\\\\?=>")
        Regex rightDoubleArrow();

        @GeneratedPattern("\\\\?<-")
        Regex leftArrow();

        @GeneratedPattern("\\\\?<=")
        Regex leftDoubleArrow();

        @GeneratedPattern("\\\\?-&gt;")
        Regex encodedRightArrow();

        @GeneratedPattern("\\\\?=&gt;")
        Regex encodedRightDoubleArrow();

        @GeneratedPattern("\\\\?&lt;-")
        Regex encodedLeftArrow();

        @GeneratedPattern("\\\\?&lt;=")
        Regex encodedLeftDoubleArrow();

        @GeneratedPattern("(?: |\\n|\\\\)--(?: |\\n)")
        Regex innerDash();

        @GeneratedPattern("(?: |\\n|\\\\)--(?: |\\n|$)")
        Regex endDash();

        @GeneratedPattern("(?: |\\n|^|\\\\)--(?: |\\n)")
        Regex startDash();
    }

    /** HTML character-reference replacement; leaves the reference encoded, never decodes markup. */
    public static String characterReferences(final String source) {
        return CHARACTER_REFERENCE.matcher(source).replaceAll("&$1");
    }

    // Fixed-size patterns and a fixed number of forward passes: no search over each remaining suffix.
    // Order and the otherwise invisible thin/zero-width spaces are observable in Ruby 2.0.26 output.
    private static final List<Replacement> REPLACEMENTS = List.of(
            new Replacement(InlineReplacements_PatternsImpl.INSTANCE.copyright(), "(C)", "\u00a9"),
            new Replacement(InlineReplacements_PatternsImpl.INSTANCE.registered(), "(R)", "\u00ae"),
            new Replacement(InlineReplacements_PatternsImpl.INSTANCE.trademark(), "(TM)", "\u2122"),
            new Replacement(InlineReplacements_PatternsImpl.INSTANCE.spacedDash(), "--", "\u2009\u2014\u2009"),
            new Replacement(InlineReplacements_PatternsImpl.INSTANCE.wordDash(), "--", "\u2014\u200b"),
            new Replacement(InlineReplacements_PatternsImpl.INSTANCE.ellipsis(), "...", "\u2026\u200b"),
            new Replacement(InlineReplacements_PatternsImpl.INSTANCE.closingQuote(), "`'", "\u2019"),
            new Replacement(InlineReplacements_PatternsImpl.INSTANCE.apostrophe(), "'", "\u2019"),
            new Replacement(InlineReplacements_PatternsImpl.INSTANCE.rightArrow(), "->", "\u2192"),
            new Replacement(InlineReplacements_PatternsImpl.INSTANCE.rightDoubleArrow(), "=>", "\u21d2"),
            new Replacement(InlineReplacements_PatternsImpl.INSTANCE.leftArrow(), "<-", "\u2190"),
            new Replacement(InlineReplacements_PatternsImpl.INSTANCE.leftDoubleArrow(), "<=", "\u21d0"));

    // Ruby replacements match arrows only after specialcharacters has encoded their angle.
    private static final List<Replacement> PASS_REPLACEMENTS = Stream.concat(
            REPLACEMENTS.subList(0, 8).stream(), Stream.of(
                    new Replacement(InlineReplacements_PatternsImpl.INSTANCE.encodedRightArrow(), "-&gt;", "\u2192"),
                    new Replacement(InlineReplacements_PatternsImpl.INSTANCE.encodedRightDoubleArrow(), "=&gt;", "\u21d2"),
                    new Replacement(InlineReplacements_PatternsImpl.INSTANCE.encodedLeftArrow(), "&lt;-", "\u2190"),
                    new Replacement(InlineReplacements_PatternsImpl.INSTANCE.encodedLeftDoubleArrow(), "&lt;=", "\u21d0")))
            .map(it -> new Replacement(it.pattern(), it.literal(), it.value().codePoints()
                    .mapToObj(cp -> "&#" + cp + ";").collect(joining())))
            .toList();

    public static String applyPassthrough(final String value) {
        return apply(value, PASS_REPLACEMENTS);
    }

    private static final List<Regex> DASH_BOUNDARIES = List.of(
            InlineReplacements_PatternsImpl.INSTANCE.innerDash(),
            InlineReplacements_PatternsImpl.INSTANCE.endDash(),
            InlineReplacements_PatternsImpl.INSTANCE.startDash(),
            REPLACEMENTS.get(3).pattern());

    /** Encode only generated replacement characters, never previously escaped source or markup. */
    public static String applyEncoded(final String value, final boolean start, final boolean end,
                                      final UnaryOperator<String> encode) {
        final var rules = new ArrayList<Replacement>(PASS_REPLACEMENTS.size());
        for (int i = 0; i < PASS_REPLACEMENTS.size(); i++) {
            final var rule = PASS_REPLACEMENTS.get(i);
            rules.add(new Replacement(i == 3 ? DASH_BOUNDARIES.get((start ? 2 : 0) + (end ? 1 : 0)) : rule.pattern(),
                    rule.literal(), encode.apply(REPLACEMENTS.get(i).value())));
        }
        return apply(value, rules);
    }

    private InlineReplacements() {
        // no state
    }

    public static String apply(final String value) {
        return apply(value, REPLACEMENTS);
    }

    /** Replacement input with physical LF identities; generated characters have origin -1. */
    public record Staged(String text, List<Integer> origins) {
        public Staged {
            origins = SparseOrigins.copyOf(origins);
            if (text.length() != origins.size()) {
                throw new IllegalArgumentException("One origin is required per character");
            }
        }
    }

    /** Quote-generated edges are not string anchors. Preserve surviving source identities through every rule. */
    public static Staged apply(final Staged input, final boolean start, final boolean end) {
        if (!hasReplacementLiteral(input.text())) {
            return input;
        }
        var text = (start ? "" : "\u0000") + input.text() + (end ? "" : "\u0000");
        // Anchor padding and origin remapping are needed only after an actual regex match.
        SparseOrigins origins = null;
        for (final var replacement : REPLACEMENTS) {
            if (!text.contains(replacement.literal())) {
                continue;
            }
            final var matcher = replacement.pattern().matcher(text);
            if (!matcher.find()) {
                continue;
            }
            if (origins == null) {
                final var padded = new OriginBuilder();
                padded.generated(start ? 0 : 1);
                padded.append((SparseOrigins) input.origins(), 0, input.text().length());
                padded.generated(end ? 0 : 1);
                origins = padded.build();
            }
            final var out = new StringBuilder(text.length());
            final var mapped = new OriginBuilder();
            int copied = 0;
            do {
                out.append(text, copied, matcher.start());
                mapped.append(origins, copied, matcher.start());
                final int escape = matcher.group().indexOf('\\');
                if (escape < 0) {
                    out.append(replacement.value());
                    mapped.generated(replacement.value().length());
                } else {
                    final int slash = matcher.start() + escape;
                    out.append(text, matcher.start(), slash).append(text, slash + 1, matcher.end());
                    mapped.append(origins, matcher.start(), slash);
                    mapped.append(origins, slash + 1, matcher.end());
                }
                copied = matcher.end();
            } while (matcher.find());
            out.append(text, copied, text.length());
            mapped.append(origins, copied, text.length());
            text = out.toString();
            origins = mapped.build();
        }
        if (origins == null) {
            return input;
        }
        final int from = start ? 0 : 1;
        final int to = text.length() - (end ? 0 : 1);
        final var unpadded = new OriginBuilder();
        unpadded.append(origins, from, to);
        return new Staged(text.substring(from, to), unpadded.build());
    }

    public static String apply(final String text, final boolean start, final boolean end) {
        final var source = String.valueOf(text); // Preserve the original concatenation's null handling.
        if (!hasReplacementLiteral(source)) {
            return source;
        }
        final var value = (start ? "" : "\u0000") + source + (end ? "" : "\u0000");
        final var replaced = apply(value, REPLACEMENTS);
        if (replaced == value) {
            return source;
        }
        return replaced.substring(start ? 0 : 1, replaced.length() - (end ? 0 : 1));
    }

    private static boolean hasReplacementLiteral(final String text) {
        for (final var replacement : REPLACEMENTS) {
            if (text.contains(replacement.literal())) {
                return true;
            }
        }
        return false;
    }

    private static String apply(final String value, final List<Replacement> replacements) {
        var result = value;
        for (final var replacement : replacements) {
            // Every rule requires this literal. Keep the regex (and its boundary/escape semantics),
            // but do not allocate a matcher or scan all positions when the rule cannot match.
            if (!result.contains(replacement.literal())) {
                continue;
            }
            final var matcher = replacement.pattern().matcher(result);
            StringBuilder out = null;
            int copied = 0;
            while (matcher.find()) {
                if (out == null) {
                    out = new StringBuilder(result.length());
                }
                out.append(result, copied, matcher.start());
                final var matched = matcher.group();
                // A replacement escape is removed, not passed through the next normal inline escape scan.
                final int escape = matched.indexOf('\\');
                if (escape < 0) {
                    out.append(replacement.value());
                } else {
                    out.append(matched, 0, escape).append(matched, escape + 1, matched.length());
                }
                copied = matcher.end();
            }
            if (out != null) {
                result = out.append(result, copied, result.length()).toString();
            }
        }
        return result;
    }

    /** Keep a replacement escape intact until the text replacement pass, not the generic inline escape branch. */
    public static int escapedEnd(final String line, final int slash) {
        final boolean escaped = slash >= 0 && slash < line.length() && line.charAt(slash) == '\\';
        for (final var replacement : REPLACEMENTS) {
            // All escape alternatives consume a single backslash followed by their literal.
            // Keep Matcher responsible for boundaries, regions and non-backslash public inputs.
            if (escaped && !line.startsWith(replacement.literal(), slash + 1)) {
                continue;
            }
            final var matcher = replacement.pattern().matcher(line).region(slash, line.length())
                    .useTransparentBounds(true).useAnchoringBounds(false);
            if (matcher.lookingAt()) {
                return matcher.end();
            }
        }
        return -1;
    }

    // Keep only non-generated identities, including unusual caller-supplied negative values.
    // AbstractList supplies the List equality/hash contract used by the public Staged record.
    private static final class SparseOrigins extends AbstractList<Integer> implements RandomAccess {
        private final int length;
        private final int[] positions;
        private final int[] values;

        private SparseOrigins(final int length, final int[] positions, final int[] values) {
            this.length = length;
            this.positions = positions;
            this.values = values;
        }

        private static SparseOrigins copyOf(final List<Integer> source) {
            if (source instanceof SparseOrigins sparse) {
                return sparse;
            }
            final var builder = new OriginBuilder();
            for (final var value : source) {
                builder.add(Objects.requireNonNull(value));
            }
            return builder.build();
        }

        @Override
        public Integer get(final int index) {
            Objects.checkIndex(index, length);
            final int found = Arrays.binarySearch(positions, index);
            return found < 0 ? -1 : values[found];
        }

        @Override
        public int size() {
            return length;
        }
    }

    private static final class OriginBuilder {
        private static final int[] NO_ORIGINS = new int[0];

        private int length;
        private int count;
        private int[] positions;
        private int[] values;

        private void add(final int value) {
            if (value != -1) {
                entry(length, value);
            }
            length++;
        }

        private void entry(final int position, final int value) {
            if (positions == null || count == positions.length) {
                final int capacity = positions == null ? 4 : positions.length * 2;
                positions = positions == null ? new int[capacity] : Arrays.copyOf(positions, capacity);
                values = values == null ? new int[capacity] : Arrays.copyOf(values, capacity);
            }
            positions[count] = position;
            values[count++] = value;
        }

        private void generated(final int size) {
            length += size;
        }

        private void append(final SparseOrigins source, final int from, final int to) {
            final int found = Arrays.binarySearch(source.positions, from);
            for (int i = found < 0 ? -found - 1 : found;
                 i < source.positions.length && source.positions[i] < to; i++) {
                entry(length + source.positions[i] - from, source.values[i]);
            }
            length += to - from;
        }

        private SparseOrigins build() {
            return new SparseOrigins(length, count == 0 ? NO_ORIGINS : Arrays.copyOf(positions, count),
                    count == 0 ? NO_ORIGINS : Arrays.copyOf(values, count));
        }
    }

    private record Replacement(Regex pattern, String literal, String value) {
    }
}
