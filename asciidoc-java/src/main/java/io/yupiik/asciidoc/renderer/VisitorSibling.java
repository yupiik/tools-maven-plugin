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
package io.yupiik.asciidoc.renderer;

import io.yupiik.asciidoc.parser.block.DescriptionEntries;

import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.model.Admonition;
import io.yupiik.asciidoc.model.Anchor;
import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.ConditionalBlock;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.FloatingTitle;
import io.yupiik.asciidoc.model.HorizontalRule;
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
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.inline.InlineModel;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static java.util.stream.Collectors.joining;

/**
 * Reads what the model keeps as raw values, so every visitor reads them the same way: ids and styles in the block
 * options, attribute references in titles and targets, cross reference and image targets, and macro labels.
 * <p>
 * It has no state and writes no output format, so any visitor can instantiate it; the attributes a reading needs come
 * from the {@link ConditionalBlock.Context} the visitor passes, see {@link VisitorState#context()}.
 */
public class VisitorSibling {
    private static final String HEX = "0123456789ABCDEF";

    /**
     * A renderer can retain the result of its actual heading execution before indexing the body.
     * This is a lookup only: implementations must not execute substitutions, counters or other effects here.
     * The retained element is the resolved inline model, not serialized HTML, and is shared by the heading,
     * its generated id, reference text and table of contents. Return the source title when it was not resolved.
     */
    public interface HeadingContext extends ConditionalBlock.Context {
        Element resolvedHeading(Element sourceTitle);
    }

    private Element resolvedHeading(final Element title, final ConditionalBlock.Context context) {
        return context instanceof HeadingContext headings ? headings.resolvedHeading(title) : title;
    }

    // asciidoctor's INTRINSIC_ATTRIBUTES, with its values
    private static final Map<String, String> INTRINSIC_ATTRIBUTES = Map.ofEntries(
            Map.entry("startsb", "["), Map.entry("endsb", "]"), Map.entry("vbar", "|"), Map.entry("caret", "^"),
            Map.entry("asterisk", "*"), Map.entry("tilde", "~"), Map.entry("plus", "&#43;"), Map.entry("backslash", "\\"),
            Map.entry("backtick", "`"), Map.entry("blank", ""), Map.entry("empty", ""), Map.entry("sp", " "),
            Map.entry("two-colons", "::"), Map.entry("two-semicolons", ";;"), Map.entry("nbsp", "&#160;"),
            Map.entry("deg", "&#176;"), Map.entry("zwsp", "&#8203;"), Map.entry("quot", "&#34;"), Map.entry("apos", "&#39;"),
            Map.entry("lsquo", "&#8216;"), Map.entry("rsquo", "&#8217;"), Map.entry("ldquo", "&#8220;"),
            Map.entry("rdquo", "&#8221;"), Map.entry("wj", "&#8288;"), Map.entry("brvbar", "&#166;"),
            Map.entry("pp", "&#43;&#43;"), Map.entry("cpp", "C&#43;&#43;"), Map.entry("amp", "&"), Map.entry("lt", "<"),
            Map.entry("gt", ">"));

    // ------------------------------------------------------------------------------------------------------- options

    /**
     * @return the options of an element whatever its type, empty when the type has none.
     */
    public Map<String, String> blockOptions(final Element element) {
        if (element == null) {
            return Map.of();
        }
        final var options = switch (element.type()) {
            case ADMONITION -> ((Admonition) element).options();
            case CODE -> ((Code) element).options();
            case CONDITIONAL_BLOCK -> ((ConditionalBlock) element).options();
            case DESCRIPTION_LIST -> ((DescriptionList) element).options();
            case FLOATING_TITLE -> ((FloatingTitle) element).options();
            case HORIZONTAL_RULE -> ((HorizontalRule) element).options();
            case LINK -> ((Link) element).options();
            case LISTING -> ((Listing) element).options();
            case MACRO -> ((Macro) element).options();
            case OPEN_BLOCK -> ((OpenBlock) element).options();
            case ORDERED_LIST -> ((OrderedList) element).options();
            case PAGE_BREAK -> ((PageBreak) element).options();
            case PARAGRAPH -> ((Paragraph) element).options();
            case PASS_BLOCK -> ((PassthroughBlock) element).options();
            case QUOTE -> ((Quote) element).options();
            case SECTION -> ((Section) element).options();
            case TABLE -> ((Table) element).options();
            case TEXT -> ((Text) element).options();
            case UNORDERED_LIST -> ((UnOrderedList) element).options();
            case ANCHOR, ATTRIBUTE, LINE_BREAK -> null;
        };
        return options == null ? Map.of() : options;
    }

    /**
     * @return the explicit id of a block, given as {@code [#id]}, as a {@code [[id]]} line above the block, or in a
     * style shorthand such as {@code [NOTE#id]}; {@code null} when the block has none.
     */
    public String id(final Map<String, String> options) {
        if (options == null) {
            return null;
        }
        final var id = options.get("id");
        if (id != null && !id.isBlank()) {
            return id.strip();
        }
        final var style = options.get("");
        if (style == null || style.isBlank()) {
            return null;
        }
        final var value = style.strip();
        final int hash = value.indexOf('#');
        if (hash >= 0 && hash < value.length() - 1) {
            final var shorthand = value.substring(hash + 1);
            final int end = firstIndexOf(shorthand, ".%");
            return end < 0 ? shorthand : end == 0 ? null : shorthand.substring(0, end);
        }
        return null;
    }

