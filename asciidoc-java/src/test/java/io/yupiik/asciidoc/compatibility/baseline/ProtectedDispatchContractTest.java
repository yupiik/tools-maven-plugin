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
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.preprocessor.ConditionalParser;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.parser.table.TableParser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProtectedDispatchContractTest {
    private static final ContentResolver EMPTY = (ref, encoding) -> Optional.empty();
    private static final Parser.ParserContext CONTEXT = new Parser.ParserContext(EMPTY);

    @Test
    void stringEntryPointInvokesPublicPathListHeaderAndBodyOverrides() {
        final var calls = new ArrayList<String>();
        final var parser = new Parser() {
            @Override
            public Document parse(final Path path, final List<String> lines, final ParserContext context) {
                calls.add("parse");
                return super.parse(path, lines, context);
            }

            @Override
            public Header parseHeader(final Path path, final Reader reader, final ParserContext context) {
                calls.add("header");
                return super.parseHeader(path, reader, context);
            }

            @Override
            public Body parseBody(final Reader reader, final ContentResolver resolver, final Map<String, String> attributes) {
                calls.add("body");
                return super.parseBody(reader, resolver, attributes);
            }
        };
        assertTrue(html(parser.parse("= Title\n\nplain", CONTEXT)).contains("plain"));
        assertEquals(List.of("parse", "header", "body"), calls);
    }

    @Test
    void includesRequireTheConfiguredResolver() {
        assertThrows(IllegalStateException.class, () -> new Parser().parse("include::missing.adoc[]", CONTEXT));
    }

    @Test
    void resolverRunsExactlyOnceForIncludedSource() {
        final var calls = new ArrayList<String>();
        final var rendered = html(new Parser().parse("include::part.adoc[]", new Parser.ParserContext((ref, encoding) -> {
            calls.add(ref);
            return Optional.of(List.of("included"));
        })));
        assertTrue(rendered.contains("included"));
        assertEquals(List.of("part.adoc"), calls);
    }

    @Test
    void publicBodyEntryStillAcceptsResolverOwnedIncludes() {
        final var body = new Parser().parseBody("include::part.adoc[]", new Parser.ParserContext((ref, encoding) -> Optional.of(List.of("included"))));
        assertEquals(List.of(new Text(List.of(), "included", Map.of())), body.children());
    }

    @Test
    void componentColumnGrammarIsUsedByActualParsing() {
        final var columns = new TableParser(new TextScanner()).columns("1,2");
        final var body = new Parser().parseBody("[cols=\"1,2\"]\n|===\n|left |right\n|===", CONTEXT);
        assertEquals(columns, assertInstanceOf(Table.class, body.children().get(0)).columns());
    }

    @Test
    void conditionalComponentAcceptsItsOwnScannerAndRuleOverride() {
        final var calls = new ArrayList<String>();
        final var scanner = new TextScanner();
        final var conditional = new ConditionalParser(scanner, new ParserSibling(Map.of(), scanner), Map.of(), message -> { }) {
            @Override
            protected String ifevalCondition(final String target, final String enclosed) {
                calls.add(enclosed);
                return super.ifevalCondition(target, enclosed);
            }
        };
        final var reader = new Reader(List.of("ifeval::[1 == 1]", "visible", "endif::[]"));
        conditional.evaluate(reader, Integer.MAX_VALUE, new java.util.HashMap<>());
        assertEquals(List.of("1 == 1"), calls);
        assertEquals("visible", reader.nextLine());
    }

    @Test
    void sourceListenerReceivesReturnedIdentityAndPhysicalSpan() {
        final var elements = new ArrayList<Element>();
        final var spans = new ArrayList<SourceSpan>();
        final var document = new Parser().parse("plain", new Parser.ParserContext(EMPTY, (element, span) -> {
            elements.add(element);
            spans.add(span);
        }));
        assertSame(document.body().children().get(0), elements.get(0));
        assertEquals(List.of(new SourceSpan(null, 1, 1, "plain")), spans);
    }

    @Test
    void includedSourceRetainsItsListener() {
        final var spans = new ArrayList<SourceSpan>();
        final var result = html(new Parser().parse("include::part.adoc[]", new Parser.ParserContext((ref, encoding) -> Optional.of(List.of("sub-reader-content")), (element, span) -> spans.add(span))));
        assertTrue(result.contains("sub-reader-content"));
        assertEquals(List.of(new SourceSpan(null, 1, 1, "sub-reader-content")), spans);
    }

    @Test
    void ordinaryInlineStyleUsesComponentAnchorPolicy() {
        final var rendered = html(new Parser().parse("*bold*", CONTEXT));
        assertTrue(rendered.contains("<strong>bold</strong>"));
    }

    private static String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }
}
