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

import io.yupiik.asciidoc.model.CallOut;
import io.yupiik.asciidoc.model.Code;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.Consumer;

/** Verbatim callout substitution. Line boundaries and automatic numbering are collected in one forward read. */
public final class CalloutParser {
    public record Content(String content, List<List<Integer>> lineReferences, List<List<Boolean>> xmlMarkers) {
    }

    /** Immutable marker origins, preserving ordinary List equality and Code's public shape. */
    public static final class MarkerList extends AbstractList<CallOut> {
        private final List<CallOut> references;
        private final List<Boolean> xml;
        private final List<Boolean> markers;

        public MarkerList(final List<CallOut> references, final List<Boolean> xml) {
            this(references, xml, Collections.nCopies(references.size(), true));
        }

        public MarkerList(final List<CallOut> references, final List<Boolean> xml, final List<Boolean> markers) {
            this.references = List.copyOf(references);
            this.xml = List.copyOf(xml);
            this.markers = List.copyOf(markers);
            if (references.size() != xml.size() || references.size() != markers.size()) {
                throw new IllegalArgumentException("Callout origins must match their references");
            }
        }

        public boolean marker(final int index) {
            return markers.get(index);
        }

        public boolean xml(final int index) {
            return xml.get(index);
        }

        @Override
        public CallOut get(final int index) {
            return references.get(index);
        }

        @Override
        public int size() {
            return references.size();
        }
    }

    public record Item(String number, String description) {
    }

    /** Manual lists have always represented one source marker per entry. */
    public static boolean marker(final List<CallOut> references, final int index) {
        return !(references instanceof MarkerList origins) || origins.marker(index);
    }
    /** Parsed description identities retain duplicates; ordinary manually constructed Code keeps its public policy. */
    public static List<CallOut> descriptions(final Code code) {
        if (code.lineCallOuts().stream().noneMatch(line -> line instanceof MarkerList origins && origins.markers.contains(false))) {
            return code.callOuts();
        }
        final var seen = Collections.newSetFromMap(new IdentityHashMap<CallOut, Boolean>());
        final var descriptions = new ArrayList<CallOut>();
        for (final var line : code.lineCallOuts()) {
            for (final var description : line) {
                if (seen.add(description)) {
                    descriptions.add(description);
                }
            }
        }
        return List.copyOf(descriptions);
    }


    /** Bind original description records without turning duplicate descriptions into source occurrences. */
    public List<List<CallOut>> resolve(final Content content, final List<CallOut> descriptions) {
        final var byNumber = new HashMap<Integer, List<CallOut>>();
        for (final var description : descriptions) {
            byNumber.computeIfAbsent(description.number(), key -> new ArrayList<>()).add(description);
        }
        final var references = new HashSet<Integer>();
        content.lineReferences().forEach(references::addAll);
        final var matched = descriptions.stream().filter(c -> references.contains(c.number())).toList();
        final boolean duplicates = matched.size() > matched.stream().map(CallOut::number).distinct().count();
        boolean descriptionsAttached = false;
        final var lines = new ArrayList<List<CallOut>>(content.lineReferences().size());
        for (int line = 0; line < content.lineReferences().size(); line++) {
            final var refs = content.lineReferences().get(line);
            final var resolved = new ArrayList<CallOut>();
            final var xml = new ArrayList<Boolean>();
            final var markers = new ArrayList<Boolean>();
            for (int index = 0; index < refs.size(); index++) {
                final var matches = byNumber.get(refs.get(index));
                if (matches == null) {
                    continue;
                }
                final boolean origin = content.xmlMarkers().get(line).get(index);
                if (duplicates && !descriptionsAttached) {
                    // The first appearance of each record determines Code.callOuts() order.
                    // Keep the entire source description list here, then emit only real occurrences.
                    // Reuse the first description as this marker when their identities coincide.
                    descriptionsAttached = true;
                    for (int item = 0; item < matched.size(); item++) {
                        final boolean marker = item == 0 && matched.get(item) == matches.get(0);
                        resolved.add(matched.get(item));
                        xml.add(marker && origin);
                        markers.add(marker);
                    }
                    if (matched.get(0) == matches.get(0)) {
                        continue;
                    }
                }
                resolved.add(matches.get(0));
                xml.add(origin);
                markers.add(true);
            }
            lines.add(xml.contains(true) || markers.contains(false) ?
                    new MarkerList(resolved, xml, markers) : List.copyOf(resolved));
        }
        return List.copyOf(lines);
    }

