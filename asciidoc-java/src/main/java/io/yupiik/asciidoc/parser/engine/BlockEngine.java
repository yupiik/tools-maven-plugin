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

import io.yupiik.asciidoc.model.Admonition;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.HorizontalRule;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.OrderedList;
import io.yupiik.asciidoc.model.PageBreak;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.SourceListener;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.block.BlockClassifier;
import io.yupiik.asciidoc.parser.block.BlockProjection;
import io.yupiik.asciidoc.parser.block.DelimitedBlockParser;
import io.yupiik.asciidoc.parser.block.ListMarkers;
import io.yupiik.asciidoc.parser.block.ListParser;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.block.ParagraphParser;
import io.yupiik.asciidoc.parser.block.StyledLeaf;
import io.yupiik.asciidoc.parser.inline.InlineModel;
import io.yupiik.asciidoc.parser.inline.InlineParser;
import io.yupiik.asciidoc.parser.inline.InlineReplacementStage;
import io.yupiik.asciidoc.parser.internal.IncludeConfiguration;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.preprocessor.ConditionalParser;
import io.yupiik.asciidoc.parser.preprocessor.IncludeParser;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.SelectedFieldProgram;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import io.yupiik.asciidoc.parser.table.TableCellParser;
import io.yupiik.asciidoc.parser.table.TableCellReader;
import io.yupiik.asciidoc.parser.table.TableParser;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.extension.ParserRegistry;

import static io.yupiik.asciidoc.parser.block.BlockProjection.paragraphElement;
import static io.yupiik.asciidoc.parser.block.BlockProjection.unwrapBlock;
import static io.yupiik.asciidoc.parser.engine.SourceSupport.isListItemReader;
import static io.yupiik.asciidoc.parser.engine.SourceSupport.listItemReader;
import static io.yupiik.asciidoc.parser.engine.SourceSupport.reportSource;
import static io.yupiik.asciidoc.parser.engine.SourceSupport.sourceSpan;
import static io.yupiik.asciidoc.parser.engine.SourceSupport.subReader;
import static java.util.Collections.newSetFromMap;
import static java.util.Optional.of;

/**
 * Default block pipeline. Parser components are reusable; pending metadata belongs to this parse
 * only.
 */
public final class BlockEngine {
    private final ParserRegistry registry;
    private final SourceProjector sourceProjector = new SourceProjector();

    public boolean registeredBlockAhead(final ParsingContext context, final String line) { return registry.recognizesBlock(context, line); }
    public boolean hasExtensions() {
        return registry.hasInline();
    }

    public SourceProjector sourceProjector() {
        return sourceProjector;
    }

    private final TextScanner scanner;
    private final ParserSibling sibling;
    private final OptionsParser options;
    private final BlockClassifier classifier;

    private final Map<String, String> globalAttributes;
    private final boolean broad;
    private final InlineParser inlineParser;
    private final ParagraphParser paragraphParser;
    private final ListParser listParser;
    private final TableParser tableParser;
    private final TableCellParser cellParser;
    private final DelimitedBlockParser delimited;
    private final ConditionalParser conditionals;
    private static final Set<String> VERBATIM_SUBS = Set.of("specialcharacters", "callouts");
    private static final List<String> ADMONITION_PREFIXES = Arrays.stream(Admonition.Level.values())
            .map(level -> level.name() + ": ").toList();
    private static final Set<String> NATIVE_BLOCK_MACROS = Set.of("image", "audio", "video", "toc");
    private static final Function<String, ListMarkers.Match> UNORDERED_LIST_PREFIX = ListMarkers::unordered;
    private static final Function<String, ListMarkers.Match> UNORDERED_LIST2_PREFIX = line -> ListMarkers.unordered(line, '-');

    public BlockEngine(final TextScanner scanner, final ParserSibling sibling, final OptionsParser options) {
        this(scanner, sibling, options, Map.of(), message -> { }, true);
    }

    public BlockEngine(final TextScanner scanner,
            final ParserSibling sibling,
            final OptionsParser options,
            final Map<String, String> globals,
            final Consumer<String> warning,
            final boolean broad) {
        this(
                scanner,
                sibling,
                options,
                globals,
                warning,
                broad,
                new ParserRegistry.Builder().snapshot());
    }

