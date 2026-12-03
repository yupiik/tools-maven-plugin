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
package io.yupiik.tools.generator.generic.contributor;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;

import static java.util.concurrent.CompletableFuture.completedFuture;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ContextContributorTest {
    @Test
    @SuppressWarnings("deprecation")
    void legacyFactoryRetainsConfigurationLookup() {
        final var contributor = new ContextContributor() {
            @Override
            public String name() {
                return "test";
            }

            @Override
            public CompletionStage<Map<String, Object>> contribute(final Map<String, String> configuration,
                                                                   final Executor executor) {
                return completedFuture(Map.of());
            }
        };
        final var result = contributor.configuration(Map.of("value", "configured", "other", "plain"),
                configuration -> () -> Map.of(
                        "prefixed", configuration.get("contributors.test.value").orElseThrow(),
                        "plain", configuration.get("other").orElseThrow(),
                        "missing", configuration.get("absent").orElse("fallback")));
        assertEquals(Map.of("prefixed", "configured", "plain", "plain", "missing", "fallback"), result);
    }
}
