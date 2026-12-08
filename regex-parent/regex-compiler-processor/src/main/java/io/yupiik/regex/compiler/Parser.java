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
package io.yupiik.regex.compiler;

import io.yupiik.regex.api.RegexFlags;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parses a pattern of the {@code java.util.regex.Pattern} syntax into an {@link Ast}.
 * <p>
 * The grammar is written from the documented semantics of the pattern language, not
 * derived from any implementation of it. Every construct which is not supported is
 * reported with the offset of the offending character, so a build failure points at the
 * exact place of the pattern.
 */
public final class Parser {
    private static final int MAX_CODE_POINT = Character.MAX_CODE_POINT;

    private final String pattern;
    private final int globalFlags;
    private final Deque<Integer> openGroups = new ArrayDeque<>();
    private final Map<String, Integer> namedGroups = new LinkedHashMap<>();

    private int index;
    private int groupCount;
    private int flags;

    /**
     * @param pattern     the pattern to parse.
     * @param flags       the flags of the pattern, see {@link RegexFlags}.
     */
    public Parser(final String pattern, final int flags) {
        this.pattern = pattern;
        this.globalFlags = (flags & RegexFlags.UNICODE_CHARACTER_CLASS.mask()) != 0
                ? flags | RegexFlags.UNICODE_CASE.mask()
                : flags;
        this.flags = globalFlags;
        if ((flags
                        & ~(RegexFlags.UNIX_LINES.mask()
                                | RegexFlags.CASE_INSENSITIVE.mask()
                                | RegexFlags.COMMENTS.mask()
                                | RegexFlags.MULTILINE.mask()
                                | RegexFlags.LITERAL.mask()
                                | RegexFlags.DOTALL.mask()
                                | RegexFlags.UNICODE_CASE.mask()
                                | RegexFlags.UNICODE_CHARACTER_CLASS.mask()))
                != 0) {
            throw error("Unknown pattern flags");
        }
    }

    /**
     * @param pattern the pattern to parse.
     * @param flags   the flags of the pattern.
     * @return the parsed syntax tree.
     * @throws PatternSyntaxException if the pattern is invalid or uses an unsupported construct.
     */
    public static ParseResult parse(final String pattern, final int flags) {
        final var parser = new Parser(pattern, flags);
        final Ast ast;
        if ((flags & RegexFlags.LITERAL.mask()) != 0) {
            final var nodes = new ArrayList<Ast>();
            pattern.codePoints().forEach(codePoint -> nodes.add(parser.literal(codePoint)));
            parser.index = pattern.length();
            ast = nodes.size() == 1 ? nodes.get(0) : new Ast.Sequence(List.copyOf(nodes));
        } else {
            ast = parser.parseAlternation();
        }
        if (parser.index < pattern.length()) {
            throw parser.error("Unmatched closing ')' or unexpected character '" + pattern.charAt(parser.index) + "'");
        }
        return new ParseResult(ast, parser.groupCount, Map.copyOf(parser.namedGroups));
    }

    /**
     * The outcome of a parse.
     *
     * @param ast        the syntax tree.
     * @param groupCount the number of capturing groups.
     * @param namedGroups the named capturing groups, name to index.
     */
    public record ParseResult(Ast ast, int groupCount, Map<String, Integer> namedGroups) {}

    /**
     * Signals an invalid or unsupported pattern.
     */
    public static final class PatternSyntaxException extends RuntimeException {
        private final String pattern;
        private final int index;

        private PatternSyntaxException(final String message, final String pattern, final int index) {
            super(message);
            this.pattern = pattern;
            this.index = index;
        }

        /**
         * @return the offending pattern.
         */
        public String pattern() {
            return pattern;
        }

        /**
         * @return the offset of the offending character, {@code -1} if unknown.
         */
        public int index() {
            return index;
        }

