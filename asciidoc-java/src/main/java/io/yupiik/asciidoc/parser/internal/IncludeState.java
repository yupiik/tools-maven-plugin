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
package io.yupiik.asciidoc.parser.internal;

/**
 * Where the parser is in a chain of includes.
 *
 * @param depth         the depth of the file being read, 0 for the root document and 1 for a file it includes.
 * @param readsIncludes whether the include lines of the file being read are read.
 * @param configuration the include policy of the document when its header overrides the one of the parser, else {@code null}.
 */
public record IncludeState(int depth, boolean readsIncludes, IncludeConfiguration configuration) {
    public IncludeState(final int depth, final boolean readsIncludes) {
        this(depth, readsIncludes, null);
    }

    /**
     * @param defaults the include policy of the parser.
     * @return the policy of the document if its header overrides it, else the one of the parser.
     */
    public IncludeConfiguration configuration(final IncludeConfiguration defaults) {
        return configuration == null ? defaults : configuration;
    }

    public IncludeState with(final IncludeConfiguration configuration) {
        return configuration == this.configuration ? this : new IncludeState(depth, readsIncludes, configuration);
    }
}
