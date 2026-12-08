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
package io.yupiik.asciidoc.parser.fusionindexcompletion;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class FusionIndexCompletionTest {
    private static final String FIELD = "xref:examples.adoc[`Wraps`]";

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void nativeLabelHasTheSameProjectionWithAndWithoutRetainedExecution(final Parser.SyntaxProfile profile) {
        for (final boolean registered : List.of(false, true)) {
            for (final var source : List.of(FIELD, "* Manual interception and function composition with the " + FIELD + " utility (no declarative interceptors)")) {
                final var parser = parser(profile, registered);
                final var plain = parser.parse(source, new Parser.ParserContext(null));
                final var retained = parser.parse(source + " {counter:n}", new Parser.ParserContext(null));
                for (final var document : List.of(plain, retained)) {
                    final var html = html(document);
                    assertTrue(html.contains("<a href=\"examples.html\"><code>Wraps</code></a>"), html);
                    assertFalse(html.contains("_footnotedef_"), html);
                    final var markdown = markdown(document);
                    assertTrue(markdown.contains("[`Wraps`](examples.md)"), markdown);
                    assertFalse(markdown.contains("[^"), markdown);
                }
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void fieldAndMapProvenanceSurviveOrdinaryModelProduction(final Parser.SyntaxProfile profile) {
        final var document = parser(profile, true).parse("{counter:n} " + FIELD, new Parser.ParserContext(null));
        final var root = (Paragraph) document.body().children().get(0);
        final var program = ParsingOptions.from(root.options());
        final var macro = program.execute(name -> "1", false).stream()
                .filter(NormalSubstitutionProgram.Leaf.class::isInstance)
                .map(NormalSubstitutionProgram.Leaf.class::cast)
                .map(leaf -> (Macro) leaf.element()).findFirst().orElseThrow();
        final var field = ParsingOptions.inlineField(macro.options());
        assertNotNull(field);
        assertNull(field.label());
        assertNotNull(field.events());
        assertEquals(Map.of("", "Wraps"), macro.options());
        assertEquals(Map.of("", "Wraps").hashCode(), macro.options().hashCode());
        assertSame(field, ParsingOptions.inlineField(ParsingOptions.merge(macro.options(), Map.of("role", "demo"))));
        assertNull(ParsingOptions.inlineField(Map.copyOf(macro.options())));
        assertEquals("xref", macro.name());
        assertEquals("examples.adoc", macro.label());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void originalSlotOrderAndCountersAreNeitherLostNorRepeated(final Parser.SyntaxProfile profile) {
        // Ruby 2.0.26: outside attributes run first, then original pass slots restore.
        for (final var prefix : List.of("", "[subs=\"macros,attributes\"]\n")) {
            final var document = parser(profile, true).parse(prefix + "{counter:n} xref:examples.adoc[pass:a[{counter:n}]] after {counter:n}", new Parser.ParserContext(null));
            final var html = html(document);
            assertTrue(html.contains("1 <a href=\"examples.html\">3</a> after 2"), html);
            final var md = markdown(document);
            assertTrue(md.contains("1 [3](examples.md) after 2"), md);
        }
        final var document = parser(profile, true).parse("{counter:n} xref:examples.adoc[`Wraps` pass:a[{counter:n}] pass:a[{counter:n}]] after {counter:n}", new Parser.ParserContext(null));
        assertTrue(html(document).contains("1 <a href=\"examples.html\"><code>Wraps</code> 3 4</a> after 2"));
        assertTrue(markdown(document).contains("1 [`Wraps` 3 4](examples.md) after 2"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void xrefIsNotPreparedAsAFootnoteAndNestedNotesStayNative(final Parser.SyntaxProfile profile) {
        final var document = parser(profile, true).parse("{counter:n} xref:examples.adoc[footnote:[Note.]] after {counter:n}", new Parser.ParserContext(null));
        final var html = html(document);
        assertTrue(html.contains(". Note."), html);
        assertEquals(1, count(html, "id=\"_footnotedef_1\""));
        assertFalse(html.contains("_footnotedef_2"), html);
        final var md = markdown(document);
        assertTrue(md.contains("1 [[^1]](examples.md) after 2"), md);
        assertTrue(md.contains("[^1]: Note."), md);
        assertFalse(md.contains("[^2]"), md);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void laterAttributesStillVisitXrefContentButNotNestedNoteDefinitions(final Parser.SyntaxProfile profile) {
        final var plain = parser(profile, true).parse("[subs=\"macros,attributes\"]\n{counter:n} xref:examples.adoc[label {counter:n}] after {counter:n}", new Parser.ParserContext(null));
        assertTrue(html(plain).contains("1 <a href=\"examples.html\">label 2</a> after 3"));
        assertTrue(markdown(plain).contains("1 [label 2](examples.md) after 3"));
        final var note = parser(profile, true).parse("[subs=\"macros,attributes\"]\n{counter:n} xref:examples.adoc[footnote:[Note {counter:n}.]] after {counter:n}", new Parser.ParserContext(null));
        assertTrue(html(note).contains("Note {counter:n}."));
        assertTrue(markdown(note).contains("Note {counter:n}."));
        final var phase = parser(profile, true).parse("pass:a[{counter:n}] xref:examples.adoc[footnote:[Note pass:a[{counter:n}]]] pass:a[{counter:n}]", new Parser.ParserContext(null));
        final var html = html(phase);
        assertTrue(html.contains("<p>2 <a href=\"examples.html\">"), html);
        assertTrue(html.contains("</a> 3</p>"), html);
        assertTrue(html.contains(". Note 1"), html);
        final var md = markdown(phase);
        assertTrue(md.contains("2 [[^1]](examples.md) 3"), md);
        assertTrue(md.contains("[^1]: Note 1"), md);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void sameCallbacksAndPureDeclinesAcrossFreshAndReusedWriters(final Parser.SyntaxProfile profile) {
        final var declines = new AtomicInteger();
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        configuration.registerInlineParser("observer", InlineStage.MACROS, Precedence.BEFORE_BUILTINS, () -> input -> {
            declines.incrementAndGet();
            return ParseAttempt.decline();
        });
        final var parser = new Parser(configuration);
        final var source = "* Manual interception with the " + FIELD + " utility {counter:n}";
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var callbacks = new AtomicInteger();
        final var document = parser.parse(Path.of("fusion-index.adoc"), List.of(source), new Parser.ParserContext(null, (element, span) -> {
            callbacks.incrementAndGet();
            spans.put(element, span);
        }));
        final var original = document.toString();
        final var saved = new IdentityHashMap<>(spans);
        final int count = callbacks.get();
        final var html = html(document);
        final var md = markdown(document);
        assertEquals(html, html(document));
        assertEquals(md, markdown(document));
        assertEquals(html, html(parser.parse(source, new Parser.ParserContext(null))));
        assertEquals(md, markdown(parser.parse(source, new Parser.ParserContext(null))));
        assertEquals(saved, spans);
        assertEquals(count, callbacks.get());
        assertEquals(original, document.toString());
        assertTrue(declines.get() > 0);
        assertTrue(spans.values().stream().allMatch(span -> span.file().equals(Path.of("fusion-index.adoc"))), spans.toString());
        assertTrue(spans.values().stream().anyMatch(span -> span.source().equals(source)), spans.toString());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void attributeWriterRunsOnceAndDoesNotInventAXrefCounterDomain(final Parser.SyntaxProfile profile) {
        final var document = parser(profile, true).parse("{counter:n} " + FIELD + " {counter:n}", new Parser.ParserContext(null));
        final var calls = new ArrayList<String>();
        final var html = new AsciidoctorLikeHtmlRenderer(htmlConfiguration()) {
            @Override
            public void visitAttribute(final Attribute attribute) {
                calls.add(attribute.attribute());
                super.visitAttribute(attribute);
            }
        };
        html.visit(document);
        assertEquals(List.of("counter:n", "counter:n"), calls);
        assertTrue(html.result().contains("1 <a href=\"examples.html\"><code>Wraps</code></a> 2"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void nativeRecognitionStillRejectsProtectedAndDisabledSpellings(final Parser.SyntaxProfile profile) {
        for (final var source : List.of("[subs=\"-macros\"]\n" + FIELD, "pass:[" + FIELD + "]")) {
            final var html = html(parser(profile, true).parse(source, new Parser.ParserContext(null)));
            assertFalse(html.contains("href=\"examples.html\""), html);
        }
        if (profile == Parser.SyntaxProfile.ASCIIDOCTOR) {
            final var html = html(parser(profile, true).parse("prefix" + FIELD + " suffix", new Parser.ParserContext(null)));
            assertTrue(html.contains("prefix<a href=\"examples.html\"><code>Wraps</code></a> suffix"), html);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void entireUnchangedFusionIndexCompletesWithDecliningRegistry(final Parser.SyntaxProfile profile) throws Exception {
        final String source;
        try (final var stream = getClass().getResourceAsStream("/fusionindexcompletion/index.adoc")) {
            source = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        final var document = parser(profile, true).parse(source, new Parser.ParserContext(null));
        final var html = html(document);
        assertTrue(html.contains("Manual interception and function composition with the <a href=\"examples.html\"><code>Wraps</code></a> utility"), html);
        assertTrue(html.contains("fusion-documentation"), html);
        assertTrue(markdown(document).contains("[`Wraps`](examples.md)"));
    }

    private static Parser parser(final Parser.SyntaxProfile profile, final boolean registry) {
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        if (registry) {
            configuration.registerInlineParser("declining", InlineStage.MACROS, Precedence.BEFORE_BUILTINS,
                    () -> input -> ParseAttempt.decline());
        }
        return new Parser(configuration);
    }

    private static AsciidoctorLikeHtmlRenderer.Configuration htmlConfiguration() {
        return new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")).setSkipGlobalContentWrapper(true);
    }

    private static String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(htmlConfiguration());
        renderer.visit(document);
        return renderer.result();
    }

    private static String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }

    private static int count(final String value, final String needle) {
        return (value.length() - value.replace(needle, "").length()) / needle.length();
    }
}
