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
package io.yupiik.asciidoc.parser.gallopdollars;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static java.util.stream.Collectors.joining;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Additional syntax controls; the twelve raw reference comparisons remain independent. */
class NativeExplicitStemSyntaxTest {
    private record Fixture(String id, String name, String source) {
        @Override
        public String toString() {
            return id;
        }
    }

    private static Stream<Fixture> references() {
        return Stream.of(
                new Fixture("10-explicit-stem", "stem", ":stem:\n\nstem:[x+y] and $$x+y$$ and $x+y$\n"),
                new Fixture("11-explicit-asciimath", "asciimath", ":stem:\n\nasciimath:[x+y] and $$x+y$$ and $x+y$\n"),
                new Fixture("12-explicit-latexmath", "latexmath", ":stem:\n\nlatexmath:[x+y] and $$x+y$$ and $x+y$\n"));
    }

    @ParameterizedTest
    @MethodSource("references")
    void explicitMathAndProtectedDollarsKeepTheirDistinctSyntax(final Fixture fixture) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(Parser.SyntaxProfile.ASCIIDOCTOR));
        final var document = parser.parse(fixture.source(), new Parser.ParserContext(null));
        assertEquals("", document.header().title());
        assertTrue(document.header().attributes().containsKey("stem"));
        assertEquals("", document.header().attributes().get("stem"));
        assertEquals(1, document.body().children().size());
        final var first = document.body().children().get(0);
        final var retained = NormalSubstitutionProgram.from(
                first instanceof Text text ? text.options() : ((Paragraph) first).options());
        assertNotNull(retained);
        final var bodySource = fixture.name() + ":[x+y] and $$x+y$$ and $x+y$";
        assertEquals(":stem:\n\n" + bodySource + "\n", fixture.source());
        assertEquals(bodySource, retained.source());

        final var leaves = leaves(first).toList();
        final var macros = leaves.stream().filter(Macro.class::isInstance).map(Macro.class::cast).toList();
        // Exactly one explicit math macro and one protected pass, never implicit dollar math.
        assertEquals(List.of(fixture.name(), "pass"), macros.stream().map(Macro::name).toList());
        assertEquals(List.of("x+y", "x+y"), macros.stream().map(Macro::label).toList());
        assertTrue(macros.stream().allMatch(Macro::inline));
        assertEquals("specialcharacters", macros.get(1).options().get("pass-subs"));
        assertEquals(fixture.name() + ":[x+y] and pass:[x+y] and $x+y$", leaves.stream().map(element -> {
            if (element instanceof Macro macro) {
                return macro.name() + ":[" + macro.label() + "]";
            }
            assertTrue(element instanceof Text, element.toString());
            final var text = (Text) element;
            assertTrue(text.style().isEmpty());
            return text.value();
        }).collect(joining()));

        final var header = Map.copyOf(document.header().attributes());
        final var html = render(document);
        final var explicitMath = "latexmath".equals(fixture.name()) ? "\\(x+y\\)" : "\\$x+y\\$";
        // Check the distinct rendered payloads without replacing the independent raw comparator.
        assertTrue(html.contains(explicitMath + " and x+y and $x+y$</p>"), html);
        parser.parse("unrelated $$pair$$", new Parser.ParserContext(null));
        for (int i = 0; i < 2; i++) {
            assertEquals(html, render(document));
            assertEquals(leaves, leaves(first).toList());
            assertEquals(header, document.header().attributes());
            assertEquals(bodySource, retained.source());
            assertSame(first, document.body().children().get(0));
            assertSame(retained, NormalSubstitutionProgram.from(
                    first instanceof Text text ? text.options() : ((Paragraph) first).options()));
        }
    }

    private static Stream<Element> leaves(final Element element) {
        if (element instanceof Paragraph paragraph) {
            return paragraph.children().stream().flatMap(NativeExplicitStemSyntaxTest::leaves);
        }
        return Stream.of(element);
    }

    private static String render(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }
}
