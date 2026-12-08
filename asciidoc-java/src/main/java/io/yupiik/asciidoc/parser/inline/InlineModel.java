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

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static java.util.Map.entry;
import static java.util.Optional.of;
import static java.util.stream.Collectors.toUnmodifiableMap;

/** Inline model normalization; no source cursor, parser session or renderer state is retained. */
public final class InlineModel {
    private InlineModel() {
        // no state
    }

    public static Map<String, String> withStyleOption(final Text.Style style, final Map<String, String> options) {
        if (options.isEmpty()) {
            return Map.of(style.name(), "");
        }
        final var withStyle = new HashMap<>(options);
        withStyle.put(style.name(), "");
        return withStyle;
    }

    public static boolean isStyledSpan(final Paragraph paragraph) {
        if (paragraph.options().isEmpty()) {
            return false;
        }
        for (int i = 0; i < Text.Style.VALUES.size(); i++) { // by index: no iterator on this per-paragraph path
            if (paragraph.options().get(Text.Style.VALUES.get(i).name()) != null) {
                return true;
            }
        }
        return false;
    }

    /** Legacy Paragraph encodings that carry typed inline children, never block paragraphs. */
    public static boolean isInlineContainer(final Paragraph paragraph) {
        return isStyledSpan(paragraph) || paragraph.options().containsKey(InlineSource.QUOTED_CODE) ||
                "m".equals(paragraph.options().get("table-cell-style"));
    }

    public static List<Text.Style> withStyle(final Text.Style style, final List<Text.Style> inner) {
        if (style == null) {
            return inner;
        }
        if (inner.isEmpty()) {
            return List.of(style);
        }
        final var styles = new ArrayList<Text.Style>(inner.size() + 1);
        styles.add(style);
        styles.addAll(inner);
        return styles;
    }

    public static Element newText(final List<Text.Style> styles, final String value, final Map<String, String> options) {
        // cheap handling of legacy syntax for anchors - for backward compat but only when at the beginning or end, not yet in the middle
        String id = null;
        String text = value;
        if (value.startsWith("[[")) {
            final int end = value.indexOf("]]");
            if (end > 0) {
                id = value.substring("[[".length(), end);
                text = text.substring(end + "]]".length()).strip();
            }
        } else if (value.endsWith("]]")) {
            final int start = value.lastIndexOf("[[");
            if (start > 0) {
                id = value.substring(start + "[[".length(), value.length() - "]]".length());
                text = text.substring(0, start).strip();
            }
        }

        if (id != null && !id.isBlank() && !options.containsKey("id")) {
            final var opts = new HashMap<>(options);
            opts.putIfAbsent("id", id);
            return new Text(styles, text, opts);
        }
        return new Text(styles, text, options); // todo: check nested links, email - without escaping
    }

    public static List<Element> flattenTexts(final List<Element> elements) {
        if (elements.size() <= 1) {
            return elements;
        }

        final var out = new ArrayList<Element>(elements.size() + 1);
        final var buffer = new ArrayList<Text>(2);
        for (final var elt : elements) {
            if (isPlainText(elt)) {
                buffer.add((Text) elt);
            } else {
                if (!buffer.isEmpty()) {
                    out.add(mergeTexts(buffer));
                    buffer.clear();
                }
                out.add(elt);
            }
        }
        if (!buffer.isEmpty()) {
            out.add(mergeTexts(buffer));
        }
        return out;
    }

    public static Element mergeTexts(final List<Text> buffer) {
        if (buffer.size() == 1) {
            return buffer.get(0);
        }
        // as the stream version did: stripTrailing() on the first, strip() in between, stripLeading() on the last, joined with one space
        final int last = buffer.size() - 1;
        final var out = new StringBuilder();
        out.append(buffer.get(0).value().stripTrailing());
        for (int i = 1; i < last; i++) {
            out.append(' ').append(buffer.get(i).value().strip());
        }
        out.append(' ').append(buffer.get(last).value().stripLeading());
        // Folding already parsed text must not recognize new grammar (notably legacy
        // anchors). Recognition belongs to the selected inline macros family.
        return new Text(List.of(), out.toString(), Map.of());
    }

    public static boolean isPlainText(final Element element) {
        return element instanceof Text t && t.style().isEmpty() && t.options().isEmpty();
    }

    public static Map<String, String> merge(final Map<String, String> options, final Map<String, String> next) {
        return NormalSubstitutionProgram.merge(options, next);
    }

    public static Map<String, String> removeEmptyKey(final Map<String, String> options) {
        return NormalSubstitutionProgram.project(options.entrySet().stream()
                .filter(it -> !it.getKey().isBlank())
                .collect(toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue)), options);
    }
}
