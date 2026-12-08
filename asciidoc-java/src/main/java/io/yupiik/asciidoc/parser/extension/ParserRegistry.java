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
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Anchor;
import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.parser.engine.BlockEngine;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.engine.SourceSupport;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Internal immutable owner-held dispatch. It never retains any invocation context. */
public final class ParserRegistry {
    private record Block(String id, Precedence order, BlockParser parser) {}

    private record Inline(String id, InlineStage stage, Precedence order, InlineParser parser) {}

    private final Map<String, String> defaults;
    private final List<Block> blocks;
    private final List<Inline> inlines;

    /** Mutable construction specifications; Parser snapshots these before invoking any factory. */
    public static final class Builder {
        private record BlockSpec(
                String id,
                Precedence order,
                java.util.function.Supplier<? extends BlockParser> factory) {}

        private record InlineSpec(
                String id,
                InlineStage stage,
                Precedence order,
                java.util.function.Supplier<? extends InlineParser> factory) {}

        private final List<BlockSpec> blocks = new ArrayList<>();
        private final List<InlineSpec> inlines = new ArrayList<>();
        private final java.util.Set<String> ids = new HashSet<>();

        private void id(final String id) {
            if (id == null || id.isBlank() || !ids.add(id)) {
                throw new IllegalArgumentException("Invalid or duplicate parser id: " + id);
            }
        }

        public void block(
                final String id,
                final Precedence order,
                final java.util.function.Supplier<? extends BlockParser> factory) {
            Objects.requireNonNull(order);
            Objects.requireNonNull(factory);
            id(id);
            blocks.add(new BlockSpec(id, order, factory));
        }

        public void inline(
                final String id,
                final InlineStage stage,
                final Precedence order,
                final java.util.function.Supplier<? extends InlineParser> factory) {
            Objects.requireNonNull(stage);
            Objects.requireNonNull(order);
            Objects.requireNonNull(factory);
            id(id);
            inlines.add(new InlineSpec(id, stage, order, factory));
        }

        public ParserRegistry snapshot() {
            return snapshot(Map.of());
        }

        public ParserRegistry snapshot(final Map<String, String> defaults) {
            final var blockSpecs = List.copyOf(blocks);
            final var inlineSpecs = List.copyOf(inlines);
            return new ParserRegistry(
                    Map.copyOf(defaults),
                    blockSpecs.stream()
                            .map(
                                    s ->
                                            new Block(
                                                    s.id(),
                                                    s.order(),
                                                    Objects.requireNonNull(
                                                            s.factory().get(), s.id())))
                            .toList(),
                    inlineSpecs.stream()
                            .map(
                                    s ->
                                            new Inline(
                                                    s.id(),
                                                    s.stage(),
                                                    s.order(),
                                                    Objects.requireNonNull(
                                                            s.factory().get(), s.id())))
                            .toList());
        }
    }

    private ParserRegistry(
            final Map<String, String> defaults,
            final List<Block> blocks,
            final List<Inline> inlines) {
        this.defaults = defaults;
        this.blocks = List.copyOf(blocks);
        this.inlines = List.copyOf(inlines);
    }

    private Map<String, String> effective(final Map<String, String> attributes) {
        final var result =
                io.yupiik.asciidoc.parser.attribute.AttributeEnvironment.copyOf(defaults);
        io.yupiik.asciidoc.parser.attribute.AttributeEnvironment.commit(result, attributes);
        return result;
    }

    public ParserRegistry lexicalOnly() {
        return new ParserRegistry(defaults, List.of(), inlines);
    }

    public boolean hasInline() {
        return !inlines.isEmpty();
    }

    public boolean hasBlocks() {
        return !blocks.isEmpty();
    }

    public List<Element> block(
            final BlockEngine owner,
            final ParsingContext context,
            final String raw,
            final Map<String, String> options,
            final Precedence order) {
        if (blocks.stream().noneMatch(registration -> registration.order() == order)) {
            return null;
        }
        final var reader = context.reader();
        final int offset = reader.getLineOffset() - 1;
        final var input = blockInput(context, raw, options);
        for (final var registration : blocks) {
            if (registration.order() != order) {
                continue;
            }
            final var attempt =
                    Objects.requireNonNull(
                            registration.parser().recognize(input), registration.id());
            if (!attempt.matched()) {
                continue;
            }
            if (attempt.consumed() > input.lineCount()) {
                throw new IllegalArgumentException(
                        "Out-of-bounds block consumption: " + registration.id());
            }
            final var commit = new BlockCommit(owner, context, input, attempt.consumed(), offset);
            final List<Element> output;
            try {
                output = attempt.build(commit);
            } finally {
                commit.end();
            }
            for (int i = 1; i < attempt.consumed(); i++) {
                reader.nextLine();
            }
            return output;
        }
        return null;
    }


