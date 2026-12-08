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
package io.yupiik.asciidoc.parser.performanceprojection;

import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.extension.MacroFields;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.SelectedFieldProgram;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ParsingOptionsProjectionTest {
    @Test
    void metadataFreeProjectionPreservesCallerOwnershipAndMapContract() {
        final var entries = new HashMap<>(Map.of("title", "same"));
        final var origin = new HashMap<>(Map.of("title", "other"));
        final var projected = ParsingOptions.project(entries, origin, Set.of("title", "absent"));
        assertSame(entries, projected);
        entries.put("role", "later");
        projected.put("title", "changed");
        assertEquals(Map.of("title", "changed", "role", "later"), projected);
        assertEquals(projected.hashCode(), entries.hashCode());
        assertEquals("other", origin.get("title"));

        final var owned = ParsingOptions.retain(entries, null);
        assertSame(owned, ParsingOptions.project(owned, origin));
        assertSame(entries, ParsingOptions.project(entries, ParsingOptions.retain(Map.of(), null)));
        entries.clear();
        assertEquals(Map.of("title", "changed", "role", "later"), owned);
        assertThrows(UnsupportedOperationException.class, () -> owned.put("title", "bad"));
    }

    @Test
    void metadataFreeMergeCopiesEvenEmptyInputsAndKeepsFirstPrecedence() {
        for (final var seed : List.of(Map.<String, String>of(), Map.of("title", "first"))) {
            final var first = new HashMap<>(seed);
            final var next = new HashMap<>(Map.of("title", "next", "role", "r"));
            final var merged = ParsingOptions.merge(first, next);
            assertNotSame(first, merged);
            assertNotSame(next, merged);
            assertEquals(seed.isEmpty() ? "next" : "first", merged.get("title"));
            first.clear();
            next.clear();
            assertEquals("r", merged.get("role"));
            merged.put("copy", "only");
            assertFalse(first.containsKey("copy"));
            assertFalse(next.containsKey("copy"));
        }
        final var empty = new HashMap<String, String>();
        final var merged = ParsingOptions.merge(empty, empty);
        merged.put("copy", "only");
        assertTrue(empty.isEmpty());
        assertSame(empty, ParsingOptions.merge(empty, null));
        assertSame(empty, ParsingOptions.merge(null, empty));
        assertEquals(Map.of(), ParsingOptions.merge(null, null));
    }

    @Test
    void metadataFreeMergeDoesNotAddNullRestrictionsToPlainMaps() {
        final var first = new HashMap<String, String>();
        first.put(null, "null key");
        first.put("title", null);
        final var next = new HashMap<>(Map.of("title", "next"));
        final var merged = ParsingOptions.merge(first, next);
        assertEquals(first, merged);
        assertTrue(merged.containsKey("title"));
        assertNull(merged.get("title"));
        assertEquals("null key", merged.get(null));
    }

    @Test
    void bodyAndLexicalProjectionKeepsBindingsButResetsInvocationBoundaries() {
        final var lexical = new InlineLeafParser();
        final var body = NormalSubstitutionProgram.selectedField("body", 0, Map.of(), Map.of(), new TextScanner(), lexical);
        final var origin = ParsingOptions.bindLexical(ParsingOptions.retain(Map.of(), body), lexical);
        final var entries = new HashMap<>(Map.of("title", "same"));
        final var projected = ParsingOptions.project(entries, origin);
        entries.clear();
        assertEquals(Map.of("title", "same"), projected);
        assertSame(body, ParsingOptions.from(projected));
        assertSame(lexical, ParsingOptions.lexical(projected));
        assertSame(projected, ParsingOptions.project(projected, Map.of()));

        final var bounded = ParsingOptions.withPhysicalLineBoundaries(origin);
        assertTrue(ParsingOptions.physicalLineBoundaries(bounded));
        for (final var result : List.of(ParsingOptions.project(bounded, Map.of()),
                ParsingOptions.merge(bounded, Map.of()), ParsingOptions.merge(Map.of(), bounded))) {
            assertSame(body, ParsingOptions.from(result));
            assertSame(lexical, ParsingOptions.lexical(result));
            assertFalse(ParsingOptions.physicalLineBoundaries(result));
        }
        assertTrue(ParsingOptions.physicalLineBoundaries(bounded));
    }

    @Test
    void fieldPrecedenceIsIdentityBasedAndPlainSelectionsInvalidateOnlySelectedFields() {
        final var firstField = new SelectedFieldProgram("{name}", 0);
        final var nextField = new SelectedFieldProgram("{name}", 0);
        assertEquals(firstField, nextField);
        final var first = ParsingOptions.retainField(Map.of("title", "same"), "title", firstField);
        final var next = ParsingOptions.retainField(Map.of("title", "same"), "title", nextField);
        assertSame(firstField, ParsingOptions.fieldFrom(ParsingOptions.merge(first, next), "title"));
        assertSame(nextField, ParsingOptions.fieldFrom(ParsingOptions.merge(next, first), "title"));
        assertSame(firstField, ParsingOptions.fieldFrom(ParsingOptions.merge(first, Map.of()), "title"));
        assertNull(ParsingOptions.fieldFrom(ParsingOptions.merge(Map.of("title", "same"), next), "title"));
        assertSame(nextField, ParsingOptions.fieldFrom(ParsingOptions.project(first, next), "title"));
        assertSame(firstField, ParsingOptions.fieldFrom(ParsingOptions.project(first, Map.of(), Set.of()), "title"));
        assertNull(ParsingOptions.fieldFrom(ParsingOptions.project(Map.of(), next, Set.of("title")), "title"));
    }

    @Test
    void emptyTrackedMapsStillSnapshotUnsetProvenance() {
        final var tracked = AttributeEnvironment.copyOf(Map.of("imagesdir", "old"));
        tracked.remove("imagesdir");
        final var projected = ParsingOptions.project(new HashMap<>(), tracked);
        final var firstUnset = ParsingOptions.merge(tracked, Map.of());
        final var nextUnset = ParsingOptions.merge(Map.of(), tracked);
        tracked.put("imagesdir", "later");
        for (final var result : List.of(projected, firstUnset, nextUnset)) {
            assertTrue(result.isEmpty());
            assertTrue(ParsingOptions.isExplicitlyUnset(result, "imagesdir"));
            assertThrows(UnsupportedOperationException.class, () -> result.put("imagesdir", "bad"));
        }
        final var restored = ParsingOptions.merge(Map.of("imagesdir", "visible"), nextUnset);
        assertEquals("visible", restored.get("imagesdir"));
        assertFalse(ParsingOptions.isExplicitlyUnset(restored, "imagesdir"));
        assertFalse(ParsingOptions.isExplicitlyUnset(tracked, "imagesdir"));
    }

    @Test
    void mergeMatchesTwoStageProjectionAcrossEmptyAndPopulatedMetadataChannels() {
        final var fixtures = fixtures();
        for (int first = 0; first < fixtures.size(); first++) {
            for (int next = 0; next < fixtures.size(); next++) {
                final var left = fixtures.get(first);
                final var right = fixtures.get(next);
                final var entries = new HashMap<>(right);
                entries.putAll(left);
                final var selected = new HashSet<>(right.keySet());
                selected.removeAll(left.keySet());
                final var expected = ParsingOptions.project(ParsingOptions.project(entries, right, selected), left, left.keySet());
                final var actual = ParsingOptions.merge(left, right);
                assertEquivalent(expected, actual, "first=" + first + ", next=" + next);
            }
        }
    }

    private List<Map<String, String>> fixtures() {
        final var lexical = new InlineLeafParser();
        final var body = NormalSubstitutionProgram.selectedField("body", 0, Map.of(), Map.of(), new TextScanner(), lexical);
        final var source = InlineSource.literal("same");
        final var label = new Text(List.of(), "label", Map.of());
        final var channel = new ParsingOptions.OptionChannel(source, List.of(0), label, null);
        final var fixtures = new ArrayList<Map<String, String>>();
        for (final var entries : List.of(Map.<String, String>of(), Map.of("title", "same", "reftext", "same", "text", "same"))) {
            fixtures.add(entries);
            fixtures.add(ParsingOptions.retain(entries, null));
            fixtures.add(ParsingOptions.retain(entries, body));
            fixtures.add(ParsingOptions.bindLexical(entries, lexical));
            fixtures.add(ParsingOptions.retainField(entries, "title", new SelectedFieldProgram("{name}", 0)));
            fixtures.add(ParsingOptions.retainLayout(entries, ParsingOptions.Layout.VERSE));
            fixtures.add(ParsingOptions.retainInlineField(entries, "text", label));
            fixtures.add(ParsingOptions.retainAnchorSyntax(entries, ParsingOptions.AnchorSyntax.BIBLIOGRAPHY));
            fixtures.add(ParsingOptions.retainAnchorField(entries, new ParsingOptions.AnchorField(source, 0, 4, body, null, null)));
            fixtures.add(ParsingOptions.retainOptionList(entries,
                    new ParsingOptions.OptionList(source, Map.of("", channel, "title", channel, "absent", channel), body, null)));
            fixtures.add(ParsingOptions.retainSectionNumbering(entries, new ParsingOptions.SectionNumbering(true, 3)));
            fixtures.add(ParsingOptions.retainDescriptionPrincipals(entries, List.of(new ParsingOptions.DescriptionPrincipal(label, 1))));
            fixtures.add(ParsingOptions.retainCellStyle(entries, ParsingOptions.CellStyle.STRONG));
            fixtures.add(MacroFields.attach(entries,
                    List.of(new MacroFields.Field("label", MacroFields.Mode.PARSED, "label", label, null, null))));
            fixtures.add(ParsingOptions.withPhysicalLineBoundaries(entries));
            final var tracked = AttributeEnvironment.copyOf(entries);
            tracked.remove("imagesdir");
            fixtures.add(tracked);
            fixtures.add(ParsingOptions.retain(tracked, body));
        }
        return fixtures;
    }

    private void assertEquivalent(final Map<String, String> expected, final Map<String, String> actual, final String context) {
        assertEquals(expected, actual, context);
        assertEquals(expected.hashCode(), actual.hashCode(), context);
        assertSame(ParsingOptions.from(expected), ParsingOptions.from(actual), context);
        assertSame(ParsingOptions.lexical(expected), ParsingOptions.lexical(actual), context);
        assertSame(ParsingOptions.layout(expected), ParsingOptions.layout(actual), context);
        assertSame(ParsingOptions.inlineField(expected), ParsingOptions.inlineField(actual), context);
        assertSame(ParsingOptions.anchorSyntax(expected), ParsingOptions.anchorSyntax(actual), context);
        assertEquals(ParsingOptions.anchorField(expected), ParsingOptions.anchorField(actual), context);
        assertEquals(ParsingOptions.optionList(expected), ParsingOptions.optionList(actual), context);
        assertSame(MacroFields.from(expected), MacroFields.from(actual), context);
        assertSame(ParsingOptions.sectionNumbering(expected), ParsingOptions.sectionNumbering(actual), context);
        assertEquals(ParsingOptions.descriptionPrincipals(expected), ParsingOptions.descriptionPrincipals(actual), context);
        assertSame(ParsingOptions.cellStyle(expected), ParsingOptions.cellStyle(actual), context);
        assertEquals(ParsingOptions.physicalLineBoundaries(expected), ParsingOptions.physicalLineBoundaries(actual), context);
        for (final var key : List.of("title", "text", "reftext", "absent", "imagesdir")) {
            assertSame(ParsingOptions.fieldFrom(expected, key), ParsingOptions.fieldFrom(actual, key), context + ": " + key);
            assertEquals(ParsingOptions.isExplicitlyUnset(expected, key), ParsingOptions.isExplicitlyUnset(actual, key), context + ": " + key);
        }
    }
}
