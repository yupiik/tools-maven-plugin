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

import io.yupiik.asciidoc.model.Author;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Revision;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.attribute.HeaderAttributeEffects;
import io.yupiik.asciidoc.parser.engine.SourceStream;
import io.yupiik.asciidoc.parser.internal.IncludeConfiguration;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.preprocessor.ConditionalParser;
import io.yupiik.asciidoc.parser.preprocessor.IncludeParser;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.regex.api.GeneratedPattern;
import io.yupiik.regex.api.Regex;
import io.yupiik.regex.api.RegexFlags;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static java.util.Optional.of;
import static java.util.Optional.ofNullable;
import static java.util.stream.Collectors.joining;

/** Header grammar, author/revision precedence and attribute batches. */
public final class HeaderParser {
    private static final List<Author> NO_AUTHORS = List.of();
    private static final Revision NO_REVISION = new Revision("", "", "");
    private static final Header NO_HEADER = new Header("", List.of(), NO_REVISION, Map.of("authorcount", "0"));
    private static final Regex HEADER_MACRO = HeaderParser_PatternsImpl.INSTANCE.headerMacro();
    private static final Regex MAN_PAGE_TITLE = HeaderParser_PatternsImpl.INSTANCE.manPageTitle();
    private static final Regex AUTHOR_DELIMITER = HeaderParser_PatternsImpl.INSTANCE.authorDelimiter();
    private static final Regex AUTHOR_INFO = HeaderParser_PatternsImpl.INSTANCE.authorInfo();
    private static final Regex WHITESPACES = HeaderParser_PatternsImpl.INSTANCE.whitespaces();
    private static final Regex REVISION_INFO = HeaderParser_PatternsImpl.INSTANCE.revisionInfo();
    private static final Regex XML_TAG = HeaderParser_PatternsImpl.INSTANCE.xmlTag();

    // Package accessibility is required by the generated top-level implementation.
    interface Patterns {
        @GeneratedPattern("^[a-zA-Z0-9_+:.-]+::[^\\[]*\\[.*\\]\\s*$")
        Regex headerMacro();

        @GeneratedPattern("^(\\S[^()\\s]*)\\((\\d+)\\)$")
        Regex manPageTitle();

        @GeneratedPattern(";(?: |$)")
        Regex authorDelimiter();

        @GeneratedPattern(value = "^(?<first>\\w[\\w\\-'.]*)(?: +(?<second>\\w[\\w\\-'.]*))?(?: +(?<third>\\w[\\w\\-'.]*))?(?: +<(?<mail>[^>]+)>)?$",
                flags = RegexFlags.UNICODE_CHARACTER_CLASS)
        Regex authorInfo();

        @GeneratedPattern("\\s+")
        Regex whitespaces();

        @GeneratedPattern("^(?:[^\\d{]*(.*?),)? *(?!:)(.*?)(?: *(?!^),?: *(.*))?$")
        Regex revisionInfo();

        @GeneratedPattern("<[^>]+>")
        Regex xmlTag();
    }
    private static final List<String> PREPROCESSOR_MACROS = List.of("ifdef::", "ifndef::", "ifeval::", "endif::", "include::");
    private static final IncludeState ROOT_INCLUDE = new IncludeState(0, true);
    private final ParserSibling sibling;
    private final OptionsParser optionParser;
    private final ConditionalParser conditionals;
    private final IncludeConfiguration includes;
    private final IncludeParser includeParser;
    private final HeaderAttributeEffects effects;
    private final TextScanner scanner;
    public HeaderParser(final ParserSibling sibling,
            final OptionsParser options,
            final ConditionalParser conditionals,
            final IncludeConfiguration includes,
            final IncludeParser includeParser) {
        this(sibling, options, conditionals, includes, includeParser, new TextScanner(), Map.of(), message -> { });
    }

    public HeaderParser(final ParserSibling sibling, final OptionsParser options,
                        final ConditionalParser conditionals, final IncludeConfiguration includes,
                        final IncludeParser includeParser, final TextScanner scanner,
                        final Map<String, String> defaults, final Consumer<String> warning) {
        this.sibling = sibling;
        this.optionParser = options;
        this.conditionals = conditionals;
        this.includes = includes;
        this.includeParser = includeParser;
        this.scanner = scanner;
        this.effects = new HeaderAttributeEffects(scanner, defaults, warning);
    }

