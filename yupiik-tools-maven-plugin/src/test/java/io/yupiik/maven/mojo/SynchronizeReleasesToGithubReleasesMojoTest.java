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
package io.yupiik.maven.mojo;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.json.bind.Jsonb;
import jakarta.json.bind.JsonbBuilder;
import jakarta.json.bind.JsonbConfig;
import org.apache.maven.execution.DefaultMavenExecutionRequest;
import org.apache.maven.execution.MavenSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static java.util.stream.Collectors.joining;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SynchronizeReleasesToGithubReleasesMojoTest {
    @Test
    void createsAllReleasesAndMarksHighestAsLatest(@TempDir final Path workdir) throws Exception {
        final var scenario = new Scenario();
        scenario.versions = List.of("1.0.0", "1.1.0");
        run(scenario, workdir, true);

        final var posts = requests(scenario, "POST");
        assertEquals(2, posts.size());
        posts.forEach(r -> assertTrue(r.body.contains("\"make_latest\":false"), r.body));

        final var patches = requests(scenario, "PATCH");
        assertEquals(1, patches.size());
        assertEquals("/api/repos/yupiik/demo/releases/" + scenario.ids.get("1.1.0"), patches.get(0).path);
        assertTrue(patches.get(0).body.contains("\"make_latest\":true"), patches.get(0).body);
    }

    @Test
    void backfillingOlderVersionDoesNotStealLatest(@TempDir final Path workdir) throws Exception {
        final var scenario = new Scenario();
        scenario.versions = List.of("1.0.0", "1.1.0");
        scenario.existing = List.of(release(11, "1.1.0", false));
        run(scenario, workdir, true);

        final var posts = requests(scenario, "POST");
        assertEquals(1, posts.size());
        assertTrue(posts.get(0).body.contains("\"make_latest\":false"), posts.get(0).body);

        final var patches = requests(scenario, "PATCH");
        assertEquals(1, patches.size());
        assertEquals("/api/repos/yupiik/demo/releases/11", patches.get(0).path);
        assertTrue(patches.get(0).body.contains("\"make_latest\":true"), patches.get(0).body);
    }

    @Test
    void doesNotPatchWhenHighestIsAlreadyLatest(@TempDir final Path workdir) throws Exception {
        final var scenario = new Scenario();
        scenario.versions = List.of("1.0.0", "1.1.0");
        scenario.existing = List.of(release(11, "1.1.0", true));
        run(scenario, workdir, true);

        assertEquals(1, requests(scenario, "POST").size());
        assertEquals(0, requests(scenario, "PATCH").size());
    }

    @Test
    void makeLatestDisabledDoesNotTouchLatest(@TempDir final Path workdir) throws Exception {
        final var scenario = new Scenario();
        scenario.versions = List.of("1.0.0", "1.1.0");
        run(scenario, workdir, false);

        final var posts = requests(scenario, "POST");
        assertEquals(2, posts.size());
        posts.forEach(r -> assertFalse(r.body.contains("make_latest"), r.body));
        assertEquals(0, requests(scenario, "PATCH").size());
    }

    private static List<Request> requests(final Scenario scenario, final String method) {
        return scenario.requests.stream().filter(r -> method.equals(r.method)).toList();
    }

    private static Map<String, Object> release(final long id, final String name, final boolean makeLatest) {
        return Map.of(
                "id", id,
                "name", name,
                "tag_name", "demo-" + name,
                "make_latest", makeLatest,
                "draft", false,
                "prerelease", false,
                "assets", List.of());
    }

    private void run(final Scenario scenario, final Path workdir, final boolean makeLatest) throws Exception {
        try (final var jsonb = JsonbBuilder.create(new JsonbConfig().setProperty("johnzon.skip-cdi", true))) {
            final var http = HttpServer.create(new InetSocketAddress(0), 64);
            try {
                http.createContext("/", exchange -> onRequest(exchange, jsonb, scenario));
                http.start();
                final var base = "http://localhost:" + http.getAddress().getPort();
                final var mojo = new SynchronizeReleasesToGithubReleasesMojo();
                set(mojo, "force", false);
                set(mojo, "forceHttpV1", true);
                set(mojo, "attachIfExists", false);
                set(mojo, "makeLatest", makeLatest);
                set(mojo, "artifacts", List.of(spec()));
                set(mojo, "githubServerId", "github.com");
                set(mojo, "nexusServerId", null);
                set(mojo, "mavenRepositoryBaseUrl", base + "/maven/");
                set(mojo, "githubRepository", "yupiik/demo");
                set(mojo, "githubBaseApi", base + "/api/");
                set(mojo, "threads", 4);
                set(mojo, "workdir", workdir.toString());
                set(mojo, "dryRun", false);
                set(mojo, "maxCommitMessageLength", 1024);
                set(mojo, "session", new MavenSession(null, null, new DefaultMavenExecutionRequest(), null));
                mojo.execute();
            } finally {
                http.stop(0);
            }
        }
    }

    private static SynchronizeReleasesToGithubReleasesMojo.ReleaseSpec spec() {
        final var spec = new SynchronizeReleasesToGithubReleasesMojo.ReleaseSpec();
        spec.setGroupId("io.yupiik.test");
        spec.setArtifactId("demo");
        spec.setArtifacts(List.of());
        return spec;
    }

    private static void set(final Object instance, final String name, final Object value) throws Exception {
        final var field = SynchronizeReleasesToGithubReleasesMojo.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(instance, value);
    }

    private static void onRequest(final HttpExchange exchange, final Jsonb jsonb, final Scenario scenario) throws IOException {
        final var path = exchange.getRequestURI().getPath();
        final var method = exchange.getRequestMethod();
        final var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        scenario.requests.add(new Request(method, path, body));
        if (path.startsWith("/maven/")) {
            reply(exchange, 200, metadata(scenario));
            return;
        }
        if ("GET".equals(method) && path.endsWith("/tags")) {
            reply(exchange, 200, "[]");
        } else if ("GET".equals(method) && path.endsWith("/releases")) {
            reply(exchange, 200, jsonb.toJson(scenario.existing));
        } else if ("GET".equals(method) && path.endsWith("/branches/main")) {
            reply(exchange, 200, "{}");
        } else if ("POST".equals(method) && path.endsWith("/releases")) {
            final var payload = jsonb.fromJson(body, Map.class);
            final var name = String.valueOf(payload.get("name"));
            final var id = scenario.idsSequence.incrementAndGet();
            scenario.ids.put(name, id);
            reply(exchange, 201, jsonb.toJson(Map.of(
                    "id", id,
                    "name", name,
                    "draft", false,
                    "prerelease", false,
                    "make_latest", payload.get("make_latest") == null ? Boolean.FALSE : payload.get("make_latest"),
                    "tag_name", String.valueOf(payload.get("tag_name")),
                    "assets", List.of())));
        } else if ("PATCH".equals(method) && path.contains("/releases/")) {
            reply(exchange, 200, "{}");
        } else {
            reply(exchange, 404, "{\"message\":\"Not Found\"}");
        }
    }

    private static String metadata(final Scenario scenario) {
        final var versions = scenario.versions.stream().map(v -> "      <version>" + v + "</version>\n").collect(joining());
        final var latest = scenario.versions.get(scenario.versions.size() - 1);
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<metadata>\n" +
                "  <groupId>io.yupiik.test</groupId>\n" +
                "  <artifactId>demo</artifactId>\n" +
                "  <versioning>\n" +
                "    <latest>" + latest + "</latest>\n" +
                "    <release>" + latest + "</release>\n" +
                "    <versions>\n" + versions +
                "    </versions>\n" +
                "    <lastUpdated>20240101000000</lastUpdated>\n" +
                "  </versioning>\n" +
                "</metadata>\n";
    }

    private static void reply(final HttpExchange exchange, final int code, final String body) throws IOException {
        final var bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(code, bytes.length);
        try (final var out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private record Request(String method, String path, String body) {
    }

    private static final class Scenario {
        private List<String> versions = List.of();
        private List<Map<String, Object>> existing = List.of();
        private final List<Request> requests = Collections.synchronizedList(new ArrayList<>());
        private final Map<String, Long> ids = new ConcurrentHashMap<>();
        private final AtomicLong idsSequence = new AtomicLong();
    }
}