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
package io.yupiik.asciidoc.parser;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.block.HeaderParser;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.engine.BlockEngine;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.engine.SourceStream;
import io.yupiik.asciidoc.parser.engine.SourceSupport;
import io.yupiik.asciidoc.parser.internal.IncludeConfiguration;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.preprocessor.ConditionalParser;
import io.yupiik.asciidoc.parser.preprocessor.IncludeParser;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import lombok.Getter;
import io.yupiik.asciidoc.parser.extension.BlockParser;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.extension.ParserRegistry;

/** Public input routing and reusable parser assembly. */
public class Parser {
    public static final String PASS_SUBS_OPTION = "pass-subs";
    private static final IncludeState ROOT_INCLUDE = new IncludeState(0, true);
    private final BlockEngine blockEngine;
    private final HeaderParser headerParser;
    private final IncludeParser includeParser;
    private final boolean broad;
    private final ParserRegistry registry;

    public Parser(final Configuration configuration) {
        final var globals = snapshotDefaults(configuration.getGlobalAttributes());
        this.registry = configuration.registrations.snapshot(globals);
        final var scanner = new TextScanner();
        final var warning = configuration.getWarning();
        this.broad = configuration.getSyntaxProfile() == SyntaxProfile.BROAD;
        final var sibling = new ParserSibling(globals, scanner);
        final var options = new OptionsParser(scanner);
        final var conditionals = new ConditionalParser(scanner, sibling, globals, warning);
        final var includes = new IncludeConfiguration(globals);
        this.blockEngine = new BlockEngine(scanner, sibling, options, globals, warning, broad, registry);
        this.includeParser = new IncludeParser(scanner, sibling, options, includes, conditionals, globals, warning, broad, blockEngine);
        this.headerParser = new HeaderParser(sibling, options, conditionals, includes, includeParser, scanner, globals, warning);
    }

    private static Map<String, String> snapshotDefaults(final Map<String, String> defaults) {
        if (defaults.isEmpty()) {
            return Map.of();
        }
        final var nonNull = new HashMap<>(defaults);
        nonNull.values().removeIf(Objects::isNull);
        return Map.copyOf(nonNull);
    }

    public Parser(final Map<String, String> globalAttributes) {
        this(new Configuration().setGlobalAttributes(globalAttributes));
    }

    public Parser() {
        this(new Configuration());
    }

