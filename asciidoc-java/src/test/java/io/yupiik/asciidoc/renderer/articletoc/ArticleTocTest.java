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
package io.yupiik.asciidoc.renderer.articletoc;

import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArticleTocTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void fragmentsMayStartBelowTheFirstSectionLevel(final Parser.SyntaxProfile profile) {
        final var html = render("=== Child\n\nBody.", profile, "1");
        assertEquals("""
                 <div id="toc" class="toc">
                  <div id="toctitle">Table of Contents</div>
                 <ul class="sectlevel2">
                 <li><a href="#_child">Child</a></li>
                 </ul>
                 </div>
                """, toc(html));
        assertTrue(html.contains("<h3 id=\"_child\">Child</h3>"), html);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void skippedMarkerLevelsDoNotConsumeNestingDepth(final Parser.SyntaxProfile profile) {
        final var html = render("== Root\n\n==== Deep\n\nBody.", profile, "2");
        assertEquals("""
                 <div id="toc" class="toc">
                  <div id="toctitle">Table of Contents</div>
                 <ul class="sectlevel1">
                 <li><a href="#_root">Root</a>
                 <ul class="sectlevel3">
                 <li><a href="#_deep">Deep</a></li>
                 </ul>
                 </li>
                 </ul>
                 </div>
                """, toc(html));
        assertFalse(toc(render("== Root\n\n==== Deep\n\nBody.", profile, "1")).contains("Deep"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void mixedRootLevelsAreListedInSourceOrder(final Parser.SyntaxProfile profile) {
        final var html = render("=== Earlier\n\n== Root\n\n==== Deep\n\n=== Child", profile, "2");
        assertEquals("""
                 <div id="toc" class="toc">
                  <div id="toctitle">Table of Contents</div>
                 <ul class="sectlevel2">
                 <li><a href="#_earlier">Earlier</a>
                 </li>
                 <li><a href="#_root">Root</a>
                 <ul class="sectlevel3">
                 <li><a href="#_deep">Deep</a></li>
                 <li><a href="#_child">Child</a></li>
                 </ul>
                 </li>
                 </ul>
                 </div>
                """, toc(html));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void emptyArticlesHaveNoGeneratedTocTitle(final Parser.SyntaxProfile profile) {
        final var html = render("Body.", profile, "2");
        assertFalse(html.contains("id=\"toc\""), html);
        assertFalse(html.contains("Table of Contents"), html);
        assertTrue(html.contains("<p>Body.</p>"), html);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void levelZeroSectionsKeepTheirTocChildren(final Parser.SyntaxProfile profile) {
        final var html = render("= Part\n\n== Root", profile, "2");
        assertTrue(toc(html).contains("class=\"sectlevel0\""), html);
        assertTrue(toc(html).contains("href=\"#_part\">Part</a>"), html);
        assertTrue(toc(html).contains("href=\"#_root\">Root</a>"), html);
    }

    private String render(final String body, final Parser.SyntaxProfile profile, final String depth) {
        final var attributes = Map.of("toc", "auto", "toclevels", depth, "noheader", "true");
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile).setGlobalAttributes(attributes));
        final var document = parser.parse("= Title\n\n" + body, new Parser.ParserContext(null));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(attributes).setSkipGlobalContentWrapper(true));
        renderer.visit(document);
        return renderer.result();
    }

    private String toc(final String html) {
        final int start = html.indexOf(" <div id=\"toc\"");
        assertTrue(html.contains(" <div id=\"toc\""), html);
        final int end = html.indexOf(" </div>\n", start);
        return html.substring(start, end + " </div>\n".length());
    }
}
