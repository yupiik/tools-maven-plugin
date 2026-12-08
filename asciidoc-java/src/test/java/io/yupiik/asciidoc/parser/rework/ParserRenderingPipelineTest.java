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
package io.yupiik.asciidoc.parser.rework;

import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParserRenderingPipelineTest {
    @Test
    void metadataAndFirstListItemTextReachTheDefaultRenderer() {
        final var html = render("* .gitignore\n* [a]b[c]\n\n.pom.xml\n// metadata comment\n[source,xml,role=primary]\n----\n<project/>\n----");
        assertTrue(html.contains(".gitignore"), html);
        assertTrue(html.contains("[a]b[c]"), html);
        assertTrue(html.contains("pom.xml"), html);
        assertTrue(html.contains("primary"), html);
        assertTrue(html.contains("&lt;project/&gt;"), html);
        assertFalse(html.contains("metadata comment"), html);
    }

    @Test
    void adjacentBlocksRemainDistinctAndTableCommentsAreHidden() {
        final var html = render("[[here]] text\n----\ncode\n----\n\n[cols=\"1l\"]\n|===\n|line\n// retain comment\n|===");
        assertTrue(html.contains("id=\"here\""), html);
        assertTrue(html.contains("<pre>code"), html);
        assertTrue(html.contains("tableblock"), html);
        // Table comments are filtered before literal cell styles in Ruby Asciidoctor 2.0.26.
        assertFalse(html.contains("// retain comment"), html);
    }

    private String render(final String source) {
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visit(new Parser().parse(source, new Parser.ParserContext(null)));
        return renderer.result();
    }
}
