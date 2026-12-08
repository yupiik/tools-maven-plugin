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
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.ConditionalBlock;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.inline.InlineReplacementStage;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import static io.yupiik.asciidoc.model.Element.ElementType.LINK;
import static java.util.Optional.of;
import static io.yupiik.asciidoc.parser.inline.InlineModel.isStyledSpan;
import static io.yupiik.asciidoc.parser.inline.InlineModel.isInlineContainer;
import static io.yupiik.asciidoc.parser.inline.InlineModel.newText;
import static io.yupiik.asciidoc.parser.inline.InlineModel.isPlainText;

/** Paragraph boundaries, physical-line folding and conditional inline assembly. */
public final class ParagraphParser {
    /** A styled raw paragraph ends only at an empty physical line, not at inline/block-looking content. */
    public String readRaw(final Reader reader, final UnaryOperator<String> unescape) {
        final var lines = new ArrayList<String>();
        String line;
        while ((line = reader.nextLine()) != null && !line.isBlank()) {
            lines.add(unescape.apply(line));
        }
        return String.join("\n", lines);
    }

    private final TextScanner scanner;
    private final ParserSibling sibling;
    private final BlockClassifier blockClassifier;
    private final Map<String, String> globalAttributes;
    private final InlineLeafParser grammar;

    public ParagraphParser(final TextScanner scanner, final ParserSibling sibling, final BlockClassifier blockClassifier) {
        this(scanner, sibling, blockClassifier, Map.of());
    }

    public ParagraphParser(final TextScanner scanner, final ParserSibling sibling, final BlockClassifier blockClassifier,
                           final Map<String, String> globalAttributes) {
        this(scanner, sibling, blockClassifier, globalAttributes, new InlineLeafParser(scanner));
    }

    public ParagraphParser(final TextScanner scanner, final ParserSibling sibling, final BlockClassifier blockClassifier,
                           final Map<String, String> globalAttributes, final InlineLeafParser grammar) {
        this.scanner = scanner;
        this.sibling = sibling;
        this.blockClassifier = blockClassifier;
        this.globalAttributes = globalAttributes;
        this.grammar = grammar;
    }

    @FunctionalInterface
    public interface LineParser {
        List<Element> parse(String line, Map<String, String> options);

        default boolean staged() {
            return false;
        }

        static LineParser staged(final LineParser delegate) {
            return new StagedLineParser(delegate);
        }
    }

    private record StagedLineParser(LineParser delegate) implements LineParser {
        @Override
        public List<Element> parse(final String line, final Map<String, String> options) {
            return delegate.parse(line, options);
        }

        @Override
        public boolean staged() {
            return true;
        }
    }

    private boolean hasAttribute(final Map<String, String> attributes, final String name) {
        return attributes.containsKey(name) ||
                (!AttributeEnvironment.isExplicitlyUnset(attributes, name) && globalAttributes.containsKey(name));
    }

    public Paragraph parse(final ParsingContext context, final Map<String, String> options, final LineParser lineParser) {
        return parse(context, options, lineParser, false);
    }

