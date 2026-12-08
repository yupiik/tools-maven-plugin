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
package io.yupiik.asciidoc.parser.markdownstages;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MarkdownCounterSessionTest {
    @ParameterizedTest
    @CsvSource({
            "A, A B C", "Z, Z AA AB", "z, z aa ab", "AA, AA AB AC",
            "9Z, 9Z 10A 10B", "Z9, Z9 AA0 AA1", "01, 01 02 03", "099, 099 100 101",
            "-2, -2 -1 0", "+1, +1 +2 +3", "2147483647, 2147483647 2147483648 2147483649",
            "a-9, a-9 a-10 a-11", "9-z, 9-z 9-aa 9-ab", "Z-z, Z-z AA-a AA-b", "zz!!, zz!! aaa!! aab!!"
    })
    void bodyCountersUseModernNumericAndStringSuccessors(final String seed, final String expected) {
        final var renderer = renderer();
        renderer.visit(new Parser().parse("{counter:x:" + seed + "} {counter:x:ignored} {counter:x}", new Parser.ParserContext(null)));
        assertEquals(expected + '\n', renderer.result());
    }

    @Test
    void counter2IsSilentAndItsCurrentValueIsVisibleToOrdinaryReferences() {
        final var renderer = renderer();
        renderer.visitBody(new Body(List.of(paragraph(
                attribute("counter:x:A"), text(" / "), attribute("x"), text(" / "), attribute("counter2:x"),
                text(" / "), attribute("x"), text(" / "), attribute("counter:x")))));
        assertEquals("A / A /  / B / C\n", renderer.result());
        renderer.visitAttribute(attribute("counter2:x:Z"));
        renderer.visitAttribute(attribute("counter:x"));
        assertEquals("A / A /  / B / C\n\nE\n", renderer.result());
    }

    @Test
    void emptySeedAndSilentOnlyLinesDoNotBecomeMissing() {
        final var renderer = renderer();
        renderer.visitMacro(pass("[{counter:x:}][{counter:x}][{counter:x}]", "attributes"));
        renderer.visitMacro(pass("\n{counter2:y} {counter2:y} {counter2:y}\nnext {counter:y}", "attributes"));
        assertEquals("[][1][2]\n  \nnext 4\n", renderer.result());
    }

    @Test
    void headerAndConfigurationValuesSeedButAreNotMutated() {
        final var renderer = renderer();
        final var document = new Parser().parse("= Counters\n:x: Z\n\n{counter:x:A} {counter:x}", new Parser.ParserContext(null));
        final var original = new HashMap<>(document.header().attributes());
        renderer.visit(document);
        assertEquals("AA AB\n", renderer.result());
        assertEquals(original, document.header().attributes());
        final var configured = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration()
                .setAttributes(Map.of("x", "5")));
        configured.visitAttribute(attribute("counter:x:9"));
        assertEquals("6\n", configured.result());
    }

    @Test
    void passAndBodyShareTheOverlayAndDispatchTheVirtualHookOnce() {
        final var calls = new ArrayList<String>();
        final var renderer = new GithubFlavoredMarkdownRenderer(configuration()) {
            @Override
            public void visitAttribute(final Attribute attribute) {
                calls.add(attribute.attribute());
                super.visitAttribute(attribute);
            }
        };
        renderer.visitBody(new Body(List.of(paragraph(attribute("counter:x:A"), text(" "),
                pass("{counter2:x} {x} {counter:x}", "attributes"), text(" "), attribute("counter:x")))));
        assertEquals("A  B C D\n", renderer.result());
        assertEquals(List.of("counter:x:A", "counter2:x", "x", "counter:x", "counter:x"), calls);
    }

    @Test
    void pureGluingProbesDoNotExecuteEffectsOrInvokeTheHook() {
        final var calls = new ArrayList<String>();
        final var renderer = new GithubFlavoredMarkdownRenderer(configuration()) {
            @Override
            public void visitAttribute(final Attribute attribute) {
                calls.add(attribute.attribute());
                super.visitAttribute(attribute);
            }
        };
        final var styled = new Paragraph(List.of(text("[label]")), Map.of("BOLD", ""));
        renderer.visitBody(new Body(List.of(paragraph(styled, attribute("counter:x"), text(" / "),
                styled, attribute("counter2:x"), attribute("counter:x")))));
        assertEquals(List.of("counter:x", "counter2:x", "counter:x"), calls);
        assertEquals("<strong>\\[label\\]</strong>1 / **\\[label\\]**3\n", renderer.result());
    }

    @Test
    void indexingAndRepeatedResultReadsDoNotRunPassEffects() {
        final var renderer = renderer();
        renderer.visit(new Parser().parse(":toc:\n\n== Heading pass:a[{counter:x}]\n\nnext {counter:x}\n\n<<_heading_counterx>>",
                new Parser.ParserContext(null)));
        final var expected = renderer.result();
        assertEquals(expected, renderer.result());
        assertEquals("2", renderer.context().attribute("x"));
    }

    @Test
    void reuseAndFreshRenderersStartIndependentSessionsWithoutMutatingTheModel() {
        final var document = new Parser().parse("before pass:a[{missing} {counter2:x:Z}] after\n\nnext {counter:x}",
                new Parser.ParserContext(null));
        final var original = document.toString();
        final var renderer = renderer();
        renderer.visit(document);
        final var expected = "before  after\n\nnext AA\n";
        assertEquals(expected, renderer.result());
        renderer.visit(document);
        assertEquals(expected, renderer.result());
        final var fresh = renderer();
        fresh.visit(document);
        assertEquals(expected, fresh.result());
        renderer.visit(new Parser().parse("next {counter:x}", new Parser.ParserContext(null)));
        assertEquals("next 1\n", renderer.result());
        assertEquals(original, document.toString());
    }

    @Test
    void virtualCounterOutputIsCapturedAsBytesNotReparsedOrStripped() {
        final var renderer = new GithubFlavoredMarkdownRenderer(configuration()) {
            @Override
            public void visitAttribute(final Attribute attribute) {
                builder.append(" {unresolved} *raw* ");
                super.visitAttribute(attribute);
            }
        };
        renderer.visitMacro(pass("before{counter:x}after", "attributes"));
        assertEquals("before {unresolved} *raw* 1after\n", renderer.result());
    }

    private static Attribute attribute(final String name) {
        return new Attribute(name, value -> List.of(text(value)));
    }

    private static Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private static Paragraph paragraph(final Element... children) {
        return new Paragraph(List.of(children), Map.of());
    }

    private static Macro pass(final String source, final String families) {
        return new Macro("pass", source, Map.of(Parser.PASS_SUBS_OPTION, families), true);
    }

    private static GithubFlavoredMarkdownRenderer renderer() {
        return new GithubFlavoredMarkdownRenderer(configuration());
    }

    private static GithubFlavoredMarkdownRenderer.Configuration configuration() {
        return new GithubFlavoredMarkdownRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "attribute-missing", "drop-line"));
    }
}
