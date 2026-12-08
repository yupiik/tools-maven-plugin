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
package io.yupiik.asciidoc.conformance.python;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;
import static java.util.stream.Collectors.toSet;

/** Offline integrity and recorded observations by default; never installs or downloads a processor. */
class PythonOracleTest {
    private static final String BASE = "/conformance/python/";
    private static final String WHEEL = "3f277a636b617c9ce7e0b87bcaea51f144500e9a5c8a6488421ee24594850d40";
    private static final Pattern SAFE_ID = Pattern.compile("[a-z0-9-]+");

    @Test
    void offlineIntegrity() throws Exception {
        final var manifest = properties(bytes("manifest.properties"));
        assertEquals("1", manifest.getProperty("schema"));
        assertEquals("10.2.1", manifest.getProperty("python.version"));
        assertEquals("21e33efe96ba9a51d99d1150691dae750afd6ed1", manifest.getProperty("python.commit"));
        assertEquals(WHEEL, manifest.getProperty("python.wheel.sha256"));
        assertEquals("2.0.26", manifest.getProperty("ruby.version"));
        assertEquals("0b99b39c9df884d4aec13bba45f03cdbab505769", manifest.getProperty("ruby.commit"));
        assertEquals(manifest.getProperty("capture.runner.sha256"), hash(bytes("capture.rb")));
        assertEquals("Python 3.14.8", properties(bytes("runtime.properties")).getProperty("python.version"));
        final var ids = csv(manifest.getProperty("ids"));
        final var captures = csv(manifest.getProperty("captures"));
        assertEquals(34, ids.size());
        assertEquals(ids.size(), new HashSet<>(ids).size());
        assertEquals(103, captures.size());
        assertEquals(captures.size(), new HashSet<>(captures).size());
        var blocked = 0;
        for (final var id : ids) {
            assertTrue(SAFE_ID.matcher(id).matches());
            assertEquals(manifest.getProperty(id + ".source.sha256"), hash(bytes("inputs/" + id + "/case.adoc")), id);
            for (final var file : csv(manifest.getProperty(id + ".files"))) {
                assertFalse(file.contains("/"));
                assertFalse(file.contains("\\"));
                assertFalse(file.startsWith("."));
                assertEquals(manifest.getProperty(id + ".file." + file + ".sha256"), hash(bytes("inputs/" + id + '/' + file)));
            }
            if ("BLOCKED".equals(manifest.getProperty(id + ".status"))) {
                blocked++;
                assertFalse(manifest.getProperty(id + ".reason").isBlank());
                assertTrue(captures.stream().noneMatch(key -> key.startsWith(id + "--")));
            } else {
                assertEquals("CAPTURED", manifest.getProperty(id + ".status"));
                for (final var profile : List.of("python-html5-fragment", "python-xhtml11-fragment", "ruby-html5-fragment")) {
                    assertTrue(captures.contains(id + "--" + profile), id);
                }
            }
        }
        assertEquals(3, blocked, "Blocked probes are not passes and have no captured golden");
        for (final var key : captures) {
            final var capture = properties(bytes("captures/" + key + "/capture.properties"));
            final var id = capture.getProperty("id");
            assertTrue(ids.contains(id));
            assertEquals(key, id + "--" + capture.getProperty("profile"));
            assertTrue(List.of("html5", "xhtml11").contains(capture.getProperty("backend")));
            assertTrue(List.of("true", "false").contains(capture.getProperty("standalone")));
            assertTrue(List.of("", "product=external", "attribute-missing=drop-line", "compat-mode=").contains(capture.getProperty("attributes")));
            assertEquals(manifest.getProperty(id + ".source.sha256"), capture.getProperty("source.sha256"));
            assertEquals(capture.getProperty("stdout.sha256"), hash(bytes("captures/" + key + "/stdout.html")), key);
            assertEquals(capture.getProperty("stderr.sha256"), hash(bytes("captures/" + key + "/stderr.txt")), key);
            assertTrue(Long.parseLong(capture.getProperty("duration.nanos")) > 0);
            assertTrue(capture.getProperty("command").contains("--unshare-net"));
            assertFalse(capture.getProperty("command").contains("--filter"));
            assertTrue(capture.getProperty("environment").contains("HOME=/home/oracle"));
            if (key.startsWith("counter2-silent--python-safe") || key.equals("html-xhtml-contract--ruby-html5-standalone")) {
                assertEquals("1", capture.getProperty("exit"));
                assertTrue(capture.getProperty("evidence").startsWith("FAILED"));
            } else {
                assertEquals("0", capture.getProperty("exit"), key);
                assertEquals("OBSERVED", capture.getProperty("evidence"));
            }
            if (capture.getProperty("processor").equals("ruby-asciidoctor") && capture.getProperty("exit").equals("0")) {
                final var processor = properties(bytes("captures/" + key + "/processor.properties"));
                assertEquals("2.0.26", processor.getProperty("version"));
                assertEquals("SAFE", processor.getProperty("safe"));
                assertEquals(capture.getProperty("source.sha256"), processor.getProperty("source.sha256"));
                final var compat = key.contains("--ruby-compat") || id.equals("setext-title-mode");
                assertEquals(Boolean.toString(compat), processor.getProperty("compat_mode"), key);
            }
        }
    }

