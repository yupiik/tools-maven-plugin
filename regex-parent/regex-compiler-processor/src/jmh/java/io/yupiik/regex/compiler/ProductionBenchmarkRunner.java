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

import org.openjdk.jmh.profile.GCProfiler;
import org.openjdk.jmh.results.Result;
import org.openjdk.jmh.results.RunResult;
import org.openjdk.jmh.results.format.ResultFormatType;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.options.OptionsBuilder;
import org.openjdk.jmh.runner.options.TimeValue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import static java.util.stream.Collectors.joining;

/**
 * --screen prefix [workload,...] [--sizes=seed,1k,64k,1m] [--lifecycles=fresh,reused]
 * or --verify / --verify-better with the same arguments. Timing settings remain fixed.
 * Screening exits zero on successful collection, NOT on acceptance; verification exits nonzero
 * for any missing/inconclusive/target-missing pair. A verified run is evidence only for its
 * declared family on this host; independently repeated runs are required, not a universal claim.
 */
public final class ProductionBenchmarkRunner {
    private static final Pattern COMMA = Pattern.compile(",");
    private static final String USAGE = "Usage: --screen|--verify|--verify-better output-prefix [workload,...] " +
            "[--sizes=seed,1k,64k,1m] [--lifecycles=fresh,reused]";

    private ProductionBenchmarkRunner() {
    }

    public static void main(final String[] args) throws Exception {
        if (args.length < 2 || !(args[0].equals("--screen") || args[0].equals("--verify") || args[0].equals("--verify-better"))) {
            throw new IllegalArgumentException(USAGE);
        }
        final var screen = args[0].equals("--screen");
        final var policy = args[0].equals("--verify-better") ? ProductionAcceptance.Policy.BETTER_BOTH :
                ProductionAcceptance.Policy.TWO_TIMES_AND_HALF_ALLOCATION;
        final var prefix = Path.of(args[1]).toAbsolutePath();
        final var available = ProductionRegexBenchmark.cases().stream().map(ProductionWorkload::name).toList();
        var workloads = available;
        var sizes = screen ? List.of("seed") : List.of("seed", "1k", "64k");
        var lifecycles = screen ? List.of("fresh") : List.of("fresh", "reused");
        final var seen = new HashSet<String>();
        for (var i = 2; i < args.length; i++) {
            final var argument = args[i];
            if (argument.startsWith("--sizes=")) {
                unique(seen, "sizes");
                sizes = select(argument.substring("--sizes=".length()), List.of("seed", "1k", "64k", "1m"));
            } else if (argument.startsWith("--lifecycles=")) {
                unique(seen, "lifecycles");
                lifecycles = select(argument.substring("--lifecycles=".length()), List.of("fresh", "reused"));
            } else if (!argument.startsWith("--")) {
                unique(seen, "workloads");
                workloads = select(argument, available);
            } else {
                throw new IllegalArgumentException(USAGE + "; unknown argument: " + argument);
            }
        }
        final var expected = new ArrayList<ProductionAcceptance.Key>();
        for (final var workload : workloads) {
            for (final var size : sizes) {
                for (final var lifecycle : lifecycles) {
                    expected.add(new ProductionAcceptance.Key(Map.of(
                            "workload", workload, "inputSize", size, "lifecycle", lifecycle)));
                }
            }
        }
        final var confidence = ProductionAcceptance.confidenceLevel(expected.size());
        Files.createDirectories(prefix.getParent());
        // Never allow an unbounded setup/backtracking case to hang a verification job.
        // A timeout is a failed case, not an exclusion from the acceptance family.
        if (!screen) {
            ProductionParityRunner.verify(expected, Path.of(prefix + "-parity"));
        }
        final var options = new OptionsBuilder()
                .include("^" + Pattern.quote(ProductionRegexBenchmark.class.getName()) + "\\.(generated|jdk)$")
                .param("workload", workloads.toArray(String[]::new))
                .param("inputSize", sizes.toArray(String[]::new))
                .param("lifecycle", lifecycles.toArray(String[]::new))
                .addProfiler(GCProfiler.class)
                .shouldFailOnError(true)
                .resultFormat(ResultFormatType.JSON)
                .result(prefix + ".json");
        if (screen) {
            options.warmupIterations(1).warmupTime(TimeValue.milliseconds(200))
                    .measurementIterations(3).measurementTime(TimeValue.milliseconds(200)).forks(1);
        }
        // Verification deliberately inherits 3x1s warmup, 5x1s measurement and 2 forks from annotations.
        final var results = new Runner(options.build()).run();
        final var samples = samples(results, confidence);
        final var verdicts = ProductionAcceptance.evaluate(expected, samples, policy);
        report(Path.of(prefix + ".csv"), screen, policy, expected.size(), confidence, samples, verdicts);
        System.out.println("Acceptance policy: " + policy + ".");
        System.out.println("Bonferroni simultaneous scope: " + expected.size() + " parameter combinations, " +
                ProductionAcceptance.comparisonCount(expected.size()) +
                " intervals (both engines, time and allocation); family confidence >= " +
                (1 - ProductionAcceptance.FAMILY_ALPHA) + ".");
        System.out.println("JSON: " + prefix + ".json; CSV: " + prefix + ".csv");
        if (screen) {
            System.out.println("SCREEN ONLY: no acceptance pass, regardless of observed target results.");
        } else if (verdicts.stream().anyMatch(it -> !it.strictPass())) {
            throw new IllegalStateException("Strict verification failed: " +
                    verdicts.stream().filter(it -> !it.strictPass()).count() + "/" + verdicts.size() +
                    " pairs missing, inconclusive or below target. See CSV.");
        } else {
            System.out.println("STRICT TARGETS MET for this run's declared family only. " +
                    "Independently repeat verification; this is not universal engine acceptance.");
        }
    }

