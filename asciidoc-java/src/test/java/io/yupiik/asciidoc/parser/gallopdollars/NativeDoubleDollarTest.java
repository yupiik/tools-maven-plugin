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
package io.yupiik.asciidoc.parser.gallopdollars;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.ParserRegistry;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static java.util.stream.Collectors.joining;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Java 17 fixtures; no reference runtime, network, or staged-source dependency. */
class NativeDoubleDollarTest {
    private record Fixture(String id, String source, String rawReferenceHtml) {
        @Override
        public String toString() {
            return id;
        }
    }

    // Transcribed from yupiik-public-docs-dollar-reference-contract/cases/*:
    // source.adoc + native-default.html, Ruby Asciidoctor 2.0.23 / AsciidoctorJ 3.0.0.
    // All twelve compat-mode reference outputs were byte-identical to native-default.
    private static Stream<Fixture> references() {
        return Stream.of(
                fixture("01-gallop-prompt", "ex: $ gallop start $$ 8 60 true &\nex: $ gallop exec $$ /opt/bin/myexec run \"my task\"\n",
                        "ex: $ gallop start  8 60 true &amp;\nex: $ gallop exec  /opt/bin/myexec run \"my task\""),
                fixture("02-bare-pid", "The script PID is $$.\n", "The script PID is $$."),
                fixture("03-backtick-pid", "Use `$$` and `$$_pool1` as identifiers.\n",
                        "Use <code>` and `_pool1</code> as identifiers."),
                fixture("04-version-backticks", "Use `$major.$minor.x`.\n", "Use <code>$major.$minor.x</code>."),
                fixture("05-double-dollar", "$$x+y$$\n", "x+y"),
                fixture("06-single-dollar", "$x+y$\n", "$x+y$"),
                fixture("07-raw-html", "$$<b>raw</b>$$ and `$$<b>raw</b>$$`\n",
                        "&lt;b&gt;raw&lt;/b&gt; and <code>&lt;b&gt;raw&lt;/b&gt;</code>"),
                fixture("08-escaped", "\\$x+y\\$ and \\$$x+y\\$$ and `\\$$`\n",
                        "\\$x+y\\$ and $$x+y\\$$ and <code>\\$$</code>"),
                fixture("09-constrained-surroundings", "pre$$x+y$$post; ($$x+y$$); $$ x+y $$; $$*bold* & <b>raw</b>$$.\n",
                        "prex+ypost; (x+y);  x+y ; *bold* &amp; &lt;b&gt;raw&lt;/b&gt;."),
                fixture("10-explicit-stem", ":stem:\n\nstem:[x+y] and $$x+y$$ and $x+y$\n",
                        "\\$x+y\\$ and x+y and $x+y$"),
                fixture("11-explicit-asciimath", ":stem:\n\nasciimath:[x+y] and $$x+y$$ and $x+y$\n",
                        "\\$x+y\\$ and x+y and $x+y$"),
                fixture("12-explicit-latexmath", ":stem:\n\nlatexmath:[x+y] and $$x+y$$ and $x+y$\n",
                        "\\(x+y\\) and x+y and $x+y$"));
    }

    private static Fixture fixture(final String id, final String source, final String paragraph) {
        return new Fixture(id, source, "<div class=\"paragraph\">\n<p>" + paragraph + "</p>\n</div>");
    }

    @ParameterizedTest
    @MethodSource("references")
    void pinnedRawReferenceParagraph(final Fixture fixture) {
        final var html = render(parser().parse(fixture.source(), new Parser.ParserContext(null)));
        // Compare raw HTML, not decoded/whitespace-folded DOM text. Only writer-owned
        // indentation of the containing div is outside this inline compatibility contract.
        assertEquals(paragraphHtml(fixture.rawReferenceHtml()), paragraphHtml(html), fixture.id());
        assertEquals(1, count(html, "<p>"), html);
    }

    @Test
    void blankParagraphsDoNotPairButPhysicalLineFeedsDo() {
        assertEquals("<p>$$first</p>\n<p>second$$</p>", paragraphs(render(parser().parse(
                "$$first\n\nsecond$$", new Parser.ParserContext(null)))));
        assertEquals("<p>first\nsecond</p>", paragraphHtml(render(parser().parse(
                "$$first\nsecond$$", new Parser.ParserContext(null)))));
    }

    @Test
    void originalSlotsKeepPassOrderPayloadAndOrdinals() {
        final var source = "+$$one$$+ $$*two* & <b>$$ pass:[$$three$$] $$four$$";
        final var program = program(source, SubstitutionParser.orderedBlockFamilies(null));
        final var events = program.execute(name -> null, false);
        final var slots = slots(events);
        assertEquals(List.of("+$$one$$+", "$$*two* & <b>$$", "pass:[$$three$$]", "$$four$$"),
                slots.stream().map(NormalSubstitutionProgram.Slot::source).toList());
        assertEquals(List.of(0, 1, 2, 3), slots.stream().map(NormalSubstitutionProgram.Slot::ordinal).toList());
        assertEquals(List.of("$$one$$", "*two* & <b>", "$$three$$", "four"),
                slots.stream().map(slot -> slot.macro().label()).toList());
        assertEquals("specialcharacters", slots.get(1).macro().options().get("pass-subs"));
        assertEquals("specialcharacters", slots.get(3).macro().options().get("pass-subs"));
        assertEquals(source, program.source());
        assertTrue(program.requiresStageExecution(false));
        assertEquals("<p>$$one$$ *two* &amp; &lt;b&gt; $$three$$ four</p>",
                paragraphHtml(render(parser().parse(source, new Parser.ParserContext(null)))));
    }

