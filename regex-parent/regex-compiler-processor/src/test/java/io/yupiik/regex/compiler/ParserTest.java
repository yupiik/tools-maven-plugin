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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.yupiik.regex.api.RegexFlags;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;

class ParserTest {
    @Test
    void literalModeBypassesAllSyntaxAndCommentsButKeepsCaseFlags() {
        final var text = "(?m)[a]\\Q.*+|^$ #\n\uD83D\uDE00";
        final var result = Parser.parse(
                text,
                RegexFlags.LITERAL.mask()
                        | RegexFlags.CASE_INSENSITIVE.mask()
                        | RegexFlags.UNICODE_CASE.mask()
                        | RegexFlags.COMMENTS.mask());
        final var nodes = assertInstanceOf(Ast.Sequence.class, result.ast()).nodes();
        assertEquals(
                text.codePoints()
                        .mapToObj(cp -> new Ast.Literal(cp, true, true))
                        .toList(),
                nodes);
        assertEquals(0, result.groupCount());
        assertEquals(text.length(), result.ast().minLength());
        assertEquals(text.length(), result.ast().maxLength());
        assertEquals(Ast.EMPTY, Parser.parse("", RegexFlags.LITERAL.mask()).ast());
    }

    @Test
    void supplementaryLiteralIsOneCompleteAtom() {
        final var ast = Parser.parse("\uD83D\uDE00+", 0).ast();
        final var repeated = assertInstanceOf(Ast.Quantifier.class, ast);
        assertEquals(new Ast.Literal(0x1f600, false, false), repeated.node());
        assertEquals(2, repeated.minLength());
    }

    @Test
    void quotedBackslashesAreLiteralAndOnlyLastAtomRepeats() {
        final var ast = Parser.parse("\\Qa\\b\uD83D\uDE00\\E+", RegexFlags.CASE_INSENSITIVE.mask())
                .ast();
        assertEquals(
                new Ast.Sequence(List.of(
                        new Ast.Literal('a', true, false),
                        new Ast.Literal('\\', true, false),
                        new Ast.Literal('b', true, false),
                        new Ast.Quantifier(
                                new Ast.Literal(0x1f600, true, false),
                                1,
                                Integer.MAX_VALUE,
                                Ast.QuantifierKind.GREEDY))),
                ast);
    }

    @Test
    void quoteCanRunToEndAndDoesNotInterpretCommentsOrMetacharacters() {
        final var text = "a\\b #.*";
        final var ast = Parser.parse("\\Q" + text, RegexFlags.COMMENTS.mask()).ast();
        assertEquals(
                text.codePoints()
                        .mapToObj(cp -> new Ast.Literal(cp, false, false))
                        .toList(),
                assertInstanceOf(Ast.Sequence.class, ast).nodes());
        assertEquals(Ast.EMPTY, Parser.parse("\\Q\\E", 0).ast());
    }

    @Test
    void commentsAreSkippedBeforeQuantifiersAndTheirSuffixes() {
        final var ast = Parser.parse("a # comment\n + # suffix\n ?", RegexFlags.COMMENTS.mask())
                .ast();
        assertEquals(
                new Ast.Quantifier(
                        new Ast.Literal('a', false, false), 1, Integer.MAX_VALUE, Ast.QuantifierKind.RELUCTANT),
                ast);
        assertInstanceOf(Ast.Sequence.class, Parser.parse("a +", 0).ast());
    }

    @Test
    void commentsInClassesPreserveEscapedWhitespaceAndHash() {
        final var ast = assertInstanceOf(
                Ast.CharClass.class,
                Parser.parse("[ a - # range\n z \\  \\# ]", RegexFlags.COMMENTS.mask())
                        .ast());
        assertEquals(
                List.of(
                        new Ast.ClassElement.Range('a', 'z'),
                        new Ast.ClassElement.Single(' '),
                        new Ast.ClassElement.Single('#')),
                ast.elements());
        assertEquals(
                List.of(new Ast.ClassElement.Single('a'), new Ast.ClassElement.Single('-')),
                assertInstanceOf(
                                Ast.CharClass.class,
                                Parser.parse("[a- ]", RegexFlags.COMMENTS.mask())
                                        .ast())
                        .elements());
    }

