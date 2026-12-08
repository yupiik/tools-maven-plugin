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
package io.yupiik.asciidoc.parser.macrooptionoriginrecovery;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.inline.InlineModel;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class WholeOptionOriginTest {
    private record Case(String source, String html, String markdown) { }

    private static Stream<Arguments> cases() {
        final var cases = new ArrayList<Case>();
        for (final var target : List.of("xref:examples.adoc", "link:examples.adoc", "mailto:a@b.c")) {
            final var href = target.startsWith("xref:") ? "examples.html" : target.startsWith("link:") ? "examples.adoc" : target;
            final var md = target.startsWith("xref:") ? "examples.md" : href;
            cases.add(new Case(target + "[`Wraps`,role=`other`]",
                    "<a href=\"" + href + "\" class=\"<code>other</code>\"><code>Wraps</code></a>", "[`Wraps`](" + md + ")"));
            cases.add(new Case(target + "[`Wraps`,role=`other`,title=tip]",
                    "<a href=\"" + href + "\" class=\"<code>other</code>\"" + (target.startsWith("xref:") ? "" : " title=\"tip\"") + "><code>Wraps</code></a>", "[`Wraps`](" + md + ")"));
            cases.add(new Case(target + "[pass:a[{counter:n}],role=pass:a[{counter:n}]] {counter:n}",
                    "<a href=\"" + href + "\" class=\"2\">3</a> 1", "[3](" + md + ") 1"));
        }
        cases.add(new Case("xref:examples.adoc[`Wraps`,title=\"tip\",ignored `tail`]",
                "<a href=\"examples.html\"><code>Wraps</code></a>", "[`Wraps`](examples.md)"));
        cases.add(new Case("xref:examples.adoc[`Wraps`]", "<a href=\"examples.html\"><code>Wraps</code></a>", "[`Wraps`](examples.md)"));
        cases.add(new Case("xref:examples.adoc[plain,role=other]", "<a href=\"examples.html\" class=\"other\">plain</a>", "[plain](examples.md)"));
        cases.add(new Case("[subs=\"macros,attributes\"]\nxref:examples.adoc[label {counter:n},role={counter:n}] {counter:n}",
                "<a href=\"examples.html\" class=\"1\">label 2</a> 3", "[label 2](examples.md) 3"));
        cases.add(new Case("xref:examples.adoc[`Wraps`,role=`old`,role=`new`]",
                "<a href=\"examples.html\" class=\"<code>new</code>\"><code>Wraps</code></a>", "[`Wraps`](examples.md)"));
        cases.add(new Case("xref:examples.adoc[`Wraps`,role=pass:[other]]",
                "<a href=\"examples.html\" class=\"other\"><code>Wraps</code></a>", "[`Wraps`](examples.md)"));
        cases.add(new Case("[subs=\"macros,attributes\"]\nxref:examples.adoc[label {counter:n},title={counter:n},role={counter:n}] {counter:n}",
                "<a href=\"examples.html\" class=\"1\">label 2</a> 3", "[label 2](examples.md) 3"));
        cases.add(new Case("link:examples.adoc[`Wraps`^,role=`other`]",
                "<a href=\"examples.adoc\" class=\"<code>other</code>\" target=\"_blank\" rel=\"noopener\"><code>Wraps</code></a>", "[`Wraps`](examples.adoc)"));
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of(false, true).flatMap(registry ->
                Stream.of(false, true).flatMap(markdown -> cases.stream().map(c -> Arguments.of(profile, registry, markdown, c)))));
    }

    @ParameterizedTest(name = "{0} registry={1} markdown={2} {3}")
    @MethodSource("cases")
    void independentConsumer(final Parser.SyntaxProfile profile, final boolean registry, final boolean markdown, final Case c) {
        final var document = parser(profile, registry).parse(c.source(), new Parser.ParserContext(null));
        final var expected = markdown ? c.markdown() : c.html();
        final var actual = render(document, markdown);
        assertTrue(actual.contains(expected), () -> "expected " + expected + "\n" + actual);
        assertEquals(actual, render(document, markdown));
    }

    private static Stream<Arguments> writers() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of(false, true).flatMap(registry ->
                Stream.of(false, true).map(md -> Arguments.of(profile, registry, md))));
    }

    @ParameterizedTest
    @MethodSource("writers")
    void physicalCallbacksAreNotRendererEvents(final Parser.SyntaxProfile profile, final boolean registry, final boolean markdown) {
        final var source = "* Manual interception with xref:examples.adoc[`Wraps`,role=`other`] utility";
        final var observed = new IdentityHashMap<Element, SourceSpan>();
        final var document = parser(profile, registry).parse(Path.of("whole-options.adoc"), List.of(source),
                new Parser.ParserContext(null, observed::put));
        final var snapshot = new IdentityHashMap<>(observed);
        final var model = document.toString();
        final var first = render(document, markdown);
        assertEquals(first, render(document, markdown));
        assertEquals(snapshot, observed);
        assertEquals(model, document.toString());
        assertFalse(observed.isEmpty());
        assertTrue(observed.values().stream().allMatch(span -> span.file().equals(Path.of("whole-options.adoc"))));
        assertTrue(observed.values().stream().anyMatch(span -> span.source().equals(source)));
    }

    @Test
    void lexicalOrdinalsDoNotAssociateEqualValues() {
        final var text = "same,role=same,role=same,ignored same";
        final var source = new InlineSource(text, List.of(new InlineSource.OpaqueRange(0, 4, 0),
                new InlineSource.OpaqueRange(10, 14, 0), new InlineSource.OpaqueRange(20, 24, 0),
                new InlineSource.OpaqueRange(33, 37, 0)));
        final var parsed = new OptionsParser(new TextScanner()).parseMacroFields("xref:x", source, true);
        final var list = ParsingOptions.optionList(parsed.options());
        assertEquals(source, list.source());
        assertEquals(List.of(0), list.channels().get("").ordinals());
        assertEquals(List.of(2), list.channels().get("role").ordinals());
        assertEquals(4, list.source().opaqueRanges().size());
        assertEquals(2, list.channels().size());
    }

    @Test
    void mapContractAndExplicitCopySeams() {
        final var parser = new OptionsParser(new TextScanner());
        final var parsed = parser.parseMacroFields("xref:x", InlineSource.literal("label,role=other"), true);
        final var options = parsed.options();
        final var ordinary = Map.of("", "label", "role", "other");
        assertEquals(ordinary, options);
        assertEquals(options, ordinary);
        assertEquals(ordinary.hashCode(), options.hashCode());
        assertEquals(ordinary.entrySet(), options.entrySet());
        assertThrows(UnsupportedOperationException.class, () -> options.put("role", "x"));
        assertNull(ParsingOptions.optionList(Map.copyOf(options)));
        assertNull(ParsingOptions.optionList(new HashMap<>(options)));
        assertNotNull(ParsingOptions.optionList(InlineModel.merge(options, Map.of("nowrap", "true"))).channels().get("role"));
        assertNotNull(ParsingOptions.optionList(InlineModel.removeEmptyKey(options)).channels().get(""));
        final var overridden = ParsingOptions.merge(Map.of("role", "other"), options);
        assertFalse(ParsingOptions.optionList(overridden).channels().containsKey("role"));
        final var labelOnly = ParsingOptions.project(Map.of("", "label"), options, Set.of(""));
        assertEquals(Set.of(""), ParsingOptions.optionList(labelOnly).channels().keySet());
        assertEquals(2, OptionsParser.MacroOptions.class.getRecordComponents().length);
        assertEquals(options, new OptionsParser.MacroOptions(options, parsed.label()).options());
    }

    @Test
    void ordinaryModelMapsKeepLegacyConsumerSemantics() {
        final var shell = new Parser().parse("", new Parser.ParserContext(null));
        final var link = new Link("examples.adoc", new Text(List.of(), "label", Map.of()), Map.of("role", "other", "title", "tip"));
        final var linked = new Document(shell.header(), new Body(List.of(link)));
        assertTrue(render(linked, false).contains("class=\"other\""));
        assertFalse(render(linked, false).contains("title="));
        final var macro = new Macro("xref", "examples.adoc", Map.of("", "label", "role", "other"), true);
        final var referenced = new Document(shell.header(), new Body(List.of(macro)));
        assertFalse(render(referenced, false).contains("class="));
        assertTrue(render(referenced, false).contains("label</a>"));
    }

    private static Parser parser(final Parser.SyntaxProfile profile, final boolean registry) {
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        if (registry) {
            configuration.registerInlineParser("whole-option-decliner", InlineStage.MACROS,
                    Precedence.BEFORE_BUILTINS, () -> input -> ParseAttempt.decline());
        }
        return new Parser(configuration);
    }

    private static String render(final Document document, final boolean markdown) {
        if (markdown) {
            final var renderer = new GithubFlavoredMarkdownRenderer();
            renderer.visit(document);
            return renderer.result();
        }
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")).setSkipGlobalContentWrapper(true));
        renderer.visit(document);
        return renderer.result();
    }
}
