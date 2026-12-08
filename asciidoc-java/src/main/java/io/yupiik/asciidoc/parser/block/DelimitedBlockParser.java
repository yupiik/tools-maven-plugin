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
import io.yupiik.asciidoc.model.CallOut;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.FloatingTitle;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.OpenBlock;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.PassthroughBlock;
import io.yupiik.asciidoc.model.Quote;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.engine.SourceStream;
import io.yupiik.asciidoc.parser.engine.SourceSupport;
import io.yupiik.asciidoc.parser.inline.InlineParser;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.preprocessor.ConditionalParser;
import io.yupiik.asciidoc.parser.preprocessor.IncludeParser;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import io.yupiik.asciidoc.parser.table.TableCellReader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;
import io.yupiik.asciidoc.parser.engine.BlockEngine;

import static io.yupiik.asciidoc.parser.block.BlockProjection.keepsParagraphs;
import static io.yupiik.asciidoc.parser.block.BlockProjection.unwrapElementIfPossible;
import static io.yupiik.asciidoc.parser.engine.SourceSupport.delimitedBodyReader;
import static io.yupiik.asciidoc.parser.engine.SourceSupport.isListItemReader;
import static io.yupiik.asciidoc.parser.engine.SourceSupport.listItemReader;
import static io.yupiik.asciidoc.parser.engine.SourceSupport.reportSource;
import static io.yupiik.asciidoc.parser.engine.SourceSupport.sourceSpan;
import static io.yupiik.asciidoc.parser.engine.SourceSupport.subReader;
import static java.util.Optional.of;
import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toMap;

/** Delimited/compound blocks, headings and code/callout integration. */
public final class DelimitedBlockParser {
    private final Map<String, String> globalAttributes;
    private final boolean broad;
    private final Consumer<String> warning;
    private final BlockEngine grammar;
    private final TextScanner scanner;
    private final ParserSibling sibling;
    private static final Set<String> NO_SUBS = Set.of();
    private static final Set<String> VERBATIM_SUBS = Set.of("specialcharacters", "callouts");
    private final IncludeParser includeParser;
    private final InlineParser inlineParser;
    private final ParagraphParser paragraphParser;
    private final ListParser listParser;
    private final BlockClassifier classifier;
    private final CalloutParser calloutParser = new CalloutParser();
    private final ConditionalParser conditionals;
    private final Function<ParsingContext, List<Element>> listItems;
    public DelimitedBlockParser(final TextScanner scanner,
            final ParserSibling sibling,
            final IncludeParser includeParser,
            final InlineParser inlineParser,
            final ParagraphParser paragraphParser,
            final ListParser listParser,
            final ConditionalParser conditionals,
            final Map<String, String> globals,
            final boolean broad,
            final BlockEngine grammar,
            final Function<ParsingContext, List<Element>> listItems) {
        this(scanner, sibling, includeParser, inlineParser, paragraphParser, listParser, conditionals, globals,
                broad, grammar, listItems, message -> { });
    }

    public DelimitedBlockParser(final TextScanner scanner,
            final ParserSibling sibling,
            final IncludeParser includeParser,
            final InlineParser inlineParser,
            final ParagraphParser paragraphParser,
            final ListParser listParser,
            final ConditionalParser conditionals,
            final Map<String, String> globals,
            final boolean broad,
            final BlockEngine grammar,
            final Function<ParsingContext, List<Element>> listItems,
            final Consumer<String> warning) {
        this.scanner = scanner;
        this.sibling = sibling;
        this.includeParser = includeParser;
        this.inlineParser = inlineParser;
        this.paragraphParser = paragraphParser;
        this.listParser = listParser;
        this.classifier = new BlockClassifier(scanner, sibling);
        this.conditionals = conditionals;
        this.globalAttributes = globals;
        this.broad = broad;
        this.grammar = grammar;
        this.listItems = listItems;
        this.warning = warning == null ? message -> { } : warning;
    }