    @Test
    void recordedDialectDifferencesAreNotByteParity() throws Exception {
        assertFalse(html("missing-physical-line", "python-html5-fragment").contains("{missing}"));
        assertTrue(html("missing-physical-line", "ruby-html5-fragment").contains("before {missing} after"));
        assertTrue(html("missing-before-counter-side-effect", "python-html5-fragment").contains("next 1"));
        assertTrue(html("missing-before-counter-side-effect", "ruby-drop-line").contains("next 2"), "Drop-line alone does not reproduce Python counter ordering");
        assertTrue(html("unset-prefix", "python-html5-fragment").contains(":!a:"));
        assertTrue(html("unset-prefix", "ruby-html5-fragment").contains("UNSET"));
        for (final var profile : List.of("python-html5-fragment", "ruby-html5-fragment")) {
            assertTrue(html("counter2-silent", profile).contains("xy 2"));
            assertTrue(html("counter-alpha-reseed", profile).contains("A B"));
            assertTrue(html("include-lines-quoted", profile).contains("<pre>two\nthree\nfive</pre>"));
            assertTrue(html("table-header-span-alignment", profile).contains("colspan=\"2\""));
            assertTrue(html("table-header-span-alignment", profile).contains("rowspan=\"2\""));
        }
        assertTrue(html("counter2-only-line", "python-html5-fragment").contains("before\n\nafter 2"));
        assertTrue(html("counter2-only-line", "ruby-html5-fragment").contains("before\nafter 2"));
        assertTrue(html("plus-formatting", "python-html5-fragment").contains("<span class=\"monospaced\">value</span>"));
        assertTrue(html("plus-formatting", "ruby-html5-fragment").contains("{product} *bold*"));
        assertTrue(html("plus-formatting", "ruby-compat").contains("<code>value</code>"));
        assertTrue(html("apostrophe-quote-families", "python-html5-fragment").contains("<em>word</em> &#8216;single&#8217; &#8220;double&#8221;"));
        assertTrue(html("bare-and-role-hashes", "python-html5-fragment").contains("plain wide <span class=\"red\">word</span> <span class=\".red\">"));
        assertTrue(html("bare-and-role-hashes", "ruby-html5-fragment").contains("<mark>plain</mark>"));
        assertFalse(html("atx-versus-markdown-heading", "python-html5-fragment").contains("id=\"_hash_heading\""));
        assertTrue(html("atx-versus-markdown-heading", "ruby-html5-fragment").contains("id=\"_hash_heading\""));
        assertTrue(html("include-tags", "python-html5-fragment").contains("outside before"));
        assertFalse(html("include-tags", "ruby-html5-fragment").contains("outside before"));
        assertTrue(html("table-literal-comments", "python-html5-fragment").contains("// keep literal"));
        assertFalse(html("table-literal-comments", "ruby-html5-fragment").contains("// keep literal"));
        assertTrue(html("bare-pass-block-substitutions", "python-html5-fragment").contains("<b>VALUE</b>"));
        assertTrue(html("bare-pass-block-substitutions", "ruby-html5-fragment").contains("<b>{name}</b>"));
        assertTrue(html("html-xhtml-contract", "python-xhtml11-fragment").contains("<code>mono</code>"));
        assertTrue(html("html-xhtml-contract", "python-xhtml11-fragment").contains("alt=\"Alt\" />"));
        assertTrue(html("html-xhtml-contract", "python-xhtml11-standalone").contains("XHTML 1.1"));
        assertTrue(html("html-xhtml-contract", "python-html5-standalone").contains("<!DOCTYPE html>"));
        assertTrue(html("html-xhtml-contract", "ruby-html5-standalone-complete-gem").contains("Asciidoctor 2.0.26"));
        assertNotEquals(html("html-xhtml-contract", "python-html5-fragment"), html("html-xhtml-contract", "ruby-html5-fragment"));
        assertTrue(new String(bytes("captures/counter2-silent--python-safe/stderr.txt"), StandardCharsets.UTF_8).contains("ifeval invalid safe document"));
    }

