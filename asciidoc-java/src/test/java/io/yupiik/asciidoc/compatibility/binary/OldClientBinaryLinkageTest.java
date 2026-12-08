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

import javax.tools.ToolProvider;
import java.io.DataInputStream;
import java.io.IOException;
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

/** Compiles against release 1.3.0 only, then links that bytecode against the candidate only. */
public class OldClientBinaryLinkageTest {
    private static final String RESOURCES = "/compatibility/binary/";
    private static final String CLIENT = "compatibility.binary.fixture.LegacyClient";
    private static final String RELEASE_SHA256 = "1ae3c5d89c9bd04201f3170b8d6e5fc8a867b0879d3b27e163125a6462038b63";

    @TempDir
    private Path temporary;

    @Test
    public void linksParserConstructorsContextsOverloadsAndResolverLambdas() throws Throwable {
        run("parser", "parser:constructors-overloads-resolvers-listener");
    }

    @Test
    public void linksManualAstRecordsAndEnums() throws Throwable {
        run("model", "model:manual-ast-records-enums");
    }

    @Test
    public void linksVisitorDefaultsAndDelegatingVisitorSubclass() throws Throwable {
        run("visitor", "visitor:default-dispatch-delegation-result");
    }

    @Test
    public void dispatchesAlreadyCompiledHtmlSubclassHooks() throws Throwable {
        run("html", "html:subclass-lifecycle-table-hooks");
    }

    @Test
    public void dispatchesAlreadyCompiledMarkdownSubclassHooks() throws Throwable {
        run("markdown", "markdown:subclass-heading-fence-text-hooks");
    }

    @Test
    public void compilationProducesOnlyJava17ClientBytecode() throws Exception {
        final var classes = fixture();
        try (final var files = Files.walk(classes)) {
            final var bytecode = files.filter(Files::isRegularFile).toList();
            assertEquals(6, bytecode.size(), "The client and its five nested classes only");
            for (final var file : bytecode) {
                assertTrue(classes.relativize(file).toString().replace('\\', '/')
                        .startsWith("compatibility/binary/fixture/LegacyClient"), file.toString());
                assertTrue(file.toString().endsWith(".class"));
                try (final var input = new DataInputStream(Files.newInputStream(file))) {
                    assertEquals(0xCAFEBABE, input.readInt());
                    input.readUnsignedShort();
                    assertEquals(61, input.readUnsignedShort(), "Client must be Java 17 bytecode");
                }
            }
        }
    }

    @Test
    public void cannotFallBackToTheHostTestClasspathWhenCandidateIsAbsent() throws Exception {
        final var classes = fixture();
        // Parser is on the host test classpath, but must be invisible to this loader.
        try (final var loader = new URLClassLoader(new URL[]{classes.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            assertThrows(ClassNotFoundException.class, () -> loader.loadClass(Parser.class.getName()));
            assertThrows(NoClassDefFoundError.class, () -> invoke(loader, "parser"));
        }
    }

    private void run(final String scenario, final String marker) throws Throwable {
        final var classes = fixture();
        final var candidate = Parser.class.getProtectionDomain().getCodeSource().getLocation();
        // Only the candidate and its declared regex runtime are visible, never the release or host tests.
        final var regex = Regex.class.getProtectionDomain().getCodeSource().getLocation();
        try (final var loader = new URLClassLoader(new URL[]{classes.toUri().toURL(), candidate, regex},
                ClassLoader.getPlatformClassLoader())) {
            final var parser = loader.loadClass(Parser.class.getName());
            assertSame(loader, parser.getClassLoader());
            assertEquals(candidate, parser.getProtectionDomain().getCodeSource().getLocation());
            assertSame(loader, loader.loadClass(CLIENT).getClassLoader());
            assertEquals(marker, invoke(loader, scenario));
        }
    }

    private Object invoke(final URLClassLoader loader, final String scenario) throws Throwable {
        try {
            return loader.loadClass(CLIENT).getMethod("run", String.class, Path.class)
                    .invoke(null, scenario, temporary);
        } catch (final InvocationTargetException error) {
            // Preserve the actual NoSuchMethodError/IllegalAccessError/AssertionError in test reports.
            throw error.getCause();
        }
    }

    private Path fixture() throws Exception {
        final var release = Path.of(System.getProperty("asciidoc.compatibility.releaseJar",
                "target/tests-deps/asciidoc-java-1.3.0.jar")).toAbsolutePath();
        assertTrue(Files.isRegularFile(release), "Missing Maven-prepared release jar: " + release +
                "; run generate-test-resources or set -Dasciidoc.compatibility.releaseJar to a staged 1.3.0 jar");
        assertEquals(RELEASE_SHA256, digest(Files.readAllBytes(release)), "Expected the verified 1.3.0 release artifact");
        final var source = Files.write(temporary.resolve("LegacyClient.java"), resource("LegacyClient.java"));
        final var classes = Files.createDirectory(temporary.resolve("client-classes"));
        final var compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "A full JDK 17 or newer is required to compile the release client");
        try (final var manager = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            final var diagnostics = new StringWriter();
            final var success = compiler.getTask(diagnostics, manager, null,
                    List.of("--release", "17", "-proc:none", "-implicit:none", "-sourcepath", temporary.toString(),
                            "-classpath", release.toString(), "-d", classes.toString()),
                    null, manager.getJavaFileObjects(source.toFile())).call();
            assertTrue(success, "Client must compile against release 1.3.0 ONLY:\n" + diagnostics);
        }
        return classes;
    }

    private byte[] resource(final String name) throws IOException {
        try (final var input = getClass().getResourceAsStream(RESOURCES + name)) {
            assertNotNull(input, "Missing readable compatibility source: " + name);
            return input.readAllBytes();
        }
    }

    private String digest(final byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
