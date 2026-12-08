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
package io.yupiik.asciidoc.parser.conditionalfinalization;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.engine.SourceStream;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.preprocessor.ConditionalParser;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Remaining released-report gaps, not an inventory or a new syntax policy. */
public class ConditionalFinalizationTest {
    private static final String UNMATCHED = "Unmatched preprocessor directive: 'endif::[]'";

    private record SourceCase(String name, String input, Map<String, String> globals,
                              List<String> paragraphs, List<String> warnings) {
        @Override
        public String toString() {
            return name;
        }
    }

    private static SourceCase source(final String name, final String input, final String... paragraphs) {
        return new SourceCase(name, input, Map.of(), List.of(paragraphs), List.of());
    }

    private static SourceCase malformed(final String name, final String directive, final boolean endif) {
        return new SourceCase(name, directive + "\nkept" + (endif ? "\nendif::[]" : ""), Map.of(), List.of("kept"),
                endif ? List.of(missing(directive), UNMATCHED) : List.of(missing(directive)));
    }

    private static String missing(final String line) {
        return "Malformed preprocessor directive, missing target: '" + line.stripTrailing() + "'";
    }

    private static Stream<SourceCase> sources() {
        return Stream.of(
                malformed("ifdef-empty", "ifdef::[]", true),
                malformed("ifndef-empty", "ifndef::[]", true),
                malformed("ifdef-inline", "ifdef::[inline]", false),
                malformed("ifndef-inline", "ifndef::[inline]", false),
                malformed("ifdef-trailing-space", "ifdef::[]  ", true),
                malformed("ifndef-trailing-space", "ifndef::[]\t", true),
                malformed("ifdef-inline-space", "ifdef::[inline]  ", false),
                malformed("ifndef-inline-space", "ifndef::[inline]\t", false),
                new SourceCase("space-target", "ifdef:: []\nkept\nendif::[]", Map.of(),
                        List.of("ifdef:: []\nkept"), List.of(UNMATCHED)),
                new SourceCase("tab-target", "ifndef::\t[]\nkept\nendif::[]", Map.of(),
                        List.of("ifndef::\t[]\nkept"), List.of(UNMATCHED)),
                source("space-inside-target", "ifdef::a b[kept]", "ifdef::a b[kept]"),
                source("tab-inside-target", "ifndef::a\tb[kept]", "ifndef::a\tb[kept]"),
                source("ifdef-incomplete-tail", "ifdef::[] trailing\nkept", "ifdef::[] trailing\nkept"),
                source("ifndef-incomplete-tail", "ifndef::[inline] trailing\nkept", "ifndef::[inline] trailing\nkept"),
                source("escaped-missing-ifdef", "\\ifdef::[]\nkept", "ifdef::[]\nkept"),
                source("escaped-missing-ifndef", "\\ifndef::[inline]\nkept", "ifndef::[inline]\nkept"),
                new SourceCase("anonymous-endif", "endif::[]\nafter", Map.of(), List.of("after"), List.of(UNMATCHED)),
                source("missing-in-dropped-branch", "ifdef::absent[]\nifdef::[]\nendif::[]\nafter", "after"),
                new SourceCase("missing-in-held-branch", ":yes:\n\nifdef::yes[]\nifndef::[]\nkept\nendif::[]", Map.of(),
                        List.of("kept"), List.of(missing("ifndef::[]"))),
                source("nested-inline-no-reexecution", ":yes:\n\nifdef::yes[ifndef::yes[*x* {counter:seq}]]\n\nnext {counter:seq}",
                        "ifndef::yes[<strong>x</strong> 1]", "next 2"),
                new SourceCase("configured-header-unset-ifndef", ":yes!:\n\nifndef::yes[kept]", Map.of("yes", "configured"), List.of("kept"), List.of()),
                new SourceCase("configured-header-unset-ifdef", ":yes!:\n\nifdef::yes[dropped]", Map.of("yes", "configured"), List.of(), List.of()),
                new SourceCase("configured-header-reassignment", ":yes!:\n:yes: local\n\nifdef::yes[kept]\nifndef::yes[dropped]", Map.of("yes", "configured"), List.of("kept"), List.of()),
                new SourceCase("configured-body-unset", "before\n\n:yes!:\n\nifndef::yes[kept]\nifdef::yes[dropped]", Map.of("yes", "configured"), List.of("before", "kept"), List.of()),
                new SourceCase("configured-body-reassignment", "before\n\n:yes!:\n:yes: local\n\nifdef::yes[kept]", Map.of("yes", "configured"), List.of("before", "kept"), List.of()),
                new SourceCase("configured-header-override", ":yes: local\n\nifeval::[\"{yes}\" == \"local\"]\nkept\nendif::[]", Map.of("yes", "configured"), List.of("kept"), List.of()),
                new SourceCase("missing-in-header", ":yes:\nifdef::[]\n:other: value\n\nafter", Map.of(), List.of("after"), List.of(missing("ifdef::[]"))),
                new SourceCase("one-warning-no-resolver-replay", "ifdef::[]\ninclude::part.adoc[]", Map.of(), List.of("included"), List.of(missing("ifdef::[]"))),
                source("header-preview-counter", ":n: {counter:seq}\n\nifeval::[{n} == 1]\nkept\nendif::[]\n\nnext {counter:seq}", "kept", "next 2"),
                source("no-eager-body-counter", "first {counter:seq}\n\n:yes:\n\nifdef::yes[next {counter:seq}]", "first 1", "next 2"),
                source("comment-isolation", "////\nifdef::[]\nendif::[]\n////\nafter", "after"),
                new SourceCase("configured-unset-ifeval", ":yes!:\n\nifeval::[\"{yes}\" == \"\"]\nkept\nendif::[]", Map.of("yes", "configured"), List.of("kept"), List.of()),
                new SourceCase("configured-default-absence", "ifdef::yes[kept]", Map.of("yes", "configured"), List.of("kept"), List.of()),
                source("header-inline-counter-not-replayed", ":yes:\nifdef::yes[first {counter:seq}]\n\nnext {counter:seq}", "first 1", "next 2"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("sources")
    public void exactSourcesInBothProfiles(final SourceCase test) throws Exception {
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var warnings = new ArrayList<String>();
            final var calls = new ArrayList<String>();
            final var spans = new ArrayList<SourceSpan>();
            final RelativeContentResolver resolver = (parent, ref, charset) -> {
                calls.add(ref);
                return Optional.of(new RelativeContentResolver.Resolved(Path.of("virtual", ref), List.of("included")));
            };
            final var parser = parser(profile, test.globals(), warnings);
            final var document = parser.parse(test.input(), new Parser.ParserContext(resolver, (element, span) -> spans.add(span)));
            capture(test.name(), profile, test.input(), document, warnings, spans, calls);
            final var expected = test.name().equals("space-target") ?
                    " <div class=\"dlist\">\n  <dl>\n    <dt class=\"hdlist1\">ifdef</dt>\n    <dd>\n<p>[]\nkept</p>\n</dd>\n  </dl>\n </div>\n" :
                    paragraphs(test.paragraphs());
            assertEquals(expected, html(document), profile + ": " + test.name());
            assertEquals(test.warnings(), warnings, profile + ": " + test.name());
            assertEquals(test.name().equals("one-warning-no-resolver-replay") ? List.of("part.adoc") : List.of(), calls);
            if (test.name().equals("configured-header-unset-ifndef") || test.name().equals("configured-header-unset-ifdef")) {
                assertEquals(Map.of("authorcount", "0"), document.header().attributes());
                assertTrue(AttributeEnvironment.isExplicitlyUnset(document.header().attributes(), "yes"));
            } else if (test.name().equals("configured-header-reassignment")) {
                assertEquals("local", document.header().attributes().get("yes"));
                assertFalse(AttributeEnvironment.isExplicitlyUnset(document.header().attributes(), "yes"));
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    public void exactOldTableSourcesHaveNoSyntheticTerminator(final Parser.SyntaxProfile profile) throws Exception {
        final var inputs = List.of("|===\n|x\nifdef::[]\n|y\nendif::[]\n|===",
                "|===\n|x\nifdef::a b[]\n|y\nendif::[]\n|===",
                "|===\n|x\nifdef::a[ ]\n|y\nendif::[]\n|z\n|===");
        for (int i = 0; i < inputs.size(); i++) {
            final var warnings = new ArrayList<String>();
            final var document = parser(profile, i == 2 ? Map.of() : Map.of("a", ""), warnings)
                    .parse(inputs.get(i), new Parser.ParserContext(null));
            capture("old-table-" + i, profile, inputs.get(i), document, warnings, List.of(), List.of());
            final var rows = new ArrayList<List<Element>>();
            rows.add(List.of(text(i == 1 ? "x\nifdef::a b[]" : "x")));
            rows.add(List.of(text("y")));
            if (i == 2) {
                rows.add(List.of(text("z")));
            }
            assertEquals(new Body(List.of(new Table(rows, Map.of()))), document.body());
            assertEquals(i == 0 ? List.of(missing("ifdef::[]"), UNMATCHED) : List.of(UNMATCHED), warnings);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    public void headerOnlyUnsetAndRecoveryPreserveProvenance(final Parser.SyntaxProfile profile) {
        final var warnings = new ArrayList<String>();
        final var parser = parser(profile, Map.of("yes", "configured"), warnings);
        final var reader = new Reader(List.of(":yes!:", "ifdef::[]", "endif::[]", "ifndef::yes[:kept: true]", "", "body"));
        final var header = parser.parseHeader(reader);
        assertEquals("true", header.attributes().get("kept"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(header.attributes(), "yes"));
        assertEquals(List.of(missing("ifdef::[]"), UNMATCHED), warnings);
        assertEquals(List.of("", "body"), reader.getNextLines());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    public void includedUnsetAndReassignmentDoNotReplayResolver(final Parser.SyntaxProfile profile) {
        final var warnings = new ArrayList<String>();
        final var calls = new ArrayList<String>();
        final RelativeContentResolver resolver = (parent, ref, charset) -> {
            calls.add(ref);
            return Optional.of(new RelativeContentResolver.Resolved(Path.of(ref), List.of(":yes!:")));
        };
        final var document = parser(profile, Map.of("yes", "configured"), warnings).parse(
                "include::part.adoc[]\n\nifndef::yes[kept]\n\n:yes: local\n\nifdef::yes[again]", new Parser.ParserContext(resolver));
        assertEquals(paragraphs(List.of("kept", "again")), html(document));
        assertEquals(List.of("part.adoc"), calls);
        assertEquals(List.of(), warnings);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    public void bodyOnlyAndVerbatimKeepUnsetContext(final Parser.SyntaxProfile profile) {
        final var warnings = new ArrayList<String>();
        final var parser = parser(profile, Map.of("yes", "configured"), warnings);
        final var attributes = AttributeEnvironment.copyOf(Map.of());
        attributes.remove("yes");
        final var body = parser.parseBody(new Reader(List.of("ifndef::yes[kept]", "ifdef::yes[dropped]")), null, attributes);
        assertEquals(new Body(List.of(text("kept"))), body);
        final var document = parser.parse(":yes!:\n\n----\n:yes: fake\nifndef::yes[kept]\nifdef::yes[dropped]\n----", new Parser.ParserContext(null));
        assertTrue(html(document).contains(":yes: fake\nkept"), html(document));
        assertFalse(html(document).contains("dropped"));
        assertEquals(List.of(), warnings);
    }

    @Test
    public void boundedMalformedRecoveryDropsOnlyCompleteMissingTargets() {
        final var scanner = new TextScanner();
        final var warnings = new ArrayList<String>();
        final var parser = new ConditionalParser(scanner, new ParserSibling(Map.of(), scanner), Map.of(), warnings::add);
        final var source = List.of("ifdef::[]", "ifndef::[inline]", "ifdef:: []", "ifdef::a b[]", "endif::[]", "tail");
        final var reader = new Reader(source, null, (element, span) -> { });
        parser.evaluate(reader, source.size(), Map.of());
        assertEquals(List.of("ifdef:: []", "ifdef::a b[]", "tail"), reader.getNextLines());
        assertEquals(source, reader.getOriginalLines());
        assertEquals(List.of(missing("ifdef::[]"), missing("ifndef::[inline]"), UNMATCHED), warnings);
        final var comment = new Reader(source);
        parser.evaluate(comment, source.size(), Map.of(), ConditionalParser.ReadContext.COMMENT);
        assertEquals(source, comment.getNextLines());
        assertEquals(3, warnings.size());
    }

    @Test
    public void boundedPreviewCopiesUnsetAndReassignmentWithoutMutatingCaller() {
        final var scanner = new TextScanner();
        final var warnings = new ArrayList<String>();
        final var conditional = new ConditionalParser(scanner, new ParserSibling(Map.of(), scanner), Map.of("yes", "configured"), warnings::add);
        final var attributes = AttributeEnvironment.copyOf(Map.of());
        attributes.remove("yes");
        final var reader = new Reader(List.of(":other: value", "ifndef::yes[kept]", ":yes: local", "ifdef::yes[again]"));
        conditional.evaluate(reader, 4, attributes);
        assertEquals(List.of(":other: value", "kept", ":yes: local", "again"), reader.getNextLines());
        assertTrue(AttributeEnvironment.isExplicitlyUnset(attributes, "yes"));
        assertEquals(Map.of(), attributes);
        assertEquals(List.of(), warnings);
    }

    @Test
    public void filteredProjectionCarriesExpandedStageInputAndPhysicalDirectiveRecursively() {
        final var scanner = new TextScanner();
        final var conditional = new ConditionalParser(scanner, new ParserSibling(Map.of(), scanner), Map.of(), message -> { });
        final var stream = new SourceStream(scanner, new ParserSibling(Map.of(), scanner), conditional, Map.of(), message -> { });
        final var raw = "ifdef::yes[* item {counter:seq}]";
        final var source = (SourceStream.SourceReader) stream.expand(new Reader(List.of("ifdef::absent[drop]", raw), null,
                (element, span) -> { }), new IncludeState(0, false), Map.of("yes", ""),
                                null,
                                null, null);
        assertEquals(List.of("* item {counter:seq}"), source.getNextLines());
        assertEquals("* item {counter:seq}", source.sourceLine(0));
        assertEquals(new SourceSpan(null, 2, 2, raw), source.span(2, 2));
        final var child = source.project(List.of("item {counter:seq}"), List.of(0), true);
        final var grandchild = child.project(List.of("item {counter:seq}"), List.of(0), false);
        for (final var reader : List.of(child, grandchild)) {
            assertEquals(List.of("item {counter:seq}"), reader.getNextLines());
            assertEquals("item {counter:seq}", reader.sourceLine(0));
            assertEquals(new SourceSpan(null, 1, 1, raw), reader.span(1, 1));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    public void listTableAndIncludeCountersExecuteOnceWithRawSourceCallbacks(final Parser.SyntaxProfile profile) throws Exception {
        final var inputs = List.of(":yes:\n\nifdef::absent[drop]\nifdef::yes[* item {counter:seq}]\n\nnext {counter:seq}",
                ":yes:\n\n|===\n|x\nifdef::yes[cell {counter:seq}]\n|===\n\nnext {counter:seq}",
                ":yes:\n\ninclude::part.adoc[]\n\nnext {counter:seq}");
        for (int i = 0; i < inputs.size(); i++) {
            final var spans = new ArrayList<SourceSpan>();
            final var calls = new ArrayList<String>();
            final var warnings = new ArrayList<String>();
            final RelativeContentResolver resolver = (parent, ref, charset) -> {
                calls.add(ref);
                return Optional.of(new RelativeContentResolver.Resolved(Path.of("part.adoc"), List.of("ifdef::yes[* item {counter:seq}]")));
            };
            final var document = parser(profile, Map.of(), warnings).parse(inputs.get(i),
                    new Parser.ParserContext(resolver, (element, span) -> spans.add(span)));
            capture("counter-consumer-" + i, profile, inputs.get(i), document, warnings, spans, calls);
            final var result = html(document);
            assertTrue(result.contains(i == 1 ? "x\ncell 1" : "item 1"), result);
            assertTrue(result.contains("next 2"), result);
            assertFalse(result.contains("ifdef::"), result);
            assertEquals(List.of(), warnings);
            assertEquals(i == 2 ? List.of("part.adoc") : List.of(), calls);
            assertTrue(spans.stream().anyMatch(span -> span.source().contains("ifdef::yes[")), spans.toString());
        }
    }

    private static Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private static Parser parser(final Parser.SyntaxProfile profile, final Map<String, String> globals, final List<String> warnings) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile).setGlobalAttributes(globals).setWarning(warnings::add));
    }

    private static String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private static String paragraphs(final List<String> contents) {
        final var result = new StringBuilder();
        for (final var content : contents) {
            result.append(" <div class=\"paragraph\">\n <p>").append(content).append("</p>\n </div>\n");
        }
        return result.toString();
    }

    private static void capture(final String name, final Parser.SyntaxProfile profile, final String input, final Document document,
                                final List<String> warnings, final List<SourceSpan> spans, final List<String> calls) throws Exception {
        final var root = System.getProperty("conditional.evidence");
        if (root == null) {
            return;
        }
        final var directory = Path.of(root, name, profile.name());
        Files.createDirectories(directory);
        Files.writeString(directory.resolve("input.adoc"), input);
        Files.writeString(directory.resolve("actual.ast"), document.toString());
        Files.writeString(directory.resolve("actual.html"), html(document));
        Files.writeString(directory.resolve("diagnostics.txt"), warnings.toString());
        Files.writeString(directory.resolve("source-spans.txt"), spans.toString());
        Files.writeString(directory.resolve("resolver-calls.txt"), calls.toString());
    }
}
