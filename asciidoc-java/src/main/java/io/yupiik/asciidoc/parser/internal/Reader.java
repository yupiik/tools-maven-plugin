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
package io.yupiik.asciidoc.parser.internal;

import io.yupiik.asciidoc.parser.SourceListener;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;

import java.nio.file.Path;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.IntFunction;
import java.util.function.Predicate;

/**
 * Simple helper reader for the parser, should rarely (never) be needed by end users and this is not part of the public API.
 */
public class Reader {
    public static final int SKIPPED_BLANK_LINE = 1;
    public static final int SKIPPED_LINE_COMMENT = 2;
    public static final int SKIPPED_COMMENT_BLOCK = 4;

    private final List<String> lines;
    // Original lexical input is also needed by retained substitutions without a source listener.
    private List<String> original;
    private final Path file;
    private final SourceListener listener;
    private int lineOffset = 0;
    private int skippedBoundaries;
    // where the lines come from once keepNextLines() dropped some, one range per run of lines that follow each other
    // in the document, sorted by offset, the first one at offset 0; null while the lines are the ones given
    private List<LineRange> ranges;
    private LookaheadSnapshot lookaheadSnapshot;
    // Point rewrites behind the cursor need not recopy the untouched future suffix. A rewind
    // exposing a rewritten line inside a suffix (rather than as its first line) rebuilds it.
    private int lastLookaheadRewrite = -1;

    public Reader(final List<String> lines) {
        this(lines, null, null);
    }

    public Reader(final List<String> lines, final Path file, final SourceListener listener) {
        this.lines = new ArrayList<>(lines);
        // Both views initially share our defensive copy. Separate them before either can be mutated.
        this.original = this.lines;
        this.file = file;
        this.listener = listener;
    }

    /**
     * @return the file the lines were read from, {@code null} for a string or for content without a path.
     */
    public Path getFile() {
        return file;
    }

    /**
     * @return the listener the parser reports the source of each block to, {@code null} when none is set.
     */
    public SourceListener getSourceListener() {
        return listener;
    }

    /**
     * @return the lines as read, before {@link #setPreviousValue(String)} rewrote any of them, {@code null} when no listener is set.
     */
    public List<String> getOriginalLines() {
        if (listener == null) {
            return null;
        }
        preserveOriginal();
        return original;
    }

    /** Original lexical input, independent of optional source reporting and early rewrites. */
    public String sourceLine(final int offset) {
        return original.get(lineNumber(offset) - 1);
    }

    // human indexed: the number after the one of the last line read, so the number of the next line when no line was
    // dropped; when the last lines read are blank lines right after dropped lines, the number after the line before the
    // dropped ones, so a block that ends there does not take them
    public int getLineNumber() {
        if (ranges == null || lineOffset == 0) {
            return lineOffset + 1;
        }
        int offset = lineOffset - 1;
        while (offset > 0 && lines.get(offset).isBlank()) {
            final int previous = lineNumber(offset - 1);
            if (previous + 1 != lineNumber(offset)) {
                return previous + 1;
            }
            offset--;
        }
        return lineNumber(lineOffset - 1) + 1;
    }

    /**
     * @return the offset of the next line, so one past the offset of the last line read.
     */
    public int getLineOffset() {
        return lineOffset;
    }

    /**
     * @return the lines not read yet, a view the parser rewrites in place when it evaluates their conditional directives,
     * see {@link #keepNextLines(int, int, List)}.
     */
    public List<String> getNextLines() {
        preserveOriginal();
        final var view = lines.subList(lineOffset, lines.size());
        // Keep the historical backed, mutable view, invalidating immutable lookahead on writes.
        return new AbstractList<>() {
            @Override
            public String get(final int index) {
                return view.get(index);
            }

            @Override
            public int size() {
                return view.size();
            }

            @Override
            public String set(final int index, final String value) {
                final var previous = view.set(index, value);
                if (!Objects.equals(previous, value)) {
                    lookaheadSnapshot = null;
                }
                return previous;
            }

            @Override
            public void add(final int index, final String value) {
                view.add(index, value);
                lookaheadSnapshot = null;
                modCount++;
            }

            @Override
            public String remove(final int index) {
                final var removed = view.remove(index);
                lookaheadSnapshot = null;
                modCount++;
                return removed;
            }

            @Override
            protected void removeRange(final int from, final int to) {
                view.subList(from, to).clear();
                lookaheadSnapshot = null;
                modCount++;
            }
        };
    }

    /**
     * Stable extension lookahead shared across cursor advances. The caller supplies physical origins
     * because expanded sources and table cells have their own coordinate systems. Container bounds
     * are cached by predicate identity, and a source mutation starts a new immutable snapshot.
     */
    public Lookahead lookahead(final Predicate<String> continues, final IntFunction<SourceSpan> origin) {
        return lookahead(continues, Map.of(), origin);
    }

