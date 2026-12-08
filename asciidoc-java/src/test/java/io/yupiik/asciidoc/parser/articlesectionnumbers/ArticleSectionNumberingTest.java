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
package io.yupiik.asciidoc.parser.articlesectionnumbers;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.ConditionalBlock;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.renderer.Visitor;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Ruby 2.0.26 source-order numbering, with header TOC depth and temporal body depth. */
class ArticleSectionNumberingTest {
    private static final String MINIMAL = "= Repro\n:toc:\n\n== Before\n\nText.\n\n:sectnums:\n\n== On\n\n=== Child\n\nText.\n\n:sectnums!:\n\n== Off\n\n:sectnums:\n\n== Again\n\n=== Last\n\nText.\n";
    private static final String HTML = """
             <div id="toc" class="toc">
              <div id="toctitle">Table of Contents</div>
             <ul class="sectlevel1">
             <li><a href="#_before">Before</a>
             </li>
             <li><a href="#_on">1. On</a>
             <ul class="sectlevel2">
             <li><a href="#_child">1.1. Child</a></li>
             </ul>
             </li>
             <li><a href="#_off">Off</a>
             </li>
             <li><a href="#_again">2. Again</a>
             <ul class="sectlevel2">
             <li><a href="#_last">2.1. Last</a></li>
             </ul>
             </li>
             </ul>
             </div>
             <div class="sect1">
              <h2 id="_before">Before</h2>
             <div class="sectionbody">
             <div class="paragraph">
             <p>Text.</p>
             </div>
             </div>
             </div>
             <div class="sect1">
              <h2 id="_on">1. On</h2>
             <div class="sectionbody">
             <div class="sect2">
              <h3 id="_child">1.1. Child</h3>
             <div class="paragraph">
             <p>Text.</p>
             </div>
             </div>
             </div>
             </div>
             <div class="sect1">
              <h2 id="_off">Off</h2>
             <div class="sectionbody">
             </div>
             </div>
             <div class="sect1">
              <h2 id="_again">2. Again</h2>
             <div class="sectionbody">
             <div class="sect2">
              <h3 id="_last">2.1. Last</h3>
             <div class="paragraph">
             <p>Text.</p>
             </div>
             </div>
             </div>
             </div>
            """;

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void exactAstAndHtmlRetainOnlyPrivatePositionState(final Parser.SyntaxProfile profile) {
        final var document = parse(MINIMAL, profile, Map.of());
        final var expected = new Body(List.of(section(2, "Before", text("Text.")),
                section(2, "On", section(3, "Child", text("Text."))), section(2, "Off"),
                section(2, "Again", section(3, "Last", text("Text.")))));
        assertEquals(expected, document.body());
        assertEquals(expected.hashCode(), document.body().hashCode());
        assertEquals(expected.toString(), document.body().toString());
        assertEquals(HTML, html(document, Map.of()));
        final var sections = sections(document);
        assertEquals(List.of(false, true, true, false, true, true), sections.stream()
                .map(s -> ParsingOptions.sectionNumbering(s.options()).enabled()).toList());
        assertEquals(List.of(3, 3, 3, 3, 3, 3), sections.stream()
                .map(s -> ParsingOptions.sectionNumbering(s.options()).levels()).toList());
        for (final var section : sections) {
            assertEquals(Map.of(), section.options());
            assertEquals(Map.of(), Map.copyOf(section.options()));
            assertEquals(0, section.options().hashCode());
        }
        assertEquals(HTML, html(document, Map.of()));
        assertEquals(expected, document.body());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void configuredDefaultsDoNotOverrideBodyUnsetAndReenable(final Parser.SyntaxProfile profile) {
        final var defaults = Map.of("sectnums", "", "sectnumlevels", "1");
        final var document = parse(MINIMAL, profile, defaults);
        final var out = html(document, defaults);
        assertLabels(out, List.of("1. Before", "2. On", "Child", "Off", "3. Again", "Last"));
        assertEquals(List.of(true, true, true, false, true, true), sections(document).stream()
                .map(s -> ParsingOptions.sectionNumbering(s.options()).enabled()).toList());
        assertEquals(List.of(1, 1, 1, 1, 1, 1), sections(document).stream()
                .map(s -> ParsingOptions.sectionNumbering(s.options()).levels()).toList());
        assertEquals(Map.of("sectnums", "", "sectnumlevels", "1"), defaults);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void inverseHeaderAndBodyUnsetSuppressRendererDefaults(final Parser.SyntaxProfile profile) {
        final var defaults = Map.of("sectnums", "", "sectnumlevels", "1");
        final var source = "= Inverse\n:toc:\n:sectnums!:\n:sectnumlevels!:\n\n== Off\n\n:sectnums:\n\n== On\n\n=== Child\n\n:sectnums!:\n\n== Last\n";
        final var doc = parse(source, profile, defaults);
        assertLabels(html(doc, defaults), List.of("Off", "1. On", "1.1. Child", "Last"));
        assertEquals(List.of(false, true, true, false), sections(doc).stream()
                .map(s -> ParsingOptions.sectionNumbering(s.options()).enabled()).toList());
        assertEquals(List.of(3, 3, 3, 3), sections(doc).stream()
                .map(s -> ParsingOptions.sectionNumbering(s.options()).levels()).toList());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void temporalDepthCountsHiddenDepthButDoesNotRewriteAuthoredAttribute(final Parser.SyntaxProfile profile) {
        final var source = "= Depth\n:toc:\n:sectnums:\n:sectnumlevels: 1\n\n== One\n\n=== Child\n\n:sectnumlevels: 2\n\n=== Next\n\n:sectnumlevels!:\n\n== Two\n\n=== Restored\n\nvalue {sectnumlevels}\n";
        final var doc = parse(source, profile, Map.of());
        assertEquals(List.of(1, 1, 2, 3, 3), sections(doc).stream()
                .map(s -> ParsingOptions.sectionNumbering(s.options()).levels()).toList());
        assertEquals(List.of("1. One", "Child", "Next", "2. Two", "Restored"),
                html(doc, Map.of()).lines().filter(l -> l.startsWith(" <li><a href=\"#"))
                        .map(l -> l.substring(l.indexOf('>') + 1))
                        .map(l -> l.substring(l.indexOf('>') + 1, l.indexOf("</a>"))).toList());
        assertEquals(List.of("1. One", "Child", "1.2. Next", "2. Two", "2.1. Restored"),
                html(doc, Map.of()).lines().filter(l -> l.startsWith("  <h2") || l.startsWith("  <h3"))
                        .map(l -> l.substring(l.indexOf('>') + 1, l.lastIndexOf("</h"))).toList());
        assertFalse(html(doc, Map.of()).contains("value 3"));
        assertFalse(html(doc, Map.of()).contains("value 2"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void sourceNotificationsAndPhysicalLinesRemainUntouched(final Parser.SyntaxProfile profile) {
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var lines = List.of(MINIMAL.split("\n", -1));
        final var original = List.copyOf(lines);
        final var parser = parser(profile, Map.of());
        final var document = parser.parse(lines, new Parser.ParserContext(null, spans::put));
        assertEquals(original, lines);
        assertEquals(List.of(4, 10, 12, 18, 22, 24), sections(document).stream()
                .map(s -> spans.get(s).startLine()).toList());
        assertEquals(HTML, html(document, Map.of()));
        assertEquals(original, lines);
        assertEquals(document, parser.parse(lines, new Parser.ParserContext(null)));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void noGeneratedIdsButExplicitIdAndNumberingSurviveSnapshot(final Parser.SyntaxProfile profile) {
        final var source = "= IDs\n:sectids!:\n:sectnums:\n\n== First\n\n[#chosen]\n== Second\n";
        final var doc = parse(source, profile, Map.of("sectids", ""));
        final var out = html(doc, Map.of("sectids", ""));
        assertTrue(out.contains("<h2>1. First</h2>"), out);
        assertTrue(out.contains("<h2 id=\"chosen\">2. Second</h2>"), out);
        assertFalse(out.contains("id=\"_first\""), out);
        assertEquals(Map.of(), sections(doc).get(0).options());
        assertEquals(Map.of("id", "chosen"), sections(doc).get(1).options());
    }

    @Test
    void transportObeysMapLawsAndGenericCopiesDeliberatelyLoseSnapshot() {
        final var snapshot = new ParsingOptions.SectionNumbering(false, 2);
        final var options = ParsingOptions.retainSectionNumbering(Map.of("role", "red"), snapshot);
        assertEquals(Map.of("role", "red"), options);
        assertEquals(options, Map.of("role", "red"));
        assertEquals(Map.of("role", "red").hashCode(), options.hashCode());
        assertNull(ParsingOptions.sectionNumbering(new HashMap<>(options)));
        assertEquals(snapshot, ParsingOptions.sectionNumbering(ParsingOptions.project(Map.of("role", "red"), options)));
        assertEquals(snapshot, ParsingOptions.sectionNumbering(ParsingOptions.merge(Map.of("id", "x"), options)));
        assertEquals(snapshot, ParsingOptions.sectionNumbering(ParsingOptions.retainLayout(options, ParsingOptions.Layout.QUOTE)));
        assertEquals(snapshot, ParsingOptions.sectionNumbering(ParsingOptions.bindLexical(options, null)));
        assertThrows(UnsupportedOperationException.class, () -> options.put("private", "leak"));
        final var enabled = ParsingOptions.retainSectionNumbering(Map.of(), new ParsingOptions.SectionNumbering(true, 3));
        assertEquals(ParsingOptions.sectionNumbering(enabled), ParsingOptions.sectionNumbering(ParsingOptions.merge(enabled, options)));
    }

    @Test
    void manualFallbackUsesCustomContextAndNeverExecutesFieldsInNumberWalk() {
        final var calls = new AtomicInteger();
        final var title = new Attribute("label", value -> {
            calls.incrementAndGet();
            return List.of(text(value));
        });
        final var parsed = parse("= Manual\n:toc:\n\n", Parser.SyntaxProfile.ASCIIDOCTOR, Map.of());
        final var doc = new Document(parsed.header(), new Body(List.of(new Section(2, title, List.of(), Map.of()))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration(Map.of("label", "Custom"))) {
            @Override
            public ConditionalBlock.Context context() {
                return key -> switch (key) {
                    case "sectnums" -> "";
                    case "label" -> "Custom";
                    default -> super.context().attribute(key);
                };
            }
        };
        renderer.visit(doc);
        assertEquals(1, calls.get());
        assertLabels(renderer.result(), List.of("1. Custom"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void titleAndBodyCounterDomainsAndLifecycleAreNotReplayed(final Parser.SyntaxProfile profile) {
        final var defaults = Map.of("n", "0");
        final var parser = parser(profile, defaults);
        final var source = "= Counters\n:toc:\n\n== Before {counter:n}\n\nbody {counter:n}\n\n:sectnums:\n\n== On {counter:n}\n\nbody {counter:n}\n\n:sectnums!:\n\n== Off {counter:n}\n\nbody {counter:n}\n";
        final var doc = parser.parse(source, new Parser.ParserContext(null));
        final var before = doc.toString();
        final var out = html(doc, defaults);
        assertLabels(out, List.of("Before 1", "1. On 2", "Off 3"));
        assertEquals(List.of("body 1", "body 2", "body 3"), out.lines().map(String::strip).filter(l -> l.startsWith("<p>body "))
                .map(l -> l.substring(3, l.length() - 4)).toList());
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration(defaults));
        renderer.visit(doc);
        renderer.visit(doc);
        // Preserve the established renderer lifecycle: heading execution restarts, while
        // the ordinary body counter domain advances once per actual body render.
        final var second = out.replace("<p>body 1</p>", "<p>body 4</p>")
                .replace("<p>body 2</p>", "<p>body 5</p>").replace("<p>body 3</p>", "<p>body 6</p>");
        assertEquals(out + second, renderer.result());
        assertEquals(out, html(doc, defaults));
        assertEquals(before, doc.toString());
        assertEquals(out, html(parser.parse(source, new Parser.ParserContext(null)), defaults));
        assertLabels(html(parser.parse("= Next\n:toc:\n\n== Plain\n", new Parser.ParserContext(null)), Map.of()), List.of("Plain"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void unnumberedAndHiddenBranchesDoNotConsumeNumbers(final Parser.SyntaxProfile profile) {
        final var doc = parse("= Branches\n:toc:\n:sectnums:\n\n== One\n\n[unnumbered]\n== Break\n\nifdef::absent[]\n== Hidden\nendif::[]\n\n== Two\n", profile, Map.of());
        assertLabels(html(doc, Map.of()), List.of("1. One", "Break", "2. Two"));
        assertFalse(html(doc, Map.of()).contains("Hidden"));
    }

    private static Parser parser(final Parser.SyntaxProfile profile, final Map<String, String> defaults) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile).setGlobalAttributes(defaults));
    }

    private static Document parse(final String source, final Parser.SyntaxProfile profile, final Map<String, String> defaults) {
        return parser(profile, defaults).parse(source, new Parser.ParserContext(null));
    }

    private static AsciidoctorLikeHtmlRenderer.Configuration configuration(final Map<String, String> defaults) {
        final var attrs = new HashMap<>(defaults);
        attrs.put("noheader", "true");
        return new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(attrs).setSkipGlobalContentWrapper(true);
    }

    private static String html(final Document document, final Map<String, String> defaults) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration(defaults));
        renderer.visit(document);
        return renderer.result();
    }

    private static List<Section> sections(final Document document) {
        final var sections = new ArrayList<Section>();
        new Visitor<Void>() {
            @Override
            public void visitSection(final Section section) {
                sections.add(section);
                Visitor.super.visitSection(section);
            }
        }.visitBody(document.body());
        return sections;
    }

    private static Section section(final int level, final String title, final Element... children) {
        return new Section(level, text(title), List.of(children), Map.of());
    }

    private static Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private static void assertLabels(final String html, final List<String> expected) {
        assertEquals(expected, html.lines().filter(l -> l.startsWith(" <li><a href=\"#"))
                .map(l -> l.substring(l.indexOf('>') + 1)).map(l -> l.substring(l.indexOf('>') + 1, l.indexOf("</a>"))).toList(), html);
        assertEquals(expected, html.lines().filter(l -> l.startsWith("  <h2") || l.startsWith("  <h3"))
                .map(l -> l.substring(l.indexOf('>') + 1, l.lastIndexOf("</h"))).toList(), html);
    }
}