    @Test
    void anchorFlagsAreLocalAndRestoredAfterGroups() {
        final var ast = assertInstanceOf(
                Ast.Sequence.class, Parser.parse("^(?m:$)(?d)\\Z(?-d:\\b)$", 0).ast());
        assertEquals(new Ast.Anchor(Ast.AnchorKind.CARET, 0), ast.nodes().get(0));
        assertEquals(
                new Ast.Anchor(Ast.AnchorKind.DOLLAR, RegexFlags.MULTILINE.mask()),
                assertInstanceOf(Ast.Group.class, ast.nodes().get(1)).node());
        assertEquals(
                new Ast.Anchor(Ast.AnchorKind.END_INPUT_OR_LINE, RegexFlags.UNIX_LINES.mask()),
                ast.nodes().get(2));
        assertEquals(
                new Ast.Anchor(Ast.AnchorKind.WORD_BOUNDARY, 0),
                assertInstanceOf(Ast.Group.class, ast.nodes().get(3)).node());
        assertEquals(
                new Ast.Anchor(Ast.AnchorKind.DOLLAR, RegexFlags.UNIX_LINES.mask()),
                ast.nodes().get(4));
        assertEquals(0, new Ast.Anchor(Ast.AnchorKind.BEGIN_INPUT).flags());
    }

    @Test
    void unicodeCharacterClassImpliesUnicodeCase() {
        assertEquals(
                new Ast.Literal('a', true, true),
                Parser.parse("a", RegexFlags.CASE_INSENSITIVE.mask() | RegexFlags.UNICODE_CHARACTER_CLASS.mask())
                        .ast());
        assertEquals(new Ast.Literal('a', true, true), Parser.parse("(?iU)a", 0).ast());
    }

    @Test
    void rejectsUnsupportedAndUnknownFlagsEvenForLiteralPatterns() {
        assertThrows(Parser.PatternSyntaxException.class, () -> Parser.parse("a", 0x80));
        assertThrows(Parser.PatternSyntaxException.class, () -> Parser.parse("a", RegexFlags.LITERAL.mask() | 0x200));
        assertThrows(Parser.PatternSyntaxException.class, () -> Parser.parse("(?q)a", 0));
        assertThrows(Parser.PatternSyntaxException.class, () -> Parser.parse("(?c)a", 0));
    }

    @Test
    void nestedClassesAreUnionElementsAndIntersectionsHaveUnionOperands() {
        final var ast = assertInstanceOf(
                Ast.CharClass.class, Parser.parse("[a-d[m-p]&&[^bc]&&[a-z]]", 0).ast());
        final var intersection = assertInstanceOf(
                Ast.ClassElement.Intersection.class, ast.elements().get(0));
        assertEquals(3, intersection.operands().size());
        assertEquals(
                new Ast.ClassElement.Range('a', 'd'),
                intersection.operands().get(0).elements().get(0));
        final var union = assertInstanceOf(
                Ast.ClassElement.Nested.class,
                intersection.operands().get(0).elements().get(1));
        assertEquals(
                List.of(new Ast.ClassElement.Range('m', 'p')), union.charClass().elements());
        final var subtraction = assertInstanceOf(
                Ast.ClassElement.Nested.class,
                intersection.operands().get(1).elements().get(0));
        assertTrue(subtraction.charClass().negated());
        assertEquals(
                List.of(new Ast.ClassElement.Single('b'), new Ast.ClassElement.Single('c')),
                subtraction.charClass().elements());
        assertTrue(Ast.firstChars(ast).isEmpty());
    }

    @Test
    void intersectionBindsLessTightlyThanUnionAndOuterNegationIsPreserved() {
        final var ast = assertInstanceOf(
                Ast.CharClass.class, Parser.parse("[^ab&&bc]", 0).ast());
        assertTrue(ast.negated());
        final var intersection = assertInstanceOf(
                Ast.ClassElement.Intersection.class, ast.elements().get(0));
        assertEquals(
                List.of(new Ast.ClassElement.Single('a'), new Ast.ClassElement.Single('b')),
                intersection.operands().get(0).elements());
        assertEquals(
                List.of(new Ast.ClassElement.Single('b'), new Ast.ClassElement.Single('c')),
                intersection.operands().get(1).elements());
        assertThrows(Parser.PatternSyntaxException.class, () -> Parser.parse("[a[b]", 0));
        assertThrows(Parser.PatternSyntaxException.class, () -> Parser.parse("[z-a]", 0));
    }