        /**
         * @return a message with the offset of the offending character and the pattern.
         */
        public String detailedMessage() {
            final var out = new StringBuilder();
            out.append(getMessage());
            if (index >= 0) {
                out.append(" near index ")
                        .append(index)
                        .append(System.lineSeparator())
                        .append(pattern)
                        .append(System.lineSeparator());
                for (var i = 0; i < index; i++) {
                    out.append(' ');
                }
                out.append('^');
            }
            return out.toString();
        }
    }

    private Ast parseAlternation() {
        final var alternatives = new ArrayList<Ast>();
        alternatives.add(parseSequence());
        while (index < pattern.length() && pattern.charAt(index) == '|') {
            index++;
            alternatives.add(parseSequence());
        }
        return alternatives.size() == 1 ? alternatives.get(0) : new Ast.Alternation(List.copyOf(alternatives));
    }

    private Ast parseSequence() {
        final var nodes = new ArrayList<Ast>();
        while (index < pattern.length()) {
            final var current = pattern.charAt(index);
            if (current == '|' || current == ')') {
                break;
            }
            if (skipComments()) {
                continue;
            }
            if (isFlagGroup()) {
                parseGroup();
                continue;
            }
            // Quoting preserves atom boundaries: only the last quoted code point repeats.
            if (pattern.startsWith("\\Q", index)) {
                index += 2;
                final var quoted = parseQuoted();
                if (quoted instanceof Ast.Sequence sequence) {
                    nodes.addAll(sequence.nodes());
                    if (!sequence.nodes().isEmpty()) {
                        final var last = nodes.remove(nodes.size() - 1);
                        nodes.add(parseQuantifier(last));
                    }
                } else {
                    nodes.add(parseQuantifier(quoted));
                }
                continue;
            }
            final var node = parseAtom();
            if (node != null) {
                nodes.add(parseQuantifier(node));
            }
        }
        if (nodes.isEmpty()) {
            return Ast.EMPTY;
        }
        return nodes.size() == 1 ? nodes.get(0) : new Ast.Sequence(List.copyOf(nodes));
    }

    private Ast parseAtom() {
        final var current = pattern.charAt(index);
        switch (current) {
            case '(':
                return parseGroup();
            case '[':
                return parseCharClass();
            case '\\':
                return parseEscape();
            case '.':
                index++;
                return new Ast.Dot(
                        (flags & RegexFlags.DOTALL.mask()) != 0, (flags & RegexFlags.UNIX_LINES.mask()) != 0);
            case '^':
                index++;
                return new Ast.Anchor(Ast.AnchorKind.CARET, flags);
            case '$':
                index++;
                return new Ast.Anchor(Ast.AnchorKind.DOLLAR, flags);
            case '*':
            case '+':
            case '?':
                throw error("Dangling meta character '" + current + "'");
            case '{':
                throw error("Illegal repetition");
            default:
                final var codePoint = pattern.codePointAt(index);
                index += Character.charCount(codePoint);
                return literal(codePoint);
        }
    }

    private Ast literal(final int codePoint) {
        final var ignoreCase = (flags & RegexFlags.CASE_INSENSITIVE.mask()) != 0;
        final var unicodeCase = (flags & RegexFlags.UNICODE_CASE.mask()) != 0;
        return new Ast.Literal(codePoint, ignoreCase, unicodeCase);
    }

    private Ast parseQuantifier(final Ast node) {
        skipComments();
        if (index >= pattern.length()) {
            return node;
        }
        final var quantifier = tryParseQuantifierAt(index);
        if (quantifier == null) {
            if (pattern.charAt(index) == '{') {
                throw error("Illegal repetition");
            }
            return node;
        }
        final var saved = index;
        index = quantifier.end;
        if (quantifier.min > quantifier.max) {
            index = saved;
            throw error("Illegal repetition range {" + quantifier.min + "," + quantifier.max + "}");
        }
        skipComments();
        var kind = Ast.QuantifierKind.GREEDY;
        if (index < pattern.length()) {
            final var next = pattern.charAt(index);
            if (next == '?') {
                kind = Ast.QuantifierKind.RELUCTANT;
                index++;
            } else if (next == '+') {
                kind = Ast.QuantifierKind.POSSESSIVE;
                index++;
            }
        }
        skipComments();
        if (index < pattern.length()) {
            final var next = pattern.charAt(index);
            if (next == '*' || next == '+' || next == '?') {
                throw error("Dangling meta character '" + next + "'");
            }
        }
        if (!node.consuming() && quantifier.min > 1) {
            // repeating an assertion is harmless but the generated code must not loop
            return node;
        }
        return new Ast.Quantifier(node, quantifier.min, quantifier.max, kind, quantifier.openEnded);
    }

