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
package io.yupiik.asciidoc.parser.performanceplans;

import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultSubstitutionSelectionTest {
    private static final List<Family> NORMAL = List.of(
            Family.SPECIAL_CHARACTERS, Family.QUOTES, Family.ATTRIBUTES,
            Family.REPLACEMENTS, Family.MACROS, Family.POST_REPLACEMENTS);
    private static final List<Family> WITHOUT_MACROS = List.of(
            Family.SPECIAL_CHARACTERS, Family.QUOTES, Family.ATTRIBUTES,
            Family.REPLACEMENTS, Family.POST_REPLACEMENTS);

    @Test
    void defaultSelectionsKeepTheirHistoricalOrder() {
        for (final var selection : Arrays.asList(null, "", " ", "\t\n\r", "\u2003")) {
            assertEquals(NORMAL, SubstitutionParser.orderedBlockFamilies(selection), selection);
            assertEquals(List.of(Family.SPECIAL_CHARACTERS),
                    SubstitutionParser.orderedVerbatimFamilies(selection), selection);
        }
        assertEquals(NORMAL, SubstitutionParser.orderedBlockFamilies("normal"));
        assertEquals(NORMAL, SubstitutionParser.orderedBlockFamilies(" normal "));
        assertEquals(WITHOUT_MACROS, SubstitutionParser.orderedBlockFamilies("-macros"));
        assertEquals(WITHOUT_MACROS, SubstitutionParser.orderedBlockFamilies(" -macros "));
        assertEquals(WITHOUT_MACROS, SubstitutionParser.orderedBlockFamilies("normal,-macros"));
    }

    @Test
    void aliasesReplacementAppendPrependAndRemovalKeepOrder() {
        assertEquals(List.of(Family.SPECIAL_CHARACTERS), SubstitutionParser.orderedBlockFamilies("specialchars"));
        assertEquals(List.of(), SubstitutionParser.orderedBlockFamilies("none"));
        assertEquals(List.of(Family.ATTRIBUTES, Family.QUOTES),
                SubstitutionParser.orderedBlockFamilies("attributes,quotes,attributes"));
        assertEquals(List.of(Family.QUOTES, Family.SPECIAL_CHARACTERS, Family.ATTRIBUTES,
                        Family.REPLACEMENTS, Family.MACROS, Family.POST_REPLACEMENTS),
                SubstitutionParser.orderedBlockFamilies("quotes+"));
        assertEquals(NORMAL, SubstitutionParser.orderedBlockFamilies("+quotes"));
        assertEquals(NORMAL, SubstitutionParser.orderedBlockFamilies("normal,+quotes"));
        assertEquals(List.of(Family.SPECIAL_CHARACTERS, Family.QUOTES, Family.ATTRIBUTES,
                        Family.REPLACEMENTS, Family.POST_REPLACEMENTS, Family.MACROS),
                SubstitutionParser.orderedBlockFamilies("-macros,+macros"));
        assertEquals(List.of(Family.MACROS, Family.SPECIAL_CHARACTERS, Family.QUOTES,
                        Family.ATTRIBUTES, Family.REPLACEMENTS, Family.POST_REPLACEMENTS),
                SubstitutionParser.orderedBlockFamilies("-macros,macros+"));
        assertEquals(List.of(Family.ATTRIBUTES, Family.SPECIAL_CHARACTERS),
                SubstitutionParser.orderedVerbatimFamilies("attributes+"));
        assertEquals(List.of(Family.SPECIAL_CHARACTERS, Family.ATTRIBUTES),
                SubstitutionParser.orderedVerbatimFamilies("+attributes"));
        assertEquals(List.of(), SubstitutionParser.orderedVerbatimFamilies("callouts"));
        assertEquals(List.of(), SubstitutionParser.orderedVerbatimFamilies("-specialchars"));
    }

    @Test
    void unsupportedSelectionsPreserveNormalFallbackAndNullVerbatimContract() {
        for (final var selection : List.of("extension", "attributes,extension", "normal,+extension", "+", "q", "NORMAL")) {
            assertEquals(NORMAL, SubstitutionParser.orderedBlockFamilies(selection), selection);
            assertNull(SubstitutionParser.orderedVerbatimFamilies(selection), selection);
        }
        assertEquals(NORMAL, SubstitutionParser.orderedBlockFamilies("verbatim"));
        assertEquals(NORMAL, SubstitutionParser.orderedBlockFamilies("-"));
        assertEquals(List.of(Family.SPECIAL_CHARACTERS), SubstitutionParser.orderedVerbatimFamilies("-"));
        assertEquals(List.of(Family.SPECIAL_CHARACTERS), SubstitutionParser.orderedVerbatimFamilies("verbatim"));
        assertEquals(NORMAL, SubstitutionParser.orderedBlockFamilies(", ,"));
    }

    @Test
    void returnedFamilySelectionsAreImmutableAndModificationsDoNotPolluteDefaults() {
        for (final var selection : Arrays.asList(null, "", "\u2003", "normal", "-macros", "quotes+", "none", "extension")) {
            final var block = SubstitutionParser.orderedBlockFamilies(selection);
            assertThrows(UnsupportedOperationException.class, () -> block.add(Family.MACROS), selection);
            if (!block.isEmpty()) {
                assertThrows(UnsupportedOperationException.class, () -> block.set(0, Family.MACROS), selection);
                assertThrows(UnsupportedOperationException.class, () -> block.remove(0), selection);
            }
            final var verbatim = SubstitutionParser.orderedVerbatimFamilies(selection);
            if (verbatim != null) {
                assertThrows(UnsupportedOperationException.class, () -> verbatim.add(Family.QUOTES), selection);
                if (!verbatim.isEmpty()) {
                    assertThrows(UnsupportedOperationException.class, () -> verbatim.set(0, Family.MACROS), selection);
                    assertThrows(UnsupportedOperationException.class, () -> verbatim.remove(0), selection);
                }
            }
        }
        SubstitutionParser.orderedBlockFamilies("-normal,+attributes");
        SubstitutionParser.orderedVerbatimFamilies("-verbatim,+quotes");
        assertEquals(NORMAL, SubstitutionParser.orderedBlockFamilies(null));
        assertEquals(WITHOUT_MACROS, SubstitutionParser.orderedBlockFamilies("-macros"));
        assertEquals(List.of(Family.SPECIAL_CHARACTERS), SubstitutionParser.orderedVerbatimFamilies(null));
    }

    @Test
    void resolveBlockRetainsCallerOwnedMutableDefaults() {
        for (final var selection : Arrays.asList(null, "", "\t", ", ,")) {
            final var defaults = new LinkedHashSet<>(List.of("quotes", "attributes"));
            final var resolved = SubstitutionParser.resolveBlock(selection, defaults);
            resolved.add("macros");
            assertEquals(List.of("quotes", "attributes", "macros"), new ArrayList<>(defaults));
            defaults.remove("quotes");
            assertEquals(List.of("attributes", "macros"), new ArrayList<>(resolved));
        }
        final var defaults = new LinkedHashSet<>(List.of("quotes", "attributes"));
        final var modified = SubstitutionParser.resolveBlock("-quotes", defaults);
        modified.add("macros");
        assertEquals(List.of("quotes", "attributes"), new ArrayList<>(defaults));
        assertEquals(List.of("attributes", "macros"), new ArrayList<>(modified));
    }

    @Test
    void boundedNormalAndPassAdaptersRetainTheirContracts() {
        assertEquals(new LinkedHashSet<>(NORMAL), SubstitutionParser.normalBlockFamilies(null));
        assertEquals(new LinkedHashSet<>(WITHOUT_MACROS), SubstitutionParser.normalBlockFamilies("-macros"));
        assertThrows(UnsupportedOperationException.class,
                () -> SubstitutionParser.normalBlockFamilies(null).remove(Family.MACROS));
        assertFalse(SubstitutionParser.supportedInlineBlock(null));
        assertTrue(SubstitutionParser.supportedInlineBlock("-macros"));
        assertFalse(SubstitutionParser.supportedInlineBlock("callouts"));
        final var warnings = new ArrayList<String>();
        final var pass = SubstitutionParser.resolvePass("n,-m", warnings::add);
        assertEquals(Map.of("pass-subs", "specialcharacters,quotes,attributes,replacements,post_replacements"), pass);
        assertEquals(List.of(), warnings);
        assertThrows(UnsupportedOperationException.class, () -> pass.put("pass-subs", "macros"));
    }
}
