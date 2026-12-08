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
package io.yupiik.asciidoc.parser.engine;

import io.yupiik.asciidoc.parser.internal.Reader;
import java.nio.file.Path;
import java.util.List;

/**
 * Stateless projection collaborator, owned by a reusable BlockEngine, not a per-invocation closure.
 */
public final class SourceProjector {
    public Reader create(final Reader parent, final Path file, final List<String> lines) {
        return SourceSupport.subReader(parent, file, lines);
    }
}
