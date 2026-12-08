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
package io.yupiik.asciidoc.parser.passcompat;

import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineReplacements;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSource.OpaqueRange;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family.ATTRIBUTES;
import static io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family.MACROS;
import static io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family.QUOTES;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PassOriginPlanTest {
    @Test
    void introducedPlusesNeverBecomeOpaqueEvenWhenIdenticalToOriginals() {
        final var result = plan("a,m").executeWithOrigins("+same+ {name} +same+", (family, source) -> {
            if (family == ATTRIBUTES) {
                return InlineSource.literal(source.text().replace("{name}", "+same+"));
            }
            assertEquals(List.of(new OpaqueRange(0, 6, 1), new OpaqueRange(14, 20, 1)), source.opaqueRanges());
            return source;
        });
        assertEquals("same +same+ same", result);
    }

    @Test
    void replacementsAndSpecialCharactersRebaseOnlyOriginalRanges() {
        assertEquals("&amp; raw ... +generated &amp;#8230;&amp;#8203;+ &lt;x&gt;", plan("a,r,c,m")
                .executeWithOrigins("& +raw ...+ {name} ++<x>++", (family, source) -> switch (family) {
                    case ATTRIBUTES -> InlineSource.literal(source.text().replace("{name}", "+generated ...+"));
                    case REPLACEMENTS -> InlineSource.literal(InlineReplacements.applyPassthrough(source.text()));
                    case SPECIAL_CHARACTERS -> InlineSource.literal(InlineSubstitutionPlan.specialCharacters(source.text()));
                    default -> source;
                }));
    }

    @Test
    void grammarCanWrapAcrossOpaqueRangesWithoutLosingTheirOrigins() {
        assertEquals("<strong>left raw +generated+ right</strong>", plan("a,q,m")
                .executeWithOrigins("left +raw+ {name} right", (family, source) -> {
                    if (family == ATTRIBUTES) {
                        return InlineSource.literal(source.text().replace("{name}", "+generated+"));
                    }
                    if (family == QUOTES) {
                        final var ranges = source.opaqueRanges().stream()
                                .map(it -> new OpaqueRange(it.start() + 8, it.end() + 8, it.signs())).toList();
                        return new InlineSource("<strong>" + source.text() + "</strong>", ranges);
                    }
                    return source;
                }));
    }

    @Test
    void declaredOrderDefersAttributesAndAllowsMacroIntroducedReferences() {
        final var phases = new ArrayList<InlineSubstitutionPlan.Family>();
        assertEquals("VALUE", plan("m,a").executeWithOrigins("macro", (family, source) -> {
            phases.add(family);
            return InlineSource.literal(family == MACROS ? "{name}" : source.text().replace("{name}", "VALUE"));
        }));
        assertEquals(List.of(MACROS, ATTRIBUTES), phases);
        assertEquals("{name}", plan("a,m").executeWithOrigins("macro", (family, source) ->
                InlineSource.literal(family == MACROS ? "{name}" : source.text().replace("{name}", "VALUE"))));
    }

    @Test
    void noMacrosMeansOriginalPlusIsNotAnExtractedRange() {
        assertEquals("+VALUE+", plan("a").executeWithOrigins("+{name}+", (family, source) -> {
            assertTrue(source.opaqueRanges().isEmpty());
            return InlineSource.literal(source.text().replace("{name}", "VALUE"));
        }));
    }

    @Test
    void originalOpaqueAttributeReferencesNeverReachAttributeCallbacks() {
        assertEquals("{counter:n} 1", plan("a,m").executeWithOrigins("+{counter:n}+ {counter:n}", (family, source) -> {
            if (family == ATTRIBUTES) {
                return InlineSource.literal(source.text().replace("{counter:n}", "1"));
            }
            return source;
        }));
    }

    @Test
    void slicingUsesCoordinatesNotRepeatedSubstringSearch() {
        final var source = InlineSource.extract("++same++ ++same++", new TextScanner());
        assertEquals(new InlineSource("++same++", List.of(new OpaqueRange(0, 8, 2))), source.slice(9, 17));
        assertEquals(InlineSource.literal(" "), source.slice(8, 9));
        assertThrows(IllegalArgumentException.class, () -> source.slice(1, 8));
        assertThrows(IllegalArgumentException.class, () -> source.slice(0, 16));
    }

    @Test
    void originExtractionHonorsScannerExtensionHooks() {
        final var scanner = new TextScanner() {
            @Override
            public InlinePassthrough passthroughAt(final String line, final int start, final int limit) {
                return null;
            }
        };
        assertEquals(InlineSource.literal("+raw+"), InlineSource.extract("+raw+", scanner));
    }

    @Test
    void repeatedExecutionDoesNotLeakProvenance() {
        final var plan = plan("a,m");
        for (int i = 0; i < 10; i++) {
            assertEquals("raw +raw+", plan.executeWithOrigins("+raw+ {name}", (family, source) ->
                    family == ATTRIBUTES ? InlineSource.literal(source.text().replace("{name}", "+raw+")) : source));
            assertEquals("+raw+", plan.executeWithOrigins("{name}", (family, source) ->
                    family == ATTRIBUTES ? InlineSource.literal("+raw+") : source));
        }
    }

    @Test
    void manyRangesStayOrderedAfterLengthChangingStages() {
        for (final int count : new int[]{64, 256, 1024, 4096}) {
            final var source = ("+raw+ {name} ").repeat(count);
            assertEquals(("raw +generated+ ").repeat(count), plan("a,m").executeWithOrigins(source, (family, input) ->
                    family == ATTRIBUTES ? InlineSource.literal(input.text().replace("{name}", "+generated+")) : input));
        }
    }

    @Test
    void invalidRangesAreRejectedAtTheBoundary() {
        assertThrows(IllegalArgumentException.class, () -> new OpaqueRange(-1, 4, 1));
        assertThrows(IllegalArgumentException.class, () -> new OpaqueRange(0, 4, 3));
        assertThrows(IllegalArgumentException.class, () -> new InlineSource("+raw+", List.of(new OpaqueRange(1, 4, 1))));
        assertThrows(IllegalArgumentException.class, () -> new InlineSource("+raw+", List.of(new OpaqueRange(0, 6, 1))));
        assertThrows(IllegalArgumentException.class, () -> new InlineSource("+raw+", List.of(new OpaqueRange(0, 5, 1), new OpaqueRange(0, 5, 1))));
    }

    private static InlineSubstitutionPlan plan(final String families) {
        return InlineSubstitutionPlan.resolve(families, message -> { throw new AssertionError(message); });
    }
}
