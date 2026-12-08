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
package io.yupiik.asciidoc.parser.descriptionboundary;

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

class IncludedDescriptionPhysicalOriginTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void attachedParentParagraphKeepsItsPhysicalLineAfterProjection(final Parser.SyntaxProfile profile) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var child = "term:: desc\n+\n----\nx\n----\n";
        for (final var prefix : List.of("", "\n")) {
            final var requests = new ArrayList<String>();
            final var spans = new ArrayList<SourceSpan>();
            final var document = parser.parse(prefix + "include::part.adoc[]\nafter\n\n== S\n\nbody",
                    new Parser.ParserContext((target, encoding) -> {
                        requests.add(target);
                        return Optional.of(child.lines().toList());
                    }, (element, span) -> spans.add(span)));
            final var expanded = parser.parse(prefix + child + "after\n\n== S\n\nbody", new Parser.ParserContext(null));
            assertEquals(expanded.body(), document.body());
            assertEquals(html(expanded), html(document));
            assertEquals(List.of("part.adoc"), requests);
            final int line = prefix.isEmpty() ? 2 : 3;
            assertEquals(List.of(new SourceSpan(null, line, line, "after")),
                    spans.stream().filter(span -> "after".equals(span.source())).toList());
        }
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }
}
