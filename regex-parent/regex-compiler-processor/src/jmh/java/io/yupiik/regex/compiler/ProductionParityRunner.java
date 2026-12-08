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

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** Isolates potentially pathological inputs: interruption cannot stop a backtracking engine. */
public final class ProductionParityRunner {
    private ProductionParityRunner() {
    }

    public static void verify(final Collection<ProductionAcceptance.Key> expected, final Path directory) throws Exception {
        final var value = System.getProperty("regex.parity.timeoutSeconds", "30");
        final long timeout;
        try {
            timeout = Long.parseLong(value);
        } catch (final NumberFormatException invalid) {
            throw new IllegalArgumentException("regex.parity.timeoutSeconds must be a positive integer: " + value, invalid);
        }
        if (timeout <= 0) {
            throw new IllegalArgumentException("regex.parity.timeoutSeconds must be positive: " + value);
        }
        final var keys = List.copyOf(expected);
        if (keys.isEmpty() || new HashSet<>(keys).size() != keys.size()) {
            throw new IllegalArgumentException("Expected a nonempty family without duplicate keys");
        }
        for (final var key : keys) {
            if (!key.parameters().keySet().equals(Set.of("workload", "inputSize", "lifecycle"))) {
                throw new IllegalArgumentException("Expected workload, inputSize, lifecycle: " + key);
            }
        }
        Files.createDirectories(directory);
        // Never reuse prior traces/logs, or overwrite evidence from an earlier run.
        try (final var ignored = Files.newOutputStream(directory.resolve("manifest.tsv"), StandardOpenOption.CREATE_NEW)) {
            // Reserve this run directory before starting any children.
        }
        final var outcomes = new String[keys.size()][4];
        for (final var outcome : outcomes) {
            outcome[0] = "PENDING";
            outcome[1] = "PENDING";
            outcome[2] = "PENDING";
            outcome[3] = "Not completed";
        }
        persist(directory, keys, outcomes, timeout);
        for (var index = 0; index < keys.size(); index++) {
            final var parameters = keys.get(index).parameters();
            final var outcome = outcomes[index];
            for (var e = 0; e < 2; e++) {
                final var engine = e == 0 ? "generated" : "jdk";
                final var base = String.format("%04d-%s", index, engine);
                final var log = directory.resolve(base + ".log");
                final var trace = directory.resolve(base + ".trace");
                outcome[e] = "RUNNING";
                outcome[2] = "RUNNING";
                outcome[3] = engine + "; " + log;
                persist(directory, keys, outcomes, timeout);
                Process child = null;
                try {
                    child = new ProcessBuilder(
                            Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                            "-Xms64m", "-Xmx256m", "-cp", System.getProperty("java.class.path"),
                            ProductionParityRunner.class.getName(), engine, parameters.get("workload"),
                            parameters.get("inputSize"), parameters.get("lifecycle"), trace.toAbsolutePath().toString())
                            .redirectErrorStream(true).redirectOutput(log.toFile()).start();
                    if (!child.waitFor(timeout, TimeUnit.SECONDS)) {
                        outcome[e] = "TIMEOUT";
                    } else {
                        outcome[e] = child.exitValue() == 0 && Files.isRegularFile(trace) ? "OK" :
                                "FAILURE(exit=" + child.exitValue() + ")";
                    }
                } catch (final IOException failure) {
                    outcome[e] = "ERROR(" + failure + ")";
                    outcome[3] = engine + ": " + failure;
                } catch (final InterruptedException interrupted) {
                    outcome[e] = "INTERRUPTED";
                    outcome[2] = "FAIL";
                    outcome[3] = "Interrupted; remaining cases not completed";
                    throw interrupted;
                } finally {
                    if (child != null) {
                        stop(child);
                    }
                    persist(directory, keys, outcomes, timeout);
                }
            }
            outcome[2] = "FAIL";
            if ("OK".equals(outcome[0]) && "OK".equals(outcome[1])) {
                try {
                    final var mismatch = Files.mismatch(directory.resolve(String.format("%04d-generated.trace", index)),
                            directory.resolve(String.format("%04d-jdk.trace", index)));
                    outcome[2] = mismatch == -1 ? "PASS" : "FAIL";
                    outcome[3] = mismatch == -1 ? "Exact traces and per-seed checksums agree" : "Trace mismatch at byte " + mismatch;
                } catch (final IOException failure) {
                    outcome[3] = "Trace comparison failed: " + failure;
                }
            } else {
                outcome[3] = "Engine failure; see engine logs (timeout=" + timeout + "s per engine)";
            }
            persist(directory, keys, outcomes, timeout);
        }
        var failed = 0;
        for (final var outcome : outcomes) {
            if (!"PASS".equals(outcome[2])) {
                failed++;
            }
        }
        if (failed != 0) {
            throw new IllegalStateException("Preflight failed " + failed + "/" + keys.size() +
                    "; no timing acceptance possible. See " + directory.resolve("manifest.tsv"));
        }
    }

    private static void stop(final Process child) {
        var interrupted = false;
        if (child.isAlive()) {
            child.descendants().forEach(ProcessHandle::destroyForcibly);
            child.destroyForcibly();
        }
        while (true) {
            try {
                child.waitFor();
                break;
            } catch (final InterruptedException interruption) {
                interrupted = true;
                child.destroyForcibly();
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void persist(final Path directory, final List<ProductionAcceptance.Key> keys,
                                final String[][] outcomes, final long timeout) throws IOException {
        final var manifest = new StringBuilder("# timeoutSecondsPerEngine=" + timeout + "; requested=" + keys.size() +
                "\nindex\tcase\tgenerated\tjdk\tparity\tdetail\n");
        final var failures = new StringBuilder();
        for (var i = 0; i < keys.size(); i++) {
            manifest.append(i).append('\t').append(keys.get(i));
            for (final var field : outcomes[i]) {
                manifest.append('\t').append(field.replace('\t', ' ').replace('\n', ' ').replace('\r', ' '));
            }
            manifest.append('\n');
            if (!"PASS".equals(outcomes[i][2])) {
                failures.append(i).append('\t').append(keys.get(i)).append(": ")
                        .append(String.join("; ", outcomes[i])).append('\n');
            }
        }
        // Each snapshot is forced before atomic replacement. No partial/truncated manifest on process termination.
        // The two files are not transactional: manifest.tsv is authoritative if interrupted between replacements.
        writeSnapshot(directory.resolve("failures.txt"), failures.toString());
        writeSnapshot(directory.resolve("manifest.tsv"), manifest.toString());
    }

    private static void writeSnapshot(final Path destination, final String text) throws IOException {
        final var temporary = destination.resolveSibling(destination.getFileName() + ".tmp");
        try (final var channel = FileChannel.open(temporary, StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            final var bytes = ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8));
            while (bytes.hasRemaining()) {
                channel.write(bytes);
            }
            channel.force(true);
        }
        Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    public static void main(final String[] args) {
        if (args.length != 5 || !("generated".equals(args[0]) || "jdk".equals(args[0]))) {
            throw new IllegalArgumentException("Expected generated|jdk workload inputSize lifecycle traceOutput");
        }
        ProductionRegexBenchmark.main(new String[]{"--trace", args[0], args[1], args[2], args[3], args[4]});
    }
}
