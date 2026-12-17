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
package io.yupiik.asciidoc.parser.preprocessor;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.engine.SourceStream;
import io.yupiik.asciidoc.parser.internal.IncludeConfiguration;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.regex.api.GeneratedPattern;
import io.yupiik.regex.api.Regex;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;
import io.yupiik.asciidoc.parser.engine.BlockEngine;

import static io.yupiik.asciidoc.parser.block.BlockProjection.keepsParagraphs;
import static io.yupiik.asciidoc.parser.engine.SourceSupport.isListItemReader;
import static io.yupiik.asciidoc.parser.engine.SourceSupport.listItemReader;
import static io.yupiik.asciidoc.parser.engine.SourceSupport.subReader;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Optional.ofNullable;

/** Resolver-owned source includes, filtering and expansion. No invocation cursor is retained. */
public final class IncludeParser {
    private static final Regex TAG_SEPARATOR = IncludeParserPatternsImpl.INSTANCE.tagSeparator();
    private final Map<String, String> globalAttributes;
    private final boolean broad;
    private final BlockEngine grammar;
    private final TextScanner scanner;
    private final ParserSibling sibling;
    private final IncludeConfiguration includes;
    private final OptionsParser optionParser;
    private final Consumer<String> warning;
    private final SourceStream sourceStream;

    public IncludeParser(final TextScanner scanner,
            final ParserSibling sibling,
            final OptionsParser options,
            final IncludeConfiguration includes,
            final ConditionalParser conditionals,
            final Map<String, String> globals,
            final Consumer<String> warning,
            final boolean broad,
            final BlockEngine grammar) {
        this.scanner = scanner;
        this.sibling = sibling;
        this.optionParser = options;
        this.includes = includes;
        this.globalAttributes = globals;
        this.warning = warning;
        this.broad = broad;
        this.grammar = grammar;
        this.sourceStream = new SourceStream(scanner, sibling, conditionals, globals, warning);
    }

    /**
     * @param state            the state of a root document.
     * @param headerAttributes the attributes of the header of the document.
     * @return the state with the include policy of the document, computed once, or the state itself when the header does not override it.
     */
    public IncludeState documentState(final IncludeState state, final Map<String, String> headerAttributes) {
        final var policy = includes.overriding(headerAttributes);
        return policy == includes ? state : state.with(policy);
    }

    public Reader sourceReader(final Reader reader, final ContentResolver resolver, final IncludeState state,
                                final Map<String, String> attributes, final Function<Reader, Map<String, String>> header) {
        if (reader instanceof SourceStream.SourceReader) {
            return reader;
        }
        return sourceStream.expand(reader, state, attributes, this, resolver, header);
    }

    /** Source expansion production; all resolver and attribute state belongs to this invocation. */
    public SourceStream.Included sourceInclude(
            final Reader parent,
            final IncludeState includeState,
            final String line,
            final Map<String, String> known,
            final ContentResolver resolver) {
                    final var macro = includeDirective(line, includeState, known);
                    final var policy = includeState.configuration(includes);
                    if (macro == null || !policy.isIncludeExtension(macro.label())) {
                        return null;
                    }
                    final var resolved = resolveInclude(parent.getFile(), macro, resolver, known);
                    return new SourceStream.Included(resolved == null ? subReader(parent, parent.getFile(), List.of()) :
                            subReader(parent, resolved.path(), resolved.content()), policy.next(includeState, macro.label()));
    }

