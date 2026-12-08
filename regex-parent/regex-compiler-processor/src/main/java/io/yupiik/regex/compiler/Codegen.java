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
import io.yupiik.regex.internal.CharClass;
import io.yupiik.regex.internal.UnicodeProperties;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns a parsed pattern into the body of a specialized {@code Regex} subclass.
 * <p>
 * Every construct becomes one small static method:
 * <pre>{@code
 * static int m$N(CharSequence in, int pos, int start, int end,
 *                boolean anchoring, boolean transparent, int[] caps, int depth)
 * }</pre>
 * A method matches its construct from {@code pos} and then calls the method of the next
 * construct, passing the position it reached; it returns the final position, or {@code -1}
 * when it failed. That single rule is what makes backtracking free of any stack machine:
 * the Java call stack <em>is</em> the backtracking stack, so the generated code reads like
 * the description of the pattern.
 */
final class Codegen {
    private static final String PARAMS = "final CharSequence in, final int pos, final int start, final int end, final"
            + " boolean anchoring, final boolean transparent, final int[] caps, final int depth, final int[] state";

    private final int flags;
    private final int groupCount;
    private final Map<String, Integer> namedGroups;
    private final List<String> methods = new ArrayList<>();
    private final Map<String, String> fields = new LinkedHashMap<>();
    private final Map<List<String>, String> internedFields = new LinkedHashMap<>();
    private int nextMethod;
    private int workSize;
    private int previousEndSlot = -1;
    private String regionEndContinuation;
    private boolean captureFree;
    private List<Integer> assertionCaptureSlots = new ArrayList<>();

    Codegen(final int flags, final int groupCount, final Map<String, Integer> namedGroups) {
        this.flags = flags;
        this.groupCount = groupCount;
        this.workSize = 2 * (groupCount + 1);
        this.namedGroups = namedGroups;
    }

    /** The generated body and entry points. */
    record Result(
            String body,
            int entry,
            int anchoredEntry,
            int matchesEntry,
            String literalPrefix,
            boolean needsCaptures,
            int minLength,
            int maxLength,
            int workSize,
            int previousEndSlot,
            boolean searchAtStartOnly,
            boolean assertionCaptures,
            int searchMinLength,
            boolean codePointSearch) {}

    static Result of(
            final String pattern,
            final int flags,
            final Ast ast,
            final int groupCount,
            final Map<String, Integer> namedGroups) {
        final var codegen = new Codegen(flags, groupCount, namedGroups);
        collectAssertionCaptureSlots(ast, codegen.assertionCaptureSlots);
        if (containsPreviousEnd(ast)) {
            codegen.previousEndSlot = codegen.workSize++;
        }
        final var returnId = codegen.newMethod();
        codegen.CONTINUE_NOW = returnId;
        codegen.methods.add("    // The whole pattern matched.\n" + "    static int m$"
                + returnId + "(" + PARAMS + ") {\n" + "        return pos;\n"
                + "    }\n");
        final var entry = codegen.emit(ast, returnId);
        // the "whole input" entry appends an end anchor, so the backtracking can retry an
        // alternative which does not reach the end of the input
        final var regionEnd = codegen.method(
                "Require the whole region, independently of anchor bounds.", "        return pos == end ? pos : -1;\n");
        codegen.regionEndContinuation = regionEnd;
        final var anchored = codegen.emit(ast, regionEnd);
        // Regex.matches exposes only a boolean. Without back references, capture
        // bookkeeping cannot affect that result and need not obstruct inlining.
        codegen.captureFree = groupCount > 0 && !containsBackReference(ast);
        final var matches = codegen.captureFree ? codegen.emit(ast, regionEnd) : anchored;
        final var body = new StringBuilder(8192);
        body.append("    // The generated methods below are the compiled pattern. Each one matches one construct\n")
                .append("    // and then calls the next one, so the Java call stack is the backtracking stack.\n");
        codegen.fields.values().forEach(field -> body.append(field).append('\n'));
        codegen.methods.forEach(method -> body.append(method).append('\n'));
        body.append("    static final int ENTRY = ")
                .append(Integer.parseInt(entry))
                .append(";\n")
                .append("    static final int ANCHORED_ENTRY = ")
                .append(Integer.parseInt(anchored))
                .append(";\n");
        final var prefix = literalPrefix(ast);
        final var codePointSearch = requiresCodePointSearch(ast);
        // A BMP non-surrogate prefix cannot start inside a surrogate pair,
        // regardless of the character classes in the rest of the expression.
        final var safePrefix = !codePointSearch || prefix.isEmpty() || !Character.isSurrogate(prefix.charAt(0));
        return new Result(
                body.toString(),
                Integer.parseInt(entry),
                Integer.parseInt(anchored),
                Integer.parseInt(matches),
                safePrefix ? prefix : "",
                containsBackReference(ast),
                ast.minLength(),
                ast.maxLength(),
                codegen.workSize,
                codegen.previousEndSlot,
                startsAtBeginning(ast),
                !codegen.assertionCaptureSlots.isEmpty(),
                lookbehindLength(ast, false),
                codePointSearch);
    }

    private static boolean requiresCodePointSearch(final Ast ast) {
        if (ast instanceof Ast.CharClass charClass) {
            // Never retry a supplementary property failure at the pair's low surrogate.
            return supplementaryClass(charClass);
        }
        if (ast instanceof Ast.Literal literal) {
            return literal.codePoint() >= Character.MIN_SURROGATE;
        }
        if (ast instanceof Ast.Sequence seq) {
            return seq.nodes().stream().anyMatch(Codegen::requiresCodePointSearch);
        }
        if (ast instanceof Ast.Alternation alt) {
            return alt.alternatives().stream().anyMatch(Codegen::requiresCodePointSearch);
        }
        if (ast instanceof Ast.Group group) {
            return requiresCodePointSearch(group.node());
        }
        if (ast instanceof Ast.Quantifier q) {
            return requiresCodePointSearch(q.node());
        }
        if (ast instanceof Ast.Lookaround look) {
            return requiresCodePointSearch(look.node());
        }
        return false;
    }

    private static boolean startsAtBeginning(final Ast ast) {
        if (ast instanceof Ast.Anchor anchor) {
            return anchor.kind() == Ast.AnchorKind.BEGIN_INPUT
                    || anchor.kind() == Ast.AnchorKind.CARET && (anchor.flags() & RegexFlags.MULTILINE.mask()) == 0;
        }
        if (ast instanceof Ast.Sequence sequence && !sequence.nodes().isEmpty()) {
            return startsAtBeginning(sequence.nodes().get(0));
        }
        return false;
    }

    // ------------------------------------------------------------------ emission

    private String emit(final Ast node, final String continuation) {
        if (node instanceof Ast.Sequence sequence) {
            var next = continuation;
            for (var i = sequence.nodes().size() - 1; i >= 0; i--) {
                if (plainBmpLiteral(sequence.nodes().get(i))) {
                    final var last = i;
                    while (i > 0
                            && last - i < 127
                            && plainBmpLiteral(sequence.nodes().get(i - 1))) {
                        i--;
                    }
                    if (last > i) {
                        final var text = new StringBuilder();
                        for (var j = i; j <= last; j++) {
                            text.append((char) ((Ast.Literal) sequence.nodes().get(j)).codePoint());
                        }
                        next = emitLiteralRun(text.toString(), next);
                        continue;
                    }
                }
                if (singleGiveback(sequence, i, continuation)) {
                    final var q = (Ast.Quantifier) sequence.nodes().get(i);
                    next = emitCharacterRepetition(q, next, singleCharTest(q.node()), true);
                } else {
                    next = emit(sequence.nodes().get(i), next);
                }
            }
            return next;
        }
        if (node instanceof Ast.Literal literal) {
            return emitLiteral(literal, continuation);
        }
        if (node instanceof Ast.CharClass charClass) {
            return emitCharClass(charClass, continuation);
        }
        if (node instanceof Ast.Dot dot) {
            return emitDot(dot, continuation);
        }
        if (node instanceof Ast.Grapheme) {
            return method(
                    "Consume one extended grapheme cluster.",
                    "        if (pos >= end) {\n"
                            + "            if (state != null) { state[0] = 1; }\n"
                            + "            return -1;\n"
                            + "        }\n"
                            + "        final var limit = end > 0 && end < in.length() &&"
                            + " Character.isHighSurrogate(in.charAt(end - 1)) && Character.isLowSurrogate(in.charAt(end))"
                            + " ? end + 1 : end;\n"
                            + "        final var boundary = io.yupiik.regex.internal.Graphemes.nextBoundary(in, pos,"
                            + " limit);\n"
                            + "        " + next(continuation, "boundary"));
        }
        if (node instanceof Ast.LineBreak) {
            return method(
                    "Match a line break, a carriage return followed by a line feed counting as one.",
                    "        if ((pos >= end || pos + 1 == end && in.charAt(pos) == '\\r"
                            + "') && state != null) { state[0] = 1; }\n"
                            + "        if (pos < end) {\n"
                            + "            if (in.charAt(pos) == '\\r"
                            + "' && pos + 1 < end && in.charAt(pos + 1) == '\\n"
                            + "') {\n"
                            + "                final var reached = m$" + continuation
                            + "(in, pos + 2, start, end, anchoring, transparent, caps, depth, state);\n"
                            + "                if (reached >= 0) { return reached; }\n            }\n"
                            + "            if (MatchSupport.isVerticalSpace(in.charAt(pos))) {\n"
                            + "                "
                            + next(continuation, "pos + 1") + "            }\n"
                            + "        }\n"
                            + "        return -1;\n");
        }
        if (node instanceof Ast.Anchor anchor) {
            return emitAnchor(anchor, continuation);
        }
        if (node instanceof Ast.Group group) {
            return emitGroup(group, continuation);
        }
        if (node instanceof Ast.Alternation alternation) {
            return emitAlternation(alternation, continuation);
        }
        if (node instanceof Ast.Quantifier quantifier) {
            return emitQuantifier(quantifier, continuation);
        }
        if (node instanceof Ast.Lookaround lookaround) {
            return emitLookaround(lookaround, continuation);
        }
        if (node instanceof Ast.BackReference backReference) {
            return emitBackReference(backReference, continuation);
        }
        throw new IllegalStateException("Unsupported node: " + node);
    }

