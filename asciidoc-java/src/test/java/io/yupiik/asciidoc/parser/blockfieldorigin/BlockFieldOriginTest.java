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
package io.yupiik.asciidoc.parser.blockfieldorigin;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockFieldOriginTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void dotTitleIngressAlreadyCompletesEscapedAndOrdinaryReferences(final Parser.SyntaxProfile profile) {
        final var document = parser(profile).parse(":name: value\n\n.Title \\{name} and {name}\ntext\n", new Parser.ParserContext(null));
        final var text = assertInstanceOf(Text.class, document.body().children().get(0));
        assertEquals("Title {name} and value", text.options().get("title"));
        final var html = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
        html.visit(document);
        assertTrue(html.result().contains("<div class=\"title\">Title {name} and value</div>"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void listingTitleHasTheSameCompletedIngress(final Parser.SyntaxProfile profile) {
        final var document = parser(profile).parse(":name: value\n\n.Title \\{name} and {name}\n[source,java]\n----\nrun();\n----\n", new Parser.ParserContext(null));
        final var code = assertInstanceOf(Code.class, document.body().children().get(0));
        assertEquals("Title {name} and value", code.options().get("title"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void committedHeaderReplacementIsNotRescannedByDotTitleIngress(final Parser.SyntaxProfile profile) {
        final var document = parser(profile).parse(":name: value\n:nested: \\{name}\n\n.Title {nested} and {name}\ntext\n", new Parser.ParserContext(null));
        assertEquals("{name}", document.header().attributes().get("nested"));
        final var text = assertInstanceOf(Text.class, document.body().children().get(0));
        assertEquals("Title {name} and value", text.options().get("title"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void attributeListAndDotTitleHaveDifferentInvocationCounts(final Parser.SyntaxProfile profile) {
        final var document = parser(profile).parse(":name: value\n:nested: \\{name}\n\n[title=\"Title {nested} and {name}\"]\ntext\n", new Parser.ParserContext(null));
        final var text = assertInstanceOf(Text.class, document.body().children().get(0));
        // Ruby 2.0.26: attribute-list substitution precedes the title's own invocation.
        assertEquals("Title value and value", text.options().get("title"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void visibleTitleAloneCannotSelectWhetherACounterIsStillInput(final Parser.SyntaxProfile profile) {
        final var parser = parser(profile);
        final var physical = parser.parse(".Title {counter:seq}\ntext {counter:seq}\n", new Parser.ParserContext(null));
        final var generated = parser.parse(":nested: \\{counter:seq}\n\n.Title {nested}\ntext {counter:seq}\n", new Parser.ParserContext(null));
        final var physicalBlock = assertInstanceOf(Paragraph.class, physical.body().children().get(0));
        final var generatedBlock = assertInstanceOf(Paragraph.class, generated.body().children().get(0));
        assertEquals("Title {counter:seq}", physicalBlock.options().get("title"));
        assertEquals(physicalBlock.options().get("title"), generatedBlock.options().get("title"));
        assertFalse(physical.header().attributes().containsKey("seq"));
        assertFalse(generated.header().attributes().containsKey("seq"));
        // Ruby executes the physical title counter, but not the replacement-generated one.
        // A renderer therefore needs the lexical field invocation, not a string-content heuristic.
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void physicalTitleCounterMustRemainLazyAndResetWithTheRenderSession(final Parser.SyntaxProfile profile) {
        final var parser = parser(profile);
        final var renderer = new GithubFlavoredMarkdownRenderer();
        for (int session = 0; session < 3; session++) {
            final var document = parser.parse(":seed: {counter:seq}\n\n.Title {counter:seq}\ntext {counter:seq}\n\nnext {counter:seq}\n", new Parser.ParserContext(null));
            assertEquals("1", document.header().attributes().get("seq"));
            final var block = assertInstanceOf(Paragraph.class, document.body().children().get(0));
            assertEquals("Title {counter:seq}", block.options().get("title"));
            for (int render = 0; render < 2; render++) {
                renderer.visit(document);
                assertEquals("**Title 2**\n\ntext 3\n\nnext 4\n", renderer.result());
                assertEquals("1", document.header().attributes().get("seq"));
            }
        }
    }

    private Parser parser(final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile));
    }
}
