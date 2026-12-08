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

import io.yupiik.regex.internal.Strings;
import java.util.List;
import org.junit.jupiter.api.Test;

class StringsTest {
    @Test
    void boundedLiteralSearchIsIdenticalForStringsAndOtherSequences() {
        for (final var text : List.of("", "abcabc", "prefix {name} suffix", "a\ud83d\ude00b\ud83d\ude00")) {
            for (final var literal : List.of("", "a", "abc", "{", "{name}", "suffix", "\ud83d\ude00", "absent")) {
                for (var from = 0; from <= text.length(); from++) {
                    for (var to = from; to <= text.length(); to++) {
                        final var found = text.indexOf(literal, from);
                        final var expected = found < 0 || found + literal.length() > to ? -1 : found;
                        assertEquals(expected, Strings.indexOf(text, from, to, literal));
                        assertEquals(expected, Strings.indexOf(new StringBuilder(text), from, to, literal));
                    }
                }
            }
        }
    }
}