    private record QuantifierAt(int min, int max, int end, boolean openEnded) {}

    private QuantifierAt tryParseQuantifierAt(final int from) {
        if (from >= pattern.length()) {
            return null;
        }
        final var current = pattern.charAt(from);
        if (current == '*') {
            return new QuantifierAt(0, Integer.MAX_VALUE, from + 1, true);
        }
        if (current == '+') {
            return new QuantifierAt(1, Integer.MAX_VALUE, from + 1, true);
        }
        if (current == '?') {
            return new QuantifierAt(0, 1, from + 1, false);
        }
        if (current != '{') {
            return null;
        }
        var cursor = from + 1;
        // Only the first lower-bound digit is raw, even in COMMENTS mode.
        if (cursor >= pattern.length() || !isDecimal(pattern.charAt(cursor))) {
            return null;
        }
        final var digits = new StringBuilder();
        while (cursor < pattern.length() && isDecimal(pattern.charAt(cursor))) {
            digits.append(pattern.charAt(cursor));
            cursor = skipCommentsFrom(cursor + 1);
        }
        final var min = parseNumber(digits.toString());
        var max = min;
        var openEnded = false;
        if (cursor < pattern.length() && pattern.charAt(cursor) == ',') {
            cursor = skipCommentsFrom(cursor + 1);
            digits.setLength(0);
            while (cursor < pattern.length() && isDecimal(pattern.charAt(cursor))) {
                digits.append(pattern.charAt(cursor));
                cursor = skipCommentsFrom(cursor + 1);
            }
            openEnded = digits.isEmpty();
            max = openEnded ? Integer.MAX_VALUE : parseNumber(digits.toString());
        }
        if (cursor >= pattern.length() || pattern.charAt(cursor) != '}') {
            return null;
        }
        return new QuantifierAt(min, max, cursor + 1, openEnded);
    }

    private static boolean isDecimal(final char value) {
        return value >= '0' && value <= '9';
    }

    private int parseNumber(final String digits) {
        try {
            return Integer.parseInt(digits);
        } catch (final NumberFormatException e) {
            throw error("Illegal repetition, number too large");
        }
    }

    private Ast parseGroup() {
        index++; // (
        if (index < pattern.length() && pattern.charAt(index) == '?') {
            index++;
            if (index >= pattern.length()) {
                throw error("Unclosed group");
            }
            final var kind = pattern.charAt(index);
            switch (kind) {
                case ':':
                    index++;
                    return new Ast.Group(Ast.GroupKind.NON_CAPTURING, -1, null, parseGroupBody());
                case '=':
                    index++;
                    return new Ast.Lookaround(Ast.LookaroundKind.AHEAD, false, parseGroupBody());
                case '!':
                    index++;
                    return new Ast.Lookaround(Ast.LookaroundKind.AHEAD, true, parseGroupBody());
                case '>':
                    index++;
                    return new Ast.Group(Ast.GroupKind.ATOMIC, -1, null, parseGroupBody());
                case '<':
                    index++;
                    if (index < pattern.length() && pattern.charAt(index) == '=') {
                        index++;
                        return parseLookbehind(false);
                    }
                    if (index < pattern.length() && pattern.charAt(index) == '!') {
                        index++;
                        return parseLookbehind(true);
                    }
                    return parseNamedGroup();
                case '#':
                    throw error("Comments are not supported, remove the comment group");
                default:
                    return parseInlineFlags();
            }
        }
        return new Ast.Group(Ast.GroupKind.CAPTURING, ++groupCount, null, parseGroupBody());
    }