    @TestFactory
    Stream<DynamicTest> explicitlyConfiguredPythonReplay() throws Exception {
        if (!Boolean.getBoolean("asciidoc.python.replay")) {
            return Stream.empty();
        }
        final var executable = explicitPath("asciidoc.python.executable");
        final var runtime = explicitPath("asciidoc.python.runtime");
        final var wheel = explicitPath("asciidoc.python.wheel");
        final var sandbox = explicitPath("asciidoc.python.bwrap");
        final var output = explicitPath("asciidoc.python.output");
        assertFalse(Files.exists(output), "Replay requires a NEW explicit output directory; no shared target or overwrite");
        assertEquals(WHEEL, hash(Files.readAllBytes(wheel)), "Verify archive before executing extracted code");
        assertEquals(properties(bytes("runtime.properties")).getProperty("python.executable.sha256"), hash(Files.readAllBytes(executable)),
                "Pinned installed Python 3.14.8 binary required; a different interpreter requires a separately reviewed capture");
        verifyExtraction(wheel, runtime);
        Files.createDirectories(output.resolve("home"));
        final var manifest = properties(bytes("manifest.properties"));
        for (final var config : List.of("asciidoc.conf", "html5.conf", "xhtml11.conf", "lang-en.conf")) {
            assertEquals(manifest.getProperty("config." + config + ".sha256"), hash(Files.readAllBytes(runtime.resolve("asciidoc/resources/" + config))));
        }
        return csv(manifest.getProperty("captures")).stream().filter(key -> key.contains("--python-")).map(key -> dynamicTest("pinned Python replay " + key, () -> {
            final var meta = properties(bytes("captures/" + key + "/capture.properties"));
            final var id = meta.getProperty("id");
            final var work = output.resolve(key);
            Files.createDirectories(work.resolve("source"));
            Files.write(work.resolve("source/case.adoc"), bytes("inputs/" + id + "/case.adoc"));
            for (final var name : csv(manifest.getProperty(id + ".files"))) {
                Files.write(work.resolve("source/" + name), bytes("inputs/" + id + '/' + name));
            }
            final var command = new ArrayList<>(List.of(sandbox.toString(), "--unshare-net", "--unshare-pid", "--die-with-parent", "--new-session",
                    "--ro-bind", "/usr", "/usr", "--ro-bind", "/lib", "/lib", "--ro-bind", "/lib64", "/lib64", "--proc", "/proc", "--dev", "/dev", "--tmpfs", "/tmp",
                    "--ro-bind", output.resolve("home").toString(), "/home/oracle", "--ro-bind", runtime.toString(), "/runtime",
                    "--ro-bind", work.resolve("source").toString(), "/source", "--chdir", "/runtime",
                    executable.toString(), "-S", "-B", "-m", "asciidoc", "-e", "-f", "/runtime/asciidoc/resources/asciidoc.conf",
                    "-f", "/runtime/asciidoc/resources/" + meta.getProperty("backend") + ".conf", "-f", "/runtime/asciidoc/resources/lang-en.conf", "-b", meta.getProperty("backend")));
            if (!Boolean.parseBoolean(meta.getProperty("standalone"))) {
                command.add("-s");
            }
            if (Boolean.parseBoolean(meta.getProperty("safe"))) {
                command.add("--safe");
            }
            if (!meta.getProperty("attributes").isEmpty()) {
                command.addAll(List.of("-a", meta.getProperty("attributes")));
            }
            command.addAll(List.of("-o", "-", "/source/case.adoc"));
            final var pb = new ProcessBuilder(command).redirectOutput(work.resolve("stdout.html").toFile()).redirectError(work.resolve("stderr.txt").toFile());
            pb.environment().clear();
            pb.environment().putAll(Map.of("HOME", "/home/oracle", "XDG_CONFIG_HOME", "/home/oracle/config", "PATH", "/usr/bin:/bin", "LANG", "C.UTF-8", "LC_ALL", "C.UTF-8", "TZ", "UTC", "SOURCE_DATE_EPOCH", "0"));
            Files.writeString(work.resolve("invocation.txt"), String.join("\n", command) + "\n" + pb.environment());
            final var start = System.nanoTime();
            final var process = pb.start();
            try {
                process.getOutputStream().close();
                assertTrue(process.waitFor(20, TimeUnit.SECONDS), "BLOCKED: sandbox/runtime timeout; no fallback to unsandboxed execution");
                Files.writeString(work.resolve("result.properties"), "exit=" + process.exitValue() + "\nduration.nanos=" + (System.nanoTime() - start) + '\n');
                assertEquals(Integer.parseInt(meta.getProperty("exit")), process.exitValue());
                assertArrayEquals(bytes("captures/" + key + "/stdout.html"), Files.readAllBytes(work.resolve("stdout.html")), key);
                assertArrayEquals(bytes("captures/" + key + "/stderr.txt"), Files.readAllBytes(work.resolve("stderr.txt")), key);
            } finally {
                if (process.isAlive()) {
                    process.destroyForcibly();
                }
            }
        }));
    }