    public Paragraph parse(final ParsingContext context, final Map<String, String> options, final LineParser lineParser,
                           final boolean firstLineIsText) {
        final var enclosingDocument = context.document();
        final var reader = context.reader();
        final var resolver = context.resolver();
        final var includeState = context.includes();
        final var currentAttributes = context.attributes();
        final boolean supportComplexStructures = context.complex();
        final var elements = new ArrayList<Element>();
        final boolean staged = lineParser.staged();
        final var retainedLines = staged ? new RetainedSource() : null;
        final var sourceAttributes = staged ? AttributeEnvironment.copyOf(currentAttributes) : null;
        boolean onlyConditionalsSinceBreak = true; // all elements so far (paragraph start or last hard break) are conditional blocks
        boolean itemText = firstLineIsText;
        final boolean verse = options != null && ParsingOptions.layout(options) == ParsingOptions.Layout.VERSE;
        final boolean hardbreaks = options != null && options.containsKey("hardbreaks-option") ||
                hasAttribute(currentAttributes, "hardbreaks-option") || hasAttribute(currentAttributes, "hardbreaks");
        boolean previousLine = false;
        int previousOrigin = -1;
        String line;
        while ((line = reader.nextLine()) != null && !line.isBlank()) {
            // only the ascii white space, which the trim() of doParse removes too, so doParse reads each line ending the
            // paragraph here (''' followed by u3000 went back and forth for ever); a comment block opens at the first
            // column, as the reader skips it
            final var stripped = scanner.stripTrailingAscii(scanner.stripLeadingAscii(line));
            final boolean textStart = itemText;
            itemText = false;
            if (!textStart && !verse && reader.isComment(line) && !reader.isCommentBlockDelimiter(line)) {
                continue;
            }
            if (!textStart && (!context.listItem() && line.startsWith("=") &&
                    (context.broad() || blockClassifier.probe(line, context).kind() == BlockClassifier.Kind.SECTION) ||
                    blockClassifier.isAttributes(line, context.broad()) ||
                    reader.isCommentBlockDelimiter(line) ||
                    blockClassifier.isRule(stripped) ||
                    sibling.attributeEntry(stripped) != null ||
                    ("+".equals(stripped) && context.listItem()))) {
                reader.rewind();
                break;
            }
            if (!elements.isEmpty() && (opensBlock(line, context) || context.source().registeredBlockAhead(context, line))) {
                reader.rewind();
                break;
            }
            // The list parser must see the untouched physical marker line. Inline folding and hard breaks
            // belong to its first logical item text, not the outer paragraph which dispatches that list.
            final boolean delegatesList = !textStart && supportComplexStructures && elements.isEmpty() && isListMarker(line);
            final boolean blockImage = !textStart && supportComplexStructures && elements.isEmpty() &&
                    stripped.startsWith("image::") && stripped.endsWith("]");
            final int sourceStart = reader.getLineOffset() - 1;
            // Staged callbacks receive the untouched suffix. It is grammar input until replacements
            // have either consumed its physical LF or left it eligible for post_replacements.
            boolean hardBreak = false;
            if (!staged && !delegatesList && line.endsWith(" +")) {
                hardBreak = true;
                line = line.substring(0, line.length() - 2);
            } else if (!staged && !delegatesList && line.endsWith("  ") && line.length() > 2 && line.charAt(line.length() - 3) != ' ') {
                hardBreak = true;
                line = line.substring(0, line.length() - 2);
            }
            // asciidoctor runs its inline substitution on the paragraph with its lines joined, so an inline code span
            // may open at the end of a wrapped line and close on a later one: pre-join such lines into one logical line
            // while a code span is left open. Physical line feeds remain significant in serialized HTML.
            if (supportComplexStructures && !delegatesList && !blockImage && !hardBreak && !hardbreaks && !line.endsWith(" +") && !line.endsWith("  ")) {
                line = joinOpenSpan(context, line);
            }
            if (!staged && hardbreaks && previousLine && !elements.isEmpty() && !(elements.get(elements.size() - 1) instanceof LineBreak)) {
                unwrapFirst(elements);
                elements.add(new LineBreak());
                onlyConditionalsSinceBreak = true;
            }
            // Call at the live cursor exactly once, including source-capable list/admonition dispatch.
            final int origin = reader.getLineNumber();
            if (staged) {
                for (int offset = sourceStart; offset < reader.getLineOffset(); offset++) {
                    retainedLines.add(reader.sourceLine(offset));
                }
            }
            final var parsedLine = lineParser.parse(staged ? line : sibling.earlyAttributeReplacement(line, currentAttributes), options == null ? Map.of() : options);
            onlyConditionalsSinceBreak = addLine(elements, parsedLine, onlyConditionalsSinceBreak, staged, previousOrigin);
            previousOrigin = origin;
            previousLine = true;
            if (hardBreak) {
                unwrapFirst(elements);
                elements.add(new LineBreak());
                onlyConditionalsSinceBreak = true;
            }
            // The simple-admonition callback has already collected its paragraph and left
            // the next boundary on the live reader. Return it to block dispatch, where a
            // dot title is metadata, without making titles interrupt ordinary paragraph text.
            if (parsedLine.size() == 1 && parsedLine.get(0) instanceof Admonition admonition &&
                    "simple".equals(admonition.options().get("content-model"))) {
                break;
            }
            // A standalone image owns its block metadata, even without a blank after it.
            if (blockImage && parsedLine.size() == 1 && parsedLine.get(0) instanceof Macro macro &&
                    !macro.inline() && "image".equals(macro.name())) {
                break;
            }
        }
        if (elements.size() == 1 && elements.get(0) instanceof Paragraph p && (options == null || options.isEmpty()) && !isInlineContainer(p)) {
            if (staged && retainedLines.present && ordinaryInlineChildren(p.children())) {
                return new Paragraph(p.children(), NormalSubstitutionProgram.retain(p.options(), new NormalSubstitutionProgram(
                        retainedLines.text(), sourceAttributes, globalAttributes,
                        SubstitutionParser.orderedBlockFamilies(p.options().get("subs")), scanner, grammar, hardbreaks, p.options())));
            }
            return p;
        }
        final var children = concatenateTexts(staged ? InlineReplacementStage.finishParagraph(elements, hardbreaks) : elements);
        final var entries = options == null ? Map.<String, String>of() : options;
        final boolean lexical = staged && retainedLines.present && ordinaryInlineChildren(children);
        final var retained = lexical ? NormalSubstitutionProgram.retain(entries, new NormalSubstitutionProgram(
                retainedLines.text(), sourceAttributes, globalAttributes,
                SubstitutionParser.orderedBlockFamilies(entries.get("subs")),
                scanner, grammar, hardbreaks, entries)) : entries;
        return new Paragraph(children, retained);
    }

