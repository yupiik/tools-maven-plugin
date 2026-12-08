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
package io.yupiik.asciidoc.parser.citipboundary;

import io.yupiik.asciidoc.model.Admonition;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.OrderedList;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CiTipBoundaryTest {
    // Public kubernetes-java-descriptors ba57cb9, ci-setup.adoc:190-211 and both partials.
    // Keep the missing blank before [source,java] and the first included blank after import.
    private static final String CI_SOURCE = """
            TIP: a way to write the script as a standard Java code with classes and a final standard main class (`Runner`). This will enable you to setup the dependencies in your IDE and run the main as a standard class (ensure to name your file `<scriptname>.java`).
            Then to execute it through JShell - where `/exit` is needed - use this command: `echo 'Runner.main();/exit' | jshell --class-path .... --startup <scriptname>.java`.
            This will automatically load your script and exeute the main before exiting the shell.
            [source,java]
            ----
            include::{partialsdir}/ci.jshell.main.java[]
            ----

            == JBang Setup

            link:https://www.jbang.dev/[JBang] can also be used to generate your descriptors.
            Here is a script directly runnable with one of these runner:

            * From Maven/Gradle
            * From the command line if you installed `jbang` (either making your script executable - `///usr/bin/env jbang "$0" "$@" ; exit $?` or using `jbang $script`),
            * From `jbang-actions` (Github Actions integration)

            [source,java]
            .descriptors.generator.java
            ----
            include::{partialsdir}/ci.jbang.java[]
            ----
            """;
    private static final String JSHELL = """
            import io.yupiik.kubernetes.bindings.v1_24_3.v1.*;

            class Generator {
                public void generate() {
                    final var output = Files.createDirectories(Path.of("target/k8s-descriptors"));

                    final var deployment = new Deployment()
                            .spec(new DeploymentSpec()
                                    /* ... */);

                    Files.writeString(
                            output.resolve("my-deployment.json"),
                            deployment.asJson());
                }
            }

            class Runner { // enables to code in an IDE even if not needed by JShell
                public static void main(final String... args) throws Exception {
                    new Generator().generate();
                }
            }
            """;
    private static final String JBANG = """
            //DEPS io.yupiik.kubernetes:kubernetes-java-1.35.x:1.0.2-SNAPSHOT

            import io.yupiik.kubernetes.bindings.v1_24_3.v1.*;
            import java.io.*;
            import java.nio.file.*;

            class Generator {
                public static void main(final String... args) throws IOException {
                    final var output = Files.createDirectories(Path.of("target/k8s-descriptors"));

                    final var deployment = new Deployment()
                            .spec(new DeploymentSpec()
                                /*...*/);

                    Files.writeString(
                            output.resolve("my-deployment.json"),
                            deployment.asJson());
                }
            }
            """;

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void actualCiTipLeavesBothIncludedJavaListingsAndJBangBlocksIntact(final Parser.SyntaxProfile profile) {
        final var root = Path.of("virtual", "ci-setup.adoc");
        final var partials = Path.of("virtual", "_partials");
        final var calls = new ArrayList<String>();
        final var spans = new IdentityHashMap<Element, List<SourceSpan>>();
        final RelativeContentResolver resolver = (parent, reference, charset) -> {
            assertEquals(root, parent);
            calls.add(reference);
            return switch (reference) {
                case "_partials/ci.jshell.main.java" -> Optional.of(new RelativeContentResolver.Resolved(
                        partials.resolve("ci.jshell.main.java"), JSHELL.lines().toList()));
                case "_partials/ci.jbang.java" -> Optional.of(new RelativeContentResolver.Resolved(
                        partials.resolve("ci.jbang.java"), JBANG.lines().toList()));
                default -> throw new IllegalArgumentException(reference);
            };
        };
        final var document = new Parser(new Parser.Configuration().setSyntaxProfile(profile)
                .setGlobalAttributes(Map.of("partialsdir", "_partials")))
                .parse(root, CI_SOURCE.lines().toList(), new Parser.ParserContext(resolver,
                        (element, span) -> spans.computeIfAbsent(element, key -> new ArrayList<>()).add(span)));
        assertEquals(List.of("_partials/ci.jshell.main.java", "_partials/ci.jbang.java"), calls);
        final var body = document.body().children();
        assertEquals(3, body.size());
        final var tip = assertInstanceOf(Admonition.class, body.get(0));
        assertEquals(Admonition.Level.TIP, tip.level());
        assertEquals("simple", tip.options().get("content-model"));
        assertTrue(text(tip.content()).contains("This will automatically load your script and exeute the main before exiting the shell."));
        assertFalse(text(tip.content()).contains("[source,java]"));
        final var jshell = assertInstanceOf(Code.class, body.get(1));
        assertEquals(JSHELL, jshell.value());
        assertEquals("java", jshell.options().get("language"));
        assertFalse(jshell.inline());
        final var section = assertInstanceOf(Section.class, body.get(2));
        assertEquals(2, section.level());
        assertEquals("JBang Setup", text(section.title()));
        assertEquals(3, section.children().size());
        final var introduction = assertInstanceOf(Paragraph.class, section.children().get(0));
        final var link = assertInstanceOf(Link.class, introduction.children().get(0));
        assertEquals("https://www.jbang.dev/", link.url());
        final var list = assertInstanceOf(UnOrderedList.class, section.children().get(1));
        assertEquals(3, list.children().size());
        assertEquals("From Maven/Gradle", text(list.children().get(0)));
        final var jbang = assertInstanceOf(Code.class, section.children().get(2));
        assertEquals(JBANG, jbang.value());
        assertEquals("java", jbang.options().get("language"));
        assertEquals("descriptors.generator.java", jbang.options().get("title"));
        // SourceSpan reports the first contiguous physical-file run: the parent opening
        // fence precedes the included payload. It must not be attributed to the TIP.
        assertEquals(List.of(new SourceSpan(root, 5, 5, "----")), spans.get(jshell));
        assertEquals(List.of(new SourceSpan(root, 20, 20, "----")), spans.get(jbang));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void ordinaryMultilineTipStillFoldsUntilBlank(final Parser.SyntaxProfile profile) {
        final var body = parse(profile, "TIP: first line\nsecond line\nthird line\n\nafter").body().children();
        assertEquals(2, body.size());
        final var tip = assertInstanceOf(Admonition.class, body.get(0));
        assertEquals("first line\nsecond line\nthird line", text(tip.content()));
        assertEquals("after", text(body.get(1)));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void metadataAndFenceLookingProseIsNotABlockBoundary(final Parser.SyntaxProfile profile) {
        final var prose = "first line\n[source,java] is a label, not block metadata\n---- is not a fence\nlast line";
        final var body = parse(profile, "TIP: " + prose).body().children();
        assertEquals(1, body.size());
        assertEquals(prose, text(assertInstanceOf(Admonition.class, body.get(0)).content()));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void directFenceAndTitleMetadataRemainOwnedByFollowingBlock(final Parser.SyntaxProfile profile) {
        for (final var metadata : List.of("", ".Following code\n", "[source,{lang},role=following]\n")) {
            final var document = new Parser(new Parser.Configuration().setSyntaxProfile(profile)
                    .setGlobalAttributes(Map.of("lang", "java"))).parse(
                    "TIP: first\nsecond\n" + metadata + "----\nimport java.nio.file.*;\n\nclass Runner {}\n----\n\n== Next\n\n* runnable",
                    new Parser.ParserContext(null));
            final var body = document.body().children();
            assertEquals(3, body.size());
            assertEquals("first\nsecond", text(assertInstanceOf(Admonition.class, body.get(0)).content()));
            final var code = assertInstanceOf(Code.class, body.get(1));
            assertEquals("import java.nio.file.*;\n\nclass Runner {}\n", code.value());
            if (metadata.startsWith(".")) {
                assertEquals("Following code", code.options().get("title"));
            } else if (metadata.startsWith("[")) {
                assertEquals("java", code.options().get("language"));
                assertEquals("following", code.options().get("role"));
            }
            final var next = assertInstanceOf(Section.class, body.get(2));
            assertEquals("Next", text(next.title()));
            assertInstanceOf(UnOrderedList.class, next.children().get(0));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void explicitlyAttachedCodeAndDelimitedAdmonitionAreUnchanged(final Parser.SyntaxProfile profile) {
        final var attached = parse(profile, "[TIP]\n====\n[source,java]\n----\nimport java.nio.file.*;\n\nclass Runner {}\n----\n====");
        final var attachedTip = assertInstanceOf(Admonition.class, attached.body().children().get(0));
        assertEquals(1, attached.body().children().size());
        assertEquals(Admonition.Level.TIP, attachedTip.level());
        assertEquals("import java.nio.file.*;\n\nclass Runner {}\n", assertInstanceOf(Code.class, attachedTip.content()).value());

        final var compound = parse(profile, "[TIP]\n====\nfirst paragraph\n\n[source,java]\n----\nimport java.nio.file.*;\n\nclass Runner {}\n----\n====");
        assertEquals(1, compound.body().children().size());
        final var tip = assertInstanceOf(Admonition.class, compound.body().children().get(0));
        final var content = assertInstanceOf(Paragraph.class, tip.content());
        assertEquals(2, content.children().size());
        assertEquals("first paragraph", text(content.children().get(0)));
        assertEquals("import java.nio.file.*;\n\nclass Runner {}\n", assertInstanceOf(Code.class, content.children().get(1)).value());
        assertFalse(tip.options().containsKey("content-model"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void ordinaryNonemptyParagraphKeepsDotTextBeforeAFence(final Parser.SyntaxProfile profile) {
        final var body = parse(profile, "ordinary prose\n.Not listing metadata\n----\ncode\n----").body().children();
        assertEquals(2, body.size());
        assertEquals(new Text(List.of(), "ordinary prose\n.Not listing metadata", Map.of()), body.get(0));
        final var code = assertInstanceOf(Code.class, body.get(1));
        assertEquals("code\n", code.value());
        assertFalse(code.options().containsKey("title"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void listMarkerTrailingSpacesKeepCompactDotContinuation(final Parser.SyntaxProfile profile) {
        for (final var marker : List.of("*", "-", ".")) {
            final var body = parse(profile, marker + " line  \n.dot text").body().children();
            assertEquals(1, body.size());
            final var items = marker.equals(".") ? assertInstanceOf(OrderedList.class, body.get(0)).children() :
                    assertInstanceOf(UnOrderedList.class, body.get(0)).children();
            assertEquals(List.of(new Text(List.of(), "line\n.dot text", Map.of())), items);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void listHardBreakKeepsDotTextWithOrWithoutSkippedComment(final Parser.SyntaxProfile profile) {
        for (final var comment : List.of("", "// skip\n")) {
            final var body = parse(profile, "* line +\n" + comment + ".dot text").body().children();
            assertEquals(1, body.size());
            final var list = assertInstanceOf(UnOrderedList.class, body.get(0));
            assertEquals(List.of(new Paragraph(List.of(new Text(List.of(), "line", Map.of()), new LineBreak(),
                    new Text(List.of(), ".dot text", Map.of())), Map.of())), list.children());
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void repeatedDotHardBreakKeepsLogicalItemAndPhysicalSource(final Parser.SyntaxProfile profile) {
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var reader = new Reader(List.of("... .gitignore +", ".not-a-title", "... sibling", "", "after"), null, spans::put);
        final var body = new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parseBody(reader, null).children();
        final var item = new Paragraph(List.of(new Text(List.of(), ".gitignore", Map.of()), new LineBreak(),
                new Text(List.of(), ".not-a-title", Map.of())), Map.of());
        assertEquals(List.of(new OrderedList(List.of(item, new Text(List.of(), "sibling", Map.of())), Map.of("style", "lowerroman")),
                new Text(List.of(), "after", Map.of())), body);
        final var list = assertInstanceOf(OrderedList.class, body.get(0));
        assertEquals(new SourceSpan(null, 1, 3, "... .gitignore +\n.not-a-title\n... sibling"), spans.get(list));
        assertEquals(".gitignore +\n.not-a-title", spans.get(list.children().get(0)).source());
        assertEquals(5, spans.get(body.get(1)).startLine());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void captionHardBreakDotTextDoesNotStealFollowingLiteralOrList(final Parser.SyntaxProfile profile) {
        final var body = parse(profile, "Caption +\n.not a block title\n\n .indented\n\n...\n\n. A numbered item").body().children();
        assertEquals(4, body.size());
        assertEquals(new Paragraph(List.of(new Text(List.of(), "Caption", Map.of()), new LineBreak(),
                new Text(List.of(), ".not a block title", Map.of())), Map.of()), body.get(0));
        assertEquals(".indented", assertInstanceOf(Listing.class, body.get(1)).value());
        assertInstanceOf(Text.class, body.get(2));
        final var list = assertInstanceOf(OrderedList.class, body.get(3));
        assertEquals(List.of(new Text(List.of(), "A numbered item", Map.of())), list.children());
    }

    private Document parse(final Parser.SyntaxProfile profile, final String source) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source, new Parser.ParserContext(null));
    }

    private String text(final Element element) {
        if (element instanceof Text text) {
            return text.value();
        }
        if (element instanceof Paragraph paragraph) {
            final var result = new StringBuilder();
            paragraph.children().forEach(child -> result.append(text(child)));
            return result.toString();
        }
        if (element instanceof Code code && code.inline()) {
            return code.value();
        }
        throw new IllegalArgumentException("Not inline text: " + element);
    }
}
