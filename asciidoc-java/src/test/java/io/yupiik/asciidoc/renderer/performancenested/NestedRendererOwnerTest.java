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
package io.yupiik.asciidoc.renderer.performancenested;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.ParserRegistry;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NestedRendererOwnerTest {
    @TempDir
    Path temp;

    @Test
    void repeatedInterleavedChildrenKeepIndependentOutputCountersNotesAndLifecycle() {
        final var config = configuration(new HashMap<>(Map.of("noheader", "true")));
        final var owner = owner(config);
        final var first = owner.child();
        final var second = owner.child();
        final var document = parse(":toc:\n\n== Item {counter:step} footnote:[Heading note.]\n\nBody {counter:step} footnote:[Body note.]\n\n== Item {counter:step}");
        final var original = document.toString();
        final var expected = html(document, config);
        first.visit(document);
        second.visit(document);
        assertEquals(expected, first.result());
        first.visit(document);
        assertEquals(expected, second.result());
        assertEquals(expected + expected, first.result());
        assertTrue(expected.contains("Item 1"), expected);
        assertTrue(expected.contains("Item 2"), expected);
        assertTrue(expected.contains("Body 1"), expected);
        assertTrue(expected.contains(". Heading note."), expected);
        assertTrue(expected.contains(". Body note."), expected);
        assertEquals(original, document.toString());
        assertEquals("", owner.result());
    }

    @Test
    void manualAstReentrantTitleEvaluationDoesNotCorruptActiveHeadingSession() {
        final var config = configuration(Map.of("noheader", "true", "label", "Outer"));
        final var owner = owner(config);
        final var calls = new AtomicInteger();
        final var nestedOutput = new ArrayList<String>();
        final var title = new Attribute("label", value -> {
            calls.incrementAndGet();
            final var child = owner.child();
            child.visitMacro(imageLink("image:inner.svg[Inner]"));
            nestedOutput.add(child.result());
            return List.of(text(value + " "), new Attribute("counter:step", counter -> List.of(text(counter))),
                    new Macro("footnote", "", Map.of("", "Manual note."), true));
        });
        final var document = new Document(new Header("", List.of(), null, Map.of("toc", "")),
                new Body(List.of(new Section(2, title, List.of(new Paragraph(List.of(text("body")), Map.of())), Map.of()))));
        owner.visit(document);
        final var output = owner.result();
        assertEquals(1, calls.get());
        assertEquals(List.of(linkHtml("image:inner.svg[Inner]", config)), nestedOutput);
        assertTrue(output.contains("Outer 1"), output);
        assertTrue(output.contains(". Manual note."), output);
        assertFalse(output.contains("inner.svg"), output);
        owner.visit(document);
        assertEquals(output + output, owner.result());
        assertEquals(2, calls.get());
    }

    @Test
    void mutableMapAndReplacementMapBindEachDefaultChildAtItsCreation() {
        final var attributes = new HashMap<>(Map.of("noheader", "true", "pic", "first.svg"));
        final var config = configuration(attributes);
        final var owner = owner(config);
        attributes.put("pic", "second.svg");
        final var changed = owner.child();
        changed.visitMacro(imageLink("image:{pic}[Alt]"));
        assertEquals(linkHtml("image:{pic}[Alt]", config), changed.result());
        assertTrue(changed.result().contains("second.svg"), changed.result());
        final var replacement = new HashMap<>(attributes);
        config.setAttributes(replacement);
        final var replaced = owner.child();
        attributes.put("pic", "obsolete.svg");
        replaced.visitMacro(imageLink("image:{pic}[Alt]"));
        assertEquals(linkHtml("image:{pic}[Alt]", config), replaced.result());
        assertTrue(replaced.result().contains("second.svg"), replaced.result());
        // The root's already constructed protected parser keeps its construction-time defaults.
        assertTrue(owner.parseBody("image:{pic}[Alt]").toString().contains("first.svg"));
    }

    @Test
    void constructionSnapshotsMustBeRecheckedEvenWhenTheMapIdentityIsUnchanged() {
        final var attributes = new HashMap<>(Map.of("noheader", "true"));
        final var owner = owner(configuration(attributes));
        attributes.put("include-extension-maxdepth", "invalid");
        assertThrows(IllegalArgumentException.class, owner::child);
        attributes.remove("include-extension-maxdepth");
        final var child = owner.child();
        child.visitMacro(imageLink("image:restored.svg[Restored]"));
        assertTrue(child.result().contains("restored.svg"));
    }

    @Test
    void assetsBaseImagesDirectoryAndDataUriModesAreResolvedForEachChild() throws Exception {
        final var first = Files.createDirectories(temp.resolve("first"));
        final var second = Files.createDirectories(temp.resolve("second/icons"));
        Files.writeString(first.resolve("icon.svg"), "<svg>first</svg>");
        final var bytes = "<svg>second</svg>".getBytes(StandardCharsets.UTF_8);
        Files.write(second.resolve("icon.svg"), bytes);
        final var attributes = new HashMap<>(Map.of("noheader", "true", "data-uri", ""));
        final var config = configuration(attributes).setAssetsBase(first);
        final var owner = owner(config);
        config.setAssetsBase(temp.resolve("second"));
        attributes.put("imagesdir", "icons");
        final var child = owner.child();
        child.visitMacro(new Macro("image", "icon.svg", Map.of("", "Alt"), true));
        assertTrue(child.result().contains(Base64.getEncoder().encodeToString(bytes)), child.result());
        attributes.put("data-uri", "false");
        final var plain = owner.child();
        plain.visitMacro(new Macro("image", "icon.svg", Map.of("", "Alt"), true));
        assertTrue(plain.result().contains("src=\"icons/icon.svg\""), plain.result());
        assertFalse(plain.result().contains("base64"));
    }

    @Test
    void defaultNestedHookMutationHappensBeforeChildParserConstruction() {
        final var attributes = new HashMap<>(Map.of("noheader", "true"));
        final ExposedRenderer renderer = new ExposedRenderer(configuration(attributes)) {
            @Override
            protected AsciidoctorLikeHtmlRenderer nested() {
                attributes.put("include-extension-maxdepth", "invalid");
                return super.nested();
            }
        };
        renderer.visit(empty());
        assertThrows(IllegalArgumentException.class, renderer::child);
    }

    @Test
    void customNestedMacroAndEscapeHooksKeepTheSameInvocationChronology() {
        final var events = new ArrayList<String>();
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration(Map.of("noheader", "true"))) {
            @Override
            protected AsciidoctorLikeHtmlRenderer nested() {
                events.add("nested");
                return new AsciidoctorLikeHtmlRenderer(configuration, sibling) {
                    @Override
                    public void visitMacro(final Macro macro) {
                        events.add("macro:" + macro.name());
                        super.visitMacro(macro);
                    }

                    @Override
                    protected String escape(final String value) {
                        events.add("escape:" + value);
                        return super.escape(value);
                    }

                    @Override
                    protected void visitPassthroughInline(final Macro macro) {
                        events.add("pass:" + macro.label());
                        super.visitPassthroughInline(macro);
                    }
                };
            }
        };
        renderer.visit(parse(":toc:\n\n== One & two\n\n== Three"));
        final var output = renderer.result();
        assertEquals(List.of("nested", "escape:One & two", "nested", "pass:One &amp; two",
                "escape:Three", "nested", "pass:Three"), events);
        assertTrue(output.contains("One &amp; two"), output);
        events.clear();
        renderer.visit(new Document(new Header("", List.of(), null, Map.of("toc", "")),
                new Body(List.of(new Section(2, new Macro("pass", "<b>title</b>", Map.of(), true), List.of(), Map.of())))));
        renderer.result();
        assertEquals(List.of("nested", "macro:pass", "pass:<b>title</b>", "nested", "pass:<b>title</b>"), events);
    }

    @Test
    void suppliedLexicalRegistryScannerAndTypedProgramOwnersSurviveDefaultChildren() {
        final var calls = new AtomicInteger();
        final var registry = new ParserRegistry.Builder();
        registry.inline("custom", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, () -> input -> {
            if (!input.text().startsWith("@@")) {
                return ParseAttempt.decline();
            }
            return ParseAttempt.match(2, commit -> {
                calls.incrementAndGet();
                return List.of(new Text(List.of(Text.Style.BOLD), "CUSTOM", Map.of()));
            });
        });
        final var scanner = new TextScanner() {
            @Override
            public int constrainedEnd(final String source, final int open, final char marker) {
                return -1;
            }
        };
        final var lexical = new InlineLeafParser(scanner, registry.snapshot(), false);
        final var options = ParsingOptions.bindLexical(Map.of(Parser.PASS_SUBS_OPTION, "quotes"), lexical);
        final var program = new NormalSubstitutionProgram("pass:q[*literal* @@]", Map.of(), Map.of(),
                List.of(Family.values()), scanner, lexical, false, Map.of());
        final var title = new Paragraph(List.of(new Macro("pass", "*literal* @@", options, true)), Map.of());
        final var body = new Paragraph(List.of(text("not the retained body")), NormalSubstitutionProgram.retain(Map.of(), program));
        final var document = new Document(new Header("", List.of(), null, Map.of("toc", "")),
                new Body(List.of(new Section(2, title, List.of(body), Map.of()))));
        final var config = configuration(Map.of("noheader", "true"));
        final var expected = html(document, config);
        calls.set(0);
        final var child = owner(config).child();
        child.visit(document);
        assertEquals(expected, child.result());
        assertTrue(calls.get() > 0);
        assertTrue(expected.contains("*literal* <strong>CUSTOM</strong>"), expected);
        assertFalse(expected.contains("<strong>literal</strong>"), expected);
        assertFalse(expected.contains("not the retained body"), expected);
        // A genuine native link macro must retain the parser-provided lexical registry too.
        final var nativeParser = new Parser(new Parser.Configuration().registerInlineParser(
                "native-label", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, () -> input ->
                        input.text().startsWith("@@") ? ParseAttempt.match(2, commit ->
                                List.of(new Text(List.of(Text.Style.BOLD), "NATIVE", Map.of()))) : ParseAttempt.decline()));
        final var nativeDocument = nativeParser.parse(":toc:\n\n== link:destination[@@]\n\nlink:destination[@@]",
                new Parser.ParserContext(null));
        final var nativeChild = owner(config).child();
        nativeChild.visit(nativeDocument);
        assertEquals(html(nativeDocument, config), nativeChild.result());
        assertTrue(nativeChild.result().contains("<a href=\"destination\"><strong>NATIVE</strong></a>"), nativeChild.result());
    }

    @Test
    void independentDefaultChildrenCanUseSharedDependenciesConcurrently() throws Exception {
        final var config = configuration(Map.of("noheader", "true"));
        final var owner = owner(config);
        final var expected = linkHtml("image:concurrent.svg[Alt]", config);
        final var work = new ArrayList<Callable<String>>();
        for (int i = 0; i < 12; i++) {
            final var child = owner.child();
            work.add(() -> {
                child.visitMacro(imageLink("image:concurrent.svg[Alt]"));
                return child.result();
            });
        }
        final var executor = Executors.newFixedThreadPool(3);
        try {
            for (final var result : executor.invokeAll(work)) {
                assertEquals(expected, result.get());
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private static ExposedRenderer owner(final AsciidoctorLikeHtmlRenderer.Configuration config) {
        final var renderer = new ExposedRenderer(config);
        renderer.visit(empty());
        return renderer;
    }

    private static AsciidoctorLikeHtmlRenderer.Configuration configuration(final Map<String, String> attributes) {
        return new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(attributes).setSkipGlobalContentWrapper(true);
    }

    private static Document empty() {
        return new Document(new Header("", List.of(), null, Map.of()), new Body(List.of()));
    }

    private static Document parse(final String source) {
        return new Parser().parse(source, new Parser.ParserContext(null));
    }

    private static Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private static Macro imageLink(final String label) {
        return new Macro("link", "destination", Map.of("", label), true);
    }

    private static String html(final Document document, final AsciidoctorLikeHtmlRenderer.Configuration config) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(config);
        renderer.visit(document);
        return renderer.result();
    }

    private static String linkHtml(final String label, final AsciidoctorLikeHtmlRenderer.Configuration config) {
        final var renderer = owner(config);
        renderer.visitMacro(imageLink(label));
        return renderer.result();
    }

    private static class ExposedRenderer extends AsciidoctorLikeHtmlRenderer {
        private ExposedRenderer(final Configuration config) {
            super(config);
        }

        private AsciidoctorLikeHtmlRenderer child() {
            return nested();
        }

        private Body parseBody(final String source) {
            return subParser.parseBody(new Reader(List.of(source)), subResolver);
        }
    }
}
