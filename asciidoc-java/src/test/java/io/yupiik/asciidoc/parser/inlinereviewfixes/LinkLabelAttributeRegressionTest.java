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
package io.yupiik.asciidoc.parser.inlinereviewfixes;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LinkLabelAttributeRegressionTest {
    @Test
    void escapedAttributeStaysLiteralWithoutItsBackslash() {
        final var document = parse(":v: 1\n\nlink:u[\\{v} a]");
        final var link = assertInstanceOf(Link.class, document.body().children().get(0));
        assertEquals("{v} a", assertInstanceOf(Text.class, link.label()).value());
        assertEquals("<a href=\"u\">{v} a</a>", html(document).strip());
    }

    @Test
    void unresolvedAttributeDoesNotSplitTheLinkWhenAnotherAttributeResolves() {
        final var document = parse(":v: 1\n\nlink:u[{unknown}] {v}");
        final var paragraph = assertInstanceOf(Paragraph.class, document.body().children().get(0));
        assertEquals(2, paragraph.children().size());
        final var link = assertInstanceOf(Link.class, paragraph.children().get(0));
        assertEquals("u", link.url());
        assertEquals("{unknown}", assertInstanceOf(Text.class, link.label()).value());
        assertEquals(" 1", assertInstanceOf(Text.class, paragraph.children().get(1)).value());
        assertTrue(html(document).contains("<p><a href=\"u\">{unknown}</a> 1</p>"));
    }

    @Test
    void formattedLinkLabelDoesNotConsumeAnUnresolvedProseAttribute() {
        final var document = parse(":v: 1\n\nlink:u[*{unknown}*] {v} {outside}");
        final var paragraph = assertInstanceOf(Paragraph.class, document.body().children().get(0));
        assertInstanceOf(Link.class, paragraph.children().get(0));
        assertEquals("outside", assertInstanceOf(Attribute.class, paragraph.children().get(2)).attribute());
        assertTrue(html(document).contains("<a href=\"u\"><strong>{unknown}</strong></a> 1 {outside}"));
    }

    private static Document parse(final String source) {
        return new Parser().parse(source, new Parser.ParserContext(null));
    }

    private static String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }
}
