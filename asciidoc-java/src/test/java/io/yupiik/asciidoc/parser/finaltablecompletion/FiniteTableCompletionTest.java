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
package io.yupiik.asciidoc.parser.finaltablecompletion;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.asciidoc.parser.table.TableParser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * Installed Ruby Asciidoctor 2.0.26 captures: .yca/outputs/finite-table-completion/evidence.
 * TSV trimming and incomplete-row recovery are the approved contract in both profiles.
 * Source counts and Markdown serialization are Java contracts, not Ruby coordinate/Markdown claims.
 */
class FiniteTableCompletionTest {
    private static final Table.ColumnSpec DEFAULT_COLUMN = new Table.ColumnSpec(1, null, null, 1, null);
    private static final String EMPTY_HTML = " <table class=\"tableblock frame-all grid-all stretch\">\n </table>\n";

    @TestFactory
    Stream<DynamicTest> allTwelveStrictTerminalTabInputsInBothProfiles() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of(0, 1, 3).flatMap(record ->
                Stream.of(false, true).flatMap(explicit -> Stream.of("", "\n").map(ending ->
                        DynamicTest.dynamicTest(profile + ":B05-" + record + "-" + explicit + "-" + ending.length(), () -> {
                            final var body = switch (record) {
                                case 0 -> "a\t";
                                case 1 -> "\t\t";
                                default -> "\"first\nsecond\"\t";
                            };
                            final var input = "[format=tsv" + (explicit ? ",cols=\"1,1\"" : "") + "]\n|===\n" + body + "\n|===" + ending;
                            final var options = record == 1 ? (explicit ? Map.of("format", "tsv", "cols", "1,1", "noheader-option", "") :
                                    Map.of("format", "tsv", "noheader-option", "")) :
                                    (explicit ? Map.of("format", "tsv", "cols", "1,1") : Map.of("format", "tsv"));
                            final var value = record == 0 ? "a" : "first\nsecond";
                            final var rows = explicit || record == 1 ? List.<List<Element>>of() : List.of(List.<Element>of(text(value)));
                            final var expected = new Table(rows, options, explicit ? List.of(DEFAULT_COLUMN, DEFAULT_COLUMN) : List.of());
                            final var events = new IdentityHashMap<Element, List<SourceSpan>>();
                            final var parser = parser(profile);
                            final var document = parser.parse(input, new Parser.ParserContext(null,
                                    (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span)));
                            assertEquals(List.of(expected), document.body().children());
                            assertEquals(expected, raw(input, options));
                            assertEquals(expected, parser.parse(input, new Parser.ParserContext(null)).body().children().get(0), "reusable facade");
                            final var html = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
                            html.visit(document);
                            assertEquals(rows.isEmpty() ? EMPTY_HTML : oneColumnHtml(value), html.result());
                            final var md = new GithubFlavoredMarkdownRenderer();
                            md.visit(document);
                            assertEquals(rows.isEmpty() ? "\n" : "| " + value.replace("\n", "<br>") + " |\n| --- |\n", md.result());
                            final var span = new SourceSpan(null, 3, record == 3 ? 4 : 3, value);
                            // Discarding an incomplete final row does not invent or suppress parse-time source callbacks.
                            assertEquals(record == 1 ? List.of() : List.of(List.of(span)), events.entrySet().stream()
                                    .filter(entry -> entry.getKey() instanceof Text).map(Map.Entry::getValue).toList());
                            assertEquals(List.of(new SourceSpan(null, 2, record == 3 ? 5 : 4, "|===\n" + body + "\n|===")),
                                    events.get(document.body().children().get(0)));
                        })))));
    }

    @Test
    void explicitQuotedEmptyAndInteriorTabsSurvivePhysicalTrimming() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final var body : List.of("a\t\"\"", "\"\"\t\"\"", "a\tb\nlast\t\"\"", "\"first\tsecond\"\tend")) {
                final var rows = switch (body) {
                    case "a\t\"\"" -> List.of(List.<Element>of(text("a"), new Paragraph(List.of(), Map.of())));
                    case "\"\"\t\"\"" -> List.of(List.<Element>of(new Paragraph(List.of(), Map.of()), new Paragraph(List.of(), Map.of())));
                    case "a\tb\nlast\t\"\"" -> List.of(List.<Element>of(text("a"), text("b")), List.<Element>of(text("last"), new Paragraph(List.of(), Map.of())));
                    default -> List.of(List.<Element>of(text("first\tsecond"), text("end")));
                };
                final var input = data("tsv", body);
                final var expected = new Table(rows, Map.of("format", "tsv", "cols", "1,1"), List.of(DEFAULT_COLUMN, DEFAULT_COLUMN));
                assertEquals(expected, table(profile, input));
                final var rawRows = rows.stream().map(row -> row.stream().map(cell -> cell instanceof Paragraph ? text("") : cell).toList()).toList();
                assertEquals(new Table(rawRows, expected.options(), expected.columns()), raw(input, expected.options()));
            }
        }
    }

    @Test
    void physicalQuotedMultilineWhitespaceIsTrimmedButInnerTabsAreNotSeparators() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final var whitespace : List.of("\t", "  ", "\t   ")) {
                final var input = data("tsv", "\"first" + whitespace + "\nsecond\"\tend");
                final var expected = new Table(List.of(List.of(text("first\nsecond"), text("end"))),
                        Map.of("format", "tsv", "cols", "1,1"), List.of(DEFAULT_COLUMN, DEFAULT_COLUMN));
                assertEquals(expected, table(profile, input));
                assertEquals(expected, raw(input, expected.options()));
            }
            for (final var terminal : List.of("\t", "\t   ", "\t\t")) {
                assertEquals(new Table(List.of(List.of(text("a"), text("b"))), Map.of("format", "tsv", "cols", "1,1"),
                        List.of(DEFAULT_COLUMN, DEFAULT_COLUMN)), table(profile, data("tsv", "a\tb\nlast" + terminal)));
            }
            assertEquals(new Table(List.of(List.of(text("a"), text("b")), List.of(text("last"), text("end"))),
                    Map.of("format", "tsv", "cols", "1,1"), List.of(DEFAULT_COLUMN, DEFAULT_COLUMN)),
                    table(profile, data("tsv", "a\tb\nlast\nend")));
        }
    }

    @Test
    void defaultDotIsTextAndAsciiDocTitleRemainsMetadataForTheHtmlConsumer() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var dot = "|===\n|.Not a title\nCell text\n|===";
            final var expected = new Table(List.of(List.of(text(".Not a title\nCell text"))), Map.of(), List.of());
            final var events = new IdentityHashMap<Element, List<SourceSpan>>();
            final var document = parser(profile).parse(dot, new Parser.ParserContext(null,
                    (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span)));
            assertEquals(List.of(expected), document.body().children());
            assertEquals(expected, raw(dot, Map.of()));
            final var cell = ((Table) document.body().children().get(0)).elements().get(0).get(0);
            final var physical = new SourceSpan(null, 2, 3, ".Not a title\nCell text");
            assertEquals(List.of(physical, physical), events.get(cell), "existing rich-root double report remains physical");
            assertEquals(oneColumnHtml(".Not a title\nCell text"), html((Table) document.body().children().get(0)));
            assertEquals("| .Not a title<br>Cell text |\n| --- |\n", markdown(expected));
            assertEquals(new Table(List.of(List.of(new Text(List.of(), "Text", Map.of("title", "Title")))), Map.of("cols", "a"),
                    List.of(new Table.ColumnSpec(1, null, null, 1, "a"))), table(profile, "[cols=a]\n|===\n|.Title\nText\n|==="));
            // Actual HTML title emission is a separate consumer handoff, not claimed fixed by this parser test.
        }
    }

    @Test
    void multilineFirstCellDoesNotImplyHeaderButAnActualNextCellBoundaryDoes() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final var style : List.of("d", "a")) {
                final var columns = List.of(new Table.ColumnSpec(1, null, null, 1, style));
                final var bold = new Text(List.of(Text.Style.BOLD), "bold", Map.of());
                final Element group = new Paragraph(List.of(new Paragraph(List.of(bold), Map.of()), new Paragraph(List.of(text("next")), Map.of())), Map.of());
                final var input = "[cols=" + style + "]\n|===\n|*bold*\n\nnext\n|===";
                final var expected = new Table(List.of(List.of(group)), Map.of("cols", style), columns);
                assertEquals(expected, table(profile, input));
                assertFalse(expected.options().containsKey("header-option"));
                assertEquals(new Table(List.of(List.of(text("*bold*\n\nnext"))), Map.of("cols", style), columns), raw(input, Map.of("cols", style)));
                final var prefix = "[cols=" + style + "]\n|===\n|first\n\n";
                assertEquals(new Table(List.of(List.of(text("first")), List.of(text("next"))),
                        Map.of("cols", style, "header-option", ""), columns), table(profile, prefix + "|next\n|==="));
                assertEquals(new Table(List.of(List.of(text("first")), List.of(new Text(List.of(), "next",
                                "a".equals(style) ? Map.of("table-cell-style", "a") : Map.of()))),
                        Map.of("cols", style, "header-option", ""), columns), table(profile, prefix + style + "|next\n|==="));
            }
        }
    }

    @Test
    void repeatedIncludesKeepTrimmedAndRichPhysicalOriginsAndResolverCountsOnReusableFacade() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var parser = parser(profile);
            final var file = Path.of("virtual", "records.tsv");
            final var calls = new ArrayList<String>();
            final RelativeContentResolver resolver = (parent, ref, charset) -> {
                calls.add(ref);
                return Optional.of(new RelativeContentResolver.Resolved(file,
                        List.of("// removed", "\"*first*\t", "second\"\tend", "last\t\"\"")));
            };
            final var input = data("tsv", "root\tbegin\ninclude::records.tsv[]\ninclude::records.tsv[]\nroot\tafter");
            Table previous = null;
            for (int invocation = 0; invocation < 2; invocation++) {
                calls.clear();
                final var events = new IdentityHashMap<Element, List<SourceSpan>>();
                final var document = parser.parse(input, new Parser.ParserContext(resolver,
                        (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span)));
                final var table = assertInstanceOf(Table.class, document.body().children().get(0));
                assertEquals(List.of("records.tsv", "records.tsv"), calls);
                final var rich = new Paragraph(List.of(new Text(List.of(Text.Style.BOLD), "first", Map.of()), text("\nsecond")), Map.of());
                final var expected = new Table(List.of(List.of(text("root"), text("begin")), List.of(rich, text("end")),
                        List.of(text("last"), new Paragraph(List.of(), Map.of())), List.of(rich, text("end")), List.of(text("last"), new Paragraph(List.of(), Map.of())),
                        List.of(text("root"), text("after"))), Map.of("format", "tsv", "cols", "1,1"), List.of(DEFAULT_COLUMN, DEFAULT_COLUMN));
                assertEquals(expected, table);
                if (previous != null) {
                    assertEquals(previous, table);
                    assertEquals(html(previous), html(table));
                    assertEquals(markdown(previous), markdown(table));
                }
                previous = table;
                for (final int row : List.of(1, 3)) {
                    final var span = new SourceSpan(file, 2, 3, "*first*\nsecond");
                    assertEquals(List.of(span, span), events.get(table.elements().get(row).get(0)));
                    assertEquals(List.of(new SourceSpan(file, 3, 3, "end")), events.get(table.elements().get(row).get(1)));
                    assertEquals(List.of(new SourceSpan(file, 4, 4, "")), events.get(table.elements().get(row + 1).get(1)));
                }
                assertEquals(List.of(new SourceSpan(null, 3, 3, "root")), events.get(table.elements().get(0).get(0)));
                assertEquals(List.of(new SourceSpan(null, 6, 6, "after")), events.get(table.elements().get(5).get(1)));
                assertEquals(15, events.values().stream().mapToInt(List::size).sum(), "12 cells, 2 rich-root repeats, table; inline leaves do not report separately");
            }
        }
    }

    @Test
    void reusableTableGrammarDoesNotRetainRowOrFormatState() {
        final var parser = new TableParser(new TextScanner());
        final var context = new TableParser.Context(parser::columns,
                (style, lines) -> text(String.join("\n", lines)), (element, options) -> element, (elements, spans) -> { });
        for (int invocation = 0; invocation < 2; invocation++) {
            assertEquals(new Table(List.of(), Map.of("format", "tsv", "cols", "1,1"), List.of(DEFAULT_COLUMN, DEFAULT_COLUMN)),
                    parser.parse(new Reader(List.of("a\t", "|===")), Map.of("format", "tsv", "cols", "1,1"), "|===", context));
            assertEquals(new Table(List.of(List.of(text("a"), text(""))), Map.of("format", "csv", "cols", "1,1"),
                            List.of(DEFAULT_COLUMN, DEFAULT_COLUMN)),
                    parser.parse(new Reader(List.of("a,", "|===")), Map.of("format", "csv", "cols", "1,1"), "|===", context));
            assertEquals(new Table(List.of(List.of(text("a"), text("b"))), Map.of(), List.of()),
                    parser.parse(new Reader(List.of("|a |b", "|===")), Map.of(), "|===", context));
        }
    }

    @Test
    void csvAndDsvRetainTheirAcceptedTerminalEmptyAndIncompleteRows() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final var format : List.of("csv", "dsv")) {
                final var separator = "csv".equals(format) ? "," : ":";
                assertEquals(new Table(List.of(List.of(text("a"), text("b")), List.of(text("last"), new Paragraph(List.of(), Map.of())), List.of(text("short"))),
                        Map.of("format", format, "cols", "1,1"), List.of(DEFAULT_COLUMN, DEFAULT_COLUMN)),
                        table(profile, data(format, "a" + separator + "b\nlast" + separator + "\nshort")));
            }
        }
    }

    private Parser parser(final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile));
    }

    private Table table(final Parser.SyntaxProfile profile, final String input) {
        return assertInstanceOf(Table.class, parser(profile).parse(input, new Parser.ParserContext(null)).body().children().get(0));
    }

    private Table raw(final String input, final Map<String, String> options) {
        final var parser = new TableParser(new TextScanner());
        final var reader = new Reader(input.lines().toList());
        if (input.startsWith("[")) {
            reader.nextLine();
        }
        reader.nextLine();
        return parser.parse(reader, options, "|===", new TableParser.Context(parser::columns,
                (style, lines) -> text(String.join("\n", lines)),
                (element, cellOptions) -> cellOptions.isEmpty() ? element : new Paragraph(List.of(element), cellOptions),
                (elements, spans) -> { }));
    }

    private String data(final String format, final String body) {
        return "[format=" + format + ",cols=\"1,1\"]\n|===\n" + body + "\n|===";
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private String html(final Table table) {
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visitTable(table);
        return renderer.result();
    }

    private String markdown(final Table table) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visitTable(table);
        return renderer.result();
    }

    private String oneColumnHtml(final String content) {
        return " <table class=\"tableblock frame-all grid-all stretch\">\n" +
                "  <colgroup>\n   <col style=\"width: 100%;\">\n  </colgroup>\n" +
                "  <tbody>\n   <tr>\n    <td class=\"tableblock halign-left valign-top\"><p class=\"tableblock\">" + content +
                "</p></td>\n   </tr>\n  </tbody>\n </table>\n";
    }
}