    public Listing parseIndentedLiteral(final ParsingContext context, final String first, final Map<String, String> options) {
        final var reader = context.reader();
        final var attributes = context.attributes();
        final var lines = new ArrayList<String>();
        lines.add(first);
        String next;
        while ((next = reader.nextLine()) != null && !next.isBlank()) {
            if (reader.isCommentBlockDelimiter(next) || !scanner.isBlank(next.charAt(0)) && endsIndentedLiteral(next, context)) {
                // Leave column-one block attributes and delimiters for block dispatch.
                reader.rewind();
                break;
            }
            lines.add(next);
        }
        // Literal paragraphs retain comment-looking lines and remove only their common indentation.
        int indentation = Integer.MAX_VALUE;
        for (final var line : lines) {
            int count = 0;
            while (count < line.length() && (line.charAt(count) == ' ' || line.charAt(count) == '\t')) {
                count++;
            }
            indentation = Math.min(indentation, count);
        }
        final int strip = indentation;
        final var value = lines.stream().map(line -> scanner.stripTrailingAscii(line.substring(strip))).collect(joining("\n"));
        return new Listing(subs(value, attributes, SubstitutionParser.resolveBlock(options.get("subs"), VERBATIM_SUBS)),
                retainVerbatim(value, options, attributes));
    }

    private boolean endsIndentedLiteral(final String line, final ParsingContext context) {
        return switch (classifier.probe(line, context).kind()) {
            case ATTRIBUTES, LITERAL, EXAMPLE, CODE, OPEN, TABLE, PASSTHROUGH, SIDEBAR, QUOTE -> true;
            default -> false;
        };
    }

    public PassthroughBlock parsePassthrough(final Path enclosingDocument,
                                              final Reader reader, final Map<String, String> options, final String marker,
                                              final ContentResolver resolver, final IncludeState includeState, final Map<String, String> currentAttributes) {
        final var lines = new ArrayList<String>();
        String next;
        while ((next = reader.nextLine()) != null && !sibling.isDelimiterLine(next, marker)) {
            lines.add(conditionals.unescapeDirective(next));
        }
        if (next != null && !next.startsWith(marker)) {
            reader.rewind();
        }

        final var text = verbatimBoundary(lines);
        final var actualOpts = marker.charAt(0) == '+' ? retainPassthrough(text, options, currentAttributes) :
                options == null ? Map.<String, String>of() : options;
        // a literal block ("....") is verbatim, a passthrough block ("++++") has no substitution by default
        final var substitutions = SubstitutionParser.resolveBlock(actualOpts.get("subs"), marker.charAt(0) == '.' ? VERBATIM_SUBS : NO_SUBS);
        if (reader instanceof SourceStream.SourceReader || !text.contains("include::")) {
            return new PassthroughBlock(subs(text, currentAttributes, substitutions), marker.charAt(0) == '.' ?
                    retainVerbatim(text, actualOpts, currentAttributes) : actualOpts);
        }

        final var filtered = Stream.of(text.split("\n"))
                .map(it -> {
                    try {
                        return it.startsWith("include::") || it.startsWith("\\include::") ?
                                includeParser.handleIncludes(enclosingDocument, it, resolver, includeState, currentAttributes, false).stream()
                                        .map(e -> e instanceof Text t ? t.value() : "")
                                        .collect(joining("")) :
                                it;
                    } catch (final RuntimeException re) {
                        return it;
                    }
                })
                .collect(joining("\n"));
        final var normalized = verbatimBoundary(List.of(filtered.split("\n", -1)));
        return new PassthroughBlock(subs(normalized, currentAttributes, substitutions), marker.charAt(0) == '.' ?
                retainVerbatim(normalized, actualOpts, currentAttributes) : retainPassthrough(normalized, options, currentAttributes));
    }

