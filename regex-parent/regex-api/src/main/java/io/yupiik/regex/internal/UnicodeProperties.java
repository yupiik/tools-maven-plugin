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
package io.yupiik.regex.internal;

import java.util.Locale;
import java.util.function.IntPredicate;

/**
 * Resolves Java Pattern character categories, scripts, blocks, Java predicates and
 * Unicode binary properties using the Unicode data bundled with {@link Character}.
 * No external data or runtime regular expression engine is required.
 * POSIX classes are ASCII unless Unicode character classes are requested.
 * This class is generated code support, not intended for direct use.
 */
public final class UnicodeProperties {
    private UnicodeProperties() {
        // no instantiation
    }

    /**
     * @param name a Java Pattern property name.
     * @return the property with ASCII POSIX semantics.
     * @throws IllegalArgumentException if the name is unknown.
     */
    public static IntPredicate of(final String name) {
        return of(name, false);
    }

    /**
     * @param name a Java Pattern property name.
     * @param unicode whether UNICODE_CHARACTER_CLASS semantics apply to POSIX classes.
     * @return the matching predicate.
     * @throws IllegalArgumentException if the name is unknown.
     */
    public static IntPredicate of(final String name, final boolean unicode) {
        final var separator = name.indexOf('=');
        if (separator >= 0) {
            final var value = name.substring(separator + 1);
            return switch (name.substring(0, separator).toLowerCase(Locale.ROOT)) {
                case "sc", "script" -> script(value);
                case "blk", "block" -> block(value);
                case "gc", "general_category" -> category(value);
                default -> throw unknown(name);
            };
        }
        if (name.startsWith("In")) {
            return block(name.substring(2));
        }
        if (name.startsWith("Is")) {
            final var value = name.substring(2);
            final var binary = binary(value);
            if (binary != null) {
                return binary;
            }
            final var category = categoryOrNull(value);
            return category != null ? category : script(value);
        }
        if (unicode) {
            final var posix = posix(name.toUpperCase(Locale.ROOT), true);
            if (posix != null) {
                return posix;
            }
        }
        final var category = categoryOrNull(name);
        if (category != null) {
            return category;
        }
        final var java = javaProperty(name);
        if (java != null) {
            return java;
        }
        // Without U, POSIX names (like category names) are case sensitive.
        return switch (name) {
            case "ASCII" -> cp -> cp >= 0 && cp <= 0x7f;
            case "all" -> cp -> true;
            case "Alnum",
                    "Alpha",
                    "Blank",
                    "Cntrl",
                    "Digit",
                    "Graph",
                    "Lower",
                    "Print",
                    "Punct",
                    "Space",
                    "Upper",
                    "XDigit" -> posix(name.toUpperCase(Locale.ROOT), false);
            default -> throw unknown(name);
        };
    }

    /**
     * @param name a general category abbreviation, for example Lu or LC.
     * @return the category predicate.
     * @throws IllegalArgumentException if the category is unknown.
     */
    public static IntPredicate category(final String name) {
        final var predicate = categoryOrNull(name);
        if (predicate == null) {
            throw unknown(name);
        }
        return predicate;
    }