    private String method(final String comment, final String body) {
        final var id = newMethod();
        methods.add("    // " + comment.replace("\\", "&#92;").replace("\r", " ").replace("\n", " ") + "\n" + "    static int m$" + id + "("
                + PARAMS + ") {\n" + body + "    }\n");
        return id;
    }

    private String next(final String continuation, final String position) {
        if (CONTINUE_NOW.equals(continuation)) {
            return "return " + position + ";\n";
        }
        return "return m$" + continuation + "(in, " + position
                + ", start, end, anchoring, transparent, caps, depth, state);\n";
    }

    private String emitLiteral(final Ast.Literal literal, final String continuation) {
        final var codePoint = literal.codePoint();
        final var builder = new StringBuilder();
        if (codePoint < 0x10000) {
            final var test = Character.isSurrogate((char) codePoint)
                    ? "Character.codePointAt(in, pos) == " + codePoint
                    : literal.ignoreCase()
                            ? "CaseFolding.equalsIgnoreCase('" + escape((char) codePoint) + "', in.charAt(pos), "
                                    + literal.unicodeCase() + ")"
                            : "in.charAt(pos) == '" + escape((char) codePoint) + "'";
            builder.append("        if (pos < end && ")
                    .append(test)
                    .append(") {\n")
                    .append("            ")
                    .append(next(continuation, "pos + 1"))
                    .append("        }\n");
        } else {
            builder.append("        if (pos + 1 < end && ")
                    .append(
                            literal.ignoreCase()
                                    ? "CaseFolding.equalsIgnoreCase(" + codePoint
                                            + ", MatchSupport.codePointAt(in, pos, end), " + literal.unicodeCase() + ")"
                                    : "MatchSupport.codePointAt(in, pos, end) == " + codePoint)
                    .append(") {\n")
                    .append("            ")
                    .append(next(continuation, "pos + 2"))
                    .append("        }\n");
        }
        builder.append(
                codePoint >= Character.MIN_SUPPLEMENTARY_CODE_POINT || Character.isSurrogate((char) codePoint)
                        ? "        if ((pos >= end || pos + Character.charCount(Character.codePointAt(in, pos)) > end)"
                                + " && state != null) { state[0] = 1; }\n"
                                + "        return -1;\n"
                        : "        if (pos >= end && state != null) { state[0] = 1; }\n        return -1;\n");
        return method("Match " + describe(codePoint) + ".", builder.toString());
    }

    private static boolean plainBmpLiteral(final Ast node) {
        return node instanceof Ast.Literal literal
                && !literal.ignoreCase()
                && literal.codePoint() < Character.MIN_SUPPLEMENTARY_CODE_POINT
                && !Character.isSurrogate((char) literal.codePoint());
    }

    private String emitLiteralRun(final String text, final String continuation) {
        // Only complete BMP, case-sensitive atoms are fused. In particular a
        // surrogate literal must still reject the start of a surrogate pair.
        // A short region must be compared in order: a mismatch before its end
        // does not set hitEnd, even when the complete literal would not fit.
        return method(
                "Match a run of case-sensitive BMP literals.",
                "        final var literal = " + stringLiteral(text) + ";\n"
                        + "        if (in instanceof String && end - pos >= literal.length()) {\n"
                        + "            if (!((String) in).startsWith(literal, pos)) { return -1; }\n"
                        + "        } else {\n"
                        + "            for (var i = 0; i < literal.length(); i++) {\n"
                        + "                if (i >= end - pos) {\n"
                        + "                    if (state != null) { state[0] = 1; }\n"
                        + "                    return -1;\n                }\n"
                        + "                if (in.charAt(pos + i) != literal.charAt(i)) { return -1; }\n"
                        + "            }\n        }\n"
                        + "        " + next(continuation, "pos + literal.length()"));
    }

    private String emitCharClass(final Ast.CharClass charClass, final String continuation) {
        final var test = classTest(charClass);
        final var builder = new StringBuilder();
        builder.append("        if (pos < end) {\n")
                .append(
                        supplementaryClass(charClass)
                                ? "            final var cp = Character.codePointAt(in, pos);\n"
                                : "            final var cp = in.charAt(pos);\n")
                .append("            if (pos + Character.charCount(cp) > end) {\n")
                .append("                if (state != null) { state[0] = 1; }\n"
                        + "                return -1;\n"
                        + "            }\n")
                .append("            if (")
                .append(test)
                .append(") {\n")
                .append("                ")
                .append(next(continuation, "pos + Character.charCount(cp)"))
                .append("            }\n")
                .append("        }\n")
                .append("        if (pos >= end && state != null) { state[0] = 1; }\n        return -1;\n");
        return method("Match the character class " + describeClass(charClass) + ".", builder.toString());
    }

    private String emitDot(final Ast.Dot dot, final String continuation) {
        final var condition = dot.dotAll()
                ? "true"
                : dot.unixLines() ? "in.charAt(pos) != '\\n'" : "!MatchSupport.isLineTerminator(in.charAt(pos))";
        return method(
                "Match any character" + (dot.dotAll() ? " including the line terminators" : "") + ".",
                "        if (pos < end) {\n"
                        + "            final var reached = pos + Character.charCount(Character.codePointAt(in, pos));\n"
                        + "            if (reached > end) {\n"
                        + "                if (state != null) { state[0] = 1; }\n"
                        + "                return -1;\n"
                        + "            }\n"
                        + "     "
                        + "     "
                        + "  if (" + condition + ") {\n                "
                        + next(continuation, "reached") + "            }\n"
                        + "        }\n"
                        + "        if (pos >= end && state != null) { state[0] = 1; }\n        return -1;\n");
    }