    public Document parse(final String content, final ParserContext context) {
        try (final var reader = new BufferedReader(new StringReader(content))) {
            return parse(reader, context);
        } catch (final IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public Document parse(final Path document, final BufferedReader reader, final ParserContext context) {
        return parse(document, reader.lines().toList(), context);
    }

    public Document parse(final BufferedReader reader, final ParserContext context) {
        return parse(null, reader.lines().toList(), context);
    }

    public Document parse(final Path document, final List<String> input, final ParserContext context) {
        Reader reader = new Reader(input, document, context.sourceListener());
        try {
            final var committedHeader = new ArrayList<Header>(1);
            reader = includeParser.sourceReader(reader, context.resolver(), ROOT_INCLUDE, Map.of(), prefix -> {
                final var parsed = parseHeader(document, prefix, context);
                committedHeader.add(parsed);
                return parsed.attributes();
            });
            final var header = committedHeader.isEmpty() ? parseHeader(document, reader, context) : committedHeader.get(0);
            return new Document(header, parseBody(reader, context.resolver(), AttributeEnvironment.copyOf(header.attributes())));
        } catch (final RuntimeException re) {
            throw new IllegalStateException("Invalid state at line #" + reader.getLineNumber(), re);
        }
    }

    public Document parse(final List<String> input, final ParserContext context) {
        return parse(null, input, context);
    }

    public Header parseHeader(final Reader reader) {
        return parseHeader(reader, null);
    }

    public Header parseHeader(final Reader reader, final ParserContext context) {
        return parseHeader(null, reader, context);
    }

    public Header parseHeader(final Path document, final Reader reader, final ParserContext context) {
        return headerParser.parseHeader(document, reader, context == null ? null : context.resolver());
    }

    public Body parseBody(final String reader, final ParserContext context) {
        return parseBody(new Reader(List.of(reader.split("\n")), null, context.sourceListener()), context.resolver());
    }

    public Body parseBody(final BufferedReader reader, final ParserContext context) {
        return parseBody(new Reader(reader.lines().toList(), null, context.sourceListener()), context.resolver());
    }

    public Body parseBody(final Reader reader, final ContentResolver resolver) {
        return parseBody(reader, resolver, AttributeEnvironment.copyOf(Map.of()));
    }

    /**
     * @deprecated kept for compatibility: {@link #parse(Path, List, ParserContext)} still calls this method to parse the
     * body, so an existing override keeps working. Parse a document with {@code parse}, or a body with
     * {@link #parseBody(String, ParserContext)}, and give the default attributes to {@link #Parser(Map)}.
     */
    @Deprecated
    public Body parseBody(final Reader reader, final ContentResolver resolver, final Map<String, String> attributes) {
        final var environment = AttributeEnvironment.track(attributes);
        // the include attributes of the header apply to the whole body, they are resolved once here
        final var root = includeParser.documentState(ROOT_INCLUDE, attributes);
        final var source = includeParser.sourceReader(reader, resolver, root, environment, null);
        return new Body(blockEngine.blocks(ParsingContext.blocks(source.getFile(), source, line -> true, resolver,
                source instanceof SourceStream.SourceReader ? new IncludeState(0, false) : root,
                environment, true, false, false, false, SourceSupport.isListItemReader(source), broad, false, blockEngine,
                                blockEngine.sourceProjector())));
    }

    /**
     * BROAD preserves the established extensions; ASCIIDOCTOR limits them to Ruby-native syntax.
     * This syntax selection does not change include security or error/recovery policies and is not a full conformance claim.
     */
    public enum SyntaxProfile {
        BROAD, ASCIIDOCTOR
    }

    @Getter
    public static class Configuration {
        @Getter(lombok.AccessLevel.NONE)
        private final ParserRegistry.Builder registrations = new ParserRegistry.Builder();

        /**
         * Register a block recognizer, in insertion order within its precedence group.
         * Specifications are copied when a Parser is constructed, before factories run;
         * each factory runs once per Parser. Instances must be reusable and thread-safe.
         * Recognition is pure lookahead after source preprocessing, not a raw content mode:
         * includes and attribute previews may already have run inside a custom block.
         * Accepted construction receives only a bounded, expiring capability.
         * Plugin failures follow the ordinary public parse entry point's failure policy;
         * the warning callback is for approved recoverable source diagnostics, not recovery
         * from a failed accepted plugin. Changing this Configuration cannot change an existing registry.
         *
         * @param id unique block registration identifier
         * @param precedence position relative to native block productions
         * @param factory reusable parser factory, invoked once per Parser construction
         * @return this configuration
         */
        public Configuration registerBlockParser(
                final String id,
                final Precedence precedence,
                final java.util.function.Supplier<? extends BlockParser> factory) {
            registrations.block(id, precedence, factory);
            return this;
        }

        /**
         * Register a lexical recognizer for QUOTES or MACROS only when that family is selected.
         * BEFORE_BUILTINS runs at the actual native start; AFTER_BUILTINS preserves native
         * precedence. BROAD's unknown-named-macro fallback follows both groups.
         * Registry snapshot, factory lifetime and failure policy are those of
         * {@link #registerBlockParser(String, Precedence, java.util.function.Supplier)}.
         * Recognition must be pure and may repeat during lookahead. Pure inline AST
         * construction may also repeat during deferred-stage evaluation; neither callback
         * is an exactly-once effect hook. It must not perform resolver, source-listener,
         * counter or other semantic effects. Deferred provenance retains only the lexical
         * owner, scanner, profile and registry, never a physical reader or resolver.
         * Whole protected fields may be claimed from outside via the MACROS typed source
         * view and {@link io.yupiik.asciidoc.parser.extension.InlineCommit#macroFields};
         * recognition never starts inside an opaque interval and partial claims are rejected.
         *
         * @param id unique inline registration identifier
         * @param stage selected lexical substitution family
         * @param precedence position relative to native inline productions
         * @param factory reusable thread-safe parser factory, invoked once per Parser
         * @return this configuration
         */
        public Configuration registerInlineParser(
                final String id,
                final InlineStage stage,
                final Precedence precedence,
                final java.util.function.Supplier<
                                ? extends io.yupiik.asciidoc.parser.extension.InlineParser>
                        factory) {
            registrations.inline(id, stage, precedence, factory);
            return this;
        }

        private SyntaxProfile syntaxProfile = SyntaxProfile.BROAD;

        public Configuration setSyntaxProfile(final SyntaxProfile syntaxProfile) {
            this.syntaxProfile = Objects.requireNonNull(syntaxProfile, "syntaxProfile");
            return this;
        }

        private Map<String, String> globalAttributes = Map.of();
        private Consumer<String> warning = m -> {
        };

        /**
         * @param globalAttributes default attributes, snapshotted when constructing the parser; null values are ignored.
         * @return this.
         */
        public Configuration setGlobalAttributes(final Map<String, String> globalAttributes) {
            this.globalAttributes = globalAttributes == null ? Map.of() : globalAttributes;
            return this;
        }

        /**
         * @param warning callback for approved recoverable source diagnostics, including optional missing
         *                includes and tolerated unterminated preprocessor conditionals.
         *                It does not replace fatal failures. {@code null} drops the messages.
         * @return this.
         */
        public Configuration setWarning(final Consumer<String> warning) {
            this.warning = warning == null ? m -> {
            } : warning;
            return this;
        }
    }

    /**
     * @param resolver       resolves the includes.
     * @param sourceListener called for each block-level element with the source it was read from, {@code null} to not track sources.
     */
    public record ParserContext(ContentResolver resolver, SourceListener sourceListener) {
        public ParserContext(final ContentResolver resolver) {
            this(resolver, null);
        }
    }
}
