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

import io.yupiik.asciidoc.model.Admonition;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.OrderedList;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.engine.SourceStream;
import io.yupiik.asciidoc.parser.engine.SourceSupport;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static io.yupiik.asciidoc.parser.block.BlockProjection.keepsParagraphs;
import static io.yupiik.asciidoc.parser.block.BlockProjection.paragraphElement;
import static io.yupiik.asciidoc.parser.engine.SourceSupport.reportSource;
import static io.yupiik.asciidoc.parser.engine.SourceSupport.sourceSpan;

/** Ordered/unordered list items and continuation state, scoped to the current source sequence. */
public final class ListParser {
    private final TextScanner scanner;
    private final ParserSibling sibling;
    private final OptionsParser optionParser;
    private final BlockClassifier classifier;

    public ListParser(final TextScanner scanner, final ParserSibling sibling, final OptionsParser optionParser, final BlockClassifier classifier) {
        this.scanner = scanner;
        this.sibling = sibling;
        this.optionParser = optionParser;
        this.classifier = classifier;
    }

    public record Content(List<String> lines, List<Integer> offsets) {
    }

    /** The item's physical source offsets are collected during the same forward read as its text. */
    public static final class ItemContent {
        private final StringBuilder text;
        private final List<Integer> offsets = new ArrayList<>();
        private boolean principal;

        public ItemContent(final String first, final int offset) {
            text = new StringBuilder(first);
            principal = !first.isBlank();
            offsets.add(offset);
        }

        private void appendLine(final String line, final int offset) {
            text.append('\n').append(line);
            offsets.add(offset);
        }

        private String text() {
            return text.toString();
        }

        private void replaceText(final String value) {
            text.setLength(0);
            text.append(value);
        }

        public Content content() {
            final var lines = List.of(text.toString().split("\n"));
            return new Content(lines, List.copyOf(offsets.subList(0, lines.size())));
        }
    }

    public record Context(Function<Content, List<Element>> content,
                          Function<List<String>, List<Element>> blocks, Function<String, List<Element>> terms,
                          Function<Element, Element> unwrap, boolean broad) {
    }

    private static final Function<String, ListMarkers.Match> ORDERED_LIST_PREFIX = ListMarkers::ordered;

    public DescriptionList description(final Reader reader, final Context context, final String prefix,
                                       final Map<String, String> options) {
        final var children = new ArrayList<Map.Entry<Element, Element>>(2);
        final var groupedWithPrevious = new ArrayList<Boolean>();
        final var principals = new ArrayList<ParsingOptions.DescriptionPrincipal>();
        int emptyTermOffset = -2;
        String next;
        ListMarkers.Description matcher;
        final var currentMarker = prefix.trim();
        final int currentLevel = prefix.length() - 1 /*ending space*/;
        Element last = null;
        Element lastTerm = null;
        while ((next = nextDescriptionLine(reader, currentMarker)) != null && (matcher = ListMarkers.description(next)) != null && !next.isBlank()) {
            final var marker = matcher.marker();
            final var level = marker.length();
            final var sameFamily = marker.charAt(0) == currentMarker.charAt(0);
            if (sameFamily && level < currentLevel) { // go back to parent
                break;
            }
            if (sameFamily && level == currentLevel) { // a new item
                final var content = matcher.content().stripLeading();
                final int termOffset = reader.getLineOffset() - 1;
                final var buffer = new ItemContent(content, reader.getLineOffset() - 1);
                // Description text has the same first-logical-item and continuation context as other lists.
                // In particular, '+' separates attached blocks; it is not inline description text.
                readContinuation(reader, line -> ListMarkers.description(line) != null, buffer, context.broad(), l -> false, true);
                final var element = context.content().apply(buffer.content());
                final var unwrapped = context.unwrap().apply(element.size() == 1 && element.get(0) instanceof Paragraph p ? p : new Paragraph(element, Map.of()));
                if (buffer.principal && !element.isEmpty()) {
                    final var principal = element.size() == 1 ? unwrapped : element.get(0);
                    principals.add(new ParsingOptions.DescriptionPrincipal(principal,
                            principal instanceof Paragraph p ? p.children().size() : 1));
                }
                final var key = context.terms().apply(matcher.name());
                lastTerm = key.size() == 1 ? key.get(0) : new Paragraph(key, Map.of("nowrap", "true"));
                children.add(Map.entry(lastTerm, unwrapped));
                groupedWithPrevious.add(emptyTermOffset >= 0);
                emptyTermOffset = buffer.text().isBlank() ? termOffset : -2;
                last = unwrapped;
            } else { // nested (different family or longer marker)
                reader.rewind();
                final String nestedPrefix;
                if (sameFamily) {
                    nestedPrefix = prefix.charAt(0) + prefix;
                } else {
                    nestedPrefix = marker + " ";
                }
                final var nestedList = description(reader, context, nestedPrefix, Map.of());
                emptyTermOffset = -2;
                if (!nestedList.children().isEmpty() && last != null) {
                    final var holder = new ArrayList<Element>(List.of(last));
                    addCollapsingChildOnParent(holder, nestedList);
                    for (int i = 0; i < principals.size(); i++) {
                        final var principal = principals.get(i);
                        if (principal.element() == last) {
                            principals.set(i, new ParsingOptions.DescriptionPrincipal(holder.get(0), principal.inlineChildren()));
                        }
                    }
                    last = holder.get(0);
                    children.set(children.size() - 1, Map.entry(lastTerm, last));
                }
            }
        }
        if (next != null) {
            reader.rewind();
        }
        return new DescriptionList(DescriptionEntries.copyOf(children, groupedWithPrevious),
                principals.isEmpty() ? options : ParsingOptions.retainDescriptionPrincipals(options, principals));
    }

