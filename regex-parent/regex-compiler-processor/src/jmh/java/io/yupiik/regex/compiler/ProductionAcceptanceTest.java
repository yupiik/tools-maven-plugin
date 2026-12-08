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

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure policy tests: no benchmark execution, clocks, sleeps or profiler dependencies. */
public class ProductionAcceptanceTest {
    private static final ProductionAcceptance.Key KEY = key("seed", "fresh");

    @Test
    public void conservativeTargetEqualityPasses() {
        final var verdict = evaluate(estimate(4, 3, 5), estimate(20, 10, 30),
                estimate(20, 15, 25), estimate(100, 50, 150));
        assertTrue(verdict.strictPass());
        assertEquals(5, verdict.speedup());
        assertEquals(0.2, verdict.allocationRatio());
        assertTrue(verdict.timeTarget());
        assertTrue(verdict.allocationTarget());
    }

    @Test
    public void pointTargetsAloneCannotPassWideIntervals() {
        final var verdict = evaluate(estimate(4, 1, 15), estimate(20, 10, 30),
                estimate(10, 0, 60), estimate(100, 50, 150));
        assertEquals(5, verdict.speedup());
        assertFalse(verdict.strictPass());
        assertEquals(ProductionAcceptance.Status.TARGET_MISS, verdict.status());
    }

    @Test
    public void weakerWinsDoNotPassStrictTargets() {
        final var verdict = evaluate(estimate(8, 7, 9), estimate(12, 11, 13),
                estimate(70, 60, 80), estimate(100, 90, 110));
        assertEquals(ProductionAcceptance.Status.WEAKER_WIN, verdict.status());
        assertFalse(verdict.strictPass());
    }

    @Test
    public void bothTargetsAreRequired() {
        final var fastOnly = evaluate(exact(1), exact(10), exact(90), exact(100));
        assertTrue(fastOnly.timeTarget());
        assertFalse(fastOnly.allocationTarget());
        assertFalse(fastOnly.strictPass());
        final var memoryOnly = evaluate(exact(9), exact(10), exact(1), exact(100));
        assertFalse(memoryOnly.timeTarget());
        assertTrue(memoryOnly.allocationTarget());
        assertFalse(memoryOnly.strictPass());
    }

    @Test
    public void zeroAndNearZeroAllocationAreNotMemoryWins() {
        for (final var baseline : List.of(0.0, 0.1, ProductionAcceptance.ALLOCATION_FLOOR)) {
            final var verdict = evaluate(exact(1), exact(10), exact(0), exact(baseline));
            assertFalse(verdict.strictPass());
            assertFalse(verdict.allocationTarget());
            assertEquals(ProductionAcceptance.Status.TARGET_MISS, verdict.status());
        }
    }

    @Test
    public void finiteNegativeAllocationLowerBoundIsAllowedButNeverABaselineWin() {
        final var generatedNoise = evaluate(exact(1), exact(10), estimate(0.1, -0.5, 0.5), exact(100));
        assertTrue(generatedNoise.strictPass());
        final var baselineNoise = evaluate(exact(1), exact(10), exact(0), estimate(0.1, -0.5, 0.5));
        assertEquals(ProductionAcceptance.Status.TARGET_MISS, baselineNoise.status());
        assertFalse(baselineNoise.allocationTarget());
    }

