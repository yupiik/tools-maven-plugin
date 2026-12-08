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
package io.yupiik.asciidoc.parser.parallelretained;

import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class RetainedEligibilityFactsTest {
    @Test
    void familyFactsUseTheOrderedSnapshotIncludingDuplicates() {
        final var normal = SubstitutionParser.orderedBlockFamilies(null);
        final var withoutMacros = SubstitutionParser.orderedBlockFamilies("-macros");
        final var selections = new ArrayList<List<Family>>();
        for (int mask = 0; mask < 1 << Family.values().length; mask++) {
            final var selected = new ArrayList<Family>();
            for (final var family : Family.values()) {
                if ((mask & (1 << family.ordinal())) != 0) {
                    selected.add(family);
                }
            }
            selections.add(List.copyOf(selected));
            Collections.reverse(selected);
            selections.add(List.copyOf(selected));
        }
        selections.add(List.of(Family.ATTRIBUTES, Family.ATTRIBUTES, Family.MACROS));
        for (final var selection : selections) {
            final var callerFamilies = new ArrayList<>(selection);
            final var program = program("ordinary BODY", callerFamilies, new TextScanner());
            callerFamilies.clear();
            final boolean ordinary = selection.equals(normal) || selection.equals(withoutMacros);
            for (int repeat = 0; repeat < 3; repeat++) {
                assertEquals(selection, program.families());
                assertEquals(ordinary, program.defaultInlineSubstitutions(), selection.toString());
                assertEquals(!ordinary, program.requiresStageExecution(false), selection.toString());
                assertEquals(!ordinary, program.requiresExecution(false), selection.toString());
                assertTrue(program.requiresStageExecution(true));
            }
        }
    }

    @Test
    void candidatePassProbesStillObserveScannerChangesOnEveryQuery() {
        final var scanner = new MutableScanner();
        final var program = program("pass:m[raw]", SubstitutionParser.orderedBlockFamilies(null), scanner);
        assertEquals(0, scanner.matchers);
        for (final boolean reject : List.of(false, true, false, true)) {
            scanner.rejectPass = reject;
            final int before = scanner.matchers;
            assertEquals(!reject, program.requiresStageExecution(false));
            assertEquals(before + 1, scanner.matchers);
            assertEquals(!reject, program.requiresExecution(false));
            assertEquals(before + 2, scanner.matchers);
            assertTrue(program.requiresStageExecution(true));
            assertEquals(before + 2, scanner.matchers);
        }
    }

    @Test
    void anchorCandidateDoesNotMemoizeLexicalGrammarHooks() {
        final var scanner = new MutableScanner();
        final var program = program("[[[ref,*label*]]]", SubstitutionParser.orderedBlockFamilies(null), scanner);
        assertEquals(0, scanner.quoteCalls);
        for (int repeat = 0; repeat < 3; repeat++) {
            final int before = scanner.quoteCalls;
            program.requiresStageExecution(false);
            assertTrue(scanner.quoteCalls > before);
        }
        final int before = scanner.quoteCalls;
        assertTrue(program.requiresStageExecution(true));
        assertEquals(before, scanner.quoteCalls);
    }

    @Test
    void inertBodyRemainsTransportedAndDropLineRemainsContextual() {
        final var program = program("ordinary BODY", SubstitutionParser.orderedBlockFamilies(null), new TextScanner());
        final var options = NormalSubstitutionProgram.retain(Map.of("role", "body"), program);
        for (int repeat = 0; repeat < 3; repeat++) {
            assertFalse(program.requiresExecution(false));
            assertTrue(program.requiresExecution(true));
            assertFalse(program.requiresExecution(false));
            assertSame(program, NormalSubstitutionProgram.from(options));
            assertEquals(Map.of("role", "body"), options);
            assertEquals(List.of(new NormalSubstitutionProgram.Source("ordinary BODY")), program.execute(name -> null, false));
        }
    }

    private static NormalSubstitutionProgram program(final String source, final List<Family> families,
                                                      final TextScanner scanner) {
        return new NormalSubstitutionProgram(source, Map.of(), Map.of(), families, scanner,
                new InlineLeafParser(scanner), false, Map.of());
    }

    private static final class MutableScanner extends TextScanner {
        private boolean rejectPass;
        private int matchers;
        private int quoteCalls;

        @Override
        public PassthroughMatcher passthroughMatcher(final String source) {
            matchers++;
            return super.passthroughMatcher(source);
        }

        @Override
        public boolean isEscaped(final String source, final int offset) {
            return rejectPass && source.startsWith("pass:", offset) || super.isEscaped(source, offset);
        }

        @Override
        public int constrainedEnd(final String source, final int open, final char mark) {
            quoteCalls++;
            return super.constrainedEnd(source, open, mark);
        }
    }
}
