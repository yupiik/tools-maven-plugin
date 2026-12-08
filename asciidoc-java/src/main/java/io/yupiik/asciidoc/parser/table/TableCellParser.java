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
package io.yupiik.asciidoc.parser.table;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.engine.SourceStream;
import io.yupiik.asciidoc.parser.engine.SourceSupport;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.preprocessor.IncludeParser;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.parser.substitution.InlineReplacements;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import io.yupiik.asciidoc.parser.engine.BlockEngine;

import static io.yupiik.asciidoc.model.Text.Style.BOLD;
import static io.yupiik.asciidoc.model.Text.Style.EMPHASIS;
import static io.yupiik.asciidoc.model.Text.Style.ITALIC;
import static io.yupiik.asciidoc.parser.block.BlockProjection.keepsParagraphs;
import static io.yupiik.asciidoc.parser.block.BlockProjection.unwrapElementIfPossible;
import static io.yupiik.asciidoc.parser.engine.SourceSupport.isListItemReader;
import static io.yupiik.asciidoc.parser.engine.SourceSupport.subReader;
import static io.yupiik.asciidoc.parser.inline.InlineModel.isStyledSpan;
import static io.yupiik.asciidoc.parser.inline.InlineModel.merge;
import static io.yupiik.asciidoc.parser.inline.InlineModel.withStyleOption;
import static java.util.stream.Collectors.joining;

/** Table-cell grammar and model style/option projection; row layout belongs to TableParser. */
public final class TableCellParser {
    private final Map<String, String> globalAttributes;
    private final boolean broad;
    private final BlockEngine grammar;
    private final TextScanner scanner;
    private final ParserSibling sibling;
    private final IncludeParser includeParser;
    public TableCellParser(final TextScanner scanner,
            final ParserSibling sibling,
            final IncludeParser includeParser,
            final Map<String, String> globals,
            final boolean broad,
            final BlockEngine grammar) {
        this.scanner = scanner;
        this.sibling = sibling;
        this.includeParser = includeParser;
        this.globalAttributes = globals;
        this.broad = broad;
        this.grammar = grammar;
    }

    /** Concrete source-aware cell production scoped to one enclosing table invocation. */
    public static final class Invocation {
        private final TableCellParser owner;
        private final Path document;
        private final Reader parent;
        private final ContentResolver resolver;
        private final IncludeState includes;
        private final Map<String, String> attributes;

        public Invocation(
                final TableCellParser owner,
                final Path document,
                final Reader parent,
                final ContentResolver resolver,
                final IncludeState includes,
                final Map<String, String> attributes) {
            this.owner = owner;
            this.document = document;
            this.parent = parent;
            this.resolver = resolver;
            this.includes = includes;
            this.attributes = attributes;
        }

        public Element parse(
                final String style, final List<String> lines, final List<SourceSpan> origins) {
            return owner.parseCell(
                    document, style, lines, parent, resolver, includes, attributes, origins);
        }
    }

