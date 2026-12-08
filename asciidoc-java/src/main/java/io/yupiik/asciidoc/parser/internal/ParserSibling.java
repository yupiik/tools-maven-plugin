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
package io.yupiik.asciidoc.parser.internal;

import io.yupiik.asciidoc.parser.inline.InlineProtection;
import io.yupiik.regex.api.GeneratedPattern;
import io.yupiik.regex.api.Regex;

import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.util.Optional.ofNullable;

/**
 * The parsing logic that the parser and its sub-parsers share, so each of them reads a line the same way: whether a
 * line is an attribute entry or the delimiter of a verbatim block, how an attribute entry changes the attributes, and
 * how the attribute references of a value are substituted. It keeps no state, only the parser attributes, so one
 * instance serves a parser and the sub-parsers it calls; the character scans stay in {@link TextScanner}. The methods
 * are instance methods so an extension can override a rule.
 */
public class ParserSibling {
    private static final Regex ATTRIBUTE_VALUE = ParserSiblingPatternsImpl.INSTANCE.attributeValue();

    private final Map<String, String> globalAttributes;
    private final TextScanner scanner;

    /**
     * @param globalAttributes the parser attributes, which resolve a reference the document does not set.
     * @param scanner          the character scans of the parser.
     */
    public ParserSibling(final Map<String, String> globalAttributes, final TextScanner scanner) {
        this.globalAttributes = globalAttributes;
        this.scanner = scanner;
    }

    // -- lines

    /**
     * @param line a line, blanks around it included.
     * @return whether its first character after the blanks is {@code :}, the cheap test that comes before the regex of
     * {@link #attributeEntry(String)}.
     */
    public boolean mayBeAttributeEntry(final String line) {
        return line.startsWith(":", scanner.skipBlanks(line, 0));
    }

    /**
     * @param line a line without blanks around it.
     * @return the attribute entry the line is, {@code :name:} or {@code :name: value}, with the groups {@code name} and
     * {@code value}, or {@code null} when the line is not one.
     */
    public Matcher attributeEntry(final String line) {
        if (!line.startsWith(":")) {
            return null;
        }
        // This supported return type is a JDK Matcher; keep that compatibility boundary native.
        final var matcher = LegacyPatterns.ATTRIBUTE_DEFINITION.matcher(line);
        return matcher.matches() ? matcher : null;
    }

    /**
     * As asciidoctor, a listing ({@code -}), literal ({@code .}) or passthrough ({@code +}) delimiter is its character
     * written four times or more, {@code -----} as well as {@code ----}, and only the same line closes the block, so a
     * {@code ----} line is content of a {@code -----} block; a fenced code delimiter is exactly {@code ```}. A run
     * longer than four characters opens a block only when a later line of the reader, the lines of the block that holds
     * it, closes it: alone, {@code -----} stays a thematic break, as in CommonMark.
     *
     * @param line   a line.
     * @param reader the reader of the block the line is in.
     * @param from   the index, in {@link Reader#getNextLines()}, of the line after it.
     * @return the delimiter of the listing, literal or passthrough block the line opens, as written ({@code ----},
     * {@code -----}, {@code ....}, {@code ++++}, ...) or {@code ```}, alone on the line with what {@link String#trim()}
     * or {@link String#strip()} removes ignored, else {@code null}; its first character tells the kind of block.
     */
    public String verbatimDelimiter(final String line, final Reader reader, final int from) {
        final var delimiter = verbatimDelimiter(line);
        if (delimiter == null || delimiter.length() <= 4) {
            return delimiter;
        }
        final var lines = reader.getNextLines();
        for (int i = from; i < lines.size(); i++) {
            if (isDelimiterLine(lines.get(i), delimiter)) {
                return delimiter;
            }
        }
        return null;
    }

    /**
     * @param line a line.
     * @return the delimiter the line would be, see {@link #verbatimDelimiter(String, Reader, int)}, without checking
     * that a later line closes a delimiter longer than four characters.
     */
    public String verbatimDelimiter(final String line) {
        final int start = trimmedStart(line);
        if (start == line.length()) {
            return null;
        }
        final char c = line.charAt(start);
        final var shortest = switch (c) {
            case '-' -> "----";
            case '.' -> "....";
            case '+' -> "++++";
            case '`' -> "```";
            default -> null;
        };
        if (shortest == null) {
            return null;
        }
        final int end = trimmedEnd(line, start);
        if (c == '`') {
            return end - start == shortest.length() && line.startsWith(shortest, start) ? shortest : null;
        }
        if (end - start < shortest.length() || scanner.runLength(line, start, c) < end - start) {
            return null;
        }
        return end - start == shortest.length() ? shortest : line.substring(start, end);
    }