    /** Retain one physical line by identity; only wrapped paragraphs need a join buffer. */
    private static final class RetainedSource {
        private String first;
        private StringBuilder joined;
        private boolean present;

        private void add(final String line) {
            if (!present) {
                first = line;
                present = true;
            } else {
                if (joined == null) {
                    joined = new StringBuilder().append(first);
                }
                joined.append('\n').append(line);
            }
        }

        private String text() {
            return joined == null ? String.valueOf(first) : joined.toString();
        }
    }

    private boolean ordinaryInlineChildren(final List<Element> elements) {
        for (final var element : elements) {
            if (!ordinaryInline(element)) {
                return false;
            }
        }
        return true;
    }

    private boolean ordinaryInline(final Element element) {
        return switch (element.type()) {
            case TEXT, LINK, ANCHOR, ATTRIBUTE, LINE_BREAK -> true;
            case CODE -> ((Code) element).inline();
            case MACRO -> ((Macro) element).inline();
            case PARAGRAPH -> isInlineContainer((Paragraph) element);
            default -> false;
        };
    }

    // Inline parsing has already resolved spacing inside each line. Joining physical lines must not
    // run InlineModel's legacy space-folding projection over their explicit line-feed separators.
    private List<Element> concatenateTexts(final List<Element> elements) {
        // Both callers supply an invocation-owned mutable list, never an extension's list.
        // Compact only after line callbacks finish, preserving explicit LF separators.
        int write = 0;
        for (int read = 0; read < elements.size();) {
            final var element = elements.get(read++);
            if (isPlainText(element)) {
                final var first = (Text) element;
                StringBuilder text = null;
                while (read < elements.size() && isPlainText(elements.get(read))) {
                    if (text == null) {
                        text = new StringBuilder(String.valueOf(first.value()));
                    }
                    text.append(((Text) elements.get(read++)).value());
                }
                elements.set(write++, text == null && first.value() != null &&
                        first.style() == List.<Text.Style>of() && first.options() == Map.<String, String>of() ?
                        first : new Text(List.of(), text == null ? String.valueOf(first.value()) : text.toString(), Map.of()));
            } else {
                elements.set(write++, element);
            }
        }
        if (write < elements.size()) {
            elements.subList(write, elements.size()).clear();
        }
        return elements;
    }

