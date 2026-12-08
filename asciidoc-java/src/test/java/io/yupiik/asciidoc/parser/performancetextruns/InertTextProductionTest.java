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
package io.yupiik.asciidoc.parser.performancetextruns;

import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class InertTextProductionTest {
    @ParameterizedTest
    @ValueSource(strings = {"plain", "two words", "property-name", "path/to/item", "item-23", "a -- b"})
    void nativeLiteralProductionStillRetainsItsBodyProgramAndPhysicalCallback(final String source) {
        final var reported = new ArrayList<Object>();
        final var parser = new Parser();
        final var document = parser.parse(Path.of("input.adoc"), List.of(source),
                new Parser.ParserContext(null, (element, span) -> {
                    reported.add(element);
                    assertEquals(source, span.source());
                }));
        assertEquals(1, document.body().children().size());
        final var text = assertInstanceOf(Text.class, document.body().children().get(0));
        assertEquals(new Text(List.of(), source.equals("a -- b") ? "a\u2009\u2014\u2009b" : source, Map.of()), text);
        final var program = NormalSubstitutionProgram.from(text.options());
        assertNotNull(program);
        assertEquals(source, program.source());
        assertEquals(1, reported.size());
        assertSame(text, reported.get(0));
    }
}
