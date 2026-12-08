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

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.parser.SourceListener;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.table.TableCellReader;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;

/** Physical reader projection and source-listener reporting, independent of grammar. */
public final class SourceSupport {
    private SourceSupport() {
    }

    public static Reader subReader(final Reader parent, final Path file, final List<String> lines) {
        return subReader(parent, file, lines, parent == null ? 0 : Math.max(0, parent.getLineOffset() - lines.size() - 1), -1);
    }

    /** Project a delimited body using the opening line as the owner of its base include group. */
    public static Reader delimitedBodyReader(final Reader parent, final List<String> lines, final int from) {
        return subReader(parent, null, lines, from, from - 1);
    }

    private static Reader subReader(final Reader parent, final Path file, final List<String> lines, final int from, final int owner) {
        if (file == null && parent instanceof TableCellReader cell) {
            return cell.project(lines, IntStream.range(from, from + lines.size()).boxed().toList(), false);
        }
        if (file == null && parent instanceof SourceStream.SourceReader source) {
            return source.project(lines, IntStream.range(from, from + lines.size()).boxed().toList(), false, owner);
        }
        if (parent == null) {
            return new Reader(lines, file, null);
        }
        return new Reader(lines, file == null ? parent.getFile() : file, parent.getSourceListener());
    }

    public static Reader listItemReader(final Reader parent, final Path file, final List<String> lines) {
        if (file == null && parent instanceof TableCellReader cell) {
            final int from = Math.max(0, parent.getLineOffset() - lines.size());
            return cell.project(lines, IntStream.range(from, from + lines.size()).boxed().toList(), true);
        }
        if (file == null && parent instanceof SourceStream.SourceReader source) {
            final int from = Math.max(0, parent.getLineOffset() - lines.size());
            return source.project(lines, IntStream.range(from, from + lines.size()).boxed().toList(), true);
        }
        if (parent == null) {
            return new ListItemReader(lines, file, null);
        }
        return new ListItemReader(lines, file == null ? parent.getFile() : file, parent.getSourceListener());
    }

    public static void reportSource(final SourceListener listener, final List<Element> elements, final List<SourceSpan> spans) {
        for (int i = 0; i < elements.size(); i++) {
            final var span = spans.get(i);
            if (span != null) {
                listener.onElement(elements.get(i), span);
            }
        }
    }

    public static SourceSpan sourceSpan(final Reader reader, final int startLine, final int endLine) {
        if (reader instanceof TableCellReader cell) {
            return cell.span(startLine, endLine);
        }
        if (reader instanceof SourceStream.SourceReader source) {
            return source.span(startLine, endLine);
        }
        if (startLine < 1) {
            return null;
        }
        final var lines = reader.getOriginalLines();
        int end = Math.min(endLine, lines.size());
        while (end > startLine && lines.get(end - 1).isBlank()) {
            end--;
        }
        if (end < startLine) {
            return null;
        }
        return new SourceSpan(reader.getFile(), startLine, end, String.join("\n", lines.subList(startLine - 1, end)));
    }

    public static boolean isListItemReader(final Reader reader) {
        return reader instanceof ListItemReader || reader instanceof SourceStream.SourceReader source && source.listItem() ||
                reader instanceof TableCellReader cell && cell.listItem();
    }

    private static final class ListItemReader extends Reader {
        private ListItemReader(final List<String> lines, final Path file, final SourceListener listener) {
            super(lines, file, listener);
        }
    }
}
