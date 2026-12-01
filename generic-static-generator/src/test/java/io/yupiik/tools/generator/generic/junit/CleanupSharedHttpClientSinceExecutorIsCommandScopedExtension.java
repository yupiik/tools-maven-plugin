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
package io.yupiik.tools.generator.generic.junit;

import io.yupiik.fusion.framework.api.RuntimeContainer;
import io.yupiik.fusion.testing.impl.FusionParameterResolver;
import io.yupiik.tools.generator.generic.contributor.impl.SharedHttpClient;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import static java.util.Objects.requireNonNull;

public class CleanupSharedHttpClientSinceExecutorIsCommandScopedExtension implements AfterEachCallback {
    @Override
    public void afterEach(final ExtensionContext context) {
        final var container = context
                .getStore(ExtensionContext.Namespace.create(FusionParameterResolver.class))
                .get(RuntimeContainer.class, RuntimeContainer.class);
        try (final var sharedHttpClientInstance = requireNonNull(container).lookup(SharedHttpClient.class)) {
            sharedHttpClientInstance.instance().close();
        }
    }
}
