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
package io.yupiik.regex.compiler;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;

import javax.tools.ToolProvider;
import java.io.DataInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@ResourceLock("java.lang.System.properties")
public class ProductionParityRunnerTest {
    @TempDir
    Path directory;

    @Test
    void validatesArgumentsBeforeStartingChildren() throws Exception {
        final var previous = System.getProperty("regex.parity.timeoutSeconds");
        try {
            for (final var value : List.of("0", "-1", "1.5", "bad", "9223372036854775808")) {
                System.setProperty("regex.parity.timeoutSeconds", value);
                assertThrows(IllegalArgumentException.class,
                        () -> ProductionParityRunner.verify(List.of(key("seed")), directory.resolve(value)));
            }
        } finally {
            restore("regex.parity.timeoutSeconds", previous);
        }
        assertThrows(IllegalArgumentException.class, () -> ProductionParityRunner.main(new String[0]));
        assertThrows(IllegalArgumentException.class, () -> ProductionParityRunner.main(new String[]{"wrong", "w", "seed", "fresh", "out"}));
        assertThrows(IllegalArgumentException.class, () -> ProductionParityRunner.verify(List.of(), directory));
        assertThrows(IllegalArgumentException.class,
                () -> ProductionParityRunner.verify(List.of(key("seed"), key("seed")), directory));
        final var benchmark = new ProductionRegexBenchmark();
        benchmark.lifecycle = "typo";
        assertThrows(IllegalArgumentException.class, benchmark::setup);
    }

    @Test
    void realEnginesWriteExactTracesAndChecksums() throws Exception {
        final var run = directory.resolve("real");
        ProductionParityRunner.verify(List.of(key("seed")), run);
        assertTrue(Files.readString(run.resolve("manifest.tsv")).contains("\tOK\tOK\tPASS\t"));
        assertEquals("", Files.readString(run.resolve("failures.txt")));
        assertEquals(-1, Files.mismatch(run.resolve("0000-generated.trace"), run.resolve("0000-jdk.trace")));
        try (final var trace = new DataInputStream(Files.newInputStream(run.resolve("0000-generated.trace")))) {
            for (var seed = 0; seed < 8; seed++) {
                assertEquals(seed, trace.readInt());
                trace.readLong(); // Timed checksum precedes the exact, length-prefixed UTF-16 trace.
                final var length = trace.readInt();
                assertTrue(length >= 0);
                for (var c = 0; c < length; c++) {
                    trace.readChar();
                }
            }
            assertEquals(-1, trace.readInt());
            assertEquals(-1, trace.read());
        }
        for (final var engine : List.of("generated", "jdk")) {
            final var log = Files.readString(run.resolve("0000-" + engine + ".log"));
            assertTrue(log.contains("ENGINE " + engine + " seed=0 START"));
            assertTrue(log.contains("ENGINE " + engine + " seed=7 DONE checksum="));
        }
        assertThrows(Exception.class, () -> ProductionParityRunner.verify(List.of(key("seed")), run));
    }

    @Test
    void failuresDoNotTruncateRequestedFamily() throws Exception {
        final var run = directory.resolve("invalid");
        final var failure = assertThrows(IllegalStateException.class,
                () -> ProductionParityRunner.verify(List.of(key("invalid"), key("seed")), run));
        assertTrue(failure.getMessage().contains("1/2"));
        final var manifest = Files.readAllLines(run.resolve("manifest.tsv"));
        assertEquals(4, manifest.size());
        assertTrue(manifest.get(2).contains("\tFAIL\t"));
        assertTrue(manifest.get(3).contains("\tPASS\t"));
        assertEquals(1, Files.readAllLines(run.resolve("failures.txt")).size());
    }

    @Test
    void launchFailuresStillPersistEveryRequestedCase() throws Exception {
        final var previous = System.getProperty("java.home");
        System.setProperty("java.home", directory.resolve("missing-java").toString());
        final var run = directory.resolve("launch-failure");
        try {
            final var failure = assertThrows(IllegalStateException.class,
                    () -> ProductionParityRunner.verify(List.of(key("seed"), key("1k")), run));
            assertTrue(failure.getMessage().contains("2/2"));
        } finally {
            restore("java.home", previous);
        }
        final var manifest = Files.readAllLines(run.resolve("manifest.tsv"));
        assertEquals(4, manifest.size());
        for (final var line : manifest.subList(2, 4)) {
            final var fields = line.split("\t");
            assertTrue(fields[2].startsWith("ERROR("));
            assertTrue(fields[3].startsWith("ERROR("));
            assertEquals("FAIL", fields[4]);
        }
        assertEquals(2, Files.readAllLines(run.resolve("failures.txt")).size());
    }

