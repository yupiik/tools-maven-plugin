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
package io.yupiik.asciidoc.parser.calloutcompletion;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.CallOut;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.block.CalloutParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import io.yupiik.asciidoc.renderer.pdf.FoRenderer;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Strict B10 acceptance; requires the host/renderer owner integration, not just the lexical helper. */
class CalloutApprovedIntegrationTest {
    private static final String SOURCE = "----\nx <1>\n----\n<1> first\n<1> second";
    private static final String HTML = " <div class=\"listingblock\">\n <div class=\"content\">\n <pre>x <b class=\"conum\">(1)</b></pre>\n </div>\n </div>\n <div class=\"colist arabic\">\n  <ol>\n   <li>\n<p>first</p>\n   </li>\n   <li>\n<p>second</p>\n   </li>\n  </ol>\n </div>\n";

    @Test
    void b10RetainsBothOriginalDescriptionsAndExactOutputsInBothProfilesAndPolicies() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final var ignore : List.of(false, true)) {
                final var warnings = new ArrayList<String>();
                final var seen = new ArrayList<Element>();
                final var document = parse(SOURCE, profile, ignore, warnings, seen);
                final var code = code(document);
                assertEquals(List.of(new CallOut(1, text("first")), new CallOut(1, text("second"))), code.callOuts());
                final var descriptions = seen.stream().filter(Text.class::isInstance).toList();
                assertEquals(2, descriptions.size());
                assertSame(descriptions.get(0), code.callOuts().get(0).text());
                assertSame(descriptions.get(1), code.callOuts().get(1).text());
                assertEquals(1, seen.stream().filter(e -> e == code).count());
                assertEquals(List.of("callout list item index: expected 2, got 1", "no callout found for <2>"), warnings);
                assertEquals(HTML, html(document));
                assertEquals("```\nx <1>\n```\n\n1. first\n1. second\n", markdown(document));
                final var origins = assertInstanceOf(CalloutParser.MarkerList.class, code.lineCallOuts().get(0));
                assertTrue(origins.marker(0));
                assertFalse(origins.marker(1));
                assertFalse(origins.xml(0));
                assertFalse(origins.xml(1));
                final var hooked = new HookedHtml();
                hooked.visit(document);
                assertEquals(List.of(1), hooked.markers);
            }
        }
    }

    @Test
    void resolverKeepsTheActualCallOutRecordsAndMetadataIsImmutable() {
        final var parser = new CalloutParser();
        final var first = new CallOut(1, text("first"));
        final var second = new CallOut(1, text("second"));
        final var lines = parser.resolve(parser.parse("x <1>\n"), List.of(first, second));
        assertSame(first, lines.get(0).get(0));
        assertSame(second, lines.get(0).get(1));
        assertThrows(UnsupportedOperationException.class, () -> lines.get(0).add(first));
        assertThrows(UnsupportedOperationException.class, () -> lines.add(List.of()));
        assertThrows(IllegalArgumentException.class, () -> new CalloutParser.MarkerList(List.of(first), List.of(), List.of(true)));
        assertThrows(IllegalArgumentException.class, () -> new CalloutParser.MarkerList(List.of(first), List.of(false), List.of()));
        final var oldConstructor = new CalloutParser.MarkerList(List.of(first, second), List.of(false, true));
        assertTrue(oldConstructor.marker(0));
        assertTrue(oldConstructor.marker(1));
        assertTrue(oldConstructor.xml(1));
    }

    @Test
    void xmlOriginsAndRepeatedSourceMarkersRemainIndependentOfDescriptionOnlyEntries() {
        final var document = parse("[source,xml]\n----\nx <!--1--> <1>\ny <1>\n----\n<1> first\n<1> second");
        final var code = code(document);
        final var first = assertInstanceOf(CalloutParser.MarkerList.class, code.lineCallOuts().get(0));
        assertEquals(3, first.size());
        assertTrue(first.xml(0));
        assertFalse(first.xml(1));
        assertFalse(first.xml(2));
        assertTrue(first.marker(0));
        assertFalse(first.marker(1));
        assertTrue(first.marker(2));
        assertSame(first.get(0), first.get(2));
        assertSame(first.get(0), code.lineCallOuts().get(1).get(0));
        assertEquals(2, code.callOuts().size());
        final var hooked = new HookedHtml();
        hooked.visit(document);
        assertEquals(List.of(1, 1, 1), hooked.markers);
        assertTrue(hooked.result().contains("x &lt;!--<b class=\"conum\">(1)</b>--&gt; <b class=\"conum\">(1)</b>\ny <b class=\"conum\">(1)</b>"));
        assertEquals("```xml\nx <1><1>\ny <1>\n```\n\n1. first\n1. second\n", markdown(document));
    }

    @Test
    void repeatedReferencesWithoutDuplicateDescriptionsRemainNormalAndSilent() {
        final var warnings = new ArrayList<String>();
        final var document = parse("----\nx <1> <1>\ny <1>\n----\n<1> first", Parser.SyntaxProfile.BROAD, false, warnings, new ArrayList<>());
        assertTrue(warnings.isEmpty());
        assertEquals(1, code(document).callOuts().size());
        final var hooked = new HookedHtml();
        hooked.visit(document);
        assertEquals(List.of(1, 1, 1), hooked.markers);
        assertEquals("```\nx <1><1>\ny <1>\n```\n\n1. first\n", markdown(document));
    }

    @Test
    void manualSameNumberListsStillEmitTwoMarkers() {
        final var first = new CallOut(1, text("first"));
        final var second = new CallOut(1, text("second"));
        final var code = new Code("x\n", Map.of(), false, List.of(List.of(first, second)));
        final var document = new Document(parse("").header(), new Body(List.of(code)));
        assertEquals(HTML.replace("x <b class=\"conum\">(1)</b>", "x <b class=\"conum\">(1)</b> <b class=\"conum\">(1)</b>"), html(document));
        assertEquals("```\nx <1><1>\n```\n\n1. first\n1. second\n", markdown(document));
        final var hooked = new HookedHtml();
        hooked.visit(document);
        assertEquals(List.of(1, 1), hooked.markers);
        assertTrue(CalloutParser.marker(code.lineCallOuts().get(0), 0));
        assertTrue(CalloutParser.marker(code.lineCallOuts().get(0), 1));
    }

    @Test
    void identicalDescriptionsRetainBothIdentitiesForConsumersWithoutChangingPublicDistinct() {
        final var seen = new ArrayList<Element>();
        final var document = parse(SOURCE.replace("second", "first"), Parser.SyntaxProfile.BROAD, false, new ArrayList<>(), seen);
        final var code = code(document);
        final var descriptions = seen.stream().filter(Text.class::isInstance).toList();
        assertNotSame(descriptions.get(0), descriptions.get(1));
        assertSame(descriptions.get(0), code.lineCallOuts().get(0).get(0).text());
        assertSame(descriptions.get(1), code.lineCallOuts().get(0).get(1).text());
        assertEquals(2, code.lineCallOuts().get(0).size());
        // Explicit public-model limitation, not Ruby parity: Code.callOuts() uses record equality + distinct().
        assertEquals(1, code.callOuts().size());
        assertEquals(2, CalloutParser.descriptions(code).size());
        assertSame(code.lineCallOuts().get(0).get(0), CalloutParser.descriptions(code).get(0));
        assertSame(code.lineCallOuts().get(0).get(1), CalloutParser.descriptions(code).get(1));
        assertThrows(UnsupportedOperationException.class, () -> CalloutParser.descriptions(code).clear());
        assertEquals(HTML.replace("second", "first"), html(document));
        assertEquals("```\nx <1>\n```\n\n1. first\n1. first\n", markdown(document));
    }

    @Test
    void equalManualDescriptionsKeepPublicDistinctAndActualManualMarkerSemantics() {
        final var first = new CallOut(1, text("first"));
        final var second = new CallOut(1, text("first"));
        final var code = new Code("x\n", Map.of(), false, List.of(List.of(first, second)));
        final var document = new Document(parse("").header(), new Body(List.of(code)));
        assertEquals(List.of(first), code.callOuts());
        assertEquals(List.of(first), CalloutParser.descriptions(code));
        assertEquals(HTML.replace("   <li>\n<p>second</p>\n   </li>\n", "")
                .replace("x <b class=\"conum\">(1)</b>", "x <b class=\"conum\">(1)</b> <b class=\"conum\">(1)</b>"), html(document));
        assertEquals("```\nx <1><1>\n```\n\n1. first\n", markdown(document));
    }

    @Test
    void unmatchedControlsKeepStrictIgnoreAndSilenceWithoutDuplicateItems() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final var source : List.of("----\nx <1>\n----\n<2> other", "----\nx <1> <2>\n----\n<1> first")) {
                final var warnings = new ArrayList<String>();
                final var failure = assertThrows(IllegalStateException.class, () -> parse(source, profile, false, warnings, new ArrayList<>()));
                assertInstanceOf(IllegalArgumentException.class, failure.getCause());
                assertTrue(failure.getCause().getMessage().startsWith("Invalid callout references"));
                assertTrue(warnings.isEmpty());
                final var ignored = code(parse(source, profile, true, warnings, new ArrayList<>()));
                assertEquals(source.contains("<2> other") ? List.of() : List.of(new CallOut(1, text("first"))), ignored.callOuts());
                assertTrue(warnings.isEmpty());
            }
        }
    }

    @Test
    void diagnosticsOnlyAddTheMissingExpectedMarkerWarningWhenItIsActuallyMissing() {
        final var warnings = new ArrayList<String>();
        parse("----\nx <1> <2>\n----\n<1> first\n<1> second\n<2> third", Parser.SyntaxProfile.BROAD, false, warnings, new ArrayList<>());
        assertEquals(List.of("callout list item index: expected 2, got 1"), warnings);
        warnings.clear();
        parse("----\nx <2>\n----\n<2> first", Parser.SyntaxProfile.BROAD, false, warnings, new ArrayList<>());
        assertTrue(warnings.isEmpty(), "nonduplicate numbering policy is unchanged");
    }

    @Test
    void foConsumerEmitsOnlySourceOccurrencesButKeepsBothDescriptionTexts() {
        final var fo = new FoRenderer();
        fo.visit(parse(SOURCE));
        final var result = fo.result();
        assertTrue(result.contains("x (1)"));
        assertFalse(result.contains("x (1) (1)"));
        assertTrue(result.indexOf("first") < result.indexOf("second"));
        assertTrue(result.contains("second"));
        final var manual = new Code("x\n", Map.of(), false, List.of(List.of(new CallOut(1, text("first")), new CallOut(1, text("second")))));
        fo.visit(new Document(parse("").header(), new Body(List.of(manual))));
        assertTrue(fo.result().contains("x (1) (1)"));
    }

    @Test
    void codeOptionsAndRetainedProgramsAreNotRebuiltByMarkerResolution() {
        final var document = parse("[source,java,role=demo,subs=\"specialcharacters,callouts\"]\n" + SOURCE);
        final var code = code(document);
        assertEquals("java", code.options().get("language"));
        assertEquals("demo", code.options().get("role"));
        assertEquals("specialcharacters,callouts", code.options().get("subs"));
        assertEquals(2, code.callOuts().size());
        assertEquals("```java\nx <1>\n```\n\n1. first\n1. second\n", markdown(document));
    }

    @Test
    void interleavedDescriptionsStayInSourceOrderEvenWhenMarkersHaveAnotherOrder() {
        for (final var markers : List.of("<1> <2>", "<2> <1>", "<2>\ny <1>")) {
            final var document = parse("----\nx " + markers + "\n----\n<1> first\n<2> middle\n<1> second");
            assertEquals(List.of(new CallOut(1, text("first")), new CallOut(2, text("middle")), new CallOut(1, text("second"))), code(document).callOuts());
            final var hooked = new HookedHtml();
            hooked.visit(document);
            assertEquals(markers.startsWith("<1>") ? List.of(1, 2) : List.of(2, 1), hooked.markers);
            assertEquals("```\nx " + markers.replace("<1> <2>", "<1><2>").replace("<2> <1>", "<2><1>") + "\n```\n\n1. first\n2. middle\n1. second\n", markdown(document));
        }
    }

    @Test
    void retainedOptionsKeepTheirProgramIdentityWhenCalloutOriginsAreAttached() {
        final var parsed = code(parse(SOURCE));
        final var entries = Map.of("language", "java", "role", "demo");
        final var program = new NormalSubstitutionProgram(
                "unused", Map.of(), Map.of(), List.of(), new TextScanner(),
                        new InlineLeafParser(), false, entries);
        final var options = NormalSubstitutionProgram.retain(entries, program);
        final var code = new Code(parsed.value(), options, false, parsed.lineCallOuts());
        assertSame(options, code.options());
        assertSame(program, NormalSubstitutionProgram.from(code.options()));
        assertEquals(entries, code.options());
        final var document = new Document(parse("").header(), new Body(List.of(code)));
        assertEquals("```java\nx <1>\n```\n\n1. first\n1. second\n", markdown(document));
        assertSame(program, NormalSubstitutionProgram.from(code.options()));
        assertEquals(entries, code.options());
    }

    private Document parse(final String source) {
        return parse(source, Parser.SyntaxProfile.BROAD, false, new ArrayList<>(), new ArrayList<>());
    }

    private Document parse(final String source, final Parser.SyntaxProfile profile, final boolean ignore,
                           final List<String> warnings, final List<Element> seen) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile).setWarning(warnings::add)
                .setGlobalAttributes(ignore ? Map.of("callout-mismatch", "ignore") : Map.of()))
                .parse(source, new Parser.ParserContext((ref, charset) -> Optional.empty(), (element, span) -> seen.add(element)));
    }

    private Code code(final Document document) {
        return assertInstanceOf(Code.class, document.body().children().get(0));
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }

    private static final class HookedHtml extends AsciidoctorLikeHtmlRenderer {
        private final List<Integer> markers = new ArrayList<>();

        private HookedHtml() {
            super(new Configuration().setAttributes(Map.of("noheader", "true")));
        }

        @Override
        protected String callOutMarker(final String icons, final int number, final boolean inList) {
            if (!inList) {
                markers.add(number);
            }
            return super.callOutMarker(icons, number, inList);
        }
    }
}
