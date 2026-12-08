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
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TabAttributeEntryTest {
    @Test
    void exactIssue142HeaderEntryAcceptsAnAsciiTabSeparator() {
        final var document = new Parser().parse("= Doc\n:version:\t2.4.0\n\n{version}", new Parser.ParserContext(null));
        assertEquals("2.4.0", document.header().attributes().get("version"));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        assertTrue(renderer.result().contains("<p>2.4.0</p>"), renderer.result());
    }

    @Test
    void bodyAndPreprocessorShareTheSameAttributeGrammar() {
        final var attributes = new HashMap<String, String>();
        final var body = new Parser().parseBody(new Reader(List.of(":version:\t2.4.0", "", "{version}")), null, attributes);
        assertEquals("2.4.0", attributes.get("version"));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visitBody(body);
        assertTrue(renderer.result().contains("2.4.0"), renderer.result());

        final var document = new Parser().parse("paragraph\n\n:version:\t2.4.0\n\nifdef::version[]\nselected\nendif::[]", new Parser.ParserContext(null));
        final var complete = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        complete.visit(document);
        assertTrue(complete.result().contains("selected"), complete.result());
    }

    @Test
    void broadeningTheSeparatorDoesNotStripUnicodeOrPermitTabsInNames() {
        final var sibling = new ParserSibling(Map.of(), new TextScanner());
        final var entry = sibling.attributeEntry(":version:\t2.4.0");
        assertNotNull(entry);
        final var attributes = new HashMap<String, String>();
        sibling.applyAttributeEntry(entry, attributes);
        assertEquals(Map.of("version", "2.4.0"), attributes);
        assertNull(sibling.attributeEntry(":ver\tsion: value"));
        assertNull(sibling.attributeEntry(":version:\u30002.4.0"));
        assertNull(sibling.attributeEntry(":version:\u00a02.4.0"));
        assertNotNull(sibling.attributeEntry(":empty:\t"));
    }
}