    /** Attribute-dependent container predicates must be rechecked after an assignment. */
    public Lookahead lookahead(final Predicate<String> continues, final Map<String, String> attributes,
                               final IntFunction<SourceSpan> origin) {
        final int start = Math.max(0, lineOffset - 1);
        if (start < lastLookaheadRewrite) {
            lookaheadSnapshot = null;
        }
        if (lookaheadSnapshot == null) {
            final var source = List.copyOf(lines);
            final List<SourceSpan> spans;
            if (listener == null) {
                spans = List.of();
            } else {
                final var collected = new ArrayList<SourceSpan>(source.size());
                for (int i = 0; i < source.size(); i++) {
                    collected.add(origin.apply(i));
                }
                spans = Collections.unmodifiableList(collected);
            }
            lookaheadSnapshot = new LookaheadSnapshot(source, spans);
            lastLookaheadRewrite = -1;
        }
        final var snapshot = lookaheadSnapshot;
        var index = snapshot.bounds.get(continues);
        if (index == null || !AttributeEnvironment.sameState(index.attributes, attributes)) {
            index = new BoundaryIndex(attributes);
            snapshot.bounds.put(continues, index);
        }
        final var bounds = index.ends;
        final var previous = bounds.floorEntry(lineOffset);
        final int end;
        if (previous != null && previous.getValue() >= lineOffset) {
            end = previous.getValue();
        } else {
            int next = lineOffset;
            while (next < snapshot.lines.size() && continues.test(snapshot.lines.get(next))) {
                next++;
            }
            bounds.put(lineOffset, next);
            end = next;
        }
        return new Lookahead(snapshot.lines, snapshot.origins, start, end,
                start < lines.size() ? lines.get(start) : null);
    }

    private static final class LookaheadSnapshot {
        private final List<String> lines;
        private final List<SourceSpan> origins;
        private final Map<Predicate<String>, BoundaryIndex> bounds = new IdentityHashMap<>();

        private LookaheadSnapshot(final List<String> lines, final List<SourceSpan> origins) {
            this.lines = lines;
            this.origins = origins;
        }
    }

    private static final class BoundaryIndex {
        private final Map<String, String> attributes;
        private final NavigableMap<Integer, Integer> ends = new TreeMap<>();

        private BoundaryIndex(final Map<String, String> attributes) {
            this.attributes = AttributeEnvironment.copyOf(attributes);
        }
    }

    /** Read-only coordinates into a private immutable source snapshot, with no mutable cursor. */
    public static final class Lookahead {
        private final List<String> lines;
        private final List<SourceSpan> origins;
        private final int start;
        private final int end;
        private final String first;

        private Lookahead(final List<String> lines, final List<SourceSpan> origins, final int start, final int end,
                          final String first) {
            this.lines = lines;
            this.origins = origins;
            this.start = start;
            this.end = end;
            this.first = first;
        }

        public int lineCount() {
            return end - start;
        }

        public String line(final int index) {
            Objects.checkIndex(index, lineCount());
            return index == 0 ? first : lines.get(start + index);
        }

        public SourceSpan origin(final int index) {
            Objects.checkIndex(index, lineCount());
            return origins.isEmpty() ? null : origins.get(start + index);
        }
    }

    /**
     * Drops lines before they are read: the parser evaluated the conditional directives of the next {@code count} lines
     * and wrote the {@code kept} lines it keeps at their start, through {@link #getNextLines()}, so the lines after them
     * up to {@code count} are dropped. Each line keeps its number in the document.
     *
     * @param kept    how many lines the parser kept, written at the start of the next lines.
     * @param count   how many of the next lines the parser evaluated.
     * @param origins where the kept lines come from, one range per run of lines that follow each other among the lines
     *                evaluated, sorted by offset, the first one at offset 0.
     */
    public void keepNextLines(final int kept, final int count, final List<LineRange> origins) {
        lookaheadSnapshot = null;
        final var updated = new ArrayList<LineRange>(origins.size() + 2 + (ranges == null ? 0 : ranges.size()));
        if (ranges == null) {
            updated.add(new LineRange(0, 0));
        } else {
            for (final var range : ranges) {
                if (range.offset() < lineOffset) {
                    updated.add(range);
                }
            }
        }
        for (final var range : origins) {
            updated.add(new LineRange(lineOffset + range.offset(), lineNumber(lineOffset + range.origin()) - 1));
        }
        final int after = lineOffset + count;
        if (after < lines.size()) {
            final int shift = kept - count;
            updated.add(new LineRange(after + shift, lineNumber(after) - 1));
            if (ranges != null) {
                for (final var range : ranges) {
                    if (range.offset() > after) {
                        updated.add(new LineRange(range.offset() + shift, range.origin()));
                    }
                }
            }
        }
        ranges = updated;
        preserveOriginal();
        lines.subList(lineOffset + kept, after).clear();
    }