    private Map<String, String> retainPassthrough(final String value, final Map<String, String> options,
                                                   final Map<String, String> attributes) {
        final var entries = options == null ? Map.<String, String>of() : options;
        final var families = entries.containsKey("subs") ? SubstitutionParser.orderedVerbatimFamilies(entries.get("subs")) : List.<Family>of();
        if (families == null) {
            return entries;
        }
        // A genuine no-substitution BODY invocation also distinguishes parsed pass boundaries from manual ASTs.
        // retain() preserves selected FIELD invocations and the ordinary visible Map contract.
        return NormalSubstitutionProgram.retain(entries, new NormalSubstitutionProgram(value, attributes, globalAttributes,
                families, scanner, inlineParser.lexicalOwner(), false, entries));
    }

    private String verbatimBoundary(final List<String> lines) {
        int start = 0;
        int end = lines.size();
        while (start < end && lines.get(start).isBlank()) {
            start++;
        }
        while (end > start && lines.get(end - 1).isBlank()) {
            end--;
        }
        return String.join("\n", lines.subList(start, end));
    }

    public Map<String, String> retainVerbatim(final String value, final Map<String, String> options,
                                              final Map<String, String> attributes) {
        return NormalSubstitutionProgram.retainVerbatim(value, options, attributes, globalAttributes,
                scanner, inlineParser.lexicalOwner());
    }

    private Map<String, String> retainCode(final String value, final Map<String, String> options,
                                          final Map<String, String> attributes) {
        // The code collector adds one internal terminal LF; the public AST remains unchanged.
        final var body = value.endsWith("\n") ? value.substring(0, value.length() - 1) : value;
        return retainVerbatim(body, options, attributes);
    }

    public String subs(final String value, final Map<String, String> currentAttributes, final Set<String> substitutions) {
        // the same lookup as a paragraph line: the document attributes, then the parser's global ones
        return substitutions.contains("attributes") ? sibling.unescapeAttributeReferences(sibling.earlyAttributeReplacement(value, currentAttributes)) : value;
    }

    public OpenBlock parseOpenBlock(final Path enclosingDocument, final Reader reader, final Map<String, String> options,
                                     final ContentResolver resolver, final IncludeState includeState, final Map<String, String> currentAttributes,
                                     final String end, final boolean verbatimContent) {
        final var content = new ArrayList<String>();
        final int contentStart = reader.getLineOffset();
        String next;
        while ((next = reader.nextLine()) != null && !Objects.equals(end, next.strip())) {
            content.add(next);
        }
        if (next != null && !next.startsWith(end)) {
            reader.rewind();
        }
        // Admonition-styled open blocks project their children into a compound content group.
        // Retain its paragraph envelopes before that projection; other open-block ASTs stay compact.
        final var keepParagraphs = keepsParagraphs(currentAttributes, globalAttributes) && options != null &&
                Stream.of(Admonition.Level.values()).anyMatch(level -> level.name().equals(options.get("")));
        final var child = delimitedBodyReader(reader, content, contentStart);
        return new OpenBlock(grammar.blocks(ParsingContext.blocks(enclosingDocument, child, l -> true, resolver,
                child instanceof SourceStream.SourceReader ? new IncludeState(includeState.depth(), false) : includeState, currentAttributes,
                true, false, keepParagraphs, verbatimContent, isListItemReader(child), broad, false, grammar,
                                        grammar.sourceProjector())
                .projection(!keepParagraphs, null)), options == null ? Map.of() : options);
    }

