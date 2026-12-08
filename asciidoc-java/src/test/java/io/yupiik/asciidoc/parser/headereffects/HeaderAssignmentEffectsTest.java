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
package io.yupiik.asciidoc.parser.headereffects;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HeaderAssignmentEffectsTest {
    private static final String EXACT = ":attribute-missing: drop-line\n:value: {missing} {counter:seq}\n\nbefore {value} after\n\nnext {counter:seq}";

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void rubyHeaderValueMissingAndFreshRenderers(final Parser.SyntaxProfile profile) {
        final var parser = parser(profile, Map.of());
        for (int session = 0; session < 3; session++) {
            final var document = parser.parse(EXACT, new Parser.ParserContext(null));
            assertEquals(Map.of("attribute-missing", "drop-line", "value", "", "seq", "1", "authorcount", "0"),
                    document.header().attributes());
            final var expected = p("before  after") + p("next 2");
            assertEquals(expected, html(document));
            assertEquals(expected, html(document));
            final var markdown = new GithubFlavoredMarkdownRenderer();
            markdown.visit(document);
            assertEquals("before  after\n\nnext 2\n", markdown.result());
            markdown.visit(document);
            assertEquals("before  after\n\nnext 2\n", markdown.result());
            assertEquals("1", document.header().attributes().get("seq"), "rendering must not mutate header seeds");
        }
        assertFalse(parser.parse("plain {counter:seq}", new Parser.ParserContext(null)).header().attributes().containsKey("seq"));
    }

    // Expected values recaptured with Ruby Asciidoctor 2.0.26 before implementing this lane.
    @ParameterizedTest
    @CsvSource(value = {"skip|{missing} 1", "warn|{missing} 1", "drop|' 1'", "drop-line|''"}, delimiter = '|', emptyValue = "")
    void missingPoliciesCompleteEffectsBeforeReduction(final String policy, final String expected) {
        final var warnings = new ArrayList<String>();
        final var parser = new Parser(new Parser.Configuration().setWarning(warnings::add));
        final var header = parser.parseHeader(reader(":attribute-missing: " + policy + "\n:value: {missing} {counter:seq}\n"));
        assertEquals(expected, header.attributes().get("value"));
        assertEquals("1", header.attributes().get("seq"));
        assertEquals("warn".equals(policy) ? List.of("skipping reference to missing attribute: missing") : List.of(), warnings);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void globalsAreOverridableDefaultsAndUnsetsDoNotFallBack(final Parser.SyntaxProfile profile) {
        final var globals = Map.of("attribute-missing", "drop-line", "missing", "external", "seq", "7");
        final var parser = parser(profile, globals);
        final var header = parser.parseHeader(reader(":attribute-missing: skip\n:missing!:\n:value: {missing} {counter:seq}\n"));
        assertEquals("{missing} 8", header.attributes().get("value"));
        assertEquals("8", header.attributes().get("seq"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(header.attributes(), "missing"));
        final var unset = parser.parseHeader(reader(":attribute-missing!:\n:missing!:\n:seq!:\n:value: {missing} {counter:seq}\n"));
        assertEquals("{missing} 1", unset.attributes().get("value"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(unset.attributes(), "attribute-missing"));
        assertEquals(Map.of("attribute-missing", "drop-line", "missing", "external", "seq", "7"), globals);
        assertEquals("external 8", parser.parseHeader(reader(":value: {missing} {counter:seq}\n")).attributes().get("value"));
    }

    @Test
    void counterAssignmentsUnsetsSeedsAndSuppressionAreOrdered() {
        final var header = new Parser().parseHeader(reader("""
                :seq: 7
                :first: {counter:seq:3} {seq}
                :seq!:
                :silent: {counter2:seq:A}x {seq}
                :next: {counter:seq}
                :seq: 20
                :again: {counter:seq}
                :attribute-missing: drop-line
                :dropped: {missing} {counter:seq} {counter:seq}
                :last: {seq}
                """));
        assertEquals("8 8", header.attributes().get("first"));
        assertEquals("x A", header.attributes().get("silent"));
        assertEquals("B", header.attributes().get("next"));
        assertEquals("21", header.attributes().get("again"));
        assertEquals("", header.attributes().get("dropped"));
        assertEquals("23", header.attributes().get("last"));
        assertEquals("23", header.attributes().get("seq"));
    }

    @Test
    void headerAssignmentIsAttributesOnlyAndEscapesAreNotEffects() {
        final var header = new Parser().parseHeader(reader(":value: +{missing}+ pass:[{counter:seq}] \\{counter:seq} {empty} {sp} {plus}\n"));
        assertEquals("+{missing}+ pass:[1] {counter:seq}    &#43;", header.attributes().get("value"));
        assertEquals("1", header.attributes().get("seq"));
    }

    @Test
    void generatedNewlineReductionStillCompletesHeaderEffects() {
        final var header = new Parser(Map.of("multi", "X\nY")).parseHeader(reader(
                ":attribute-missing: drop-line\n:value: before {multi} {missing} {counter:seq}\n"));
        assertEquals("before X", header.attributes().get("value"));
        assertEquals("1", header.attributes().get("seq"));
    }

    @ParameterizedTest
    @CsvSource({"09,10", "999999999999999999999999,1000000000000000000000000", "z,aa"})
    void headerSeedsTransferWithoutHiddenKeys(final String seed, final String next) {
        final var document = new Parser().parse(":value: {counter:seq:" + seed + "}\n:again: {counter:seq}\n\ncurrent {seq}",
                new Parser.ParserContext(null));
        assertEquals(Map.of("value", seed, "again", next, "seq", next, "authorcount", "0"), document.header().attributes());
        assertEquals(p("current " + next), html(document));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void configuredPolicyCanBeOverriddenOrUnsetForTheBody(final Parser.SyntaxProfile profile) {
        final var parser = parser(profile, Map.of("attribute-missing", "drop-line"));
        for (final var entry : List.of(":attribute-missing: skip", ":attribute-missing!:")) {
            final var document = parser.parse(entry + "\n\n{missing} {counter:seq}\n\nnext {counter:seq}", new Parser.ParserContext(null));
            assertEquals(p("{missing} 1") + p("next 2"), html(document));
        }
    }

    @Test
    void configuredMissingPolicyAlsoAppliesDuringHeaderAssignment() {
        final var document = new Parser(Map.of("attribute-missing", "drop-line")).parse(
                ":value: {missing} {counter:seq}\n\nbefore {value} after\n\nnext {counter:seq}", new Parser.ParserContext(null));
        assertEquals("", document.header().attributes().get("value"));
        assertEquals("1", document.header().attributes().get("seq"));
        assertEquals(p("before  after") + p("next 2"), html(document));
    }

    @Test
    void laterHeaderSeedDeclarationOrUnsetWinsOverEarlierCounterEffects() {
        final var parser = new Parser();
        final var reset = parser.parse(":value: {counter:seq}\n:seq: 20\n\nnext {counter:seq}", new Parser.ParserContext(null));
        assertEquals("1", reset.header().attributes().get("value"));
        assertEquals("20", reset.header().attributes().get("seq"));
        assertEquals(p("next 21"), html(reset));
        final var unset = parser.parse(":value: {counter:seq}\n:seq!:\n\nnext {counter:seq}", new Parser.ParserContext(null));
        assertEquals("1", unset.header().attributes().get("value"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(unset.header().attributes(), "seq"));
        assertEquals(p("next 1"), html(unset));
    }

    @Test
    void publicOverloadsReturnTheSameValuesAndLeaveBodyUnread() {
        final var parser = new Parser();
        final var expected = parser.parseHeader(reader(EXACT));
        assertEquals(expected, parser.parseHeader(reader(EXACT), new Parser.ParserContext(null)));
        final var reader = reader(EXACT);
        assertEquals(expected, parser.parseHeader(Path.of("document.adoc"), reader, new Parser.ParserContext(null)));
        assertEquals("", reader.nextLine());
        assertEquals("before {value} after", reader.nextLine());
        assertEquals(expected, parser.parse(EXACT, new Parser.ParserContext(null)).header());
    }

    @Test
    void titledHeaderBatchesCommitOnceAndBodyEffectsStayLazy() {
        final var parser = new Parser();
        final var document = parser.parse("= Title\n:first: {counter:seq}\nJane Doe\nv1, today\n:second: {counter:seq}\n\nnext {counter:seq}", new Parser.ParserContext(null));
        assertEquals("1", document.header().attributes().get("first"));
        assertEquals("2", document.header().attributes().get("second"));
        assertEquals("2", document.header().attributes().get("seq"));
        assertEquals("  <div class=\"details\">\n   <span id=\"author\" class=\"author\">Jane Doe</span><br>\n" +
                "   <span id=\"revnumber\">version 1,</span>\n   <span id=\"revdate\">today</span>\n  </div>\n" + p("next 3"), html(document));
        assertEquals("2", document.header().attributes().get("seq"));
    }

    @Test
    void headerIncludesCommitOnceAndSourceCallbacksDescribeOnlyBody() {
        final var calls = new ArrayList<String>();
        final var file = Path.of("virtual", "header.adoc");
        final RelativeContentResolver resolver = (parent, ref, charset) -> {
            calls.add(ref);
            return Optional.of(new RelativeContentResolver.Resolved(file,
                    List.of(":attribute-missing: drop-line", ":value: {missing} {counter:seq}")));
        };
        final var parser = new Parser();
        final var events = new IdentityHashMap<Element, SourceSpan>();
        final var context = new Parser.ParserContext(resolver, (element, span) -> assertNull(events.put(element, span)));
        final var document = parser.parse("= Title\ninclude::header.adoc[]\n\nbefore {value} after\n\nnext {counter:seq}", context);
        assertEquals(List.of("header.adoc"), calls);
        assertEquals("", document.header().attributes().get("value"));
        assertEquals("1", document.header().attributes().get("seq"));
        assertEquals(2, events.size());
        assertEquals(new SourceSpan(null, 4, 4, "before {value} after"), events.get(document.body().children().get(0)));
        assertEquals(p("before  after") + p("next 2"), html(document));
        calls.clear();
        events.clear();
        final var header = parser.parseHeader(reader("= Title\ninclude::header.adoc[]\n\n"), context);
        assertEquals(document.header(), header);
        assertEquals(List.of("header.adoc"), calls);
        assertTrue(events.isEmpty());
    }

    @Test
    void publicVirtualHeaderEntryRemainsTheDispatchPoint() {
        final var calls = new ArrayList<Path>();
        final var parser = new Parser() {
            @Override
            public Header parseHeader(final Path path, final Reader reader, final ParserContext context) {
                calls.add(path);
                return super.parseHeader(path, reader, context);
            }
        };
        parser.parse(EXACT, new Parser.ParserContext(null));
        assertEquals(1, calls.size());
        parser.parseHeader(reader(EXACT));
        assertEquals(2, calls.size());
    }

    private static Parser parser(final Parser.SyntaxProfile profile, final Map<String, String> globals) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile).setGlobalAttributes(globals));
    }

    private static Reader reader(final String source) {
        return new Reader(source.lines().toList());
    }

    private static String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private static String p(final String value) {
        return " <div class=\"paragraph\">\n <p>" + value + "</p>\n </div>\n";
    }
}
