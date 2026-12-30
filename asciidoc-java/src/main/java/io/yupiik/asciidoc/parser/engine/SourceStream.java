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
package io.yupiik.asciidoc.parser.engine;

import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.parser.block.BlockClassifier;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.block.StyledLeaf;
import io.yupiik.asciidoc.parser.preprocessor.ConditionalParser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.attribute.HeaderAttributeEffects;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import io.yupiik.asciidoc.parser.preprocessor.IncludeParser;

/**
 * Expands source, not elements. Includes and conditionals share a forward cursor and a preview attribute scope;
 * neither lookahead nor subsequent block parsing resolves a source directive again. Attribute entries are only
 * committed to the real document scope by the header/block parser. All state belongs to one expansion.
 */
public final class SourceStream {
    private final TextScanner scanner;
    private final ParserSibling sibling;
    private final ConditionalParser conditionals;
    private final Map<String, String> globals;
    private final Consumer<String> warning;
    private final HeaderAttributeEffects headerPreview;
    private final OptionsParser options;
    private final BlockClassifier classifier;

    public SourceStream(final TextScanner scanner, final ParserSibling sibling, final ConditionalParser conditionals,
                        final Map<String, String> globals, final Consumer<String> warning) {
        this.scanner = scanner;
        this.sibling = sibling;
        this.conditionals = conditionals;
        this.globals = globals;
        this.warning = warning;
        // The real header parser publishes diagnostics when it commits; preview must not publish them again.
        this.headerPreview = new HeaderAttributeEffects(scanner, globals, message -> { });
        this.options = new OptionsParser(scanner);
        this.classifier = new BlockClassifier(scanner, sibling);
    }

    public record Included(Reader reader, IncludeState state) {
    }