    public Admonition parseAdmonitionBlock(final Path enclosingDocument,
                                            final Reader reader,
                                            final Admonition.Level level,
                                            final ContentResolver resolver, final IncludeState includeState,
                                            final Map<String, String> currentAttributes,
                                            final Map<String, String> options, final String delimiter) {
        final var content = new ArrayList<String>();
        final int contentStart = reader.getLineOffset();
        String next;
        while ((next = reader.nextLine()) != null && !Objects.equals(delimiter, next.strip())) {
            content.add(next);
        }
        if (next != null && !next.startsWith(delimiter)) {
            reader.rewind();
        }
        // Unlike a compact document/list projection, even one paragraph is a block child here.
        final var child = delimitedBodyReader(reader, content, contentStart);
        final var elements = grammar.blocks(ParsingContext.blocks(enclosingDocument, child, l -> true, resolver,
                child instanceof SourceStream.SourceReader ? new IncludeState(includeState.depth(), false) : includeState, currentAttributes,
                true, false, keepsParagraphs(currentAttributes, globalAttributes), false, isListItemReader(child), broad, false, grammar,
                                        grammar.sourceProjector())
                .projection(!keepsParagraphs(currentAttributes, globalAttributes), null));
        final var filteredOpts = options == null ? Map.<String, String>of() : options.entrySet().stream()
                .filter(e -> !"".equals(e.getKey()))
                .collect(toMap(Map.Entry::getKey, Map.Entry::getValue));
        return new Admonition(
                level,
                elements.size() == 1 ? elements.get(0) : new Paragraph(elements, Map.of()),
                filteredOpts);
    }

    public Quote parseQuote(final Path enclosingDocument, final Reader reader, final Map<String, String> options,
                             final ContentResolver resolver, final IncludeState includeState, final Map<String, String> currentAttributes) {
        final var content = new ArrayList<String>();
        String next;
        while ((next = reader.nextLine()) != null && next.startsWith(">")) {
            content.add(next.substring(1).stripLeading());
        }
        if (next != null && !next.startsWith("> ")) {
            reader.rewind();
        }
        final var child = subReader(reader, null, content);
        return new Quote(grammar.blocks(ParsingContext.blocks(enclosingDocument, child, l -> true, resolver,
                child instanceof SourceStream.SourceReader ? new IncludeState(includeState.depth(), false) : includeState, currentAttributes,
                true, false, false, false, isListItemReader(child), broad, false, grammar,
                                        grammar.sourceProjector())
                .projection(true, null)), options == null ? Map.of() : options);
    }

