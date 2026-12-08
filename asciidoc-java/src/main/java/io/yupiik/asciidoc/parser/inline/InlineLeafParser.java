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
package io.yupiik.asciidoc.parser.inline;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.parser.internal.IncludeConfiguration;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.PassthroughPolicy;
import java.util.List;
import java.util.Map;
import io.yupiik.asciidoc.parser.extension.ParserRegistry;

/** Internal leaf grammar adapter: deliberately has no resolver, reader or block parser. */
public final class InlineLeafParser {
    public boolean hasExtensions() {
        return registry.hasInline();
    }

    private final TextScanner scanner;
    public TextScanner scanner() { return scanner; }
    private final InlineParser parser;
    private final ParserRegistry registry;
    private final boolean broad;

    /** Immutable syntax selection for collaborating substitution owners. */
    public boolean broad() {
        return broad;
    }

    public InlineLeafParser() {
        this(new TextScanner());
    }

    public InlineLeafParser(final TextScanner scanner) {
        this(scanner, new ParserRegistry.Builder().snapshot(), false);
    }

    public InlineLeafParser(
            final TextScanner scanner, final ParserRegistry registry, final boolean broad) {
        this.scanner = scanner;
        this.registry = registry.lexicalOnly();
        this.broad = broad;
        // Invocation attributes belong exclusively to ParsingContext. In a lexical family
        // they already contain the effective grammar values; there is no document fallback.
        final Map<String, String> globals = Map.of();
        parser = new InlineParser(scanner, new ParserSibling(globals, scanner), new OptionsParser(scanner),
                new IncludeConfiguration(globals), globals, message -> { },
                        null,
                        null,
                        broad,
                        this.registry,
                        this);
    }

    public List<Element> parse(final String source, final Family family, final Map<String, String> attributes, final PassthroughPolicy passthroughs) {
        return parse(source, family, attributes, passthroughs, null);
    }

    public List<Element> parse(final InlineSource source, final Family family, final Map<String, String> attributes) {
        return parser.parseRetainedFamily(source, family, attributes);
    }

    public List<Element> parseNormal(final String source, final Map<String, String> attributes) {
        return parser.parseNormal(lexical(source, attributes));
    }

    private ParsingContext lexical(final String source, final Map<String, String> attributes) {
        return new ParsingContext(
                null, null, null, null, attributes, false, broad, source, null, null, null, false);
    }

    private List<Element> parse(final String source, final Family family, final Map<String, String> attributes,
                                       final PassthroughPolicy passthroughs, final InlineSource origins) {
        final var context = lexical(source, attributes);
        return origins == null ? parser.parseFamily(context, family, passthroughs) :
                parser.parseFamily(context, family, origins);
    }
}
