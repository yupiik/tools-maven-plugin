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

import io.yupiik.asciidoc.parser.block.OptionsParser;

import java.util.Map;
import java.util.Set;

/**
 * Content models for inline macros, not a second attribute-list grammar.
 * Unknown macros are retained by the Java AST as opaque source text under the empty option key:
 * commas, equals, quotes, whitespace and escapes are not interpreted as invented options.
 * This is a source-preservation policy, not a claim that Ruby executes unregistered macros.
 * The existing global/document attribute maps accept {@code inline-macro-raw-content}, an opt-in comma-separated
 * list of extension names (empty by default). For these names only, the bracket content follows
 * Ruby's registered RAW model: trim surrounding whitespace and unescape closing brackets, but do
 * not parse any attribute list or remove quotes. The target stays in Macro.label, content in options[""].
 */
public final class InlineMacroContent {
    private static final Set<String> ATTRIBUTE_LIST_MACROS = Set.of(
            "image", "icon", "audio", "video", "xref", "link", "mailto", "include", "ifdef", "ifndef", "ifeval", "endif",
            "stem", "latexmath", "asciimath", "pass", "kbd", "btn", "menu", "anchor", "indexterm", "indexterm2",
            "footnote", "footnoteref", "doublefootnote", "toc", "counter");

    private InlineMacroContent() {
        // no state
    }

    public static Map<String, String> options(final String prefix, final String content,
                                               final Map<String, String> attributes, final Map<String, String> globals,
                                               final OptionsParser options) {
        final int colon = prefix.indexOf(':');
        final var name = colon < 0 ? prefix : prefix.substring(0, colon);
        if ("footnote".equals(name) || "footnoteref".equals(name)) {
            final var raw = content.strip().replace("\\]", "]");
            if ("footnoteref".equals(name)) {
                // The deprecated form splits once into id and text; text is not an attribute list either.
                final int comma = raw.indexOf(',');
                if (comma >= 0) {
                    return Map.of("", raw.substring(0, comma), "opts", raw.substring(comma + 1).strip());
                }
            }
            return raw.isEmpty() ? Map.of() : Map.of("", raw);
        }
        final var rawNames = attributes.getOrDefault("inline-macro-raw-content", globals.getOrDefault("inline-macro-raw-content", ""));
        for (final var entry : rawNames.split(",")) {
            if (name.equals(entry.strip())) {
                final var raw = content.strip().replace("\\]", "]");
                return raw.isEmpty() ? Map.of() : Map.of("", raw);
            }
        }
        if (ATTRIBUTE_LIST_MACROS.contains(name)) {
            return options.parseMacroOptions(prefix, content.strip(), false);
        }
        return content.isEmpty() ? Map.of() : Map.of("", content);
    }
}