    private static IntPredicate categoryOrNull(final String name) {
        final var mask =
                switch (name) {
                    case "Cn" -> 1 << Character.UNASSIGNED;
                    case "Lu" -> 1 << Character.UPPERCASE_LETTER;
                    case "Ll" -> 1 << Character.LOWERCASE_LETTER;
                    case "Lt" -> 1 << Character.TITLECASE_LETTER;
                    case "Lm" -> 1 << Character.MODIFIER_LETTER;
                    case "Lo" -> 1 << Character.OTHER_LETTER;
                    case "Mn" -> 1 << Character.NON_SPACING_MARK;
                    case "Mc" -> 1 << Character.COMBINING_SPACING_MARK;
                    case "Me" -> 1 << Character.ENCLOSING_MARK;
                    case "Nd" -> 1 << Character.DECIMAL_DIGIT_NUMBER;
                    case "Nl" -> 1 << Character.LETTER_NUMBER;
                    case "No" -> 1 << Character.OTHER_NUMBER;
                    case "Zs" -> 1 << Character.SPACE_SEPARATOR;
                    case "Zl" -> 1 << Character.LINE_SEPARATOR;
                    case "Zp" -> 1 << Character.PARAGRAPH_SEPARATOR;
                    case "Cc" -> 1 << Character.CONTROL;
                    case "Cf" -> 1 << Character.FORMAT;
                    case "Cs" -> 1 << Character.SURROGATE;
                    case "Co" -> 1 << Character.PRIVATE_USE;
                    case "Pd" -> 1 << Character.DASH_PUNCTUATION;
                    case "Ps" -> 1 << Character.START_PUNCTUATION;
                    case "Pe" -> 1 << Character.END_PUNCTUATION;
                    case "Pc" -> 1 << Character.CONNECTOR_PUNCTUATION;
                    case "Po" -> 1 << Character.OTHER_PUNCTUATION;
                    case "Pi" -> 1 << Character.INITIAL_QUOTE_PUNCTUATION;
                    case "Pf" -> 1 << Character.FINAL_QUOTE_PUNCTUATION;
                    case "Sm" -> 1 << Character.MATH_SYMBOL;
                    case "Sc" -> 1 << Character.CURRENCY_SYMBOL;
                    case "Sk" -> 1 << Character.MODIFIER_SYMBOL;
                    case "So" -> 1 << Character.OTHER_SYMBOL;
                    case "L" -> 0x3e;
                    case "M" -> 0x1c0;
                    case "N" -> 0xe00;
                    case "Z" -> 0x7000;
                    case "C" ->
                        (1 << Character.CONTROL)
                                | (1 << Character.FORMAT)
                                | (1 << Character.SURROGATE)
                                | (1 << Character.PRIVATE_USE)
                                | 1;
                    case "P" ->
                        (1 << Character.CONNECTOR_PUNCTUATION)
                                | (1 << Character.DASH_PUNCTUATION)
                                | (1 << Character.START_PUNCTUATION)
                                | (1 << Character.END_PUNCTUATION)
                                | (1 << Character.INITIAL_QUOTE_PUNCTUATION)
                                | (1 << Character.FINAL_QUOTE_PUNCTUATION)
                                | (1 << Character.OTHER_PUNCTUATION);
                    case "S" -> 0x1e000000;
                    case "LC" -> 0xe;
                    case "LD" -> 0x3e | (1 << Character.DECIMAL_DIGIT_NUMBER);
                    default -> 0;
                };
        if (name.equals("L1")) {
            return cp -> cp >= 0 && cp <= 0xff;
        }
        return mask == 0 ? null : cp -> (mask & (1 << Character.getType(cp))) != 0;
    }

    private static IntPredicate script(final String name) {
        final var script = Character.UnicodeScript.forName(name);
        return cp -> Character.UnicodeScript.of(cp) == script;
    }

    private static IntPredicate block(final String name) {
        final var block = Character.UnicodeBlock.forName(name);
        return cp -> Character.UnicodeBlock.of(cp) == block;
    }

    private static IntPredicate javaProperty(final String name) {
        return switch (name) {
            case "javaLowerCase" -> Character::isLowerCase;
            case "javaUpperCase" -> Character::isUpperCase;
            case "javaTitleCase" -> Character::isTitleCase;
            case "javaAlphabetic" -> Character::isAlphabetic;
            case "javaIdeographic" -> Character::isIdeographic;
            case "javaDigit" -> Character::isDigit;
            case "javaDefined" -> Character::isDefined;
            case "javaLetter" -> Character::isLetter;
            case "javaLetterOrDigit" -> Character::isLetterOrDigit;
            case "javaJavaIdentifierStart" -> Character::isJavaIdentifierStart;
            case "javaJavaIdentifierPart" -> Character::isJavaIdentifierPart;
            case "javaUnicodeIdentifierStart" -> Character::isUnicodeIdentifierStart;
            case "javaUnicodeIdentifierPart" -> Character::isUnicodeIdentifierPart;
            case "javaIdentifierIgnorable" -> Character::isIdentifierIgnorable;
            case "javaSpaceChar" -> Character::isSpaceChar;
            case "javaWhitespace" -> Character::isWhitespace;
            case "javaISOControl" -> Character::isISOControl;
            case "javaMirrored" -> Character::isMirrored;
            default -> null;
        };
    }