    @Test
    void checksumMismatchAloneFailsParity() throws Exception {
        withFixture(false, () -> {
            final var run = directory.resolve("mismatch");
            assertThrows(IllegalStateException.class,
                    () -> ProductionParityRunner.verify(List.of(key("seed")), run));
            final var manifest = Files.readString(run.resolve("manifest.tsv"));
            assertTrue(manifest.contains("\tOK\tOK\tFAIL\tTrace mismatch at byte"));
        });
    }

    @Test
    void bothTimeoutsAreFailuresAndChildrenAreReaped() throws Exception {
        withFixture(true, () -> {
            final var previous = System.getProperty("regex.parity.timeoutSeconds");
            System.setProperty("regex.parity.timeoutSeconds", "1");
            try {
                final var run = directory.resolve("timeout");
                final var failure = assertThrows(IllegalStateException.class,
                        () -> ProductionParityRunner.verify(List.of(key("seed")), run));
                assertTrue(failure.getMessage().contains("1/1"));
                assertTrue(Files.readString(run.resolve("manifest.tsv")).contains("\tTIMEOUT\tTIMEOUT\tFAIL\t"));
                assertEquals(1, Files.readAllLines(run.resolve("failures.txt")).size());
                assertDead(run.resolve("0000-generated.log"));
                assertDead(run.resolve("0000-jdk.log"));
            } finally {
                restore("regex.parity.timeoutSeconds", previous);
            }
        });
    }

    @Test
    void interruptedRunAlreadyHasCompleteManifestAndCleansUp() throws Exception {
        withFixture(true, () -> {
            final var run = directory.resolve("interrupted");
            final var failure = new AtomicReference<Throwable>();
            final var worker = new Thread(() -> {
                try {
                    ProductionParityRunner.verify(List.of(key("seed"), key("1k")), run);
                } catch (final Throwable caught) {
                    failure.set(caught);
                }
            });
            worker.start();
            try {
                final var log = run.resolve("0000-generated.log");
                final var deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
                while ((!Files.exists(log) || Files.size(log) == 0) && System.nanoTime() < deadline) {
                    Thread.sleep(10);
                }
                assertTrue(Files.exists(log) && Files.size(log) > 0);
                final var manifest = Files.readAllLines(run.resolve("manifest.tsv"));
                assertEquals(4, manifest.size());
                assertTrue(manifest.get(2).contains("\tRUNNING\t"));
                assertTrue(manifest.get(3).contains("\tPENDING\tPENDING\tPENDING\t"));
                assertEquals(2, Files.readAllLines(run.resolve("failures.txt")).size());
            } finally {
                worker.interrupt();
                worker.join(10_000);
            }
            assertFalse(worker.isAlive());
            assertInstanceOf(InterruptedException.class, failure.get());
            assertDead(run.resolve("0000-generated.log"));
            assertTrue(Files.readString(run.resolve("manifest.tsv")).contains("\tINTERRUPTED\tPENDING\tFAIL\t"));
            assertEquals(2, Files.readAllLines(run.resolve("failures.txt")).size());
        });
    }

    private void withFixture(final boolean block, final CheckedAction action) throws Exception {
        // Substitute only the child classpath, not a production API or process factory.
        // A controlled child avoids relying on compiler bugs or host speed to force a timeout.
        final var classes = Files.createDirectories(directory.resolve("fixture"));
        final var source = classes.resolve("ProductionParityRunner.java");
        Files.writeString(source, """
                package io.yupiik.regex.compiler;
                public class ProductionParityRunner {
                    public static void main(String[] args) throws Exception {
                        System.out.println("pid=" + ProcessHandle.current().pid());
                        System.out.flush();
                        if (%s) {
                            Thread.sleep(60000);
                        }
                        try (var out = new java.io.DataOutputStream(java.nio.file.Files.newOutputStream(java.nio.file.Path.of(args[4])))) {
                            out.writeInt(0);
                            out.writeLong(args[0].equals("generated") ? 1 : 2);
                            out.writeInt(0);
                            out.writeInt(-1);
                        }
                    }
                }
                """.formatted(block));
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "-proc:none", "-d", classes.toString(), source.toString()));
        final var previous = System.getProperty("java.class.path");
        System.setProperty("java.class.path", classes.toString());
        try {
            action.run();
        } finally {
            restore("java.class.path", previous);
        }
    }

    private static void assertDead(final Path log) throws Exception {
        final var line = Files.readAllLines(log).get(0);
        assertTrue(line.startsWith("pid="), line);
        final var pid = Long.parseLong(line.substring(4));
        assertFalse(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false), "Child still alive: " + pid);
    }

    private static ProductionAcceptance.Key key(final String size) {
        return new ProductionAcceptance.Key(Map.of("workload", "tokenizer-common-number", "inputSize", size, "lifecycle", "fresh"));
    }

    private static void restore(final String name, final String value) {
        if (value == null) {
            System.clearProperty(name);
        } else {
            System.setProperty(name, value);
        }
    }

    @FunctionalInterface
    private interface CheckedAction {
        void run() throws Exception;
    }
}