    private String emitAnchor(final Ast.Anchor anchor, final String continuation) {
        if (anchor.kind() == Ast.AnchorKind.GRAPHEME_BOUNDARY) {
            return method(
                    "Assert an extended grapheme cluster boundary.",
                    "        if (pos > (transparent ? 0 : start) && pos >= (transparent ? in.length() : end) && state"
                            + " != null) { state[0] = 1; state[1] = 1; }\n"
                            + "        final var boundaryEnd = transparent ? in.length() : end;\n"
                            + "        final var segmentationEnd = boundaryEnd > 0 && boundaryEnd < in.length() &&"
                            + " Character.isHighSurrogate(in.charAt(boundaryEnd - 1)) &&"
                            + " Character.isLowSurrogate(in.charAt(boundaryEnd)) ? boundaryEnd + 1 : boundaryEnd;\n"
                            + "        if (pos == (transparent ? 0 : start) || pos == boundaryEnd ||"
                            + " io.yupiik.regex.internal.Graphemes.isBoundary(in, pos, transparent ? 0 : start,"
                            + " segmentationEnd)) {\n"
                            + "     "
                            + "     "
                            + "  " + next(continuation, "pos") + "        }\n        return -1;\n");
        }
        if (anchor.kind() == Ast.AnchorKind.END_OF_PREVIOUS_MATCH) {
            return method(
                    "Assert the previous successful match end.",
                    "        if (pos == caps[" + previousEndSlot + "]) {\n"
                            + "            " + next(continuation, "pos")
                            + "        }\n        return -1;\n");
        }
        if (anchor.kind() == Ast.AnchorKind.WORD_BOUNDARY || anchor.kind() == Ast.AnchorKind.NON_WORD_BOUNDARY) {
            final var boundary = anchor.kind() == Ast.AnchorKind.WORD_BOUNDARY;
            return method(
                    "Assert a " + (boundary ? "" : "non ") + "word boundary.",
                    "        final var limit = transparent ? in.length() : end;\n"
                            + "        final var before = pos > (transparent ? 0 : start) &&"
                            + " MatchSupport.boundaryWordAt(in, pos - Character.charCount(Character.codePointBefore(in,"
                            + " pos)), transparent ? 0 : start, limit, "
                            + ((anchor.flags() & RegexFlags.UNICODE_CHARACTER_CLASS.mask()) != 0) + ");\n"
                            + "        final var"
                            + " after = pos <"
                            + " limit &&"
                            + " MatchSupport.boundaryWordAt(in,"
                            + " pos, transparent"
                            + " ? 0 : start,"
                            + " limit, "
                            + ((anchor.flags() & RegexFlags.UNICODE_CHARACTER_CLASS.mask()) != 0) + ");\n"
                            + "        if (pos >= limit && state != null) { state[0] = 1; state[1] = 1; }\n"
                            + "        if (" + (boundary ? "before != after" : "before == after") + ") {\n"
                            + "            " + next(continuation, "pos") + "        }\n        return -1;\n");
        }

        final var unix = (anchor.flags() & RegexFlags.UNIX_LINES.mask()) != 0;
        final var anchorStart = "start";
        final var anchorEnd = "end";
        final var effectiveEnd = "(anchoring ? " + anchorEnd + " : in.length())";
        final var finalTerminator = "MatchSupport.beforeFinalTerminator(in, pos, " + effectiveEnd + ", " + unix + ")";
        final var condition =
                switch (anchor.kind()) {
                    case CARET ->
                        (anchor.flags() & RegexFlags.MULTILINE.mask()) == 0
                                ? "(anchoring ? pos == " + anchorStart + " : pos == 0)"
                                : "(pos < " + effectiveEnd + " && ((anchoring ? pos == " + anchorStart
                                        + " : pos == 0) || "
                                        + "(pos > (anchoring ? " + anchorStart + " : 0) && "
                                        + (unix
                                                ? "in.charAt(pos - 1) == '\\n'"
                                                : "MatchSupport.isLineTerminator(in.charAt(pos - 1)) &&"
                                                        + " !(in.charAt(pos - 1) == '\\r"
                                                        + "' && in.charAt(pos) == '\\n"
                                                        + "')")
                                        + ")))";
                    case DOLLAR ->
                        (anchor.flags() & RegexFlags.MULTILINE.mask()) == 0
                                ? finalTerminator
                                : "(pos == " + effectiveEnd + " || (pos < " + effectiveEnd + " && "
                                        + (unix
                                                ? "in.charAt(pos) == '\\n'"
                                                : "MatchSupport.isLineTerminator(in.charAt(pos)) && !(in.charAt(pos)"
                                                        + " == '\\n"
                                                        + "' && pos > (anchoring ? "
                                                        + anchorStart + " : 0) && in.charAt(pos - 1) == '\\r')")
                                        + "))";
                    case BEGIN_INPUT -> "(anchoring ? pos == " + anchorStart + " : pos == 0)";
                    case END_INPUT -> "pos == " + effectiveEnd;
                    case END_INPUT_OR_LINE -> finalTerminator;
                    default -> throw new IllegalStateException("Unsupported anchor: " + anchor.kind());
                };
        final var observesEnd =
                anchor.kind() == Ast.AnchorKind.DOLLAR || anchor.kind() == Ast.AnchorKind.END_INPUT_OR_LINE;
        final var endState = observesEnd
                ? "            if (state != null"
                        + (anchor.kind() == Ast.AnchorKind.DOLLAR && (anchor.flags() & RegexFlags.MULTILINE.mask()) != 0
                                ? " && pos == " + effectiveEnd
                                : "")
                        + ") { state[0] = 1; state[1] = 1; }\n"
                : anchor.kind() == Ast.AnchorKind.END_INPUT ? "            if (state != null) { state[0] = 1; }\n" : "";
        return method(
                "Assert " + anchorName(anchor.kind()) + ".",
                (anchor.kind() == Ast.AnchorKind.CARET && (anchor.flags() & RegexFlags.MULTILINE.mask()) != 0
                                ? "        if (pos >= " + effectiveEnd + " && state != null) { state[0] = 1; }\n"
                                : "")
                        + "        if (pos >= 0 && pos <= in.length() && (" + condition + ")) {\n" + endState
                        + "            "
                        + next(continuation, "pos") + "        }\n"
                        + "        return -1;\n");
    }

    private String emitGroup(final Ast.Group group, final String continuation) {
        if (group.kind() == Ast.GroupKind.NON_CAPTURING || captureFree && group.kind() == Ast.GroupKind.CAPTURING) {
            return emit(group.node(), continuation);
        }
        if (group.kind() == Ast.GroupKind.ATOMIC) {
            final var inner = emit(group.node(), CONTINUE_NOW);
            return method(
                    "Match an atomic group: once it matched, it does not give anything back.",
                    "        final var reached = m$" + inner
                            + "(in, pos, start, end, anchoring, transparent, caps, depth, state);\n"
                            + "        return reached < 0 ? -1 : m$"
                            + continuation
                            + "(in, reached, start, end, anchoring, transparent, caps, depth, state);\n");
        }
        final var index = group.index();
        final var end = method(
                "Record the end of the group " + index + ".",
                "        if (caps != null) {\n" + "            caps["
                        + (2 * index + 1) + "] = pos;\n" + "        }\n"
                        + "        "
                        + next(continuation, "pos"));
        final var body = emit(group.node(), end);
        return method(
                "Match the capturing group " + index
                        + (group.name() == null ? "" : " (" + group.name() + ")")
                        + ", restoring its offsets if the rest of the pattern fails.",
                "        if (caps == null) {\n" + "            return m$"
                        + body + "(in, pos, start, end, anchoring, transparent, null, depth, state);\n" + "        }\n"
                        + "        final var previousStart = caps["
                        + 2 * index + "];\n" + "        final var previousEnd = caps["
                        + (2 * index + 1) + "];\n" + "        caps["
                        + 2 * index + "] = pos;\n" + "        final var reached = m$"
                        + body
                        + "(in, pos, start, end, anchoring, transparent, caps, depth, state);\n"
                        + "        if (reached < 0) {\n"
                        + "            caps["
                        + 2 * index + "] = previousStart;\n" + "            caps["
                        + (2 * index + 1) + "] = previousEnd;\n" + "        }\n"
                        + "        return reached;\n");
    }

    /** The id of the method which simply returns the position, i.e. "the pattern matched". */
    private String CONTINUE_NOW;

    private String emitAlternation(final Ast.Alternation alternation, final String continuation) {
        final var builder = new StringBuilder();
        final var starts = disjointAlternationStarts(alternation);
        final var dispatch = new StringBuilder();
        if (starts != null) {
            dispatch.append("        if (pos < end) {\n            switch (in.charAt(pos)) {\n");
        }
        var branch = 0;
        for (final var alternative : alternation.alternatives()) {
            final var sub = emit(alternative, continuation);
            if (starts != null) {
                for (final var cp : starts.get(branch)) {
                    dispatch.append("                case ").append(cp).append(":\n");
                }
                dispatch.append("                    return m$")
                        .append(sub)
                        .append("(in, pos, start, end, anchoring, transparent, caps, depth, state);\n");
            }
            branch++;
            builder.append("        final var reached")
                    .append(sub)
                    .append(" = m$")
                    .append(sub)
                    .append("(in, pos, start, end, anchoring, transparent, caps, depth, state);\n")
                    .append("        if (reached")
                    .append(sub)
                    .append(" >= 0) {\n")
                    .append("            return reached")
                    .append(sub)
                    .append(";\n")
                    .append("        }\n");
        }
        builder.append("        return -1;\n");
        if (starts != null) {
            dispatch.append("                default: return -1;\n            }\n        }\n");
        }
        return method(
                "Try each alternative in order; dispatch only proven side-effect-free disjoint ASCII starts.",
                dispatch.append(builder).toString());
    }

    private static List<List<Integer>> disjointAlternationStarts(final Ast.Alternation alternation) {
        if (alternation.alternatives().size() < 2) {
            return null;
        }
        final var used = new boolean[128];
        final var starts = new ArrayList<List<Integer>>();
        for (final var alternative : alternation.alternatives()) {
            final var first = immediateAsciiStart(alternative);
            if (first == null || first.isEmpty()) {
                return null;
            }
            for (final var cp : first) {
                if (used[cp]) {
                    return null;
                }
                used[cp] = true;
            }
            starts.add(first);
        }
        return starts;
    }

    // Stronger than FIRST: a rejected branch must fail BEFORE any assertion,
    // continuation or observable end-state effect. Capture wrappers restore their
    // offsets on that failure. Never skip nullable/unknown prefixes, even anchors.
    // At pos >= end the original ordered attempts below remain necessary.
    private static List<Integer> immediateAsciiStart(final Ast node) {
        if (node instanceof Ast.Sequence sequence && !sequence.nodes().isEmpty()) {
            return immediateAsciiStart(sequence.nodes().get(0));
        }
        if (node instanceof Ast.Group group
                && (group.kind() == Ast.GroupKind.CAPTURING || group.kind() == Ast.GroupKind.NON_CAPTURING)) {
            return immediateAsciiStart(group.node());
        }
        if (node instanceof Ast.Quantifier q
                && q.min() > 0
                && q.max() >= q.min()
                && (q.node() instanceof Ast.Literal || q.node() instanceof Ast.CharClass)) {
            return immediateAsciiStart(q.node());
        }
        if (node instanceof Ast.Literal literal
                && !literal.ignoreCase()
                && literal.codePoint() >= 0
                && literal.codePoint() < 128) {
            return List.of(literal.codePoint());
        }
        if (node instanceof Ast.CharClass cc && !cc.negated() && !cc.ignoreCase() && !cc.unicodeCharacterClass()) {
            final var members = new boolean[128];
            for (final var element : cc.elements()) {
                final int from;
                final int to;
                if (element instanceof Ast.ClassElement.Single single) {
                    from = single.codePoint();
                    to = from;
                } else if (element instanceof Ast.ClassElement.Range range) {
                    from = range.start();
                    to = range.end();
                } else {
                    return null;
                }
                if (from < 0 || to >= 128 || from > to) {
                    return null;
                }
                for (var cp = from; cp <= to; cp++) {
                    members[cp] = true;
                }
            }
            final var result = new ArrayList<Integer>();
            for (var cp = 0; cp < members.length; cp++) {
                if (members[cp]) {
                    result.add(cp);
                }
            }
            return result;
        }
        return null;
    }