    @Test
    void lengthsSaturateInsteadOfOverflowing() {
        final var repeated = Parser.parse("(?:ab){2147483646}", 0).ast();
        assertEquals(Integer.MAX_VALUE, repeated.minLength());
        assertEquals(Integer.MAX_VALUE, repeated.maxLength());
        final var sequence = Parser.parse("a{2147483646}bb", 0).ast();
        assertEquals(Integer.MAX_VALUE, sequence.minLength());
        assertEquals(Integer.MAX_VALUE, sequence.maxLength());
        assertEquals(0, Parser.parse("(?:a*){0}", 0).ast().maxLength());
        assertEquals(0, Parser.parse("(?:)*", 0).ast().maxLength());
    }

    @Test
    void classesAndDotsHaveConservativeUtf16Bounds() {
        for (final var pattern : List.of(".", "[a]", "[^a]", "\\w", "\\p{L}")) {
            final var ast = Parser.parse(pattern, 0).ast();
            assertEquals(1, ast.minLength(), pattern);
            assertEquals(2, ast.maxLength(), pattern);
        }
        assertEquals(
                2,
                Parser.parse("(?<=.)", 0).ast() instanceof Ast.Lookaround lookaround
                        ? lookaround.node().maxLength()
                        : -1);
    }

    @Test
    void firstCharactersNeverExcludeCaseVariantsOrUnknownNullablePrefixes() {
        assertEquals(Set.of((int) 'a'), Ast.firstChars(Parser.parse("ab", 0).ast()));
        assertTrue(Ast.firstChars(
                        Parser.parse("a", RegexFlags.CASE_INSENSITIVE.mask()).ast())
                .isEmpty());
        assertTrue(Ast.firstChars(Parser.parse("a?b", 0).ast()).isEmpty());
        assertTrue(Ast.firstChars(Parser.parse("[a[b]]", 0).ast()).isEmpty());
    }

    @Test
    void incompleteHexAndOctalAreDiagnostics() {
        assertThrows(Parser.PatternSyntaxException.class, () -> Parser.parse("\\x4", 0));
        assertThrows(Parser.PatternSyntaxException.class, () -> Parser.parse("\\0", 0));
    }

    @Test
    void forwardNumericReferencesUseFinalGroupIndices() {
        final var pattern = "(?:\\2|(a)(b))+";
        final var result = Parser.parse(pattern, 0);
        assertEquals(Pattern.compile(pattern).matcher("").groupCount(), result.groupCount());
        final var repetition = assertInstanceOf(Ast.Quantifier.class, result.ast());
        final var group = assertInstanceOf(Ast.Group.class, repetition.node());
        final var alternatives =
                assertInstanceOf(Ast.Alternation.class, group.node()).alternatives();
        assertEquals(new Ast.BackReference(2, null, false, false), alternatives.get(0));
        // A forward reference can match a capture from a previous repetition.
        assertTrue(Pattern.compile(pattern).matcher("abb").matches());
        assertFalse(Pattern.compile("\\2(a)(b)").matcher("bab").matches());
        assertEquals(
                new Ast.BackReference(2, null, false, false),
                assertInstanceOf(
                                Ast.Sequence.class, Parser.parse("\\2(a)(b)", 0).ast())
                        .nodes()
                        .get(0));
        final var self =
                assertInstanceOf(Ast.Group.class, Parser.parse("(\\1)", 0).ast());
        assertEquals(new Ast.BackReference(1, null, false, false), self.node());
        assertFalse(Pattern.compile("(\\1)").matcher("").matches());
    }

    @Test
    void undefinedNumericReferencesAreLegalButNeverMatch() {
        for (var digit = 1; digit <= 9; digit++) {
            final var pattern = "\\" + digit;
            final var result = Parser.parse(pattern, 0);
            final var oracle = Pattern.compile(pattern);
            assertEquals(oracle.matcher("").groupCount(), result.groupCount(), pattern);
            assertEquals(new Ast.BackReference(digit, null, false, false), result.ast(), pattern);
            for (final var input : List.of("", "a", String.valueOf(digit), "\u0001")) {
                assertFalse(oracle.matcher(input).find(), pattern);
            }
        }
        final var result = Parser.parse("(a)\\9", 0);
        assertEquals(1, result.groupCount());
        assertEquals(
                new Ast.BackReference(9, null, false, false),
                assertInstanceOf(Ast.Sequence.class, result.ast()).nodes().get(1));
        assertFalse(Pattern.compile("(a)\\9").matcher("a9").matches());
    }

