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

/**
 * Case folding used by {@code CASE_INSENSITIVE}, mirroring the rules of
 * {@code java.util.regex.Pattern}.
 * <p>
 * For historical reasons the JDK only folds the ASCII letters unless
 * {@code UNICODE_CASE} is set, so a caller must pass that flag explicitly here too.
 * <p>
 * This class is part of the generated code support, it is not meant to be used directly.
 */
public final class CaseFolding {
    private CaseFolding() {
        // no instantiation
    }

    /**
     * @param codePoint the code point to fold.
     * @param unicode   {@code true} to fold using {@link Character#toLowerCase(int)} and
     *                  {@link Character#toUpperCase(int)}, {@code false} to only fold ASCII.
     * @return the canonical folded code point (lowercase for case-equivalent letters).
     */
    public static int fold(final int codePoint, final boolean unicode) {
        if (unicode) {
            return Character.toLowerCase(Character.toUpperCase(codePoint));
        }
        if (codePoint >= 'A' && codePoint <= 'Z') {
            return codePoint + ('a' - 'A');
        }
        return codePoint;
    }

    /**
     * @param expected the expected code point.
     * @param actual   the code point found in the input.
     * @param unicode  {@code true} to compare case insensitively over Unicode.
     * @return {@code true} if the code points are equal ignoring case.
     */
    public static boolean equalsIgnoreCase(final int expected, final int actual, final boolean unicode) {
        return expected == actual || fold(expected, unicode) == fold(actual, unicode);
    }

    /**
     * @param expected the expected character.
     * @param actual   the character found in the input.
     * @param unicode  {@code true} to compare case insensitively over Unicode.
     * @return {@code true} if the characters are equal ignoring case.
     */
    public static boolean equalsIgnoreCase(final char expected, final char actual, final boolean unicode) {
        return equalsIgnoreCase((int) expected, (int) actual, unicode);
    }
}