    private String emitLookaround(final Ast.Lookaround lookaround, final String continuation) {
        if (lookaround.kind() == Ast.LookaroundKind.AHEAD) {
            final var sub = emitAssertionBody(lookaround.node(), CONTINUE_NOW);
            final var check = lookaround.negative() ? "if (matched)" : "if (!matched)";
            // Successful nested assertion captures survive a later failure. Only
            // ordinary captures and bookkeeping participate in snapshot rollback.
            final var snapshot = lookaround.negative() ? captureSnapshot() : new CaptureSnapshot("", "");
            return method(
                    "Assert the " + (lookaround.negative() ? "negative " : "") + "lookahead.",
                    snapshot.save()
                            // End observations are monotone and never read by matching
                            // decisions. Updating the caller directly is the same as ORing
                            // a fresh observation array, including through nested assertions.
                            + "        final var matched = m$" + sub
                            + "(in, pos, start, transparent ? in.length() : end, anchoring, transparent, caps, depth,"
                            + " state) >= 0;\n"
                            + (lookaround.negative()
                                    ? snapshot.restore()
                                            + "        if (!matched && state != null && pos >= (transparent ?"
                                            + " in.length() : end)) { state[1] = 1; }\n"
                                    : "")
                            + "        " + check + " {\n            return -1;\n        }\n"
                            + "        " + next(continuation, "pos"));
        }

        final var node = lookaround.node();
        final var target = workSize++;
        final var finish = method(
                "Require the lookbehind to end at its assertion position.",
                "        return pos == caps[" + target + "] ? pos : -1;\n");
        final var sub = emitAssertionBody(node, finish);
        final var check = lookaround.negative() ? "matched" : "!matched";
        final var min = lookbehindLength(node, false);
        final var max = lookbehindLength(node, true);
        final var shortest =
                lookaround.codePointOffsets() ? "MatchSupport.backward(in, pos, " + min + ")" : "pos - " + min;
        final var longest =
                lookaround.codePointOffsets() ? "MatchSupport.backward(in, pos, " + max + ")" : "pos - " + max;
        final var snapshot = captureSnapshot();
        return method(
                "Search backwards for the lookbehind, from the shortest candidate first.",
                snapshot.save()
                        + "        caps[" + target + "] = pos;\n"
                        + "        var matched = false;\n"
                        + "        final var lower = Math.max(transparent ? 0 : start, " + longest + ");\n"
                        + "        for (var candidate = " + shortest + "; candidate >= lower; "
                        + (lookaround.codePointOffsets()
                                ? "candidate = candidate > lower ? MatchSupport.backward(in, candidate, 1) : candidate"
                                        + " - 1"
                                : "candidate--")
                        + ") {\n"
                        + "            if (m$" + sub
                        + "(in, candidate, transparent ? 0 : start, end, anchoring, transparent, caps, depth, state)"
                        + " >= 0) {\n"
                        + "                matched = true;\n"
                        + "                break;\n"
                        + "            }\n"
                        + snapshot.restore()
                        + "            caps[" + target + "] = pos;\n        }\n"
                        + (lookaround.negative() ? snapshot.restore() : "")
                        + "        if (" + check + ") {\n            return -1;\n        }\n"
                        + "        " + next(continuation, "pos"));
    }

    private String emitAssertionBody(final Ast node, final String continuation) {
        // Inside an assertion, ordinary groups still roll back on failure. Only
        // captures committed by nested assertions survive that local rollback.
        final var enclosing = assertionCaptureSlots;
        assertionCaptureSlots = new ArrayList<>();
        collectAssertionCaptureSlots(node, assertionCaptureSlots);
        try {
            return emit(node, continuation);
        } finally {
            assertionCaptureSlots = enclosing;
        }
    }

    private static int lookbehindLength(final Ast node, final boolean maximum) {
        // Lookbehind study counts character nodes, not their UTF-16 upper bound.
        // Keep this separate from the safe forward-search length estimates.
        if (node instanceof Ast.Literal || node instanceof Ast.CharClass || node instanceof Ast.Dot) {
            return 1;
        }
        if (node instanceof Ast.Group group) {
            return lookbehindLength(group.node(), maximum);
        }
        if (node instanceof Ast.Sequence sequence) {
            var length = 0L;
            for (final var child : sequence.nodes()) {
                length = Math.min(Integer.MAX_VALUE, length + lookbehindLength(child, maximum));
            }
            return (int) length;
        }
        if (node instanceof Ast.Alternation alternation) {
            return maximum
                    ? alternation.alternatives().stream()
                            .mapToInt(child -> lookbehindLength(child, true))
                            .max()
                            .orElse(0)
                    : alternation.alternatives().stream()
                            .mapToInt(child -> lookbehindLength(child, false))
                            .min()
                            .orElse(0);
        }
        if (node instanceof Ast.Quantifier quantifier) {
            return (int) Math.min(
                    Integer.MAX_VALUE,
                    (long) lookbehindLength(quantifier.node(), maximum)
                            * (maximum ? quantifier.max() : quantifier.min()));
        }
        return maximum ? node.maxLength() : node.minLength();
    }

    private String emitBackReference(final Ast.BackReference backReference, final String continuation) {
        final var group = backReference.index() >= 0 ? backReference.index() : namedGroups.get(backReference.name());
        if (group > groupCount) {
            return method("An undefined numeric back reference never matches.", "        return -1;\n");
        }
        final var compare = backReference.ignoreCase()
                ? "            for (var i = 0; i < length;) {\n"
                        + "                final var captured = MatchSupport.codePointAt(in, from + i, from + length);\n"
                        + "                final var candidate = MatchSupport.codePointAt(in, pos + i, pos + length);\n"
                        + "                if (!CaseFolding.equalsIgnoreCase(captured, candidate, "
                        + backReference.unicodeCase() + ")) {\n" + "                    return -1;\n"
                        + "                }\n"
                        + "                i += Character.charCount(captured);\n"
                        + "            }\n"
                : "            if (!Strings.regionEquals(in, from, in, pos, pos + length)) {\n"
                        + "                return -1;\n"
                        + "            }\n";
        return method(
                "Match again the text captured by the group " + group + ".",
                "        if (caps == null || caps[" + 2 * group + "] < 0) {\n" + "            return -1;\n"
                        + "        }\n"
                        + "        final var from = caps["
                        + 2 * group + "];\n" + "        final var length = caps["
                        + (2 * group + 1) + "] - from;\n" + "        if (pos + length > end) {\n"
                        + "            if (state != null) { state[0] = 1; }\n"
                        + "            return -1;\n"
                        + "        }\n"
                        + compare
                        + "        "
                        + next(continuation, "pos + length"));
    }

    private String emitQuantifier(final Ast.Quantifier quantifier, final String continuation) {
        if (quantifier.node() instanceof Ast.LineBreak) {
            // JDK quantifies a bare line-break atom independently of its
            // continuation; unlike a grouped line break it commits to CRLF.
            return emitQuantifier(new Ast.Quantifier(
                    new Ast.Group(Ast.GroupKind.ATOMIC, -1, null, quantifier.node()),
                    quantifier.min(), quantifier.max(), quantifier.kind(), quantifier.openEnded()), continuation);
        }
        if (quantifier.kind() == Ast.QuantifierKind.RELUCTANT
                && quantifier.max() > 1
                && quantifier.node() instanceof Ast.Group group
                && group.kind() == Ast.GroupKind.CAPTURING) {
            final var test = singleCharTest(group.node());
            if (test != null) {
                return emitReluctantCapture(quantifier, group, continuation, test);
            }
        }
        final var test = singleCharTest(quantifier.node());
        if (test != null) {
            return emitCharacterRepetition(quantifier, continuation, test);
        }
        if (quantifier.kind() == Ast.QuantifierKind.POSSESSIVE) {
            final var greedy = new Ast.Quantifier(
                    quantifier.node(), quantifier.min(), quantifier.max(), Ast.QuantifierKind.GREEDY);
            final var sub = emitRepetition(greedy, CONTINUE_NOW);
            return method(
                    "Consume the repeated group without giving any part of it back.",
                    "        final var reached = m$" + sub
                            + "(in, pos, start, end, anchoring, transparent, caps, depth, state);\n"
                            + "        if (reached < 0) {\n            return -1;\n        }\n"
                            + "        " + next(continuation, "reached"));
        }
        return emitRepetition(quantifier, continuation);
    }