    @Test
    void numericTokenTruncationUsesGroupsSeenSoFarNotFinalCount() {
        final var groups = "(a)(b)(c)(d)(e)(f)(g)(h)(i)(j)(k)(l)";
        for (final var token : List.of("12", "123", "129", "130", "999999999999999999999999")) {
            final var reference = token.startsWith("12") ? 12 : token.startsWith("13") ? 1 : 9;
            final var consumed = reference == 12 ? 2 : 1;
            final var tail = token.substring(consumed);
            final var pattern = groups + "\\" + token;
            final var result = Parser.parse(pattern, 0);
            final var nodes = assertInstanceOf(Ast.Sequence.class, result.ast()).nodes();
            assertEquals(12, result.groupCount());
            assertEquals(new Ast.BackReference(reference, null, false, false), nodes.get(12), pattern);
            assertEquals(
                    tail.codePoints()
                            .mapToObj(cp -> new Ast.Literal(cp, false, false))
                            .toList(),
                    nodes.subList(13, nodes.size()),
                    pattern);
            final var captured = String.valueOf((char) ('a' + reference - 1));
            assertTrue(
                    Pattern.compile(pattern)
                            .matcher("abcdefghijkl" + captured + tail)
                            .matches(),
                    pattern);
        }
        final var forward = "(?:\\12|" + groups + ")+";
        final var result = Parser.parse(forward, 0);
        assertEquals(12, result.groupCount());
        final var repeated = assertInstanceOf(Ast.Quantifier.class, result.ast());
        final var group = assertInstanceOf(Ast.Group.class, repeated.node());
        final var choice = assertInstanceOf(Ast.Alternation.class, group.node());
        assertEquals(
                new Ast.Sequence(
                        List.of(new Ast.BackReference(1, null, false, false), new Ast.Literal('2', false, false))),
                choice.alternatives().get(0));
        assertTrue(Pattern.compile(forward).matcher("abcdefghijkla2").matches());
        assertFalse(Pattern.compile(forward).matcher("abcdefghijkll").matches());
    }

    @Test
    void numericReferenceBoundariesAgreeWithJdkThrough64Groups() {
        for (var count = 0; count <= 64; count++) {
            for (final var token : List.of("10", "12", "64", "65", "123", "2147483648")) {
                var reference = token.charAt(0) - '0';
                var consumed = 1;
                while (consumed < token.length()) {
                    final var candidate = reference * 10L + token.charAt(consumed) - '0';
                    if (candidate > count) {
                        break;
                    }
                    reference = (int) candidate;
                    consumed++;
                }
                final var pattern = "(a)".repeat(count) + "\\" + token;
                final var result = Parser.parse(pattern, 0);
                final var nodes =
                        assertInstanceOf(Ast.Sequence.class, result.ast()).nodes();
                final var tail = token.substring(consumed);
                assertEquals(count, result.groupCount(), pattern);
                assertEquals(new Ast.BackReference(reference, null, false, false), nodes.get(count), pattern);
                assertEquals(
                        tail.codePoints()
                                .mapToObj(cp -> new Ast.Literal(cp, false, false))
                                .toList(),
                        nodes.subList(count + 1, nodes.size()),
                        pattern);
                final var oracle = Pattern.compile(pattern);
                assertEquals(count, oracle.matcher("").groupCount(), pattern);
                assertEquals(
                        reference <= count,
                        oracle.matcher("a".repeat(count) + "a" + tail).matches(),
                        pattern);
            }
        }
    }