    private static void unique(final Collection<String> seen, final String option) {
        if (!seen.add(option)) {
            throw new IllegalArgumentException("Repeated option: " + option);
        }
    }

    private static List<String> select(final String value, final List<String> available) {
        final var selected = Arrays.asList(COMMA.split(value, -1));
        if (selected.isEmpty() || new HashSet<>(selected).size() != selected.size() ||
                selected.stream().anyMatch(it -> !available.contains(it))) {
            throw new IllegalArgumentException("Invalid selection: " + value + "; available: " + available);
        }
        return List.copyOf(selected);
    }

    private static List<ProductionAcceptance.Sample> samples(final Collection<RunResult> results, final double confidence) {
        final var samples = new ArrayList<ProductionAcceptance.Sample>();
        for (final var result : results) {
            final var params = result.getParams();
            final var parameters = new TreeMap<String, String>();
            for (final var name : params.getParamsKeys()) {
                parameters.put(name, params.getParam(name));
            }
            final var benchmark = params.getBenchmark();
            final var engine = benchmark.substring(benchmark.lastIndexOf('.') + 1);
            final var time = result.getPrimaryResult();
            final var allocation = result.getSecondaryResults().get("gc.alloc.rate.norm");
            if (!"ns/op".equals(time.getScoreUnit()) ||
                    (allocation != null && !"B/op".equals(allocation.getScoreUnit()))) {
                throw new IllegalStateException("Unexpected units for " + benchmark);
            }
            samples.add(new ProductionAcceptance.Sample(new ProductionAcceptance.Key(parameters), engine,
                    estimate(time, confidence), estimate(allocation, confidence)));
        }
        return List.copyOf(samples);
    }

    private static ProductionAcceptance.Estimate estimate(final Result<?> result, final double confidence) {
        if (result == null) {
            return null;
        }
        try {
            final var interval = result.getStatistics().getConfidenceIntervalAt(confidence);
            return new ProductionAcceptance.Estimate(result.getScore(), interval[0], interval[1], result.getSampleCount());
        } catch (final IllegalArgumentException exception) {
            // Insufficient statistics must fail closed, but still produce an actionable report.
            return new ProductionAcceptance.Estimate(result.getScore(), Double.NaN, Double.NaN, result.getSampleCount());
        }
    }

    private static void report(final Path path, final boolean screen, final ProductionAcceptance.Policy policy,
                               final int combinations, final double confidence,
                               final List<ProductionAcceptance.Sample> samples,
                               final List<ProductionAcceptance.Verdict> verdicts) throws Exception {
        final var indexed = new TreeMap<ProductionAcceptance.Key, Map<String, ProductionAcceptance.Sample>>();
        for (final var sample : samples) {
            indexed.computeIfAbsent(sample.key(), ignored -> new TreeMap<>()).put(sample.engine(), sample);
        }
        try (final var writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            writer.write("mode,parameters,engine,time_ns_op,time_lower,time_upper,allocation_B_op,allocation_lower," +
                    "allocation_upper,time_samples,allocation_samples,speedup_jdk_over_generated,allocation_generated_over_jdk," +
                    "pair_status,time_target,allocation_target,simultaneous_intervals,interval_confidence,family_confidence,scope\n");
            for (final var verdict : verdicts) {
                for (final var engine : List.of("generated", "jdk")) {
                    final var sample = indexed.getOrDefault(verdict.key(), Map.of()).get(engine);
                    final var time = sample == null ? null : sample.time();
                    final var allocation = sample == null ? null : sample.allocation();
                    final var fields = List.of(screen ? "SCREEN_NOT_ACCEPTANCE" :
                                    policy == ProductionAcceptance.Policy.BETTER_BOTH ? "VERIFY_BETTER_SINGLE_RUN" : "VERIFY_SINGLE_RUN",
                            verdict.key().parameters().toString(), engine,
                            score(time), lower(time), upper(time), score(allocation), lower(allocation), upper(allocation),
                            time == null ? "0" : Long.toString(time.samples()),
                            allocation == null ? "0" : Long.toString(allocation.samples()),
                            Double.toString(verdict.speedup()), Double.toString(verdict.allocationRatio()),
                            (screen ? "SCREEN_" : "") + verdict.status(), Boolean.toString(verdict.timeTarget()),
                            Boolean.toString(verdict.allocationTarget()),
                            Integer.toString(ProductionAcceptance.comparisonCount(combinations)), Double.toString(confidence),
                            Double.toString(1 - ProductionAcceptance.FAMILY_ALPHA),
                            verdict.detail() + (policy == ProductionAcceptance.Policy.BETTER_BOTH ?
                                    "; targets: time upper < JDK lower AND allocation upper < JDK lower; " :
                                    "; targets: time upper <= JDK lower * 0.5 AND allocation upper <= JDK lower * 0.5; ") +
                                    "allocation baseline lower must exceed " + ProductionAcceptance.ALLOCATION_FLOOR +
                                    " B/op; independent repeats required; no universal claim");
                    writer.write(fields.stream().map(ProductionBenchmarkRunner::csv).collect(joining(",")));
                    writer.newLine();
                }
            }
        }
    }

    private static String score(final ProductionAcceptance.Estimate estimate) {
        return estimate == null ? "NaN" : Double.toString(estimate.score());
    }

    private static String lower(final ProductionAcceptance.Estimate estimate) {
        return estimate == null ? "NaN" : Double.toString(estimate.lower());
    }

    private static String upper(final ProductionAcceptance.Estimate estimate) {
        return estimate == null ? "NaN" : Double.toString(estimate.upper());
    }

    private static String csv(final String value) {
        return '"' + value.replace("\"", "\"\"") + '"';
    }
}
