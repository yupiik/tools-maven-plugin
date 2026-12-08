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
package io.yupiik.asciidoc.parser.regexmigration;

import io.yupiik.asciidoc.parser.substitution.InlineReplacements;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InlineReplacementsRegexMigrationTest {
    private static final Pattern WORD_DASH = Pattern.compile("(?U)(?<=\\w)\\\\?--(?=\\w)");
    private static final Pattern APOSTROPHE = Pattern.compile("(?<=[\\p{L}\\p{N}])\\\\?'(?=\\p{L})");

    @Test
    void allReplacementRulesAndEscapesKeepTheirOrder() {
        final var plain = "(C) (R) (TM) -- a--b ... `' can't -> => <- <=";
        assertEquals("\u00a9 \u00ae \u2122\u2009\u2014\u2009a\u2014\u200bb \u2026\u200b \u2019 can\u2019t \u2192 \u21d2 \u2190 \u21d0",
                InlineReplacements.apply(plain));
        assertEquals("(C) (R) (TM) ... a--b can't -> => <- <=",
                InlineReplacements.apply("\\(C) \\(R) \\(TM) \\... a\\--b can\\'t \\-> \\=> \\<- \\<="));
        assertEquals("&#8594; &#8658; &#8592; &#8656; ->",
                InlineReplacements.applyPassthrough("-&gt; =&gt; &lt;- &lt;= ->"));
        assertEquals("&copy; &#169; &#x1F600; &amp;bad &amp;#xZZ; $\\",
                InlineReplacements.characterReferences("&amp;copy; &amp;#169; &amp;#x1F600; &amp;bad &amp;#xZZ; $\\"));
    }

    @ParameterizedTest
    @MethodSource("unicodeInputs")
    void unicodeLookbehindKeepsJdkObservableBehavior(final String source) {
        final var expected = jdkReplace(APOSTROPHE,
                jdkReplace(WORD_DASH, source, "\u2014\u200b"), "\u2019");
        assertEquals(expected, InlineReplacements.apply(source));
        for (final boolean start : List.of(false, true)) {
            for (final boolean end : List.of(false, true)) {
                assertEquals(expected, InlineReplacements.apply(source, start, end));
                assertEquals(expected, InlineReplacements.apply(new InlineReplacements.Staged(source,
                        IntStream.range(0, source.length()).boxed().toList()), start, end).text());
            }
        }
        for (int slash = 0; slash < source.length(); slash++) {
            if (source.charAt(slash) == '\\') {
                int expectedEnd = -1;
                for (final var pattern : List.of(WORD_DASH, APOSTROPHE)) {
                    final var matcher = pattern.matcher(source).region(slash, source.length())
                            .useTransparentBounds(true).useAnchoringBounds(false);
                    if (matcher.lookingAt()) {
                        expectedEnd = matcher.end();
                        break;
                    }
                }
                assertEquals(expectedEnd, InlineReplacements.escapedEnd(source, slash));
            }
        }
    }

    private static Stream<String> unicodeInputs() {
        final var inputs = new ArrayList<String>();
        for (final var left : List.of("a", "\u00e9", "\u03b1", "1", "\u0301", "\uD801\uDC00", "\uD835\uDFCE", "\uD83D\uDE00", "\uD801", "\uDC00")) {
            for (final var right : List.of("b", "\u00e0", "\uD801\uDC01", "\u0301", "\uDC01")) {
                for (final var separator : List.of("'", "\\'", "--", "\\--")) {
                    inputs.add(left + separator + right);
                }
            }
        }
        return inputs.stream();
    }

    @Test
    void stagedOriginsAndEncodedDashAnchorsArePreserved() {
        final var staged = InlineReplacements.apply(new InlineReplacements.Staged("a...\nb\\'c",
                IntStream.range(0, 9).boxed().toList()), true, true);
        assertEquals("a\u2026\u200b\nb'c", staged.text());
        assertEquals(List.of(0, -1, -1, 4, 5, 7, 8), staged.origins());
        for (final boolean start : List.of(false, true)) {
            for (final boolean end : List.of(false, true)) {
                final var source = "-- x --";
                final var expected = (start ? "<\u2009\u2014\u2009>" : "-- ") + "x" +
                        (end ? "<\u2009\u2014\u2009>" : " --");
                assertEquals(expected, InlineReplacements.applyEncoded(source, start, end, value -> '<' + value + '>'));
            }
        }
    }

    private static String jdkReplace(final Pattern pattern, final String source, final String replacement) {
        final var matcher = pattern.matcher(source);
        final var out = new StringBuilder();
        int copied = 0;
        while (matcher.find()) {
            out.append(source, copied, matcher.start());
            final var match = matcher.group();
            out.append(match.charAt(0) == '\\' ? match.substring(1) : replacement);
            copied = matcher.end();
        }
        return out.append(source, copied, source.length()).toString();
    }
}
