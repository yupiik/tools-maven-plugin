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

import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import io.yupiik.asciidoc.renderer.VisitorState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class RendererRegexMigrationTest {
    @Test
    void preservesCharacterReferenceSpellingAtEveryAcceptedLength() {
        final var value = "&ab;&Ab0;&Ab12;&#00;&#123456;&#x000;&#x10FfFf;&madeup;";
        assertSame(value, HtmlEscaping.INSTANCE.apply(value));
        assertEquals("&lt;&amp;&ab;&quot;&#00;&amp;tail&#x000;&gt;",
                HtmlEscaping.INSTANCE.apply("<&\u0026ab;\"&#00;&tail&#x000;>"));
    }

    @Test
    void rejectsMalformedReferencesWithoutLosingLaterValidReferences() {
        for (final var value : List.of("&a;", "&ab123;", "&#0;", "&#1234567;", "&#x00;", "&#x1234567;",
                "&#X123;", "&a1;", "&ab", "&#\u0661\u0662;", "&#xggg;")) {
            assertEquals("&amp;" + value.substring(1) + "&ab;&amp;", HtmlEscaping.INSTANCE.apply(value + "&ab;&"), value);
        }
        assertEquals("&amp;&eacute;x;&ab;&amp;", HtmlEscaping.INSTANCE.apply("&\u00e9x;&ab;&"));
        assertEquals("&amp;&amp;&ab;&amp;", HtmlEscaping.INSTANCE.apply("&&&ab;&"));
    }

    @Test
    void stripsAllAnchorTagsFromCustomTitleButKeepsOtherMarkupAndReplacementCharacters() {
        final var toc = new TocVisitor(new TocVisitor.Configuration()
                .setState(new VisitorState(new VisitorSibling(), key -> null))
                .setTitleRenderer(title -> "<a href='one'>A$\\</a><abbr>B</abbr><a\nhref='two'><em>C</em></a><A>D</A>"));
        toc.visitSection(new Section(1, new Text(List.of(), "Title", Map.of()), List.of(), Map.of("id", "target")));
        assertEquals(" <ul class=\"sectlevel0\">\n <li><a href=\"#target\">A$\\<abbr>B</abbr><em>C</em><A>D</A></a>\n </li>\n </ul>\n",
                toc.result().toString());
    }

    @Test
    void defaultTitleRendererAlsoDropsNestedLinkAnchors() {
        final var toc = new TocVisitor(2, 1);
        toc.visitSection(new Section(1, new Link("https://example.test", "A & B", Map.of()), List.of(), Map.of("id", "target")));
        assertEquals(" <ul class=\"sectlevel0\">\n <li><a href=\"#target\"> A &amp; B\n</a>\n </li>\n </ul>\n",
                toc.result().toString());
    }
}
