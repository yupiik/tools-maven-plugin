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
package io.yupiik.asciidoc.parser.performancescopes;

import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.ParserRegistry;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class RetainedLiteralFamilyTest {
    @ParameterizedTest
    @EnumSource(value = Family.class, names = {"QUOTES", "MACROS"})
    void nativeLiteralRunsKeepExactTextAndImmutablePublication(final Family family) {
        final var parser = new InlineLeafParser();
        final var random = new Random(13947);
        final var alphabet = "abcxyz ABCXYZ012789./-\t";
        for (int i = 0; i < 1000; i++) {
            final var source = new StringBuilder();
            for (int j = 0, length = 1 + random.nextInt(128); j < length; j++) {
                source.append(alphabet.charAt(random.nextInt(alphabet.length())));
            }
            final var text = source.toString();
            final var output = parser.parse(InlineSource.literal(text), family, Map.of());
            assertEquals(List.of(new Text(List.of(), text, Map.of())), output);
            assertThrows(UnsupportedOperationException.class, () -> output.clear());
        }
        assertEquals(List.of(), parser.parse(InlineSource.literal(""), family, Map.of()));
    }

    @ParameterizedTest
    @EnumSource(value = Family.class, names = {"QUOTES", "MACROS"})
    void zeroWidthAndNonemptyOpaqueRangesStillProduceTheirTypedLeaves(final Family family) {
        final var parser = new InlineLeafParser();
        for (final var range : List.of(new InlineSource.OpaqueRange(2, 2, 0), new InlineSource.OpaqueRange(2, 4, 0))) {
            final var output = parser.parse(new InlineSource("abcdef", List.of(range)), family, Map.of());
            assertTrue(output.stream().anyMatch(element -> element instanceof Text text &&
                    Integer.toString(range.signs()).equals(text.options().get(InlineSource.OPAQUE_SIGNS))), output.toString());
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void decliningRecognizersStillSeeEveryLiteralPosition(final Parser.SyntaxProfile profile) {
        final var offsets = new ArrayList<Integer>();
        final var builder = new ParserRegistry.Builder();
        builder.inline("observe", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, () -> input -> {
            offsets.add(7 - input.length());
            return ParseAttempt.decline();
        });
        final var parser = new InlineLeafParser(new TextScanner(), builder.snapshot(), profile == Parser.SyntaxProfile.BROAD);
        final var source = "abc def";
        assertEquals(List.of(new Text(List.of(), source, Map.of())), parser.parse(InlineSource.literal(source), Family.QUOTES, Map.of()));
        assertEquals(List.of(0, 1, 2, 3, 4, 5, 6), offsets);
    }
}