    public Code parseCodeBlock(final Path enclosingDocument,
                                final Reader reader, final Map<String, String> options,
                                final ContentResolver resolver, final IncludeState includeState, final Map<String, String> currentAttributes,
                                final String marker, final ParsingContext context) {
        final var opening = marker != null && marker.charAt(0) == '`' ? reader.sourceLine(reader.getLineOffset() - 1) : null;
        final var builder = new StringBuilder();
        String next;
        if (marker == null) {
            final var raw = paragraphParser.readRaw(reader, conditionals::unescapeDirective);
            if (!raw.isEmpty()) {
                builder.append(raw).append('\n');
            }
        } else {
            // Description collection retains raw columns and only trims trailing ASCII whitespace.
            // Consume that same fence here without changing ordinary ordered/unordered block policy.
            while ((next = reader.nextLine()) != null && !(context.descriptionDelimiters() ?
                    marker.equals(scanner.stripTrailingAscii(next)) : sibling.isDelimiterLine(next, marker))) {
                builder.append(conditionals.unescapeDirective(next)).append('\n');
            }
        }

        // todo: better support of the code features/syntax config
        final var content = builder.toString();
        final var snippet = includeParser.handleIncludes(enclosingDocument, content, resolver, includeState, currentAttributes, false);
        final var code = snippet.size() == 1 && snippet.get(0) instanceof Text text && text.value() != null ?
                text.value() : snippet.stream().filter(Text.class::isInstance).map(Text.class::cast).map(Text::value).collect(joining());
        final Map<String, String> codeOptions;
        if (opening != null) {
            final var entries = new HashMap<>(options == null ? Map.<String, String>of() : options);
            final var language = opening.substring(marker.length()).strip();
            if (language.isEmpty()) {
                entries.putIfAbsent("", "source");
            } else {
                entries.putIfAbsent("language", language);
            }
            codeOptions = NormalSubstitutionProgram.project(entries, options == null ? Map.of() : options);
        } else {
            codeOptions = options == null ? Map.of() : options;
        }

        final var substitutions = SubstitutionParser.resolveBlock(codeOptions.get("subs"), VERBATIM_SUBS);
        if (!substitutions.contains("callouts")) {
            // the block dropped the callout substitution so `<1>` is code text and the `<1> ...` lines after it are content
            return new Code(subs(code, currentAttributes, substitutions), retainCode(code, codeOptions, currentAttributes), false, List.of());
        }

        final var contentWithCallouts = parseWithCallouts(code);
        if (contentWithCallouts.lineReferences().isEmpty()) {
            return new Code(subs(contentWithCallouts.content(), currentAttributes, substitutions),
                    retainCode(contentWithCallouts.content(), codeOptions, currentAttributes), false, List.of());
        }

        final var callOuts = parseCallOuts(enclosingDocument, reader, resolver, includeState, currentAttributes);
        final var numbers = callOuts.stream().map(CallOut::number).toList();
        final var references = new HashSet<Integer>();
        contentWithCallouts.lineReferences().forEach(references::addAll);
        // the markers and the list must match both ways: a marker without an item, or an item whose marker is not in the
        // code (the model keeps callouts per code line, so such an item has no place)
        // asciidoctor renders such a document with a warning; opt in to that with `:callout-mismatch: ignore`,
        // which keeps the document without the unmatched markers and items
        if ((!numbers.containsAll(references) || !references.containsAll(numbers)) &&
                !"ignore".equals(currentAttributes.getOrDefault("callout-mismatch", globalAttributes.get("callout-mismatch")))) {
            throw new IllegalArgumentException("Invalid callout references (code markers don't match post-code callouts) in snippet:\n" + snippet);
        }

        calloutParser.warnDuplicates(contentWithCallouts, callOuts, warning);
        final var lineCallOuts = calloutParser.resolve(contentWithCallouts, callOuts);
        return new Code(subs(contentWithCallouts.content(), currentAttributes, substitutions),
                retainCode(contentWithCallouts.content(), codeOptions, currentAttributes), false, List.copyOf(lineCallOuts));
    }

    private List<CallOut> parseCallOuts(final Path enclosingDocument, final Reader reader,
                                        final ContentResolver resolver, final IncludeState includeState, final Map<String, String> currentAttributes) {
        final var callOuts = new ArrayList<CallOut>();
        String next;
        CalloutParser.Item matcher;
        while ((next = reader.skipCommentsAndEmptyLines()) != null && (matcher = calloutParser.item(next)) != null) {
            int number;
            try {
                final var numberRef = matcher.number();
                number = ".".equals(numberRef) ? callOuts.size() + 1 : Integer.parseInt(numberRef);
            } catch (final NumberFormatException nfe) {
                throw new IllegalArgumentException("Invalid callout: '" + next + "'");
            }

            final var text = new ListParser.ItemContent(matcher.description(), reader.getLineOffset() - 1);
            listParser.readContinuation(reader, l -> calloutParser.item(l) != null, text, broad);

            final var content = text.content();
            final var itemReader = reader instanceof TableCellReader cell ? cell.project(content.lines(), content.offsets(), true) :
                    reader instanceof SourceStream.SourceReader source ? source.project(content.lines(), content.offsets(), true) :
                    listItemReader(reader, null, content.lines());
            final var elements = listItems.apply(ParsingContext.blocks(enclosingDocument, itemReader, l -> true, resolver,
                    includeState, currentAttributes, true, false, false, false, true, broad, false, grammar,
                                    grammar.sourceProjector()));
            callOuts.add(new CallOut(number, elements.size() == 1 ? elements.get(0) : new Paragraph(elements, Map.of())));
        }
        if (next != null) {
            reader.rewind();
        }
        return callOuts;
    }

