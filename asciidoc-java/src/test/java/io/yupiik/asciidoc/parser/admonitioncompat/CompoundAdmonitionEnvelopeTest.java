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
package io.yupiik.asciidoc.parser.admonitioncompat;

import io.yupiik.asciidoc.conformance.reference.FixtureSet;
import io.yupiik.asciidoc.conformance.structure.HtmlStructure;
import io.yupiik.asciidoc.model.Admonition;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.OpenBlock;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Content boundaries observed in Ruby 2.0.26 and pinned AsciiDoc.py 10.2.1 (not their differing inline tags). */
class CompoundAdmonitionEnvelopeTest {
    private static final Pattern TIP = Pattern.compile("<div class=\"admonitionblock tip\">.*?</table>\\s*</div>", Pattern.DOTALL);

    @Test
    void fusionGraalvmTipsUseTheUnchangedStructuralComparisonAndGolden() {
        final var fixture = FixtureSet.all().stream().filter(it -> "fusion-graalvm".equals(it.id())).findFirst().orElseThrow();
        fixture.verifyIntegrity();
        // Full-document physical LF versus compact AST spaces is a separate, unchanged gap.
        // Compare all three complete admonitions without changing the golden or comparator.
        final var expected = TIP.matcher(fixture.expected()).results().map(it -> it.group()).toList();
        final var actual = TIP.matcher(fixture.candidate()).results().map(it -> it.group()).toList();
        assertEquals(3, expected.size());
        assertEquals(expected.size(), actual.size());
        for (int i = 0; i < expected.size(); i++) {
            assertStructure(expected.get(i), actual.get(i));
        }
    }

    @Test
    void exactFusionTipsPreserveTheInlineAndCompoundContentModels() {
        final var lines = FixtureSet.resource("corpus/fusion/fusion-graalvm.adoc").lines().toList();
        final var inline = String.join("\n", lines.subList(62, 63));
        final var simple = render(inline);
        assertTrue(simple.contains("<td class=\"content\">\nthe exact <code>arthur-maven-plugin</code>"), simple);
        assertFalse(simple.contains("class=\"paragraph\""), simple);
        final var compound = render(String.join("\n", lines.subList(76, 86)));
        assertTrue(compound.contains("<p>if you are a purist,"), compound);
        assertTrue(compound.contains("avoid warnings:</p>\n </div>\n <div class=\"listingblock\">"), compound);
        assertTrue(compound.contains("&lt;enableAllSecurityServices&gt;false&lt;/enableAllSecurityServices&gt;"), compound);
        assertTrue(compound.contains("&lt;allowIncompleteClasspath&gt;false&lt;/allowIncompleteClasspath&gt;"), compound);
    }

    @Test
    void inlineAndDelimitedMixedParagraphsMustNotHaveTheSameProjection() {
        assertStructure(admonition("tip", "See <code>code</code> now."), render("TIP: See `code` now."));
        for (final var delimiter : List.of("--", "====")) {
            assertStructure(admonition("tip", paragraph("See <code>code</code> now.")),
                    render("[TIP]\n" + delimiter + "\nSee `code` now.\n" + delimiter));
        }
    }

    @Test
    void simpleSingleInlineChildrenAndMetadataKeepTheirOwners() {
        for (final var source : Map.of("`code`", "<code>code</code>",
                "https://example.org[Example]", "<a href=\"https://example.org\">Example</a>").entrySet()) {
            assertStructure(admonition("tip", source.getValue()), render("TIP: " + source.getKey()));
        }
        final var document = parse(".Title\n[id=tip,role=important]\nTIP: See `code` now.\n\nAfter.");
        final var simple = assertInstanceOf(Admonition.class, document.body().children().get(0));
        assertEquals("simple", simple.options().get("content-model"));
        assertEquals("Title", simple.options().get("title"));
        assertEquals("tip", simple.options().get("id"));
        assertEquals("important", simple.options().get("role"));
        final var renderer = renderer();
        renderer.visit(document);
        assertTrue(renderer.result().contains("id=\"tip\" class=\"admonitionblock tip important\""), renderer.result());
        assertFalse(renderer.result().contains("content-model"), renderer.result());
    }

    @Test
    void explicitCompactProjectionIsStillAvailable() {
        for (final var delimiter : List.of("--", "====")) {
            final var element = parse(":keep-paragraphs: false\n\n[TIP]\n" + delimiter + "\nFirst paragraph.\n" + delimiter).body().children().get(0);
            final var content = element instanceof OpenBlock open ? open.children().get(0) : assertInstanceOf(Admonition.class, element).content();
            assertInstanceOf(Text.class, content);
        }
    }

    @Test
    void compoundOneTwoAndListingParagraphsHaveIndependentEnvelopes() {
        for (final var delimiter : List.of("--", "====")) {
            for (final var body : List.of("First paragraph.", "First paragraph.\n\nSecond paragraph.",
                    "First paragraph.\n\n[source,xml]\n----\n<value/>\n----")) {
                final var expected = paragraph("First paragraph.") + (body.contains("Second") ? paragraph("Second paragraph.") :
                        body.contains("[source") ? "<div class=\"listingblock\"><div class=\"content\"><pre class=\"highlight\"><code class=\"language-xml\" data-lang=\"xml\">&lt;value/&gt;</code></pre></div></div>" : "");
                assertStructure(admonition("tip", expected), render("[TIP]\n" + delimiter + "\n" + body + "\n" + delimiter));
            }
        }
    }

