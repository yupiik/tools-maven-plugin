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
package io.yupiik.asciidoc.parser.regexmigration;

import io.yupiik.asciidoc.model.ConditionalBlock;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegexMigrationCompatibilityTest {
    @Test
    void matcherBasedAssignmentApiStillReturnsNamedJdkGroups() {
        final var sibling = new ParserSibling(Map.of(), new TextScanner());
        final Matcher entry = sibling.attributeEntry(":name: value");
        assertEquals("name", entry.group("name"));
        assertEquals("value", entry.group("value"));
        final var attributes = new HashMap<String, String>();
        sibling.applyAttributeEntry(entry, attributes);
        assertEquals(Map.of("name", "value"), attributes);
    }

    @Test
    void customEscapedReferenceHookRetainsVirtualDispatchAndAbsoluteOffsets() {
        final var calls = new java.util.ArrayList<String>();
        final var sibling = new ParserSibling(Map.of(), new TextScanner()) {
            @Override
            protected String escapedReferenceName(final String value, final Matcher matcher) {
                calls.add(matcher.start() + ":" + matcher.end() + ":" + matcher.group("name"));
                return super.escapedReferenceName(value, matcher);
            }
        };
        assertEquals("x value {name}", sibling.earlyAttributeReplacement("x {name} \\{name}", Map.of("name", "value"))
                .replace("\\{", "{"));
        assertEquals(java.util.List.of("2:8:name", "10:16:name"), calls);
        calls.clear();
        assertEquals("x {name}", sibling.unescapeAttributeReferences("x \\{name}"));
        assertEquals(java.util.List.of("3:9:name"), calls);
    }

    @Test
    void generatedDefaultAndSubclassReferencePathsAgree() {
        final var plain = new ParserSibling(Map.of("global", "G"), new TextScanner());
        final var custom = new ParserSibling(Map.of("global", "G"), new TextScanner()) { };
        for (final var source : java.util.List.of("{name}", "{global}", "\\{name}", "{name\\}",
                "{{name}}", "+++{name}+++", "x {missing} {name}", "{\uD801\uDC00}")) {
            assertEquals(plain.earlyAttributeReplacement(source, Map.of("name", "N")),
                    custom.earlyAttributeReplacement(source, Map.of("name", "N")), source);
            assertEquals(plain.unescapeAttributeReferences(source), custom.unescapeAttributeReferences(source), source);
        }
    }

    @Test
    void conditionalSeparatorsRetainEmptyNamesAndFirstSeparatorPolicy() {
        final ConditionalBlock.Context context = name -> "a".equals(name) ? "" : null;
        assertTrue(new ConditionalBlock.Ifdef("a,").test(context));
        assertFalse(new ConditionalBlock.Ifdef("a+").test(context));
        assertFalse(new ConditionalBlock.Ifdef("a+b,c").test(context));
        assertTrue(new ConditionalBlock.Ifndef("a+").test(context));
    }
}
