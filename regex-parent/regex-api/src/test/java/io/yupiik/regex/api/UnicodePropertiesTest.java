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
package io.yupiik.regex.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.yupiik.regex.internal.CaseFolding;
import io.yupiik.regex.internal.UnicodeProperties;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class UnicodePropertiesTest {
    private static final List<String> CATEGORIES = List.of(
            "L", "Lu", "Ll", "Lt", "Lm", "Lo", "M", "Mn", "Mc", "Me", "N", "Nd", "Nl", "No", "Z", "Zs", "Zl", "Zp", "C",
            "Cc", "Cf", "Cs", "Co", "Cn", "P", "Pd", "Ps", "Pe", "Pc", "Po", "Pi", "Pf", "S", "Sm", "Sc", "Sk", "So",
            "LC", "LD", "L1");
    private static final List<String> POSIX = List.of(
            "Lower", "Upper", "ASCII", "Alpha", "Digit", "Alnum", "Punct", "Graph", "Print", "Blank", "Cntrl", "XDigit",
            "Space");

    @Test
    void categories() {
        for (final var category : CATEGORIES) {
            compare(category, false);
            compare(category, true);
            final var property = UnicodeProperties.of(category);
            final var categoryPredicate = UnicodeProperties.category(category);
            for (int cp = 0; cp <= Character.MAX_CODE_POINT; cp += 137) {
                assertEquals(property.test(cp), categoryPredicate.test(cp));
            }
        }
        compare("all", false);
    }

    @Test
    void categoryAliases() {
        final var corpus = categoryAliasCorpus();
        for (final var category : CATEGORIES) {
            for (final var name :
                    List.of(category, "Is" + category, "gc=" + category, "general_category=" + category)) {
                compare(name, false, corpus);
                compare(name, true, corpus);
            }
        }
    }

    @Test
    @Tag("regex-exhaustive")
    void exhaustiveCategoryAliases() {
        for (final var category : CATEGORIES) {
            for (final var name :
                    List.of(category, "Is" + category, "gc=" + category, "general_category=" + category)) {
                compare(name, false);
                compare(name, true);
            }
        }
    }

    @Test
    void posixIsAsciiUnlessUnicodeRequested() {
        for (final var name : POSIX) {
            compare(name, false);
            compare(name, true);
        }
        for (final var name : List.of("Alpha", "Lower", "Upper", "Digit", "Alnum", "Space", "Print", "XDigit")) {
            final var ascii = UnicodeProperties.of(name);
            for (int cp = 128; cp <= Character.MAX_CODE_POINT; cp += 29) {
                assertFalse(ascii.test(cp), name + " must be ASCII");
            }
        }
        assertTrue(UnicodeProperties.of("Print").test(' '));
        assertTrue(UnicodeProperties.of("Space", true).test(0x85));
        assertFalse(UnicodeProperties.of("Space", true).test(0x1c));
        assertFalse(UnicodeProperties.of("Graph", true).test(0xd800));
        assertFalse(UnicodeProperties.of("Graph", true).test(0x378));
        assertTrue(UnicodeProperties.of("XDigit", true).test(0xff21));
        // Alternating flags must not reuse a predicate cached for the other mode.
        for (int i = 0; i < 10; i++) {
            assertFalse(UnicodeProperties.of("Alpha").test(0x3b1));
            assertTrue(UnicodeProperties.of("Alpha", true).test(0x3b1));
        }
    }

    @Test
    void scriptsAndBlocks() {
        for (final var name : List.of(
                "IsLatin",
                "IsLatn",
                "IsGreek",
                "IsGrek",
                "IsOld_Italic",
                "sc=Latn",
                "script=latin",
                "sc=Grek",
                "script=Old_Italic",
                "sc=Deseret",
                "InBasic_Latin",
                "InBasic Latin",
                "InGreek",
                "InGreek_Extended",
                "InEmoticons",
                "blk=Basic_Latin",
                "block=Basic Latin",
                "blk=Greek",
                "block=Greek_Extended",
                "block=Emoticons",
                "blk=Supplementary_Private_Use_Area_A")) {
            compare(name, false);
            compare(name, true);
        }
    }

    @Test
    void javaCharacterPredicates() {
        for (final var suffix : List.of(
                "LowerCase",
                "UpperCase",
                "TitleCase",
                "Alphabetic",
                "Ideographic",
                "Digit",
                "Defined",
                "Letter",
                "LetterOrDigit",
                "JavaIdentifierStart",
                "JavaIdentifierPart",
                "UnicodeIdentifierStart",
                "UnicodeIdentifierPart",
                "IdentifierIgnorable",
                "SpaceChar",
                "Whitespace",
                "ISOControl",
                "Mirrored")) {
            compare("java" + suffix, false);
            compare("java" + suffix, true);
        }
    }

    @Test
    void unicodeBinaryProperties() {
        for (final var suffix : List.of(
                "Alphabetic",
                "Ideographic",
                "Letter",
                "Lowercase",
                "Uppercase",
                "Titlecase",
                "Assigned",
                "Control",
                "Punctuation",
                "White_Space",
                "Whitespace",
                "Hex_Digit",
                "HexDigit",
                "Join_Control",
                "JoinControl",
                "Noncharacter_Code_Point",
                "NoncharacterCodePoint",
                "Word",
                "Alpha",
                "Digit",
                "Alnum",
                "Blank",
                "Cntrl",
                "Graph",
                "Print",
                "XDigit",
                "Space")) {
            compare("Is" + suffix, false);
            compare("Is" + suffix, true);
        }
    }

    @Test
    void unknownPropertiesAreRejectedRatherThanNormalized() {
        for (final var name : List.of(
                "",
                "Any",
                "alphabetic",
                "Letter",
                "Uppercase_Letter",
                "lu",
                "isLatin",
                "IsNotAScript",
                "InNotABlock",
                "script=NoSuchScript",
                "block=NoSuchBlock",
                "gc=NoSuchCategory",
                "gc=Letter",
                "gc=Uppercase_Letter",
                "generalcategory=Lu",
                "javaUnknown",
                "javawhitespace",
                "unknown=Latin",
                "IsBasic_Latin",
                "InLatin",
                "Is",
                "In",
                "gc=")) {
            for (final var unicode : List.of(false, true)) {
                assertThrows(
                        PatternSyntaxException.class,
                        () -> Pattern.compile("\\p{" + name + "}", unicode ? Pattern.UNICODE_CHARACTER_CLASS : 0),
                        name);
                assertThrows(IllegalArgumentException.class, () -> UnicodeProperties.of(name, unicode), name);
            }
        }
        assertThrows(IllegalArgumentException.class, () -> UnicodeProperties.category("Alpha"));
    }

    @Test
    void caseFoldingUsesLowerOfUpperAndAsciiLowercaseConstants() {
        final int[] points = {
            'K', 'k', 0x212a, 0x3a3, 0x3c3, 0x3c2, 'I', 'i', 0x130, 0x131, 'S', 's', 0x17f, 0x10400, 0x10428, '!'
        };
        for (final var unicode : List.of(false, true)) {
            final var flags = Pattern.CASE_INSENSITIVE | (unicode ? Pattern.UNICODE_CASE : 0);
            for (final var expected : points) {
                final var oracle = Pattern.compile(Pattern.quote(new String(Character.toChars(expected))), flags);
                for (final var actual : points) {
                    assertEquals(
                            oracle.matcher(new String(Character.toChars(actual)))
                                    .matches(),
                            CaseFolding.equalsIgnoreCase(expected, actual, unicode),
                            "case folding " + expected + "/" + actual + " unicode=" + unicode);
                    if (expected <= Character.MAX_VALUE && actual <= Character.MAX_VALUE) {
                        assertEquals(
                                CaseFolding.equalsIgnoreCase(expected, actual, unicode),
                                CaseFolding.equalsIgnoreCase((char) expected, (char) actual, unicode));
                    }
                }
            }
        }
        for (int cp = 0; cp <= Character.MAX_CODE_POINT; cp++) {
            assertEquals(Character.toLowerCase(Character.toUpperCase(cp)), CaseFolding.fold(cp, true));
        }
        for (int cp = 0; cp < 128; cp++) {
            assertEquals(cp >= 'A' && cp <= 'Z' ? cp + ('a' - 'A') : cp, CaseFolding.fold(cp, false));
        }
        assertEquals(0x212a, CaseFolding.fold(0x212a, false));
        assertEquals('k', CaseFolding.fold(0x212a, true));
        assertEquals('i', CaseFolding.fold(0x131, true));
    }

    private static List<Integer> categoryAliasCorpus() {
        // Flag-sensitive letters/digits/whitespace, Latin-1 and plane boundaries, isolated
        // surrogates, supplementary representatives, and noncharacters (including plane ends).
        final var points = new TreeSet<>(List.of(
                0, 0x1f, 0x20, 0x7f, 0x80, 0x85, 0x9f, 0xa0, (int) 'A', (int) 'a', (int) '0', 0xe9, 0xff, 0x100, 0x3b1,
                0x660, 0x2000, 0x2028, 0x2029, 0xd7ff, 0xd800, 0xdbff, 0xdc00, 0xdfff, 0xe000, 0xf8ff, 0xf900, 0xfdcf,
                0xfdd0, 0xfdef, 0xfdf0, 0xfffd, 0xfffe, 0xffff, 0x10000, 0x10400, 0x10428, 0x1d7ce, 0x1f600, 0x1fffe,
                0x1ffff, 0x20000, 0xeffff, 0xf0000, 0xffffd, 0xffffe, 0xfffff, 0x100000, 0x10fffd, 0x10fffe, 0x10ffff));
        // Discover an exemplar of every Character category on the running JDK, rather
        // than tying the corpus to one Unicode version. Neighbors also probe transitions.
        final var seen = new boolean[Character.FINAL_QUOTE_PUNCTUATION + 1];
        for (int cp = 0; cp <= Character.MAX_CODE_POINT; cp++) {
            final var type = Character.getType(cp);
            if (!seen[type]) {
                seen[type] = true;
                points.add(cp);
                if (cp > 0) {
                    points.add(cp - 1);
                }
                if (cp < Character.MAX_CODE_POINT) {
                    points.add(cp + 1);
                }
            }
        }
        return List.copyOf(points);
    }

    private static void compare(final String name, final boolean unicode, final List<Integer> corpus) {
        final var oracle = Pattern.compile("\\p{" + name + "}", unicode ? Pattern.UNICODE_CHARACTER_CLASS : 0)
                .matcher("");
        final var predicate = UnicodeProperties.of(name, unicode);
        for (final var cp : corpus) {
            assertEquals(
                    oracle.reset(new String(Character.toChars(cp))).matches(),
                    predicate.test(cp),
                    name + " U+" + Integer.toHexString(cp) + " unicode=" + unicode);
        }
    }

    private static void compare(final String name, final boolean unicode) {
        final var oracle = Pattern.compile("\\p{" + name + "}", unicode ? Pattern.UNICODE_CHARACTER_CLASS : 0)
                .matcher("");
        final var predicate = UnicodeProperties.of(name, unicode);
        // Every BMP code point (including isolated surrogates), plus supplementary samples.
        for (int cp = 0; cp <= Character.MAX_CODE_POINT; cp += cp < Character.MAX_VALUE ? 1 : 127) {
            final var input = new String(Character.toChars(cp));
            final var expected = oracle.reset(input).matches();
            if (expected != predicate.test(cp)) {
                assertEquals(
                        expected, predicate.test(cp), name + " U+" + Integer.toHexString(cp) + " unicode=" + unicode);
            }
        }
        for (final var cp : new int[] {0x10400, 0x10428, 0x1d7ce, 0x1f600, 0x20000, 0xf0000, 0x10ffff}) {
            assertEquals(
                    oracle.reset(new String(Character.toChars(cp))).matches(), predicate.test(cp), name + " cp=" + cp);
        }
    }
}
