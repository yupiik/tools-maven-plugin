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
package io.yupiik.asciidoc.parser.compositioncompletion;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.CallOut;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.OpenBlock;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Bounded tree/API assertions independently checked against Ruby Asciidoctor 2.0.26.
 * These do not certify the still-open rich-note, table-caption or section HTML consumers.
 */
class CompositionTreeAcceptanceTest {
    @Test
    void richFootnoteKeepsTheCompleteDefinitionForItsConsumer() {
        final var body = parse("Text footnote:[A *bold* note.] end.", null);
        assertEquals(new Body(List.of(new Paragraph(List.of(text("Text "),
                new Macro("footnote", "", Map.of("", "A *bold* note."), true), text(" end.")), Map.of()))), body);
    }

    @Test
    void semicolonsAreAFlatControlNotColonDepthMarkers() {
        final var terms = new LinkedHashMap<Element, Element>();
        terms.put(text("A"), text("parent"));
        terms.put(text("B;"), text("child"));
        terms.put(text("C;;"), text("deep"));
        terms.put(text("D"), text("next"));
        assertEquals(new Body(List.of(new DescriptionList(terms, Map.of()))),
                parse("A;; parent\nB;;; child\nC;;;; deep\nD;; next", null));
    }

    @Test
    void includedTopLevelSectionClosesBothParentAndChild() {
        assertEquals(new Body(List.of(
                        new Section(2, text("Parent"), List.of(new Section(3, text("Child"), List.of(), Map.of())), Map.of()),
                        new Section(1, text("New top"), List.of(text("content"), text("after")), Map.of()))),
                parse("== Parent\n\n=== Child\n\ninclude::part.adoc[]\n\nafter", List.of("= New top", "", "content")));
    }

    @Test
    void interleavedCaptionsKeepMetadataOnTheirOwnBlocks() {
        final var source = ".First image\nimage::a.png[]\n\n.First table\n|===\n|a\n|===\n\n.First example\n====\none\n====\n\n" +
                "image::untitled.png[]\n\n|===\n|untitled\n|===\n\n====\nuntitled\n====\n\n" +
                "[caption=\"Plate X. \"]\n.Explicit image\nimage::b.png[]\n\n" +
                "[caption=\"Grid X. \"]\n.Explicit table\n|===\n|b\n|===\n\n" +
                "[caption=\"Case X. \"]\n.Explicit example\n====\ntwo\n====\n\n" +
                ".Last image\nimage::c.png[]\n\n.Last table\n|===\n|c\n|===\n\n.Last example\n====\nthree\n====";
        assertEquals(new Body(List.of(
                image("a.png", Map.of("title", "First image")), table("a", Map.of("title", "First table")),
                example("one", Map.of("", "example", "title", "First example")),
                image("untitled.png", Map.of()), table("untitled", Map.of()), example("untitled", Map.of("", "example")),
                image("b.png", Map.of("title", "Explicit image", "caption", "Plate X. ")),
                table("b", Map.of("title", "Explicit table", "caption", "Grid X. ")),
                example("two", Map.of("", "example", "title", "Explicit example", "caption", "Case X. ")),
                image("c.png", Map.of("title", "Last image")), table("c", Map.of("title", "Last table")),
                example("three", Map.of("", "example", "title", "Last example")))), parse(source, null));
    }

    @Test
    void publicCalloutListsCanRetainEqualNumbersWithDifferentDescriptions() {
        // API capacity, not a claim that today's parser retains the second source description.
        final var first = new CallOut(1, text("first"));
        final var second = new CallOut(1, text("second"));
        final var code = new Code("x\n", Map.of(), false, List.of(List.of(first, second)));
        assertEquals(List.of(List.of(first, second)), code.lineCallOuts());
        assertEquals(List.of(first, second), code.callOuts());
    }

    private Body parse(final String source, final List<String> include) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(Parser.SyntaxProfile.ASCIIDOCTOR))
                .parse(source, new Parser.ParserContext((ref, charset) -> Optional.ofNullable(include))).body();
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private Macro image(final String path, final Map<String, String> options) {
        return new Macro("image", path, options, false);
    }

    private Table table(final String value, final Map<String, String> options) {
        return new Table(List.of(List.of(text(value))), options, List.of());
    }

    private OpenBlock example(final String value, final Map<String, String> options) {
        return new OpenBlock(List.of(text(value)), options);
    }
}