    public Header parseHeader(final Path enclosingElement, final Reader reader, final ContentResolver resolver) {
        final var preTitleOptions = new LinkedHashMap<String, String>();
        final var firstLine = readHeaderTitleLine(reader, preTitleOptions);
        if (firstLine == null) {
            reader.resetOffset();
            return NO_HEADER;
        }

        final String title;
        if (firstLine.startsWith("= ") || firstLine.startsWith("# ")) {
            title = firstLine.substring(2).strip();
        } else if (sibling.attributeEntry(firstLine) != null) {
            title = "";
            reader.rewind();
        } else {
            reader.resetOffset();
            return NO_HEADER;
        }
        final var attributes = AttributeEnvironment.copyOf(Map.of());
        var authors = NO_AUTHORS;
        var revision = NO_REVISION;
        if (!title.isEmpty()) {
            // attribute entries can precede the author line, in particular when it references one of them
            AttributeEnvironment.commit(attributes, readAttributes(enclosingElement, reader, resolver, ROOT_INCLUDE, attributes));

            final var authorLine = reader.nextLine();
            if (authorLine == null || authorLine.isBlank()) {
                // First empty line after title is the end of header
                return buildHeader(title, authors, revision, headerAttributes(attributes, preTitleOptions), attributes);
            }
            // as of asciidoctor any line which is not a preprocessor one is the author line, an empty line being
            // required to end the header, so a section or a list not preceded by an empty line is an author
            if (!reader.isComment(authorLine)) {
                if (sibling.attributeEntry(authorLine) == null && !isPreprocessorMacro(authorLine)) { // author line
                    authors = parseAuthorLine(authorLine, attributes);

                    final var revisionLine = reader.nextLine();
                    if (revisionLine == null || revisionLine.isBlank()) {
                        // First empty line after title is the end of header
                        return buildHeader(title, authors, revision, headerAttributes(attributes, preTitleOptions), attributes);
                    }
                    if (!reader.isComment(revisionLine)) {
                        if (sibling.attributeEntry(revisionLine) == null && !isPreprocessorMacro(revisionLine)) {
                            final var parsed = parseRevisionLine(revisionLine, attributes);
                            if (parsed == null) { // not a revision line, give it back to the body
                                reader.rewind();
                            } else {
                                revision = parsed;
                            }
                        } else {
                            reader.rewind();
                        }
                    }
                } else {
                    reader.rewind();
                }
            }
        }

        final var beforeAuthorLine = AttributeEnvironment.copyOf(attributes);
        AttributeEnvironment.commit(attributes, readAttributes(enclosingElement, reader, resolver, ROOT_INCLUDE, attributes));
        return buildHeader(title, authors, revision, headerAttributes(attributes, preTitleOptions), beforeAuthorLine);
    }

    private Map<String, String> headerAttributes(final Map<String, String> attributes, final Map<String, String> options) {
        final var merged = AttributeEnvironment.copyOf(attributes);
        options.forEach(merged::putIfAbsent);
        return merged;
    }

    private String readHeaderTitleLine(final Reader reader, final Map<String, String> preTitleOptions) {
        var line = reader.skipCommentsAndEmptyLines();
        while (line != null) {
            final var trimmed = line.trim();
            if (!scanner.isBlockMetadataCandidate(trimmed)) {
                break;
            }
            preTitleOptions.putAll(optionParser.parseBlockAttributes(trimmed));
            line = reader.skipCommentsAndEmptyLines();
        }
        return line;
    }

    private Header buildHeader(final String title, final List<Author> authorLineAuthors, final Revision revision,
                               final Map<String, String> attributes, final Map<String, String> beforeAuthorLine) {
        final var resolved = resolveAuthors(authorLineAuthors, attributes, beforeAuthorLine);
        final var merged = AttributeEnvironment.copyOf(attributes);
        mergeAuthorAttributes(authorLineAuthors, resolved, merged);
        // as asciidoctor, the title references the attributes of the whole header, also the ones defined after it
        final var substitutedTitle = sibling.earlyAttributeReplacement(title, merged);
        final var manPageMatcher = MAN_PAGE_TITLE.matcher(substitutedTitle);
        if (manPageMatcher.matches()) {
            merged.put("doctype", "manpage");
            merged.put("manname", manPageMatcher.group(1));
            merged.put("mansection", manPageMatcher.group(2));
        }
        return new Header(substitutedTitle, authorList(merged), revision, merged);
    }

