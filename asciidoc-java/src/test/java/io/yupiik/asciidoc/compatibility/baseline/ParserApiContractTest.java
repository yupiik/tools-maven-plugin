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
package io.yupiik.asciidoc.compatibility.baseline;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.asciidoc.renderer.Visitor;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Executable source/API contracts, not a claim of binary compatibility with an old artifact. */
class ParserApiContractTest {
    private static final ContentResolver EMPTY = (ref, encoding) -> Optional.empty();
    private static final Parser.ParserContext CONTEXT = new Parser.ParserContext(EMPTY);
    private static final String DOCUMENT = "= Title\n\nPlain text.\n";

    @Test
    void allDocumentOverloadsAgreeAndDoNotCloseCallerReader() throws Exception {
        final var parser = new Parser();
        final var expected = parser.parse(DOCUMENT, CONTEXT);
        assertEquals("Title", expected.header().title());
        assertEquals("Plain text.", text(expected.body()));
        final var path = Path.of("virtual", "document.adoc");
        assertEquals(expected, parser.parse(DOCUMENT.lines().toList(), CONTEXT));
        assertEquals(expected, parser.parse(path, DOCUMENT.lines().toList(), CONTEXT));
        try (final var reader = new BufferedReader(new StringReader(DOCUMENT))) {
            assertEquals(expected, parser.parse(reader, CONTEXT));
            assertEquals(-1, reader.read(), "The parser must not close the caller-owned reader");
        }
        try (final var reader = new BufferedReader(new StringReader(DOCUMENT))) {
            assertEquals(expected, parser.parse(path, reader, CONTEXT));
            assertEquals(-1, reader.read());
        }
    }

    @Test
    void allHeaderOverloadsAgree() {
        final var parser = new Parser();
        final var lines = List.of("= Title", ":key: value", "", "body");
        final var expected = parser.parseHeader(new Reader(lines));
        assertEquals("Title", expected.title());
        assertEquals("value", expected.attributes().get("key"));
        assertEquals(expected, parser.parseHeader(new Reader(lines), CONTEXT));
        assertEquals(expected, parser.parseHeader(Path.of("virtual.adoc"), new Reader(lines), CONTEXT));
    }

    @Test
    void allBodyOverloadsAgreeAndKeepReaderOwnership() throws Exception {
        final var parser = new Parser();
        final var expected = parser.parseBody("Plain text.", CONTEXT);
        assertEquals("Plain text.", text(expected));
        assertEquals(expected, parser.parseBody(new Reader(List.of("Plain text.")), EMPTY));
        assertEquals(expected, parser.parseBody(new Reader(List.of("Plain text.")), EMPTY, Map.of()));
        try (final var reader = new BufferedReader(new StringReader("Plain text."))) {
            assertEquals(expected, parser.parseBody(reader, CONTEXT));
            assertEquals(-1, reader.read());
        }
    }

    @Test
    void constructorsAndConfigurationRemainUsable() {
        final var configuration = new Parser.Configuration();
        assertSame(configuration, configuration.setGlobalAttributes(Map.of("key", "value")));
        assertSame(configuration, configuration.setWarning(null));
        assertEquals(Map.of("key", "value"), configuration.getGlobalAttributes());
        assertNotNull(configuration.getWarning());
        final var expected = new Parser(Map.of("key", "value")).parseBody("{key}", CONTEXT);
        assertEquals("value", text(expected));
        assertEquals(expected, new Parser(configuration).parseBody("{key}", CONTEXT));
        assertSame(configuration, configuration.setGlobalAttributes(null));
        assertEquals(Map.of(), configuration.getGlobalAttributes());
        assertEquals(new Parser().parseBody("plain", CONTEXT), new Parser(Map.of()).parseBody("plain", CONTEXT));
    }