    @Test
    void simpleContextDoesNotLeakToTheFollowingParagraphOrNextDocument() {
        final var renderer = renderer();
        renderer.visit(parse("TIP: See `code` now.\n\nAfter."));
        assertStructure(admonition("tip", "See <code>code</code> now.") + paragraph("After."), renderer.result());
        final var next = render("[TIP]\n--\nAfter.\n--");
        assertStructure(admonition("tip", paragraph("After.")), next);
        assertFalse(next.contains("content-model"));
        assertFalse(renderer.result().contains("content-model"));
    }

    @Test
    void manualAstParagraphAndAdmonitionVisitorContractsAreUnchanged() {
        final var content = new Paragraph(List.of(new Text(List.of(), "First paragraph.", Map.of())), Map.of());
        final var admonition = new Admonition(Admonition.Level.TIP, content, Map.of());
        final var renderer = renderer();
        renderer.visitElement(admonition);
        assertStructure(admonition("tip", paragraph("First paragraph.")), renderer.result());
        assertEquals(Map.of(), admonition.options());
        assertSame(content, admonition.content());
    }

    @Test
    void sourceCallbackKeepsTheActualReturnedCompoundParagraphs() {
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var reader = new Reader(List.of("[TIP]", "--", "First paragraph.", "", "Second paragraph.", "--"), null, spans::put);
        final var body = new Parser().parseBody(reader, null, new HashMap<>());
        final var block = assertInstanceOf(OpenBlock.class, body.children().get(0));
        assertNotNull(spans.get(block));
        assertEquals(2, block.children().size());
        for (final var child : block.children()) {
            assertInstanceOf(Paragraph.class, child);
            assertNotNull(spans.get(child));
        }
        final var renderer = renderer();
        renderer.visitElement(block);
        assertStructure(admonition("tip", paragraph("First paragraph.") + paragraph("Second paragraph.")), renderer.result());
    }

    @Test
    void sourceCallbackAndVisitAdmonitionReceiveTheSameSimpleElement() {
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var body = new Parser().parseBody(new Reader(List.of("TIP: See `code` now.", "", "After."), null, spans::put), null, new HashMap<>());
        final var simple = assertInstanceOf(Admonition.class, body.children().get(0));
        assertNotNull(spans.get(simple));
        final var visited = new ArrayList<Admonition>();
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true"))) {
            @Override
            public void visitAdmonition(final Admonition element) {
                visited.add(element);
                super.visitAdmonition(element);
            }
        };
        body.children().forEach(renderer::visitElement);
        assertSame(simple, visited.get(0));
        assertStructure(admonition("tip", "See <code>code</code> now.") + paragraph("After."), renderer.result());
    }

    @Test
    void conditionalNoteAndExampleOpenQuoteAndAsciiDocCellCompose() {
        final var paragraphs = paragraph("First paragraph.") + paragraph("Second paragraph.");
        final var body = "First paragraph.\n\nSecond paragraph.";
        assertStructure(admonition("note", paragraphs), render(":enabled:\n\n[NOTE]\n====\nifdef::enabled[]\n" + body + "\nendif::[]\n===="));
        assertStructure("<div class=\"exampleblock\"><div class=\"content\">" + paragraphs + "</div></div>", render("====\n" + body + "\n===="));
        assertStructure("<div class=\"openblock\"><div class=\"content\">" + paragraphs + "</div></div>", render("--\n" + body + "\n--"));
        final var quote = render("[quote]\n____\n" + body + "\n____");
        assertTrue(quote.contains("<p>First paragraph.</p>"), quote);
        assertTrue(quote.contains("<p>Second paragraph.</p>"), quote);
        final var table = render("[cols=\"a\"]\n|===\n|\n[NOTE]\n--\n" + body + "\n--\n|===");
        assertTrue(table.contains("<p>First paragraph.</p>"), table);
        assertTrue(table.contains("<p>Second paragraph.</p>"), table);
        assertFalse(table.contains("content-model"), table);
    }

    private Document parse(final String source) {
        return new Parser().parse(source, new Parser.ParserContext(null));
    }

    private String render(final String source) {
        final var renderer = renderer();
        renderer.visit(parse(source));
        return renderer.result();
    }

    private AsciidoctorLikeHtmlRenderer renderer() {
        return new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
    }

    private String paragraph(final String content) {
        return "<div class=\"paragraph\"><p>" + content + "</p></div>";
    }

    private String admonition(final String level, final String content) {
        return "<div class=\"admonitionblock " + level + "\"><table><tr><td class=\"icon\"><div class=\"title\">" +
                Character.toUpperCase(level.charAt(0)) + level.substring(1) + "</div></td><td class=\"content\">\n" + content + "\n</td></tr></table></div>";
    }

    private void assertStructure(final String expected, final String actual) {
        final var comparison = HtmlStructure.compare(expected, actual);
        assertEquals(HtmlStructure.Status.MATCH, comparison.status(), comparison.detail() + "\n" + actual);
    }
}
