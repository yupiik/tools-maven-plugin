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
package io.yupiik.asciidoc.parser.passcontainercompletion;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.OrderedList;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.PassthroughBlock;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class PassListBoundaryTest {
    @TestFactory
    Stream<DynamicTest> parsedPassRetainsItsPayloadAndTheListOwnsItsClosingBoundary() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of("*", ".").flatMap(marker ->
                IntStream.rangeClosed(0, 2).mapToObj(blanks -> DynamicTest.dynamicTest(profile + ":" + marker + ":" + blanks, () -> {
                    final var source = marker + " item\n+\n++++\ntext\n" + "\n".repeat(blanks) + "++++";
                    final var document = new Parser(new Parser.Configuration().setSyntaxProfile(profile))
                            .parse(source, new Parser.ParserContext(null));
                    assertEquals(1, document.body().children().size());
                    final var list = document.body().children().get(0);
                    final var items = list instanceof UnOrderedList unordered ? unordered.children() :
                            assertInstanceOf(OrderedList.class, list).children();
                    assertEquals(1, items.size());
                    final var item = assertInstanceOf(Paragraph.class, items.get(0));
                    assertEquals(2, item.children().size());
                    final var pass = assertInstanceOf(PassthroughBlock.class, item.children().get(1));
                    assertEquals("text", pass.value());
                    assertEquals(Map.of(), pass.options());
                    final var open = "*".equals(marker) ? " <div class=\"ulist\">\n <ul>\n" :
                            " <div class=\"olist arabic\">\n <ol class=\"arabic\">\n";
                    final var close = "*".equals(marker) ? " </ul>\n" : " </ol>\n";
                    assertEquals(open + "  <li>\n   <p>item</p>\ntext\n  </li>\n" + close + " </div>\n", html(document));
                    assertEquals("text", pass.value());
                }))));
    }

    @TestFactory
    Stream<DynamicTest> standaloneParsedAndManualPassFramingRemainDistinctWithoutChangingRecordEquality() {
        return Stream.of(Parser.SyntaxProfile.values()).map(profile -> DynamicTest.dynamicTest(profile.name(), () -> {
            final var document = new Parser(new Parser.Configuration().setSyntaxProfile(profile))
                    .parse("++++\ntext\n++++", new Parser.ParserContext(null));
            final var pass = assertInstanceOf(PassthroughBlock.class, document.body().children().get(0));
            final var manualPass = new PassthroughBlock(pass.value(), Map.copyOf(pass.options()));
            final var manual = new Document(document.header(), new Body(List.of(manualPass)));
            assertEquals(pass, manualPass);
            assertEquals(pass.hashCode(), manualPass.hashCode());
            assertEquals("text", html(document));
            assertEquals("\ntext\n", html(manual));
        }));
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }
}