    private Ast parseLookbehind(final boolean negative) {
        // JDK candidate stepping is selected by raw supplementary characters or
        // unpaired surrogates in the remaining pattern, not by property semantics.
        final var codePointOffsets = pattern.substring(index).chars().anyMatch(c -> Character.isSurrogate((char) c));
        return new Ast.Lookaround(Ast.LookaroundKind.BEHIND, negative, parseGroupBody(), codePointOffsets);
    }

    private Ast parseNamedGroup() {
        final var name = readGroupName();
        final var group = ++groupCount;
        if (namedGroups.putIfAbsent(name, group) != null) {
            throw error("Named capturing group <" + name + "> is already defined");
        }
        return new Ast.Group(Ast.GroupKind.CAPTURING, group, name, parseGroupBody());
    }

    private String readGroupName() {
        final var name = new StringBuilder();
        while (index < pattern.length()) {
            skipComments();
            if (index >= pattern.length()) {
                break;
            }
            final var current = pattern.charAt(index);
            if (current == '>') {
                if (name.length() == 0) {
                    throw error("Empty group name");
                }
                index++;
                return name.toString();
            }
            if (!isAsciiLetter(current) && (name.length() == 0 || current < '0' || current > '9')) {
                throw error(
                        "Named group name must start with an ASCII letter and contain only ASCII letters and digits");
            }
            name.append(current);
            index++;
        }
        throw error("Unclosed group name");
    }

    private Ast parseGroupBody() {
        openGroups.push(flags);
        final var body = parseAlternation();
        if (index >= pattern.length() || pattern.charAt(index) != ')') {
            throw error("Unclosed group");
        }
        index++; // )
        flags = openGroups.isEmpty() ? globalFlags : openGroups.pop();
        return body;
    }

    private Ast parseInlineFlags() {
        final var start = index;
        var local = flags;
        var removing = false;
        while (index < pattern.length()) {
            final var current = pattern.charAt(index);
            if (current == '-') {
                removing = true;
                index++;
                continue;
            }
            final var flag = flagOf(current);
            if (flag == 0) {
                break;
            }
            final var affected =
                    flag == RegexFlags.UNICODE_CHARACTER_CLASS.mask() ? flag | RegexFlags.UNICODE_CASE.mask() : flag;
            local = removing ? local & ~affected : local | affected;
            index++;
        }
        if (index == start) {
            throw error("Unknown inline flag");
        }
        if (index < pattern.length() && pattern.charAt(index) == ')') {
            index++;
            flags = local;
            return null;
        }
        if (index < pattern.length() && pattern.charAt(index) == ':') {
            index++;
            final var saved = flags;
            flags = local;
            final var body = parseGroupBody();
            flags = saved;
            return new Ast.Group(Ast.GroupKind.NON_CAPTURING, -1, null, body);
        }
        throw error("Unknown inline flag construct");
    }

    private static int flagOf(final char flag) {
        return switch (flag) {
            case 'i' -> RegexFlags.CASE_INSENSITIVE.mask();
            case 'd' -> RegexFlags.UNIX_LINES.mask();
            case 'x' -> RegexFlags.COMMENTS.mask();
            case 'm' -> RegexFlags.MULTILINE.mask();
            case 's' -> RegexFlags.DOTALL.mask();
            case 'u' -> RegexFlags.UNICODE_CASE.mask();
            case 'U' -> RegexFlags.UNICODE_CHARACTER_CLASS.mask();
            default -> 0;
        };
    }

    private boolean isFlagGroup() {
        if (index + 2 >= pattern.length() || pattern.charAt(index) != '(' || pattern.charAt(index + 1) != '?') {
            return false;
        }
        for (var i = index + 2; i < pattern.length(); i++) {
            final var current = pattern.charAt(i);
            if (current == ')') {
                return i > index + 2;
            }
            if (current == ':') {
                return false;
            }
            if (current != '-' && flagOf(current) == 0) {
                return false;
            }
        }
        return false;
    }

