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
package io.yupiik.asciidoc.parser.registration;

import io.yupiik.asciidoc.parser.extension.ParseAttempt;

import io.yupiik.asciidoc.parser.extension.Precedence;

import io.yupiik.asciidoc.parser.extension.InlineStage;

import io.yupiik.asciidoc.parser.Parser;

import io.yupiik.asciidoc.model.Element;

import io.yupiik.asciidoc.model.Macro;

import io.yupiik.asciidoc.model.Link;

import io.yupiik.asciidoc.model.Code;

import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.extension.MacroFields;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.SelectedFieldProgram;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class RegisteredFieldProvenanceTest {
    @Test
    void inlineOutputCannotHideBlockNodesInsideLinkLabelsOrRegisteredFields() {
        final var block = new Code("block", Map.of(), false, List.of());
        final var link = new Link("https://example.invalid", block, Map.of());
        final var macro = new Macro("client", "", MacroFields.attach(Map.of(), List.of(
                new MacroFields.Field("label", MacroFields.Mode.PARSED, "Client parsed label", block, null, null))), true);
        for (final var invalid : List.<Element>of(link, macro)) {
            final var parser = new Parser(new Parser.Configuration()
                    .registerInlineParser("invalid-child", InlineStage.MACROS,
                            Precedence.BEFORE_BUILTINS,
                            () -> input -> input.text().startsWith("@@") ?
                                    ParseAttempt.match(2, accepted -> List.of(invalid)) :
                                    ParseAttempt.decline()));
            assertThrows(IllegalStateException.class, () -> parser.parse("@@", new Parser.ParserContext(null)));
        }
    }

    @Test
    void attachmentProjectionAndMergeKeepAllIndependentChannelsAndMapLaws() {
        final var scanner = new TextScanner();
        final var lexical = new InlineLeafParser(scanner);
        final var body = new NormalSubstitutionProgram("body", Map.of(), Map.of(), List.of(Family.values()), scanner, lexical, false, Map.of());
        final var selected = new SelectedFieldProgram("title", 0);
        final var anchor = new ParsingOptions.AnchorField(InlineSource.literal("id"), 0, 2, body, List.of(), List.of());
        final var environment = AttributeEnvironment.copyOf(Map.of("imagesdir", "before"));
        environment.remove("imagesdir");
        Map<String, String> options = AttributeEnvironment.projectUnset(Map.of("title", "title", "reftext", "id", "label", "label"), environment, "imagesdir");
        options = ParsingOptions.bindLexical(options, lexical);
        options = ParsingOptions.retain(options, body);
        options = ParsingOptions.retainField(options, "title", selected);
        options = ParsingOptions.retainLayout(options, ParsingOptions.Layout.QUOTE);
        options = ParsingOptions.retainInlineField(options, "label", new Text(List.of(), "label", Map.of()));
        options = ParsingOptions.retainAnchorSyntax(options, ParsingOptions.AnchorSyntax.BIBLIOGRAPHY);
        options = ParsingOptions.retainAnchorField(options, anchor);
        final var inline = ParsingOptions.inlineField(options);
        final var fields = List.of(new MacroFields.Field("target", MacroFields.Mode.RAW, "Explicit client RAW contract",
                new Text(List.of(), "target", Map.of()), null, null));
        final var attached = MacroFields.attach(options, fields);
        final var replaced = MacroFields.attach(attached, List.of(new MacroFields.Field("replacement", MacroFields.Mode.UNUSED,
                "Client explicitly ignores this field", new Text(List.of(), "unused", Map.of()), null, null)));
        assertEquals("replacement", MacroFields.from(replaced).fields().get(0).key());
        for (final var retained : List.of(attached, ParsingOptions.project(Map.copyOf(attached), attached),
                ParsingOptions.merge(attached, Map.of("role", "registered")), ParsingOptions.merge(Map.of("role", "registered"), attached),
                ParsingOptions.bindLexical(attached, lexical), ParsingOptions.retain(attached, body))) {
            assertSame(body, ParsingOptions.from(retained));
            assertSame(selected, ParsingOptions.fieldFrom(retained, "title"));
            assertSame(lexical, ParsingOptions.lexical(retained));
            assertSame(inline, ParsingOptions.inlineField(retained));
            assertSame(anchor, ParsingOptions.anchorField(retained));
            assertEquals(ParsingOptions.Layout.QUOTE, ParsingOptions.layout(retained));
            assertEquals(ParsingOptions.AnchorSyntax.BIBLIOGRAPHY, ParsingOptions.anchorSyntax(retained));
            assertTrue(ParsingOptions.isExplicitlyUnset(retained, "imagesdir"));
            assertEquals(fields, MacroFields.from(retained).fields());
            assertEquals(new HashMap<>(retained), retained);
            assertEquals(retained, new HashMap<>(retained));
            assertEquals(Map.copyOf(retained).entrySet(), retained.entrySet());
            assertEquals(Map.copyOf(retained).hashCode(), retained.hashCode());
        }
        assertNull(MacroFields.from(Map.copyOf(attached)));
        final var replacement = ParsingOptions.project(attached, Map.of("reftext", "id"), Set.of("reftext"));
        assertFalse(ParsingOptions.anchorField(replacement).nativeReftext());
        assertEquals(fields, MacroFields.from(replacement).fields());
        assertSame(lexical, ParsingOptions.lexical(replacement));
    }
}
