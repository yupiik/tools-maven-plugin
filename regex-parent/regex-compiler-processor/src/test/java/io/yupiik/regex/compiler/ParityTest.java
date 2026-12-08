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

import static java.util.stream.Collectors.joining;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.yupiik.regex.api.Regex;
import io.yupiik.regex.api.RegexFlags;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;

/**
 * Compiles a corpus of patterns and compares every operation with {@code java.util.regex}.
 * <p>
 * {@code java.util.regex} is the oracle here and only here: the production code never uses it.
 */
class ParityTest {
    /**
     * A pattern and the inputs it is checked against.
     */
    private record Case(String name, String pattern, int flags, List<String> inputs) {}

    private static final List<Case> CASES = List.of(
            new Case("literal", "abc", 0, List.of("abc", "xabcx", "", "ab", "abcd", "ABD")),
            new Case("digit", "\\d+", 0, List.of("123", "a12b", "", "abc", "1", "x9")),
            new Case(
                    "email",
                    "[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+",
                    0,
                    List.of("john@example.com", "a@b.c", "nope", "john@example", "j.doe+x@sub.example.co.uk")),
            new Case(
                    "date",
                    "(?<year>\\d{4})-(?<month>\\d{2})-(?<day>\\d{2})",
                    0,
                    List.of("2024-01-31", "2024-1-31", "1999-12-01 and 2000-01-01", "")),
            new Case("alternation", "cat|dog|bird", 0, List.of("cat", "dog", "a bird", "cow", "birddog")),
            new Case("classes", "[a-c]+[0-9]?", 0, List.of("abc1", "abd", "a", "ccc9", "")),
            new Case("negated-class", "[^0-9]+", 0, List.of("abc", "123", "a1b2", "")),
            new Case("dot", "a.c", 0, List.of("abc", "a\nc", "ac", "abbc")),
            new Case("dotall", "a.c", Pattern.DOTALL, List.of("abc", "a\nc", "ac")),
            new Case("anchors", "^abc$", 0, List.of("abc", "xabc", "abcx", "abc\n")),
            new Case("multiline", "^abc$", Pattern.MULTILINE, List.of("abc\nabc", "x\nabc\ny", "abc")),
            new Case("word-boundary", "\\bword\\b", 0, List.of("a word here", "word", "wordy", "sword")),
            new Case("case-insensitive", "abc", Pattern.CASE_INSENSITIVE, List.of("abc", "ABC", "AbC", "abd")),
            new Case("greedy", "<.+>", 0, List.of("<a><b>", "<a>", "before <x> after")),
            new Case("reluctant", "<.+?>", 0, List.of("<a><b>", "<a>")),
            new Case("possessive", "\\d++x", 0, List.of("123x", "123", "12x3x")),
            new Case("quantified-group", "(ab)+", 0, List.of("abab", "ab", "aabb", "")),
            new Case("nested-groups", "((a)(b))+", 0, List.of("abab", "ab", "ba")),
            new Case("optional", "ab?c", 0, List.of("abc", "ac", "abbc")),
            new Case("counted", "a{2,3}", 0, List.of("a", "aa", "aaa", "aaaa")),
            new Case("exact", "a{3}", 0, List.of("aa", "aaa", "aaaa")),
            new Case("backref", "(ab)\\1", 0, List.of("abab", "ab", "ababab")),
            new Case("named-backref", "(?<x>a)\\k<x>", 0, List.of("aa", "ab")),
            new Case("lookahead", "foo(?=bar)", 0, List.of("foobar", "foobaz", "foo")),
            new Case("negative-lookahead", "foo(?!bar)", 0, List.of("foobar", "foobaz", "foo")),
            new Case("lookbehind", "(?<=foo)bar", 0, List.of("foobar", "bazbar", "bar")),
            new Case("negative-lookbehind", "(?<!foo)bar", 0, List.of("foobar", "bazbar", "bar")),
            new Case("atomic", "(?>a+)b", 0, List.of("aab", "ab", "b")),
            new Case("properties", "\\p{L}+", 0, List.of("abc", "123", "héllo", "a1b")),
            new Case("unicode-class", "\\p{Lu}", 0, List.of("A", "a", "É", "é")),
            new Case("hex-escape", "\\x41+", 0, List.of("AAA", "abc")),
            new Case("unicode-escape", "\\u00e9", 0, List.of("é", "e")),
            new Case("quoted", "\\Qa.b\\E", 0, List.of("a.b", "axb")),
            new Case("inline-flags", "(?i)abc", 0, List.of("ABC", "abc", "abd")),
            new Case("scoped-flags", "a(?i:b)c", 0, List.of("aBc", "abc", "ABC")),
            new Case("split", "\\s*,\\s*", 0, List.of("a,b", "a , b ,c", "", "a")),
            new Case("replace", "(\\w+)@(\\w+)", 0, List.of("john@example", "a@b")),
            new Case("predefined", "\\w+\\s\\d+", 0, List.of("abc 123", "abc123", " 1")),
            new Case("empty-alternative", "a|", 0, List.of("a", "b", "")),
            new Case(
                    "supplementary",
                    "[\\x{1F600}-\\x{1F64F}]+",
                    0,
                    List.of("\uD83D\uDE00", "abc", "\uD83D\uDE00\uD83D\uDE01")),
            new Case("line-terminator", "\\R", 0, List.of("\n", "\r\n", "x")),
            new Case("horizontal-space", "\\h+", 0, List.of(" \t", "x")),
            new Case("replace-group", "(a)(b)", 0, List.of("ab", "xxabyy")),
            new Case("optional-group", "(a)?b", 0, List.of("b", "ab", "aab")),
            new Case("nested-quantifier", "(?:a?b)+c", 0, List.of("abc", "bc", "ababc", "c")),
            new Case("inner-alternative", "(ab|a)+b", 0, List.of("ab", "aab", "abab", "aba", "ababb")),
            new Case("greedy-optional", "(a)??a", 0, List.of("a", "aa", "aaa")),
            new Case("possessive-optional", "a?+a", 0, List.of("a", "aa", "aaa")),
            new Case("possessive-count", "a{1,2}+a", 0, List.of("a", "aa", "aaa", "aaaa")),
            new Case("possessive-group", "(?:ab|a)++b", 0, List.of("ab", "aab", "abab", "abb")),
            new Case("empty-repeated", "(a?)*", 0, List.of("", "a", "aaa", "b")),
            new Case("capture-retention", "(a(b)?)+", 0, List.of("aba", "ababa", "a", "b")),
            new Case("unicode-dot", ".", 0, List.of("😀", "\u000b", "\f", "\r", "\u0085")),
            new Case("unicode-literal", "😀+", 0, List.of("😀", "😀😀", "a😀b")),
            new Case("literal-flag", "A.+", Pattern.LITERAL | Pattern.CASE_INSENSITIVE, List.of("a.+", "Axx", "A.+")),
            new Case("case-class", "[a-z]+", Pattern.CASE_INSENSITIVE, List.of("ABC", "AbC", "az", "a1")),
            new Case("quoted-quantifier", "\\Qab\\E+", 0, List.of("ab", "abb", "abab", "abbb")),
            new Case("quoted-backslash", "\\Qa\\b.c\\E", 0, List.of("a\\b.c", "a.b.c")),
            new Case("unicode-case", "kσ", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE, List.of("KΣ", "Kς", "kσ")),
            new Case("inline-multiline", "(?m)^a$", 0, List.of("b\na\nc", "a", "a\r\nb")),
            new Case("nested-class", "[a-c[x-z]]+", 0, List.of("abxyz", "d", "xa")),
            new Case("intersect-class", "[a-z&&[^aeiou]]+", 0, List.of("bcd", "aei", "abcxyz")),
            new Case("octal", "\\0123\\077", 0, List.of("S?", "\n3?", "S7")),
            new Case("backref-digits", "(a)\\12", 0, List.of("aa2", "a12", "aa")),
            new Case("assertion-capture-alternative", "(?:(?=(a))ab|a)c", 0, List.of("ac", "abc", "aac")),
            new Case("caret-lines", "^", Pattern.MULTILINE, List.of("", "\n", "a\r\nb", "\r", "\u0085")),
            new Case("dollar-lines", "$", Pattern.MULTILINE, List.of("", "\n", "a\r\nb", "\r", "\u0085")),
            new Case("dollar-final", "$", 0, List.of("", "a\r", "a\r\n", "a\u0085", "a\u2028")),
            new Case("unix-dollar", "$", Pattern.UNIX_LINES, List.of("a\r", "a\r\n", "a\u0085")),
            new Case(
                    "unicode-word",
                    "\\w+",
                    Pattern.UNICODE_CHARACTER_CLASS,
                    List.of("a\u0301", "\u200d", "\u203f", "1😀")),
            new Case("unicode-space", "\\s", Pattern.UNICODE_CHARACTER_CLASS, List.of("\u0085", "\u001c", "\u2007")),
            new Case("ascii-posix", "\\p{Lower}+", 0, List.of("abc", "é", "É")),
            new Case("unicode-posix", "\\p{Lower}+", Pattern.UNICODE_CHARACTER_CLASS, List.of("abc", "é", "É")),
            new Case("block", "\\p{InGreek}+", 0, List.of("Σ", "abc", "σς")),
            new Case("previous-match", "\\G[a-z]", 0, List.of("abc  def", " abc", "abc", "")),
            new Case("previous-empty", "\\G", 0, List.of("", "abc")),
            new Case("variable-lookbehind", "(?<=(a{1,3}))b", 0, List.of("ab", "aab", "aaaab", "b")),
            new Case("unbounded-lookbehind", "(?<=a*)b", 0, List.of("ab", "aab", "bbb", "b")),
            new Case("lookbehind-choice", "(?<=(a|ba))c", 0, List.of("ac", "bac", "bc")),
            new Case("forward-ref", "\\1(a)", 0, List.of("aa", "a", "")),
            new Case("absent-ref", "\\9", 0, List.of("9", "", "a")),
            new Case("graphemes", "\\X", 0, List.of("a\u0301b", "👩‍👩‍👧‍👦", "🇫🇷🇺🇸", "\r\n", "")),
            new Case("grapheme-repeat", "(\\X)+", 0, List.of("a\u0301b", "👩‍👩‍👧‍👦", "🇫🇷🇺🇸", "\r\n", "")),
            new Case("grapheme-boundary", "\\b{g}", 0, List.of("a\u0301b", "👩‍👩‍👧‍👦", "🇫🇷🇺🇸", "\r\n", "")),
            new Case("named-character", "\\N{LATIN CAPITAL LETTER A}+", 0, List.of("A", "AAA", "a")),
            new Case(
                    "unicode-boundary",
                    "\\b\\w+\\b",
                    Pattern.UNICODE_CHARACTER_CLASS,
                    List.of("a\u0301", "é", "😀a", "aé")),
            new Case("default-boundary", "\\b", 0, List.of("é", "aé", "😀a")),
            new Case("supplementary-lookbehind", "(?<=.)x", 0, List.of("😀x", "ax", "x")),
            new Case("class-lookbehind", "(?<=[a-z]+)x", 0, List.of("abcx", "x", "😀x")),
            new Case("quoted-class", "[\\Qa-z[]\\E]+", 0, List.of("a-z[]", "abc", "z-a", "")),
            new Case("quoted-class-range", "[\\Qab\\E-z]+", 0, List.of("abcxyz", "-", "AZ")),
            new Case(
                    "folded-property",
                    "\\p{Lu}+",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE,
                    List.of("ABC", "abc", "Éé", "1")),
            new Case(
                    "folded-negated-property",
                    "\\P{Lu}+",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE,
                    List.of("ABC", "abc", "Éé", "1")),
            new Case("high-surrogate", "\\uD83D", 0, List.of("😀", "\ud83d", "\ude00", "a😀b")),
            new Case("low-surrogate", "\\uDE00", 0, List.of("😀", "\ud83d", "\ude00", "a😀b")),
            new Case("zero-width", "(?=a)*a", 0, List.of("a", "b", "aa")));

