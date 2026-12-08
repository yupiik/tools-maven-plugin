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
package io.yupiik.asciidoc.renderer.html;

import io.yupiik.asciidoc.parser.Parser;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Header recognition independently checked against Ruby Asciidoctor 2.0.26 HTML5. */
class TableHeaderCompatibilityTest {
    @Test
    void consecutiveRowsDoNotInventAHeader() {
        final var html = render("|===\n|A |B\n|C |D\n|===");
        assertFalse(html.contains("<thead>"), html);
        assertEquals(4, html.split("<td ", -1).length - 1);
    }

    @Test
    void immediatelyFollowingBlankMarksTheFirstPhysicalRowAsHeader() {
        final var html = render("|===\n|A |B\n\n|C |D\n|===");
        assertTrue(html.contains("<thead>"), html);
        assertEquals(2, html.split("<th ", -1).length - 1);
        assertEquals(2, html.split("<td ", -1).length - 1);
    }

    @Test
    void leadingBlankDisablesImplicitHeader() {
        final var html = render("|===\n\n|A |B\n\n|C |D\n|===");
        assertFalse(html.contains("<thead>"), html);
    }

    @Test
    void multiLineRowDoesNotBecomeAnImplicitHeader() {
        final var html = render("|===\n|A\n|B\n\n|C\n|D\n|===");
        assertFalse(html.contains("<thead>"), html);
    }

    @Test
    void explicitHeaderOverridesLeadingWhitespace() {
        final var html = render("[opts=header]\n|===\n\n|A |B\n|C |D\n|===");
        assertTrue(html.contains("<thead>"), html);
    }

    @Test
    void explicitNoheaderOverridesImplicitRecognition() {
        final var html = render("[%noheader]\n|===\n|A |B\n\n|C |D\n|===");
        assertFalse(html.contains("<thead>"), html);
    }

    private String render(final String source) {
        final var document = new Parser().parse(source,
                new Parser.ParserContext((ref, charset) -> Optional.empty()));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }
}