    private String nextDescriptionLine(final Reader reader, final String marker) {
        final var line = reader.nextLine();
        if (line == null || !line.isBlank()) {
            return line;
        }
        int consumed = 0;
        String after;
        while ((after = reader.nextLine()) != null) {
            consumed++;
            if (!after.isBlank()) {
                final var match = ListMarkers.description(after);
                if (match != null && marker.equals(match.marker())) {
                    return after;
                }
                break;
            }
        }
        for (int i = 0; i < consumed; i++) {
            reader.rewind();
        }
        return line;
    }

    public UnOrderedList unordered(final Reader reader, final Context context, final String options, final String prefix,
                                             final Function<String, ListMarkers.Match> pattern) {
        return parseList(
                reader, context, options, prefix, pattern, "wildcard",
                UnOrderedList::children, UnOrderedList::new);
    }

    public OrderedList ordered(final Reader reader, final Context context, final String options, final String prefix) {
        return parseList(
                reader, context, options, prefix, ORDERED_LIST_PREFIX, "dots",
                OrderedList::children, OrderedList::new);
    }

    private <T extends Element> T parseList(final Reader reader, final Context context, final String options, final String prefix,
                                            final Function<String, ListMarkers.Match> markers, final String captureName,
                                            final Function<T, List<Element>> childrenAccessor,
                                            final BiFunction<List<Element>, Map<String, String>, T> factory) {
        return parseList(reader, context, options, prefix, markers, captureName, childrenAccessor, factory, List.of());
    }

