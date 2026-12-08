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
package io.yupiik.asciidoc.parser.referenceblocks;

import io.yupiik.asciidoc.conformance.reference.FixtureSet;
import io.yupiik.asciidoc.conformance.structure.HtmlStructure;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.OrderedList;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.Reader;
import org.junit.jupiter.api.Test;

import java.util.IdentityHashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Parser regressions checked against Ruby Asciidoctor 2.0.26, html5-fragment-secure.
 * These assertions retain the public compact AST projection; they do not claim renderer parity.
 */
class RetainedReferenceBlocksTest {
    @Test
    void firstLogicalListTextRetainsItsCompactProjection() {
        final var list = assertInstanceOf(UnOrderedList.class, body(source("pr264-first-item")).get(0));
        assertEquals(4, list.children().size());
        assertEquals(".gitignore", assertInstanceOf(Text.class, list.children().get(0)).value());
        assertEquals("[a]b[c]", assertInstanceOf(Text.class, list.children().get(1)).value());
        final var anchored = assertInstanceOf(Paragraph.class, list.children().get(2));
        assertEquals("one", assertInstanceOf(Text.class, anchored.children().get(0)).options().get("id"));
        assertEquals("two", assertInstanceOf(Text.class, anchored.children().get(1)).options().get("id"));
        assertEquals("anchored", assertInstanceOf(Text.class, anchored.children().get(2)).value());
        assertEquals("https://example.org", assertInstanceOf(Link.class, list.children().get(3)).url());
    }

    @Test
    void anchorBelongsToLinkParagraphNotFollowingTable() {
        final var elements = body(source("pr268-anchor-table"));
        assertEquals(2, elements.size());
        // Both reference processors attach the block anchor to the paragraph, not its inline link.
        final var paragraph = assertInstanceOf(Paragraph.class, elements.get(0));
        assertEquals("anchor", paragraph.options().get("id"));
        assertEquals(1, paragraph.children().size());
        final var link = assertInstanceOf(Link.class, paragraph.children().get(0));
        assertEquals("https://example.org", link.url());
        assertEquals("Example", assertInstanceOf(Text.class, link.label()).value());
        assertFalse(link.options().containsKey("id"));
        assertInstanceOf(Table.class, elements.get(1));
        assertFalse(assertInstanceOf(Table.class, elements.get(1)).options().containsKey("id"));
    }

    @Test
    void hardBreakDoesNotDispatchTheFollowingDotAsMetadata() {
        final var elements = body(source("pr268-dot-title"));
        assertEquals(4, elements.size());
        final var paragraph = assertInstanceOf(Paragraph.class, elements.get(0));
        assertEquals("Caption", assertInstanceOf(Text.class, paragraph.children().get(0)).value());
        assertInstanceOf(LineBreak.class, paragraph.children().get(1));
        assertEquals(".not a block title", assertInstanceOf(Text.class, paragraph.children().get(2)).value());
        assertTrue(paragraph.options().isEmpty());
        assertEquals(".indented", assertInstanceOf(Listing.class, elements.get(1)).value());
        assertInstanceOf(Text.class, elements.get(2)); // substitution policy belongs to the inline parser
        assertInstanceOf(OrderedList.class, elements.get(3));
    }

    @Test
    void sourceAndIndentedLiteralCommentsRemainVerbatim() {
        final var elements = body(source("pr268-literal-comments"));
        assertEquals(2, elements.size());
        final var code = assertInstanceOf(Code.class, elements.get(0));
        assertEquals("java", code.options().get("language"));
        assertEquals("// source comment\nSystem.out.println(\"kept\");\n", code.value());
        final var literal = assertInstanceOf(Listing.class, elements.get(1));
        assertEquals("// indented comment\nliteral text", literal.value());
    }

    @Test
    void literalParagraphDedentsWithoutInlineSubstitutionOrCommentSkipping() {
        final var literal = assertInstanceOf(Listing.class, body("  // keep\n    *not bold*\n  tail\n\nafter").get(0));
        assertEquals("// keep\n  *not bold*\ntail", literal.value());
    }

    @Test
    void twoBlanksAfterContinuationDetachTableButZeroOrOneDoNot() {
        for (final var count : List.of("zero", "one", "two")) {
            final var elements = body(source("pr280-continuation-" + count));
            final var list = assertInstanceOf(UnOrderedList.class, elements.get(0));
            if ("two".equals(count)) {
                assertEquals(2, elements.size());
                assertInstanceOf(Text.class, list.children().get(0));
                assertInstanceOf(Table.class, elements.get(1));
            } else {
                assertEquals(1, elements.size());
                final var item = assertInstanceOf(Paragraph.class, list.children().get(0));
                assertInstanceOf(Table.class, item.children().get(1));
            }
        }
    }