    public BlockEngine(
            final TextScanner scanner,
            final ParserSibling sibling,
            final OptionsParser options,
            final Map<String, String> globals,
            final Consumer<String> warning,
            final boolean broad,
            final ParserRegistry registry) {
        this.registry = registry;
        this.scanner = scanner;
        this.sibling = sibling;
        this.options = options;
        this.classifier = new BlockClassifier(scanner, sibling);
        this.globalAttributes = globals;
        this.broad = broad;
        this.conditionals = new ConditionalParser(scanner, sibling, globals, warning);
        final var includes = new IncludeConfiguration(globals);
        final var includeParser = new IncludeParser(scanner, sibling, options, includes, conditionals, globals, warning, broad, this);
        this.inlineParser = new InlineParser(scanner, sibling, options, includes, globals, warning, includeParser, conditionals, broad,
                        registry);
        this.paragraphParser = new ParagraphParser(scanner, sibling, classifier, globals, inlineParser.lexicalOwner());
        this.listParser = new ListParser(scanner, sibling, options, classifier);
        this.tableParser = new TableParser(scanner);
        this.cellParser = new TableCellParser(scanner, sibling, includeParser, globals, broad, this);
        this.delimited = new DelimitedBlockParser(scanner, sibling, includeParser, inlineParser, paragraphParser, listParser, conditionals, globals, broad, this, this::parseItemContent, warning);
    }

    public List<Element> blocks(final ParsingContext context) {
        return parse(context);
    }

    public List<Element> sectionBody(final ParsingContext context, final int headingOffset) {
        final int ownerGroup = context.reader() instanceof SourceStream.SourceReader source ?
                source.group(headingOffset, headingOffset + 1) : 0;
        return parse(context, ownerGroup);
    }

    public Paragraph paragraph(final ParsingContext context, final Map<String, String> options) {
        context.source();
        return parseParagraph(context, options);
    }

    public List<Element> parse(final ParsingContext context) {
        return parse(context, 0);
    }

