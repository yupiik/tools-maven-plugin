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
package io.yupiik.asciidoc.parser.attributeconsumers;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.FloatingTitle;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.renderer.Visitor;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import io.yupiik.asciidoc.renderer.VisitorState;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.html.TocVisitor;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import io.yupiik.asciidoc.renderer.pdf.FoRenderer;
import io.yupiik.asciidoc.renderer.pdf.PdfConfiguration;
import io.yupiik.asciidoc.renderer.uri.DataResolver;
import io.yupiik.asciidoc.renderer.uri.DataUri;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class ExplicitUnsetConsumersTest {
    private static final ContentResolver EMPTY = (ref, charset) -> Optional.empty();
    private static final Parser.ParserContext CONTEXT = new Parser.ParserContext(EMPTY);
    // Independently captured with Ruby Asciidoctor 2.0.26 before these assertions were written.
    private static final String HEADINGS = "= Example\n:toc:\n:sectids!:\n:sectanchors:\n:sectlinks:\n\n== Hidden\n\n[#kept]\n== Explicit\n\n[discrete]\n=== Discrete\n\n:sectids:\n\n== Hidden\n\n== Hidden\n";
    private static final String PASS = "= Example\n:imagesdir: one\n:picture: image:icon.png[alt]\n\nBefore pass:a,m[{picture}] after\n\n:imagesdir!:\n\nBefore pass:a,m[{picture}] after\n\n:imagesdir: two\n\nBefore pass:a,m[{picture}] after\n";

    @Test
    void headerAndBodyUnsetOverrideGlobalsAndRendererFallback() {
        for (final var source : List.of(
                "= Example\n:imagesdir!:\n\nimage::first.png[]",
                "= Example\n\n:imagesdir!:\n\nimage::first.png[]")) {
            for (final var globals : List.of(Map.<String, String>of(), Map.of("imagesdir", "global"))) {
                final var document = new Parser(globals).parse(source, CONTEXT);
                assertEquals("", images(document).get(0).options().get("imagesdir"));
                assertImageTargets(document, List.of("first.png"));
            }
        }
    }

    @Test
    void temporalUnsetAndReassignOnlyAffectFollowingImages() {
        final var document = new Parser(Map.of("imagesdir", "global")).parse("= Example\n:imagesdir: one\n\nimage::first.png[]\n\n:imagesdir!:\n\nInline image:second.png[].\n\n:imagesdir: two\n\nimage::third.png[]", CONTEXT);
        assertEquals(List.of("one", "", "two"), images(document).stream().map(it -> it.options().get("imagesdir")).toList());
        assertImageTargets(document, List.of("one/first.png", "second.png", "two/third.png"));
    }

    @Test
    void nestedIncludesKeepUnsetUntilReassignment() {
        final ContentResolver resolver = (ref, charset) -> Optional.of(ref.equals("outer.adoc") ?
                List.of(":imagesdir!:", ":sectids!:", "", "include::inner.adoc[]") :
                List.of("image::inside.png[]", "", "== Inside"));
        final var document = new Parser(Map.of("imagesdir", "global")).parse("= Example\n:imagesdir: one\n\ninclude::outer.adoc[]\n\nimage::after.png[]\n\n== After\n\n:imagesdir: two\n:sectids:\n\nimage::last.png[]\n\n== Last", new Parser.ParserContext(resolver));
        assertImageTargets(document, List.of("inside.png", "after.png", "two/last.png"));
        assertEquals(java.util.Arrays.asList(null, null, "_last"), sectionIds(document));
    }

    @Test
    void absentAndManualImagesStillUseCallerFallbackAndExplicitOptionsWin() {
        final var parser = new Parser();
        parser.parse("= Example\n:imagesdir!:\n\nimage::old.png[]", CONTEXT);
        final var fresh = parser.parse("image::fresh.png[]", CONTEXT);
        assertFalse(images(fresh).get(0).options().containsKey("imagesdir"));
        assertImageTargets(fresh, List.of("caller/fresh.png"));
        final var explicit = new Parser(Map.of("imagesdir", "global")).parse("= Example\n:imagesdir!:\n\nimage::first.png[imagesdir=local]", CONTEXT);
        assertEquals("local", images(explicit).get(0).options().get("imagesdir"));
        assertImageTargets(explicit, List.of("local/first.png")); // supported Java option; Ruby ignores this image option
        final var manual = new Macro("image", "manual.png", Map.of(), true);
        assertEquals("caller/manual.png", new VisitorSibling().imageTarget(manual, key -> "caller"));
    }

    @Test
    void selectivePassKeepsTemporalImageContextIncludingUnset() {
        final var document = new Parser(Map.of("imagesdir", "global")).parse(PASS, CONTEXT);
        // FO and Markdown currently render selective-pass macro content as text.
        // HTML executes this pass plan; verify its temporal targets against Ruby.
        final var html = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("imagesdir", "caller")));
        html.visit(document);
        for (final var target : List.of("one/icon.png", "icon.png", "two/icon.png")) {
            assertTrue(html.result().contains("src=\"" + target + "\""), html.result());
        }
        assertFalse(html.result().contains("global/icon.png"));
        assertFalse(html.result().contains("caller/icon.png"));
    }

    @Test
    void passImageProjectionDoesNotChangeGenericAttributeFallback() {
        // Java parser globals are fallback values, not Ruby's locked attribute options.
        // The image-specific unset must not change unrelated substitution policy.
        final var document = new Parser(Map.of("imagesdir", "global")).parse("= Example\n:imagesdir!:\n:picture: image:icon.png[alt]\n\nBefore pass:a,m[{imagesdir} {picture}] after", CONTEXT);
        final var html = new AsciidoctorLikeHtmlRenderer();
        html.visit(document);
        assertTrue(html.result().contains("Before global "), html.result());
        assertTrue(html.result().contains("src=\"icon.png\""), html.result());
        assertFalse(html.result().contains("src=\"global/icon.png\""));
    }

    @Test
    void sectionsAndDiscreteTitlesHonorSnapshotsWithoutConsumingCollisionNumbers() {
        final var document = new Parser().parse(HEADINGS, CONTEXT);
        assertEquals(java.util.Arrays.asList(null, "kept", null, "_hidden", "_hidden_2"), sectionIds(document));
        final var hidden = (Section) document.body().children().get(0);
        assertEquals(Map.of(), hidden.options());
        assertTrue(AttributeEnvironment.isExplicitlyUnset(hidden.options(), "sectids"));
        final var state = new VisitorState(new VisitorSibling(), key -> null);
        state.visit(document);
        state.visitBody(document.body());
        assertNull(state.sectionId(Map.of("id", "must-not-regenerate"), hidden.title()));
        assertNull(state.referenceText(null));
        assertFalse(state.isReferenced(null));
        assertEquals(4, state.tocSections().size());
    }

    @Test
    void htmlMarkdownAndFoNeverSerializeOrLinkToNullIds() {
        final var document = new Parser().parse(HEADINGS, CONTEXT);
        for (final boolean titleIds : List.of(false, true)) {
            final var html = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setSectionIdOnTitle(titleIds));
            html.visit(document);
            final var output = html.result();
            assertFalse(output.contains("null"), output);
            assertTrue(output.contains("<h2>Hidden</h2>"), output);
            assertTrue(output.contains("href=\"#\">Hidden</a>"), output);
            for (final var id : List.of("kept", "_hidden", "_hidden_2")) {
                assertTrue(output.contains("id=\"" + id + "\""), output);
            }
            assertFalse(output.contains("id=\"_discrete\""));
        }
        final var markdown = new GithubFlavoredMarkdownRenderer();
        markdown.visit(document);
        assertFalse(markdown.result().contains("null"), markdown.result());
        assertTrue(markdown.result().contains("- [Hidden](#)"), markdown.result());
        assertTrue(markdown.result().contains("<a id=\"kept\"></a>"));
        final var fo = new FoRenderer();
        fo.visit(document);
        assertFalse(fo.result().contains("null"), fo.result());
        assertFalse(fo.result().contains("id=\"_discrete\""));
        assertTrue(fo.result().contains("id=\"kept\""));
        assertTrue(fo.result().contains("internal-destination=\"_hidden_2\""));
    }

    @Test
    void directVisitorsAndManualAstKeepDefaultGeneration() {
        final var document = new Parser().parse("= Example\n:sectids!:\n\n== Hidden\n\n[discrete#kept]\n=== Explicit", CONTEXT);
        final var hidden = (Section) document.body().children().get(0);
        final var discrete = (FloatingTitle) hidden.children().get(0);
        final var state = new VisitorState(new VisitorSibling(), key -> null);
        assertNull(state.sectionId(hidden.options(), hidden.title()));
        assertEquals("kept", state.sectionId(discrete.options(), discrete.title()));
        assertEquals("_hidden", state.sectionId(Map.of(), hidden.title()));
        final var html = new AsciidoctorLikeHtmlRenderer();
        html.visitSection(hidden);
        assertFalse(html.result().contains("null"), html.result());
        assertFalse(html.result().contains("id=\"_hidden\""));
        final var toc = new TocVisitor(new TocVisitor.Configuration().setState(state));
        toc.visitSection(hidden);
        assertTrue(toc.result().toString().contains("href=\"#\""));
        final var markdown = new GithubFlavoredMarkdownRenderer();
        markdown.visitSection(hidden);
        assertFalse(markdown.result().contains("null"));
        final var fo = new FoRenderer();
        assertDoesNotThrow(() -> fo.visitSection(hidden));
        final var manual = new Section(2, new Text(List.of(), "Manual", Map.of()), List.of(), Map.of());
        final var manualHtml = new AsciidoctorLikeHtmlRenderer();
        manualHtml.visitSection(manual);
        assertTrue(manualHtml.result().contains("id=\"_manual\""));
    }

    @Test
    void reusedStateReindexesBodyAndNewDocumentWithoutLeakingUnset() {
        final var parser = new Parser();
        final var disabled = parser.parse("= Example\n:sectids!:\n:toc:\n\n== Hidden", CONTEXT);
        final var enabled = parser.parse("= Example\n:toc:\n\n== Fresh", CONTEXT);
        final var state = new VisitorState(new VisitorSibling(), key -> null);
        state.visit(disabled);
        state.visitBody(disabled.body());
        assertNull(state.tocSections().get(0).id());
        state.visitBody(enabled.body());
        assertEquals("_fresh", state.tocSections().get(0).id());
        assertNull(state.referenceText("_hidden"));
        state.visit(enabled);
        state.visitBody(enabled.body());
        assertEquals("_fresh", state.tocSections().get(0).id());
        final var fo = new FoRenderer();
        fo.visit(disabled);
        fo.visit(enabled);
        assertTrue(fo.result().contains("id=\"_fresh\""));
        assertFalse(fo.result().contains("Hidden"));
    }

    @Test
    void legacyReaderEntryRetainsExplicitUnsetConsumerBehavior() {
        final var body = new Parser(Map.of("imagesdir", "global")).parseBody(new Reader(List.of(":imagesdir!:", ":sectids!:", "", "image::one.png[]", "", "== Hidden")), EMPTY, AttributeEnvironment.copyOf(Map.of()));
        final var ids = new VisitorSibling().sectionIds(body, key -> null);
        assertEquals(1, ids.size());
        assertTrue(ids.containsValue(null));
        final var images = new ArrayList<Macro>();
        new Visitor<Void>() {
            @Override
            public void visitMacro(final Macro macro) {
                images.add(macro);
            }
        }.visitBody(body);
        assertEquals("", images.get(0).options().get("imagesdir"));
    }

    @Test
    void foIncludedDocumentKeepsIndexedNullInsteadOfInventingPrefixedAnchors() {
        final var parsed = new Parser().parse("= Included\n:sectids!:\n\n== Hidden\n\n[#kept]\n== Explicit\n\n:sectids:\n\n== Visible", CONTEXT);
        final var wrapper = new Section(1, new Text(List.of(), "Chapter", Map.of()), parsed.body().children(), Map.of("pdf-source", "included.adoc"));
        final var document = new Document(parsed.header(), new Body(List.of(wrapper)));
        final var fo = new FoRenderer();
        fo.visit(document);
        final var output = fo.result();
        assertFalse(output.contains("null"), output);
        assertFalse(output.contains("anchor__hidden"), output);
        assertTrue(output.contains("id=\"_pdf_source_1_anchor_kept\""), output);
        assertTrue(output.contains("id=\"_pdf_source_1_anchor__visible\""), output);
    }

    @Test
    void sectionSnapshotsAreTakenBeforeNestedReassignmentAndDoNotLeakAcrossParses() {
        final var parser = new Parser(Map.of("sectids", ""));
        final var document = parser.parse("= Example\n:sectids!:\n\n== Parent\n\n:sectids:\n\n=== Child\n\n== Later", CONTEXT);
        assertEquals(java.util.Arrays.asList(null, "_child", "_later"), sectionIds(document));
        final var next = parser.parse("= Fresh\n\n== Parent", CONTEXT);
        assertEquals(List.of("_parent"), sectionIds(next));
    }

    private static List<String> sectionIds(final Document document) {
        final var state = new VisitorState(new VisitorSibling(), key -> null);
        state.visit(document);
        state.visitBody(document.body());
        final var ids = new ArrayList<String>();
        new Visitor<Void>() {
            @Override
            public void visitSection(final Section section) {
                ids.add(state.sectionId(section.options(), section.title()));
                Visitor.super.visitSection(section);
            }

            @Override
            public void visitFloatingTitle(final FloatingTitle title) {
                ids.add(state.sectionId(title.options(), title.title()));
            }
        }.visit(document);
        return ids;
    }

    private static List<Macro> images(final Document document) {
        final var images = new ArrayList<Macro>();
        new Visitor<Void>() {
            @Override
            public void visitMacro(final Macro macro) {
                if ("image".equals(macro.name())) {
                    images.add(macro);
                }
            }
        }.visit(document);
        return images;
    }

    private static void assertImageTargets(final Document document, final List<String> expected) {
        final var html = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("imagesdir", "caller")));
        html.visit(document);
        final var markdown = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration().setAttributes(Map.of("imagesdir", "caller")));
        markdown.visit(document);
        final var resolved = new ArrayList<String>();
        try (final var resolver = new DataResolver(Path.of(".")) {
            @Override
            public DataUri apply(final String target) {
                resolved.add(target);
                return new DataUri(() -> new ByteArrayInputStream(new byte[]{1, 2, 3}), "image/png");
            }
        }) {
            final var fo = new FoRenderer(new PdfConfiguration().setResolver(resolver).setAttributes(Map.of("imagesdir", "caller")));
            fo.visit(document);
        }
        assertEquals(expected, resolved);
        for (final var target : expected) {
            assertTrue(html.result().contains("src=\"" + target + "\""), html.result());
            assertTrue(markdown.result().contains("](" + target + ")"), markdown.result());
        }
    }
}