    public Reader expand(final Reader root, final IncludeState state, final Map<String, String> attributes, final IncludeParser includes,
            final ContentResolver resolver,
                         final Function<Reader, Map<String, String>> header) {
        final var frames = new ArrayDeque<Frame>();
        frames.push(new Frame(root, state, 0));
        int group = 0;
        final var branches = new ArrayList<Branch>();
        var known = AttributeEnvironment.copyOf(attributes);
        final var source = new ArrayList<String>();
        final var origins = new Origins();
        // Most expansions keep every physical line unchanged. Split only when the virtual input diverges.
        List<String> kept = source;
        final var ranges = new ArrayList<Reader.LineRange>();
        final var containers = new ArrayDeque<String>();
        boolean firstContent = true;
        boolean inHeader = false;
        // the include policy of the document, resolved once when its header is committed
        var documentState = state;
        int headerOffset = -1;
        String headerName = null;
        String headerValue = null;
        String verbatim = null;
        var pendingLeaf = StyledLeaf.NONE;
        boolean rawParagraph = false;
        while (!frames.isEmpty()) {
            final var frame = frames.peek();
            final var reader = frame.reader();
            final int number = reader.getLineNumber();
            var line = reader.nextLine();
            if (line == null) {
                frames.pop();
                continue;
            }
            final var originalLine = line;
            int originalOffset = -1;
            final boolean keeping = branches.isEmpty() || branches.get(branches.size() - 1).keeping();
            final boolean inComment = verbatim != null && verbatim.charAt(0) == '/';
            if (!inComment || !keeping) {
                final var stripped = line.strip();
                if (keeping && conditionals.recoverMissingTarget(line, reader)) {
                    if (kept == source) {
                        kept = new ArrayList<>(source);
                    }
                    retain(source, origins, reader, number, line, frame.group(), frame.state());
                    continue;
                }
                if (branches.isEmpty() && conditionals.recoverUnmatchedEndif(line, reader)) {
                    if (kept == source) {
                        kept = new ArrayList<>(source);
                    }
                    retain(source, origins, reader, number, line, frame.group(), frame.state());
                    continue;
                }
                if (!branches.isEmpty() && (stripped.startsWith("endif::") || stripped.equals("else::[]") || stripped.startsWith("elsif::"))) {
                    final int top = branches.size() - 1;
                    final var branch = branches.get(top);
                    if (stripped.startsWith("endif::")) {
                        final int bracket = stripped.indexOf('[');
                        if (bracket > 0 && stripped.endsWith("]")) {
                            if (bracket != stripped.length() - 2) {
                                throw new IllegalArgumentException("Malformed preprocessor directive, text not permitted: '" + stripped + "'");
                            }
                            final var name = stripped.substring("endif::".length(), bracket);
                            if (!name.isEmpty() && !name.equalsIgnoreCase(branch.label())) {
                                throw new IllegalArgumentException("Mismatched preprocessor directive: '" + stripped + "', expected 'endif::" + branch.label() + "[]'");
                            }
                            branches.remove(top);
                            if (kept == source) {
                                kept = new ArrayList<>(source);
                            }
                            retain(source, origins, reader, number, line, frame.group(), frame.state());
                            continue;
                        }
                    } else {
                        final boolean holds = branch.parent() && !branch.held() && (stripped.equals("else::[]") ||
                                test(new Macro("ifdef", stripped.substring("elsif::".length(), stripped.indexOf('[')), Map.of(), false), "", known));
                        branches.set(top, new Branch(branch.name(), branch.label(), branch.parent(), branch.held() || holds, holds));
                        if (kept == source) {
                            kept = new ArrayList<>(source);
                        }
                        retain(source, origins, reader, number, line, frame.group(), frame.state());
                        continue;
                    }
                }
                if (conditionals.isDirective(line)) {
                    final int bracket = scanner.conditionalDirectiveBracket(line, 0);
                    final int separator = line.indexOf("::");
                    final var macro = new Macro(line.substring(0, separator), line.substring(separator + 2, bracket), Map.of(), false);
                    final var strippedLine = line.stripTrailing();
                    final var enclosed = strippedLine.substring(bracket + 1, strippedLine.length() - 1);
                    final boolean holds = keeping && test(macro, enclosed, known);
                    if (kept == source) {
                        kept = new ArrayList<>(source);
                    }
                    originalOffset = source.size();
                    retain(source, origins, reader, number, line, frame.group(), frame.state());
                    if (enclosed.isEmpty() || macro.name().equals("ifeval")) {
                        branches.add(new Branch(macro.name(), macro.label(), keeping, holds, holds));
                        continue;
                    }
                    if (!holds) {
                        continue;
                    }
                    line = enclosed;
                } else if (!keeping) {
                    if (kept == source) {
                        kept = new ArrayList<>(source);
                    }
                    retain(source, origins, reader, number, line, frame.group(), frame.state());
                    continue;
                }
            }
            if (!inComment) {
                if (line.startsWith("include::")) {
                    final var included = includes.sourceInclude(reader, documentState == state ? frame.state() : frame.state().with(documentState.configuration()), line, known, resolver);
                    if (included != null) {
                        frames.push(new Frame(included.reader(), included.state(), frame.group() == 0 ? ++group : frame.group()));
                        continue;
                    }
                } else if (line.startsWith("\\include::") && frame.state().readsIncludes() && line.stripTrailing().endsWith("]")) {
                    // Escape once at the source boundary, including in verbatim consumers.
                    line = line.substring(1);
                }
            }
            final int offset = originalOffset < 0 ? source.size() : originalOffset;
            if (kept == source && line != originalLine) {
                kept = new ArrayList<>(source);
            }
            final int keptOffset = kept.size();
            if (originalOffset < 0) {
                retain(source, origins, reader, number, originalLine, frame.group(), frame.state());
            }
            if (ranges.isEmpty() || ranges.get(ranges.size() - 1).origin() + keptOffset - ranges.get(ranges.size() - 1).offset() != offset) {
                ranges.add(new Reader.LineRange(keptOffset, offset));
            }
            if (kept != source) {
                kept.add(line);
            }
            if (headerName != null) {
                headerValue = headerPreview.continueValue(headerValue, line);
                if (!headerValue.endsWith("\\")) {
                    known.put(headerName, headerPreview.evaluate(headerValue, known));
                    headerName = null;
                    headerValue = null;
                }
                continue;
            }
            if (header != null && headerOffset < 0 && !rawParagraph && verbatim == null && !reader.isComment(line)) {
                if (firstContent && !line.isBlank() && !scanner.isBlockMetadataCandidate(line.trim())) {
                    firstContent = false;
                    inHeader = line.startsWith("= ") || line.startsWith("# ") || sibling.attributeEntry(line) != null;
                } else if (inHeader && line.isBlank()) {
                    // The facade owns the actual header grammar and its derived attributes. Commit that phase
                    // before expanding body targets or testing body conditionals, without replaying any include.
                    final var prefix = materialize(source, origins, kept, ranges, root);
                    final var committed = header.apply(prefix);
                    headerOffset = prefix.getLineOffset();
                    known = AttributeEnvironment.copyOf(committed);
                    documentState = includes.documentState(state, committed);
                }
            }
            if (rawParagraph) {
                // Once raw paragraph content has started, apparent attributes, titles, comments and fences
                // are data until the physical paragraph end. Includes/conditionals above still run normally.
                if (line.isBlank()) {
                    rawParagraph = false;
                }
            } else if (verbatim != null) {
                if (inComment ? reader.isCommentBlockDelimiter(line) && verbatim.equals(line.stripTrailing()) :
                        sibling.isDelimiterLine(line, verbatim)) {
                    verbatim = null;
                }
            } else if (reader.isCommentBlockDelimiter(line)) {
                verbatim = line.stripTrailing();
            } else if (line.isBlank() || reader.isComment(line)) {
                // Pending metadata survives comments and blank lines, just as in BlockEngine.
            } else if (classifier.isAttributes(line, true)) {
                if (pendingLeaf == StyledLeaf.NONE) {
                    pendingLeaf = StyledLeaf.of(options.parseBlockAttributes(
                            sibling.earlyAttributeReplacement(line.strip(), known)));
                }
            } else if (scanner.isBlockTitle(line)) {
                // A title is metadata, not the beginning of a styled raw paragraph.
            } else {
                final var stripped = line.strip();
                final var entry = sibling.attributeEntry(line.trim());
                if (entry != null) {
                    // Attribute entries before the first content line remain real entries.
                    if (header != null && inHeader && headerOffset < 0) {
                        final var name = entry.group("name");
                        final var unset = sibling.unsetAttributeName(name);
                        if (unset != null) {
                            known.remove(unset);
                        } else {
                            final var rawValue = entry.groupCount() == 3 ? entry.group("value") : null;
                            final var value = rawValue == null ? "" : rawValue.strip();
                            if (value.endsWith("\\")) {
                                headerName = name;
                                headerValue = value;
                            } else {
                                known.put(name, headerPreview.evaluate(value, known));
                            }
                        }
                    } else {
                        sibling.applyAttributeEntry(entry, known);
                    }
                    continue;
                }
                final boolean styledOpen = pendingLeaf != StyledLeaf.NONE && stripped.equals("--");
                if (pendingLeaf != StyledLeaf.NONE && !styledOpen) {
                    final var context = ParsingContext.blocks(reader.getFile(), reader, value -> true, null, frame.state(), known,
                            true, false, true, false, false, true, false, null, null);
                    if (classifier.probe(line, context).kind() == BlockClassifier.Kind.PARAGRAPH) {
                        rawParagraph = true;
                        pendingLeaf = StyledLeaf.NONE;
                        continue;
                    }
                }
                pendingLeaf = StyledLeaf.NONE;
                if (styledOpen) {
                    verbatim = "--";
                    continue;
                }
                if (!containers.isEmpty() && containers.peek().equals(stripped)) {
                    containers.pop();
                } else if (classifier.isCompoundDelimiter(stripped, '=') || stripped.equals("--") ||
                        classifier.isCompoundDelimiter(stripped, '*') || classifier.isCompoundDelimiter(stripped, '_') || stripped.startsWith("|===")) {
                    containers.push(stripped);
                }
                final var delimiter = sibling.verbatimDelimiter(line);
                if (delimiter != null && delimiter.length() > 4) {
                    verbatim = closesLongFence(frames, delimiter, containers.peek()) ? delimiter : null;
                } else {
                    verbatim = delimiter;
                }
            }
        }
        for (final var branch : branches) {
            if (branch.parent()) {
                warning.accept("Unterminated preprocessor conditional: '" + branch.name() + "::" + branch.label() + "[]'" +
                        (root.getFile() == null ? "" : " in '" + root.getFile() + "'"));
            }
        }
        final var result = materialize(source, origins, kept, ranges, root);
        for (int i = 0; i < headerOffset; i++) {
            result.nextLine();
        }
        return result;
    }