    private List<Element> parse(final ParsingContext context, final int ownerGroup) {
        context.source(); // Reject lexical scopes before accessing a block cursor.
        final var state = new State(context);
        final var reader = context.reader();
        final var listener = reader.getSourceListener();
        final var spans = listener == null ? null : new ArrayList<SourceSpan>(8);
        while (true) {
            if (spans != null && spans.size() < state.elements.size()) {
                final var span = sourceSpan(reader, state.spanStart, reader.getLineNumber() - 1);
                while (spans.size() < state.elements.size()) {
                    spans.add(span);
                }
            }
            final var raw = reader.skipCommentsAndEmptyLines();
            if (raw == null) {
                break;
            }
            final boolean continuesText = state.textAhead && !reader.skippedParagraphEnd();
            state.textAhead = false;
            state.spanStart = reader.getLineNumber() - 1;
            if (!context.continues().test(raw) && !(raw.startsWith("=") && delimited.isFloatingTitle(state.options))) {
                reader.rewind();
                if (state.lastOptions == reader.getLineNumber()) {
                    reader.rewind();
                }
                break;
            }
            final var classified = classifier.probe(raw, context);
            // An ordinary heading stays text in a list item, but a floating heading is an attached block.
            final var probe = context.listItem() && classified.kind() == BlockClassifier.Kind.PARAGRAPH &&
                    delimited.isFloatingTitle(state.options) && isListItemFloatingHeading(raw, classified.stripped()) ?
                    new BlockClassifier.Probe(BlockClassifier.Kind.SECTION, classified.stripped(), null) : classified;
            final boolean rawLeaf = StyledLeaf.of(state.options).accepts(probe.kind()) &&
                    sibling.attributeEntry(probe.stripped()) == null;
            final var replaced = rawLeaf || probe.kind() == BlockClassifier.Kind.PARAGRAPH ? raw : sibling.earlyAttributeReplacement(raw, context.attributes());
            if (!Objects.equals(raw, replaced)) {
                reader.setPreviousValue(replaced);
            }
            if (probe.kind() == BlockClassifier.Kind.MARKDOWN_HEADING) {
                final int level = scanner.runLength(probe.stripped(), 0, '#');
                if (level < probe.stripped().length() && probe.stripped().charAt(level) == ' ') {
                    final int capped = Math.min(level, 6);
                    reader.setPreviousValue("=".repeat(capped) + " " + probe.stripped().substring(capped).strip());
                    reader.rewind();
                    continue;
                }
            }
            switch (probe.kind()) {
                case ATTRIBUTES -> {
                    if ("[abstract]".equals(probe.stripped())) {
                        state.options = merge(state.options, Map.of("role", "abstract"));
                    } else {
                        final var line = sibling.unescapeAttributeReferences(replaced.strip());
                        final var parsed = options.parseBlockAttributes(line);
                        final var title = parsed.get("title");
                        final var lexical = options.parseBlockAttributes(raw.strip());
                        final var field = NormalSubstitutionProgram.fieldFrom(lexical, "title");
                        final var visible = title == null ? parsed : merge(
                                Map.of("title", sibling.unescapeAttributeReferences(sibling.earlyAttributeReplacement(title, context.attributes()))), parsed);
                        state.options = merge(state.options, field == null ? visible :
                                NormalSubstitutionProgram.retainField(visible, "title",
                                        field.bind(context.attributes(), globalAttributes, scanner, inlineParser.lexicalOwner())));
                        state.lastOptions = reader.getLineNumber();
                        state.verse = state.verse || scanner.isVerseStyle(line);
                        state.verbatim = state.verbatim || state.verse || scanner.isVerbatimStyle(line);
                    }
                }
                case TITLE -> state.options = merge(state.options,
                        NormalSubstitutionProgram.retainField(Map.of("title",
                                sibling.unescapeAttributeReferences(replaced.strip().substring(1).strip())), "title",
                                new SelectedFieldProgram(raw.strip().substring(1).strip(), 0)
                                        .bind(context.attributes(), globalAttributes, scanner, inlineParser.lexicalOwner())));
                default -> {
                    final var entry = probe.kind() == BlockClassifier.Kind.PARAGRAPH ? sibling.attributeEntry(probe.stripped()) : null;
                    if (entry != null) {
                        sibling.applyAttributeEntry(entry, context.attributes());
                    } else {
                        final int from = reader.getLineOffset() - 1;
                        final var parsed = dispatchBlock(context, probe, raw, state.options,
                                state.verbatim, state.verse, continuesText);
                        if (reader.getLineOffset() <= from) {
                            final var span = reader instanceof SourceStream.SourceReader source ? source.originAtOffset(from) :
                                    reader.getSourceListener() == null ?
                                            new SourceSpan(reader.getFile(), state.spanStart, state.spanStart, reader.sourceLine(from)) :
                                            sourceSpan(reader, state.spanStart, state.spanStart);
                            throw new IllegalStateException("Block parser made no progress at " +
                                    (span == null || span.file() == null ? "<input>" : span.file()) + ":" +
                                    (span == null ? state.spanStart : span.startLine()) + " (" + probe.kind() + "): " + raw);
                        }
                        state.elements.addAll(parsed);
                        final int group = reader instanceof SourceStream.SourceReader source ? source.group(from, reader.getLineOffset()) : 0;
                        // The section owns its heading's fragment; only other includes need an envelope.
                        state.recordGroup(group == ownerGroup ? 0 : group, parsed.size());
                        state.textAhead = probe.kind() == BlockClassifier.Kind.HARD_BREAK;
                        state.options = null;
                    }
                }
            }
            if (state.options == null) {
                state.verbatim = context.verbatim();
                state.verse = false;
            }
        }
        groupIncludes(context, state, spans, listener);
        if (context.keepParagraphs() && state.elements.size() == 1) {
            state.elements.set(0, unwrapBlock(state.elements.get(0), context.blocks().unwrapSingle()));
        }
        if (spans != null) {
            report(context, listener, state.elements, spans);
        }
        return state.elements;
    }

    // Preserve the established model envelope of an included multi-block fragment. Source still crosses the
    // boundary freely: a block which also consumes enclosing lines has group zero and is never split or reparsed.
    private void groupIncludes(final ParsingContext context, final State state, final List<SourceSpan> spans,
                               final SourceListener listener) {
        if (state.groups == null) {
            return;
        }
        for (int i = 0; i < state.elements.size(); i++) {
            final int group = state.groups.get(i);
            if (group == 0) {
                continue;
            }
            int end = i + 1;
            while (end < state.elements.size() && state.groups.get(end) == group) {
                end++;
            }
            if (end == i + 1) {
                continue;
            }
            final var children = InlineModel.flattenTexts(new ArrayList<>(state.elements.subList(i, end)));
            if (spans != null) {
                // Grouping adds a compatibility envelope, but the retained physical blocks still own their spans.
                // Walk the original sequence once: flattening can merge text nodes, which are not retained identities.
                final var retained = newSetFromMap(new IdentityHashMap<Element, Boolean>());
                retained.addAll(children);
                final var reportedElements = new ArrayList<Element>();
                final var reportedSpans = new ArrayList<SourceSpan>();
                for (int child = i; child < end; child++) {
                    if (retained.contains(state.elements.get(child))) {
                        reportedElements.add(state.elements.get(child));
                        reportedSpans.add(spans.get(child));
                    }
                }
                report(context, listener, reportedElements, reportedSpans);
            }
            state.elements.set(i, children.size() == 1 ? children.get(0) : new Paragraph(children, Map.of()));
            state.elements.subList(i + 1, end).clear();
            state.groups.subList(i + 1, end).clear();
            if (spans != null) {
                spans.subList(i + 1, end).clear();
            }
        }
    }

