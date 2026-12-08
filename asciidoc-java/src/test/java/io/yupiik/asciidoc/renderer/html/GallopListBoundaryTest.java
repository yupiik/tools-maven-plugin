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
package io.yupiik.asciidoc.renderer.html;

import io.yupiik.asciidoc.model.Admonition;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GallopListBoundaryTest {
    @Test
    void actualGallopAwaitPrincipalAndPhysicalTail() {
        // Gallop fdb73e0, getting-started.adoc:41-44, verbatim selected source.
        // No dependency on the local .yca evidence tree at test execution time.
        final var source = """
                - `await <id>`: synchronization point for all the submitted tasks, will force gallop to not accept any new task until it is started again.
                * id: identifier of the gallop process, you can use `$$` to get the script pid (recommended)
                ex: $ gallop await
                NOTE: it is a blocking operation.
                """;
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var document = parse(profile, source);
            final var list = assertInstanceOf(UnOrderedList.class, document.body().children().get(0));
            assertEquals(1, list.children().size());
            final var principal = assertInstanceOf(Paragraph.class, list.children().get(0));
            final var nested = assertInstanceOf(UnOrderedList.class, principal.children().get(principal.children().size() - 1));
            assertEquals(1, nested.children().size());
            assertEquals(0, admonitions(list));
            assertEquals("""
                     <div class="ulist">
                     <ul>
                      <li>
                       <p><code>await &lt;id&gt;</code>: synchronization point for all the submitted tasks, will force gallop to not accept any new task until it is started again.</p>
                     <div class="ulist">
                     <ul>
                      <li>
                       <p>id: identifier of the gallop process, you can use <code>$$</code> to get the script pid (recommended)
                    ex: $ gallop await
                    NOTE: it is a blocking operation.</p>
                      </li>
                     </ul>
                     </div>
                      </li>
                     </ul>
                     </div>
                    """, html(document), profile.name());
        }
    }

    @Test
    void actualGallopStartPrincipalKeepsAllInlineFragmentsBeforeChildren() {
        // Gallop fdb73e0, getting-started.adoc:34-38, verbatim selected source.
        // Shell-dollar grammar at lines 39/48 belongs to the concurrent inline worker.
        final var source = """
                - `start <id> <concurrency> <timeout in seconds> <check exit code>`: starts gallop background process for the enclosing script. It will stop when `gallop await` is called and all tasks are done or when the timeout is reached.
                * id: identifier of the gallop process, you can use `$$` to get the script pid (recommended)
                * concurrency: how many tasks can be executed concurrently (matches a number of threads internally)
                * timeout in seconds: the timeout gallop can stay alive, negative or zero means infinite (not recommended)
                * check exit code: `true` or `false`, if `true` it will check the exit code of `exec` command is `0`
                """;
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var document = parse(profile, source);
            final var list = assertInstanceOf(UnOrderedList.class, document.body().children().get(0));
            final var principal = assertInstanceOf(Paragraph.class, list.children().get(0));
            final var nested = assertInstanceOf(UnOrderedList.class, principal.children().get(principal.children().size() - 1));
            assertEquals(4, nested.children().size());
            final var rendered = html(document);
            assertTrue(rendered.contains("   <p><code>start &lt;id&gt; &lt;concurrency&gt; &lt;timeout in seconds&gt; &lt;check exit code&gt;</code>: starts gallop background process for the enclosing script. It will stop when <code>gallop await</code> is called and all tasks are done or when the timeout is reached.</p>\n <div class=\"ulist\">"), rendered);
            assertTrue(rendered.contains("<p>check exit code: <code>true</code> or <code>false</code>, if <code>true</code> it will check the exit code of <code>exec</code> command is <code>0</code></p>"), rendered);
            assertEquals(0, admonitions(list));
        }
    }

    @Test
    void inlineCodePrincipalBeforeNestedList() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var document = parse(profile, "- `start <id>`: starts when `gallop await` is called.\n* id: identifier\n");
            assertEquals(listHtml("<code>start &lt;id&gt;</code>: starts when <code>gallop await</code> is called.",
                    textListHtml("id: identifier")), html(document));
        }
    }

    @Test
    void unseparatedNoteIsInlineContinuationRatherThanAnAdmonition() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var document = parse(profile, "* id: use `pid`\nex: example\nNOTE: keep this literal continuation.\n");
            assertEquals(0, admonitions(document.body().children().get(0)));
            assertEquals(listHtml("id: use <code>pid</code>\nex: example\nNOTE: keep this literal continuation.", ""), html(document));
        }
    }

    @Test
    void realAdmonitionsStillDispatchAtBlankAndExplicitAttachmentBoundaries() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var detached = parse(profile, "* item\n\nNOTE: detached note\n");
            assertEquals(2, detached.body().children().size());
            assertInstanceOf(UnOrderedList.class, detached.body().children().get(0));
            assertInstanceOf(Admonition.class, detached.body().children().get(detached.body().children().size() - 1));
            final var detachedHtml = html(detached);
            assertTrue(detachedHtml.contains(" </ul>\n </div>\n <div class=\"admonitionblock note\">"), detachedHtml);
            assertFalse(detachedHtml.contains("NOTE: detached note"));

            for (final var separator : List.of("+\n", "+\n\n")) {
                final var attached = parse(profile, "* item\n" + separator + "NOTE: attached note\n");
                assertEquals(1, attached.body().children().size());
                final var list = assertInstanceOf(UnOrderedList.class, attached.body().children().get(0));
                final var item = assertInstanceOf(Paragraph.class, list.children().get(0));
                assertInstanceOf(Admonition.class, item.children().get(item.children().size() - 1));
                assertEquals(1, admonitions(list));
                final var rendered = html(attached);
                assertTrue(rendered.contains("   <p>item</p>\n <div class=\"admonitionblock note\">"), rendered);
                assertTrue(rendered.contains("attached note"), rendered);
                assertFalse(rendered.contains("NOTE: attached note"));
                assertTrue(rendered.indexOf("admonitionblock note") < rendered.indexOf("  </li>"), rendered);
            }
        }
    }

    @Test
    void manualFlatAndWrappedPrincipalsKeepRealFollowingParagraphsSeparate() {
        final var inline = List.<Element>of(code("start"), text(": wait for "), code("await"), text(" now."));
        final var nested = new UnOrderedList(List.of(text("child")), Map.of());
        final var following = new Paragraph(List.of(text("separate block")), Map.of());
        final var flat = new Paragraph(List.of(inline.get(0), inline.get(1), inline.get(2), inline.get(3), nested, following), Map.of());
        final var wrapped = new Paragraph(List.of(new Paragraph(inline, Map.of()), nested, following), Map.of());
        final var expected = listHtml("<code>start</code>: wait for <code>await</code> now.",
                textListHtml("child") + " <div class=\"paragraph\">\n <p>separate block</p>\n </div>\n");
        assertEquals(expected, html(manual(flat)));
        assertEquals(expected, html(manual(wrapped)));
        // A principal with no nested block follows the unchanged all-inline path.
        assertEquals(listHtml("<code>start</code>: wait for <code>await</code> now.", ""),
                html(manual(new Paragraph(inline, Map.of()))));
    }

    private Document parse(final Parser.SyntaxProfile profile, final String source) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile))
                .parse(source, new Parser.ParserContext(null));
    }

    private Document manual(final Element item) {
        final var empty = parse(Parser.SyntaxProfile.ASCIIDOCTOR, "");
        return new Document(empty.header(), new Body(List.of(new UnOrderedList(List.of(item), Map.of()))));
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private String listHtml(final String principal, final String blocks) {
        return " <div class=\"ulist\">\n <ul>\n  <li>\n   <p>" + principal + "</p>\n" + blocks +
                "  </li>\n </ul>\n </div>\n";
    }

    private String textListHtml(final String principal) {
        return " <div class=\"ulist\">\n <ul>\n  <li>\n <p>" + principal + "</p>\n  </li>\n </ul>\n </div>\n";
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private Code code(final String value) {
        return new Code(value, Map.of(), true, List.of());
    }

    private int admonitions(final Element element) {
        if (element instanceof Admonition) {
            return 1;
        }
        if (element instanceof Paragraph paragraph) {
            return paragraph.children().stream().mapToInt(this::admonitions).sum();
        }
        if (element instanceof UnOrderedList list) {
            return list.children().stream().mapToInt(this::admonitions).sum();
        }
        return 0;
    }
}
