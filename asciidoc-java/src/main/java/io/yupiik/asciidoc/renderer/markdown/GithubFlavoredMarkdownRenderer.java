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
package io.yupiik.asciidoc.renderer.markdown;

import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.block.CalloutParser;
import io.yupiik.asciidoc.parser.block.DescriptionEntries;
import io.yupiik.asciidoc.model.Admonition;
import io.yupiik.asciidoc.model.Anchor;
import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.ConditionalBlock;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.FloatingTitle;
import io.yupiik.asciidoc.model.HorizontalRule;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.OpenBlock;
import io.yupiik.asciidoc.model.OrderedList;
import io.yupiik.asciidoc.model.PageBreak;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.PassthroughBlock;
import io.yupiik.asciidoc.model.Quote;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.inline.PassAttributeContext;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineIntrinsicAttributes;
import io.yupiik.asciidoc.parser.substitution.InlineReplacements;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.SelectiveAttributes;
import io.yupiik.asciidoc.renderer.UnknownMacro;
import io.yupiik.asciidoc.renderer.Visitor;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import io.yupiik.asciidoc.renderer.VisitorState;
import lombok.Getter;
import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;

import static java.util.stream.Collectors.joining;

/**
 * Renders a document as GitHub-Flavored Markdown: ATX headings, fenced code with the language, pipe tables,
 * admonitions as GitHub alerts, callouts as a numbered list after the code block, footnotes.
 * <p>
 * Every block appends its Markdown followed by a blank line. Nested content (admonitions, quotes, list items,
 * table cells) is rendered by the same renderer into a temporary buffer, so a subclass's overrides apply at any
 * depth. When neither the document nor the configuration defines an attribute, its reference stays literal, as
 * asciidoctor does with {@code attribute-missing=skip}. A macro the renderer has no case for is written as text by
 * default, as asciidoctor writes a macro no extension registers, or is ignored or fails the rendering, see
 * {@link Configuration#setUnknownMacro(UnknownMacro)}; an {@code include} macro always
 * fails, since the parser resolves includes before any rendering.
 * <p>
 * The renderer writes the Markdown. It reads the values of the model that need parsing (ids, styles, options,
 * targets, macro labels) with a {@link VisitorSibling}, and keeps the document, the section index and the footnotes in a
 * {@link VisitorState}, which it delegates to when a document or a body starts.
 * <p>
 * A renderer can render several documents one after the other, {@link #visit(Document)} starts from a clean state.
 * Like {@link io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer} it is not thread safe.
 */
public class GithubFlavoredMarkdownRenderer implements Visitor<String> {
    // the characters commonmark reads as markup wherever they sit in a line; '_' is added by escapeText() outside a word
    protected static final String MARKUP_CHARACTERS = "\\\\`*[]<~";

    protected final Configuration configuration;
    protected final VisitorSibling sibling;
    protected final TextScanner scanner;
    private final InlineLeafParser inlineLeafParser;
    protected final VisitorState state; // this is why we are not thread safe
    protected StringBuilder builder = new StringBuilder(); // replaced while a nested block renders, see block()
    // Only inline counters live here. Reading context (including the index) never advances them.
    private final Map<String, String> counters = new HashMap<>();
    private boolean bibliographyList;
    private boolean bibliographySection;
    private List<Element> bibliographySectionChildren;
    private int bibliographyListDepth;
    private int quotedCodeDepth;
    private int executedNormalDepth;

    public GithubFlavoredMarkdownRenderer() {
        this(new Configuration());
    }

    public GithubFlavoredMarkdownRenderer(final Configuration configuration) {
        this(configuration, new VisitorSibling());
    }

    /**
     * @param sibling how the renderer and its state read the model, a subclass of {@link VisitorSibling} changes a
     *                reading in both.
     */
    public GithubFlavoredMarkdownRenderer(final Configuration configuration, final VisitorSibling sibling) {
        this(configuration, sibling, new TextScanner());
    }

    /**
     * @param scanner the character scans of the texts, the same class as the parser's, for an extension which changes a
     *                rule.
     */
    protected GithubFlavoredMarkdownRenderer(final Configuration configuration, final VisitorSibling sibling, final TextScanner scanner) {
        this.configuration = configuration;
        this.sibling = sibling;
        this.scanner = scanner;
        this.inlineLeafParser = new InlineLeafParser(scanner);
        this.state = new VisitorState(sibling, key -> configuration.getAttributes().get(key)) {
            @Override
            public ConditionalBlock.Context context() { // a subclass overriding context() changes the index too
                return GithubFlavoredMarkdownRenderer.this.context();
            }
        };
    }

    // ------------------------------------------------------------------------------------------------------ document

    @Override
    public void visit(final Document document) {
        builder = new StringBuilder();
        counters.clear();
        renderedBlockFields.clear();
        state.visit(document);
        final var header = document.header();
        final var noheader = state.attribute("noheader", null); // asciidoctor: set means true, whatever the value but "false"
        if (header != null && header.title() != null && !header.title().isBlank()
                && (noheader == null || "false".equalsIgnoreCase(noheader.strip()))) {
            visitTitle(header.title());
        }
        visitBody(document.body());
    }

    @Override
    public void visitTitle(final String title) {
        final var value = sibling.substitute(title, context()).strip();
        if (!value.isEmpty()) {
            builder.append("# ").append(value).append("\n\n");
        }
    }

    @Override
    public void visitBody(final Body body) {
        // indexed here rather than in visit(Document), so rendering only a body keeps section links working
        state.visitBody(body);
        final var placement = sibling.tocPlacement(context());
        final var children = body.children();
        if (placement == null) {
            renderChildren(children);
            return;
        }
        switch (placement) {
            case "macro" -> renderChildren(children); // written by visitMacro
            case "preamble" -> { // after the content before the first section
                int firstSection = 0;
                while (firstSection < children.size() && children.get(firstSection).type() != Element.ElementType.SECTION) {
                    firstSection++;
                }
                renderChildren(children.subList(0, firstSection));
                toc(null, null);
                renderChildren(children.subList(firstSection, children.size()));
            }
            default -> {
                toc(null, null);
                renderChildren(children);
            }
        }
    }

    /**
     * Writes the table of contents as a nested list of links to the sections, under its title in bold.
     *
     * @param title       the title of the {@code toc::[]} macro block, {@code null} to use {@code toc-title}.
     * @param macroLevels the {@code levels} attribute of the macro, {@code null} to use {@code toclevels}.
     */
    protected void toc(final String title, final String macroLevels) {
        final int levels = sibling.tocLevels(macroLevels, context());
        int top = Integer.MAX_VALUE; // a book starts at level 0, an article at level 1
        for (final var section : state.tocSections()) {
            if (section.level() <= levels) {
                top = Math.min(top, section.level());
            }
        }
        if (top == Integer.MAX_VALUE) { // asciidoctor writes no table of contents for a document without section
            return;
        }
        final var tocTitle = title != null && !title.isBlank() ? title : state.attribute("toc-title", "Table of Contents");
        if (!tocTitle.isBlank()) {
            builder.append("**").append(sibling.substitute(tocTitle, context()).strip()).append("**\n\n");
        }
        for (final var section : state.tocSections()) {
            if (section.level() <= levels) {
                builder.append("  ".repeat(section.level() - top))
                        .append("- [").append(escapeText(section.title())).append("](#").append(section.id() == null ? "" : section.id()).append(")\n");
            }
        }
        builder.append('\n');
    }

    /**
     * Renders the children of a block container (body, section, open block, ...), where each inline element is a
     * paragraph of its own unless a line break ties it to its neighbours, see {@link #segments(List, boolean)}.
     */
    protected void renderChildren(final List<Element> children) {
        final boolean previous = bibliographySection;
        bibliographySection = children == bibliographySectionChildren;
        try {
            renderSegments(segments(children, false));
        } finally {
            bibliographySection = previous;
        }
    }

    protected void renderSegments(final List<List<Element>> segments) {
        for (final var segment : segments) {
            if (segment.size() == 1 && !sibling.isInline(segment.get(0))) {
                visitElement(segment.get(0));
            } else {
                if (segment.get(0) instanceof Text text) { // the parser gives a paragraph of one text as this text, with the title
                    blockTitle(text.options());
                }
                paragraph(inlineChildren(segment));
            }
        }
    }

    /**
     * Splits sibling elements into segments: each block element alone, and each run of inline elements forming one
     * paragraph.
     * <p>
     * The parser does not wrap every paragraph, so where a paragraph ends is guessed from the whitespace the parser
     * keeps around the styled texts, attributes and links it splits a paragraph into:
     * <ul>
     *     <li>in a {@code Paragraph} the children are one paragraph, except that a delimited block (admonition, list
     *     item) gives its source paragraphs as sibling texts: two unstyled texts meeting with no whitespace are two
     *     paragraphs,</li>
     *     <li>in a block container each inline element is a paragraph, except that a paragraph holding a line break is
     *     given as its inline elements: around a line break, elements meeting on whitespace or punctuation are one
     *     paragraph.</li>
     * </ul>
     * In a {@code Paragraph}, a conditional block is replaced by the children it renders before the split, see
     * {@link VisitorSibling#expandConditionals(List, ConditionalBlock.Context)}: the parser writes the line end at the
     * start of each branch, so conditional lines stay in their paragraph and a conditional paragraph stays apart.
     *
     * @param children       the sibling elements.
     * @param paragraphLevel true for the children of a {@code Paragraph}, false for the children of a block container.
     * @return the segments, in order.
     */
    protected List<List<Element>> segments(final List<Element> children, final boolean paragraphLevel) {
        final var segments = new ArrayList<List<Element>>();
        List<Element> run = null;
        for (final var child : paragraphLevel ? sibling.expandConditionals(children, context()) : children) {
            final var wrapped = run != null && run.get(run.size() - 1) instanceof LineBreak && child instanceof Paragraph paragraph && !sibling.isStyledSpan(paragraph) ?
                    sibling.expandConditionals(paragraph.children(), context()) : null;
            if (wrapped != null && allInline(wrapped)) {
                run.addAll(wrapped); // the parser wraps the line after a line break when it has markup
            } else if (!sibling.isInline(child)) {
                if (run != null) {
                    segments.addAll(paragraphLevel ? splitParagraphRun(run) : splitBlockRun(run));
                    run = null;
                }
                segments.add(List.of(child));
            } else {
                if (run == null) {
                    run = new ArrayList<>();
                }
                run.add(child);
            }
        }
        if (run != null) {
            segments.addAll(paragraphLevel ? splitParagraphRun(run) : splitBlockRun(run));
        }
        return segments;
    }

    // the parser gives the paragraphs of a delimited admonition or of a list item as sibling texts, see segments()
    protected List<List<Element>> splitParagraphRun(final List<Element> run) {
        return split(run, (before, after) -> before instanceof Text b && after instanceof Text a
                && b.style().isEmpty() && a.style().isEmpty()
                && !endsWithWhitespace(b) && !startsWithWhitespaceOrPunctuation(a));
    }

    protected List<List<Element>> splitBlockRun(final List<Element> run) {
        if (run.stream().noneMatch(LineBreak.class::isInstance)) {
            return run.stream().map(List::of).toList();
        }
        return split(run, (before, after) -> !(before instanceof LineBreak) && !(after instanceof LineBreak)
                && !(before instanceof Text b && endsWithWhitespace(b))
                && !(after instanceof Text a && startsWithWhitespaceOrPunctuation(a)));
    }

