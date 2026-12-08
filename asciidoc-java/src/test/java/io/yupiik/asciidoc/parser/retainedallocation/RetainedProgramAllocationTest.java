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
package io.yupiik.asciidoc.parser.retainedallocation;

import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RetainedProgramAllocationTest {
    @Test
    void optionProjectionRetainsUnchangedChannelsAndOnlyRemovesMissingChannels() {
        final var source = InlineSource.literal("red,title=title");
        final var channels = new LinkedHashMap<String, ParsingOptions.OptionChannel>();
        channels.put("", new ParsingOptions.OptionChannel(source, List.of(), null, List.of(), true));
        channels.put("role", new ParsingOptions.OptionChannel(source, List.of(), null, List.of()));
        channels.put("title", new ParsingOptions.OptionChannel(source, List.of(), null, List.of()));
        final var list = new ParsingOptions.OptionList(source, channels, null, List.of());
        final var options = ParsingOptions.retainOptionList(Map.of("role", "red", "title", "title"), list);
        assertSame(options, ParsingOptions.project(options, options));
        final var projected = ParsingOptions.project(Map.of("title", "title"), options);
        assertEquals(List.of("", "title"), new ArrayList<>(ParsingOptions.optionList(projected).channels().keySet()));
        assertEquals(List.of("", "role", "title"), new ArrayList<>(list.channels().keySet()));
        assertSame(list.events(), ParsingOptions.optionList(projected).events());
        assertSame(source, ParsingOptions.optionList(projected).source());
        assertEquals(Map.of("title", "title"), projected);
    }

    @Test
    void sharedUnsetSnapshotsCannotBeChangedThroughTheCallerEnvironment() {
        final var environment = AttributeEnvironment.copyOf(Map.of("role", "red"));
        environment.remove("imagesdir");
        final var retained = ParsingOptions.retainCellStyle(environment, ParsingOptions.CellStyle.EMPHASIS);
        environment.put("imagesdir", "later");
        for (final var options : List.of(ParsingOptions.project(Map.of("role", "red"), retained),
                ParsingOptions.project(retained, Map.of()), ParsingOptions.project(retained, retained))) {
            assertTrue(AttributeEnvironment.isExplicitlyUnset(options, "imagesdir"));
            assertEquals(Map.of("role", "red"), options);
            assertEquals(ParsingOptions.CellStyle.EMPHASIS, ParsingOptions.cellStyle(options));
        }
        assertFalse(AttributeEnvironment.isExplicitlyUnset(ParsingOptions.project(Map.of("imagesdir", "local"), retained), "imagesdir"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(retained, "imagesdir"));
    }

    @Test
    void sourceOnlyOptionRunsRetainTheOriginalStringAndNoOpaqueIntervals() {
        final var source = new String(new char[] {'p', 'l', 'a', 'i', 'n'});
        final var program = program(source, List.of(Family.QUOTES));
        final var calls = new ArrayList<String>();
        program.produceOptions(0, source.length(), input -> {
            assertSame(source, input.text());
            assertEquals(List.of(), input.opaqueRanges());
            calls.add(input.text());
            return ParsingOptions.retainOptionList(Map.of(), new ParsingOptions.OptionList(input, Map.of(), null, null));
        });
        assertEquals(List.of(source), calls);
    }

    @Test
    void attributeExpansionKeepsOpeningAndClosingLinkEdgesOnOneLink() {
        final var events = program("https://example.test[{name}]", List.of(Family.MACROS, Family.ATTRIBUTES))
                .execute(name -> "label", false);
        final var edges = events.stream().filter(NormalSubstitutionProgram.LinkEdge.class::isInstance)
                .map(NormalSubstitutionProgram.LinkEdge.class::cast).toList();
        assertEquals(2, edges.size());
        assertSame(edges.get(0).link(), edges.get(1).link());
        assertTrue(edges.get(0).start());
        assertFalse(edges.get(1).start());
        assertEquals("https://example.test", edges.get(0).link().url());
    }

    private NormalSubstitutionProgram program(final String source, final List<Family> families) {
        final var scanner = new TextScanner();
        return new NormalSubstitutionProgram(source, Map.of(), Map.of(), families, scanner,
                new InlineLeafParser(scanner), false, Map.of());
    }
}