    @Test
    public void invalidStatisticsFailClosedInEitherEngineAndMetric() {
        final var bad = List.of(estimate(Double.NaN, 1, 3), estimate(2, Double.NaN, 3),
                estimate(2, 1, Double.POSITIVE_INFINITY), estimate(2, Double.NEGATIVE_INFINITY, 3),
                estimate(2, 3, 4), estimate(2, 0, 1), estimate(-1, -2, 0),
                new ProductionAcceptance.Estimate(2, 1, 3, 1));
        for (final var invalid : bad) {
            assertEquals(ProductionAcceptance.Status.INCONCLUSIVE,
                    evaluate(invalid, exact(10), exact(1), exact(100)).status());
            assertEquals(ProductionAcceptance.Status.INCONCLUSIVE,
                    evaluate(exact(1), invalid, exact(1), exact(100)).status());
            assertEquals(ProductionAcceptance.Status.INCONCLUSIVE,
                    evaluate(exact(1), exact(10), invalid, exact(100)).status());
            assertEquals(ProductionAcceptance.Status.INCONCLUSIVE,
                    evaluate(exact(1), exact(10), exact(1), invalid).status());
        }
        assertEquals(ProductionAcceptance.Status.INCONCLUSIVE,
                evaluate(exact(0), exact(10), exact(1), exact(100)).status());
        assertEquals(ProductionAcceptance.Status.INCONCLUSIVE,
                evaluate(estimate(1, -1, 2), exact(10), exact(1), exact(100)).status());
        assertEquals(ProductionAcceptance.Status.INCONCLUSIVE,
                evaluate(exact(1), exact(10), null, exact(100)).status());
        assertEquals(ProductionAcceptance.Status.INCONCLUSIVE,
                evaluate(exact(Double.MIN_VALUE), exact(Double.MAX_VALUE), exact(1), exact(100)).status());
    }

    @Test
    public void missingPairsIncludeCompletelyAbsentCombinations() {
        final var other = key("1k", "reused");
        final var results = ProductionAcceptance.evaluate(List.of(KEY, other), List.of(
                new ProductionAcceptance.Sample(KEY, "generated", exact(1), exact(1))));
        assertEquals(2, results.size());
        assertTrue(results.stream().allMatch(it -> it.status() == ProductionAcceptance.Status.MISSING_PAIR));
        assertTrue(results.stream().noneMatch(ProductionAcceptance.Verdict::strictPass));
    }

    @Test
    public void fullParameterKeyPreventsCrossPairing() {
        final var other = key("seed", "reused");
        final var results = ProductionAcceptance.evaluate(List.of(KEY, other), List.of(
                new ProductionAcceptance.Sample(KEY, "generated", exact(1), exact(1)),
                new ProductionAcceptance.Sample(other, "jdk", exact(10), exact(100))));
        assertTrue(results.stream().allMatch(it -> it.status() == ProductionAcceptance.Status.MISSING_PAIR));
        assertEquals(KEY, new ProductionAcceptance.Key(new TreeMap<>(KEY.parameters())));
    }

