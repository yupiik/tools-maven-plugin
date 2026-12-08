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

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.inline.InlineModel;
import io.yupiik.asciidoc.parser.substitution.InlineSource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Completes lexical runs, with quote/passthrough barriers and physical LF provenance intact. */
public final class FrozenInlineReplacementStage {
    private static final String PHYSICAL_LF = "\u0000physical-lf";

    private FrozenInlineReplacementStage() {
        // no state
    }

    public static Text boundary(final int origin) {
        return new Text(List.of(), "\n", Map.of(PHYSICAL_LF, Integer.toString(origin)));
    }

    public static List<Element> finish(final List<Element> elements, final boolean hardbreaks) {
        return finish(elements, hardbreaks, true, true, false);
    }

    public static List<Element> finishParagraph(final List<Element> elements, final boolean hardbreaks) {
        return finish(elements, hardbreaks, true, true, true);
    }

    private static List<Element> finish(final List<Element> elements, final boolean hardbreaks,
                                        final boolean start, final boolean end, final boolean terminalBreak) {
        final var result = new ArrayList<Element>();
        for (int i = 0; i < elements.size();) {
            final var element = elements.get(i);
            if (plain(element)) {
                final int first = i;
                final var text = new StringBuilder();
                final var origins = new ArrayList<Integer>();
                while (i < elements.size() && plain(elements.get(i))) {
                    final var part = (Text) elements.get(i++);
                    text.append(part.value());
                    origins.addAll(Collections.nCopies(part.value().length(),
                            part.options().containsKey(PHYSICAL_LF) ? Integer.parseInt(part.options().get(PHYSICAL_LF)) : -1));
                }
                final boolean physicalEnd = terminalBreak && (i == elements.size() || block(elements.get(i)));
                append(result, FrozenInlineReplacements.apply(new FrozenInlineReplacements.Staged(text.toString(), origins),
                        start && first == 0, end && i == elements.size() || physicalEnd), List.of(), Map.of(), hardbreaks,
                        physicalEnd);
            } else if (element instanceof Text text && !text.value().isEmpty() && !text.options().containsKey(InlineSource.OPAQUE_SIGNS)) {
                append(result, FrozenInlineReplacements.apply(new FrozenInlineReplacements.Staged(text.value(),
                        Collections.nCopies(text.value().length(), -1)), false, false), text.style(), text.options(), false, false);
                i++;
            } else if (element instanceof Paragraph paragraph && InlineModel.isInlineContainer(paragraph)) {
                result.add(new Paragraph(finish(paragraph.children(), false, false, false, false), paragraph.options()));
                i++;
            } else {
                // Macros, links, deferred attributes and source structures own their content.
                result.add(element);
                i++;
            }
        }
        return result;
    }

    private static boolean plain(final Element element) {
        return element instanceof Text text && text.style().isEmpty() &&
                (text.options().isEmpty() || text.options().size() == 1 && text.options().containsKey(PHYSICAL_LF));
    }

    private static boolean block(final Element element) {
        return switch (element.type()) {
            case TEXT, LINK, ANCHOR, ATTRIBUTE, LINE_BREAK, CONDITIONAL_BLOCK -> false;
            case CODE -> !((Code) element).inline();
            case MACRO -> !((Macro) element).inline();
            case PARAGRAPH -> !InlineModel.isInlineContainer((Paragraph) element);
            default -> true;
        };
    }

    private static void append(final List<Element> result, final FrozenInlineReplacements.Staged input,
                               final List<Text.Style> styles, final Map<String, String> options, final boolean hardbreaks,
                               final boolean terminalBreak) {
        final var text = new StringBuilder();
        for (int i = 0; i < input.text().length(); i++) {
            final char c = input.text().charAt(i);
            if (c == '\n' && input.origins().get(i) >= 0) {
                final int size = text.length();
                final boolean plus = size >= 2 && text.charAt(size - 2) == ' ' && text.charAt(size - 1) == '+';
                final boolean spaces = size > 2 && text.charAt(size - 1) == ' ' && text.charAt(size - 2) == ' ' && text.charAt(size - 3) != ' ';
                if (plus || spaces || hardbreaks) {
                    if (plus || spaces) {
                        text.setLength(size - 2);
                    }
                    flush(result, text, styles, options);
                    result.add(new LineBreak());
                    continue;
                }
            }
            text.append(c);
        }
        if (terminalBreak && text.length() >= 2 && text.charAt(text.length() - 2) == ' ' && text.charAt(text.length() - 1) == '+') {
            text.setLength(text.length() - 2);
            flush(result, text, styles, options);
            result.add(new LineBreak());
        } else {
            flush(result, text, styles, options);
        }
    }

    private static void flush(final List<Element> result, final StringBuilder text,
                              final List<Text.Style> styles, final Map<String, String> options) {
        if (!text.isEmpty()) {
            result.add(new Text(styles, text.toString(), options));
            text.setLength(0);
        }
    }
}