    private List<Author> authorList(final Map<String, String> attributes) {
        return IntStream.rangeClosed(1, Integer.parseInt(attributes.getOrDefault("authorcount", "0")))
                .mapToObj(idx -> new Author(
                        attributes.getOrDefault(authorAttributeName("author", idx), ""),
                        attributes.getOrDefault(authorAttributeName("email", idx), ""),
                        attributes.get(authorAttributeName("firstname", idx)),
                        attributes.get(authorAttributeName("middlename", idx)),
                        attributes.get(authorAttributeName("lastname", idx)),
                        attributes.get(authorAttributeName("authorinitials", idx))))
                .toList();
    }

    private String authorAttributeName(final String name, final int idx) {
        return idx == 1 ? name : name + '_' + idx;
    }

    private void mergeAuthorAttributes(final List<Author> authorLineAuthors, final ResolvedAuthors resolved,
                                       final Map<String, String> attributes) {
        final var explicitInitials = attributes.containsKey("authorinitials");
        authorAttributes(authorLineAuthors).forEach(attributes::putIfAbsent);
        if (resolved.source() != AuthorSource.AUTHOR_LINE) {
            final var derived = authorAttributes(resolved.authors());
            if (resolved.source() == AuthorSource.AUTHOR_ATTRIBUTE && explicitInitials) {
                derived.remove("authorinitials");
            }
            attributes.putAll(derived);
            if (!attributes.containsKey("email") && attributes.containsKey("email_1")) {
                attributes.put("email", attributes.get("email_1"));
            }
        }
        attributes.put("authorcount", String.valueOf(resolved.authors().size())); // always deduced
    }

    private Map<String, String> authorAttributes(final List<Author> authors) {
        final var attributes = new LinkedHashMap<String, String>();
        if (authors.isEmpty()) {
            return attributes;
        }
        attributes.put("authors", authors.stream().map(Author::name).collect(joining(", ")));
        putAuthorAttributes(attributes, "", authors.get(0));
        if (authors.size() > 1) { // as of asciidoctor the indexed attributes are only set when there are multiple authors
            IntStream.range(0, authors.size()).forEach(idx -> putAuthorAttributes(attributes, "_" + (idx + 1), authors.get(idx)));
        }
        return attributes;
    }

    private void putAuthorAttributes(final Map<String, String> attributes, final String suffix, final Author author) {
        attributes.put("author" + suffix, author.name());
        if (!author.mail().isEmpty()) {
            attributes.put("email" + suffix, author.mail());
        }
        attributes.put("firstname" + suffix, author.firstname());
        if (author.middlename() != null) {
            attributes.put("middlename" + suffix, author.middlename());
        }
        if (author.lastname() != null) {
            attributes.put("lastname" + suffix, author.lastname());
        }
        attributes.put("authorinitials" + suffix, author.initials());
    }

    private ResolvedAuthors resolveAuthors(final List<Author> authorLineAuthors, final Map<String, String> attributes,
                                           final Map<String, String> beforeAuthorLine) {
        // as of the specification the author attribute entry only supports a single author
        final var author = attributes.get("author");
        if (author != null && !author.isBlank() && !author.equals(authorLineAuthors.isEmpty() ?
                null :
                beforeAuthorLine.getOrDefault("author", authorLineAuthors.get(0).name()))) {
            return new ResolvedAuthors(List.of(parseAuthorAttribute(author)), AuthorSource.AUTHOR_ATTRIBUTE);
        }
        // not in the specification but supported by asciidoctor to define multiple authors with attributes
        final var authors = attributes.get("authors");
        if (authors != null && !authors.isBlank() && !authors.equals(authorLineAuthors.isEmpty() ?
                null :
                beforeAuthorLine.getOrDefault("authors", joinAuthorNames(authorLineAuthors)))) {
            return new ResolvedAuthors(parseAuthorsAttribute(authors), AuthorSource.AUTHORS_ATTRIBUTE);
        }
        return indexedAuthorsFromAttributes(authorLineAuthors, attributes);
    }

