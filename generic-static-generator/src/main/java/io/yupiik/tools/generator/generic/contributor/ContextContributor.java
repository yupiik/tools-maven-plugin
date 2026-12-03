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

import io.yupiik.fusion.framework.api.Instance;
import io.yupiik.fusion.framework.api.RuntimeContainer;
import io.yupiik.fusion.framework.api.configuration.Configuration;
import io.yupiik.fusion.framework.api.container.DefaultInstance;
import io.yupiik.fusion.framework.api.container.DelegatingRuntimeContainer;
import io.yupiik.fusion.framework.api.container.FusionBean;
import io.yupiik.fusion.framework.api.exception.MissingContextException;

import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.function.Supplier;

import static java.util.Comparator.comparing;
import static java.util.Optional.ofNullable;

public interface ContextContributor {
    /**
     * Identifier of the contributor.
     *
     * @return the contributor's name.
     */
    String name();

    /**
     * The method computing the contributor data.
     *
     * @param configuration configuration to make the contribution specific.
     * @param executor      contextual executor if needed.
     * @return the contribution.
     */
    CompletionStage<Map<String, Object>> contribute(Map<String, String> configuration, Executor executor);

    /**
     * Mainly a helper to create a {@link Configuration} from a map.
     * Keys starting with the contributor prefix ({@code contributors.<name>.}) are read with the
     * prefix stripped, other keys are read as-is - so a map stemming from a {@code <contributors>
     * <configuration>} block can use plain property names.
     *
     * @param configuration input.
     * @return the configuration.
     */
    default Configuration configuration(final Map<String, String> configuration) {
        final var prefix = "contributors." + name() + ".";
        return k -> ofNullable(configuration.get(k.startsWith(prefix) ? k.substring(prefix.length()) : k));
    }

    /**
     * Creates a model using a caller-provided configuration factory.
     *
     * @param configuration the configuration map to serve.
     * @param factory the model factory.
     * @param <T> the model type.
     * @return the built model instance.
     * @deprecated use {@link #configuration(RuntimeContainer, Class, Map)} with a registered configuration bean.
     */
    @Deprecated
    default <T> T configuration(final Map<String, String> configuration, final Function<Configuration, Supplier<T>> factory) {
        return factory.apply(configuration(configuration)).get();
    }

    /**
     * Creates a {@code @RootConfiguration} model from a map using the fusion-generated configuration
     * bean for {@code expectedType} (the {@code <Model>$RootConfiguration$FusionBean} registered by the
     * fusion processor). A temporary container serves the given map as in-memory
     * {@link Configuration} and the generated bean builds the model with the regular generated
     * configuration factory - no reference to generated classes from this helper.
     *
     * @param container the container holding the generated configuration bean.
     * @param expectedType  the {@code @RootConfiguration} model type to build.
     * @param configuration the configuration map to serve.
     * @param <T>           the model type.
     * @return the built model instance.
     */
    default <T> T configuration(final RuntimeContainer container, final Class<T> expectedType, final Map<String, String> configuration) {
        final var conf = configuration(configuration);
        final var bean = ofNullable(container.getBeans().getBeans().get(expectedType))
                .orElseThrow(() -> new IllegalArgumentException("No '" + expectedType.getTypeName() + "' registered"))
                .stream()
                .max(comparing(FusionBean::priority))
                .orElseThrow(() -> new IllegalArgumentException("No '" + expectedType.getTypeName() + "' found"));
        try (final var instance = container.getContexts().findContext(bean.scope())
                .orElseThrow(() -> new MissingContextException(bean.scope().getName()))
                .getOrCreate(new DelegatingRuntimeContainer(container) {
                    @Override
                    @SuppressWarnings("unchecked")
                    public <TP> Instance<TP> lookup(final Type type) {
                        if (type == Configuration.class) {
                            return new DefaultInstance<>(null, this, (TP) conf, List.of());
                        }
                        return super.lookup(type);
                    }
                }, bean)) { // pure config so can be auto closed normally, no injection or dependent issue
            return expectedType.cast(instance.instance());
        }
    }
}