    private void report(final ParsingContext context, final SourceListener listener,
                        final List<Element> elements, final List<SourceSpan> spans) {
        if (context.blocks().report() == null) {
            reportSource(listener, elements, spans);
        } else {
            context.blocks().report().accept(elements, spans);
        }
    }

    private Map<String, String> merge(final Map<String, String> first, final Map<String, String> next) {
        return NormalSubstitutionProgram.merge(first, next);
    }

    private static final class State {
        private final List<Element> elements = new ArrayList<>(8);
        // Most scopes have no included fragment. Keep their implicit all-zero groups allocation-free.
        private List<Integer> groups;
        private Map<String, String> options;
        private int lastOptions = -1;
        private int spanStart = -1;
        private boolean textAhead;
        private boolean verbatim;
        private boolean verse;

        private State(final ParsingContext context) {
            verbatim = context.verbatim();
        }

        private void recordGroup(final int group, final int count) {
            if (groups == null) {
                if (group == 0 || count == 0) {
                    return;
                }
                groups = new ArrayList<>(elements.size());
                for (int i = 0; i < elements.size() - count; i++) {
                    groups.add(0);
                }
            }
            for (int i = 0; i < count; i++) {
                groups.add(group);
            }
        }
    }

    private List<Element> doParse(final Path enclosingDocument, final Reader reader, final Predicate<String> continueTest,
                                  final ContentResolver resolver, final IncludeState includeState, final Map<String, String> attributes,
                                  final boolean supportComplexStructures,
                                  final boolean skipTitle) {
        return doParse(enclosingDocument, reader, continueTest, resolver, includeState, attributes, supportComplexStructures, skipTitle, false);
    }

    private List<Element> doParse(final Path enclosingDocument, final Reader reader, final Predicate<String> continueTest,
                                  final ContentResolver resolver, final IncludeState includeState, final Map<String, String> attributes,
                                  final boolean supportComplexStructures,
                                  final boolean skipTitle, final boolean keepParagraphs) {
        return doParse(enclosingDocument, reader, continueTest, resolver, includeState, attributes, supportComplexStructures, skipTitle, keepParagraphs, false);
    }

    private List<Element> doParse(final Path enclosingDocument, final Reader reader, final Predicate<String> continueTest,
                                  final ContentResolver resolver, final IncludeState includeState, final Map<String, String> attributes,
                                  final boolean supportComplexStructures, final boolean skipTitle,
                                  final boolean keepParagraphs, final boolean verbatimContent) {
        return doParse(enclosingDocument, reader, continueTest, resolver, includeState, attributes,
                supportComplexStructures, skipTitle, keepParagraphs, verbatimContent, true);
    }

    private List<Element> doParse(final Path enclosingDocument, final Reader reader, final Predicate<String> continueTest,
                                  final ContentResolver resolver, final IncludeState includeState, final Map<String, String> attributes,
                                  final boolean supportComplexStructures, final boolean skipTitle,
                                  final boolean keepParagraphs, final boolean verbatimContent, final boolean unwrapSingle) {
        return parse(ParsingContext.blocks(enclosingDocument, reader, continueTest, resolver,
                reader instanceof SourceStream.SourceReader ? new IncludeState(includeState.depth(), false) : includeState, attributes,
                supportComplexStructures, skipTitle && !(isListItemReader(reader)), keepParagraphs, verbatimContent, isListItemReader(reader),
                broad, false, this,
                                sourceProjector).projection(unwrapSingle, null));
    }