    private String emitReluctantCapture(
            final Ast.Quantifier q, final Ast.Group group, final String continuation, final String test) {
        // One consuming atom has no internal alternatives or capture side effects.
        // Restore the entry snapshot after each failed continuation, then install
        // only the last iteration's offsets. This replaces recursive per-iteration
        // snapshots with constant stack and a single snapshot (including its large
        // array fallback). Other groups/work slots still need full restoration.
        final var snapshot = captureSnapshot();
        final var atom = group.node();
        final var supplementary = atom instanceof Ast.Dot
                || atom instanceof Ast.CharClass cc && supplementaryClass(cc)
                || atom instanceof Ast.Literal literal
                        && (literal.codePoint() >= Character.MIN_SURROGATE
                                || literal.ignoreCase() && literal.unicodeCase());
        final var offsets = captureFree
                ? ""
                : "                if (caps != null && count > 0) {\n"
                        + "                    caps[" + 2 * group.index() + "] = previous;\n"
                        + "                    caps[" + (2 * group.index() + 1) + "] = cursor;\n"
                        + "                }\n";
        return method(
                "Repeat a single-character capture reluctantly without recursive snapshots.",
                snapshot.save()
                        + "        var cursor = pos;\n        var previous = pos;\n        var count = 0;\n"
                        + "        while (true) {\n"
                        + "            if (count >= " + q.min() + ") {\n" + offsets
                        + "                final var reached = m$" + continuation
                        + "(in, cursor, start, end, anchoring, transparent, caps, depth, state);\n"
                        + "                if (reached >= 0) { return reached; }\n"
                        + snapshot.restore()
                        + "            }\n"
                        + "            if (count == " + q.max() + ") { return -1; }\n"
                        + "            if (cursor >= end) {\n"
                        + "                if (state != null) { state[0] = 1; }\n"
                        + "                return -1;\n            }\n"
                        + (supplementary
                                ? "            final var cp = Character.codePointAt(in, cursor);\n"
                                        + "            if (Character.charCount(cp) > end - cursor) {\n"
                                        + "                if (state != null) { state[0] = 1; }\n"
                                        + "                return -1;\n            }\n"
                                : "            final var cp = in.charAt(cursor);\n")
                        + "            if (!(" + test + ")) { return -1; }\n"
                        + "            previous = cursor;\n"
                        + "            cursor += Character.charCount(cp);\n            count++;\n        }\n");
    }

    private boolean singleGiveback(final Ast.Sequence sequence, final int index, final String continuation) {
        // Keep unknown continuations (including capture closes and assertions) on
        // the general path. Exactly two required literals must end this sequence.
        if (index + 3 != sequence.nodes().size()
                || !(CONTINUE_NOW.equals(continuation) || continuation.equals(regionEndContinuation))
                || !(sequence.nodes().get(index) instanceof Ast.Quantifier q)
                || q.kind() != Ast.QuantifierKind.GREEDY
                || !(sequence.nodes().get(index + 1) instanceof Ast.Literal first)
                || !(sequence.nodes().get(index + 2) instanceof Ast.Literal second)
                || first.ignoreCase()
                || first.unicodeCase()
                || first.codePoint() >= 128
                || second.ignoreCase()
                || second.unicodeCase()
                || second.codePoint() >= 128) {
            return false;
        }
        final var bitmap = asciiLoopSet(q.node());
        return bitmap != null && CharClass.in(bitmap, first.codePoint()) && !CharClass.in(bitmap, second.codePoint());
    }

    private static long[] asciiLoopSet(final Ast node) {
        if (node instanceof Ast.Literal literal
                && !literal.ignoreCase()
                && !literal.unicodeCase()
                && literal.codePoint() < 128) {
            return CharClass.of(literal.codePoint(), literal.codePoint());
        }
        if (!(node instanceof Ast.CharClass cc)
                || cc.negated()
                || cc.ignoreCase()
                || cc.unicodeCase()
                || cc.unicodeCharacterClass()) {
            return null;
        }
        final var bitmap = new long[CharClass.BITMAP_SIZE];
        for (final var element : cc.elements()) {
            if (element instanceof Ast.ClassElement.Single single && single.codePoint() < 128) {
                CharClass.add(bitmap, single.codePoint());
            } else if (element instanceof Ast.ClassElement.Range range && range.end() < 128) {
                for (var c = range.start(); c <= range.end(); c++) {
                    CharClass.add(bitmap, c);
                }
            } else {
                return null;
            }
        }
        return bitmap;
    }

    private String emitCharacterRepetition(final Ast.Quantifier q, final String continuation, final String test) {
        return emitCharacterRepetition(q, continuation, test, false);
    }

    private String emitCharacterRepetition(
            final Ast.Quantifier q, final String continuation, final String test, final boolean singleGiveback) {
        final var body = new StringBuilder();
        // JDK's optimized greedy character repetition can consume a clipped pair;
        // ordinary character atoms (including finite/reluctant/possessive repeats) cannot.
        final var clippedGreedy = q.kind() == Ast.QuantifierKind.GREEDY && q.openEnded();
        final var supplementary = q.node() instanceof Ast.Dot
                || q.node() instanceof Ast.CharClass cc && supplementaryClass(cc)
                || q.node() instanceof Ast.Literal literal && literal.codePoint() >= Character.MIN_SURROGATE;
        final var readCharacter = !supplementary
                ? "            final var cp = in.charAt(cursor);\n"
                : clippedGreedy
                        ? "            final var cp = MatchSupport.codePointAt(in, cursor, end);\n"
                        : "            final var cp = Character.codePointAt(in, cursor);\n"
                                + "            if (cursor + Character.charCount(cp) > end) {\n"
                                + "                if (state != null) { state[0] = 1; }\n"
                                + "                break;\n            }\n";
        body.append("        var cursor = pos;\n        var count = 0;\n");
        if (q.kind() == Ast.QuantifierKind.RELUCTANT) {
            body.append("        while (true) {\n")
                    .append("            if (count >= ")
                    .append(q.min())
                    .append(") {\n")
                    .append("                final var reached = m$")
                    .append(continuation)
                    .append("(in, cursor, start, end, anchoring, transparent, caps, depth, state);\n")
                    .append("                if (reached >= 0) {\n"
                            + "                    return reached;\n"
                            + "                }\n")
                    .append("            }\n")
                    .append("            if (count == ")
                    .append(q.max())
                    .append(" || cursor >= end) {\n")
                    .append("                if (cursor >= end && count < " + q.max()
                            + " && state != null) { state[0] = 1; }\n")
                    .append("                return -1;\n            }\n")
                    .append(
                            supplementary
                                    ? "            if (cursor + 1 == end && end < in.length() &&"
                                            + " Character.isHighSurrogate(in.charAt(cursor)) &&"
                                            + " Character.isLowSurrogate(in.charAt(end)) && state != null) { state[0] ="
                                            + " 1; }\n"
                                    : "")
                    .append(readCharacter.replace("break;", "return -1;"))
                    .append("            if (!( ")
                    .append(test)
                    .append(")) {\n                return -1;\n            }\n")
                    .append("            cursor += Character.charCount(cp);\n            count++;\n        }\n");
        } else {
            if (supplementary) {
                // Most text is ASCII. Here a code unit is a complete code point,
                // so no surrogate decoding or variable-width advance is needed.
                body.append("        while (count < ")
                        .append(q.max())
                        .append(" && cursor < end) {\n")
                        .append("            final var cp = in.charAt(cursor);\n")
                        .append("            if (cp >= 128 || !(")
                        .append(test)
                        .append(")) { break; }\n")
                        .append("            cursor++;\n            count++;\n        }\n");
            }
            body.append("        while (count < ")
                    .append(q.max())
                    .append(" && cursor < end) {\n")
                    .append(
                            supplementary
                                    ? "            if (cursor + 1 == end && end < in.length() &&"
                                            + " Character.isHighSurrogate(in.charAt(cursor)) &&"
                                            + " Character.isLowSurrogate(in.charAt(end)) && state != null) { state[0] ="
                                            + " 1; }\n"
                                    : "")
                    .append(readCharacter)
                    .append("            if (!( ")
                    .append(test)
                    .append(")) {\n                break;\n            }\n")
                    .append("            cursor += Character.charCount(cp);\n            count++;\n        }\n");
            body.append("        if (cursor >= end && count < " + q.max() + " && state != null) { state[0] = 1; }\n");
            // A terminal success cannot fail, and a region-end check cannot be
            // rescued by shortening a run that already stopped before the end.
            if (q.kind() == Ast.QuantifierKind.POSSESSIVE
                    || CONTINUE_NOW.equals(continuation)
                    || continuation.equals(regionEndContinuation)) {
                body.append("        if (count < ")
                        .append(q.min())
                        .append(") {\n            return -1;\n        }\n")
                        .append("        ")
                        .append(next(continuation, "cursor"));
            } else if (singleGiveback) {
                // Retain the initial attempt: a bounded loop can stop before its
                // class does, and a failed end attempt contributes hitEnd. Earlier
                // than cursor-1, the suffix's second literal is still inside the
                // consumed ASCII run and necessarily mismatches before any end
                // observation or capture write. No rollback is being skipped.
                body.append("        // Continuation-aware single giveback.\n")
                        .append("        if (count < " + q.min() + ") { return -1; }\n")
                        .append("        final var reached = m$" + continuation
                                + "(in, cursor, start, end, anchoring, transparent, caps, depth, state);\n")
                        .append("        if (reached >= 0) { return reached; }\n")
                        .append("        if (count <= " + q.min() + ") { return -1; }\n")
                        .append("        " + next(continuation, "cursor - 1"));
            } else {
                body.append("        while (count >= ")
                        .append(q.min())
                        .append(") {\n")
                        .append("            final var reached = m$")
                        .append(continuation)
                        .append("(in, cursor, start, end, anchoring, transparent, caps, depth, state);\n")
                        .append("            if (reached >= 0) {\n                return reached;\n            }\n")
                        .append("            if (count == 0) {\n                break;\n            }\n")
                        .append("            cursor -= cursor - pos > 1 && Character.isLowSurrogate(in.charAt(cursor -"
                                + " 1)) && Character.isHighSurrogate(in.charAt(cursor - 2)) ? 2 : 1;\n")
                        .append("            count--;\n        }\n        return -1;\n");
            }
        }
        return method("Repeat one character, " + q.kind().name().toLowerCase(Locale.ROOT) + ".", body.toString());
    }

