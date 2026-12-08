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

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

/** Exact outputs, nullable captures and bounds must agree before measurements are useful. */
public class ProductionParityTest {
    @TestFactory
    public Stream<DynamicTest> productionOperations() {
        return ProductionRegexBenchmark.cases().stream().flatMap(workload ->
                Stream.of("seed", "1k").flatMap(size -> Stream.of("fresh", "reused").map(lifecycle ->
                        dynamicTest(workload.name() + "/" + size + "/" + lifecycle, () -> {
                            assumeTrue(Runtime.version().feature() >= 21 || !workload.regex().pattern().contains("\\X"),
                                    "Grapheme matching requires Java 21");
                            final var benchmark = new ProductionRegexBenchmark();
                            benchmark.workload = workload.name();
                            benchmark.inputSize = size;
                            benchmark.lifecycle = lifecycle;
                            benchmark.setup();
                        }))));
    }
}