    private List<Element> dispatchBlock(final ParsingContext context, final BlockClassifier.Probe probe, final String raw,
                                         Map<String, String> options, final boolean verbatimStyle, final boolean verseStyle,
                                         final boolean continuesText) {
        final var reader = context.reader();
        final var document = reader instanceof SourceStream.SourceReader source ? source.document(reader.getLineOffset() - 1) : context.document();
        final var resolver = context.resolver();
        final var includes = context.includes();
        final var attributes = context.attributes();
        final var stripped = probe.stripped();
        final var opts = options == null ? Map.<String, String>of() : options;
        final var registered = registry.block(this, context, raw, opts, Precedence.BEFORE_BUILTINS);
        if (registered != null) {
            return registered;
        }
        final var leaf = StyledLeaf.of(options);
        if (leaf.accepts(probe.kind())) {
            final var marker = probe.kind() == BlockClassifier.Kind.OPEN ? "--" : probe.delimiter();
            if (leaf == StyledLeaf.LITERAL) {
                final String value;
                if (probe.kind() == BlockClassifier.Kind.PARAGRAPH) {
                    reader.rewind();
                    value = paragraphParser.readRaw(reader, conditionals::unescapeDirective);
                } else {
                    final var lines = new ArrayList<String>();
                    String next;
                    while ((next = reader.nextLine()) != null && !sibling.isDelimiterLine(next, marker)) {
                        lines.add(conditionals.unescapeDirective(next));
                    }
                    value = String.join("\n", lines);
                }
                return List.of(new Listing(delimited.subs(value, attributes,
                        SubstitutionParser.resolveBlock(opts.get("subs"), VERBATIM_SUBS)), delimited.retainVerbatim(value, opts, attributes)));
            }
            if (probe.kind() == BlockClassifier.Kind.PARAGRAPH) {
                reader.rewind();
            }
            return List.of(delimited.parseCodeBlock(document, reader, options, resolver, includes, attributes, marker, context));
        }
        switch (probe.kind()) {
            case LITERAL:
                final var literal = delimited.parsePassthrough(document, reader, options, probe.delimiter(), resolver, includes, attributes);
                return List.of(new Listing(literal.value(), literal.options()));
            case EXAMPLE:
                final var potentialLevel = opts.getOrDefault("", "");
                for (final var level : Admonition.Level.values()) {
                    if (level.name().equals(potentialLevel)) {
                        return List.of(delimited.parseAdmonitionBlock(document, reader, level, resolver, includes, attributes, options, stripped));
                    }
                }
                if (potentialLevel.isBlank()) {
                    options = merge(options, Map.of("", "example"));
                }
                return List.of(delimited.parseOpenBlock(document, reader, options, resolver, includes, attributes, stripped, context.verbatim()));
            case MARKDOWN_HEADING:
                int level = scanner.runLength(stripped, 0, '#');
                if (level < stripped.length() && stripped.charAt(level) == ' ') {
                    level = Math.min(level, 6);
                    reader.setPreviousValue("=".repeat(level) + " " + stripped.substring(level).strip());
                    reader.rewind();
                    return List.of();
                }
                break;
            case SECTION:
                reader.rewind();
                return List.of(delimited.isFloatingTitle(options) ? delimited.parseFloatingTitle(document, reader, options, resolver, includes, attributes) :
                        delimited.parseSection(document, reader, options, resolver, includes, attributes));
            case CODE:
                return List.of(delimited.parseCodeBlock(document, reader, options, resolver, includes, attributes, probe.delimiter(), context));
            case OPEN:
                return List.of(delimited.parseOpenBlock(document, reader, options, resolver, includes, attributes, "--", verbatimStyle));
            case TABLE:
                return List.of(tableParser.parse(reader, options, stripped, tableContext(document, reader, resolver, includes, attributes)));
            case MARKDOWN_TABLE:
                final var peek = reader.nextLine();
                if (classifier.isMarkdownSeparator(peek)) {
                    reader.rewind();
                    reader.rewind();
                    return List.of(tableParser.parseMarkdown(reader, options, tableContext(document, reader, resolver, includes, attributes)));
                }
                if (peek != null) {
                    reader.rewind();
                }
                break;
            case PASSTHROUGH:
                return List.of(delimited.parsePassthrough(document, reader, options, probe.delimiter(), resolver, includes, attributes));
            case PAGE_BREAK:
                return List.of(new PageBreak(opts));
            case MARKDOWN_QUOTE:
                reader.rewind();
                return List.of(delimited.parseQuote(document, reader, options, resolver, includes, attributes));
            case SIDEBAR:
                if (opts.getOrDefault("", "").isBlank()) {
                    options = merge(options, Map.of("", "sidebar"));
                }
                return List.of(delimited.parseOpenBlock(document, reader, options, resolver, includes, attributes, stripped, context.verbatim()));
            case QUOTE:
                return List.of(delimited.parseDelimitedQuote(context, document, opts,
                        verseStyle || ParsingOptions.layout(opts) == ParsingOptions.Layout.VERSE,
                        classifier.isCompoundDelimiter(stripped, '_') ? stripped : "____"));
            case RULE:
                return List.of(new HorizontalRule(opts));
            case HARD_BREAK:
                // A hard break is inline paragraph content, not a block boundary. In particular,
                // a dot-prefixed line after it must not re-enter pending-title dispatch.
                break;
            case PARAGRAPH:
                if ("+".equals(stripped) && context.listItem()) {
                    return List.of();
                }
                if (context.listItem() && !opts.isEmpty()) {
                    final var unordered = UNORDERED_LIST_PREFIX.apply(stripped);
                    if (unordered != null && unordered.marker().length() > 1) {
                        reader.rewind();
                        final var nested = parseUnorderedList(document, reader, null, unordered.marker() + " ",
                                resolver, includes, attributes, UNORDERED_LIST_PREFIX);
                        return List.of(new UnOrderedList(nested.children(), opts));
                    }
                    final var ordered = ListMarkers.ordered(stripped);
                    if (ordered != null && ordered.prefix().isEmpty() && ordered.marker().length() > 1) {
                        reader.rewind();
                        final var nested = parseOrderedList(document, reader, null, ordered.marker() + " ",
                                resolver, includes, attributes);
                        return List.of(new OrderedList(nested.children(), opts));
                    }
                }
                break;
            default:
                throw new IllegalStateException("Metadata must be consumed by the block engine: " + probe.kind());
        }
        if (context.complex() && !continuesText && scanner.isBlank(raw.charAt(0)) && !verbatimStyle && isListItem(stripped)) {
            reader.setPreviousValue(raw.stripLeading());
        } else if (context.complex() && (raw.charAt(0) == ' ' || raw.charAt(0) == '\t') && !verbatimStyle &&
                (!broad || !stripped.startsWith("> "))) {
            // BROAD retains its historical quote-like paragraph extension; native indentation is literal.
            return List.of(delimited.parseIndentedLiteral(context, raw, opts));
        }
        final var after = deferredBuiltinLine(stripped) ? null : registry.block(this, context, raw, opts, Precedence.AFTER_BUILTINS);
        if (after != null) {
            return after;
        }
        reader.rewind();
        final var paragraph = parseParagraph(context, options);
        return paragraph.children().isEmpty() ? List.of() : List.of(paragraphElement(paragraph, context.keepParagraphs()));
    }