    // Track marks on each physical line once, without rescanning the growing logical line.
    // Quote passes coordinate a paragraph, including list-looking continuation text, but cannot
    // consume the next block, metadata, actual list item, comment or explicit hard break.
    private String joinOpenSpan(final ParsingContext context, final String line) {
        // With no possible opener there is no state to carry across physical lines.
        if (!line.contains("`") && !line.contains("*") && !line.contains("_")) {
            return line;
        }
        final var reader = context.reader();
        final var marks = new OpenMarks();
        marks.accept(line);
        if (!marks.open()) {
            return line;
        }
        StringBuilder joined = null;
        while (marks.open()) {
            final var next = reader.nextLine();
            if (next == null || spanBoundary(next, context)) {
                if (next != null) {
                    reader.rewind();
                }
                break;
            }
            if (joined == null) {
                joined = new StringBuilder(stripTrailingSpaces(line));
            }
            joined.append('\n').append(stripTrailingSpaces(next));
            marks.accept(next);
        }
        return joined == null ? line : joined.toString();
    }

    private boolean spanBoundary(final String line, final ParsingContext context) {
        if (line.isBlank() || line.endsWith(" +") || line.endsWith("  ") ||
                context.reader().isComment(line) || context.reader().isCommentBlockDelimiter(line)) {
            return true;
        }
        final var stripped = line.strip();
        if (sibling.attributeEntry(stripped) != null || "+".equals(stripped) ||
                context.listItem() && ListMarkers.startsList(stripped) ||
                stripped.startsWith("include::") || stripped.startsWith("ifdef::") ||
                stripped.startsWith("ifndef::") || stripped.startsWith("ifeval::") || stripped.startsWith("endif::")) {
            return true;
        }
        return blockClassifier.probe(line, context).kind() != BlockClassifier.Kind.PARAGRAPH;
    }

    private final class OpenMarks {
        private final boolean[] emphasis = new boolean[4];
        private boolean code;
        private boolean quotes;

        private void accept(final String line) {
            // A quote latches this scope open through the paragraph. Preserve every
            // subsequent probe only for custom scanners, where calls can be observable.
            if (quotes && scanner.getClass() == TextScanner.class) {
                return;
            }
            for (int i = 0; i < line.length(); i++) {
                final char mark = line.charAt(i);
                if (mark != '`' && mark != '*' && mark != '_' && mark != '+' || scanner.isEscaped(line, i)) {
                    continue;
                }
                if (mark == '+') {
                    final var pass = scanner.passthroughAt(line, i, line.length());
                    if (pass != null) {
                        i = pass.end() - 1;
                        continue;
                    }
                }
                if (mark == '`') {
                    code = !code;
                } else if (!code && (mark == '*' || mark == '_')) {
                    // Unconstrained and constrained quote passes share the whole paragraph:
                    // a later run can pair with a delimiter left over by an earlier double pair.
                    quotes = true;
                    if (scanner.getClass() == TextScanner.class) {
                        return;
                    }
                    final int width = i + 1 < line.length() && line.charAt(i + 1) == mark ? 2 : 1;
                    final int slot = (mark == '*' ? 0 : 2) + width - 1;
                    final boolean close = i > 0 && !Character.isWhitespace(line.charAt(i - 1)) &&
                            (width == 2 || i + width == line.length() || !scanner.isWordCharacter(line.charAt(i + width)));
                    if (emphasis[slot] && close) {
                        emphasis[slot] = false;
                    } else if (!emphasis[slot] && i + width < line.length() && !Character.isWhitespace(line.charAt(i + width)) &&
                            (width == 2 || i == 0 || !scanner.isWordCharacter(line.charAt(i - 1)) &&
                                    line.charAt(i - 1) != ';' && line.charAt(i - 1) != ':' && line.charAt(i - 1) != '}')) {
                        emphasis[slot] = true;
                    }
                    i += width - 1;
                }
            }
        }

        private boolean open() {
            return quotes || code || emphasis[0] || emphasis[1] || emphasis[2] || emphasis[3];
        }
    }

    private String stripTrailingSpaces(final String line) {
        int end = line.length();
        while (end > 0 && line.charAt(end - 1) == ' ') {
            end--;
        }
        return end == line.length() ? line : line.substring(0, end);
    }

