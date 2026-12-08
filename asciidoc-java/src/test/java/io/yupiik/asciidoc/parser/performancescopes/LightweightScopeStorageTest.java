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
package io.yupiik.asciidoc.parser.performancescopes;

import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.block.BlockClassifier;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.block.ParagraphParser;
import io.yupiik.asciidoc.parser.engine.BlockEngine;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.SelectedFieldProgram;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LightweightScopeStorageTest {
    @Test
    void emptySidesStillProjectIndependentFieldsAndUnsetsOntoFrozenEntries() {
        final var grammar = new InlineLeafParser();
        final var field = new SelectedFieldProgram("{value}", 0);
        final var body = NormalSubstitutionProgram.selectedField("body", 0, Map.of(), Map.of(), new TextScanner(), grammar);
        final var options = ParsingOptions.bindLexical(ParsingOptions.retain(
                ParsingOptions.retainField(Map.of("title", "same"), "title", field), body), grammar);
        final var removed = AttributeEnvironment.copyOf(Map.of("imagesdir", "old"));
        removed.remove("imagesdir");
        for (final var merged : List.of(ParsingOptions.merge(options, removed), ParsingOptions.merge(removed, options))) {
            assertEquals(Map.of("title", "same"), merged);
            assertSame(field, ParsingOptions.fieldFrom(merged, "title"));
            assertSame(body, ParsingOptions.from(merged));
            assertSame(grammar, ParsingOptions.lexical(merged));
            assertTrue(ParsingOptions.isExplicitlyUnset(merged, "imagesdir"));
            assertThrows(UnsupportedOperationException.class, () -> merged.put("title", "mutated"));
        }
        removed.put("imagesdir", "new");
        assertFalse(options.containsKey("imagesdir"));
        assertSame(field, ParsingOptions.fieldFrom(options, "title"));
    }

    @Test
    void lexicalSnapshotsWithNoVisibleKeysDoNotAliasEmptyCallerMaps() {
        final var grammar = new InlineLeafParser();
        final var snapshot = ParsingOptions.bindLexical(Map.of(), grammar);
        for (final boolean first : List.of(false, true)) {
            final var caller = new HashMap<String, String>();
            final var merged = first ? ParsingOptions.merge(snapshot, caller) : ParsingOptions.merge(caller, snapshot);
            caller.put("later", "value");
            assertEquals(Map.of(), merged);
            assertSame(grammar, ParsingOptions.lexical(merged));
            assertFalse(ParsingOptions.physicalLineBoundaries(merged));
            assertThrows(UnsupportedOperationException.class, () -> merged.put("later", "bad"));
        }
    }

    @Test
    void literalSinglePhysicalLineIsRetainedByIdentity() {
        final var line = new String("single physical line");
        final var paragraph = parse(List.of(line), true, new HashMap<>());
        assertSame(line, NormalSubstitutionProgram.from(paragraph.options()).source());
        assertEquals(List.of(text(line)), paragraph.children());
    }

    @Test
    void wrappedSourcesPreserveEmptyAndNullPhysicalLines() {
        // Rewrite the public cursor view, retaining its original physical source separately.
        for (final var source : List.of(Arrays.asList(null, "middle", null), List.of("a", "b", "c"))) {
            final var lines = new ArrayList<String>(source);
            lines.add("");
            final var reader = new Reader(lines);
            for (int i = 0; i < source.size(); i++) {
                reader.getNextLines().set(i, "visible" + i);
            }
            final var result = paragraphParser().parse(context(reader, new HashMap<>()), Map.of(),
                    ParagraphParser.LineParser.staged((line, options) -> List.of(text(line))));
            assertEquals(String.join("\n", source), NormalSubstitutionProgram.from(result.options()).source());
        }
    }

    @Test
    void sourceAttributesAreFrozenBeforeLineCallbacksAndNotAfterTheirMutations() {
        final var attributes = new HashMap<>(Map.of("value", "before"));
        final var result = paragraphParser().parse(context(new Reader(List.of("body", "")), attributes), Map.of(),
                ParagraphParser.LineParser.staged((line, options) -> {
                    attributes.put("value", "after");
                    return List.of(text(line));
                }));
        assertEquals("before", NormalSubstitutionProgram.from(result.options()).attribute("value", name -> null));
        assertEquals("after", attributes.get("value"));
    }

    @Test
    void nonStagedCallbacksDoNotGainDeferredProgramsOrSnapshots() {
        final var result = parse(List.of("first", "second"), false, new HashMap<>());
        assertNull(NormalSubstitutionProgram.from(result.options()));
        assertEquals(List.of(text("first\nsecond")), result.children());
    }

    @Test
    void paragraphEntryKeepsItsOwnDialectAndListPolicyForForeignScopes() {
        final var scanner = new TextScanner();
        final var sibling = new ParserSibling(Map.of(), scanner);
        final var engine = new BlockEngine(scanner, sibling, new OptionsParser(scanner));
        final var lines = List.of("first", "+", "last");
        final var expected = engine.paragraph(ParsingContext.blocks(null, new Reader(lines), line -> true,
                null, null, new HashMap<>(), false, false, false, false, false, true,
                false, engine, null), Map.of());
        assertEquals(List.of(text("first\n+\nlast")), expected.children());
        for (final boolean dialect : List.of(false, true)) {
            final var scope = ParsingContext.blocks(null, new Reader(lines), line -> false,
                    null, null, new HashMap<>(), false, true, true, true, true, dialect,
                    true, engine, null);
            assertEquals(expected, engine.paragraph(scope, Map.of()));
        }
        final var inline = ParsingContext.inline(null, new Reader(lines), "unused", null, null,
                new HashMap<>(), false, true, engine, null);
        assertEquals(expected, engine.paragraph(inline, Map.of()));
    }

    private static Paragraph parse(final List<String> lines, final boolean staged,
                                                          final Map<String, String> attributes) {
        final var source = new ArrayList<>(lines);
        source.add("");
        final ParagraphParser.LineParser callback = (line, options) -> List.of(text(line));
        return paragraphParser().parse(context(new Reader(source), attributes), Map.of(),
                staged ? ParagraphParser.LineParser.staged(callback) : callback);
    }

    private static ParagraphParser paragraphParser() {
        final var scanner = new TextScanner();
        final var sibling = new ParserSibling(Map.of(), scanner);
        return new ParagraphParser(scanner, sibling, new BlockClassifier(scanner, sibling));
    }

    private static ParsingContext context(final Reader reader, final Map<String, String> attributes) {
        final var scanner = new TextScanner();
        final var sibling = new ParserSibling(Map.of(), scanner);
        final var engine = new BlockEngine(scanner, sibling, new OptionsParser(scanner));
        return ParsingContext.blocks(null, reader, line -> true, null, null, attributes,
                true, false, false, false, false, true, false, engine, null);
    }

    private static Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }
}