    private String emitRepetition(final Ast.Quantifier q, final String continuation) {
        if (q.min() == 0 && q.max() == 1) {
            return emitOptional(q, continuation);
        }
        final var slot = workSize;
        workSize += 2;
        final var repeat = newMethod();
        final var tail = method(
                "Continue the repetition after one successful iteration.",
                "        final var previous = caps[" + (slot + 1) + "];\n"
                        + "        if (pos == previous && caps[" + slot + "] >= " + q.min() + ") {\n"
                        + "            " + next(continuation, "pos") + "        }\n"
                        + "        return m$" + repeat
                        + "(in, pos, start, end, anchoring, transparent, caps, depth + 1, state);\n");
        // A deterministic group body is matched independently by the JDK's
        // counted-group path. Its nested captures are committed by a successful
        // iteration, even if a later giveback drops that iteration. The repeated
        // group's own offsets still roll back, as do loop bookkeeping slots.
        final var independent = q.node() instanceof Ast.Group group
                && q.node().minLength() > 0 && deterministicGroupBody(group.node());
        final var inner = emit(q.node(), independent ? CONTINUE_NOW : tail);
        final var enclosingSlots = assertionCaptureSlots;
        if (independent) {
            assertionCaptureSlots = new ArrayList<>(enclosingSlots);
            collectCaptureSlots(((Ast.Group) q.node()).node(), assertionCaptureSlots);
        }
        final CaptureSnapshot snapshot;
        try {
            snapshot = captureSnapshot();
        } finally {
            assertionCaptureSlots = enclosingSlots;
        }
        final var tryContinuation = "        if (count >= " + q.min() + ") {\n"
                + "            final var reached = m$" + continuation
                + "(in, pos, start, end, anchoring, transparent, caps, depth, state);\n"
                + "            if (reached >= 0) {\n                return reached;\n            }\n"
                + snapshot.restore() + "        }\n";
        final var tryBody = "        if (count < " + q.max() + ") {\n"
                + "            caps[" + slot + "] = count + 1;\n"
                + "            caps[" + (slot + 1) + "] = pos;\n"
                + "            var reached = m$" + inner
                + "(in, pos, start, end, anchoring, transparent, caps, depth, state);\n"
                + (independent ? "            if (reached >= 0) { reached = m$" + repeat
                        + "(in, reached, start, end, anchoring, transparent, caps, depth + 1, state); }\n" : "")
                + "            if (reached >= 0) {\n                return reached;\n            }\n"
                + snapshot.restore() + "        }\n";
        methods.add("    // Backtrack through both the repetitions and their inner alternatives.\n"
                + "    static int m$" + repeat + "(" + PARAMS + ") {\n"
                + "        final var count = caps[" + slot + "];\n" + snapshot.save()
                + (q.kind() == Ast.QuantifierKind.RELUCTANT ? tryContinuation + tryBody : tryBody + tryContinuation)
                + "        return -1;\n    }\n");
        return method(
                "Start a repeated group.",
                "        caps[" + slot + "] = 0;\n        caps[" + (slot + 1) + "] = -1;\n" + "        return m$"
                        + repeat + "(in, pos, start, end, anchoring, transparent, caps, depth, state);\n");
    }

    private static boolean deterministicGroupBody(final Ast node) {
        if (node instanceof Ast.Sequence sequence) {
            return sequence.nodes().stream().allMatch(Codegen::deterministicGroupBody);
        }
        if (node instanceof Ast.Group group) {
            return group.kind() == Ast.GroupKind.ATOMIC || deterministicGroupBody(group.node());
        }
        return node instanceof Ast.Literal || node instanceof Ast.CharClass || node instanceof Ast.Dot
                || node instanceof Ast.Anchor || node instanceof Ast.Lookaround || node instanceof Ast.BackReference
                || node instanceof Ast.LineBreak;
    }

    private String emitOptional(final Ast.Quantifier q, final String continuation) {
        // There is no iteration counter or empty-iteration guard for at most one body.
        // Keep the continuation inside the body so alternatives can still backtrack.
        final var inner = guardRequiredLiteral(q.node(), emit(q.node(), continuation));
        final var snapshot = optionalSnapshot(q.node(), continuation);
        final var first = q.kind() == Ast.QuantifierKind.RELUCTANT ? continuation : inner;
        final var second = q.kind() == Ast.QuantifierKind.RELUCTANT ? inner : continuation;
        return method(
                "Try an optional body without repetition slots, using a bounded capture snapshot.",
                snapshot.save() + "        final var reached = m$" + first
                        + "(in, pos, start, end, anchoring, transparent, caps, depth, state);\n"
                        + "        if (reached >= 0) {\n            return reached;\n        }\n"
                        + snapshot.restore()
                        + "        final var fallback = m$" + second
                        + "(in, pos, start, end, anchoring, transparent, caps, depth, state);\n"
                        + "        if (fallback < 0) {\n" + snapshot.restore() + "        }\n"
                        + "        return fallback;\n");
    }

    private record CaptureSnapshot(String save, String restore) {}

    private String guardRequiredLiteral(final Ast node, final String inner) {
        final var atoms = new ArrayList<Ast>();
        flattenLiteralGuardBody(node, atoms);
        if (atoms.isEmpty()
                || !(atoms.get(atoms.size() - 1) instanceof Ast.Literal literal)
                || literal.ignoreCase()
                || literal.codePoint() >= 128) {
            return inner;
        }
        final var tests = new ArrayList<String>();
        for (var i = 0; i < atoms.size() - 1; i++) {
            if (!(atoms.get(i) instanceof Ast.Quantifier q)
                    || q.min() != 0
                    || !q.openEnded()
                    || q.max() != Integer.MAX_VALUE) {
                return inner;
            }
            final var test = singleCharTest(q.node());
            if (test == null) {
                return inner;
            }
            tests.add(test);
        }
        // Restrict the fast path to ASCII so every run advances one code unit,
        // including at clipped region bounds. The literal uses its own flags;
        // case-insensitive literals, assertions, alternatives, atomic groups and
        // finite/nonzero-minimum runs deliberately retain the original matcher.
        final var body = new StringBuilder("        for (var scan = pos; scan < end; scan++) {\n")
                .append("            final var ch = in.charAt(scan);\n")
                .append("            if (ch >= 128 || ch == ")
                .append(literal.codePoint())
                .append(") {\n")
                .append("                ")
                .append(next(inner, "pos"))
                .append("            }\n        }\n")
                .append("        if (state != null) {\n            var cursor = pos;\n");
        // With the literal absent, all choices fail. For zero-minimum character
        // runs, greedily extending each run in turn reaches the farthest possible
        // position: moving a run's start right within its accepted prefix cannot
        // shorten its endpoint. Thus this linear scan observes end iff exhaustive
        // backtracking would. There are no assertions here to set requireEnd, and
        // no successful body whose captures could escape.
        for (final var test : tests) {
            body.append("            while (cursor < end) {\n")
                    .append("                final var cp = in.charAt(cursor);\n")
                    .append("                if (!( ")
                    .append(test)
                    .append(")) { break; }\n")
                    .append("                cursor++;\n            }\n");
        }
        body.append("            if (cursor == end) { state[0] = 1; }\n        }\n        return -1;\n");
        return method("Reject an absent required literal without entering optional backtracking.", body.toString());
    }

    private static void flattenLiteralGuardBody(final Ast node, final List<Ast> atoms) {
        if (node instanceof Ast.Sequence sequence) {
            for (final var child : sequence.nodes()) {
                flattenLiteralGuardBody(child, atoms);
            }
        } else if (node instanceof Ast.Group group && group.kind() != Ast.GroupKind.ATOMIC) {
            flattenLiteralGuardBody(group.node(), atoms);
        } else {
            atoms.add(node);
        }
    }

    private CaptureSnapshot optionalSnapshot(final Ast node, final String continuation) {
        // Only a terminal continuation is known not to write earlier captures.
        // All other continuations, including enclosing repetition tails and group
        // ends, retain the original conservative snapshot.
        if (captureFree || !CONTINUE_NOW.equals(continuation) && !continuation.equals(regionEndContinuation)) {
            return captureSnapshot();
        }
        final var slots = new ArrayList<Integer>();
        collectCaptureSlots(node, slots);
        slots.removeAll(assertionCaptureSlots);
        // Keep every workspace slot: nested assertions/repetitions can update
        // them even when the group's capture offsets are read-only.
        for (var slot = 2 * (groupCount + 1); slot < workSize; slot++) {
            slots.add(slot);
        }
        return slots.size() > 8 ? captureSnapshot() : scalarSnapshot(slots);
    }

