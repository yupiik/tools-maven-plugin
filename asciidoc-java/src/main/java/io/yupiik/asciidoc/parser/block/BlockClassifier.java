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

import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.table.TableCellReader;

/** Ordered, non-consuming block probes. A probe cannot mutate the cursor or pending metadata. */
public final class BlockClassifier {
    private final TextScanner scanner;
    private final ParserSibling sibling;

    public BlockClassifier(final TextScanner scanner, final ParserSibling sibling) {
        this.scanner = scanner;
        this.sibling = sibling;
    }

    public enum Kind {
        ATTRIBUTES, TITLE, LITERAL, EXAMPLE, MARKDOWN_HEADING, SECTION, CODE, OPEN,
        TABLE, MARKDOWN_TABLE, PASSTHROUGH, PAGE_BREAK, MARKDOWN_QUOTE, SIDEBAR,
        QUOTE, RULE, HARD_BREAK, PARAGRAPH
    }

    public record Probe(Kind kind, String stripped, String delimiter) {
    }

    public Probe probe(final String line, final ParsingContext context) {
        final var stripped = line.trim();
        final var languageFence = codeFence(line);
        final var delimiter = languageFence == null ? sibling.verbatimDelimiter(line, context.reader(), 0) : languageFence;
        final char fence = delimiter == null ? 0 : delimiter.charAt(0);
        final Kind kind;
        if (isAttributes(line, context.broad())) {
            kind = Kind.ATTRIBUTES;
        } else if (fence == '.') {
            kind = Kind.LITERAL;
        } else if (!context.skipTitle() && scanner.isBlockTitle(line)) {
            kind = Kind.TITLE;
        } else if (isCompoundDelimiter(stripped, '=')) {
            kind = Kind.EXAMPLE;
        } else if (!context.listItem() && isHeading(line, '#', context.broad())) {
            // Consume supported hash headings directly, retaining their closing-marker syntax.
            kind = Kind.SECTION;
        } else if (!context.listItem() && context.broad() && stripped.startsWith("#")) {
            kind = Kind.MARKDOWN_HEADING; // Retain BROAD's established over-depth recovery.
        } else if (!context.listItem() && (context.broad() ? stripped.startsWith("=") : isHeading(line, '=', false))) {
            // BROAD deliberately accepts missing separators and indentation; native headings do not.
            kind = Kind.SECTION;
        } else if (fence == '-' || fence == '`') {
            kind = Kind.CODE;
        } else if ("--".equals(stripped)) {
            kind = Kind.OPEN;
        } else if (stripped.startsWith("|===") ||
                context.reader() instanceof TableCellReader cell && cell.asciidoc() && stripped.startsWith("!===")) {
            kind = Kind.TABLE;
        } else if (context.broad() && stripped.startsWith("|") && !stripped.startsWith("|=")) {
            kind = Kind.MARKDOWN_TABLE;
        } else if (fence == '+') {
            kind = Kind.PASSTHROUGH;
        } else if ("<<<".equals(stripped)) {
            kind = Kind.PAGE_BREAK;
        } else if (line.startsWith(">") && stripped.startsWith("> ")) {
            // The quote reader consumes only column-one markers. Indented markers are paragraph text.
            kind = Kind.MARKDOWN_QUOTE;
        } else if (isCompoundDelimiter(stripped, '*')) {
            kind = Kind.SIDEBAR;
        } else if (isCompoundDelimiter(stripped, '_') || context.broad() && stripped.startsWith("____")) {
            kind = Kind.QUOTE;
        } else if (isRule(stripped)) {
            kind = Kind.RULE;
        } else {
            // Explicit hard breaks are consumed inside ParagraphParser, including its terminating blank.
            // They must not leave the block engine's old physical-line continuation state active.
            kind = Kind.PARAGRAPH;
        }
        return new Probe(kind, stripped, delimiter);
    }

    /** A backtick fence optionally carries one language token; only its run closes it. */
    public String codeFence(final String line) {
        final int width = scanner.runLength(line, 0, '`');
        if (width < 3) {
            return null;
        }
        final var language = line.substring(width).stripTrailing();
        if (scanner.holdsWhitespace(language) || language.contains("`")) {
            return null;
        }
        return line.substring(0, width);
    }

    private boolean isHeading(final String line, final char marker, final boolean broad) {
        final var value = broad ? line.strip() : line;
        final int level = scanner.runLength(value, 0, marker);
        return level > 0 && level <= 6 && level < value.length() && value.charAt(level) == ' ';
    }

    /** Broad syntax retains established malformed-quote recovery and indented metadata. */
    public boolean isAttributes(final String raw, final boolean broad) {
        final var line = broad ? raw.trim() : scanner.stripTrailingAscii(raw);
        if (!scanner.isBlockMetadataCandidate(line)) {
            return false;
        }
        if (scanner.isBlockAttributeLine(line)) {
            return true;
        }
        if (line.startsWith("[[")) {
            final var anchor = line.substring(2, line.length() - 2);
            final int comma = anchor.indexOf(',');
            return (broad || scanner.isAnchorId(comma < 0 ? anchor : anchor.substring(0, comma))) &&
                    !anchor.contains("[") && !anchor.contains("]");
        }
        return line.indexOf(']', 1) == line.length() - 1 && line.indexOf('[', 1) < 0;
    }

    public boolean isRule(final String line) {
        if (line.length() < 3) {
            return false;
        }
        final char marker = line.charAt(0);
        if (marker != '\'' && marker != '-' && marker != '*' && marker != '_') {
            return false;
        }
        if (marker != '\'' && line.contains(" ")) {
            // Spaced Markdown-style breaks have exactly three markers with equal gaps.
            final int last = line.length() - 1;
            if (last % 2 != 0 || line.charAt(last) != marker || line.charAt(last / 2) != marker) {
                return false;
            }
            for (int i = 1; i < last / 2; i++) {
                if (line.charAt(i) != ' ' || line.charAt(last - i) != ' ') {
                    return false;
                }
            }
            return true;
        }
        for (int i = 1; i < line.length(); i++) {
            if (line.charAt(i) != marker) {
                return false;
            }
        }
        return true;
    }

    /** Compound fences can nest by using a different run length; only an identical run closes them. */
    public boolean isCompoundDelimiter(final String line, final char marker) {
        if (line.length() < 4) {
            return false;
        }
        for (int i = 0; i < line.length(); i++) {
            if (line.charAt(i) != marker) {
                return false;
            }
        }
        return true;
    }

    public boolean isMarkdownSeparator(final String line) {
        if (line == null) {
            return false;
        }
        final var value = line.strip();
        if (value.length() < 3 || value.charAt(0) != '|') {
            return false;
        }
        int start = 1;
        for (int i = 1; i < value.length(); i++) {
            final char c = value.charAt(i);
            if (c == '|') {
                if (i == start) {
                    return false;
                }
                start = i + 1;
            } else if (c != ' ' && c != ':' && c != '-') {
                return false;
            }
        }
        return start == value.length();
    }
}