    /** Only duplicate items gain diagnostics; unmatched-reference policy belongs to the host. */
    public void warnDuplicates(final Content content, final List<CallOut> descriptions, final Consumer<String> warning) {
        final var references = new HashSet<Integer>();
        content.lineReferences().forEach(references::addAll);
        final var seen = new HashSet<Integer>();
        for (int index = 0; index < descriptions.size(); index++) {
            final int number = descriptions.get(index).number();
            final int expected = index + 1;
            if (!seen.add(number) && references.contains(number)) {
                if (number != expected) {
                    warning.accept("callout list item index: expected " + expected + ", got " + number);
                }
                if (!references.contains(expected)) {
                    warning.accept("no callout found for <" + expected + ">");
                }
            }
        }
    }

    public Item item(final String line) {
        if (line.length() < 5 || line.charAt(0) != '<') {
            return null;
        }
        int end = 1;
        while (end < line.length()) {
            final char c = line.charAt(end);
            if (!(c >= '0' && c <= '9' || c == '+' || c == '.')) {
                break;
            }
            end++;
        }
        return end > 1 && end + 2 < line.length() && line.charAt(end) == '>' &&
                (line.charAt(end + 1) == ' ' || line.charAt(end + 1) == '\t') ?
                new Item(line.substring(1, end), line.substring(end + 2)) : null;
    }

    public Content parse(final String snippet) {
        final var out = new StringBuilder(snippet.length());
        final var references = new ArrayList<List<Integer>>();
        final var formats = new ArrayList<List<Boolean>>();
        boolean found = false;
        boolean escaped = false;
        int automatic = 1;
        int from = 0;
        int lastLineEnd = snippet.length();
        // String.split's former behavior excluded trailing empty lines, but not a last line containing spaces.
        while (lastLineEnd > 0 && snippet.charAt(lastLineEnd - 1) == '\n') {
            lastLineEnd--;
        }
        while (from < lastLineEnd) {
            final int newline = snippet.indexOf('\n', from);
            final int end = newline < 0 ? snippet.length() : newline;
            final var numbers = new ArrayList<Integer>(2);
            final var xmlMarkers = new ArrayList<Boolean>(2);
            final int outputStart = out.length();
            int copied = from;
            int i = from;
            while (i < end) {
                if (snippet.charAt(i) != '<') {
                    i++;
                    continue;
                }
                final boolean xml = snippet.startsWith("<!--", i);
                final int numberStart = i + (xml ? 4 : 1);
                int next = numberStart;
                final boolean auto = next + 1 < end && snippet.charAt(next) == '.' &&
                        (xml ? snippet.startsWith("-->", next + 1) : snippet.charAt(next + 1) == '>');
                if (auto) {
                    next++;
                } else {
                    while (next < end && snippet.charAt(next) >= '0' && snippet.charAt(next) <= '9') {
                        next++;
                    }
                }
                final int markerEnd = xml ? next + 3 : next + 1;
                if (next == numberStart || next >= end || (xml ? !snippet.startsWith("-->", next) : snippet.charAt(next) != '>')) {
                    i = Math.max(i + 1, next);
                    continue;
                }
                if (i > from && snippet.charAt(i - 1) == '\\') {
                    out.append(snippet, copied, i - 1).append(snippet, i, markerEnd);
                    copied = markerEnd;
                    i = copied;
                    escaped = true;
                    continue;
                }
                final int number;
                try {
                    number = auto ? automatic++ : Integer.parseInt(snippet, numberStart, next, 10);
                } catch (final NumberFormatException invalid) {
                    throw new IllegalArgumentException("Can't parse a callout on line '" + snippet.substring(from, end) + "' in\n" + snippet, invalid);
                }
                numbers.add(number);
                xmlMarkers.add(xml);
                out.append(snippet, copied, i);
                copied = markerEnd;
                i = copied;
            }
            out.append(snippet, copied, end);
            if (!numbers.isEmpty()) {
                found = true;
                while (out.length() > outputStart && Character.isWhitespace(out.charAt(out.length() - 1))) {
                    out.setLength(out.length() - 1);
                }
            }
            out.append('\n');
            references.add(List.copyOf(numbers));
            formats.add(List.copyOf(xmlMarkers));
            from = end + 1;
        }
        if (!found && escaped) {
            // With no real callouts this is still ordinary verbatim text: only remove the escape,
            // not the trailing blank lines (or invent a final newline for a caller without one).
            if (from > snippet.length()) {
                out.setLength(out.length() - 1);
            } else {
                out.append(snippet, from, snippet.length());
            }
        }
        return found ? new Content(out.toString(), references, formats) :
                new Content(escaped ? out.toString() : snippet, List.of(), List.of());
    }
}