    public List<Element> handleIncludes(final Path enclosingDocument,
                                         final String content,
                                         final ContentResolver resolver, final IncludeState includeState,
                                         final Map<String, String> currentAttributes,
                                         final boolean parse) {
        if (!content.contains("include::")) {
            return List.of(new Text(List.of(), content, Map.of()));
        }
        // line by line, as asciidoctor's preprocessor: a line is expanded only when it is an include directive as a whole,
        // and the lines after an include are kept
        final var elements = new ArrayList<Element>();
        final var literal = new StringBuilder();
        int from = 0;
        while (from < content.length()) {
            final int newLine = content.indexOf('\n', from);
            final int lineEnd = newLine < 0 ? content.length() : newLine;
            final int next = newLine < 0 ? content.length() : newLine + 1;
            final boolean escaped = content.startsWith("\\include::", from);
            final var include = escaped || content.startsWith("include::", from) ?
                    includeDirective(content.substring(escaped ? from + 1 : from, lineEnd), includeState, currentAttributes) :
                    null;
            if (include == null || (!escaped && !includeState.configuration(includes).isIncludeExtension(include.label()))) {
                literal.append(content, from, next);
            } else if (escaped) { // documenting the directive: asciidoctor drops the backslash
                literal.append(content, from + 1, next);
            } else {
                if (!literal.isEmpty()) {
                    elements.add(new Text(List.of(), literal.toString(), Map.of()));
                    literal.setLength(0);
                }
                elements.addAll(doInclude(enclosingDocument, include, resolver, includeState, currentAttributes, parse));
            }
            from = next;
        }
        if (!literal.isEmpty() || elements.isEmpty()) {
            elements.add(new Text(List.of(), literal.toString(), Map.of()));
        }
        return elements;
    }

    public Macro includeDirective(final String line, final IncludeState includeState, final Map<String, String> currentAttributes) {
        if (!includeState.readsIncludes()) {
            return null;
        }
        final var directive = line.stripTrailing();
        if (!directive.startsWith("include::") || !directive.endsWith("]")) {
            return null;
        }
        final int target = "include::".length();
        final int options = directive.indexOf('[', target);
        if (options <= target ||
                Character.isWhitespace(directive.charAt(target)) || Character.isWhitespace(directive.charAt(options - 1))) {
            return null;
        }
        return new Macro(
                "include",
                sibling.earlyAttributeReplacement(directive.substring(target, options), currentAttributes),
                optionParser.parseOptions(directive.substring(options + 1, directive.length() - 1)), false);
    }

    private boolean isOptionalInclude(final Map<String, String> options) {
        // %optional lands on this key too, which asciidoctor would not accept, but the two cannot be told apart here
        if (options.containsKey("optional-option")) {
            return true;
        }
        final var opts = options.get("opts");
        return opts != null && Stream.of(opts.split(",")).map(String::strip).anyMatch("optional"::equals);
    }

    private boolean toleratesMissingIncludes(final Map<String, String> currentAttributes) {
        return "ignore".equals(currentAttributes.getOrDefault("missing-include", globalAttributes.get("missing-include")));
    }

    public List<Element> doInclude(final Path enclosingDocument,
                                      final Macro macro,
                                      final ContentResolver resolver, final IncludeState includeState,
                                      final Map<String, String> currentAttributes,
                                      final boolean parse) {
        return doInclude(enclosingDocument, macro, resolver, includeState, currentAttributes, parse, null);
    }

    public List<Element> doInclude(final Path enclosingDocument,
                                      final Macro macro,
                                      final ContentResolver resolver, final IncludeState includeState,
                                      final Map<String, String> currentAttributes,
                                      final boolean parse,
                                      final Reader parent) {
        return includeResolved(enclosingDocument, macro, resolver, includeState, currentAttributes, parse, parent, grammar, broad);
    }

    /** Inline source grammar obtains recursion and dialect from its invocation, not a facade. */
    public List<Element> include(final ParsingContext context, final Macro macro) {
        return includeResolved(context.document(), macro, context.resolver(), context.includes(), context.attributes(),
                true, context.reader(), context.source(), context.broad());
    }

    private List<Element> includeResolved(final Path enclosingDocument, final Macro macro,
                                         final ContentResolver resolver, final IncludeState includeState,
                                         final Map<String, String> currentAttributes, final boolean parse,
                                         final Reader parent, final BlockEngine grammar, final boolean broad) {
        final var resolved = resolveInclude(enclosingDocument, macro, resolver, currentAttributes);
        if (resolved == null) {
            return List.of();
        }
        final var content = resolved.content();
        final var next = includeState.configuration(includes).next(includeState, macro.label());
        if (parse) {
            final boolean inListItem = isListItemReader(parent);
            final var included = inListItem ? listItemReader(parent, resolved.path(), content) :
                    subReader(parent, resolved.path(), content);
            final var source = sourceReader(included, resolver, next, currentAttributes, null);
            return grammar.blocks(ParsingContext.blocks(resolved.path(), source, l -> true, resolver,
                source instanceof SourceStream.SourceReader ? new IncludeState(next.depth(), false) : next, currentAttributes,
                true, false, inListItem && keepsParagraphs(currentAttributes, globalAttributes), false, isListItemReader(source), broad, false, grammar,
                                    grammar.sourceProjector()).projection(true, null));
        }
        return handleIncludes(resolved.path(), String.join("\n", content) + '\n', resolver, next, currentAttributes, false);
    }