    private List<List<Element>> split(final List<Element> run, final BiPredicate<Element, Element> isBoundary) {
        final var segments = new ArrayList<List<Element>>();
        var current = new ArrayList<Element>();
        for (final var element : run) {
            if (!current.isEmpty() && isBoundary.test(current.get(current.size() - 1), element)) {
                segments.add(current);
                current = new ArrayList<>();
            }
            current.add(element);
        }
        segments.add(current);
        return segments;
    }

    protected boolean endsWithWhitespace(final Text text) {
        final var value = text.value();
        return value == null || value.isEmpty() || Character.isWhitespace(value.charAt(value.length() - 1));
    }

    protected boolean startsWithWhitespaceOrPunctuation(final Text text) {
        final var value = text.value();
        return value == null || value.isEmpty() || Character.isWhitespace(value.charAt(0)) || ".,;:!?)]}".indexOf(value.charAt(0)) >= 0;
    }

    protected void paragraph(final String text) {
        var value = text.strip();
        if (value.endsWith("\\")) { // a line break ending the paragraph
            value = value.substring(0, value.length() - 1).strip();
        }
        if (!value.isEmpty()) {
            builder.append(escapeLineStarts(value)).append("\n\n");
        }
    }

    @Override
    public ConditionalBlock.Context context() {
        return name -> counters.containsKey(name) ? counters.get(name) : state.attributes().attribute(name);
    }

    /**
     * @return the Markdown, ending with one line feed as a text file does.
     */
    @Override
    public String result() {
        final var body = builder.toString().strip();
        if (state.footnotes().isEmpty()) {
            return body + '\n';
        }
        final var result = new StringBuilder(body);
        if (!body.isEmpty()) {
            result.append("\n\n");
        }
        for (final var footnote : state.footnotes()) {
            final var text = footnote.text().strip();
            result.append("[^").append(footnote.label()).append("]:").append(text.isEmpty() ? "" : " ").append(text).append('\n');
        }
        return result.toString();
    }

    // -------------------------------------------------------------------------------------------------------- blocks

    @Override
    public void visitSection(final Section section) {
        heading(section.level(), section.title(), section.options());
        final boolean previous = bibliographySection;
        final var previousChildren = bibliographySectionChildren;
        bibliographySectionChildren = "bibliography".equals(section.options().get("")) ? section.children() : null;
        try {
            renderChildren(section.children());
        } finally {
            bibliographySection = previous;
            bibliographySectionChildren = previousChildren;
        }
    }

    @Override
    public void visitFloatingTitle(final FloatingTitle title) {
        heading(title.level(), title.title(), title.options());
    }

    protected void heading(final int level, final Element title, final Map<String, String> options) {
        final var id = state.sectionId(options, title);
        if (id != null && (sibling.id(options) != null || state.isReferenced(id))) {
            anchor(id);
        }
        builder.append("#".repeat(Math.max(1, Math.min(level, 6)))).append(' ').append(inline(title).strip()).append("\n\n");
    }

    /**
     * Markdown has no syntax for an id, an empty HTML anchor keeps the {@code #id} links working. The line is written
     * right before the heading or the paragraph it belongs to.
     */
    protected void anchor(final String id) {
        builder.append("<a id=\"").append(id).append("\"></a>\n");
    }

    /**
     * Writes the anchor of a block on a line of its own, so it can precede any block (a table cannot follow a
     * paragraph line directly).
     */
    protected void blockAnchor(final Map<String, String> options) {
        final var id = sibling.id(options);
        if (id != null) {
            anchor(id);
            builder.append('\n');
        }
    }

    @Override
    public void visitParagraph(final Paragraph paragraph) {
        if (sibling.isStyledSpan(paragraph)) { // a styled span outside a paragraph
            paragraph(inline(paragraph));
            return;
        }
        final var id = sibling.id(paragraph.options());
        if (id != null) {
            anchor(id);
        }
        blockTitle(paragraph.options());
        final var program = normalProgram(paragraph);
        if (program != null) {
            paragraph(normalCell(program, paragraph.options()));
            return;
        }
        renderSegments(segments(paragraph.children(), true));
    }

    @Override
    public void visitText(final Text text) {
        blockTitle(text.options());
        paragraph(inline(text));
    }

    @Override
    public void visitLink(final Link link) {
        paragraph(inline(link));
    }

    @Override
    public void visitAnchor(final Anchor anchor) {
        paragraph(inline(anchor));
    }

    @Override
    public void visitLineBreak(final LineBreak lineBreak) {
        // only reached outside a paragraph, renderChildren keeps a line break inside its paragraph
        builder.append("\\\n");
    }

    @Override
    public void visitAttribute(final Attribute attribute) {
        if (isCounter(attribute.attribute())) {
            builder.append(counterText(attribute.attribute(), true));
            return;
        }
        final var value = context().attribute(attribute.attribute());
        if (value == null) {
            builder.append('{').append(attribute.attribute()).append("}\n\n");
            return;
        }
        renderChildren(attribute.evaluator().apply(value));
    }

    @Override
    public void visitCode(final Code code) {
        if (code.inline()) {
            builder.append(inline(code));
            return;
        }
        blockAnchor(code.options());
        blockTitle(code.options());
        fence(fenceInfo(options(code.options())), withCallOutMarkers(code));
        final var callOuts = CalloutParser.descriptions(code); // retain parsed description identities
        if (!callOuts.isEmpty()) {
            for (final var callOut : callOuts) { // a callout can carry blocks, attached with +
                listItem(callOut.number() + ". ", callOut.text());
            }
            builder.append('\n');
        }
    }

