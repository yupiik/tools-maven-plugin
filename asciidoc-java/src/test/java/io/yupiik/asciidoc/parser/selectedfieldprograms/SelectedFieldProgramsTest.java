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
package io.yupiik.asciidoc.parser.selectedfieldprograms;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.block.BlockProjection;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.SelectedFieldProgram;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import java.util.List;
import java.util.Map;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;

import static org.junit.jupiter.api.Assertions.*;

class SelectedFieldProgramsTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void identicalVisibleTitlesHaveDifferentExecutions(final Parser.SyntaxProfile profile) {
        final var physical = parse(profile, ".Title {counter:seq}\ntext {counter:seq}\n\nnext {counter:seq}\n");
        final var generated = parse(profile, ":nested: \\{counter:seq}\n\n.Title {nested}\ntext {counter:seq}\n\nnext {counter:seq}\n");
        final var a = assertInstanceOf(Paragraph.class, physical.body().children().get(0));
        final var b = assertInstanceOf(Paragraph.class, generated.body().children().get(0));
        assertEquals(a.options(), b.options());
        assertEquals("Title {counter:seq}", a.options().get("title"));
        final var renderer = new GithubFlavoredMarkdownRenderer();
        for (int i = 0; i < 2; i++) {
            renderer.visit(physical);
            assertEquals("**Title 1**\n\ntext 2\n\nnext 3\n", renderer.result());
            renderer.visit(generated);
            assertEquals("**Title {counter:seq}**\n\ntext 1\n\nnext 2\n", renderer.result());
        }
        assertFalse(physical.header().attributes().containsKey("seq"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void titleLookupFollowsThePhysicalCounterNotTheIngressSnapshot(final Parser.SyntaxProfile profile) {
        assertMarkdown(profile, ":seed: {counter:seq}\n\n.Title {counter:seq} {seq}\ntext {counter:seq}\n\nnext {counter:seq}\n",
                "**Title 2 2**\n\ntext 3\n\nnext 4\n");
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void optionTitleRetainsItsAdditionalInvocation(final Parser.SyntaxProfile profile) {
        assertMarkdown(profile, ":name: value\n:nested: \\{name}\n\n[title=\"Title {nested} and {name}\"]\ntext\n",
                "**Title value and value**\n\ntext\n");
        assertMarkdown(profile, ":name: value\n\n[title=\"Title \\{name} and {name}\"]\ntext\n",
                "**Title value and value**\n\ntext\n");
        assertMarkdown(profile, ":seed: {counter:seq}\n\n[title=\"Title {counter:seq} {seq}\"]\ntext {counter:seq}\n",
                "**Title 2 2**\n\ntext 3\n");
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void dotTitleKeepsGeneratedReferencesTerminalButFormatsTheirText(final Parser.SyntaxProfile profile) {
        assertMarkdown(profile, ":name: value\n:nested: \\{name}\n\n.Title *bold* {nested} and {name}\ntext\n",
                "**Title **bold** {name} and value**\n\ntext\n");
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void titleMacrosStillUseTheSharedGrammar(final Parser.SyntaxProfile profile) {
        assertMarkdown(profile, ".Title *bold* link:https://example.org[label]\ntext\n",
                "**Title **bold** [label](https://example.org)**\n\ntext\n");
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void codeAndBodyProgramsDoNotOverwriteTheFieldChannel(final Parser.SyntaxProfile profile) {
        assertMarkdown(profile, ".Title {counter:seq}\n[source,java,subs=\"attributes,specialcharacters\"]\n----\n{counter:seq}\n----\n\nnext {counter:seq}\n",
                "**Title 1**\n\n```java\n2\n```\n\nnext 3\n");
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void fieldEffectsFinishBeforeDropAndDiscardedFieldsNeverExecute(final Parser.SyntaxProfile profile) {
        assertMarkdown(profile, ":attribute-missing: drop-line\n\n.Title {missing} {counter:seq}\ntext {counter:seq}\n",
                "****\n\ntext 2\n");
        assertMarkdown(profile, ".Selected {counter:seq}\n[title=\"Discarded {counter:seq}\"]\ntext {counter:seq}\n",
                "**Selected 1**\n\ntext 2\n");
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void parserConfiguredAttributesRemainDefaultsAtFieldExecution(final Parser.SyntaxProfile profile) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile).setGlobalAttributes(Map.of("name", "default")));
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(parser.parse(":name: source\n\n.Title {name}\ntext\n", new Parser.ParserContext(null)));
        assertEquals("**Title source**\n\ntext\n", renderer.result());
        renderer.visit(parser.parse(":name!:\n\n.Title {name}\ntext\n", new Parser.ParserContext(null)));
        assertEquals("**Title {name}**\n\ntext\n", renderer.result());
    }

    @Test
    void lexicalProducerKeepsActualQuoteAndLegacyProjection() {
        final var options = new OptionsParser(new TextScanner()).parseBlockAttributes("[source,java,title=\"$$Title \\\"quoted\\\" \\{name}$$\"]");
        assertEquals("Title \"quoted\" \\{name}", NormalSubstitutionProgram.fieldFrom(options, "title").source());
        assertEquals(Map.of("language", "java", "title", "Title \"quoted\" \\{name}"), options);
    }

    @Test
    void equalStringsDoNotChooseTheLosingInvocationAndMapEqualityIsOrdinary() {
        final var physical = NormalSubstitutionProgram.retainField(Map.of("title", "same"), "title", new SelectedFieldProgram("{counter:seq}", 0));
        final var generated = NormalSubstitutionProgram.retainField(Map.of("title", "same"), "title", new SelectedFieldProgram("{nested}", 0));
        assertEquals(physical, generated);
        assertEquals(physical.hashCode(), generated.hashCode());
        assertEquals(Map.of("title", "same"), physical);
        assertEquals("{counter:seq}", NormalSubstitutionProgram.fieldFrom(NormalSubstitutionProgram.merge(physical, generated), "title").source());
        assertEquals("{nested}", NormalSubstitutionProgram.fieldFrom(NormalSubstitutionProgram.merge(generated, physical), "title").source());
        assertNull(NormalSubstitutionProgram.fieldFrom(NormalSubstitutionProgram.merge(Map.of("title", "same"), physical), "title"));
        assertNull(NormalSubstitutionProgram.fieldFrom(NormalSubstitutionProgram.project(Map.of("role", "x"), physical), "title"));
    }

    @Test
    void lawfulParagraphProjectionKeepsTheSelectedFieldAndBodyProgram() {
        final var field = new SelectedFieldProgram("{counter:seq}", 0);
        final var options = NormalSubstitutionProgram.retainField(Map.of("title", "same"), "title", field);
        final var body = NormalSubstitutionProgram.selectedField("body", 0, Map.of(), Map.of(), new TextScanner(), new InlineLeafParser());
        final var retained = NormalSubstitutionProgram.retain(options, body);
        assertSame(body, NormalSubstitutionProgram.from(retained));
        assertSame(field, NormalSubstitutionProgram.fieldFrom(retained, "title"));
        final var text = assertInstanceOf(Text.class, BlockProjection.unwrapElementIfPossible(new Paragraph(
                List.of(new Text(List.of(), "body", Map.of())), retained)));
        assertSame(body, NormalSubstitutionProgram.from(text.options()));
        assertSame(field, NormalSubstitutionProgram.fieldFrom(text.options(), "title"));
    }

    private Document parse(final Parser.SyntaxProfile profile, final String source) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source, new Parser.ParserContext(null));
    }

    private void assertMarkdown(final Parser.SyntaxProfile profile, final String source, final String expected) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        final var document = parse(profile, source);
        renderer.visit(document);
        assertEquals(expected, renderer.result());
    }
}
