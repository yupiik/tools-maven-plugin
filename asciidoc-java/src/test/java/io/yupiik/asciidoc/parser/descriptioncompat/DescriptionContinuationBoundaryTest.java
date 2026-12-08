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
package io.yupiik.asciidoc.parser.descriptioncompat;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.HorizontalRule;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.block.BlockClassifier;
import io.yupiik.asciidoc.parser.block.ListParser;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Retained physical dual-reference evidence: .yca/outputs/ast-envelope-reconciliation/oracle. */
class DescriptionContinuationBoundaryTest {
    private static final String INCLUDED = "foo::\nbar\ndummy::\nsomething\n[source]\n----\ntest\n\n----\n\nother::\nend";

    @Test
    void exactCodeIncludeWithoutContinuationDetachesSourceAndFollowingDescriptionList(@TempDir final Path work) throws IOException {
        Files.writeString(work.resolve("content.properties"), INCLUDED);
        final var body = new Parser(Map.of("partialsdir", work.toString())).parseBody(
                new Reader(List.of("include::{partialsdir}/content.properties[]")), ContentResolver.of(work));
        // Includes retain a neutral Paragraph envelope; the three blocks must be its siblings,
        // never Code inside dummy or other merged into the first DescriptionList.
        assertEquals(List.of(new Paragraph(List.of(
                new DescriptionList(Map.of(text("foo"), text("bar"), text("dummy"), text("something")), Map.of()),
                new Code("test\n\n", Map.of("", "source"), false, List.of()),
                new DescriptionList(Map.of(text("other"), text("end")), Map.of())), Map.of())), body.children());
    }

    @Test
    void explicitContinuationStillAttachesSourceMetadata() {
        assertEquals(List.of(new DescriptionList(Map.of(text("dummy"), new Paragraph(List.of(
                paragraph("something"), new Code("test\n", Map.of("language", "java"), false, List.of())), Map.of())), Map.of())),
                parse("dummy:: something\n+\n[source,java]\n----\ntest\n----"));
    }

    @Test
    void emptyDescriptionCanStartWithBlockMetadata() {
        assertEquals(List.of(new DescriptionList(Map.of(text("dummy"),
                        new Code("test\n", Map.of("language", "java"), false, List.of())), Map.of())),
                parse("dummy::\n[source,java]\n----\ntest\n----"));
    }

    @Test
    void metadataInsideCommentIsNotADescriptionBoundary() {
        final var content = new ArrayList<ListParser.Content>();
        final var lines = List.of("term:: desc", "////", "[source]", "----", "hidden", "////", "tail", "", "after");
        final var reader = new Reader(lines);
        collect(reader, content);
        assertEquals(List.of(new ListParser.Content(List.of("desc", "////", "[source]", "----", "hidden", "////", "tail"),
                List.of(0, 1, 2, 3, 4, 5, 6))), content);
        assertEquals("", reader.nextLine());
        assertEquals("after", reader.nextLine());
    }

    @Test
    void consecutiveMetadataDoesNotCountAsInitialDescriptionText() {
        final var content = new ArrayList<ListParser.Content>();
        final var reader = new Reader(List.of("term::", "[#sample]", "[source,java]", "----", "test", "----", "", "after"));
        collect(reader, content);
        assertEquals(List.of(new ListParser.Content(List.of("", "[#sample]", "[source,java]", "----", "test", "----"),
                List.of(0, 1, 2, 3, 4, 5))), content);
        assertEquals("", reader.nextLine());
        assertEquals("after", reader.nextLine());
    }

    @Test
    void asciiIndentedListingLineReachesContentAdapterUnmodifiedWithPhysicalOffsets() {
        assertRawListingEnvelope("  ----");
    }

    @Test
    void rubyWideSpaceListingPolicyReachesContentAdapterWithoutPretendingPythonAgrees() {
        // Ruby keeps U+3000; Python closes here and later exits 1. This is the Ruby raw-column policy.
        assertRawListingEnvelope("----\u3000");
    }

    @Test
    void broadUnclosedLongDashRuleDoesNotInventLiteralContinuationTerms() {
        // Deliberate existing BROAD extension: Ruby instead opens an unterminated five-dash listing.
        assertEquals(List.of(new DescriptionList(Map.of(text("term"), new Paragraph(List.of(
                        paragraph("desc"), new HorizontalRule(Map.of()),
                        new Code("x\n", Map.of(), false, List.of())), Map.of())), Map.of()),
                        text("after"), new Section(2, text("S"), List.of(text("body")), Map.of())),
                parse("term:: desc\n+\n-----\n+\n----\nx\n----\n\nafter\n\n== S\n\nbody"));
    }

    @Test
    void ruleContinuationIsConsumedByCollectionRatherThanLeftForBlockDispatch() {
        final var content = new ArrayList<ListParser.Content>();
        final var reader = new Reader(List.of("term:: desc", "+", "-----", "+", "----", "x", "----", "", "after"));
        collect(reader, content);
        assertEquals(List.of(new ListParser.Content(List.of("desc", "", "-----", "", "----", "x", "----"),
                List.of(0, 1, 2, 3, 4, 5, 6))), content);
        assertEquals("", reader.nextLine());
        assertEquals("after", reader.nextLine());
    }

    private void assertRawListingEnvelope(final String inner) {
        final var content = new ArrayList<ListParser.Content>();
        final var reader = new Reader(List.of("term:: desc", "+", "----", "a", inner, "b", "----", "", "after", "", "== S", "", "body"));
        collect(reader, content);
        // This tests the public collection/adapter boundary, NOT a fabricated successfully parsed Code AST.
        // Parser.parseCodeBlock's whitespace-trimming closer is a separate, reserved-owner handoff.
        assertEquals(List.of(new ListParser.Content(List.of("desc", "", "----", "a", inner, "b", "----"),
                List.of(0, 1, 2, 3, 4, 5, 6))), content);
        assertEquals(7, reader.getLineOffset());
        assertEquals("", reader.nextLine());
        assertEquals("after", reader.nextLine());
        assertEquals("", reader.nextLine());
        assertEquals("== S", reader.nextLine());
    }

    private void collect(final Reader reader, final List<ListParser.Content> captured) {
        final var scanner = new TextScanner();
        final var sibling = new ParserSibling(Map.of(), scanner);
        final var parser = new ListParser(scanner, sibling, new OptionsParser(scanner), new BlockClassifier(scanner, sibling));
        parser.description(reader, new ListParser.Context(content -> {
            captured.add(content);
            return List.of();
        }, lines -> List.of(), term -> List.of(text(term)), element -> element, true), ":: ", Map.of());
    }

    private List<Element> parse(final String source) {
        return new Parser().parseBody(new Reader(source.lines().toList()), null).children();
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private Paragraph paragraph(final String value) {
        return new Paragraph(List.of(text(value)), Map.of());
    }
}