    private <T extends Element> T parseList(final Reader reader, final Context context, final String options, final String prefix,
                                           final Function<String, ListMarkers.Match> markers, final String captureName,
                                           final Function<T, List<Element>> childrenAccessor,
                                           final BiFunction<List<Element>, Map<String, String>, T> factory,
                                           final List<String> ancestors) {
        final var children = new ArrayList<Element>(2);
        String next;
        String nextStripped;
        ListMarkers.Match matcher;
        boolean isChecklist = false;
        final int currentLevel = prefix.length() - 1 /*ending space*/;
        final var currentMarker = prefix.substring(0, currentLevel);
        while ((next = nextListLine(reader, markers, captureName)) != null && (matcher = markers.apply((nextStripped = next.trim()))) != null && !next.isBlank()) {
            if (ancestors.contains(matcher.marker())) { // marker identity, not its length, identifies an enclosing list
                break;
            }
            if (matcher.marker().equals(currentMarker)) { // a new item
                final var markerLen = "dots".equals(captureName) ?
                        matcher.prefix().length() + matcher.marker().length() :
                        prefix.length();
                final var buffer = new ItemContent(nextStripped.substring(markerLen).stripLeading(), reader.getLineOffset() - 1);
                readContinuation(reader, l -> markers.apply(l.trim()) != null, buffer, context.broad(), l -> {
                    final var nested = markers.apply(l.trim());
                    return nested != null && !nested.marker().equals(currentMarker) && !ancestors.contains(nested.marker());
                });

                final var rawContent = buffer.text();
                final var isCheckItem = rawContent.length() >= 4 && rawContent.charAt(0) == '[' &&
                        rawContent.charAt(2) == ']' && rawContent.charAt(3) == ' ' &&
                        (rawContent.charAt(1) == ' ' || rawContent.charAt(1) == 'x' || rawContent.charAt(1) == '*');
                final boolean isChecked;
                if (isCheckItem) {
                    isChecklist = true;
                    isChecked = rawContent.charAt(1) != ' ';
                    buffer.replaceText(rawContent.substring(4));
                } else {
                    isChecked = false;
                }

                final var elements = context.content().apply(buffer.content());
                if (isCheckItem) {
                    children.add(new Paragraph(elements, isChecked ? Map.of("checkbox", "true", "checked", "true") : Map.of("checkbox", "true")));
                } else if (!elements.isEmpty()) {
                    children.add(elements.size() > 1 ? new Paragraph(elements, Map.of()) : elements.get(0));
                }
            } else { // nested
                reader.rewind();
                final var parents = new ArrayList<>(ancestors);
                parents.add(currentMarker);
                final var nestedList = parseList(
                        reader, context, null, matcher.marker() + " ",
                        markers, captureName, childrenAccessor, factory, parents);
                if (!childrenAccessor.apply(nestedList).isEmpty()) {
                    addCollapsingChildOnParent(children, nestedList);
                }
            }
        }
        if (next != null) {
            reader.rewind();
        }
        Map<String, String> listOptions = options == null ? Map.of() : optionParser.parseOptions(options);
        if (isChecklist) {
            final var merged = new HashMap<>(listOptions);
            merged.put("checklist", "true");
            listOptions = Map.copyOf(merged);
        }
        return factory.apply(children, listOptions);
    }

    private String nextListLine(final Reader reader, final Function<String, ListMarkers.Match> markers, final String family) {
        final var line = reader.nextLine();
        if (line == null || !line.isBlank()) {
            return line;
        }
        int consumed = 0;
        String after;
        while ((after = reader.nextLine()) != null) {
            consumed++;
            if (!after.isBlank()) {
                final var match = markers.apply(after.trim());
                if (match != null && ("dots".equals(family) ? match.prefix().isEmpty() && match.marker().charAt(0) == '.' :
                        match.marker().charAt(0) != '-' || match.marker().length() == 1)) {
                    return after;
                }
                break;
            }
        }
        for (int i = 0; i < consumed; i++) {
            reader.rewind();
        }
        return line;
    }

    private enum ContinuationState {
        TEXT, ATTACHED, METADATA
    }

    // reads the rest of a list item - text wrapping on the next lines, blocks attached with `+` - until a blank
    // line or the next item (stopsAt); shared by the ordered, unordered and callout lists
    public void readContinuation(final Reader reader, final Predicate<String> stopsAt, final ItemContent buffer, final boolean broad) {
        readContinuation(reader, stopsAt, buffer, broad, l -> false);
    }

    private void readContinuation(final Reader reader, final Predicate<String> stopsAt, final ItemContent buffer,
                                  final boolean broad, final Predicate<String> nestedMarker) {
        readContinuation(reader, stopsAt, buffer, broad, nestedMarker, false);
    }