    private static void collectCaptureSlots(final Ast node, final List<Integer> slots) {
        if (node instanceof Ast.Group group) {
            if (group.capturing()) {
                slots.add(2 * group.index());
                slots.add(2 * group.index() + 1);
            }
            collectCaptureSlots(group.node(), slots);
        } else if (node instanceof Ast.Sequence sequence) {
            for (final var child : sequence.nodes()) {
                collectCaptureSlots(child, slots);
            }
        } else if (node instanceof Ast.Alternation alternation) {
            for (final var child : alternation.alternatives()) {
                collectCaptureSlots(child, slots);
            }
        } else if (node instanceof Ast.Quantifier quantifier) {
            collectCaptureSlots(quantifier.node(), slots);
        } else if (node instanceof Ast.Lookaround lookaround) {
            collectCaptureSlots(lookaround.node(), slots);
        }
    }

    private CaptureSnapshot captureSnapshot() {
        // Group zero belongs to Matcher. All reachable work slots have already
        // been allocated: continuations are emitted first, enclosing loops reserve
        // their slots before emitting their bodies. Later entry points are disjoint.
        final var first = captureFree ? 2 * (groupCount + 1) : 2;
        // Bound generated bytecode/local growth, rather than unrolling large patterns.
        if (workSize - first > 8) {
            final var restore = new StringBuilder("        if (saved != null) {\n");
            var from = first;
            while (from < workSize) {
                if (assertionCaptureSlots.contains(from)) {
                    from++;
                    continue;
                }
                var to = from + 1;
                while (to < workSize && !assertionCaptureSlots.contains(to)) {
                    to++;
                }
                restore.append("            System.arraycopy(saved, ").append(from)
                        .append(", caps, ").append(from).append(", ").append(to - from).append(");\n");
                from = to;
            }
            return new CaptureSnapshot(
                    "        final var saved = caps == null ? null : caps.clone();\n",
                    restore.append("        }\n").toString());
        }
        final var slots = new ArrayList<Integer>();
        for (var slot = first; slot < workSize; slot++) {
            if (!assertionCaptureSlots.contains(slot)) {
                slots.add(slot);
            }
        }
        return scalarSnapshot(slots);
    }

    private static CaptureSnapshot scalarSnapshot(final List<Integer> slots) {
        final var save = new StringBuilder();
        final var restore = new StringBuilder();
        for (final var slot : slots) {
            save.append("        final var saved")
                    .append(slot)
                    .append(" = caps == null ? -1 : caps[")
                    .append(slot)
                    .append("];\n");
            restore.append("            caps[")
                    .append(slot)
                    .append("] = saved")
                    .append(slot)
                    .append(";\n");
        }
        return new CaptureSnapshot(
                save.toString(),
                restore.length() == 0 ? "" : "        if (caps != null) {\n" + restore + "        }\n");
    }

    // ------------------------------------------------------------------ class tests

    private static void collectAssertionCaptureSlots(final Ast node, final List<Integer> slots) {
        if (node instanceof Ast.Lookaround lookaround) {
            collectCaptureSlots(lookaround.node(), slots);
        } else if (node instanceof Ast.Group group) {
            collectAssertionCaptureSlots(group.node(), slots);
        } else if (node instanceof Ast.Sequence sequence) {
            sequence.nodes().forEach(child -> collectAssertionCaptureSlots(child, slots));
        } else if (node instanceof Ast.Alternation alternation) {
            alternation.alternatives().forEach(child -> collectAssertionCaptureSlots(child, slots));
        } else if (node instanceof Ast.Quantifier quantifier) {
            collectAssertionCaptureSlots(quantifier.node(), slots);
        }
    }

    private static boolean supplementaryClass(final Ast.CharClass cc) {
        return cc.negated()
                || cc.elements().stream().anyMatch(element -> {
                    if (element instanceof Ast.ClassElement.Single single) {
                        return single.codePoint() >= Character.MIN_SUPPLEMENTARY_CODE_POINT
                                || Character.isSurrogate((char) single.codePoint());
                    }
                    if (element instanceof Ast.ClassElement.Range range) {
                        return range.end() >= Character.MIN_SUPPLEMENTARY_CODE_POINT
                                || range.start() <= Character.MAX_SURROGATE && range.end() >= Character.MIN_SURROGATE;
                    }
                    if (element instanceof Ast.ClassElement.Nested nested) {
                        return supplementaryClass(nested.charClass());
                    }
                    if (element instanceof Ast.ClassElement.Intersection intersection) {
                        return intersection.operands().stream().anyMatch(Codegen::supplementaryClass);
                    }
                    if (element instanceof Ast.ClassElement.Predefined predefined) {
                        return switch (predefined.name()) {
                            case "d", "w", "s" -> predefined.unicode();
                            case "h", "v", "R" -> false;
                            default -> true;
                        };
                    }
                    return true;
                });
    }

    private String classTest(final Ast.CharClass charClass) {
        // A small union of intervals needs no bitmap load or indexed bit test.
        if (charClass.elements().size() <= 2
                && charClass.elements().stream()
                        .allMatch(element -> element instanceof Ast.ClassElement.Single
                                || element instanceof Ast.ClassElement.Range)) {
            final var tests = new ArrayList<String>();
            for (final var element : charClass.elements()) {
                if (element instanceof Ast.ClassElement.Single single) {
                    tests.add(singletonTest(single.codePoint(), charClass));
                } else if (element instanceof Ast.ClassElement.Range range) {
                    tests.add(foldTest("(cp >= " + range.start() + " && cp <= " + range.end() + ")", charClass));
                }
            }
            final var joined = tests.isEmpty() ? "false" : String.join(" || ", tests);
            return charClass.negated() ? "!(" + joined + ")" : joined;
        }
        final var parts = new ArrayList<String>();
        final var bitmap = new long[CharClass.BITMAP_SIZE];
        var hasAscii = false;
        for (final var element : charClass.elements()) {
            if (element instanceof Ast.ClassElement.Single single) {
                if (single.codePoint() < CharClass.ASCII_SIZE) {
                    CharClass.add(bitmap, single.codePoint());
                    hasAscii = true;
                } else {
                    parts.add(singletonTest(single.codePoint(), charClass));
                }
            } else if (element instanceof Ast.ClassElement.Range range) {
                if (range.start() < CharClass.ASCII_SIZE) {
                    for (var c = range.start(); c <= Math.min(range.end(), CharClass.ASCII_SIZE - 1); c++) {
                        CharClass.add(bitmap, c);
                    }
                    hasAscii = true;
                }
                if (range.end() >= CharClass.ASCII_SIZE) {
                    parts.add(foldTest("(cp >= " + range.start() + " && cp <= " + range.end() + ")", charClass));
                }
            } else if (element instanceof Ast.ClassElement.Nested nested) {
                parts.add("(" + classTest(nested.charClass()) + ")");
            } else if (element instanceof Ast.ClassElement.Intersection intersection) {
                final var operands = new ArrayList<String>();
                for (final var operand : intersection.operands()) {
                    operands.add("(" + classTest(operand) + ")");
                }
                parts.add("(" + String.join(" && ", operands) + ")");
            } else if (element instanceof Ast.ClassElement.Predefined predefined) {
                parts.add(predefinedTest(predefined, "cp"));
            } else if (element instanceof Ast.ClassElement.Property property) {
                UnicodeProperties.of(property.name(), charClass.unicodeCharacterClass());
                final var name = field(
                        "PROPERTY_" + normalize(property.name()),
                        "UnicodeProperties.of(" + stringLiteral(property.name()) + ", "
                                + charClass.unicodeCharacterClass() + ")");
                final var propertyTest = foldTest(name + ".test(cp)", charClass);
                parts.add(property.negated() ? "!(" + propertyTest + ")" : propertyTest);
            }
        }
        final var tests = new ArrayList<String>();
        if (hasAscii) {
            final var name = field("CLASS_" + fields.size(), "new long[]{" + bitmap[0] + "L, " + bitmap[1] + "L}");
            tests.add(foldTest("CharClass.in(" + name + ", cp)", charClass));
        }
        tests.addAll(parts);
        final var joined = tests.isEmpty() ? "false" : String.join(" || ", tests);
        return charClass.negated() ? "!(" + joined + ")" : joined;
    }

    private String singletonTest(final int codePoint, final Ast.CharClass charClass) {
        return charClass.ignoreCase()
                ? "CaseFolding.equalsIgnoreCase(" + codePoint + ", cp, " + charClass.unicodeCase() + ")"
                : "cp == " + codePoint;
    }

    private String foldTest(final String test, final Ast.CharClass charClass) {
        if (!charClass.ignoreCase()) {
            return test;
        }
        final var upper =
                charClass.unicodeCase() ? "Character.toUpperCase(cp)" : "(cp >= 'a' && cp <= 'z' ? cp - 32 : cp)";
        final var lower = charClass.unicodeCase()
                ? "Character.toLowerCase(Character.toUpperCase(cp))"
                : "(cp >= 'A' && cp <= 'Z' ? cp + 32 : cp)";
        return "(" + test + " || " + test.replace("cp", upper) + " || " + test.replace("cp", lower) + ")";
    }