    @Test
    void parity() throws Exception {
        // Grapheme matching uses Character.isExtendedPictographic, available since Java 21.
        final var cases = CASES.stream()
                .filter(testCase ->
                        Runtime.version().feature() >= 21 || !testCase.name().startsWith("grapheme"))
                .toList();
        final var source = new StringBuilder("""
                package parity;

                import io.yupiik.regex.api.GeneratedPattern;
                import io.yupiik.regex.api.Regex;

                public interface CasePatterns {
                    CasePatterns INSTANCE = CasePatternsImpl.INSTANCE;
                """);
        for (final var testCase : cases) {
            source.append('\n')
                    .append("    @GeneratedPattern(value = ")
                    .append(Codegen.stringLiteral(testCase.pattern()))
                    .append(", flags = ")
                    .append(Arrays.stream(RegexFlags.values())
                            .filter(flag -> (testCase.flags() & flag.mask()) != 0)
                            .map(flag -> "io.yupiik.regex.api.RegexFlags." + flag.name())
                            .collect(joining(", ", "{", "}")))
                    .append(")\n")
                    .append("    Regex ")
                    .append(testCase.name().replace('-', '_'))
                    .append("();\n");
        }
        source.append("}\n");
        final var result = Compiler.compile(Map.of("parity.CasePatterns", source.toString()));
        try (result) {
            assertTrue(result.success(), result.errors());
            final var instance = result.classLoader()
                    .loadClass("parity.CasePatternsImpl")
                    .getField("INSTANCE")
                    .get(null);
            final var failures = new ArrayList<String>();
            for (final var testCase : cases) {
                final var actual = (Regex) instance.getClass()
                        .getMethod(testCase.name().replace('-', '_'))
                        .invoke(instance);
                final var expected = Pattern.compile(testCase.pattern(), testCase.flags());
                for (final var input : testCase.inputs()) {
                    compare(testCase, input, actual, expected, failures);
                }
            }
            assertTrue(failures.isEmpty(), String.join("\n", failures));
        }
    }