    /**
     * Skips the whitespace and the {@code #} comments of the {@code COMMENTS} mode.
     *
     * @return {@code true} if something was skipped.
     */
    private boolean skipComments() {
        final var previous = index;
        index = skipCommentsFrom(index);
        return previous != index;
    }

    private int skipCommentsFrom(final int from) {
        if ((flags & RegexFlags.COMMENTS.mask()) == 0) {
            return from;
        }
        var cursor = from;
        while (cursor < pattern.length()) {
            final var current = pattern.charAt(cursor);
            if (current == '#') {
                while (cursor < pattern.length() && !commentTerminator(pattern.charAt(cursor))) {
                    cursor++;
                }
            } else if (current == ' ' || current >= '\t' && current <= '\r') {
                cursor++;
            } else {
                break;
            }
        }
        return cursor;
    }

    private boolean commentTerminator(final char value) {
        return value == '\n' || (flags & RegexFlags.UNIX_LINES.mask()) == 0
                && (value == '\r' || value == 0x85 || value == 0x2028 || value == 0x2029);
    }

    private Ast.CharClass parseCharClass() {
        index++; // [
        skipComments();
        var negated = false;
        if (index < pattern.length() && pattern.charAt(index) == '^') {
            negated = true;
            index++;
        }
        final var elements = new ArrayList<Ast.ClassElement>();
        final var operands = new ArrayList<Ast.CharClass>();
        var first = true;
        while (index < pattern.length()) {
            skipComments();
            if (index >= pattern.length()) {
                break;
            }
            if (pattern.charAt(index) == ']' && !first) {
                index++;
                if (operands.isEmpty()) {
                    return charClass(elements, negated);
                }
                operands.add(charClass(elements, false));
                return charClass(List.of(new Ast.ClassElement.Intersection(List.copyOf(operands))), negated);
            }
            if (pattern.startsWith("&&", index)) {
                if (elements.isEmpty()) {
                    throw error("Missing character class intersection operand");
                }
                operands.add(charClass(elements, false));
                elements.clear();
                index += 2;
                first = false;
                continue;
            }
            first = false;
            if (pattern.startsWith("\\Q", index)) {
                index += 2;
                while (index < pattern.length() && !pattern.startsWith("\\E", index)) {
                    final var cp = pattern.codePointAt(index);
                    index += Character.charCount(cp);
                    final var single = new Ast.ClassElement.Single(cp);
                    if (pattern.startsWith("\\E", index)) {
                        index += 2;
                        elements.add(parseClassRange(single));
                        break;
                    }
                    elements.add(single);
                }
                if (pattern.startsWith("\\E", index)) {
                    index += 2;
                }
            } else {
                elements.add(parseClassElement());
            }
        }
        throw error("Unclosed character class");
    }

    private Ast.CharClass charClass(final List<Ast.ClassElement> elements, final boolean negated) {
        return new Ast.CharClass(
                List.copyOf(elements),
                negated,
                (flags & RegexFlags.CASE_INSENSITIVE.mask()) != 0,
                (flags & RegexFlags.UNICODE_CASE.mask()) != 0,
                (flags & RegexFlags.UNICODE_CHARACTER_CLASS.mask()) != 0);
    }

    private Ast.ClassElement parseClassElement() {
        return parseClassRange(parseClassAtom());
    }

    private Ast.ClassElement parseClassRange(final Ast.ClassElement start) {
        if (start == null) {
            return null;
        }
        skipComments();
        if (start instanceof Ast.ClassElement.Single single
                && index < pattern.length()
                && pattern.charAt(index) == '-') {
            final var previous = index;
            index++;
            skipComments();
            if (index >= pattern.length() || pattern.charAt(index) == ']' || pattern.startsWith("&&", index)) {
                index = previous;
                return start;
            }
            final var end = parseClassAtom();
            if (!(end instanceof Ast.ClassElement.Single last)) {
                throw error("Illegal character range");
            }
            if (last.codePoint() < single.codePoint()) {
                index = previous;
                throw error("Illegal character range");
            }
            return new Ast.ClassElement.Range(single.codePoint(), last.codePoint());
        }
        return start;
    }