    private String predefinedTest(final Ast.ClassElement.Predefined predefined, final String value) {
        return switch (predefined.name()) {
            case "d" ->
                predefined.unicode()
                        ? "Character.isDigit(" + value + ")"
                        : "(" + value + " >= '0' && " + value + " <= '9')";
            case "D" ->
                predefined.unicode()
                        ? "!Character.isDigit(" + value + ")"
                        : "!(" + value + " >= '0' && " + value + " <= '9')";
            case "w" ->
                predefined.unicode()
                        ? "MatchSupport.isUnicodeWord(" + value + ")"
                        : "MatchSupport.isAsciiWord(" + value + ")";
            case "W" ->
                predefined.unicode()
                        ? "!MatchSupport.isUnicodeWord(" + value + ")"
                        : "!MatchSupport.isAsciiWord(" + value + ")";
            case "s" ->
                predefined.unicode()
                        ? "MatchSupport.isUnicodeSpace(" + value + ")"
                        : "MatchSupport.isAsciiSpace(" + value + ")";
            case "S" ->
                predefined.unicode()
                        ? "!MatchSupport.isUnicodeSpace(" + value + ")"
                        : "!MatchSupport.isAsciiSpace(" + value + ")";
            case "h" ->
                "(" + value + " == '\\t' || " + value + " == ' ' || " + value
                        + " == 0x180E || MatchSupport.isSpaceSeparator(" + value + "))";
            case "H" ->
                "!(" + value + " == '\\t' || " + value + " == ' ' || " + value
                        + " == 0x180E || MatchSupport.isSpaceSeparator(" + value + "))";
            case "v" -> "MatchSupport.isVerticalSpace(" + value + ")";
            case "V" -> "!MatchSupport.isVerticalSpace(" + value + ")";
            case "R" -> "MatchSupport.isVerticalSpace(" + value + ")";
            default -> throw new IllegalStateException("Unsupported predefined class: " + predefined.name());
        };
    }

    private String singleCharTest(final Ast node) {
        if (node instanceof Ast.Literal literal) {
            return literal.ignoreCase()
                    ? "CaseFolding.equalsIgnoreCase(" + literal.codePoint() + ", cp, " + literal.unicodeCase() + ")"
                    : "cp == " + literal.codePoint();
        }
        if (node instanceof Ast.CharClass charClass) {
            return classTest(charClass);
        }
        if (node instanceof Ast.Dot dot) {
            return dot.dotAll() ? "true" : dot.unixLines() ? "(cp != '\\n')" : "!MatchSupport.isLineTerminator(cp)";
        }
        return null;
    }

    // ------------------------------------------------------------------ helpers

    private String field(final String base, final String initializer) {
        final var type = initializer.startsWith("new long[]") ? "long[]" : "java.util.function.IntPredicate";
        final var key = List.of(type, initializer);
        final var existing = internedFields.get(key);
        if (existing != null) {
            return existing;
        }
        final var name = normalize(base).toUpperCase(Locale.ROOT);
        final var unique = fields.containsKey(name) ? name + "$" + fields.size() : name;
        fields.put(unique, "    private static final " + type + " " + unique + " = " + initializer + ";");
        internedFields.put(key, unique);
        return unique;
    }

    private String newMethod() {
        return String.valueOf(nextMethod++);
    }

    private static String describe(final int codePoint) {
        return switch (codePoint) {
            case '\n' -> "a line feed";
            case '\t' -> "a tab";
            case '\r' -> "a carriage return";
            case ' ' -> "a space";
            default ->
                codePoint < 32
                        ? String.format(Locale.ROOT, "the control character 0x%02X", codePoint)
                        : "'" + new String(Character.toChars(codePoint)) + "'";
        };
    }

    private static String describeClass(final Ast.CharClass charClass) {
        final var out = new StringBuilder(charClass.negated() ? "[^" : "[");
        for (final var element : charClass.elements()) {
            if (element instanceof Ast.ClassElement.Single single) {
                out.appendCodePoint(single.codePoint());
            } else if (element instanceof Ast.ClassElement.Range range) {
                out.appendCodePoint(range.start()).append('-').appendCodePoint(range.end());
            } else {
                out.append("...");
            }
        }
        return out.append(']').toString();
    }

    private static String anchorName(final Ast.AnchorKind kind) {
        return switch (kind) {
            case CARET -> "^";
            case DOLLAR -> "$";
            case BEGIN_INPUT -> "\\A";
            case END_INPUT -> "\\z";
            case END_INPUT_OR_LINE -> "\\Z";
            case END_OF_PREVIOUS_MATCH -> "\\G";
            case WORD_BOUNDARY -> "\\b";
            case NON_WORD_BOUNDARY -> "\\B";
            case GRAPHEME_BOUNDARY -> "\\b{g}";
        };
    }

    private static String escape(final char value) {
        return switch (value) {
            case '\'' -> "\\'";
            case '\\' -> "\\\\";
            case '\n' -> "\\n";
            case '\r' -> "\\r";
            case '\t' -> "\\t";
            default -> String.valueOf(value);
        };
    }

    static String stringLiteral(final String value) {
        final var out = new StringBuilder(value.length() + 2).append('"');
        for (var i = 0; i < value.length(); i++) {
            final var current = value.charAt(i);
            switch (current) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (current < 32 || Character.isSurrogate(current)) {
                        out.append(String.format(Locale.ROOT, "\\u%04x", (int) current));
                    } else {
                        out.append(current);
                    }
                }
            }
        }
        return out.append('"').toString();
    }

    private static String normalize(final String value) {
        final var out = new StringBuilder(value.length());
        for (var i = 0; i < value.length(); i++) {
            final var current = value.charAt(i);
            out.append(Character.isLetterOrDigit(current) ? current : '_');
        }
        return out.toString();
    }

    private static boolean containsPreviousEnd(final Ast node) {
        if (node instanceof Ast.Anchor anchor && anchor.kind() == Ast.AnchorKind.END_OF_PREVIOUS_MATCH) {
            return true;
        }
        if (node instanceof Ast.Sequence sequence) {
            return sequence.nodes().stream().anyMatch(Codegen::containsPreviousEnd);
        }
        if (node instanceof Ast.Alternation alternation) {
            return alternation.alternatives().stream().anyMatch(Codegen::containsPreviousEnd);
        }
        if (node instanceof Ast.Group group) {
            return containsPreviousEnd(group.node());
        }
        if (node instanceof Ast.Quantifier quantifier) {
            return containsPreviousEnd(quantifier.node());
        }
        if (node instanceof Ast.Lookaround lookaround) {
            return containsPreviousEnd(lookaround.node());
        }
        return false;
    }

    private static boolean containsBackReference(final Ast node) {
        if (node instanceof Ast.BackReference) {
            return true;
        }
        if (node instanceof Ast.Sequence sequence) {
            return sequence.nodes().stream().anyMatch(Codegen::containsBackReference);
        }
        if (node instanceof Ast.Alternation alternation) {
            return alternation.alternatives().stream().anyMatch(Codegen::containsBackReference);
        }
        if (node instanceof Ast.Group group) {
            return containsBackReference(group.node());
        }
        if (node instanceof Ast.Quantifier quantifier) {
            return containsBackReference(quantifier.node());
        }
        if (node instanceof Ast.Lookaround lookaround) {
            return containsBackReference(lookaround.node());
        }
        return false;
    }

    static String literalPrefix(final Ast node) {
        final var literal = new StringBuilder();
        final var completeLiteral = collectSafeLiteralPrefix(node, literal);
        if (completeLiteral || literal.length() == 0) {
            // Keep complete-literal scanners compact for caller inlining.
            literal.setLength(0);
            // Preserve existing scanners outside the safe-prefix extension's scope.
            collectLiteralPrefix(node, literal);
        }
        return literal.toString();
    }

    /**
     * Appends the guaranteed leading literal run and returns whether the entire
     * subtree was that run. Only a fully collected child permits crossing to its
     * next sibling; length or nullability alone cannot establish that fact.
     */
    private static boolean collectSafeLiteralPrefix(final Ast node, final StringBuilder literal) {
        if (plainBmpLiteral(node)) {
            literal.append((char) ((Ast.Literal) node).codePoint());
            return true;
        }
        if (node instanceof Ast.Sequence sequence) {
            for (final var child : sequence.nodes()) {
                if (!collectSafeLiteralPrefix(child, literal)) {
                    return false;
                }
            }
            return true;
        }
        if (node instanceof Ast.Group group
                && (group.kind() == Ast.GroupKind.CAPTURING || group.kind() == Ast.GroupKind.NON_CAPTURING)) {
            return collectSafeLiteralPrefix(group.node(), literal);
        }
        // Assertions may observe the end or write captures. Quantifiers, choices,
        // folded literals and surrogate atoms need separate proofs; stop here.
        return false;
    }

    private static void collectLiteralPrefix(final Ast node, final StringBuilder literal) {
        if (node instanceof Ast.Literal value && !value.ignoreCase()) {
            literal.appendCodePoint(value.codePoint());
            return;
        }
        if (node instanceof Ast.Sequence sequence) {
            for (final var child : sequence.nodes()) {
                collectLiteralPrefix(child, literal);
                // only a zero width assertion may be crossed: a node which can be skipped
                // but can also consume, such as "a?", would make the literal a guess
                if (child.minLength() > 0 || child.maxLength() > 0) {
                    return;
                }
            }
            return;
        }
        if (node instanceof Ast.Group group) {
            collectLiteralPrefix(group.node(), literal);
        }
    }
}