    // a conditional block sharing the paragraph with other elements holds inline elements, see withInlineChildren(), and
    // asciidoctor joins the lines of a paragraph with a line feed, which shows as a space: mergeTexts() writes it between two
    // plain texts, so it is written here where a line starts or ends with another inline element
    private boolean addLine(final List<Element> elements, final List<Element> line, boolean onlyConditionalsSinceBreak,
                            final boolean staged, final int origin) {
        if (line.isEmpty()) {
            return onlyConditionalsSinceBreak;
        }
        if (elements.isEmpty() && line.size() == 1) { // alone in the paragraph until something follows, see unwrapFirst()
            elements.add(line.get(0));
            return line.get(0) instanceof ConditionalBlock;
        }
        unwrapFirst(elements);
        final boolean joined = !elements.isEmpty();
        for (int i = 0; i < line.size(); i++) {
            final var element = line.get(i) instanceof ConditionalBlock block ? withInlineChildren(block) : line.get(i);
            final var added = i == 0 && joined && needsLineEnd(elements.get(elements.size() - 1), element) ?
                    addLineEnd(elements, element, onlyConditionalsSinceBreak, staged, origin) : element;
            elements.add(added);
            if (onlyConditionalsSinceBreak && !(added instanceof ConditionalBlock)) {
                onlyConditionalsSinceBreak = false;
            }
        }
        return onlyConditionalsSinceBreak;
    }

    // the first element was alone in its paragraph, so a conditional block kept its Paragraph, see withInlineChildren()
    private void unwrapFirst(final List<Element> elements) {
        if (elements.size() == 1 && elements.get(0) instanceof ConditionalBlock block) {
            elements.set(0, withInlineChildren(block));
        }
    }

    // writes the line end before the first element of the next line and returns that element. a conditional block takes it
    // at the start of each branch, so a branch that renders nothing leaves no space behind, and at the end of each branch
    // when only conditional blocks come before it since the paragraph start or a hard line break
    private Element addLineEnd(final List<Element> elements, final Element first, final boolean onlyConditionals,
                               final boolean staged, final int origin) {
        final int last = elements.size() - 1;
        if (elements.get(last) instanceof ConditionalBlock before && onlyConditionals) {
            elements.set(last, withLineEnd(before, false));
            return first;
        }
        if (first instanceof ConditionalBlock block) {
            return withLineEnd(block, true);
        }
        elements.add(staged ? InlineReplacementStage.boundary(origin) : new Text(List.of(), "\n", Map.of()));
        return first;
    }

    private boolean needsLineEnd(final Element before, final Element after) {
        return !(before instanceof LineBreak) && !(after instanceof LineBreak) &&
                isInlineOrConditional(before) && isInlineOrConditional(after);
    }

    // the element at the edge of each branch decides: a plain text or a nested conditional block making up the whole branch
    // takes the line end, so a branch that renders nothing leaves no space, another inline element gets a space next to it,
    // and a block or a hard line break ending the branch take none since they end the line. the text is already parsed, so
    // the padded one is a plain Text and not a newText() which reads [[id]] anchors again. recursion also pads every else
    // branch the same way. returns the same block when nothing changes: common cases then allocate nothing
    private ConditionalBlock withLineEnd(final ConditionalBlock block, final boolean atStart) {
        final var children = block.children();
        List<Element> withSpace = children;
        boolean childrenChanged = false;
        if (!children.isEmpty()) {
            final int index = atStart ? 0 : children.size() - 1;
            final var edge = children.get(index);
            if (isPlainText(edge)) {
                final var value = ((Text) edge).value();
                if (!value.isEmpty() && !Character.isWhitespace(atStart ? value.charAt(0) : value.charAt(value.length() - 1))) {
                    withSpace = new ArrayList<>(children.size() + 1);
                    withSpace.addAll(children);
                    withSpace.set(index, new Text(List.of(), atStart ? "\n" + value : value + "\n", Map.of()));
                    childrenChanged = true;
                }
            } else if (children.size() == 1 && edge instanceof ConditionalBlock nested) { // the whole branch: a nested branch that renders nothing leaves no space either
                final var padded = withLineEnd(nested, atStart);
                if (padded != nested) {
                    withSpace = new ArrayList<>(1);
                    withSpace.add(padded);
                    childrenChanged = true;
                }
            } else if (isInlineOrConditional(edge) && (atStart || !(edge instanceof LineBreak))) {
                withSpace = new ArrayList<>(children.size() + 1);
                withSpace.addAll(children);
                withSpace.add(atStart ? 0 : withSpace.size(), new Text(List.of(), "\n", Map.of()));
                childrenChanged = true;
            }
        }
        final var elseBranches = block.elseBranches();
        List<ConditionalBlock> paddedElse = elseBranches;
        if (elseBranches != null) {
            for (int i = 0; i < elseBranches.size(); i++) {
                final var branch = elseBranches.get(i);
                final var padded = withLineEnd(branch, atStart);
                if (padded != branch) {
                    if (paddedElse == elseBranches) { // first change: copy the branches before it
                        paddedElse = new ArrayList<>(elseBranches.subList(0, i));
                    }
                    paddedElse.add(padded);
                } else if (paddedElse != elseBranches) {
                    paddedElse.add(branch);
                }
            }
        }
        if (!childrenChanged && paddedElse == elseBranches) {
            return block;
        }
        return new ConditionalBlock(block.evaluator(), withSpace, paddedElse, block.options());
    }

