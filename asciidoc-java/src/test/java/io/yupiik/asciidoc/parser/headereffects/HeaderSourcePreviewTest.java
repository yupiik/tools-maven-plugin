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
package io.yupiik.asciidoc.parser.headereffects;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HeaderSourcePreviewTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void includeTargetSeesHeaderCounterBeforeActualCommit(final Parser.SyntaxProfile profile) {
        final var requested = new ArrayList<String>();
        final var spans = new ArrayList<SourceSpan>();
        final var parser = parser(profile, new ArrayList<>());
        final var document = parser.parse(":value: {counter:seq}\ninclude::part-{seq}.adoc[]\n\nnext {counter:seq}",
                new Parser.ParserContext((target, encoding) -> {
                    requested.add(target);
                    return Optional.of(List.of(":included: yes"));
                }, (element, span) -> spans.add(span)));
        assertEquals(List.of("part-1.adoc"), requested);
        assertEquals("1", document.header().attributes().get("value"));
        assertEquals("1", document.header().attributes().get("seq"));
        assertEquals("yes", document.header().attributes().get("included"));
        assertEquals(" <div class=\"paragraph\">\n <p>next 2</p>\n </div>\n", render(document));
        assertEquals(List.of(new SourceSpan(null, 4, 4, "next {counter:seq}")), spans);
        final var next = parser.parse(":value: {counter:seq}\n\nnext {counter:seq}", new Parser.ParserContext(null));
        assertEquals("1", next.header().attributes().get("seq"));
        assertEquals(render(document), render(next));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void conditionalHeaderIncludeReadsCompletedMultilineAssignment(final Parser.SyntaxProfile profile) {
        final var requested = new ArrayList<String>();
        final var document = parser(profile, new ArrayList<>()).parse(
                ":value: start \\\n {counter:seq}\nifdef::seq[]\ninclude::part-{seq}.adoc[]\nendif::[]\n\nnext {counter:seq}",
                new Parser.ParserContext((target, encoding) -> {
                    requested.add(target);
                    return Optional.of(List.of(":included: yes"));
                }));
        assertEquals(List.of("part-1.adoc"), requested);
        assertEquals("start 1", document.header().attributes().get("value"));
        assertEquals("yes", document.header().attributes().get("included"));
        assertEquals(" <div class=\"paragraph\">\n <p>next 2</p>\n </div>\n", render(document));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void previewDoesNotPublishHeaderAssignmentWarnings(final Parser.SyntaxProfile profile) {
        final var warnings = new ArrayList<String>();
        final var document = parser(profile, warnings).parse(
                ":attribute-missing: warn\n:value: {missing}\n\nbody", new Parser.ParserContext(null));
        assertEquals("{missing}", document.header().attributes().get("value"));
        assertEquals(List.of("skipping reference to missing attribute: missing"), warnings);
    }

    private Parser parser(final Parser.SyntaxProfile profile, final List<String> warnings) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile).setWarning(warnings::add));
    }

    private String render(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }
}
