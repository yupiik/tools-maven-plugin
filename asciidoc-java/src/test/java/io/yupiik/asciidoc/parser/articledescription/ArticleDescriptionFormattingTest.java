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
package io.yupiik.asciidoc.parser.articledescription;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.block.DescriptionEntries;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class ArticleDescriptionFormattingTest {
    // Exact Configuration source from the generated cucumber2asciidoc published fixture.
    private static final String CONFIGURATION = """
            prefix (`String`)::
             Default value: `= Cucumber Report`. Property: `${yupiik.cucumber.prefix}`.

            source (`java.io.File`)::
             Default value: `${project.build.directory/cucumber-reports/`. Property: `${yupiik.cucumber.source}`.

            suffix (`String`)::
             Property: `${yupiik.cucumber.suffix}`.

            target (`java.io.File`)::
             Default value: `${project.build.directory}/generated-adoc/cucumber.report.adoc`. Property: `${yupiik.cucumber.target}`.

            """;

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void principalDescriptionUsesInlineSubstitutionsAndKeepsSourceEnvelope(final Parser.SyntaxProfile profile) {
        for (final var gap : List.of("", "\n", "// comment\n")) {
            for (final var indent : List.of(" ", "  ", "\t")) {
                final var source = "term::\n" + gap + indent + "Default value: `x`.\n" + indent + "Property: `y`.";
                final var events = new IdentityHashMap<Element, List<SourceSpan>>();
                final var document = parser(profile).parse(source, context(events));
                final var description = paragraph(text("Default value: "), code("x"), text(".\nProperty: "), code("y"), text("."));
                final var expected = new DescriptionList(Map.of(text("term"), description), Map.of());
                assertEquals(List.of(expected), document.body().children());
                assertEquals(dlist(rawEntry("term", "<p>Default value: <code>x</code>.\nProperty: <code>y</code>.</p>\n")), html(document));
                assertEquals("**term**\\\nDefault value: `x`.\nProperty: `y`.\n", markdown(document));
                final var actual = assertInstanceOf(DescriptionList.class, document.body().children().get(0));
                final int first = gap.isEmpty() ? 2 : 3;
                assertEquals(List.of(new SourceSpan(null, first, first + 1, "Default value: `x`.\nProperty: `y`.")),
                        events.get(actual.children().get(text("term"))));
                assertEquals(List.of(new SourceSpan(null, 1, first + 1, source)), events.get(actual));
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void exactGeneratedCucumberConfigurationKeepsTermsValuesAndInlineCode(final Parser.SyntaxProfile profile) {
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var document = parser(profile).parse(CONFIGURATION, context(events));
        final var terms = List.<Element>of(term("prefix", "String"), term("source", "java.io.File"),
                term("suffix", "String"), term("target", "java.io.File"));
        final var values = List.<Element>of(value("= Cucumber Report", "${yupiik.cucumber.prefix}"),
                value("${project.build.directory/cucumber-reports/", "${yupiik.cucumber.source}"),
                paragraph(text("Property: "), code("${yupiik.cucumber.suffix}"), text(".")),
                value("${project.build.directory}/generated-adoc/cucumber.report.adoc", "${yupiik.cucumber.target}"));
        final var entries = new ArrayList<Map.Entry<Element, Element>>();
        for (int i = 0; i < terms.size(); i++) {
            entries.add(Map.entry(terms.get(i), values.get(i)));
        }
        assertEquals(List.of(new DescriptionList(DescriptionEntries.copyOf(entries), Map.of())), document.body().children());
        assertEquals(dlist(
                entry("prefix (<code>String</code>)", "Default value: <code>= Cucumber Report</code>. Property: <code>${yupiik.cucumber.prefix}</code>.") +
                entry("source (<code>java.io.File</code>)", "Default value: <code>${project.build.directory/cucumber-reports/</code>. Property: <code>${yupiik.cucumber.source}</code>.") +
                entry("suffix (<code>String</code>)", "Property: <code>${yupiik.cucumber.suffix}</code>.") +
                entry("target (<code>java.io.File</code>)", "Default value: <code>${project.build.directory}/generated-adoc/cucumber.report.adoc</code>. Property: <code>${yupiik.cucumber.target}</code>.")), html(document));
        assertEquals("**prefix (`String`)**\\\nDefault value: `= Cucumber Report`. Property: `${yupiik.cucumber.prefix}`.\n\n" +
                "**source (`java.io.File`)**\\\nDefault value: `${project.build.directory/cucumber-reports/`. Property: `${yupiik.cucumber.source}`.\n\n" +
                "**suffix (`String`)**\\\nProperty: `${yupiik.cucumber.suffix}`.\n\n" +
                "**target (`java.io.File`)**\\\nDefault value: `${project.build.directory}/generated-adoc/cucumber.report.adoc`. Property: `${yupiik.cucumber.target}`.\n", markdown(document));
        final var actual = assertInstanceOf(DescriptionList.class, document.body().children().get(0));
        assertEquals(entries, DescriptionEntries.entries(actual.children()));
        for (int i = 0; i < terms.size(); i++) {
            final int line = 2 + i * 3;
            // Ordinary string item readers expose item-local spans; streamed includes retain physical origins.
            assertEquals(List.of(new SourceSpan(null, 2, 2, CONFIGURATION.lines().toList().get(line - 1).stripLeading())),
                    events.get(actual.children().get(terms.get(i))));
        }
        assertEquals(List.of(new SourceSpan(null, 1, 11, String.join("\n", CONFIGURATION.lines().limit(11).toList()))), events.get(actual));
    }

    @Test
    void includedPrincipalParagraphKeepsPhysicalFileAndLineNumbers() {
        final var source = "term::\n  Default value: `x`.\n  Property: `y`.\n\nafter";
        final var file = Path.of("virtual", "description.adoc");
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final RelativeContentResolver resolver = (parent, ref, charset) -> Optional.of(
                new RelativeContentResolver.Resolved(file, source.lines().toList()));
        final var document = new Parser().parse("include::description.adoc[]", new Parser.ParserContext(resolver,
                (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span)));
        final var description = paragraph(text("Default value: "), code("x"), text(".\nProperty: "), code("y"), text("."));
        final var list = new DescriptionList(Map.of(text("term"), description), Map.of());
        assertEquals(List.of(paragraph(list, text("after"))), document.body().children());
        final var envelope = assertInstanceOf(Paragraph.class, document.body().children().get(0));
        final var actual = assertInstanceOf(DescriptionList.class, envelope.children().get(0));
        assertEquals(List.of(new SourceSpan(file, 2, 3, "Default value: `x`.\nProperty: `y`.")), events.get(actual.children().get(text("term"))));
        assertEquals(List.of(new SourceSpan(file, 1, 3, "term::\n  Default value: `x`.\n  Property: `y`.")), events.get(actual));
        assertEquals(List.of(new SourceSpan(file, 5, 5, "after")), events.get(envelope.children().get(1)));
        assertEquals(" <div class=\"paragraph\">\n" + dlist(rawEntry("term", "<p>Default value: <code>x</code>.\nProperty: <code>y</code>.</p>\n")) + "after </div>\n", html(document));
        assertEquals("**term**\\\nDefault value: `x`.\nProperty: `y`.\n\nafter\n", markdown(document));
    }

    @Test
    void authoredAndAttachedIndentedLiteralBlocksAreNotPrincipalDescriptions() {
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var plain = new Parser().parse("  literal `x`", context(events));
        assertEquals(List.of(new Listing("literal `x`", Map.of())), plain.body().children());
        assertEquals(literal("literal `x`"), html(plain));
        assertEquals("```\nliteral `x`\n```\n", markdown(plain));
        assertEquals(List.of(new SourceSpan(null, 1, 1, "  literal `x`")), events.get(plain.body().children().get(0)));

        final var source = "term:: desc\n+\n  literal `x`";
        final var document = new Parser().parse(source, context(events));
        assertEquals(List.of(new DescriptionList(Map.of(text("term"), paragraph(paragraph(text("desc")),
                new Listing("literal `x`", Map.of()))), Map.of())), document.body().children());
        assertEquals(dlist(rawEntry("term", "<p>desc</p>\n" + literal("literal `x`"))), html(document));
        assertEquals("**term**\n\n  desc\n\n  ```\n  literal `x`\n  ```\n", markdown(document));
        final var list = assertInstanceOf(DescriptionList.class, document.body().children().get(0));
        final var item = assertInstanceOf(Paragraph.class, list.children().get(text("term")));
        assertEquals(List.of(new SourceSpan(null, 3, 3, "  literal `x`")), events.get(item.children().get(1)));
        assertEquals(List.of(new SourceSpan(null, 1, 3, source)), events.get(list));
    }

    @Test
    void blankAndMetadataKeepExistingRawDescriptionContract() {
        final var source = "term::\n\n[literal]\n  literal `x`";
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var document = new Parser().parse(source, context(events));
        // Existing native ownership differs from Ruby here; this fix must not move that boundary.
        assertEquals(List.of(new DescriptionList(Map.of(text("term"), paragraph(
                new Listing("  literal `x`", Map.of("", "literal")))), Map.of())), document.body().children());
        assertEquals(dlist(rawEntry("term", literal("  literal `x`"))), html(document));
        assertEquals("**term**\n\n  ```\n    literal `x`\n  ```\n", markdown(document));
        final var list = assertInstanceOf(DescriptionList.class, document.body().children().get(0));
        final var item = assertInstanceOf(Paragraph.class, list.children().get(text("term")));
        assertEquals(List.of(new SourceSpan(null, 4, 4, "  literal `x`")), events.get(item.children().get(0)));
        assertEquals(List.of(new SourceSpan(null, 1, 4, source)), events.get(list));
    }

    private Parser parser(final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile));
    }

    private Parser.ParserContext context(final IdentityHashMap<Element, List<SourceSpan>> events) {
        return new Parser.ParserContext((ref, charset) -> Optional.empty(),
                (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span));
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private Code code(final String value) {
        return new Code(value, Map.of(), true, List.of());
    }

    private Paragraph paragraph(final Element... children) {
        return new Paragraph(List.of(children), Map.of());
    }

    private Paragraph term(final String name, final String type) {
        return paragraph(text(name + " ("), code(type), text(")"));
    }

    private Paragraph value(final String value, final String property) {
        return paragraph(text("Default value: "), code(value), text(". Property: "), code(property), text("."));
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

    private String dlist(final String entries) {
        return " <div class=\"dlist\">\n  <dl>\n" + entries + "  </dl>\n </div>\n";
    }

    private String entry(final String term, final String value) {
        return rawEntry(term, "<p>" + value + "</p>\n");
    }

    private String rawEntry(final String term, final String value) {
        return "    <dt class=\"hdlist1\">" + term + "</dt>\n    <dd>\n" + value + "</dd>\n";
    }

    private String literal(final String value) {
        return " <div class=\"literalblock\">\n <div class=\"content\">\n <pre>" + value + "</pre>\n </div>\n </div>\n";
    }
}