    private RelativeContentResolver.Resolved resolveInclude(final Path enclosingDocument, final Macro macro,
                                                           final ContentResolver resolver, final Map<String, String> currentAttributes) {
        final var encoding = ofNullable(macro.options().get("encoding"))
                .filter(it -> !it.isEmpty()) // encoding= is the default charset, as asciidoctor
                .map(Charset::forName)
                .orElse(UTF_8);
        var resolved = (resolver instanceof RelativeContentResolver r ?
                r.resolve(enclosingDocument, macro.label(), encoding) :
                resolver.resolve(macro.label(), encoding).map(it -> new RelativeContentResolver.Resolved(enclosingDocument, it)))
                .orElse(null);
        if (resolved == null) {
            if (isOptionalInclude(macro.options()) || toleratesMissingIncludes(currentAttributes)) {
                // as asciidoctor, a dropped include leaves no text at all, so the caller hears about it instead
                warning.accept("Missing include dropped: '" + macro.label() + "'" +
                        (enclosingDocument == null ? "" : " in " + enclosingDocument.getFileName()));
                return null;
            }
            throw new IllegalArgumentException("Missing include: '" + macro.label() + "'");
        }

        var content = resolved.content();

        final var lines = macro.options().get("lines");
        if (lines != null && !lines.isBlank()) {
            // we support - index starts at 1 (line number):
            // * $line
            // * $start..$end
            // * $start..-1 (to the end)
            // * $start;$end (avoids quotes in the options)
            // * $start1..$end1,$start2..$end2
            // * $start1..$end1;$start2..$end2 (avoids quotes in the options)
            final var src = content;
            content = Stream.of(lines.replace(';', ',').split(","))
                    .map(String::strip)
                    .filter(Predicate.not(String::isBlank))
                    .map(it -> {
                        final int sep = it.indexOf("..");
                        if (sep > 0) {
                            return new int[]{Integer.parseInt(it.substring(0, sep)), Integer.parseInt(it.substring(sep + "..".length()))};
                        }
                        return new int[]{Integer.parseInt(it)};
                    })
                    .flatMap(range -> switch (range.length) {
                        case 1 -> Stream.of(src.get(range[0] - 1));
                        case 2 -> src.subList(range[0] - 1, range[1] == -1 ? src.size() : range[1]).stream();
                        default -> throw new UnsupportedOperationException();
                    })
                    .toList();
        }

        final var tags = macro.options().getOrDefault("tag", macro.options().get("tags"));
        if (tags != null || macro.options().containsKey("tag!")) {
            final var src = content;
            final var tagLines = new boolean[src.size()];
            for (int i = 0; i < src.size(); i++) {
                final var line = src.get(i);
                tagLines[i] = line.contains("tag::") || line.contains("end::");
            }
            final var filters = new ArrayList<Map.Entry<Boolean, String>>();
            parseTagOption(macro.options().get("tag!"), false, filters);
            parseTagOption(tags, true, filters);
            if (!filters.isEmpty()) {
                var hasInclusion = false;
                var hasExclusion = false;
                for (final var f : filters) {
                    if (f.getKey()) {
                        hasInclusion = true;
                    } else {
                        hasExclusion = true;
                    }
                }
                final var processed = new ArrayList<Map.Entry<Boolean, String>>();
                if (hasInclusion && !hasExclusion) {
                    processed.add(Map.entry(false, "!**"));
                } else if (/*hasExclusion &&*/ !hasInclusion) {
                    processed.add(Map.entry(true, "**"));
                }
                processed.addAll(filters);
                final var selected = new boolean[src.size()];
                for (final var filter : processed) {
                    final var include = filter.getKey();
                    final var name = filter.getValue();
                    if ("**".equals(name)) {
                        for (int i = 0; i < src.size(); i++) {
                            if (!tagLines[i]) {
                                selected[i] = include;
                            }
                        }
                    } else if ("*".equals(name)) {
                        for (int i = 0; i < src.size(); i++) {
                            if (src.get(i).contains("tag::")) {
                                int end = i + 1;
                                while (end < src.size() && !src.get(end).contains("end::")) {
                                    end++;
                                }
                                for (int j = i + 1; j < end && j < src.size(); j++) {
                                    selected[j] = include;
                                }
                                i = end;
                            }
                        }
                    } else {
                        final var fromMarker = "tag::" + name + "[]";
                        final var endMarker = "end::" + name + "[]";
                        for (int i = 0; i < src.size(); i++) {
                            if (src.get(i).contains(fromMarker)) {
                                int end = i + 1;
                                while (end < src.size() && !src.get(end).contains(endMarker)) {
                                    end++;
                                }
                                for (int j = i + 1; j < end && j < src.size(); j++) {
                                    selected[j] = include;
                                }
                                i = end;
                            }
                        }
                    }
                }
                final var out = new ArrayList<String>();
                for (int i = 0; i < src.size(); i++) {
                    if (!tagLines[i] && selected[i]) {
                        out.add(src.get(i));
                    }
                }
                content = out;
            }
        }

        final var leveloffset = macro.options().get("leveloffset");
        if (leveloffset != null && !leveloffset.isEmpty()) { // leveloffset= is no offset, as asciidoctor
            final char first = leveloffset.charAt(0);
            final int offset = (first == '-' ? -1 : 1) *
                    Integer.parseInt(first == '+' || first == '-' ? leveloffset.substring(1) : leveloffset);
            if (offset != 0) {
                content = content.stream()
                        .map(it -> {
                            final int level = findSectionLevel(it);
                            if (level < 0) {
                                return it;
                            }
                            final int newLevel = Math.max(1, level + offset);
                            return Character.toString(it.charAt(0)).repeat(newLevel) + it.substring(level);
                        })
                        .toList();
            }
        }

        final var indent = macro.options().get("indent");
        if (indent != null) {
            content = adjustIndentation(content, indent.isEmpty() ? 0 : Integer.parseInt(indent)); // as asciidoctor, indent= is indent=0
        }

        return new RelativeContentResolver.Resolved(resolved.path(), content);
    }

