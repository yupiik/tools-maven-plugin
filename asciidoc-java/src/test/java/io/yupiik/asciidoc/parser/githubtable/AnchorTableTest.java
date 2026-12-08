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
package io.yupiik.asciidoc.parser.githubtable;

import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The same-line header-cell form from #268, not a split-line approximation. */
class AnchorTableTest {
    @Test
    void headerCellRetainsAdjacentAnchorAndLink() {
        final var html = render("[cols=\"1,1\"]\n|===\nh|[[cfg]]link:#cfg[Configuration property] |Value\n|===");
        assertTrue(html.contains("<th "), html);
        assertTrue(html.contains("<a id=\"cfg\"></a>"), html);
        assertTrue(html.contains("<a href=\"#cfg\">Configuration property</a>"), html);
    }

    @Test
    void paragraphAnchorDoesNotSwallowAnImmediatelyFollowingTable() {
        final var html = render("[[a]] link:https://example.org[X]\n|===\n|Cell\n|===");
        assertTrue(html.contains("<a id=\"a\"></a>"), html);
        assertTrue(html.contains("<a href=\"https://example.org\">X</a>"), html);
        assertTrue(html.contains("<table "), html);
        assertTrue(html.contains("Cell</p>"), html);
    }

    private String render(final String source) {
        final var document = new Parser().parse(source, new Parser.ParserContext(null));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }
}