    private CalloutParser.Content parseWithCallouts(final String snippet) {
        return calloutParser.parse(snippet);
    }

    public Optional<Admonition> parseAdmonition(final Path enclosingDocument,
                                                 final Reader reader,
                                                 final String line,
                                                 final ContentResolver resolver, final IncludeState includeState,
                                                 final Map<String, String> currentAttributes) {
        final int labelEnd = line.indexOf(": ");
        if (labelEnd < 3 || labelEnd > 9) { // TIP, NOTE, WARNING, CAUTION or IMPORTANT
            return Optional.empty();
        }
        return Stream.of(Admonition.Level.values())
                .filter(it -> line.startsWith(it.name() + ": "))
                .findFirst()
                .map(level -> {
                    final var buffer = new ArrayList<String>();
                    buffer.add(line.substring(level.name().length() + 1).stripLeading());
                    final var context = ParsingContext.blocks(enclosingDocument, reader, l -> true, resolver,
                            includeState, currentAttributes, true, false, false, false,
                            isListItemReader(reader), broad, false, grammar, grammar.sourceProjector());
                    String next;
                    while ((next = reader.nextLine()) != null && !next.isBlank()) {
                        // Leave the following block's metadata/fence on the live source reader.
                        // Otherwise its first payload blank ends this TIP and its closing fence
                        // is incorrectly dispatched as a new block.
                        final boolean boundary = switch (classifier.probe(next, context).kind()) {
                            case ATTRIBUTES, TITLE, LITERAL, EXAMPLE, CODE, OPEN, TABLE, PASSTHROUGH, SIDEBAR, QUOTE -> true;
                            default -> false;
                        };
                        if (boundary) {
                            break;
                        }
                        buffer.add(next);
                    }
                    if (next != null) {
                        reader.rewind();
                    }
                    // A simple admonition and a single-paragraph delimited admonition can otherwise
                    // have identical ASTs. Keep the source content model, not a renderer size heuristic.
                    // This is one logical paragraph, not a second block-dispatch input.
                    // Apparent headings, rules and page breaks inside it are inline source.
                    final var paragraphReader = new Reader(List.of(String.join("\n", buffer)));
                    final var paragraphContext = ParsingContext.blocks(enclosingDocument, paragraphReader, l -> true,
                            resolver, includeState, currentAttributes, false, false, false, false, false, broad,
                            false, grammar, grammar.sourceProjector());
                    return new Admonition(level, unwrapElementIfPossible(paragraphParser.parse(paragraphContext, null,
                            ParagraphParser.LineParser.staged((text, opts) -> inlineParser.produceNormal(ParsingContext.inline(
                                    enclosingDocument, paragraphReader, text, resolver, includeState, currentAttributes,
                                    false, broad, grammar, grammar.sourceProjector()), SubstitutionParser.orderedBlockFamilies(null))), true)),
                            Map.of("content-model", "simple"));
                });
    }

