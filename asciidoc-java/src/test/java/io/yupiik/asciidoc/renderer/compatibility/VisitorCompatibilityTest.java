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
package io.yupiik.asciidoc.renderer.compatibility;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.ConditionalBlock;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.renderer.DelegatingVisitor;
import io.yupiik.asciidoc.renderer.Visitor;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class VisitorCompatibilityTest {
    @Test
    @SuppressWarnings("unchecked")
    void forwardsEveryVisitorEntryPointExactlyOnce() throws Exception {
        final var calls = new ArrayList<String>();
        final var result = new Object();
        final ConditionalBlock.Context context = key -> "value";
        final var delegate = (Visitor<Object>) Proxy.newProxyInstance(Visitor.class.getClassLoader(),
                new Class<?>[]{Visitor.class}, (proxy, method, args) -> {
                    calls.add(method.getName());
                    return switch (method.getName()) {
                        case "result" -> result;
                        case "context" -> context;
                        default -> null;
                    };
                });
        final var visitor = new DelegatingVisitor<>(delegate);
        for (final var method : Visitor.class.getDeclaredMethods()) {
            if (method.isSynthetic() || !java.lang.reflect.Modifier.isPublic(method.getModifiers())) {
                continue;
            }
            calls.clear();
            final var actual = method.invoke(visitor, new Object[method.getParameterCount()]);
            assertEquals(List.of(method.getName()), calls, method.toString());
            if ("result".equals(method.getName())) {
                assertSame(result, actual);
            } else if ("context".equals(method.getName())) {
                assertSame(context, actual);
            }
        }
    }

    @Test
    void bodyDelegationIsNotLeafInterception() {
        final var seen = new ArrayList<String>();
        final var delegate = new Visitor<Void>() {
            @Override
            public void visitText(final Text element) {
                seen.add("delegate:" + element.value());
            }
        };
        final var decorator = new DelegatingVisitor<>(delegate) {
            @Override
            public void visitText(final Text element) {
                seen.add("decorator:" + element.value());
                super.visitText(element);
            }
        };
        decorator.visitBody(new Body(List.of(text("whole call"))));
        assertEquals(List.of("delegate:whole call"), seen);
        decorator.visitText(text("direct call"));
        assertEquals(List.of("delegate:whole call", "decorator:direct call", "delegate:direct call"), seen);
    }

    @Test
    void selectsOnlyFirstMatchingElseBranchAndEvaluatesOnce() {
        final var seen = new ArrayList<String>();
        final var evaluations = new AtomicInteger();
        final var visitor = new Visitor<Void>() {
            @Override
            public ConditionalBlock.Context context() {
                return key -> "chosen";
            }

            @Override
            public void visitText(final Text element) {
                seen.add(element.value());
            }
        };
        final var block = new ConditionalBlock(ctx -> {
            evaluations.incrementAndGet();
            return false;
        }, List.of(text("not selected")), List.of(
                new ConditionalBlock(ctx -> false, List.of(text("not selected either")), Map.of()),
                new ConditionalBlock(ctx -> "chosen".equals(ctx.attribute("mode")),
                        List.of(new ConditionalBlock(ctx -> false, List.of(), List.of(
                                new ConditionalBlock(ctx -> true, List.of(text("nested else")), Map.of())), Map.of())), Map.of()),
                new ConditionalBlock(ctx -> {
                    throw new AssertionError("must short circuit");
                }, List.of(), Map.of())), Map.of());
        visitor.visitConditionalBlock(block);
        assertEquals(List.of("nested else"), seen);
        assertEquals(1, evaluations.get());
        visitor.visitConditionalBlock(new ConditionalBlock(ctx -> true, List.of(text("then")),
                block.elseBranches(), Map.of()));
        visitor.visitConditionalBlock(new ConditionalBlock(ctx -> false, List.of(text("hidden")), Map.of()));
        assertEquals(List.of("nested else", "then"), seen);
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }
}