    @Test
    void commentConsumesContinuationBeforeDelimitedBlockAndOrphansItsMetadata() {
        final var elements = body(source("pr280-comments-metadata"));
        assertEquals(3, elements.size());
        final var first = assertInstanceOf(UnOrderedList.class, elements.get(0));
        assertEquals("First", assertInstanceOf(Text.class, first.children().get(0)).value());
        final var code = assertInstanceOf(Code.class, elements.get(1));
        assertEquals("<project/>\n", code.value());
        assertTrue(code.options().isEmpty());
        final var restarted = assertInstanceOf(UnOrderedList.class, elements.get(2));
        final var nested = assertInstanceOf(Paragraph.class, restarted.children().get(0));
        assertEquals("Nested", assertInstanceOf(Text.class, nested.children().get(0)).value());
        assertEquals("Sibling", assertInstanceOf(Text.class,
                assertInstanceOf(UnOrderedList.class, nested.children().get(1)).children().get(0)).value());
    }

    @Test
    void commentsAndBlankCountsHaveContextSensitiveAttachment() {
        // Independent Ruby matrix: metadata/no metadata x line/block/no comment x zero/one/two blanks.
        for (final var metadata : List.of("", ".Title\n")) {
            for (final var comment : List.of("", "// comment\n", "////\ncomment\n////\n")) {
                for (int blanks = 0; blanks <= 2; blanks++) {
                    final var input = "* First\n+\n" + metadata + comment + "\n".repeat(blanks) + "[source,java]\n----\nx\n----";
                    final var elements = body(input);
                    final boolean attached = comment.isEmpty() && blanks < 2;
                    assertEquals(attached ? 1 : 2, elements.size(), input);
                    final Code code;
                    if (attached) {
                        final var item = assertInstanceOf(Paragraph.class,
                                assertInstanceOf(UnOrderedList.class, elements.get(0)).children().get(0));
                        code = assertInstanceOf(Code.class, item.children().get(1));
                    } else {
                        code = assertInstanceOf(Code.class, elements.get(1));
                    }
                    assertEquals(comment.isEmpty() || blanks > 0 ? "java" : null, code.options().get("language"), input);
                    assertEquals(attached && !metadata.isEmpty() ? "Title" : null, code.options().get("title"), input);
                }
            }
        }
    }

    @Test
    void commentsDoNotLoseMetadataWhenTheTargetIsANestedList() {
        for (final var comment : List.of("// comment\n", "////\ncomment\n////\n")) {
            final var list = assertInstanceOf(UnOrderedList.class, body("* parent\n+\n.Nested\n" + comment + "** child\n* sibling").get(0));
            final var parent = assertInstanceOf(Paragraph.class, list.children().get(0));
            final var nested = assertInstanceOf(UnOrderedList.class, parent.children().get(1));
            assertEquals("Nested", nested.options().get("title"));
            assertEquals(2, list.children().size());
        }
    }

    @Test
    void detachedBlockAndRestartedListKeepPhysicalSourceAndCallbackIdentity() {
        final var reported = new IdentityHashMap<Element, SourceSpan>();
        final var reader = new Reader(source("pr280-comments-metadata").lines().toList(), null, reported::put);
        final var elements = new Parser().parseBody(reader, null).children();
        final var code = elements.get(1);
        assertSame(code, reported.keySet().stream().filter(element -> element == code).findFirst().orElseThrow());
        assertEquals(6, reported.get(code).startLine());
        assertEquals(8, reported.get(code).endLine());
        assertEquals("----\n<project/>\n----", reported.get(code).source());
        assertEquals(9, reported.get(elements.get(2)).startLine());
    }

    @Test
    void ordinaryWrappedTextRetainsTheRubyPhysicalLineFeed() {
        // Ruby 2.0.26 preserves this soft boundary in both paragraph source and HTML.
        final var elements = body(source("pr268-comments"));
        assertEquals(2, elements.size());
        assertEquals("Visible", assertInstanceOf(Text.class, elements.get(0)).value());
        assertEquals("///\nAfter triple slash", assertInstanceOf(Text.class, elements.get(1)).value());
    }

    @Test
    void parserResolvedFixturesReallyMatchTheUnmodifiedRetainedHtmlContract() {
        for (final var id : List.of("pr268-literal-comments", "pr280-continuation-zero", "pr280-continuation-one", "pr280-continuation-two")) {
            final var fixture = FixtureSet.load("conformance/reference").stream().filter(it -> id.equals(it.id())).findFirst().orElseThrow();
            fixture.verifyIntegrity();
            final var comparison = HtmlStructure.compare(fixture.expected(), fixture.candidate());
            assertEquals(HtmlStructure.Status.MATCH, comparison.status(), id + ": " + comparison.detail());
        }
    }

    private String source(final String id) {
        return FixtureSet.resource("conformance/reference/" + id + ".adoc");
    }

    private List<Element> body(final String source) {
        return new Parser().parseBody(new Reader(source.lines().toList()), null).children();
    }
}
