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
package io.yupiik.asciidoc.parser.performanceattributes;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.renderer.Visitor;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class AttributeSnapshotParserTest {
    @Test
    void headerIncludesTemporalConsumersAndLaterSessionsRetainTheirOwnState() {
        final ContentResolver resolver = (ref, charset) -> Optional.of(switch (ref) {
            case "header.adoc" -> List.of(":imagesdir: first", ":ordinary!:", ":sectids!:");
            case "outer.adoc" -> List.of(":imagesdir!:", "include::inner.adoc[]");
            case "inner.adoc" -> List.of("ifndef::imagesdir[]", "image::inside.png[]", "endif::[]", "", "== Hidden");
            default -> throw new IllegalArgumentException(ref);
        });
        final var parser = new Parser(Map.of("imagesdir", "global", "ordinary", "fallback", "sectids", ""));
        final var document = parser.parse("""
                = Snapshot
                include::header.adoc[]

                image::before.png[]

                include::outer.adoc[]

                :imagesdir: last
                :sectids:
                :ordinary: set

                image::after.png[]

                == Visible
                """, new Parser.ParserContext(resolver));
        final var header = document.header().attributes();
        assertEquals("first", header.get("imagesdir"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(header, "ordinary"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(header, "sectids"));
        final var images = images(document);
        assertEquals(List.of("first", "", "last"), images.stream().map(it -> it.options().get("imagesdir")).toList());
        final var sectionIds = new VisitorSibling().sectionIds(document.body(), key -> null);
        assertEquals(2, sectionIds.size());
        assertTrue(sectionIds.containsValue(null));
        assertTrue(new ArrayList<>(sectionIds.values()).contains("_visible"));
        final var originalHtml = html(document);
        final var originalMarkdown = markdown(document);
        for (final var target : List.of("first/before.png", "inside.png", "last/after.png")) {
            assertTrue(originalHtml.contains("src=\"" + target + "\""), originalHtml);
            assertTrue(originalMarkdown.contains("](" + target + ")"), originalMarkdown);
        }
        assertFalse(originalHtml.contains("caller/"));
        assertFalse(originalHtml.contains("global/"));

        // Mutate independent copies through several routes after the AST has been produced.
        final var headerCopy = AttributeEnvironment.copyOf(header);
        final var anotherCopy = AttributeEnvironment.copyOf(headerCopy);
        headerCopy.replaceAll((key, value) -> "changed");
        headerCopy.clear();
        headerCopy.put("ordinary", "reset");
        anotherCopy.remove("imagesdir");
        anotherCopy.put("sectids", "");
        for (int i = 0; i < 3; i++) {
            final var fresh = parser.parse("= Fresh\n\nimage::fresh.png[]\n\n== Fresh", new Parser.ParserContext(resolver));
            assertFalse(AttributeEnvironment.isExplicitlyUnset(fresh.header().attributes(), "sectids"));
            assertTrue(html(fresh).contains("src=\"global/fresh.png\""));
            assertTrue(html(fresh).contains("id=\"_fresh\""));
        }
        assertEquals(originalHtml, html(document));
        assertEquals(originalMarkdown, markdown(document));
        assertEquals("first", header.get("imagesdir"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(header, "ordinary"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(header, "sectids"));
    }

    @Test
    void callerBodySessionsAndFrozenOptionsKeepCompleteUnsetState() {
        final ContentResolver resolver = (ref, charset) -> Optional.empty();
        final var parser = new Parser();
        final var caller = new LinkedHashMap<>(Map.of("ordinary", "keep", "imagesdir", "first"));
        final var tracked = AttributeEnvironment.track(caller);
        final var before = AttributeEnvironment.copyOf(tracked);
        final var body = parser.parseBody(new Reader(List.of(":imagesdir!:", ":sectids!:", ":unknown!:", "",
                "image::hidden.png[]", "", "== Hidden")), resolver, tracked);
        assertEquals(Map.of("ordinary", "keep"), caller);
        final var frozen = AttributeEnvironment.copyOf(tracked);
        final var section = assertInstanceOf(Section.class, body.children().get(1));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(section.options(), "sectids"));
        final var options = ParsingOptions.project(Map.of(), section.options());
        final var projected = AttributeEnvironment.projectUnset(Map.of("id", "authored"), frozen, "unknown");
        caller.put("external", "live");
        parser.parseBody(new Reader(List.of(":imagesdir: last", ":sectids:", ":unknown: assigned", "", "next")), resolver, tracked);
        assertEquals("last", caller.get("imagesdir"));
        assertEquals("assigned", caller.get("unknown"));
        assertEquals("live", caller.get("external"));
        assertEquals("first", before.get("imagesdir"));
        assertFalse(AttributeEnvironment.isExplicitlyUnset(before, "unknown"));
        for (final var key : List.of("imagesdir", "sectids", "unknown")) {
            assertTrue(AttributeEnvironment.isExplicitlyUnset(frozen, key));
            assertFalse(AttributeEnvironment.isExplicitlyUnset(tracked, key));
        }
        assertTrue(AttributeEnvironment.isExplicitlyUnset(options, "sectids"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(projected, "unknown"));
        assertEquals(Map.of("id", "authored"), projected);
        assertFalse(frozen.containsKey("external"));
    }

    @Test
    void commitAcrossSharedVersionsIncludesUnsetsWithoutDeletingUnrelatedValues() {
        final var original = AttributeEnvironment.copyOf(Map.of("remove", "old", "keep", "yes"));
        final var batch = AttributeEnvironment.copyOf(original);
        final var destination = AttributeEnvironment.copyOf(original);
        batch.remove("remove");
        batch.remove("never-present");
        batch.put("added", "new");
        final var frozenBatch = AttributeEnvironment.copyOf(batch);
        AttributeEnvironment.commit(destination, batch);
        assertEquals(Map.of("keep", "yes", "added", "new"), destination);
        assertTrue(AttributeEnvironment.isExplicitlyUnset(destination, "remove"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(destination, "never-present"));
        destination.put("never-present", "reset");
        destination.clear();
        batch.put("remove", "reset");
        assertTrue(AttributeEnvironment.isExplicitlyUnset(frozenBatch, "remove"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(frozenBatch, "never-present"));
        assertEquals(Map.of("keep", "yes", "added", "new"), frozenBatch);
        assertEquals(Map.of("remove", "old", "keep", "yes"), original);
    }

    private static List<Macro> images(final Document document) {
        final var images = new ArrayList<Macro>();
        new Visitor<Void>() {
            @Override
            public void visitMacro(final Macro macro) {
                if ("image".equals(macro.name())) {
                    images.add(macro);
                }
            }
        }.visit(document);
        return images;
    }

    private static String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("imagesdir", "caller")));
        renderer.visit(document);
        return renderer.result();
    }

    private static String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration()
                .setAttributes(Map.of("imagesdir", "caller")));
        renderer.visit(document);
        return renderer.result();
    }
}
