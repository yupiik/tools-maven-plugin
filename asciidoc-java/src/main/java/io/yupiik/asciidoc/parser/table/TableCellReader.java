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

import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.Reader;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** A cell-local cursor with origins installed before block parsing or source publication. */
public final class TableCellReader extends Reader {
    private final List<SourceSpan> origins;
    private final boolean asciidoc;
    private final boolean listItem;

    public TableCellReader(final Reader parent, final List<String> lines, final List<SourceSpan> origins,
                           final boolean asciidoc, final boolean listItem) {
        super(lines, parent.getFile(), parent.getSourceListener());
        this.origins = origins;
        this.asciidoc = asciidoc;
        this.listItem = listItem;
    }

    public boolean asciidoc() {
        return asciidoc;
    }

    public boolean listItem() {
        return listItem;
    }

    /** Offsets are supplied by the consuming block/list, not found by searching source text. */
    public TableCellReader project(final List<String> lines, final List<Integer> offsets, final boolean item) {
        if (origins.isEmpty()) {
            return new TableCellReader(this, lines, List.of(), asciidoc, item);
        }
        final var projected = new ArrayList<SourceSpan>(lines.size());
        for (final int offset : offsets) {
            projected.add(origins.get(offset));
        }
        return new TableCellReader(this, lines, projected, asciidoc, item);
    }

    public SourceSpan span(final int start, final int end) {
        final var lines = getOriginalLines();
        if (lines == null || start < 1 || start > lines.size() || origins.isEmpty()) {
            return null;
        }
        int last = Math.min(end, lines.size());
        while (last > start && lines.get(last - 1).isBlank()) {
            last--;
        }
        if (last < start) {
            return null;
        }
        final var first = origins.get(start - 1);
        int sameFileEnd = start;
        while (sameFileEnd < last && Objects.equals(first.file(), origins.get(sameFileEnd).file())) {
            sameFileEnd++;
        }
        return new SourceSpan(first.file(), first.startLine(), origins.get(sameFileEnd - 1).endLine(),
                String.join("\n", lines.subList(start - 1, sameFileEnd)));
    }
}
