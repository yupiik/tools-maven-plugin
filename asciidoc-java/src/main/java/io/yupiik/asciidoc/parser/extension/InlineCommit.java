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

import io.yupiik.asciidoc.parser.engine.ParsingOptions;

import io.yupiik.asciidoc.model.Paragraph;

import io.yupiik.asciidoc.model.Macro;

import java.util.ArrayList;

import java.util.Map;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import java.util.List;

/** Accepted lexical construction. Child parsing must strictly shrink the matched source range. */
public final class InlineCommit {
    private final io.yupiik.asciidoc.parser.inline.InlineParser owner;
    private final ParsingContext lexical;
    private final InlineSource source;
    private final Family family;
    private boolean active = true;
    private boolean fieldsBuilt;

    void validateFields() {
        if (!source.opaqueRanges().isEmpty() && !fieldsBuilt) {
            throw new IllegalArgumentException("Opaque matches require the typed macroFields builder");
        }
    }

    /** Build all consumed source fields in physical order, including explicitly unused fields. */
    public Macro macroFields(
            final String name, final List<MacroFields.Spec> specs) {
        check();
        if (fieldsBuilt) { throw new IllegalStateException("Fields already built"); }
        final var fields = new ArrayList<MacroFields.Field>();
        int previous = 0;
        for (final var spec : specs) {
            if (spec.from() < previous || spec.to() < spec.from() || spec.to() > source.text().length()) {
                throw new IllegalArgumentException("Unordered field ranges");
            }
            // Gaps and fields must project whole origins; all claims are validated below.
            source.slice(previous, spec.from()); // Validate punctuation gap boundaries without consuming it.
            final var fieldSource = source.slice(spec.from(), spec.to());
            final var projected = spec.unescapeBracket() ? fieldSource.mapOutside(value -> value.replace("\\]", "]")) : fieldSource;
            final List<Element> children;
            if (spec.mode() == MacroFields.Mode.PARSED) {
                if (spec.to() - spec.from() == source.text().length()) {
                    throw new IllegalArgumentException("Child must strictly shrink");
                }
                // Empty text can still own zero-width quote origins.
                children = owner.parseRetainedFamily(projected, family, lexical.attributes());
            } else {
                children = MacroFields.raw(projected);
            }
            fields.add(new MacroFields.Field(spec.key(), spec.mode(), spec.reason(),
                    new Paragraph(children, Map.of()), null, null));
            previous = spec.to();
        }
        for (final var range : source.opaqueRanges()) {
            final long claims = specs.stream().filter(spec -> range.start() >= spec.from() && range.end() <= spec.to()).count();
            if (claims != 1) {
                throw new IllegalArgumentException("Each whole opaque origin needs exactly one declared field: " + range + " specs=" + specs + " source=" + source.text());
            }
        }
        fieldsBuilt = true;
        return new Macro(name, "", MacroFields.attach(ParsingOptions.bindLexical(Map.of(), owner.lexicalOwner()), fields), true);
    }

    InlineCommit(
            final io.yupiik.asciidoc.parser.inline.InlineParser owner,
            final ParsingContext lexical,
            final InlineSource source,
            final Family family) {
        this.owner = owner;
        this.lexical = lexical;
        this.source = source;
        this.family = family;
    }

    private void check() {
        if (!active) {
            throw new IllegalStateException("Accepted construction has ended");
        }
    }

    void end() {
        active = false;
    }

    public String text() {
        check();
        return source.text();
    }

    public AttributeSnapshot attributes() {
        check();
        return AttributeEnvironment.extensionSnapshot(lexical.attributes(), Map.of()).get();
    }

    public InlineStage stage() {
        check();
        return InlineStage.valueOf(family.name());
    }

    public List<Element> parseInline(final int from, final int to) {
        check();
        if (from < 0
                || to > source.text().length()
                || from >= to
                || to - from == source.text().length()) {
            throw new IllegalArgumentException("Child range must be a nonempty strict subrange");
        }
        final var child = source.slice(from, to);
        return owner.parseRetainedFamily(child, family, lexical.attributes());
    }
}
