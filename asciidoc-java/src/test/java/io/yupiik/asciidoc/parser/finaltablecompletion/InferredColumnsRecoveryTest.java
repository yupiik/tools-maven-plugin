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
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.table.TableParser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/** Ruby 2.0.26 evidence: .yca/outputs/table-inferred-recovery/evidence. */
class InferredColumnsRecoveryTest {
    private static final Table.ColumnSpec DEFAULT_COLUMN = new Table.ColumnSpec(1, null, null, 1, null);
    private static final List<Table.ColumnSpec> EQUAL_COLUMNS = List.of(DEFAULT_COLUMN, DEFAULT_COLUMN);

    @TestFactory
    Stream<DynamicTest> whollyRejectedRecordsInferEqualColumnsInBothProfiles() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile ->
                Stream.of("1.5,2.5", "1.5", "1.5a,2.5s", "nonsense,1.5", "1.5;2.5", " 1.5 , 2.5 ")
                        .map(cols -> DynamicTest.dynamicTest(profile + ":" + cols, () -> {
                            final var options = Map.of("cols", cols);
                            final var expected = new Table(List.of(List.of(text("a"), text("b"))), options, EQUAL_COLUMNS);
                            final var parser = parser(profile);
                            final var input = input(cols, "|a |b");
                            assertEquals(expected, table(parser, input));
                            assertEquals(expected, table(parser, input), "invocation-local recovery");
                            assertEquals(expected, raw(cols, List.of("|a |b", "|===")));
                            assertEquals(List.of(), new TableParser(new TextScanner()).columns(cols), "decimal records remain rejected by public API");
                            assertEquals(" <table class=\"tableblock frame-all grid-all stretch\">\n" +
                                    "  <colgroup>\n   <col style=\"width: 50%;\">\n   <col style=\"width: 50%;\">\n  </colgroup>\n" +
                                    "  <tbody>\n   <tr>\n" +
                                    "    <td class=\"tableblock halign-left valign-top\"><p class=\"tableblock\">a</p></td>\n" +
                                    "    <td class=\"tableblock halign-left valign-top\"><p class=\"tableblock\">b</p></td>\n" +
                                    "   </tr>\n  </tbody>\n </table>\n", html(expected));
                        })));
    }

    @Test
    void inferredLayoutUsesLogicalColumnVisitsIncludingColspansAndDataRecords() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var parser = parser(profile);
            assertEquals(new Table(List.of(List.of(new Text(List.of(), "a", Map.of("colspan", "2"))), List.of(text("b"), text("c"))),
                    Map.of("cols", "1.5,2.5"), EQUAL_COLUMNS), table(parser, input("1.5,2.5", "2+|a\n|b |c")));
            for (final var format : List.of("csv", "tsv", "dsv")) {
                final var separator = "tsv".equals(format) ? "\t" : ("csv".equals(format) ? "," : ":");
                final var input = "[format=" + format + ",cols=\"1.5,2.5\"]\n|===\na" + separator + "b\nc" + separator + "d\n|===";
                assertEquals(new Table(List.of(List.of(text("a"), text("b")), List.of(text("c"), text("d"))),
                        Map.of("format", format, "cols", "1.5,2.5"), EQUAL_COLUMNS), table(parser, input));
            }
            assertEquals(new Table(List.of(), Map.of("cols", "1.5,2.5"), List.of()), table(parser, input("1.5,2.5", "")));
        }
    }

    @Test
    void acceptedEmptyZeroMultiplierAndIntegerContractsRemainUnchanged() {
        final var columns = new TableParser(new TextScanner());
        for (final var cols : List.of("", "   ", "0", "0*1", "0*1,1.5")) {
            assertEquals(List.of(), columns.columns(cols), cols);
            for (final var profile : Parser.SyntaxProfile.values()) {
                assertEquals(new Table(List.of(List.of(text("a"), text("b"))), Map.of("cols", cols), List.of()),
                        table(parser(profile), input(cols, "|a |b")), cols);
            }
        }
        final var specs = Map.of(
                "2", List.of(new Table.ColumnSpec(2, null, null, 1, null)),
                "2*1", List.of(new Table.ColumnSpec(2, null, null, 1, null)),
                "03", List.of(new Table.ColumnSpec(1, null, null, 3, null)),
                "1,2", List.of(DEFAULT_COLUMN, new Table.ColumnSpec(1, null, null, 2, null)),
                "1.5,2", List.of(new Table.ColumnSpec(1, null, null, 2, null)),
                "1,2.5", List.of(DEFAULT_COLUMN),
                "2*1.5,2", List.of(new Table.ColumnSpec(1, null, null, 2, null)));
        for (final var entry : specs.entrySet()) {
            assertEquals(entry.getValue(), columns.columns(entry.getKey()));
            for (final var profile : Parser.SyntaxProfile.values()) {
                final var rows = List.of("03", "1.5,2", "1,2.5", "2*1.5,2").contains(entry.getKey()) ?
                        List.of(List.<Element>of(text("a")), List.<Element>of(text("b"))) : List.of(List.<Element>of(text("a"), text("b")));
                assertEquals(new Table(rows, Map.of("cols", entry.getKey()), entry.getValue()),
                        table(parser(profile), input(entry.getKey(), "|a |b")));
            }
        }
    }

    @Test
    void dotNumberAndMultilineCellsHaveObservableTextAndBodyRows() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var parser = parser(profile);
            final var dot = table(parser, "|===\n|.5\n|===\n");
            assertEquals(new Table(List.of(List.of(text(".5"))), Map.of(), List.of()), dot);
            assertEquals(" <table class=\"tableblock frame-all grid-all stretch\">\n" +
                    "  <colgroup>\n   <col style=\"width: 100%;\">\n  </colgroup>\n" +
                    "  <tbody>\n   <tr>\n    <td class=\"tableblock halign-left valign-top\"><p class=\"tableblock\">.5</p></td>\n" +
                    "   </tr>\n  </tbody>\n </table>\n", html(dot));
            for (final var style : List.of("d", "a")) {
                final var multi = table(parser, "[cols=" + style + "]\n|===\n|first\n\nnext\n|===");
                assertEquals(new Table(List.of(List.of(new Paragraph(List.of(new Paragraph(List.of(text("first")), Map.of()),
                                new Paragraph(List.of(text("next")), Map.of())), Map.of()))), Map.of("cols", style),
                        List.of(new Table.ColumnSpec(1, null, null, 1, style))), multi);
                assertEquals(" <table class=\"tableblock frame-all grid-all stretch\">\n" +
                        "  <colgroup>\n   <col style=\"width: 100%;\">\n  </colgroup>\n" +
                        "  <tbody>\n   <tr>\n    <td class=\"tableblock halign-left valign-top\">" +
                        ("a".equals(style) ? "<div class=\"content\">\n <div class=\"paragraph\">\n <p>first</p>\n </div>\n <div class=\"paragraph\">\n <p>next</p>\n </div>\n</div>\n" :
                                "<p class=\"tableblock\">first</p>\n<p class=\"tableblock\">next</p>") +
                        "</td>\n   </tr>\n  </tbody>\n </table>\n", html(multi));
            }
        }
    }

    private Parser parser(final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile));
    }

    private String input(final String cols, final String body) {
        return "[cols=\"" + cols + "\"]\n|===\n" + (body.isEmpty() ? "" : body + "\n") + "|===";
    }

    private Table table(final Parser parser, final String input) {
        return assertInstanceOf(Table.class, parser.parse(input, new Parser.ParserContext(null)).body().children().get(0));
    }

    private Table raw(final String cols, final List<String> lines) {
        final var parser = new TableParser(new TextScanner());
        return parser.parse(new Reader(lines), Map.of("cols", cols), "|===", new TableParser.Context(parser::columns,
                (style, content) -> text(String.join("\n", content)), (element, options) -> element, (elements, spans) -> { }));
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private String html(final Table table) {
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visitTable(table);
        return renderer.result();
    }
}