    private Ast.ClassElement parseClassAtom() {
        if (index >= pattern.length()) {
            return null;
        }
        final var current = pattern.charAt(index);
        if (current == '[') {
            return new Ast.ClassElement.Nested(parseCharClass());
        }
        if (current != '\\') {
            final var codePoint = pattern.codePointAt(index);
            index += Character.charCount(codePoint);
            return new Ast.ClassElement.Single(codePoint);
        }
        index++; // backslash
        if (index >= pattern.length()) {
            throw error("Unexpected end of pattern after a backslash");
        }
        final var escaped = pattern.charAt(index);
        if (escaped == 'p' || escaped == 'P') {
            index++;
            return new Ast.ClassElement.Property(readPropertyName(), escaped == 'P');
        }
        final var unicode = (flags & RegexFlags.UNICODE_CHARACTER_CLASS.mask()) != 0;
        switch (escaped) {
            case 'd', 'D', 'w', 'W', 's', 'S', 'h', 'H', 'v', 'V' -> {
                index++;
                return new Ast.ClassElement.Predefined(String.valueOf(escaped), unicode);
            }
            default -> {
                final var codePoint = parseEscapeCodePoint();
                return new Ast.ClassElement.Single(codePoint);
            }
        }
    }

    private Ast parseEscape() {
        index++; // backslash
        if (index >= pattern.length()) {
            throw error("Unexpected end of pattern after a backslash");
        }
        final var current = pattern.charAt(index);
        if (current == 'Q') {
            index++;
            return parseQuoted();
        }
        if (current == 'E') {
            throw error("Illegal/unsupported escape sequence");
        }
        if (current == 'p' || current == 'P') {
            index++;
            return new Ast.CharClass(
                    List.of(new Ast.ClassElement.Property(readPropertyName(), current == 'P')),
                    false,
                    (flags & RegexFlags.CASE_INSENSITIVE.mask()) != 0,
                    (flags & RegexFlags.UNICODE_CASE.mask()) != 0,
                    (flags & RegexFlags.UNICODE_CHARACTER_CLASS.mask()) != 0);
        }
        if (current == 'A') {
            index++;
            return new Ast.Anchor(Ast.AnchorKind.BEGIN_INPUT, flags);
        }
        if (current == 'z') {
            index++;
            return new Ast.Anchor(Ast.AnchorKind.END_INPUT, flags);
        }
        if (current == 'Z') {
            index++;
            return new Ast.Anchor(Ast.AnchorKind.END_INPUT_OR_LINE, flags);
        }
        if (current == 'G') {
            index++;
            return new Ast.Anchor(Ast.AnchorKind.END_OF_PREVIOUS_MATCH, flags);
        }
        if (current == 'b') {
            index++;
            skipComments();
            if (pattern.startsWith("{g", index)) {
                index += 2;
                skipComments();
                if (index >= pattern.length() || pattern.charAt(index) != '}') {
                    throw error("Illegal grapheme boundary escape sequence");
                }
                index++;
                return new Ast.Anchor(Ast.AnchorKind.GRAPHEME_BOUNDARY, flags);
            }
            return new Ast.Anchor(Ast.AnchorKind.WORD_BOUNDARY, flags);
        }
        if (current == 'B') {
            index++;
            return new Ast.Anchor(Ast.AnchorKind.NON_WORD_BOUNDARY, flags);
        }
        if (current == 'k') {
            index++;
            return parseNamedBackReference();
        }
        if (current >= '1' && current <= '9') {
            return parseBackReference();
        }
        if (current == 'R') {
            index++;
            return new Ast.LineBreak();
        }
        if (current == 'X') {
            index++;
            return new Ast.Grapheme();
        }
        if (current == 'x' || current == 'u' || current == 'c' || current == '0') {
            return literal(parseEscapeCodePoint());
        }
        final var unicode = (flags & RegexFlags.UNICODE_CHARACTER_CLASS.mask()) != 0;
        switch (current) {
            case 'd', 'D', 'w', 'W', 's', 'S', 'h', 'H', 'v', 'V':
                index++;
                return new Ast.CharClass(
                        List.of(new Ast.ClassElement.Predefined(String.valueOf(current), unicode)),
                        false,
                        (flags & RegexFlags.CASE_INSENSITIVE.mask()) != 0,
                        (flags & RegexFlags.UNICODE_CASE.mask()) != 0,
                        unicode);
            default:
                return literal(parseEscapeCodePoint());
        }
    }

