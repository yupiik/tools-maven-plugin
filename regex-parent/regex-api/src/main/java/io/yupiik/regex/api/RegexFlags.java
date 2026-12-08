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

/**
 * Flags of a {@link GeneratedPattern}.
 * <p>
 * Use an array to combine flags in {@link GeneratedPattern#flags()}.
 * Canonical equivalence (CANON_EQ) is not supported yet.
 */
public enum RegexFlags {
    /** Only LF is a line terminator. */
    UNIX_LINES(0x01),
    /** Enable case-insensitive matching. */
    CASE_INSENSITIVE(0x02),
    /** Ignore pattern whitespace and comments. */
    COMMENTS(0x04),
    /** Enable multiline anchors. */
    MULTILINE(0x08),
    /** Treat the pattern as literal text. */
    LITERAL(0x10),
    /** Let dot match line terminators. */
    DOTALL(0x20),
    /** Use Unicode case folding. */
    UNICODE_CASE(0x40),
    /** Use Unicode character classes; also implies Unicode case folding. */
    UNICODE_CHARACTER_CLASS(0x100);

    private final int mask;

    RegexFlags(final int mask) {
        this.mask = mask;
    }

    /**
     * @return the compiler bit mask, equal to the corresponding JDK flag value.
     */
    public int mask() {
        return mask;
    }
}