    public Element parseCell(final Path enclosingDocument, final String style, final List<String> lines, final Reader parent,
                              final ContentResolver resolver, final IncludeState includeState, final Map<String, String> currentAttributes,
                              final List<SourceSpan> origins) {
        return switch (style) {
            case "a" -> {
                final var reader = origins == null ? subReader(parent, null, lines) : new TableCellReader(parent, lines, origins, true, false);
                final var content = grammar.blocks(ParsingContext.blocks(enclosingDocument, reader, line -> true, resolver,
                reader instanceof SourceStream.SourceReader ? new IncludeState(includeState.depth(), false) : includeState, currentAttributes,
                true, false, keepsParagraphs(currentAttributes, globalAttributes), false, isListItemReader(reader), broad, false, grammar,
                                                grammar.sourceProjector()).projection(true, null));
                yield content.size() == 1 ? content.get(0) : new Paragraph(content, Map.of());
            }
            case "e" -> withTextStyle(parseCell(enclosingDocument, "d", lines, parent, resolver, includeState, currentAttributes, origins), EMPHASIS);
            case "s" -> withTextStyle(parseCell(enclosingDocument, "d", lines, parent, resolver, includeState, currentAttributes, origins), BOLD);
            case "l" -> new Listing(includeParser.handleIncludes(enclosingDocument, String.join("\n", lines), resolver, includeState, currentAttributes, true)
                    .stream()
                    .map(e -> e instanceof Text text ? text.value() : e.toString())
                    .collect(joining()), Map.of());
            case "m" -> new Code(includeParser.handleIncludes(enclosingDocument, String.join("\n", lines), resolver, includeState, currentAttributes, true)
                    .stream()
                    .map(e -> e instanceof Text t ? t.value() : e.toString() /* FIXME */)
                    .map(InlineReplacements::apply)
                    .collect(joining()), Map.of(), true, List.of());
            case "h" -> withCellOptions(parseCell(enclosingDocument, "d", lines, parent, resolver, includeState, currentAttributes, origins), Map.of("role", "header"));
            default -> { // "d", all inline markup
                if (!grammar.hasExtensions()
                        && lines.size() == 1 && scanner.isPlainInlineCellText(lines.get(0))) { // fast path: a single plain-text line
                    yield new Text(List.of(), InlineReplacements.apply(lines.get(0)), Map.of());
                }
                final var reader = origins == null ? subReader(parent, null, lines) : new TableCellReader(parent, lines, origins, false, false);
                // Default cells parse inline paragraphs, not dot-prefixed block titles; AsciiDoc cells keep titles above.
                final var content = grammar.blocks(ParsingContext.blocks(enclosingDocument, reader, line -> true, resolver,
                reader instanceof SourceStream.SourceReader ? new IncludeState(includeState.depth(), false) : includeState, currentAttributes,
                false, true, false, false, isListItemReader(reader), broad, false, grammar,
                                                grammar.sourceProjector()));
                yield content.size() == 1 ? content.get(0) : new Paragraph(content, Map.of());
            }
        };
    }

    private Element withTextStyle(final Element element, final Text.Style style) {
        if (element instanceof Text t) {
            // a text of the style of the cell keeps it once; _see_ is italic, the style of an emphasis cell
            if (t.style().contains(style) || (style == EMPHASIS && t.style().contains(ITALIC))) {
                return t;
            }
            final var styles = new ArrayList<Text.Style>(t.style().size() + 1);
            styles.add(style);
            styles.addAll(t.style());
            return new Text(styles, t.value(), t.options());
        }
        if (element instanceof Paragraph p) {
            if (isStyledSpan(p)) {
                // as a text, a span of the style of the cell stays one span, with its options
                if (p.options().get(style.name()) != null || (style == EMPHASIS && p.options().get(ITALIC.name()) != null)) {
                    return p;
                }
                // a span of another style keeps its options inside the style of the cell: <em><strong class="r">see <a>y</a></strong></em>
                return new Paragraph(List.of(p), withStyleOption(style, Map.of()));
            }
            final var children = new ArrayList<Element>(p.children().size());
            for (final var child : p.children()) {
                children.add(withTextStyle(child, style));
            }
            return new Paragraph(children, p.options());
        }
        return element;
    }

    public Element withCellOptions(final Element element, final Map<String, String> cellOptions) {
        if (cellOptions.isEmpty()) {
            return element;
        }
        if (element instanceof Paragraph p) {
            return new Paragraph(p.children(), merge(p.options(), cellOptions));
        }
        // Project common leaves directly, avoiding a discarded singleton paragraph envelope.
        if (element instanceof Text text) {
            return new Text(text.style(), text.value(), merge(text.options(), cellOptions));
        }
        if (element instanceof Code code) {
            return new Code(code.value(), merge(code.options(), cellOptions), code.inline(), code.lineCallOuts());
        }
        return unwrapElementIfPossible(new Paragraph(List.of(element), cellOptions));
    }
}
