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
package io.yupiik.asciidoc.parser;

import io.yupiik.asciidoc.model.Admonition;
import io.yupiik.asciidoc.model.Anchor;
import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Author;
import io.yupiik.asciidoc.model.CallOut;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.ConditionalBlock;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.FloatingTitle;
import io.yupiik.asciidoc.model.HorizontalRule;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.OpenBlock;
import io.yupiik.asciidoc.model.OrderedList;
import io.yupiik.asciidoc.model.PageBreak;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.PassthroughBlock;
import io.yupiik.asciidoc.model.Quote;
import io.yupiik.asciidoc.model.Revision;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.preprocessor.ConditionalParser;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.parser.table.TableParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.BiFunction;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static io.yupiik.asciidoc.model.Admonition.Level.NOTE;
import static io.yupiik.asciidoc.model.Admonition.Level.WARNING;
import static io.yupiik.asciidoc.model.Element.ElementType.ATTRIBUTE;
import static io.yupiik.asciidoc.model.Element.ElementType.HORIZONTAL_RULE;
import static io.yupiik.asciidoc.model.Element.ElementType.OPEN_BLOCK;
import static io.yupiik.asciidoc.model.Element.ElementType.PARAGRAPH;
import static io.yupiik.asciidoc.model.Element.ElementType.SECTION;
import static io.yupiik.asciidoc.model.Element.ElementType.TEXT;
import static io.yupiik.asciidoc.model.Text.Style.BOLD;
import static io.yupiik.asciidoc.model.Text.Style.EMPHASIS;
import static io.yupiik.asciidoc.model.Text.Style.ITALIC;
import static io.yupiik.asciidoc.model.Text.Style.MARK;
import static io.yupiik.asciidoc.model.Text.Style.STRIKETHROUGH;
import static io.yupiik.asciidoc.model.Text.Style.SUB;
import static io.yupiik.asciidoc.model.Text.Style.SUP;
import static java.util.Map.entry;
import static java.util.stream.Collectors.toMap;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParserTest {
    private static final Table.ColumnSpec DEFAULT_COLUMN = new Table.ColumnSpec(1, null, null, 1, null);

    @Test
    void styledSpanAroundElements() { // as asciidoctor, the style of a run applies to its links, cross references and code too
        final var body = new Parser().parseBody("""
                The use of *the https://opentelemetry.io/docs/instrumentation/java/automatic/[OpenTelemetry Agent] is not needed nor recommended*.

                _For more information, please refer to xref:cli-tooling.adoc[the Quarkus CLI guide]._

                _This property is deprecated since `3.29` (see https://github.com/quarkusio/quarkus/issues/41016)._

                [.red]#See <<sec>> first.#

                *Do not _ever_ commit secrets.*
                """, new Parser.ParserContext(null));
        assertEquals(
                List.of(
                        new Paragraph(List.of(
                                new Text(List.of(), "The use of ", Map.of()),
                                new Paragraph(List.of(
                                        new Text(List.of(), "the ", Map.of()),
                                        new Link("https://opentelemetry.io/docs/instrumentation/java/automatic/",
                                                new Text(List.of(), "OpenTelemetry Agent", Map.of("", "OpenTelemetry Agent", "nowrap", "true")), Map.of()),
                                        new Text(List.of(), " is not needed nor recommended", Map.of())), Map.of("BOLD", "")),
                                new Text(List.of(), ".", Map.of())), Map.of()),
                        new Paragraph(List.of(new Paragraph(List.of(
                                new Text(List.of(), "For more information, please refer to ", Map.of()),
                                new Macro("xref", "cli-tooling.adoc", Map.of("", "the Quarkus CLI guide"), true),
                                new Text(List.of(), ".", Map.of())), Map.of("ITALIC", ""))), Map.of()),
                        new Paragraph(List.of(new Paragraph(List.of(
                                new Text(List.of(), "This property is deprecated since ", Map.of()),
                                new Code("3.29", Map.of(), true, List.of()),
                                new Text(List.of(), " (see ", Map.of()),
                                new Link("https://github.com/quarkusio/quarkus/issues/41016",
                                        new Text(List.of(), "https://github.com/quarkusio/quarkus/issues/41016", Map.of("nowrap", "true")), Map.of()),
                                new Text(List.of(), ").", Map.of())), Map.of("ITALIC", ""))), Map.of()),
                        new Paragraph(List.of(new Paragraph(List.of(
                                new Text(List.of(), "See ", Map.of()),
                                new Anchor("sec", ""),
                                new Text(List.of(), " first.", Map.of())), Map.of("role", "red", "MARK", ""))), Map.of()),
                        new Paragraph(List.of(new Paragraph(List.of(
                                new Text(List.of(), "Do not ", Map.of()),
                                new Text(List.of(ITALIC), "ever", Map.of()),
                                new Text(List.of(), " commit secrets.", Map.of())), Map.of("BOLD", ""))), Map.of())),
                body.children());
    }

    @Test
    void styledSpanWithRoles() { // the role stays on the run that carries it
        final var body = new Parser().parseBody("""
                Run [.red]*_the link:https://a.io[tool]_* first.

                *See [.red]#this# now.*

                Mind *[.red]#this#* too, and [.blue]*[.red]#that#*.
                """, new Parser.ParserContext(null));
        assertEquals(
                List.of(
                        new Paragraph(List.of(
                                new Text(List.of(), "Run ", Map.of()),
                                new Paragraph(List.of(new Paragraph(List.of(
                                        new Text(List.of(), "the ", Map.of()),
                                        new Link("https://a.io", new Text(List.of(), "tool", Map.of("nowrap", "true", "", "tool")), Map.of("nowrap", "true", "", "tool"))),
                                        Map.of("ITALIC", ""))), Map.of("role", "red", "BOLD", "")),
                                new Text(List.of(), " first.", Map.of())), Map.of()),
                        new Paragraph(List.of(new Paragraph(List.of(
                                new Text(List.of(), "See ", Map.of()),
                                new Text(List.of(MARK), "this", Map.of("role", "red")),
                                new Text(List.of(), " now.", Map.of())), Map.of("BOLD", ""))), Map.of()),
                        new Paragraph(List.of(
                                new Text(List.of(), "Mind ", Map.of()),
                                new Paragraph(List.of(new Text(List.of(MARK), "this", Map.of("role", "red"))), Map.of("BOLD", "")),
                                new Text(List.of(), " too, and ", Map.of()),
                                new Paragraph(List.of(new Text(List.of(MARK), "that", Map.of("role", "red"))), Map.of("role", "blue", "BOLD", "")),
                                new Text(List.of(), ".", Map.of())), Map.of())),
                body.children());
    }

    @Test
    public void doubleDollarAndQuotingForMacro() {
        final var body = new Parser()
                .parseBody("xref:foo[$$bar$$]\n__link:https://foo.bar[$$dummy$$]__", new Parser.ParserContext(null));
        assertEquals(
                List.of(
                        new Paragraph(
                                List.of(
                                        new Macro("xref", "foo", Map.of("", "bar"), true),
                                        new Text(List.of(), "\n", Map.of()), // the physical line end
                                        new Paragraph(List.of(
                                                new Link("https://foo.bar", new Text(List.of(), "dummy", Map.of("nowrap", "true", "", "dummy")), Map.of("", "dummy", "nowrap", "true"))), Map.of("ITALIC", ""))
                                ), Map.of())),
                body.children());
    }

    @Test
    void inlineMacroTextKeepsItsSingleQuotes() { // asciidoctor reads the text of an xref or an unknown macro as written
        final var body = new Parser().parseBody("xref:other.adoc['Getting started'] and tooltip:x['hint']", new Parser.ParserContext(null));
        assertEquals(
                List.of(new Paragraph(List.of(
                        new Macro("xref", "other.adoc", Map.of("", "'Getting started'"), true),
                        new Text(List.of(), " and ", Map.of()),
                        new Macro("tooltip", "x", Map.of("", "'hint'"), true)), Map.of())),
                body.children());
    }

    @Test
    void singleQuotedNamedValueInAMacroAndUnclosedQuote() { // as asciidoctor, window='_blank' gives _blank, a quote never closed stays text
        final var body = new Parser().parseBody("See link:https://example.org[the site,window='_blank'].\n\n[title='unclosed]\nText.",
                new Parser.ParserContext(null));
        assertEquals(
                List.of(
                        new Paragraph(List.of(
                                new Text(List.of(), "See ", Map.of()),
                                new Link("https://example.org",
                                        new Text(List.of(), "the site", Map.of("", "the site", "nowrap", "true", "window", "_blank")),
                                        Map.of("", "the site", "nowrap", "true", "window", "_blank")),
                                new Text(List.of(), ".", Map.of())), Map.of()),
                        new Text(List.of(), "Text.", Map.of("title", "'unclosed"))),
                body.children());
    }

    @Test
    void singleQuotedValueEdgeCases() { // an empty value is kept, as asciidoctor's AttributeList (alt="" marks a decorative image; it set nothing before), and an escaped quote closes nothing, as in asciidoctor
        final var body = new Parser().parseBody("[role='']\nA.\n\n[title='It\\'s,role=x]\nB.", new Parser.ParserContext(null));
        assertEquals(
                List.of(
                        new Text(List.of(), "A.", Map.of("role", "")),
                        new Text(List.of(), "B.", Map.of("title", "'It\\'s", "role", "x"))),
                body.children());
    }

    @Test
    void textAfterAClosingSingleQuoteIsNotTheStyle() { // as asciidoctor, [title='It's'] gives the title It, the s' after the quote is the next positional value, which sets nothing after a named attribute, and the block keeps its style
        final var body = new Parser().parseBody("[title='It's',role=x]\n====\na\n====", new Parser.ParserContext(null));
        assertEquals(
                List.of(new OpenBlock(List.of(new Text(List.of(), "a", Map.of())), Map.of("role", "x", "title", "It", "", "example"))),
                body.children());
    }

    @Test
    void linkTextWithoutAnEqualsSignIsOneValue() { // as asciidoctor, for link:, URL and xref: texts; a '=' makes it an attribute list
        assertEquals(
                List.of(new Link("https://example.org", new Text(List.of(), "a, b", Map.of("", "a, b", "nowrap", "true")), Map.of("", "a, b", "nowrap", "true"))),
                new Parser().parseBody("link:https://example.org[a, b]", new Parser.ParserContext(null)).children());
        assertEquals(
                List.of(new Macro("xref", "t", Map.of("", "a, b"), true)),
                new Parser().parseBody("xref:t[a, b]", new Parser.ParserContext(null)).children());
        assertEquals(
                List.of(new Macro("xref", "t", Map.of("", "a", "role", "ref"), true)),
                new Parser().parseBody("xref:t[a,role=ref]", new Parser.ParserContext(null)).children());
    }

    @Test
    void percentInsideAQuotedColsValueIsNotAnOption() { // deploying-to-openshift.adoc: [cols="15%,15%",options="header"] is two columns with a header
        final var body = new Parser().parseBody("""
                [cols="15%,15%",options="header"]
                |===
                |a|b
                |c|d
                |===
                """, new Parser.ParserContext(null));
        assertEquals(1, body.children().size());
        final var table = (Table) body.children().get(0);
        assertEquals(Map.of("cols", "15%,15%", "header-option", ""), table.options());
        assertEquals(2, table.elements().size());
        assertEquals(2, table.elements().get(0).size());
    }

    @Test
    void quotedPositionalWithPercentAndEmptyQuotedValue() { // ["50%,x"] is one style value; title="" sets an empty title, as asciidoctor
        final var body = new Parser().parseBody("""
                ["50%,x",title=""]
                hello
                """, new Parser.ParserContext(null));
        assertEquals(List.of(new Text(List.of(), "hello", Map.of("", "50%,x", "title", ""))), body.children());
    }

    @Test
    void positionalValuesAreNumberedAcrossNamedOnes() { // as asciidoctor's AttributeList: [role=x,Text] has no style (Text was the style before) and the value sets nothing, name= sets an empty value (it was the style before), a last quote is text
        final var context = new Parser.ParserContext(null);
        assertEquals(List.of(new Text(List.of(), "hello", Map.of("role", "x"))),
                new Parser().parseBody("[role=x,Text]\nhello", context).children());
        for (final var bare : List.of(", noheader", ", noheader, footer")) { // bare values after a named attribute are no options, so the table keeps its header (asciidoctor ignores them)
            assertEquals(
                    new Parser().parseBody("[cols=\"1,1\"]\n|===\n|a|b\n\n|c|d\n|===", context).children(),
                    new Parser().parseBody("[cols=\"1,1\"" + bare + "]\n|===\n|a|b\n\n|c|d\n|===", context).children(), bare);
        }
        assertEquals(List.of(new Text(List.of(), "hello", Map.of("x", "", "title", "y", "z", ""))),
                new Parser().parseBody("[x=,title=y,z=]\nhello", context).children());
        assertEquals(List.of(new Text(List.of(), "hello", Map.of("title", "\""))),
                new Parser().parseBody("[title=\"]\nhello", context).children());
        assertEquals(List.of(new Text(List.of(), "hello", Map.of("", "a", "opts", "\""))),
                new Parser().parseBody("[a,\"]\nhello", context).children());
    }

    @Test
    void shorthandsAreReadInAValueStartingWithAMarker() { // never in a named value, so cols="15%,15%" keeps its percents, nor in a plain value, so 50% stays; a later shorthand value is this parser's extension of asciidoctor's style-only rule
        final var context = new Parser.ParserContext(null);
        assertEquals(List.of(new Text(List.of(), "hello", Map.of("role", "r", "opt-option", ""))),
                new Parser().parseBody("[.r%opt]\nhello", context).children());
        assertEquals(List.of(new Text(List.of(), "hello", Map.of("role", "stretch", "autowidth-option", ""))),
                new Parser().parseBody("[%autowidth.stretch]\nhello", context).children());
        assertEquals(List.of(new Text(List.of(), "hello", Map.of("id", "myid", "opt-option", ""))),
                new Parser().parseBody("[%opt#myid]\nhello", context).children());
        assertEquals(List.of(new Text(List.of(), "hello", Map.of("id", "io.yupiik.test.MyObject"))),
                new Parser().parseBody("[#io.yupiik.test.MyObject]\nhello", context).children());
        assertEquals(List.of(new Text(List.of(), "hello", Map.of("id", "a.b", "c-option", "", "role", "d"))),
                new Parser().parseBody("[#a.b%c.d]\nhello", context).children());
        assertEquals(List.of(new Text(List.of(), "hello", Map.of("", "a", "opts", "50%"))),
                new Parser().parseBody("[a, 50%]\nhello", context).children());
        assertEquals(List.of(new Text(List.of(), "hello", Map.of("", "a"))),
                new Parser().parseBody("[a,$$$$]\nhello", context).children());
        final var noCols = (Table) new Parser().parseBody("|===\n|a|b\n|c|d\n|===", context).children().get(0);
        for (final var cols : List.of("[cols=]", "[cols=\"\"]")) { // no column, as asciidoctor, and the value kept as written
            assertEquals(List.of(new Table(noCols.elements(), Map.of("cols", ""), List.of())),
                    new Parser().parseBody(cols + "\n|===\n|a|b\n|c|d\n|===", context).children(), cols);
        }
        assertEquals(List.of(new Text(List.of(), "hello", Map.of("", "NOTE\t#x"))), // a tab is a blank too, so the value is no shorthand (asciidoctor reads none either, and writes the tab as a space)
                new Parser().parseBody("[NOTE\t#x]\nhello", context).children());
        assertEquals(List.of(new Text(List.of(), "text", Map.of("role", "x", "citetitle", "Source"))), // the second positional key of a quote, numbered across the named one as asciidoctor
                new Parser().parseBody("[quote, role=x, Source]\ntext", context).children());
        assertEquals(List.of(new Text(List.of(), "text", Map.of("role", "quoteblock", "attribution", "Author", "citetitle", "Source, Inc."))), // a quoted citetitle keeps its comma
                new Parser().parseBody("[quote, Author, \"Source, Inc.\"]\ntext", context).children());
        assertEquals(List.of(new Text(List.of(), "hello", Map.of("", "a", "opts", "b"))), // a "" before a later value holds its slot and joins no option
                new Parser().parseBody("[a,\"\",b]\nhello", context).children());
        assertEquals(List.of(new Text(List.of(), "text", Map.of("role", "quoteblock", "citetitle", "Cite"))), // the "" holds the attribution slot, as asciidoctor numbers it, and sets nothing
                new Parser().parseBody("[quote, \"\", Cite]\ntext", context).children());
        for (final var empty : List.of("[\"\"]\nhello", "[\"\", role=x]\n====\na\n====", "[source,\"\"]\n----\nx\n----")) { // a quoted "" on a block line sets nothing, as before (asciidoctor has no style for [""] either, but keeps an empty language for [source,""])
            assertEquals(new Parser().parseBody(empty.replace("\"\", ", "").replace(",\"\"", "").replace("[\"\"]\n", ""), context).children(),
                    new Parser().parseBody(empty, context).children(), empty);
        }
        assertEquals(List.of(new Code("x\n", Map.of("language", "java", "nowrap-option", ""), false, List.of())),
                new Parser().parseBody("[source,java,%nowrap]\n----\nx\n----", context).children());
        assertEquals(
                new Parser().parseBody("[NOTE#x]\nhello", context).children(),
                new Parser().parseBody("[NOTE#x ]\nhello", context).children());
        assertEquals(List.of(new Text(List.of(), "hello", Map.of("opt-option", "", "opts", "java"))),
                new Parser().parseBody("[%opt,java]\nhello", context).children());
        assertEquals(List.of(new Text(List.of(), "hello", Map.of("", "a \", 50%, x"))),
                new Parser().parseBody("[\"a \\\", 50%, x\"]\nhello", context).children());
        assertEquals(List.of(new Text(List.of(), "hello", Map.of("", "a b%c"))),
                new Parser().parseBody("[a b%c]\nhello", context).children());
        assertEquals(List.of(new Code("x\n", Map.of("language", "java", "linenums-option", ""), false, List.of())),
                new Parser().parseBody("[source%linenums,java]\n----\nx\n----", context).children());
        assertEquals(Map.of("", "example", "collapsible-option", "", "open-option", ""),
                ((OpenBlock) new Parser().parseBody("[%collapsible%open]\n====\nx\n====", context).children().get(0)).options());
    }

    @Test
    void mailtoTextReadsTheSubjectAndTheBody() { // as asciidoctor, the second and third positional values of a mailto: text
        assertEquals(
                List.of(new Link("mailto:a@b.c",
                        new Text(List.of(), "Text", Map.of("", "Text", "nowrap", "true", "subject", "Subject here", "body", "Body here")),
                        Map.of("subject", "Subject here", "body", "Body here"))),
                new Parser().parseBody("mailto:a@b.c[Text, Subject here, Body here]", new Parser.ParserContext(null)).children());
    }

    // crd-ref-docs uses this kind of formatting
    @Test
    public void tableWithContinuation() {
        var body = new Parser().parseBody(
                """
                        [cols="20a,50a,15a,15a", options="header"]
                        |===
                        | Field | Description | Default | Validation
                        | *`foo`* string | Foo. |  | MaxLength: 10
                        MinLength: 3
                        Pattern: `^[A-Z]$`
                        
                        | *`bar`* string | Bar. |  | MaxLength: 10
                        MinLength: 3
                        Pattern: `^[A-Z]$`
                        
                        |===
                        """,
                new Parser.ParserContext(null)
        );
        assertEquals(1, body.children().size());
        final var table = assertInstanceOf(Table.class, body.children().get(0));
        assertEquals(3, table.elements().size());
        for (final var it : table.elements()) {
            assertEquals(4, it.size());
        }
    }

    // the default table cell fast path stores a single plain-text line as one Text, exactly as the inline parsing would
    @Test
    void plainTableCellIsASingleText() {
        final var body = new Parser().parseBody("""
                |===
                |foo bar|2023-11-09|42
                |x=y|a+b|c/d
                |===
                """, new Parser.ParserContext(null));
        final var table = assertInstanceOf(Table.class, body.children().get(0));
        assertEquals(2, table.elements().size());
        assertEquals(List.of(
                        new Text(List.of(), "foo bar", Map.of()),
                        new Text(List.of(), "2023-11-09", Map.of()),
                        new Text(List.of(), "42", Map.of())),
                table.elements().get(0));
        assertEquals(List.of(
                        new Text(List.of(), "x=y", Map.of()),
                        new Text(List.of(), "a+b", Map.of()),
                        new Text(List.of(), "c/d", Map.of())),
                table.elements().get(1));
    }

    // a cell with inline markup is not a plain text line, so it keeps on the full parsing path and its marks survive
    @Test
    void tableMarkupCellStillParsed() {
        final var body = new Parser().parseBody("""
                |===
                |*bold*|~~strike~~|`code`
                |===
                """, new Parser.ParserContext(null));
        final var table = assertInstanceOf(Table.class, body.children().get(0));
        final var row = table.elements().get(0);
        assertEquals(3, row.size());
        assertEquals(new Text(List.of(Text.Style.BOLD), "bold", Map.of()), row.get(0));
        assertEquals(new Text(List.of(Text.Style.STRIKETHROUGH), "strike", Map.of()), row.get(1));
        assertEquals(new Code("code", Map.of(), true, List.of()), row.get(2));
    }

    // a cell with an attribute reference keeps on the full parsing path too, a lookup happens when it renders
    @Test
    void tableAttributeReferenceCellStillParsed() {
        final var body = new Parser().parseBody("""
                |===
                |{name}
                |===
                """, new Parser.ParserContext(null));
        final var table = assertInstanceOf(Table.class, body.children().get(0));
        final var cell = table.elements().get(0).get(0);
        // the reference is parsed, not stored as a single plain Text as the fast path would
        assertNotEquals(new Text(List.of(), "{name}", Map.of()), cell);
    }

    // Default cells keep dot-prefixed text; actual block delimiters still take the slow path.
    @Test
    void tableCellBlockPrefixedLineStaysOnSlowPath() {
        final var context = new Parser.ParserContext(null);
        for (final var cell : List.of(".5", "== title", "----")) {
            final var table = assertInstanceOf(Table.class, new Parser().parseBody("|===\n|" + cell + "\n|===\n", context).children().get(0));
            if (".5".equals(cell)) {
                assertEquals(List.of(new Text(List.of(), cell, Map.of())), table.elements().get(0), cell);
            } else {
                assertNotEquals(List.of(new Text(List.of(), cell, Map.of())), table.elements().get(0), cell);
            }
        }
    }

    // the cols= and colspan= setups keep their columns and options when the fast path is active
    @Test
    void tableColsAndSpansWithPlainCells() {
        final var body = new Parser().parseBody("""
                [cols="1,1",options="header"]
                |===
                |A|B
                2+|C
                |D|E
                |===
                """, new Parser.ParserContext(null));
        final var table = assertInstanceOf(Table.class, body.children().get(0));
        assertEquals(Map.of("cols", "1,1", "header-option", ""), table.options());
        assertEquals(3, table.elements().size());
        // a plain cell stays a single Text, with or without its span option
        assertEquals(List.of(new Text(List.of(), "A", Map.of()), new Text(List.of(), "B", Map.of())), table.elements().get(0));
        assertEquals(List.of(new Text(List.of(), "C", Map.of("colspan", "2"))), table.elements().get(1));
        assertEquals(List.of(new Text(List.of(), "D", Map.of()), new Text(List.of(), "E", Map.of())), table.elements().get(2));
    }

    @Test
    void definitionList() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                generate-frisby-skeleton.output (env: `GENERATE_FRISBY_SKELETON_OUTPUT`)::
                Where to generate the skeleton. Default: `hcms-frisby`.
                hcms.database-init.enabled (env: `HCMS_DATABASE_INIT_ENABLED`)::
                Should database be initialized at startup. Default: `true`.""".split("\n"))), null);
        assertEquals(List.of(
                new DescriptionList(Map.of(
                        new Paragraph(List.of(
                                new Text(List.of(), "generate-frisby-skeleton.output (env: ", Map.of()),
                                new Code("GENERATE_FRISBY_SKELETON_OUTPUT", Map.of(), true, List.of()),
                                new Text(List.of(), ")", Map.of())), Map.of()),
                        new Paragraph(List.of(
                                new Text(List.of(), "Where to generate the skeleton. Default: ", Map.of()),
                                new Code("hcms-frisby", Map.of(), true, List.of()),
                                new Text(List.of(), ".", Map.of())), Map.of()),
                        new Paragraph(List.of(
                                new Text(List.of(), "hcms.database-init.enabled (env: ", Map.of()),
                                new Code("HCMS_DATABASE_INIT_ENABLED", Map.of(), true, List.of()),
                                new Text(List.of(), ")", Map.of())), Map.of()),
                        new Paragraph(List.of(
                                new Text(List.of(), "Should database be initialized at startup. Default: ", Map.of()),
                                new Code("true", Map.of(), true, List.of()),
                                new Text(List.of(), ".", Map.of())), Map.of())), Map.of())
        ), body.children());
    }

    @Test
    void listWithInlineCode() {
        final var body = new Parser().parseBody(
                new Reader(List.of(
                        "- `alveolus.name`: name of the alveolus the descriptor comes from,",
                        "- `descriptor.name`: name of the descriptor,")), null);
        assertEquals(List.of(
                new UnOrderedList(List.of(
                        new Paragraph(List.of(
                                new Code("alveolus.name", Map.of(), true, List.of()),
                                new Text(List.of(), ": name of the alveolus the descriptor comes from,", Map.of())),
                                Map.of()),
                        new Paragraph(List.of(
                                new Code("descriptor.name", Map.of(), true, List.of()),
                                new Text(List.of(), ": name of the descriptor,", Map.of())),
                                Map.of())), Map.of())
        ), body.children());
    }

    @Test
    void xrefInParenthesisInList() {
        final var body = new Parser().parseBody(
                new Reader(List.of("* *foo-bar-dummy* (xref:other.adoc[other]): some description.")), null);
        assertEquals(List.of(
                new UnOrderedList(List.of(
                        new Paragraph(List.of(
                                new Text(List.of(BOLD), "foo-bar-dummy", Map.of()),
                                new Text(List.of(), " (", Map.of()),
                                new Macro("xref", "other.adoc", Map.of("", "other"), true),
                                new Text(List.of(), "): some description.", Map.of())), Map.of())), Map.of())
        ), body.children());
    }

    @Test
    void parseHeader() {
        final var header = new Parser().parseHeader(new Reader(List.of("= Title", ":attr-1: v1", ":attr-2: v2", "", "content")));
        assertEquals("Title", header.title());
        assertEquals(Map.of("attr-1", "v1", "attr-2", "v2", "authorcount", "0"), header.attributes());
    }

    @Test
    void parseHeaderWithoutTitle() {
        final var header = new Parser().parseHeader(new Reader(List.of(":attr-1: v1", ":attr-2: v2", "", "content")));
        assertEquals("", header.title());
        assertEquals(Map.of("attr-1", "v1", "attr-2", "v2", "authorcount", "0"), header.attributes());
    }

    @Test
    void parseHeaderWithBlockAttributesBeforeTitle() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "[id=foo]",
                "= Fighter",
                "",
                "Yes the music band.")));
        assertEquals("Fighter", header.title());
        assertEquals(Map.of("id", "foo", "authorcount", "0"), header.attributes());
    }

    @Test
    void parseHeaderWithBlockAttributesAndClassBeforeTitle() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "[#foo]",
                "[.bar]",
                "= Fighter")));
        assertEquals("Fighter", header.title());
        assertEquals(Map.of("id", "foo", "role", "bar", "authorcount", "0"), header.attributes());
    }

    @Test
    void parseHeaderWithBlockAnchorBeforeTitle() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "[[foo]]",
                "= Fighter",
                "",
                "Yes the music band.")));
        assertEquals("Fighter", header.title());
        assertEquals(Map.of("id", "foo", "authorcount", "0"), header.attributes());
    }

    @Test
    void lineBeforeTheTitleStartingWithAnAnchorAndEndingWithALinkIsContent() { // as asciidoctor; it was read as the attributes of the title and lost
        final var document = new Parser().parse(List.of(
                "[[a]] https://x.org/[X]",
                "",
                "= Title",
                "",
                "Body."), new Parser.ParserContext(null));
        assertEquals("", document.header().title());
        assertEquals(Map.of("authorcount", "0"), document.header().attributes());
        assertEquals(List.of(
                new Paragraph(List.of(
                        new Text(List.of(), "", Map.of("id", "a", "anchor", "")),
                        new Text(List.of(), " ", Map.of()),
                        new Link("https://x.org/", new Text(List.of(), "X", Map.of("", "X", "nowrap", "true")), Map.of())), Map.of()),
                new Section(1, new Text(List.of(), "Title", Map.of()), List.of(new Text(List.of(), "Body.", Map.of())), Map.of())), document.body().children());
    }

    @Test
    void attributeLineEndingWithAWhiteSpaceAboveAsciiIsNoTitleAttributeLine() { // the header trims the line as the body does; asciidoctor reads it as text too
        final var header = new Parser().parse(List.of("[.lead]　", "= Title", "", "text"), new Parser.ParserContext(null)).header();
        assertEquals("", header.title());
        assertEquals(Map.of("authorcount", "0"), header.attributes());
    }

    @Test
    void parseHeaderWithBlockAttributesBeforeTitleWithoutHeader() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "[id=foo]",
                "Yes the music band.")));
        assertEquals("", header.title());
        assertEquals(Map.of("authorcount", "0"), header.attributes());
    }

    @Test
    void parseHeaderWithConditionalBlocks() {
        final var content = List.of("""
                = Title
                :idprefix:
                :idseparator: -
                ifndef::env-github[]
                :toc: left
                :icons: font
                endif::[]
                ifdef::env-github[]
                :toc: macro
                :caution-caption: :fire:
                :important-caption: :exclamation:
                :note-caption: :paperclip:
                :tip-caption: :bulb:
                :warning-caption: :warning:
                endif::[]
                """.split("\n"));
        {
            final var header = new Parser().parseHeader(new Reader(content));
            assertEquals("Title", header.title());
            assertEquals(Map.of("idprefix", "", "idseparator", "-", "toc", "left", "icons", "font", "authorcount", "0"), header.attributes());
        }
        {
            final var header = new Parser(Map.of("env-github", "true")).parseHeader(new Reader(content));
            assertEquals("Title", header.title());
            assertEquals(Map.of(
                    "idprefix", "", "idseparator", "-",
                    "toc", "macro",
                    "caution-caption", ":fire:", "important-caption", ":exclamation:",
                    "note-caption", ":paperclip:", "tip-caption", ":bulb:", "warning-caption", ":warning:",
                    "authorcount", "0"), header.attributes());
        }
    }

    @Test
    void parseHeaderWithNamedEndif() { // the named endif did not close the block, so the rest of the document was part of it
        final var content = List.of("""
                = Title
                ifndef::env-github[]
                :toc: left
                endif::env-github[]
                ifdef::env-github[]
                :toc: macro
                endif::env-github[]
                :icons: font
                """.split("\n"));
        assertEquals(
                Map.of("toc", "left", "icons", "font", "authorcount", "0"),
                new Parser().parseHeader(new Reader(content)).attributes());
        assertEquals(
                Map.of("toc", "macro", "icons", "font", "authorcount", "0"),
                new Parser(Map.of("env-github", "true")).parseHeader(new Reader(content)).attributes());
    }

    @Test
    void parseHeaderWithInlineConditionals() { // ifdef::attr[content] has no endif, the content is a single line
        {   // condition is false, the line is dropped but the header parsing goes on
            final var header = new Parser().parseHeader(new Reader(List.of(
                    "= Title",
                    "ifdef::env-github[:imagesdir: ../assets/images/posts]",
                    ":page-layout: post")));
            assertEquals("Title", header.title());
            assertEquals(Map.of("page-layout", "post", "authorcount", "0"), header.attributes());
        }
        {   // condition is true, the content is evaluated as a header line
            final var header = new Parser(Map.of("env-github", "true")).parseHeader(new Reader(List.of(
                    "= Title",
                    "ifdef::env-github[:imagesdir: ../assets/images/posts]",
                    ":page-layout: post")));
            assertEquals("Title", header.title());
            assertEquals(Map.of(
                    "imagesdir", "../assets/images/posts",
                    "page-layout", "post",
                    "authorcount", "0"), header.attributes());
        }
        {   // the attribute the condition tests can be set by the header itself
            final var header = new Parser().parseHeader(new Reader(List.of(
                    "= Title",
                    ":my-flag:",
                    "ifdef::my-flag[:page-set-by-inline: yes]")));
            assertEquals(Map.of(
                    "my-flag", "",
                    "page-set-by-inline", "yes",
                    "authorcount", "0"), header.attributes());
        }
        {   // ifndef inline form
            final var header = new Parser().parseHeader(new Reader(List.of(
                    "= Title",
                    "ifndef::env-github[:imagesdir: ./images]",
                    ":page-layout: post")));
            assertEquals(Map.of(
                    "imagesdir", "./images",
                    "page-layout", "post",
                    "authorcount", "0"), header.attributes());
        }
    }

    @Test
    void parseHeaderWithMultipleAttributesConditionals() { // "," is an or, "+" is an and
        final var orForm = List.of(
                "= Title",
                "ifdef::env-github,env-browser[:imagesdir: ../assets/images/posts]",
                ":page-layout: post");
        assertEquals(
                Map.of("page-layout", "post", "authorcount", "0"),
                new Parser().parseHeader(new Reader(orForm)).attributes());
        assertEquals(
                Map.of("imagesdir", "../assets/images/posts", "page-layout", "post", "authorcount", "0"),
                new Parser(Map.of("env-browser", "true")).parseHeader(new Reader(orForm)).attributes());

        final var andForm = List.of(
                "= Title",
                "ifdef::env-github+env-browser[:imagesdir: ../assets/images/posts]",
                ":page-layout: post");
        assertEquals(
                Map.of("page-layout", "post", "authorcount", "0"),
                new Parser(Map.of("env-github", "true")).parseHeader(new Reader(andForm)).attributes());
        assertEquals(
                Map.of("imagesdir", "../assets/images/posts", "page-layout", "post", "authorcount", "0"),
                new Parser(Map.of("env-github", "true", "env-browser", "true")).parseHeader(new Reader(andForm)).attributes());

        // as of asciidoctor an empty name is an undefined attribute so a trailing separator is never true
        final var trailingSeparator = List.of(
                "= Title",
                "ifdef::env-github+[:imagesdir: ../assets/images/posts]",
                ":page-layout: post");
        assertEquals(
                Map.of("page-layout", "post", "authorcount", "0"),
                new Parser(Map.of("env-github", "true")).parseHeader(new Reader(trailingSeparator)).attributes());
    }

    @Test
    void parseHeaderWithIfeval() { // as asciidoctor, ifeval::[{version} > 1] has no target, it was read as the author line
        final var content = """
                = Release notes
                :version: %s
                ifeval::[{version} > 1]
                :page-layout: post
                endif::[]
                ifeval::["{backend-x}" == "html5"]
                :page-kind: web
                endif::[]

                Body.
                """;
        {
            final var document = new Parser(Map.of("backend-x", "html5")).parse(content.formatted("2"), new Parser.ParserContext(null));
            assertEquals(List.of(), document.header().author());
            assertEquals(Map.of("version", "2", "page-layout", "post", "page-kind", "web", "authorcount", "0"), document.header().attributes());
            assertEquals(List.of(new Text(List.of(), "Body.", Map.of())), document.body().children()); // no endif::[] left in the body
        }
        {
            final var document = new Parser().parse(content.formatted("0"), new Parser.ParserContext(null));
            assertEquals(List.of(), document.header().author());
            assertEquals(Map.of("version", "0", "authorcount", "0"), document.header().attributes());
            assertEquals(List.of(new Text(List.of(), "Body.", Map.of())), document.body().children());
        }
    }

    @Test
    void parseHeaderConditionalsAfterTheAuthorLine() { // the attributes set before the author line are known to the conditions after it
        final var content = List.of(
                "= Title",
                ":version: %s",
                "Jane Doe",
                "ifeval::[{version} > 1]",
                ":page-layout: post",
                "endif::[]",
                "ifdef::version[]",
                ":page-kind: release",
                "endif::[]");
        assertEquals(
                Map.of("author", "Jane Doe", "authors", "Jane Doe", "firstname", "Jane", "lastname", "Doe",
                        "authorinitials", "JD", "authorcount", "1",
                        "version", "2", "page-layout", "post", "page-kind", "release"),
                new Parser().parseHeader(new Reader(content.stream().map(it -> it.formatted("2")).toList())).attributes());
        assertEquals(
                Map.of("author", "Jane Doe", "authors", "Jane Doe", "firstname", "Jane", "lastname", "Doe",
                        "authorinitials", "JD", "authorcount", "1",
                        "version", "0", "page-kind", "release"),
                new Parser().parseHeader(new Reader(content.stream().map(it -> it.formatted("0")).toList())).attributes());
    }

    @Test
    void parseHeaderWithAnIncludeWithoutTarget() { // as asciidoctor, include::[] is not a directive, so it is the author line
        final var header = new Parser().parseHeader(new Reader(List.of("= Title", "include::[]", ":page-layout: post")));
        assertEquals(List.of(new Author("include::[]", "", "include::[]", null, null, "i")), header.author());
        assertEquals("post", header.attributes().get("page-layout"));
    }

    @Test
    void parseHeaderAndContent() {
        final var doc = new Parser().parse(List.of("= Title", "", "++++", "pass", "++++"), new Parser.ParserContext(null));
        assertEquals("Title", doc.header().title());
        assertEquals(Map.of("authorcount", "0"), doc.header().attributes());
        assertEquals(List.of(new PassthroughBlock("pass", Map.of())), doc.body().children());
    }

    @Test
    void parseMultiLineAttributesHeader() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= Title", ":attr-1: v1", ":attr-2: v2\\", "  and it continues", "", "content")));
        assertEquals("Title", header.title());
        assertEquals(Map.of("attr-1", "v1", "attr-2", "v2 and it continues", "authorcount", "0"), header.attributes());
    }

    @Test
    void parseAuthorLine() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= Title", "firstname middlename lastname <email>", "revision number, revision date: revision revmark", ":attr: value")));
        assertEquals("Title", header.title());
        assertEquals(List.of(new Author(
                "firstname middlename lastname", "email",
                "firstname", "middlename", "lastname", "fml")), header.author());
        // as of asciidoctor "revision number" is dropped since a revision number without a date requires a "v" prefix
        assertEquals(new Revision("", "revision date", "revision revmark"), header.revision());
        assertEquals(Map.ofEntries(
                Map.entry("attr", "value"),
                Map.entry("authorcount", "1"),
                Map.entry("author", "firstname middlename lastname"),
                Map.entry("authors", "firstname middlename lastname"),
                Map.entry("email", "email"),
                Map.entry("firstname", "firstname"),
                Map.entry("middlename", "middlename"),
                Map.entry("lastname", "lastname"),
                Map.entry("authorinitials", "fml"),
                Map.entry("revnumber", ""),
                Map.entry("revdate", "revision date"),
                Map.entry("revremark", "revision revmark")), header.attributes());
    }

    @Test
    void parseMultipleAuthorsLine() { // sample of https://docs.asciidoctor.org/asciidoc/latest/document/multiple-authors/
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= The Intrepid Chronicles",
                "Kismet R. Lee <kismet@asciidoctor.org>; B. Steppenwolf; Pax Draeke <pax@asciidoctor.org>",
                "",
                "content")));
        assertEquals("The Intrepid Chronicles", header.title());
        assertEquals(List.of(
                new Author("Kismet R. Lee", "kismet@asciidoctor.org", "Kismet", "R.", "Lee", "KRL"),
                new Author("B. Steppenwolf", "", "B.", null, "Steppenwolf", "BS"),
                new Author("Pax Draeke", "pax@asciidoctor.org", "Pax", null, "Draeke", "PD")), header.author());
    }

    @Test
    void parseAuthorLineCommaIsNotAnAuthorSeparator() { // only ";" is, as of the specification
        final var header = new Parser().parseHeader(new Reader(List.of("= Title", "Doc Writer, Junior Writer", "", "content")));
        // the shape is unknown so the whole entry is the name and the firstname
        assertEquals(List.of(new Author(
                "Doc Writer, Junior Writer", "",
                "Doc Writer, Junior Writer", null, null, "D")), header.author());
    }

    @Test
    void parseAuthorLineWithAdjoinedNames() {
        final var header = new Parser().parseHeader(new Reader(List.of("= Title", "Mary_Sue Bronte", "", "content")));
        assertEquals(List.of(new Author("Mary Sue Bronte", "", "Mary Sue", null, "Bronte", "MB")), header.author());
    }

    @Test
    void parseAuthorAttributes() { // sample of https://docs.asciidoctor.org/asciidoc/latest/document/author-attribute-entries/
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= My Title",
                ":author: Dave Grohl",
                ":email: grohl@foofighter.com",
                "",
                "Some content here.")));
        assertEquals("My Title", header.title());
        assertAuthors(List.of(new Author("Dave Grohl", "grohl@foofighter.com")), header.author());
        assertEquals(Map.of(
                "authorcount", "1", "author", "Dave Grohl", "authors", "Dave Grohl", "email", "grohl@foofighter.com",
                "firstname", "Dave", "lastname", "Grohl", "authorinitials", "DG"), header.attributes());
    }

    @Test
    void parseAuthorAttributeWithoutMail() {
        final var header = new Parser().parseHeader(new Reader(List.of("= My Title", ":author: Dave Grohl", "", "content")));
        assertAuthors(List.of(new Author("Dave Grohl", "")), header.author());
    }

    @Test
    void parseMailAttributeWithoutAuthorIsIgnored() { // no author means no author list
        final var header = new Parser().parseHeader(new Reader(List.of("= My Title", ":email: grohl@foofighter.com", "", "content")));
        assertEquals(List.of(), header.author());
    }

    @Test
    void parseAuthorAttributeWithMail() { // as of asciidoctor the mail is part of the name there, :email: is the way
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= My Title", ":author: Dave Grohl <grohl@foofighter.com>", "", "content")));
        assertAuthors(List.of(new Author("Dave Grohl <grohl@foofighter.com>", "")), header.author());
        assertEquals("Dave", header.attributes().get("firstname")); // deduced ignoring the mail
        assertEquals("Grohl", header.attributes().get("middlename"));
        assertEquals("DG", header.attributes().get("authorinitials"));
    }

    @Test
    void parseAuthorLineWithMailAndMoreThanThreeNames() { // as of asciidoctor the mail is kept in the name there too
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= My Title", "Al Bob Chuck Dave <ad@example.com>", "", "content")));
        assertAuthors(List.of(new Author("Al Bob Chuck Dave <ad@example.com>", "")), header.author());
    }

    @Test
    void parseAuthorAttributeCantDefineMultipleAuthors() { // as of the spec ";" is not a separator there
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= My Title", ":author: Dave Grohl; Taylor Hawkins", "", "content")));
        assertAuthors(List.of(new Author("Dave Grohl; Taylor Hawkins", "")), header.author());
    }

    @Test
    void parseAuthorsAttribute() { // asciidoctor extension of the spec: multiple authors with an attribute
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= My Title",
                ":authors: Dave Grohl; Taylor Hawkins",
                ":email: grohl@foofighter.com",
                ":email_2: hawkins@foofighter.com",
                "",
                "content")));
        assertAuthors(List.of(
                new Author("Dave Grohl", "grohl@foofighter.com"),
                new Author("Taylor Hawkins", "hawkins@foofighter.com")), header.author());
    }

    @Test
    void parseAuthorAttributeOverridesAuthorLine() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= My Title", "Dave Grohl <grohl@foofighter.com>", ":author: Taylor Hawkins", "", "content")));
        assertAuthors(List.of(new Author("Taylor Hawkins", "grohl@foofighter.com")), header.author());
    }

    @Test
    void parseMailAttributeOverridesAuthorLine() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= My Title", "Dave Grohl <grohl@nirvana.com>", ":email: grohl@foofighter.com", "", "content")));
        assertAuthors(List.of(new Author("Dave Grohl", "grohl@foofighter.com")), header.author());
    }

    @Test
    void parseAuthorAttributeMatchingAuthorLineKeepsAllAuthors() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= My Title", "Dave Grohl; Taylor Hawkins", ":author: Dave Grohl", "", "content")));
        assertAuthors(List.of(new Author("Dave Grohl", ""), new Author("Taylor Hawkins", "")), header.author());
    }

    @Test
    void parseIndexedAuthorAttributes() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= My Title",
                ":author_1: Dave Grohl",
                ":email_1: grohl@foofighter.com",
                ":author_2: Taylor Hawkins",
                ":email_2: hawkins@foofighter.com",
                "",
                "content")));
        assertAuthors(List.of(
                new Author("Dave Grohl", "grohl@foofighter.com"),
                new Author("Taylor Hawkins", "hawkins@foofighter.com")), header.author());
    }

    @Test
    void parseIndexedAuthorAttributesStopOnMissingIndex() { // author_3 is ignored since author_2 is missing
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= My Title", ":author_1: Dave Grohl", ":author_3: Nate Mendel", "", "content")));
        assertAuthors(List.of(new Author("Dave Grohl", "")), header.author());
    }

    @Test
    void parseIndexedAuthorAttributeIgnoredWithoutFirstOne() { // author_1 is required to start the list
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= My Title", ":author_2: Taylor Hawkins", "", "content")));
        assertEquals(List.of(), header.author());
    }

    @Test
    void parseIndexedAuthorAttributeOverridesAuthorLine() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= My Title", "Dave Grohl; Taylor Hawkins", ":author_2: Nate Mendel", "", "content")));
        assertAuthors(List.of(new Author("Dave Grohl", ""), new Author("Nate Mendel", "")), header.author());
    }

    @Test
    void parseIndexedAuthorAttributeCantCompleteASingleAuthorLine() { // a single author does not set author_1
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= My Title", "Dave Grohl", ":author_2: Taylor Hawkins", "", "content")));
        assertAuthors(List.of(new Author("Dave Grohl", "")), header.author());
    }

    @Test
    void parseAuthorLineAfterAttributes() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= My Title", ":toc: left", "Dave Grohl <grohl@foofighter.com>", "", "content")));
        assertAuthors(List.of(new Author("Dave Grohl", "grohl@foofighter.com")), header.author());
        assertEquals(Map.of(
                "toc", "left",
                "authorcount", "1", "author", "Dave Grohl", "authors", "Dave Grohl", "email", "grohl@foofighter.com",
                "firstname", "Dave", "lastname", "Grohl", "authorinitials", "DG"), header.attributes());
    }

    @Test
    void parseAuthorLineUsingAnAttribute() { // sample of https://docs.asciidoctor.org/asciidoc/latest/document/multiple-authors/
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= My Title", ":reg: (R)", "AsciiDoc{reg} WG; Another Author", "", "content")));
        assertAuthors(List.of(new Author("AsciiDoc(R) WG", ""), new Author("Another Author", "")), header.author());
        // as of asciidoctor the substitution makes the names be deduced as attribute values, ie not validated
        assertEquals("AsciiDoc(R)", header.attributes().get("firstname"));
        assertEquals("WG", header.attributes().get("lastname"));
    }

    @Test
    void parseSingleAuthorLineUsingAnAttribute() { // no indexed attribute there so the name is not re-deduced
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= My Title", ":reg: (R)", "AsciiDoc{reg} WG", "", "content")));
        assertAuthors(List.of(new Author("AsciiDoc(R) WG", "")), header.author());
        assertEquals("AsciiDoc(R) WG", header.attributes().get("firstname"));
        assertEquals("A", header.attributes().get("authorinitials"));
    }

    @Test
    void authorAttributeBeforeTheAuthorLineDoesNotOverrideIt() { // it is its reference value, as of asciidoctor
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= My Title", ":author: Taylor Hawkins", "Dave Grohl", "", "content")));
        assertAuthors(List.of(new Author("Taylor Hawkins", "")), header.author());
        assertEquals("Taylor Hawkins", header.attributes().get("author")); // kept as set
        assertEquals("Dave Grohl", header.attributes().get("authors")); // but deduced from the author line
        assertEquals("Dave", header.attributes().get("firstname"));
    }

    @Test
    void authorsAttributeBeforeTheAuthorLineDoesNotOverrideIt() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= My Title", ":authors: Taylor Hawkins; Nate Mendel", "Dave Grohl", "", "content")));
        assertAuthors(List.of(new Author("Dave Grohl", "")), header.author());
        assertEquals("1", header.attributes().get("authorcount"));
        assertEquals("Taylor Hawkins; Nate Mendel", header.attributes().get("authors"));
    }

    @Test
    void anyLineFollowingTheTitleIsTheAuthorLine() { // an empty line is required to end the header, as of asciidoctor
        final var doc = new Parser().parse(
                List.of("= Title", "* item", "", "content"), new Parser.ParserContext(null));
        assertAuthors(List.of(new Author("* item", "")), doc.header().author());
        assertEquals(List.of(new Text(List.of(), "content", Map.of())), doc.body().children());
    }

    @Test
    void blockMacroFollowingTheTitleIsTheAuthorLine() { // preprocessor macros (include, ifdef, ...) are not
        final var doc = new Parser().parse(
                List.of("= Title", "image::foo.png[]", "", "content"), new Parser.ParserContext(null));
        assertAuthors(List.of(new Author("image::foo.png[]", "")), doc.header().author());
        assertEquals(List.of(new Text(List.of(), "content", Map.of())), doc.body().children());
    }

    @Test
    void parseAuthorLineWithUnexpectedShapeKeepsItAsIs() { // more than 3 names, underscores are not adjoining names
        final var header = new Parser().parseHeader(new Reader(List.of("= Title", "A_1 B_2 C_3 D_4", "", "content")));
        assertAuthors(List.of(new Author("A_1 B_2 C_3 D_4", "")), header.author());
    }

    @Test
    void parseHeaderAttributesWithComments() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= Title", ":attr-1: v1", "// a comment", "////", "a comment block", "////", ":attr-2: v2", "", "content")));
        assertEquals(Map.of("attr-1", "v1", "attr-2", "v2", "authorcount", "0"), header.attributes());
    }

    @Test
    void authorsExposeTheDeducedNames() { // they are read back from the attributes as asciidoctor Document#authors does
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= Title", "Kismet R. Lee <kismet@asciidoctor.org>; Steppenwolf", "", "content")));
        assertEquals(List.of(
                new Author("Kismet R. Lee", "kismet@asciidoctor.org", "Kismet", "R.", "Lee", "KRL"),
                new Author("Steppenwolf", "", "Steppenwolf", null, null, "S")), header.author());
    }

    @Test
    void authorsExposeTheDeducedNamesOfAttributeEntries() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= Title", ":author: Al Bob Chuck Dave", ":authorinitials: XX", "", "content")));
        // the third name holds the remaining ones and the explicit initials are kept
        assertEquals(List.of(new Author(
                "Al Bob Chuck Dave", "",
                "Al", "Bob", "Chuck Dave", "XX")), header.author());
    }

    @Test
    void parseAuthorLineAttributes() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= Title", "Kismet R. Lee <kismet@asciidoctor.org>; B. Steppenwolf", "", "content")));
        assertEquals(Map.ofEntries(
                Map.entry("authorcount", "2"),
                Map.entry("authors", "Kismet R. Lee, B. Steppenwolf"),
                Map.entry("author", "Kismet R. Lee"),
                Map.entry("email", "kismet@asciidoctor.org"),
                Map.entry("firstname", "Kismet"),
                Map.entry("middlename", "R."),
                Map.entry("lastname", "Lee"),
                Map.entry("authorinitials", "KRL"),
                Map.entry("author_1", "Kismet R. Lee"),
                Map.entry("email_1", "kismet@asciidoctor.org"),
                Map.entry("firstname_1", "Kismet"),
                Map.entry("middlename_1", "R."),
                Map.entry("lastname_1", "Lee"),
                Map.entry("authorinitials_1", "KRL"),
                Map.entry("author_2", "B. Steppenwolf"),
                Map.entry("firstname_2", "B."),
                Map.entry("lastname_2", "Steppenwolf"),
                Map.entry("authorinitials_2", "BS")), header.attributes());
    }

    @Test
    void authorLineAttributesDoNotOverrideAttributeEntries() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= Title", ":firstname: Zoe", ":authorinitials: XX", "Doc Writer", "", "content")));
        assertEquals("Zoe", header.attributes().get("firstname"));
        assertEquals("XX", header.attributes().get("authorinitials"));
        assertEquals("Writer", header.attributes().get("lastname"));
        assertEquals("Doc Writer", header.attributes().get("author"));
    }

    @Test
    void authorAttributeEntryOverridesTheDeducedAttributesButNotTheInitials() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= Title", ":author: Doc Writer", ":firstname: Zoe", ":authorinitials: XX", "", "content")));
        assertEquals("Doc", header.attributes().get("firstname"));
        assertEquals("XX", header.attributes().get("authorinitials"));
    }

    @Test
    void authorsAttributeEntryOverridesTheDeducedInitials() { // contrarily to the author one, as of asciidoctor
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= Title", ":authors: Doc Writer; Jane Doe", ":authorinitials: XX", "", "content")));
        assertEquals("DW", header.attributes().get("authorinitials"));
    }

    @Test
    void authorAttributeEntryKeepsTheAuthorLineMail() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= Title", "Dave Grohl <grohl@nirvana.com>", ":author: Taylor Hawkins", "", "content")));
        assertEquals("grohl@nirvana.com", header.attributes().get("email"));
        assertEquals("Taylor Hawkins", header.attributes().get("author"));
    }

    @Test
    void mailAttributeFallsBackOnTheFirstIndexedOne() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= Title", ":author_1: Dave Grohl", ":email_1: g@f.com", ":author_2: Taylor Hawkins", "", "content")));
        assertEquals("g@f.com", header.attributes().get("email"));
    }

    @Test
    void parseRevisionLines() {
        assertEquals(new Revision("1.0", "", ""), revision("v1.0"));
        assertEquals(new Revision("", "2013-01-01", ""), revision("2013-01-01"));
        assertEquals(new Revision("", "1.0", ""), revision("1.0")); // a revision number without a date needs a "v"
        assertEquals(new Revision("1.0", "2013-01-01", "Ring in the new year release"),
                revision("v1.0, 2013-01-01: Ring in the new year release"));
        assertEquals(new Revision("1.0", "Jan 01, 2013", ""), revision("1.0, Jan 01, 2013"));
        assertEquals(new Revision("1.0", "", ""), revision("v1.0,"));
        assertEquals(new Revision("", "1.0", "remark"), revision("1.0: remark"));
        assertEquals(new Revision("", "random text here", ""), revision("random text here"));
        assertEquals(new Revision("", "Some text", "with colon"), revision("Some text: with colon"));
        assertEquals(new Revision("1.0", "2013-01-01", "the remark"), revision("  v1.0 ,  2013-01-01 :  the remark"));
    }

    @Test
    void revisionLineAttributes() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= Title", "Doc Writer", "v1.0, 2013-01-01: the remark", "", "content")));
        assertEquals("1.0", header.attributes().get("revnumber"));
        assertEquals("2013-01-01", header.attributes().get("revdate"));
        assertEquals("the remark", header.attributes().get("revremark"));
    }

    @Test
    void revisionAttributeEntriesWinOverTheRevisionLine() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= Title", ":revdate: 2020-01-01", "Doc Writer", "v1.0, 2013-01-01", "", "content")));
        assertEquals("2020-01-01", header.attributes().get("revdate"));
        assertEquals("1.0", header.attributes().get("revnumber"));
    }

    @Test
    void notARevisionLineStaysInTheBody() { // only a line starting with ':' is not a revision line
        final var doc = new Parser().parse(
                List.of("= Title", "Doc Writer", ": remark", "", "content"), new Parser.ParserContext(null));
        assertEquals(new Revision("", "", ""), doc.header().revision());
        assertEquals(List.of(
                new Text(List.of(), ": remark", Map.of()),
                new Text(List.of(), "content", Map.of())), doc.body().children());
    }

    private void assertAuthors(final List<Author> expected, final List<Author> actual) { // names and mails only
        assertEquals(
                expected.stream().map(it -> new Author(it.name(), it.mail())).toList(),
                actual.stream().map(it -> new Author(it.name(), it.mail())).toList());
    }

    private Revision revision(final String revisionLine) {
        return new Parser().parseHeader(new Reader(List.of("= Title", "Doc Writer", revisionLine, "", "content"))).revision();
    }

    @Test
    void parseSectionRightAfterHeaderAttributes() {
        // as of asciidoctor the header ends on an empty line so this section is the author line, an empty line
        // is required after the header to get it in the body
        final var doc = new Parser().parse(
                List.of("= Title", ":attr: value", "== Section", "", "content"), new Parser.ParserContext(null));
        assertAuthors(List.of(new Author("== Section", "")), doc.header().author());
        assertEquals(List.of(new Text(List.of(), "content", Map.of())), doc.body().children());
    }

    @Test
    void parseAuthorAttribute() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= Title",
                ":author: Dave Grohl",
                ":email: grohl@foofighter.com")));
        assertEquals("Title", header.title());
        assertAuthors(List.of(new Author("Dave Grohl", "grohl@foofighter.com")), header.author());
        assertEquals(Map.of(
                "author", "Dave Grohl", "email", "grohl@foofighter.com",
                "authors", "Dave Grohl", "firstname", "Dave", "lastname", "Grohl", "authorinitials", "DG",
                "authorcount", "1"), header.attributes());
    }

    @Test
    void parseAuthorAttributeWithoutEmail() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= Title",
                ":author: Dave Grohl")));
        assertEquals("Title", header.title());
        assertAuthors(List.of(new Author("Dave Grohl", "")), header.author());
        assertEquals(Map.of(
                "author", "Dave Grohl",
                "authors", "Dave Grohl", "firstname", "Dave", "lastname", "Grohl", "authorinitials", "DG",
                "authorcount", "1"), header.attributes());
    }

    @Test
    void parseMultipleAuthorsWithAttributes() { // the comma is not an author separator so it stays a single author
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= Title",
                ":author: Dave Grohl, Taylor Hawkins",
                ":email: grohl@foofighter.com")));
        assertEquals("Title", header.title());
        assertAuthors(List.of(new Author("Dave Grohl, Taylor Hawkins", "grohl@foofighter.com")), header.author());
        assertEquals(Map.of(
                "author", "Dave Grohl, Taylor Hawkins", "email", "grohl@foofighter.com",
                "authors", "Dave Grohl, Taylor Hawkins",
                "firstname", "Dave", "middlename", "Grohl,", "lastname", "Taylor Hawkins", "authorinitials", "DGT",
                "authorcount", "1"), header.attributes());
    }

    @Test
    void parseAuthorLineAndAttributesCombined() { // the attribute entries are read after the author line so they win
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= Title",
                "John Doe <john@example.com>",
                ":author: Dave Grohl",
                ":email: grohl@foofighter.com")));
        assertEquals("Title", header.title());
        assertAuthors(List.of(new Author("Dave Grohl", "grohl@foofighter.com")), header.author());
        assertEquals(Map.of(
                "author", "Dave Grohl", "email", "grohl@foofighter.com",
                "authors", "Dave Grohl", "firstname", "Dave", "lastname", "Grohl", "authorinitials", "DG",
                "authorcount", "1"), header.attributes());
    }

    @Test
    void manPageTitle() {
        final var header = new Parser().parseHeader(new Reader(List.of("= ls(1)")));
        assertEquals("ls(1)", header.title());
        assertEquals("manpage", header.attributes().get("doctype"));
        assertEquals("ls", header.attributes().get("manname"));
        assertEquals("1", header.attributes().get("mansection"));
    }

    @Test
    void parseHeaderWhenMissing() {
        final var header = new Parser().parseHeader(new Reader(List.of("paragraph")));
        assertEquals("", header.title());
        assertEquals(Map.of("authorcount", "0"), header.attributes());
    }

    @Test
    void parseParagraph() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                Mark my words, #automation is essential#.
                                
                ##Mark##up refers to value that contains formatting ##mark##s.
                                
                Where did all the [.underline]#cores# go?
                                
                We need [.line-through]#ten# twenty VMs.
                                
                A [.myrole]#custom role# must be fulfilled by the theme.""".split("\n"))), null);
        assertEquals(
                List.of(
                        new Paragraph(List.of(
                                new Text(List.of(), "Mark my words, ", Map.of()),
                                new Text(List.of(MARK), "automation is essential", Map.of()),
                                new Text(List.of(), ".", Map.of())
                        ), Map.of()),
                        new Paragraph(List.of(
                                new Text(List.of(MARK), "Mark", Map.of()),
                                new Text(List.of(), "up refers to value that contains formatting ", Map.of()),
                                new Text(List.of(MARK), "mark", Map.of()),
                                new Text(List.of(), "s.", Map.of())
                        ), Map.of()),
                        new Paragraph(List.of(
                                new Text(List.of(), "Where did all the ", Map.of()),
                                new Text(List.of(MARK), "cores", Map.of("role", "underline")),
                                new Text(List.of(), " go?", Map.of())
                        ), Map.of()),
                        new Paragraph(List.of(
                                new Text(List.of(), "We need ", Map.of()),
                                new Text(List.of(MARK), "ten", Map.of("role", "line-through")),
                                new Text(List.of(), " twenty VMs.", Map.of())
                        ), Map.of()),
                        new Paragraph(List.of(
                                new Text(List.of(), "A ", Map.of()),
                                new Text(List.of(MARK), "custom role", Map.of("role", "myrole")),
                                new Text(List.of(), " must be fulfilled by the theme.", Map.of())
                        ), Map.of())
                ),
                body.children());
    }

    @Test
    void inlineMarkWithRole() {
        // a #…# span prefixed by a role keeps the MARK style, and a bare positional role is read as a role
        assertEquals(
                List.of(new Paragraph(List.of(
                        new Text(List.of(), "Where did all the ", Map.of()),
                        new Text(List.of(MARK), "cores", Map.of("role", "underline")),
                        new Text(List.of(), " go? ", Map.of()),
                        new Text(List.of(MARK, BOLD), "in\u00e9vitable", Map.of("role", "red")),
                        new Text(List.of(), " = fin.", Map.of())
                ), Map.of())),
                new Parser().parseBody(new Reader(List.of("Where did all the [.underline]#cores# go? [red]#*in\u00e9vitable*# = fin.")), null).children());
    }

    @Test
    void parseParagraphMultiline() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                Mark my words, #automation is essential#.
                                
                ##Mark##up refers to value that contains formatting ##mark##s.
                Where did all the [.underline]#cores# go?
                                
                end.
                """.split("\n"))), null);
        assertEquals(
                List.of(
                        new Paragraph(List.of(
                                new Text(List.of(), "Mark my words, ", Map.of()),
                                new Text(List.of(MARK), "automation is essential", Map.of()),
                                new Text(List.of(), ".", Map.of())
                        ), Map.of()),
                        new Paragraph(List.of(
                                new Text(List.of(MARK), "Mark", Map.of()),
                                new Text(List.of(), "up refers to value that contains formatting ", Map.of()),
                                new Text(List.of(MARK), "mark", Map.of()),
                                new Text(List.of(), "s.\nWhere did all the ", Map.of()),
                                new Text(List.of(MARK), "cores", Map.of("role", "underline")),
                                new Text(List.of(), " go?", Map.of())
                        ), Map.of()),
                        new Text(List.of(), "end.", Map.of())
                ),
                body.children());
    }

    @Test
    void links() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                https://yupiik.io[Yupiik OSS,role=external,window=_blank]
                                
                This can be in a sentence about https://yupiik.io[Yupiik OSS].
                """.split("\n"))), null);
        assertEquals(
                List.of(
                        new Link("https://yupiik.io", new Text(List.of(), "Yupiik OSS", Map.of("role", "external", "nowrap", "true", "window", "_blank", "", "Yupiik OSS")), Map.of("role", "external", "window", "_blank")),
                        new Paragraph(List.of(
                                new Text(List.of(), "This can be in a sentence about ", Map.of()),
                                new Link("https://yupiik.io", new Text(List.of(), "Yupiik OSS", Map.of("nowrap", "true", "", "Yupiik OSS")), Map.of()),
                                new Text(List.of(), ".", Map.of())
                        ), Map.of())
                ),
                body.children());
    }

    @Test
    void linkNoOpt() {
        assertEquals(
                List.of(new Link("https://yupiik.io", new Text(List.of(), "https://yupiik.io", Map.of("nowrap", "true")), Map.of())),
                new Parser().parseBody(new Reader(List.of("https://yupiik.io")), null).children());
        assertEquals(
                List.of(new Paragraph(
                        List.of(
                                new Text(List.of(), "in a sentence ", Map.of()),
                                new Link("https://yupiik.io", new Text(List.of(), "https://yupiik.io", Map.of("nowrap", "true")), Map.of()),
                                new Text(List.of(), " and multiple ", Map.of()),
                                new Link("https://www.yupiik.io", new Text(List.of(), "https://www.yupiik.io", Map.of("nowrap", "true")), Map.of()),
                                new Text(List.of(), " links.", Map.of())),
                        Map.of())),
                new Parser().parseBody(new Reader(List.of("in a sentence https://yupiik.io and multiple https://www.yupiik.io links.")), null).children());
    }

    @Test
    void linkTrailingPunctuation() { // as of asciidoctor the punctuation which follows a bare url is not part of it
        assertEquals(
                List.of(new Paragraph(List.of(
                        new Text(List.of(), "See ", Map.of()),
                        new Link("https://yupiik.io", new Text(List.of(), "https://yupiik.io", Map.of("nowrap", "true")), Map.of()),
                        new Text(List.of(), "; then ", Map.of()),
                        new Link("https://www.yupiik.io", new Text(List.of(), "https://www.yupiik.io", Map.of("nowrap", "true")), Map.of()),
                        new Text(List.of(), ", ok.", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("See https://yupiik.io; then https://www.yupiik.io, ok.")), null).children());
        assertEquals(
                List.of(new Paragraph(List.of(
                        new Text(List.of(), "(see ", Map.of()),
                        new Link("https://yupiik.io", new Text(List.of(), "https://yupiik.io", Map.of("nowrap", "true")), Map.of()),
                        new Text(List.of(), ") and more", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("(see https://yupiik.io) and more")), null).children());
    }

    @Test
    void doubleBacktickCodeExecutesLinkMacroAndKeepsInnerBackticks() {
        assertEquals(
                List.of(new Paragraph(List.of(new Paragraph(List.of(
                        new Text(List.of(), " ", Map.of()),
                        new Link("#id", new Paragraph(List.of(new Paragraph(List.of(
                                new Macro("pass", "a[i].b", Map.of("pass-subs", "specialcharacters"), true)),
                                Map.of("yupiik-internal-pass-quoted-code", "true"))), Map.of("", "+a[i].b+", "nowrap", "true")),
                                Map.of("", "+a[i].b+", "nowrap", "true")),
                        new Text(List.of(), " ", Map.of())), Map.of("yupiik-internal-pass-quoted-code", "true"))), Map.of())),
                new Parser().parseBody(new Reader(List.of("`` link:#id[`+a[i].b+`] ``")), null).children());
    }

    @Test
    void doubleBacktickCodeExecutesReferencesAndKeepsSurroundingText() {
        assertEquals(
                List.of(new Paragraph(List.of(
                        new Text(List.of(), "before", Map.of()),
                        new Paragraph(List.of(
                                new Link("#id", new Code("text", Map.of("", "text", "nowrap", "true"), true, List.of()),
                                        Map.of("", "text", "nowrap", "true")),
                                new Text(List.of(), " ", Map.of()),
                                new Anchor("missing", ""),
                                new Text(List.of(), " ", Map.of()),
                                new Macro("xref", "missing", Map.of(), true),
                                new Text(List.of(), " ", Map.of()),
                                new Text(List.of(), "", Map.of("anchor", "", "id", "anchor"))),
                                Map.of("yupiik-internal-pass-quoted-code", "true")),
                        new Text(List.of(), "after ", Map.of()),
                        new Code("code", Map.of(), true, List.of()),
                        new Text(List.of(), ".", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of(
                        "before``link:#id[`text`] <<missing>> xref:missing[] [[anchor]]``after `code`.")), null).children());
    }

    @Test
    void doubleBacktickCodeExecutesDirectUrl() {
        assertEquals(
                List.of(new Paragraph(List.of(new Paragraph(List.of(
                        new Link("https://yupiik.io", new Text(List.of(), "Yupiik OSS", Map.of("", "Yupiik OSS", "nowrap", "true")), Map.of())),
                        Map.of("yupiik-internal-pass-quoted-code", "true"))), Map.of())),
                new Parser().parseBody(new Reader(List.of("``https://yupiik.io[Yupiik OSS]``")), null).children());
    }

    @Test
    void linkInCode() {
        final var body = new Parser().parseBody(new Reader(List.of("`https://yupiik.io[Yupiik OSS]`")), null);
        assertEquals(
                List.of(new Link("https://yupiik.io", "Yupiik OSS", Map.of("role", "inline-code"))),
                body.children());
    }

    @Test
    void urlFollowedByTextInCodeExecutesMacros() { // Ruby 2.0.26 links the URL inside parser-produced code.
        assertEquals(
                List.of(new Paragraph(List.of(
                        new Text(List.of(), "calling ", Map.of()),
                        new Paragraph(List.of(
                                new Link("http://localhost:8080/people?name=Peter", new Text(List.of(), "http://localhost:8080/people?name=Peter", Map.of("nowrap", "true")), Map.of()),
                                new Text(List.of(), " Peterson", Map.of())), Map.of("yupiik-internal-pass-quoted-code", "true")),
                        new Text(List.of(), " would return:", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("calling `http://localhost:8080/people?name=Peter Peterson` would return:")), null).children());
        assertEquals(
                List.of(new Paragraph(List.of(
                        new Text(List.of(), "See ", Map.of()),
                        new Paragraph(List.of(
                                new Link("https://yupiik.io", new Text(List.of(), "Yupiik", Map.of("", "Yupiik", "nowrap", "true")), Map.of()),
                                new Text(List.of(), " site", Map.of())), Map.of("yupiik-internal-pass-quoted-code", "true")),
                        new Text(List.of(), " or ", Map.of()),
                        new Code("mailto:a@b.c foo", Map.of(), true, List.of()),
                        new Text(List.of(), ".", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("See `https://yupiik.io[Yupiik] site` or `mailto:a@b.c foo`.")), null).children());
    }

    @Test
    void urlEndedByAnAttributeInCodeExecutesMacros() { // The unresolved attribute retains its existing lazy evaluator.
        final var body = new Parser().parseBody(new Reader(List.of("For Keycloak, use `https://host:port/realms/{realm}`, replacing `{realm}`.")), null);
        final var paragraph = assertInstanceOf(Paragraph.class, body.children().get(0));
        final var quoted = assertInstanceOf(Paragraph.class, paragraph.children().get(1));
        final var attribute = assertInstanceOf(Attribute.class, quoted.children().get(1));
        assertEquals("realm", attribute.attribute());
        assertEquals(List.of(new Text(List.of(), "chosen", Map.of())), attribute.evaluator().apply("chosen"));
        assertEquals(List.of(new Paragraph(List.of(
                        new Text(List.of(), "For Keycloak, use ", Map.of()),
                        new Paragraph(List.of(
                                new Link("https://host:port/realms/", new Text(List.of(), "https://host:port/realms/", Map.of("nowrap", "true")), Map.of()),
                                attribute), Map.of("yupiik-internal-pass-quoted-code", "true")),
                        new Text(List.of(), ", replacing ", Map.of()),
                        new Code("{realm}", Map.of(), true, List.of()),
                        new Text(List.of(), ".", Map.of())), Map.of())),
                body.children());
    }

    @Test
    void linkMacroWithRole() {
        assertEquals(
                List.of(new Link( "foo", new Text(List.of(), "foo", Map.of("role", "test", "nowrap", "true")), Map.of("role", "test", "nowrap", "true"))),
                new Parser().parseBody(new Reader(List.of("link:foo[role=\"test\"]")), null).children());
    }

    @Test
    void roleShorthandAddsToANamedRole() { // as asciidoctor, '.alpha' does not replace role=beta, it is added to it
        final var body = new Parser().parseBody(new Reader(List.of("[.alpha,role=beta]", "Text.")), null);
        assertEquals( // one text with no style, so the parser unwraps its paragraph
                List.of(new Text(List.of(), "Text.", Map.of("role", "beta alpha"))), body.children());
    }

    @Test
    void namedRoleSurvivesALaterShorthand() { // the named role used to be dropped, whichever side it was written on
        final var body = new Parser().parseBody(new Reader(List.of("[role=beta,.alpha]", "Text.")), null);
        assertEquals(
                List.of(new Text(List.of(), "Text.", Map.of("role", "beta alpha"))), body.children());
    }

    @Test
    void twoShorthandsInOneAttributeListBothApply() { // the second one used to replace the first
        final var body = new Parser().parseBody(new Reader(List.of("[.alpha,.beta]", "Text.")), null);
        assertEquals(
                List.of(new Text(List.of(), "Text.", Map.of("role", "alpha beta"))), body.children());
    }

    @Test
    void severalRolesInOneShorthandAreUnchanged() { // '[.alpha.beta]' already gave both, and still does
        final var body = new Parser().parseBody(new Reader(List.of("[.alpha.beta]", "Text.")), null);
        assertEquals(
                List.of(new Text(List.of(), "Text.", Map.of("role", "alpha beta"))), body.children());
    }

    @Test
    void linksAttribute() {
        final var body = new Parser().parseBody(new Reader(List.of(":url: https://yupiik.io", "", "{url}[Yupiik OSS]")), null);
        assertEquals(
                List.of(new Link("https://yupiik.io", new Text(List.of(), "Yupiik OSS", Map.of("", "Yupiik OSS", "nowrap", "true")), Map.of())),
                body.children());
    }

    @Test
    void parseParagraphAndSections() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                == Section #1
                                
                ##Mark##up refers to value that contains formatting ##mark##s.
                Where did all the [.underline]#cores# go?
                                
                == Section #2
                                
                Something key.
                """.split("\n"))), null);
        assertEquals(
                List.of(
                        new Section(
                                2,
                                new Text(List.of(), "Section #1", Map.of()),
                                List.of(new Paragraph(List.of(
                                        new Text(List.of(MARK), "Mark", Map.of()),
                                        new Text(List.of(), "up refers to value that contains formatting ", Map.of()),
                                        new Text(List.of(MARK), "mark", Map.of()),
                                        new Text(List.of(), "s.\nWhere did all the ", Map.of()),
                                        new Text(List.of(MARK), "cores", Map.of("role", "underline")),
                                        new Text(List.of(), " go?", Map.of())), Map.of())), Map.of()),
                        new Section(
                                2,
                                new Text(List.of(), "Section #2", Map.of()),
                                List.of(new Text(List.of(), "Something key.", Map.of())), Map.of())
                ),
                body.children());
    }

    @Test
    void options() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                [.first]
                = Section #1
                                
                [.second]
                == Section #2
                                
                [.center]
                Something key.
                """.split("\n"))), null);
        assertEquals(
                List.of(
                        new Section(
                                1, new Text(List.of(), "Section #1", Map.of()),
                                List.of(new Section(
                                        2, new Text(List.of(), "Section #2", Map.of()),
                                        List.of(new Text(List.of(), "Something key.", Map.of("role", "center"))),
                                        Map.of("role", "second"))),
                                Map.of("role", "first"))
                ),
                body.children());
    }

    @Test
    void colonInTitle() {
        final var body = new Parser().parseBody(new Reader(List.of("== foo :: bar")), null);
        assertEquals(
                List.of(new Section(2, new Text(List.of(), "foo :: bar", Map.of()), List.of(), Map.of())),
                body.children());
    }

    @Test
    void plusInList() {
        final var body = new Parser().parseBody(new Reader(List.of("* foo++")), null);
        assertEquals(
                List.of(new UnOrderedList(List.of(new Text(List.of(), "foo++", Map.of())), Map.of())),
                body.children());
    }

    @Test
    void leadingDots() {
        final var body = new Parser().parseBody(new Reader(List.of("... foobar")), null);
        assertEquals(
                List.of(new OrderedList(List.of(new Text(List.of(), "foobar", Map.of())), Map.of("style", "lowerroman"))),
                body.children());
    }

    @Test
    void dataAttributes() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                [.step,data-foo=bar,data-dummy="true"]
                == Section #1
                                
                first
                                
                [.step,data-foo=bar2,data-dummy="true"]
                == Section #2
                                
                === Nested section
                                
                Something key.
                """.split("\n"))), null);
        assertEquals(
                List.of(
                        new Section(
                                2, new Text(List.of(), "Section #1", Map.of()),
                                List.of(new Text(List.of(), "first", Map.of())),
                                Map.of("data-dummy", "true", "data-foo", "bar", "role", "step")),
                        new Section(
                                2, new Text(List.of(), "Section #2", Map.of()),
                                List.of(new Section(
                                        3, new Text(List.of(), "Nested section", Map.of()),
                                        List.of(new Text(List.of(), "Something key.", Map.of())),
                                        Map.of())),
                                Map.of("role", "step", "data-dummy", "true", "data-foo", "bar2"))),
                body.children());
    }

    @Test
    void blanksAroundAttributeNamesAndValues() { // as asciidoctor, they are not part of the name or of the value, except in quotes
        final var body = new Parser(Map.of("version", "1.0")).parseBody(new Reader(List.of("""
                [source, xml, subs="attributes+"]
                ----
                <version>{version}</version>
                ----

                [source,java,\ttitle = " Spaced title " ]
                ----
                run();
                ----

                [.configuration-reference, cols="1,1"]
                |===
                |Name|Value
                |===

                image::logo.png[Quarkus logo, width=100]
                """.split("\n"))), null);
        assertEquals(
                List.of(
                        new Code("<version>1.0</version>\n", Map.of("language", "xml", "subs", "attributes+"), false, List.of()),
                        new Code("run();\n", Map.of("language", "java", "title", " Spaced title "), false, List.of()),
                        new Table(
                                List.of(List.of(new Text(List.of(), "Name", Map.of()), new Text(List.of(), "Value", Map.of()))),
                                Map.of("role", "configuration-reference", "cols", "1,1"), List.of(DEFAULT_COLUMN, DEFAULT_COLUMN)),
                        new Macro("image", "logo.png", Map.of("", "Quarkus logo", "width", "100"), false)),
                body.children());
    }

    @Test
    void includeAttributesAfterABlank() { // the tag was ignored, so the whole file was included
        final var body = new Parser().parseBody(
                new Reader(List.of("include::snippet.adoc[leveloffset=+1, tag=snippet-a]")),
                (ref, encoding) -> switch (ref) {
                    case "snippet.adoc" -> Optional.of(List.of(
                            "Not included.",
                            "",
                            "// tag::snippet-a[]",
                            "== Included",
                            "// end::snippet-a[]"));
                    default -> Optional.empty();
                });
        assertEquals(List.of(new Section(3, new Text(List.of(), "Included", Map.of()), List.of(), Map.of())), body.children());
    }

    @Test
    void parseParagraphAndSectionsAndSubsections() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                == Section #1
                                
                first
                                
                == Section #2
                                
                === Nested section
                                
                Something key.
                                
                ==== And it can
                                
                go far
                                
                === Another nested section
                                
                === Even without content
                                
                yes
                """.split("\n"))), null);
        assertEquals(
                List.of(
                        new Section(
                                2,
                                new Text(List.of(), "Section #1", Map.of()),
                                List.of(new Text(List.of(), "first", Map.of())), Map.of()),
                        new Section(
                                2,
                                new Text(List.of(), "Section #2", Map.of()),
                                List.of(
                                        new Section(
                                                3,
                                                new Text(List.of(), "Nested section", Map.of()),
                                                List.of(
                                                        new Text(List.of(), "Something key.", Map.of()),
                                                        new Section(
                                                                4,
                                                                new Text(List.of(), "And it can", Map.of()),
                                                                List.of(new Text(List.of(), "go far", Map.of())), Map.of())), Map.of()),
                                        new Section(
                                                3,
                                                new Text(List.of(), "Another nested section", Map.of()),
                                                List.of(), Map.of()),
                                        new Section(
                                                3,
                                                new Text(List.of(), "Even without content", Map.of()),
                                                List.of(new Text(List.of(), "yes", Map.of())), Map.of())), Map.of())),
                body.children());
    }

    @Test
    void parseDiscreteHeadingInsideItsSection() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                == Section A

                para A

                [discrete]
                == Same level as the section

                para B

                [discrete]
                ### Markdown style, one level below

                para C

                == Section D

                para D
                """.split("\n"))), null);
        assertEquals(
                List.of(
                        new Section(
                                2,
                                new Text(List.of(), "Section A", Map.of()),
                                List.of(
                                        new Text(List.of(), "para A", Map.of()),
                                        new FloatingTitle(2, new Text(List.of(), "Same level as the section", Map.of()), Map.of("", "discrete")),
                                        new Text(List.of(), "para B", Map.of()),
                                        new FloatingTitle(3, new Text(List.of(), "Markdown style, one level below", Map.of()), Map.of("", "discrete")),
                                        new Text(List.of(), "para C", Map.of())), Map.of()),
                        new Section(
                                2,
                                new Text(List.of(), "Section D", Map.of()),
                                List.of(new Text(List.of(), "para D", Map.of())), Map.of())),
                body.children());
    }

    @Test
    void parseFloatHeadingAboveItsSectionLevel() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                == Section A

                === Section B

                para B

                [float]
                == Above the level of B

                para C

                === Section E

                para E
                """.split("\n"))), null);
        assertEquals(
                List.of(
                        new Section(
                                2,
                                new Text(List.of(), "Section A", Map.of()),
                                List.of(
                                        new Section(
                                                3,
                                                new Text(List.of(), "Section B", Map.of()),
                                                List.of(
                                                        new Text(List.of(), "para B", Map.of()),
                                                        new FloatingTitle(2, new Text(List.of(), "Above the level of B", Map.of()), Map.of("", "float")),
                                                        new Text(List.of(), "para C", Map.of())), Map.of()),
                                        new Section(
                                                3,
                                                new Text(List.of(), "Section E", Map.of()),
                                                List.of(new Text(List.of(), "para E", Map.of())), Map.of())), Map.of())),
                body.children());
    }

    @Test
    void code() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                [source,java,.hljs]
                ----
                public record Foo() {
                }
                ----
                """.split("\n"))), null);
        assertEquals(
                List.of(new Code("public record Foo() {\n}\n", Map.of("language", "java", "role", "hljs"), false, List.of())),
                body.children());
    }

    @Test
    void bareLinkBetweenAngleBrackets() { // as asciidoctor, `<https://yupiik.io>` loses its brackets; a lone `>` stays in the url and the brackets around an email stay text
        final var url = new Link("https://a.io", new Text(List.of(), "https://a.io", Map.of("nowrap", "true")), Map.of());
        assertEquals(
                List.of(new Paragraph(List.of(new Text(List.of(), "See ", Map.of()), url, new Text(List.of(), " now.", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("See <https://a.io> now.")), null).children());
        assertEquals(
                List.of(new Paragraph(List.of(new Text(List.of(), "See ", Map.of()), url, new Text(List.of(), ".", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("See <https://a.io>.")), null).children());
        for (final var after : List.of("\"", "'s", "]", ">", "text")) { // the url ends at the first `>`, whatever follows it
            assertEquals(
                    List.of(new Paragraph(List.of(new Text(List.of(), "\"", Map.of()), url, new Text(List.of(), after, Map.of())), Map.of())),
                    new Parser().parseBody(new Reader(List.of("\"<https://a.io>" + after)), null).children(), after);
        }
        assertEquals(
                List.of(new Paragraph(List.of(
                        new Link("https://a.io/x", new Text(List.of(), "https://a.io/x", Map.of("nowrap", "true")), Map.of()),
                        new Text(List.of(), "y>", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("<https://a.io/x>y>")), null).children());
        assertEquals( // no `>` before the blank: the `<` is text and the url is bare, as before; asciidoctor links nothing there (backlog)
                List.of(new Paragraph(List.of(new Text(List.of(), "<", Map.of()), url, new Text(List.of(), " and>", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("<https://a.io and>")), null).children());
        assertEquals(
                List.of(new Paragraph(List.of(
                        new Link("https://a.io/p?q=1&r=2#f", new Text(List.of(), "https://a.io/p?q=1&r=2#f", Map.of("nowrap", "true")), Map.of()),
                        new Text(List.of(), " and ", Map.of()),
                        new Link("http://b.org/x.html", new Text(List.of(), "http://b.org/x.html", Map.of("nowrap", "true")), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("<https://a.io/p?q=1&r=2#f> and <http://b.org/x.html>")), null).children());
        assertEquals(
                List.of(new Link("https://a.io>x", new Text(List.of(), "https://a.io>x", Map.of("nowrap", "true")), Map.of())),
                new Parser().parseBody(new Reader(List.of("https://a.io>x")), null).children());
        assertEquals(
                List.of(new Paragraph(List.of(
                        new Text(List.of(), "Write <", Map.of()),
                        new Link("mailto:me@x.io", new Text(List.of(), "me@x.io", Map.of("nowrap", "true")), Map.of()),
                        new Text(List.of(), "> now.", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("Write <me@x.io> now.")), null).children());
    }

    @Test
    void bareLinkBetweenAngleBracketsWithBlanks() { // as asciidoctor, with blanks inside the brackets both brackets stay text around a bare link
        final var url = new Link("https://a.io", new Text(List.of(), "https://a.io", Map.of("nowrap", "true")), Map.of());
        assertEquals(
                List.of(new Paragraph(List.of(new Text(List.of(), "< ", Map.of()), url, new Text(List.of(), " >", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("< https://a.io >")), null).children());
        assertEquals(
                List.of(new Paragraph(List.of(new Text(List.of(), "< ", Map.of()), url, new Text(List.of(), " > ", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("< https://a.io > ")), null).children());
        assertEquals(
                List.of(new Paragraph(List.of(new Text(List.of(), "See < ", Map.of()), url, new Text(List.of(), " > now.", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("See < https://a.io > now.")), null).children());
        assertEquals( // asciidoctor reads a first line that starts with a blank as a literal paragraph (#142), so the blank starts the second line
                List.of(new Paragraph(List.of(new Text(List.of(), "Text\n < ", Map.of()), url, new Text(List.of(), " > ", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("Text", " < https://a.io > ")), null).children());
        for (final var text : List.of("< something else >", "< something else > ")) {
            assertEquals(List.of(new Text(List.of(), text, Map.of())), new Parser().parseBody(new Reader(List.of(text)), null).children(), text);
        }
        assertEquals(
                List.of(new Text(List.of(), "Text\n < something else > ", Map.of())),
                new Parser().parseBody(new Reader(List.of("Text", " < something else > ")), null).children());
    }

    @Test
    void bareLinkBetweenAngleBracketsInStructures() { // as asciidoctor, the brackets go in a list, a description list, a table cell and an admonition
        final var url = new Link("https://a.io", new Text(List.of(), "https://a.io", Map.of("nowrap", "true")), Map.of());
        final var seeUrlNow = new Paragraph(List.of(new Text(List.of(), "See ", Map.of()), url, new Text(List.of(), " now.", Map.of())), Map.of());
        assertEquals( // the shape of the quarkus guide building-native-image.adoc
                List.of(new UnOrderedList(List.of(new Paragraph(List.of(
                        new Text(List.of(), "Downloads", Map.of()),
                        new UnOrderedList(List.of(new Paragraph(List.of(
                                new Text(List.of(), "Download from ", Map.of()),
                                url,
                                new Text(List.of(), " or ", Map.of()),
                                new Link("https://b.io", new Text(List.of(), "https://b.io", Map.of("nowrap", "true")), Map.of()),
                                new Text(List.of(), ", and unpack it.", Map.of())), Map.of())), Map.of())), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("* Downloads", "** Download from <https://a.io> or <https://b.io>, and unpack it.")), null).children());
        assertEquals(
                List.of(new OrderedList(List.of(seeUrlNow), Map.of())),
                new Parser().parseBody(new Reader(List.of(". See <https://a.io> now.")), null).children());
        assertEquals(
                List.of(new UnOrderedList(List.of(new Paragraph(List.of(new Text(List.of(), "< ", Map.of()), url, new Text(List.of(), " >", Map.of())), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("* < https://a.io >")), null).children());
        assertEquals(
                List.of(new DescriptionList(Map.of(new Text(List.of(), "term", Map.of()), seeUrlNow), Map.of())),
                new Parser().parseBody(new Reader(List.of("term:: See <https://a.io> now.")), null).children());
        assertEquals(
                List.of(new DescriptionList(Map.of(new Text(List.of(), "term", Map.of()), url), Map.of())),
                new Parser().parseBody(new Reader(List.of("term::", "<https://a.io>")), null).children());
        assertEquals(
                List.of(new DescriptionList(Map.of(url, new Text(List.of(), "desc", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("<https://a.io>:: desc")), null).children());
        assertEquals(
                List.of(new DescriptionList(Map.of(new Text(List.of(), "term", Map.of()), new Text(List.of(), "< something else >", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("term:: < something else >")), null).children());
        assertEquals(
                List.of(new Table(List.of(List.of(url, new Text(List.of(), "b", Map.of()))), Map.of())),
                new Parser().parseBody(new Reader(List.of("|===", "| <https://a.io> | b", "|===")), null).children());
        assertEquals(
                List.of(new Admonition(NOTE, new Paragraph(List.of(new Text(List.of(), "See ", Map.of()), url, new Text(List.of(), ".", Map.of())), Map.of()), Map.of("content-model", "simple"))),
                new Parser().parseBody(new Reader(List.of("NOTE: See <https://a.io>.")), null).children());
        final var urlB = new Link("https://b.io", new Text(List.of(), "https://b.io", Map.of("nowrap", "true")), Map.of());
        final var twoParagraphs = new Paragraph(List.of(
                new Paragraph(List.of(new Text(List.of(), "See ", Map.of()), url, new Text(List.of(), ".", Map.of())), Map.of()),
                new Paragraph(List.of(new Text(List.of(), "Then ", Map.of()), urlB, new Text(List.of(), ".", Map.of())), Map.of())), Map.of());
        assertEquals(
                List.of(new Table(List.of(List.of(new Paragraph(twoParagraphs.children(), Map.of("table-cell-style", "a")))), Map.of())),
                new Parser().parseBody(new Reader(List.of("|===", "a| See <https://a.io>.", "", "Then <https://b.io>.", "|===")), null).children());
        assertEquals(
                List.of(new Admonition(NOTE, twoParagraphs, Map.of())),
                new Parser().parseBody(new Reader(List.of("[NOTE]", "====", "See <https://a.io>.", "", "Then <https://b.io>.", "====")), null).children());
        assertEquals(
                List.of(new Paragraph(List.of(url, urlB), Map.of())),
                new Parser().parseBody(new Reader(List.of("<https://a.io><https://b.io>")), null).children());
    }

    @Test
    void codeConditionalDirectives() { // as asciidoctor's preprocessor, the directives are read with the lines and the code keeps the branch that holds (#238)
        final var code = """
                ----
                before
                ifdef::a[]
                shown
                endif::[]
                ifndef::a[]
                hidden
                endif::[]
                after
                ----
                """;
        assertEquals( // the attribute of the parser
                List.of(new Code("before\nshown\nafter\n", Map.of(), false, List.of())),
                new Parser(Map.of("a", "")).parseBody(new Reader(List.of(code.split("\n"))), null).children());
        assertEquals( // an attribute entry before the block, which a renderer never sees
                List.of(new Code("before\nshown\nafter\n", Map.of(), false, List.of())),
                new Parser().parseBody(new Reader(List.of((":a:\n\n" + code).split("\n"))), null).children());
        assertEquals( // the attribute is not set
                List.of(new Code("before\nhidden\nafter\n", Map.of(), false, List.of())),
                new Parser().parseBody(new Reader(List.of(code.split("\n"))), null).children());
    }

    @Test
    void codeConditionalBranches() { // the inline form, nested directives, else and ifeval, as in a table
        final var body = new Parser(Map.of("a", "", "v", "2")).parseBody(new Reader(List.of("""
                [source,java]
                ----
                ifdef::a[int inline;]
                ifdef::nope[int dropped;]
                ifdef::a[]
                ifdef::b[]
                int never;
                endif::[]
                ifndef::b[]
                int nested;
                endif::[]
                endif::[]
                ifndef::a[]
                int hidden;
                else::[]
                int otherwise;
                endif::[]
                ifeval::[{v} > 1]
                int big;
                endif::[]
                ifeval::[{v} < 1]
                int small;
                endif::[]
                ----
                """.split("\n"))), null);
        assertEquals(
                List.of(new Code("int inline;\nint nested;\nint otherwise;\nint big;\n", Map.of("language", "java"), false, List.of())),
                body.children());
    }

    @Test
    void codeConditionalWithCallouts() { // the markers of the kept lines keep their items, a dropped line takes its marker with it
        final var body = new Parser(Map.of("a", "")).parseBody(new Reader(List.of("""
                ----
                int x; // <1>
                ifdef::nope[]
                int dropped; // <3>
                endif::[]
                ifdef::a[]
                int y; // <2>
                endif::[]
                ----
                <1> one
                <2> two
                """.split("\n"))), null);
        assertEquals(
                List.of(new Code("int x; //\nint y; //\n", Map.of(), false, List.of(
                        List.of(new CallOut(1, new Text(List.of(), "one", Map.of()))),
                        List.of(new CallOut(2, new Text(List.of(), "two", Map.of())))))),
                body.children());
    }

    @Test
    void literalAndPassthroughConditionalDirectives() { // the same reading for a literal and a passthrough block
        final var body = new Parser(Map.of("a", "")).parseBody(new Reader(List.of("""
                ....
                ifdef::a[]
                shown
                endif::[]
                ifndef::a[]
                hidden
                endif::[]
                ....

                ++++
                <b>x</b>
                ifdef::a[]
                <i>shown</i>
                endif::[]
                ifndef::a[]
                <i>hidden</i>
                endif::[]
                ++++
                """.split("\n"))), null);
        assertEquals(
                List.of(new Listing("shown", Map.of()), new PassthroughBlock("<b>x</b>\n<i>shown</i>", Map.of())),
                body.children());
    }

    @Test
    void codeIndentedDirectiveStaysCode() { // as asciidoctor, an opening directive is read from the first column only
        assertEquals(
                List.of(new Code("  ifdef::a[]\n  text\n  endif::[]\n", Map.of(), false, List.of())),
                new Parser(Map.of("a", "")).parseBody(new Reader(List.of("----", "  ifdef::a[]", "  text", "  endif::[]", "----")), null).children());
    }

    @Test
    void codeEscapedDirectiveIsShownAsWritten() { // as asciidoctor and asciidoc, a backslash shows a directive instead of evaluating it, and goes
        assertEquals(
                List.of(new Code("ifdef::a[]\nshown\nendif::[]\n\\not a directive\n", Map.of(), false, List.of())),
                new Parser(Map.of("a", "")).parseBody(new Reader(List.of(
                        "----", "\\ifdef::a[]", "shown", "\\endif::[]", "\\not a directive", "----")), null).children());
        assertEquals(
                List.of(new Listing("ifdef::a[]\nshown\nendif::[]", Map.of())),
                new Parser().parseBody(new Reader(List.of("....", "\\ifdef::a[]", "shown", "\\endif::[]", "....")), null).children());
        assertEquals( // asciidoctor's textual test: trailing blanks ignored, an empty target or an ifeval condition is fine, a target with a blank is not a directive
                List.of(new Code("ifdef::a[]  \nendif::[]  \nifdef::[]\nifeval::x[1 > 0]\n\\endif::a b[]\n", Map.of(), false, List.of())),
                new Parser().parseBody(new Reader(List.of(
                        "----", "\\ifdef::a[]  ", "\\endif::[]  ", "\\ifdef::[]", "\\ifeval::x[1 > 0]", "\\endif::a b[]", "----")), null).children());
    }

    @Test
    void codeCalloutOfADroppedBranchIsAMismatch() { // a marker gone with its branch leaves its item without a line: the mismatch fails by default, `ignore` keeps the document
        final var code = List.of("----", "ifdef::nope[]", "int dropped; // <2>", "endif::[]", "int x; // <1>", "----", "<1> one", "<2> two");
        assertThrows(IllegalArgumentException.class, () -> new Parser().parseBody(new Reader(code), null));
        assertEquals(
                List.of(new Code("int x; //\n", Map.of(), false, List.of(List.of(new CallOut(1, new Text(List.of(), "one", Map.of())))))),
                new Parser(Map.of("callout-mismatch", "ignore")).parseBody(new Reader(code), null).children());
    }

    @Test
    void codeConditionalNestedThreeTimes() { // the devtools includes of quarkus.io nest three directives in one listing, each branch read again
        final var code = List.of("----", "ifdef::a[]", "ifndef::b[]", "ifndef::c[]", "deep", "endif::[]", "last", "endif::[]", "endif::[]", "after", "----", "", "Text.");
        assertEquals(
                List.of(new Code("deep\nlast\nafter\n", Map.of(), false, List.of()), new Text(List.of(), "Text.", Map.of())),
                new Parser(Map.of("a", "")).parseBody(new Reader(code), null).children());
        assertEquals(
                List.of(new Code("last\nafter\n", Map.of(), false, List.of()), new Text(List.of(), "Text.", Map.of())),
                new Parser(Map.of("a", "", "c", "")).parseBody(new Reader(code), null).children());
    }

    @Test
    void attributeUnsetWithATrailingBang() { // :name!: and :!name!: unset as :!name: does, in the body and in the header
        final var body = List.of(":a:", "", "----", "ifdef::a[]", "set", "endif::[]", "----", "", ":a!:", "", "----", "ifdef::a[]", "still set", "endif::[]", "ifndef::a[]", "unset", "endif::[]", "----");
        assertEquals(
                List.of(new Code("set\n", Map.of(), false, List.of()), new Code("unset\n", Map.of(), false, List.of())),
                new Parser().parseBody(new Reader(body), null).children());
        final var bothBangs = List.of(":a:", "", "----", "ifdef::a[]", "set", "endif::[]", "----", "", ":!a!:", "", "----", "ifdef::a[]", "still set", "endif::[]", "ifndef::a[]", "unset", "endif::[]", "----");
        assertEquals(
                List.of(new Code("set\n", Map.of(), false, List.of()), new Code("unset\n", Map.of(), false, List.of())),
                new Parser().parseBody(new Reader(bothBangs), null).children());
        assertNull(new Parser().parseHeader(new Reader(List.of("= T", ":a: 1", ":a!:"))).attributes().get("a"));
        assertNull(new Parser().parseHeader(new Reader(List.of("= T", ":a: 1", ":!a!:"))).attributes().get("a"));
        assertEquals("1", new Parser().parseHeader(new Reader(List.of("= T", ":a: 1", ":!:"))).attributes().get("a"), "an entry with no name unsets nothing");
    }

    @Test
    void codeUnterminatedConditionalIsReported() { // as asciidoctor, the branch runs to the end of the document, with a warning
        final var messages = new ArrayList<String>();
        final var body = new Parser(new Parser.Configuration().setWarning(messages::add))
                .parseBody(new Reader(List.of("----", "ifdef::nope[]", "hidden", "----", "", "After the block.")), null);
        assertEquals(List.of(new Code("", Map.of(), false, List.of())), body.children());
        assertEquals(List.of("Unterminated preprocessor conditional: 'ifdef::nope[]'"), messages);
    }

    @Test
    void codeIndented() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                    [source,xml]
                    ----
                    <dependency>
                        <groupId>io.quarkiverse.qute.web</groupId>
                        <artifactId>quarkus-qute-web</artifactId>
                    </dependency>
                    ----
                """.split("\n"))), null);
        assertEquals(
                List.of(new Code("    <dependency>\n        <groupId>io.quarkiverse.qute.web</groupId>\n        <artifactId>quarkus-qute-web</artifactId>\n    </dependency>\n", Map.of("language", "xml"), false, List.of())),
                body.children());
    }

    @Test
    void passthroughAttributeSubs() {
        final var body = new Parser(Map.of("foo-version", "1")).parseBody(new Reader(List.of("""
                [subs=attributes]
                ++++
                <script defer src="/js/test.js?v={foo-version}"></script>
                ++++
                """.split("\n"))), null);
        assertEquals(
                List.of(new PassthroughBlock("<script defer src=\"/js/test.js?v=1\"></script>", Map.of("subs", "attributes"))),
                body.children());
    }

    @Test
    void codeAttributeSubs() {
        final var body = new Parser(Map.of("foo-version", "1")).parseBody(new Reader(List.of("""
                [subs=attributes]
                ----
                <script defer src="/js/test.js?v={foo-version}"></script>
                ----
                """.split("\n"))), null);
        assertEquals(
                List.of(new Code("<script defer src=\"/js/test.js?v=1\"></script>\n", Map.of("subs", "attributes"), false, List.of())),
                body.children());
    }

    @Test
    void codeAttributeSubsFromDocumentAttributes() { // #120, the header attribute was ignored, only the parser ones were read
        final var doc = new Parser().parse("""
                = Title
                :foo: bar

                [source,java,subs="attributes"]
                ----
                foo("{foo}");
                ----
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        assertEquals(
                List.of(new Code("foo(\"bar\");\n", Map.of("language", "java", "subs", "attributes"), false, List.of())),
                doc.body().children());
    }

    @Test
    void passthroughAttributeSubsFromDocumentAttributes() {
        final var doc = new Parser().parse("""
                = Title
                :foo: bar

                [subs="attributes"]
                ++++
                <b>{foo}</b>
                ++++
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        assertEquals(
                List.of(new PassthroughBlock("<b>bar</b>", Map.of("subs", "attributes"))),
                doc.body().children());
    }

    @Test
    void passthroughIncludeWithDocumentAttributeInPath(@TempDir final Path work) throws IOException {
        Files.writeString(work.resolve("content.html"), "<b>included</b>");
        final var doc = new Parser().parse("= Title\n:partialsdir: " + work + "\n\n++++\ninclude::{partialsdir}/content.html[]\n++++\n",
                new Parser.ParserContext(ContentResolver.of(work)));
        assertEquals(
                List.of(new PassthroughBlock("<b>included</b>", Map.of())),
                doc.body().children());
    }

    @Test
    void codeAfterListContinuation() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                * foo
                +
                [source,java,.hljs]
                ----
                public record Foo() {
                                
                }
                ----
                +
                * bar
                +
                ----
                public record Bar() {
                                
                }
                ----
                +
                * end
                """.split("\n"))), null);
        assertEquals(
                List.of(new UnOrderedList(
                        List.of(
                                new Paragraph(
                                        List.of(
                                                new Paragraph(List.of(new Text(List.of(), "foo", Map.of())), Map.of()),
                                                new Code("public record Foo() {\n\n}\n", Map.of("language", "java", "role", "hljs"), false, List.of())
                                        ),
                                        Map.of()),
                                new Paragraph(
                                        List.of(
                                                new Paragraph(List.of(new Text(List.of(), "bar", Map.of())), Map.of()),
                                                new Code("public record Bar() {\n\n}\n", Map.of(), false, List.of())
                                        ),
                                        Map.of()),
                                new Text(List.of(), "end", Map.of())),
                        Map.of()
                )),
                body.children());
    }

    @Test
    void includeInAListItemAttachesTheBlocksAfterItsContinuations() { // the devtools includes of the quarkus.io guides
        final var body = new Parser().parseBody(new Reader(List.of("""
                :devtools-wrapped:

                * start Quarkus with:
                +
                include::dev.adoc[]
                * open a browser

                :!devtools-wrapped:
                """.split("\n"))), (ref, encoding) -> "dev.adoc".equals(ref) ? Optional.of(List.of(
                "----", "quarkus dev", "----",
                "ifdef::devtools-wrapped[+]",
                "----", "./mvnw quarkus:dev", "+", "----")) : Optional.empty());
        assertEquals(
                List.of(new UnOrderedList(List.of(
                        new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "start Quarkus with:", Map.of())), Map.of()),
                                new Paragraph(List.of(
                                        new Code("quarkus dev\n", Map.of(), false, List.of()),
                                        new Code("./mvnw quarkus:dev\n+\n", Map.of(), false, List.of())), Map.of())), Map.of()),
                        new Text(List.of(), "open a browser", Map.of())), Map.of())),
                body.children());
    }

    @Test
    void includeInAnOrderedListItemOrACalloutAttachesTheBlocksAfterItsContinuations() {
        final ContentResolver resolver = (ref, encoding) -> "two.adoc".equals(ref) ?
                Optional.of(List.of("----", "a", "----", "+", "----", "b", "----")) : Optional.empty();
        final var blocks = new Paragraph(List.of(
                new Code("a\n", Map.of(), false, List.of()),
                new Code("b\n", Map.of(), false, List.of())), Map.of());
        assertEquals(
                List.of(new OrderedList(List.of(
                        new Paragraph(List.of(new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()), blocks), Map.of()),
                        new Text(List.of(), "next", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of(". item", "+", "include::two.adoc[]", ". next")), resolver).children());
        assertEquals(
                List.of(new CallOut(1, new Paragraph(List.of(new Paragraph(List.of(new Text(List.of(), "start with:", Map.of())), Map.of()), blocks), Map.of()))),
                ((Code) new Parser().parseBody(new Reader(List.of("----", "code <1>", "----", "<1> start with:", "+", "include::two.adoc[]")), resolver)
                        .children().get(0)).callOuts());
    }

    @Test
    void includeInAListItemKeepsTheParagraphsAfterItsContinuationsApart() {
        final var reader = List.of("* item", "+", "include::texts.adoc[]", "* next");
        final ContentResolver resolver = (ref, encoding) -> "texts.adoc".equals(ref) ? Optional.of(List.of("first", "+", "second")) : Optional.empty();
        assertEquals(
                List.of(new UnOrderedList(List.of(
                        new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                new Paragraph(List.of(
                                        new Paragraph(List.of(new Text(List.of(), "first", Map.of())), Map.of()),
                                        new Paragraph(List.of(new Text(List.of(), "second", Map.of())), Map.of())), Map.of())), Map.of()),
                        new Text(List.of(), "next", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(reader), resolver).children());
        assertEquals( // keep-paragraphs=false replaces each paragraph with its text, as for the lines of the item itself
                List.of(new UnOrderedList(List.of(
                        new Paragraph(List.of(new Text(List.of(), "item", Map.of()), new Text(List.of(), "first second", Map.of())), Map.of()),
                        new Text(List.of(), "next", Map.of())), Map.of())),
                new Parser(Map.of("keep-paragraphs", "false")).parseBody(new Reader(reader), resolver).children());
    }

    @Test
    void includeContinuationOutsideAListItemIsText() { // as asciidoctor, at the top level and inside a delimited block of the item
        final ContentResolver resolver = (ref, encoding) -> "two.adoc".equals(ref) ?
                Optional.of(List.of("----", "a", "----", "+", "----", "b", "----")) : Optional.empty();
        final var blocks = new Paragraph(List.of(
                new Code("a\n", Map.of(), false, List.of()),
                new Text(List.of(), "+", Map.of()),
                new Code("b\n", Map.of(), false, List.of())), Map.of());
        assertEquals(List.of(blocks), new Parser().parseBody(new Reader(List.of("include::two.adoc[]")), resolver).children());
        assertEquals(
                List.of(new UnOrderedList(List.of(new Paragraph(List.of(
                        new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                        new OpenBlock(List.of(blocks), Map.of("", "example"))), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("* item", "+", "====", "include::two.adoc[]", "====")), resolver).children());
    }

    @Test
    void missingIncludeFails(@TempDir final Path work) { // a broken document is a failure, not a warning
        final var parser = new Parser();
        final var reader = new Reader(List.of("Before.", "", "include::missing-file.adoc[]", "", "After."));
        final var resolver = ContentResolver.of(work);
        assertEquals(
                "Missing include: 'missing-file.adoc'",
                assertThrows(IllegalArgumentException.class, () -> parser.parseBody(reader, resolver)).getMessage());
    }

    @Test
    void escapedIncludeStaysText(@TempDir final Path work) {
        final var body = new Parser().parseBody(new Reader(List.of("Before.", "", "\\include::missing-file.adoc[]", "", "After.")), ContentResolver.of(work));
        assertEquals( // the backslash is dropped and the line stays text, as it already did
                List.of(
                        new Text(List.of(), "Before.", Map.of()),
                        new Text(List.of(), "include::missing-file.adoc[]", Map.of()),
                        new Text(List.of(), "After.", Map.of())),
                body.children());
    }

    @Test
    void missingOptionalIncludeIsDropped(@TempDir final Path work) {
        final var body = new Parser().parseBody(new Reader(List.of("Before.", "", "include::missing-file.adoc[opts=optional]", "", "After.")), ContentResolver.of(work));
        assertEquals( // as asciidoctor, an optional include that is missing leaves no text at all
                List.of(
                        new Text(List.of(), "Before.", Map.of()),
                        new Text(List.of(), "After.", Map.of())),
                body.children());
    }

    @Test
    void missingOptionalIncludeIsReportedToTheWarningCallback(@TempDir final Path work) {
        final var messages = new ArrayList<String>();
        new Parser(new Parser.Configuration().setWarning(messages::add))
                .parseBody(new Reader(List.of("include::missing-file.adoc[opts=optional]")), ContentResolver.of(work));
        assertEquals(List.of("Missing include dropped: 'missing-file.adoc'"), messages);
    }

    @Test
    void optionalIncludeSpellings(@TempDir final Path work) { // the spellings asciidoctor 2.0.26 reads, and the ones it does not
        final var parser = new Parser();
        final var resolver = ContentResolver.of(work);
        for (final var optional : List.of("opts=optional", "options=optional", "opts=\"optional,novalidate\"", "leveloffset=+1,opts=optional")) {
            assertEquals(
                    List.of(),
                    parser.parseBody(new Reader(List.of("include::missing-file.adoc[" + optional + "]")), resolver).children(),
                    optional);
        }
        for (final var notOptional : List.of("optional", "optional=true")) {
            final var reader = new Reader(List.of("include::missing-file.adoc[" + notOptional + "]"));
            assertThrows(IllegalArgumentException.class, () -> parser.parseBody(reader, resolver), notOptional);
        }
    }

    @Test
    void missingIncludeToleratedByAGlobalAttribute(@TempDir final Path work) {
        final var messages = new ArrayList<String>();
        final var body = new Parser(new Parser.Configuration()
                .setGlobalAttributes(Map.of("missing-include", "ignore"))
                .setWarning(messages::add))
                .parseBody(new Reader(List.of("Before.", "", "include::missing-file.adoc[]", "", "After.")), ContentResolver.of(work));
        assertEquals( // as :callout-mismatch: ignore does, the document is kept and the caller is told
                List.of(
                        new Text(List.of(), "Before.", Map.of()),
                        new Text(List.of(), "After.", Map.of())),
                body.children());
        assertEquals(List.of("Missing include dropped: 'missing-file.adoc'"), messages);
    }

    @Test
    void configurationToleratesNulls(@TempDir final Path work) { // the setters fall back to the defaults
        final var body = new Parser(new Parser.Configuration().setGlobalAttributes(null).setWarning(null))
                .parseBody(new Reader(List.of("Before.", "", "include::missing-file.adoc[opts=optional]", "", "After.")), ContentResolver.of(work));
        assertEquals(
                List.of(
                        new Text(List.of(), "Before.", Map.of()),
                        new Text(List.of(), "After.", Map.of())),
                body.children());
    }

    @Test
    void missingIncludeToleratedByADocumentAttribute(@TempDir final Path work) {
        final var document = """
                = Title
                :missing-include: ignore

                Before.

                include::missing-file.adoc[]

                After.
                """;
        final var body = new Parser().parse(document, new Parser.ParserContext(ContentResolver.of(work))).body();
        assertEquals( // the attribute is read from the document too, as long as it is set above the include
                List.of(
                        new Text(List.of(), "Before.", Map.of()),
                        new Text(List.of(), "After.", Map.of())),
                body.children());
    }

    @Test
    void codeInclude(@TempDir final Path work) throws IOException {
        final var code = "test = value\nmultiline = true\n";
        Files.writeString(work.resolve("content.properties"), code);
        final var body = new Parser(Map.of("partialsdir", work.toString())).parseBody(new Reader(List.of("""
                [source,properties,.hljs]
                ----
                include::{partialsdir}/content.properties[]
                ----
                """.split("\n"))), ContentResolver.of(work));
        assertEquals(
                List.of(new Code(code, Map.of("language", "properties", "role", "hljs"), false, List.of())),
                body.children());
    }

    @Test
    void codeEscapedInclude(@TempDir final Path work) throws IOException { // documenting the directive, not using it
        Files.writeString(work.resolve("content.properties"), "test = value\n");
        final var body = new Parser().parseBody(new Reader(List.of("""
                [source,asciidoc]
                ----
                before
                \\include::content.properties[]
                after
                ----
                """.split("\n"))), ContentResolver.of(work));
        assertEquals(
                List.of(new Code("before\ninclude::content.properties[]\nafter\n", Map.of("language", "asciidoc"), false, List.of())),
                body.children());
    }

    @Test
    void codeIncludeKeepsTheLinesAfterIt(@TempDir final Path work) throws IOException {
        Files.writeString(work.resolve("one.txt"), "one\n");
        Files.writeString(work.resolve("two.txt"), "two\n");
        final var body = new Parser().parseBody(new Reader(List.of("""
                [source,text]
                ----
                before
                include::one.txt[]
                middle
                include::two.txt[]
                after
                ----
                """.split("\n"))), ContentResolver.of(work));
        assertEquals(
                List.of(new Code("before\none\nmiddle\ntwo\nafter\n", Map.of("language", "text"), false, List.of())),
                body.children());
    }

    @Test
    void codeIncludeFollowedByACalloutIsCode(@TempDir final Path work) throws IOException { // as asciidoctor, text after ] is not a directive
        Files.writeString(work.resolve("attrs.adoc"), ":a: 1\n");
        final var body = new Parser().parseBody(new Reader(List.of("""
                [source,asciidoc]
                ----
                = Title
                include::attrs.adoc[] <1>
                :type: howto
                ----
                <1> The attributes.
                """.split("\n"))), ContentResolver.of(work));
        final var callOut = new CallOut(1, new Text(List.of(), "The attributes.", Map.of()));
        assertEquals(
                List.of(new Code("= Title\ninclude::attrs.adoc[]\n:type: howto\n", Map.of("language", "asciidoc"), false,
                        List.of(List.of(), List.of(callOut), List.of()))),
                body.children());
    }

    @Test
    void codeIncludeOnlyAsAWholeLine(@TempDir final Path work) throws IOException { // indented, inside a line, escaped with trailing text
        Files.writeString(work.resolve("one.txt"), "one\n");
        final var body = new Parser().parseBody(new Reader(List.of("""
                [source,text]
                ----
                  include::one.txt[]
                text include::one.txt[] more
                \\include::one.txt[] trailing
                ----
                """.split("\n"))), ContentResolver.of(work));
        assertEquals(
                List.of(new Code("  include::one.txt[]\ntext include::one.txt[] more\n\\include::one.txt[] trailing\n", Map.of("language", "text"), false, List.of())),
                body.children());
    }

    @Test
    void literalIncludeFollowedByTextIsText(@TempDir final Path work) throws IOException {
        Files.writeString(work.resolve("one.txt"), "one\n");
        final var body = new Parser().parseBody(new Reader(List.of("""
                ....
                include::one.txt[] trailing
                after
                ....
                """.split("\n"))), ContentResolver.of(work));
        assertEquals(List.of(new Listing("include::one.txt[] trailing\nafter", Map.of())), body.children());
    }

    @Test
    void includeInTextOnlyAsAWholeLine(@TempDir final Path work) throws IOException { // text around it, single colon, space before the brackets
        Files.writeString(work.resolve("one.txt"), "one\n");
        final var body = new Parser().parseBody(new Reader(List.of("""
                text include::one.txt[] more

                include::one.txt[] trailing

                include:one.txt[]

                include::one.txt []
                """.split("\n"))), ContentResolver.of(work));
        assertEquals(
                List.of(
                        new Text(List.of(), "text include::one.txt[] more", Map.of()),
                        new Text(List.of(), "include::one.txt[] trailing", Map.of()),
                        new Text(List.of(), "include:one.txt[]", Map.of()),
                        new Text(List.of(), "include::one.txt []", Map.of())),
                body.children());
    }

    @Test
    void includesInACompleteDocument(@TempDir final Path work) throws IOException {
        // the document must parse as the same document with each directive replaced by what it includes,
        // the lines which are not a directive staying as they are: the flattened document is parsed without any file
        // so a line read as a directive by mistake fails
        Files.writeString(work.resolve("one.txt"), "one\n");
        Files.writeString(work.resolve("two.txt"), "two\n");
        Files.writeString(work.resolve("intro.adoc"), "Included paragraph.\n");
        Files.writeString(work.resolve("section.adoc"), "== Included\n\nSection text.\n");
        Files.writeString(work.resolve("code.java"), "a();\n// tag::body[]\nb();\n// end::body[]\nc();\n");
        Files.createDirectories(work.resolve("sub"));
        Files.writeString(work.resolve("sub/nested.txt"), "nested\ninclude::sibling.txt[]\n");
        Files.writeString(work.resolve("sub/sibling.txt"), "sibling\n");
        final var document = """
                = Include directives
                :partial: one.txt

                include::intro.adoc[]

                == Text

                A first line
                include::one.txt[]
                and a last line.

                text include::one.txt[] more

                include::one.txt[] trailing

                include:one.txt[]

                include::one.txt []

                include::[]

                include::{partial}[]

                * item
                +
                include::one.txt[]

                ====
                include::one.txt[]
                ====

                include::section.adoc[leveloffset=+1]

                == Code

                [source,java]
                ----
                include::one.txt[]
                middle
                include::two.txt[]  \s
                include::code.java[tag=body]
                  include::one.txt[]
                x(); <1>
                text include::one.txt[] more
                include::one.txt[] <2>
                include::{partial}[]
                include::sub/nested.txt[]
                include::one.txt []
                include::[]
                include::two.txt[]
                ----
                <1> A callout after includes.
                <2> A marker after a directive.

                ....
                include::one.txt[] trailing
                text include::one.txt[] more
                ....

                ++++
                include::one.txt[] trailing
                include::[]
                ++++
                """;
        final var flattened = """
                = Include directives
                :partial: one.txt

                Included paragraph.

                == Text

                A first line
                one
                and a last line.

                text include::one.txt[] more

                include::one.txt[] trailing

                include:one.txt[]

                include::one.txt []

                include::[]

                one

                * item
                +
                one

                ====
                one
                ====

                === Included

                Section text.

                == Code

                [source,java]
                ----
                one
                middle
                two
                b();
                  include::one.txt[]
                x(); <1>
                text include::one.txt[] more
                include::one.txt[] <2>
                one
                nested
                sibling
                include::one.txt []
                include::[]
                two
                ----
                <1> A callout after includes.
                <2> A marker after a directive.

                ....
                include::one.txt[] trailing
                text include::one.txt[] more
                ....

                ++++
                include::one.txt[] trailing
                include::[]
                ++++
                """;
        assertEquals(
                new Parser().parse(flattened, new Parser.ParserContext(ContentResolver.of(work.resolve("missing")))).body(),
                new Parser().parse(document, new Parser.ParserContext(ContentResolver.of(work))).body());
    }

    @Test
    void escapedIncludeInText(@TempDir final Path work) throws IOException { // as asciidoctor, only a whole line is a directive
        Files.writeString(work.resolve("content.properties"), "test = value\n");
        final var body = new Parser().parseBody(new Reader(List.of("a line with \\include::content.properties[] in it")), ContentResolver.of(work));
        assertEquals(
                List.of(new Text(List.of(), "a line with \\include::content.properties[] in it", Map.of())),
                body.children());
    }

    @Test
    void escapedIncludeLineInText(@TempDir final Path work) throws IOException { // documenting the directive: the backslash goes
        Files.writeString(work.resolve("content.properties"), "test = value\n");
        final var body = new Parser().parseBody(new Reader(List.of("before", "\\include::content.properties[]", "after")), ContentResolver.of(work));
        assertEquals(
                List.of(new Text(List.of(), "before\ninclude::content.properties[]\nafter", Map.of())),
                body.children());
    }

    @Test
    void includeMaxDepthOfAnExtension(@TempDir final Path work) throws IOException {
        // a sample document shown in a listing keeps its include lines, with an attribute nobody defines, an escaped
        // line and a missing target, when its extension has a max depth of 1; another extension is read as before
        final var sample = "= Sample\ninclude::{examples}/Missing.java[tag=x]\n\\include::leaf.txt[]\ninclude::leaf.txt[]\n";
        Files.writeString(work.resolve("sample.adoctxt"), sample);
        Files.writeString(work.resolve("sample.adoc"), "= Sample\ninclude::leaf.txt[]\n");
        Files.writeString(work.resolve("leaf.txt"), "leaf\n");
        final var document = List.of("""
                [source,asciidoc]
                ----
                include::sample.adoctxt[]
                ----

                [source,asciidoc]
                ----
                include::sample.adoc[]
                ----

                ....
                include::sample.adoctxt[]
                ....

                ++++
                include::sample.adoctxt[lines=4]
                ++++
                """.split("\n"));
        assertEquals(
                List.of(
                        new Code(sample, Map.of("language", "asciidoc"), false, List.of()),
                        new Code("= Sample\nleaf\n", Map.of("language", "asciidoc"), false, List.of()),
                        new Listing(sample.substring(0, sample.length() - 1), Map.of()),
                        new PassthroughBlock("include::leaf.txt[]", Map.of())),
                new Parser(Map.of("include-extension-adoctxt-maxdepth", "1"))
                        .parseBody(new Reader(document), ContentResolver.of(work)).children());
        // by default the include lines of every included file are read, so the missing target fails
        assertEquals(
                "Missing include: '{examples}/Missing.java'",
                assertThrows(IllegalArgumentException.class, () -> new Parser().parseBody(new Reader(document), ContentResolver.of(work))).getMessage());
    }

    @Test
    void includeMaxDepthInTheBody(@TempDir final Path work) throws IOException {
        Files.writeString(work.resolve("a.adoc"), "a\n\ninclude::b.adoc[]\n");
        Files.writeString(work.resolve("b.adoc"), "b\n\ninclude::c.adoc[]\n");
        Files.writeString(work.resolve("c.adoc"), "c\n");
        Files.writeString(work.resolve("s.java"), "j\n\ninclude::c.adoc[]\n");
        final var document = List.of("include::a.adoc[]", "", "* item", "+", "include::s.java[]");
        // no attribute, a value under 1 and a depth the chain does not reach read every include line
        for (final var attributes : List.of(
                Map.<String, String>of(), Map.of("include-extension-maxdepth", "-1"), Map.of("include-extension-maxdepth", "0"),
                Map.of("include-extension-maxdepth", "3"), Map.of("include-extension-maxdepth", "1", "include-extension-adoc-maxdepth", "3"))) {
            assertEquals(
                    new Text(List.of(), "a b c", Map.of()),
                    new Parser(attributes).parseBody(new Reader(document), ContentResolver.of(work)).children().get(0),
                    attributes::toString);
        }
        // 1 keeps the include lines of the file the document includes, in a list item too
        assertEquals(
                List.of(
                        new Text(List.of(), "a include::b.adoc[]", Map.of()),
                        new UnOrderedList(List.of(new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                new Paragraph(List.of(
                                        new Paragraph(List.of(new Text(List.of(), "j", Map.of())), Map.of()),
                                        new Paragraph(List.of(new Text(List.of(), "include::c.adoc[]", Map.of())), Map.of())), Map.of())), Map.of())), Map.of())),
                new Parser(Map.of("include-extension-maxdepth", "1")).parseBody(new Reader(document), ContentResolver.of(work)).children());
        // 2 keeps the ones of the files that file includes, and the attribute of an extension comes before the common one
        assertEquals(
                new Text(List.of(), "a b include::c.adoc[]", Map.of()),
                new Parser(Map.of("include-extension-adoc-maxdepth", "2", "include-extension-maxdepth", "1"))
                        .parseBody(new Reader(document), ContentResolver.of(work)).children().get(0));
        // each file follows the max depth of its own extension: under a.adoc, s.java is at depth 2, past its max depth of 1
        Files.writeString(work.resolve("a.adoc"), "a\n\ninclude::s.java[]\n");
        assertEquals(
                List.of(new Text(List.of(), "a j include::c.adoc[]", Map.of()), new Text(List.of(), "j include::c.adoc[]", Map.of())),
                new Parser(Map.of("include-extension-adoc-maxdepth", "-1", "include-extension-maxdepth", "1"))
                        .parseBody(new Reader(List.of("include::a.adoc[]", "", "include::s.java[]")), ContentResolver.of(work)).children());
        // set in the body, the attribute does not change the policy of the document
        assertEquals(
                List.of(new Text(List.of(), "j c", Map.of()), new Text(List.of(), "j c", Map.of())),
                new Parser().parseBody(new Reader(List.of(
                        "include::s.java[]", "", ":include-extension-java-maxdepth: 1", "", "include::s.java[]")), ContentResolver.of(work)).children());
        assertThrows(NumberFormatException.class, () -> new Parser(Map.of("include-extension-maxdepth", "one")));
        assertThrows(NumberFormatException.class, () -> new Parser(Map.of("include-extension-java-maxdepth", "one")));
    }

    private static List<Element> parseDocument(final Parser parser, final List<String> lines, final Path work) {
        try {
            return parser.parse(lines, new Parser.ParserContext(ContentResolver.of(work))).body().children();
        } catch (final IllegalStateException ise) { // the parser adds the line of the failure
            if (ise.getCause() instanceof RuntimeException re) {
                throw re;
            }
            throw ise;
        }
    }

    @Test
    void includeMaxDepthFromTheDocument(@TempDir final Path work) throws IOException {
        // the sample document of a tutorial, shown as it is: its own include lines are text, as asciidoctor reads a file that is not AsciiDoc
        Files.writeString(work.resolve("sample.adoctxt"), "= Sample\ninclude::{examples}/Missing.java[tag=x]\n");
        Files.writeString(work.resolve("attributes.adoc"), ":include-extension-adoctxt-maxdepth: 1\n");
        final var shown = List.of("[source,asciidoc]", "----", "include::sample.adoctxt[]", "----");
        final var sample = "= Sample\ninclude::{examples}/Missing.java[tag=x]\n";
        final var code = new Code(sample, Map.of("language", "asciidoc"), false, List.of());
        // the attributes at the start of the lines are the header of the document, which is where the policy is read
        final Function<List<String>, List<Element>> parse = lines -> parseDocument(new Parser(), lines, work);
        final BiFunction<Map<String, String>, List<String>, List<Element>> parseWith = (attributes, lines) ->
                parseDocument(new Parser(attributes), lines, work);

        // without the attribute the include line of the sample is read, and fails
        assertEquals("Missing include: '{examples}/Missing.java'", assertThrows(IllegalArgumentException.class, () -> parse.apply(shown)).getMessage());

        // set in the header of the document, as the attributes file of a guide does, the attribute is enough: no constructor attribute
        assertEquals(List.of(code), parse.apply(Stream.concat(Stream.of(":include-extension-adoctxt-maxdepth: 1", ""), shown.stream()).toList()));
        // the common one too
        assertEquals(List.of(code), parse.apply(Stream.concat(Stream.of(":include-extension-maxdepth: 1", ""), shown.stream()).toList()));
        // and from an attributes file the document includes, which is where a guide sets the attributes of its site
        assertEquals(List.of(code), parse.apply(Stream.concat(Stream.of("include::attributes.adoc[]", ""), shown.stream()).toList()));
        // another extension is not limited
        assertThrows(IllegalArgumentException.class, () -> parse.apply(Stream.concat(Stream.of(":include-extension-java-maxdepth: 1", ""), shown.stream()).toList()));

        // the document comes before the constructor, as callout-mismatch does: -1 is no limit
        final var constructor = Map.of("include-extension-adoctxt-maxdepth", "1");
        assertEquals(List.of(code), parseWith.apply(constructor, shown));
        assertThrows(IllegalArgumentException.class, () -> parseWith.apply(constructor,
                Stream.concat(Stream.of(":include-extension-adoctxt-maxdepth: -1", ""), shown.stream()).toList()));
        // an attribute of the extension comes before the common one, whichever sets it
        assertThrows(IllegalArgumentException.class, () -> parseWith.apply(Map.of("include-extension-maxdepth", "1", "include-extension-adoctxt-maxdepth", "-1"),
                Stream.concat(Stream.of(":include-extension-maxdepth: 1", ""), shown.stream()).toList()));

        // a value that is not a number fails, and the message names the attribute
        final var error = assertThrows(NumberFormatException.class, () -> parse.apply(Stream.concat(Stream.of(":include-extension-adoctxt-maxdepth: one", ""), shown.stream()).toList()));
        assertTrue(error.getMessage().contains("include-extension-adoctxt-maxdepth"), error::getMessage);
    }

    @Test
    void includeMaxDepthAsAsciidoctor(@TempDir final Path work) throws IOException {
        // asciidoctor reads the include lines of a file only when its name ends with .adoc, .asciidoc, .asc, .ad or .txt,
        // wherever the file is in the chain of includes, with 64 as its default max-include-depth: attributes alone give that rule
        final var asciidoctor = Map.of(
                "include-extension-maxdepth", "1",
                "include-extension-adoc-maxdepth", "64", "include-extension-asciidoc-maxdepth", "64",
                "include-extension-asc-maxdepth", "64", "include-extension-ad-maxdepth", "64", "include-extension-txt-maxdepth", "64");
        Files.writeString(work.resolve("part.adoc"), "part\n\ninclude::leaf.txt[]\n\n----\ninclude::App.java[]\n----\n");
        Files.writeString(work.resolve("leaf.txt"), "leaf\n\ninclude::leaf.ad[]\n");
        Files.writeString(work.resolve("leaf.ad"), "ad\n");
        Files.writeString(work.resolve("App.java"), "class App {}\ninclude::leaf.txt[]\n");
        Files.writeString(work.resolve("sample.ADOC"), "include::leaf.txt[]\n");
        Files.writeString(work.resolve("sample"), "include::leaf.txt[]\n");
        assertEquals(
                List.of(
                        new Paragraph(List.of(
                                new Text(List.of(), "part leaf ad", Map.of()),
                                new Code("class App {}\ninclude::leaf.txt[]\n", Map.of(), false, List.of())), Map.of()),
                        new Code("class App {}\ninclude::leaf.txt[]\n", Map.of(), false, List.of()),
                        new Code("include::leaf.txt[]\ninclude::leaf.txt[]\n", Map.of(), false, List.of())),
                new Parser(asciidoctor).parseBody(new Reader(List.of(
                        "include::part.adoc[]", "", "----", "include::App.java[]", "----", "",
                        "----", "include::sample.ADOC[]", "include::sample[]", "----")), ContentResolver.of(work)).children());
    }

    @Test
    void includeExtensions(@TempDir final Path work) throws IOException {
        Files.writeString(work.resolve("a.adoc"), "a\n\ninclude::s.java[]\n\ninclude::LICENSE[]\n");
        Files.writeString(work.resolve("s.java"), "j\n");
        Files.writeString(work.resolve("LICENSE"), "l\n");
        final var document = List.of("include::a.adoc[]", "", "----", "include::s.java[]", "\\include::s.java[]", "include::a.adoc[lines=1]", "----", "", "\\include::LICENSE[]");
        // not set, empty or with the wildcard, every include line is read
        for (final var value : List.of("", " ", "*", "adoc,*", "adoc, java,.,")) {
            assertEquals(
                    List.of(
                            new Text(List.of(), "a j l", Map.of()),
                            new Code("j\ninclude::s.java[]\na\n", Map.of(), false, List.of()),
                            new Text(List.of(), "include::LICENSE[]", Map.of())),
                    new Parser(value.isEmpty() ? Map.of() : Map.of("include-extensions", value))
                            .parseBody(new Reader(document), ContentResolver.of(work)).children(),
                    value);
        }
        // else the include line of another extension, or of a name without extension, is text wherever it is written,
        // and an escaped line still loses its backslash
        for (final var value : List.of("adoc", "asciidoc, .adoc")) {
            assertEquals(
                    List.of(
                            new Text(List.of(), "a include::s.java[] include::LICENSE[]", Map.of()),
                            new Code("include::s.java[]\ninclude::s.java[]\na\n", Map.of(), false, List.of()),
                            new Text(List.of(), "include::LICENSE[]", Map.of())),
                    new Parser(Map.of("include-extensions", value)).parseBody(new Reader(document), ContentResolver.of(work)).children(),
                    value);
        }
        assertEquals( // the case is kept and the extension is what follows the last dot of the file name
                List.of(new Text(List.of(), "include::a.adoc[]\ninclude::dir.java/a.adoc[]", Map.of()), new Text(List.of(), "j", Map.of())),
                new Parser(Map.of("include-extensions", "ADOC,java")).parseBody(new Reader(List.of(
                        "include::a.adoc[]", "include::dir.java/a.adoc[]", "", "include::s.java[]")), ContentResolver.of(work)).children());
    }

    @Test
    void includeExtensionsFromTheDocument(@TempDir final Path work) throws IOException {
        Files.writeString(work.resolve("a.adoc"), "a\n\ninclude::s.java[]\n");
        Files.writeString(work.resolve("s.java"), "j\n");
        // the attributes at the start of the lines are the header of the document, which is where the policy is read
        final Function<List<String>, List<Element>> parse = lines -> parseDocument(new Parser(), lines, work);
        final BiFunction<Map<String, String>, List<String>, List<Element>> parseWith = (attributes, lines) ->
                parseDocument(new Parser(attributes), lines, work);
        final var java = List.of("include::s.java[]");

        // set in the header of the document, only the include lines of the listed extensions are read
        assertEquals(List.of(new Text(List.of(), "j", Map.of())), parse.apply(java));
        assertEquals(List.of(new Text(List.of(), "include::s.java[]", Map.of())),
                parse.apply(Stream.concat(Stream.of(":include-extensions: adoc", ""), java.stream()).toList()));
        // set in the body, it does not change the policy of the document
        assertEquals(List.of(new Text(List.of(), "j", Map.of()), new Text(List.of(), "j", Map.of())),
                parse.apply(List.of("= Title", "", "include::s.java[]", "", ":include-extensions: adoc", "", "include::s.java[]")));
        // the include lines of an included file follow it
        assertEquals(List.of(new Text(List.of(), "a include::s.java[]", Map.of())),
                parse.apply(List.of(":include-extensions: adoc", "", "include::a.adoc[]")));

        // the document comes before the constructor, as the max depth attributes do: another list, or all of them with *
        final var adocOnly = Map.of("include-extensions", "adoc");
        assertEquals(List.of(new Text(List.of(), "include::s.java[]", Map.of())), parseWith.apply(adocOnly, java));
        assertEquals(List.of(new Text(List.of(), "j", Map.of())),
                parseWith.apply(adocOnly, Stream.concat(Stream.of(":include-extensions: *", ""), java.stream()).toList()));
        assertEquals(List.of(new Text(List.of(), "j", Map.of())),
                parseWith.apply(adocOnly, Stream.concat(Stream.of(":include-extensions: java", ""), java.stream()).toList()));
        // an empty value is every extension, as in the constructor
        assertEquals(List.of(new Text(List.of(), "j", Map.of())),
                parseWith.apply(adocOnly, Stream.concat(Stream.of(":include-extensions:", ""), java.stream()).toList()));
    }

    @Test
    void codeIncludeNested(@TempDir final Path work) throws IOException {
        final var code = "foo::\nbar\ndummy::\nsomething\n[source]\n----\ntest\n\n----\n\nother::\nend";
        Files.writeString(work.resolve("content.properties"), code);
        final var body = new Parser(Map.of("partialsdir", work.toString())).parseBody(new Reader(List.of("""
                include::{partialsdir}/content.properties[]
                """.split("\n"))), ContentResolver.of(work));
        assertEquals(
                List.of(new Paragraph(List.of(
                        new DescriptionList(Map.of(
                                new Text(List.of(), "foo", Map.of()),
                                new Text(List.of(), "bar", Map.of()),
                                new Text(List.of(), "dummy", Map.of()),
                                new Text(List.of(), "something", Map.of())
                        ), Map.of()),
                        new Code("test\n\n", Map.of("", "source"), false, List.of()),
                        new DescriptionList(Map.of(
                                new Text(List.of(), "other", Map.of()),
                                new Text(List.of(), "end", Map.of())
                        ), Map.of())
                ), Map.of())),
                body.children());
    }

    @Test
    void codeCalloutsWithAttachedBlocks() { // `+` attaches the next block to the item, read as for any list item
        final var body = new Parser().parseBody(new Reader(List.of("""
                [source,properties]
                ----
                a=b <1>
                c=d <2>
                ----
                <1> one, like
                +
                [source,json]
                ----
                {"a": "b"}

                {"c": "d"}
                ----
                <2> two, and
                +
                more text attached

                after
                """.split("\n"))), null);
        assertEquals(
                List.of(
                        new Code("a=b\nc=d\n", Map.of("language", "properties"), false, List.of(
                                List.of(new CallOut(1, new Paragraph(List.of(
                                        new Paragraph(List.of(new Text(List.of(), "one, like", Map.of())), Map.of()),
                                        new Code("{\"a\": \"b\"}\n\n{\"c\": \"d\"}\n", Map.of("language", "json"), false, List.of())), Map.of()))),
                                List.of(new CallOut(2, new Paragraph(List.of(
                                        new Paragraph(List.of(new Text(List.of(), "two, and", Map.of())), Map.of()),
                                        new Paragraph(List.of(new Text(List.of(), "more text attached", Map.of())), Map.of())), Map.of()))))),
                        new Text(List.of(), "after", Map.of())),
                body.children());
    }

    @Test
    void codeCalloutsMismatchFails() {
        final var reader = new Reader(List.of("""
                [source,properties]
                ----
                a=b <1>
                c=d <2>
                ----

                1. one
                2. two
                """.split("\n")));
        final var error = assertThrows(IllegalArgumentException.class, () -> new Parser().parseBody(reader, null));
        assertTrue(error.getMessage().startsWith("Invalid callout references"), error::getMessage);
    }

    @Test
    void codeCalloutsMismatchIgnoredOnDemand() { // :callout-mismatch: ignore keeps the document, as asciidoctor does
        final var body = new Parser().parseBody(new Reader(List.of("""
                :callout-mismatch: ignore

                [source,properties]
                ----
                a=b <1>
                c=d <2>
                ----

                1. one
                2. two

                after
                """.split("\n"))), null);
        assertEquals(
                List.of(
                        new Code("a=b\nc=d\n", Map.of("language", "properties"), false, List.of(List.of(), List.of())),
                        new OrderedList(List.of(
                                new Text(List.of(), "one", Map.of()),
                                new Text(List.of(), "two", Map.of())), Map.of("style", "arabic")),
                        new Text(List.of(), "after", Map.of())),
                body.children());
    }

    @Test
    void codeCalloutItemWithoutMarkerFails() { // the opposite case of a marker without an item
        final var reader = new Reader(List.of("""
                [source,java]
                ----
                a(); <1>
                b();
                ----
                <1> One.
                <2> Two.
                """.split("\n")));
        final var error = assertThrows(IllegalArgumentException.class, () -> new Parser().parseBody(reader, null));
        assertTrue(error.getMessage().startsWith("Invalid callout references"), error::getMessage);
    }

    @Test
    void codeCalloutItemWithoutMarkerIgnoredOnDemand() { // the document is kept, the item has no line to sit on
        final var body = new Parser().parseBody(new Reader(List.of("""
                :callout-mismatch: ignore

                [source,java]
                ----
                a(); <1>
                b();
                ----
                <1> One.
                <2> Two.
                """.split("\n"))), null);
        final var one = new CallOut(1, new Text(List.of(), "One.", Map.of()));
        assertEquals(
                List.of(new Code("a();\nb();\n", Map.of("language", "java"), false, List.of(List.of(one), List.of()))),
                body.children());
    }

    @Test
    void codeWithCallout() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                [source,java,.hljs]
                ----
                import anything;
                public record Foo( <1>
                  String name <2>
                ) {
                }
                ----
                                
                <1> Defines a record,
                <.> Defines an attribute of the record.
                """.split("\n"))), null);
        final var record = new CallOut(1, new Text(List.of(), "Defines a record,", Map.of()));
        final var attribute = new CallOut(2, new Text(List.of(), "Defines an attribute of the record.", Map.of()));
        assertEquals( // the markers are gone from the code, lineCallOuts says where they were
                List.of(new Code("""
                        import anything;
                        public record Foo(
                          String name
                        ) {
                        }
                        """, Map.of("language", "java", "role", "hljs"), false, List.of(List.of(), List.of(record), List.of(attribute), List.of(), List.of()))),
                body.children());
    }

    @Test
    void codeWithCalloutsDisabledBySubs() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                [source,java,subs="-callouts"]
                ----
                foo(); // <1>
                ----

                <1> not a callout, the block dropped that substitution.
                """.split("\n"))), null);
        assertEquals(
                List.of(
                        new Code("foo(); // <1>\n", Map.of("language", "java", "subs", "-callouts"), false, List.of()),
                        new Text(List.of(), "<1> not a callout, the block dropped that substitution.", Map.of())),
                body.children());
    }

    @Test
    void codeWithCalloutsDisabledByASubsListWithoutThem() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                [source,java,subs="attributes"]
                ----
                foo(); // <1>
                ----

                <1> not a callout, this list replaces the default substitutions.
                """.split("\n"))), null);
        assertEquals(
                List.of(
                        new Code("foo(); // <1>\n", Map.of("language", "java", "subs", "attributes"), false, List.of()),
                        new Text(List.of(), "<1> not a callout, this list replaces the default substitutions.", Map.of())),
                body.children());
    }

    @Test
    void codeWithCalloutsKeptByAnIncrementalSubs() { // +attributes adds to the verbatim defaults, so the callout stays and the attribute is replaced
        final var body = new Parser(Map.of("foo", "bar")).parseBody(new Reader(List.of("""
                [source,java,subs="+attributes"]
                ----
                foo("{foo}"); // <1>
                ----

                <1> a callout, the defaults are only extended.
                """.split("\n"))), null);
        assertEquals(
                List.of(new Code(
                        "foo(\"bar\"); //\n",
                        Map.of("language", "java", "subs", "+attributes"), false,
                        List.of(List.of(new CallOut(1, new Text(List.of(), "a callout, the defaults are only extended.", Map.of())))))),
                body.children());
    }

    @Test
    void codeWithNormalSubs() { // normal contains attributes but not callouts
        final var body = new Parser(Map.of("foo", "bar")).parseBody(new Reader(List.of("""
                [source,java,subs="normal"]
                ----
                foo("{foo}"); // <1>
                ----

                <1> not a callout, the normal group has no callout substitution.
                """.split("\n"))), null);
        assertEquals(
                List.of(
                        new Code("foo(\"bar\"); // <1>\n", Map.of("language", "java", "subs", "normal"), false, List.of()),
                        new Text(List.of(), "<1> not a callout, the normal group has no callout substitution.", Map.of())),
                body.children());
    }

    @Test
    void codeWithSeveralCalloutsOnTheSameLine() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                [source,properties]
                ----
                quarkus.arc.exclude-types=org.acme.Foo,org.acme.*,Bar <1><2><3>
                ----
                                
                <1> a class,
                <2> a package,
                <3> a pattern.
                """.split("\n"))), null);
        assertEquals(
                List.of(new Code(
                        "quarkus.arc.exclude-types=org.acme.Foo,org.acme.*,Bar\n",
                        Map.of("language", "properties"), false,
                        List.of(List.of(
                                new CallOut(1, new Text(List.of(), "a class,", Map.of())),
                                new CallOut(2, new Text(List.of(), "a package,", Map.of())),
                                new CallOut(3, new Text(List.of(), "a pattern.", Map.of())))))),
                body.children());
    }

    @Test
    void unorderedList() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                * item 1
                * item 2
                """.split("\n"))), null);
        assertEquals(List.of(
                        new UnOrderedList(
                                List.of(
                                        new Text(List.of(), "item 1", Map.of()),
                                        new Text(List.of(), "item 2", Map.of())),
                                Map.of())),
                body.children());
    }

    @Test
    void unorderedListWithDot() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                * .item 1
                * .item 2
                """.split("\n"))), null);
        assertEquals(List.of(
                        new UnOrderedList(
                                List.of(
                                        new Text(List.of(), ".item 1", Map.of()),
                                        new Text(List.of(), ".item 2", Map.of())),
                                Map.of())),
                body.children());
    }

    @Test
    void blockTitleInAListItem() { // datasource.adoc and logging.adoc: the title comes before or after the attribute line
        final var body = new Parser().parseBody(new Reader(List.of("""
                . Add the annotation to the test class:
                +
                .H2 example
                [source,java]
                ----
                @QuarkusTestResource(H2DatabaseTestResource.class)
                ----
                . Add the dependency:
                +
                [source,xml,role="primary"]
                .pom.xml
                ----
                <artifactId>quarkus-test-h2</artifactId>
                ----
                """.split("\n"))), null);
        assertEquals(List.of(
                        new OrderedList(
                                List.of(
                                        new Paragraph(
                                                List.of(
                                                        new Paragraph(List.of(new Text(List.of(), "Add the annotation to the test class:", Map.of())), Map.of()),
                                                        new Code("@QuarkusTestResource(H2DatabaseTestResource.class)\n", Map.of("language", "java", "title", "H2 example"), false, List.of())),
                                                Map.of()),
                                        new Paragraph(
                                                List.of(
                                                        new Paragraph(List.of(new Text(List.of(), "Add the dependency:", Map.of())), Map.of()),
                                                        new Code("<artifactId>quarkus-test-h2</artifactId>\n", Map.of("language", "xml", "role", "primary", "title", "pom.xml"), false, List.of())),
                                                Map.of())),
                                Map.of())),
                body.children());
    }

    @Test
    void blockTitleAfterAListItemWithDot() { // only the text of the item keeps its leading dot
        final var body = new Parser().parseBody(new Reader(List.of("""
                * .gitignore
                +
                .Ignored files
                ----
                target/
                ----
                * .dockerignore
                """.split("\n"))), null);
        assertEquals(List.of(
                        new UnOrderedList(
                                List.of(
                                        new Paragraph(
                                                List.of(
                                                        new Paragraph(List.of(new Text(List.of(), ".gitignore", Map.of())), Map.of()),
                                                        new Code("target/\n", Map.of("title", "Ignored files"), false, List.of())),
                                                Map.of()),
                                        new Text(List.of(), ".dockerignore", Map.of())),
                                Map.of())),
                body.children());
    }

    @Test
    void blockTitleInANestedItemAndAChecklistItem() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                * [x] .done
                +
                .First
                ----
                a
                ----
                ** .nested
                +
                .Second
                ----
                b
                ----
                """.split("\n"))), null);
        assertEquals(List.of(
                        new UnOrderedList(
                                List.of(
                                        new Paragraph(
                                                List.of(
                                                        new Paragraph(List.of(new Text(List.of(), ".done", Map.of())), Map.of()),
                                                        new Code("a\n", Map.of("title", "First"), false, List.of()),
                                                        new UnOrderedList(
                                                                List.of(
                                                                        new Paragraph(
                                                                                List.of(
                                                                                        new Paragraph(List.of(new Text(List.of(), ".nested", Map.of())), Map.of()),
                                                                                        new Code("b\n", Map.of("title", "Second"), false, List.of())),
                                                                                Map.of())),
                                                                Map.of())),
                                                Map.of("checkbox", "true", "checked", "true"))),
                                Map.of("checklist", "true"))),
                body.children());
    }

    @Test
    void blockTitleInACalloutItem() { // the text of the item was read as a title and lost
        final var body = new Parser().parseBody(new Reader(List.of("""
                ----
                .gitignore <1>
                target/ <2>
                ----
                <1> .gitignore is the file name
                <2> A folder:
                +
                .Its content
                ----
                classes
                ----
                """.split("\n"))), null);
        assertEquals(List.of(
                        new Code(".gitignore\ntarget/\n", Map.of(), false, List.of(
                                List.of(new CallOut(1, new Text(List.of(), ".gitignore is the file name", Map.of()))),
                                List.of(new CallOut(2, new Paragraph(
                                        List.of(
                                                new Paragraph(List.of(new Text(List.of(), "A folder:", Map.of())), Map.of()),
                                                new Code("classes\n", Map.of("title", "Its content"), false, List.of())),
                                        Map.of())))))),
                body.children());
    }

    @Test
    void dotLineAfterAHardLineBreakInAListItemIsText() { // the line goes on the text before the break, it is no title of the block
        final var body = new Parser().parseBody(new Reader(List.of("""
                * Edit one of the files:
                +
                the first +
                .gitignore
                +
                ----
                target/
                ----
                * next
                """.split("\n"))), null);
        assertEquals(List.of(
                        new UnOrderedList(
                                List.of(
                                        new Paragraph(
                                                List.of(
                                                        new Paragraph(List.of(new Text(List.of(), "Edit one of the files:", Map.of())), Map.of()),
                                                        new Paragraph(List.of(
                                                                new Text(List.of(), "the first", Map.of()),
                                                                new LineBreak(),
                                                                new Text(List.of(), ".gitignore", Map.of())), Map.of()),
                                                        new Code("target/\n", Map.of(), false, List.of())),
                                                Map.of()),
                                        new Text(List.of(), "next", Map.of())),
                                Map.of())),
                body.children());
    }

    @Test
    void dotLineAfterAHardLineBreakAndALineCommentIsText() { // as asciidoctor, the line comment does not end the text
        final var body = new Parser().parseBody(new Reader(List.of("""
                * Edit one of the files:
                +
                the first +
                // the second one is optional
                .gitignore
                """.split("\n"))), null);
        assertEquals(List.of(
                        new UnOrderedList(
                                List.of(new Paragraph(
                                        List.of(
                                                new Paragraph(List.of(new Text(List.of(), "Edit one of the files:", Map.of())), Map.of()),
                                                new Paragraph(List.of(
                                                        new Text(List.of(), "the first", Map.of()),
                                                        new LineBreak(),
                                                        new Text(List.of(), ".gitignore", Map.of())), Map.of())),
                                        Map.of())),
                                Map.of())),
                body.children());
    }

    @Test
    void dotLineAfterAHardLineBreakIsText() { // the line was read as a title and lost
        final var body = new Parser().parseBody(new Reader(List.of("""
                Or edit +
                .dockerignore
                """.split("\n"))), null);
        assertEquals(List.of(
                        new Paragraph(List.of(
                                new Text(List.of(), "Or edit", Map.of()),
                                new LineBreak(),
                                new Text(List.of(), ".dockerignore", Map.of())), Map.of())),
                body.children());
    }

    @Test
    void blockTitleAfterAHardLineBreakAndABlankLine() { // the other direction: the blank line ends the text
        final var body = new Parser().parseBody(new Reader(List.of("""
                Or edit +

                .Ignored files
                ----
                target/
                ----
                """.split("\n"))), null);
        assertEquals(List.of(
                        new Paragraph(List.of(
                                new Text(List.of(), "Or edit", Map.of()),
                                new LineBreak()), Map.of()),
                        new Code("target/\n", Map.of("title", "Ignored files"), false, List.of())),
                body.children());
    }

    @Test
    void blankLinesAfterABlockTitleEndTheListItem() { // the title has no block in the item and is dropped, the block follows the list
        final var body = new Parser().parseBody(new Reader(List.of("""
                * item
                +
                .Title


                ----
                x
                ----
                """.split("\n"))), null);
        assertEquals(List.of(
                        new UnOrderedList(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                        new Code("x\n", Map.of(), false, List.of())),
                body.children());
    }

    @Test
    void blockTitleWaitsForItsBlockOverOneBlankLineInAListItem() { // as asciidoctor, the block keeps its title and stays in the item
        final var body = new Parser().parseBody(new Reader(List.of("""
                * item
                +
                .Title

                ----
                x
                ----
                * next
                """.split("\n"))), null);
        assertEquals(List.of(
                        new UnOrderedList(List.of(
                                new Paragraph(List.of(
                                        new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                        new Code("x\n", Map.of("title", "Title"), false, List.of())), Map.of()),
                                new Text(List.of(), "next", Map.of())), Map.of())),
                body.children());
    }

    @Test
    void blockTitleBeforeANestedItemIsTheTitleOfTheNestedList() { // as asciidoctor, for an unordered and an ordered list
        assertEquals(List.of(
                        new UnOrderedList(List.of(
                                new Paragraph(List.of(
                                        new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                        new UnOrderedList(List.of(new Text(List.of(), "child", Map.of())), Map.of("title", "Title"))), Map.of()),
                                new Text(List.of(), "next", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("""
                        * item
                        +
                        .Title
                        ** child
                        * next
                        """.split("\n"))), null).children());
        assertEquals(List.of(
                        new OrderedList(List.of(
                                new Paragraph(List.of(
                                        new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                        new OrderedList(List.of(new Text(List.of(), "child", Map.of())), Map.of("title", "Title"))), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("""
                        . item
                        +
                        .Title
                        .. child
                        """.split("\n"))), null).children());
    }

    @Test
    void commentsBeforeANestedItemKeepTheBlockTitle() { // as asciidoctor: a line comment, a comment block, a comment right after `+`
        final var expected = List.of(
                new UnOrderedList(List.of(
                        new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                new UnOrderedList(List.of(new Text(List.of(), "child", Map.of())), Map.of("title", "Title"))), Map.of())), Map.of()));
        assertEquals(expected, new Parser().parseBody(new Reader(List.of("""
                * item
                +
                .Title
                // explain the nested list
                ** child
                """.split("\n"))), null).children());
        assertEquals(expected, new Parser().parseBody(new Reader(List.of("""
                * item
                +
                .Title
                ////
                explain
                * not an item
                ////
                ** child
                """.split("\n"))), null).children());
        assertEquals(expected, new Parser().parseBody(new Reader(List.of("""
                * item
                +
                // explain
                .Title
                ** child
                """.split("\n"))), null).children());
    }

    @Test
    void commentAfterAPlusEndsTheWaitOverABlankLine() { // as asciidoctor, the block is out of the list and has no metadata
        final var expected = List.of(
                new UnOrderedList(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                new OpenBlock(List.of(new Text(List.of(), "x", Map.of())), Map.of("", "example")));
        assertEquals(expected, new Parser().parseBody(new Reader(List.of("""
                * item
                +
                .Title
                // explain

                ====
                x
                ====
                """.split("\n"))), null).children());
        assertEquals(expected, new Parser().parseBody(new Reader(List.of("""
                * item
                +
                // explain
                .Title

                ====
                x
                ====
                """.split("\n"))), null).children());
        assertEquals(List.of(
                        new UnOrderedList(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                        new Code("x\n", Map.of(), false, List.of())),
                new Parser().parseBody(new Reader(List.of("""
                        * item
                        +
                        ////
                        explain
                        ////
                        [source,java]

                        ----
                        x
                        ----
                        """.split("\n"))), null).children());
    }

    @Test
    void literalBlockOfAListItemKeepsItsLines() { // as asciidoctor: comment lines, a blank line, and a title over one blank line
        assertEquals(List.of(new UnOrderedList(List.of(new Paragraph(List.of(
                        new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                        new Listing("// c\n////\nx\n////\n\ny", Map.of())), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("""
                        * item
                        +
                        ....
                        // c
                        ////
                        x
                        ////

                        y
                        ....
                        """.split("\n"))), null).children());
        assertEquals(List.of(new UnOrderedList(List.of(new Paragraph(List.of(
                        new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                        new Listing("x", Map.of("title", "Title"))), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("""
                        * item
                        +
                        .Title

                        ....
                        x
                        ....
                        """.split("\n"))), null).children());
    }

    @Test
    void tripleSlashLineIsText() { // as asciidoctor; in the item, asciidoctor also reads `** child` as text of the paragraph
        assertEquals(List.of(new Text(List.of(), "/// x", Map.of())),
                new Parser().parseBody(new Reader(List.of("/// x")), null).children());
        assertEquals(List.of(new UnOrderedList(List.of(new Paragraph(List.of(
                        new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                        new Paragraph(List.of(new Text(List.of(), "/// not a comment", Map.of())), Map.of("title", "Title")),
                        new UnOrderedList(List.of(new Text(List.of(), "child", Map.of())), Map.of())), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("""
                        * item
                        +
                        .Title
                        /// not a comment
                        ** child
                        """.split("\n"))), null).children());
    }

    @Test
    void commentsInTheTextOfAListItemAreNotText() { // a `////` block still ends the paragraph; asciidoctor also ends the list there
        assertEquals(List.of(new UnOrderedList(List.of(new Text(List.of(), "item\nmore", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("""
                        * item
                        // explain
                        more
                        """.split("\n"))), null).children());
        assertEquals(List.of(new UnOrderedList(List.of(
                        new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                new Paragraph(List.of(new Text(List.of(), "more", Map.of())), Map.of())), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("""
                        * item
                        ////
                        explain
                        ////
                        more
                        """.split("\n"))), null).children());
    }

    @Test
    void emptyCommentBlockInAListItem() { // as master, `two` stays an item and `hidden` stays hidden; asciidoctor also ends the list at the comment block
        assertEquals(List.of(
                        new UnOrderedList(List.of(new Text(List.of(), "item", Map.of()), new Text(List.of(), "two", Map.of())), Map.of()),
                        new Text(List.of(), "last", Map.of())),
                new Parser().parseBody(new Reader(List.of("""
                        * item
                        ////
                        ////
                        * two

                        ////
                        hidden
                        ////

                        last
                        """.split("\n"))), null).children());
    }

    @Test
    void emptyCommentBlockInTheBody() { // as asciidoctor, the text before the next comment block is not lost, and that block stays hidden
        assertEquals(List.of(
                        new Text(List.of(), "para", Map.of()), new Text(List.of(), "more", Map.of()), new Text(List.of(), "last", Map.of())),
                new Parser().parseBody(new Reader(List.of("""
                        para

                        ////
                        ////
                        more

                        ////
                        c
                        ////

                        last
                        """.split("\n"))), null).children());
    }

    @Test
    void indentedParagraphOfAListItemKeepsItsCommentLines() { // as master; asciidoctor keeps them in its literal block too
        assertEquals(List.of(new UnOrderedList(List.of(
                        new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                new Listing(" indented\n// c\n more", Map.of()),
                                new Code("x\n", Map.of(), false, List.of()),
                                new Paragraph(List.of(new Text(List.of(), "after", Map.of())), Map.of())), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("""
                        * item
                        +
                         indented
                        // c
                         more
                        +
                        ----
                        x
                        ----
                        // d
                        after
                        """.split("\n"))), null).children());
    }

    @Test
    void literalParagraphOfAListItemAfterBlockMetadataKeepsItsCommentLines() { // as master; asciidoctor keeps them in its literal or listing block
        final var item = new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of());
        assertEquals(List.of(new UnOrderedList(List.of(new Paragraph(List.of(item,
                        new Listing(" indented\n// c\n more", Map.of("role", "role"))), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("* item", "+", "[.role]", " indented", "// c", " more")), null).children());
        assertEquals(List.of(new UnOrderedList(List.of(new Paragraph(List.of(item,
                        new Listing(" indented\n// c\n more", Map.of("title", "Title"))), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("* item", "+", ".Title", " indented", "// c", " more")), null).children());
        assertEquals(List.of(new UnOrderedList(List.of(new Paragraph(List.of(item,
                        new Code("int a;\n// comment\nint b;\n", Map.of("language", "java"), false, List.of())), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("* item", "+", "[source,java]", "int a;", "// comment", "int b;")), null).children());
        assertEquals(List.of(new UnOrderedList(List.of(new Paragraph(List.of(item,
                        new Code("int a;\n// comment\nint b;\n", Map.of("", "source", "id", "id"), false, List.of())), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("* item", "+", "[source#id]", "int a;", "// comment", "int b;")), null).children());
        // the style still applies after a `+`, as in asciidoctor
        assertEquals(List.of(new UnOrderedList(List.of(new Paragraph(List.of(item,
                        new Code("int a;\n// comment\nint b;\n", Map.of("", "source"), false, List.of())), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("* item", "+", "[source]", "+", "int a;", "// comment", "int b;")), null).children());
    }

    @Test
    void literalParagraphOfAListItemWithNoPlusBeforeItsStyleKeepsItsCommentLines() { // as master; asciidoctor keeps them in its listing or verse block
        final var item = new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of());
        final var code = new Code("code\n// c\nmore\n", Map.of("", "source"), false, List.of());
        assertEquals(List.of(new UnOrderedList(List.of(new Paragraph(List.of(item, code), Map.of()), new Text(List.of(), "two", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("* item", "[source]", "code", "// c", "more", "* two")), null).children());
        assertEquals(List.of(new UnOrderedList(List.of(new Paragraph(List.of(item, code), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("* item", "[source]", "+", "code", "// c", "more")), null).children());
        assertEquals(List.of(new UnOrderedList(List.of(new Paragraph(List.of(item,
                        new Code(code.value(), Map.of("", "source", "title", "Title"), false, List.of())), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("* item", "[source]", ".Title", "code", "// c", "more")), null).children());
        assertEquals(List.of(new UnOrderedList(List.of(new Paragraph(List.of(item,
                        new Paragraph(List.of(new Text(List.of(), "para", Map.of())), Map.of()),
                        new Paragraph(List.of(new Text(List.of(), "line\n// c\nline2", Map.of())), Map.of("role", "verseblock"))), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("* item", "+", "para", "[verse]", "line", "// c", "line2")), null).children());
        assertEquals(List.of(new UnOrderedList(List.of(new Paragraph(List.of(new Text(List.of(), "item", Map.of()),
                        new OrderedList(List.of(new Paragraph(List.of(new Paragraph(List.of(new Text(List.of(), "sub", Map.of())), Map.of()), code), Map.of())), Map.of())),
                        Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("* item", ". sub", "[source]", "code", "// c", "more")), null).children());
    }

    @Test
    void commentBlockEndsTheLiteralParagraphOfAListItem() { // the block is skipped, its blank line included, so its text stays hidden
        assertEquals(List.of(new UnOrderedList(List.of(
                        new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                new Listing("indented", Map.of()),
                                new Listing("more", Map.of())), Map.of()),
                        new Text(List.of(), "two", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("* item", "+", " indented", "////", "hidden", "", "more hidden", "////", " more", "* two")), null).children());
    }

    @Test
    void blockMetadataInAnyOrderWaitsForItsBlockInAListItem() { // a title before the attribute line, and a title before `+` and a nested item
        assertEquals(List.of(
                        new UnOrderedList(List.of(
                                new Paragraph(List.of(
                                        new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                        new Code("x\n", Map.of("title", "Title", "language", "java"), false, List.of())), Map.of()),
                                new Text(List.of(), "next", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("""
                        * item
                        +
                        .Title
                        [source,java]

                        ----
                        x
                        ----
                        * next
                        """.split("\n"))), null).children());
        assertEquals(List.of(
                        new UnOrderedList(List.of(
                                new Paragraph(List.of(
                                        new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                        new UnOrderedList(List.of(new Text(List.of(), "child", Map.of())), Map.of("title", "Title", "", "square"))), Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("""
                        * item
                        +
                        .Title
                        [square]
                        +
                        ** child
                        """.split("\n"))), null).children());
    }

    @Test
    void blockTitleWaitsForAQuoteOverOneBlankLineInAListItem() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                * item
                +
                .Title

                ____
                q
                ____
                * next
                """.split("\n"))), null);
        assertEquals(List.of(
                        new UnOrderedList(List.of(
                                new Paragraph(List.of(
                                        new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                        new Quote(List.of(new Text(List.of(), "q", Map.of())), Map.of("title", "Title"))), Map.of()),
                                new Text(List.of(), "next", Map.of())), Map.of())),
                body.children());
    }

    @Test
    void horizontalRuleAfterABlockTitleAndABlankLineDoesNotSwallowTheNextItem() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                * item
                +
                .Title

                '''
                * next

                == Section
                text
                """.split("\n"))), null);
        assertEquals(2, body.children().size());
        assertEquals(new UnOrderedList(List.of(
                new Paragraph(List.of(
                        new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                        new HorizontalRule(Map.of("title", "Title"))), Map.of()),
                new Text(List.of(), "next", Map.of())), Map.of()), body.children().get(0));
        assertInstanceOf(Section.class, body.children().get(1));
    }

    @Test
    void blockTitleBeforeTheNextItemOfTheSameLevelIsDropped() { // as asciidoctor: the title has no block, and the next item takes no title
        final var body = new Parser().parseBody(new Reader(List.of("""
                * item
                +
                .Title
                * next
                """.split("\n"))), null);
        assertEquals(List.of(
                        new UnOrderedList(List.of(
                                new Text(List.of(), "item", Map.of()),
                                new Text(List.of(), "next", Map.of())), Map.of())),
                body.children());
    }

    @Test
    void dotLineAfterALineCommentAtTheStartOfAListItemIsText() { // the item marker makes the first line text, as in Asciidoctor
        final var body = new Parser().parseBody(new Reader(List.of("""
                * // comment
                .gitignore
                """.split("\n"))), null);
        assertEquals(List.of(
                        new UnOrderedList(List.of(new Text(List.of(), "// comment\n.gitignore", Map.of())), Map.of())),
                body.children());
    }

    @Test
    void attachedHeadingAfterABlockTitleAndABlankLineRemainsLiteral() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                * item
                +
                .Title

                == Section

                text
                """.split("\n"))), null);
        assertEquals(List.of(
                        new UnOrderedList(List.of(new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                new Paragraph(List.of(new Text(List.of(), "== Section", Map.of())), Map.of("title", "Title"))), Map.of())), Map.of()),
                        new Text(List.of(), "text", Map.of())),
                body.children());
    }

    @Test
    void indentedDotLineIsLiteral() { // a block title starts in the first column, so the line is not lost
        final var body = new Parser().parseBody(new Reader(List.of("""
                para

                 .indented dot

                * item
                +
                 .indented dot in an item
                """.split("\n"))), null);
        assertEquals(List.of(
                        new Text(List.of(), "para", Map.of()),
                        new Listing(".indented dot", Map.of()),
                        new UnOrderedList(
                                List.of(new Paragraph(
                                        List.of(
                                                new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                                new Listing(".indented dot in an item", Map.of())),
                                        Map.of())),
                                Map.of())),
                body.children());
    }

    @Test
    void blockTitleInAQuoteOfAListItem() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                * A quote:
                +
                ____
                .Its title
                quoted
                ____
                """.split("\n"))), null);
        assertEquals(List.of(
                        new UnOrderedList(
                                List.of(
                                        new Paragraph(
                                                List.of(
                                                        new Paragraph(List.of(new Text(List.of(), "A quote:", Map.of())), Map.of()),
                                                        new Quote(List.of(new Text(List.of(), "quoted", Map.of("title", "Its title"))), Map.of())),
                                                Map.of())),
                                Map.of())),
                body.children());
    }

    @Test
    void unorderedListUnCommonFormatting() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                * something:
                  Some description.
                ** Parameters:
                  *** --resolve-provider: ...
                  *** --resolve-relaxed: ...
                """.split("\n"))), null);
        assertEquals(List.of(
                        new UnOrderedList(
                                List.of(
                                        new Paragraph(List.of(
                                                new Text(List.of(), "something:\nSome description.", Map.of()),
                                                new UnOrderedList(List.of(
                                                        new Paragraph(List.of(
                                                                new Text(List.of(), "Parameters:", Map.of()),
                                                                new UnOrderedList(List.of(
                                new Text(List.of(), "--resolve-provider: \u2026\u200b", Map.of()),
                                new Text(List.of(), "--resolve-relaxed: \u2026\u200b", Map.of())
                                                                ), Map.of())), Map.of())), Map.of())), Map.of())),
                                Map.of())),
                body.children());
    }

    @Test
    void listItemTextBetweenBracketsIsText() { // as asciidoctor, the text of an item is not a block attribute line, it used to leave the item empty and fail the parse
        final var item = new Parser().parseBody(new Reader(List.of("* [a] b [c]")), null).children();
        assertEquals(1, item.size());
        final var list = assertInstanceOf(UnOrderedList.class, item.get(0));
        assertEquals(1, list.children().size());
        assertTrue(textOf(list.children().get(0)).contains("[a] b [c]"), () -> list.children().toString());

        // the bibliography of a post: an anchor followed by a link whose text ends the line
        final var bibliography = new Parser().parseBody(new Reader(List.of(
                "[bibliography]",
                "== References",
                "",
                "* [[[jd]]] https://jakarta.ee/specifications/data/[Jakarta Data specification]",
                "* https://projects.eclipse.org/projects/ee4j.data[Creation review]")), null);
        assertEquals(1, bibliography.children().size());
        final var references = assertInstanceOf(Section.class, bibliography.children().get(0));
        assertEquals(1, references.children().size());
        assertEquals(2, assertInstanceOf(UnOrderedList.class, references.children().get(0)).children().size());

        // the same for an ordered list and a callout item
        assertEquals(1, assertInstanceOf(OrderedList.class, new Parser().parseBody(new Reader(List.of(". [a] b [c]")), null).children().get(0)).children().size());
        final var callOuts = assertInstanceOf(Code.class, new Parser().parseBody(new Reader(List.of("[source,java]", "----", "int a; // <1>", "----", "<1> [a] b [c]")), null).children().get(0)).callOuts();
        assertEquals(1, callOuts.size());
        assertTrue(textOf(callOuts.get(0).text()).contains("[a] b [c]"), callOuts::toString);
    }

    @Test
    void listItemFirstLineIsText() { // as asciidoctor, whatever the first line of the text of an item looks like, it is that text
        final var parser = new Parser();
        for (final var text : List.of(
                "====", "# foo", ":foo: bar", "--", "....", "----", "// foo", "* foo", ". foo", "1. foo", "NOTE: foo", ".Title",
                "term:: def", "term;; def", "[a] b [c]", "[source,java]")) {
            for (final var marker : List.of("* ", "- ", ". ")) {
                if ("- ".equals(marker) && ("--".equals(text) || "----".equals(text))) {
                    // A spaced Markdown thematic break takes precedence over a list marker.
                    continue;
                }
                final var list = parser.parseBody(new Reader(List.of(marker + text)), null).children();
                assertEquals(1, list.size(), marker + text);
                final List<Element> items;
                if (list.get(0) instanceof UnOrderedList l) {
                    items = l.children();
                } else if (list.get(0) instanceof OrderedList l) {
                    items = l.children();
                } else {
                    throw new AssertionError(marker + text + " is " + list.get(0));
                }
                assertEquals(1, items.size(), marker + text);
                final var item = items.get(0);
                assertTrue(item instanceof Text || item instanceof Paragraph, () -> marker + text + " is " + item);
                final var expected = switch (text) { // item text still receives normal inline replacements
                    case "--" -> "\u2014";
                    case "...." -> "\u2026\u200b.";
                    default -> text;
                };
                assertEquals(expected, textOf(item).strip(), marker + text);
            }
        }

        // the text goes on as a paragraph: a following line is read as usual, and a hard line break still is one
        final var two = assertInstanceOf(UnOrderedList.class, new Parser().parseBody(new Reader(List.of("* ==== a +", "b")), null).children().get(0));
        assertTrue(assertInstanceOf(Paragraph.class, two.children().get(0)).children().stream().anyMatch(LineBreak.class::isInstance),
                () -> two.children().toString());

        // a hard line break ends the first line too, after inline code as well, and the next line goes on as text
        final var broken = assertInstanceOf(UnOrderedList.class, new Parser().parseBody(new Reader(List.of(
                "* set `-D=false` on the command line. +", "As said below, this is ignored.")), null).children().get(0));
        final var brokenText = broken.children().get(0).toString();
        assertTrue(brokenText.contains("LineBreak") && brokenText.contains("As said below") && !brokenText.contains("+"), () -> brokenText);
        final var brokenCallOut = assertInstanceOf(Code.class, new Parser().parseBody(new Reader(List.of(
                "[source,java]", "----", "int a; // <1>", "----", "<1> Set `-D=false` on the command line. +", "As said below, this is ignored.")), null).children().get(0));
        final var callOutText = brokenCallOut.callOuts().get(0).text().toString();
        assertTrue(callOutText.contains("LineBreak") && callOutText.contains("As said below") && !callOutText.contains("+"), () -> callOutText);

        // what the text of the item holds after its first line stays a block: a nested list, and a block attached with +
        final var nested = assertInstanceOf(UnOrderedList.class, new Parser().parseBody(new Reader(List.of(
                "* ==== first", "** nested", "* ---- second", "+", "[source,java]", "----", "int a;", "----")), null).children().get(0));
        assertEquals(2, nested.children().size());
        assertTrue(nested.children().get(0).toString().contains("UnOrderedList"), () -> nested.children().get(0).toString());
        assertTrue(nested.children().get(1).toString().contains("Code"), () -> nested.children().get(1).toString());

        // an item of a callout list, as the first line of its text
        final var code = assertInstanceOf(Code.class, new Parser().parseBody(new Reader(List.of(
                "[source,java]", "----", "int a; // <1>", "----", "<1> ==== a")), null).children().get(0));
        assertEquals(1, code.callOuts().size());
        assertTrue(textOf(code.callOuts().get(0).text()).contains("==== a"), () -> code.callOuts().toString());
    }

    @Test
    void blockAttributeLineAttachedToAListItemIsStillOne() { // only the text of the item is not an attribute line, a block attached with + keeps its attributes
        final var list = assertInstanceOf(UnOrderedList.class, new Parser().parseBody(new Reader(List.of(
                "* item",
                "+",
                "[source,java]",
                "----",
                "int a;",
                "----")), null).children().get(0));
        assertEquals(1, list.children().size());
        final var item = assertInstanceOf(Paragraph.class, list.children().get(0));
        final var code = assertInstanceOf(Code.class, item.children().get(1));
        assertEquals("int a;", code.value().strip());
        assertEquals("java", code.options().get("language"));
    }

    private static String textOf(final Element element) { // the text of the leaves of an element, in order
        if (element instanceof Text text) {
            return text.value();
        }
        if (element instanceof Paragraph paragraph) {
            return paragraph.children().stream().map(ParserTest::textOf).reduce("", String::concat);
        }
        return element.toString();
    }

    @Test
    void indentedListItemStartsAList() { // as asciidoctor, whatever the spaces or tabs before the marker, also after a blank line that ends a hard line break
        final var body = new Parser().parseBody(new Reader(List.of(
                "This guide helps you:",
                "",
                " *  Read and write objects to a database",
                " *  Develop and test against services",
                "",
                ".Steps",
                "  1. start Quarkus:",
                "+",
                "----",
                "quarkus dev",
                "----",
                "  2. open a browser",
                "",
                "Then: +",
                "",
                "\t- [x] done")), null);
        assertEquals(List.of(
                        new Text(List.of(), "This guide helps you:", Map.of()),
                        new UnOrderedList(
                                List.of(
                                        new Text(List.of(), "Read and write objects to a database", Map.of()),
                                        new Text(List.of(), "Develop and test against services", Map.of())),
                                Map.of()),
                        new OrderedList(
                                List.of(
                                        new Paragraph(List.of(
                                                new Paragraph(List.of(new Text(List.of(), "start Quarkus:", Map.of())), Map.of()),
                                                new Code("quarkus dev\n", Map.of(), false, List.of())), Map.of()),
                                        new Text(List.of(), "open a browser", Map.of())),
                                Map.of("title", "Steps", "style", "arabic")),
                        new Paragraph(List.of(new Text(List.of(), "Then:", Map.of()), new LineBreak()), Map.of()),
                        new UnOrderedList(
                                List.of(new Paragraph(List.of(new Text(List.of(), "done", Map.of())), Map.of("checkbox", "true", "checked", "true"))),
                                Map.of("checklist", "true"))),
                body.children());
    }

    @Test
    void indentedLineWhichDoesNotStartAListIsKept() { // after a paragraph line or a hard line break, without a list marker, after a control character, and in a listing
        final var body = new Parser().parseBody(new Reader(List.of(
                "By default:",
                " * the user",
                " * the admin",
                "",
                "The roles are: +",
                " * reader",
                "",
                "The other roles are: +",
                "// asciidoctor drops this line from the paragraph",
                " * writer",
                "",
                "\u0007",
                "",
                "\u000b* not indented",
                "",
                " not a list item",
                "",
                " *bold* text",
                "",
                "----",
                " * code",
                "----")), null);
        assertEquals(List.of(
                        new Text(List.of(), "By default:\n * the user\n * the admin", Map.of()),
                        new Paragraph(List.of(
                                new Text(List.of(), "The roles are:", Map.of()),
                                new LineBreak(),
                                new Text(List.of(), " * reader", Map.of())), Map.of()),
                        new Paragraph(List.of(
                                new Text(List.of(), "The other roles are:", Map.of()),
                                new LineBreak(),
                                new Text(List.of(), " * writer", Map.of())), Map.of()),
                        new Text(List.of(), "\u0007", Map.of()),
                        new Text(List.of(), "\u000b* not indented", Map.of()),
                        new Listing("not a list item", Map.of()),
                        new Listing("*bold* text", Map.of()),
                        new Code(" * code\n", Map.of(), false, List.of())),
                body.children());
    }

    @Test
    void indentedListItemInAVerbatimParagraphIsKept() { // as asciidoctor, a paragraph with the source, listing, literal or verse style keeps its lines
        for (final var style : List.of("[source,java]", "[source]", "[listing]", "[literal]", "[verse]")) {
            final var body = new Parser().parseBody(new Reader(List.of(style, " * one", " * two")), null);
            assertEquals(1, body.children().size(), style);
            if ("[verse]".equals(style)) {
                assertEquals(" * one\n * two", assertInstanceOf(Text.class, body.children().get(0), style).value(), style);
            } else if ("[literal]".equals(style)) {
                assertEquals(List.of(new Listing(" * one\n * two", Map.of("", "literal"))), body.children(), style);
            } else {
                final var options = "[source,java]".equals(style) ? Map.of("language", "java") :
                        Map.of("", "[source]".equals(style) ? "source" : "listing");
                assertEquals(List.of(new Code(" * one\n * two\n", options, false, List.of())), body.children(), style);
            }
        }
        // the style ends with its block: the next indented item starts a list
        assertEquals(List.of(
                        new Listing(" * one", Map.of("", "literal")),
                        new UnOrderedList(List.of(new Text(List.of(), "two", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("[literal]", " * one", "", " * two")), null).children());
        // the style can come from an attribute reference, as the other block attributes
        assertEquals(List.of(new Code(" * one\n", Map.of("language", "java"), false, List.of())),
                new Parser().parseBody(new Reader(List.of(":s: source", "", "[{s},java]", " * one")), null).children());
    }

    @Test
    void indentedListItemInAVerbatimBlockIsKept() { // as asciidoctor, a `--` block with a verbatim style and a `____` block with the verse style keep their lines
        assertEquals(List.of(new Code(" * one\n * two\n", Map.of("", "listing"), false, List.of())),
                new Parser().parseBody(new Reader(List.of("[listing]", "--", " * one", " * two", "--")), null).children());
        assertEquals(List.of(new Quote(List.of(new Text(List.of(), " * one\n * two", Map.of())), Map.of("role", "verseblock"))),
                new Parser().parseBody(new Reader(List.of("[verse]", "____", " * one", " * two", "____")), null).children());
        assertEquals(List.of(new Quote(List.of(new Text(List.of(), " * one", Map.of())), Map.of("role", "verseblock poem"))),
                new Parser().parseBody(new Reader(List.of("[verse.poem]", "____", " * one", "____")), null).children());
        // the blocks inside a verbatim block keep their lines too
        assertEquals(List.of(new Code("____\n * one\n____\n", Map.of("", "listing"), false, List.of())),
                new Parser().parseBody(new Reader(List.of("[listing]", "--", "____", " * one", "____", "--")), null).children());
        for (final var delimiter : List.of("====", "****")) {
            assertEquals(List.of(new Code(delimiter + "\n * one\n" + delimiter + "\n", Map.of("", "listing"), false, List.of())),
                    new Parser().parseBody(new Reader(List.of("[listing]", "--", delimiter, " * one", delimiter, "--")), null).children(), delimiter);
        }
        // as asciidoctor, a `____` block and a `====` block with the source style still read the list
        final var list = new UnOrderedList(List.of(new Text(List.of(), "one", Map.of())), Map.of());
        assertEquals(List.of(new Quote(List.of(list), Map.of("", "source"))),
                new Parser().parseBody(new Reader(List.of("[source]", "____", " * one", "____")), null).children());
        assertEquals(List.of(list),
                assertInstanceOf(OpenBlock.class, new Parser().parseBody(new Reader(List.of("[source]", "====", " * one", "====")), null).children().get(0)).children());
    }

    @Test
    void indentedListMarkerFromAnAttributeIsText() { // as asciidoctor, an attribute reference does not make a list item, the text of an item still gets its attributes
        assertEquals(List.of(new Listing("{marker} item", Map.of())),
                new Parser().parseBody(new Reader(List.of(":marker: *", "", " {marker} item")), null).children());
        assertEquals(List.of(new UnOrderedList(List.of(new Text(List.of(), "hello world", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of(":name: world", "", " * hello {name}")), null).children());
        // the blanks after the item are kept, as for an item in the first column
        assertEquals(new Parser().parseBody(new Reader(List.of(":x:", "", "* {x}")), null).children(),
                new Parser().parseBody(new Reader(List.of(":x:", "", " * {x}")), null).children());
    }

    @Test
    void orderedList() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                . item 1
                2. item 2
                """.split("\n"))), null);
        assertEquals(List.of(
                        new OrderedList(
                                List.of(
                                        new Text(List.of(), "item 1", Map.of()),
                                        new Text(List.of(), "item 2", Map.of())),
                                Map.of())),
                body.children());
    }

    @Test
    void orderedListWithCode() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                . item 1
                +
                [source,java]
                ----
                record Foo() {}
                ----
                +
                2. item 2
                +
                """.split("\n"))), null);
        assertEquals(List.of(
                        new OrderedList(List.of(
                                new Paragraph(
                                        List.of(
                                                new Paragraph(List.of(new Text(List.of(), "item 1", Map.of())), Map.of()),
                                                new Code("record Foo() {}\n", Map.of("language", "java"), false, List.of())),
                                        Map.of()),
                                new Text(List.of(), "item 2", Map.of())), Map.of())),
                body.children());
    }

    @Test
    void orderedListNested() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                . item 1
                .. item 1 1
                .. item 1 2
                2. item 2
                .. item 2 1
                """.split("\n"))), null);
        assertEquals(List.of(
                        new OrderedList(
                                List.of(
                                        new Paragraph(List.of(
                                                new Text(List.of(), "item 1", Map.of()),
                                                new OrderedList(
                                                        List.of(
                                                                new Text(List.of(), "item 1 1", Map.of()),
                                                                new Text(List.of(), "item 1 2", Map.of())),
                                                        Map.of())),
                                                Map.of()),
                                        new Paragraph(List.of(
                                                new Text(List.of(), "item 2", Map.of()),
                                                new OrderedList(
                                                        List.of(
                                                                new Text(List.of(), "item 2 1", Map.of())),
                                                        Map.of())),
                                                Map.of())),
                                Map.of())),
                body.children());
    }

    @Test
    void unOrderedListNested() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                [.iconed]
                * item 1
                ** item 1 1
                ** item 1 2
                * item 2
                ** item 2 1
                """.split("\n"))), null);
        assertEquals(List.of(
                        new UnOrderedList(
                                List.of(
                                        new Paragraph(List.of(
                                                new Text(List.of(), "item 1", Map.of()),
                                                new UnOrderedList(
                                                        List.of(
                                                                new Text(List.of(), "item 1 1", Map.of()),
                                                                new Text(List.of(), "item 1 2", Map.of())),
                                                        Map.of())),
                                                Map.of()),
                                        new Paragraph(List.of(
                                                new Text(List.of(), "item 2", Map.of()),
                                                new UnOrderedList(
                                                        List.of(
                                                                new Text(List.of(), "item 2 1", Map.of())),
                                                        Map.of())),
                                                Map.of())),
                                Map.of("role", "iconed"))),
                body.children());
    }

    @Test
    void orderedListMultiLine() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                . item 1
                with continuation
                2. item 2
                """.split("\n"))), null);
        assertEquals(List.of(
                        new OrderedList(
                                List.of(
                                        new Text(List.of(), "item 1\nwith continuation", Map.of()),
                                        new Text(List.of(), "item 2", Map.of())),
                                Map.of())),
                body.children());
    }

    @Test
    void orderedListLowerAlpha() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                a. item 1
                b. item 2""".split("\n"))), null);
        assertEquals(List.of(
                        new OrderedList(
                                List.of(
                                        new Text(List.of(), "item 1", Map.of()),
                                        new Text(List.of(), "item 2", Map.of())),
                                Map.of("style", "loweralpha"))),
                body.children());
    }

    @Test
    void orderedListUpperAlpha() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                A. item 1
                B. item 2""".split("\n"))), null);
        assertEquals(List.of(
                        new OrderedList(
                                List.of(
                                        new Text(List.of(), "item 1", Map.of()),
                                        new Text(List.of(), "item 2", Map.of())),
                                Map.of("style", "upperalpha"))),
                body.children());
    }

    @Test
    void orderedListLowerRoman() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                i) item 1
                ii) item 2""".split("\n"))), null);
        assertEquals(List.of(
                        new OrderedList(
                                List.of(
                                        new Text(List.of(), "item 1", Map.of()),
                                        new Text(List.of(), "item 2", Map.of())),
                                Map.of("style", "lowerroman"))),
                body.children());
    }

    @Test
    void orderedListUpperRoman() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                I) item 1
                II) item 2""".split("\n"))), null);
        assertEquals(List.of(
                        new OrderedList(
                                List.of(
                                        new Text(List.of(), "item 1", Map.of()),
                                        new Text(List.of(), "item 2", Map.of())),
                                Map.of("style", "upperroman"))),
                body.children());
    }

    @Test
    void unorderedListWithTitle() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                .Foo
                * item 1
                * item 2
                """.split("\n"))), null);
        assertEquals(List.of(
                        new UnOrderedList(
                                List.of(
                                        new Text(List.of(), "item 1", Map.of()),
                                        new Text(List.of(), "item 2", Map.of())),
                                Map.of("title", "Foo"))),
                body.children());
    }

    @Test
    void attributeReferencesInBlockTitlesAndAttributeLines() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                :product: Quarkus
                :lang: properties

                .{product} configuration
                [source,{lang}]
                ----
                quarkus.http.port=8081
                ----

                :product: Quarkus REST

                .{product} endpoints, see {missing}
                * /hello
                """.split("\n"))), null);
        assertEquals(List.of(
                        new Code("quarkus.http.port=8081\n", Map.of("language", "properties", "title", "Quarkus configuration"), false, List.of()),
                        new UnOrderedList(
                                List.of(new Text(List.of(), "/hello", Map.of())),
                                Map.of("title", "Quarkus REST endpoints, see {missing}"))),
                body.children());
    }

    @Test
    void descriptionList() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                CPU:: The brain of the computer.
                Hard drive:: Permanent storage for operating system and/or user files.
                RAM:: Temporarily stores information the CPU uses during operation.
                """.split("\n"))), null);
        assertEquals(List.of(
                        new DescriptionList(Stream.of(
                                        entry("CPU", new Text(List.of(), "The brain of the computer.", Map.of())),
                                        entry("Hard drive", new Text(List.of(), "Permanent storage for operating system and/or user files.", Map.of())),
                                        entry("RAM", new Text(List.of(), "Temporarily stores information the CPU uses during operation.", Map.of())))
                                .collect(toMap(e -> new Text(List.of(), e.getKey(), Map.of()), Map.Entry::getValue, (a, b) -> a, LinkedHashMap::new)),
                                Map.of())),
                body.children());
    }

    @Test
    void descriptionListWithSemicolons() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                CPU;; The brain of the computer.
                Hard drive;; Permanent storage for operating system and/or user files.
                RAM;; Temporarily stores information the CPU uses during operation.
                """.split("\n"))), null);
        assertEquals(List.of(
                        new DescriptionList(Stream.of(
                                        entry("CPU", new Text(List.of(), "The brain of the computer.", Map.of())),
                                        entry("Hard drive", new Text(List.of(), "Permanent storage for operating system and/or user files.", Map.of())),
                                        entry("RAM", new Text(List.of(), "Temporarily stores information the CPU uses during operation.", Map.of())))
                                .collect(toMap(e -> new Text(List.of(), e.getKey(), Map.of()), Map.Entry::getValue, (a, b) -> a, LinkedHashMap::new)),
                                Map.of())),
                body.children());
    }

    @Test
    void descriptionListWithList() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                Dairy::
                * Milk
                * Eggs
                Bakery::
                * Bread
                Produce::
                * Bananas""".split("\n"))), null);
        assertEquals(List.of(new DescriptionList(Stream.of(
                                entry("Dairy", new UnOrderedList(List.of(
                                        new Text(List.of(), "Milk", Map.of()),
                                        new Text(List.of(), "Eggs", Map.of())),
                                        Map.of()
                                )),
                                entry("Bakery", new UnOrderedList(List.of(
                                        new Text(List.of(), "Bread", Map.of())),
                                        Map.of())),
                                entry("Produce", new UnOrderedList(List.of(
                                        new Text(List.of(), "Bananas", Map.of())),
                                        Map.of()
                                )))
                        .collect(toMap(e -> new Text(List.of(), e.getKey(), Map.of()), Map.Entry::getValue, (a, b) -> a, LinkedHashMap::new)),
                        Map.of())),
                body.children());
    }

    @Test
    void descriptionListOptionsWithoutDocumentAttributes() {
        final var doc = new Parser().parse("""
                [id=user-guide]
                = User guide
                :title: Custom title
                :role: guide

                Terms:

                CPU:: The brain of the computer.
                RAM:: Temporary storage.

                .Shortcuts
                [horizontal,role=keys]
                Save:: Ctrl+S
                """, new Parser.ParserContext(null));
        assertEquals(
                List.of("user-guide", "Custom title", "guide"),
                Stream.of("id", "title", "role").map(doc.header().attributes()::get).toList());
        assertEquals(List.of(
                        new Text(List.of(), "Terms:", Map.of()),
                        new DescriptionList(Map.of(
                                new Text(List.of(), "CPU", Map.of()), new Text(List.of(), "The brain of the computer.", Map.of()),
                                new Text(List.of(), "RAM", Map.of()), new Text(List.of(), "Temporary storage.", Map.of())),
                                Map.of()),
                        new DescriptionList(Map.of(
                                new Text(List.of(), "Save", Map.of()), new Text(List.of(), "Ctrl+S", Map.of())),
                                Map.of("", "horizontal", "role", "keys", "title", "Shortcuts"))),
                doc.body().children());
    }

    @Test
    void image() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                image:test.png[Test]
                                
                It is inline like image:foo.svg[Bar] or
                                
                image::as-a-block.jpg[Foo,width="100%"]
                                
                """.split("\n"))), null);
        assertEquals(List.of(
                        new Macro("image", "test.png", Map.of("", "Test"), true),
                        new Paragraph(List.of(
                                new Text(List.of(), "It is inline like ", Map.of()),
                                new Macro("image", "foo.svg", Map.of("", "Bar"), true),
                                new Text(List.of(), " or", Map.of())), Map.of()),
                        new Macro("image", "as-a-block.jpg", Map.of("", "Foo", "width", "100%"), false)),
                body.children());
    }

    @Test
    void imageWithLink() {
        var body = new Parser().parseBody(new Reader(List.of("""
            image::test.jpg[Foo,link="www.website.com"]
            """.split("\n"))), null);

        assertEquals(List.of(
                       new Macro("image", "test.jpg", Map.of("", "Foo", "link", "www.website.com"), false)),
                     body.children());

        var body2 = new Parser().parseBody(new Reader(List.of("""
            [link="www.website.com"]
            image::test.jpg[Foo]
            """.split("\n"))), null);

        assertEquals(List.of(
                       new Macro("image", "test.jpg", Map.of("", "Foo", "link", "www.website.com"), false)),
                     body2.children());
    }

    @Test
    void imageWithLinkBlank() {
        var body = new Parser().parseBody(new Reader(List.of("""
            image::test.jpg[Foo,link="www.website.com",window=_blank]
            """.split("\n"))), null);
    }

    @Test
    void admonition() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                WARNING: Wolpertingers are known to nest in server racks.
                Enter at your own risk.
                """.split("\n"))), null);
        assertEquals(
                List.of(new Admonition(WARNING, new Text(
                        List.of(),
                        "Wolpertingers are known to nest in server racks.\nEnter at your own risk.",
                        Map.of()), Map.of("content-model", "simple"))),
                body.children());
    }

    @Test
    void admonitionBlock() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                [WARNING]
                ====
                Wolpertingers are known to nest in server racks.
                Enter at your own risk.
                ====
                """.split("\n"))), null);
        assertEquals(
                List.of(new Admonition(WARNING, new Paragraph(List.of(new Text(
                        List.of(),
                        "Wolpertingers are known to nest in server racks.\nEnter at your own risk.",
                        Map.of())), Map.of()), Map.of())),
                body.children());
    }

    @Test
    void escapedAttributeReferenceInAMacroTarget() { // as for a link, the target keeps its braces and loses its backslash
        final var body = new Parser().parseBody(new Reader(List.of("""
                :name: value

                image::\\{name}.png[]

                See xref:\\{name}[] and image:\\{name}.png[inline].
                """.split("\n"))), null);
        assertEquals("{name}.png", ((Macro) body.children().get(0)).label());
        final var inline = ((Paragraph) body.children().get(1)).children().stream()
                .filter(Macro.class::isInstance)
                .map(Macro.class::cast)
                .map(Macro::label)
                .toList();
        assertEquals(List.of("{name}", "{name}.png"), inline);
    }

    @Test
    void stemKeepsItsBackslash() { // a stem macro keeps what is written, the target unescaping must not touch it
        final var body = new Parser().parseBody(new Reader(List.of(":name: value\n\nstem:[\\{name}]\n".split("\n"))), null);
        assertEquals("\\{name}", ((Macro) body.children().get(0)).label());
    }

    @Test
    void escapedAttributeReferences() { // as asciidoctor, \\{name} is written {name} and {name} is substituted
        final var body = new Parser().parseBody(new Reader(List.of("""
                :name: value

                Text \\{name} and {name}, `\\{name}/file` and `+\\{name}+`.

                * item \\{name} {name\\} \\{name\\} {name} `%X\\{mdc-key\\}` `\\{not.a.name}`

                link:https://yupiik.io/\\{name}[a \\{name}]

                .Title with \\{name} and {name}
                [source,text,subs="attributes+"]
                ----
                \\{name} {name}
                ----

                [role="\\{name}"]
                Role.
                """.split("\n"))), null);
        assertEquals(
                List.of(
                        new Paragraph(List.of(
                                new Text(List.of(), "Text {name} and value, ", Map.of()),
                                new Code("{name}/file", Map.of(), true, List.of()),
                                new Text(List.of(), " and ", Map.of()),
                                new Paragraph(List.of(new Macro("pass", "\\{name}", Map.of("pass-subs", "specialcharacters"), true)),
                                        Map.of("yupiik-internal-pass-quoted-code", "true")), // the passthrough keeps the backslash, as asciidoctor
                                new Text(List.of(), ".", Map.of())), Map.of()),
                        new UnOrderedList(List.of(new Paragraph(List.of(
                                new Text(List.of(), "item {name} {name} {name} value ", Map.of()),
                                new Code("%X{mdc-key}", Map.of(), true, List.of()),
                                new Text(List.of(), " ", Map.of()),
                                new Code("\\{not.a.name}", Map.of(), true, List.of())), Map.of())), Map.of()),
                        new Link("https://yupiik.io/{name}", new Text(List.of(), "a {name}", Map.of("", "a \\{name}", "nowrap", "true")), Map.of("", "a \\{name}", "nowrap", "true")),
                        new Code("{name} value\n", Map.of("title", "Title with {name} and value", "language", "text", "subs", "attributes+"), false, List.of()),
                        new Text(List.of(), "Role.", Map.of("role", "{name}"))),
                body.children());
    }

    @Test
    void passthroughsInACodeSpan() { // as asciidoctor, the signs go and the text between them stays as written, attribute references included
        final var body = new Parser().parseBody(new Reader(List.of("""
                :name: value

                A `+{name}+` B `+++{name}+++` C `++{name}++` D {name} `{name}` E `+\\{name}+` F `\\{name}`.

                * `quarkus.tls.<name>.++*++` and `$++{++quarkus.http.port++}++` and `+quarkus.tls.*+`
                * `+ {name}+` and `a + b`

                Plus `C++` signs.

                Trailing `+{name} +` sign.

                Escaped `+++`true` if enabled; `false` otherwise+++` text.

                Default: `+++10S+++`, `+++%d{yyyy-MM-dd HH:mm:ss,SSS} %-5p+++`.
                """.split("\n"))), null);
        assertEquals(
                List.of(
                        new Paragraph(List.of(
                                new Text(List.of(), "A ", Map.of()),
                                new Paragraph(List.of(new Macro("pass", "{name}", Map.of("pass-subs", "specialcharacters"), true)),
                                        Map.of("yupiik-internal-pass-quoted-code", "true")),
                                new Text(List.of(), " B ", Map.of()),
                                new Paragraph(List.of(new Macro("pass", "{name}", Map.of(), true)),
                                        Map.of("yupiik-internal-pass-quoted-code", "true")),
                                new Text(List.of(), " C ", Map.of()),
                                new Paragraph(List.of(new Macro("pass", "{name}", Map.of("pass-subs", "specialcharacters"), true)),
                                        Map.of("yupiik-internal-pass-quoted-code", "true")),
                                new Text(List.of(), " D value ", Map.of()),
                                new Code("value", Map.of(), true, List.of()),
                                new Text(List.of(), " E ", Map.of()),
                                new Paragraph(List.of(new Macro("pass", "\\{name}", Map.of("pass-subs", "specialcharacters"), true)),
                                        Map.of("yupiik-internal-pass-quoted-code", "true")),
                                new Text(List.of(), " F ", Map.of()),
                                new Code("{name}", Map.of(), true, List.of()),
                                new Text(List.of(), ".", Map.of())), Map.of()),
                        new UnOrderedList(List.of(
                                new Paragraph(List.of(
                                        new Paragraph(List.of(
                                                new Text(List.of(), "quarkus.tls.<name>.", Map.of()),
                                                new Macro("pass", "*", Map.of("pass-subs", "specialcharacters"), true)),
                                                Map.of("yupiik-internal-pass-quoted-code", "true")),
                                        new Text(List.of(), " and ", Map.of()),
                                        new Paragraph(List.of(
                                                new Text(List.of(), "$", Map.of()),
                                                new Macro("pass", "{", Map.of("pass-subs", "specialcharacters"), true),
                                                new Text(List.of(), "quarkus.http.port", Map.of()),
                                                new Macro("pass", "}", Map.of("pass-subs", "specialcharacters"), true)),
                                                Map.of("yupiik-internal-pass-quoted-code", "true")),
                                        new Text(List.of(), " and ", Map.of()),
                                        new Paragraph(List.of(new Macro("pass", "quarkus.tls.*", Map.of("pass-subs", "specialcharacters"), true)),
                                                Map.of("yupiik-internal-pass-quoted-code", "true"))), Map.of()),
                                new Paragraph(List.of(
                                        new Code("+ value+", Map.of(), true, List.of()),
                                        new Text(List.of(), " and ", Map.of()),
                                        new Code("a + b", Map.of(), true, List.of())), Map.of())), Map.of()),
                        new Paragraph(List.of(
                                new Text(List.of(), "Plus ", Map.of()),
                                new Code("C++", Map.of(), true, List.of()),
                                new Text(List.of(), " signs.", Map.of())), Map.of()),
                        new Paragraph(List.of(
                                new Text(List.of(), "Trailing ", Map.of()),
                                new Code("+value +", Map.of(), true, List.of()),
                                new Text(List.of(), " sign.", Map.of())), Map.of()),
                        new Paragraph(List.of(
                                new Text(List.of(), "Escaped ", Map.of()),
                                new Paragraph(List.of(new Macro("pass", "`true` if enabled; `false` otherwise", Map.of(), true)),
                                        Map.of("yupiik-internal-pass-quoted-code", "true")),
                                new Text(List.of(), " text.", Map.of())), Map.of()),
                        new Paragraph(List.of(
                                new Text(List.of(), "Default: ", Map.of()),
                                new Paragraph(List.of(new Macro("pass", "10S", Map.of(), true)),
                                        Map.of("yupiik-internal-pass-quoted-code", "true")),
                                new Text(List.of(), ", ", Map.of()),
                                new Paragraph(List.of(new Macro("pass", "%d{yyyy-MM-dd HH:mm:ss,SSS} %-5p", Map.of(), true)),
                                        Map.of("yupiik-internal-pass-quoted-code", "true")),
                                new Text(List.of(), ".", Map.of())), Map.of())),
                body.children());
    }

    @Test
    void escapedAttributeReferenceInATitleAttribute() { // asciidoctor substitutes the title again when it writes the block
        final var body = new Parser().parseBody(new Reader(List.of("""
                :name: value

                [source,java,title="A \\{name} B {name}"]
                ----
                run();
                ----
                """.split("\n"))), null);
        assertEquals(
                List.of(new Code("run();\n", Map.of("title", "A value B value", "language", "java"), false, List.of())),
                body.children());
    }

    @Test
    void groupParagraphsUnwrappedOnDemand() { // with keep-paragraphs false, a paragraph of one text in a group gives its text, so both items give the same model
        final var body = new Parser().parseBody(new Reader(List.of((":keep-paragraphs: false\n\n" + GROUP_PARAGRAPHS).split("\n"))), null);
        final var first = new Text(List.of(BOLD), "First", Map.of());
        final var second = new Text(List.of(), "Second", Map.of());
        final var group = new Paragraph(List.of(first, second), Map.of());
        assertEquals(
                List.of(
                        new Admonition(WARNING, group, Map.of()),
                        new Admonition(WARNING, new Paragraph(List.of(
                                new Text(List.of(), "Intro", Map.of()),
                                new UnOrderedList(List.of(new Text(List.of(), "item", Map.of())), Map.of())), Map.of()), Map.of()),
                        new Admonition(WARNING, new Text(List.of(), "Alone", Map.of()), Map.of()),
                        new UnOrderedList(List.of(group, group, new Text(List.of(), "Alone", Map.of())), Map.of()),
                        new Code("a();\n", Map.of("language", "java"), false, List.of(List.of(new CallOut(1, group))))),
                body.children());

        // the parser attributes turn it off for every document
        assertEquals(
                new Parser(Map.of("keep-paragraphs", "false")).parseBody(new Reader(List.of(GROUP_PARAGRAPHS.split("\n"))), null).children(),
                body.children());
    }

    @Test
    void groupParagraphsKeptByDefault() { // each paragraph of a group stays a Paragraph, one text glued to another does not
        final var body = new Parser().parseBody(new Reader(List.of(GROUP_PARAGRAPHS.split("\n"))), null);
        final var first = new Paragraph(List.of(new Text(List.of(BOLD), "First", Map.of())), Map.of());
        final var second = new Paragraph(List.of(new Text(List.of(), "Second", Map.of())), Map.of());
        final var group = new Paragraph(List.of(first, second), Map.of());
        assertEquals(
                List.of(
                        new Admonition(WARNING, group, Map.of()),
                        new Admonition(WARNING, new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "Intro", Map.of())), Map.of()),
                                new UnOrderedList(List.of(new Text(List.of(), "item", Map.of())), Map.of())), Map.of()), Map.of()),
                        new Admonition(WARNING, new Paragraph(List.of(new Text(List.of(), "Alone", Map.of())), Map.of()), Map.of()),
                        new UnOrderedList(List.of(
                                group,
                                new Paragraph(List.of(new Text(List.of(BOLD), "First", Map.of()), new Text(List.of(), "Second", Map.of())), Map.of()),
                                new Text(List.of(), "Alone", Map.of())), Map.of()),
                        new Code("a();\n", Map.of("language", "java"), false, List.of(List.of(new CallOut(1, group))))),
                body.children());

        // true, the default, can be set too
        assertEquals(
                new Parser(Map.of("keep-paragraphs", "true")).parseBody(new Reader(List.of(GROUP_PARAGRAPHS.split("\n"))), null).children(),
                body.children());
    }

    private static final String GROUP_PARAGRAPHS = """
            [WARNING]
            ====
            **First**

            Second
            ====

            [WARNING]
            ====
            Intro

            * item
            ====

            [WARNING]
            ====
            Alone
            ====

            * **First**
            +
            Second
            * **First**Second
            * Alone

            [source,java]
            ----
            a(); <1>
            ----
            <1> **First**
            +
            Second
            """;

    @Test
    void anchor() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                The section <<anchors>> describes how automatic anchors work.
                """.split("\n"))), null);
        assertEquals(
                List.of(new Paragraph(List.of(
                        new Text(List.of(), "The section ", Map.of()),
                        new Anchor("anchors", ""),
                        new Text(List.of(), " describes how automatic anchors work.", Map.of())
                ), Map.of())),
                body.children());
    }

    @Test
    void titleId() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                == Create a configuration model [[configuration_model]]
                                
                A configuration model is a record marked with RootConfiguration.
                """.split("\n"))), null);
        assertEquals(
                List.of(new Section(
                        2,
                        new Text(List.of(), "Create a configuration model", Map.of()),
                        List.of(new Text(List.of(), "A configuration model is a record marked with RootConfiguration.", Map.of())),
                        Map.of("id", "configuration_model"))),
                body.children());
    }

    @Test
    void blockAnchors() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                [[install]]
                == Install

                [[install-command, Install command]]
                [source,bash]
                ----
                quarkus create app
                ----

                [[configuration]]
                [NOTE]
                ====
                Configure it.
                ====

                [[1st]]
                == First steps

                Text.
                """.split("\n"))), null);
        assertEquals(
                new Section(
                        2,
                        new Text(List.of(), "Install", Map.of()),
                        List.of(
                                new Code("quarkus create app\n", Map.of("id", "install-command", "reftext", "Install command", "language", "bash"), false, List.of()),
                                new Admonition(NOTE, new Paragraph(List.of(new Text(List.of(), "Configure it.", Map.of())), Map.of()), Map.of("id", "configuration"))),
                        Map.of("id", "install")),
                body.children().get(0));
        assertNull(((Section) body.children().get(1)).options().get("id")); // as asciidoctor, an id does not start with a digit
    }

    @Test
    void styleShorthands() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                [NOTE#note.important%collapsible]
                ====
                Read it.
                ====

                [source#main,java]
                ----
                run();
                ----

                [source.myrole,java]
                ----
                run();
                ----

                [%collapsible%open]
                ====
                Shown.
                ====
                """.split("\n"))), null);
        assertEquals(List.of(
                        new Admonition(NOTE, new Paragraph(List.of(new Text(List.of(), "Read it.", Map.of())), Map.of()),
                                Map.of("id", "note", "role", "important", "collapsible-option", "")),
                        new Code("run();\n", Map.of("id", "main", "language", "java"), false, List.of()),
                        new Code("run();\n", Map.of("role", "myrole", "language", "java"), false, List.of()),
                        new OpenBlock(List.of(new Text(List.of(), "Shown.", Map.of())),
                                Map.of("", "example", "collapsible-option", "", "open-option", ""))),
                body.children());
    }

    @Test
    void styleShorthandsNeedAStyle() { // minisite-core writes [#io.yupiik.test.MyObject], so a bare #id keeps its dots
        final var body = new Parser().parseBody(new Reader(List.of("""
                [#io.yupiik.test.MyObject]
                First.

                [.a.b]
                Second.

                [source%nowrap,java]
                ----
                run();
                ----
                """.split("\n"))), null);
        assertEquals(List.of(
                        new Text(List.of(), "First.", Map.of("id", "io.yupiik.test.MyObject")),
                        new Text(List.of(), "Second.", Map.of("role", "a b")),
                        new Code("run();\n", Map.of("nowrap-option", "", "language", "java"), false, List.of())),
                body.children());
    }

    @Test
    void kbdKeepsItsBrackets() { // as stem, kbd keeps what is between its brackets, the renderer splits the keys
        final var body = new Parser().parseBody(new Reader(List.of("Press kbd:[Ctrl,Shift] or kbd:[Ctrl + ,].".split("\n"))), null);
        assertEquals(
                List.of(new Macro("kbd", "Ctrl,Shift", Map.of(), true), new Macro("kbd", "Ctrl + ,", Map.of(), true)),
                ((Paragraph) body.children().get(0)).children().stream()
                        .filter(Macro.class::isInstance)
                        .toList());
    }

    @Test
    void inlineAdmonitionKeepsTheBlockOptions() { // as for a list, the title, id and role above NOTE: belong to the admonition
        final var body = new Parser().parseBody(new Reader(List.of("""
                [[gap]]
                .Mind the gap
                [role=important]
                NOTE: Mind the gap.

                NOTE: Alone.
                """.split("\n"))), null);
        assertEquals(List.of(
                        new Admonition(NOTE, new Text(List.of(), "Mind the gap.", Map.of()),
                                Map.of("id", "gap", "title", "Mind the gap", "role", "important", "content-model", "simple")),
                        new Admonition(NOTE, new Text(List.of(), "Alone.", Map.of()), Map.of("content-model", "simple"))),
                body.children());
    }

    @Test
    void include() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        == My title
                                        
                        include::foo.adoc[]
                                        
                        include::bar.adoc[lines=2..3]
                                        
                        """.split("\n"))),
                (ref, encoding) -> switch (ref) {
                    case "foo.adoc" -> Optional.of(List.of("This is foo."));
                    case "bar.adoc" ->
                            Optional.of(List.of("This is ignored.", "First included line.", "Last included line.", "Ignored again."));
                    default -> Optional.empty();
                });
        assertEquals(
                List.of(new Section(2, new Text(List.of(), "My title", Map.of()), List.of(
                        new Text(List.of(), "This is foo.", Map.of()),
                        new Text(List.of(), "First included line.\nLast included line.", Map.of())),
                        Map.of())),
                body.children());
    }

    @Test
    void includeAttributes() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        = My title
                        include::attributes.adoc[]
                                        
                        {url}[Yupiik]
                        """.split("\n"))),
                (ref, encoding) -> switch (ref) {
                    case "attributes.adoc" -> Optional.of(List.of(":url: https://yupiik.io"));
                    default -> Optional.empty();
                });
        assertEquals(
                List.of(new Section(
                        1, new Text(List.of(), "My title", Map.of()),
                        List.of(new Link("https://yupiik.io", "Yupiik", Map.of())), Map.of())),
                body.children());
    }

    @Test
    void includeAttributesAfterAttributes() {
        final var doc = new Parser().parse(
                """
                        = My title
                        :title: Yupiik
                        include::attributes.adoc[]
                        
                        {url}[{title}]
                        """,
                new Parser.ParserContext(
                        (ref, encoding) -> switch (ref) {
                            case "attributes.adoc" -> Optional.of(List.of(":url: https://yupiik.io"));
                            default -> Optional.empty();
                        }));
        assertEquals(Map.of("title", "Yupiik", "url", "https://yupiik.io", "authorcount", "0"), doc.header().attributes());

        assertEquals(
                List.of(new Link("https://yupiik.io", new Text(List.of(), "Yupiik", Map.of("", "Yupiik", "nowrap", "true")), Map.of())),
                doc.body().children());
    }

    @Test
    void includeAttributesBeforeAttributes() {
        final var doc = new Parser().parse(
                """
                        = My title
                        include::attributes.adoc[]
                        :title: Yupiik
                        
                        {url}[{title}]
                        """,
                new Parser.ParserContext(
                        (ref, encoding) -> switch (ref) {
                            case "attributes.adoc" -> Optional.of(List.of(":url: https://yupiik.io"));
                            default -> Optional.empty();
                        }));
        assertEquals(Map.of("title", "Yupiik", "url", "https://yupiik.io", "authorcount", "0"), doc.header().attributes());

        assertEquals(
                List.of(new Link("https://yupiik.io", "Yupiik", Map.of())),
                doc.body().children());
    }

    @Test
    void table() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        [cols="1,1"]
                        |===
                        |Cell in column 1, row 1
                        |Cell in column 2, row 1

                        |Cell in column 1, row 2
                        |Cell in column 2, row 2

                        |Cell in column 1, row 3
                        |Cell in column 2, row 3
                        |===                    
                        """.split("\n"))),
                null);
        assertEquals(
                List.of(new Table(List.of(
                        List.of(
                                new Text(List.of(), "Cell in column 1, row 1", Map.of()),
                                new Text(List.of(), "Cell in column 2, row 1", Map.of())),
                        List.of(
                                new Text(List.of(), "Cell in column 1, row 2", Map.of()),
                                new Text(List.of(), "Cell in column 2, row 2", Map.of())),
                        List.of(
                                new Text(List.of(), "Cell in column 1, row 3", Map.of()),
                                new Text(List.of(), "Cell in column 2, row 3", Map.of()))
                ), Map.of("cols", "1,1"), List.of(DEFAULT_COLUMN, DEFAULT_COLUMN))),
                body.children());
    }

    @Test
    void tableOpts() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        [opts="header"]
                        |===
                        |c1
                        |===
                        """.split("\n"))),
                null);
        assertEquals(
                List.of(new Table(List.of(List.of(new Text(List.of(), "c1", Map.of()))), Map.of("opts", "header"))),
                body.children());
    }

    @Test
    void tableMultiple() {
        final var table = List.of("""
                        [cols="1a,1"]
                        |===
                        |Cell in column 1, row 1
                        [source,java]
                        ----
                        public class Foo {
                        }
                        ----
                        |Cell in column 2, row 1

                        |Cell in column 1, row 2
                        |Cell in column 2, row 2
                        |===                    
                        """.split("\n"));
        assertEquals( // each paragraph of an a| cell stays a Paragraph, as in an admonition or a list item
                List.of(new Table(List.of(
                        List.of(
                                new Paragraph(List.of(
                                        new Paragraph(List.of(new Text(List.of(), "Cell in column 1, row 1", Map.of())), Map.of()),
                                        new Code("public class Foo {\n}\n", Map.of("language", "java"), false, List.of())
                                ), Map.of()),
                                new Text(List.of(), "Cell in column 2, row 1", Map.of())),
                        List.of(
                                new Text(List.of(), "Cell in column 1, row 2", Map.of()),
                                new Text(List.of(), "Cell in column 2, row 2", Map.of()))
                ), Map.of("cols", "1a,1"), List.of(new Table.ColumnSpec(1, null, null, 1, "a"), DEFAULT_COLUMN))),
                new Parser().parseBody(new Reader(table), null).children());
        assertEquals( // keep-paragraphs=false gives the model of the versions before it
                List.of(new Table(List.of(
                        List.of(
                                new Paragraph(List.of(
                                        new Text(List.of(), "Cell in column 1, row 1", Map.of()),
                                        new Code("public class Foo {\n}\n", Map.of("language", "java"), false, List.of())
                                ), Map.of()),
                                new Text(List.of(), "Cell in column 2, row 1", Map.of())),
                        List.of(
                                new Text(List.of(), "Cell in column 1, row 2", Map.of()),
                                new Text(List.of(), "Cell in column 2, row 2", Map.of()))
                ), Map.of("cols", "1a,1"), List.of(new Table.ColumnSpec(1, null, null, 1, "a"), DEFAULT_COLUMN))),
                new Parser(Map.of("keep-paragraphs", "false")).parseBody(new Reader(table), null).children());
    }

    @Test
    void tableRowsInline() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        [cols="1,1"]
                        |===
                        |Cell in column 1, row 1|Cell in column 2, row 1
                        |Cell in column 1, row 2|Cell in column 2, row 2
                        |Cell in column 1, row 3|Cell in column 2, row 3
                        |===
                        """.split("\n"))),
                null);
        assertEquals(
                List.of(new Table(List.of(
                        List.of(
                                new Text(List.of(), "Cell in column 1, row 1", Map.of()),
                                new Text(List.of(), "Cell in column 2, row 1", Map.of())),
                        List.of(
                                new Text(List.of(), "Cell in column 1, row 2", Map.of()),
                                new Text(List.of(), "Cell in column 2, row 2", Map.of())),
                        List.of(
                                new Text(List.of(), "Cell in column 1, row 3", Map.of()),
                                new Text(List.of(), "Cell in column 2, row 3", Map.of()))
                ), Map.of("cols", "1,1"), List.of(DEFAULT_COLUMN, DEFAULT_COLUMN))),
                body.children());
    }

    @Test
    void tableWithEscapedPipeInline() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        [cols="1,1"]
                        |===
                        |Red|cat \\| dog
                        |Blue|fish \\| turtle
                        |===
                        """.split("\n"))),
                null);
        assertEquals(
                List.of(new Table(List.of(
                        List.of(
                                new Text(List.of(), "Red", Map.of()),
                                new Text(List.of(), "cat | dog", Map.of())),
                        List.of(
                                new Text(List.of(), "Blue", Map.of()),
                                new Text(List.of(), "fish | turtle", Map.of()))
                ), Map.of("cols", "1,1"), List.of(DEFAULT_COLUMN, DEFAULT_COLUMN))),
                body.children());
    }

    @Test
    void tableWithEscapedPipeNoColspec() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        |===
                        |Red|cat \\| dog
                        |Blue|fish \\| turtle
                        |===
                        """.split("\n"))),
                null);
        assertEquals(
                List.of(new Table(List.of(
                        List.of(
                                new Text(List.of(), "Red", Map.of()),
                                new Text(List.of(), "cat | dog", Map.of())),
                        List.of(
                                new Text(List.of(), "Blue", Map.of()),
                                new Text(List.of(), "fish | turtle", Map.of()))
                ), Map.of())),
                body.children());
    }

    @Test
    void tableWithoutColsParsesTheCellMarkup() { // a cell with no style of its own gets the default one, as in asciidoctor
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        |===
                        |name |`code` and *bold*
                        |===
                        """.split("\n"))),
                null);
        assertEquals(
                List.of(new Table(List.of(
                        List.of(
                                new Text(List.of(), "name", Map.of()),
                                new Paragraph(List.of(
                                        new Code("code", Map.of(), true, List.of()),
                                        new Text(List.of(), " and ", Map.of()),
                                        new Text(List.of(Text.Style.BOLD), "bold", Map.of())), Map.of()))
                ), Map.of())),
                body.children());
    }

    @Test
    void tableCellSpecifierStyles() { // the style of the cell specifier wins over the column style, as in asciidoctor
        final var body = new Parser().parseBody(new Reader(List.of("""
                [cols="3*"]
                |===
                a|*bold* text s|strong `code` e|emphasis
                h|Row header |plain d|*default*
                |===
                """.split("\n"))), null);
        assertEquals(
                List.of(new Table(List.of(
                        List.of(
                                new Paragraph(List.of(new Text(List.of(BOLD), "bold", Map.of()), new Text(List.of(), " text", Map.of())), Map.of("table-cell-style", "a")),
                                new Paragraph(List.of(new Text(List.of(), "strong ", Map.of()), new Code("code", Map.of(), true, List.of())), Map.of("BOLD", "")),
                                new Text(List.of(EMPHASIS), "emphasis", Map.of())),
                        List.of(
                                new Text(List.of(), "Row header", Map.of("role", "header")),
                                new Text(List.of(), "plain", Map.of()),
                                new Text(List.of(BOLD), "default", Map.of()))
                ), Map.of("cols", "3*"), List.of(new Table.ColumnSpec(3, null, null, 1, null)))),
                body.children());
    }

    @Test
    void tableCellSpecifierAlignmentSpanAndFactor() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                [cols="3*"]
                |===
                2+^.>|spans two >|right
                3*|same
                |===
                """.split("\n"))), null);
        assertEquals(
                List.of(new Table(List.of(
                        List.of(
                                new Text(List.of(), "spans two", Map.of("colspan", "2", "halign", "center", "valign", "bottom")),
                                new Text(List.of(), "right", Map.of("halign", "right"))),
                        List.of(
                                new Text(List.of(), "same", Map.of()),
                                new Text(List.of(), "same", Map.of()),
                                new Text(List.of(), "same", Map.of()))
                ), Map.of("cols", "3*"), List.of(new Table.ColumnSpec(3, null, null, 1, null)))),
                body.children());
    }

    @Test
    void parseColumnSpecs() { // asciidoctor's ColumnSpecRx: [multiplier*][<^>][.<^>][width][style], a record which is not one is dropped
        final var parser = new Parser();
        assertEquals(List.of(new Table.ColumnSpec(3, null, null, 1, null)), new TableParser(new TextScanner()).columns("3")); // as 3*
        assertEquals(List.of(new Table.ColumnSpec(1, null, null, 3, null)), new TableParser(new TextScanner()).columns("03"));
        assertEquals(List.of(), new TableParser(new TextScanner()).columns(""));
        assertEquals(List.of(), new TableParser(new TextScanner()).columns("0"));
        assertEquals(List.of(DEFAULT_COLUMN), new TableParser(new TextScanner()).columns("0*1,1")); // asciidoctor: no column for 0*1
        assertEquals(List.of(new Table.ColumnSpec(1, "center", null, 1, null), DEFAULT_COLUMN), new TableParser(new TextScanner()).columns("^.,1")); // the vertical marker after the dot is optional in asciidoctor
        assertEquals(List.of(new Table.ColumnSpec(1, "center", null, 10, null), new Table.ColumnSpec(1, null, null, 90, null)), new TableParser(new TextScanner()).columns("^.10,90"));
        assertEquals(List.of(DEFAULT_COLUMN, new Table.ColumnSpec(1, null, null, 2, null)), new TableParser(new TextScanner()).columns("1;2"));
        assertEquals(List.of(new Table.ColumnSpec(2, null, null, 1, null), DEFAULT_COLUMN), new TableParser(new TextScanner()).columns("2*;1"));
        assertEquals(
                List.of(new Table.ColumnSpec(1, null, "middle", 10, null), new Table.ColumnSpec(1, null, null, 90, null)),
                new TableParser(new TextScanner()).columns(".^10,90"));
        assertEquals(
                List.of(
                        new Table.ColumnSpec(2, "center", "middle", 10, "a"),
                        new Table.ColumnSpec(1, null, null, Table.ColumnSpec.AUTOWIDTH, null),
                        new Table.ColumnSpec(1, null, null, 15, null),
                        new Table.ColumnSpec(1, "right", "top", 1, null), // v is a letter, not a style of asciidoctor 2
                        DEFAULT_COLUMN),
                new TableParser(new TextScanner()).columns("2*^.^10a, ~,15%,>.<v,foo,1^,"));
    }

    @Test
    void tableColumnOfACell() { // a multiplier covers as many columns, and the parser fills the cells by column count
        final var table = (Table) new Parser().parseBody(new Reader(List.of("""
                [cols="2*^.^10a,>90"]
                |===
                |a
                |b
                |c
                |d
                |===
                """.split("\n"))), null).children().get(0);
        assertEquals(List.of(new Table.ColumnSpec(2, "center", "middle", 10, "a"), new Table.ColumnSpec(1, "right", null, 90, null)), table.columns());
        assertEquals(table.columns().get(0), table.column(0));
        assertEquals(table.columns().get(0), table.column(1));
        assertEquals(table.columns().get(1), table.column(2));
        assertNull(table.column(3));
        assertEquals(2, table.elements().size(), "three columns, so the four cells make two rows");
        assertEquals(3, table.elements().get(0).size());
        assertEquals(1, table.elements().get(1).size());
        assertEquals(Map.of("cols", "2*^.^10a,>90"), table.options());

        final var legacy = new Table(table.elements(), table.options());
        assertEquals(List.of(), legacy.columns());
        assertNull(legacy.column(0));
        assertEquals(List.of(), new Table(table.elements(), table.options(), null).columns());
    }

    @Test
    void tableColumnSpecifierStyles() { // the style letter follows the alignment and the width of a column specifier
        final var body = new Parser().parseBody(new Reader(List.of("""
                [cols="^.^10m,90a"]
                |===

                |port |The *HTTP* port
                |===
                """.split("\n"))), null);
        assertEquals(
                List.of(new Table(List.of(
                        List.of(
                                new Code("port", Map.of(), true, List.of()),
                                new Paragraph(List.of(
                                        new Text(List.of(), "The ", Map.of()),
                                        new Text(List.of(BOLD), "HTTP", Map.of()),
                                        new Text(List.of(), " port", Map.of())), Map.of()))
                ), Map.of("noheader-option", "", "cols", "^.^10m,90a"), List.of(new Table.ColumnSpec(1, "center", "middle", 10, "m"), new Table.ColumnSpec(1, null, null, 90, "a")))),
                body.children());
    }

    @Test
    void tableCellSpecifierAfterABlank() { // in the middle of a line, a specifier follows a blank, so the word a before a pipe is one
        final var body = new Parser().parseBody(new Reader(List.of("""
                [cols="2*"]
                |===
                |data|x
                |this is a|*b*
                |x a\\|y |z
                |===
                """.split("\n"))), null);
        assertEquals(
                List.of(new Table(List.of(
                        List.of(new Text(List.of(), "data", Map.of()), new Text(List.of(), "x", Map.of())),
                        List.of(new Text(List.of(), "this is", Map.of()), new Text(List.of(BOLD), "b", Map.of("table-cell-style", "a"))),
                        List.of(new Text(List.of(), "x a|y", Map.of()), new Text(List.of(), "z", Map.of()))
                ), Map.of("cols", "2*"), List.of(new Table.ColumnSpec(2, null, null, 1, null)))),
                body.children());
    }

    @Test
    void tableRowsByColumnCount() { // the shape of the generated configuration and build item tables
        final var table = List.of("""
                [cols="2,1"]
                |===

                h|Property
                h|Type

                a|`quarkus.foo`

                [.description]
                --
                The description.
                --
                |boolean

                a|`quarkus.bar`
                [.description]
                --
                * one
                * two

                -- a|int
                |===
                """.split("\n"));
        assertEquals( // each paragraph of an a| cell stays a Paragraph, so the renderers write the property name as a paragraph
                List.of(new Table(List.of(
                        List.of(
                                new Text(List.of(), "Property", Map.of("role", "header")),
                                new Text(List.of(), "Type", Map.of("role", "header"))),
                        List.of(
                                new Paragraph(List.of(
                                        new Paragraph(List.of(new Code("quarkus.foo", Map.of(), true, List.of())), Map.of()),
                                        new OpenBlock(List.of(new Text(List.of(), "The description.", Map.of())), Map.of("role", "description"))), Map.of("table-cell-style", "a")),
                                new Text(List.of(), "boolean", Map.of())),
                        List.of(
                                new Paragraph(List.of(
                                        new Paragraph(List.of(new Code("quarkus.bar", Map.of(), true, List.of())), Map.of()),
                                        new OpenBlock(List.of(new UnOrderedList(List.of(
                                                new Text(List.of(), "one", Map.of()),
                                                new Text(List.of(), "two", Map.of())), Map.of())), Map.of("role", "description"))), Map.of("table-cell-style", "a")),
                                new Text(List.of(), "int", Map.of("table-cell-style", "a")))
                ), Map.of("cols", "2,1", "noheader-option", ""), List.of(new Table.ColumnSpec(1, null, null, 2, null), DEFAULT_COLUMN))),
                new Parser().parseBody(new Reader(table), null).children());
        assertEquals( // keep-paragraphs=false gives the model of the versions before it
                List.of(new Table(List.of(
                        List.of(
                                new Text(List.of(), "Property", Map.of("role", "header")),
                                new Text(List.of(), "Type", Map.of("role", "header"))),
                        List.of(
                                new Paragraph(List.of(
                                        new Code("quarkus.foo", Map.of(), true, List.of()),
                                        new OpenBlock(List.of(new Text(List.of(), "The description.", Map.of())), Map.of("role", "description"))), Map.of("table-cell-style", "a")),
                                new Text(List.of(), "boolean", Map.of())),
                        List.of(
                                new Paragraph(List.of(
                                        new Code("quarkus.bar", Map.of(), true, List.of()),
                                        new OpenBlock(List.of(new UnOrderedList(List.of(
                                                new Text(List.of(), "one", Map.of()),
                                                new Text(List.of(), "two", Map.of())), Map.of())), Map.of("role", "description"))), Map.of("table-cell-style", "a")),
                                new Text(List.of(), "int", Map.of("table-cell-style", "a")))
                ), Map.of("cols", "2,1", "noheader-option", ""), List.of(new Table.ColumnSpec(1, null, null, 2, null), DEFAULT_COLUMN))),
                new Parser(Map.of("keep-paragraphs", "false")).parseBody(new Reader(table), null).children());
    }

    @Test
    void tableRowspanTakesAPlaceInTheNextRow() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                [cols="3*"]
                |===
                .2+h|rows |x |y
                |z |w
                |===
                """.split("\n"))), null);
        assertEquals(
                List.of(new Table(List.of(
                        List.of(
                                new Text(List.of(), "rows", Map.of("role", "header", "rowspan", "2")),
                                new Text(List.of(), "x", Map.of()),
                                new Text(List.of(), "y", Map.of())),
                        List.of(new Text(List.of(), "z", Map.of()), new Text(List.of(), "w", Map.of()))
                ), Map.of("cols", "3*"), List.of(new Table.ColumnSpec(3, null, null, 1, null)))),
                body.children());
    }

    @Test
    void tableRowsInAConditional() { // as asciidoctor's preprocessor, the directive is read with the rows and the rows of the branch that holds stay (#190)
        final var table = """
                [cols="1,1"]
                |===
                |Database |Driver

                |postgresql
                |PgDriver

                ifndef::no-db2[]
                |db2
                |DB2Driver
                endif::no-db2[]
                |===
                """;
        final List<Element> header = List.of(new Text(List.of(), "Database", Map.of()), new Text(List.of(), "Driver", Map.of()));
        final List<Element> postgresql = List.of(new Text(List.of(), "postgresql", Map.of()), new Text(List.of(), "PgDriver", Map.of()));
        final List<Element> db2 = List.of(new Text(List.of(), "db2", Map.of()), new Text(List.of(), "DB2Driver", Map.of()));
        assertEquals( // the attribute of the parser hides the row
                List.of(new Table(List.of(header, postgresql), Map.of("cols", "1,1", "header-option", ""), List.of(DEFAULT_COLUMN, DEFAULT_COLUMN))),
                new Parser(Map.of("no-db2", "")).parseBody(new Reader(List.of(table.split("\n"))), null).children());
        assertEquals( // an attribute entry before the table hides the row
                List.of(new Table(List.of(header, postgresql), Map.of("cols", "1,1", "header-option", ""), List.of(DEFAULT_COLUMN, DEFAULT_COLUMN))),
                new Parser().parseBody(new Reader(List.of((":no-db2:\n\n" + table).split("\n"))), null).children());
        assertEquals( // the attribute is not set: the row stays, without the directive lines
                List.of(new Table(List.of(header, postgresql, db2), Map.of("cols", "1,1", "header-option", ""), List.of(DEFAULT_COLUMN, DEFAULT_COLUMN))),
                new Parser().parseBody(new Reader(List.of(table.split("\n"))), null).children());
    }

    @Test
    void tableRowsInAConditionalBranches() { // the inline form, nested directives, elsif, else and ifeval, as elsewhere in the document
        final var table = """
                |===
                |A |B

                ifdef::foo[|C |D]
                ifdef::foo[]
                |E |F
                ifdef::bar[]
                |G |H
                endif::[]
                elsif::baz[]
                |I |J
                else::[]
                |K |L
                endif::[]
                ifeval::[{v} > 1]
                |M |N
                endif::[]
                |===
                """;
        final List<Element> ab = List.of(new Text(List.of(), "A", Map.of()), new Text(List.of(), "B", Map.of()));
        assertEquals(
                List.of(new Table(List.of(
                        ab,
                        List.<Element>of(new Text(List.of(), "C", Map.of()), new Text(List.of(), "D", Map.of())),
                        List.<Element>of(new Text(List.of(), "E", Map.of()), new Text(List.of(), "F", Map.of())),
                        List.<Element>of(new Text(List.of(), "M", Map.of()), new Text(List.of(), "N", Map.of()))), Map.of("header-option", ""))),
                new Parser(Map.of("foo", "", "v", "2")).parseBody(new Reader(List.of(table.split("\n"))), null).children());
        assertEquals( // the nested block ends right where the branch ends: the elsif, else and endif lines are skipped
                List.of(new Table(List.of(
                        ab,
                        List.<Element>of(new Text(List.of(), "C", Map.of()), new Text(List.of(), "D", Map.of())),
                        List.<Element>of(new Text(List.of(), "E", Map.of()), new Text(List.of(), "F", Map.of())),
                        List.<Element>of(new Text(List.of(), "G", Map.of()), new Text(List.of(), "H", Map.of()))), Map.of("header-option", ""))),
                new Parser(Map.of("foo", "", "bar", "", "v", "1")).parseBody(new Reader(List.of(table.split("\n"))), null).children());
        assertEquals(
                List.of(new Table(List.of(
                        ab,
                        List.<Element>of(new Text(List.of(), "I", Map.of()), new Text(List.of(), "J", Map.of()))), Map.of("header-option", ""))),
                new Parser(Map.of("baz", "", "v", "1")).parseBody(new Reader(List.of(table.split("\n"))), null).children());
        assertEquals(
                List.of(new Table(List.of(
                        ab,
                        List.<Element>of(new Text(List.of(), "K", Map.of()), new Text(List.of(), "L", Map.of()))), Map.of("header-option", ""))),
                new Parser(Map.of("v", "1")).parseBody(new Reader(List.of(table.split("\n"))), null).children());
    }

    @Test
    void blankBracketsAreTheInlineForm() { // as asciidoctor, ifdef::a[ ] holds the content " ", it opens no block
        final var table = List.of("|===", "|x", "ifdef::a[ ]", "|y", "endif::[]", "|z", "|===");
        final List<List<Element>> xyz = List.of(
                List.of(new Text(List.of(), "x", Map.of())),
                List.of(new Text(List.of(), "y", Map.of())),
                List.of(new Text(List.of(), "z", Map.of())));
        final var warnings = new ArrayList<String>();
        assertEquals( // The row stays; the unmatched terminator is dropped with a diagnostic.
                List.of(new Table(xyz, Map.of())),
                new Parser(new Parser.Configuration().setWarning(warnings::add))
                        .parseBody(new Reader(table), null).children());
        assertEquals(List.of("Unmatched preprocessor directive: 'endif::[]'"), warnings);
        assertEquals( // with the attribute set, the content " " is a blank line of the table
                List.of(new Table(xyz, Map.of("header-option", ""))),
                new Parser(Map.of("a", "")).parseBody(new Reader(List.of("|===", "|x", "ifdef::a[ ]", "|y", "|z", "|===")), null).children());
    }

    @Test
    void malformedDirectivesInATableAreText() {
        final var warnings = new ArrayList<String>();
        final var parser = new Parser(new Parser.Configuration().setGlobalAttributes(Map.of("a", "")).setWarning(warnings::add));
        assertEquals( // Missing targets and unmatched terminators diagnose and drop without inventing macros.
                List.of(new Table(List.of(
                        List.<Element>of(new Text(List.of(), "x", Map.of())),
                        List.<Element>of(new Text(List.of(), "y", Map.of()))), Map.of())),
                parser.parseBody(new Reader(List.of("|===", "|x", "ifdef::[]", "|y", "endif::[]", "|===")), null).children());
        assertEquals(List.of(
                "Malformed preprocessor directive, missing target: 'ifdef::[]'",
                "Unmatched preprocessor directive: 'endif::[]'"), warnings);
        warnings.clear();
        assertEquals(
                List.of(new Table(List.of(
                        List.<Element>of(new Text(List.of(), "x\nifdef::a b[]", Map.of())),
                        List.<Element>of(new Text(List.of(), "y", Map.of()))), Map.of())),
                parser.parseBody(new Reader(List.of("|===", "|x", "ifdef::a b[]", "|y", "endif::[]", "|===")), null).children());
        assertEquals(List.of("Unmatched preprocessor directive: 'endif::[]'"), warnings);
    }

    @Test
    void tableHeaderDecidedAfterCommentsAndDirectives() { // as asciidoctor: no header when a blank line follows |===, the comments skipped and the directives evaluated
        final List<List<Element>> rows = List.of(
                List.of(new Text(List.of(), "a", Map.of()), new Text(List.of(), "b", Map.of())),
                List.of(new Text(List.of(), "c", Map.of()), new Text(List.of(), "d", Map.of())));
        assertEquals(
                List.of(new Table(rows, Map.of("noheader-option", ""))),
                new Parser().parseBody(new Reader(List.of("|===", "// c", "", "|a |b", "", "|c |d", "|===")), null).children());
        assertEquals( // the blank line inside the branch that does not hold does not count
                List.of(new Table(rows, Map.of("header-option", ""))),
                new Parser().parseBody(new Reader(List.of("|===", "ifdef::foo[]", "|x |y", "", "endif::[]", "|a |b", "", "|c |d", "|===")), null).children());
        assertEquals(
                List.of(new Table(rows, Map.of("noheader-option", ""))),
                new Parser().parseBody(new Reader(List.of("|===", "ifdef::foo[]", "|x |y", "endif::[]", "", "|a |b", "", "|c |d", "|===")), null).children());
    }

    @Test
    void tableCellLinesInAConditional() { // in a cell, the lines of the branch that holds join the cell text, as in a paragraph
        final var table = """
                [cols="1a,1"]
                |===
                |Before
                ifdef::foo[]
                shown
                endif::[]
                after
                |Second

                |Third
                |Fourth
                |===
                """;
        final var second = new Text(List.of(), "Second", Map.of());
        final List<Element> third = List.of(new Text(List.of(), "Third", Map.of()), new Text(List.of(), "Fourth", Map.of()));
        assertEquals(
                List.of(new Table(List.of(
                        List.<Element>of(new Text(List.of(), "Before\nshown\nafter", Map.of()), second),
                        third), Map.of("cols", "1a,1"), List.of(new Table.ColumnSpec(1, null, null, 1, "a"), DEFAULT_COLUMN))),
                new Parser(Map.of("foo", "")).parseBody(new Reader(List.of(table.split("\n"))), null).children());
        assertEquals(
                List.of(new Table(List.of(
                        List.<Element>of(new Text(List.of(), "Before\nafter", Map.of()), second),
                        third), Map.of("cols", "1a,1"), List.of(new Table.ColumnSpec(1, null, null, 1, "a"), DEFAULT_COLUMN))),
                new Parser().parseBody(new Reader(List.of(table.split("\n"))), null).children());
    }

    @Test
    void tableCellOptionsOnAList() { // no wrapper: the options of the cell go to the element of the cell, whatever it is
        final var body = new Parser().parseBody(new Reader(List.of("""
                [cols="2*"]
                |===
                2+a|
                * one
                * two
                |===
                """.split("\n"))), null);
        assertEquals(
                List.of(new Table(List.of(List.of(new UnOrderedList(List.of(
                        new Text(List.of(), "one", Map.of()),
                        new Text(List.of(), "two", Map.of())), Map.of("colspan", "2", "table-cell-style", "a")))), Map.of("cols", "2*"), List.of(new Table.ColumnSpec(2, null, null, 1, null)))),
                body.children());
    }

    @Test
    void pipeTableWithEscapedPipe() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        | Animal | Description |
                        |---|---|
                        | cat \\| dog | bark \\| meow |
                        | fish \\| turtle | chirp \\| hop |
                        """.split("\n"))),
                null);
        final var table = (Table) body.children().get(0);
        assertEquals(3, table.elements().size());
        assertEquals("cat | dog", ((Text) table.elements().get(1).get(0)).value());
        assertEquals("bark | meow", ((Text) table.elements().get(1).get(1)).value());
        assertEquals("fish | turtle", ((Text) table.elements().get(2).get(0)).value());
        assertEquals("chirp | hop", ((Text) table.elements().get(2).get(1)).value());
    }

    @Test
    void simpleQuote() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        > Somebody said it.
                        """.split("\n"))),
                null);
        assertEquals(
                List.of(new Quote(List.of(new Text(List.of(), "Somebody said it.", Map.of())), Map.of())),
                body.children());
    }

    @Test
    void simpleQuoteBlockWithCitetitle() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        [quote, Albert Einstein, Relativity]
                        ____
                        A man should look for what is, and not for what he thinks should be.
                        ____
                        """.split("\n"))),
                null);
        assertEquals(
                List.of(new Quote(List.of(
                        new Text(List.of(), "A man should look for what is, and not for what he thinks should be.", Map.of())
                ), Map.of("role", "quoteblock", "attribution", "Albert Einstein", "citetitle", "Relativity"))),
                body.children());
    }

    @Test
    void simpleQuoteBlock() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        [quote,Monty Python and the Holy Grail]
                        ____
                        Dennis: Come and see the violence inherent in the system. Help! Help! I'm being repressed!
                                                
                        King Arthur: Bloody peasant!
                                                
                        Dennis: Oh, what a giveaway! Did you hear that? Did you hear that, eh? That's what I'm on about! Did you see him repressing me? You saw him, Didn't you?
                        ____
                        """.split("\n"))),
                null);
        assertEquals(
                List.of(new Quote(List.of(
                        new Text(List.of(), "Dennis: Come and see the violence inherent in the system. Help! Help! I\u2019m being repressed!", Map.of()),
                        new Text(List.of(), "King Arthur: Bloody peasant!", Map.of()),
                        new Text(List.of(), "Dennis: Oh, what a giveaway! Did you hear that? Did you hear that, eh? That\u2019s what I\u2019m on about! Did you see him repressing me? You saw him, Didn\u2019t you?", Map.of())
                ), Map.of("role", "quoteblock", "attribution", "Monty Python and the Holy Grail"))),
                body.children());
    }

    @Test
    void quote() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        > > What's new?
                        >
                        > I've got Markdown in my AsciiDoc!
                        >
                        > > Like what?
                        >
                        > * Blockquotes
                        > * Headings
                        > * Fenced code blocks
                        >
                        > > Is there more?
                        >
                        > Yep. AsciiDoc and Markdown share a lot of common syntax already.
                        """.split("\n"))),
                null);
        assertEquals(
                List.of(new Quote(List.of(
                        new Quote(List.of(new Text(List.of(), "What\u2019s new?", Map.of())), Map.of()),
                        new Text(List.of(), "I\u2019ve got Markdown in my AsciiDoc!", Map.of()),
                        new Quote(List.of(new Text(List.of(), "Like what?", Map.of())), Map.of()),
                        new UnOrderedList(List.of(
                                new Text(List.of(), "Blockquotes", Map.of()),
                                new Text(List.of(), "Headings", Map.of()),
                                new Text(List.of(), "Fenced code blocks", Map.of())
                        ), Map.of()),
                        new Quote(List.of(new Text(List.of(), "Is there more?", Map.of())), Map.of()),
                        new Text(List.of(), "Yep. AsciiDoc and Markdown share a lot of common syntax already.", Map.of())),
                        Map.of())),
                body.children());
    }

    @Test
    void indentedQuoteLineIsLiteralInNativeProfileAndTextInBroadProfile() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final var indent : List.of(" ", "\t", "   ")) {
                final var body = assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                        new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parseBody(new Reader(List.of(
                                "intro", "", indent + "> mvn install", "", "after")), null));
                assertEquals(List.of(
                        new Text(List.of(), "intro", Map.of()),
                        profile == Parser.SyntaxProfile.ASCIIDOCTOR ? new Listing("> mvn install", Map.of()) :
                                new Text(List.of(), indent + "> mvn install", Map.of()),
                        new Text(List.of(), "after", Map.of())), body.children());
            }
        }
    }

    @Test
    void quoteLineAfterAControlCharacterIsText() { // as asciidoctor; it looped forever
        for (final var control : List.of("\u0001", "\u001c")) {
            final var body = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> new Parser().parseBody(new Reader(List.of(
                    control + "> q")), null));
            assertEquals(List.of(new Text(List.of(), control + "> q", Map.of())), body.children());
        }
    }

    @Test
    void indentedQuoteLineAfterABlockTitleOrABlockAttributeLineIsText() { // it looped forever
        final var titled = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> new Parser().parseBody(new Reader(List.of(
                ".Title", " > q")), null));
        assertEquals(List.of(new Text(List.of(), " > q", Map.of("title", "Title"))), titled.children());

        final var withRole = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> new Parser().parseBody(new Reader(List.of(
                "[role=x]", " > q")), null));
        assertEquals(List.of(new Text(List.of(), " > q", Map.of("role", "x"))), withRole.children());
    }

    @Test
    void indentedQuoteLineInAListItemIsText() { // it looped forever
        final var body = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> new Parser().parseBody(new Reader(List.of(
                "* item", "+", " > q", "", "after")), null));
        assertEquals(List.of(
                new UnOrderedList(List.of(new Paragraph(List.of(
                        new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                        new Paragraph(List.of(new Text(List.of(), " > q", Map.of())), Map.of())), Map.of())), Map.of()),
                new Text(List.of(), "after", Map.of())), body.children());
    }

    @Test
    void indentedQuoteLineInADelimitedBlockIsText() { // it looped forever
        final var quote = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> new Parser().parseBody(new Reader(List.of(
                "____", " > q", "____")), null));
        assertEquals(List.of(new Quote(List.of(new Text(List.of(), " > q", Map.of())), Map.of())), quote.children());

        final var open = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> new Parser().parseBody(new Reader(List.of(
                "--", " > q", "--")), null));
        assertEquals(List.of(new OpenBlock(List.of(new Text(List.of(), " > q", Map.of())), Map.of())), open.children());
    }

    @Test
    void indentedLineAfterAQuoteIsText() { // it looped forever; asciidoctor continues the quote up to the blank line
        final var body = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> new Parser().parseBody(new Reader(List.of(
                "> a", " > b")), null));
        assertEquals(List.of(
                new Quote(List.of(new Text(List.of(), "a", Map.of())), Map.of()),
                new Text(List.of(), " > b", Map.of())), body.children());
    }

    @Test
    void openBlock() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        [sidebar]
                        .Related information
                        --
                        This is aside value.
                                                
                        It is used to present information related to the main content.
                        --
                        """.split("\n"))),
                null);
        assertEquals(
                List.of(new OpenBlock(List.of(
                        new Text(List.of(), "This is aside value.", Map.of()),
                        new Text(List.of(), "It is used to present information related to the main content.", Map.of())
                ), Map.of("", "sidebar", "title", "Related information"))),
                body.children());
    }

    @Test
    void ifdef() { // as asciidoctor, the parser evaluates a body directive when it reads its line
        final var content = """
                ifdef::foo[]
                This is value.
                endif::[]
                """;
        assertEquals(List.of(), parseBodyWith(Map.of(), content));
        assertEquals(List.of(new Text(List.of(), "This is value.", Map.of())), parseBodyWith(Map.of("foo", ""), content));
    }

    @Test
    void inlineIfdef() { // ifdef::attr[content] has no endif::[], the lines after it are not part of the block
        final var content = "ifdef::foo[This is value.]\nAfter.";
        assertEquals(List.of(new Text(List.of(), "After.", Map.of())), parseBodyWith(Map.of(), content));
        assertEquals(List.of(new Text(List.of(), "This is value.\nAfter.", Map.of())), parseBodyWith(Map.of("foo", ""), content));
    }

    @Test
    void conditionalBlockInAParagraphHoldsInlineElements() { // the branch lines are lines of the enclosing paragraph
        final var content = """
                first line
                ifdef::foo[]
                You can use xref:other.adoc[other], such as W.
                endif::[]
                last line
                """;
        assertEquals(List.of(new Text(List.of(), "first line\nlast line", Map.of())), parseBodyWith(Map.of(), content));
        assertEquals(
                List.of(new Paragraph(List.of(
                        new Text(List.of(), "first line\nYou can use ", Map.of()),
                        new Macro("xref", "other.adoc", Map.of("", "other"), true),
                        new Text(List.of(), ", such as W.\nlast line", Map.of())), Map.of())),
                parseBodyWith(Map.of("foo", ""), content));
    }

    @Test
    void lineEndNextToAnInlineElement() { // asciidoctor joins the lines with a line feed, mergeTexts() only writes it between two plain texts
        final var body = new Parser().parseBody(new Reader(List.of("""
                first line
                second line *bold*
                third line
                `code` starts a line
                see link:https://example.com[the site]
                and more
                """.split("\n"))), null);
        assertEquals(
                List.of(new Paragraph(List.of(
                        new Text(List.of(), "first line\nsecond line ", Map.of()),
                        new Text(List.of(BOLD), "bold", Map.of()),
                        new Text(List.of(), "\nthird line\n", Map.of()),
                        new Code("code", Map.of(), true, List.of()),
                        new Text(List.of(), " starts a line\nsee ", Map.of()),
                        new Link("https://example.com", new Text(List.of(), "the site", Map.of("", "the site", "nowrap", "true")), Map.of("", "the site", "nowrap", "true")),
                        new Text(List.of(), "\nand more", Map.of())), Map.of())),
                body.children());
    }

    @Test
    void conditionalBlockHoldingABlockOrALineBreakTakesTheLineEnd() { // as asciidoctor, a block branch ends the paragraph before it
        // with bar set, the hard line break of "cond +" lands after "first line", a gap older than the read-time evaluation
        final var content = """
                first line
                ifdef::foo[]
                ----
                code block
                ----
                endif::[]
                ifdef::bar[]
                cond +
                endif::[]
                `code` after
                """;
        assertEquals(
                List.of(new Paragraph(List.of(
                        new Text(List.of(), "first line\n", Map.of()),
                        new Code("code", Map.of(), true, List.of()),
                        new Text(List.of(), " after", Map.of())), Map.of())),
                parseBodyWith(Map.of(), content));
        assertEquals(
                List.of(
                        new Text(List.of(), "first line", Map.of()),
                        new Code("code block\n", Map.of(), false, List.of()),
                        new Paragraph(List.of(
                                new Code("code", Map.of(), true, List.of()),
                                new Text(List.of(), " after", Map.of())), Map.of())),
                parseBodyWith(Map.of("foo", ""), content));
    }

    @Test
    void conditionalBlockOpeningAParagraphTakesTheLineEndAtTheEnd() { // nothing comes before it, so a branch that is not read leaves no space
        final var content = """
                ifdef::foo[]
                *conditional*
                endif::[]
                following line
                """;
        assertEquals(List.of(new Text(List.of(), "following line", Map.of())), parseBodyWith(Map.of(), content));
        assertEquals(
                List.of(new Paragraph(List.of(
                        new Text(List.of(BOLD), "conditional", Map.of()),
                        new Text(List.of(), "\nfollowing line", Map.of())), Map.of())),
                parseBodyWith(Map.of("foo", ""), content));
    }

    @Test
    void conditionalBlocksOpeningAParagraphTakeTheLineEndAtTheEnd() { // only conditional blocks before it, so each one may be skipped
        final var content = """
                ifndef::foo[]
                A
                endif::[]
                ifdef::foo[]
                B
                endif::[]
                c
                """;
        assertEquals(List.of(new Text(List.of(), "A\nc", Map.of())), parseBodyWith(Map.of(), content));
        assertEquals(List.of(new Text(List.of(), "B\nc", Map.of())), parseBodyWith(Map.of("foo", ""), content));
    }

    @Test
    void conditionalBlockAloneKeepsItsParagraph() { // the branch is the paragraph, so its line of several inline elements stays one
        final var content = """
                ifdef::foo[]
                You can use xref:other.adoc[other], such as W.
                endif::[]
                """;
        assertEquals(List.of(), parseBodyWith(Map.of(), content));
        assertEquals(
                List.of(new Paragraph(List.of(
                        new Text(List.of(), "You can use ", Map.of()),
                        new Macro("xref", "other.adoc", Map.of("", "other"), true),
                        new Text(List.of(), ", such as W.", Map.of())), Map.of())),
                parseBodyWith(Map.of("foo", ""), content));
    }

    @Test
    void conditionalBlockParagraphInAnAdmonitionKeepsItsParagraph() { // a paragraph of a group is a block, not a line of another paragraph
        final var content = """
                [NOTE]
                ====
                First paragraph.

                ifdef::foo[]
                You can use xref:other.adoc[other], such as W.
                endif::[]
                ====
                """;
        assertEquals(
                List.of(new Admonition(Admonition.Level.NOTE, new Paragraph(List.of(new Text(List.of(), "First paragraph.", Map.of())), Map.of()), Map.of())),
                parseBodyWith(Map.of(), content));
        assertEquals(
                List.of(new Admonition(Admonition.Level.NOTE, new Paragraph(List.of(
                        new Paragraph(List.of(new Text(List.of(), "First paragraph.", Map.of())), Map.of()),
                        new Paragraph(List.of(
                                new Text(List.of(), "You can use ", Map.of()),
                                new Macro("xref", "other.adoc", Map.of("", "other"), true),
                                new Text(List.of(), ", such as W.", Map.of())), Map.of())), Map.of()), Map.of())),
                parseBodyWith(Map.of("foo", ""), content));
    }

    @Test
    void ifndef() {
        final var content = """
                ifndef::foo[]
                This is value.
                endif::[]
                """;
        assertEquals(List.of(new Text(List.of(), "This is value.", Map.of())), parseBodyWith(Map.of(), content));
        assertEquals(List.of(), parseBodyWith(Map.of("foo", ""), content));
    }

    @Test
    void namedEndifAfterText() { // the named endif did not close the block, so the next sections were part of it
        final var content = """
                TLS Registry also provides automatic certificate reloading
                ifndef::no-lets-encrypt[]
                , integration with Let's Encrypt (ACME)
                endif::no-lets-encrypt[]
                and compatibility with various keystore formats.

                == Using the TLS registry

                Content.
                """;
        final var section = new Section(2, new Text(List.of(), "Using the TLS registry", Map.of()), List.of(new Text(List.of(), "Content.", Map.of())), Map.of());
        assertEquals(
                List.of(
                        new Text(List.of(), "TLS Registry also provides automatic certificate reloading\n, integration with Let\u2019s Encrypt (ACME)\nand compatibility with various keystore formats.", Map.of()),
                        section),
                parseBodyWith(Map.of(), content));
        assertEquals(
                List.of(
                        new Text(List.of(), "TLS Registry also provides automatic certificate reloading\nand compatibility with various keystore formats.", Map.of()),
                        section),
                parseBodyWith(Map.of("no-lets-encrypt", ""), content));
    }

    @Test
    void namedEndifAfterABlock() { // the section after the block was hidden with the block
        final var content = """
                ifdef::with-code[]
                [source,java]
                ----
                run();
                ----
                endif::with-code[]

                == Next section
                """;
        final var section = new Section(2, new Text(List.of(), "Next section", Map.of()), List.of(), Map.of());
        assertEquals(List.of(section), parseBodyWith(Map.of(), content));
        assertEquals(
                List.of(new Code("run();\n", Map.of("language", "java"), false, List.of()), section),
                parseBodyWith(Map.of("with-code", ""), content));
    }

    @Test
    void namedEndifIgnoresTheCase() { // as asciidoctor
        final var content = "ifdef::Flag[]\nContent.\nendif::flag[]\n\nAfter.";
        assertEquals(List.of(new Text(List.of(), "After.", Map.of())), parseBodyWith(Map.of(), content));
        assertEquals(
                List.of(new Text(List.of(), "Content.", Map.of()), new Text(List.of(), "After.", Map.of())),
                parseBodyWith(Map.of("Flag", ""), content));
    }

    @Test
    void mismatchedNamedEndifFails() { // asciidoctor logs an error and keeps the block open
        final var reader = new Reader(List.of("""
                ifdef::first[]
                ifdef::second[]
                Content.
                endif::first[]
                endif::second[]
                """.split("\n")));
        final var error = assertThrows(IllegalArgumentException.class, () -> new Parser().parseBody(reader, null));
        assertEquals("Mismatched preprocessor directive: 'endif::first[]', expected 'endif::second[]'", error.getMessage());
    }

    @Test
    void textAfterEndifFails() { // asciidoctor logs an error and keeps the block open
        final var reader = new Reader(List.of("""
                ifdef::env-github1[]
                ifdef::env-github2[]
                Content.
                endif::env-github2[] endif::env-github1[]
                """.split("\n")));
        final var error = assertThrows(IllegalArgumentException.class, () -> new Parser().parseBody(reader, null));
        assertEquals("Malformed preprocessor directive, text not permitted: 'endif::env-github2[] endif::env-github1[]'", error.getMessage());
    }

    @Test
    void ifevalInsideAConditionalBlock() { // as asciidoctor, endif::[] closes an ifeval block, which has no name
        final var content = """
                ifdef::flag[]
                ifeval::[1 == 1]
                Level one.
                endif::[]
                endif::flag[]

                After.
                """;
        assertEquals(List.of(new Text(List.of(), "After.", Map.of())), parseBodyWith(Map.of(), content));
        assertEquals(
                List.of(new Text(List.of(), "Level one.", Map.of()), new Text(List.of(), "After.", Map.of())),
                parseBodyWith(Map.of("flag", ""), content));

        final var reader = new Reader(List.of("ifdef::flag[]", "ifeval::[1 == 1]", "Level one.", "endif::flag[]", "endif::flag[]"));
        final var error = assertThrows(IllegalArgumentException.class, () -> new Parser().parseBody(reader, null));
        assertEquals("Mismatched preprocessor directive: 'endif::flag[]', expected 'endif::[]'", error.getMessage());
    }

    @Test
    void ifevalWithTextAfterItsBracketsDoesNotOpenABlock() { // as asciidoctor, a directive is a whole line, so the ifdef block ends at its endif
        // with flag set, the line itself becomes a conditional block holding "After." where asciidoctor keeps it as text,
        // a gap older than the read-time evaluation
        assertEquals(
                List.of(new Text(List.of(), "After.", Map.of())),
                parseBodyWith(Map.of(), """
                        ifdef::flag[]
                        ifeval::[1 == 1] is text
                        endif::flag[]

                        After.
                        """));
    }

    @Test
    void inlineIfdefInsideAConditionalBlock() { // ifdef::attr[content] has no endif, counting it as a block made the first block hold the second one
        final var content = """
                ifndef::devtools-no-maven[]
                ifdef::devtools-wrapped[+]
                [source,bash]
                ----
                ./mvnw install
                ----
                endif::[]
                ifndef::devtools-no-gradle[]
                [source,bash]
                ----
                ./gradlew build
                ----
                endif::[]
                """;
        final var maven = new Code("./mvnw install\n", Map.of("language", "bash"), false, List.of());
        final var gradle = new Code("./gradlew build\n", Map.of("language", "bash"), false, List.of());
        assertEquals(List.of(maven, gradle), parseBodyWith(Map.of(), content));
        assertEquals(List.of(new Text(List.of(), "+", Map.of()), maven, gradle), parseBodyWith(Map.of("devtools-wrapped", ""), content));
        assertEquals(List.of(), parseBodyWith(Map.of("devtools-no-maven", "", "devtools-wrapped", "", "devtools-no-gradle", ""), content));
    }

    @Test
    void conditionalLineBetweenListItems() { // as asciidoctor, the list goes on over the directives and the item follows the attribute
        final var content = """
                * first
                ifdef::foo[]
                * second
                endif::[]
                * third
                """;
        assertEquals(
                List.of(new UnOrderedList(List.of(new Text(List.of(), "first", Map.of()), new Text(List.of(), "third", Map.of())), Map.of())),
                parseBodyWith(Map.of(), content));
        assertEquals(
                List.of(new UnOrderedList(List.of(
                        new Text(List.of(), "first", Map.of()),
                        new Text(List.of(), "second", Map.of()),
                        new Text(List.of(), "third", Map.of())), Map.of())),
                parseBodyWith(Map.of("foo", ""), content));
    }

    @Test
    void listAndAdmonitionInAConditionalBlock() { // as asciidoctor, a branch is read as any other part of the body
        final var content = """
                ifdef::foo[]
                * one
                * two

                NOTE: a note.
                endif::[]

                After.
                """;
        final var after = new Text(List.of(), "After.", Map.of());
        assertEquals(List.of(after), parseBodyWith(Map.of(), content));
        assertEquals(
                List.of(
                        new UnOrderedList(List.of(new Text(List.of(), "one", Map.of()), new Text(List.of(), "two", Map.of())), Map.of()),
                        new Admonition(NOTE, new Text(List.of(), "a note.", Map.of()), Map.of("content-model", "simple")),
                        after),
                parseBodyWith(Map.of("foo", ""), content));
    }

    @Test
    void conditionalLinesInADescription() { // the directive lines were read as terms, #189
        final var content = """
                term::
                first line
                ifdef::foo[]
                conditional line
                endif::[]
                last line.
                """;
        final var term = new Text(List.of(), "term", Map.of());
        assertEquals(
                List.of(new DescriptionList(Map.of(term, new Text(List.of(), "first line\nlast line.", Map.of())), Map.of())),
                parseBodyWith(Map.of(), content));
        assertEquals(
                List.of(new DescriptionList(Map.of(term, new Text(List.of(), "first line\nconditional line\nlast line.", Map.of())), Map.of())),
                parseBodyWith(Map.of("foo", ""), content));
    }

    @Test
    void attributeEntryOfTheBodyBeforeAConditional() { // as asciidoctor, the entry is known when the directive is read
        assertEquals(
                List.of(new Text(List.of(), "shown", Map.of())),
                parseBodyWith(Map.of(), """
                        :foo:

                        ifdef::foo[]
                        shown
                        endif::[]
                        """));
    }

    @Test
    void ifevalOfTheBodyTestsAnEntryOfTheBody() { // the entries kept before the directive are applied to the attributes its condition reads, before the parser ones
        final var content = """
                :v: 2

                ifeval::[{v} > 1]
                big
                endif::[]
                ifeval::[{v} < 1]
                small
                endif::[]
                """;
        final var big = List.<Element>of(new Text(List.of(), "big", Map.of()));
        assertEquals(big, parseBodyWith(Map.of(), content));
        assertEquals(big, parseBodyWith(Map.of("v", "0"), content)); // the entry of the body wins over the parser attribute
        assertEquals( // without the entry, the parser attribute is read
                List.of(new Text(List.of(), "small", Map.of())),
                parseBodyWith(Map.of("v", "0"), content.substring(content.indexOf("ifeval"))));
    }

    @Test
    void ifevalOperatorWithOrWithoutBlanks() { // a condition earlier versions read keeps their split; else the first operator splits it, as in asciidoctor
        final var content = """
                = Release notes
                :version: 2
                :name: a b
                :pair: a=b
                ifeval::[{version}>1]
                :page-layout: post
                endif::[]

                ifeval::["{name}" == "a b"]
                A quoted operand holds a blank.
                endif::[]

                ifeval::[{version}>=2]
                A two-character operator.
                endif::[]

                ifeval::[{version}<=1]
                A false condition.
                endif::[]

                ifeval::[{version} !=3]
                A blank on one side.
                endif::[]

                ifeval::["{pair}"=="a=b"]
                A single equals sign in an operand.
                endif::[]

                ifeval::["a<b" == "a<b"]
                An operand holds an operator.
                endif::[]
                """;
        final var document = new Parser().parse(content, new Parser.ParserContext(null));
        assertEquals(Map.of("version", "2", "name", "a b", "pair", "a=b", "page-layout", "post", "authorcount", "0"), document.header().attributes());
        assertEquals(
                List.of(
                        new Text(List.of(), "A quoted operand holds a blank.", Map.of()),
                        new Text(List.of(), "A two-character operator.", Map.of()),
                        new Text(List.of(), "A blank on one side.", Map.of()),
                        new Text(List.of(), "A single equals sign in an operand.", Map.of()),
                        new Text(List.of(), "An operand holds an operator.", Map.of())),
                document.body().children());
    }

    @Test
    void ifevalOperatorWithoutBlanksInsideStructures() { // the same rule for a directive between list items and between table rows
        final var content = """
                * one
                ifeval::[{v}>1]
                * two
                endif::[]

                |===
                |A
                ifeval::["{v}"=="2"]
                |B
                endif::[]
                |===
                """;
        final var one = new Text(List.of(), "one", Map.of());
        final List<Element> a = List.of(new Text(List.of(), "A", Map.of()));
        assertEquals(
                List.of(
                        new UnOrderedList(List.of(one, new Text(List.of(), "two", Map.of())), Map.of()),
                        new Table(List.of(a, List.<Element>of(new Text(List.of(), "B", Map.of()))), Map.of())),
                new Parser(Map.of("v", "2")).parseBody(new Reader(List.of(content.split("\n"))), null).children());
        assertEquals(
                List.of(new UnOrderedList(List.of(one), Map.of()), new Table(List.of(a), Map.of())),
                new Parser(Map.of("v", "1")).parseBody(new Reader(List.of(content.split("\n"))), null).children());
    }

    @Test
    void ifevalWithoutOperatorOrRightOperandFails() { // the library has no logger, so a condition it cannot read fails
        for (final var condition : List.of("{version}", "{version} = 1", "{version} ==")) {
            final var error = assertThrows(IllegalStateException.class, () -> new Parser().parse(
                    "= T\n:version: 2\n\nifeval::[" + condition + "]\ntext\nendif::[]\n", new Parser.ParserContext(null)), condition);
            assertEquals("Unknown expression: '" + condition + "'", error.getCause().getMessage(), condition);
        }
    }

    @Test
    void conditionalComponentCanChangeARuleWithoutAParserFactoryHook() {
        final var scanner = new TextScanner();
        final var component = new ConditionalParser(scanner, new ParserSibling(Map.of(), scanner), Map.of(), message -> { }) {
            @Override
            protected String ifevalCondition(final String target, final String enclosed) {
                return "always".equals(enclosed) ? "1 == 1" : super.ifevalCondition(target, enclosed);
            }
        };
        final var reader = new Reader(List.of("ifeval::[always]", ":kept:", "endif::[]", "", "ifeval::[always]", "kept", "endif::[]", "ifeval::[1 == 2]", "dropped", "endif::[]"));
        component.evaluate(reader, Integer.MAX_VALUE, new HashMap<>());
        final var document = new Parser().parse("= T\n" + String.join("\n", reader.getNextLines()), new Parser.ParserContext(null));
        assertEquals(Map.of("kept", "", "authorcount", "0"), document.header().attributes());
        assertEquals(List.of(new Text(List.of(), "kept", Map.of())), document.body().children());
        final var error = assertThrows(IllegalStateException.class, () -> new Parser().parse("= T\n\nifeval::[always]\nkept\nendif::[]", new Parser.ParserContext(null)));
        assertEquals("Unknown expression: 'always'", error.getCause().getMessage());
    }

    @Test
    void listEndingInsideABranch() { // the list reader gives back the line it does not take, the section of the branch is read after it
        final var content = """
                * a
                ifdef::foo[]

                == Section
                endif::[]

                After.
                """;
        final var list = new UnOrderedList(List.of(new Text(List.of(), "a", Map.of())), Map.of());
        final var after = new Text(List.of(), "After.", Map.of());
        assertEquals(List.of(list, after), parseBodyWith(Map.of(), content));
        assertEquals(
                List.of(list, new Section(2, new Text(List.of(), "Section", Map.of()), List.of(after), Map.of())),
                parseBodyWith(Map.of("foo", ""), content));
    }

    @Test
    void escapedDirectiveOfTheBodyIsText() { // as asciidoctor, the line is shown without its backslash and evaluates nothing
        final var content = """
                \\ifdef::foo[]
                text
                \\endif::[]
                """;
        final var text = List.<Element>of(new Text(List.of(), "ifdef::foo[]\ntext\nendif::[]", Map.of()));
        assertEquals(text, parseBodyWith(Map.of(), content));
        assertEquals(text, parseBodyWith(Map.of("foo", ""), content));
    }

    @Test
    void rewindOverSeveralBlocks() { // the pipe table check reads two lines ahead and gives both back, over two blocks or out of a nested one
        assertEquals(
                List.of(new Text(List.of(), "|a\ntext", Map.of())),
                parseBodyWith(Map.of(), """
                        |a
                        ifdef::foo[]
                        h
                        endif::[]
                        ifdef::bar[]
                        h2
                        endif::[]
                        text
                        """));
        assertEquals(
                parseBodyWith(Map.of(), "|a\n|---|\n|b"),
                parseBodyWith(Map.of("foo", ""), """
                        |a
                        ifdef::foo[]
                        ifdef::foo[]
                        |---|
                        endif::[]
                        endif::[]
                        |b
                        """));
    }

    @Test
    void attributeLineBeforeAConditionalSection() { // as asciidoctor, the attribute line goes to the first block read after it
        final var content = """
                == A
                [#custom-id]
                ifdef::foo[]
                == B
                endif::[]

                text
                """;
        final var a = new Text(List.of(), "A", Map.of());
        assertEquals(
                List.of(new Section(2, a, List.of(new Text(List.of(), "text", Map.of("id", "custom-id"))), Map.of())),
                parseBodyWith(Map.of(), content));
        assertEquals(
                List.of(
                        new Section(2, a, List.of(), Map.of()),
                        new Section(2, new Text(List.of(), "B", Map.of()), List.of(new Text(List.of(), "text", Map.of())), Map.of("id", "custom-id"))),
                parseBodyWith(Map.of("foo", ""), content));
    }

    @Test
    void sourceSpanBeforeABlockThatDoesNotHold() { // the element ends at its own last line, the dropped lines are not part of it
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        new Parser().parseBody("""
                para
                ifdef::bar[]
                hidden
                endif::[]

                next
                """, new Parser.ParserContext(null, spans::put));
        assertSpan(spans, "para", 1, 1);
        assertSpan(spans, "next", 6, 6);
    }

    @Test
    void directiveInACommentBlockIsNotEvaluated() { // as asciidoctor, the lines of a comment block are not read for directives
        final var warnings = new ArrayList<String>();
        final var body = new Parser(new Parser.Configuration().setWarning(warnings::add)).parseBody(new Reader(List.of("""
                ////
                ifdef::foo[]
                old
                ////

                Visible paragraph.
                """.split("\n"))), null);
        assertEquals(List.of(new Text(List.of(), "Visible paragraph.", Map.of())), body.children());
        assertEquals(List.of(), warnings);
    }

    @Test
    void headerIncludeAfterTheAuthorLineTestsTheAttributesBeforeIt(@TempDir final Path work) throws IOException {
        Files.writeString(work.resolve("inc-a.adoc"), "ifdef::foo[]\n:bar: set\nendif::[]\n");
        final var context = new Parser.ParserContext(ContentResolver.of(work));
        assertEquals("set", new Parser().parse("= T\n:foo: yes\nJane Doe\ninclude::inc-a.adoc[]\n\nbar is {bar}.\n", context)
                .header().attributes().get("bar"));
        assertNull(new Parser().parse("= T\nJane Doe\ninclude::inc-a.adoc[]\n\nbar is {bar}.\n", context)
                .header().attributes().get("bar"));
    }

    @Test
    void blockDirectiveInsideALineOfAHeldBranchKeepsTheLinesAfterIt() {
        assertEquals(
                List.of(
                        new Text(List.of(), "text ifdef::foo[]", Map.of()),
                        new Text(List.of(), "After.", Map.of())),
                parseBodyWith(Map.of("flag", ""), "ifdef::flag[]\ntext ifdef::foo[]\nendif::flag[]\n\nAfter."));
        assertEquals( // A mid-line spelling is text, and the complete unmatched endif is consumed.
                List.of(
                        new Text(List.of(), "text ifdef::foo[]\nhidden", Map.of()),
                        new Text(List.of(), "After.", Map.of())),
                parseBodyWith(Map.of(), "text ifdef::foo[]\nhidden\nendif::[]\n\nAfter."));
        assertEquals( // No directive was opened, so all physical text remains ordinary paragraph content.
                List.of(
                        new Text(List.of(), "text ifdef::foo[]\nhidden", Map.of()),
                        new Text(List.of(), "After.", Map.of())),
                parseBodyWith(Map.of(), "text ifdef::foo[]\nhidden\n\nAfter."));
    }

    @Test
    void bodyIncludeTestsAnEntryOfTheBodyBeforeIt(@TempDir final Path work) throws IOException {
        Files.writeString(work.resolve("inc.adoc"), "ifdef::wrapped[]\nwrapped\nendif::[]\nifndef::wrapped[]\nplain\nendif::[]\n");
        final var context = new Parser.ParserContext(ContentResolver.of(work));
        assertEquals(List.of(new Text(List.of(), "wrapped", Map.of())),
                new Parser().parse("= T\n\n:wrapped:\n\ninclude::inc.adoc[]\n", context).body().children());
        assertEquals(List.of(new Text(List.of(), "plain", Map.of())),
                new Parser().parse("= T\n\ninclude::inc.adoc[]\n", context).body().children());
    }

    @Test
    void verbatimDelimiterWithACarriageReturnOrAUnicodeSpace() { // without what trim() or strip() removes; other lines keep their \r, as on master
        assertEquals(List.of(new Code("code\r\n", Map.of(), false, List.of()), new Text(List.of(), "after\r", Map.of())),
                new Parser().parseBody(new Reader(List.of("----\r", "code\r", "----\r", "\r", "after\r")), null).children());
        final var expected = List.of(new Code("code\n", Map.of(), false, List.of()), new Text(List.of(), "after", Map.of()));
        assertEquals(expected, new Parser().parseBody(new Reader(List.of("----", "code", "----　", "", "after")), null).children());
        assertEquals(expected, new Parser().parseBody(new Reader(List.of("----　", "code", "----", "", "after")), null).children());
    }

    @Test
    void listingDelimitedByFiveDashes() { // as asciidoctor, a ---- line is content of a ----- listing, not its end
        final var body = new Parser().parseBody(new Reader(List.of("""
                [source,asciidoc]
                -----
                == Inner title
                ----
                nested
                ----
                -----

                after
                """.split("\n"))), null);
        assertEquals(List.of(
                new Code("== Inner title\n----\nnested\n----\n", Map.of("language", "asciidoc"), false, List.of()),
                new Text(List.of(), "after", Map.of())), body.children());
    }

    @Test
    void verbatimDelimiterClosesOnTheSameLine() { // as asciidoctor, four dashes or more open a listing and only the same run closes it
        assertEquals(List.of(new Code("five\n------\nsix inside\n", Map.of(), false, List.of()), new Text(List.of(), "after", Map.of())),
                new Parser().parseBody(new Reader(List.of("-----", "five", "------", "six inside", "-----", "", "after")), null).children());
        assertEquals(List.of(new Code("six\n", Map.of(), false, List.of())),
                new Parser().parseBody(new Reader(List.of("------", "six", "------")), null).children());
        assertEquals(List.of(new Code("a\n-----\nb\n", Map.of("language", "java"), false, List.of())),
                new Parser().parseBody(new Reader(List.of("[source,java]", "----", "a", "-----", "b", "----")), null).children());
        assertEquals(List.of(new Code("first\n", Map.of(), false, List.of()), new Code("second\n", Map.of(), false, List.of())),
                new Parser().parseBody(new Reader(List.of("-----", "first", "-----", "-----", "second", "-----")), null).children());
        assertEquals(List.of(new Code("blanks\n", Map.of(), false, List.of())), // what trim() or strip() removes is ignored, as for four dashes
                new Parser().parseBody(new Reader(List.of("-----   ", "blanks", "-----\u3000")), null).children());
        // no later ----- closes it, so it stays a thematic break, as horizontalRuleLonger() and CommonMark; asciidoctor
        // would read a listing up to the end, as the parser still does for an unclosed ----
        assertEquals(List.of(new HorizontalRule(Map.of()), new Text(List.of(), "unclosed", Map.of()), new Code("more\n", Map.of(), false, List.of())),
                new Parser().parseBody(new Reader(List.of("-----", "unclosed", "", "----", "more")), null).children());
    }

    @Test
    void literalAndPassthroughBlocksDelimitedByFiveCharacters() { // the same rule as a listing, through the same delimiter method
        assertEquals(List.of(new Listing("lit\n....\nstill lit", Map.of())),
                new Parser().parseBody(new Reader(List.of(".....", "lit", "....", "still lit", ".....")), null).children());
        assertEquals(List.of(new PassthroughBlock("<b>x</b>\n++++", Map.of())),
                new Parser().parseBody(new Reader(List.of("+++++", "<b>x</b>", "++++", "+++++")), null).children());
    }

    @Test
    void listingDelimitedByFiveDashesInsideOtherBlocks() { // in a list item, an a| cell and an example block, as asciidoctor
        assertEquals(List.of(new UnOrderedList(List.of(
                        new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                new Code("code\n", Map.of(), false, List.of())), Map.of()),
                        new Text(List.of(), "next", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("* item", "+", "-----", "code", "-----", "* next")), null).children());
        final var table = (Table) new Parser().parseBody(new Reader(List.of(
                "[cols=\"1\"]", "|===", "a|", "-----", "----", "cell", "----", "-----", "|===")), null).children().get(0);
        assertEquals(List.of(List.of(new Code("----\ncell\n----\n", Map.of("table-cell-style", "a"), false, List.of()))), table.elements());
        assertEquals(List.of(new OpenBlock(List.of(new Code("xattr -r\n", Map.of("language", "bash"), false, List.of())), Map.of("", "example"))),
                new Parser().parseBody(new Reader(List.of("====", "[source,bash]", "-----", "xattr -r", "-----", "====")), null).children());
    }

    @Test
    void delimiterLongerThanFourOpensNothingForTheConditionalPass() { // the pass cannot see where a block ends, so :bar: x counts, as on master
        final var body = new Parser().parse("""
                = T

                ====
                in

                -----
                ====

                :bar: x

                ifdef::bar[]
                shown
                endif::[]

                value {bar}

                -----
                """, new Parser.ParserContext(null)).body();
        assertEquals(List.of(
                new OpenBlock(List.of(new Text(List.of(), "in", Map.of()), new HorizontalRule(Map.of())), Map.of("", "example")),
                new Text(List.of(), "shown", Map.of()),
                new Text(List.of(), "value x", Map.of()),
                new HorizontalRule(Map.of())), body.children());
    }

    @Test
    void longerDelimitersInAListItemContinuation() { // the item waits for the same line over a blank line, as for ++++
        final var item = new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of());
        final var next = new Text(List.of(), "next", Map.of());
        assertEquals(List.of(new UnOrderedList(List.of(
                        new Paragraph(List.of(item, new PassthroughBlock("<b>a</b>\n\n<b>b</b>", Map.of())), Map.of()), next), Map.of())),
                new Parser().parseBody(new Reader(List.of("* item", "+", "+++++", "<b>a</b>", "", "<b>b</b>", "+++++", "* next")), null).children());
        // the same check now knows a .... block, which master ended at its blank line
        assertEquals(List.of(new UnOrderedList(List.of(
                        new Paragraph(List.of(item, new Listing("lit a\n\nlit b", Map.of())), Map.of()), next), Map.of())),
                new Parser().parseBody(new Reader(List.of("* item", "+", "....", "lit a", "", "lit b", "....", "* next")), null).children());
    }

    @Test
    void listItemBlockEndsAtItsOwnDelimiter() { // as asciidoctor, the lines of an attached block go on to its delimiter, other delimiters are content
        final var item = new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of());
        final var after = new Text(List.of(), "after", Map.of());
        assertEquals(List.of(new UnOrderedList(List.of(new Paragraph(List.of(item, new Code("----\nx\n----\n", Map.of(), false, List.of())), Map.of())), Map.of()), after),
                new Parser().parseBody(new Reader(List.of("* item", "+", "-----", "----", "x", "----", "-----", "", "after")), null).children());
        assertEquals(List.of(new UnOrderedList(List.of(new Paragraph(List.of(item,
                                new OpenBlock(List.of(new Code("x\n", Map.of(), false, List.of())), Map.of("", "example"))), Map.of())), Map.of()), after),
                new Parser().parseBody(new Reader(List.of("* item", "+", "====", "----", "x", "----", "====", "", "after")), null).children());
        final var literal = new Parser().parseBody(new Reader(List.of(
                "* Write a literal block:", "+", "[source,asciidoc]", "----", "....", "literal text", "....", "----", "", "== Next section", "", "text")), null).children();
        assertEquals(List.of(
                new UnOrderedList(List.of(new Paragraph(List.of(
                        new Paragraph(List.of(new Text(List.of(), "Write a literal block:", Map.of())), Map.of()),
                        new Code("....\nliteral text\n....\n", Map.of("language", "asciidoc"), false, List.of())), Map.of())), Map.of()),
                new Section(2, new Text(List.of(), "Next section", Map.of()), List.of(new Text(List.of(), "text", Map.of())), Map.of())), literal);
    }

    @Test
    void horizontalRuleInAListItemWaitsForNothing() { // a rule opens no block, so the next block delimiter ends the wait, as on master
        final var after = new Text(List.of(), "after", Map.of());
        final var section = new Section(2, new Text(List.of(), "S", Map.of()), List.of(new Text(List.of(), "body", Map.of())), Map.of());
        assertEquals(List.of(
                        new UnOrderedList(List.of(new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                new HorizontalRule(Map.of()),
                                new Code("x\n", Map.of(), false, List.of())), Map.of())), Map.of()),
                        after, section),
                new Parser().parseBody(new Reader(List.of("* item", "+", "'''", "+", "----", "x", "----", "", "after", "", "== S", "", "body")), null).children());
        assertEquals(List.of(
                        new OrderedList(List.of(
                                new Paragraph(List.of(
                                        new Paragraph(List.of(new Text(List.of(), "step one", Map.of())), Map.of()),
                                        new HorizontalRule(Map.of()),
                                        new OpenBlock(List.of(new Text(List.of(), "example", Map.of())), Map.of("", "example"))), Map.of()),
                                new Text(List.of(), "step two", Map.of())), Map.of()),
                        after, section),
                new Parser().parseBody(new Reader(List.of(". step one", "+", "'''", "+", "====", "example", "====", ". step two", "", "after", "", "== S", "", "body")), null).children());
        // a run of dashes that no later line closes is a rule too
        assertEquals(List.of(
                        new UnOrderedList(List.of(new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                new HorizontalRule(Map.of()),
                                new Code("x\n", Map.of(), false, List.of())), Map.of())), Map.of()),
                        after, section),
                new Parser().parseBody(new Reader(List.of("* item", "+", "-----", "+", "----", "x", "----", "", "after", "", "== S", "", "body")), null).children());
        // the same in a description list, whose reading of the attached blocks is its own
        assertEquals(List.of(
                        new DescriptionList(Map.of(new Text(List.of(), "term", Map.of()), new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "desc", Map.of())), Map.of()),
                                new HorizontalRule(Map.of()),
                                new Code("x\n", Map.of(), false, List.of())), Map.of())), Map.of()),
                        after, section),
                new Parser().parseBody(new Reader(List.of("term:: desc", "+", "-----", "+", "----", "x", "----", "", "after", "", "== S", "", "body")), null).children());
    }

    @Test
    void closingLineWithTrailingBlanksEndsTheWaitOfAListItem() { // as asciidoctor, which removes the trailing blanks of each line; doParse closes the block on it too
        assertEquals(List.of(
                        new UnOrderedList(List.of(new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                new Code("----\nx\n----\n", Map.of(), false, List.of())), Map.of())), Map.of()),
                        new Text(List.of(), "after", Map.of()),
                        new Section(2, new Text(List.of(), "S", Map.of()), List.of(new Text(List.of(), "body", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("* item", "+", "-----", "----", "x", "----", "-----  ", "", "after", "", "== S", "", "body")), null).children());
    }

    @Test
    void indentedDelimiterLineDoesNotEndTheWaitOfAListItem() { // as on master, the item and the description end at the blank line after the block
        final var after = new Text(List.of(), "after", Map.of());
        final var section = new Section(2, new Text(List.of(), "S", Map.of()), List.of(new Text(List.of(), "body", Map.of())), Map.of());
        assertEquals(List.of(
                        new UnOrderedList(List.of(new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                new OpenBlock(List.of(new Text(List.of(), "example", Map.of())), Map.of("", "example")),
                                new OpenBlock(List.of(new Text(List.of(), "more", Map.of())), Map.of("", "example"))), Map.of())), Map.of()),
                        after, section),
                new Parser().parseBody(new Reader(List.of("* item", "+", "====", "example", "  ====", "more", "====", "", "after", "", "== S", "", "body")), null).children());
        assertEquals(List.of(
                        new DescriptionList(Map.of(new Text(List.of(), "term", Map.of()), new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "desc", Map.of())), Map.of()),
                                new Code("a\n  ----\nb\n", Map.of(), false, List.of())), Map.of())), Map.of()),
                        after, section),
                new Parser().parseBody(new Reader(List.of("term:: desc", "+", "----", "a", "  ----", "b", "----", "", "after", "", "== S", "", "body")), null).children());
        // an indented run of dashes that no later line closes lets the next delimiter line replace the wait
        assertEquals(List.of(
                        new UnOrderedList(List.of(new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                new Code("a\n", Map.of(), false, List.of()),
                                new OpenBlock(List.of(new Text(List.of(), "ex", Map.of())), Map.of("", "example"))), Map.of())), Map.of()),
                        after, section),
                new Parser().parseBody(new Reader(List.of("* item", "+", "-----", "a", "  -----", "+", "====", "ex", "====", "", "after", "", "== S", "", "body")), null).children());
        // a white space that asciidoctor keeps at the end of the line makes the line content too
        assertEquals(List.of(
                        new UnOrderedList(List.of(new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                                new Code("a\n", Map.of(), false, List.of()),
                                new Paragraph(List.of(new Text(List.of(), "b", Map.of())), Map.of()),
                                new Code("", Map.of(), false, List.of())), Map.of())), Map.of()),
                        after, section),
                new Parser().parseBody(new Reader(List.of("* item", "+", "----", "a", "----　", "b", "----", "", "after", "", "== S", "", "body")), null).children());
        assertEquals(List.of(
                        new DescriptionList(Map.of(new Text(List.of(), "term", Map.of()), new Paragraph(List.of(
                                new Paragraph(List.of(new Text(List.of(), "desc", Map.of())), Map.of()),
                                new Code("a\n----\u3000\nb\n", Map.of(), false, List.of())), Map.of())), Map.of()),
                        after, section),
                new Parser().parseBody(new Reader(List.of("term:: desc", "+", "----", "a", "----\u3000", "b", "----", "", "after", "", "== S", "", "body")), null).children());
    }

    @Test
    void unclosedLongerDelimiterInAListItemOpensNothing() { // as in doParse, so the item ends at the blank line, as on master
        assertEquals(List.of(
                        new Text(List.of(), "Intro", Map.of()),
                        new UnOrderedList(List.of(
                                new Text(List.of(), "first", Map.of()),
                                new Paragraph(List.of(
                                        new Paragraph(List.of(new Text(List.of(), "second", Map.of())), Map.of()),
                                        new Paragraph(List.of(new Text(List.of(), "+++++", Map.of())), Map.of())), Map.of())), Map.of()),
                        new Text(List.of(), "After the list.", Map.of()),
                        new Section(2, new Text(List.of(), "Usage", Map.of()), List.of(new Text(List.of(), "Some text.", Map.of())), Map.of())),
                new Parser().parseBody(new Reader(List.of("Intro", "", "* first", "* second", "+", "+++++", "", "After the list.", "", "== Usage", "", "Some text.")), null).children());
    }

    @Test
    void errorOfTheBodyPassNamesTheLineOfTheDirective() { // the number after the line, as for a line the parser reads
        final var error = assertThrows(IllegalStateException.class, () -> new Parser().parse(
                "= T\n\nPara one.\n\nifdef::x[]\nhidden\nendif::y[]\n", new Parser.ParserContext(null)));
        assertEquals("Invalid state at line #8", error.getMessage());
        assertEquals("Mismatched preprocessor directive: 'endif::y[]', expected 'endif::x[]'", error.getCause().getMessage());
    }

    @Test
    void passthrough() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        ++++
                        This is value.
                        ++++
                        """.split("\n"))),
                null);
        assertEquals(List.of(new PassthroughBlock("This is value.", Map.of())), body.children());
    }

    @Test
    void attributes() {
        final var body = new Parser().parseBody(new Reader(List.of("This is {replaced} and not this \\{value}.")), null);
        final var children = body.children();
        assertEquals(1, children.size(), children::toString);
        assertEquals(PARAGRAPH, children.get(0).type(), children::toString);
        if (children.get(0) instanceof Paragraph p) {
            assertEquals(List.of(TEXT, ATTRIBUTE, TEXT), p.children().stream().map(Element::type).toList(), children::toString);
            assertEquals("replaced", ((Attribute) p.children().get(1)).attribute(), children::toString);
            assertEquals(" and not this {value}.", ((Text) p.children().get(2)).value(), children::toString);
        }
    }

    @Test
    void icon() {
        // more "complex" since it has a space in the label
        assertEquals(
                List.of(new Macro("icon", "fas fa-foo", Map.of("size", "2x"), true)),
                new Parser().parseBody(new Reader(List.of("icon:fas fa-foo[size=2x]")), null).children());

        // no space
        assertEquals(
                List.of(new Macro("icon", "heart", Map.of("size", "2x"), true)),
                new Parser().parseBody(new Reader(List.of("icon:heart[size=2x]")), null).children());
    }

    @Test
    void hardbreak() {
        final var body = new Parser().parseBody(new Reader(List.of("""
                Rubies are red, +
                Topazes are blue.
                """.split("\n"))), null);
        assertEquals(
                List.of(new Paragraph(List.of(new Text(List.of(), "Rubies are red,", Map.of()),
                        new LineBreak(),
                        new Text(List.of(), "Topazes are blue.", Map.of())), Map.of())),
                body.children());
    }

    @Test
    void markdownBold() {
        final var body = new Parser().parseBody(new Reader(List.of("This is **bold** text.")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "This is ", Map.of()),
                new Text(List.of(BOLD), "bold", Map.of()),
                new Text(List.of(), " text.", Map.of())), Map.of())), body.children());
    }

    @Test
    void markdownBoldPrecedence() {
        final var body = new Parser().parseBody(new Reader(List.of("**bold** and *italic*")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(BOLD), "bold", Map.of()),
                new Text(List.of(), " and ", Map.of()),
                new Text(List.of(BOLD), "italic", Map.of())), Map.of())), body.children());
    }

    @Test
    void inlineAnchorInTheMiddleOfALine() { // as asciidoctor, [[id]] between two words is an anchor, not text
        final var body = new Parser().parseBody(new Reader(List.of("Text [[my-anchor]] more text.")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "Text ", Map.of()),
                new Text(List.of(), "", Map.of("id", "my-anchor", "anchor", "")),
                new Text(List.of(), " more text.", Map.of())), Map.of())), body.children());
    }

    @Test
    void inlineAnchorAtTheStartOfALineBeforePlainTextIsAnAnchor() { // as asciidoctor; it was the id of the text, which nested a <p id> in a heading or a cell
        final var body = new Parser().parseBody(new Reader(List.of("[[my-anchor]] text after a space.")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "", Map.of("id", "my-anchor", "anchor", "")),
                new Text(List.of(), " text after a space.", Map.of())), Map.of())), body.children());
    }

    @Test
    void inlineAnchorAtTheStartOfALineBeforeALinkIsAnAnchor() { // as asciidoctor, no text takes the id when other elements follow
        final var body = new Parser().parseBody(new Reader(List.of("[[my-anchor]] see link:#my-anchor[the anchor] now.")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "", Map.of("id", "my-anchor", "anchor", "")),
                new Text(List.of(), " see ", Map.of()),
                new Link("#my-anchor", new Text(List.of(), "the anchor", Map.of("nowrap", "true", "", "the anchor")), Map.of("", "the anchor", "nowrap", "true")),
                new Text(List.of(), " now.", Map.of())), Map.of())), body.children());
    }

    @Test
    void inlineAnchorAtTheStartOfALineBeforeAStyledTextIsAnAnchor() {
        final var body = new Parser().parseBody(new Reader(List.of("[[my-anchor]] text *bold* more")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "", Map.of("id", "my-anchor", "anchor", "")),
                new Text(List.of(), " text ", Map.of()),
                new Text(List.of(BOLD), "bold", Map.of()),
                new Text(List.of(), " more", Map.of())), Map.of())), body.children());
    }

    @Test
    void inlineAnchorWithAReferenceTextAtTheStartOfALine() { // as asciidoctor, the id stops at the comma
        final var body = new Parser().parseBody(new Reader(List.of("[[my-anchor, My anchor]] see link:#my-anchor[it].")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "", Map.of("id", "my-anchor", "anchor", "")),
                new Text(List.of(), " see ", Map.of()),
                new Link("#my-anchor", new Text(List.of(), "it", Map.of("nowrap", "true", "", "it")), Map.of("", "it", "nowrap", "true")),
                new Text(List.of(), ".", Map.of())), Map.of())), body.children());
    }

    @Test
    void inlineAnchorWithAReferenceTextBeforePlainText() {
        final var body = new Parser().parseBody(new Reader(List.of("[[my-anchor, My anchor]] see it.")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "", Map.of("id", "my-anchor", "anchor", "")),
                new Text(List.of(), " see it.", Map.of())), Map.of())), body.children());
    }

    @Test
    void inlineAnchorBeforeAnEscapedMark() { // the escape is applied once, the backslash does not come back
        final var body = new Parser().parseBody(new Reader(List.of("[[my-anchor]]\\*x*")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "", Map.of("id", "my-anchor", "anchor", "")),
                new Text(List.of(), "*x*", Map.of())), Map.of())), body.children());
    }

    @Test
    void inlineAnchorBeforeAStyledTextGivesItNoOptions() { // the ] that ends the anchor does not open an attribute list
        final var body = new Parser().parseBody(new Reader(List.of("[[my-anchor]]*bold* tail")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "", Map.of("id", "my-anchor", "anchor", "")),
                new Text(List.of(BOLD), "bold", Map.of()),
                new Text(List.of(), " tail", Map.of())), Map.of())), body.children());
    }

    @Test
    void inlineAnchorWithAnInvalidIdStaysText() { // as asciidoctor, an id must not start with a digit
        final var body = new Parser().parseBody(new Reader(List.of("Text [[1bad]] more text.")), null);
        assertEquals(List.of(
                new Text(List.of(), "Text [[1bad]] more text.", Map.of())), body.children());
    }

    @Test
    void bibliographyEntryIsNotReadAsAnInlineAnchor() { // [[[ref]]] keeps its own branch
        final var body = new Parser().parseBody(new Reader(List.of("See [[[ref]]] for details.")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "See ", Map.of()),
                new Text(List.of(), "", Map.of("id", "ref", "bibliography", "")),
                new Text(List.of(), " for details.", Map.of())), Map.of())), body.children());
    }

    @Test
    void listItemsStartingWithAnAnchorAndEndingWithAMacro() { // as asciidoctor, such a line is the text of the item, not a block attribute line; it threw
        final var body = new Parser().parseBody(new Reader(List.of("""
                [bibliography]
                * [[[jd]]] https://jakarta.ee/specifications/data/[Jakarta Data specification]
                * [[a]] link:https://x.org/[X]
                * [[b]] image:i.png[]
                """.split("\n"))), null);
        assertEquals(List.of(new UnOrderedList(List.of(
                new Paragraph(List.of(
                        new Text(List.of(), "", Map.of("id", "jd", "bibliography", "")),
                        new Text(List.of(), " ", Map.of()),
                        new Link("https://jakarta.ee/specifications/data/", new Text(List.of(), "Jakarta Data specification",
                                Map.of("", "Jakarta Data specification", "nowrap", "true")), Map.of())), Map.of()),
                new Paragraph(List.of(
                        new Text(List.of(), "", Map.of("id", "a", "anchor", "")),
                        new Text(List.of(), " ", Map.of()),
                        new Link("https://x.org/", new Text(List.of(), "X", Map.of("", "X", "nowrap", "true")), Map.of("", "X", "nowrap", "true"))), Map.of()),
                new Paragraph(List.of(
                        new Text(List.of(), "", Map.of("id", "b", "anchor", "")),
                        new Text(List.of(), " ", Map.of()),
                        new Macro("image", "i.png", Map.of(), true)), Map.of())),
                Map.of("", "bibliography"))), body.children());
    }

    @Test
    void lineStartingWithAnAnchorAndEndingWithALinkIsAParagraph() { // as asciidoctor; it was read as a block attribute line and its text was lost
        final var body = new Parser().parseBody(new Reader(List.of("""
                [[a]] https://x.org/[X]

                Line one
                [[b]] https://y.org/[Y]
                line three.
                """.split("\n"))), null);
        assertEquals(List.of(
                new Paragraph(List.of(
                        new Text(List.of(), "", Map.of("id", "a", "anchor", "")),
                        new Text(List.of(), " ", Map.of()),
                        new Link("https://x.org/", new Text(List.of(), "X", Map.of("", "X", "nowrap", "true")), Map.of())), Map.of()),
                new Paragraph(List.of(
                        new Text(List.of(), "Line one\n", Map.of()),
                        new Text(List.of(), "", Map.of("id", "b", "anchor", "")),
                        new Text(List.of(), " ", Map.of()),
                        new Link("https://y.org/", new Text(List.of(), "Y", Map.of("", "Y", "nowrap", "true")), Map.of()),
                        new Text(List.of(), "\nline three.", Map.of())), Map.of())), body.children());
    }

    @Test
    void constrainedMarkInsideAWord() { // as asciidoctor: snake_case_name and a*b*c keep their marks, they are not emphasis
        final var body = new Parser().parseBody(new Reader(List.of("Use snake_case_name and a*b*c here.")), null);
        assertEquals(List.of( // one text with no style, so the parser unwraps its paragraph
                new Text(List.of(), "Use snake_case_name and a*b*c here.", Map.of())), body.children());
    }

    @Test
    void constrainedMarkAroundAWord() { // the same marks still open and close between words
        final var body = new Parser().parseBody(new Reader(List.of("an _italic_ and a *bold* word")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "an ", Map.of()),
                new Text(List.of(ITALIC), "italic", Map.of()),
                new Text(List.of(), " and a ", Map.of()),
                new Text(List.of(BOLD), "bold", Map.of()),
                new Text(List.of(), " word", Map.of())), Map.of())), body.children());
    }

    @Test
    void constrainedMarkSkipsAClosingMarkBeforeAWordCharacter() { // as asciidoctor, the pair closes on the next mark that can close
        final var body = new Parser().parseBody(new Reader(List.of("_italic_word and more_ here")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(ITALIC), "italic_word and more", Map.of()),
                new Text(List.of(), " here", Map.of())), Map.of())), body.children());
    }

    @Test
    void unconstrainedItalicInsideAWord() { // __text__ is unconstrained, so it emphasizes inside a word
        final var body = new Parser().parseBody(new Reader(List.of("snake__case__name here.")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "snake", Map.of()),
                new Text(List.of(ITALIC), "case", Map.of()),
                new Text(List.of(), "name here.", Map.of())), Map.of())), body.children());
    }

    @Test
    void constrainedMarkAfterAClosingBrace() { // as asciidoctor, '}' does not open a pair
        final var body = new Parser().parseBody(new Reader(List.of("see }*bold* and }_italic_ here.")), null);
        assertEquals(List.of( // one text with no style, so the parser unwraps its paragraph
                new Text(List.of(), "see }*bold* and }_italic_ here.", Map.of())), body.children());
    }

    @Test
    void constrainedMarkAfterASemicolonOrAColon() { // as asciidoctor, ';' and ':' do not open a pair either
        final var body = new Parser().parseBody(new Reader(List.of("see x;*bold* and x:*bold* here.")), null);
        assertEquals(List.of(
                new Text(List.of(), "see x;*bold* and x:*bold* here.", Map.of())), body.children());
    }

    @Test
    void constrainedMarkAfterAnOpeningBrace() { // '{' is not in that list, so the pair still opens, as asciidoctor has it
        final var body = new Parser().parseBody(new Reader(List.of("see {*bold* here.")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "see {", Map.of()),
                new Text(List.of(BOLD), "bold", Map.of()),
                new Text(List.of(), " here.", Map.of())), Map.of())), body.children());
    }

    @Test
    void constrainedMarksStayLiteralInAListingBlock() { // a block is still not parsed for inline marks
        final var body = new Parser().parseBody(new Reader(List.of("----", "snake_case_name and *bold*", "----")), null);
        assertEquals(List.of(new Code("snake_case_name and *bold*\n", Map.of(), false, List.of())), body.children());
    }

    @Test
    void constrainedMarksStayLiteralInALiteralBlock() { // the same for a '....' block
        final var body = new Parser().parseBody(new Reader(List.of("....", "snake_case_name and *bold*", "....")), null);
        assertEquals(List.of(new Listing("snake_case_name and *bold*", Map.of())), body.children());
    }

    @Test
    void literalBlockWithoutAttributeLineHasEmptyOptions() { // as the other blocks, never null; an attribute line still sets them
        final var body = new Parser().parseBody(new Reader(List.of("""
                ....
                plain text
                ....

                .Output
                [literal]
                ....
                BUILD SUCCESS
                ....
                """.split("\n"))), null);
        assertEquals(
                List.of(new Listing("plain text", Map.of()), new Listing("BUILD SUCCESS", Map.of("title", "Output", "", "literal"))),
                body.children());
    }

    @Test
    void pageBreakWithoutAttributeLineHasEmptyOptions() { // the same for '<<<'
        final var body = new Parser().parseBody(new Reader(List.of("""
                before

                <<<

                [%always]
                <<<
                """.split("\n"))), null);
        assertEquals(
                List.of(new Text(List.of(), "before", Map.of()), new PageBreak(Map.of()), new PageBreak(Map.of("always-option", ""))),
                body.children());
    }

    @Test
    void constrainedMarkStaysLiteralInInlineCode() { // an underscore inside backticks is still code, not emphasis
        final var body = new Parser().parseBody(new Reader(List.of("use `snake_case_name` here.")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "use ", Map.of()),
                new Code("snake_case_name", Map.of(), true, List.of()),
                new Text(List.of(), " here.", Map.of())), Map.of())), body.children());
    }

    @Test
    void inlineCodeSpanWrappedAcrossALine() { // Ruby 2.0.26 retains the physical LF inside the code span
        final var body = new Parser().parseBody(new Reader(List.of("""
                use `WITH GRANT
                OPTION` then end.
                """.split("\n"))), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "use ", Map.of()),
                new Code("WITH GRANT\nOPTION", Map.of(), true, List.of()),
                new Text(List.of(), " then end.", Map.of())), Map.of())), body.children());
    }

    @Test
    void unmatchedBacktickRetainsLineFeedsAndKeepsTheFollowingLines() { // an unclosed span retains the LF and the paragraph ends cleanly
        final var body = new Parser().parseBody(new Reader(List.of("""
                some ` literal
                text on the next line

                tail.
                """.split("\n"))), null);
        assertEquals(List.of( // the joined single text has no style, so its paragraph unwraps; the tail block still parses
                new Text(List.of(), "some ` literal\ntext on the next line", Map.of()),
                new Text(List.of(), "tail.", Map.of())),
                body.children());
    }

    @Test
    void markdownBoldStartingWithAListMarker() { // `1. ` is a list marker for a line, not inside a bold span
        final var body = new Parser().parseBody(new Reader(List.of("**1. Bold** text.")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(BOLD), "1. Bold", Map.of()),
                new Text(List.of(), " text.", Map.of())), Map.of())), body.children());

        final var title = new Parser().parseBody(new Reader(List.of("===== **1. Memory Usage Metrics**")), null);
        assertEquals(
                List.of(new Section(5, new Text(List.of(BOLD), "1. Memory Usage Metrics", Map.of()), List.of(), Map.of())),
                title.children());
    }

    @Test
    void markdownStrikethrough() {
        final var body = new Parser().parseBody(new Reader(List.of("This is ~~deleted~~ text.")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "This is ", Map.of()),
                new Text(List.of(STRIKETHROUGH), "deleted", Map.of()),
                new Text(List.of(), " text.", Map.of())), Map.of())), body.children());
    }

    @Test
    void subscriptAndSuperscriptNeedContinuousText() { // as asciidoctor, sub/sup text cannot hold a blank, so the pair does not open
        final var body = new Parser().parseBody(new Reader(List.of("bla bla ~foo bar ~dummy")), null);
        assertEquals(List.of( // one text with no style, so the parser unwraps its paragraph
                new Text(List.of(), "bla bla ~foo bar ~dummy", Map.of())), body.children());

        final var carets = new Parser().parseBody(new Reader(List.of("bla bla ^foo bar ^dummy")), null);
        assertEquals(List.of(
                new Text(List.of(), "bla bla ^foo bar ^dummy", Map.of())), carets.children());
    }

    @Test
    void subscriptAndSuperscriptWithInternalBlanksStayLiteral() { // outside blanks cannot make internal blanks valid
        final var body = new Parser().parseBody(new Reader(List.of("bla bla ~foo bar~ dummy and ^sup here^.")), null);
        assertEquals(List.of(new Text(List.of(), "bla bla ~foo bar~ dummy and ^sup here^.", Map.of())), body.children());
    }

    @Test
    void subscriptAndSuperscriptStayUnconstrained() { // they still open and close inside a word
        final var body = new Parser().parseBody(new Reader(List.of("H~2~O and E=mc^2^ formula")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "H", Map.of()),
                new Text(List.of(SUB), "2", Map.of()),
                new Text(List.of(), "O and E=mc", Map.of()),
                new Text(List.of(SUP), "2", Map.of()),
                new Text(List.of(), " formula", Map.of())), Map.of())), body.children());
    }

    @Test
    void subscriptAndSuperscriptDoNotSpanInternalBlanks() {
        final var body = new Parser().parseBody(new Reader(List.of("H~2 O~ and more~ here")), null);
        assertEquals(List.of(new Text(List.of(), "H~2 O~ and more~ here", Map.of())), body.children());
    }

    @Test
    void subscriptAndSuperscriptDoNotOpenAfterABlank() { // the opening mark cannot be followed by a blank either
        final var body = new Parser().parseBody(new Reader(List.of("a ~ b~c here")), null);
        assertEquals(List.of( // one text with no style, so the parser unwraps its paragraph
                new Text(List.of(), "a ~ b~c here", Map.of())), body.children());
    }

    @Test
    void markdownStrikethroughNeedsContinuousText() { // neither ~~ nor subscript can pair across these blanks
        final var body = new Parser().parseBody(new Reader(List.of("This is ~~deleted text ~~ here.")), null);
        assertEquals(List.of(new Text(List.of(), "This is ~~deleted text ~~ here.", Map.of())), body.children());
    }

    @Test
    void markdownStrikethroughSkipsAClosingMarkAfterABlank() {
        final var body = new Parser().parseBody(new Reader(List.of("This is ~~deleted text ~~ and more~~ here.")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "This is ", Map.of()),
                new Text(List.of(STRIKETHROUGH), "deleted text ~~ and more", Map.of()),
                new Text(List.of(), " here.", Map.of())), Map.of())), body.children());
    }

    @Test
    void markdownLink() {
        final var body = new Parser().parseBody(new Reader(List.of("Click [here](https://example.com) now.")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "Click ", Map.of()),
                new Link("https://example.com", new Text(List.of(), "here", Map.of("nowrap", "true")), Map.of("nowrap", "true")),
                new Text(List.of(), " now.", Map.of())), Map.of())), body.children());
    }

    @Test
    void markdownImage() {
        final var body = new Parser().parseBody(new Reader(List.of("Look ![alt](image.png) here.")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "Look ", Map.of()),
                new Macro("image", "image.png", Map.of("", "alt"), true),
                new Text(List.of(), " here.", Map.of())), Map.of())), body.children());
    }

    @Test
    void markdownHeading() {
        final var body = new Parser().parseBody(new Reader(List.of(
                "# Title",
                "",
                "Some content.")), null);
        assertEquals(1, body.children().size());
        assertEquals(SECTION, body.children().get(0).type());
        final var section = (Section) body.children().get(0);
        assertEquals(1, section.level());
    }

    @Test
    void markdownHeadingLevels() {
        final var body = new Parser().parseBody(new Reader(List.of(
                "# H1",
                "## H2",
                "### H3",
                "#### H4",
                "##### H5",
                "###### H6")), null);
        assertEquals(1, body.children().size());
        final var h1 = assertInstanceOf(Section.class, body.children().get(0));
        assertEquals(1, h1.level());
        assertEquals(1, h1.children().size());
        final var h2 = assertInstanceOf(Section.class, h1.children().get(0));
        assertEquals(2, h2.level());
        assertEquals(1, h2.children().size());
        final var h3 = assertInstanceOf(Section.class, h2.children().get(0));
        assertEquals(3, h3.level());
        assertEquals(1, h3.children().size());
        final var h4 = assertInstanceOf(Section.class, h3.children().get(0));
        assertEquals(4, h4.level());
        assertEquals(1, h4.children().size());
        final var h5 = assertInstanceOf(Section.class, h4.children().get(0));
        assertEquals(5, h5.level());
        assertEquals(1, h5.children().size());
        final var h6 = assertInstanceOf(Section.class, h5.children().get(0));
        assertEquals(6, h6.level());
    }

    @Test
    void markdownHeadingNotMatching() {
        final var body = new Parser().parseBody(new Reader(List.of("#notheading")), null);
        assertEquals(1, body.children().size());
        assertEquals(TEXT, body.children().get(0).type());
    }

    @Test
    void horizontalRuleDashes() {
        final var body = new Parser().parseBody(new Reader(List.of("---")), null);
        assertEquals(List.of(new HorizontalRule(Map.of())), body.children());
    }

    @Test
    void horizontalRuleAsterisks() {
        final var body = new Parser().parseBody(new Reader(List.of("***")), null);
        assertEquals(List.of(new HorizontalRule(Map.of())), body.children());
    }

    @Test
    void horizontalRuleUnderscores() {
        final var body = new Parser().parseBody(new Reader(List.of("___")), null);
        assertEquals(List.of(new HorizontalRule(Map.of())), body.children());
    }

    @Test
    void horizontalRuleApostrophes() { // the asciidoc thematic break
        final var body = new Parser().parseBody(new Reader(List.of("'''")), null);
        assertEquals(List.of(new HorizontalRule(Map.of())), body.children());
    }

    @Test
    void horizontalRuleLonger() {
        final var body = new Parser().parseBody(new Reader(List.of("-----")), null);
        assertEquals(List.of(new HorizontalRule(Map.of())), body.children());
    }

    @Test
    void horizontalRuleStopsParagraph() {
        final var body = new Parser().parseBody(new Reader(List.of(
                "Some text",
                "---",
                "More text.")), null);
        assertEquals(3, body.children().size());
        assertEquals(TEXT, body.children().get(0).type());
        assertEquals(HORIZONTAL_RULE, body.children().get(1).type());
        assertEquals(TEXT, body.children().get(2).type());
    }

    @Test
    void ruleLineFollowedByANonAsciiWhiteSpaceIsText() { // as asciidoctor, which strips only ascii white spaces; it looped forever
        for (final var rule : List.of("'''", "---", "-----")) {
            final var body = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> new Parser().parseBody(new Reader(List.of(
                    "a", "", rule + "\u3000", "", "b")), null));
            assertEquals(List.of(
                    new Text(List.of(), "a", Map.of()),
                    new Text(List.of(), rule + "\u3000", Map.of()),
                    new Text(List.of(), "b", Map.of())), body.children());
        }
    }

    @Test
    void ruleLineFollowedByANonAsciiWhiteSpaceContinuesTheParagraph() { // one paragraph as in asciidoctor, which also keeps the u3000 of the line join; it looped forever
        final var body = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> new Parser().parseBody(new Reader(List.of(
                "text", "'''\u3000", "more")), null));
        assertEquals(List.of(new Text(List.of(), "text\n'''\u3000\nmore", Map.of())), body.children());
    }

    @Test
    void ruleLineEndingWithAControlCharacterContinuesTheParagraph() { // as asciidoctor, which strips only ascii white space
        final var body = new Parser().parseBody(new Reader(List.of("text", "'''\u0001", "more")), null);
        assertEquals(List.of(new Text(List.of(), "text\n'''\u0001\nmore", Map.of())), body.children());
    }

    @Test
    void ruleLineEndingWithAnInformationSeparatorContinuesTheParagraph() { // one paragraph as in asciidoctor, which also keeps the u001c of the line join; strip() removed it, so master read a rule
        final var body = new Parser().parseBody(new Reader(List.of("text", "'''\u001c", "more")), null);
        assertEquals(List.of(new Text(List.of(), "text\n'''\u001c\nmore", Map.of())), body.children());
    }

    @Test
    void commentDelimiterAfterAControlCharacterIsText() { // as asciidoctor; the reader skips a comment block from the first column only
        final var body = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> new Parser().parseBody(new Reader(List.of(
                "a", "", "\u0001////", "x")), null));
        assertEquals(List.of(
                new Text(List.of(), "a", Map.of()),
                new Text(List.of(), "\u0001////\nx", Map.of())), body.children());
    }

    @Test
    void commentDelimiterAfterABlankInAParagraphIsText() { // as asciidoctor; it looped forever
        final var body = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> new Parser().parseBody(new Reader(List.of(
                "text", "more", " ////", "end")), null));
        assertEquals(List.of(new Text(List.of(), "text\nmore\n ////\nend", Map.of())), body.children());
    }

    @Test
    void attributeEntryAfterANonAsciiWhiteSpaceIsText() { // as asciidoctor; it looped forever
        final var body = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> new Parser().parseBody(new Reader(List.of(
                "\u3000:a: b")), null));
        assertEquals(List.of(new Text(List.of(), "\u3000:a: b", Map.of())), body.children());
    }

    @Test
    void commentDelimiterAfterANonAsciiWhiteSpaceIsText() { // as asciidoctor; it looped forever
        final var body = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> new Parser().parseBody(new Reader(List.of(
                "a", "", "\u3000////", "x")), null));
        assertEquals(List.of(
                new Text(List.of(), "a", Map.of()),
                new Text(List.of(), "\u3000////\nx", Map.of())), body.children());
    }

    @Test
    void ruleLineFollowedByANonAsciiWhiteSpaceInAListItemIsText() { // as asciidoctor; it looped forever
        final var body = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> new Parser().parseBody(new Reader(List.of(
                "* item", "+", "-----\u3000", "b", "", "after")), null));
        assertEquals(List.of(
                new UnOrderedList(List.of(new Paragraph(List.of(
                        new Paragraph(List.of(new Text(List.of(), "item", Map.of())), Map.of()),
                        new Paragraph(List.of(new Text(List.of(), "-----\u3000\nb", Map.of())), Map.of())), Map.of())), Map.of()),
                new Text(List.of(), "after", Map.of())), body.children());
    }

    @Test
    void trailingSpacesHardBreak() {
        final var body = new Parser().parseBody(new Reader(List.of(
                "First line  ",
                "Second line")), null);
        assertEquals(1, body.children().size());
        assertEquals(PARAGRAPH, body.children().get(0).type());
        final var p = (Paragraph) body.children().get(0);
        assertEquals(List.of(
                new Text(List.of(), "First line", Map.of()),
                new LineBreak(),
                new Text(List.of(), "Second line", Map.of())),
                p.children());
    }

    @Test
    void sidebarBlock() {
        final var body = new Parser().parseBody(new Reader(List.of(
                "[sidebar]",
                "****",
                "Sidebar content",
                "****")), null);
        assertEquals(1, body.children().size());
        assertEquals(OPEN_BLOCK, body.children().get(0).type());
        final var block = (OpenBlock) body.children().get(0);
        assertEquals("sidebar", block.options().get(""));
    }

    @Test
    void exampleBlock() {
        final var body = new Parser().parseBody(new Reader(List.of(
                "[example]",
                "====",
                "Example content",
                "====")), null);
        assertEquals(1, body.children().size());
        assertEquals(OPEN_BLOCK, body.children().get(0).type());
    }

    @Test
    void commentBlock() {
        final var body = new Parser().parseBody(new Reader(List.of(
                "Before",
                "",
                "////",
                "comment",
                "////",
                "",
                "After")), null);
        assertEquals(2, body.children().size());
        assertEquals(TEXT, body.children().get(0).type());
        assertEquals(TEXT, body.children().get(1).type());
    }

    @Test
    void unsetHeaderAttribute() {
        final var header = new Parser().parseHeader(new Reader(List.of("= Title", ":foo: bar", ":!foo:", "", "content")));
        assertEquals("Title", header.title());
        assertEquals(Map.of("authorcount", "0"), header.attributes());
    }

    @Test
    void unsetBodyAttribute() {
        final var doc = new Parser().parse(List.of(
                "= Title", ":foo: bar", "", "before {foo} after", ":!foo:", "after {foo} end"), new Parser.ParserContext(null));
        final var body = doc.body().children();
        assertEquals(2, body.size());
        if (body.get(0) instanceof Paragraph p0) {
            assertEquals(List.of(TEXT), p0.children().stream().map(Element::type).toList());
            assertEquals("before bar after", ((Text) p0.children().get(0)).value());
        }
        if (body.get(1) instanceof Paragraph p1) {
            assertEquals(List.of(TEXT, ATTRIBUTE, TEXT), p1.children().stream().map(Element::type).toList());
        }
    }

    @Test
    void headerTitleAttributes() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= {my-guide-title} for {missing}",
                ":my-guide-title: Some parameterized title",
                ":description: About {my-guide-title}",
                "",
                "Body.")));
        assertEquals("Some parameterized title for {missing}", header.title());
        assertEquals("About Some parameterized title", header.attributes().get("description"));
    }

    @Test
    void headerTitleAttributesAfterAuthorLine() {
        final var doc = new Parser(Map.of("product", "Quarkus")).parse(List.of(
                "= {product} {version}", "Jane Doe <jane@example.com>", ":version: 3.0", "", "Body."), new Parser.ParserContext(null));
        assertEquals("Quarkus 3.0", doc.header().title());
        assertEquals("Jane Doe", doc.header().author().get(0).name());
    }

    @Test
    void unsetHeaderAttributePreservesOthers() {
        final var header = new Parser().parseHeader(new Reader(List.of("= Title", ":foo: bar", ":baz: qux", ":!foo:", "", "content")));
        assertEquals("Title", header.title());
        assertEquals(Map.of("baz", "qux", "authorcount", "0"), header.attributes());
    }

    @Test
    void includeTags() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        include::snippet.adoc[tag=snippet-a]
                        """.split("\n"))),
                (ref, encoding) -> switch (ref) {
                    case "snippet.adoc" -> Optional.of(List.of(
                            "# tag::snippet-a[]",
                            "included content",
                            "# end::snippet-a[]"));
                    default -> Optional.empty();
                });
        assertEquals(List.of(new Text(List.of(), "included content", Map.of())), body.children());
    }

    @Test
    void includeWithAnEmptyOptionOtherThanIndentIsIncludedAsWritten() { // as asciidoctor; name= sets an empty value, which these options read as their default
        final ContentResolver resolver = (ref, encoding) -> switch (ref) {
            case "snippet.adoc" -> Optional.of(List.of("== Inc", "", "text"));
            default -> Optional.empty();
        };
        final var expected = new Parser().parseBody(new Reader(List.of("include::snippet.adoc[]")), resolver).children();
        for (final var options : List.of("leveloffset=", "encoding=", "lines=", "tag=", "opts=", "leveloffset=,encoding=")) {
            assertEquals(expected, new Parser().parseBody(new Reader(List.of("include::snippet.adoc[" + options + "]")), resolver).children(), options);
        }
    }

    @Test
    void includeWithIndentEndingWithABlankLine() { // as asciidoctor: the blank last line does not keep the indentation, and the code block does not end with it
        final ContentResolver resolver = (ref, encoding) -> switch (ref) {
            case "blank.txt" -> Optional.of(List.of("    a", "", "      b", ""));
            default -> Optional.empty();
        };
        final var expected = Map.of(
                "indent=0", "a\n\n  b\n",
                "indent=", "a\n\n  b\n",
                "indent=2", "  a\n\n    b\n");
        expected.forEach((options, code) -> assertEquals(List.of(new Code(code, Map.of(), false, List.of())),
                new Parser().parseBody(new Reader(List.of("----", "include::blank.txt[" + options + "]", "----")), resolver).children(), options));
    }

    @Test
    void includeWithAnEmptyIndentRemovesTheIndentation() { // as asciidoctor, which reads indent= as indent=0
        final ContentResolver resolver = (ref, encoding) -> switch (ref) {
            case "snippet.txt" -> Optional.of(List.of("    a", "      b"));
            default -> Optional.empty();
        };
        assertEquals(List.of(new Code("    a\n      b\n", Map.of(), false, List.of())),
                new Parser().parseBody(new Reader(List.of("----", "include::snippet.txt[]", "----")), resolver).children());
        for (final var options : List.of("indent=", "indent=\"\"", "indent=0", "leveloffset=,indent=,encoding=")) {
            assertEquals(List.of(new Code("a\n  b\n", Map.of(), false, List.of())),
                    new Parser().parseBody(new Reader(List.of("----", "include::snippet.txt[" + options + "]", "----")), resolver).children(), options);
        }
    }

    @Test
    void includeTagsWithDoubleSlashComment() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        include::snippet.adoc[tag=snippet-a]
                        """.split("\n"))),
                (ref, encoding) -> switch (ref) {
                    case "snippet.adoc" -> Optional.of(List.of(
                            "// tag::snippet-a[]",
                            "included content",
                            "// end::snippet-a[]"));
                    default -> Optional.empty();
                });
        assertEquals(List.of(new Text(List.of(), "included content", Map.of())), body.children());
    }

    @Test
    void includeTagsWithSemicolonComment() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        include::snippet.adoc[tag=snippet-a]
                        """.split("\n"))),
                (ref, encoding) -> switch (ref) {
                    case "snippet.adoc" -> Optional.of(List.of(
                            "; tag::snippet-a[]",
                            "included content",
                            "; end::snippet-a[]"));
                    default -> Optional.empty();
                });
        assertEquals(List.of(new Text(List.of(), "included content", Map.of())), body.children());
    }

    @Test
    void includeTagsNegation() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        include::snippet.adoc[tag!=snippet-a]
                        """.split("\n"))),
                (ref, encoding) -> switch (ref) {
                    case "snippet.adoc" -> Optional.of(List.of(
                            "keep me",
                            "// tag::snippet-a[]",
                            "exclude me",
                            "// end::snippet-a[]",
                            "keep me too"));
                    default -> Optional.empty();
                });
        assertEquals(
                List.of(new Text(List.of(), "keep me\nkeep me too", Map.of())),
                body.children());
    }

    @Test
    void includeTagsValueNegation() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        include::snippet.adoc[tag=!snippet-a]
                        """.split("\n"))),
                (ref, encoding) -> switch (ref) {
                    case "snippet.adoc" -> Optional.of(List.of(
                            "keep me",
                            "// tag::snippet-a[]",
                            "exclude me",
                            "// end::snippet-a[]",
                            "keep me too"));
                    default -> Optional.empty();
                });
        assertEquals(
                List.of(new Text(List.of(), "keep me\nkeep me too", Map.of())),
                body.children());
    }

    @Test
    void includeTagsSemicolonSeparator() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        include::snippet.adoc[tags=snippet-a;snippet-b]
                        """.split("\n"))),
                (ref, encoding) -> switch (ref) {
                    case "snippet.adoc" -> Optional.of(List.of(
                            "// tag::snippet-a[]",
                            "content a",
                            "// end::snippet-a[]",
                            "// tag::snippet-b[]",
                            "content b",
                            "// end::snippet-b[]"));
                    default -> Optional.empty();
                });
        assertEquals(
                List.of(new Text(List.of(), "content a\ncontent b", Map.of())),
                body.children());
    }

    @Test
    void includeTagsDoubleWildcard() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        include::snippet.adoc[tag=**]
                        """.split("\n"))),
                (ref, encoding) -> switch (ref) {
                    case "snippet.adoc" -> Optional.of(List.of(
                            "keep me",
                            "// tag::snippet-a[]",
                            "content a",
                            "// end::snippet-a[]",
                            "keep me too"));
                    default -> Optional.empty();
                });
        assertEquals(
                List.of(new Text(List.of(), "keep me\ncontent a\nkeep me too", Map.of())),
                body.children());
    }

    @Test
    void includeTagsSingleWildcard() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        include::snippet.adoc[tag=*]
                        """.split("\n"))),
                (ref, encoding) -> switch (ref) {
                    case "snippet.adoc" -> Optional.of(List.of(
                            "ignore me",
                            "// tag::snippet-a[]",
                            "content a",
                            "// end::snippet-a[]",
                            "ignore me too"));
                    default -> Optional.empty();
                });
        assertEquals(
                List.of(new Text(List.of(), "content a", Map.of())),
                body.children());
    }

    @Test
    void includeTagsNegateSingleWildcard() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        include::snippet.adoc[tags=!*]
                        """.split("\n"))),
                (ref, encoding) -> switch (ref) {
                    case "snippet.adoc" -> Optional.of(List.of(
                            "keep me",
                            "// tag::snippet-a[]",
                            "exclude me",
                            "// end::snippet-a[]",
                            "keep me too"));
                    default -> Optional.empty();
                });
        assertEquals(
                List.of(new Text(List.of(), "keep me\nkeep me too", Map.of())),
                body.children());
    }

    @Test
    void includeTagsWithCommaAndOnlyContent() {
        final var body = new Parser().parseBody(
                new Reader(List.of("""
                        include::snippet.adoc[tag=snippet-b]
                        """.split("\n"))),
                (ref, encoding) -> switch (ref) {
                    case "snippet.adoc" -> Optional.of(List.of(
                            "text a",
                            "",
                            "tag::snippet-b[]",
                            "snippet b",
                            "end::snippet-b[]",
                            "",
                            "text c"));
                    default -> Optional.empty();
                });
        assertEquals(
                List.of(new Text(List.of(), "snippet b", Map.of())),
                body.children());
    }

    @Test
    void attributeValueSubstitutedWhenAssigned() { // #122, as asciidoctor the value is resolved before the assignment, not when referenced
        final var doc = new Parser().parse(List.of(
                ":a: 1", ":b: {a}", ":a: 2", "", "b is {b}, a is {a}."), new Parser.ParserContext(null));
        assertEquals("1", doc.header().attributes().get("b"));
        assertEquals(List.of(new Text(List.of(), "b is 1, a is 2.", Map.of())), doc.body().children());
    }

    @Test
    void attributeValueSubstitutedWhenAssignedInTheBody() {
        final var doc = new Parser().parse(List.of(
                "= Title", "", ":a: 1", ":b: {a}", ":a: 2", "", "b is {b}, a is {a}."), new Parser.ParserContext(null));
        assertEquals(List.of(new Text(List.of(), "b is 1, a is 2.", Map.of())), doc.body().children());
    }

    @Test
    void attributeValueSubstitutedAcrossTheAuthorLine() {
        final var header = new Parser().parseHeader(new Reader(List.of(
                "= Title", ":a: 1", "Dave Grohl", ":b: {a}", "", "content")));
        assertEquals("1", header.attributes().get("b"));
    }

    @Test
    void attributeValueKeepsUnknownReferences() { // #122, asciidoctor keeps a reference it can not resolve as is
        final var header = new Parser().parseHeader(new Reader(List.of(
                ":a: ${a}", ":b: x{c}y", "", "content")));
        assertEquals("${a}", header.attributes().get("a"));
        assertEquals("x{c}y", header.attributes().get("b"));
    }

    @Test
    void sourceListener() {
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        new Parser().parseBody("""
                :v: value

                first {v}
                paragraph

                [role=x]
                .Title
                second

                == Section

                third

                * item one
                * item two

                |===
                |cell
                |===
                """, new Parser.ParserContext(null, spans::put));
        assertSpan(spans, "first {v}\nparagraph", 3, 4); // raw text, before {v} is replaced
        assertSpan(spans, "second", 8, 8); // the attribute list and the title lines are not part of the element
        assertSpan(spans, "third", 12, 12);
        assertSpan(spans, "* item one\n* item two", 14, 15);
        assertSpan(spans, "item one", 1, 1); // list items are read from their own reader
        assertSpan(spans, "item two", 1, 1);
        assertSpan(spans, "|===\n|cell\n|===", 17, 19);
        final var section = spans.values().stream().filter(it -> it.source().startsWith("== Section")).findFirst().orElseThrow();
        assertEquals(10, section.startLine());
        assertEquals(19, section.endLine());
        assertTrue(spans.values().stream().allMatch(it -> it.file() == null));
    }

    @Test
    void sourceListenerReportsTheElementKeptInsteadOfAParagraphAlone() { // a list item, an admonition or an 'a' cell made of one paragraph keeps its content only
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var body = new Parser().parseBody("""
                * first item
                * second item
                on two lines
                * third item
                +
                with a continuation

                [NOTE]
                ====
                note text
                ====

                [cols="1a,1"]
                |===
                | cell one | cell two
                |===

                [source,java]
                ----
                int a; <1>
                ----
                <1> callout text
                """, new Parser.ParserContext(null, spans::put));
        final var list = (UnOrderedList) body.children().get(0);
        assertEquals(new SourceSpan(null, 1, 1, "first item"), spans.get(list.children().get(0)));
        assertEquals(new SourceSpan(null, 1, 2, "second item\non two lines"), spans.get(list.children().get(1)));
        final var thirdItem = (Paragraph) list.children().get(2); // two paragraphs, both kept
        assertEquals(new SourceSpan(null, 1, 1, "third item"), spans.get(thirdItem.children().get(0)));
        assertEquals(new SourceSpan(null, 3, 3, "with a continuation"), spans.get(thirdItem.children().get(1)));
        assertEquals(new SourceSpan(null, 1, 1, "note text"), spans.get(((Admonition) body.children().get(1)).content()));
        final var table = (Table) body.children().get(2);
        assertEquals(new SourceSpan(null, 15, 15, "cell one"), spans.get(table.elements().get(0).get(0))); // the cell, reported after its content with the lines of the document
        assertEquals(new SourceSpan(null, 15, 15, "cell two"), spans.get(table.elements().get(0).get(1)));
        final var code = (Code) body.children().get(3);
        assertEquals(new SourceSpan(null, 1, 1, "callout text"), spans.get(code.lineCallOuts().get(0).get(0).text()));
        assertEquals(12, spans.size(), spans::toString); // the four blocks and their eight children, no replaced paragraph
    }

    @Test
    void sourceListenerReportsEachTableCellAsWritten() { // asciidoctor's Cell#getSource, the text after the separator and specifier, stripped, on the document line of the separator
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var body = new Parser().parseBody("""
                [cols="1,1"]
                |===
                h|Property h| Description

                |`quarkus.name`
                a|[.description]
                --
                The name.

                More.
                --

                2+^|spanned  text
                |x |  y
                // a comment
                ifdef::nope[]
                |skipped
                endif::[]
                2*|twice
                |multi
                line
                cell |last
                |===
                """, new Parser.ParserContext(null, spans::put));
        final var rows = ((Table) body.children().get(0)).elements();
        assertEquals(new SourceSpan(null, 3, 3, "Property"), spans.get(rows.get(0).get(0)));
        assertEquals(new SourceSpan(null, 3, 3, "Description"), spans.get(rows.get(0).get(1)));
        assertEquals(new SourceSpan(null, 5, 5, "`quarkus.name`"), spans.get(rows.get(1).get(0)));
        assertEquals(new SourceSpan(null, 6, 11, "[.description]\n--\nThe name.\n\nMore.\n--"), spans.get(rows.get(1).get(1)));
        assertEquals(new SourceSpan(null, 13, 13, "spanned  text"), spans.get(rows.get(2).get(0)));
        assertEquals(new SourceSpan(null, 14, 14, "x"), spans.get(rows.get(3).get(0)));
        assertEquals(new SourceSpan(null, 14, 14, "y"), spans.get(rows.get(3).get(1)));
        assertEquals(new SourceSpan(null, 19, 19, "twice"), spans.get(rows.get(4).get(0))); // the comment and the skipped conditional do not shift the lines
        assertEquals(new SourceSpan(null, 19, 19, "twice"), spans.get(rows.get(4).get(1))); // each copy of a repeated cell
        assertEquals(new SourceSpan(null, 20, 22, "multi\nline\ncell"), spans.get(rows.get(5).get(0)));
        assertEquals(new SourceSpan(null, 22, 22, "last"), spans.get(rows.get(5).get(1)));
        assertEquals(OpenBlock.class, rows.get(1).get(1).getClass()); // the 'a' cell made of one block is that block, reported with the lines of the cell first, then as the cell
    }

    @Test
    void sourceListenerAfterAnIncludeOfAttributesOnlyInAListItem(@TempDir final Path work) throws IOException { // the include leaves no paragraph
        Files.writeString(work.resolve("attrs.adoc"), ":x: y\n");
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var body = new Parser().parseBody("""
                * include::attrs.adoc[]
                +
                second para
                """, new Parser.ParserContext(ContentResolver.of(work), spans::put));
        final var item = ((UnOrderedList) body.children().get(0)).children().get(0);
        assertEquals(new Text(List.of(), "second para", Map.of()), item);
        assertEquals(new SourceSpan(null, 3, 3, "second para"), spans.get(item));
        assertEquals(2, spans.size(), spans::toString); // the list and its item
    }

    @Test
    void sourceListenerFollowsIncludes(@TempDir final Path work) throws IOException {
        Files.writeString(work.resolve("inc.adoc"), "included {v}\n");
        final var main = work.resolve("main.adoc");
        Files.writeString(main, """
                = Title
                :v: value

                before

                include::inc.adoc[]

                after
                """);
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        try (final var reader = Files.newBufferedReader(main)) {
            new Parser().parse(main, reader, new Parser.ParserContext(ContentResolver.of(work), spans::put));
        }
        final var included = spans.values().stream()
                .filter(it -> "included {v}".equals(it.source()))
                .findFirst()
                .orElseThrow(() -> new AssertionError(spans.values().toString()));
        assertEquals("inc.adoc", included.file().getFileName().toString());
        assertEquals(1, included.startLine());
        final var after = spans.values().stream().filter(it -> "after".equals(it.source())).findFirst().orElseThrow();
        assertEquals(main, after.file());
        assertEquals(8, after.startLine());
    }

    @Test
    void sourceListenerAfterAConditionalTheParserEvaluated() { // the branch lines are read again in place, the line numbers are the ones of the file
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        new Parser().parse("""
                = Title
                :a: 1
                ifdef::a[]
                :b: 2
                endif::[]

                |===
                |a |b

                ifndef::no-db2[]
                |c |d
                endif::no-db2[]
                |===

                after
                """, new Parser.ParserContext(null, spans::put));
        assertSpan(spans, "|===\n|a |b\n\nifndef::no-db2[]\n|c |d\nendif::no-db2[]\n|===", 7, 13);
        assertSpan(spans, "after", 15, 15);
    }

    @Test
    void sourceListenerForTheBodyLinesOfAHeaderConditional() { // the branch lines keep their own numbers and text
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var doc = new Parser().parse("""
                = Title
                :a: 1
                ifdef::a[]
                :b: 2

                first {b}
                endif::[]

                after
                """, new Parser.ParserContext(null, spans::put));
        assertEquals("2", doc.header().attributes().get("b"));
        assertEquals(List.of(
                new Text(List.of(), "first 2", Map.of()),
                new Text(List.of(), "after", Map.of())), doc.body().children());
        assertSpan(spans, "first {b}", 6, 6);
        assertSpan(spans, "after", 9, 9);
    }

    @Test
    void sourceListenerForATableInAHeaderConditionalWithAConditionalRow() { // a conditional nested in the branch read again
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var doc = new Parser().parse("""
                = Title
                :a: 1
                ifdef::a[]

                |===
                |x
                ifdef::a[]
                |y
                endif::[]
                |===
                next
                endif::[]

                after
                """, new Parser.ParserContext(null, spans::put));
        assertEquals(3, doc.body().children().size());
        assertEquals(2, ((Table) doc.body().children().get(0)).elements().size());
        assertSpan(spans, "|===\n|x\nifdef::a[]\n|y\nendif::[]\n|===", 5, 10);
        assertSpan(spans, "next", 11, 11);
        assertSpan(spans, "after", 14, 14);
    }

    @Test
    void unterminatedConditionalInATableWarns() { // as asciidoctor, the rest of the document is the branch and a warning says so
        final var warnings = new ArrayList<String>();
        final var parser = new Parser(new Parser.Configuration().setWarning(warnings::add));
        final var body = parser.parseBody("""
                |===
                |a
                ifdef::foo[]
                |b
                |===

                after
                """, new Parser.ParserContext(null, null));
        assertEquals(List.of(new Table(List.of(List.of(new Text(List.of(), "a", Map.of()))), Map.of())), body.children());
        assertEquals(List.of("Unterminated preprocessor conditional: 'ifdef::foo[]'"), warnings);

        warnings.clear();
        assertEquals(2, parser.parseBody("""
                |===
                |a
                ifdef::foo[]
                |b
                endif::[]
                |===

                after
                """, new Parser.ParserContext(null, null)).children().size());
        assertEquals(List.of(), warnings);
    }

    @Test
    void blockAttributesInTheLinesOfAHeaderConditional() { // the block attribute line before a section title is given back, as outside a conditional
        final var plain = """
                = Title

                == First

                [role=x]
                para

                == Second
                """;
        final var conditional = """
                = Title
                ifndef::nope[]

                == First

                [role=x]
                para

                == Second
                endif::[]
                """;
        final var expected = new Parser().parse(plain, new Parser.ParserContext(null, null)).body();
        assertEquals(2, expected.children().size());
        assertEquals(expected, new Parser().parse(conditional, new Parser.ParserContext(null, null)).body());
    }

    private List<Element> parseBodyWith(final Map<String, String> attributes, final String content) {
        return new Parser(attributes).parseBody(new Reader(List.of(content.split("\n"))), null).children();
    }

    private void assertSpan(final Map<Element, SourceSpan> spans, final String source, final int start, final int end) {
        assertTrue(
                spans.values().stream().anyMatch(it -> source.equals(it.source()) && it.startLine() == start && it.endLine() == end),
                () -> "missing " + source + " [" + start + "-" + end + "] in " + spans.values());
    }

    @Test
    void macroAfterATextWithAColon() { // the name is the word before the macro colon, not the text before the first colon of the line
        final var body = new Parser().parseBody(new Reader(List.of("Environment variable: env_var_with_copy_button:QUARKUS_HTTP_PORT[]")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "Environment variable: ", Map.of()),
                new Macro("env_var_with_copy_button", "QUARKUS_HTTP_PORT", Map.of(), true)), Map.of())), body.children());
    }

    @Test
    void linksAfterTextsWithAColon() {
        final var body = new Parser().parseBody(new Reader(List.of("Path: link:https://example.com[a], Type: link:https://example.org[b]")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "Path: ", Map.of()),
                new Link("https://example.com", new Text(List.of(), "a", Map.of("nowrap", "true", "", "a")), Map.of("", "a", "nowrap", "true")),
                new Text(List.of(), ", Type: ", Map.of()),
                new Link("https://example.org", new Text(List.of(), "b", Map.of("nowrap", "true", "", "b")), Map.of("", "b", "nowrap", "true"))), Map.of())), body.children());
    }

    @Test
    void markupBetweenAColonAndAMacroIsParsed() { // "10:" used to open the macro, hiding the bold run
        final var body = new Parser().parseBody(new Reader(List.of("At 10:30 we do *this* and link:https://example.com[that].")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "At 10:30 we do ", Map.of()),
                new Text(List.of(BOLD), "this", Map.of()),
                new Text(List.of(), " and ", Map.of()),
                new Link("https://example.com", new Text(List.of(), "that", Map.of("nowrap", "true", "", "that")), Map.of("", "that", "nowrap", "true")),
                new Text(List.of(), ".", Map.of())), Map.of())), body.children());
    }

    @Test
    void macroNameGluedToAWord() { // the name is the whole word run: footnote:[] after a dot is a footnote, hyperlink:[] a macro named hyperlink
        final var body = new Parser().parseBody(new Reader(List.of("name.footnote:[A note.] and hyperlink:https://example.com[x] and doublefootnote:[Twice.]")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "name.", Map.of()),
                new Macro("footnote", "", Map.of("", "A note."), true),
                new Text(List.of(), " and ", Map.of()),
                new Macro("hyperlink", "https://example.com", Map.of("", "x"), true),
                new Text(List.of(), " and ", Map.of()),
                new Macro("doublefootnote", "", Map.of("", "Twice."), true)), Map.of())), body.children());
    }

    @Test
    void macroNameBeforeTheFirstColonOfTheRun() { // the name stands before the first colon, the target holds the next ones
        final var body = new Parser().parseBody(new Reader(List.of("word:link:https://example.com[x]")), null);
        assertEquals(List.of(new Macro("word", "link:https://example.com", Map.of("", "x"), true)), body.children());
    }

    @Test
    void blankTargetMacrosAttributeAddsAName() { // the document lists the macros taking blanks in their target, the others stop at a blank
        final var body = new Parser().parseBody(new Reader(List.of(":blank-target-macros: tooltip", "", "See tooltip:a hint[x] and image:my file.png[alt].")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "See ", Map.of()),
                new Macro("tooltip", "a hint", Map.of("", "x"), true),
                new Text(List.of(), " and image:my file.png[alt].", Map.of())), Map.of())), body.children());
    }

    @Test
    void blankTargetMacrosAttributeEmptied() { // from the parser configuration, an empty list stops every target at a blank
        final var body = new Parser(Map.of("blank-target-macros", "")).parseBody(new Reader(List.of("Note: see image:my file.png[alt] here.")), null);
        assertEquals(List.of(new Text(List.of(), "Note: see image:my file.png[alt] here.", Map.of())), body.children());
    }

    @Test
    void attributeHoldingAMacroAfterAWord() { // the attribute is substituted first, then the glued name is one name; asciidoctor's registry reads footnote
        final var body = new Parser().parseBody(new Reader(List.of(":fn: footnote:[Diataxis.]", "", "The framework{fn} is used.")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "The ", Map.of()),
                new Macro("frameworkfootnote", "", Map.of("", "Diataxis."), true),
                new Text(List.of(), " is used.", Map.of())), Map.of())), body.children());
    }

    @Test
    void nonBreakingSpaceBeforeAMacro() { // not a name character, so it stays in the text
        final var body = new Parser().parseBody(new Reader(List.of("MemorySize link:#memory-size-note[x]")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "MemorySize ", Map.of()),
                new Link("#memory-size-note", new Text(List.of(), "x", Map.of("nowrap", "true", "", "x")), Map.of("", "x", "nowrap", "true"))), Map.of())), body.children());
    }

    @Test
    void macroAfterABoldRun() {
        final var body = new Parser().parseBody(new Reader(List.of("**bold**env_var_with_copy_button:X[]")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(BOLD), "bold", Map.of()),
                new Macro("env_var_with_copy_button", "X", Map.of(), true)), Map.of())), body.children());
    }

    @Test
    void emphasizedWordBeforeAMacro() { // the word used to be written twice, as text and again in the macro name
        final var body = new Parser().parseBody(new Reader(List.of("_Warning_: link:https://example.com[x]")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(ITALIC), "Warning", Map.of()),
                new Text(List.of(), ": ", Map.of()),
                new Link("https://example.com", new Text(List.of(), "x", Map.of("nowrap", "true", "", "x")), Map.of("", "x", "nowrap", "true"))), Map.of())), body.children());
    }

    @Test
    void textWithAColonAndBracketsIsNotAMacro() { // a blank between the colon and the bracket, or no name before the colon
        assertEquals(List.of(new Text(List.of(), "Time: 10:00 [foo] bar", Map.of())),
                new Parser().parseBody(new Reader(List.of("Time: 10:00 [foo] bar")), null).children());
        assertEquals(List.of(new Text(List.of(), "a :b[c] and .:d[e]", Map.of())),
                new Parser().parseBody(new Reader(List.of("a :b[c] and .:d[e]")), null).children());
    }

    @Test
    void hyphensBeforeAMacroNameStayText() { // a name starts with a word character but can hold hyphens and digits
        final var body = new Parser().parseBody(new Reader(List.of("-link:https://example.com[x] and my-macro2:y[z]")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "-", Map.of()),
                new Link("https://example.com", new Text(List.of(), "x", Map.of("nowrap", "true", "", "x")), Map.of("", "x", "nowrap", "true")),
                new Text(List.of(), " and ", Map.of()),
                new Macro("my-macro2", "y", Map.of("", "z"), true)), Map.of())), body.children());
    }

    @Test
    void imageTargetWithABlank() { // image:, icon:, menu: and xref: take blanks in their target, as asciidoctor
        final var body = new Parser().parseBody(new Reader(List.of("Note: see image:my file.png[alt] here.")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "Note: see ", Map.of()),
                new Macro("image", "my file.png", Map.of("", "alt"), true),
                new Text(List.of(), " here.", Map.of())), Map.of())), body.children());
    }

    @Test
    void escapedMacroAfterAText() { // the backslash before the name still escapes the macro
        assertEquals(List.of(new Text(List.of(), "see env_var_with_copy_button:Z[] and footnote:[y] here", Map.of())),
                new Parser().parseBody(new Reader(List.of("see \\env_var_with_copy_button:Z[] and \\footnote:[y] here")), null).children());
    }

    @Test
    void linkTargetWithABlankIsText() { // as in asciidoctor, a link target stops at a blank, so the text stays literal
        final var body = new Parser().parseBody(new Reader(List.of("See link:my file.pdf[the file].")), null);
        assertEquals(List.of(new Text(List.of(), "See link:my file.pdf[the file].", Map.of())), body.children());
    }

    @Test
    void linkTargetWithABlankIsKeptWhenListed() { // the blank-target-macros attribute restores the link for the documents which relied on it
        final var body = new Parser().parseBody(new Reader(List.of(":blank-target-macros: image,icon,menu,xref,link", "", "See link:my file.pdf[the file].")), null);
        assertEquals(List.of(new Paragraph(List.of(
                new Text(List.of(), "See ", Map.of()),
                new Link("my file.pdf", new Text(List.of(), "the file", Map.of("nowrap", "true", "", "the file")), Map.of("", "the file", "nowrap", "true")),
                new Text(List.of(), ".", Map.of())), Map.of())), body.children());
    }
}
