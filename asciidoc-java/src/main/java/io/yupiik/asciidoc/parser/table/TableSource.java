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
package io.yupiik.asciidoc.parser.table;

import java.util.AbstractMap;
import java.util.Map;
import java.util.Set;

/**
 * Internal source provenance for the BROAD Markdown table extension.
 * The immutable options retain ordinary Map entries, equality and hash codes;
 * no synthetic user attribute or public model component is introduced.
 * A generic Map copy deliberately loses the provenance, like a manually built table.
 */
public final class TableSource extends AbstractMap<String, String> {
    private final Map<String, String> options;

    private TableSource(final Map<String, String> options) {
        this.options = Map.copyOf(options);
    }

    public static Map<String, String> markdownOptions(final Map<String, String> options) {
        return new TableSource(options);
    }

    public static boolean isMarkdown(final Map<String, String> options) {
        return options instanceof TableSource;
    }

    @Override
    public String get(final Object key) {
        return options.get(key);
    }

    @Override
    public boolean containsKey(final Object key) {
        return options.containsKey(key);
    }

    @Override
    public Set<Entry<String, String>> entrySet() {
        return options.entrySet();
    }
}