    private BlockInput blockInput(final ParsingContext context, final String raw, final Map<String, String> options) {
        final var reader = context.reader();
        final var source = reader.lookahead(context.continues(), context.attributes(), offset ->
                reader instanceof SourceStream.SourceReader expanded
                        ? expanded.originAtOffset(offset)
                        : reader instanceof TableCellReader cell
                                ? cell.span(offset + 1, offset + 1)
                                : new SourceSpan(reader.getFile(), offset + 1, offset + 1,
                                        reader.sourceLine(offset)));
        final var immutableOptions = ParsingOptions.project(Map.copyOf(options), options);
        return
                new BlockInput(
                        source,
                        raw,
                        AttributeSnapshot.of(effective(context.attributes())),
                        immutableOptions,
                        context.broad(),
                        context.listItem());
    }

    /** Pure boundary probe. Accepted construction is performed only by block(), after dispatch wins. */
    public boolean recognizesBlock(final ParsingContext context, final String raw) {
        if (blocks.isEmpty()) { return false; }
        final var input = blockInput(context, raw, Map.of());
        for (final var registration : blocks) {
            final var attempt = Objects.requireNonNull(registration.parser().recognize(input), registration.id());
            if (attempt.matched()) {
                if (attempt.consumed() > input.lineCount()) {
                    throw new IllegalArgumentException("Out-of-bounds block consumption: " + registration.id());
                }
                return true;
            }
        }
        return false;
    }

    public InlineResult inline(
            final io.yupiik.asciidoc.parser.inline.InlineParser owner,
            final ParsingContext context,
            final String text, final InlineSource origins, final int from, final int to,
            final Family family,
            final Precedence order) {
        final var stage = InlineStage.valueOf(family.name());
        final var input =
                new InlineInput(
                        text, origins, from, to,
                        AttributeSnapshot.of(effective(context.attributes())),
                        stage,
                        context.broad());
        for (final var registration : inlines) {
            if (registration.stage() != stage || registration.order() != order) {
                continue;
            }
            final var attempt =
                    Objects.requireNonNull(
                            registration.parser().recognize(input), registration.id());
            if (!attempt.matched()) {
                continue;
            }
            if (attempt.consumed() > to - from) {
                throw new IllegalArgumentException(
                        "Out-of-bounds inline consumption: " + registration.id());
            }
            final var matched = origins == null ? InlineSource.literal(text.substring(from, from + attempt.consumed())) :
                    origins.slice(from, from + attempt.consumed()).matchPrefix(attempt.consumed());
            final var commit =
                    new InlineCommit(
                            owner,
                            context.lexicalValue(matched.text(), context.attributes()),
                            matched,
                            family);
            final List<Element> output;
            try {
                output = attempt.build(commit);
                commit.validateFields();
            } finally {
                commit.end();
            }
            output.forEach(ParserRegistry::inlineNode);
            return new InlineResult(attempt.consumed(), output);
        }
        return null;
    }

    private static void inlineNode(final Element node) {
        if (node instanceof Paragraph paragraph) {
            paragraph.children().forEach(ParserRegistry::inlineNode);
            return;
        }
        if (node instanceof Link link) {
            inlineNode(link.label());
            return;
        }
        if (node instanceof Macro macro && macro.inline()) {
            final var fields = MacroFields.from(macro.options());
            if (fields != null) {
                fields.fields().stream().map(MacroFields.Field::label).filter(Objects::nonNull)
                        .forEach(ParserRegistry::inlineNode);
            }
            final var field = io.yupiik.asciidoc.parser.engine.ParsingOptions.inlineField(macro.options());
            if (field != null && field.label() != null) {
                inlineNode(field.label());
            }
            return;
        }
        if (node instanceof Text
                || node instanceof Code code && code.inline()
                || node instanceof Anchor
                || node instanceof Attribute
                || node instanceof LineBreak) {
            return;
        }
        throw new IllegalArgumentException("Block node returned by inline parser: " + node.type());
    }

    public static final class InlineResult {
        private final int consumed;
        private final List<Element> elements;

        private InlineResult(final int consumed, final List<Element> elements) {
            this.consumed = consumed;
            this.elements = elements;
        }

        public int consumed() {
            return consumed;
        }

        public List<Element> elements() {
            return elements;
        }
    }
}
