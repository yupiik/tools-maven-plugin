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

import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Select physical value windows for native attribute lists. OptionsParser remains the value grammar. */
public final class NativeMacroOptions {
    private NativeMacroOptions() {
        // no state
    }

    public static Map<String, String> retain(final Map<String, String> options, final InlineSource source,
                                             final TextScanner scanner) {
        final var channels = new LinkedHashMap<String, ParsingOptions.OptionChannel>();
        final var text = source.text();
        final var offsets = new ArrayList<Integer>();
        final var key = new StringBuilder();
        String name = null;
        char quote = 0;
        int quoteStart = -1;
        boolean afterQuote = false;
        int slot = 0;
        int tokenStart = 0;
        int rangeIndex = 0;
        for (int i = 0; i <= text.length(); i++) {
            while (rangeIndex < source.opaqueRanges().size() && source.opaqueRanges().get(rangeIndex).end() <= i) {
                rangeIndex++;
            }
            if (rangeIndex < source.opaqueRanges().size() && source.opaqueRanges().get(rangeIndex).start() == i &&
                    source.opaqueRanges().get(rangeIndex).end() > i) {
                final int end = source.opaqueRanges().get(rangeIndex++).end();
                for (int j = i; j < end; j++) {
                    offsets.add(j);
                    key.append(text.charAt(j));
                }
                i = end - 1;
                continue;
            }
            final char c = i == text.length() ? ',' : text.charAt(i);
            if (quote != 0) {
                if (c == quote && i < text.length()) {
                    quote = 0;
                    afterQuote = true;
                } else if (c == '\\' && i + 1 < text.length() && text.charAt(i + 1) == quote) {
                    offsets.add(++i);
                } else if (i < text.length()) {
                    offsets.add(i);
                }
                if (quote != 0 && i >= text.length() - 1) {
                    // The value grammar recovers an unmatched quote as ordinary field text.
                    quote = 0;
                    offsets.clear();
                    offsets.add(quoteStart);
                    key.setLength(0);
                    key.append(text.charAt(quoteStart));
                    while (rangeIndex > 0 && source.opaqueRanges().get(rangeIndex - 1).start() >= quoteStart) {
                        rangeIndex--;
                    }
                    i = quoteStart;
                }
                continue;
            }
            if (afterQuote && c != ',' && !scanner.isBlank(c)) {
                slot = select(options, source, channels, offsets, name, slot, tokenStart, i, true);
                offsets.clear();
                key.setLength(0);
                name = null;
                afterQuote = false;
                tokenStart = i;
            }
            if (c == ',') {
                slot = select(options, source, channels, offsets, name, slot, tokenStart, i, afterQuote);
                offsets.clear();
                key.setLength(0);
                name = null;
                afterQuote = false;
                tokenStart = i + 1;
            } else if (afterQuote) {
                // Blanks between a closing quote and the delimiter are not value bytes.
            } else if ((c == '"' || c == '\'') && offsets.isEmpty() && i + 1 < text.length()) {
                quote = c;
                quoteStart = i;
            } else if (c == '=' && name == null && scanner.isAttributeName(key) &&
                    source.selection(offsets).ordinals().isEmpty()) {
                name = key.toString();
                key.setLength(0);
                offsets.clear();
            } else if (scanner.isBlank(c)) {
                final int next = scanner.skipBlanks(text, i + 1);
                if (!offsets.isEmpty() && next < text.length() && text.charAt(next) != ',' &&
                        (text.charAt(next) != '=' || name != null || !scanner.isAttributeName(key))) {
                    for (int j = i; j < next; j++) {
                        offsets.add(j);
                        key.append(text.charAt(j));
                    }
                }
                i = next - 1;
            } else {
                offsets.add(i);
                key.append(c);
            }
        }
        return ParsingOptions.retainOptionList(options, new ParsingOptions.OptionList(source, channels, null, null));
    }

    private static int select(final Map<String, String> options, final InlineSource source,
                              final Map<String, ParsingOptions.OptionChannel> channels,
                              final List<Integer> offsets, final String name, final int slot,
                              final int from, final int to, final boolean quoted) {
        final var key = name == null ? slot == 0 ? "" : "opts" : name;
        var selected = source.selection(offsets);
        if (offsets.isEmpty()) {
            final var ordinals = new ArrayList<Integer>();
            final var ranges = new ArrayList<InlineSource.OpaqueRange>();
            for (int i = 0; i < source.opaqueRanges().size(); i++) {
                final var range = source.opaqueRanges().get(i);
                if (range.start() == range.end() && range.start() >= from && range.end() <= to) {
                    ordinals.add(i);
                    ranges.add(new InlineSource.OpaqueRange(0, 0, 0));
                }
            }
            selected = new InlineSource.Selection(new InlineSource("", ranges), ordinals);
        }
        if (name != null && !quoted && "None".equals(selected.source().text())) {
            return slot + 1;
        }
        if (options.containsKey(key) || key.isEmpty() && !selected.ordinals().isEmpty()) {
            // Named attributes replace earlier named values; the first positional never replaces a named value.
            if (name != null || !channels.containsKey(key)) {
                channels.put(key, new ParsingOptions.OptionChannel(selected.source(), selected.ordinals(), null, null, name == null));
            }
        }
        return slot + 1;
    }
}
