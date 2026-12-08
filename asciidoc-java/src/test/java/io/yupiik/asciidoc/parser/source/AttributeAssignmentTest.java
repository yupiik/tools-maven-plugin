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
package io.yupiik.asciidoc.parser.source;

import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class AttributeAssignmentTest {
    private final ParserSibling sibling = new ParserSibling(Map.of(), new TextScanner());

    @Test
    void signedLevelOffsetsAccumulateButUnsignedValuesReplace() {
        final var attributes = new HashMap<>(Map.of("leveloffset", "1"));
        assign(":leveloffset: +2", attributes);
        assertEquals("3", attributes.get("leveloffset"));
        assign(":leveloffset: -1", attributes);
        assertEquals("2", attributes.get("leveloffset"));
        assign(":leveloffset: 7", attributes);
        assertEquals("7", attributes.get("leveloffset"));
    }

    @Test
    void ordinarySignedValuesAreNotOffsetsEvenWhenAnotherValueEqualsTheName() {
        final var attributes = new HashMap<>(Map.of("foo", "1", "alias", "foo"));
        assign(":foo: +1", attributes);
        assertEquals("+1", attributes.get("foo"));
        assign(":foo: -2", attributes);
        assertEquals("-2", attributes.get("foo"));
    }

    @Test
    void substitutedSignedValuesDoNotBecomeLiteralRelativeOffsets() {
        final var attributes = new HashMap<>(Map.of("leveloffset", "1", "delta", "+2"));
        assign(":leveloffset: {delta}", attributes);
        assertEquals("+2", attributes.get("leveloffset"));
        assertEquals("+2", attributes.get("delta"));
    }

    @Test
    void signedLevelOffsetWithoutAPreviousValueIsRetained() {
        final var attributes = new HashMap<String, String>();
        assign(":leveloffset: -1", attributes);
        assertEquals("-1", attributes.get("leveloffset"));
    }

    @Test
    void unsettingAnOffsetRemovesItsAccumulatedValue() {
        final var attributes = new HashMap<>(Map.of("leveloffset", "1"));
        assign(":leveloffset: +1", attributes);
        assign(":leveloffset!:", attributes);
        assertEquals(Map.of(), attributes);
    }

    @Test
    void bodyParsingCommitsRelativeOffsetsAndOrdinarySignedValues() {
        final var attributes = new HashMap<>(Map.of("leveloffset", "1", "foo", "1", "alias", "foo"));
        new Parser().parseBody(new Reader(List.of(":leveloffset: +2", ":foo: +1", "", "text")), null, attributes);
        assertEquals("3", attributes.get("leveloffset"));
        assertEquals("+1", attributes.get("foo"));
    }

    private void assign(final String source, final Map<String, String> attributes) {
        final var entry = sibling.attributeEntry(source);
        assertNotNull(entry, source);
        sibling.applyAttributeEntry(entry, attributes);
    }
}