    @Test
    void selectedFamiliesOwnExtractionAndDoNotRescanGeneratedDollars() {
        final var source = "$$*bold*$$";
        for (final var families : List.of(List.<Family>of(), List.of(Family.QUOTES),
                List.of(Family.SPECIAL_CHARACTERS, Family.QUOTES))) {
            assertTrue(slots(program(source, families).execute(name -> null, false)).isEmpty());
        }
        for (final var families : List.of(List.of(Family.MACROS), List.of(Family.QUOTES, Family.MACROS),
                List.of(Family.MACROS, Family.QUOTES), List.of(Family.ATTRIBUTES, Family.MACROS))) {
            final var events = program(source, families).execute(name -> null, false);
            assertEquals(1, slots(events).size());
            assertEquals("*bold*", slots(events).get(0).macro().label());
            assertFalse(events.stream().anyMatch(NormalSubstitutionProgram.Edge.class::isInstance));
        }
        final var generated = program("{value}", List.of(Family.ATTRIBUTES, Family.QUOTES, Family.MACROS))
                .execute(name -> "$$generated$$", false);
        assertTrue(slots(generated).isEmpty());
        assertEquals("$$generated$$", generated.stream().filter(NormalSubstitutionProgram.Source.class::isInstance)
                .map(NormalSubstitutionProgram.Source.class::cast).map(NormalSubstitutionProgram.Source::value).collect(joining()));
        assertEquals("<p>$$<strong>bold</strong>$$</p>", paragraphHtml(render(parser().parse(
                "[subs=-macros]\n" + source, new Parser.ParserContext(null)))));
    }

    @Test
    void quoteAndMacroHooksCannotConsumeOriginalPassPayloadAtEitherPrecedence() {
        for (final var precedence : Precedence.values()) {
            final var visits = new ArrayList<String>();
            final var configuration = new Parser.Configuration().setSyntaxProfile(Parser.SyntaxProfile.ASCIIDOCTOR);
            for (final var stage : List.of(InlineStage.QUOTES, InlineStage.MACROS)) {
                configuration.registerInlineParser(stage.name(), stage, precedence, () -> input -> {
                    visits.add(input.text().toString());
                    if (input.text().startsWith("outside")) {
                        return ParseAttempt.match(7, ignored -> List.of(new Text(List.of(), "hook", Map.of())));
                    }
                    if (input.text().startsWith("secret")) {
                        return ParseAttempt.match(6, ignored -> List.of(new Text(List.of(), "BAD", Map.of())));
                    }
                    return ParseAttempt.decline();
                });
            }
            final var document = new Parser(configuration).parse("outside $$secret *raw*$$ outside", new Parser.ParserContext(null));
            assertEquals("<p>hook secret *raw* hook</p>", paragraphHtml(render(document)), precedence.name());
            assertTrue(visits.stream().anyMatch(value -> value.startsWith("outside")));
            assertFalse(visits.stream().anyMatch(value -> value.startsWith("secret")));
            assertEquals("<p>hook secret *raw* hook</p>", paragraphHtml(render(document)));
        }
    }

    @Test
    void retainedPhysicalProvenanceSurvivesUnrelatedParseAndRepeatedWriters() {
        final var source = "before $$first\nsecond$$ after";
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var parser = parser();
        final var document = parser.parse(source, new Parser.ParserContext(null, spans::put));
        final var first = document.body().children().get(0);
        final var span = spans.get(first);
        assertNotNull(span);
        assertEquals(source, span.source());
        assertEquals(1, span.startLine());
        assertEquals(2, span.endLine());
        final var retained = NormalSubstitutionProgram.from(
                first instanceof Text text ? text.options() : ((Paragraph) first).options());
        assertNotNull(retained);
        assertEquals(source, retained.source());
        final var snapshot = new IdentityHashMap<>(spans);
        parser.parse("unrelated $$pair$$", new Parser.ParserContext(null));
        for (int i = 0; i < 2; i++) {
            assertEquals("<p>before first\nsecond after</p>", paragraphHtml(render(document)));
        }
        assertEquals(snapshot, spans);
        assertSame(first, document.body().children().get(0));
        assertSame(span, spans.get(first));
    }

    private static NormalSubstitutionProgram program(final String source, final List<Family> families) {
        final var scanner = new TextScanner();
        return new NormalSubstitutionProgram(source, Map.of(), Map.of(), families, scanner,
                new InlineLeafParser(scanner, new ParserRegistry.Builder().snapshot(), false), false, Map.of());
    }

    private static List<NormalSubstitutionProgram.Slot> slots(final List<NormalSubstitutionProgram.Event> events) {
        return events.stream().filter(NormalSubstitutionProgram.Slot.class::isInstance)
                .map(NormalSubstitutionProgram.Slot.class::cast).toList();
    }

    private static Parser parser() {
        return new Parser(new Parser.Configuration().setSyntaxProfile(Parser.SyntaxProfile.ASCIIDOCTOR));
    }

    private static String render(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private static String paragraphHtml(final String html) {
        final int start = html.indexOf("<p>");
        final int end = html.indexOf("</p>", start);
        assertTrue(start >= 0 && end >= start, html);
        return html.substring(start, end + 4);
    }

    private static String paragraphs(final String html) {
        final var result = new ArrayList<String>();
        int next = 0;
        while ((next = html.indexOf("<p>", next)) >= 0) {
            final int end = html.indexOf("</p>", next) + 4;
            result.add(html.substring(next, end));
            next = end;
        }
        return String.join("\n", result);
    }

    private static int count(final String text, final String token) {
        int count = 0;
        int next = 0;
        while ((next = text.indexOf(token, next)) >= 0) {
            count++;
            next += token.length();
        }
        return count;
    }
}