    /**
     * @return the style name of a block, without the {@code #id}, {@code .role} or {@code %option} shorthands; empty
     * when the block has no style.
     */
    public String styleName(final Map<String, String> options) {
        final var style = options == null ? null : options.get("");
        if (style == null || style.isBlank()) {
            return "";
        }
        final var value = style.strip();
        final int end = firstIndexOf(value, "#.%");
        return end < 0 ? value : value.substring(0, end);
    }

    /**
     * @return the language of a source block, from its {@code language} or {@code lang} option; empty when it has none.
     */
    public String language(final Map<String, String> options) {
        if (options == null) {
            return "";
        }
        final var language = options.getOrDefault("language", options.get("lang"));
        return language == null ? "" : language.strip();
    }

    /**
     * @return true when the block sets the option, as {@code %name}, {@code options="name"} or {@code opts=name}.
     */
    public boolean hasOption(final Map<String, String> options, final String name) {
        if (options == null || options.isEmpty()) {
            return false;
        }
        if (options.get(name + "-option") != null) { // the parser writes one key per %name and per options= value
            return true;
        }
        final var opts = options.get("opts");
        if (opts != null) {
            for (final var option : opts.split(",")) {
                if (name.equals(option.strip())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * @return the admonition level a block style names, {@code null} when it names none; as in asciidoctor and in the
     * parser, the style must be written in upper case, {@code [note]} is no admonition.
     */
    public Admonition.Level admonitionLevel(final String style) {
        return Admonition.Level.byName(style);
    }

    /**
     * @return the number an ordered list starts at, from its {@code start} attribute; {@code null} when it has none or
     * when the attribute is not a number.
     */
    public Integer listStart(final Map<String, String> options) {
        final var start = options == null ? null : options.get("start");
        if (start == null) {
            return null;
        }
        try {
            return Integer.parseInt(start.strip());
        } catch (final NumberFormatException nfe) {
            return null;
        }
    }

    /**
     * @return true when a list item is a checklist item, {@code * [ ] text} or {@code * [x] text}.
     */
    public boolean isChecklistItem(final Element item) {
        return item instanceof Paragraph paragraph && paragraph.options() != null && paragraph.options().get("checkbox") != null;
    }

    /**
     * @return true when a checklist item is checked.
     */
    public boolean isChecked(final Element item) {
        if (!isChecklistItem(item)) {
            return false;
        }
        final var checked = ((Paragraph) item).options().get("checked");
        return checked != null && !"false".equalsIgnoreCase(checked);
    }

    // ------------------------------------------------------------------------------------------------------ elements

    /**
     * @return true for the elements that sit inside a paragraph: texts, links, anchors, attributes, line breaks, the
     * inline forms of code and macros, and the styled spans of {@link #spanStyles(Element)}.
     */
    public boolean isInline(final Element element) {
        return switch (element.type()) {
            case TEXT, LINK, ANCHOR, ATTRIBUTE, LINE_BREAK -> true;
            case CODE -> ((Code) element).inline();
            case MACRO -> ((Macro) element).inline();
            case PARAGRAPH -> isStyledSpan(element) || InlineModel.isInlineContainer((Paragraph) element);
            default -> false;
        };
    }

    /**
     * @return the styles of a styled span, a paragraph inside a line whose options hold the name of a {@link Text.Style}
     * as a key with an ignored value: {@code *see link:https://a.io[y] now*} is a paragraph with the {@code BOLD} key around
     * the text, the link and the text after it. Empty for any other element.
     */
    public List<Text.Style> spanStyles(final Element element) {
        if (!(element instanceof Paragraph paragraph) || paragraph.options() == null || paragraph.options().isEmpty()) {
            return List.of();
        }
        final var options = paragraph.options();
        List<Text.Style> styles = null;
        for (int i = 0; i < Text.Style.VALUES.size(); i++) { // by index: no iterator on this per-element path
            final var style = Text.Style.VALUES.get(i);
            if (options.get(style.name()) != null) {
                if (styles == null) {
                    styles = new ArrayList<>(1);
                }
                styles.add(style);
            }
        }
        return styles == null ? List.of() : styles;
    }

    /**
     * @return true for a styled span, see {@link #spanStyles(Element)}.
     */
    public boolean isStyledSpan(final Element element) {
        if (!(element instanceof Paragraph paragraph) || paragraph.options() == null || paragraph.options().isEmpty()) {
            return false;
        }
        for (int i = 0; i < Text.Style.VALUES.size(); i++) { // by index: no iterator on this per-element path
            if (paragraph.options().get(Text.Style.VALUES.get(i).name()) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return {@link #isInline(Element)}, also true for a conditional block whose rendered children are all inline,
     * none included: asciidoctor removes the directive lines before parsing, so those children are lines of the
     * enclosing paragraph.
     */
    public boolean isInline(final Element element, final ConditionalBlock.Context context) {
        if (element instanceof ConditionalBlock block) {
            for (final var child : renderedChildren(block, context)) {
                if (!isInline(child, context)) {
                    return false;
                }
            }
            return true;
        }
        return isInline(element);
    }

    /**
     * @return the elements with each conditional block replaced by the children it renders, at any depth of nested
     * conditional blocks, as asciidoctor's preprocessor leaves the lines of the branch in place of the directives; the
     * same list when it holds no conditional block.
     */
    public List<Element> expandConditionals(final List<Element> elements, final ConditionalBlock.Context context) {
        int first = 0;
        while (first < elements.size() && !(elements.get(first) instanceof ConditionalBlock)) {
            first++;
        }
        if (first == elements.size()) {
            return elements;
        }
        final var expanded = new ArrayList<Element>(elements.size() + 2);
        expanded.addAll(elements.subList(0, first));
        for (int i = first; i < elements.size(); i++) {
            if (elements.get(i) instanceof ConditionalBlock block) {
                expanded.addAll(expandConditionals(renderedChildren(block, context), context));
            } else {
                expanded.add(elements.get(i));
            }
        }
        return expanded;
    }

    /**
     * @return the children a conditional block renders: its own when its condition holds, else those of its first
     * {@code elsif} or {@code else} branch that holds; empty when none does.
     */
    public List<Element> renderedChildren(final ConditionalBlock block, final ConditionalBlock.Context context) {
        if (block.evaluator().test(context)) {
            return block.children();
        }
        if (block.elseBranches() != null) {
            for (final var branch : block.elseBranches()) {
                if (branch.evaluator().test(context)) {
                    return branch.children();
                }
            }
        }
        return List.of();
    }

    /**
     * @return the text of an element without markup; footnotes, index terms, icons and images give no text.
     */
    public String plainText(final Element element, final ConditionalBlock.Context context) {
        if (element == null) {
            return "";
        }
        return switch (element.type()) {
            case TEXT -> ((Text) element).value();
            case CODE -> ((Code) element).value();
            case LINK -> {
                final var link = (Link) element;
                yield link.label() == null ? link.url() : plainText(link.label(), context);
            }
            case ANCHOR -> {
                final var anchor = (Anchor) element;
                yield anchor.label() == null || anchor.label().isBlank() ? anchor.value() : anchor.label();
            }
            case ATTRIBUTE -> {
                final var attribute = (Attribute) element;
                final var value = context.attribute(attribute.attribute());
                yield value == null ? "{" + attribute.attribute() + "}" :
                        attribute.evaluator().apply(value).stream().map(it -> plainText(it, context)).collect(joining());
            }
            case MACRO -> {
                final var macro = (Macro) element;
                yield switch (macro.name()) {
                    case "footnote", "footnoteref", "doublefootnote", "indexterm", "icon", "image" -> "";
                    default -> options(macro.options()).getOrDefault("", macro.label());
                };
            }
            case LINE_BREAK -> " ";
            case PARAGRAPH -> ((Paragraph) element).children().stream().map(it -> plainText(it, context)).collect(joining());
            default -> "";
        };
    }

    /**
     * @return the text of a section title on one line, as a table of contents or a link to the section shows it: its
     * plain text without leading and trailing whitespace, each other run of whitespace read as one space.
     */
    public String titleText(final Element title, final ConditionalBlock.Context context) {
        final var text = plainText(resolvedHeading(title, context), context).strip();
        StringBuilder out = null; // most titles have single spaces only, then the text is returned as is
        int copied = 0;
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isWhitespace(text.charAt(i))) {
                continue;
            }
            int end = i + 1;
            while (end < text.length() && Character.isWhitespace(text.charAt(end))) {
                end++;
            }
            if (end - i > 1 || text.charAt(i) != ' ') {
                if (out == null) {
                    out = new StringBuilder(text.length());
                }
                out.append(text, copied, i).append(' ');
                copied = end;
            }
            i = end - 1;
        }
        return out == null ? text : out.append(text, copied, text.length()).toString();
    }

    /**
     * The HTML and Markdown renderers, their tables of contents and {@link VisitorState} all read the id here, so a link
     * to a section points at the id its heading gets.
     *
     * @return the id asciidoctor gives a section without an explicit one, built from {@link #idText(Element, ConditionalBlock.Context)}.
     */
    public String generatedId(final Element title, final ConditionalBlock.Context context) {
        return IdGenerator.forTitle(idText(resolvedHeading(title, context), context), context.attribute("idprefix"), context.attribute("idseparator"));
    }

    /**
     * @return the id asciidoctor gives a section whose generated id the document already uses: the id, the first
     * character of {@code idseparator} ({@code _} when the attribute is not set, nothing when it is empty), then the
     * number, such as {@code _same_2} or {@code same-2}.
     */
    public String numberedId(final String id, final int number, final ConditionalBlock.Context context) {
        final var idseparator = context.attribute("idseparator");
        final var numbered = new StringBuilder(id.length() + 4).append(id);
        if (idseparator == null) {
            numbered.append('_');
        } else if (!idseparator.isEmpty()) {
            numbered.appendCodePoint(idseparator.codePointAt(0));
        }
        return numbered.append(number).toString();
    }

    /**
     * @return the text of a title as asciidoctor's converted title gives it to its id rule: the plain text with
     * {@code <} and {@code >} as character references, so {@code Uni<T>} keeps its {@code T}; the content of a
     * {@code pass:[]} macro and the value of an attribute as they are, since asciidoctor inserts them without escaping;
     * and, for an attribute the document does not define, the value asciidoctor gives its built-in attributes such as
     * {@code {plus}}, see {@link #intrinsicAttribute(String)}.
     */
    public String idText(final Element element, final ConditionalBlock.Context context) {
        if (element == null) {
            return "";
        }
        return switch (element.type()) {
            case PARAGRAPH -> {
                final var text = new StringBuilder();
                for (final var child : ((Paragraph) element).children()) {
                    text.append(idText(child, context));
                }
                yield text.toString();
            }
            case ATTRIBUTE -> {
                final var name = ((Attribute) element).attribute();
                final var intrinsic = context.attribute(name) != null ? null : intrinsicAttribute(name);
                yield intrinsic != null ? intrinsic : plainText(element, context);
            }
            case MACRO -> "pass".equals(((Macro) element).name()) ?
                    plainText(element, context) : withCharacterReferences(plainText(element, context));
            default -> withCharacterReferences(plainText(element, context));
        };
    }

    /**
     * @return the value asciidoctor gives one of its built-in attributes, such as {@code &#43;} for {@code plus}, or
     * {@code null} for another name; a document that defines the attribute overrides it.
     */
    public String intrinsicAttribute(final String name) {
        return INTRINSIC_ATTRIBUTES.get(name);
    }

    /**
     * @return the text with {@code <} and {@code >} written as character references, as asciidoctor escapes them in a
     * title before it builds the id; one pass over the text, which is copied only when it holds one of them.
     */
    protected String withCharacterReferences(final String text) {
        StringBuilder out = null;
        int copied = 0;
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            if (c == '<' || c == '>') {
                if (out == null) {
                    out = new StringBuilder(text.length() + 8);
                }
                out.append(text, copied, i).append(c == '<' ? "&lt;" : "&gt;");
                copied = i + 1;
            }
        }
        return out == null ? text : out.append(text, copied, text.length()).toString();
    }

    /**
     * @return the explicit id, else the generated one, or null when the source explicitly disabled sectids.
     */
    public String sectionId(final Map<String, String> options, final Element title, final ConditionalBlock.Context context) {
        final var explicit = id(options);
        if (explicit != null) {
            return explicit;
        }
        return AttributeEnvironment.isExplicitlyUnset(options, "sectids") ? null : generatedId(title, context);
    }

    /**
     * Gives the sections and the floating titles of the body their ids, in document order, in a walk through the
     * sections, the rendered conditional branches and the blocks, which costs little next to a full visit: it reads
     * neither the cells of a table nor the text of a paragraph. The explicit id of a section, a floating title or a
     * block counts as in use. An anchor in a title or in the text of a paragraph does not, where asciidoctor counts the
     * {@code [[id]]} ending a title, which it makes the section id, and an anchor in a paragraph; the blocks of a table
     * cell do not count either.
     *
     * @return the id of each section and floating title, by title element: its {@link #sectionId(Map, Element, ConditionalBlock.Context)},
     * numbered as asciidoctor numbers a generated id that an earlier element already uses ({@code _same}, then
     * {@code _same_2}), see {@link #numberedId(String, int, ConditionalBlock.Context)}.
     */
    public Map<Element, String> sectionIds(final Body body, final ConditionalBlock.Context context) {
        final var sectionIds = new IdentityHashMap<Element, String>();
        recordSectionIds(body.children(), context, sectionIds, new HashMap<>());
        return sectionIds;
    }

    /**
     * @param usedIds the ids met so far, with the number a generated id equal to it gets.
     */
    protected void recordSectionIds(final List<Element> elements, final ConditionalBlock.Context context,
                                    final Map<Element, String> sectionIds, final Map<String, Integer> usedIds) {
        for (final var element : elements) {
            recordSectionIds(element, context, sectionIds, usedIds);
        }
    }

    protected void recordSectionIds(final Element element, final ConditionalBlock.Context context,
                                    final Map<Element, String> sectionIds, final Map<String, Integer> usedIds) {
        if (element == null) {
            return;
        }
        switch (element.type()) {
            case SECTION -> {
                final var section = (Section) element;
                recordSectionId(section.options(), section.title(), context, sectionIds, usedIds);
                recordSectionIds(section.children(), context, sectionIds, usedIds);
            }
            case FLOATING_TITLE -> {
                final var floatingTitle = (FloatingTitle) element;
                recordSectionId(floatingTitle.options(), floatingTitle.title(), context, sectionIds, usedIds);
            }
            case CONDITIONAL_BLOCK -> recordSectionIds(renderedChildren((ConditionalBlock) element, context), context, sectionIds, usedIds);
            default -> {
                switch (element.type()) {
                    case PARAGRAPH -> recordSectionIds(((Paragraph) element).children(), context, sectionIds, usedIds); // the blocks it groups
                    case ADMONITION -> recordSectionIds(((Admonition) element).content(), context, sectionIds, usedIds);
                    case OPEN_BLOCK -> recordSectionIds(((OpenBlock) element).children(), context, sectionIds, usedIds);
                    case QUOTE -> recordSectionIds(((Quote) element).children(), context, sectionIds, usedIds);
                    case UNORDERED_LIST -> recordSectionIds(((UnOrderedList) element).children(), context, sectionIds, usedIds);
                    case ORDERED_LIST -> recordSectionIds(((OrderedList) element).children(), context, sectionIds, usedIds);
                    case DESCRIPTION_LIST -> {
                        for (final var group : DescriptionEntries.groups(((DescriptionList) element).children())) {
                            for (final var term : group.terms()) {
                                recordSectionIds(term, context, sectionIds, usedIds);
                            }
                            if (group.description() != null) {
                                recordSectionIds(group.description(), context, sectionIds, usedIds);
                            }
                        }
                    }
                    default -> {
                    }
                }
                // after the content, as asciidoctor registers the id of a block once it parsed it
                final var options = blockOptions(element);
                final var id = id(options);
                if (id != null && options.get("anchor") == null) {
                    usedIds.putIfAbsent(id, 2);
                }
            }
        }
    }

    /**
     * Records the id of a section or of a floating title, in document order: an explicit id as it is, a generated
     * one through {@link #uniqueId(String, ConditionalBlock.Context, Map)}.
     */
    protected void recordSectionId(final Map<String, String> options, final Element title, final ConditionalBlock.Context context,
                                   final Map<Element, String> sectionIds, final Map<String, Integer> usedIds) {
        final var sectionId = sectionId(options, title, context);
        final String id;
        if (sectionId == null) {
            id = null; // retain the indexed decision without reserving or numbering a destination
        } else if (id(options) != null) {
            id = sectionId;
            usedIds.putIfAbsent(id, 2);
        } else {
            id = uniqueId(sectionId, context, usedIds);
        }
        if (title != null) {
            sectionIds.put(title, id);
        }
    }

    /**
     * @return the generated id, numbered when an earlier element already uses it, as asciidoctor's
     * {@code Section.generate_id} does: from 2, skipping the numbered ids in use too.
     */
    protected String uniqueId(final String id, final ConditionalBlock.Context context, final Map<String, Integer> usedIds) {
        final var next = usedIds.get(id);
        if (next == null) {
            usedIds.put(id, 2);
            return id;
        }
        int number = next;
        var candidate = numberedId(id, number, context);
        while (usedIds.get(candidate) != null) {
            number++;
            candidate = numberedId(id, number, context);
        }
        usedIds.put(id, number + 1);
        usedIds.put(candidate, 2);
        return candidate;
    }

    /**
     * The parser substitutes an attribute reference in both values, so they are read as they are; substituting them a
     * second time would drop the escape of a {@code \{name}} the parser already resolved.
     *
     * @return the text asciidoctor writes for a cross reference to this element when the reference gives none: its
     * {@code reftext}, else its title; {@code null} when it has neither, asciidoctor then writing the id between
     * square brackets. The title of a section comes from the section itself, see
     * {@link VisitorState#referenceText(String)}.
     */
    /** Resolves parsed bibliography labels in their source enclosure, without changing manual AST labels. */
    public String referenceText(final Element element, final List<Element> parents) {
        final var options = blockOptions(element);
        if (ParsingOptions.anchorSyntax(options) == ParsingOptions.AnchorSyntax.BIBLIOGRAPHY) {
            for (int i = parents.size() - 1; i >= 0; i--) {
                final var parent = parents.get(i);
                final Map<String, String> listOptions;
                final boolean unordered;
                if (parent instanceof UnOrderedList list) {
                    listOptions = list.options();
                    unordered = true;
                } else if (parent instanceof OrderedList list) {
                    listOptions = list.options();
                    unordered = false;
                } else {
                    continue;
                }
                final var style = listOptions.get("");
                final boolean bibliography = "bibliography".equals(style) || (unordered && style == null && i > 0 &&
                        parents.get(i - 1) instanceof Section section && "bibliography".equals(section.options().get("")));
                if (!bibliography) {
                    break;
                }
                // Only the item head runs bibliography macros. Attached blocks do not inherit them.
                if (i + 1 < parents.size() && parents.get(i + 1) instanceof Paragraph item &&
                        !item.children().isEmpty() && item.children().get(0) instanceof Paragraph &&
                        i + 2 < parents.size() && parents.get(i + 2) != item.children().get(0)) {
                    break;
                }
                for (int j = i + 1; j < parents.size(); j++) {
                    if (!(parents.get(j) instanceof Paragraph || parents.get(j) instanceof Text)) {
                        return referenceText(element);
                    }
                }
                return '[' + options.getOrDefault("reftext", options.get("id")) + ']';
            }
        }
        return referenceText(element);
    }

    public String referenceText(final Element element) {
        final var options = blockOptions(element);
        final var reftext = options.get("reftext");
        if (reftext != null && !reftext.isBlank()) {
            return reftext.strip();
        }
        final var title = options.get("title");
        if (title != null && !title.isBlank()) {
            return title.strip();
        }
        return null;
    }

    // ---------------------------------------------------------------------------------------------------- attributes

    /**
     * Replaces {@code {name}} references in a string the parser did not evaluate (block titles, the {@code link}
     * option of an image, ...), as
     * asciidoctor reads them: a reference to an attribute the context does not define stays as written, and an escaped
     * reference, {@code \{name}} or {@code {name\}}, stays literal without its backslash.
     */
    public String substitute(final String text, final ConditionalBlock.Context context) {
        if (text == null) {
            return "";
        }
        StringBuilder out = null; // most texts have no reference, then the text is returned as is
        int copied = 0;
        for (int open = text.indexOf('{'); open >= 0; open = text.indexOf('{', open + 1)) {
            int end = open + 1;
            if (end >= text.length() || !isWordCharacter(text.charAt(end))) {
                continue;
            }
            while (end < text.length() && (isWordCharacter(text.charAt(end)) || text.charAt(end) == '-')) {
                end++;
            }
            final boolean escapedEnd = end < text.length() && text.charAt(end) == '\\';
            final int close = escapedEnd ? end + 1 : end;
            if (close >= text.length() || text.charAt(close) != '}') {
                continue;
            }
            final var name = text.substring(open + 1, end);
            final boolean escapedStart = open > copied && text.charAt(open - 1) == '\\';
            final String replacement;
            if (escapedStart || escapedEnd) {
                replacement = '{' + name + '}';
            } else {
                replacement = context.attribute(name);
                if (replacement == null) {
                    continue;
                }
            }
            if (out == null) {
                out = new StringBuilder(text.length() + 16);
            }
            out.append(text, copied, escapedStart ? open - 1 : open).append(replacement);
            copied = close + 1;
            open = close;
        }
        return out == null ? text : out.append(text, copied, text.length()).toString();
    }

    /**
     * @return true for a character asciidoctor and commonmark both treat as part of a word, which is what decides
     * whether a constrained pair of {@code *} or {@code _} opens.
     */
    public boolean isWordCharacter(final char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    /**
     * @return the query asciidoctor appends to a {@code mailto:} link from the subject and the body of its text,
     * {@code mailto:a@b.c[Text, Subject, Body]}, as {@code ?subject=Subject&body=Body} percent-encoded; an empty
     * string for another link or a text without them. A body without a subject, {@code mailto:a@b.c[Text, role=x, Body]},
     * gives no query: asciidoctor reads the body only after a subject (and fails on {@code [Text,,Body]}).
     */
    public String mailtoQuery(final Link link) {
        if (link.url() == null || !link.url().startsWith("mailto:") || link.options() == null) {
            return "";
        }
        final var subject = link.options().get("subject");
        if (subject == null) {
            return "";
        }
        final var query = new StringBuilder("?subject=").append(encodeUriComponent(subject));
        final var body = link.options().get("body");
        if (body != null) {
            query.append("&body=").append(encodeUriComponent(body));
        }
        return query.toString();
    }

    /**
     * @return the value percent-encoded like asciidoctor's {@code encode_uri_component}, applied to the raw text (asciidoctor
     * encodes the HTML-escaped text and writes {@code %26amp%3B} for an ampersand): the unreserved characters of
     * RFC 3986 (letters, digits, {@code -}, {@code .}, {@code _}, {@code ~}) stay, each other byte of the UTF-8
     * form becomes {@code %XX}.
     */
    protected String encodeUriComponent(final String value) {
        final var encoded = new StringBuilder(value.length() + 8);
        for (final byte b : value.getBytes(StandardCharsets.UTF_8)) {
            final char c = (char) (b & 0xff);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') ||
                    c == '-' || c == '.' || c == '_' || c == '~') {
                encoded.append(c);
            } else {
                encoded.append('%').append(HEX.charAt((b >> 4) & 0xf)).append(HEX.charAt(b & 0xf));
            }
        }
        return encoded.toString();
    }

    /**
     * @return where asciidoctor places the table of contents: {@code auto} (at the top), {@code preamble} or
     * {@code macro} (at the {@code toc::[]} macro); {@code null} when the document has no {@code toc} attribute.
     */
    public String tocPlacement(final ConditionalBlock.Context context) {
        final var toc = context.attribute("toc");
        if (toc == null) {
            return null;
        }
        final var placement = context.attribute("toc-placement");
        if (placement != null && !placement.isBlank()) {
            return placement.strip();
        }
        return switch (toc.strip()) {
            case "macro", "preamble" -> toc.strip();
            default -> "auto"; // empty, auto, left and right: embedded, the table of contents comes first
        };
    }

    /**
     * @param macroLevels the {@code levels} attribute of a {@code toc::[]} macro, {@code null} when there is none.
     * @return how many section levels the table of contents lists, {@code toclevels} defaulting to 2 as in asciidoctor.
     */
    public int tocLevels(final String macroLevels, final ConditionalBlock.Context context) {
        final var levels = macroLevels != null && !macroLevels.isBlank() ? macroLevels : context.attribute("toclevels");
        if (levels == null) {
            return 2;
        }
        try {
            return Integer.parseInt(levels.strip());
        } catch (final NumberFormatException nfe) {
            return 2;
        }
    }

    /**
     * @return the extensions of the AsciiDoc documents a cross reference can point at, each starting with a dot, from
     * the {@code asciidoc-extensions} attribute, {@code adoc,asciidoc} by default.
     */
    public List<String> asciidocExtensions(final ConditionalBlock.Context context) {
        final var attribute = context.attribute("asciidoc-extensions");
        final var extensions = new ArrayList<String>();
        for (final var extension : (attribute == null ? "adoc,asciidoc" : attribute).split(",")) {
            final var value = extension.strip();
            if (!value.isEmpty()) {
                extensions.add(value.startsWith(".") ? value : "." + value);
            }
        }
        return extensions;
    }

    // -------------------------------------------------------------------------------------------------------- macros

    /**
     * @return what a macro writes: its label, as for {@code kbd:[Ctrl+C]}, else its first positional attribute, as
     * for {@code btn:[Save]}.
     */
    public String content(final Macro macro) {
        final var label = macro.label() == null ? "" : macro.label();
        return label.isBlank() ? options(macro.options()).getOrDefault("", "") : label;
    }

    /**
     * Writes a macro back in AsciiDoc syntax, so a renderer can show a macro it does not know as asciidoctor shows a
     * macro no extension registers: the name, {@code :} ({@code ::} for the block form), the target, then the attribute
     * list between brackets, its positional value first and the named attributes as {@code name=value} in alphabetical
     * order. The parser reads the list into a map, so the quotes and the spaces written in the list are not kept.
     *
     * @return the macro in AsciiDoc syntax, as {@code tooltip:foo[a hint,role=x]}.
     */
    public String macroSource(final Macro macro) {
        final var source = new StringBuilder(macro.name()).append(macro.inline() ? ":" : "::");
        if (macro.label() != null) {
            source.append(macro.label());
        }
        source.append('[');
        final var attributes = new TreeMap<>(options(macro.options()));
        final var positional = attributes.remove("");
        if (positional != null) {
            source.append(positional);
        }
        for (final var attribute : attributes.entrySet()) {
            if (source.charAt(source.length() - 1) != '[') {
                source.append(',');
            }
            source.append(attribute.getKey()).append('=').append(attribute.getValue());
        }
        return source.append(']').toString();
    }

    /**
     * @return what a renderer does with a macro it has no method for: the value of the attribute in the context, in
     * any case, else the fallback, the option of the renderer configuration.
     * @throws IllegalArgumentException when the attribute is set to something else than an {@link UnknownMacro} name.
     */
    public UnknownMacro unknownMacro(final String attribute, final ConditionalBlock.Context context, final UnknownMacro fallback) {
        final var value = context.attribute(attribute);
        if (value == null) {
            return fallback;
        }
        for (final var mode : UnknownMacro.values()) {
            if (mode.name().equalsIgnoreCase(value.strip())) {
                return mode;
            }
        }
        throw new IllegalArgumentException("Unknown value '" + value + "' for the attribute " + attribute + ", expected fail, ignore or text");
    }

    /**
     * Splits the keys of a {@code kbd} macro as asciidoctor does: on the first of {@code ,} or {@code +} found after
     * the first character, a trailing delimiter being a key itself ({@code Ctrl++}).
     *
     * @return the keys, in order, without the empty ones.
     */
    public List<String> kbdKeys(final Macro macro) {
        final var value = content(macro).strip();
        final int comma = value.indexOf(',', 1);
        final int plus = value.indexOf('+', 1);
        final int delimiter = comma < 0 ? plus : plus < 0 ? comma : Math.min(comma, plus);
        if (value.length() <= 1 || delimiter <= 0) {
            return value.isEmpty() ? List.of() : List.of(value);
        }
        final char separator = value.charAt(delimiter);
        final boolean trailingKey = value.charAt(value.length() - 1) == separator;
        final var keys = new ArrayList<String>();
        final var list = trailingKey ? value.substring(0, value.length() - 1) : value;
        int from = 0;
        for (int i = 0; i <= list.length(); i++) {
            if (i == list.length() || list.charAt(i) == separator) {
                keys.add(list.substring(from, i).strip());
                from = i + 1;
            }
        }
        if (trailingKey) {
            keys.set(keys.size() - 1, keys.get(keys.size() - 1) + separator);
        }
        keys.removeIf(String::isEmpty);
        return keys;
    }

    /**
     * @return the id of a footnote macro: {@code id} for {@code footnote:id[text]} or for the legacy
     * {@code footnoteref:[id,text]}; empty for an anonymous footnote.
     */
    public String footnoteId(final Macro macro) {
        if (isLegacyFootnoteReference(macro)) {
            return options(macro.options()).getOrDefault("", "");
        }
        return macro.label() == null ? "" : macro.label();
    }

    /**
     * @return the text of a footnote macro, empty when the macro only refers to a footnote defined with the same id.
     */
    public String footnoteText(final Macro macro) {
        return options(macro.options()).getOrDefault(isLegacyFootnoteReference(macro) ? "opts" : "", "");
    }

    private boolean isLegacyFootnoteReference(final Macro macro) {
        return "footnoteref".equals(macro.name()) && (macro.label() == null || macro.label().isEmpty());
    }

    /**
     * Reads a cross reference target as asciidoctor reads the {@code xref} macro, split at its first {@code #}:
     * {@code #id}, or an id without {@code #} and without extension, points at the same document; a file with one of
     * the AsciiDoc extensions or without extension before the {@code #} is a document; any other file keeps its name.
     *
     * @param target             the target, its attribute references already substituted by the parser.
     * @param asciidocExtensions the extensions of the AsciiDoc documents, see {@link #asciidocExtensions(ConditionalBlock.Context)}.
     * @return the parts of the target.
     */
    public CrossReference crossReference(final String target, final List<String> asciidocExtensions) {
        final var id = crossReferenceId(target);
        if (id != null) {
            return new CrossReference(id, null, null, "");
        }
        final int hash = target.indexOf('#');
        final var file = hash >= 0 ? target.substring(0, hash) : target;
        return new CrossReference(null, file, documentName(file, asciidocExtensions), hash >= 0 ? target.substring(hash + 1) : "");
    }

    /**
     * Reads the target of a {@code <<target>>} cross reference as asciidoctor reads that form, which differs from the
     * {@code xref} macro: a {@code #} after the first character ends a document name, whatever its extension, and a
     * target without {@code #} is an id, whatever it looks like, so {@code <<page.adoc>>} points at the id
     * {@code page.adoc} where {@code xref:page.adoc[]} points at the page.
     *
     * @param target             the target, its attribute references already substituted by the parser.
     * @param asciidocExtensions the extensions of the AsciiDoc documents, see {@link #asciidocExtensions(ConditionalBlock.Context)}.
     * @return the parts of the target.
     */
    public CrossReference shorthandCrossReference(final String target, final List<String> asciidocExtensions) {
        if (target.startsWith("#")) {
            return new CrossReference(target.substring(1), null, null, "");
        }
        final int hash = target.indexOf('#');
        if (hash < 0) {
            return new CrossReference(target, null, null, "");
        }
        final var file = target.substring(0, hash);
        final var document = documentName(file, asciidocExtensions);
        return new CrossReference(null, file, document != null ? document : file, target.substring(hash + 1));
    }

    /**
     * @return the id a cross reference target points at in the same document, {@code null} when it points at a file:
     * as in asciidoctor, a target starting with {@code #}, or without {@code #} and without extension, is an id.
     */
    public String crossReferenceId(final String target) {
        if (target.startsWith("#")) {
            return target.substring(1);
        }
        if (target.isEmpty() || target.indexOf('#') >= 0 || hasExtension(target)) {
            return null;
        }
        return target;
    }

    /**
     * @return the document a file names without its extension when it is an AsciiDoc document (one of the extensions,
     * or no extension at all), {@code null} for any other file.
     */
    protected String documentName(final String file, final List<String> asciidocExtensions) {
        if (!hasExtension(file)) {
            return file;
        }
        for (final var extension : asciidocExtensions) {
            if (file.endsWith(extension) && file.length() > extension.length()) {
                return file.substring(0, file.length() - extension.length());
            }
        }
        return null;
    }

    /**
     * @return true when the last segment of the path has a dot, as asciidoctor's {@code Helpers.extname?} reads it.
     */
    public boolean hasExtension(final String path) {
        final int dot = path.lastIndexOf('.');
        return dot >= 0 && path.indexOf('/', dot) < 0;
    }

    /**
     * @return the path of a file a cross reference names, with the {@code relfileprefix} attribute, which applies to
     * every file as in asciidoctor.
     */
    public String relativeFile(final String file, final ConditionalBlock.Context context) {
        final var attribute = context.attribute("relfileprefix");
        final var prefix = attribute == null ? "" : attribute;
        return prefix + (!prefix.isEmpty() && file.startsWith("./") ? file.substring(2) : file);
    }

    /**
     * @param document      the referenced document without its extension.
     * @param defaultSuffix the suffix of the rendered files when neither {@code relfilesuffix} nor {@code outfilesuffix} is set.
     * @return where a cross reference to another document points: {@code relfileprefix} + document +
     * {@code relfilesuffix}, the suffix defaulting to {@code outfilesuffix} then to the default suffix.
     */
    public String documentPath(final String document, final ConditionalBlock.Context context, final String defaultSuffix) {
        final var relfilesuffix = context.attribute("relfilesuffix");
        final var outfilesuffix = context.attribute("outfilesuffix");
        return relativeFile(document, context) + (relfilesuffix != null ? relfilesuffix : outfilesuffix != null ? outfilesuffix : defaultSuffix);
    }

    /**
     * @return the target of an image, its attribute references already substituted by the parser as for a link,
     * prefixed with {@code imagesdir} unless it is absolute or a URI.
     */
    public String imageTarget(final Macro macro, final ConditionalBlock.Context context) {
        // Parsed images retain the effective directory at their source position. A missing
        // option (including in a manually built AST) keeps the historical context fallback.
        final var options = options(macro.options());
        return imageTarget(macro.label(), options.containsKey("imagesdir") ? options.get("imagesdir") : context.attribute("imagesdir"), context);
    }

    /** Resolves a raw target using the renderer context, without a per-image projection. */
    public String imageTarget(final String target, final ConditionalBlock.Context context) {
        return imageTarget(target, context.attribute("imagesdir"), context);
    }

    private String imageTarget(final String label, final String imagesDir, final ConditionalBlock.Context context) {
        var target = (label == null ? "" : label).strip();
        if (!target.isEmpty() && !target.startsWith("/") && !isUri(target)) {
            if (imagesDir != null && !imagesDir.isBlank()) {
                final var dir = substitute(imagesDir, context).strip();
                target = dir.endsWith("/") ? dir + target : dir + "/" + target;
            }
        }
        return target;
    }

    /**
     * @return the alt text of an image: its {@code alt} attribute, else its first positional attribute, else the name
     * asciidoctor derives from the target, see {@link #defaultAlt(String)}.
     */
    public String imageAlt(final Macro macro, final String target) {
        final var options = options(macro.options());
        var alt = options.get("alt");
        if (alt == null || (!alt.isEmpty() && alt.isBlank())) { // alt="" is the empty alt of a decorative image, as asciidoctor writes it; a blank one falls back as before
            alt = options.get("");
            if (alt == null || alt.isBlank()) {
                alt = defaultAlt(target);
            }
        }
        return alt.strip();
    }

    /**
     * @return the text of an icon without an icon font: its {@code alt} attribute, else the name asciidoctor derives
     * from the icon name.
     */
    public String iconText(final Macro macro) {
        final var alt = options(macro.options()).get("alt");
        return alt != null && !alt.isBlank() ? alt.strip() : defaultAlt(macro.label() == null ? "" : macro.label().strip());
    }

    /**
     * @return the text asciidoctor gives an image or an icon without an alt text: the file name without its directory
     * and extension, {@code _} and {@code -} read as spaces.
     */
    public String defaultAlt(final String target) {
        final var name = target.substring(target.lastIndexOf('/') + 1);
        final int dot = name.lastIndexOf('.');
        return (dot > 0 ? name.substring(0, dot) : name).replace('_', ' ').replace('-', ' ');
    }

    /**
     * @return true when the value starts with a URI scheme as asciidoctor's {@code Helpers.uriish?} reads it: a letter,
     * at least one more letter, digit, {@code +}, {@code .} or {@code -}, then a colon, so {@code C:/images} is a path.
     * The scheme is at most 32 characters long, as a CommonMark autolink requires.
     */
    public boolean isUri(final String value) {
        final int colon = value.indexOf(':');
        if (colon < 2 || colon > 32 || !isAsciiLetter(value.charAt(0))) {
            return false;
        }
        for (int i = 1; i < colon; i++) {
            final char c = value.charAt(i);
            if (!isAsciiLetter(c) && (c < '0' || c > '9') && c != '+' && c != '.' && c != '-') {
                return false;
            }
        }
        return true;
    }

    private boolean isAsciiLetter(final char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    private int firstIndexOf(final String value, final String characters) {
        for (int i = 0; i < value.length(); i++) {
            if (characters.indexOf(value.charAt(i)) >= 0) {
                return i;
            }
        }
        return -1;
    }

    private Map<String, String> options(final Map<String, String> options) {
        return options == null ? Map.of() : options;
    }

    /**
     * The parts of a cross reference target.
     *
     * @param id       the id the target points at in the same document, {@code null} when it points at a file.
     * @param file     the file before the {@code #}, {@code null} for an id in the same document.
     * @param document the file without its extension when it is an AsciiDoc document, {@code null} otherwise.
     * @param fragment the part after the {@code #}, empty when there is none.
     */
    public record CrossReference(String id, String file, String document, String fragment) {
    }
}
