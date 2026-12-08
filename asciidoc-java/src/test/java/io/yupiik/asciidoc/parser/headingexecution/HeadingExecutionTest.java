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
package io.yupiik.asciidoc.parser.headingexecution;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.ConditionalBlock;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.FloatingTitle;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Finite execution contracts independently captured with Asciidoctor 2.0.26; native serializer whitespace. */
class HeadingExecutionTest {
    private static final String COUNTERS = ":toc:\n\n== Item {counter:step}\n\nbody {counter:step}\n\n== Item {counter:step}\n\nlast {counter:step}";
    private static final String NOTES = ":toc:\n\n== Heading footnote:[Title note.]\n\nBody footnote:[Body note.]";
    private static final String COUNTER_HTML = """
             <div id="toc" class="toc">
              <div id="toctitle">Table of Contents</div>
             <ul class="sectlevel1">
             <li><a href="#_item_1">Item 1</a>
             </li>
             <li><a href="#_item_2">Item 2</a>
             </li>
             </ul>
             </div>
             <div class="sect1">
              <h2 id="_item_1">Item 1</h2>
             <div class="sectionbody">
             <div class="paragraph">
             <p>body 1</p>
             </div>
             </div>
             </div>
             <div class="sect1">
              <h2 id="_item_2">Item 2</h2>
             <div class="sectionbody">
             <div class="paragraph">
             <p>last 2</p>
             </div>
             </div>
             </div>
            """;
    private static final String NOTE_HTML = """
             <div id="toc" class="toc">
              <div id="toctitle">Table of Contents</div>
             <ul class="sectlevel1">
             <li><a href="#_heading_1">Heading  <sup class="footnote">[1]</sup></a>
             </li>
             </ul>
             </div>
             <div class="sect1">
              <h2 id="_heading_1">Heading  <sup class="footnote">[<a id="_footnoteref_1" class="footnote" href="#_footnotedef_1" title="View footnote.">1</a>]</sup>
            </h2>
             <div class="sectionbody">
             <div class="paragraph">
             <p>Body  <sup class="footnote">[<a id="_footnoteref_1" class="footnote" href="#_footnotedef_1" title="View footnote.">1</a>]</sup>
            </p>
             </div>
             </div>
             </div>
             <div id="footnotes">
              <hr>
              <div class="footnote" id="_footnotedef_1">
               <a href="#_footnoteref_1">1</a>. Title note.
              </div>
              <div class="footnote" id="_footnotedef_1">
               <a href="#_footnoteref_1">1</a>. Body note.
              </div>
             </div>
            """;

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void exactCountersAndWholeHtml(final Parser.SyntaxProfile profile) {
        final var document = parse(COUNTERS, profile);
        assertEquals(COUNTER_HTML, html(document));
        assertEquals(COUNTER_HTML, html(document));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void exactHeadingAndBodyNoteDefinitionsAfterBody(final Parser.SyntaxProfile profile) {
        assertEquals(NOTE_HTML, html(parse(NOTES, profile)));
    }

    @Test
    void sameAstFreshAndDocumentedRendererReuseDoNotRetainExecution() {
        for (final var source : List.of(COUNTERS, NOTES)) {
            final var document = parse(source, Parser.SyntaxProfile.ASCIIDOCTOR);
            final var before = document.toString();
            final var renderer = renderer();
            renderer.visit(document);
            final var first = renderer.result();
            renderer.visit(document);
            assertEquals(first + first, renderer.result());
            assertEquals(first, html(document));
            assertEquals(before, document.toString());
        }
    }

    @Test
    void manualCountersUseTheActualSharedTitleExecutorAndSeparateBodyDomain() {
        final var first = new Section(2, inline(text("Item "), counter()),
                List.of(inline(text("body "), counter())), Map.of());
        final var second = new Section(2, inline(text("Item "), counter()),
                List.of(inline(text("last "), counter())), Map.of());
        assertEquals(COUNTER_HTML, html(document(first, second)));
    }

    @Test
    void retainedRichManualAttributeIsExecutedOnceAndAllIndexReadsArePure() {
        final var calls = new AtomicInteger();
        final var title = new Attribute("label", value -> {
            calls.incrementAndGet();
            return List.of(new Text(List.of(Text.Style.BOLD), value, Map.of()), text(" "),
                    new Macro("footnote", "", Map.of("", "Title note."), true));
        });
        final var section = new Section(2, title, List.of(), Map.of());
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "label", "Resolved"))) {
            @Override
            public ConditionalBlock.Context context() {
                // Custom attribute contexts must not hide the state's retained-heading lookup.
                return key -> "label".equals(key) ? "Resolved" : super.context().attribute(key);
            }
        };
        renderer.visit(document(section));
        assertEquals(1, calls.get());
        final var out = renderer.result();
        assertTrue(out.contains("id=\"_resolved_1\""), out);
        assertTrue(out.contains("<strong>Resolved</strong>"), out);
        assertTrue(out.contains(". Title note."), out);
        assertEquals(1, calls.get());

        final var standard = renderer();
        standard.visit(new Document(parse(":label: Resolved\n:toc:\n\n", Parser.SyntaxProfile.ASCIIDOCTOR).header(),
                new Body(List.of(section))));
        final var context = assertInstanceOf(VisitorSibling.HeadingContext.class, standard.context());
        final var resolved = context.resolvedHeading(title);
        assertFalse(resolved instanceof Attribute);
        final var sibling = new VisitorSibling();
        for (int i = 0; i < 10; i++) {
            assertSame(resolved, context.resolvedHeading(title));
            assertEquals("_resolved_1", sibling.generatedId(title, context));
            assertEquals("Resolved [1]", sibling.titleText(title, context));
        }
        assertEquals(2, calls.get());
        standard.result();
    }

    @Test
    void distinctEqualCounterRecordsAreRetainedByIdentity() {
        final var first = counter();
        final var second = new Attribute(first.attribute(), first.evaluator());
        assertEquals(first, second);
        final var renderer = renderer();
        renderer.visit(document(new Section(2, first, List.of(), Map.of()),
                new Section(2, second, List.of(), Map.of())));
        final var context = assertInstanceOf(VisitorSibling.HeadingContext.class, renderer.context());
        final var sibling = new VisitorSibling();
        assertEquals("1", sibling.titleText(first, context));
        assertEquals("2", sibling.titleText(second, context));
        final var out = renderer.result();
        assertTrue(out.contains("<h2 id=\"_1\">1</h2>"), out);
        assertTrue(out.contains("<h2 id=\"_2\">2</h2>"), out);
    }

    @Test
    void sourceOrderIncludesFloatingTitlesAndOnlyVisibleBranches() {
        final var hidden = new ConditionalBlock(ctx -> false, List.of(new Section(2,
                new Attribute("boom", value -> { throw new AssertionError("hidden heading executed"); }), List.of(), Map.of())), Map.of());
        final var visible = new ConditionalBlock(ctx -> true, List.of(new Section(2,
                inline(text("Item "), counter()), List.of(), Map.of())), Map.of());
        final var out = html(document(hidden, visible,
                new FloatingTitle(3, inline(text("Float "), counter()), Map.of()),
                new Section(2, inline(text("Item "), counter()), List.of(), Map.of())));
        assertTrue(out.contains("<h2 id=\"_item_1\">Item 1</h2>"), out);
        assertTrue(out.contains("id=\"_float_2\">Float 2</h3>"), out);
        assertTrue(out.contains("<h2 id=\"_item_3\">Item 3</h2>"), out);
        assertFalse(out.contains("boom"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void explicitIdAndSourceSectidsUnsetAreNotOverriddenByDefaults(final Parser.SyntaxProfile profile) {
        final var document = new Parser(new Parser.Configuration().setSyntaxProfile(profile)
                .setGlobalAttributes(Map.of("sectids", "", "step", "0")))
                .parse(":sectids!:\n\n== Item {counter:step}\n\n[#chosen]\n== Item {counter:step}", new Parser.ParserContext(null));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "sectids", "", "step", "0")));
        renderer.visit(document);
        final var out = renderer.result();
        assertTrue(out.contains("<h2>Item 1</h2>"), out);
        assertTrue(out.contains("<h2 id=\"chosen\">Item 2</h2>"), out);
        assertFalse(out.contains("id=\"_item"), out);
    }

    @Test
    void nestedCellRenderersReuseTheHeadingSessionRatherThanResetIt() {
        final var inner = new Section(2, inline(text("Inner "), counter()), List.of(), Map.of());
        final var table = new Table(List.of(List.of(new Paragraph(List.of(inner), Map.of("table-cell-style", "a")))), Map.of());
        final var out = html(document(new Section(2, inline(text("Outer "), counter()), List.of(table), Map.of()),
                new Section(2, inline(text("Last "), counter()), List.of(), Map.of())));
        assertTrue(out.contains(">Outer 1</h2>"), out);
        assertTrue(out.contains(">Inner 2</h2>"), out);
        assertTrue(out.contains(">Last 3</h2>"), out);
    }

    @Test
    void sourceCallbacksAndOriginalAstIdentitiesStayUnchangedByRendering() {
        final var spans = new ArrayList<SourceSpan>();
        final var elements = new ArrayList<Element>();
        final var document = new Parser().parse(COUNTERS, new Parser.ParserContext(null, (element, span) -> {
            elements.add(element);
            spans.add(span);
        }));
        final var before = document.toString();
        final var originals = List.copyOf(elements);
        final var sources = List.copyOf(spans);
        assertEquals(COUNTER_HTML, html(document));
        assertEquals(sources, spans);
        assertEquals(originals.size(), elements.size());
        for (int i = 0; i < originals.size(); i++) {
            assertSame(originals.get(i), elements.get(i));
        }
        assertEquals(before, document.toString());
    }

    @Test
    void unbalancedHashesKeepTheirNormalInlineStyleAndComposition() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var document = parse("## Section ###", profile);
            final var section = assertInstanceOf(Section.class, document.body().children().get(0));
            assertEquals(parse("Section ###", profile).body().children().get(0), section.title());
            assertTrue(html(document).contains("<h2 id=\"_section\">Section <mark>#</mark></h2>"));
            assertTrue(html(parse("## Section ##", profile)).contains("<h2 id=\"_section\">Section</h2>"));
        }
    }

    @Test
    void nestedAndProtectedOutputHooksRemainActiveWithoutTitleReplay() {
        final var visits = new AtomicInteger();
        final var notes = new AtomicInteger();
        final var tocFragments = new AtomicInteger();
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true"))) {
            @Override
            protected AsciidoctorLikeHtmlRenderer nested() {
                return new AsciidoctorLikeHtmlRenderer(configuration, sibling) {
                    @Override
                    public void visitText(final Text text) {
                        visits.incrementAndGet();
                        super.visitText(text);
                    }

                    @Override
                    protected void visitFootnote(final Macro note) {
                        notes.incrementAndGet();
                        super.visitFootnote(note);
                    }

                    @Override
                    protected void visitPassthroughInline(final Macro fragment) {
                        tocFragments.incrementAndGet();
                        super.visitPassthroughInline(fragment);
                    }
                };
            }
        };
        renderer.visit(document(new Section(2, inline(text("Heading "),
                new Macro("footnote", "", Map.of("", "Title note."), true)), List.of(), Map.of())));
        final var out = renderer.result();
        assertTrue(out.contains("id=\"_heading_1\""), out);
        assertEquals(2, visits.get()); // visible title text and the definition text, once each
        assertEquals(1, notes.get());
        assertEquals(1, tocFragments.get());
    }

    @Test
    void bodyOnlyLifecycleClearsHeadingPublicationAndRetainedValues() {
        final var document = parse(NOTES, Parser.SyntaxProfile.ASCIIDOCTOR);
        final var renderer = renderer();
        renderer.visitBody(document.body());
        final var first = renderer.result();
        renderer.visitBody(document.body());
        assertEquals(first + first, renderer.result());
        assertEquals(2, first.split("class=\"footnote\" id=\"_footnotedef_1\"", -1).length - 1);
    }

    private Document parse(final String source, final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source, new Parser.ParserContext(null));
    }

    private Document document(final Element... children) {
        return new Document(parse(":toc:\n\n", Parser.SyntaxProfile.ASCIIDOCTOR).header(), new Body(List.of(children)));
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private Paragraph inline(final Element... children) {
        return new Paragraph(List.of(children), Map.of());
    }

    private Attribute counter() {
        return new Attribute("counter:step", value -> List.of(text(value)));
    }

    private AsciidoctorLikeHtmlRenderer renderer() {
        return new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
    }

    private String html(final Document document) {
        final var renderer = renderer();
        renderer.visit(document);
        return renderer.result();
    }
}
