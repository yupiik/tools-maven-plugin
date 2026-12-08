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
package io.yupiik.asciidoc.parser.rework;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.HorizontalRule;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.OpenBlock;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.PassthroughBlock;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParserPipelineTest {
    private final Parser parser = new Parser();
    private final Parser.ParserContext context = new Parser.ParserContext(null);

    @Test
    void firstListItemIsContentNotPendingMetadata() {
        for (final var value : List.of(".gitignore", "[a]", "[a]b[c]", "[[id]] text", "[[[ref]]] text")) {
            final var list = assertInstanceOf(UnOrderedList.class, body("* " + value).get(0));
            assertEquals(1, list.children().size(), value);
            assertTrue(text(list.children().get(0)).contains(value.contains("text") ? "text" : value), value);
        }
    }

    @Test
    void adjacentInlineBracketsAreNotBlockAttributes() {
        assertEquals("[a]b[c]", text(body("[a]b[c]").get(0)));
        assertEquals("label", text(body("[label](https://example.test)").get(0)));
    }

    @Test
    void rawDotTitleSurvivesCommentsAndStyles() {
        final var code = assertInstanceOf(Code.class, body(".pom.xml\n// metadata comment\n[source,xml,role=primary]\n----\n<project/>\n----").get(0));
        assertEquals("pom.xml", code.options().get("title"));
        assertEquals("xml", code.options().get("language"));
        assertEquals("primary", code.options().get("role"));
        assertEquals("<project/>\n", code.value());
        // Ruby 2.0.26 and AsciiDoc.py 10.2.1 both classify the indented source as literal.
        assertEquals(List.of(new Listing(".not-a-title text", Map.of())), body(" .not-a-title text"));
    }

    @Test
    void adjacentDelimitedBlocksAreNotSwallowedByParagraphs() {
        final var cases = Map.of(
                "----\ncode\n----", Code.class,
                "....\nliteral\n....", Listing.class,
                "++++\n<b>pass</b>\n++++", PassthroughBlock.class,
                "--\nopen\n--", OpenBlock.class,
                "|===\n|cell\n|===", Table.class);
        cases.forEach((source, type) -> {
            final var elements = body("anchor:here[] text\n" + source);
            assertEquals(2, elements.size(), source);
            assertTrue(text(elements.get(0)).contains("text"), source);
            assertTrue(type.isInstance(elements.get(1)), elements.toString());
        });
    }

    @Test
    void underscoreRuleAlwaysMakesProgress() {
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
            final var elements = body("___\n\nnext");
            assertInstanceOf(HorizontalRule.class, elements.get(0));
            assertEquals("next", text(elements.get(1)));
        });
    }

    @Test
    void metadataStaysAttachedAcrossMarkdownHeadingTranslation() {
        final var section = assertInstanceOf(Section.class, body("[#heading]\n## Heading\n\nbody").get(0));
        assertEquals("heading", section.options().get("id"));
        assertEquals("Heading", text(section.title()));
    }

    @Test
    void broadDefaultAndRubyNativeProfileAreExplicit() {
        assertInstanceOf(Section.class, body("## Heading").get(0));
        final var asciidoc = new Parser(new Parser.Configuration().setSyntaxProfile(Parser.SyntaxProfile.ASCIIDOCTOR));
        // Native Markdown forms are accepted by Ruby Asciidoctor 2.0.26, too.
        assertInstanceOf(Section.class, asciidoc.parseBody("## Heading", context).children().get(0));
        assertInstanceOf(Section.class, asciidoc.parseBody("== Heading", context).children().get(0));
        assertInstanceOf(HorizontalRule.class, asciidoc.parseBody("___", context).children().get(0));
        final var pipeTable = "| a |\n|---|\n| b |";
        assertInstanceOf(Table.class, body(pipeTable).get(0));
        assertTrue(!(asciidoc.parseBody(pipeTable, context).children().get(0) instanceof Table));
    }

    @Test
    void rubyNativeProfileDoesNotEnableAdditionalInlineExtensions() {
        final var asciidoc = new Parser(new Parser.Configuration().setSyntaxProfile(Parser.SyntaxProfile.ASCIIDOCTOR));
        final var source = "~~gone~~ $math$ ![alt](image.png) [label](https://example.test)";
        assertEquals(source, text(asciidoc.parseBody(source, context).children().get(0)));
    }

    @Test
    void tableReaderFiltersCommentsBeforeVerbatimCellGrammar() {
        // Ruby Asciidoctor 2.0.26 filters physical table comments even in literal/AsciiDoc cells.
        final var literal = assertInstanceOf(Table.class, body("[cols=\"1l\"]\n|===\n|line\n// keep literal\n|===").get(0));
        assertEquals("line", assertInstanceOf(Listing.class, literal.elements().get(0).get(0)).value());
        final var nested = assertInstanceOf(Table.class, body("[cols=\"1a\"]\n|===\n|----\n// keep source\n----\n|===").get(0));
        assertEquals("", assertInstanceOf(Code.class, nested.elements().get(0).get(0)).value());
    }

    @Test
    void oneFacadeHasIndependentConcurrentDocumentAndTableState() throws Exception {
        final var pool = Executors.newFixedThreadPool(4);
        try {
            final var jobs = new ArrayList<Callable<String>>();
            for (int i = 0; i < 32; i++) {
                final int id = i;
                jobs.add(() -> {
                    final var elements = body(":name: item-" + id + "\n\n[cols=\"1a\"]\n|===\n|{name}\n|===");
                    final var table = assertInstanceOf(Table.class, elements.get(0));
                    return text(table.elements().get(0).get(0));
                });
            }
            final var results = pool.invokeAll(jobs);
            for (int i = 0; i < results.size(); i++) {
                assertEquals("item-" + i, results.get(i).get());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void metadataCommentDetachesContinuationAndKeepsVerbatimPlus() {
        for (int blanks = 0; blanks <= 2; blanks++) {
            // Same-input captures from both references detach the code and the sibling list.
            // Ruby drops pending metadata at the comment for 0/1 blanks, but two blanks
            // already ended the continuation, so the standalone code retains its metadata.
            // Python retains the title in all three cases; this is the Ruby-native policy.
            assertEquals(List.of(
                            new UnOrderedList(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                            new Code("// source comment\n+\n", blanks == 2 ? Map.of("title", "attached", "language", "java") : Map.of(), false, List.of()),
                            new UnOrderedList(List.of(new Text(List.of(), "sibling", Map.of())), Map.of())),
                    body("* item\n+\n" + "\n".repeat(blanks) +
                            ".attached\n// comment\n[source,java]\n----\n// source comment\n+\n----\n* sibling"));
        }
    }

    @Test
    void automaticSourceCalloutsAndListNumbersAreScopedToOneBlock() {
        final var source = "[source,java]\n----\na <.>\nb <.>\n----\n<.> first\n<.> second";
        for (int i = 0; i < 2; i++) {
            final var code = assertInstanceOf(Code.class, body(source).get(0));
            assertEquals("a\nb\n", code.value());
            assertEquals(List.of(1, 2), code.callOuts().stream().map(callout -> callout.number()).toList());
            assertEquals("first", text(code.callOuts().get(0).text()));
            assertEquals("second", text(code.callOuts().get(1).text()));
        }
    }

    @Test
    void failedParseDoesNotLeavePendingOptionsInFacade() {
        try {
            body("[source,java,role=bad]\n----\na <1>\n----\n<2> mismatch");
        } catch (final IllegalArgumentException expected) {
            // Recovery is a new parse, not a reset of shared mutable component state.
        }
        final var clean = assertInstanceOf(Text.class, body("clean").get(0));
        assertEquals(Map.of(), clean.options());
        assertEquals("clean", clean.value());
    }

    @Test
    void differentDescriptionFamiliesNestWithoutMutatingImmutableLists() {
        final var list = assertInstanceOf(DescriptionList.class, body("term:: definition\nnested;; child").get(0));
        final var parent = assertInstanceOf(Paragraph.class, list.children().values().iterator().next());
        assertEquals("definition", text(parent.children().get(0)));
        final var nested = assertInstanceOf(DescriptionList.class, parent.children().get(1));
        assertEquals("child", text(nested.children().values().iterator().next()));
    }

    @Test
    void inlineProjectionKeepsAnchorsUnstyledWhileStylingOrdinaryText() {
        final var parsed = body("*[[kept]]keep*");
        final var paragraph = assertInstanceOf(Paragraph.class, parsed.get(0));
        final var anchor = assertInstanceOf(Text.class, paragraph.children().get(0));
        assertEquals("kept", anchor.options().get("id"));
        assertEquals(List.of(), anchor.style());
        assertEquals(List.of(Text.Style.BOLD), assertInstanceOf(Text.class, paragraph.children().get(1)).style());
    }

    private List<Element> body(final String source) {
        return parser.parseBody(source, context).children();
    }

    private String text(final Element element) {
        if (element instanceof Text value) {
            return value.value();
        }
        if (element instanceof Paragraph paragraph) {
            final var out = new StringBuilder();
            paragraph.children().forEach(child -> out.append(text(child)));
            return out.toString();
        }
        if (element instanceof Link link) {
            return text(link.label());
        }
        return element.toString();
    }
}