    private Ast parseQuoted() {
        final var nodes = new ArrayList<Ast>();
        while (index < pattern.length() && !pattern.startsWith("\\E", index)) {
            final var codePoint = pattern.codePointAt(index);
            index += Character.charCount(codePoint);
            nodes.add(literal(codePoint));
        }
        if (index < pattern.length()) {
            index += 2;
        }
        if (nodes.isEmpty()) {
            return Ast.EMPTY;
        }
        return nodes.size() == 1 ? nodes.get(0) : new Ast.Sequence(List.copyOf(nodes));
    }

    private Ast parseBackReference() {
        var reference = pattern.charAt(index++) - '0';
        // The first digit is always a reference, even to a group defined later or
        // never defined. Further digits use the group count at this source position,
        // not the final count. The emitted index is interpreted against the final tree.
        skipComments();
        while (index < pattern.length() && pattern.charAt(index) >= '0' && pattern.charAt(index) <= '9') {
            final var candidate = reference * 10L + pattern.charAt(index) - '0';
            if (candidate > groupCount) {
                break;
            }
            reference = (int) candidate;
            index++;
            skipComments();
        }
        return new Ast.BackReference(
                reference,
                null,
                (flags & RegexFlags.CASE_INSENSITIVE.mask()) != 0,
                (flags & RegexFlags.UNICODE_CASE.mask()) != 0);
    }

    private Ast parseNamedBackReference() {
        skipComments();
        if (index >= pattern.length() || pattern.charAt(index) != '<') {
            throw error("Named back reference must be \\k<name>");
        }
        index++;
        final var name = readGroupName();
        if (!namedGroups.containsKey(name)) {
            throw error("Named back reference <" + name + "> refers to a non-existent group");
        }
        return new Ast.BackReference(
                -1,
                name,
                (flags & RegexFlags.CASE_INSENSITIVE.mask()) != 0,
                (flags & RegexFlags.UNICODE_CASE.mask()) != 0);
    }

    private String readPropertyName() {
        if (index >= pattern.length()) {
            throw error("Unclosed character property");
        }
        final var current = pattern.charAt(index);
        if (current == '{') {
            index++;
            final var start = index;
            while (index < pattern.length() && pattern.charAt(index) != '}') {
                index++;
            }
            if (index >= pattern.length()) {
                throw error("Unclosed character property");
            }
            final var name = pattern.substring(start, index);
            index++;
            if (name.isEmpty()) {
                throw error("Empty character property name");
            }
            return name;
        }
        if (Character.isLetter(current)) {
            index++;
            return String.valueOf(current);
        }
        throw error("Illegal character property name");
    }

    private int parseEscapeCodePoint() {
        final var current = pattern.charAt(index);
        switch (current) {
            case 't':
                index++;
                return '\t';
            case 'n':
                index++;
                return '\n';
            case 'r':
                index++;
                return '\r';
            case 'f':
                index++;
                return '\f';
            case 'a':
                index++;
                return 0x07;
            case 'e':
                index++;
                return 0x1B;
            case 'x':
                return parseHex();
            case 'u':
                return parseUnicode();
            case 'c':
                return parseControl();
            case '0':
                return parseOctal();
            case 'N':
                return parseNamedCharacter();
            default:
                if (isAsciiLetter(current) || (current >= '0' && current <= '9')) {
                    throw error("Illegal/unsupported escape sequence: \\" + current);
                }
                final var codePoint = pattern.codePointAt(index);
                index += Character.charCount(codePoint);
                return codePoint;
        }
    }

