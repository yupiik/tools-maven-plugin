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
package io.yupiik.asciidoc.parser.performancecompactoptions;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.extension.MacroFields;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.SelectedFieldProgram;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CompactOptionsStorageTest {
    private static NormalSubstitutionProgram body(final String source, final InlineLeafParser lexical) {
        return NormalSubstitutionProgram.selectedField(source, 0, Map.of(), Map.of(), new TextScanner(), lexical);
    }

    @Test
    void bodyLexicalFieldAndLayoutCombinationsRemainIndependentThroughRepeatedTransitions() {
        for (final boolean hasBody : List.of(false, true)) {
            for (final boolean hasLexical : List.of(false, true)) {
                for (final boolean hasField : List.of(false, true)) {
                    for (final var layout : Arrays.asList(null, ParsingOptions.Layout.QUOTE, ParsingOptions.Layout.VERSE)) {
                        final var lexical = new InlineLeafParser();
                        final var program = hasBody ? body("plain", lexical) : null;
                        final var field = new SelectedFieldProgram("{value}", 0);
                        final var input = new HashMap<>(Map.of("title", "same"));
                        Map<String, String> options = ParsingOptions.retain(input, program);
                        if (hasField) {
                            options = ParsingOptions.retainField(options, "title", field);
                        }
                        options = ParsingOptions.retainLayout(options, layout);
                        options = ParsingOptions.bindLexical(options, hasLexical ? lexical : null);
                        input.put("title", "changed");
                        final var original = options;
                        for (int repeat = 0; repeat < 5; repeat++) {
                            options = ParsingOptions.project(options, options);
                            options = ParsingOptions.bindLexical(ParsingOptions.retain(options, program), hasLexical ? lexical : null);
                            assertEquals(Map.of("title", "same"), options);
                            assertSame(program, ParsingOptions.from(options));
                            assertSame(hasLexical ? lexical : null, ParsingOptions.lexical(options));
                            assertSame(hasField ? field : null, ParsingOptions.fieldFrom(options, "title"));
                            assertSame(layout, ParsingOptions.layout(options));
                            assertFalse(ParsingOptions.physicalLineBoundaries(options));
                            assertEquals(original, options);
                            assertEquals(original.hashCode(), options.hashCode());
                        }
                        final var cleared = ParsingOptions.retainLayout(ParsingOptions.retain(options, null), null);
                        assertNull(ParsingOptions.from(cleared));
                        assertNull(ParsingOptions.layout(cleared));
                        assertSame(program, ParsingOptions.from(original));
                        assertSame(layout, ParsingOptions.layout(original));
                    }
                }
            }
        }
    }

    @Test
    void fullTypedSnapshotSurvivesBodyAndLexicalReplacementWithoutChangingRecordLinkage() {
        final var firstLexical = new InlineLeafParser();
        final var nextLexical = new InlineLeafParser();
        final var program = body("origin", firstLexical);
        final var nextProgram = body("next", nextLexical);
        final var label = new Text(List.of(), "label", Map.of());
        final var source = new InlineSource("origin", List.of(new InlineSource.OpaqueRange(1, 2, 0)));
        final var events = new ArrayList<NormalSubstitutionProgram.Event>(List.of(new NormalSubstitutionProgram.Source("event")));
        final var reftext = new ArrayList<NormalSubstitutionProgram.Event>(List.of(new NormalSubstitutionProgram.Leaf(label)));
        final var ordinals = new ArrayList<>(List.of(0, 2));
        final var channel = new ParsingOptions.OptionChannel(source, ordinals, label, events, true);
        final var channels = new LinkedHashMap<>(Map.of("", channel, "title", channel));
        final var list = new ParsingOptions.OptionList(source, channels, program, events);
        final var anchor = new ParsingOptions.AnchorField(source, 1, 4, program, events, reftext, true);
        final var numbering = new ParsingOptions.SectionNumbering(true, 4);
        final var principal = new ParsingOptions.DescriptionPrincipal(label, 1);
        final var principals = new ArrayList<>(List.of(principal));
        final var field = new SelectedFieldProgram("field", 0);
        final var attributes = AttributeEnvironment.copyOf(Map.of("title", "same", "label", "label", "reftext", "ref", "removed", "old"));
        attributes.remove("removed");
        Map<String, String> original = ParsingOptions.retain(attributes, program);
        original = ParsingOptions.retainField(original, "title", field);
        original = ParsingOptions.retainLayout(original, ParsingOptions.Layout.VERSE);
        original = ParsingOptions.retainInlineField(original, "label", label);
        original = ParsingOptions.lowerInlineField(original, program, events);
        original = ParsingOptions.retainAnchorSyntax(original, ParsingOptions.AnchorSyntax.BIBLIOGRAPHY);
        original = ParsingOptions.retainAnchorField(original, anchor);
        original = ParsingOptions.retainOptionList(original, list);
        original = ParsingOptions.retainSectionNumbering(original, numbering);
        original = ParsingOptions.retainDescriptionPrincipals(original, principals);
        final var macroFields = new ArrayList<>(List.of(new MacroFields.Field("value", MacroFields.Mode.RAW, "raw field", label, program, events)));
        original = MacroFields.attach(original, macroFields);
        original = ParsingOptions.bindLexical(original, firstLexical);
        final var inline = ParsingOptions.inlineField(original);
        final var macro = MacroFields.from(original);
        attributes.put("removed", "restored");
        attributes.clear();
        events.clear();
        reftext.clear();
        ordinals.clear();
        channels.clear();
        principals.clear();
        macroFields.clear();
        Map<String, String> changed = original;
        for (int i = 0; i < 5; i++) {
            changed = ParsingOptions.bindLexical(ParsingOptions.retain(changed, nextProgram), nextLexical);
            assertSame(nextProgram, ParsingOptions.from(changed));
            assertSame(nextLexical, ParsingOptions.lexical(changed));
            assertSame(field, ParsingOptions.fieldFrom(changed, "title"));
            assertSame(ParsingOptions.Layout.VERSE, ParsingOptions.layout(changed));
            assertSame(inline, ParsingOptions.inlineField(changed));
            assertSame(program, inline.program());
            assertNull(inline.label());
            assertEquals("label", inline.key());
            assertEquals(List.of(new NormalSubstitutionProgram.Source("event")), inline.events());
            assertSame(ParsingOptions.AnchorSyntax.BIBLIOGRAPHY, ParsingOptions.anchorSyntax(changed));
            assertSame(anchor, ParsingOptions.anchorField(changed));
            assertSame(source, anchor.source());
            assertSame(program, anchor.program());
            assertEquals(1, anchor.reftextStart());
            assertEquals(4, anchor.reftextEnd());
            assertEquals(List.of(new NormalSubstitutionProgram.Leaf(label)), anchor.reftext());
            assertTrue(anchor.nativeReftext());
            assertSame(list, ParsingOptions.optionList(changed));
            assertSame(source, list.source());
            assertSame(program, list.program());
            assertSame(channel, list.channels().get("title"));
            assertEquals(List.of(0, 2), channel.ordinals());
            assertSame(label, channel.label());
            assertSame(source, channel.source());
            assertTrue(channel.positional());
            assertEquals(inline.events(), channel.events());
            assertEquals(inline.events(), anchor.events());
            assertEquals(inline.events(), list.events());
            assertSame(numbering, ParsingOptions.sectionNumbering(changed));
            assertEquals(List.of(principal), ParsingOptions.descriptionPrincipals(changed));
            assertSame(principal, ParsingOptions.descriptionPrincipals(changed).get(0));
            assertSame(label, principal.element());
            assertEquals(1, principal.inlineChildren());
            assertSame(macro, MacroFields.from(changed));
            assertSame(program, macro.fields().get(0).program());
            assertEquals(inline.events(), macro.fields().get(0).events());
            assertTrue(ParsingOptions.isExplicitlyUnset(changed, "removed"));
            assertEquals(original, changed);
            assertEquals(original.hashCode(), changed.hashCode());
        }
        assertSame(program, ParsingOptions.from(original));
        assertSame(firstLexical, ParsingOptions.lexical(original));
        assertThrows(UnsupportedOperationException.class, () -> list.channels().clear());
        assertThrows(UnsupportedOperationException.class, () -> channel.ordinals().clear());
        assertThrows(UnsupportedOperationException.class, () -> inline.events().clear());
        final var retained = changed;
        assertThrows(UnsupportedOperationException.class, () -> ParsingOptions.descriptionPrincipals(retained).clear());
    }

    @Test
    void equalVisibleValuesStillFollowSelectedOriginAndMissingSelectedKeysInvalidateFields() {
        final var lexical = new InlineLeafParser();
        final var first = new SelectedFieldProgram("{name}", 0).bind(Map.of("name", "first"), Map.of(), new TextScanner(), lexical);
        final var second = new SelectedFieldProgram("{name}", 0).bind(Map.of("name", "second"), Map.of(), new TextScanner(), lexical);
        final var left = ParsingOptions.bindLexical(ParsingOptions.retainField(Map.of("title", "same"), "title", first), lexical);
        final var right = ParsingOptions.retainField(Map.of("title", "same"), "title", second);
        for (int repeat = 0; repeat < 5; repeat++) {
            final var selected = ParsingOptions.project(left, right, Set.of("title"));
            assertSame(second, ParsingOptions.fieldFrom(selected, "title"));
            assertSame(first, ParsingOptions.fieldFrom(ParsingOptions.project(left, right, Set.of()), "title"));
            assertSame(first, ParsingOptions.fieldFrom(ParsingOptions.merge(left, right), "title"));
            assertEquals("**second**\n\nbody\n", markdown(selected));
            assertEquals("**first**\n\nbody\n", markdown(left));
            assertNull(ParsingOptions.fieldFrom(ParsingOptions.project(left, Map.of("title", "same")), "title"));
            assertNull(ParsingOptions.fieldFrom(ParsingOptions.project(Map.of(), right, Set.of("title")), "title"));
        }
    }

    @Test
    void physicalBoundaryBitNeverLeaksIntoProjectedOrReboundFieldInvocations() {
        final var lexical = new InlineLeafParser();
        final var program = body("body", lexical);
        Map<String, String> options = ParsingOptions.bindLexical(ParsingOptions.retain(Map.of("title", "same"), program), lexical);
        options = ParsingOptions.retainField(options, "title", new SelectedFieldProgram("same", 0));
        for (int i = 0; i < 5; i++) {
            final var physical = ParsingOptions.withPhysicalLineBoundaries(options);
            assertTrue(ParsingOptions.physicalLineBoundaries(physical));
            for (final var reset : List.of(ParsingOptions.project(physical, physical), ParsingOptions.bindLexical(physical, lexical), ParsingOptions.retain(physical, program), ParsingOptions.retainLayout(physical, ParsingOptions.Layout.QUOTE))) {
                assertFalse(ParsingOptions.physicalLineBoundaries(reset));
                assertSame(program, ParsingOptions.from(reset));
                assertSame(lexical, ParsingOptions.lexical(reset));
                assertSame(ParsingOptions.fieldFrom(options, "title"), ParsingOptions.fieldFrom(reset, "title"));
            }
            assertTrue(ParsingOptions.physicalLineBoundaries(physical));
            options = ParsingOptions.project(physical, physical);
        }
    }

    @Test
    void unsetSnapshotsRemainIndependentAcrossRareTransitionsAndMutableCopies() {
        final var environment = AttributeEnvironment.copyOf(Map.of("removed", "old", "title", "same"));
        environment.remove("removed");
        final var original = ParsingOptions.retainLayout(environment, ParsingOptions.Layout.QUOTE);
        final var physical = ParsingOptions.withPhysicalLineBoundaries(environment);
        final var lexical = ParsingOptions.bindLexical(original, new InlineLeafParser());
        final var projected = ParsingOptions.project(lexical, physical);
        final var mutable = AttributeEnvironment.copyOf(projected);
        mutable.put("removed", "copy only");
        environment.put("removed", "restored");
        environment.remove("title");
        for (final var options : List.of(original, physical, lexical, projected)) {
            assertEquals(Map.of("title", "same"), options);
            assertTrue(ParsingOptions.isExplicitlyUnset(options, "removed"));
            assertFalse(ParsingOptions.isExplicitlyUnset(options, "title"));
        }
        assertFalse(ParsingOptions.isExplicitlyUnset(mutable, "removed"));
        assertEquals("copy only", mutable.get("removed"));
        assertFalse(ParsingOptions.isExplicitlyUnset(ParsingOptions.project(Map.of("removed", "new"), projected), "removed"));
    }

    @Test
    void entriesEqualityHashAndDefensiveCopiesIgnoreAllPrivateChannels() {
        final var input = new HashMap<>(Map.of("title", "same", "role", "role"));
        final var lexical = new InlineLeafParser();
        final var program = body("body", lexical);
        final var common = ParsingOptions.bindLexical(ParsingOptions.retain(input, program), lexical);
        final var rare = ParsingOptions.retainLayout(common, ParsingOptions.Layout.VERSE);
        input.clear();
        for (final var options : List.of(common, rare, ParsingOptions.withPhysicalLineBoundaries(rare))) {
            final var plain = Map.of("title", "same", "role", "role");
            assertEquals(ParsingOptions.class, options.getClass());
            assertEquals(plain, options);
            assertEquals(options, plain);
            assertEquals(plain.hashCode(), options.hashCode());
            assertEquals(plain.entrySet(), options.entrySet());
            assertEquals(plain.keySet(), options.keySet());
            assertEquals(2, options.size());
            assertTrue(options.containsKey("title"));
            assertNull(options.get("missing"));
            assertFalse(options.containsKey("missing"));
            assertEquals("fallback", options.getOrDefault("missing", "fallback"));
            assertThrows(UnsupportedOperationException.class, () -> options.entrySet().iterator().next().setValue("bad"));
            assertThrows(UnsupportedOperationException.class, () -> options.remove("title"));
            final var copied = new HashMap<>(options);
            assertNull(ParsingOptions.from(copied));
            assertNull(ParsingOptions.lexical(copied));
            assertNull(ParsingOptions.layout(copied));
            copied.put("title", "copy");
            assertEquals("same", options.get("title"));
        }
    }

    @Test
    void absentAndExplicitlyClearedChannelsKeepTheirHistoricalNullAndEmptyContracts() {
        final var fallback = new InlineLeafParser();
        Map<String, String> options = ParsingOptions.retain(Map.of(), null);
        options = ParsingOptions.retainLayout(options, null);
        options = ParsingOptions.retainAnchorSyntax(options, null);
        options = ParsingOptions.retainAnchorField(options, null);
        options = ParsingOptions.retainOptionList(options, null);
        options = ParsingOptions.retainSectionNumbering(options, null);
        options = ParsingOptions.retainDescriptionPrincipals(options, List.of());
        options = ParsingOptions.retainMacroFields(options, null);
        options = ParsingOptions.bindLexical(options, null);
        for (final var map : List.of(Map.<String, String>of(), options, new HashMap<>(options))) {
            assertNull(ParsingOptions.from(map));
            assertNull(ParsingOptions.fieldFrom(map, "missing"));
            assertNull(ParsingOptions.layout(map));
            assertNull(ParsingOptions.inlineField(map));
            assertNull(ParsingOptions.anchorSyntax(map));
            assertNull(ParsingOptions.anchorField(map));
            assertNull(ParsingOptions.optionList(map));
            assertNull(ParsingOptions.sectionNumbering(map));
            assertNull(MacroFields.from(map));
            assertNull(ParsingOptions.lexical(map));
            assertSame(fallback, ParsingOptions.lexical(map, fallback));
            assertEquals(List.of(), ParsingOptions.descriptionPrincipals(map));
            assertFalse(ParsingOptions.physicalLineBoundaries(map));
            assertFalse(ParsingOptions.isExplicitlyUnset(map, "missing"));
        }
        assertThrows(NullPointerException.class, () -> ParsingOptions.retainField(Map.of(), "title", null));
        assertThrows(NullPointerException.class, () -> ParsingOptions.retainDescriptionPrincipals(Map.of(), null));
        final var invalid = new HashMap<String, String>();
        invalid.put("title", null);
        assertThrows(NullPointerException.class, () -> ParsingOptions.retain(invalid, null));
        assertEquals(Map.of(), ParsingOptions.merge(null, null));
        assertSame(options, ParsingOptions.merge(null, options));
        assertSame(options, ParsingOptions.merge(options, null));
    }

    @Test
    void projectionKeepsAnchorOriginAndPrunesOptionChannelsByPresenceAndSelection() {
        final var source = InlineSource.literal("native");
        final var channel = new ParsingOptions.OptionChannel(source, List.of(), null, null);
        final var anchor = new ParsingOptions.AnchorField(source, 0, 6, null, null, null);
        Map<String, String> original = ParsingOptions.retainAnchorField(Map.of("reftext", "same", "title", "same"), anchor);
        original = ParsingOptions.retainOptionList(original, new ParsingOptions.OptionList(source, Map.of("", channel, "title", channel, "gone", channel), null, null));
        final var projected = ParsingOptions.project(original, Map.of("reftext", "same", "title", "same"));
        assertFalse(ParsingOptions.anchorField(projected).nativeReftext());
        assertSame(source, ParsingOptions.anchorField(projected).source());
        assertEquals(Set.of(""), ParsingOptions.optionList(projected).channels().keySet());
        assertTrue(ParsingOptions.anchorField(original).nativeReftext());
        assertEquals(Set.of("", "title", "gone"), ParsingOptions.optionList(original).channels().keySet());
        final var self = ParsingOptions.project(original, original);
        assertTrue(ParsingOptions.anchorField(self).nativeReftext());
        assertEquals(Set.of("", "title"), ParsingOptions.optionList(self).channels().keySet());
    }

    @Test
    void defaultPublicBodyProgramRemainsTransportObservableEvenForInertText() {
        final var parser = new Parser();
        for (int i = 0; i < 3; i++) {
            final var document = parser.parse("plain body", new Parser.ParserContext(null));
            final var text = assertInstanceOf(Text.class, document.body().children().get(0));
            final var program = ParsingOptions.from(text.options());
            assertNotNull(program);
            assertTrue(program.defaultInlineSubstitutions());
            assertEquals("plain body", program.source());
            final var retained = ParsingOptions.project(ParsingOptions.bindLexical(text.options(), new InlineLeafParser()), text.options());
            assertSame(program, ParsingOptions.from(retained));
            assertSame(program, NormalSubstitutionProgram.from(retained));
            final var calls = new ArrayList<String>();
            assertEquals(List.of(new NormalSubstitutionProgram.Source("observed(plain body)")),
                    program.execute(name -> fail("Unexpected attribute: " + name), false, (value, start, end) -> {
                        calls.add(value + ":" + start + ":" + end);
                        return "observed(" + value + ")";
                    }));
            assertEquals(List.of("plain body:true:true"), calls);
            assertNull(ParsingOptions.from(new HashMap<>(retained)));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void repeatedDocumentsKeepCallbacksCountersAndBothRenderersStable(final Parser.SyntaxProfile profile) {
        final var source = ":name: VALUE\n\n.Title {counter:seq}\nlink:target[pass:q[*{name}*]] and {counter:seq}\n\n[quote]\n____\nphysical https://example.test/one\n\nnext {counter:seq}\n____\n";
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        List<String> expectedTrace = null;
        String expectedHtml = null;
        String expectedMarkdown = null;
        for (int repetition = 0; repetition < 4; repetition++) {
            final var trace = new ArrayList<String>();
            final var document = parser.parse(source, new Parser.ParserContext(null, (element, span) -> trace.add(element.type() + ":" + span)));
            assertFalse(trace.isEmpty());
            assertFalse(document.header().attributes().containsKey("seq"));
            for (int render = 0; render < 2; render++) {
                final var html = new AsciidoctorLikeHtmlRenderer();
                final var markdown = new GithubFlavoredMarkdownRenderer();
                html.visit(document);
                markdown.visit(document);
                assertTrue(markdown.result().contains("Title 1"), markdown.result());
                assertTrue(markdown.result().contains("next 3"), markdown.result());
                if (expectedTrace == null) {
                    expectedTrace = List.copyOf(trace);
                    expectedHtml = html.result();
                    expectedMarkdown = markdown.result();
                } else {
                    assertEquals(expectedTrace, trace);
                    assertEquals(expectedHtml, html.result());
                    assertEquals(expectedMarkdown, markdown.result());
                }
            }
        }
    }

    @Test
    void storageOnlyChangeKeepsExistingPlainProjectionAndPhysicalUnsetCopyEdges() {
        final var field = new SelectedFieldProgram("same", 0);
        final var original = ParsingOptions.retainField(Map.of("title", "same"), "title", field);
        // Existing no-other-channel fallback returns the entries map; do not broaden this storage change.
        assertSame(original, ParsingOptions.project(original, Map.of("title", "same")));
        final var environment = AttributeEnvironment.copyOf(Map.of("removed", "old"));
        environment.remove("removed");
        final var typed = ParsingOptions.retainLayout(environment, ParsingOptions.Layout.QUOTE);
        assertTrue(ParsingOptions.isExplicitlyUnset(typed, "removed"));
        // AttributeEnvironment.copyOf(ParsingOptions) copies entries but not private UNSETs in this baseline.
        assertFalse(ParsingOptions.isExplicitlyUnset(ParsingOptions.withPhysicalLineBoundaries(typed), "removed"));
        assertTrue(ParsingOptions.isExplicitlyUnset(typed, "removed"));
    }

    private static String markdown(final Map<String, String> options) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visitParagraph(new Paragraph(List.<Element>of(new Text(List.of(), "body", Map.of())), options));
        return renderer.result();
    }
}
