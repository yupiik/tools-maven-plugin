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

import io.yupiik.asciidoc.model.Author;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Revision;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.attribute.HeaderAttributeEffects;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class ParserRegexMigrationTest {
    private static final Parser.ParserContext CONTEXT = new Parser.ParserContext(null);

    @Test
    void unicodeAuthorGroupsRevisionAndManpageTitleRemainHeaderValues() {
        final var header = new Parser().parseHeader(reader("= outil(12)\n\u00c9lodie O'Neil <e@example.org>; \uD801\uDC00 Zed\nv2.1, 2026-12-05: \uD801\uDC00 release\n:doctype: manpage\n\n"));
        assertEquals(List.of(new Author("\u00c9lodie O'Neil", "e@example.org", "\u00c9lodie", null, "O'Neil", "\u00c9O"),
                new Author("\uD801\uDC00 Zed", "", "\uD801\uDC00", null, "Zed", "\uD801\uDC00Z")), header.author());
        assertEquals(new Revision("2.1", "2026-12-05", "\uD801\uDC00 release"), header.revision());
        assertEquals("outil", header.attributes().get("manname"));
        assertEquals("12", header.attributes().get("mansection"));
    }

    @Test
    void explicitAuthorAttributeKeepsXmlAndWhitespaceRules() {
        final var header = new Parser().parseHeader(reader("= Title\n:authors: Jane   Q   Doe <em>Writer</em>; Other_Name\n\n"));
        assertEquals("Jane   Q   Doe <em>Writer</em>", header.author().get(0).name());
        assertEquals("Jane", header.author().get(0).firstname());
        assertEquals("Q", header.author().get(0).middlename());
        assertEquals("Doe Writer", header.author().get(0).lastname());
        assertEquals("Other Name", header.author().get(1).name());
    }

    @ParameterizedTest
    @CsvSource({"+009,10", "-1,0", "999999999999999999999999,1000000000000000000000000", "z,aa", "A-9,A-10", "\u0661,\u0662"})
    void headerIntegerRecognitionDoesNotBroadenToUnicodeDigits(final String seed, final String next) {
        final var effects = new HeaderAttributeEffects(new TextScanner(), Map.of(), message -> { });
        final var attributes = new HashMap<>(Map.of("seq", seed));
        assertEquals(next, effects.evaluate("{counter:seq}", attributes));
        assertEquals(next, attributes.get("seq"));
    }

    @Test
    void characterReferencesSurviveNormalCodeAndPassthroughStages() {
        final var source = "`&copy; &#169; &#x1F600; &bad &amp;`";
        final var code = assertInstanceOf(Code.class, new Parser().parseBody(source, CONTEXT).children().get(0));
        assertEquals("&copy; &#169; &#x1F600; &bad &amp;", code.value());
        final var text = assertInstanceOf(Text.class, new Parser().parseBody("&copy; &#169; &#x1F600; &bad &amp;", CONTEXT).children().get(0));
        assertEquals("&copy; &#169; &#x1F600; &bad &amp;", text.value());
    }

    @Test
    void nativeMacroRegionsAndEmailSearchKeepAbsoluteOffsets() {
        final var parser = new Parser();
        final var link = assertInstanceOf(Link.class, parser.parseBody("user+tag@example.org", CONTEXT).children().get(0));
        assertEquals("mailto:user+tag@example.org", link.url());
        final var macro = assertInstanceOf(Macro.class, parser.parseBody("footnote:\u00e9[note]", CONTEXT).children().get(0));
        assertEquals("footnote", macro.name());
        assertEquals("\u00e9", macro.label());
        assertEquals("note", macro.options().get(""));
    }

    private static Reader reader(final String source) {
        return new Reader(source.lines().toList());
    }

}
