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
package io.yupiik.asciidoc.parser.articleintegration;

import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ArticleMetadataIntegrationTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void independentMetadataSurvivesConstructionAndProjection(final boolean numberingFirst) {
        final var visible = Map.of("role", "example");
        final var numbering = new ParsingOptions.SectionNumbering(true, 2);
        final var options = new ParsingOptions.OptionList(InlineSource.literal("Example,role=example"), Map.of(), null, null);
        final var retained = numberingFirst ?
                ParsingOptions.retainOptionList(ParsingOptions.retainSectionNumbering(visible, numbering), options) :
                ParsingOptions.retainSectionNumbering(ParsingOptions.retainOptionList(visible, options), numbering);
        final var merged = ParsingOptions.merge(Map.of("id", "sample"), retained);
        assertEquals(numbering, ParsingOptions.sectionNumbering(merged));
        assertEquals(options, ParsingOptions.optionList(merged));
        assertEquals(Map.of("id", "sample", "role", "example"), merged);
        assertEquals(merged.hashCode(), Map.copyOf(merged).hashCode());
        assertNull(ParsingOptions.sectionNumbering(Map.copyOf(merged)));
        assertNull(ParsingOptions.optionList(Map.copyOf(merged)));
    }
}