    private SourceReader materialize(final List<String> source, final Origins origins, final List<String> kept,
                                     final List<Reader.LineRange> ranges, final Reader root) {
        final var positions = new Positions(ranges, kept.size());
        final var result = new SourceReader(source, origins.snapshot(), positions, root, 0, false);
        if (source == kept) {
            return result;
        }
        List<String> next = null;
        for (int i = 0; i < kept.size(); i++) {
            if (source.get(i) != kept.get(i)) {
                if (next == null) {
                    next = result.getNextLines();
                }
                next.set(i, kept.get(i));
            }
            // Ordered substitutions consume the expanded inline body, while spans retain physical source.
            // Other source rewrites keep their existing lexical-input contract.
            final var original = source.get(positions.get(i));
            if (!original.equals(kept.get(i)) && conditionals.isDirective(original)) {
                if (result.conditionalLines.isEmpty()) {
                    result.conditionalLines = new HashMap<>();
                }
                result.conditionalLines.put(i, kept.get(i));
            }
        }
        if (kept.size() != source.size()) {
            result.keepNextLines(kept.size(), source.size(), ranges);
        }
        return result;
    }

    private boolean closesLongFence(final ArrayDeque<Frame> frames, final String delimiter, final String container) {
        // A long run is text/a rule unless its own block closes it. Bound the existing delimiter match by the
        // current container, so a delimiter in a different block cannot accidentally hide real assignments.
        for (final var frame : frames) {
            for (final var line : frame.reader().getNextLines()) {
                if (container != null && container.equals(line.strip())) {
                    return false;
                }
                if (sibling.isDelimiterLine(line, delimiter)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean test(final Macro macro, final String enclosed, final Map<String, String> attributes) {
        // read() exposes the existing condition grammar, including the facade's overridden ifeval rule.
        final var conditional = conditionals.read(macro, enclosed, new Reader(List.of("endif::[]")), attributes);
        return conditional.condition().test(key -> AttributeEnvironment.isExplicitlyUnset(attributes, key) ? null :
                attributes.getOrDefault(key, globals.get(key)));
    }

    private void retain(final List<String> source, final Origins origins, final Reader reader, final int number,
                        final String line, final int group, final IncludeState state) {
        source.add(line);
        origins.add(reader.getFile(), number, group, state);
    }

    private record Branch(String name, String label, boolean parent, boolean held, boolean keeping) {
    }

    private record Frame(Reader reader, IncludeState state, int group) {
    }

    // A run starts at an expanded physical offset. Its source line numbers advance by one.
    // Builders are local to expansion/projection; readers receive immutable snapshots, including header prefixes.
    private record Origin(int offset, Path file, int number, int group, IncludeState includes) {
    }

    private static final class Origins {
        // A lookup hint only; snapshots own their hint and every lookup validates a local copy.
        private int cursor;
        private List<Origin> runs;
        private int size;

        private Origins() {
            runs = new ArrayList<>();
        }

        private Origins(final List<Origin> runs, final int size) {
            this.runs = List.copyOf(runs);
            this.size = size;
        }

        private void add(final Path file, final int number, final int group, final IncludeState includes) {
            if (!runs.isEmpty()) {
                final var last = runs.get(runs.size() - 1);
                if (last.number() + size - last.offset() == number && last.group() == group &&
                        last.file() == file && last.includes() == includes) {
                    size++;
                    return;
                }
            }
            runs.add(new Origin(size++, file, number, group, includes));
        }

        private Origins snapshot() {
            return new Origins(runs, size);
        }

        private int size() {
            return size;
        }

        private Origin get(final int offset) {
            Objects.checkIndex(offset, size);
            // Repeated/forward reads usually stay in this run or advance to its immediate successor.
            // Bound this fast path to one step; rewinds and distant queries retain binary search.
            int index = cursor;
            if (index + 1 < runs.size() && runs.get(index + 1).offset() <= offset) {
                index++;
            }
            if (runs.get(index).offset() <= offset &&
                    (index + 1 == runs.size() || offset < runs.get(index + 1).offset())) {
                cursor = index;
                return runs.get(index);
            }
            int low = 0;
            int high = runs.size() - 1;
            while (low < high) {
                final int middle = (low + high + 1) >>> 1;
                if (runs.get(middle).offset() <= offset) {
                    low = middle;
                } else {
                    high = middle - 1;
                }
            }
            cursor = low;
            return runs.get(low);
        }

        private int number(final int offset) {
            final var run = get(offset);
            return run.number() + offset - run.offset();
        }
    }

    // Empty runs encode identity. Filtered virtual cursors retain only their existing contiguous ranges.
    private static final class Positions {
        private int cursor;
        private final List<Reader.LineRange> runs;
        private final int size;

        private Positions(final List<Reader.LineRange> runs, final int size) {
            this.runs = runs.size() == 1 && runs.get(0).offset() == 0 && runs.get(0).origin() == 0 ?
                    List.of() : List.copyOf(runs);
            this.size = size;
        }

        private int size() {
            return size;
        }

        private int get(final int offset) {
            Objects.checkIndex(offset, size);
            if (runs.isEmpty()) {
                return offset;
            }
            // Repeated/forward reads usually stay in this run or advance to its immediate successor.
            // Bound this fast path to one step; rewinds and distant queries retain binary search.
            int index = cursor;
            if (index + 1 < runs.size() && runs.get(index + 1).offset() <= offset) {
                index++;
            }
            if (runs.get(index).offset() <= offset &&
                    (index + 1 == runs.size() || offset < runs.get(index + 1).offset())) {
                cursor = index;
                final var run = runs.get(index);
                return run.origin() + offset - run.offset();
            }
            int low = 0;
            int high = runs.size() - 1;
            while (low < high) {
                final int middle = (low + high + 1) >>> 1;
                if (runs.get(middle).offset() <= offset) {
                    low = middle;
                } else {
                    high = middle - 1;
                }
            }
            cursor = low;
            final var run = runs.get(low);
            return run.origin() + offset - run.offset();
        }
    }

    /** A replayable expanded source, with physical provenance independent of its virtual cursor. */
    public static final class SourceReader extends Reader {
        private final Origins origins;
        private final Positions positions;
        private final List<String> sourceLines;
        private Map<Integer, String> conditionalLines = Map.of();
        private final int baseGroup;
        private final boolean listItem;

        private SourceReader(final List<String> lines, final Origins origins, final Positions positions,
                             final Reader parent, final int baseGroup, final boolean listItem) {
            super(lines, parent.getFile(), parent.getSourceListener());
            this.origins = origins;
            this.positions = positions;
            this.sourceLines = List.copyOf(lines);
            this.baseGroup = baseGroup;
            this.listItem = listItem;
        }

        public boolean listItem() {
            return listItem;
        }

        @Override
        public String sourceLine(final int offset) {
            return conditionalLines.getOrDefault(offset, sourceLines.get(positions.get(offset)));
        }

        /** Physical provenance at a virtual cursor offset, including filtered source positions. */
        public SourceSpan originAtOffset(final int offset) {
            final int position = positions.get(offset) + 1;
            if (getOriginalLines() == null) {
                final var origin = origins.get(position - 1);
                final int number = origins.number(position - 1);
                return new SourceSpan(origin.file(), number, number, sourceLine(offset));
            }
            return span(position, position);
        }

        public Path document(final int offset) {
            return offset >= 0 && offset < positions.size() ? origins.get(positions.get(offset)).file() : getFile();
        }

        public IncludeState includes(final int offset) {
            return offset >= 0 && offset < positions.size() ? origins.get(positions.get(offset)).includes() : new IncludeState(0, false);
        }

        private boolean included(final int line) {
            return line > 0 && line <= origins.size() && origins.get(line - 1).group() != 0;
        }

        public boolean endsIncludedFragment(final int line) {
            if (!included(line)) {
                return false;
            }
            return line == origins.size() || origins.get(line - 1).group() != origins.get(line).group();
        }

        public boolean continuesIncludedFragment(final int offset) {
            if (offset < 1 || offset >= positions.size()) {
                return false;
            }
            final int group = origins.get(positions.get(offset - 1)).group();
            return group != 0 && group != baseGroup && origins.get(positions.get(offset)).group() == group;
        }

        /** Only a fragment entered by the item can extend its ownership across a blank line. */
        public boolean continuesIncludedFragment(final int offset, final int ownerOffset) {
            return continuesIncludedFragment(offset) && ownerOffset >= 0 && ownerOffset < positions.size() &&
                    origins.get(positions.get(ownerOffset)).group() != origins.get(positions.get(offset)).group();
        }

        public int group(final int from, final int to) {
            int group = -1;
            for (int i = from; i < Math.min(to, positions.size()); i++) {
                if (sourceLines.get(positions.get(i)).isBlank()) {
                    continue;
                }
                final var origin = origins.get(positions.get(i));
                if (group < 0) {
                    group = origin.group();
                } else if (group != origin.group()) {
                    return 0;
                }
            }
            return group == baseGroup ? 0 : Math.max(0, group);
        }

        /** Carries offsets captured by the owning block/list consumer; no source is rescanned or resolved here. */
        public SourceReader project(final List<String> lines, final List<Integer> offsets, final boolean item) {
            return project(lines, offsets, item, item && !offsets.isEmpty() ? offsets.get(0) : -1);
        }

        SourceReader project(final List<String> lines, final List<Integer> offsets, final boolean item, final int owner) {
            final var projected = new Origins();
            List<String> physical = lines;
            final var expanded = new HashMap<Integer, String>();
            boolean mixedOrigins = false;
            final int base = owner >= 0 && owner < positions.size() ? origins.get(positions.get(owner)).group() : baseGroup;
            Path firstFile = null;
            int firstGroup = -1;
            for (int i = 0; i < lines.size(); i++) {
                final int offset = offsets.get(i);
                final boolean captured = offset >= 0 && offset < positions.size();
                final var origin = captured ? origins.get(positions.get(offset)) : null;
                final var file = captured ? origin.file() : getFile();
                final int group = captured ? origin.group() : base;
                if (i == 0) {
                    firstFile = file;
                    firstGroup = group;
                } else {
                    mixedOrigins |= firstGroup != group || !Objects.equals(firstFile, file);
                }
            }
            for (int i = 0; i < lines.size(); i++) {
                final int offset = offsets.get(i);
                if (conditionalLines.containsKey(offset)) {
                    // Consumers may strip list syntax. Their projected body is the stage input,
                    // but source callbacks must still see the physical directive, never that body.
                    // The constructor owns its snapshots; only rewrites need an intermediate copy.
                    if (physical == lines) {
                        physical = new ArrayList<>(lines);
                    }
                    physical.set(i, sourceLines.get(positions.get(offset)));
                    expanded.put(i, lines.get(i));
                }
                if (offset >= 0 && offset < positions.size()) {
                    final int position = positions.get(offset);
                    final var origin = origins.get(position);
                    // Single-origin projections use relative coordinates; mixed scopes keep physical numbers.
                    projected.add(origin.file(), mixedOrigins ? origins.number(position) : i + 1,
                            origin.group(), origin.includes());
                } else {
                    projected.add(getFile(), i + 1, base, new IncludeState(0, false));
                }
            }
            // Transfer this private completed builder, but do not retain its spare mutable capacity.
            projected.runs = List.copyOf(projected.runs);
            final var result = new SourceReader(physical, projected, new Positions(List.of(), lines.size()), this, base, item);
            result.conditionalLines = expanded;
            if (!expanded.isEmpty()) {
                final var next = result.getNextLines();
                for (final var entry : expanded.entrySet()) {
                    next.set(entry.getKey(), entry.getValue());
                }
            }
            return result;
        }

        public SourceSpan span(final int start, final int end) {
            if (start < 1 || start > origins.size()) {
                return null;
            }
            final var lines = getOriginalLines();
            int last = Math.min(end, origins.size());
            while (last > start && lines.get(last - 1).isBlank()) {
                last--;
            }
            if (last < start) {
                return null;
            }
            final var first = origins.get(start - 1);
            int sameFileEnd = start;
            while (sameFileEnd < last && Objects.equals(first.file(), origins.get(sameFileEnd).file())) {
                sameFileEnd++;
            }
            return new SourceSpan(first.file(), origins.number(start - 1), origins.number(sameFileEnd - 1),
                    String.join("\n", lines.subList(start - 1, sameFileEnd)));
        }
    }
}
