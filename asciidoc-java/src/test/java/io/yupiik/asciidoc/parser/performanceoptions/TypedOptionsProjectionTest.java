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
package io.yupiik.asciidoc.parser.performanceoptions;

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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TypedOptionsProjectionTest {
    @Test
    void mutableInputsAreSnapshottedWhenProvenanceIsAttached() {
        final var input = new HashMap<>(Map.of("title", "same"));
        final var field = new SelectedFieldProgram("{name}", 0);
        final var origin = ParsingOptions.retainField(Map.of("title", "same"), "title", field);
        final var projected = ParsingOptions.project(input, origin);
        final var lexical = new InlineLeafParser();
        final var bound = ParsingOptions.bindLexical(input, lexical);
        input.put("title", "changed");
        input.put("new", "entry");
        assertEquals(Map.of("title", "same"), projected);
        assertEquals(Map.of("title", "same"), bound);
        assertSame(field, ParsingOptions.fieldFrom(projected, "title"));
        assertSame(lexical, ParsingOptions.lexical(bound));
        assertThrows(UnsupportedOperationException.class, () -> projected.entrySet().iterator().next().setValue("bad"));
        assertEquals(Map.of("title", "same").hashCode(), projected.hashCode());
        assertEquals(projected, Map.of("title", "same"));
        assertEquals(Map.of("title", "same"), projected);
        assertNull(ParsingOptions.fieldFrom(new HashMap<>(projected), "title"));
    }

    @Test
    void plainProjectionDoesNotTurnCallerOwnedMapIntoASnapshot() {
        final var input = new HashMap<String, String>();
        final var projected = ParsingOptions.project(input, Map.of());
        input.put("role", "later");
        assertEquals("later", projected.get("role"));
        projected.put("title", "mutable");
        assertEquals("mutable", input.get("title"));
    }

    @Test
    void unsetSnapshotsRemainIndependentOfTrackedAndCopiedInputs() {
        final var backing = new HashMap<>(Map.of("title", "same", "imagesdir", "old"));
        final var tracked = AttributeEnvironment.track(backing);
        tracked.remove("imagesdir");
        final var lexical = new InlineLeafParser();
        final var retained = ParsingOptions.bindLexical(tracked, lexical);
        final var projected = ParsingOptions.project(retained, retained);
        final var rebound = ParsingOptions.bindLexical(projected, lexical);
        final var copied = AttributeEnvironment.copyOf(rebound);
        tracked.put("imagesdir", "restored");
        backing.put("title", "changed externally");
        copied.put("imagesdir", "copy only");
        copied.remove("title");
        for (final var options : List.of(retained, projected, rebound)) {
            assertEquals(Map.of("title", "same"), options);
            assertTrue(ParsingOptions.isExplicitlyUnset(options, "imagesdir"));
            assertFalse(ParsingOptions.isExplicitlyUnset(options, "title"));
        }
        assertEquals("restored", tracked.get("imagesdir"));
        assertFalse(AttributeEnvironment.isExplicitlyUnset(tracked, "imagesdir"));
        assertEquals("copy only", copied.get("imagesdir"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(copied, "title"));
    }

    @Test
    void selectedOriginWinsEvenWhenVisibleValuesAndFieldRecordsAreEqual() {
        final var first = new SelectedFieldProgram("{name}", 0);
        final var second = new SelectedFieldProgram("{name}", 0);
        assertEquals(first, second);
        final var left = ParsingOptions.bindLexical(
                ParsingOptions.retainField(Map.of("title", "same", "role", "r"), "title", first), new InlineLeafParser());
        final var right = ParsingOptions.retainField(Map.of("title", "same"), "title", second);
        final var selected = ParsingOptions.project(left, right, Set.of("title"));
        final var unselected = ParsingOptions.project(left, right, Set.of("role"));
        assertSame(second, ParsingOptions.fieldFrom(selected, "title"));
        assertSame(first, ParsingOptions.fieldFrom(unselected, "title"));
        assertSame(first, ParsingOptions.fieldFrom(left, "title"));
        assertNull(ParsingOptions.fieldFrom(ParsingOptions.project(left, Map.of("title", "same")), "title"));
        assertNull(ParsingOptions.fieldFrom(ParsingOptions.project(Map.of(), right, Set.of("title")), "title"));
        assertEquals(left, selected);
        assertEquals(left.hashCode(), selected.hashCode());
    }

    @Test
    void reusedFieldProjectionsExecuteInTheirSelectedBoundContext() {
        final var scanner = new TextScanner();
        final var lexical = new InlineLeafParser(scanner);
        final var template = new SelectedFieldProgram("{name}", 0);
        final var first = template.bind(Map.of("name", "first"), Map.of(), scanner, lexical);
        final var second = template.bind(Map.of("name", "second"), Map.of(), scanner, lexical);
        final var left = ParsingOptions.retainField(Map.of("title", "same"), "title", first);
        final var right = ParsingOptions.retainField(Map.of("title", "same"), "title", second);
        for (int i = 0; i < 3; i++) {
            assertEquals("**first**\n\nbody\n", markdown(ParsingOptions.project(left, left)));
            assertEquals("**second**\n\nbody\n", markdown(ParsingOptions.project(left, right)));
            assertEquals("**first**\n\nbody\n", markdown(ParsingOptions.merge(left, right)));
            assertEquals("**second**\n\nbody\n", markdown(ParsingOptions.merge(right, left)));
        }
    }

    @Test
    void emptyVisibleOptionsRetainAllUnselectedHiddenChannels() {
        final var lexical = new InlineLeafParser();
        final var body = NormalSubstitutionProgram.selectedField("body", 0, Map.of(), Map.of(), new TextScanner(), lexical);
        final var field = new SelectedFieldProgram("hidden", 0);
        final var label = new Text(List.of(), "label", Map.of());
        final var anchor = new ParsingOptions.AnchorField(InlineSource.literal("ref"), 0, 3, body, List.of(), List.of(), false);
        final var numbering = new ParsingOptions.SectionNumbering(true, 3);
        final var principal = new ParsingOptions.DescriptionPrincipal(label, 1);
        Map<String, String> options = ParsingOptions.retain(Map.of(), body);
        options = ParsingOptions.retainField(options, "title", field);
        options = ParsingOptions.retainLayout(options, ParsingOptions.Layout.VERSE);
        options = ParsingOptions.retainInlineField(options, "text", label);
        options = ParsingOptions.retainAnchorSyntax(options, ParsingOptions.AnchorSyntax.BIBLIOGRAPHY);
        options = ParsingOptions.retainAnchorField(options, anchor);
        options = ParsingOptions.bindLexical(options, lexical);
        options = MacroFields.attach(options, List.of(new MacroFields.Field("label", MacroFields.Mode.PARSED, "test label", label, null, null)));
        options = ParsingOptions.retainSectionNumbering(options, numbering);
        options = ParsingOptions.retainDescriptionPrincipals(options, List.of(principal));
        final var macro = MacroFields.from(options);
        for (int i = 0; i < 3; i++) {
            options = ParsingOptions.bindLexical(ParsingOptions.project(options, options, Set.of()), lexical);
            assertTrue(options.isEmpty());
            assertEquals(Map.of(), options);
            assertEquals(Map.of().hashCode(), options.hashCode());
            assertSame(body, ParsingOptions.from(options));
            assertSame(field, ParsingOptions.fieldFrom(options, "title"));
            assertEquals(ParsingOptions.Layout.VERSE, ParsingOptions.layout(options));
            // An absent selected inline key is deliberately invalidated even for self projection.
            assertNull(ParsingOptions.inlineField(options));
            assertEquals(ParsingOptions.AnchorSyntax.BIBLIOGRAPHY, ParsingOptions.anchorSyntax(options));
            assertSame(anchor, ParsingOptions.anchorField(options));
            assertSame(lexical, ParsingOptions.lexical(options));
            assertSame(macro, MacroFields.from(options));
            assertSame(numbering, ParsingOptions.sectionNumbering(options));
            assertSame(principal, ParsingOptions.descriptionPrincipals(options).get(0));
        }
        assertNull(ParsingOptions.from(new HashMap<>(options)));
    }

    @Test
    void inlineAndAnchorSelectionsAreInvalidatedByPlainSourcePrecedence() {
        final var label = new Text(List.of(), "native", Map.of());
        final var anchor = new ParsingOptions.AnchorField(InlineSource.literal("native"), 0, 6, null, null, null);
        Map<String, String> options = ParsingOptions.retainInlineField(Map.of("text", "same", "reftext", "same"), "text", label);
        options = ParsingOptions.retainAnchorField(options, anchor);
        final var self = ParsingOptions.project(options, options);
        assertSame(label, ParsingOptions.inlineField(self).label());
        assertTrue(ParsingOptions.anchorField(self).nativeReftext());
        final var replaced = ParsingOptions.project(options, Map.of("text", "same", "reftext", "same"));
        assertNull(ParsingOptions.inlineField(replaced));
        assertFalse(ParsingOptions.anchorField(replaced).nativeReftext());
        assertTrue(ParsingOptions.anchorField(options).nativeReftext());
        final var program = NormalSubstitutionProgram.selectedField("native", 0, Map.of(), Map.of(), new TextScanner(), new InlineLeafParser());
        final var events = new ArrayList<NormalSubstitutionProgram.Event>(List.of(new NormalSubstitutionProgram.Source("lowered")));
        final var lowered = ParsingOptions.lowerInlineField(self, program, events);
        events.clear();
        final var projected = ParsingOptions.project(lowered, lowered);
        assertSame(program, ParsingOptions.inlineField(projected).program());
        assertEquals(List.of(new NormalSubstitutionProgram.Source("lowered")), ParsingOptions.inlineField(projected).events());
        assertNull(ParsingOptions.inlineField(projected).label());
        assertSame(label, ParsingOptions.inlineField(self).label());
    }

    @Test
    void optionChannelsPruneBySelectionAndPresenceNotVisibleEquality() {
        final var source = InlineSource.literal("same");
        final var channel = new ParsingOptions.OptionChannel(source, List.of(), null, null);
        final var list = new ParsingOptions.OptionList(source, Map.of("", channel, "title", channel, "gone", channel), null, null);
        final var options = ParsingOptions.retainOptionList(Map.of("title", "same"), list);
        final var self = ParsingOptions.project(options, options);
        assertEquals(Set.of("", "title"), ParsingOptions.optionList(self).channels().keySet());
        final var replaced = ParsingOptions.project(options, Map.of("title", "same"));
        assertEquals(Set.of(""), ParsingOptions.optionList(replaced).channels().keySet());
        assertEquals(Set.of("", "title", "gone"), ParsingOptions.optionList(options).channels().keySet());
        assertThrows(UnsupportedOperationException.class, () -> ParsingOptions.optionList(self).channels().clear());
    }

    @Test
    void physicalLineBoundaryContextIsResetByProjectionAndLexicalBinding() {
        final var lexical = new InlineLeafParser();
        final var ordinary = ParsingOptions.bindLexical(Map.of(), lexical);
        final var body = ParsingOptions.withPhysicalLineBoundaries(ordinary);
        assertTrue(ParsingOptions.physicalLineBoundaries(body));
        assertFalse(ParsingOptions.physicalLineBoundaries(ParsingOptions.bindLexical(body, lexical)));
        assertFalse(ParsingOptions.physicalLineBoundaries(ParsingOptions.project(body, body)));
        assertTrue(ParsingOptions.physicalLineBoundaries(body));
        final var other = new InlineLeafParser();
        assertSame(other, ParsingOptions.lexical(ParsingOptions.bindLexical(ordinary, other)));
        assertSame(lexical, ParsingOptions.lexical(ordinary));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void repeatedLoweringKeepsCountersSourceCallbacksAndIndependentDocuments(final Parser.SyntaxProfile profile) {
        final var source = ":name: VALUE\n\n.Title {counter:seq}\nlink:target[pass:q[*{name}*]] and {counter:seq}\n\nnext {counter:seq}\n";
        final var traces = new ArrayList<List<String>>();
        String expectedHtml = null;
        String expectedMarkdown = null;
        for (int i = 0; i < 3; i++) {
            final var trace = new ArrayList<String>();
            final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
            final var document = parser.parse(source, new Parser.ParserContext(null, (element, span) -> trace.add(element.type() + ":" + span)));
            traces.add(trace);
            assertFalse(trace.isEmpty());
            for (int render = 0; render < 2; render++) {
                final var markdown = new GithubFlavoredMarkdownRenderer();
                final var html = new AsciidoctorLikeHtmlRenderer();
                markdown.visit(document);
                html.visit(document);
                assertTrue(markdown.result().startsWith("**Title 1**\n\n"), markdown.result());
                assertTrue(markdown.result().contains("next 3"), markdown.result());
                if (expectedHtml == null) {
                    expectedHtml = html.result();
                    expectedMarkdown = markdown.result();
                } else {
                    assertEquals(expectedHtml, html.result());
                    assertEquals(expectedMarkdown, markdown.result());
                }
            }
            assertFalse(document.header().attributes().containsKey("seq"));
        }
        assertEquals(traces.get(0), traces.get(1));
        assertEquals(traces.get(0), traces.get(2));
    }

    private String markdown(final Map<String, String> options) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visitParagraph(new Paragraph(List.of(new Text(List.of(), "body", Map.of())), options));
        return renderer.result();
    }
}
