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
package io.yupiik.tools.generator.generic.contributor.impl.gitlab;

import com.sun.net.httpserver.HttpServer;
import io.yupiik.fusion.json.JsonMapper;
import io.yupiik.fusion.testing.Fusion;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GitlabProjectCacheTest extends BaseGitlabTest {
    private final AtomicInteger requests = new AtomicInteger();

    @Override
    protected void initServer(final HttpServer server) {
        requests.set(0);
        server.createContext("/api/v4/projects", exchange -> {
            requests.incrementAndGet();
            validateAndWrite(exchange, "[{\"id\":" + port + "}]");
        });
    }

    @Test
    void cachesProjectsForCurrentServer(@Fusion final GitlabProjectContributor contributor,
                                       @Fusion final JsonMapper mapper) {
        final var configuration = Map.of(
                "cache", "true",
                "gitlab.baseUrl", "http://localhost:" + port,
                "gitlab.headers", "private-token: junit5");
        final var expected = "{\"projects\":[{\"id\":" + port + "}]}";
        for (int i = 0; i < 2; i++) {
            assertMatchesJson(mapper, expected, contributor.contribute(configuration, executor).toCompletableFuture().join());
        }
        assertEquals(1, requests.get(), "Each test must populate its own cache and reuse it within the test");
    }
}
