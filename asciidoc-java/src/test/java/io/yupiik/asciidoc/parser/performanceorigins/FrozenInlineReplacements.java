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
package io.yupiik.asciidoc.parser.performanceorigins;

// Frozen pre-repair oracle: only package, class names and the InlineModel import differ.

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static java.util.stream.Collectors.joining;

/** Normal text replacements, after quote recognition and outside extracted passthrough content. */
public final class FrozenInlineReplacements {
    private static final Pattern CHARACTER_REFERENCE = Pattern.compile("&amp;((?:[A-Za-z][A-Za-z0-9]*|#[0-9]+|#x[0-9A-Fa-f]+);)");

    /** HTML character-reference replacement; leaves the reference encoded, never decodes markup. */
    public static String characterReferences(final String source) {
        return CHARACTER_REFERENCE.matcher(source).replaceAll("&$1");
    }

    // Fixed-size patterns and a fixed number of forward passes: no search over each remaining suffix.
    // Order and the otherwise invisible thin/zero-width spaces are observable in Ruby 2.0.26 output.
    private static final List<Replacement> REPLACEMENTS = List.of(
            new Replacement(Pattern.compile("\\\\?\\(C\\)"), "(C)", "\u00a9"),
            new Replacement(Pattern.compile("\\\\?\\(R\\)"), "(R)", "\u00ae"),
            new Replacement(Pattern.compile("\\\\?\\(TM\\)"), "(TM)", "\u2122"),
            new Replacement(Pattern.compile("(?: |\\n|^|\\\\)--(?: |\\n|$)"), "--", "\u2009\u2014\u2009"),
            new Replacement(Pattern.compile("(?U)(?<=\\w)\\\\?--(?=\\w)"), "--", "\u2014\u200b"),
            new Replacement(Pattern.compile("\\\\?\\.\\.\\."), "...", "\u2026\u200b"),
            new Replacement(Pattern.compile("\\\\?`'"), "`'", "\u2019"),
            new Replacement(Pattern.compile("(?<=[\\p{L}\\p{N}])\\\\?'(?=\\p{L})"), "'", "\u2019"),
            new Replacement(Pattern.compile("\\\\?->"), "->", "\u2192"),
            new Replacement(Pattern.compile("\\\\?=>"), "=>", "\u21d2"),
            new Replacement(Pattern.compile("\\\\?<-"), "<-", "\u2190"),
            new Replacement(Pattern.compile("\\\\?<="), "<=", "\u21d0"));

    // Ruby replacements match arrows only after specialcharacters has encoded their angle.
    private static final List<Replacement> PASS_REPLACEMENTS = Stream.concat(
            REPLACEMENTS.subList(0, 8).stream(), Stream.of(
                    new Replacement(Pattern.compile("\\\\?-&gt;"), "-&gt;", "\u2192"),
                    new Replacement(Pattern.compile("\\\\?=&gt;"), "=&gt;", "\u21d2"),
                    new Replacement(Pattern.compile("\\\\?&lt;-"), "&lt;-", "\u2190"),
                    new Replacement(Pattern.compile("\\\\?&lt;="), "&lt;=", "\u21d0")))
            .map(it -> new Replacement(it.pattern(), it.literal(), it.value().codePoints()
                    .mapToObj(cp -> "&#" + cp + ";").collect(joining())))
            .toList();

    public static String applyPassthrough(final String value) {
        return apply(value, PASS_REPLACEMENTS);
    }

    private static final List<Pattern> DASH_BOUNDARIES = List.of(
            Pattern.compile("(?: |\\n|\\\\)--(?: |\\n)"),
            Pattern.compile("(?: |\\n|\\\\)--(?: |\\n|$)"),
            Pattern.compile("(?: |\\n|^|\\\\)--(?: |\\n)"),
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

    private FrozenInlineReplacements() {
        // no state
    }

    public static String apply(final String value) {
        return apply(value, REPLACEMENTS);
    }

    /** Replacement input with physical LF identities; generated characters have origin -1. */
    public record Staged(String text, List<Integer> origins) {
        public Staged {
            origins = List.copyOf(origins);
            if (text.length() != origins.size()) {
                throw new IllegalArgumentException("One origin is required per character");
            }
        }
    }

    /** Quote-generated edges are not string anchors. Preserve surviving source identities through every rule. */
    public static Staged apply(final Staged input, final boolean start, final boolean end) {
        var text = (start ? "" : "\u0000") + input.text() + (end ? "" : "\u0000");
        var origins = new ArrayList<Integer>(text.length());
        if (!start) {
            origins.add(-1);
        }
        origins.addAll(input.origins());
        if (!end) {
            origins.add(-1);
        }
        for (final var replacement : REPLACEMENTS) {
            if (!text.contains(replacement.literal())) {
                continue;
            }
            final var matcher = replacement.pattern().matcher(text);
            if (!matcher.find()) {
                continue;
            }
            final var out = new StringBuilder(text.length());
            final var mapped = new ArrayList<Integer>(text.length());
            int copied = 0;
            do {
                out.append(text, copied, matcher.start());
                mapped.addAll(origins.subList(copied, matcher.start()));
                final int escape = matcher.group().indexOf('\\');
                if (escape < 0) {
                    out.append(replacement.value());
                    for (int i = 0; i < replacement.value().length(); i++) {
                        mapped.add(-1);
                    }
                } else {
                    final int slash = matcher.start() + escape;
                    out.append(text, matcher.start(), slash).append(text, slash + 1, matcher.end());
                    mapped.addAll(origins.subList(matcher.start(), slash));
                    mapped.addAll(origins.subList(slash + 1, matcher.end()));
                }
                copied = matcher.end();
            } while (matcher.find());
            out.append(text, copied, text.length());
            mapped.addAll(origins.subList(copied, text.length()));
            text = out.toString();
            origins = mapped;
        }
        final int from = start ? 0 : 1;
        final int to = text.length() - (end ? 0 : 1);
        return new Staged(text.substring(from, to), origins.subList(from, to));
    }

    public static String apply(final String text, final boolean start, final boolean end) {
        final var value = (start ? "" : "\u0000") + text + (end ? "" : "\u0000");
        final var replaced = apply(value, REPLACEMENTS);
        return replaced.substring(start ? 0 : 1, replaced.length() - (end ? 0 : 1));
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
        for (final var replacement : REPLACEMENTS) {
            final var matcher = replacement.pattern().matcher(line).region(slash, line.length())
                    .useTransparentBounds(true).useAnchoringBounds(false);
            if (matcher.lookingAt()) {
                return matcher.end();
            }
        }
        return -1;
    }

    private record Replacement(Pattern pattern, String literal, String value) {
    }
}
