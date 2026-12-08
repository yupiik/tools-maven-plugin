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
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.substitution.InlineReplacements;
import io.yupiik.asciidoc.parser.substitution.InlineSource;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Completes lexical runs, with quote/passthrough barriers and physical LF provenance intact. */
public final class InlineReplacementStage {
    private static final String PHYSICAL_LF = "\u0000physical-lf";

    private InlineReplacementStage() {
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
        final var result = new ArrayList<Element>(elements.size());
        for (int i = 0; i < elements.size();) {
            final var element = elements.get(i);
            if (plain(element)) {
                final int first = i;
                boolean physical = false;
                while (i < elements.size() && plain(elements.get(i))) {
                    final var part = (Text) elements.get(i++);
                    physical |= part.options().containsKey(PHYSICAL_LF);
                }
                final boolean physicalEnd = terminalBreak && (i == elements.size() || block(elements.get(i)));
                final String value;
                if (i == first + 1) {
                    value = ((Text) element).value();
                } else {
                    final var text = new StringBuilder();
                    for (int j = first; j < i; j++) {
                        text.append(((Text) elements.get(j)).value());
                    }
                    value = text.toString();
                }
                if (physical) {
                    final var origins = new RunOrigins();
                    for (int j = first; j < i; j++) {
                        final var part = (Text) elements.get(j);
                        origins.append(part.value().length(), part.options().containsKey(PHYSICAL_LF) ?
                                Integer.parseInt(part.options().get(PHYSICAL_LF)) : -1);
                    }
                    append(result, InlineReplacements.apply(new InlineReplacements.Staged(value, origins),
                            start && first == 0, end && i == elements.size() || physicalEnd), List.of(), Map.of(), hardbreaks,
                            physicalEnd);
                } else {
                    final var replaced = InlineReplacements.apply(value, start && first == 0,
                            end && i == elements.size() || physicalEnd);
                    appendUntracked(result, replaced, (Text) element, i == first + 1, physicalEnd);
                }
            } else if (element instanceof Text text && !text.value().isEmpty() && !text.options().containsKey(InlineSource.OPAQUE_SIGNS)) {
                appendUntracked(result, InlineReplacements.apply(text.value(), false, false), text, true, false);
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

    private static void append(final List<Element> result, final InlineReplacements.Staged input,
                               final List<Text.Style> styles, final Map<String, String> options, final boolean hardbreaks,
                               final boolean terminalBreak) {
        if (!input.text().contains("\n")) {
            appendUntracked(result, input.text(), new Text(styles, input.text(), options), true, terminalBreak);
            return;
        }
        final var value = input.text();
        int start = 0;
        for (int i = value.indexOf('\n'); i >= 0; i = value.indexOf('\n', i + 1)) {
            if (input.origins().get(i) >= 0) {
                final int size = i - start;
                final boolean plus = size >= 2 && value.charAt(i - 2) == ' ' && value.charAt(i - 1) == '+';
                final boolean spaces = size > 2 && value.charAt(i - 1) == ' ' && value.charAt(i - 2) == ' ' && value.charAt(i - 3) != ' ';
                if (plus || spaces || hardbreaks) {
                    final int end = plus || spaces ? i - 2 : i;
                    if (end > start) {
                        result.add(new Text(styles, value.substring(start, end), options));
                    }
                    result.add(new LineBreak());
                    start = i + 1;
                }
            }
        }
        if (terminalBreak && value.length() - start >= 2 && value.endsWith(" +")) {
            if (value.length() - start > 2) {
                result.add(new Text(styles, value.substring(start, value.length() - 2), options));
            }
            result.add(new LineBreak());
        } else if (start < value.length()) {
            result.add(new Text(styles, start == 0 ? value : value.substring(start), options));
        }
    }

    private static void appendUntracked(final List<Element> result, final String value, final Text original,
                                        final boolean reuse, final boolean terminalBreak) {
        if (terminalBreak && value.endsWith(" +")) {
            if (value.length() > 2) {
                result.add(new Text(original.style(), value.substring(0, value.length() - 2), original.options()));
            }
            result.add(new LineBreak());
        } else if (!value.isEmpty()) {
            result.add(reuse && value == original.value() ? original : new Text(original.style(), value, original.options()));
        }
    }

    // Temporary run view for the Staged constructor, which takes its own immutable sparse
    // snapshot. Ordinary characters never require per-character boxed list entries.
    private static final class RunOrigins extends AbstractList<Integer> {
        private final List<OriginRun> runs = new ArrayList<>();
        private int length;

        private void append(final int size, final int origin) {
            if (size > 0 && origin != -1) {
                runs.add(new OriginRun(length, length + size, origin));
            }
            length += size;
        }

        @Override
        public Integer get(final int index) {
            Objects.checkIndex(index, length);
            int low = 0;
            int high = runs.size() - 1;
            while (low <= high) {
                final int middle = (low + high) >>> 1;
                final var run = runs.get(middle);
                if (index < run.from()) {
                    high = middle - 1;
                } else if (index >= run.to()) {
                    low = middle + 1;
                } else {
                    return run.origin();
                }
            }
            return -1;
        }

        @Override
        public int size() {
            return length;
        }
    }

    private record OriginRun(int from, int to, int origin) {
    }
}