    private void compare(
            final Case testCase,
            final String input,
            final Regex actual,
            final Pattern expected,
            final List<String> failures) {
        final var label = testCase.name() + " / " + testCase.pattern() + " / " + printable(input);
        // matches()
        assertEquals(expected.matcher(input).matches(), actual.matcher(input).matches(), label + " matches()");
        assertEquals(expected.matcher(input).matches(), actual.matches(input), label + " matches(CharSequence)");
        // find() on every position
        final var expectedMatcher = expected.matcher(input);
        final var actualMatcher = actual.matcher(input);
        while (true) {
            final var expectedFound = expectedMatcher.find();
            final var actualFound = actualMatcher.find();
            if (expectedFound != actualFound) {
                failures.add(label + " find() " + expectedFound + " != " + actualFound);
                return;
            }
            if (!expectedFound) {
                break;
            }
            if (expectedMatcher.start() != actualMatcher.start() || expectedMatcher.end() != actualMatcher.end()) {
                failures.add(label + " find() offsets " + expectedMatcher.start() + "-" + expectedMatcher.end() + " != "
                        + actualMatcher.start() + "-" + actualMatcher.end());
                return;
            }
            if (!expectedMatcher.group().equals(actualMatcher.group())) {
                failures.add(label + " group() " + printable(expectedMatcher.group()) + " != "
                        + printable(actualMatcher.group()));
                return;
            }
            for (var group = 1; group <= expectedMatcher.groupCount(); group++) {
                final var index = group;
                assertEquals(
                        expectedMatcher.group(index),
                        actualMatcher.group(index),
                        () -> label + " group(" + index + ")");
            }
        }
        // replaceAll, split
        {
            assertEquals(
                    expected.matcher(input).replaceAll("<$0>"),
                    actual.matcher(input).replaceAll("<$0>"),
                    label + " replaceAll");
        }
        assertEquals(String.join("|", expected.split(input)), String.join("|", actual.split(input)), label + " split");
    }

