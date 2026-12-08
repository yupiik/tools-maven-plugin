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
package io.yupiik.tools.cli.command;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.renderer.Visitor;
import io.yupiik.asciidoc.renderer.uri.DataResolver;
import io.yupiik.asciidoc.renderer.uri.DataUri;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;

import static io.yupiik.tools.cli.launcher.Main.main;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class AsciidocCliCompatibilityTest {
    @Test
    void fqcnVisitorsUseCommandLoaderAndPreserveMetadata(@TempDir final Path dir) throws Exception {
        final var input = dir.resolve("input.adoc");
        final var output = dir.resolve("output.txt");
        Files.writeString(input, "= Extension title\nAda Lovelace <ada@example.test>\nv2.0, 2026-01-02: Reviewed\n:extension-key: header-value\n\nBody.\n");
        final var thread = Thread.currentThread();
        final var previous = thread.getContextClassLoader();
        try {
            thread.setContextClassLoader(new ClassLoader(null) { });
            AsciidocCommand.asciidoc(input, output, MetadataVisitor.class.getName(), null, null,
                    Map.of(), "TEXT", null, "div", true, true, true, false, false,
                    null, null, -1, false, -1, System.out, System.err);
        } finally {
            thread.setContextClassLoader(previous);
        }
        final var text = Files.readString(output);
        assertTrue(text.contains("Extension title"), text);
        assertTrue(text.contains("Lovelace"), text);
        assertTrue(text.contains("Reviewed"), text);
        assertTrue(text.contains("extension-key=header-value"), text);
    }

    @Test
    void customPathResultMustMatchConfiguredOutput(@TempDir final Path dir) throws Exception {
        final var input = dir.resolve("input.adoc");
        final var output = dir.resolve("output.txt");
        Files.writeString(input, "= Path visitor\n:destination: " + output + "\n\nBody.\n");
        main("asciidoc", "--input=" + input, "--output=" + output, "--renderer=" + FileVisitor.class.getName());
        assertEquals("Written by Path visitor", Files.readString(output));
        final var error = assertThrows(IllegalStateException.class, () -> AsciidocCommand.asciidoc(
                input, output, WrongPathVisitor.class.getName(), null, null, Map.of(), "TEXT", null,
                "div", true, true, true, false, false, null, null, -1, false, -1, System.out, System.err));
        assertTrue(error.getMessage().contains("configured output path"), error.getMessage());
        assertEquals("Written by Path visitor", Files.readString(output));
    }

    @Test
    @ResourceLock("SYSTEM_IN")
    void watchReusesResolverAndRecoversWithoutLeakingDocumentAttributes(@TempDir final Path dir) throws Exception {
        final var includes = Files.createDirectories(dir.resolve("includes"));
        final var images = Files.createDirectories(dir.resolve("images"));
        final var input = dir.resolve("input.adoc");
        final var output = dir.resolve("output.html");
        Files.writeString(images.resolve("pixel.svg"), "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1\" height=\"1\"/>");
        Files.writeString(includes.resolve("part.adoc"), "Included {name}.\n\nimage::pixel.svg[]\n");
        Files.writeString(input, "= First\n:name: document\n:only-first:\n\ninclude::part.adoc[]\n");
        final var oldIn = System.in;
        final var errors = new ByteArrayOutputStream();
        try (final var out = new PrintStream(new ByteArrayOutputStream());
             final var err = new PrintStream(errors, true, StandardCharsets.UTF_8);
             final var commands = new ScriptedInput(List.of(() -> {
                 final var html = Files.readString(output);
                 assertTrue(html.contains("Included document."), html);
                 assertEquals(1, Files.readAllLines(images.resolve("lifecycle")).stream().filter("create"::equals).count());
                 Files.writeString(input, "= Broken\n\ntooltip:broken[hint]\n");
             }, () -> {
                 assertTrue(errors.toString(StandardCharsets.UTF_8).contains("Re-rendering failed"));
                 assertTrue(Files.readString(output).contains("Included document."));
                 Files.writeString(input, "= Recovered\n\nifdef::only-first[]\nSTALE ATTRIBUTE\nendif::[]\n\ninclude::part.adoc[]\n");
             }, () -> {
                 final var html = Files.readString(output);
                 assertTrue(html.contains("Included global."), html);
                 assertFalse(html.contains("STALE ATTRIBUTE"), html);
             }))) {
            System.setIn(commands);
            AsciidocCommand.asciidoc(input, output, "html", includes, images,
                    Map.of("name", "global", "data-uri", ""), "FAIL", TrackingResolver.class.getName(),
                    "div", true, true, true, false, false, null, null,
                    60000, false, -1, out, err);
        } finally {
            System.setIn(oldIn);
        }
        final var events = Files.readAllLines(images.resolve("lifecycle"));
        assertEquals(1, events.stream().filter("create"::equals).count());
        assertEquals(List.of("pixel.svg", "pixel.svg"), events.stream().filter("pixel.svg"::equals).toList());
        assertEquals("close", events.get(events.size() - 1));
    }

    public static class MetadataVisitor implements Visitor<String> {
        private String metadata;

        @Override
        public void visit(final Document document) {
            metadata = document.header().toString();
        }

        @Override
        public String result() {
            return metadata;
        }
    }

    public static class FileVisitor implements Visitor<Path> {
        private Path destination;

        @Override
        public void visit(final Document document) {
            destination = Path.of(document.header().attributes().get("destination"));
            try {
                Files.writeString(destination, "Written by Path visitor");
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

    @FunctionalInterface
    private interface Step {
        void run() throws IOException;
    }

    // One command per bulk read prevents BufferedReader read-ahead from running future edits early.
    private static final class ScriptedInput extends InputStream {
        private final List<Step> steps;
        private int index;

        private ScriptedInput(final List<Step> steps) {
            this.steps = steps;
        }

        @Override
        public int read(final byte[] bytes, final int offset, final int length) throws IOException {
            if (index == steps.size()) {
                return -1;
            }
            steps.get(index).run();
            final var command = (++index == steps.size() ? "exit\n" : "refresh\n").getBytes(StandardCharsets.UTF_8);
            if (length < command.length) {
                throw new IOException("Command read buffer too small");
            }
            System.arraycopy(command, 0, bytes, offset, command.length);
            return command.length;
        }

        @Override
        public int read() {
            throw new UnsupportedOperationException("Use bulk reads");
        }
    }
}
