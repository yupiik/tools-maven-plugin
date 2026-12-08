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
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * Internal invocation scope shared by block and inline grammar. The scope is immutable; its cursor
 * and attribute environment belong to the invocation, never to a reusable parser. Lexical scopes
 * retain neither source operations nor recursive block grammar.
 */
public record ParsingContext(Path document, Reader reader, ContentResolver resolver, IncludeState includes,
                             Map<String, String> attributes, boolean complex, boolean broad, String line,
                             BlockScope blocks,
        BlockEngine grammar,
        SourceProjector readers, boolean sourceCapable) {
    public ParsingContext {
        if (!sourceCapable && (reader != null || resolver != null || includes != null || blocks != null || grammar != null || readers != null || document != null)) {
            throw new IllegalArgumentException("Lexical scopes cannot own source capabilities");
        }
    }

    public static ParsingContext blocks(final Path document, final Reader reader, final Predicate<String> continues,
                                        final ContentResolver resolver, final IncludeState includes, final Map<String, String> attributes,
                                        final boolean complex, final boolean skipTitle, final boolean keepParagraphs,
                                        final boolean verbatim, final boolean listItem, final boolean broad,
                                        final boolean descriptionDelimiters, final BlockEngine grammar, final SourceProjector readers) {
        return new ParsingContext(document, reader, resolver, includes, attributes, complex, broad, null,
                new BlockScope(continues, skipTitle, keepParagraphs, verbatim, listItem, descriptionDelimiters, true, null), grammar, readers, true);
    }

    public static ParsingContext inline(final Path document, final Reader reader, final String line,
                                        final ContentResolver resolver, final IncludeState includes, final Map<String, String> attributes,
                                        final boolean complex, final boolean broad, final BlockEngine grammar, final SourceProjector readers) {
        return new ParsingContext(document, reader, resolver, includes, attributes, complex, broad, line, null, grammar, readers, true);
    }

    public static ParsingContext lexical(final String line, final Map<String, String> attributes) {
        return new ParsingContext(null, null, null, null, attributes, false, false, line, null, null, null, false);
    }

    /** Drop source bytes/capabilities before capturing a deferred value; keep the dialect only. */
    public ParsingContext lexicalValue(final String value, final Map<String, String> environment) {
        return new ParsingContext(null, null, null, null, environment, false, broad, value, null, null, null, false);
    }

    public ParsingContext withLine(final Path document, final Reader reader, final String line,
                                   final ContentResolver resolver, final IncludeState includes,
                                   final Map<String, String> attributes, final boolean complex) {
        return new ParsingContext(document, reader, resolver, includes, attributes, complex, broad, line, null, grammar, readers, sourceCapable);
    }

    public ParsingContext projection(final boolean unwrapSingle, final BiConsumer<List<Element>, List<SourceSpan>> report) {
        if (blocks.unwrapSingle() == unwrapSingle && blocks.report() == report) {
            return this;
        }
        return new ParsingContext(document, reader, resolver, includes, attributes, complex, broad, line,
                new BlockScope(blocks.continues(), blocks.skipTitle(), blocks.keepParagraphs(), blocks.verbatim(),
                        blocks.listItem(), blocks.descriptionDelimiters(), unwrapSingle, report), grammar, readers, sourceCapable);
    }

    /** Source operations must cross this guard, not merely test for an available grammar. */
    public BlockEngine source() {
        if (!sourceCapable || grammar == null) {
            throw new IllegalStateException("Source parsing is unavailable in this scope");
        }
        return grammar;
    }

    public Reader childReader(final Reader parent, final Path file, final List<String> lines) {
        source();
        return readers.create(parent, file, lines);
    }

    public Predicate<String> continues() {
        return blocks.continues();
    }

    public boolean skipTitle() {
        return blocks.skipTitle();
    }

    public boolean keepParagraphs() {
        return blocks.keepParagraphs();
    }

    public boolean verbatim() {
        return blocks.verbatim();
    }

    public boolean listItem() {
        return blocks.listItem();
    }

    public boolean descriptionDelimiters() {
        return blocks.descriptionDelimiters();
    }

    /** Block-only policies; reporting interception is scoped to a list tail, not a parser-wide adapter. */
    public record BlockScope(Predicate<String> continues, boolean skipTitle, boolean keepParagraphs,
                             boolean verbatim, boolean listItem, boolean descriptionDelimiters, boolean unwrapSingle,
                             BiConsumer<List<Element>, List<SourceSpan>> report) {
    }
}