    private List<String> adjustIndentation(final List<String> lines, final int indent) {
        int end = lines.size();
        while (end > 0 && lines.get(end - 1).isBlank()) {
            end--;
        }
        int blockIndent = Integer.MAX_VALUE;
        for (int i = 0; i < end; i++) {
            final var line = lines.get(i);
            if (!line.isBlank()) {
                blockIndent = Math.min(blockIndent, line.length() - line.stripLeading().length());
            }
        }
        final var prefix = indent > 0 ? " ".repeat(indent) : "";
        final var adjusted = new ArrayList<String>(end);
        for (int i = 0; i < end; i++) {
            final var line = lines.get(i);
            adjusted.add(line.isBlank() ? "" : prefix + line.substring(blockIndent).stripTrailing());
        }
        return adjusted;
    }

    private int findSectionLevel(final String line) {
        final int sep = line.indexOf(' ');
        return sep > 0 && (scanner.runLength(line, 0, '=') == sep ||
                sep <= 6 && scanner.runLength(line, 0, '#') == sep) ? sep : -1;
    }

    private void parseTagOption(final String value, final boolean defaultInclude,
                                final List<Map.Entry<Boolean, String>> filters) {
        if (value == null || value.isBlank()) {
            return;
        }
        for (final var t : TAG_SEPARATOR.split(value)) {
            final var stripped = t.strip();
            if (!stripped.isBlank()) {
                if (stripped.startsWith("!")) {
                    filters.add(Map.entry(false, stripped.substring(1)));
                } else {
                    filters.add(Map.entry(defaultInclude, stripped));
                }
            }
        }
    }
}

// Package access allows the annotation processor to implement this declaration.
interface IncludeParserPatterns {
    @GeneratedPattern("[,;]")
    Regex tagSeparator();
}
