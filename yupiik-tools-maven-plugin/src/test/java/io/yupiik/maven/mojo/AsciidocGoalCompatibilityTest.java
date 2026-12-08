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
package io.yupiik.maven.mojo;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.renderer.Visitor;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.uri.DataResolver;
import io.yupiik.asciidoc.renderer.uri.DataUri;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.codehaus.plexus.classworlds.ClassWorld;
import org.codehaus.plexus.component.configurator.BasicComponentConfigurator;
import org.codehaus.plexus.configuration.xml.XmlPlexusConfiguration;
import org.codehaus.plexus.util.xml.Xpp3DomBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class AsciidocGoalCompatibilityTest {
    @Test
    void realCustomRendererUsesGoalLoaderAndReceivesHeaderMetadata(@TempDir final Path dir) throws Exception {
        final var input = dir.resolve("input.adoc");
        final var output = dir.resolve("output.html");
        Files.writeString(input, "= Extension title\nAda Lovelace <ada@example.test>\nv2.0, 2026-01-02: Reviewed\n:extension-key: header-value\n\nA *rendered* paragraph.\n");
        final var goal = goal(input, output, "<renderer>" + ExtensionRenderer.class.getName() + "</renderer>");
        final var thread = Thread.currentThread();
        final var previous = thread.getContextClassLoader();
        try {
            thread.setContextClassLoader(new ClassLoader(null) { });
            goal.execute();
        } finally {
            thread.setContextClassLoader(previous);
        }
        final var html = Files.readString(output);
        assertTrue(html.contains("<strong>rendered</strong>"), html);
        assertTrue(html.contains("Extension title"), html);
        assertTrue(html.contains("Lovelace"), html);
        assertTrue(html.contains("Reviewed"), html);
        assertTrue(html.contains("extension-key=header-value"), html);
    }

    @Test
    void customPathResultIsNotRewrittenAndWrongPathFails(@TempDir final Path dir) throws Exception {
        final var input = dir.resolve("input.adoc");
        final var output = dir.resolve("output.txt");
        Files.writeString(input, "= Path extension\n:destination: " + output + "\n\nBody.\n");
        goal(input, output, "<renderer>" + PathVisitor.class.getName() + "</renderer>").execute();
        assertEquals("extension-owned bytes", Files.readString(output));
        final var wrong = goal(input, output, "<renderer>" + WrongPathVisitor.class.getName() + "</renderer>");
        final var error = assertThrows(MojoExecutionException.class, wrong::execute);
        assertTrue(error.getMessage().contains("configured output path"), error.getMessage());
        assertEquals("extension-owned bytes", Files.readString(output));
    }

    @Test
    void rendererEndpointsHonorSameResolverAndSeparateRoots(@TempDir final Path dir) throws Exception {
        final var includes = Files.createDirectories(dir.resolve("includes"));
        final var images = Files.createDirectories(dir.resolve("images"));
        final var input = dir.resolve("input.adoc");
        Files.writeString(input, "= Roots\n\ninclude::part.adoc[]\n");
        Files.writeString(includes.resolve("part.adoc"), "Included from the supplied root.\n\nimage::pixel.svg[]\n");
        Files.writeString(images.resolve("pixel.svg"), "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"10\" height=\"10\"><rect width=\"10\" height=\"10\" fill=\"red\"/></svg>");
        final var settings = "<base>" + includes + "</base><assetsBase>" + images + "</assetsBase>" +
                "<dataResolver>" + TrackingResolver.class.getName() + "</dataResolver><attributes><data-uri/></attributes>";
        for (final var renderer : List.of("html", "shower", "pdf")) {
            final var output = dir.resolve("output." + renderer);
            goal(input, output, settings + "<renderer>" + renderer + "</renderer>").execute();
            if ("pdf".equals(renderer)) {
                try (final var pdf = Loader.loadPDF(output.toFile())) {
                    assertTrue(new PDFTextStripper().getText(pdf).contains("Included from the supplied root."));
                }
            } else {
                final var html = Files.readString(output);
                assertTrue(html.contains("Included from the supplied root."), html);
                assertTrue(html.contains("data:image/svg+xml;base64,"), html);
            }
        }
        final var events = Files.readAllLines(images.resolve("lifecycle"));
        assertEquals(3, events.stream().filter("create"::equals).count());
        assertEquals(List.of("pixel.svg", "pixel.svg", "pixel.svg"), events.stream().filter("pixel.svg"::equals).toList());
        assertEquals("close", events.get(events.size() - 1));
    }

    @Test
    void sameConfiguredGoalCanRecoverAndRefreshMetadata(@TempDir final Path dir) throws Exception {
        final var input = dir.resolve("input.adoc");
        final var output = dir.resolve("output.html");
        final var goal = goal(input, output, "<renderer>html</renderer><unknownMacro>FAIL</unknownMacro>" +
                "<attributes><name>global</name></attributes>");
        Files.writeString(input, "= First\n:name: document\n:only-first:\n\nHello {name}.\n");
        goal.execute();
        assertTrue(Files.readString(output).contains("Hello document."));
        Files.writeString(input, "= Broken\n\ntooltip:broken[hint]\n");
        assertThrows(MojoExecutionException.class, goal::execute);
        assertTrue(Files.readString(output).contains("Hello document."));
        Files.writeString(input, "= Recovered\n\nifdef::only-first[]\nSTALE ATTRIBUTE\nendif::[]\n\nHello {name}.\n");
        goal.execute();
        final var html = Files.readString(output);
        assertTrue(html.contains("Hello global."), html);
        assertFalse(html.contains("STALE ATTRIBUTE"), html);
    }

    private AsciidocMojo goal(final Path input, final Path output, final String settings) throws Exception {
        final var goal = new AsciidocMojo();
        final var xml = "<configuration><input>" + input + "</input><output>" + output + "</output>" + settings + "</configuration>";
        try (final var world = new ClassWorld("acceptance", getClass().getClassLoader())) {
            new BasicComponentConfigurator().configureComponent(goal,
                    new XmlPlexusConfiguration(Xpp3DomBuilder.build(new StringReader(xml))), world.getRealm("acceptance"));
        }
        return goal;
    }

    public static class ExtensionRenderer extends AsciidoctorLikeHtmlRenderer {
        private String metadata;

        public ExtensionRenderer() {
            super(new Configuration());
        }

        @Override
        public void visit(final Document document) {
            metadata = document.header().toString();
            super.visit(document);
        }

        @Override
        public String result() {
            return super.result() + "<!-- " + metadata + " -->";
        }
    }

    public static class PathVisitor implements Visitor<Path> {
        private Path destination;

        @Override
        public void visit(final Document document) {
            destination = Path.of(document.header().attributes().get("destination"));
            try {
                Files.writeString(destination, "extension-owned bytes");
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public Path result() {
            return destination;
        }
    }

    public static class WrongPathVisitor implements Visitor<Path> {
        @Override
        public Path result() {
            return Path.of("not-the-output.txt");
        }
    }

    public static class TrackingResolver extends DataResolver {
        private final Path journal;

        public TrackingResolver(final Path base) {
            super(base);
            journal = base.resolve("lifecycle");
            record("create");
        }

        @Override
        public DataUri apply(final String target) {
            record(target);
            return super.apply(target);
        }

        @Override
        public void close() {
            super.close();
            record("close");
        }

        private void record(final String event) {
            try {
                Files.writeString(journal, event + '\n', StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