    private boolean isListItemFloatingHeading(final String raw, final String stripped) {
        final var value = broad ? stripped : raw;
        final char marker = value.charAt(0);
        if (marker != '=' && marker != '#') {
            return false;
        }
        final int level = scanner.runLength(value, 0, marker);
        return level <= 6 && level < value.length() && value.charAt(level) == ' ';
    }

    private TableParser.Context tableContext(final Path document, final Reader reader, final ContentResolver resolver,
                                             final IncludeState includes, final Map<String, String> attributes) {
        return new TableParser.Context(tableParser::columns,
                (style, lines) -> cellParser.parseCell(document, style, lines, reader, resolver, includes, attributes, null),
                cellParser::withCellOptions,
                (elements, spans) -> reportSource(reader.getSourceListener(), elements, spans),
                new TableCellParser.Invocation(
                        cellParser, document, reader, resolver, includes, attributes));
    }

    private Paragraph parseParagraph(final ParsingContext scope, final Map<String, String> options) {
        // Ordinary paragraph assembly consumes only the cursor, environment and list/dialect
        // policies already held by its enclosing block scope. Block recognizers additionally
        // observe the continuation predicate, so retain their independent all-lines scope.
        final var context = scope.blocks() != null && scope.grammar() == this && scope.broad() == broad &&
                scope.listItem() == isListItemReader(scope.reader()) && !registry.hasBlocks() ? scope :
                ParsingContext.blocks(scope.document(), scope.reader(), l -> true, scope.resolver(), scope.includes(), scope.attributes(),
                        scope.complex(), false, false, false, isListItemReader(scope.reader()), broad, false, this,
                        sourceProjector);
        return paragraphParser.parse(context, options, new ParagraphLines(context));
    }

    /** First-line dispatch belongs to one paragraph invocation, not the shared engine. */
    private final class ParagraphLines implements ParagraphParser.LineParser {
        private final ParsingContext context;
        private boolean first = true;

        private ParagraphLines(final ParsingContext context) {
            this.context = context;
        }

        @Override
        public List<Element> parse(final String line, final Map<String, String> options) {
            // Lists do not interrupt ordinary paragraph text.
            final boolean dispatch = first || !ListMarkers.startsList(line);
            first = false;
            return parseLine(context.document(), context.reader(), line, context.resolver(), context.includes(),
                    context.attributes(), context.complex() && dispatch, options, true);
        }

