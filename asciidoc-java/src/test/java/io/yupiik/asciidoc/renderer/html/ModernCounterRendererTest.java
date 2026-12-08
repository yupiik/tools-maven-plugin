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

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Ruby Asciidoctor 2.0.26 sequences plus the project's existing reset contract. */
class ModernCounterRendererTest {
    @ParameterizedTest
    @CsvSource({
            "A, A B C",
            "Z, Z AA AB",
            "z, z aa ab",
            "AA, AA AB AC",
            "9Z, 9Z 10A 10B",
            "Z9, Z9 AA0 AA1",
            "01, 01 02 03",
            "099, 099 100 101",
            "-2, -2 -1 0",
            "+1, +1 +2 +3",
            "2147483647, 2147483647 2147483648 2147483649"
    })
    void incrementsNumericAndStringSeeds(final String seed, final String expected) {
        assertEquals(expected, paragraph("{counter:x:" + seed + "} {counter:x} {counter:x}"));
    }

    @ParameterizedTest
    @CsvSource({
            "a-9, a-10",
            "9-z, 9-aa",
            "Z-z, AA-a",
            "zz!!, aaa!!",
            "!, \""
    })
    void stringCarriesRespectAlphanumericBoundaries(final String seed, final String next) {
        assertEquals(seed + " " + next, paragraph("{counter:x:" + seed + "} {counter:x}"));
    }

    @Test
    void explicitSeedsAreInitializersNotResets() {
        assertEquals("2 3 4", paragraph("{counter:x:2} {counter:x:9} {counter:x}"));
        assertEquals("A B C", paragraph("{counter:x:A} {counter:x:Z} {counter:x}"));
        assertEquals("Next B; then D.", paragraph("{counter2:x:A}Next {counter:x}; {counter2:x:Z}then {counter:x}."));
        assertEquals("Next 6; then 8.", paragraph("{counter2:x:5}Next {counter:x}; {counter2:x:9}then {counter:x}."));
    }

    @Test
    void emptySeedStartsEmptyThenUsesTheDefault() {
        assertEquals(" 1 2", paragraph("{counter:x:} {counter:x} {counter:x}"));
    }

    @Test
    void anExistingHeaderValueTakesPrecedenceOverTheSeedWithoutBeingMutated() {
        final var document = parse("= Counters\n:x: Z\n\n{counter:x:A} {counter:x}");
        assertEquals("AA AB", paragraph("= Counters\n:x: Z\n\n{counter:x:A} {counter:x}"));
        assertEquals("6 7", paragraph("= Counters\n:x: 5\n\n{counter:x:9} {counter:x}"));
        assertEquals(render(document), render(document));
        assertEquals("Z", document.header().attributes().get("x"));
    }

    @Test
    void counterReferencesSeeTheCurrentValueWithoutExposingSilentCounters() {
        assertEquals("A / A /  / B / C", paragraph("{counter:x:A} / {x} / {counter2:x} / {x} / {counter:x}"));
        assertEquals("Before after 2.", paragraph("Before {counter2:x}after {counter:x}."));
        assertEquals("  ", paragraph("{counter2:x} {counter2:x} {counter2:x}"));
    }

    @Test
    void sourceOrderAcrossParagraphsAndCounterNamesIsPreserved() {
        assertEquals("""
                 <div class="paragraph">
                 <p>First A / 5.</p>
                 </div>
                 <div class="paragraph">
                 <p>Next B / 6 / C.</p>
                 </div>
                """, render(parse("First {counter:alpha:A} / {counter:num:5}.\n\nNext {counter:alpha} / {counter:num} / {counter:alpha}.")));
    }

    @Test
    void freshAndReleasedRenderersDoNotLeakValuesOrMutateTheModel() {
        final var document = parse("{counter2:x:Z}Next {counter:x}.");
        final var originalAttributes = new HashMap<>(document.header().attributes());
        final var originalBody = document.body().toString();
        final var expected = render(document);
        assertEquals(expected, render(document));
        assertEquals(originalAttributes, document.header().attributes());
        assertEquals(originalBody, document.body().toString());

        final var renderer = renderer();
        renderer.visit(document);
        assertEquals(expected, renderer.result());
        renderer.visit(document);
        assertEquals(expected + expected, renderer.result());

        // The silent name and its reference must also disappear on release, not just its alphabetic value.
        final var isolated = renderer();
        isolated.visitElement(attribute("counter2:x:A"));
        assertEquals("", isolated.result());
        isolated.visitElement(attribute("x"));
        assertEquals("{x}", isolated.result());
    }

    @Test
    void publicResetMacroStillSetsTheStoredValueWithoutOutput() {
        final var renderer = renderer();
        renderer.visitElement(attribute("counter:x:A"));
        renderer.visitMacro(new Macro("counter", "x", Map.of("", "7"), true));
        renderer.visitElement(attribute("counter:x"));
        renderer.visitMacro(new Macro("counter", "x", Map.of(), true));
        renderer.visitElement(attribute("counter:x"));
        assertEquals("A82", renderer.result());
    }

    @Test
    void protectedIntegerCounterHookCanOverrideAnAlphabeticCounter() {
        final var renderer = new AsciidoctorLikeHtmlRenderer() {
            @Override
            public void visitMacro(final Macro element) {
                if ("hook".equals(element.name())) {
                    final Map<String, Integer> counters = state.counters;
                    counters.put(element.label(), 7);
                } else {
                    super.visitMacro(element);
                }
            }
        };
        renderer.visitElement(attribute("counter:x:A"));
        renderer.visitMacro(new Macro("hook", "x", Map.of(), true));
        renderer.visitElement(attribute("counter:x"));
        assertEquals("A8", renderer.result());
    }

    @Test
    void captionCountersDoNotReplaceCaptionAttributeReferences() {
        assertEquals("""
                 <div class="imageblock">
                 <div class="content">
                 <img src="a.png" alt="a">
                 </div>
                <div class="title">Art 1. Picture</div>
                 </div>
                 <div class="paragraph">
                 <p>Art</p>
                 </div>
                """, render(parse(":figure-caption: Art\n\n.Picture\nimage::a.png[]\n\n{figure-caption}")));
        // Unlike a parser-resolved text reference, this public AST attribute exercises renderer lookup itself.
        final var renderer = renderer();
        renderer.visit(parse(":figure-caption: Art\n\n.Picture\nimage::a.png[]"));
        renderer.visitElement(attribute("figure-caption"));
        assertEquals("""
                 <div class="imageblock">
                 <div class="content">
                 <img src="a.png" alt="a">
                 </div>
                <div class="title">Art 1. Picture</div>
                 </div>
                Art""", renderer.result());
    }

    private Attribute attribute(final String name) {
        return new Attribute(name, value -> List.of(new Text(List.of(), value, Map.of())));
    }

    private String paragraph(final String source) {
        final var html = render(parse(source));
        return html.substring(html.indexOf("<p>") + 3, html.indexOf("</p>"));
    }

    private Document parse(final String source) {
        return new Parser().parse(source, new Parser.ParserContext((ref, charset) -> Optional.empty()));
    }

    private String render(final Document document) {
        final var renderer = renderer();
        renderer.visit(document);
        return renderer.result();
    }

    private AsciidoctorLikeHtmlRenderer renderer() {
        return new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
    }
}