    /**
     * @param line      a line.
     * @param delimiter a block delimiter.
     * @return whether the line, without what {@link String#trim()} or {@link String#strip()} removes around it, is the
     * delimiter; the line is not copied.
     */
    public boolean isDelimiterLine(final String line, final String delimiter) {
        final int start = trimmedStart(line);
        return trimmedEnd(line, start) - start == delimiter.length() && line.startsWith(delimiter, start);
    }

    // the index after the last character that neither String.trim() nor String.strip() removes, start being the first one
    protected int trimmedEnd(final String line, final int start) {
        int end = line.length();
        while (end > start && isTrimmed(line.charAt(end - 1))) {
            end--;
        }
        return end;
    }

    // the index of the first character that neither String.trim() nor String.strip() removes
    protected int trimmedStart(final String line) {
        int start = 0;
        while (start < line.length() && isTrimmed(line.charAt(start))) {
            start++;
        }
        return start;
    }

    // a character String.trim() (up to a space) or String.strip() (a white space) removes at an end of a line; the ASCII
    // white spaces are all up to a space, so only a character above ASCII asks Character.isWhitespace()
    protected boolean isTrimmed(final char c) {
        return c <= ' ' || (c > 127 && Character.isWhitespace(c));
    }

    // -- attributes

    /**
     * As asciidoctor, an attribute entry of the body unsets, offsets or sets the attribute, the references of its value
     * substituted before the assignment and unknown ones kept as is.
     *
     * @param entry      the entry, see {@link #attributeEntry(String)}.
     * @param attributes the attributes it changes.
     */
    public void applyAttributeEntry(final Matcher entry, final Map<String, String> attributes) {
        final var value = entry.groupCount() == 3 ? ofNullable(entry.group("value")).orElse("") : "";
        final var rawName = entry.group("name");
        final var unset = unsetAttributeName(rawName);
        if (unset != null) {
            attributes.remove(unset);
        } else if ("leveloffset".equals(rawName) && (value.startsWith("+") || value.startsWith("-")) && attributes.containsKey(rawName)) {
            try {
                attributes.put(rawName, Integer.toString(Integer.parseInt(attributes.get(rawName)) + Integer.parseInt(value)));
            } catch (final NumberFormatException nfe) {
                attributes.put(rawName, value);
            }
        } else {
            attributes.put(rawName, earlyAttributeReplacement(value, attributes));
        }
    }

    /**
     * @param rawName the name of an attribute entry.
     * @return as asciidoctor, the name without its bangs when the entry unsets the attribute, {@code :!name:},
     * {@code :name!:} or {@code :!name!:}, else {@code null}.
     */
    public String unsetAttributeName(final String rawName) {
        final int start = rawName.startsWith("!") ? 1 : 0;
        final int end = rawName.length() > start && rawName.endsWith("!") ? rawName.length() - 1 : rawName.length();
        return start == 0 && end == rawName.length() ? null : rawName.substring(start, end);
    }

    /**
     * @param value      a value.
     * @param attributes the attributes known at the value, then the parser ones.
     * @return the value with the references to known attributes substituted, see {@link #earlyAttributeReplacement(String, Function)}.
     */
    public String earlyAttributeReplacement(final String value, final Map<String, String> attributes) {
        return earlyAttributeReplacement(value, attributes::get);
    }

    /**
     * An escaped reference, {@code \{name}} or {@code {name\}}, is kept as it is: the inline parser writes it without
     * its backslash, as asciidoctor does.
     *
     * @param value      a value.
     * @param attributes the attributes known at the value, then the parser ones.
     * @return the value with the references to known attributes substituted.
     */
    public String earlyAttributeReplacement(final String value, final Function<String, String> attributes) {
        return replaceAttributes(value, attributes, true);
    }

    /** An explicit attributes stage receives only non-opaque source from its substitution plan. */
    public String substituteInlineAttributes(final String value, final Function<String, String> attributes) {
        return replaceAttributes(value, attributes, false);
    }

