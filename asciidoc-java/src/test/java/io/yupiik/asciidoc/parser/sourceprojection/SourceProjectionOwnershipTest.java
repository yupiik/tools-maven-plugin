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
package io.yupiik.asciidoc.parser.sourceprojection;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.engine.SourceStream;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.preprocessor.ConditionalParser;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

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
import static org.junit.jupiter.api.Assertions.fail;

public class SourceProjectionOwnershipTest {
    private static final Path FILE = Path.of("virtual", "root.adoc");

    @Test
    void ordinaryProjectionOwnsCallerListsAndIndependentMutableReaders() {
        final var parent = source(List.of("first", "second"));
        final var lines = new ArrayList<>(List.of("item first", "item second"));
        final var offsets = new ArrayList<>(List.of(0, 1));
        final var child = parent.project(lines, offsets, true);
        final var sibling = parent.project(lines, offsets, false);
        lines.set(0, "caller rewrite");
        lines.clear();
        offsets.clear();
        assertEquals("item first", child.nextLine());
        child.setPreviousValue("child rewrite");
        child.getNextLines().set(0, "child second");
        assertEquals("item first", child.sourceLine(0));
        assertEquals(List.of("item first", "item second"), child.getOriginalLines());
        assertEquals("item first", sibling.nextLine());
        assertEquals("item second", sibling.nextLine());
        assertEquals("first", parent.nextLine());
        assertTrue(child.listItem());
        assertFalse(sibling.listItem());
        child.resetOffset();
        assertEquals("child rewrite", child.nextLine());
        assertEquals("child second", child.nextLine());
        assertEquals(new SourceSpan(FILE, 1, 2, "item first\nitem second"), child.span(1, 2));
    }

    @Test
    void immutableEmptyAndForwardReadInputsRemainSupported() {
        final var parent = source(List.of("one", "two", "three"));
        assertEquals("one", parent.nextLine());
        final var child = parent.project(List.of("two", "three"), List.of(1, 2), false);
        assertEquals("two", parent.nextLine());
        assertEquals("two", child.nextLine());
        assertEquals("two", child.sourceLine(0));
        assertEquals("three", child.nextLine());
        assertNull(child.nextLine());
        assertNull(parent.project(List.of(), List.of(), true).nextLine());
    }

    @Test
    void conditionalCopyIsLazyEvenWhenFirstRewriteIsNotTheFirstLine() {
        final var parent = source(List.of("plain", "ifdef::on[* physical]", "ifdef::on[second physical]"));
        final var lines = new ArrayList<>(List.of("plain body", "stripped body", "second body"));
        final var child = parent.project(lines, List.of(0, 1, 2), true);
        assertEquals(List.of("plain body", "stripped body", "second body"), lines);
        lines.clear();
        assertEquals(List.of("plain body", "stripped body", "second body"), child.getNextLines());
        assertEquals(List.of("plain body", "ifdef::on[* physical]", "ifdef::on[second physical]"), child.getOriginalLines());
        assertEquals("stripped body", child.sourceLine(1));
        assertEquals(new SourceSpan(FILE, 2, 2, "ifdef::on[* physical]"), child.originAtOffset(1));
        final var nested = child.project(List.of("nested"), List.of(1), false);
        assertEquals("nested", nested.nextLine());
        assertEquals("nested", nested.sourceLine(0));
        assertEquals("ifdef::on[* physical]", nested.getOriginalLines().get(0));
        child.getNextLines().set(1, "child only");
        assertEquals("nested", nested.sourceLine(0));
        assertEquals("* physical", parent.sourceLine(1));
    }

    @Test
    void conditionalAtFirstOffsetAndUnknownOffsetRetainDefensiveBoundary() {
        final var parent = source(List.of("ifdef::on[physical]"));
        final var child = parent.project(List.of("body", "synthetic"), List.of(0, -1), false);
        assertEquals(List.of("body", "synthetic"), child.getNextLines());
        assertEquals(List.of("ifdef::on[physical]", "synthetic"), child.getOriginalLines());
        assertEquals("body", child.sourceLine(0));
        assertEquals("synthetic", child.sourceLine(1));
    }

    @Test
    void includeCodeListTableAndUnsetScopesKeepCallbacksAndVirtualDispatch() {
        final var resolutions = new ArrayList<String>();
        final var included = Path.of("virtual", "part.adoc");
        final var includedLines = new ArrayList<>(List.of("included {value}", "", "* child {value}"));
        final RelativeContentResolver resolver = (parent, ref, charset) -> {
            resolutions.add(ref);
            return Optional.of(new RelativeContentResolver.Resolved(included, includedLines));
        };
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var parser = new DispatchParser(Map.of("hidden", "GLOBAL"));
        final var input = new ArrayList<>(List.of(("""
                = Title
                :on:
                :hidden!:
                :value: LOCAL

                * first {value}
                ifdef::on[* conditional {value}]
                ** nested {hidden}

                include::part.adoc[]

                [source,java,subs=attributes]
                ----
                {value} <raw>
                ----

                [cols="a,a"]
                |===
                |* cell {value}
                |second {hidden}
                |===
                """).split("\n")));
        final var original = List.copyOf(input);
        final var document = parser.parse(FILE, input, new Parser.ParserContext(resolver,
                (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span)));
        assertEquals(1, parser.bodies);
        assertEquals(List.of("part.adoc"), resolutions);
        assertEquals(original, input);
        assertEquals(List.of("included {value}", "", "* child {value}"), includedLines);
        // A table cell can also be its sole child: both existing source callbacks must survive.
        assertTrue(events.values().stream().anyMatch(spans -> spans.size() == 2));
        assertTrue(events.values().stream().flatMap(List::stream).anyMatch(span -> included.equals(span.file()) && span.source().contains("included {value}")));
        assertTrue(events.values().stream().flatMap(List::stream).anyMatch(span -> span.source().contains("ifdef::on[* conditional {value}]")));
        final var html = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "nofooter", "true")));
        html.visit(document);
        final var md = new GithubFlavoredMarkdownRenderer();
        md.visit(document);
        for (final var rendered : List.of(html.result(), md.result())) {
            assertTrue(rendered.contains("LOCAL"));
            assertFalse(rendered.contains("GLOBAL"));
            assertTrue(rendered.contains("conditional"));
            assertTrue(rendered.contains("included"));
            assertTrue(rendered.contains("cell"));
        }
        input.clear();
        includedLines.clear();
        final var next = parser.parse("= Next\n\n{value} {hidden}\n", new Parser.ParserContext(null));
        final var nextMd = new GithubFlavoredMarkdownRenderer();
        nextMd.visit(next);
        assertTrue(nextMd.result().contains("{value}"));
        assertTrue(nextMd.result().contains("GLOBAL"));
    }

    private static SourceStream.SourceReader source(final List<String> lines) {
        final var scanner = new TextScanner();
        final var sibling = new ParserSibling(Map.of(), scanner);
        final var conditional = new ConditionalParser(scanner, sibling, Map.of(), message -> fail(message));
        return (SourceStream.SourceReader) new SourceStream(scanner, sibling, conditional, Map.of(), message -> fail(message))
                .expand(new Reader(lines, FILE, (element, span) -> { }), new IncludeState(0, true), Map.of("on", ""), null, null, null);
    }

    private static final class DispatchParser extends Parser {
        private int bodies;

        private DispatchParser(final Map<String, String> globals) {
            super(globals);
        }

        @Override
        public Body parseBody(final Reader reader, final ContentResolver resolver, final Map<String, String> attributes) {
            bodies++;
            return super.parseBody(reader, resolver, attributes);
        }
    }
}
