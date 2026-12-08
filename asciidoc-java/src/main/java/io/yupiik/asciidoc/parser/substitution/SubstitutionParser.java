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
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;


import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Substitution groups and modifiers, independent of syntax recognition and rendering. */
public final class SubstitutionParser {
    private SubstitutionParser() {
        // no state
    }

    private static final Map<String, List<String>> SUB_GROUPS = Map.of(
            "none", List.of(),
            "normal", List.of("specialcharacters", "quotes", "attributes", "replacements", "macros", "post_replacements"),
            "verbatim", List.of("specialcharacters", "callouts"),
            "specialchars", List.of("specialcharacters"));
    private static final Map<Character, String> PASS_SUB_HINTS = Map.of(
            'a', "attributes",
            'm', "macros",
            'n', "normal",
            'p', "post_replacements",
            'q', "quotes",
            'r', "replacements",
            'c', "specialcharacters",
            'v', "verbatim");

    private static final Set<String> NORMAL_SUBS = Set.of("specialcharacters", "quotes", "attributes", "replacements", "macros", "post_replacements");
    private static final Set<String> NORMAL_WITHOUT_MACROS = Set.of("specialcharacters", "quotes", "attributes", "replacements", "post_replacements");
    private static final Set<Family> NORMAL_FAMILIES = Set.of(Family.values());
    private static final Set<Family> NORMAL_FAMILIES_WITHOUT_MACROS = Set.of(
            Family.SPECIAL_CHARACTERS, Family.QUOTES,
            Family.ATTRIBUTES, Family.REPLACEMENTS,
            Family.POST_REPLACEMENTS);
    private static final List<Family> ORDERED_NORMAL_FAMILIES = List.of(
            Family.SPECIAL_CHARACTERS, Family.QUOTES, Family.ATTRIBUTES,
            Family.REPLACEMENTS, Family.MACROS, Family.POST_REPLACEMENTS);
    private static final List<Family> ORDERED_NORMAL_FAMILIES_WITHOUT_MACROS = List.of(
            Family.SPECIAL_CHARACTERS, Family.QUOTES, Family.ATTRIBUTES,
            Family.REPLACEMENTS, Family.POST_REPLACEMENTS);
    private static final List<Family> ORDERED_VERBATIM_FAMILIES = List.of(Family.SPECIAL_CHARACTERS);
    private static final String PASS_SUBS_OPTION = "pass-subs";

    /**
     * Bounded normal-block adapter, not an arbitrary ordered substitution program.
     * Only normal minus the whole macros family is selectable here. Other resolved
     * combinations retain the historical normal grammar: attributes and escaping
     * still belong to the paragraph/renderer contract. Inline pass plans are separate.
     */
    public static Set<Family> normalBlockFamilies(final String subs) {
        if (subs == null || subs.isBlank() || "normal".equals(subs)) {
            return NORMAL_FAMILIES;
        }
        if ("-macros".equals(subs)) {
            return NORMAL_FAMILIES_WITHOUT_MACROS;
        }
        return NORMAL_WITHOUT_MACROS.equals(resolveBlock(subs, NORMAL_SUBS)) ?
                NORMAL_FAMILIES_WITHOUT_MACROS : NORMAL_FAMILIES;
    }

    /** Ordered lexical block selection. Callouts remain owned by verbatim block consumers. */
    public static List<Family> orderedBlockFamilies(final String subs) {
        if (subs == null || subs.isBlank() || "normal".equals(subs)) {
            return ORDERED_NORMAL_FAMILIES;
        }
        if ("-macros".equals(subs)) {
            return ORDERED_NORMAL_FAMILIES_WITHOUT_MACROS;
        }
        final var defaults = new LinkedHashSet<>(SUB_GROUPS.get("normal"));
        final var resolved = resolveBlock(subs, defaults);
        // Do not turn a historically accepted non-inline family into a new parse failure.
        // This lexical adapter does not implement callouts or unknown extension families.
        if (!NORMAL_SUBS.containsAll(resolved)) {
            return ORDERED_NORMAL_FAMILIES;
        }

        return resolved.stream().map(name -> switch (name) {
            case "specialcharacters" -> Family.SPECIAL_CHARACTERS;
            case "quotes" -> Family.QUOTES;
            case "attributes" -> Family.ATTRIBUTES;
            case "replacements" -> Family.REPLACEMENTS;
            case "macros" -> Family.MACROS;
            case "post_replacements" -> Family.POST_REPLACEMENTS;
            default -> throw new IllegalArgumentException("Unsupported lexical block substitution: " + name);
        }).toList();
    }

