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
package io.yupiik.asciidoc.benchmark;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.parser.Parser;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.concurrent.TimeUnit;

/** Failed matches on a single long line, rather than many independent short lines. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(2)
public class ScannerScalingBenchmark {
    @Param({"attributes", "brackets", "formatting", "passthroughs"})
    public String workload;

    @Param({"256", "1024", "4096", "16384"})
    public int size;

    private Parser parser;
    private Parser.ParserContext context;
    private String source;

    @Setup
    public void setup() {
        parser = new Parser();
        context = new Parser.ParserContext(null);
        final var token = switch (workload) {
            case "attributes" -> "{a";
            case "brackets" -> "[";
            case "formatting" -> "*_";
            case "passthroughs" -> "pass:[";
            default -> throw new IllegalArgumentException(workload);
        };
        source = "= Scanner scaling\n\nText " + token.repeat(size) + " end.\n";
    }

    @Benchmark
    public Document parseUnmatchedLine() {
        return parser.parse(source, context);
    }
}