    @Test
    void truncatedNumericSuffixIsAnIndependentQuantifiableLiteral() {
        final var pattern = "(a)\\12+";
        final var nodes = assertInstanceOf(
                        Ast.Sequence.class, Parser.parse(pattern, 0).ast())
                .nodes();
        assertEquals(new Ast.BackReference(1, null, false, false), nodes.get(1));
        assertEquals(
                new Ast.Quantifier(new Ast.Literal('2', false, false), 1, Integer.MAX_VALUE, Ast.QuantifierKind.GREEDY),
                nodes.get(2));
        assertTrue(Pattern.compile(pattern).matcher("aa222").matches());
        final var insensitive = assertInstanceOf(
                Ast.Sequence.class, Parser.parse("(?iu)\\1(a)", 0).ast());
        assertEquals(
                new Ast.BackReference(1, null, true, true), insensitive.nodes().get(0));
        final var commented = "(?x)(a)(b)(c)(d)(e)(f)(g)(h)(i)(j)(k)(l)\\1 # digit\n 2";
        assertEquals(
                new Ast.BackReference(12, null, false, false),
                assertInstanceOf(Ast.Sequence.class, Parser.parse(commented, 0).ast())
                        .nodes()
                        .get(12));
        assertTrue(Pattern.compile(commented).matcher("abcdefghijkll").matches());
    }