    /**
     * Moves the reader back to its first line; the lines that {@link #keepNextLines(int, int, List)} dropped stay dropped.
     */
    public void resetOffset() {
        lineOffset = 0;
        skippedBoundaries = 0;
    }

    public void rewind() {
        if (lineOffset > 0) {
            lineOffset--;
        }
    }

    public String nextLine() {
        if (lineOffset >= lines.size()) {
            return null;
        }

        final var line = lines.get(lineOffset);
        lineOffset++;
        return line;
    }

    public String skipCommentsAndEmptyLines() {
        return skipComments(true);
    }

    /**
     * Reads past comments, but returns a blank line rather than consuming a paragraph boundary.
     * Raw/verbatim consumers must use {@link #nextLine()} instead: comment handling is context-dependent.
     *
     * @return the next non-comment line, including an empty line, or {@code null} at end of input.
     */
    public String skipComments() {
        return skipComments(false);
    }

    private String skipComments(final boolean skipEmpty) {
        skippedBoundaries = 0;
        String line;
        while ((line = nextLine()) != null) {
            if (line.isBlank()) {
                if (!skipEmpty) {
                    return line;
                }
                skippedBoundaries |= SKIPPED_BLANK_LINE;
            } else if (isCommentBlockDelimiter(line)) {
                skippedBoundaries |= SKIPPED_COMMENT_BLOCK;
                final int delimiterLength = commentDelimiterLength(line);
                // Start with the very next line, including an immediately adjacent closing delimiter.
                while ((line = nextLine()) != null && commentDelimiterLength(line) != delimiterLength) {
                    // Consume once, without scanning ahead or exposing an unterminated comment's content.
                }
            } else if (isComment(line)) {
                skippedBoundaries |= SKIPPED_LINE_COMMENT;
            } else {
                return line;
            }
        }
        return null;
    }

    public boolean isComment(final String line) {
        return (line.startsWith("//") && (line.length() == 2 || line.charAt(2) != '/')) || isCommentBlockDelimiter(line);
    }

    /**
     * @param line a line.
     * @return whether the line opens or closes a comment block: {@code ////} from the first column.
     */
    public boolean isCommentBlockDelimiter(final String line) {
        return commentDelimiterLength(line) >= 4;
    }

    private int commentDelimiterLength(final String line) {
        int length = 0;
        while (length < line.length() && line.charAt(length) == '/') {
            length++;
        }
        if (length < 4) {
            return 0;
        }
        for (int i = length; i < line.length(); i++) {
            if (line.charAt(i) != ' ' && line.charAt(i) != '\t') {
                return 0;
            }
        }
        return length;
    }

    /**
     * @return whether the last {@link #skipCommentsAndEmptyLines()} call went over a blank line or a {@code ////}
     * comment block, which end a paragraph as in asciidoctor. A {@code //} line comment does not end it.
     */
    public boolean skippedParagraphEnd() {
        return (skippedBoundaries & (SKIPPED_BLANK_LINE | SKIPPED_COMMENT_BLOCK)) != 0;
    }

    /**
     * @return a bitmask of {@link #SKIPPED_BLANK_LINE}, {@link #SKIPPED_LINE_COMMENT} and
     * {@link #SKIPPED_COMMENT_BLOCK} consumed by the last comment-skipping call, including one ending at EOF.
     * A blank returned by {@link #skipComments()} has not been skipped and does not set a bit.
     */
    public int skippedBoundaries() {
        return skippedBoundaries;
    }

    public void setPreviousValue(final String newValue) {
        preserveOriginal();
        if (!Objects.equals(lines.set(lineOffset - 1, newValue), newValue)) {
            lastLookaheadRewrite = Math.max(lastLookaheadRewrite, lineOffset - 1);
        }
    }

    private void preserveOriginal() {
        if (original == lines) {
            original = new ArrayList<>(lines);
        }
    }

    @Override
    public String toString() {
        return "Reader[current=" + (lineOffset >= lines.size() ? "<none>" : lines.get(lineOffset)) + ", total=" + lines.size() + ", offset=" + lineOffset + "]";
    }

    // human indexed, the number in the document of the line at this offset, from the last range starting at or before it
    private int lineNumber(final int offset) {
        if (ranges == null) {
            return offset + 1;
        }
        int low = 0;
        int high = ranges.size() - 1;
        while (low < high) {
            final int middle = (low + high + 1) >>> 1;
            if (ranges.get(middle).offset() <= offset) {
                low = middle;
            } else {
                high = middle - 1;
            }
        }
        final var range = ranges.get(low);
        return range.origin() + offset - range.offset() + 1;
    }

    /**
     * Lines that follow each other in the lines they come from: from {@code offset} on, they are the lines from
     * {@code origin} on, both counted from 0.
     *
     * @param offset the offset of the first line of the range.
     * @param origin the offset of that line in the lines it comes from.
     */
    public record LineRange(int offset, int origin) {
    }
}
