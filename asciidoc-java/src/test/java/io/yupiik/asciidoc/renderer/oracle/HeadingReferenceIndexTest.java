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
package io.yupiik.asciidoc.renderer.oracle;

import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import io.yupiik.asciidoc.renderer.VisitorState;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HeadingReferenceIndexTest {
    @Test
    void exactIssue142HeadingReferenceDoesNotRequireAnAlreadyRegisteredBody() {
        final var html = html("== Using <<id>> here\n\n[[id]]\ntext");
        assertTrue(html.contains("<h2 id=\"_using_id_here\">Using <a href=\"#id\">[id]</a> here</h2>"), html);
        assertTrue(html.contains("<div id=\"id\" class=\"paragraph\">") ||
                html.contains("<div class=\"paragraph\" id=\"id\">"), html);
        assertTrue(html.contains("<p>text</p>"), html);
    }

    @Test
    void aForwardSectionReferenceInTheHeadingKeepsItsUnresolvedTitlePhaseLabel() {
        final var html = html("== Using <<destination>> here\n\n[[destination]]\n== Destination\n\ntext");
        assertTrue(html.contains("Using <a href=\"#destination\">[destination]</a> here</h2>"), html);
        assertTrue(html.contains("<h2 id=\"destination\">Destination</h2>"), html);
    }

    @Test
    void queryingAnEmptyStateDoesNotCreateAnIndexOrLeakIntoTheNextBody() {
        final var state = new VisitorState(new VisitorSibling(), key -> null);
        assertNull(state.referenceText("id"));
        assertFalse(state.isReferenced("id"));
        assertTrue(state.tocSections().isEmpty());

        final var document = new Parser().parse("== Heading\n\nSee <<id>>.\n\n[[id]]\ntext", new Parser.ParserContext(null));
        state.visit(document);
        assertNull(state.referenceText("id"));
        assertTrue(state.tocSections().isEmpty());
        state.visitBody(document.body());
        assertTrue(state.isReferenced("id"));
        assertTrue(state.tocSections().stream().anyMatch(section -> "Heading".equals(section.title())));

        state.visit(new Parser().parse("plain", new Parser.ParserContext(null)));
        assertFalse(state.isReferenced("id"));
        assertTrue(state.tocSections().isEmpty());
    }

    private String html(final String source) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(new Parser().parse(source, new Parser.ParserContext(null)));
        return renderer.result();
    }
}
