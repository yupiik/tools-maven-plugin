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

import io.yupiik.asciidoc.parser.table.TableCellReader;

import io.yupiik.asciidoc.parser.engine.SourceStream;

import io.yupiik.asciidoc.parser.SourceSpan;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.parser.engine.BlockEngine;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.engine.SourceSupport;
import io.yupiik.asciidoc.parser.internal.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/** Accepted block construction using its actual source owner; never exposes the mutable cursor. */
public final class BlockCommit {
    private final BlockEngine owner;
    private final ParsingContext context;
    private final BlockInput input;
    private final int consumed;
    private final int offset;
    private boolean active = true;

    BlockCommit(
            final BlockEngine owner,
            final ParsingContext context,
            final BlockInput input,
            final int consumed,
            final int offset) {
        this.owner = owner;
        this.context = context;
        this.input = input;
        this.consumed = consumed;
        this.offset = offset;
    }

    private void check() {
        if (!active) {
            throw new IllegalStateException("Accepted construction has ended");
        }
    }

    void end() {
        active = false;
    }

    public int lineCount() {
        check();
        return consumed;
    }

    public String line(final int index) {
        check();
        java.util.Objects.checkIndex(index, consumed);
        return input.line(index);
    }

    public SourceSpan origin(final int index) {
        check();
        java.util.Objects.checkIndex(index, consumed);
        return input.origin(index);
    }

    public Map<String, String> options() {
        check();
        return input.options();
    }

    public AttributeSnapshot attributes() {
        check();
        return input.attributes();
    }

    public List<Element> parseBlocks(final int from, final int to) {
        check();
        if (from < 0 || from >= to || to > consumed || to - from == consumed) {
            throw new IllegalArgumentException(
                    "Child block range must be a nonempty strict subrange");
        }
        final var lines = new ArrayList<String>();
        for (int i = from; i < to; i++) {
            lines.add(input.line(i));
        }
        final var offsets = IntStream.range(offset + from, offset + to).boxed().toList();
        final var parent = context.reader();
        final Reader reader;
        if (parent instanceof SourceStream.SourceReader source) {
            reader = source.project(lines, offsets, false);
        } else if (parent instanceof TableCellReader cell) {
            reader = cell.project(lines, offsets, false);
        } else {
            final var origins = new ArrayList<SourceSpan>();
            for (int i = from; i < to; i++) {
                origins.add(input.origin(i));
            }
            reader =
                    new TableCellReader(
                            parent,
                            lines,
                            parent.getSourceListener() == null ? List.of() : origins,
                            true,
                            false);
        }
        return owner.blocks(
                ParsingContext.blocks(
                        context.document(),
                        reader,
                        l -> true,
                        context.resolver(),
                        context.includes(),
                        context.attributes(),
                        true,
                        false,
                        false,
                        false,
                        false,
                        context.broad(),
                        false,
                        owner,
                        owner.sourceProjector()));
    }
}