        @Override
        public boolean staged() {
            return true;
        }
    }

    private List<Element> parseLine(final Path enclosingDocument, final Reader reader, final String line,
                                    final ContentResolver resolver, final IncludeState includeState, final Map<String, String> currentAttributes,
                                    final boolean supportComplexStructures, final Map<String, String> pendingOptions,
                                    final boolean staged) {
        // start-anchored block checks: only ever meaningful at the beginning of the line, hoisted out of the
        // per-character loop below (they used to run at every position, always with the same result)
        if (supportComplexStructures && reader != null) {
            final var admonition = delimited.parseAdmonition(enclosingDocument, reader, line, resolver, includeState, currentAttributes);
            if (admonition.isPresent()) {
                return List.of(admonition.orElseThrow());
            }

            final var orderedItem = tryMatchOrderedListItem(line);
            if (orderedItem != null) {
                final var prefix = orderedItem.prefix();
                final var delim = orderedItem.marker();
                final var style = detectOrderedListStyle(prefix, delim);
                final var listOpts = new StringBuilder();
                if (style != null) {
                    listOpts.append("style=").append(style);
                }
                final var startOpt = pendingOptions.get("start");
                if (startOpt != null) {
                    if (!listOpts.isEmpty()) {
                        listOpts.append(',');
                    }
                    listOpts.append("start=").append(startOpt);
                }
                reader.rewind();
                return List.of(parseOrderedList(enclosingDocument, reader, listOpts.isEmpty() ? null : listOpts.toString(), delim + " ", resolver, includeState, currentAttributes));
            }

            if (line.startsWith("*") || ListMarkers.unicodeUnordered(line) != null) {
                final var matcher = UNORDERED_LIST_PREFIX.apply(line);
                if (matcher != null) {
                    reader.rewind();
                    return List.of(parseUnorderedList(enclosingDocument, reader, null, matcher.marker() + " ", resolver, includeState, currentAttributes, UNORDERED_LIST_PREFIX));
                }
            }

            if (line.startsWith("-")) {
                final var matcher = UNORDERED_LIST2_PREFIX.apply(line);
                if (matcher != null && matcher.marker().length() == 1) {
                    reader.rewind();
                    return List.of(parseUnorderedList(enclosingDocument, reader, null, "- ", resolver, includeState, currentAttributes, UNORDERED_LIST_PREFIX));
                }
            }

            // A joined quote span may include a description marker on a later physical
            // line. Rewinding from there would lose the already consumed paragraph text.
            final boolean physicalLine = !line.contains("\n");
            final int doubleColons = physicalLine ? line.indexOf("::") : -1;
            if (doubleColons > 0 &&
                    // and is not a macro
                    (line.endsWith("::") || line.substring(doubleColons + "::".length()).startsWith(" "))) {
                final var matcher = ListMarkers.description(line);
                if (matcher != null && "::".equals(matcher.marker())) {
                    reader.rewind();
                    return List.of(parseDescriptionList(enclosingDocument, reader, ":: ", resolver, includeState,
                            currentAttributes, pendingOptions));
                }
            }
            final int doubleSemicolons = physicalLine ? line.indexOf(";;") : -1;
            if (doubleSemicolons > 0 &&
                    (line.endsWith(";;") || line.substring(doubleSemicolons + ";;".length()).startsWith(" "))) {
                final var matcher = ListMarkers.description(line);
                if (matcher != null && ";;".equals(matcher.marker())) {
                    reader.rewind();
                    return List.of(parseDescriptionList(enclosingDocument, reader, ";; ", resolver, includeState,
                            currentAttributes, pendingOptions));
                }
            }
        }

        final var inlineIncludes = reader instanceof SourceStream.SourceReader source && source.listItem() && reader.getLineOffset() == 1 ?
                source.includes(0) : includeState;
        final var inlineDocument = reader instanceof SourceStream.SourceReader source ? source.document(reader.getLineOffset() - 1) : enclosingDocument;
        final var inlineContext = ParsingContext.inline(inlineDocument, reader, line, resolver, inlineIncludes,
                currentAttributes, supportComplexStructures, broad, this, sourceProjector);
        final var families = SubstitutionParser.orderedBlockFamilies(pendingOptions.get("subs"));
        return staged ? inlineParser.produceNormal(inlineContext, families) : InlineReplacementStage.finish(inlineParser.produceNormal(inlineContext, families), false);
    }