    @Test
    void namedCharactersAreLiteralCodePointsInsideAndOutsideClasses() {
        for (final var name : List.of(
                "LATIN CAPITAL LETTER A", "latin capital letter a", " GRINNING FACE ", "CJK UNIFIED IDEOGRAPHS 4E00")) {
            final var codePoint = Character.codePointOf(name);
            final var escape = "\\N{" + name + "}";
            final var input = new String(Character.toChars(codePoint));
            assertTrue(Pattern.compile(escape).matcher(input).matches(), name);
            assertEquals(
                    new Ast.Literal(codePoint, false, false),
                    Parser.parse(escape, 0).ast());
            final var inClass = "[" + escape + "]";
            assertTrue(Pattern.compile(inClass).matcher(input).matches(), name);
            assertEquals(
                    List.of(new Ast.ClassElement.Single(codePoint)),
                    assertInstanceOf(
                                    Ast.CharClass.class,
                                    Parser.parse(inClass, 0).ast())
                            .elements());
        }
        assertEquals(
                new Ast.Literal('A', true, true),
                Parser.parse(
                                "\\N{LATIN CAPITAL LETTER A}",
                                RegexFlags.CASE_INSENSITIVE.mask() | RegexFlags.UNICODE_CASE.mask())
                        .ast());
        final var range = "[\\N{LATIN CAPITAL LETTER A}-\\N{LATIN CAPITAL LETTER Z}]";
        assertEquals(
                List.of(new Ast.ClassElement.Range('A', 'Z')),
                assertInstanceOf(Ast.CharClass.class, Parser.parse(range, 0).ast())
                        .elements());
        assertTrue(Pattern.compile(range).matcher("M").matches());
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void namedCharactersUseTheHostUnicodeDatabase() {
        final var pattern = "\\N{KAKTOVIK NUMERAL ZERO}";
        assertTrue(Pattern.compile(pattern)
                .matcher(new String(Character.toChars(0x1d2c0)))
                .matches());
        assertEquals(
                new Ast.Literal(0x1d2c0, false, false), Parser.parse(pattern, 0).ast());
    }

    @Test
    void graphemesHaveConservativeBoundsAndUnknownFirstCharacters() {
        final var ast =
                assertInstanceOf(Ast.Grapheme.class, Parser.parse("\\X", 0).ast());
        assertEquals(1, ast.minLength());
        assertEquals(Integer.MAX_VALUE, ast.maxLength());
        assertFalse(ast.nullable());
        assertTrue(ast.consuming());
        assertTrue(Ast.firstChars(ast).isEmpty());
        assertTrue(Ast.firstChars(Parser.parse("\\Xa", 0).ast()).isEmpty());
        assertTrue(Ast.firstChars(Parser.parse("\\X?a", 0).ast()).isEmpty());
        assertEquals(
                Set.of((int) 'a'), Ast.firstChars(Parser.parse("\\b{g}a", 0).ast()));
        assertInstanceOf(Ast.Quantifier.class, Parser.parse("\\X+", 0).ast());
        assertTrue(Pattern.compile("\\X").matcher("a\u0301").matches());
        final var boundary = assertInstanceOf(
                Ast.Anchor.class,
                Parser.parse("\\b{g}", RegexFlags.UNICODE_CHARACTER_CLASS.mask())
                        .ast());
        assertEquals(Ast.AnchorKind.GRAPHEME_BOUNDARY, boundary.kind());
        assertEquals(RegexFlags.UNICODE_CHARACTER_CLASS.mask() | RegexFlags.UNICODE_CASE.mask(), boundary.flags());
        assertEquals(0, boundary.minLength());
        assertEquals(0, boundary.maxLength());
        assertFalse(boundary.consuming());
        final var scoped = assertInstanceOf(
                Ast.Sequence.class, Parser.parse("(?m:\\b{g})\\b{g}", 0).ast());
        assertEquals(
                new Ast.Anchor(Ast.AnchorKind.GRAPHEME_BOUNDARY, RegexFlags.MULTILINE.mask()),
                assertInstanceOf(Ast.Group.class, scoped.nodes().get(0)).node());
        assertEquals(
                new Ast.Anchor(Ast.AnchorKind.GRAPHEME_BOUNDARY), scoped.nodes().get(1));
    }

    @Test
    void groupNamesAreAsciiAndNamedForwardReferencesRemainInvalid() {
        final var pattern = "(?<aZ09>x)\\k<aZ09>";
        final var result = Parser.parse(pattern, 0);
        assertEquals(1, result.namedGroups().get("aZ09"));
        assertEquals(
                new Ast.BackReference(-1, "aZ09", false, false),
                assertInstanceOf(Ast.Sequence.class, result.ast()).nodes().get(1));
        assertTrue(Pattern.compile(pattern).matcher("xx").matches());
        final var commented = "(?x)(?< a Z 0 9 >x)\\k< a Z 0 9 >";
        assertEquals(result.namedGroups(), Parser.parse(commented, 0).namedGroups());
        assertTrue(Pattern.compile(commented).matcher("xx").matches());
        for (final var invalid : List.of(
                "(?<>x)",
                "(?<0a>x)",
                "(?<a_b>x)",
                "(?<\u00e9>x)",
                "(?<a\u00e9>x)",
                "(?<a\u0661>x)",
                "(?<a>x)(?<a>y)",
                "\\k<a>(?<a>x)",
                "(?<a>x)\\k<>",
                "(?<a>x)\\k<a_>",
                "(?<a>x)\\k<a",
                "(?<a>x)\\k")) {
            assertInvalidLikeJdk(invalid);
        }
    }

    @Test
    void unknownAsciiLetterEscapesAreInvalidButOtherEscapedCharactersAreLiteral() {
        for (final var escaped : List.of("q", "j", "y", "L", "g", "E")) {
            assertInvalidLikeJdk("\\" + escaped);
            assertInvalidLikeJdk("[\\" + escaped + "]");
        }
        for (final var escaped : List.of("_", "!", "{", " ", "\u00e9", "\u0661", "\uD83D\uDE00")) {
            final var pattern = "\\" + escaped;
            assertTrue(Pattern.compile(pattern).matcher(escaped).matches(), pattern);
            assertEquals(
                    new Ast.Literal(escaped.codePointAt(0), false, false),
                    Parser.parse(pattern, 0).ast());
            assertEquals(
                    List.of(new Ast.ClassElement.Single(escaped.codePointAt(0))),
                    assertInstanceOf(
                                    Ast.CharClass.class,
                                    Parser.parse("[" + pattern + "]", 0).ast())
                            .elements());
        }
    }

    @Test
    void malformedNewEscapesAndRepetitionsKeepSyntaxDiagnostics() {
        for (final var pattern : List.of(
                "\\N",
                "\\Na",
                "\\N{}",
                "\\N{UNKNOWN CHARACTER NAME}",
                "\\N{LATIN CAPITAL LETTER A",
                "[\\N{}]",
                "\\b{g",
                "\\b{gX}",
                "\\b{x}",
                "\\b{}",
                "[\\X]",
                "[\\b{g}]",
                "a{",
                "a{z}",
                "{a}",
                "a{1",
                "a{1,x}")) {
            assertInvalidLikeJdk(pattern);
        }
    }

    private void assertInvalidLikeJdk(final String pattern) {
        assertThrows(PatternSyntaxException.class, () -> Pattern.compile(pattern), pattern);
        final var error = assertThrows(Parser.PatternSyntaxException.class, () -> Parser.parse(pattern, 0), pattern);
        assertEquals(pattern, error.pattern());
        assertTrue(error.index() >= 0 && error.index() < pattern.length(), error.detailedMessage());
    }
}
