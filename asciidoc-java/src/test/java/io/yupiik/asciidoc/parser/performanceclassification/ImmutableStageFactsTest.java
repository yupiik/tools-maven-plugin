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
package io.yupiik.asciidoc.parser.performanceclassification;

import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ImmutableStageFactsTest {
    @Test
    void sourceFactsRemainExactAcrossRepeatedClassification() {
        final var scanner = new TextScanner();
        for (final var source : List.of("plain", "line\nnext", "line +\nnext", "line  \nnext",
                "{counter:seq}", "{counter2:seq}", "counter:seq", "line +", "line  ", "{counterish:seq}")) {
            final boolean expected = source.contains(" +\n") || source.contains("  \n") ||
                    source.contains("{counter:") || source.contains("{counter2:");
            final var program = new NormalSubstitutionProgram(source, Map.of(), Map.of(),
                    SubstitutionParser.orderedBlockFamilies(null), scanner, new InlineLeafParser(scanner), false, Map.of());
            for (int repeat = 0; repeat < 3; repeat++) {
                assertEquals(expected, program.requiresStageExecution(false), source);
                assertTrue(program.requiresStageExecution(true), source);
                assertEquals(expected, program.requiresExecution(false), source);
            }
        }
    }

    @Test
    void nullSourceIsStillDeferredUntilClassificationAndEarlierRequirementsShortCircuit() {
        final var scanner = new TextScanner();
        final var program = new NormalSubstitutionProgram(null, Map.of(), Map.of(),
                SubstitutionParser.orderedBlockFamilies(null), scanner, new InlineLeafParser(scanner), false, Map.of());
        assertThrows(NullPointerException.class, () -> program.requiresStageExecution(false));
        assertThrows(NullPointerException.class, () -> program.requiresStageExecution(true));
        final var hardbreaks = new NormalSubstitutionProgram(null, Map.of(), Map.of(),
                SubstitutionParser.orderedBlockFamilies(null), scanner, new InlineLeafParser(scanner), true, Map.of());
        assertTrue(hardbreaks.requiresStageExecution(false));
    }
}