    private static void verifyExtraction(final Path wheel, final Path runtime) throws Exception {
        final var entries = new HashSet<Path>();
        try (final var zip = new ZipInputStream(Files.newInputStream(wheel))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (!entry.isDirectory()) {
                    final var file = runtime.resolve(entry.getName()).normalize();
                    assertTrue(file.startsWith(runtime));
                    assertFalse(Files.isSymbolicLink(file));
                    assertArrayEquals(zip.readAllBytes(), Files.readAllBytes(file), entry.getName());
                    entries.add(file);
                }
            }
        }
        try (final var files = Files.walk(runtime)) {
            assertEquals(entries, files.filter(Files::isRegularFile).collect(toSet()), "No extra local modules/config/plugins in the runtime");
        }
    }

    private static Path explicitPath(final String property) {
        final var value = System.getProperty(property);
        assertTrue(value != null && !value.isBlank(), "Explicit path required: -D" + property);
        final var path = Path.of(value);
        assertTrue(path.isAbsolute(), "Absolute path required: " + property);
        return path.normalize();
    }

    private static String html(final String id, final String profile) throws IOException {
        return new String(bytes("captures/" + id + "--" + profile + "/stdout.html"), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static byte[] bytes(final String path) throws IOException {
        try (final var in = PythonOracleTest.class.getResourceAsStream(BASE + path)) {
            if (in == null) {
                throw new IOException("Missing fixture: " + path);
            }
            return in.readAllBytes();
        }
    }

    private static Properties properties(final byte[] bytes) throws IOException {
        final var properties = new Properties();
        try (final var reader = new StringReader(new String(bytes, StandardCharsets.UTF_8))) {
            properties.load(reader);
        }
        return properties;
    }

    private static List<String> csv(final String value) {
        return value.isEmpty() ? List.of() : Arrays.asList(value.split(","));
    }

    private static String hash(final byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
