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
package io.yupiik.asciidoc.parser.styledleaf;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Same-source Ruby 2.0.26 captures: styled-verbatim-leaves/inputs; Python differences are retained, not parity. */
class StyledVerbatimLeafTest {
    private Document parse(final String source) {
        return new Parser().parse(source, new Parser.ParserContext(null));
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(
                new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    @Test
    void exact042SourceProperties() {
        final var document = parse("[source,properties]\na=b");
        assertEquals(List.of(new Code("a=b\n", Map.of("language", "properties"), false, List.of())), document.body().children());
        final var rendered = html(document);
        assertTrue(rendered.contains("class=\"listingblock\""), rendered);
        assertTrue(rendered.contains("language-properties"), rendered);
        assertTrue(rendered.contains("a=b"), rendered);
    }

    @Test
    void exact042Literal() {
        final var document = parse("[literal]\ntext");
        assertEquals(List.of(new Listing("text", Map.of("", "literal"))), document.body().children());
        assertTrue(html(document).contains("class=\"literalblock\""));
    }

    @Test
    void exact099SourceOpen() {
        final var document = parse("[source,properties]\n--\n# comment\na=b\n--");
        assertEquals(List.of(new Code("# comment\na=b\n", Map.of("language", "properties"), false, List.of())), document.body().children());
        assertTrue(html(document).contains("# comment\na=b"));
    }

    @Test
    void optionalLanguageAndListingKeepRawContentModels() {
        final var source = assertInstanceOf(Code.class, parse("[source]\n*raw* {name}").body().children().get(0));
        assertEquals("*raw* {name}\n", source.value());
        assertEquals(Map.of("", "source"), source.options());
        final var listing = assertInstanceOf(Code.class, parse("[listing]\n*raw* {name}").body().children().get(0));
        assertEquals("*raw* {name}\n", listing.value());
        assertEquals(Map.of("", "listing"), listing.options());
        assertFalse(listing.inline());
    }

    @Test
    void rawLiteralParagraphDoesNotReclassifyItsLines() {
        final var document = parse("[literal]\ntext\n// retained\n:leaked: yes\n.Title\n[role=raw]\n== raw\n\n:after: real\n\n{after}");
        assertEquals(2, document.body().children().size());
        assertEquals(new Listing("text\n// retained\n:leaked: yes\n.Title\n[role=raw]\n== raw", Map.of("", "literal")),
                document.body().children().get(0));
        assertEquals("real", text(document.body().children().get(1)));
    }

    @Test
    void rawSourceParagraphPreservesMetadataAndDoesNotMutatePreprocessorScope() {
        final var source = "= Document\n:lang: properties\n:name: outer\n:target: raw\n\n.Config {name}\n[source.special,{lang}]\na={name}\n:target: poison\n:leaked: yes\n// retained\nifdef::leaked[]\nWRONG\nendif::[]\nifdef::target[]\nactive\nendif::[]\n.Title\n[role=raw]\n== raw\n\nifdef::leaked[]\nWRONG\nendif::[]\n\n:target: after\n\ninclude::{target}.adoc[]";
        final var requests = new ArrayList<String>();
        final var document = new Parser().parse(source, new Parser.ParserContext((ref, encoding) -> {
            requests.add(ref);
            return Optional.of(List.of("AFTER"));
        }));
        assertEquals(List.of("after.adoc"), requests);
        assertEquals(2, document.body().children().size());
        final var code = assertInstanceOf(Code.class, document.body().children().get(0));
        assertEquals("a={name}\n:target: poison\n:leaked: yes\n// retained\nactive\n.Title\n[role=raw]\n== raw\n", code.value());
        assertEquals(Map.of("language", "properties", "title", "Config outer", "role", "special"), code.options());
        assertEquals("AFTER", text(document.body().children().get(1)));
        assertFalse(html(document).contains("WRONG"));
    }

    @Test
    void sourceOpenRetainsCommentsBlankLinesAndApparentAttributes() {
        final var source = "= Document\n:name: outer\n\n.Config\n[source,properties,role=special]\n--\n// retained\n:leaked: yes\n\n# comment\na={name}\n--\n\nifdef::leaked[]\nWRONG\nendif::[]\n\n:name: after\n\n{name}";
        final var document = parse(source);
        assertEquals(2, document.body().children().size());
        final var code = assertInstanceOf(Code.class, document.body().children().get(0));
        assertEquals("// retained\n:leaked: yes\n\n# comment\na={name}\n", code.value());
        assertEquals(Map.of("language", "properties", "role", "special", "title", "Config"), code.options());
        assertEquals("after", text(document.body().children().get(1)));
    }

    @Test
    void includeAndConditionalProcessingRemainsActiveInsideRawLeaves() {
        for (final boolean open : List.of(false, true)) {
            final var source = open ?
                    ":target: raw\n\n[source,properties]\n--\ninclude::{target}.adoc[]\n\nifdef::target[]\nactive\nendif::[]\n--\n\nifdef::leaked[]\nWRONG\nendif::[]\n\n:target: after\n\ninclude::{target}.adoc[]" :
                    ":target: raw\n\n[source,properties]\nseed\ninclude::{target}.adoc[]\n\nifdef::leaked[]\nWRONG\nendif::[]\n\n:target: after\n\ninclude::{target}.adoc[]";
            final var requests = new ArrayList<String>();
            final var document = new Parser().parse(source, new Parser.ParserContext((ref, encoding) -> {
                requests.add(ref);
                return Optional.of("raw.adoc".equals(ref) ? List.of(":leaked: yes", "// included comment", "a=b") : List.of("AFTER"));
            }));
            assertEquals(List.of("raw.adoc", "after.adoc"), requests);
            assertEquals(2, document.body().children().size(), document.toString());
            final var code = assertInstanceOf(Code.class, document.body().children().get(0));
            assertEquals(open ? ":leaked: yes\n// included comment\na=b\n\nactive\n" :
                    "seed\n:leaked: yes\n// included comment\na=b\n", code.value());
            assertEquals("AFTER", text(document.body().children().get(1)));
        }
    }

    @Test
    void bodyEntryPointUsesTheSamePreprocessorContentModel() {
        final var attributes = new HashMap<>(Map.of("target", "outer"));
        final var body = new Parser().parseBody(new Reader(List.of(
                "[source,properties]", "seed", ":target: poisoned", ":leaked: yes", "",
                "ifdef::leaked[]", "WRONG", "endif::[]", "", ":target: after", "", "{target}")), null, attributes);
        assertEquals(2, body.children().size());
        assertInstanceOf(Code.class, body.children().get(0));
        assertEquals("after", text(body.children().get(1)));
        assertEquals("after", attributes.get("target"));
        assertFalse(attributes.containsKey("leaked"));
    }

    @Test
    void sourceParagraphAndOpenShareTheExistingCalloutContract() {
        for (final boolean open : List.of(false, true)) {
            final var document = parse(open ? "[source,properties]\n--\na=b # <1>\n--\n<1> explanation" :
                    "[source,properties]\na=b # <1>\n\n<1> explanation");
            assertEquals(1, document.body().children().size());
            final var code = assertInstanceOf(Code.class, document.body().children().get(0));
            assertFalse(code.value().contains("<1>"));
            assertEquals(1, code.callOuts().size());
            assertEquals(1, code.callOuts().get(0).number());
            assertEquals("explanation", text(code.callOuts().get(0).text()));
            assertTrue(html(document).contains("colist"));
        }
    }

    @Test
    void rawAssignmentsAndUnsetsCannotChangeLaterConditionsOrIncludeTargets() {
        for (final var kind : List.of("source-paragraph", "literal-paragraph", "source-open")) {
            final boolean open = kind.equals("source-open");
            final var source = (open ? "= Document\n" : "") + ":target: outer\n:enabled:\n\n" +
                    (kind.equals("literal-paragraph") ? "[literal]\n" : "[source,properties]\n") + (open ? "--\n" : "") +
                    "seed\n:target: poison\n:leaked: yes\n:enabled!:\n" + (open ? "--\n" : "") +
                    "\nifdef::enabled[]\nENABLED\nendif::[]\nifndef::leaked[]\nCLEAN\nendif::[]\ninclude::{target}.adoc[]\n\n:target: after\n\ninclude::{target}.adoc[]";
            final var requests = new ArrayList<String>();
            final var document = new Parser().parse(source, new Parser.ParserContext((ref, encoding) -> {
                requests.add(ref);
                return Optional.of(List.of(ref.equals("outer.adoc") ? "OUTER" : "AFTER"));
            }));
            assertEquals(List.of("outer.adoc", "after.adoc"), requests);
            assertEquals(3, document.body().children().size());
            assertEquals("ENABLED\nCLEAN\nOUTER", text(document.body().children().get(1)));
            assertEquals("AFTER", text(document.body().children().get(2)));
        }
    }

    @Test
    void explicitSubstitutionsStillApplyToRawSourceContent() {
        final var code = assertInstanceOf(Code.class, parse(":name: expanded\n\n[source,properties,subs=\"verbatim,attributes\"]\na={name}")
                .body().children().get(0));
        assertEquals("a=expanded\n", code.value());
    }

    @Test
    void literalStyleSelectsLiteralContentRatherThanListing() {
        for (final var source : List.of("[literal]\n----\n*raw*\n----", "[literal]\n--\ntext\n\n:leaked: yes\n--\n\nifdef::leaked[]\nWRONG\nendif::[]")) {
            final var document = parse(source);
            assertEquals(1, document.body().children().size());
            assertInstanceOf(Listing.class, document.body().children().get(0));
            assertTrue(html(document).contains("literalblock"));
        }
    }

    @Test
    void sourceCallbacksReportTheLeafNotSyntheticChildren() {
        final var spans = new ArrayList<SourceSpan>();
        final var document = new Parser().parse(Path.of("leaf.adoc"), List.of("[source,properties]", "--", "# comment", "a=b", "--"),
                new Parser.ParserContext(null, (element, span) -> spans.add(span)));
        assertInstanceOf(Code.class, document.body().children().get(0));
        assertEquals(1, spans.size());
        assertEquals(2, spans.get(0).startLine());
        assertEquals(5, spans.get(0).endLine());
    }

    @Test
    void escapedPreprocessorDirectivesRemainRawTextWithoutTheirEscape() {
        final var code = assertInstanceOf(Code.class, parse("[source]\nseed\n\\ifdef::missing[]\n\\include::missing.adoc[]")
                .body().children().get(0));
        assertEquals("seed\nifdef::missing[]\ninclude::missing.adoc[]\n", code.value());
    }

    @Test
    void indentedRawLinesAndNestedFenceLookingLinesAreNotFoldedOrParsed() {
        for (final var style : List.of("[source,java]", "[source]", "[listing]", "[literal]")) {
            final var children = new Parser().parseBody(new Reader(List.of(style, " * one", " * two")), null).children();
            assertEquals(1, children.size());
            assertEquals("[literal]".equals(style) ? " * one\n * two" : " * one\n * two\n",
                    children.get(0) instanceof Code code ? code.value() : assertInstanceOf(Listing.class, children.get(0)).value());
        }
        for (final var fence : List.of("____", "====", "****")) {
            final var code = assertInstanceOf(Code.class, parse("[listing]\n--\n" + fence + "\n * one\n" + fence + "\n--")
                    .body().children().get(0));
            assertEquals(fence + "\n * one\n" + fence + "\n", code.value());
        }
        assertEquals(" * one\n", assertInstanceOf(Code.class, parse(":s: source\n\n[{s},java]\n * one")
                .body().children().get(0)).value());
        final var after = parse("[literal]\n * one\n\n * two").body().children();
        assertInstanceOf(Listing.class, after.get(0));
        assertInstanceOf(UnOrderedList.class, after.get(1));
    }

    private String text(final Element element) {
        if (element instanceof Text text) {
            return text.value();
        }
        if (element instanceof Paragraph paragraph && paragraph.children().size() == 1) {
            return text(paragraph.children().get(0));
        }
        throw new AssertionError(element);
    }
}