    private ResolvedAuthors indexedAuthorsFromAttributes(final List<Author> authorLineAuthors, final Map<String, String> attributes) {
        // a single author on the author line does not set author_1 so it can't be completed with indexed attributes
        final var fromLine = authorLineAuthors.size() > 1 ? authorLineAuthors : List.<Author>of();
        final var authors = new ArrayList<Author>();
        boolean overridden = false;
        for (int i = 1; attributes.containsKey("author_" + i) || i <= fromLine.size(); i++) {
            final var lineAuthor = i <= fromLine.size() ? fromLine.get(i - 1) : null;
            final var author = attributes.get("author_" + i);
            if (author != null && !author.isBlank() && (lineAuthor == null || !author.strip().equals(lineAuthor.name()))) {
                authors.add(parseAuthorAttribute(author));
                overridden = true;
            } else if (lineAuthor != null) {
                authors.add(lineAuthor);
            }
        }
        return overridden ?
                new ResolvedAuthors(List.copyOf(authors), AuthorSource.INDEXED_ATTRIBUTES) :
                new ResolvedAuthors(authorLineAuthors, AuthorSource.AUTHOR_LINE);
    }

    private String joinAuthorNames(final List<Author> authors) {
        return authors.stream().map(Author::name).collect(joining(", "));
    }

    private boolean isBlockMacro(final String line) {
        return line.contains("::") && HEADER_MACRO.matcher(line).matches();
    }

    private boolean isPreprocessorMacro(final String line) {
        final var stripped = line.strip();
        return isBlockMacro(line) && !stripped.startsWith("include::[") && PREPROCESSOR_MACROS.stream().anyMatch(stripped::startsWith);
    }

    private List<Author> parseAuthorLine(final String authorLine, final Map<String, String> attributes) {
        final var entries = splitAuthors(authorLine);
        final var substituted = entries.stream().map(it -> sibling.earlyAttributeReplacement(it, attributes)).toList();
        return substituted.size() > 1 && !substituted.equals(entries) ?
                substituted.stream().map(this::parseAuthorAttribute).toList() :
                substituted.stream().map(this::parseAuthorLineEntry).toList();
    }

    private List<Author> parseAuthorsAttribute(final String authors) {
        return splitAuthors(authors).stream().map(this::parseAuthorAttribute).toList();
    }

    private List<String> splitAuthors(final String value) {
        return Stream.of(AUTHOR_DELIMITER.split(value))
                .filter(Predicate.not(String::isEmpty))
                .toList();
    }

    private Author parseAuthorLineEntry(final String author) {
        final var matcher = AUTHOR_INFO.matcher(author);
        if (matcher.matches()) {
            return newAuthor(Stream.of(matcher.group("first"), matcher.group("second"), matcher.group("third"))
                    .filter(Objects::nonNull).map(it -> it.replace('_', ' ')).toList(),
                    ofNullable(matcher.group("mail")).orElse(""));
        }
        final var name = squeezeWhitespaces(author).strip();
        return new Author(name, "", name, null, null, initials(name, null, null));
    }

    private Author parseAuthorAttribute(final String author) {
        if (author.indexOf('<') < 0) {
            return newAuthor(splitAuthorNames(author), "");
        }
        final var names = newAuthor(splitAuthorNames(XML_TAG.matcher(author).replaceAll("")), "");
        return new Author(
                author.replace('_', ' '), "",
                names.firstname(), names.middlename(), names.lastname(), names.initials());
    }

    private List<String> splitAuthorNames(final String name) {
        final var names = new ArrayList<>(List.of(WHITESPACES.split(name.stripLeading(), 3)));
        if (names.size() == 3) {
            names.set(2, squeezeWhitespaces(names.get(2)));
        }
        return names.stream().map(it -> it.replace('_', ' ')).toList();
    }

    private Author newAuthor(final List<String> names, final String mail) {
        final var firstname = names.isEmpty() ? "" : names.get(0);
        final var middlename = names.size() > 2 ? names.get(1) : null;
        final var lastname = names.size() > 2 ? names.get(2) : (names.size() > 1 ? names.get(1) : null);
        return new Author(String.join(" ", names), mail, firstname, middlename, lastname, initials(firstname, middlename, lastname));
    }

    private String initials(final String firstname, final String middlename, final String lastname) {
        return Stream.of(firstname, middlename, lastname)
                .filter(Objects::nonNull)
                .filter(Predicate.not(String::isEmpty))
                .map(it -> new String(Character.toChars(it.codePointAt(0))))
                .collect(joining());
    }

    private String squeezeWhitespaces(final String value) {
        return WHITESPACES.matcher(value).replaceAll(" ");
    }

