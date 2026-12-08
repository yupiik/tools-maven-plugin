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
package io.yupiik.asciidoc.compatibility.binary;

import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.regex.api.Regex;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import javax.tools.ToolProvider;
import java.io.DataInputStream;
import java.io.StringWriter;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Separate latest-release coverage; the original pinned 1.3.0 controls remain unchanged. */
class LatestReleaseBinaryLinkageTest {
    private static final String CLIENT = "compatibility.binary.fixture.LegacyClient";
    private static final String RELEASE_SHA256 = "8e9eba5ea89627b1231e7ad80a329a1c6cb3039a07c49fec915f6630eaa6080f";

    @TempDir
    private Path temporary;

    @ParameterizedTest
    @CsvSource({
            "parser,parser:constructors-overloads-resolvers-listener",
            "model,model:manual-ast-records-enums",
            "visitor,visitor:default-dispatch-delegation-result",
            "html,html:subclass-lifecycle-table-hooks",
            "markdown,markdown:subclass-heading-fence-text-hooks"
    })
    void linksClientCompiledAgainstPublished131(final String scenario, final String marker) throws Throwable {
        final var classes = fixture();
        final var candidate = Parser.class.getProtectionDomain().getCodeSource().getLocation();
        final var regex = Regex.class.getProtectionDomain().getCodeSource().getLocation();
        try (final var loader = new URLClassLoader(new URL[]{classes.toUri().toURL(), candidate, regex},
                ClassLoader.getPlatformClassLoader())) {
            final var parser = loader.loadClass(Parser.class.getName());
            assertSame(loader, parser.getClassLoader());
            assertSame(loader, loader.loadClass(CLIENT).getClassLoader());
            assertEquals(candidate, parser.getProtectionDomain().getCodeSource().getLocation());
            assertEquals(marker, invoke(loader, scenario));
        }
    }

    @Test
    void clientContainsOnlyJava17FixtureBytecode() throws Exception {
        final var classes = fixture();
        try (final var files = Files.walk(classes)) {
            final var bytecode = files.filter(Files::isRegularFile).toList();
            assertEquals(6, bytecode.size());
            for (final var file : bytecode) {
                assertTrue(classes.relativize(file).toString().replace('\\', '/')
                        .startsWith("compatibility/binary/fixture/LegacyClient"));
                assertTrue(file.toString().endsWith(".class"));
                try (final var input = new DataInputStream(Files.newInputStream(file))) {
                    assertEquals(0xCAFEBABE, input.readInt());
                    input.readUnsignedShort();
                    assertEquals(61, input.readUnsignedShort());
                }
            }
        }
    }

    @Test
    void absentCandidateCannotFallBackToHostOrRelease() throws Exception {
        final var classes = fixture();
        try (final var loader = new URLClassLoader(new URL[]{classes.toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            assertThrows(ClassNotFoundException.class, () -> loader.loadClass(Parser.class.getName()));
            assertThrows(NoClassDefFoundError.class, () -> invoke(loader, "parser"));
        }
    }

    private Object invoke(final URLClassLoader loader, final String scenario) throws Throwable {
        try {
            return loader.loadClass(CLIENT).getMethod("run", String.class, Path.class).invoke(null, scenario, temporary);
        } catch (final InvocationTargetException error) {
            throw error.getCause();
        }
    }

    private Path fixture() throws Exception {
        final var release = Path.of(System.getProperty("asciidoc.compatibility.latestReleaseJar",
                "target/tests-deps/asciidoc-java-1.3.1.jar")).toAbsolutePath();
        assertTrue(Files.isRegularFile(release), "Stage the published 1.3.1 jar through generate-test-resources or " +
                "-Dasciidoc.compatibility.latestReleaseJar: " + release);
        assertEquals(RELEASE_SHA256, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(Files.readAllBytes(release))), "Expected the published 1.3.1 artifact, not a local replacement");
        final Path source;
        try (final var input = getClass().getResourceAsStream("/compatibility/binary/LegacyClient.java")) {
            assertNotNull(input);
            source = Files.write(temporary.resolve("LegacyClient.java"), input.readAllBytes());
        }
        final var classes = Files.createDirectory(temporary.resolve("client-classes"));
        final var compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "A full JDK is required");
        try (final var manager = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            final var diagnostics = new StringWriter();
            final var success = compiler.getTask(diagnostics, manager, null,
                    List.of("--release", "17", "-proc:none", "-implicit:none", "-sourcepath", temporary.toString(),
                            "-classpath", release.toString(), "-d", classes.toString()),
                    null, manager.getJavaFileObjects(source.toFile())).call();
            assertTrue(success, "Client must compile against published 1.3.1 ONLY:\n" + diagnostics);
        }
        return classes;
    }
}
