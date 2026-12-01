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

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.yupiik.fusion.framework.api.Instance;
import io.yupiik.fusion.framework.api.RuntimeContainer;
import io.yupiik.fusion.json.JsonMapper;
import io.yupiik.fusion.testing.MonoFusionSupport;
import io.yupiik.fusion.testing.impl.FusionParameterResolver;
import io.yupiik.tools.generator.generic.junit.CleanupSharedHttpClientSinceExecutorIsCommandScopedExtension;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.assertEquals;


class CleanUpCacheBetweenTestsSinceServerChangesOfPort implements AfterEachCallback {
    @Override
    public void afterEach(final ExtensionContext context) throws Exception {
        final var container = context
                .getStore(ExtensionContext.Namespace.create(FusionParameterResolver.class))
                .get(RuntimeContainer.class, RuntimeContainer.class);
        try (final var apCtxInstance = requireNonNull(container).lookup(GitlabService.class)) {
            final var lookup = MethodHandles.lookup();
            final var real = MethodHandles.privateLookupIn(apCtxInstance.getClass(), lookup)
                    .findVarHandle(apCtxInstance.getClass(), "real", Instance.class)
                    .get(apCtxInstance);

            if (real instanceof Instance<?> i && i.instance() instanceof GitlabService gs) {
                ((Map<?, ?>) MethodHandles.privateLookupIn(GitlabService.class, lookup)
                        .findVarHandle(GitlabService.class, "projects", ConcurrentHashMap.class)
                        .get(gs))
                        .clear();
            }
        }
    }
}

@ExtendWith({CleanUpCacheBetweenTestsSinceServerChangesOfPort.class, CleanupSharedHttpClientSinceExecutorIsCommandScopedExtension.class})
@MonoFusionSupport
abstract class BaseGitlabTest {
    private HttpServer server;
    protected int port;
    protected ExecutorService executor;

    protected abstract void initServer(HttpServer server);

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        port = server.getAddress().getPort();
        initServer(server);

        server.start();
        executor = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        executor.shutdownNow();
    }

    protected void validateAndWrite(final HttpExchange exchange, final String body) throws IOException {
        assertEquals("GET", exchange.getRequestMethod());
        assertEquals("junit5", exchange.getRequestHeaders().getFirst("private-token"));

        final var bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("content-type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        try (final var os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    protected void assertMatchesJson(final JsonMapper mapper, final String expected, final Object value) {
        assertEquals(
                mapper.fromString(Object.class, expected),
                mapper.fromString(Object.class, mapper.toString(value)));
    }
}
