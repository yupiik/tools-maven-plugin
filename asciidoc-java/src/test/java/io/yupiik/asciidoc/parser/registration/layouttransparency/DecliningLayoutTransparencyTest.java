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
package io.yupiik.asciidoc.parser.registration.layouttransparency;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Quote;
import io.yupiik.asciidoc.model.Text;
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
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DecliningLayoutTransparencyTest {
    private static final List<String> LAYOUTS = List.of(
            "[abstract]\nA plain abstract.",
            "[abstract]\nA *styled* abstract with image:pic.png[alt] and footnote:[note].",
            "* first *bold*\n* second plain",
            "TIP: literal \"quotes\" and `code`.",
            "intro\n\n* plain\n* `code`\n\nafter",
            "intro\n* plain\n* `code`",
            "[quote,Author,Book]\nA *styled* quote.",
            "[verse,Author,Book]\nA verse\nnext line",
            "lead \"literal\" and _\u00fcber_ \u2014 end",
            ".A *title*\nA plain body.",
            "[abstract]\n--\nA plain body.\n\nAnother *body*.\n--",
            "[TIP]\n====\nplain \"quotes\"\n\n* item\n====",
            "[sidebar]\nplain *body*",
            "[sidebar]\nplain body",
            "[TIP]\nplain body",
            "[example%collapsible]\nplain *body*");

    private static Stream<Arguments> layouts() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile ->
                LAYOUTS.stream().flatMap(source -> Stream.of(Precedence.values()).map(precedence ->
                        Arguments.of(profile, precedence, source))));
    }

    @ParameterizedTest
    @MethodSource("layouts")
    void decliningRecognitionCannotChangeTheOwningLayout(final Parser.SyntaxProfile profile,
                                                         final Precedence precedence, final String source) {
        final var calls = new HashMap<InlineStage, AtomicInteger>();
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        for (final var stage : InlineStage.values()) {
            calls.put(stage, new AtomicInteger());
            configuration.registerInlineParser(stage.name(), stage, precedence, () -> input -> {
                calls.get(stage).incrementAndGet();
                return ParseAttempt.decline();
            });
        }
        final var expectedTrace = new ArrayList<String>();
        final var actualTrace = new ArrayList<String>();
        final var ordinary = parse(new Parser(new Parser.Configuration().setSyntaxProfile(profile)), source, expectedTrace);
        final var parser = new Parser(configuration);
        final var declining = parse(parser, source, actualTrace);
        final var callsBeforeRendering = calls.values().stream().mapToInt(AtomicInteger::get).sum();
        assertEquals(html(ordinary), html(declining), source);
        assertEquals(markdown(ordinary), markdown(declining), source);
        assertEquals(expectedTrace, actualTrace, source);
        for (final var stage : InlineStage.values()) {
            assertTrue(calls.get(stage).get() > 0, stage.name());
        }
        assertTrue(calls.values().stream().mapToInt(AtomicInteger::get).sum() > callsBeforeRendering,
                "the retained BODY must still execute the registered stage recognizers at rendering");
        assertEquals(html(declining), html(declining), "rendering an immutable document twice must not leak execution state");
        assertEquals(html(declining), html(parse(parser, source, new ArrayList<>())), "parser reuse");
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void nativeUrlBoundaryAndCodeRoleKeepTheirExistingHtmlContracts(final Parser.SyntaxProfile profile) {
        for (final var source : List.of("lead `http://localhost:8080` tail", "lead http://localhost:8080/hello.\nThen, next")) {
            final var expectedTrace = new ArrayList<String>();
            final var actualTrace = new ArrayList<String>();
            final var ordinary = parse(new Parser(new Parser.Configuration().setSyntaxProfile(profile)), source, expectedTrace);
            final var actual = parse(declining(profile), source, actualTrace);
            assertEquals(html(ordinary), html(actual));
            assertEquals(expectedTrace, actualTrace);
            assertEquals(html(actual), html(actual));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void restoredWrappersHaveTheirExistingObservableContracts(final Parser.SyntaxProfile profile) {
        final var parser = declining(profile);
        final var abstractHtml = html(parser.parse("[abstract]\nA plain abstract.", new Parser.ParserContext(null)));
        assertEquals(" <div class=\"quoteblock abstract\">\n<blockquote>\nA plain abstract.\n</blockquote>\n</div>\n", abstractHtml);
        final var listHtml = html(parser.parse("* plain\n* second", new Parser.ParserContext(null)));
        assertFalse(listHtml.contains("class=\"paragraph\""), listHtml);
        assertTrue(listHtml.contains(" <p>plain</p>"), listHtml);
        final var admonition = html(parser.parse("TIP: literal \"quotes\" and `code`.", new Parser.ParserContext(null)));
        assertTrue(admonition.contains("literal &quot;quotes&quot; and <code>code</code>."), admonition);
        assertFalse(admonition.contains("class=\"paragraph\""), admonition);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void retainedProgramsKeepBodyFieldAndLayoutOriginsSeparate(final Parser.SyntaxProfile profile) {
        final var parser = declining(profile);
        final var document = parser.parse(".A *title*\nA plain body.", new Parser.ParserContext(null));
        final var options = ((Text) document.body().children().get(0)).options();
        final var body = NormalSubstitutionProgram.from(options);
        final var title = NormalSubstitutionProgram.fieldFrom(options, "title");
        assertNotNull(body);
        assertNotNull(title);
        final var projected = NormalSubstitutionProgram.project(Map.of("title", options.get("title")), options);
        assertSame(body, NormalSubstitutionProgram.from(projected));
        assertSame(title, NormalSubstitutionProgram.fieldFrom(projected, "title"));
        assertNull(NormalSubstitutionProgram.from(new HashMap<>(options)), "authored maps cannot forge a BODY");
        assertNull(NormalSubstitutionProgram.fieldFrom(new HashMap<>(options), "title"));
        final var quote = parser.parse("[quote]\n____\nplain\n____", new Parser.ParserContext(null));
        final var quoteOptions = ((Quote) quote.body().children().get(0)).options();
        assertEquals(ParsingOptions.Layout.QUOTE, ParsingOptions.layout(quoteOptions));
        assertEquals(ParsingOptions.Layout.QUOTE, ParsingOptions.layout(NormalSubstitutionProgram.project(Map.of(), quoteOptions)));
        assertNull(ParsingOptions.layout(new HashMap<>(quoteOptions)));
        assertEquals(html(document), html(document));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void effectsAndOpaquePassOrderStillBelongToTheirInvocation(final Parser.SyntaxProfile profile) {
        final var source = ".Title {counter:seq}\n[abstract]\nBody {counter:seq} pass:attributes[{counter:seq}] end\n\nnext {counter:seq}";
        final var ordinary = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var parser = declining(profile);
        final var expectedTrace = new ArrayList<String>();
        final var actualTrace = new ArrayList<String>();
        final var expected = parse(ordinary, source, expectedTrace);
        final var actual = parse(parser, source, actualTrace);
        assertEquals(html(expected), html(actual));
        assertEquals(markdown(expected), markdown(actual));
        assertEquals(expectedTrace, actualTrace);
        final var rendered = html(actual);
        assertTrue(rendered.contains("Title 1"), rendered);
        assertTrue(rendered.contains("Body 2 3 end"), rendered);
        assertTrue(rendered.contains("next 4"), rendered);
        assertEquals(rendered, html(actual));
        assertEquals(rendered, html(parse(parser, source, new ArrayList<>())));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void beforeOverridesAndAfterFallbackStillExecuteInsideTheRestoredAbstract(final Parser.SyntaxProfile profile) {
        for (final var stage : InlineStage.values()) {
            for (final var precedence : Precedence.values()) {
                final var commits = new AtomicInteger();
                final var nativeToken = stage == InlineStage.QUOTES ? "*bold*" : "image:pic.png[alt]";
                final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile)
                        .registerInlineParser("override", stage, precedence, () -> input -> {
                            final int size = input.text().startsWith(nativeToken) ? nativeToken.length() : input.text().startsWith("@@") ? 2 : 0;
                            return size == 0 ? ParseAttempt.decline() : ParseAttempt.match(size, commit -> {
                                commits.incrementAndGet();
                                return List.of(new Text(List.of(), size == 2 ? "FALLBACK" : "OVERRIDE", Map.of()));
                            });
                        }));
                final var document = parser.parse("[abstract]\nplain " + nativeToken + " @@ end", new Parser.ParserContext(null));
                final var before = commits.get();
                final var output = html(document);
                assertTrue(commits.get() > before, "render-time stage execution cannot be bypassed");
                assertTrue(output.contains("FALLBACK"), output);
                assertEquals(precedence == Precedence.BEFORE_BUILTINS, output.contains("OVERRIDE"), output);
                assertTrue(output.contains("abstract"), output);
                if (precedence == Precedence.AFTER_BUILTINS) {
                    assertTrue(output.contains(stage == InlineStage.QUOTES ? "<strong>bold</strong>" : "<img"), output);
                }
            }
        }
    }

    private static Parser declining(final Parser.SyntaxProfile profile) {
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        for (final var stage : InlineStage.values()) {
            for (final var precedence : Precedence.values()) {
                configuration.registerInlineParser(stage.name() + precedence.name(), stage, precedence, () -> input -> ParseAttempt.decline());
            }
        }
        return new Parser(configuration);
    }

    private static Document parse(final Parser parser, final String source, final List<String> trace) {
        final var identities = new IdentityHashMap<Element, SourceSpan>();
        final var document = parser.parse(source, new Parser.ParserContext(null, (element, span) -> {
            assertNull(identities.put(element, span), "a retained source identity must only be reported once");
            trace.add(element.type() + ":" + span);
        }));
        for (final var element : document.body().children()) {
            assertTrue(identities.containsKey(element), "the published callback must use the retained BODY identity");
        }
        return document;
    }

    private static String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "nofooter", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private static String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }
}