    private static String printable(final String value) {
        return value.replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void supplementaryCaseInsensitiveReferenceOracle() throws Exception {
        // Java 17's JDK oracle throws StringIndexOutOfBoundsException for these references.
        try (final var result = Compiler.compile(Map.of("parity.UnicodeReference", """
                package parity;
                public interface UnicodeReference {
                    @io.yupiik.regex.api.GeneratedPattern(value = "(𐐀)\\\\1", flags = {io.yupiik.regex.api.RegexFlags.CASE_INSENSITIVE, io.yupiik.regex.api.RegexFlags.UNICODE_CASE})
                    io.yupiik.regex.api.Regex pattern();
                }
                """))) {
            assertTrue(result.success(), result.errors());
            final var instance = result.classLoader()
                    .loadClass("parity.UnicodeReferenceImpl")
                    .getField("INSTANCE")
                    .get(null);
            final var actual = (Regex) instance.getClass().getMethod("pattern").invoke(instance);
            final var testCase = new Case(
                    "supplementary-reference",
                    "(𐐀)\\1",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE,
                    List.of("𐐀𐐨", "𐐨𐐀", "𐐀𐐀", "𐐀𐐩"));
            final var failures = new ArrayList<String>();
            for (final var input : testCase.inputs()) {
                compare(testCase, input, actual, Pattern.compile(testCase.pattern(), testCase.flags()), failures);
            }
            assertTrue(failures.isEmpty(), () -> String.join("\n", failures));
        }
    }

    @Test
    void noJavaUtilRegexInGeneratedCode() throws Exception {
        final var result = Compiler.compile(Map.of("parity.Single", """
                package parity;

                import io.yupiik.regex.api.GeneratedPattern;
                import io.yupiik.regex.api.Regex;

                public interface Single {
                    Single INSTANCE = SingleImpl.INSTANCE;

                    @GeneratedPattern("(?<year>\\\\d{4})-(?<month>\\\\d{2})")
                    Regex date();
                }
                """));
        try (result) {
            assertTrue(result.success(), result.errors());
            final var generated = result.generated("parity.SingleImpl");
            assertTrue(
                    !generated.contains("java.util.regex"),
                    "The generated code must not reference java.util.regex:\n" + generated);
        }
    }
}