    public Element parseSection(final Path enclosingDocument, final Reader reader, final Map<String, String> options,
                                 final ContentResolver resolver, final IncludeState includeState, final Map<String, String> currentAttributes) {
        if (!broad) {
            final var candidate = reader.skipCommentsAndEmptyLines();
            reader.rewind();
            if (scanner.runLength(candidate, 0, '=') > 6) {
                // The block router has already selected the heading consumer. Recover as
                // ordinary inline paragraph text, explicitly consuming its rejected first line.
                final var context = ParsingContext.blocks(enclosingDocument, reader, l -> true, resolver, includeState,
                        currentAttributes, true, false, false, false, isListItemReader(reader), broad, false,
                        grammar,
                                grammar.sourceProjector());
                return unwrapElementIfPossible(paragraphParser.parse(context, options,
                        ParagraphParser.LineParser.staged((line, opts) -> inlineParser.parseNormal(ParsingContext.inline(
                                enclosingDocument, reader, line, resolver, includeState, currentAttributes, false,
                                broad, grammar,
                                                                grammar.sourceProjector()))), true));
            }
        }
        final boolean enabled = currentAttributes.containsKey("sectnums") ||
                !AttributeEnvironment.isExplicitlyUnset(currentAttributes, "sectnums") && globalAttributes.containsKey("sectnums");
        final var depth = AttributeEnvironment.isExplicitlyUnset(currentAttributes, "sectnumlevels") ? "3" :
                currentAttributes.getOrDefault("sectnumlevels", globalAttributes.getOrDefault("sectnumlevels", "3"));
        final var numbering = new ParsingOptions.SectionNumbering(enabled, Integer.parseInt(depth));
        final int headingOffset = reader.getLineOffset();
        final var heading = parseHeading(enclosingDocument, reader, resolver, includeState, currentAttributes, options);

        final var sectionOptions = ParsingOptions.retainSectionNumbering(
                AttributeEnvironment.projectUnset(headingOptions(options, heading), currentAttributes, "sectids"), numbering);

        return new Section(
                heading.level(),
                heading.title(),
                grammar.sectionBody(ParsingContext.blocks(enclosingDocument, reader, line -> {
                    final int level = headingLevel(line, currentAttributes);
                    return level < 0 || level > heading.level();
                }, resolver,
                reader instanceof SourceStream.SourceReader ? new IncludeState(includeState.depth(), false) : includeState, currentAttributes,
                true, false, false, false, isListItemReader(reader), broad, false, grammar,
                                        grammar.sourceProjector()).projection(true, null), headingOffset),
                sectionOptions);
    }

    public Element parseFloatingTitle(final Path enclosingDocument, final Reader reader, final Map<String, String> options,
                                       final ContentResolver resolver, final IncludeState includeState, final Map<String, String> currentAttributes) {
        final var heading = parseHeading(enclosingDocument, reader, resolver, includeState, currentAttributes, options);
        final var cleanOptions = options == null ? Map.<String, String>of() : options.entrySet().stream()
                .filter(e -> !"discrete-option".equals(e.getKey()) && !"float-option".equals(e.getKey()))
                .collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
        return new FloatingTitle(heading.level(), heading.title(), AttributeEnvironment.projectUnset(headingOptions(NormalSubstitutionProgram.project(cleanOptions, options), heading), currentAttributes, "sectids"));
    }

    private Map<String, String> headingOptions(final Map<String, String> options, final Heading heading) {
        if (heading.id() == null) {
            return options == null ? Map.of() : options;
        }
        final var result = new HashMap<>(options == null ? Map.<String, String>of() : options);
        result.put("id", heading.id());
        return NormalSubstitutionProgram.project(Map.copyOf(result), options);
    }

    public boolean isFloatingTitle(final Map<String, String> options) {
        if (options == null) {
            return false;
        }
        final var style = options.get("");
        return "discrete".equals(style) || "float".equals(style) ||
                options.get("discrete-option") != null || options.get("float-option") != null;
    }

