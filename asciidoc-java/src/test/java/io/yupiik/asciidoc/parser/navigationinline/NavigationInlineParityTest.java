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
package io.yupiik.asciidoc.parser.navigationinline;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.PassthroughPolicy;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static io.yupiik.asciidoc.model.Text.Style.BOLD;
import static io.yupiik.asciidoc.model.Text.Style.ITALIC;
import static io.yupiik.asciidoc.model.Text.Style.MARK;
import static io.yupiik.asciidoc.model.Text.Style.SUB;
import static io.yupiik.asciidoc.model.Text.Style.SUP;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Exact model observations for inputs independently run with Ruby Asciidoctor 2.0.26. */
class NavigationInlineParityTest {
    private final InlineLeafParser leafParser = new InlineLeafParser();
    @Test
    void arbitraryBackslashesAreNotEscapeSequencesOrWordSeparators() {
        final var source = "In Ruby, '\\n' and \"\\n\" and C:\\tools\\name and \\q.";
        assertEquals(List.of(text(source)), normal(source));
        assertEquals(List.of(text(source)), quotes(source));
    }

    @Test
    void onlyRecognizedSyntaxConsumesAnEscapeAndSourceMacrosStayLiteralInCode() {
        assertEquals(List.of(text("see image:a.png[] and footnote:[y] and +VALUE+ here")),
                normal("see \\image:a.png[] and \\footnote:[y] and \\+VALUE+ here"));
        final var unmatched = "\\q \\\"hello \\#not a span \\*not a span \\[literal]";
        assertEquals(List.of(text(unmatched)), normal(unmatched));
        assertEquals(List.of(quoted(styled(BOLD, "bold"), text(" include::missing.adoc[] ifdef::x[hidden]"))),
                normal("`*bold* include::missing.adoc[] ifdef::x[hidden]`"));
    }

    @Test
    void escapedQuoteMarkersDoNotAcquireSpacesDuringInlineCoalescing() {
        assertEquals(List.of(text("*bold* _italic_ `code` #mark# ^sup^ ~sub~")),
                normal("\\*bold* \\_italic_ \\`code` \\#mark# \\^sup^ \\~sub~"));
        assertEquals(List.of(text("Olaf's desk \u2026\u200b")), normal("Olaf\\'s desk ..."));
    }

    @Test
    void constrainedMarkersCannotOpenOrCloseInsideWords() {
        final var source = "a*b*c a_b_c a`b`c a#b#c";
        assertEquals(List.of(text(source)), normal(source));
        assertEquals(List.of(text(source)), quotes(source));
    }

    @Test
    void unconstrainedPairsAllowBoundarySpacesAndInsideWordSpans() {
        assertEquals(List.of(text("Text "), styled(BOLD, " bold"), text(" "), styled(BOLD, "bold "), text(" "),
                        styled(ITALIC, " italic"), text(" "), styled(ITALIC, "italic "), text(" "),
                        styled(MARK, " mark"), text(" "), styled(MARK, "mark ")),
                normal("Text ** bold** **bold ** __ italic__ __italic __ ## mark## ##mark ##"));
        assertEquals(List.of(text("re"), code("link"), text(" all")), normal("re``link`` all"));
    }

    @Test
    void codeRetainsNestedBoldItalicAndUnconstrainedCharacterSpans() {
        final var expected = List.of(quoted(new Text(List.of(BOLD, ITALIC), "monospace bold italic phrase", Map.of())),
                text(" & "), quoted(new Text(List.of(BOLD, ITALIC), "char", Map.of())), text("acter"),
                quoted(new Text(List.of(BOLD, ITALIC), "s", Map.of())));
        final var source = "`*_monospace bold italic phrase_*` & ``**__char__**``acter``**__s__**``";
        assertEquals(expected, normal(source));
        assertEquals(expected, quotes(source));
    }

    @Test
    void codeRetainsSubscriptAndSuperscriptChildren() {
        final var expected = List.of(quoted(text("E=mc"), styled(SUP, "2"), text(" and H"), styled(SUB, "2"), text("O")));
        assertEquals(expected, normal("`E=mc^2^ and H~2~O`"));
        assertEquals(expected, quotes("`E=mc^2^ and H~2~O`"));
    }

    @Test
    void normalPassthroughContentInsideFormattedCodeRemainsOpaque() {
        assertEquals(List.of(quoted(styled(BOLD, "bold"), text(" "),
                        new Macro("pass", "*literal*", Map.of("pass-subs", "specialcharacters"), true),
                        text(" "), styled(ITALIC, "italic"))),
                normal("`*bold* +*literal*+ _italic_`"));
    }

    @Test
    void smartQuoteSyntaxIsNotMonospaceAndSingleInnerTicksStayLiteral() {
        assertEquals(List.of(text("\u201cend points\u201d")), normal("\"`end points`\""));
        assertEquals(List.of(text("\u201c`end points`\u201d")), normal("\"``end points``\""));
        assertEquals(List.of(text("\u201c"), code("end points"), text("\u201d")), normal("\"```end points```\""));
        assertEquals(List.of(text("\u2018single\u2019 and \u201cdouble\u201d")), normal("'`single`' and \"`double`\""));
    }