    private Revision parseRevisionLine(final String revisionLine, final Map<String, String> attributes) {
        final var matcher = REVISION_INFO.matcher(revisionLine);
        if (!matcher.matches()) {
            return null;
        }
        final var rawNumber = matcher.group(1);
        final var rawDateOrNumber = matcher.group(2);
        final var rawRemark = matcher.group(3);

        var number = rawNumber == null ? "" : rawNumber.stripTrailing();
        var hasNumber = rawNumber != null;
        var date = "";
        final var dateOrNumber = rawDateOrNumber == null ? "" : rawDateOrNumber.strip();
        if (!dateOrNumber.isEmpty()) {
            if (!hasNumber && dateOrNumber.startsWith("v")) {
                number = dateOrNumber.substring(1);
                hasNumber = true;
            } else {
                date = dateOrNumber;
            }
        }
        final var remark = rawRemark == null ? "" : rawRemark.stripTrailing();

        if (hasNumber) {
            attributes.putIfAbsent("revnumber", number);
        }
        if (!date.isEmpty()) {
            attributes.putIfAbsent("revdate", date);
        }
        if (rawRemark != null) {
            attributes.putIfAbsent("revremark", remark);
        }
        return new Revision(number, date, remark);
    }

    private Map<String, String> readAttributes(final Path enclosingElement, final Reader reader, final ContentResolver resolver, final IncludeState includeState,
                                               final Map<String, String> knownAttributes) {
        // the batch starts from the known ones, so the directives of the header and of its includes test them too
        final var attributes = AttributeEnvironment.copyOf(knownAttributes);
        String line;
        while ((line = reader.nextLine()) != null) {
            if (line.isBlank()) { // end of the header, let the caller see it
                reader.rewind();
                break;
            }
            if (reader.isComment(line)) { // comments are ignored in the header
                if (reader.isCommentBlockDelimiter(line)) {
                    String comment;
                    while ((comment = reader.nextLine()) != null && !reader.isCommentBlockDelimiter(comment)) {
                        // skip the comment block
                    }
                }
                continue;
            }
            if (!(reader instanceof SourceStream.SourceReader)) {
                if (conditionals.recoverMissingTarget(line, reader) || conditionals.recoverUnmatchedEndif(line, reader)) {
                    continue;
                }
            }
            final var matcher = sibling.attributeEntry(line);
            if (matcher != null) {
                var value = matcher.groupCount() == 3 ? ofNullable(matcher.group("value")).orElse("").strip() : "";
                while (value.endsWith("\\")) {
                    value = effects.continueValue(value, reader.nextLine());
                }
                final var rawName = matcher.group("name");
                final var unset = sibling.unsetAttributeName(rawName);
                if (unset != null) {
                    attributes.remove(unset);
                } else {
                    attributes.put(rawName, effects.evaluate(value, attributes));
                }
            } else if (isBlockMacro(line)) {
                if (conditionals.isDirective(line) && !(reader instanceof SourceStream.SourceReader)) {
                    // the lines of the branch that holds are read next, they are header lines as any other, and either
                    // way the header does not end here
                    reader.rewind();
                    conditionals.evaluate(reader, 1, attributes);
                    continue;
                }
                // simplistic macro handling for the include since we still are in headers,
                // HEADER_MACRO guarantees the "::" and the trailing "[...]" so no need to guard the indexes
                final var stripped = line.strip();
                final int sep = stripped.indexOf("::");
                final int options = stripped.indexOf('[', sep);
                final var macro = new Macro(
                        stripped.substring(0, sep),
                        stripped.substring(sep + "::".length(), options),
                        Map.of(), false);
                if ("include".equals(macro.name()) && !macro.label().isEmpty() &&
                        includes.isIncludeExtension(macro.label(), attributes) && !(reader instanceof SourceStream.SourceReader)) {
                    // Expand source once, but use header assignment semantics, never the body grammar.
                    final var included = includeParser.sourceReader(new Reader(List.of(line), enclosingElement,
                            reader.getSourceListener()), resolver, includeState, attributes, null);
                    AttributeEnvironment.commit(attributes, readAttributes(enclosingElement, included, resolver,
                            includeState, attributes));
                    continue;
                }

                // not a preprocessor macro, as of asciidoctor it is a plain line of the header or of the body
                reader.rewind();
                break;
            } else { // not an attribute entry, up to the caller to handle it (author line, revision line or content)
                reader.rewind();
                break;
            }
        }
        return attributes;
    }
    private enum AuthorSource {
        AUTHOR_LINE, AUTHOR_ATTRIBUTE, AUTHORS_ATTRIBUTE, INDEXED_ATTRIBUTES
    }
    private record ResolvedAuthors(List<Author> authors, AuthorSource source) {
    }
}
