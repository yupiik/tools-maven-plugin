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
package io.yupiik.asciidoc.parser.paralleloptions;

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

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class RepeatedLayoutRetentionTest {
    @Test
    void repeatedNativeLayoutReusesImmutableSnapshotAndAllPrivateProvenance() {
        final var attributes = AttributeEnvironment.copyOf(Map.of("title", "same", "reftext", "ref", "label", "label"));
        attributes.remove("removed");
        final var lexical = new InlineLeafParser();
        final var body = NormalSubstitutionProgram.selectedField("body", 0, Map.of(), Map.of(), new TextScanner(), lexical);
        final var field = new SelectedFieldProgram("field", 0);
        final var label = new Text(List.of(), "label", Map.of());
        final var source = new InlineSource("ref", List.of());
        final var channel = new ParsingOptions.OptionChannel(source, List.of(0), label, List.of());
        final var list = new ParsingOptions.OptionList(source, Map.of("reftext", channel), body, List.of());
        final var anchor = new ParsingOptions.AnchorField(source, 0, 3, body, List.of(), List.of());
        final var numbering = new ParsingOptions.SectionNumbering(true, 3);
        final var principal = new ParsingOptions.DescriptionPrincipal(label, 1);
        Map<String, String> options = ParsingOptions.retain(attributes, body);
        options = ParsingOptions.retainField(options, "title", field);
        options = ParsingOptions.retainInlineField(options, "label", label);
        options = ParsingOptions.retainAnchorSyntax(options, ParsingOptions.AnchorSyntax.BIBLIOGRAPHY);
        options = ParsingOptions.retainAnchorField(options, anchor);
        options = ParsingOptions.retainOptionList(options, list);
        options = ParsingOptions.retainSectionNumbering(options, numbering);
        options = ParsingOptions.retainDescriptionPrincipals(options, List.of(principal));
        options = MacroFields.attach(options, List.of(new MacroFields.Field("value", MacroFields.Mode.RAW, "raw", label, body, List.of())));
        options = ParsingOptions.bindLexical(options, lexical);
        options = ParsingOptions.retainCellStyle(options, ParsingOptions.CellStyle.STRONG);
        final var inline = ParsingOptions.inlineField(options);
        final var macro = MacroFields.from(options);
        attributes.put("title", "changed");
        attributes.put("removed", "restored");
        for (final var layout : Arrays.asList(null, ParsingOptions.Layout.QUOTE, ParsingOptions.Layout.VERSE)) {
            final var snapshot = ParsingOptions.retainLayout(options, layout);
            for (int repeat = 0; repeat < 3; repeat++) {
                final var retained = ParsingOptions.retainLayout(snapshot, layout);
                assertSame(snapshot, retained);
                assertSame(layout, ParsingOptions.layout(retained));
                assertSame(body, ParsingOptions.from(retained));
                assertSame(lexical, ParsingOptions.lexical(retained));
                assertSame(field, ParsingOptions.fieldFrom(retained, "title"));
                assertSame(inline, ParsingOptions.inlineField(retained));
                assertSame(anchor, ParsingOptions.anchorField(retained));
                assertSame(ParsingOptions.AnchorSyntax.BIBLIOGRAPHY, ParsingOptions.anchorSyntax(retained));
                assertSame(list, ParsingOptions.optionList(retained));
                assertSame(numbering, ParsingOptions.sectionNumbering(retained));
                assertEquals(List.of(principal), ParsingOptions.descriptionPrincipals(retained));
                assertSame(macro, MacroFields.from(retained));
                assertSame(ParsingOptions.CellStyle.STRONG, ParsingOptions.cellStyle(retained));
                assertTrue(ParsingOptions.isExplicitlyUnset(retained, "removed"));
                assertFalse(ParsingOptions.physicalLineBoundaries(retained));
                final var plain = Map.of("title", "same", "reftext", "ref", "label", "label");
                assertEquals(plain, retained);
                assertEquals(retained, plain);
                assertEquals(plain.hashCode(), retained.hashCode());
                assertThrows(UnsupportedOperationException.class, () -> retained.put("title", "other"));
                assertThrows(UnsupportedOperationException.class, () -> retained.entrySet().iterator().next().setValue("other"));
            }
        }
    }

    @Test
    void sameLayoutStillResetsPhysicalBoundariesAndSnapshotsMutableOwners() {
        for (final var layout : Arrays.asList(null, ParsingOptions.Layout.QUOTE, ParsingOptions.Layout.VERSE)) {
            final var caller = new HashMap<>(Map.of("title", "same"));
            final var tracked = AttributeEnvironment.track(caller);
            tracked.remove("removed");
            final var snapshot = ParsingOptions.retainLayout(tracked, layout);
            final var physical = ParsingOptions.withPhysicalLineBoundaries(snapshot);
            final var reset = ParsingOptions.retainLayout(physical, layout);
            caller.put("title", "changed");
            tracked.put("removed", "restored");
            assertNotSame(physical, reset);
            assertTrue(ParsingOptions.physicalLineBoundaries(physical));
            assertFalse(ParsingOptions.physicalLineBoundaries(reset));
            assertSame(layout, ParsingOptions.layout(reset));
            assertEquals(Map.of("title", "same"), reset);
            assertEquals(snapshot, reset);
            // withPhysicalLineBoundaries retains its existing UNSET behavior; layout retention
            // must neither infer new removals nor consult the now-mutated caller environment.
            assertEquals(ParsingOptions.isExplicitlyUnset(physical, "removed"), ParsingOptions.isExplicitlyUnset(reset, "removed"));
            assertTrue(ParsingOptions.isExplicitlyUnset(snapshot, "removed"));
        }
    }

    @Test
    void plainMapsRemainDefensivelyCopiedEvenWhenRequestedLayoutIsNull() {
        final var caller = new HashMap<>(Map.of("title", "same"));
        final var snapshot = ParsingOptions.retainLayout(caller, null);
        assertNotSame(caller, snapshot);
        caller.clear();
        assertEquals(Map.of("title", "same"), snapshot);
        assertThrows(UnsupportedOperationException.class, () -> snapshot.clear());
    }

    @Test
    void layoutReplacementAndClearingDoNotChangeOriginalOrFieldSelection() {
        final var first = new SelectedFieldProgram("first", 0);
        final var next = new SelectedFieldProgram("next", 0);
        final var original = ParsingOptions.retainLayout(ParsingOptions.retainField(Map.of("title", "same"), "title", first), ParsingOptions.Layout.VERSE);
        final var retained = ParsingOptions.retainLayout(original, ParsingOptions.Layout.VERSE);
        final var replacement = ParsingOptions.retainLayout(retained, ParsingOptions.Layout.QUOTE);
        final var cleared = ParsingOptions.retainLayout(replacement, null);
        assertSame(ParsingOptions.Layout.VERSE, ParsingOptions.layout(original));
        assertSame(ParsingOptions.Layout.QUOTE, ParsingOptions.layout(replacement));
        assertNull(ParsingOptions.layout(cleared));
        assertNotSame(original, replacement);
        assertNotSame(replacement, cleared);
        final var incoming = ParsingOptions.retainField(Map.of("title", "same"), "title", next);
        assertSame(next, ParsingOptions.fieldFrom(ParsingOptions.project(retained, incoming, Set.of("title")), "title"));
        assertSame(first, ParsingOptions.fieldFrom(ParsingOptions.project(retained, incoming, Set.of()), "title"));
        assertNull(ParsingOptions.fieldFrom(ParsingOptions.project(retained, Map.of("title", "same")), "title"));
        final var mutable = AttributeEnvironment.copyOf(retained);
        mutable.put("title", "copy only");
        assertEquals("same", original.get("title"));
        assertEquals("copy only", mutable.get("title"));
        assertNull(ParsingOptions.layout(new HashMap<>(retained)));
    }
}