    @Test
    public void rejectsDuplicateUnexpectedAndEmptyFamilies() {
        final var sample = new ProductionAcceptance.Sample(KEY, "generated", exact(1), exact(1));
        assertThrows(IllegalArgumentException.class,
                () -> ProductionAcceptance.evaluate(List.of(KEY), List.of(sample, sample)));
        assertThrows(IllegalArgumentException.class,
                () -> ProductionAcceptance.evaluate(List.of(key("64k", "fresh")), List.of(sample)));
        assertThrows(IllegalArgumentException.class,
                () -> ProductionAcceptance.evaluate(List.of(KEY, KEY), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> ProductionAcceptance.evaluate(List.of(KEY), List.of(
                        new ProductionAcceptance.Sample(KEY, "unknown", exact(1), exact(1)))));
        assertThrows(IllegalArgumentException.class,
                () -> ProductionAcceptance.evaluate(List.of(), List.of()));
    }

    @Test
    public void simultaneousScopeIncludesBothEnginesAndBothMetrics() {
        assertEquals(24, ProductionAcceptance.comparisonCount(6));
        assertEquals(1 - 0.001 / 24, ProductionAcceptance.confidenceLevel(6));
        assertTrue(ProductionAcceptance.confidenceLevel(6) > ProductionAcceptance.confidenceLevel(1));
        assertThrows(IllegalArgumentException.class, () -> ProductionAcceptance.comparisonCount(0));
    }

    private static ProductionAcceptance.Verdict evaluate(final ProductionAcceptance.Estimate generatedTime,
                                                         final ProductionAcceptance.Estimate jdkTime,
                                                         final ProductionAcceptance.Estimate generatedAllocation,
                                                         final ProductionAcceptance.Estimate jdkAllocation) {
        return ProductionAcceptance.evaluate(List.of(KEY), List.of(
                new ProductionAcceptance.Sample(KEY, "generated", generatedTime, generatedAllocation),
                new ProductionAcceptance.Sample(KEY, "jdk", jdkTime, jdkAllocation))).get(0);
    }

    @Test
    public void betterBothAcceptsConservativeWeakerWinsWithoutChangingTheOriginalPolicy() {
        final var samples = List.of(
                new ProductionAcceptance.Sample(KEY, "generated", estimate(8, 7, 9), estimate(70, 60, 80)),
                new ProductionAcceptance.Sample(KEY, "jdk", estimate(12, 11, 13), estimate(100, 90, 110)));
        assertEquals(ProductionAcceptance.Status.WEAKER_WIN,
                ProductionAcceptance.evaluate(List.of(KEY), samples).get(0).status());
        final var relaxed = ProductionAcceptance.evaluate(List.of(KEY), samples, ProductionAcceptance.Policy.BETTER_BOTH).get(0);
        assertTrue(relaxed.strictPass());
        assertTrue(relaxed.timeTarget());
        assertTrue(relaxed.allocationTarget());
    }

    @Test
    public void betterBothRejectsTouchingIntervalsAndEitherMetricLoss() {
        for (final var samples : List.of(
                List.of(new ProductionAcceptance.Sample(KEY, "generated", estimate(8, 7, 10), exact(50)),
                        new ProductionAcceptance.Sample(KEY, "jdk", exact(10), exact(100))),
                List.of(new ProductionAcceptance.Sample(KEY, "generated", exact(8), estimate(90, 80, 100)),
                        new ProductionAcceptance.Sample(KEY, "jdk", exact(10), exact(100))),
                List.of(new ProductionAcceptance.Sample(KEY, "generated", exact(11), exact(50)),
                        new ProductionAcceptance.Sample(KEY, "jdk", exact(10), exact(100))),
                List.of(new ProductionAcceptance.Sample(KEY, "generated", exact(8), exact(101)),
                        new ProductionAcceptance.Sample(KEY, "jdk", exact(10), exact(100))))) {
            assertFalse(ProductionAcceptance.evaluate(List.of(KEY), samples,
                    ProductionAcceptance.Policy.BETTER_BOTH).get(0).strictPass());
        }
    }

    @Test
    public void betterBothStillRejectsAllocationFloorMissingAndInvalidStatistics() {
        final var policy = ProductionAcceptance.Policy.BETTER_BOTH;
        for (final var baseline : List.of(0.0, 0.1, ProductionAcceptance.ALLOCATION_FLOOR)) {
            assertFalse(ProductionAcceptance.evaluate(List.of(KEY), List.of(
                    new ProductionAcceptance.Sample(KEY, "generated", exact(8), exact(0)),
                    new ProductionAcceptance.Sample(KEY, "jdk", exact(10), exact(baseline))), policy).get(0).strictPass());
        }
        assertEquals(ProductionAcceptance.Status.MISSING_PAIR,
                ProductionAcceptance.evaluate(List.of(KEY), List.of(), policy).get(0).status());
        assertEquals(ProductionAcceptance.Status.INCONCLUSIVE,
                ProductionAcceptance.evaluate(List.of(KEY), List.of(
                        new ProductionAcceptance.Sample(KEY, "generated", estimate(8, 7, Double.NaN), exact(50)),
                        new ProductionAcceptance.Sample(KEY, "jdk", exact(10), exact(100))), policy).get(0).status());
        assertThrows(NullPointerException.class, () -> ProductionAcceptance.evaluate(List.of(KEY), List.of(), null));
    }

    private static ProductionAcceptance.Estimate exact(final double value) {
        return estimate(value, value, value);
    }

    private static ProductionAcceptance.Estimate estimate(final double score, final double lower, final double upper) {
        return new ProductionAcceptance.Estimate(score, lower, upper, 10);
    }

    private static ProductionAcceptance.Key key(final String size, final String lifecycle) {
        return new ProductionAcceptance.Key(Map.of("workload", "example", "inputSize", size, "lifecycle", lifecycle));
    }
}
