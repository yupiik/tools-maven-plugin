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

import io.yupiik.asciidoc.parser.SourceSpan;

import io.yupiik.asciidoc.parser.Parser.SyntaxProfile;
import io.yupiik.asciidoc.parser.internal.Reader;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Immutable source-content lookahead, bounded by the current container. Preprocessing has already
 * run.
 */
public final class BlockInput {
    private final Reader.Lookahead source;
    private final String first;
    private final Supplier<AttributeSnapshot> attributes;
    private final Map<String, String> options;
    private final SyntaxProfile profile;
    private final boolean listItem;

    BlockInput(
            final Reader.Lookahead source,
            final String first,
            final Supplier<AttributeSnapshot> attributes,
            final Map<String, String> options,
            final boolean broad,
            final boolean listItem) {
        this.source = source;
        this.first = first;
        this.attributes = attributes;
        this.options = options;
        this.profile = broad ? SyntaxProfile.BROAD : SyntaxProfile.ASCIIDOCTOR;
        this.listItem = listItem;
    }

    public int lineCount() {
        return source.lineCount();
    }

    public String line(final int offset) {
        java.util.Objects.checkIndex(offset, lineCount());
        return offset == 0 ? first : source.line(offset);
    }

    public SourceSpan origin(final int offset) {
        return source.origin(offset);
    }

    public AttributeSnapshot attributes() {
        return attributes.get();
    }

    public Map<String, String> options() {
        return options;
    }

    public SyntaxProfile syntaxProfile() {
        return profile;
    }

    public boolean isListItem() {
        return listItem;
    }
}