    @Test
    void rolesAndEscapedQuotesPreventSmartQuoteRecognition() {
        final var source = "\"[.code]``end points``\" or \\\"``end points``\"";
        final var expected = List.of(text("\""), new Code("end points", Map.of("role", "code"), true, List.of()),
                text("\" or \""), code("end points"), text("\""));
        assertEquals(expected, normal(source));
        assertEquals(expected, quotes(source));
    }

    @Test
    void rolePrefixesBelongToCodeIncludingNestedFormatting() {
        assertEquals(List.of(new Code("end points", Map.of("role", "code"), true, List.of()), text(" and "),
                        new Paragraph(List.of(styled(BOLD, "bold")), Map.of(InlineSource.QUOTED_CODE, "true", "role", "red"))),
                normal("[.code]``end points`` and [.red]`*bold*`"));
    }

    @Test
    void rightApostrophesCannotPairWithLaterCodeOpeners() {
        assertEquals(List.of(text("The \u201900s and werewolves\u2019 desks. The "), code("class"),
                        text("\u2019 static methods, like "), code("glob"), text(".")),
                normal("The `'00s and werewolves`' desks. The ``class```' static methods, like ``glob``."));
        // Quotes alone must leave replacement syntax for the replacements family.
        assertEquals(List.of(text("The "), code("class"), text("`' static methods, like "), code("glob"), text(".")),
                quotes("The ``class```' static methods, like ``glob``."));
    }

    @Test
    void scriptsAreIntrawordButCannotContainWhitespace() {
        final var tail = " x~a b~y x^a b^y ~foo bar ~dummy ^foo bar ^dummy ~a\\ b~ ^a\\ b^";
        final var expected = List.of(text("H"), styled(SUB, "2"), text("O E=mc"), styled(SUP, "2"), text(tail));
        assertEquals(expected, normal("H~2~O E=mc^2^" + tail));
        assertEquals(expected, quotes("H~2~O E=mc^2^" + tail));
        assertEquals(List.of(text("~a\nb~ ^a\nb^")), quotes("~a\nb~ ^a\nb^"));
    }

    @Test
    void hashesInsidePassthroughsCannotCloseTheOuterHighlight() {
        assertEquals(List.of(new Paragraph(List.of(quoted(
                        new Macro("pass", "CB###2", Map.of("pass-subs", "specialcharacters"), true))), Map.of("MARK", "")), text(" and "),
                        new Paragraph(List.of(quoted(
                                new Macro("pass", "CB###3", Map.of("pass-subs", "specialcharacters"), true))), Map.of("MARK", ""))),
                normal("#`+CB###2+`# and #`+CB###3+`#"));
        assertEquals(List.of(new Paragraph(List.of(quoted(
                        new Macro("pass", "CB###2", Map.of("pass-subs", "specialcharacters"), true))), Map.of("MARK", "", "role", "red"))),
                normal("[.red]#`+CB###2+`#"));
    }

    @Test
    void quoteParsingPreservesOriginalPassthroughProvenanceNotGeneratedPluses() {
        final var source = "`*bold* +*literal*+ _italic_`";
        final var original = InlineSource.extract(source, new TextScanner());
        assertEquals(List.of(quoted(styled(BOLD, "bold"), text(" "),
                        new Text(List.of(), "+*literal*+", Map.of(InlineSource.OPAQUE_SIGNS, "1")),
                        text(" "), styled(ITALIC, "italic"))),
                leafParser.parse(original, Family.QUOTES, Map.of()));
        assertEquals(List.of(quoted(styled(BOLD, "bold"), text(" +"), styled(BOLD, "literal"), text("+ "), styled(ITALIC, "italic"))),
                leafParser.parse(InlineSource.literal(source), Family.QUOTES, Map.of()));
    }

    @Test
    void macrosOnlyDoesNotRecognizeAnyNewQuoteSyntax() {
        final var source = "\"`end points`\" a#b#c H~2~O `*_bold italic_*`";
        assertEquals(List.of(text(source)), leafParser.parse(source, Family.MACROS, Map.of(), PassthroughPolicy.LITERAL));
    }

    private List<Element> normal(final String source) {
        final var children = new Parser().parseBody(source, new Parser.ParserContext(null)).children();
        return children.size() == 1 && children.get(0) instanceof Paragraph p && p.options().isEmpty() ? p.children() : children;
    }

    private List<Element> quotes(final String source) {
        return leafParser.parse(source, Family.QUOTES, Map.of(), PassthroughPolicy.EXTRACT);
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private Text styled(final Text.Style style, final String value) {
        return new Text(List.of(style), value, Map.of());
    }

    private Code code(final String value) {
        return new Code(value, Map.of(), true, List.of());
    }

    private Paragraph quoted(final Element... children) {
        return new Paragraph(List.of(children), Map.of(InlineSource.QUOTED_CODE, "true"));
    }
}
