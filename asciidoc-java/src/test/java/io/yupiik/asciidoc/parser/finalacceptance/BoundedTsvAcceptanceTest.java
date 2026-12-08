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
package io.yupiik.asciidoc.parser.finalacceptance;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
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
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/** B05 quoted-empty records agree with actual Ruby 2.0.26.
 * Unquoted terminal tabs have a separately recorded compatibility handoff, not Ruby expectations here.
 */
class BoundedTsvAcceptanceTest {
    private static final List<Table.ColumnSpec> COLUMNS = List.of(new Table.ColumnSpec(1, null, null, 1, null),
            new Table.ColumnSpec(1, null, null, 1, null));
    private static final String HTML = " <table class=\"tableblock frame-all grid-all stretch\">\n  <colgroup>\n   <col style=\"width: 50%;\">\n   <col style=\"width: 50%;\">\n  </colgroup>\n  <tbody>\n   <tr>\n    <td class=\"tableblock halign-left valign-top\"></td>\n    <td class=\"tableblock halign-left valign-top\"></td>\n   </tr>\n  </tbody>\n </table>\n";

    @Test
    void explicitAndInferredQuotedEmptyRecordsWithAndWithoutFinalLfUseTheSameFacadeAndDecoderGrid() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final boolean explicit : List.of(false, true)) {
                for (final var ending : List.of("", "\n")) {
                    final var options = explicit ? Map.of("format", "tsv", "cols", "1,1") : Map.of("format", "tsv");
                    final var expected = new Table(List.of(List.of(empty(), empty())), options, explicit ? COLUMNS : List.of());
                    final var document = new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(
                            "[format=tsv" + (explicit ? ",cols=\"1,1\"" : "") + "]\n|===\n\"\"\t\"\"\n|===" + ending,
                            new Parser.ParserContext(null));
                    assertEquals(new Body(List.of(expected)), document.body());
                    final var decoder = new TableParser(new TextScanner()).parse(new Reader(List.of("\"\"\t\"\"", "|===")), options,
                            "|===", new TableParser.Context(cols -> COLUMNS, (style, lines) -> empty(), (element, opts) -> element, null));
                    assertEquals(expected, decoder);
                    assertEquals(HTML, html(document));
                    assertEquals("|  |  |\n| --- | --- |\n", markdown(document));
                }
            }
        }
    }

    @Test
    void includedQuotedEmptyCellsHaveDistinctIdentityAndOnePhysicalNotificationEach() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var calls = new ArrayList<String>();
            final var spans = new IdentityHashMap<Element, List<SourceSpan>>();
            final var file = Path.of("virtual", "part.adoc");
            final RelativeContentResolver resolver = (parent, ref, charset) -> {
                calls.add(ref);
                return Optional.of(new RelativeContentResolver.Resolved(file, List.of("\"\"\t\"\"")));
            };
            final var document = new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(
                    "[format=tsv,cols=\"1,1\"]\n|===\ninclude::part.adoc[]\n|===",
                    new Parser.ParserContext(resolver, (element, span) -> spans.computeIfAbsent(element, key -> new ArrayList<>()).add(span)));
            assertEquals(new Body(List.of(new Table(List.of(List.of(empty(), empty())), Map.of("format", "tsv", "cols", "1,1"), COLUMNS))), document.body());
            assertEquals(List.of("part.adoc"), calls);
            final var table = assertInstanceOf(Table.class, document.body().children().get(0));
            for (final var cell : table.elements().get(0)) {
                assertEquals(List.of(new SourceSpan(file, 1, 1, "")), spans.get(cell));
            }
            assertEquals(HTML, html(document));
            assertEquals("|  |  |\n| --- | --- |\n", markdown(document));
        }
    }

    private Paragraph empty() {
        return new Paragraph(List.of(), Map.of());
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
}