    /**
     * The parser removed the callout markers from the code and records which callouts ended each line
     * ({@link Code#lineCallOuts()}), this puts the markers back in their source form, {@code a=b <1><2>}.
     */
    protected String withCallOutMarkers(final Code code) {
        final var program = normalProgram(code.options());
        if (program != null && program.verbatim() && !code.lineCallOuts().isEmpty()) {
            return fencedVerbatim(program, code);
        }
        final var value = program != null && program.verbatim() ? fencedVerbatim(program) : code.value() == null ? "" : code.value();
        if (code.lineCallOuts().isEmpty()) {
            return value;
        }
        final var lines = value.split("\n", -1);
        final var out = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            out.append(lines[i]);
            if (i < code.lineCallOuts().size() && !code.lineCallOuts().get(i).isEmpty()) {
                out.append(' ');
                final var references = code.lineCallOuts().get(i);
                for (int index = 0; index < references.size(); index++) {
                    if (CalloutParser.marker(references, index)) {
                        out.append('<').append(references.get(index).number()).append('>');
                    }
                }
            }
            if (i < lines.length - 1) {
                out.append('\n');
            }
        }
        return out.toString();
    }

    @Override
    public void visitListing(final Listing listing) {
        final var options = options(listing.options());
        blockAnchor(options);
        blockTitle(options);
        final var program = normalProgram(listing.options());
        fence(fenceInfo(options), program != null && program.verbatim() && listing.options().containsKey("subs") ?
                fencedVerbatim(program) : listing.value() == null ? "" : listing.value());
    }

    /**
     * @return the info string of a code fence: the language, else the style of a diagram block such as
     * {@code [mermaid]}; empty for the {@code source}, {@code listing} and {@code literal} styles, which name no language.
     */
    protected String fenceInfo(final Map<String, String> options) {
        final var language = sibling.language(options);
        if (!language.isEmpty()) {
            return language;
        }
        final var style = sibling.styleName(options);
        if ("source".equals(style) || "listing".equals(style) || "literal".equals(style)) {
            return "";
        }
        for (int i = 0; i < style.length(); i++) { // a backtick or a space would end the info string of the fence
            if (style.charAt(i) == '`' || Character.isWhitespace(style.charAt(i))) {
                return "";
            }
        }
        return style;
    }

    /**
     * The fence is one backtick longer than the longest run of backticks in the code, and at least three long, so no
     * line of the code can close it.
     */
    protected void fence(final String language, final String value) {
        final var fence = "`".repeat(Math.max(3, longestBacktickRun(value) + 1));
        builder.append(fence).append(language == null ? "" : language).append('\n').append(value);
        if (!value.endsWith("\n")) {
            builder.append('\n');
        }
        builder.append(fence).append("\n\n");
    }

    /**
     * @return the length of the longest run of backticks in the value, which a Markdown code delimiter must exceed.
     */
    protected int longestBacktickRun(final String value) {
        int longest = 0;
        int current = 0;
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) == '`') {
                longest = Math.max(longest, ++current);
            } else {
                current = 0;
            }
        }
        return longest;
    }

    private final Map<NormalSubstitutionProgram, String> renderedBlockFields = new IdentityHashMap<>();

    protected void blockTitle(final Map<String, String> options) {
        final var title = options == null ? null : options.get("title");
        if (title != null && !title.isBlank()) {
            builder.append("**");
            final var field = NormalSubstitutionProgram.fieldFrom(options, "title");
            // Caller-created AST fields have no pending lexical invocation: their strings are terminal.
            builder.append(field != null && field.program() != null ?
                    renderedBlockFields.computeIfAbsent(field.program(), this::normal) : escapeText(title.strip()));
            builder.append("**\n\n");
        }
    }

    @Override
    public void visitUnOrderedList(final UnOrderedList list) {
        final boolean previous = bibliographyList;
        final var style = list.options().get("");
        bibliographyList = "bibliography".equals(style) || (style == null && bibliographySection && bibliographyListDepth == 0);
        bibliographyListDepth++;
        try {
            renderList(list.children(), false, options(list.options()));
        } finally {
            bibliographyListDepth--;
            bibliographyList = previous;
        }
    }

    @Override
    public void visitOrderedList(final OrderedList list) {
        final boolean previous = bibliographyList;
        bibliographyList = "bibliography".equals(list.options().get(""));
        bibliographyListDepth++;
        try {
            renderList(list.children(), true, options(list.options()));
        } finally {
            bibliographyListDepth--;
            bibliographyList = previous;
        }
    }

    protected void renderList(final List<Element> items, final boolean ordered, final Map<String, String> options) {
        blockAnchor(options);
        blockTitle(options);
        int number = 1;
        final var start = ordered ? sibling.listStart(options) : null;
        if (start != null) { // GFM list numbers are 0 to 999999999, a negative start cannot be written
            number = Math.max(0, Math.min(999_999_999, start));
        }
        for (final var item : items) {
            listItem(ordered ? number++ + ". " : "- ", item);
        }
        builder.append('\n');
    }

    /**
     * Writes a list item: its first paragraph on the marker line, then the rest of the item (continuation paragraphs,
     * code blocks, nested lists) in source order, indented under the marker.
     */
    protected void listItem(final String marker, final Element item) {
        final var program = item instanceof Paragraph paragraph ? normalProgram(paragraph) : null;
        final var segments = new ArrayList<>(segments(item instanceof Paragraph paragraph && !sibling.isStyledSpan(paragraph) && program == null ? paragraph.children() : List.of(item), true));
        if (!segments.isEmpty() && segments.get(0).size() == 1 && segments.get(0).get(0) instanceof Paragraph wrapped && !sibling.isStyledSpan(wrapped)) {
            final var lines = sibling.expandConditionals(wrapped.children(), context());
            if (normalProgram(wrapped) == null && isOneParagraph(lines)) { // first paragraph of an item carrying blocks
                segments.set(0, lines);
            }
        }
        final var first = segments.isEmpty() || !(sibling.isInline(segments.get(0).get(0)) ||
                segments.get(0).get(0) instanceof Paragraph paragraph && normalProgram(paragraph) != null) ? List.<Element>of() : segments.remove(0);
        builder.append(marker).append(checkbox(item)).append(escapeLineStarts(inlineChildren(first).strip())).append('\n');
        final var indent = " ".repeat(marker.length());
        // The bibliography macro belongs to the item head, not attached blocks.
        final boolean previous = bibliographyList;
        bibliographyList = false;
        try {
            // the rest of the item, in source order: continuation paragraphs, code blocks, nested lists
            for (final var segment : segments) {
                final var rendered = segment.size() == 1 && !sibling.isInline(segment.get(0)) ?
                        block(segment) : escapeLineStarts(inlineChildren(segment).strip());
                if (rendered.isEmpty()) {
                    continue;
                }
                final var nestedList = segment.size() == 1 && (segment.get(0).type() == Element.ElementType.UNORDERED_LIST
                        || segment.get(0).type() == Element.ElementType.ORDERED_LIST);
                if (!nestedList && !(builder.length() >= 2 && builder.charAt(builder.length() - 2) == '\n'
                        && builder.charAt(builder.length() - 1) == '\n')) {
                    builder.append('\n');
                }
                builder.append(indent(rendered, indent)).append('\n');
                if (!nestedList) {
                    builder.append('\n');
                }
            }
        } finally {
            bibliographyList = previous;
        }
    }

    protected String checkbox(final Element item) {
        if (!sibling.isChecklistItem(item)) {
            return "";
        }
        return sibling.isChecked(item) ? "[x] " : "[ ] ";
    }

    @Override
    public void visitDescriptionList(final DescriptionList list) {
        blockAnchor(list.options());
        blockTitle(list.options());
        // GFM has no description list, a bold term followed by a hard line break and the description.
        for (final var entry : DescriptionEntries.groups(list.children())) {
            for (int i = 0; i < entry.terms().size(); i++) {
                if (i > 0) {
                    builder.append("\\\n");
                }
                builder.append("**").append(inline(entry.terms().get(i)).strip()).append("**");
            }
            final var description = entry.description();
            if (description == null) {
                builder.append("\n\n");
            } else if (isOneParagraph(sibling.expandConditionals(
                    description instanceof Paragraph paragraph ? paragraph.children() : List.of(description), context()))) {
                builder.append("\\\n").append(escapeLineStarts(inline(description).strip())).append("\n\n");
            } else {
                builder.append("\n\n").append(indent(block(List.of(description)), "  ")).append("\n\n");
            }
        }
    }

    @Override
    public void visitAdmonition(final Admonition admonition) {
        alert(admonition.level(), options(admonition.options()), List.of(admonition.content()));
    }

    /**
     * GitHub alert, {@code > [!NOTE]} followed by the content as a quote.
     */
    protected void alert(final Admonition.Level level, final Map<String, String> options, final List<Element> content) {
        blockAnchor(options);
        builder.append("> [!").append(level.name()).append("]\n");
        final var title = options.get("title");
        if (title != null && !title.isBlank()) {
            builder.append("> **").append(title.strip()).append("**\n>\n");
        }
        builder.append(quote(block(content))).append("\n\n");
    }

    @Override
    public void visitOpenBlock(final OpenBlock block) {
        final var options = options(block.options());
        final var level = sibling.admonitionLevel(sibling.styleName(options));
        if (level != null) {
            alert(level, options, block.children());
            return;
        }
        if ("example".equals(sibling.styleName(options)) && sibling.hasOption(options, "collapsible")) {
            blockAnchor(options);
            final var title = options.getOrDefault("title", "Details");
            builder.append(sibling.hasOption(options, "open") ? "<details open>" : "<details>")
                    .append("\n<summary>").append(title.strip()).append("</summary>\n\n")
                    .append(block(block.children())).append("\n\n</details>\n\n");
            return;
        }
        blockAnchor(options);
        blockTitle(options);
        final var body = block(block.children());
        if (!body.isEmpty()) {
            builder.append(body).append("\n\n");
        }
    }

    @Override
    public void visitQuote(final Quote quoteBlock) {
        final var options = options(quoteBlock.options());
        blockAnchor(options);
        blockTitle(options);
        final var body = new StringBuilder(block(quoteBlock.children()));
        final var attribution = options.get("attribution");
        final var cite = options.get("citetitle");
        if (attribution != null && !attribution.isBlank()) {
            body.append("\n\n\u2014 ").append(attribution.strip());
            if (cite != null && !cite.isBlank()) {
                body.append(", ").append(cite.strip());
            }
        } else if (cite != null && !cite.isBlank()) {
            body.append("\n\n\u2014 ").append(cite.strip());
        }
        builder.append(quote(body.toString())).append("\n\n");
    }

    @Override
    public void visitTable(final Table table) {
        final var rows = table.elements();
        if (rows == null || rows.isEmpty()) {
            return;
        }
        final var options = options(table.options());
        blockAnchor(options);
        blockTitle(options);
        final int columns = rows.stream().mapToInt(List::size).max().orElse(0);
        if (columns == 0) {
            return;
        }
        final var header = !sibling.hasOption(options, "noheader");
        final var headerCells = new ArrayList<String>();
        int first = 0;
        if (header) {
            for (final var cell : rows.get(0)) {
                headerCells.add(cell(cell));
            }
            first = 1;
        }
        while (headerCells.size() < columns) {
            headerCells.add("");
        }
        builder.append("| ").append(String.join(" | ", headerCells)).append(" |\n");
        builder.append("|").append(" --- |".repeat(columns)).append('\n');
        for (int i = first; i < rows.size(); i++) {
            final var cells = new ArrayList<String>();
            for (final var cell : rows.get(i)) {
                cells.add(cell(cell));
            }
            while (cells.size() < columns) {
                cells.add("");
            }
            builder.append("| ").append(String.join(" | ", cells)).append(" |\n");
        }
        builder.append('\n');
    }

    /**
     * Cells are single-line in GFM: block content is flattened and pipes are escaped.
     */
    private boolean tableCell;

    protected String cell(final Element element) {
        final var previous = tableCell;
        tableCell = true;
        try {
            return renderCell(element);
        } finally {
            tableCell = previous;
        }
    }

    private String renderCell(final Element element) {
        if (element instanceof Paragraph paragraph) {
            if (ParsingOptions.cellStyle(paragraph.options()) == ParsingOptions.CellStyle.MONOSPACE) {
                final var program = normalProgram(paragraph);
                final var content = program == null ? inlineCode(inlineChildren(paragraph.children())) : normalCell(program, paragraph.options());
                return content.strip().replace("|", "\\|").replace("\n", "<br>");
            }
            final var styles = sibling.spanStyles(paragraph);
            if (!styles.isEmpty() && styles.stream().allMatch(style -> style == Text.Style.BOLD ||
                    style == Text.Style.ITALIC || style == Text.Style.EMPHASIS)) {
                final var program = normalProgram(paragraph);
                final var cellStyle = ParsingOptions.cellStyle(paragraph.options());
                if (program != null && cellStyle != null && normalDropLine(program)) {
                    // Dropping a physical line belongs to the whole BODY, before the cell's presentation.
                    return normalCell(program, paragraph.options())
                            .strip().replace("|", "\\|").replace("\n", "<br>");
                }
                // GFM cannot nest identical emphasis delimiters. Distribute the cell style over
                // its intact inline runs, merging with (rather than wrapping) each run's style.
                final var children = paragraph.children().stream().map(child -> styledCellChild(child, styles)).toList();
                return inlineChildren(children).strip().replace("|", "\\|").replace("\n", "<br>");
            }
        }
        final var titled = element instanceof Text single && options(single.options()).get("title") != null; // a titled paragraph, see renderSegments
        final var text = sibling.isInline(element) && !titled ? inline(element) : block(List.of(element));
        return text.strip().replace("|", "\\|").replace("\n\n", "<br><br>").replace("\n", "<br>");
    }

    private Element styledCellChild(final Element child, final List<Text.Style> styles) {
        if (child instanceof Text text) {
            final var merged = new ArrayList<>(text.style());
            styles.stream().filter(style -> !merged.contains(style)).forEach(merged::add);
            return new Text(merged, text.value(), text.options());
        }
        final var options = new HashMap<>(child instanceof Paragraph p ? p.options() : Map.<String, String>of());
        if (styles.contains(Text.Style.EMPHASIS)) {
            options.remove(Text.Style.ITALIC.name());
        } else if (styles.contains(Text.Style.ITALIC)) {
            options.remove(Text.Style.EMPHASIS.name());
        }
        styles.forEach(style -> options.put(style.name(), ""));
        return new Paragraph(child instanceof Paragraph p ? p.children() : List.of(child), options);
    }

    @Override
    public void visitPassthroughBlock(final PassthroughBlock block) {
        if (block.value() != null && !block.value().isBlank()) {
            builder.append(block.value().strip()).append("\n\n");
        }
    }

    @Override
    public void visitHorizontalRule(final HorizontalRule rule) {
        builder.append("---\n\n");
    }

    @Override
    public void visitPageBreak(final PageBreak pageBreak) {
        // Markdown has no page break
    }

    @Override
    public void visitConditionalBlock(final ConditionalBlock block) {
        renderChildren(sibling.renderedChildren(block, context()));
    }

    @Override
    public void visitMacro(final Macro macro) {
        if (macro.inline()) {
            builder.append(inline(macro));
            return;
        }
        final var options = options(macro.options());
        switch (macro.name()) {
            case "image" -> {
                blockAnchor(options);
                builder.append(image(macro));
                final var title = options.get("title");
                if (title != null && !title.isBlank()) {
                    builder.append("\n*").append(title.strip()).append('*');
                }
                builder.append("\n\n");
            }
            case "toc" -> {
                if ("macro".equals(sibling.tocPlacement(context()))) { // asciidoctor ignores the macro unless the toc attribute is macro
                    toc(options.get("title"), options.get("levels"));
                }
            }
            case "include" -> throw unresolvedInclude(macro);
            case "video", "audio" -> {
                final var target = (macro.label() == null ? "" : macro.label()).strip();
                builder.append('[').append(target).append("](").append(destination(target)).append(")\n\n");
            }
            default -> {
                final var text = inlineMacro(macro).strip();
                if (!text.isEmpty()) {
                    builder.append(text).append("\n\n");
                }
            }
        }
    }

    // -------------------------------------------------------------------------------------------------------- inline

    /**
     * Renders one element as inline Markdown; block elements are rendered into a temporary buffer and returned as text.
     */
    protected String inline(final Element element) {
        if (element == null) {
            return "";
        }
        final var retained = element instanceof Paragraph paragraph ? paragraph.options() :
                element instanceof Text text ? text.options() :
                element instanceof Link link ? link.options() :
                element instanceof Code code && code.inline() ? code.options() :
                element instanceof Macro macro && macro.inline() ? macro.options() : null;
        final var program = retained == null ? null : normalProgram(retained);
        if (program != null) {
            return normalCell(program, retained);
        }
        return switch (element.type()) {
            case TEXT -> text((Text) element);
            case CODE -> {
                final var code = (Code) element;
                yield code.inline() ? inlineCode(code.value()) : block(List.of(element));
            }
            case LINK -> link((Link) element);
            case MACRO -> {
                final var macro = (Macro) element;
                yield macro.inline() ? inlineMacro(macro) : block(List.of(element));
            }
            case ANCHOR -> anchorLink((Anchor) element);
            case ATTRIBUTE -> attributeText((Attribute) element);
            case LINE_BREAK -> "\\\n";
            case PARAGRAPH -> {
                final var paragraph = (Paragraph) element;
                if (paragraph.options().containsKey(InlineSource.QUOTED_CODE)) {
                    yield quotedCode(paragraph);
                }
                final var styles = sibling.spanStyles(paragraph);
                yield styles.isEmpty() ?
                        inlineChildren(sibling.expandConditionals(paragraph.children(), context())) :
                        styledSpan(paragraph, styles, "", null);
            }
            default -> block(List.of(element));
        };
    }

    // the lines of a list item or of a description written after the marker or the term: inline elements, one paragraph
    private boolean isOneParagraph(final List<Element> lines) {
        return allInline(lines) && segments(lines, true).size() == 1;
    }

    private boolean allInline(final List<Element> elements) {
        for (final var element : elements) {
            if (!sibling.isInline(element)) {
                return false;
            }
        }
        return true;
    }

    private String inlineChildren(final List<Element> children) {
        final var text = new StringBuilder();
        appendInline(children, null, text);
        return text.toString();
    }

    private String quotedCode(final Paragraph paragraph) {
        quotedCodeDepth++;
        try {
            return idAnchor(paragraph.options()) + inlineCode(inlineChildren(paragraph.children()));
        } finally {
            quotedCodeDepth--;
        }
    }

    // an attribute value is written in place, so a styled span inside it sees the text around the attribute
    protected void appendInline(final List<Element> children, final Element after, final StringBuilder text) {
        for (int i = 0; i < children.size(); i++) {
            final var child = children.get(i);
            final var next = i + 1 < children.size() ? children.get(i + 1) : after;
            if (child instanceof Paragraph paragraph) {
                if (paragraph.options().containsKey(InlineSource.QUOTED_CODE) && normalProgram(paragraph) == null) {
                    text.append(quotedCode(paragraph));
                    continue;
                }
                final var program = normalProgram(paragraph);
                if (program != null) {
                    text.append(normalCell(program, paragraph.options()));
                    continue;
                }
                final var styles = sibling.spanStyles(paragraph);
                if (!styles.isEmpty()) {
                    text.append(styledSpan(paragraph, styles, text, next));
                    continue;
                }
            }
            final var value = child instanceof Attribute attribute ? attributeElements(attribute) : null;
            if (value != null) {
                appendInline(value, next, text);
            } else {
                text.append(inline(child));
            }
        }
    }

    protected String text(final Text text) {
        final var value = text.value() == null ? "" : text.value();
        if (quotedCodeDepth > 0 && !text.options().containsKey("anchor") && !text.options().containsKey("bibliography")) {
            return styled(value, text.style());
        }
        final var prefix = idAnchor(text.options());
        if (text.options().containsKey("bibliography")) {
            if (ParsingOptions.anchorSyntax(text.options()) == ParsingOptions.AnchorSyntax.BIBLIOGRAPHY &&
                    (!bibliographyList || !text.style().isEmpty())) {
                return styled(escapeText("[") + prefix + escapeText("]"), text.style());
            }
            final var field = ParsingOptions.anchorField(text.options());
            return prefix + escapeText("[") + (field != null && field.nativeReftext() && field.reftext() != null && text.options().containsKey("reftext") ?
                    normalEvents(field.program(), field.reftext()) : escapeText(text.options().getOrDefault("reftext", text.options().get("id")))) + escapeText("]");
        }
        if (text.style() == null || text.style().isEmpty() || value.isBlank()) {
            return prefix + escapeText(value);
        }
        // GFM emphasis cannot start or end with a space: keep surrounding whitespace outside the markup
        final int start = scanner.skipWhitespace(value, 0);
        final int end = scanner.trailingWhitespaceStart(value, value.length());
        return prefix + value.substring(0, start) + styled(escapeText(value.substring(start, end)), text.style()) + value.substring(end);
    }

    /**
     * @param span   a styled span, see {@link VisitorSibling#spanStyles(Element)}.
     * @param styles the styles of the span.
     * @param before what is written before the span in its paragraph.
     * @param next   the element after the span, null when the span ends its paragraph.
     */
    protected String styledSpan(final Paragraph span, final List<Text.Style> styles, final CharSequence before, final Element next) {
        final var prefix = idAnchor(span.options());
        final boolean previousBibliography = bibliographyList;
        final String content;
        bibliographyList = false; // quote substitution precedes bibliography macro recognition
        try {
            content = inlineChildren(span.children());
        } finally {
            bibliographyList = previousBibliography;
        }
        if (content.isBlank()) {
            return prefix + content;
        }
        final int start = scanner.skipWhitespace(content, 0);
        final int end = scanner.trailingWhitespaceStart(content, content.length());
        final var inner = content.substring(start, end);
        // commonmark reads no emphasis in a marker between a letter or a digit and a punctuation mark: **see [y](https://a.io)**now
        // stays as written, so a span starting or ending with punctuation next to a word gets HTML tags
        final boolean glued = (start == 0 && !Character.isLetterOrDigit(inner.charAt(0)) && endsGlued(before)) ||
                (end == content.length() && !Character.isLetterOrDigit(inner.charAt(inner.length() - 1)) && startsGlued(next));
        final var renderedStyles = tableCell && (span.options().containsKey("role") || span.options().containsKey("id")) ?
                styles.stream().filter(style -> style != Text.Style.MARK).toList() : styles;
        return prefix + content.substring(0, start) + (glued ? htmlStyled(inner, renderedStyles) : styled(inner, renderedStyles)) + content.substring(end);
    }

    // the Markdown written before a span ends with a letter or a digit, maybe followed by * or ~ markers
    protected boolean endsGlued(final CharSequence text) {
        int end = text.length();
        while (end > 0 && (text.charAt(end - 1) == '*' || text.charAt(end - 1) == '~')) {
            end--;
        }
        return end > 0 && Character.isLetterOrDigit(text.charAt(end - 1));
    }

    // the element after a span is written starting with a letter or a digit, or with a * or ~ marker (then what follows
    // that marker is not known here, so the span is treated as glued)
    protected boolean startsGlued(final Element element) {
        if (element instanceof Text text) {
            final var value = text.value();
            if (value == null || value.isEmpty() || Character.isWhitespace(value.charAt(0))) {
                return false;
            }
            return text.style() == null || text.style().isEmpty() ? Character.isLetterOrDigit(value.charAt(0)) : startsWithMarker(text.style());
        }
        if (element instanceof Paragraph paragraph) {
            final var styles = sibling.spanStyles(paragraph);
            if (!styles.isEmpty()) {
                return startsWithMarker(styles);
            }
        }
        if (element instanceof Attribute attribute) {
            if (isCounter(attribute.attribute())) {
                final var value = counterText(attribute.attribute(), false);
                return !value.isEmpty() && Character.isLetterOrDigit(value.charAt(0));
            }
            final var value = attributeElements(attribute);
            return value != null && !value.isEmpty() && startsGlued(value.get(0));
        }
        return element instanceof Macro; // an unknown macro is written as text
    }

    // styled() writes the last style outermost
    protected boolean startsWithMarker(final List<Text.Style> styles) {
        return switch (styles.get(styles.size() - 1)) {
            case BOLD, ITALIC, EMPHASIS, STRIKETHROUGH -> true;
            default -> false;
        };
    }

    // the markup of each style around a content already written as Markdown
    protected String styled(final String content, final List<Text.Style> styles) {
        var styled = content;
        for (final var style : styles) {
            styled = switch (style) {
                case BOLD -> "**" + styled + "**";
                case ITALIC, EMPHASIS -> "*" + styled + "*";
                case STRIKETHROUGH -> "~~" + styled + "~~";
                case MARK -> "<mark>" + styled + "</mark>";
                case SUB -> "<sub>" + styled + "</sub>";
                case SUP -> "<sup>" + styled + "</sup>";
                default -> styled;
            };
        }
        return styled;
    }

    // the HTML tag of each style around a content already written as Markdown, where a marker would not be read
    protected String htmlStyled(final String content, final List<Text.Style> styles) {
        var styled = content;
        for (final var style : styles) {
            styled = switch (style) {
                case BOLD -> "<strong>" + styled + "</strong>";
                case ITALIC, EMPHASIS -> "<em>" + styled + "</em>";
                case STRIKETHROUGH -> "<del>" + styled + "</del>";
                case MARK -> "<mark>" + styled + "</mark>";
                case SUB -> "<sub>" + styled + "</sub>";
                case SUP -> "<sup>" + styled + "</sup>";
                default -> styled;
            };
        }
        return styled;
    }

    // the anchor of an id written before a text or a styled span, [#id]#...#
    protected String idAnchor(final Map<String, String> options) {
        final var id = options(options).get("id");
        return id != null && !id.isBlank() ? "<a id=\"" + id.strip() + "\"></a>" : "";
    }

    /**
     * A code span is delimited by more backticks than the longest run inside it, padded with a space when it holds
     * backticks so one at its start or end does not join the delimiter.
     */
    protected String inlineCode(final String value) {
        final var code = value == null ? "" : value;
        final int longest = longestBacktickRun(code);
        if (longest == 0) {
            return "`" + code + "`";
        }
        final var delimiter = "`".repeat(longest + 1);
        return delimiter + ' ' + code + ' ' + delimiter;
    }

    protected String link(final Link link) {
        consumeLinkOptions(link.options(), true);
        // the parser already substituted the url of a link and dropped the backslash of an escaped reference,
        // so substituting again would replace a \{name} the author asked to keep, as the HTML renderer does not
        final var query = sibling.mailtoQuery(NormalSubstitutionProgram.queryLink(link)); // empty for every link but a mailto: with a subject
        final var url = link.url() == null ? "" : query.isEmpty() ? link.url().strip() : link.url().strip() + query; // no new string for the common link
        if (link.options() != null && "inline-code".equals(link.options().get("role"))) {
            // written in backticks: a bare URL stays code (Markdown cannot link inside a code span),
            // a labelled link keeps its target and shows the label as code
            final var text = link.label() == null ? "" : sibling.plainText(link.label(), context()).strip();
            return text.isEmpty() || text.equals(url) ? inlineCode(url) : "[" + inlineCode(text) + "](" + destination(url) + ")";
        }
        if (quotedCodeDepth > 0 && bareCodeUrl(link)) {
            return url;
        }
        final var list = ParsingOptions.optionList(link.options());
        final var channel = list == null ? null : list.channels().get("");
        final var label = channel != null && channel.events() != null ? normalEvents(list.program(), channel.events()).strip() :
                link.label() == null ? "" : inline(link.label()).strip();
        return link(url, label);
    }

    private String link(final String url, final String label) {
        if (label.isEmpty() || label.equals(url)) {
            if (quotedCodeDepth > 0) {
                return "[" + label + "](" + destination(url) + ")";
            }
            // an autolink needs a scheme and no space, other targets become a link showing the target,
            // escaped so a <name> placeholder in it is not read as an HTML tag
            return sibling.isUri(url) && url.equals(destination(url)) ?
                    "<" + url + ">" :
                    "[" + escapeText(url) + "](" + destination(url) + ")";
        }
        return "[" + label + "](" + destination(url) + ")";
    }

    private boolean bareLink(final Link link) {
        return ParsingOptions.optionList(link.options()) == null && link.label() instanceof Text label &&
                label.style().isEmpty() && link.url() != null && link.url().equals(label.value());
    }

    private boolean bareCodeUrl(final Link link) {
        // A label explicitly written to match the URL is still a link, not an autolink.
        return link.label() instanceof Text label && !label.options().containsKey("") && bareLink(link);
    }

    /**
     * Writes a text the author wrote as text, so a Markdown parser shows it as written: a backslash goes before each
     * character commonmark reads as markup. A {@code &} stays as written, since a character reference resolves the
     * same way in both outputs, and a {@code >} stays too, since it opens nothing inside a line; the {@code >} of a
     * block quote is escaped by {@link #escapeBlockStart(String)}. A subclass that wants the text as is overrides
     * this method.
     *
     * @return the text with a backslash before each character a Markdown parser would read as markup.
     */
    protected String escapeText(final String text) {
        StringBuilder escaped = null; // most texts have nothing to escape, then the text is returned as is
        int copied = 0;
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            if (MARKUP_CHARACTERS.indexOf(c) < 0 && !(c == '_' && isEmphasisUnderscore(text, i))) {
                continue;
            }
            if (escaped == null) {
                escaped = new StringBuilder(text.length() + 8);
            }
            escaped.append(text, copied, i).append('\\');
            copied = i;
        }
        return escaped == null ? text : escaped.append(text, copied, text.length()).toString();
    }

    /**
     * @return true for an underscore commonmark can read as emphasis, which it does not do inside a word, so
     * {@code snake_case} stays as written while {@code key:_value_} is escaped.
     */
    protected boolean isEmphasisUnderscore(final String text, final int index) {
        return index == 0 || index + 1 == text.length()
                || !sibling.isWordCharacter(text.charAt(index - 1))
                || !sibling.isWordCharacter(text.charAt(index + 1));
    }

    /**
     * @return the value with the first character of each line escaped when a Markdown parser would read it as the
     * start of a block, at every physical line boundary (soft or hard).
     */
    protected String escapeLineStarts(final String value) {
        final var escaped = new StringBuilder(value.length());
        int start = 0;
        for (int end = value.indexOf('\n'); end >= 0; end = value.indexOf('\n', start)) {
            escaped.append(escapeBlockStart(value.substring(start, end))).append('\n');
            start = end + 1;
        }
        return escaped.append(escapeBlockStart(value.substring(start))).toString();
    }

    /**
     * @return the line with a backslash before the character that would start a heading, a list item, a block quote,
     * a thematic break or a setext underline; the line as it is when it starts none of them.
     */
    protected String escapeBlockStart(final String line) {
        if (line.isEmpty()) {
            return line;
        }
        int indentation = 0;
        while (indentation < line.length() && indentation < 4 && line.charAt(indentation) == ' ') {
            indentation++;
        }
        if (indentation == 4 || indentation == line.length()) {
            return line;
        }
        if (indentation > 0) {
            return line.substring(0, indentation) + escapeBlockStart(line.substring(indentation));
        }
        final char first = line.charAt(0);
        if (first == '>') {
            return "\\" + line;
        }
        if (first == '#') {
            int run = 1;
            while (run < line.length() && line.charAt(run) == '#') {
                run++;
            }
            return run <= 6 && (run == line.length() || line.charAt(run) == ' ' || line.charAt(run) == '\t') ?
                    "\\" + line : line;
        }
        if ((first == '-' || first == '+') && (line.length() == 1 || line.charAt(1) == ' ' || line.charAt(1) == '\t')) {
            return "\\" + line;
        }
        if ((first == '-' || first == '=') && isRepeated(line, first)) {
            return "\\" + line;
        }
        if (Character.isDigit(first)) {
            int digits = 1;
            while (digits < line.length() && digits < 9 && Character.isDigit(line.charAt(digits))) {
                digits++;
            }
            if (digits < line.length() && (line.charAt(digits) == '.' || line.charAt(digits) == ')')
                    && (digits + 1 == line.length() || line.charAt(digits + 1) == ' ' || line.charAt(digits + 1) == '\t')) {
                return line.substring(0, digits) + '\\' + line.substring(digits);
            }
        }
        return line;
    }

    /**
     * @return true when the line holds nothing but this character, spaces and tabs, which is a thematic break or a
     * setext underline.
     */
    protected boolean isRepeated(final String line, final char c) {
        for (int i = 1; i < line.length(); i++) {
            final char other = line.charAt(i);
            if (other != c && other != ' ' && other != '\t') {
                return false;
            }
        }
        return true;
    }

    /**
     * Escapes a link destination for the Markdown syntax, without interpreting the URL.
     *
     * @return the destination, in angle brackets when CommonMark would otherwise end it too early: on whitespace, on an
     * angle bracket, or on a parenthesis without its pair.
     */
    protected String destination(final String url) {
        int depth = 0;
        boolean wrap = false;
        for (int i = 0; i < url.length() && !wrap; i++) {
            final char c = url.charAt(i);
            if (Character.isWhitespace(c) || c == '<' || c == '>') {
                wrap = true;
            } else if (c == '(') {
                depth++;
            } else if (c == ')' && --depth < 0) {
                wrap = true;
            }
        }
        if (!wrap && depth == 0) {
            return url;
        }
        return "<" + url.replace("<", "%3C").replace(">", "%3E") + ">";
    }

    /**
     * Writes a {@code <<target>>} cross reference, its target read by
     * {@link VisitorSibling#shorthandCrossReference(String, List)}.
     */
    protected String anchorLink(final Anchor anchor) {
        return crossReferenceLink(sibling.shorthandCrossReference((anchor.value() == null ? "" : anchor.value()).strip(), state.asciidocExtensions()), anchor.label());
    }

    /**
     * @return the text of a link to the element with this id: the text {@link VisitorState#referenceText(String)}
     * gives with its brackets escaped, else the id between escaped square brackets as asciidoctor writes it; an id
     * holds nothing to escape.
     */
    protected String referenceLinkText(final String id) {
        final var referenceText = state.referenceText(id);
        return referenceText != null ? escapeText(referenceText) : "\\[" + id + "\\]";
    }

    private String attributeText(final Attribute attribute) {
        final var elements = attributeElements(attribute);
        return elements == null ? "{" + attribute.attribute() + "}" : inlineChildren(elements);
    }

    // the elements of the value of an attribute, null when the attribute is not set
    protected List<Element> attributeElements(final Attribute attribute) {
        if (isCounter(attribute.attribute())) {
            // Capture the virtual hook once, without stripping whitespace or reparsing its output.
            return List.of(new Macro("pass", captureAttribute(attribute), Map.of(), true));
        }
        final var value = context().attribute(attribute.attribute());
        return value == null ? null : sibling.expandConditionals(attribute.evaluator().apply(value), context());
    }

    private boolean isCounter(final String name) {
        return name.startsWith("counter:") || name.startsWith("counter2:");
    }

    private String captureAttribute(final Attribute attribute) {
        final var enclosing = builder;
        builder = new StringBuilder();
        try {
            visitAttribute(attribute);
            return builder.toString();
        } finally {
            builder = enclosing;
        }
    }

    // Selection is effect-free: only the real visit/append paths execute the retained invocation.
    private NormalSubstitutionProgram normalProgram(final Paragraph paragraph) {
        return normalProgram(paragraph.options());
    }

    private NormalSubstitutionProgram normalProgram(final Map<String, String> options) {
        final var program = NormalSubstitutionProgram.from(options);
        return program != null && program.requiresExecution(normalDropLine(program)) ? program : null;
    }

    private boolean normalDropLine(final NormalSubstitutionProgram program) {
        return "drop-line".equals(program.attribute("attribute-missing", key -> context().attribute(key)));
    }

    /**
     * Source events are already substituted text, not AsciiDoc or HTML to parse. Default code removes
     * generated stage escaping; authored references travel separately as typed events. Explicitly
     * selected invocations keep their ordered stage results. Ordinary pre-stage field tapes must not
     * be mistaken for executed text, including when a link label is rendered inside code.
     */
    private String normalCell(final NormalSubstitutionProgram program, final Map<String, String> options) {
        final var style = ParsingOptions.cellStyle(options);
        if (style != null && style != ParsingOptions.CellStyle.MONOSPACE && normalDropLine(program)) {
            return normal(program, style == ParsingOptions.CellStyle.EMPHASIS ? Text.Style.EMPHASIS : Text.Style.BOLD);
        }
        final var content = normal(program);
        return style == null ? content : switch (style) {
            case EMPHASIS -> styled(content, List.of(Text.Style.EMPHASIS));
            case STRONG -> styled(content, List.of(Text.Style.BOLD));
            case MONOSPACE -> inlineCode(content);
        };
    }

    private String normal(final NormalSubstitutionProgram program) {
        return normal(program, null);
    }

    private String fencedVerbatim(final NormalSubstitutionProgram program) {
        return fencedVerbatim(program, null);
    }

    private String fencedVerbatim(final NormalSubstitutionProgram program, final Code code) {
        final var previous = phaseFootnotes;
        executedNormalDepth++;
        try {
            final var execution = new RetainedExecution(program, true, code != null);
            final var events = program.execute(execution, normalDropLine(program));
            phaseFootnotes = execution.notes;
            if (code == null) {
                return normalEvents(program, events);
            }
            final var anchored = new ArrayList<NormalSubstitutionProgram.Event>();
            for (final var event : events) {
                if (event instanceof NormalSubstitutionProgram.LineAnchor anchor) {
                    final var markers = new StringBuilder();
                    if (anchor.line() < code.lineCallOuts().size()) {
                        final var references = code.lineCallOuts().get(anchor.line());
                        for (int i = 0; i < references.size(); i++) {
                            if (CalloutParser.marker(references, i)) {
                                if (markers.isEmpty()) {
                                    markers.append(' ');
                                }
                                markers.append('<').append(references.get(i).number()).append('>');
                            }
                        }
                    }
                    anchored.add(new NormalSubstitutionProgram.Source(markers.toString()));
                } else {
                    anchored.add(event);
                }
            }
            return normalEvents(program, anchored);
        } finally {
            phaseFootnotes = previous;
            executedNormalDepth--;
        }
    }

    private String normal(final NormalSubstitutionProgram program, final Text.Style cellStyle) {
        final var previous = phaseFootnotes;
        executedNormalDepth++;
        try {
            final var execution = new RetainedExecution(program);
            final var events = program.execute(execution, normalDropLine(program));
            phaseFootnotes = execution.notes;
            final boolean ordinaryText = !program.requiresStageExecution(normalDropLine(program));
            return cellStyle == null ? normalEvents(program, events, ordinaryText) :
                    normalCellEvents(program, events, cellStyle, ordinaryText);
        } finally {
            phaseFootnotes = previous;
            executedNormalDepth--;
        }
    }

    // Match the ordinary cell writer's distributed emphasis, but only after whole-BODY cancellation.
    // Native quote styles merge; code, links and pass slots are serialized once as intact runs.
    private String normalCellEvents(final NormalSubstitutionProgram program,
                                    final List<NormalSubstitutionProgram.Event> events,
                                    final Text.Style style, final boolean ordinaryText) {
        final var output = new StringBuilder();
        for (int start = 0; start < events.size();) {
            int end = start;
            int depth = 0;
            do {
                final var event = events.get(end++);
                if (event instanceof NormalSubstitutionProgram.Edge edge) {
                    depth += edge.start() ? 1 : -1;
                } else if (event instanceof NormalSubstitutionProgram.LinkEdge edge) {
                    depth += edge.start() ? 1 : -1;
                }
            } while (depth > 0 && end < events.size());
            final var run = new ArrayList<>(events.subList(start, end));
            final var first = run.get(0);
            boolean merged = false;
            if (first instanceof NormalSubstitutionProgram.Edge opening && opening.start() && !opening.code() &&
                    run.get(run.size() - 1) instanceof NormalSubstitutionProgram.Edge closing && !closing.start() &&
                    !closing.code() && opening.styles().equals(closing.styles()) && opening.options().equals(closing.options())) {
                final var styles = new ArrayList<>(opening.styles());
                if (!styles.contains(style) && !(style == Text.Style.EMPHASIS && styles.contains(Text.Style.ITALIC))) {
                    styles.add(style);
                }
                run.set(0, new NormalSubstitutionProgram.Edge(styles, opening.options(), false, true));
                run.set(run.size() - 1, new NormalSubstitutionProgram.Edge(styles, closing.options(), false, false));
                merged = true;
            } else if (first instanceof NormalSubstitutionProgram.Leaf leaf) {
                run.set(0, new NormalSubstitutionProgram.Leaf(styledCellChild(leaf.element(), List.of(style))));
                merged = true;
            }
            final var content = normalEvents(program, run, ordinaryText);
            if (merged || content.isBlank()) {
                output.append(content);
            } else if (first instanceof NormalSubstitutionProgram.Edge && depth != 0) {
                // Keep the independent native edge bytes; only the external cell boundary is balanced.
                output.append(htmlStyled(content, List.of(style)));
            } else {
                final int from = scanner.skipWhitespace(content, 0);
                final int to = scanner.trailingWhitespaceStart(content, content.length());
                output.append(content, 0, from).append(styled(content.substring(from, to), List.of(style)))
                        .append(content, to, content.length());
            }
            start = end;
        }
        return output.toString();
    }

    private final class RetainedExecution extends NormalSubstitutionProgram.Session {
        private final NormalSubstitutionProgram program;
        private final boolean fence;
        private final boolean anchors;
        private final Map<Macro, VisitorState.Footnote> notes = new IdentityHashMap<>();

        private RetainedExecution(final NormalSubstitutionProgram program) {
            this(program, false);
        }

        private RetainedExecution(final NormalSubstitutionProgram program, final boolean fence) {
            this(program, fence, false);
        }

        private RetainedExecution(final NormalSubstitutionProgram program, final boolean fence, final boolean anchors) {
            this.program = program;
            this.fence = fence;
            this.anchors = anchors;
        }

        @Override
        protected boolean lineAnchors() {
            return anchors;
        }

        @Override
        protected boolean rawCodeCharacters() {
            return fence;
        }

        @Override
        protected boolean physicalLineBoundaries() {
            return !program.requiresStageExecution(normalDropLine(program));
        }

        @Override
        protected boolean preserveCodeReferences() {
            return true;
        }

        @Override
        protected String attribute(final String name) {
            if (isCounter(name) || counters.containsKey(name)) {
                return captureAttribute(new Attribute(name, value -> {
                    builder.append(value);
                    return List.of();
                }));
            }
            return program.attribute(name, key -> {
                final var value = context().attribute(key);
                return value == null ? InlineIntrinsicAttributes.value(key) : value;
            });
        }

        @Override
        protected String replace(final String value, final boolean start, final boolean end) {
            final var replaced = InlineReplacements.applyEncoded(value, start, end, it -> it);
            return program.defaultInlineSubstitutions() ? replaced : InlineReplacements.characterReferences(replaced);
        }

        @Override
        protected void macros(final List<NormalSubstitutionProgram.Event> events) {
            program.completeEncodedReferences(events, edge -> edge.code() ? "`" : normalStyleEdge(edge), anchor -> anchor, inlineLeafParser);
            prepareNotes(events);
        }

        private void prepareNotes(final List<NormalSubstitutionProgram.Event> events) {
            for (final var event : events) {
                if (event instanceof NormalSubstitutionProgram.Leaf leaf && leaf.element() instanceof Macro macro &&
                        "xref".equals(macro.name())) {
                    final var field = ParsingOptions.inlineField(macro.options());
                    if (field != null && field.events() != null) {
                        prepareNotes(field.events());
                    }
                }
                if (event instanceof NormalSubstitutionProgram.Leaf leaf && leaf.element() instanceof Macro macro &&
                        !notes.containsKey(macro)) {
                    final var field = ParsingOptions.inlineField(macro.options());
                    if (field == null || field.events() == null ||
                            !("footnote".equals(macro.name()) || "footnoteref".equals(macro.name()))) {
                        continue;
                    }
                    final var id = sibling.footnoteId(macro);
                    final var existing = id.isEmpty() ? null : state.footnote(id);
                    if (existing != null && existing.text() != null) {
                        continue;
                    }
                    notes.put(macro, state.footnote(id, normalEvents(field.program(), field.events())));
                }
            }
        }
    }

    private Map<Macro, VisitorState.Footnote> phaseFootnotes = Map.of();

    private Map<Macro, String> retainedFootnoteFields = Map.of();

    private String normalEvents(final NormalSubstitutionProgram program, final List<NormalSubstitutionProgram.Event> events) {
        return normalEvents(program, events, false);
    }

    private String normalEvents(final NormalSubstitutionProgram program, final List<NormalSubstitutionProgram.Event> events,
                                final boolean ordinaryText) {
        final var previous = retainedFootnoteFields;
        retainedFootnoteFields = new IdentityHashMap<>();
        try {
            final var named = new HashSet<String>();
            for (final var event : events) {
                if (event instanceof NormalSubstitutionProgram.Leaf leaf && leaf.element() instanceof Macro macro) {
                    final var field = ParsingOptions.inlineField(macro.options());
                    if (field == null || field.events() == null || phaseFootnotes.containsKey(macro) ||
                            !("footnote".equals(macro.name()) || "footnoteref".equals(macro.name()))) {
                        continue;
                    }
                    final var id = sibling.footnoteId(macro);
                    final var existing = id.isEmpty() ? null : state.footnote(id);
                    if (!id.isEmpty() && (existing != null && existing.text() != null || !named.add(id))) {
                        continue;
                    }
                    retainedFootnoteFields.put(macro, normalEvents(field.program(), field.events()));
                }
            }
            return normalEventFragments(program, events, ordinaryText);
        } finally {
            retainedFootnoteFields = previous;
        }
    }

    private String normalEventFragments(final NormalSubstitutionProgram program, final List<NormalSubstitutionProgram.Event> events,
                                        final boolean ordinaryText) {

        // Restore surviving outside slots once, after outer stages. Native note fields already
        // completed at MACROS use their session definitions. Delimiter sizing reads only the
        // serialized bytes; it never visits an AST or evaluates a reference.
        final var fragments = new ArrayList<String>(events.size());
        // A dropped opening line can leave only the closing code edge. Its surviving prefix is
        // still code content, not Markdown text to escape.
        final int initialCodeDepth = events.stream().filter(event -> event instanceof NormalSubstitutionProgram.Edge edge && edge.code())
                .findFirst().map(event -> ((NormalSubstitutionProgram.Edge) event).start() ? 0 : 1).orElse(0);
        int codeDepth = initialCodeDepth;
        for (final var event : events) {
            final boolean inCode = codeDepth > 0 || quotedCodeDepth > 0;
            if (event instanceof NormalSubstitutionProgram.Source source) {
                final var value = source.value();
                fragments.add(inCode && executedNormalDepth > 0 && program.defaultInlineSubstitutions() ?
                        defaultCodeText(value) : inCode || program.verbatim() ? value : escapeText(value));
            } else if (event instanceof NormalSubstitutionProgram.CharacterReference reference) {
                fragments.add(inCode ? reference.codeValue() : escapeText(reference.value()));
            } else if (event instanceof NormalSubstitutionProgram.Slot slot) {
                final var macro = slot.macro();
                final var enclosing = builder;
                builder = new StringBuilder();
                final int enclosingCodeDepth = quotedCodeDepth;
                quotedCodeDepth += codeDepth;
                try {
                    visitMacro(new Macro(macro.name(), macro.label(), program.passOptions(macro), macro.inline()));
                    fragments.add(builder.toString());
                } finally {
                    quotedCodeDepth = enclosingCodeDepth;
                    builder = enclosing;
                }
            } else if (event instanceof NormalSubstitutionProgram.Leaf leaf) {
                fragments.add(inline(leaf.element()));
            } else if (event instanceof NormalSubstitutionProgram.LinkEdge edge) {
                final var link = edge.link();
                if (edge.start()) {
                    consumeLinkOptions(link.options(), true);
                }
                fragments.add(ordinaryText && bareLink(link) || inCode && bareCodeUrl(link) ? "" :
                        edge.start() ? "[" : "](" + destination(link.url().strip() + sibling.mailtoQuery(NormalSubstitutionProgram.queryLink(link))) + ")");
            } else if (event instanceof NormalSubstitutionProgram.Edge edge) {
                if (edge.code()) {
                    codeDepth = edge.start() ? codeDepth + 1 : Math.max(0, codeDepth - 1);
                    fragments.add("");
                } else {
                    fragments.add(normalStyleEdge(edge));
                }
            } else {
                throw new IllegalStateException("Unsupported retained Markdown event: " + event);
            }
        }
        // Close spans inside-out over bytes already rendered exactly once. Code uses
        // the ordinary inlineCode writer, so nested delimiters participate in sizing.
        // Cancellation may leave an unpaired edge; keep its independent delimiter.
        final var openings = new ArrayDeque<Integer>();
        final var links = new ArrayDeque<Integer>();
        int linkCodeDepth = initialCodeDepth;
        for (int i = 0; i < events.size(); i++) {
            if (ordinaryText && events.get(i) instanceof NormalSubstitutionProgram.LinkEdge linkEdge && bareLink(linkEdge.link())) {
                if (linkEdge.start()) {
                    links.push(i);
                } else if (!links.isEmpty()) {
                    final int start = links.pop();
                    final var link = linkEdge.link();
                    final var url = link.url().strip() + sibling.mailtoQuery(NormalSubstitutionProgram.queryLink(link));
                    final var label = String.join("", fragments.subList(start + 1, i));
                    // Inside code the rendered label is already literal text, including any substitutions.
                    final var rendered = linkCodeDepth == 0 && quotedCodeDepth == 0 ? link(url, label.strip()) :
                            bareCodeUrl(link) ? label : "[" + label + "](" + destination(url) + ")";
                    fragments.set(start, rendered);
                    for (int j = start + 1; j <= i; j++) {
                        fragments.set(j, "");
                    }
                }
                continue;
            }
            if (!(events.get(i) instanceof NormalSubstitutionProgram.Edge edge)) {
                continue;
            }
            if (edge.code()) {
                linkCodeDepth = edge.start() ? linkCodeDepth + 1 : Math.max(0, linkCodeDepth - 1);
                fragments.set(i, (edge.start() ? idAnchor(edge.options()) : "") + "`");
            }
            if (edge.start()) {
                openings.push(i);
            } else if (!openings.isEmpty()) {
                final int start = openings.peek();
                final var first = (NormalSubstitutionProgram.Edge) events.get(start);
                if (first.code() != edge.code() || !first.styles().equals(edge.styles()) || !first.options().equals(edge.options())) {
                    continue;
                }
                openings.pop();
                final var content = String.join("", fragments.subList(start + 1, i));
                final int from = scanner.skipWhitespace(content, 0);
                final int to = scanner.trailingWhitespaceStart(content, content.length());
                final String formatted;
                if (edge.code()) {
                    formatted = inlineCode(content);
                } else if (content.isBlank()) {
                    formatted = content;
                } else {
                    final var inner = content.substring(from, to);
                    final boolean glued = from == 0 && !Character.isLetterOrDigit(inner.charAt(0)) && normalGlued(fragments, start - 1, -1) ||
                            to == content.length() && !Character.isLetterOrDigit(inner.charAt(inner.length() - 1)) && normalGlued(fragments, i + 1, 1);
                    final var styles = tableCell && (edge.options().containsKey("role") || edge.options().containsKey("id")) ?
                            edge.styles().stream().filter(style -> style != Text.Style.MARK).toList() : edge.styles();
                    formatted = content.substring(0, from) + (glued ? htmlStyled(inner, styles) : styled(inner, styles)) + content.substring(to);
                }
                fragments.set(start, idAnchor(first.options()) + formatted);
                for (int j = start + 1; j <= i; j++) {
                    fragments.set(j, "");
                }
            }
        }
        return String.join("", fragments);
    }

    // Reverse only default-stage generated escaping. Authored references, including attribute values,
    // travel separately as typed CharacterReference events, not through this projection.
    private String defaultCodeText(final String value) {
        return value.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
    }

    private boolean normalGlued(final List<String> fragments, final int start, final int direction) {
        for (int i = start; i >= 0 && i < fragments.size(); i += direction) {
            final var fragment = fragments.get(i);
            for (int j = direction < 0 ? fragment.length() - 1 : 0; j >= 0 && j < fragment.length(); j += direction) {
                final char c = fragment.charAt(j);
                if (direction < 0 && (c == '*' || c == '~')) {
                    continue;
                }
                return Character.isLetterOrDigit(c) || direction > 0 && (c == '*' || c == '~');
            }
        }
        return false;
    }

    private String normalStyleEdge(final NormalSubstitutionProgram.Edge edge) {
        final var out = new StringBuilder();
        if (edge.start()) {
            out.append(idAnchor(edge.options()));
        }
        final var styles = edge.styles();
        for (int i = 0; i < styles.size(); i++) {
            final var style = styles.get(edge.start() ? styles.size() - i - 1 : i);
            out.append(switch (style) {
                case BOLD -> "**";
                case ITALIC, EMPHASIS -> "*";
                case STRIKETHROUGH -> "~~";
                case MARK -> edge.start() ? "<mark>" : "</mark>";
                case SUB -> edge.start() ? "<sub>" : "</sub>";
                case SUP -> edge.start() ? "<sup>" : "</sup>";
                default -> "";
            });
        }
        return out.toString();
    }

    private String counterText(final String reference, final boolean advance) {
        final boolean silent = reference.startsWith("counter2:");
        final var target = reference.substring(silent ? "counter2:".length() : "counter:".length());
        final int colon = target.indexOf(':');
        final var name = (colon > 0 ? target.substring(0, colon) : target).strip();
        final var seed = colon > 0 ? target.substring(colon + 1).strip() : null;
        final var current = context().attribute(name);
        final String next;
        if (current == null || current.isEmpty()) {
            next = seed == null ? "1" : seed;
        } else {
            final var integer = counterInteger(current);
            next = integer == null ? counterSuccessor(current) : integer.add(BigInteger.ONE).toString();
        }
        if (advance) {
            counters.put(name, next);
        }
        return silent ? "" : next;
    }

    private BigInteger counterInteger(final String value) {
        try {
            final var integer = new BigInteger(value);
            return integer.toString().equals(value) ? integer : null;
        } catch (final NumberFormatException invalid) {
            return null;
        }
    }

    // Ruby-compatible String#succ: carry through alphanumeric runs, preserving padding and punctuation.
    private String counterSuccessor(final String value) {
        final var next = new StringBuilder(value);
        int insertion = -1;
        char carry = 0;
        boolean digit = false;
        boolean separated = false;
        for (int i = next.length() - 1; i >= 0; i--) {
            final char c = next.charAt(i);
            final boolean isDigit = c >= '0' && c <= '9';
            final boolean lower = c >= 'a' && c <= 'z';
            final boolean upper = c >= 'A' && c <= 'Z';
            if (!isDigit && !lower && !upper) {
                separated = insertion >= 0;
                continue;
            }
            if (separated && digit != isDigit) {
                break;
            }
            insertion = i;
            digit = isDigit;
            separated = false;
            if (c != '9' && c != 'z' && c != 'Z') {
                next.setCharAt(i, (char) (c + 1));
                return next.toString();
            }
            next.setCharAt(i, isDigit ? '0' : lower ? 'a' : 'A');
            carry = isDigit ? '1' : lower ? 'a' : 'A';
        }
        if (insertion >= 0) {
            return next.insert(insertion, carry).toString();
        }
        final int last = value.offsetByCodePoints(value.length(), -1);
        return value.substring(0, last) + new String(Character.toChars(value.codePointAt(last) + 1));
    }

    private String linkMacroLabel(final Macro macro, final Map<String, String> options, final String label) {
        final var lexical = ParsingOptions.lexical(macro.options());
        final var text = options.getOrDefault("", label);
        return lexical == null ? sibling.substitute(text, context()).strip() :
                inlineChildren(lexical.parseNormal(text, configuration.getAttributes()));
    }

    protected String inlineMacro(final Macro macro) {
        final var options = options(macro.options());
        final var label = macro.label() == null ? "" : macro.label();
        return switch (macro.name()) {
            case "image" -> image(macro);
            case "link" -> "[" + linkMacroLabel(macro, options, label) + "](" + destination(sibling.substitute(label, context()).strip()) + ")";
            case "xref" -> xref(macro, options);
            case "mailto" -> "[" + options.getOrDefault("", label).strip() + "](" + destination("mailto:" + label.strip()) + ")";
            case "kbd" -> ParsingOptions.inlineField(macro.options()) == null ? kbd(sibling.kbdKeys(macro)) :
                    nativeKeyboard(macro);
            case "btn" -> "**" + nativeFieldContent(macro, sibling.content(macro)).strip() + "**";
            case "menu" -> "**" + (label.isBlank() ?
                    nativeFieldContent(macro, options.getOrDefault("", "")).strip() :
                    label.strip() + (options.get("") != null && !options.get("").isBlank() ? " > " + nativeFieldContent(macro, options.get("")).strip() : "")) + "**";
            case "pass" -> pass(label, macro); // the passthrough content, with the substitutions linked by the inline pass target
            case "icon" -> icon(macro, options);
            case "include" -> throw unresolvedInclude(macro);
            case "indexterm" -> ""; // indexterm:[...] only feeds the index, asciidoctor shows nothing either
            case "indexterm2" -> options.getOrDefault("", label); // indexterm2:[term] shows the term
            case "footnote", "footnoteref", "doublefootnote" -> footnote(macro);
            case "stem", "latexmath", "asciimath" -> "$" + sibling.content(macro).strip() + "$";
            case "ifdef", "ifndef", "ifeval", "endif" -> preprocessorDirective(macro);
            default -> onMissingMacro(macro);
        };
    }

    private String nativeFieldContent(final Macro macro, final String fallback) {
        final var field = ParsingOptions.inlineField(macro.options());
        return field == null ? fallback : field.events() != null ?
                normalEvents(field.program(), field.events()) : inline(field.label());
    }

    private String nativeKeyboard(final Macro macro) {
        final var value = nativeFieldContent(macro, "").strip();
        final int comma = value.indexOf(',', 1);
        final int plus = value.indexOf('+', 1);
        final int delimiter = comma < 0 ? plus : plus < 0 ? comma : Math.min(comma, plus);
        if (delimiter < 0) {
            return kbd(value.isEmpty() ? List.of() : List.of(value));
        }
        final char separator = value.charAt(delimiter);
        final boolean trailing = value.charAt(value.length() - 1) == separator;
        final int end = trailing ? value.length() - 1 : value.length();
        final var keys = new ArrayList<String>();
        int from = 0;
        for (int i = 0; i <= end; i++) {
            if (i == end || value.charAt(i) == separator) {
                final var key = value.substring(from, i).strip() + (trailing && i == end ? separator : "");
                if (!key.isEmpty()) {
                    keys.add(key);
                }
                from = i + 1;
            }
        }
        return kbd(keys);
    }

    /**
     * An inline {@code pass} macro: its content with the substitutions its target picks. Markdown reads the same marks
     * as AsciiDoc (emphasis, strike), so quotes stay as written. Macros use the declared leaf grammar rather than
     * leaving AsciiDoc-only syntax in Markdown. Original passthrough ranges stay opaque across the ordered stages.
     */
    protected String pass(final String label, final Macro macro) {
        final var plan = InlineSubstitutionPlan.resolve(macro.options().get(Parser.PASS_SUBS_OPTION), message -> { });
        final var lexical = ParsingOptions.lexical(macro.options(), inlineLeafParser);
        return plan.executeWithOrigins(label, lexical.scanner(), (family, source) -> {
            if (family == Family.SPECIAL_CHARACTERS && quotedCodeDepth > 0) {
                return InlineSource.literal(InlineSubstitutionPlan.specialCharacters(source.text()));
            }
            if (family == Family.REPLACEMENTS && quotedCodeDepth > 0) {
                return InlineSource.literal(InlineReplacements.characterReferences(
                        InlineReplacements.applyEncoded(source.text(), true, true, it -> it)));
            }
            if (family != Family.MACROS && (family != Family.QUOTES || !lexical.hasExtensions())) {
                return source; // Markdown already reads quotes and passes raw special characters through.
            }
            final var attributes = new HashMap<>(configuration.getAttributes());
            for (final var name : List.of("imagesdir", "unstyled-hash-format", "blank-target-macros", "inline-macro-raw-content")) {
                final var value = context().attribute(name);
                if (value != null) {
                    attributes.put(name, value);
                }
            }
            final var output = new StringBuilder();
            final var ranges = new ArrayList<InlineSource.OpaqueRange>();
            lexical.parse(source, family, PassAttributeContext.grammarAttributes(macro.options(), attributes))
                    .forEach(leaf -> appendPassMacroLeaf(leaf, output, ranges));
            return new InlineSource(output.toString(), ranges);
        }, source -> SelectiveAttributes.apply(source, lexical.scanner(), name -> {
            if (isCounter(name) || counters.containsKey(name)) {
                return captureAttribute(new Attribute(name, value -> {
                    builder.append(value);
                    return List.of();
                }));
            }
            return PassAttributeContext.resolve(name, macro.options(), key -> context().attribute(key));
        }, "drop-line".equals(PassAttributeContext.resolve("attribute-missing", macro.options(), key -> context().attribute(key)))));
    }

    private void appendPassMacroLeaf(final Element element, final StringBuilder output, final List<InlineSource.OpaqueRange> ranges) {
        if (element instanceof Text text && text.options().containsKey(InlineSource.OPAQUE_SIGNS)) {
            final int start = output.length();
            output.append(text.value());
            ranges.add(new InlineSource.OpaqueRange(start, output.length(), Integer.parseInt(text.options().get(InlineSource.OPAQUE_SIGNS))));
        } else if (element instanceof Text text && text.style().isEmpty()) {
            output.append(text.value()); // A selective pass does not escape its literal text as ordinary Markdown.
        } else if (element instanceof Paragraph paragraph) {
            paragraph.children().forEach(child -> appendPassMacroLeaf(child, output, ranges));
        } else {
            output.append(inline(element));
        }
    }

    /**
     * Markdown has no icon font, so an icon is written as asciidoctor writes it without one: {@code [name]}, see
     * {@link VisitorSibling#iconText(Macro)}.
     */
    protected String icon(final Macro macro, final Map<String, String> options) {
        final var text = "[" + sibling.iconText(macro) + "]";
        final var link = options.get("link");
        return link != null && !link.isBlank() ? "[" + text + "](" + destination(sibling.substitute(link, context()).strip()) + ")" : text;
    }

    /**
     * The parser resolves includes, a missing one failing the parsing unless it is optional, so an include reaching
     * the renderer means the model was not built by the parser.
     */
    protected IllegalArgumentException unresolvedInclude(final Macro macro) {
        return new IllegalArgumentException("Unresolved include: '" + macro.label() + "', the parser resolves includes before rendering");
    }

    /**
     * A preprocessor directive the parser did not consume, such as an {@code endif::[]} line right after a list item:
     * asciidoctor removes the line before it parses the document, so the directive has no output.
     */
    protected String preprocessorDirective(final Macro macro) {
        return "";
    }

    /**
     * Renders a macro the renderer has no case for, as {@link #unknownMacro()} says: fails, writes nothing, or writes
     * the macro as text, as asciidoctor writes a macro no extension registers, the block form becoming a paragraph.
     * A subclass overrides it to render its own macros.
     */
    protected String onMissingMacro(final Macro macro) {
        return switch (unknownMacro()) {
            case FAIL -> throw new IllegalArgumentException(
                    "Unknown macro '" + macro.name() + "' in '" + sibling.macroSource(macro) + "', set the attribute " +
                            UNKNOWN_MACRO_ATTRIBUTE + " or Configuration.setUnknownMacro() to 'text' or 'ignore' to render it");
            case IGNORE -> "";
            case TEXT -> sibling.macroSource(macro);
        };
    }

    /**
     * @return what to do with a macro the renderer has no case for: the value of {@link #UNKNOWN_MACRO_ATTRIBUTE}
     * in the document, else in the attributes of the configuration, else {@link Configuration#setUnknownMacro(UnknownMacro)}.
     */
    protected UnknownMacro unknownMacro() {
        return sibling.unknownMacro(UNKNOWN_MACRO_ATTRIBUTE, context(), configuration.getUnknownMacro());
    }

    /**
     * @return the keys of a {@code kbd} macro, each in a {@code <kbd>} element, joined with {@code +}, see
     * {@link VisitorSibling#kbdKeys(Macro)}.
     */
    protected String kbd(final List<String> keys) {
        final var out = new StringBuilder();
        for (final var key : keys) {
            out.append(out.isEmpty() ? "" : "+").append("<kbd>").append(key).append("</kbd>");
        }
        return out.toString();
    }

    /**
     * {@code footnote:[text]} gets a numbered label, {@code footnote:id[text]} a named one and {@code footnote:id[]}
     * (or the legacy {@code footnoteref:[id,text]}) refers to the footnote already defined with that id, see
     * {@link VisitorState#footnote(String, String)}; the definitions are written after the document.
     */
    protected String footnote(final Macro macro) {
        final var completed = phaseFootnotes.get(macro);
        if (completed != null) {
            return "[^" + completed.label() + "]";
        }
        final var id = sibling.footnoteId(macro);
        final var existing = id.isEmpty() ? null : state.footnote(id);
        if (existing != null && existing.text() != null) {
            return "[^" + existing.label() + "]";
        }
        final var text = sibling.footnoteText(macro);
        final var field = ParsingOptions.inlineField(macro.options());
        final var prepared = retainedFootnoteFields.get(macro);
        return "[^" + state.footnote(id, prepared != null ? prepared : field != null && field.events() != null ?
                normalEvents(field.program(), field.events()) : field != null && field.label() != null ? inline(field.label()) :
                text.isEmpty() ? text : footnoteInlineText(text, macro.options())).label() + "]";
    }

    private String footnoteInlineText(final String text, final Map<String, String> options) {
        final var attributes = new HashMap<>(configuration.getAttributes());
        return inlineChildren(
                ParsingOptions.lexical(options, inlineLeafParser).parseNormal(text, attributes));
    }

    /**
     * Writes an {@code xref} macro, its target read by {@link VisitorSibling#crossReference(String, List)}.
     */
    private void consumeLinkOptions(final Map<String, String> options, final boolean title) {
        final var list = ParsingOptions.optionList(options);
        if (list == null) {
            return;
        }
        for (final var key : title ? List.of("role", "id", "title", "window") : List.of("role", "window")) {
            final var channel = list.channels().get(key);
            if (channel != null) {
                if (channel.events() != null) {
                    normalEvents(list.program(), channel.events());
                } else {
                    inline(channel.label());
                }
            }
        }
    }

    protected String xref(final Macro macro, final Map<String, String> options) {
        consumeLinkOptions(options, false);
        final var field = ParsingOptions.inlineField(macro.options());
        final var label = field == null ? options.get("") : field.events() != null ?
                normalEvents(field.program(), field.events()) : inline(field.label());
        final var name = (macro.label() == null ? "" : macro.label()).strip();
        final var reference = ParsingOptions.anchorSyntax(macro.options()) == ParsingOptions.AnchorSyntax.SHORTHAND_REFERENCE ?
                sibling.shorthandCrossReference(name, state.asciidocExtensions()) : sibling.crossReference(name, state.asciidocExtensions());
        return crossReferenceLink(reference, label);
    }

    /**
     * Writes a cross reference: an id of the same page links it, with the text of the target when the reference has
     * none; a document links the rendered page, {@code relfileprefix} + document + {@code relfilesuffix}, the suffix
     * defaulting to {@code outfilesuffix} then {@code .md}, with the fragment as text when the reference has none;
     * any other file keeps its name.
     */
    protected String crossReferenceLink(final VisitorSibling.CrossReference reference, final String label) {
        var text = label;
        if (reference.id() != null) {
            if (text == null || text.isBlank()) {
                text = referenceLinkText(reference.id());
            }
            return "[" + text.strip() + "](" + destination("#" + state.referenceId(reference.id())) + ")";
        }
        final var path = reference.document() != null ?
                sibling.documentPath(reference.document(), context(), ".md") :
                sibling.relativeFile(reference.file(), context());
        final var fragment = reference.fragment();
        if (text == null || text.isBlank()) {
            text = fragment.isEmpty() ? path : fragment;
        }
        return "[" + text.strip() + "](" + destination(fragment.isEmpty() ? path : path + "#" + fragment) + ")";
    }

    protected String image(final Macro macro) {
        final var target = sibling.imageTarget(macro, context());
        final var list = ParsingOptions.optionList(macro.options());
        final var key = macro.options().containsKey("alt") ? "alt" : "";
        final var channel = list == null ? null : list.channels().get(key);
        final var value = macro.options().get(key);
        final var alt = channel == null || value != null && !value.isEmpty() && value.isBlank() ? sibling.imageAlt(macro, target) : channel.events() != null ?
                normalEvents(list.program(), channel.events()) : inline(channel.label());
        final var image = "![" + alt + "](" + destination(target) + ")";
        final var link = options(macro.options()).get("link");
        final var linkChannel = list == null ? null : list.channels().get("link");
        final var destination = linkChannel == null ? link == null ? null : sibling.substitute(link, context()) :
                linkChannel.events() != null ? normalEvents(list.program(), linkChannel.events()) : inline(linkChannel.label());
        return destination != null && !destination.isBlank() ? "[" + image + "](" + destination(destination.strip()) + ")" : image;
    }

    // ------------------------------------------------------------------------------------------------------- helpers

    /**
     * Renders elements into a temporary buffer and returns the Markdown, with no trailing blank line.
     * Nested blocks go through this renderer, so an overridden method applies inside them too.
     */
    protected String block(final List<Element> elements) {
        final var enclosing = builder;
        builder = new StringBuilder();
        try {
            renderChildren(elements);
            return builder.toString().strip();
        } finally {
            builder = enclosing;
        }
    }

    protected String quote(final String text) {
        return text.lines().map(line -> line.isEmpty() ? ">" : "> " + line).collect(joining("\n"));
    }

    protected String indent(final String text, final String indent) {
        return text.lines().map(line -> line.isEmpty() ? line : indent + line).collect(joining("\n"));
    }

    private Map<String, String> options(final Map<String, String> options) {
        return options == null ? Map.of() : options;
    }

    /**
     * The attribute holding an {@link UnknownMacro} value, in any case: {@code
     * :yupiik-renderer-githubflavoredmarkdown-unknownMacro: text}.
     */
    public static final String UNKNOWN_MACRO_ATTRIBUTE = "yupiik-renderer-githubflavoredmarkdown-unknownMacro";

    @Getter
    public static class Configuration {
        private Map<String, String> attributes = Map.of();
        private UnknownMacro unknownMacro = UnknownMacro.TEXT;

        /**
         * @param unknownMacro what the renderer does with a macro it has no case for, {@link UnknownMacro#TEXT} by
         *                     default, as asciidoctor writes a macro no extension registers; the attribute
         *                     {@link #UNKNOWN_MACRO_ATTRIBUTE} wins over it when set.
         * @return this.
         */
        public Configuration setUnknownMacro(final UnknownMacro unknownMacro) {
            this.unknownMacro = unknownMacro;
            return this;
        }

        /**
         * @param attributes attributes resolved when the document does not define them
         *                   ({@code imagesdir}, {@code outfilesuffix}, {@code noheader}, ...).
         * @return this.
         */
        public Configuration setAttributes(final Map<String, String> attributes) {
            this.attributes = attributes == null ? Map.of() : attributes;
            return this;
        }
    }
}