    private int parseNamedCharacter() {
        index++; // N
        skipComments();
        if (index >= pattern.length() || pattern.charAt(index) != '{') {
            throw error("Named character escape must be \\N{CHARACTER NAME}");
        }
        final var start = ++index;
        while (index < pattern.length() && pattern.charAt(index) != '}') {
            index++;
        }
        if (index >= pattern.length()) {
            throw error("Unclosed named character escape");
        }
        final var name = pattern.substring(start, index++);
        try {
            return Character.codePointOf(name);
        } catch (final IllegalArgumentException e) {
            throw error("Unknown character name [" + name + "]");
        }
    }

    private static boolean isAsciiLetter(final char candidate) {
        return (candidate >= 'a' && candidate <= 'z') || (candidate >= 'A' && candidate <= 'Z');
    }

    private int parseHex() {
        index++; // x
        skipComments();
        if (index < pattern.length() && pattern.charAt(index) == '{') {
            index++;
            skipComments();
            var value = 0;
            var digits = 0;
            while (index < pattern.length() && isHex(pattern.charAt(index))) {
                value = value * 16 + Character.digit(pattern.charAt(index), 16);
                checkCodePoint(value);
                digits++;
                index++;
                skipComments();
            }
            if (digits == 0 || index >= pattern.length() || pattern.charAt(index) != '}') {
                throw error("Illegal hexadecimal escape");
            }
            index++;
            return value;
        }
        return parseFixedHex(2);
    }

    private int parseUnicode() {
        index++; // u
        final var value = parseFixedHex(4);
        final var saved = index;
        skipComments();
        if (Character.isHighSurrogate((char) value) && pattern.startsWith("\\u", index)) {
            index += 2;
            final var low = parseFixedHex(4);
            if (Character.isLowSurrogate((char) low)) {
                return Character.toCodePoint((char) value, (char) low);
            }
        }
        index = saved;
        return value;
    }

    private int parseFixedHex(final int digits) {
        var value = 0;
        for (var i = 0; i < digits; i++) {
            skipComments();
            if (index >= pattern.length() || !isHex(pattern.charAt(index))) {
                throw error(digits == 4 ? "Illegal Unicode escape sequence" : "Illegal hexadecimal escape sequence");
            }
            value = value * 16 + Character.digit(pattern.charAt(index++), 16);
        }
        return value;
    }

    private int parseControl() {
        index++; // c
        if (index >= pattern.length()) {
            throw error("Illegal control escape sequence");
        }
        final var value = pattern.charAt(index) ^ 64;
        index++;
        return value;
    }

    private int parseOctal() {
        index++; // the leading zero identifies an octal escape
        final var start = index;
        if (index >= pattern.length() || pattern.charAt(index) < '0' || pattern.charAt(index) > '7') {
            throw error("Illegal octal escape sequence");
        }
        final var maxDigits = pattern.charAt(index) <= '3' ? 3 : 2;
        while (index - start < maxDigits
                && index < pattern.length()
                && pattern.charAt(index) >= '0'
                && pattern.charAt(index) <= '7') {
            index++;
        }
        return parseRadix(start, index, 8);
    }

    private int parseRadix(final int from, final int to, final int radix) {
        try {
            return Integer.parseInt(pattern.substring(from, to), radix);
        } catch (final NumberFormatException e) {
            throw error("Illegal escape sequence");
        }
    }

    private static boolean isHex(final char candidate) {
        return (candidate >= '0' && candidate <= '9')
                || (candidate >= 'a' && candidate <= 'f')
                || (candidate >= 'A' && candidate <= 'F');
    }

    private void checkCodePoint(final int codePoint) {
        if (codePoint < 0 || codePoint > MAX_CODE_POINT) {
            throw error("Illegal code point: " + codePoint);
        }
    }

    private PatternSyntaxException error(final String message) {
        return new PatternSyntaxException(message, pattern, Math.min(index, Math.max(0, pattern.length() - 1)));
    }
}
