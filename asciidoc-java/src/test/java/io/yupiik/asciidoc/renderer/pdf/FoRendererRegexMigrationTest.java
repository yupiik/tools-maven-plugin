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
package io.yupiik.asciidoc.renderer.pdf;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Revision;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FoRendererRegexMigrationTest {
    @Test
    void entityDecodingQuotesReplacementMetacharactersAndKeepsInvalidEntities() throws Exception {
        final var value = "&#36;&#92; &amp;&lt;&gt;&quot;&apos;&nbsp;&vert;&lbrack;&rbrack;&num; &#x1F600; " +
                "&#99999999999999999999; &#x110000; &unknown; &#X41; &#x; &#;";
        final var fo = render(new Text(List.of(), value, Map.of()));
        final var root = xml(fo);
        assertTrue(root.getTextContent().contains("$\\ &<>\"'\u00a0|[]# \uD83D\uDE00 " +
                "&#99999999999999999999; &#x110000; &unknown; &#X41; &#x; &#;"), fo);
    }

    @Test
    void validatesWholeImageDimensionsAndPreservesUnits() throws Exception {
        for (final var raw : List.of("0", "12", "1.25", "10%", "10pt", "10pc", "10px", "10mm", "10cm", "10in", "10em", " 12pt ")) {
            final var root = xml(render(image("data:image/png;base64,AA==", Map.of("width", raw, "height", raw))));
            final var graphic = (org.w3c.dom.Element) root.getElementsByTagNameNS(root.getNamespaceURI(), "external-graphic").item(0);
            final var stripped = raw.strip();
            final var expected = Character.isDigit(stripped.charAt(stripped.length() - 1)) ? stripped + "px" : stripped;
            assertEquals(expected, graphic.getAttribute("content-width"), raw);
            assertEquals(expected, graphic.getAttribute("content-height"), raw);
        }
        for (final var raw : List.of("", ".5", "1.", "-1", "+1", "1e2", "1PT", "1 pt", "1ptx", "1\n2", "\u0661pt")) {
            final var error = assertThrows(IllegalArgumentException.class,
                    () -> render(image("data:image/png;base64,AA==", Map.of("width", raw))), raw);
            assertEquals("Unsupported AsciiDoc PDF image dimension: " + raw, error.getMessage());
        }
    }

    @Test
    void detectsLocalFileUrisAndRejectsOtherSchemesWithOriginalDiagnostics(@TempDir final Path directory) throws Exception {
        final var file = directory.resolve("image.bin");
        Files.write(file, new byte[]{0});
        final var source = file.toUri().toASCIIString();
        final var root = xml(render(image(source, Map.of())));
        final var graphic = (org.w3c.dom.Element) root.getElementsByTagNameNS(root.getNamespaceURI(), "external-graphic").item(0);
        assertEquals(source, graphic.getAttribute("src"));
        for (final var target : List.of("https://example.test/a.png", "custom+1.2-x:value", "FILE://remote/image.png")) {
            assertEquals("Only local AsciiDoc PDF images are supported: " + target,
                    assertThrows(IllegalArgumentException.class, () -> render(image(target, Map.of()))).getMessage());
        }
        // DOTALL must detect the scheme before URI validation, even with a line terminator in the remainder.
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> render(image("custom:value\nnext", Map.of()))).getMessage().startsWith("Illegal character in opaque part"));
    }

    @Test
    void tableBreaksPreserveExtendedGraphemesOnJava17AndNewer() throws Exception {
        // Deliberately not gated to Java 21: PDF table rendering must keep working on Java 17.
        final var text = "e\u0301x \uD83D\uDC69\u200D\uD83D\uDCBBz \uD83C\uDDEB\uD83C\uDDF7q";
        final var root = xml(render(new Table(List.of(List.of(new Text(List.of(), text, Map.of()))), Map.of("noheader-option", ""))));
        final var cells = root.getElementsByTagNameNS(root.getNamespaceURI(), "table-cell");
        final var expected = "e\u0301\u200Bx \uD83D\uDC69\u200D\uD83D\uDCBB\u200Bz \uD83C\uDDEB\uD83C\uDDF7\u200Bq";
        assertEquals(1, java.util.stream.IntStream.range(0, cells.getLength())
                .mapToObj(index -> cells.item(index).getTextContent()).filter(expected::equals).count());
    }

    private static Macro image(final String target, final Map<String, String> options) {
        return new Macro("image", target, options, false);
    }

    private static String render(final Element element) {
        final var renderer = new FoRenderer();
        renderer.visit(new Document(new Header("", List.of(), new Revision("", "", ""), Map.of()), new Body(List.of(element))));
        return renderer.result();
    }

    private static org.w3c.dom.Element xml(final String fo) throws Exception {
        final var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new InputSource(new StringReader(fo))).getDocumentElement();
    }
}