    private static IntPredicate binary(final String name) {
        return switch (name.toUpperCase(Locale.ROOT)) {
            case "ALPHABETIC" -> Character::isAlphabetic;
            case "IDEOGRAPHIC" -> Character::isIdeographic;
            case "LETTER" -> Character::isLetter;
            case "LOWERCASE" -> Character::isLowerCase;
            case "UPPERCASE" -> Character::isUpperCase;
            case "TITLECASE" -> Character::isTitleCase;
            case "EMOJI",
                    "EMOJI_PRESENTATION",
                    "EMOJI_MODIFIER",
                    "EMOJI_MODIFIER_BASE",
                    "EMOJI_COMPONENT",
                    "EXTENDED_PICTOGRAPHIC" -> EmojiProperties.of(name.toUpperCase(Locale.ROOT));
            case "ASSIGNED" -> cp -> Character.getType(cp) != Character.UNASSIGNED;
            case "CONTROL" -> category("Cc");
            case "PUNCTUATION" -> category("P");
            case "WHITESPACE", "WHITE_SPACE" -> UnicodeProperties::whiteSpace;
            case "HEXDIGIT", "HEX_DIGIT" -> UnicodeProperties::hexDigit;
            case "JOINCONTROL", "JOIN_CONTROL" -> cp -> cp == 0x200c || cp == 0x200d;
            case "NONCHARACTERCODEPOINT", "NONCHARACTER_CODE_POINT" ->
                cp -> (cp & 0xfffe) == 0xfffe || (cp >= 0xfdd0 && cp <= 0xfdef);
            case "WORD" ->
                category("M")
                        .or(cp -> Character.isAlphabetic(cp)
                                || Character.isDigit(cp)
                                || Character.getType(cp) == Character.CONNECTOR_PUNCTUATION
                                || cp == 0x200c
                                || cp == 0x200d);
            default -> posix(name.toUpperCase(Locale.ROOT), true);
        };
    }

    private static IntPredicate posix(final String name, final boolean unicode) {
        if (unicode) {
            return switch (name) {
                case "ALPHA" -> Character::isAlphabetic;
                case "LOWER" -> Character::isLowerCase;
                case "UPPER" -> Character::isUpperCase;
                case "DIGIT" -> Character::isDigit;
                case "ALNUM" -> cp -> Character.isAlphabetic(cp) || Character.isDigit(cp);
                case "BLANK" -> UnicodeProperties::blank;
                case "CNTRL" -> category("Cc");
                case "PUNCT" -> category("P");
                case "SPACE" -> UnicodeProperties::whiteSpace;
                case "XDIGIT" -> UnicodeProperties::hexDigit;
                case "GRAPH" -> UnicodeProperties::graph;
                case "PRINT" -> cp -> (graph(cp) || blank(cp)) && Character.getType(cp) != Character.CONTROL;
                default -> null;
            };
        }
        return switch (name) {
            case "LOWER" -> cp -> cp >= 'a' && cp <= 'z';
            case "UPPER" -> cp -> cp >= 'A' && cp <= 'Z';
            case "ALPHA" -> UnicodeProperties::asciiAlpha;
            case "DIGIT" -> UnicodeProperties::asciiDigit;
            case "ALNUM" -> cp -> asciiAlpha(cp) || asciiDigit(cp);
            case "BLANK" -> cp -> cp == ' ' || cp == '\t';
            case "CNTRL" -> cp -> (cp >= 0 && cp <= 0x1f) || cp == 0x7f;
            case "SPACE" -> cp -> cp == ' ' || (cp >= '\t' && cp <= '\r');
            case "GRAPH" -> cp -> cp >= 0x21 && cp <= 0x7e;
            case "PRINT" -> cp -> cp >= 0x20 && cp <= 0x7e;
            case "PUNCT" -> cp -> cp >= 0x21 && cp <= 0x7e && !asciiAlpha(cp) && !asciiDigit(cp);
            case "XDIGIT" -> cp -> asciiDigit(cp) || (cp >= 'a' && cp <= 'f') || (cp >= 'A' && cp <= 'F');
            default -> null;
        };
    }

    private static boolean asciiAlpha(final int cp) {
        return (cp >= 'a' && cp <= 'z') || (cp >= 'A' && cp <= 'Z');
    }

    private static boolean asciiDigit(final int cp) {
        return cp >= '0' && cp <= '9';
    }

    private static boolean whiteSpace(final int cp) {
        return Character.isSpaceChar(cp) || (cp >= 0x9 && cp <= 0xd) || cp == 0x85;
    }

    private static boolean blank(final int cp) {
        return Character.getType(cp) == Character.SPACE_SEPARATOR || cp == '\t';
    }

    private static boolean graph(final int cp) {
        final var type = Character.getType(cp);
        return !Character.isSpaceChar(cp)
                && type != Character.CONTROL
                && type != Character.SURROGATE
                && type != Character.UNASSIGNED;
    }

    private static boolean hexDigit(final int cp) {
        return Character.isDigit(cp)
                || (cp >= 'a' && cp <= 'f')
                || (cp >= 'A' && cp <= 'F')
                || (cp >= 0xff21 && cp <= 0xff26)
                || (cp >= 0xff41 && cp <= 0xff46);
    }

    private static IllegalArgumentException unknown(final String name) {
        return new IllegalArgumentException("Unknown character property <" + name + ">");
    }
}