    @Test
    void nullDefaultsAreAbsentAcrossParsingAndRendering() {
        final var defaults = new HashMap<String, String>();
        defaults.put("absent", null);
        defaults.put("present", "value");
        defaults.put("blank", "");
        final var direct = new Parser(defaults);
        final var configured = new Parser(new Parser.Configuration().setGlobalAttributes(defaults));
        defaults.put("present", "changed");
        final var input = "Values: {absent}, {present}, <{blank}>.";
        final var expected = render(new Parser(Map.of("present", "value", "blank", "")), input);
        assertTrue(expected.contains("Values: {absent}, value, &lt;&gt;."), expected);
        for (final var parser : List.of(direct, configured)) {
            assertEquals(expected, render(parser, input));
        }
    }

    private String render(final Parser parser, final String input) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
        renderer.visit(parser.parse(input, CONTEXT));
        return renderer.result();
    }

    @Test
    void resolverIsTheAuthorityEvenWhenARealFileExists(@TempDir final Path directory) throws Exception {
        final var file = directory.resolve("private.adoc");
        Files.writeString(file, "MUST NOT BE READ");
        final var requested = new ArrayList<String>();
        final var document = new Parser().parse("include::" + file + "[]", new Parser.ParserContext((ref, encoding) -> {
            requested.add(ref);
            return Optional.of(List.of("Resolver-owned content"));
        }));
        assertEquals(List.of(file.toString()), requested);
        assertEquals("Resolver-owned content", text(document.body()));
        assertThrows(IllegalStateException.class, () -> new Parser().parse("include::" + file + "[]", CONTEXT),
                "A missing resolver result must not fall through to the filesystem");
    }

    @Test
    void remoteLookingIncludesStillUseOnlyTheSuppliedResolver() {
        final var requested = new ArrayList<String>();
        final var document = new Parser().parse("include::https://example.invalid/private.adoc[]", new Parser.ParserContext((ref, encoding) -> {
            requested.add(ref);
            return Optional.of(List.of("No network required"));
        }));
        assertEquals(List.of("https://example.invalid/private.adoc"), requested);
        assertEquals("No network required", text(document.body()));
    }

    @Test
    void includeEncodingIsPassedToResolver() {
        final var calls = new ArrayList<String>();
        final var document = new Parser().parse("include::part.adoc[encoding=ISO-8859-1]", new Parser.ParserContext((ref, encoding) -> {
            assertEquals(StandardCharsets.ISO_8859_1, encoding);
            calls.add(ref);
            return Optional.of(List.of("included"));
        }));
        assertEquals(List.of("part.adoc"), calls);
        assertEquals("included", text(document.body()));
    }

    @Test
    void relativeResolverReceivesNestedEnclosingDocuments() {
        final var root = Path.of("virtual", "root.adoc");
        final var child = Path.of("virtual", "partials", "child.adoc");
        final var requests = new ArrayList<String>();
        final RelativeContentResolver resolver = (parent, ref, encoding) -> {
            requests.add(parent + " -> " + ref);
            return switch (ref) {
                case "partials/child.adoc" -> Optional.of(new RelativeContentResolver.Resolved(child, List.of("include::leaf.adoc[]")));
                case "leaf.adoc" -> Optional.of(new RelativeContentResolver.Resolved(child.resolveSibling("leaf.adoc"), List.of("leaf")));
                default -> throw new AssertionError(ref);
            };
        };
        final var result = new Parser().parse(root, List.of("include::partials/child.adoc[]"), new Parser.ParserContext(resolver));
        // The baseline body entry point does not propagate the top-level Path into doParse.
        // Do not bless that gap as a contract: only nested enclosing-path propagation is asserted here.
        assertEquals(2, requests.size());
        assertTrue(requests.get(0).endsWith(" -> partials/child.adoc"));
        assertEquals(child + " -> leaf.adoc", requests.get(1));
        assertEquals("leaf", text(result.body()));
    }

    @Test
    void localResolverFactoryAndRelativeFactoryRetainTheirContracts(@TempDir final Path directory) throws Exception {
        Files.writeString(directory.resolve("part.adoc"), "first\nsecond\n");
        assertEquals(Optional.of(List.of("first", "second")), ContentResolver.of(directory).resolve("part.adoc", StandardCharsets.UTF_8));
        final var resolved = RelativeContentResolver.of(directory).resolve(null, "part.adoc", StandardCharsets.UTF_8).orElseThrow();
        assertEquals(directory.resolve("part.adoc"), resolved.path());
        assertEquals(List.of("first", "second"), resolved.content());
        assertEquals(Optional.empty(), ContentResolver.of(directory).resolve("missing.adoc", StandardCharsets.UTF_8));
    }

    @Test
    void optionalMissingIncludeReportsWarningRatherThanPretendingContentWasPresent() {
        final var warnings = new ArrayList<String>();
        final var parser = new Parser(new Parser.Configuration().setWarning(warnings::add));
        final var result = parser.parse("include::missing.adoc[opts=optional]\n\nVisible", CONTEXT);
        assertEquals("Visible", text(result.body()));
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("missing.adoc"));
    }

    @Test
    void sourceListenerSeesTheReturnedElementAndPhysicalSource() {
        final var elements = new ArrayList<Element>();
        final var spans = new ArrayList<SourceSpan>();
        final var path = Path.of("virtual.adoc");
        final var result = new Parser().parse(path, List.of("= Title", "", "Plain text."), new Parser.ParserContext(EMPTY, (element, span) -> {
            elements.add(element);
            spans.add(span);
        }));
        assertEquals(1, elements.size());
        assertSame(result.body().children().get(0), elements.get(0));
        assertEquals(List.of(new SourceSpan(path, 3, 3, "Plain text.")), spans);
        assertSame(EMPTY, CONTEXT.resolver());
        assertNull(CONTEXT.sourceListener());
    }

    @Test
    void sameParserDoesNotLeakDocumentAttributesOrResolversAcrossCalls() {
        final var parser = new Parser();
        final var first = parser.parse("= First\n:private: yes\n\ninclude::part.adoc[]", new Parser.ParserContext((ref, encoding) -> Optional.of(List.of("first"))));
        final var second = parser.parse("= Second\n\nifdef::private[]\nLEAK\nendif::[]\n\ninclude::part.adoc[]", new Parser.ParserContext((ref, encoding) -> Optional.of(List.of("second"))));
        assertEquals("first", text(first.body()));
        assertEquals("second", text(second.body()));
        assertFalse(second.header().attributes().containsKey("private"));
    }

    @Test
    void failedParseAndFailedListenerDoNotPoisonNextCall() {
        final var parser = new Parser();
        assertThrows(IllegalStateException.class, () -> parser.parse("include::missing.adoc[]", CONTEXT));
        assertThrows(IllegalStateException.class, () -> parser.parse("plain", new Parser.ParserContext(EMPTY, (element, span) -> {
            throw new IllegalArgumentException("listener failure");
        })));
        assertEquals("recovered", text(parser.parse("recovered", CONTEXT).body()));
    }

    @Test
    void independentConcurrentCallsHaveIndependentResolvers() throws Exception {
        final var parser = new Parser();
        final var executor = Executors.newFixedThreadPool(2);
        try {
            final var tasks = List.<Callable<String>>of(
                    () -> text(parser.parse("include::part.adoc[]", new Parser.ParserContext((ref, encoding) -> Optional.of(List.of("left")))).body()),
                    () -> text(parser.parse("include::part.adoc[]", new Parser.ParserContext((ref, encoding) -> Optional.of(List.of("right")))).body()));
            final var results = executor.invokeAll(tasks);
            assertEquals("left", results.get(0).get());
            assertEquals("right", results.get(1).get());
        } finally {
            executor.shutdownNow();
        }
    }

    private static String text(final Body body) {
        final var text = new StringBuilder();
        new Visitor<Void>() {
            @Override
            public void visitText(final Text element) {
                text.append(element.value());
            }
        }.visitBody(body);
        return text.toString();
    }
}