    private void readContinuation(final Reader reader, final Predicate<String> stopsAt, final ItemContent buffer,
                                  final boolean broad, final Predicate<String> nestedMarker, final boolean description) {
        String next;
        String needed = null;
        boolean rule = false;
        boolean comment = false;
        boolean commentDetached = false;
        var state = ContinuationState.TEXT;
        int metadataBlanks = 0;
        boolean nestedHandoff = false;
        boolean descriptionText = !buffer.text().isBlank();
        // An empty term line still owns the description's principal paragraph.
        // Indentation there is list layout, unlike indentation in an attached block.
        boolean principalText = description || !buffer.text().isBlank();
        while ((next = reader.nextLine()) != null) {
            if (description && !comment && needed == null && state == ContinuationState.TEXT && descriptionText &&
                    classifier.isAttributes(next, broad)) {
                // Metadata without '+' belongs to the next sibling block, not the description paragraph.
                break;
            }
            if (!next.isBlank()) {
                metadataBlanks = 0;
            }
            // Comment state belongs to this forward source read, not a rescan of the assembled item's suffix.
            if (needed == null && reader.isCommentBlockDelimiter(next)) {
                commentDetached = state != ContinuationState.TEXT;
                comment = !comment;
                buffer.appendLine(next, reader.getLineOffset() - 1);
                continue;
            }
            if (comment) {
                buffer.appendLine(next, reader.getLineOffset() - 1);
                continue;
            }
            if (needed != null && sibling.isDelimiterLine(next, needed)) {
                if (needed.equals(scanner.stripTrailingAscii(next))) {
                    needed = null;
                } else {
                    rule = opensNoBlock(needed, reader, broad);
                }
            } else if ((needed == null || rule) && isBlock(next, reader, broad)) {
                if (commentDetached) {
                    break;
                }
                final var codeFence = classifier.codeFence(next);
                needed = codeFence == null ? next : codeFence;
                principalText = false;
                rule = opensNoBlock(needed, reader, broad);
                if (rule) {
                    // A rule is a complete attached block, not a delimiter awaiting a close.
                    // The next blank ends the item for every list family.
                    needed = null;
                }
            } else if (needed == null && next.isBlank()) {
                if (commentDetached) {
                    break;
                }
                if (state != ContinuationState.TEXT && ++metadataBlanks == 2) {
                    break;
                }
                // A list originating inside an include does not own its sibling paragraphs.
                // A fragment entered from an enclosing item still retains its compatibility envelope.
                if (state != ContinuationState.TEXT || description && !descriptionText ||
                        !description && reader instanceof SourceStream.SourceReader source &&
                                source.continuesIncludedFragment(reader.getLineOffset(), buffer.offsets.get(0))) {
                    buffer.appendLine("", reader.getLineOffset() - 1);
                    continue;
                }
                break;
            } else if (needed == null && "+".equals(next.strip())) {
                // A second continuation marker must not detach metadata from the block it describes.
                if (state != ContinuationState.METADATA) {
                    buffer.appendLine("", reader.getLineOffset() - 1);
                    state = ContinuationState.ATTACHED;
                }
                principalText = false;
                commentDetached = false;
                metadataBlanks = 0;
                continue;
            } else if (needed == null && stopsAt.test(next)) {
                if (nestedMarker.test(next) && (nestedHandoff || state == ContinuationState.METADATA)) {
                    // Pending metadata and the deeper list must reach block dispatch in one source envelope.
                    nestedHandoff = true;
                } else {
                    break;
                }
            }
            final boolean metadata = classifier.isAttributes(next, broad) || scanner.isBlockTitle(next);
            if (description && metadata) {
                principalText = false;
            }
            if (description && principalText && state == ContinuationState.TEXT && needed == null &&
                    !reader.isComment(next) && !next.isBlank()) {
                buffer.principal = true;
            }
            buffer.appendLine(principalText && state == ContinuationState.TEXT && needed == null ?
                    scanner.stripLeadingAscii(next) : next, reader.getLineOffset() - 1);
            if (description && !metadata && !reader.isComment(next) && !next.isBlank()) {
                descriptionText = true;
            }
            if (needed == null && reader.isComment(next) && state != ContinuationState.TEXT) {
                commentDetached = true;
            }
            if (state != ContinuationState.TEXT && metadata) {
                state = ContinuationState.METADATA;
            }
            if (needed != null || !(metadata || reader.isComment(next))) {
                state = ContinuationState.TEXT;
            }
        }
        if (next != null) {
            reader.rewind();
        }
    }

    // the line opens a block of a list item or a description, or is a horizontal rule; reader is right after it
    public boolean isBlock(final String line, final Reader reader, final boolean broad) {
        return classifier.isCompoundDelimiter(line, '=') || line.startsWith("|===") || classifier.codeFence(line) != null || line.equals(sibling.verbatimDelimiter(line, reader, 0)) ||
                "--".equals(line) || classifier.isCompoundDelimiter(line, '*') || classifier.isCompoundDelimiter(line, '_') ||
                classifier.isRule(line);
    }