    private String replaceAttributes(final String value, final Function<String, String> attributes, final boolean protectPassthroughs) {
        if (!value.contains("{")) {
            return value;
        }
        final var matcher = ATTRIBUTE_VALUE.matcher(value);
        final var passthroughs = protectPassthroughs ? InlineProtection.attributeProtection(value, scanner) : null;
        StringBuilder out = null;
        int copied = 0;
        TextScanner.AttributeReference reference;
        int next = 0;
        while ((reference = scanner.nextAttributeReference(value, next)) != null) {
            next = reference.end();
            // Preserve the Matcher-based extension hook, but bound regex work to one complete candidate.
            if (!matcher.region(reference.start(), reference.end()).matches()) {
                continue;
            }
            if (passthroughs != null && passthroughs.get(matcher.start())) { // +{name}+, including inside code, stays literal
                continue;
            }
            final var escaped = escapedReference(value, matcher);
            if (escaped != null) {
                if (matcher.group("name").endsWith("\\")) { // {name\\} becomes \\{name}, the form the inline parser reads
                    if (out == null) {
                        out = new StringBuilder(value.length());
                    }
                    final int start = scanner.isEscaped(value, matcher.start()) ? matcher.start() - 1 : matcher.start();
                    out.append(value, copied, start).append("\\{").append(escaped).append('}');
                    copied = matcher.end();
                }
                continue;
            }
            final var key = matcher.group("name");
            final var replacement = attributes.apply(key);
            final var resolved = replacement == null ? globalAttributes.get(key) : replacement;
            if (resolved == null || resolved.contains('{' + key + '}')) { // ":a: ${a}", inlining it would create a new reference to evaluate, the lazy evaluation handles it
                continue;
            }
            if (out == null) {
                out = new StringBuilder(value.length());
            }
            out.append(value, copied, matcher.start()).append(resolved);
            copied = matcher.end();
        }
        return out == null ? value : out.append(value, copied, value.length()).toString();
    }

    /**
     * A block title, a block attribute line, a verbatim block and a code span get no attribute substitution later, so
     * an escaped reference is written {@code {name}} here.
     *
     * @param value a value.
     * @return the value with its escaped references written without their backslash.
     */
    public String unescapeAttributeReferences(final String value) {
        if (!value.contains("\\")) {
            return value;
        }
        final var matcher = ATTRIBUTE_VALUE.matcher(value);
        StringBuilder out = null;
        int copied = 0;
        TextScanner.AttributeReference reference;
        int next = 0;
        while ((reference = scanner.nextAttributeReference(value, next)) != null) {
            next = reference.end();
            // Preserve the Matcher-based extension hook, but bound regex work to one complete candidate.
            if (!matcher.region(reference.start(), reference.end()).matches()) {
                continue;
            }
            final var name = escapedReference(value, matcher);
            if (name != null) {
                if (out == null) {
                    out = new StringBuilder(value.length());
                }
                final int start = scanner.isEscaped(value, matcher.start()) ? matcher.start() - 1 : matcher.start();
                out.append(value, copied, start).append('{').append(name).append('}');
                copied = matcher.end();
            }
        }
        return out == null ? value : out.append(value, copied, value.length()).toString();
    }

    private String escapedReference(final String value, final io.yupiik.regex.api.Matcher matcher) {
        if (getClass() != ParserSibling.class) {
            // Do not bypass the existing virtual Matcher-based hook on custom siblings.
            final var legacy = LegacyPatterns.ATTRIBUTE_VALUE.matcher(value);
            legacy.region(matcher.regionStart(), matcher.regionEnd());
            if (!legacy.matches()) {
                throw new IllegalStateException("Attribute reference matcher disagreement");
            }
            return escapedReferenceName(value, legacy);
        }
        final var name = matcher.group("name");
        final boolean escapedStart = scanner.isEscaped(value, matcher.start());
        final boolean escapedEnd = name.endsWith("\\");
        if (!escapedStart && !escapedEnd) {
            return null;
        }
        final var plainName = escapedEnd ? name.substring(0, name.length() - 1) : name;
        return scanner.isAttributeReferenceName(plainName) ? plainName : null;
    }

    // as asciidoctor AttributeReferenceRx: (\\)?{name(\\)?} with a name made of word characters and '-', escaped by either backslash
    protected String escapedReferenceName(final String value, final Matcher matcher) {
        final var name = matcher.group("name");
        final boolean escapedStart = scanner.isEscaped(value, matcher.start());
        final boolean escapedEnd = name.endsWith("\\");
        if (!escapedStart && !escapedEnd) {
            return null;
        }
        final var plainName = escapedEnd ? name.substring(0, name.length() - 1) : name;
        return scanner.isAttributeReferenceName(plainName) ? plainName : null;
    }

    private static final class LegacyPatterns {
        private static final Pattern ATTRIBUTE_DEFINITION = Pattern.compile("^:(?<name>[^\\n\\t:]+):([ \\t]+(?<value>.+))?[ \\t]*$");
        private static final Pattern ATTRIBUTE_VALUE = Pattern.compile("\\{(?<name>[^ }]+)}");
    }
}

// Package access allows the annotation processor to implement this declaration.
interface ParserSiblingPatterns {
    @GeneratedPattern("\\{(?<name>[^ }]+)}")
    Regex attributeValue();
}
