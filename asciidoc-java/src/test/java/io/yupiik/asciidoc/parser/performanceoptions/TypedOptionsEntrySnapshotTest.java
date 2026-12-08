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

import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.substitution.SelectedFieldProgram;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TypedOptionsEntrySnapshotTest {
    @Test
    void successiveTypedFacadesKeepIndependentMetadataAndImmutableEntrySnapshots() {
        final var input = new HashMap<>(Map.of("title", "original", "role", "r"));
        final var firstField = new SelectedFieldProgram("{first}", 0);
        final var secondField = new SelectedFieldProgram("{second}", 0);
        final var lexical = new InlineLeafParser();
        final var first = ParsingOptions.retainField(input, "title", firstField);
        final var bound = ParsingOptions.bindLexical(first, lexical);
        final var second = ParsingOptions.retainField(bound, "title", secondField);
        input.put("title", "changed");
        input.clear();
        for (final var options : List.of(first, bound, second)) {
            assertEquals(Map.of("title", "original", "role", "r"), options);
            assertEquals(Map.of("title", "original", "role", "r").hashCode(), options.hashCode());
            assertThrows(UnsupportedOperationException.class, () -> options.put("title", "bad"));
            assertThrows(UnsupportedOperationException.class, () -> options.entrySet().iterator().next().setValue("bad"));
        }
        assertSame(firstField, ParsingOptions.fieldFrom(first, "title"));
        assertSame(firstField, ParsingOptions.fieldFrom(bound, "title"));
        assertSame(secondField, ParsingOptions.fieldFrom(second, "title"));
        assertNull(ParsingOptions.lexical(first));
        assertSame(lexical, ParsingOptions.lexical(bound));
        assertSame(lexical, ParsingOptions.lexical(second));
    }
}