    // These builtin block productions are dispatched by the historical first-line paragraph path.
    private boolean deferredBuiltinLine(final String line) {
        if (isListItem(line) || ListMarkers.description(line) != null) {
            return true;
        }
        for (final var prefix : ADMONITION_PREFIXES) {
            if (line.startsWith(prefix)) {
                return true;
            }
        }
        final int colon = line.indexOf("::");
        final int bracket = colon < 1 ? -1 : line.indexOf('[', colon + 2);
        if (bracket < 0 || scanner.macroOrPassthroughEnd(line, bracket) <= bracket) {
            return false;
        }
        final var name = line.substring(0, colon);
        return name.chars().allMatch(c -> scanner.isMacroNameChar((char) c)) &&
                (broad || NATIVE_BLOCK_MACROS.contains(name));
    }

    private boolean isListItem(final String line) {
        return line.startsWith("* ") || line.startsWith("- ") || ListMarkers.unicodeUnordered(line) != null || tryMatchOrderedListItem(line) != null;
    }

    private ListMarkers.Match tryMatchOrderedListItem(final String line) {
        final var marker = ListMarkers.ordered(line);
        return marker != null && (marker.marker().length() == 1 || marker.prefix().isEmpty()) ? marker : null;
    }

    private ListParser.Context listContext(final Path document, final Reader reader, final ContentResolver resolver,
                                            final IncludeState includes, final Map<String, String> attributes) {
        return listContext(document, reader, resolver, includes, attributes, false);
    }

    private ListParser.Context listContext(final Path document, final Reader reader, final ContentResolver resolver,
                                            final IncludeState includes, final Map<String, String> attributes,
                                            final boolean descriptionDelimiters) {
        return new ListParser.Context(content -> parseItemContent(document,
                reader instanceof TableCellReader cell ? cell.project(content.lines(), content.offsets(), true) :
                        reader instanceof SourceStream.SourceReader source ? source.project(content.lines(), content.offsets(), true) :
                        listItemReader(reader, null, content.lines()), resolver, includes, attributes, descriptionDelimiters),
                lines -> doParse(document, subReader(reader, null, lines), l -> true, resolver, includes, attributes, true, false),
                term -> doParse(document, new Reader(List.of(term)), l -> true, resolver, includes, attributes, false, false),
                BlockProjection::unwrapElementIfPossible, broad);
    }

    private DescriptionList parseDescriptionList(final Path document, final Reader reader, final String prefix,
                                                 final ContentResolver resolver, final IncludeState includes,
                                                 final Map<String, String> attributes, final Map<String, String> options) {
        return listParser.description(reader, listContext(document, reader, resolver, includes, attributes, true), prefix, options);
    }

    private UnOrderedList parseUnorderedList(final Path document, final Reader reader, final String options, final String prefix,
                                             final ContentResolver resolver, final IncludeState includes, final Map<String, String> attributes,
                                             final Function<String, ListMarkers.Match> markers) {
        return listParser.unordered(reader, listContext(document, reader, resolver, includes, attributes), options, prefix, markers);
    }

    private OrderedList parseOrderedList(final Path document, final Reader reader, final String options, final String prefix,
                                         final ContentResolver resolver, final IncludeState includes, final Map<String, String> attributes) {
        return listParser.ordered(reader, listContext(document, reader, resolver, includes, attributes), options, prefix);
    }

    private String detectOrderedListStyle(final String prefix, final String delimiter) {
        return ListMarkers.style(prefix, delimiter);
    }

    private List<Element> parseItemContent(final ParsingContext context) {
        return parseItemContent(context.document(), context.reader(), context.resolver(), context.includes(), context.attributes(), context.descriptionDelimiters());
    }

    private List<Element> parseItemContent(final Path document,
            final Reader reader,
            final ContentResolver resolver,
            final IncludeState includes,
            final Map<String, String> attributes,
            final boolean descriptionDelimiters) {
        final var context = ParsingContext.blocks(document, reader, l -> true, resolver, includes, attributes, true, false,
                false, false, true, broad, descriptionDelimiters, this,
                        sourceProjector);
        return listParser.parseItemContent(context, paragraphParser,
                ParagraphParser.LineParser.staged((line, opts) -> parseLine(document, reader, line, resolver, includes, attributes, false, opts, true)),
                ParagraphParser.LineParser.staged((line, opts) -> parseLine(document, reader, line, resolver, includes, attributes,
                        ListMarkers.unicodeUnordered(line) == null, opts, true)), globalAttributes);
    }
}