    // a horizontal rule (''', ---, ***, ___, or a run of dashes that no later line closes) opens no block, so the next
    // delimiter line replaces the wait it started, as on master; the reader is right after the line
    public boolean opensNoBlock(final String line, final Reader reader, final boolean broad) {
        return classifier.isRule(line) && !classifier.isCompoundDelimiter(line, '_') && !classifier.isCompoundDelimiter(line, '*') && sibling.verbatimDelimiter(line, reader, 0) == null;
    }

    private void addCollapsingChildOnParent(final List<Element> children, final Element elt) {
        if (!children.isEmpty()) {
            final int lastIdx = children.size() - 1;
            final var last = children.get(lastIdx);
            if (last instanceof Paragraph p) {
                children.set(
                        lastIdx,
                        new Paragraph(Stream.concat(p.children().stream(), Stream.of(elt)).toList(), p.options()));
            } else if (last instanceof Text t) {
                children.set(
                        lastIdx,
                        new Paragraph(Stream.of(last, elt).toList(), t.options()));
            } else {
                children.add(elt);
            }
        } else {
            children.add(elt);
        }
    }

    public List<Element> parseItemContent(final ParsingContext context,
            final ParagraphParser paragraphParser,
            final ParagraphParser.LineParser firstLine,
            final ParagraphParser.LineParser tailLine,
            final Map<String, String> globalAttributes) {
        final var document = context.document();
        final var reader = context.reader();
        final var resolver = context.resolver();
        final var includes = context.includes();
        final var attributes = context.attributes();
        final var descriptionDelimiters = context.descriptionDelimiters();
        final var broad = context.broad();
        final var grammar = context.source();
        final int start = reader.getLineNumber();
        final boolean[] first = {true};
        final var paragraph = paragraphParser.parse(ParsingContext.blocks(document, reader, l -> true, resolver, includes, attributes,
                true, false, false, false, true, broad, descriptionDelimiters, grammar,
                                grammar.sourceProjector()), null, ParagraphParser.LineParser.staged((line, opts) -> {
            final boolean itemText = first[0];
            first[0] = false;
            // This callback still belongs to the principal paragraph. A physical tail
            // does not start an admonition without a blank/continuation boundary.
            // Separated blocks are dispatched below through grammar.blocks instead.
            return (itemText || isAdmonitionContinuation(line) ? firstLine : tailLine).parse(line, opts);
        }), true);
        final int end = reader.getLineNumber() - 1;
        final var tailElements = new ArrayList<Element>();
        final var tailSpans = new ArrayList<SourceSpan>();
        final BiConsumer<List<Element>, List<SourceSpan>> report = reader.getSourceListener() == null ? null : (elements, spans) -> {
            tailElements.addAll(elements);
            tailSpans.addAll(spans);
        };
        final var remaining = grammar.blocks(ParsingContext.blocks(document, reader, l -> true, resolver,
                reader instanceof SourceStream.SourceReader ? new IncludeState(includes.depth(), false) : includes, attributes,
                true, false, keepsParagraphs(attributes, globalAttributes), false, true, broad, descriptionDelimiters, grammar,
                                        grammar.sourceProjector())
                .projection(paragraph.children().isEmpty(), report));
        if (paragraph.children().isEmpty()) {
            if (reader.getSourceListener() != null) {
                reportSource(reader.getSourceListener(), tailElements, tailSpans);
            }
            return remaining;
        }
        final var element = paragraphElement(paragraph, !remaining.isEmpty() && keepsParagraphs(attributes, globalAttributes));
        if (reader.getSourceListener() != null) {
            tailElements.add(0, element);
            tailSpans.add(0, sourceSpan(reader, start, end));
            reportSource(reader.getSourceListener(), tailElements, tailSpans);
        }
        final var result = new ArrayList<Element>(remaining.size() + 1);
        result.add(element);
        result.addAll(remaining);
        return result;
    }

    private boolean isAdmonitionContinuation(final String line) {
        final int labelEnd = line.indexOf(": ");
        if (labelEnd < 3 || labelEnd > 9) {
            return false;
        }
        for (final var level : Admonition.Level.values()) {
            if (line.startsWith(level.name() + ": ")) {
                return true;
            }
        }
        return false;
    }
}
