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
package io.yupiik.asciidoc.parser.passcompat;

import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class PassPolicyCompatibilityTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("normalization")
    void normalizesAsRubyInlineSubstitutions(final String source, final String expected) {
        final var parsed = new Parser().parseBody("pass:" + source + "[*bold*]", new Parser.ParserContext(null));
        assertEquals(1, parsed.children().size());
        final var paragraph = assertInstanceOf(Paragraph.class, parsed.children().get(0));
        assertEquals(Map.of(), paragraph.options());
        assertEquals(1, paragraph.children().size());
        final var macro = assertInstanceOf(Macro.class, paragraph.children().get(0));
        assertEquals(expected, macro.options().getOrDefault(Parser.PASS_SUBS_OPTION, ""));
    }

    @Test
    void invalidFamiliesWarnOnceWhileValidFamiliesStillExecute() {
        final var warnings = new ArrayList<String>();
        final var parser = new Parser(new Parser.Configuration().setWarning(warnings::add));
        final var document = parser.parse("Before pass:bogus,q[*bold* ...] / pass:callouts[<x>] after", new Parser.ParserContext(null));
        assertEquals(List.of("invalid substitution type for passthrough macro: bogus",
                "invalid substitution type for passthrough macro: callouts"), warnings);
        final var renderer = renderer();
        renderer.visit(document);
        assertEquals(" <div class=\"paragraph\">\n <p>Before <strong>bold</strong> ... / <x> after</p>\n </div>\n", renderer.result());
        // Rendering a manually constructed Macro has no parser warning sink: invalid families are ignored.
        final var manual = renderer();
        manual.visitMacro(new Macro("pass", "*bold* ...", Map.of(Parser.PASS_SUBS_OPTION, "bogus,q"), true));
        assertEquals("<strong>bold</strong> ...", manual.result());
    }

    @Test
    void ordinaryCodeKeepsTheExistingEntityEncodingAndMarkdownSemantics() {
        // Ruby-first capture ruby-advanced.json uses numeric entities; the ordinary renderer deliberately
        // retains its existing named-entity encoding. This assertion is not a byte-for-byte Ruby HTML claim.
        final var document = new Parser().parse("Before `code...` / pass:q[`code...`] / pass:m[`code...`] after", new Parser.ParserContext(null));
        final var html = renderer();
        html.visit(document);
        assertEquals(" <div class=\"paragraph\">\n <p>Before <code>code&hellip;&#8203;</code> / <code>code...</code> / `code...` after</p>\n </div>\n", html.result());
        final var markdown = new GithubFlavoredMarkdownRenderer();
        markdown.visit(new Parser().parse("`code...`", new Parser.ParserContext(null)));
        assertEquals("`code\u2026\u200b`", markdown.result().strip());
    }

    @Test
    void passMacrosKeepSourcePositionImagesdir() {
        // ruby-context.json independently confirms first/icon.png then second/icon.png.
        // Keep the existing renderer's inline-image whitespace; no byte-for-byte Ruby HTML claim here.
        final var source = ":imagesdir: first\n:picture: image:icon.png[alt]\n\nBefore pass:a,m[{picture}] after\n\n:imagesdir: second\n\nBefore pass:a,m[{picture}] after";
        final var html = renderer();
        html.visit(new Parser().parse(source, new Parser.ParserContext(null)));
        assertEquals(" <div class=\"paragraph\">\n <p>Before  <span class=\"image\"><img src=\"first/icon.png\" alt=\"alt\"></span>\n after</p>\n </div>\n" +
                " <div class=\"paragraph\">\n <p>Before  <span class=\"image\"><img src=\"second/icon.png\" alt=\"alt\"></span>\n after</p>\n </div>\n", html.result());
    }

    private AsciidoctorLikeHtmlRenderer renderer() {
        return new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
    }

    @Test
    void repeatedRenderingKeepsCountersDeferredAndDocumentScoped() {
        final var document = new Parser().parse("Before pass:q[{counter:x} *bold*] / pass:a[{counter:x}] / pass:a[{counter:x}] after", new Parser.ParserContext(null));
        final var originalBody = document.body().toString();
        final var originalAttributes = Map.copyOf(document.header().attributes());
        final var expected = " <div class=\"paragraph\">\n <p>Before {counter:x} <strong>bold</strong> / 1 / 2 after</p>\n </div>\n";
        final var renderer = renderer();
        renderer.visit(document);
        assertEquals(expected, renderer.result());
        renderer.visit(document);
        assertEquals(expected + expected, renderer.result());
        final var isolated = renderer();
        isolated.visit(document);
        assertEquals(expected, isolated.result());
        assertEquals(originalBody, document.body().toString());
        assertEquals(originalAttributes, document.header().attributes());
    }
    
    private static Stream<Arguments> normalization() {
        return Stream.of(
                Arguments.of("v", "specialcharacters"),
                Arguments.of("verbatim", "specialcharacters"),
                Arguments.of("n", "specialcharacters,quotes,attributes,replacements,macros,post_replacements"),
                Arguments.of("normal,-quotes", "specialcharacters,attributes,replacements,macros,post_replacements"),
                Arguments.of("q,+a", "quotes,attributes"),
                Arguments.of("a,q+", "quotes,attributes"),
                Arguments.of("q,q,r", "quotes,replacements"),
                Arguments.of("bogus,q", "quotes"),
                Arguments.of("callouts", ""),
                Arguments.of("none", ""),
                Arguments.of("normal,-macros,-quotes", "specialcharacters,attributes,replacements,post_replacements"),
                Arguments.of("specialchars", "specialcharacters"),
                Arguments.of("normal,-normal,q", "quotes"),
                Arguments.of("+q", "quotes"),
                Arguments.of("q,-q", ""),
                Arguments.of("a,-bogus", "attributes"));
    }
}
