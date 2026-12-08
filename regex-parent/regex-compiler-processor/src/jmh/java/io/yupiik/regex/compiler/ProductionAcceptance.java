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

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** Pure, lower-is-better acceptance policy for a predeclared family of comparisons. */
public final class ProductionAcceptance {
    // Fixed before observing results: 2x faster AND at least 50% less allocation.
    public static final double TIME_FACTOR = 0.5;
    public static final double ALLOCATION_FACTOR = 0.5;
    public static final double FAMILY_ALPHA = 0.001;
    // Below 1 B/op, GC profiler noise is not evidence of a meaningful memory win.
    public static final double ALLOCATION_FLOOR = 1.0;

    private ProductionAcceptance() {
    }

    public static int comparisonCount(final int parameterCombinations) {
        if (parameterCombinations <= 0) {
            throw new IllegalArgumentException("An empty comparison family cannot pass");
        }
        // Two engines times two metrics, including all requested (not merely returned) cases.
        return Math.multiplyExact(parameterCombinations, 4);
    }

    public static double confidenceLevel(final int parameterCombinations) {
        return 1 - FAMILY_ALPHA / comparisonCount(parameterCombinations);
    }

    public static List<Verdict> evaluate(final Collection<Key> expected, final Collection<Sample> samples) {
        return evaluate(expected, samples, Policy.TWO_TIMES_AND_HALF_ALLOCATION);
    }

    public static List<Verdict> evaluate(final Collection<Key> expected, final Collection<Sample> samples,
                                         final Policy policy) {
        Objects.requireNonNull(policy, "policy");
        comparisonCount(expected.size());
        final var pairs = new TreeMap<Key, Map<String, Sample>>();
        for (final var key : expected) {
            if (pairs.put(key, new TreeMap<>()) != null) {
                throw new IllegalArgumentException("Duplicate expected key: " + key);
            }
        }
        for (final var sample : samples) {
            final var pair = pairs.get(sample.key());
            if (pair == null || !(sample.engine().equals("generated") || sample.engine().equals("jdk"))) {
                throw new IllegalArgumentException("Unexpected result: " + sample);
            }
            if (pair.put(sample.engine(), sample) != null) {
                throw new IllegalArgumentException("Duplicate result: " + sample.key() + "/" + sample.engine());
            }
        }
        final var verdicts = new ArrayList<Verdict>();
        pairs.forEach((key, pair) -> verdicts.add(evaluate(key, pair.get("generated"), pair.get("jdk"), policy)));
        return List.copyOf(verdicts);
    }

    private static Verdict evaluate(final Key key, final Sample generated, final Sample jdk, final Policy policy) {
        if (generated == null || jdk == null) {
            return new Verdict(key, Status.MISSING_PAIR, Double.NaN, Double.NaN, false, false, "Missing engine result");
        }
        if (!valid(generated.time(), false) || !valid(jdk.time(), false) ||
                !valid(generated.allocation(), true) || !valid(jdk.allocation(), true)) {
            return new Verdict(key, Status.INCONCLUSIVE, Double.NaN, Double.NaN, false, false,
                    "Missing, nonfinite, unordered or insufficient statistics");
        }
        final var speedup = jdk.time().score() / generated.time().score();
        final var allocationRatio = jdk.allocation().score() == 0 ? Double.NaN :
                generated.allocation().score() / jdk.allocation().score();
        if (!Double.isFinite(speedup) ||
                (jdk.allocation().score() > 0 && !Double.isFinite(allocationRatio))) {
            return new Verdict(key, Status.INCONCLUSIVE, speedup, allocationRatio, false, false,
                    "Nonfinite derived ratio");
        }
        final var timeTarget = policy == Policy.BETTER_BOTH ?
                generated.time().upper() < jdk.time().lower() :
                generated.time().upper() <= jdk.time().lower() * TIME_FACTOR;
        final var allocationTarget = jdk.allocation().lower() > ALLOCATION_FLOOR &&
                (policy == Policy.BETTER_BOTH ? generated.allocation().upper() < jdk.allocation().lower() :
                        generated.allocation().upper() <= Math.max(0, jdk.allocation().lower()) * ALLOCATION_FACTOR);
        final var weakerWin = generated.time().upper() < jdk.time().lower() &&
                jdk.allocation().lower() > ALLOCATION_FLOOR &&
                generated.allocation().upper() < Math.max(0, jdk.allocation().lower());
        return new Verdict(key, timeTarget && allocationTarget ? Status.TARGET_MET :
                weakerWin ? Status.WEAKER_WIN : Status.TARGET_MISS,
                speedup, allocationRatio, timeTarget, allocationTarget,
                jdk.allocation().lower() <= ALLOCATION_FLOOR ? "No demonstrated allocation baseline above floor" :
                        "Both conservative targets required: " + policy);
    }

    private static boolean valid(final Estimate estimate, final boolean allocation) {
        return estimate != null && estimate.samples() >= 2 &&
                Double.isFinite(estimate.score()) && Double.isFinite(estimate.lower()) && Double.isFinite(estimate.upper()) &&
                (allocation ? estimate.score() >= 0 : estimate.score() > 0) &&
                (allocation || estimate.lower() > 0) &&
                estimate.lower() <= estimate.score() && estimate.score() <= estimate.upper();
    }

    public record Key(Map<String, String> parameters) implements Comparable<Key> {
        public Key {
            parameters = Collections.unmodifiableMap(new TreeMap<>(parameters));
        }

        @Override
        public int compareTo(final Key other) {
            final var left = parameters.entrySet().iterator();
            final var right = other.parameters.entrySet().iterator();
            while (left.hasNext() && right.hasNext()) {
                final var a = left.next();
                final var b = right.next();
                final var name = a.getKey().compareTo(b.getKey());
                if (name != 0) {
                    return name;
                }
                final var value = a.getValue().compareTo(b.getValue());
                if (value != 0) {
                    return value;
                }
            }
            return Boolean.compare(left.hasNext(), right.hasNext());
        }
    }

    /** Negative finite allocation lower bounds are tolerated, never treated as a memory win. */
    public record Estimate(double score, double lower, double upper, long samples) {
    }

    public record Sample(Key key, String engine, Estimate time, Estimate allocation) {
    }

    public enum Status {
        TARGET_MET, WEAKER_WIN, TARGET_MISS, MISSING_PAIR, INCONCLUSIVE
    }

    public enum Policy {
        TWO_TIMES_AND_HALF_ALLOCATION, BETTER_BOTH
    }

    public record Verdict(Key key, Status status, double speedup, double allocationRatio,
                          boolean timeTarget, boolean allocationTarget, String detail) {
        public boolean strictPass() {
            return status == Status.TARGET_MET;
        }
    }
}