    /** Null preserves the existing block consumer for extension/non-inline selections. */
    public static List<Family> orderedVerbatimFamilies(final String subs) {
        if (subs == null || subs.isBlank()) {
            return ORDERED_VERBATIM_FAMILIES;
        }
        final var resolved = resolveBlock(subs, new LinkedHashSet<>(SUB_GROUPS.get("verbatim")));
        if (resolved.stream().anyMatch(name -> !NORMAL_SUBS.contains(name) && !"callouts".equals(name))) {
            return null;
        }
        // Callouts are consumed by the owning block parser, not by the inline invocation.
        return resolved.stream().filter(name -> !"callouts".equals(name)).map(name -> switch (name) {
            case "specialcharacters" -> Family.SPECIAL_CHARACTERS;
            case "quotes" -> Family.QUOTES;
            case "attributes" -> Family.ATTRIBUTES;
            case "replacements" -> Family.REPLACEMENTS;
            case "macros" -> Family.MACROS;
            case "post_replacements" -> Family.POST_REPLACEMENTS;
            default -> throw new IllegalArgumentException(name);
        }).toList();
    }

    public static boolean supportedInlineBlock(final String subs) {
        return subs != null && NORMAL_SUBS.containsAll(resolveBlock(subs, NORMAL_SUBS));
    }

    public static Set<String> resolveBlock(final String subs, final Set<String> defaults) {
        if (subs == null || subs.isBlank()) {
            return defaults;
        }
        Set<String> resolved = null;
        int start = 0;
        while (start <= subs.length()) {
            final int comma = subs.indexOf(',', start);
            final int end = comma < 0 ? subs.length() : comma;
            final var entry = subs.substring(start, end);
            start = end + 1;
            var name = entry.strip();
            if (name.isEmpty()) {
                continue;
            }
            boolean modifier = true;
            boolean remove = false;
            if (name.startsWith("+")) {
                name = name.substring(1);
            } else if (name.startsWith("-")) {
                remove = true;
                name = name.substring(1);
            } else if (name.endsWith("+")) {
                name = name.substring(0, name.length() - 1);
            } else {
                modifier = false;
            }
            if (resolved == null) { // the first entry says if the list modifies the defaults or replaces them
                resolved = modifier ? new LinkedHashSet<>(defaults) : new LinkedHashSet<>();
            }
            final var expanded = SUB_GROUPS.getOrDefault(name, List.of(name));
            if (remove) {
                resolved.removeAll(expanded);
            } else if (entry.strip().endsWith("+")) {
                final var prepended = new LinkedHashSet<>(expanded);
                prepended.addAll(resolved);
                resolved = prepended;
            } else {
                resolved.addAll(expanded);
            }
        }
        return resolved == null ? defaults : resolved;
    }

    public static Map<String, String> resolvePass(final String target, final Consumer<String> warning) {
        if (target.isBlank()) {
            return Map.of();
        }
        final var candidates = new ArrayList<String>();
        for (final var entry : target.replace(" ", "").split(",")) {
            var name = entry;
            final boolean append = name.startsWith("+");
            final boolean remove = name.startsWith("-");
            final boolean prepend = !append && !remove && name.endsWith("+");
            if (append || remove) {
                name = name.substring(1);
            } else if (prepend) {
                name = name.substring(0, name.length() - 1);
            }
            if (name.length() == 1) {
                name = PASS_SUB_HINTS.getOrDefault(name.charAt(0), name);
            }
            // Inline verbatim deliberately excludes callouts, unlike its block counterpart.
            final var members = "verbatim".equals(name) ? List.of("specialcharacters") :
                    SUB_GROUPS.getOrDefault(name, List.of(name));
            if (remove) {
                candidates.removeAll(members);
            } else if (prepend) {
                candidates.addAll(0, members);
            } else {
                candidates.addAll(members);
            }
        }
        final var resolved = new LinkedHashSet<String>();
        final var invalid = new LinkedHashSet<String>();
        for (final var member : candidates) {
            if (NORMAL_SUBS.contains(member)) {
                resolved.add(member);
            } else {
                invalid.add(member);
            }
        }
        if (!invalid.isEmpty()) {
            warning.accept("invalid substitution type" + (invalid.size() > 1 ? "s" : "") +
                    " for passthrough macro: " + String.join(", ", invalid));
        }
        return resolved.isEmpty() ? Map.of() : Map.of(PASS_SUBS_OPTION, String.join(",", resolved));
    }
}