    // the content of a conditional block is parsed as blocks, so a line of several inline elements is a Paragraph: when the
    // block sits in a paragraph, as asciidoctor's preprocessor would have left the line there, that paragraph is the enclosing
    // one and the block holds its elements directly. a block alone in its paragraph keeps the Paragraph, it is one. recursion
    // also unwraps every else branch. returns the same block when nothing changed: common blocks then allocate nothing
    private ConditionalBlock withInlineChildren(final ConditionalBlock block) {
        final var children = inlineChildren(block.children());
        final var elseBranches = block.elseBranches();
        List<ConditionalBlock> mappedElse = elseBranches;
        if (elseBranches != null) {
            for (int i = 0; i < elseBranches.size(); i++) {
                final var branch = elseBranches.get(i);
                final var mapped = withInlineChildren(branch);
                if (mapped != branch) {
                    if (mappedElse == elseBranches) { // first change: copy the branches before it
                        mappedElse = new ArrayList<>(elseBranches.subList(0, i));
                    }
                    mappedElse.add(mapped);
                } else if (mappedElse != elseBranches) {
                    mappedElse.add(branch);
                }
            }
        }
        if (children == block.children() && mappedElse == elseBranches) {
            return block;
        }
        return new ConditionalBlock(block.evaluator(), children, mappedElse, block.options());
    }

    private List<Element> inlineChildren(final List<Element> children) {
        return children.size() == 1 && children.get(0) instanceof Paragraph p && p.options().isEmpty() ? p.children() : children;
    }

    // asciidoctor's preprocessor keeps the line feeds around the lines a conditional leaves, so a conditional block takes the
    // line end whatever its branches hold, see withLineEnd() for the branches
    private boolean isInlineOrConditional(final Element element) {
        return switch (element.type()) {
            case TEXT, LINK, ANCHOR, ATTRIBUTE, LINE_BREAK, CONDITIONAL_BLOCK -> true;
            case CODE -> ((Code) element).inline();
            case MACRO -> ((Macro) element).inline();
            case PARAGRAPH -> isInlineContainer((Paragraph) element);
            default -> false;
        };
    }

    // the content of a conditional block is parsed as blocks, so a line of several inline elements is a Paragraph: when the
    // block sits in a paragraph, as asciidoctor's preprocessor would have left the line there, that paragraph is the enclosing
    // one and the block holds its elements directly. a block alone in its paragraph keeps the Paragraph, it is one

    private boolean opensBlock(final String line, final ParsingContext context) {
        return switch (blockClassifier.probe(line, context).kind()) {
            case LITERAL, EXAMPLE, CODE, OPEN, TABLE, PASSTHROUGH, PAGE_BREAK, SIDEBAR, QUOTE -> true;
            default -> false;
        };
    }

    private boolean isListMarker(final String line) {
        return ListMarkers.startsList(line);
    }
}
