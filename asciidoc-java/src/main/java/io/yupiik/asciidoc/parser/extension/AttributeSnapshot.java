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
package io.yupiik.asciidoc.parser.extension;

import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import java.util.Map;

/** Stored values only: lookup never evaluates counters, resolves sources or mutates attributes. */
public final class AttributeSnapshot {
    private final AttributeEnvironment environment;
    private final Map<String, String> values;

    private AttributeSnapshot(final Map<String, String> attributes) {
        environment = AttributeEnvironment.copyOf(attributes);
        values = environment.immutableValues();
    }

    public static AttributeSnapshot of(final Map<String, String> attributes) {
        return new AttributeSnapshot(attributes);
    }

    public String value(final String name) {
        return values.get(name);
    }

    public Map<String, String> values() {
        return values;
    }

    public boolean isExplicitlyUnset(final String name) {
        return AttributeEnvironment.isExplicitlyUnset(environment, name);
    }
}
