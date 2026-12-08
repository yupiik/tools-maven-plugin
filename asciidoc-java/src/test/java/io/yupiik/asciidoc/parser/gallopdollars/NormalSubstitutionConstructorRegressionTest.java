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
package io.yupiik.asciidoc.parser.gallopdollars;

import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.parser.extension.ParserRegistry;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram.Leaf;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram.Source;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NormalSubstitutionConstructorRegressionTest {
    @Test
    void nullGrammarWithoutMacrosPreservesSourceAndSelectedFamilies() {
        for (final var source : List.of("", "plain text", "$$value$$")) {
            for (final var selected : List.of(List.<Family>of(), List.of(Family.SPECIAL_CHARACTERS))) {
                final var families = new ArrayList<>(selected);
                final var program = program(source, families, null, false);
                families.clear();
                assertEquals(selected, program.families());
                assertSame(source, program.source());
                assertEquals(List.of(new Source(source)), program.execute(name -> null, false));
                assertSame(source, program.source());
            }
        }
    }

    @Test
    void nullGrammarDoesNotIntroduceNativeDollarStageRequirements() {
        for (final var source : List.of("", "plain text", "$$", "$$$", "$$value$$")) {
            for (final var families : List.of(SubstitutionParser.orderedBlockFamilies(null),
                    SubstitutionParser.orderedBlockFamilies("-macros"))) {
                final var program = program(source, families, null, false);
                assertFalse(program.requiresStageExecution(false), source);
                assertTrue(program.requiresStageExecution(true), source);
                assertSame(source, program.source());
            }
        }
    }

    @Test
    void nativeDollarRequirementStillDependsOnProfileFamiliesAndTwoMarkers() {
        final var scanner = new TextScanner();
        final var registry = new ParserRegistry.Builder().snapshot();
        for (final var broad : List.of(false, true)) {
            final var grammar = new InlineLeafParser(scanner, registry, broad);
            for (final var source : List.of("", "plain text", "$$", "$$$", "$$value$$", "$$first\nsecond$$")) {
                final var normal = program(source, SubstitutionParser.orderedBlockFamilies(null), grammar, false);
                final boolean expected = !broad && (source.equals("$$value$$") || source.equals("$$first\nsecond$$"));
                assertEquals(expected, normal.requiresStageExecution(false), source);
                assertEquals(expected, normal.requiresExecution(false), source);
                assertSame(source, normal.source());
                final var withoutMacros = program(source, SubstitutionParser.orderedBlockFamilies("-macros"), grammar, false);
                assertFalse(withoutMacros.requiresStageExecution(false), source);
                assertFalse(withoutMacros.requiresExecution(false), source);
                assertSame(source, withoutMacros.source());
            }
        }
    }

    @Test
    void nullGrammarKeepsExistingHardbreakAndCounterStageRequirements() {
        final var families = SubstitutionParser.orderedBlockFamilies("-macros");
        assertFalse(program("first\nsecond", families, null, false).requiresStageExecution(false));
        assertTrue(program("first\nsecond", families, null, true).requiresStageExecution(false));
        for (final var source : List.of("first +\nsecond", "first  \nsecond", "{counter:value}", "{counter2:value}")) {
            final var program = program(source, families, null, false);
            assertTrue(program.requiresStageExecution(false), source);
            assertSame(source, program.source());
        }
    }

    @Test
    void nullGrammarPostReplacementExecutionRetainsOldHardbreakOutputAndOriginalSource() {
        for (final var source : List.of("first +\nsecond", "first  \nsecond", "first\nsecond")) {
            final var program = program(source, List.of(Family.POST_REPLACEMENTS), null, source.equals("first\nsecond"));
            for (int invocation = 0; invocation < 2; invocation++) {
                assertTrue(program.requiresStageExecution(false));
                assertEquals(List.of(new Source("first"), new Leaf(new LineBreak()), new Source("second")),
                        program.execute(name -> null, false));
                assertSame(source, program.source());
            }
        }
    }

    @Test
    void nullSourceFailureRemainsDeferredAndHardbreaksStillShortCircuitIt() {
        final var families = SubstitutionParser.orderedBlockFamilies("-macros");
        final var program = program(null, families, null, false);
        assertEquals("source", assertThrows(NullPointerException.class, () -> program.requiresStageExecution(false)).getMessage());
        assertTrue(program(null, families, null, true).requiresStageExecution(false));
    }

    private static NormalSubstitutionProgram program(final String source, final List<Family> families,
                                                     final InlineLeafParser grammar, final boolean hardbreaks) {
        return new NormalSubstitutionProgram(source, Map.of(), Map.of(), families, new TextScanner(), grammar, hardbreaks, Map.of());
    }
}