    private Heading parseHeading(final Path enclosingDocument, final Reader reader,
                                 final ContentResolver resolver, final IncludeState includeState, final Map<String, String> currentAttributes,
                                 final Map<String, String> options) {
        final var line = reader.skipCommentsAndEmptyLines();
        final var value = broad ? line.strip() : line;
        final char marker = value.charAt(0);
        final int sourceLevel = scanner.runLength(value, 0, marker);
        final int level = sourceLevel + Integer.parseInt(currentAttributes.getOrDefault("leveloffset", "0"));
        var content = value.substring(sourceLevel).strip();
        final var closing = Character.toString(marker).repeat(sourceLevel);
        if (content.endsWith(" " + closing) || marker == '#' && content.endsWith("\t" + closing)) {
            content = content.substring(0, content.length() - closing.length()).stripTrailing();
        }
        String id = null;
        if ((options == null || !options.containsKey("id")) && content.endsWith("]]")) {
            final int anchorStart = content.lastIndexOf("[[");
            if (anchorStart > 0 && (content.charAt(anchorStart - 1) == ' ' || content.charAt(anchorStart - 1) == '\t')) {
                final var candidate = content.substring(anchorStart + 2, content.length() - 2);
                if (scanner.isAnchorId(candidate)) {
                    id = candidate;
                    content = content.substring(0, anchorStart).stripTrailing();
                }
            }
        }
        final var elements = inlineParser.parseNormal(ParsingContext.inline(enclosingDocument, new Reader(List.of(content)),
                content, resolver, includeState, currentAttributes, false, broad, grammar,
                                grammar.sourceProjector()));
        // Hash-title leaves keep the ordinary inline composition envelope; in particular
        // an unbalanced closing hash run must not gain a different AST from its inline form.
        // Preserve the established equals-title layout hint for standalone title consumers.
        return new Heading(level, elements.size() == 1 ? elements.get(0) :
                new Paragraph(elements, marker == '#' ? Map.of() : Map.of("nowrap", "true")), id);
    }

    private int headingLevel(final String line, final Map<String, String> attributes) {
        final var value = broad ? line.strip() : line;
        if (value.isEmpty() || value.charAt(0) != '=' && value.charAt(0) != '#') {
            return -1;
        }
        final int level = scanner.runLength(value, 0, value.charAt(0));
        if (!broad && (level > 6 || level == value.length() || value.charAt(level) != ' ')) {
            return -1;
        }
        if (value.charAt(0) == '#' && (level > 6 || level == value.length() || value.charAt(level) != ' ')) {
            return -1;
        }
        return level + Integer.parseInt(attributes.getOrDefault("leveloffset", "0"));
    }

    public Quote parseDelimitedQuote(final ParsingContext context, final Path document, final Map<String, String> opts,
                                     final boolean verseStyle, final String delimiter) {
        final var reader = context.reader();
        final var resolver = context.resolver();
        final var includes = context.includes();
        final var attributes = context.attributes();
        final var buffer = new ArrayList<String>();
        final int contentStart = reader.getLineOffset();
        final var quoteDelimiter = delimiter;
        String next;
        while ((next = reader.nextLine()) != null && !quoteDelimiter.equals(next.strip())) {
            buffer.add(next);
        }
        if (verseStyle) {
            // Verse has inline substitutions, but physical lines are not paragraph folds.
            final var content = sibling.earlyAttributeReplacement(String.join("\n", buffer), attributes);
            final var inline = inlineParser.parseNormal(ParsingContext.inline(document, null, content, resolver, includes, attributes, false, broad, grammar,
                                    grammar.sourceProjector()));
            final var children = inline.isEmpty() ? List.<Element>of() :
                    List.of(unwrapElementIfPossible(new Paragraph(inline, Map.of())));
            if (reader.getSourceListener() != null && !buffer.isEmpty() && !children.isEmpty()) {
                final var span = sourceSpan(delimitedBodyReader(reader, buffer, contentStart), 1, buffer.size());
                if (span != null) {
                    reportSource(reader.getSourceListener(), children, List.of(span));
                }
            }
            return new Quote(children, ParsingOptions.retainLayout(opts, ParsingOptions.Layout.VERSE));
        }
        final var child = delimitedBodyReader(reader, buffer, contentStart);
        return new Quote(grammar.blocks(ParsingContext.blocks(document, child, l -> true, resolver,
                child instanceof SourceStream.SourceReader ? new IncludeState(includes.depth(), false) : includes, attributes,
                context.complex(), context.skipTitle() && !isListItemReader(reader), false, context.verbatim() || verseStyle,
                isListItemReader(child), broad, false, grammar,
                                grammar.sourceProjector())), ParsingOptions.retainLayout(opts, ParsingOptions.Layout.QUOTE));
    }

    private record Heading(int level, Element title, String id) {
    }
}
