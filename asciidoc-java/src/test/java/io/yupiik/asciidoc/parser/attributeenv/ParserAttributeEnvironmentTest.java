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
package io.yupiik.asciidoc.parser.attributeenv;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.FloatingTitle;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class ParserAttributeEnvironmentTest {
    private static final ContentResolver EMPTY = (ref, charset) -> Optional.empty();
    private static final Parser.ParserContext CONTEXT = new Parser.ParserContext(EMPTY);

    @Test
    void publicHeaderKeepsUnsetWithoutExtraKeysOrDefaults() {
        final var parser = new Parser();
        final var unset = parser.parse("= Example\n:imagesdir!:\n:!sectids:\n\nbody", CONTEXT).header().attributes();
        final var unconfigured = parser.parse("= Example\n\nbody", CONTEXT).header().attributes();
        assertEquals(unconfigured, unset);
        assertEquals(Map.of("authorcount", "0"), unset);
        assertTrue(AttributeEnvironment.isExplicitlyUnset(unset, "imagesdir"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(unset, "sectids"));
        assertFalse(AttributeEnvironment.isExplicitlyUnset(unconfigured, "imagesdir"));
        assertFalse(unset.containsKey("imagesdir"));
        assertFalse(unset.containsKey("sectids"));
    }

    @Test
    void secondHeaderBatchCommitsRemovalAndReassignment() {
        final var parser = new Parser();
        final var header = parser.parse("= Example\n:imagesdir: one\n:sectids:\n:keep: yes\nJane Doe\n:imagesdir!:\n:sectids!:\n\nbody", CONTEXT).header();
        assertFalse(header.attributes().containsKey("imagesdir"));
        assertFalse(header.attributes().containsKey("sectids"));
        assertEquals("yes", header.attributes().get("keep"));
        assertEquals("Jane Doe", header.attributes().get("author"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(header.attributes(), "imagesdir"));
        final var reassigned = parser.parse("= Example\n:imagesdir!:\nJane Doe\n:imagesdir: two\n\nbody", CONTEXT).header();
        assertEquals("two", reassigned.attributes().get("imagesdir"));
        assertFalse(AttributeEnvironment.isExplicitlyUnset(reassigned.attributes(), "imagesdir"));
    }

    @Test
    void batchedBodyCallbacksSeeFinalStateAndFreshParseDoesNotInheritIt() {
        final var parser = new ObservingParser(Map.of("imagesdir", "global", "sectids", ""));
        final var document = parser.parse("= Example\n:imagesdir: one\n\nbefore\n\n:imagesdir!:\n:sectids!:\n\nmiddle\n\n:imagesdir: two\n:sectids:\n\nafter", parser.context(EMPTY));
        // Source reporting is batched after the block sequence, not an attribute-entry event API.
        assertEquals(List.of("before:two:false:false", "middle:two:false:false", "after:two:false:false"), parser.observations);
        assertEquals("one", document.header().attributes().get("imagesdir"));
        assertFalse(AttributeEnvironment.isExplicitlyUnset(document.header().attributes(), "imagesdir"));
        parser.observations.clear();
        parser.parse("= Fresh\n\nfresh", parser.context(EMPTY));
        assertEquals(List.of("fresh:null:false:false"), parser.observations);
    }

    @Test
    void nestedIncludesAndConditionalsPropagateAssignmentsAndUnsets() {
        final var parser = new ObservingParser(Map.of());
        final ContentResolver resolver = (ref, charset) -> Optional.of(switch (ref) {
            case "outer.adoc" -> List.of(":imagesdir!:", ":sectids!:", "", "include::inner.adoc[]");
            case "inner.adoc" -> List.of("ifndef::imagesdir[]", "inside", "endif::[]", "ifdef::imagesdir[]", "wrong", "endif::[]");
            default -> throw new IllegalArgumentException(ref);
        });
        final var document = parser.parse("= Example\n:imagesdir: one\n\ninclude::outer.adoc[]\n\n:imagesdir: two\n\nafter", parser.context(resolver));
        assertEquals(List.of("inside:two:false:true", "after:two:false:true"), parser.observations);
        assertEquals(2, document.body().children().size());
    }

    @Test
    void nestedHeaderIncludeRetainsProvenance() {
        final ContentResolver resolver = (ref, charset) -> Optional.of(ref.equals("outer.adoc") ?
                List.of("include::inner.adoc[]") : List.of(":imagesdir!:", ":sectids!:"));
        final var attributes = new Parser().parse("= Example\n:imagesdir: one\ninclude::outer.adoc[]\n\nbody", new Parser.ParserContext(resolver)).header().attributes();
        assertTrue(AttributeEnvironment.isExplicitlyUnset(attributes, "imagesdir"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(attributes, "sectids"));
        assertEquals(Map.of("authorcount", "0"), attributes);
    }

    @Test
    void absentGlobalUnsetIsRecordedButOtherGlobalFallbackPolicyIsNotChanged() {
        final var parser = new ObservingParser(Map.of("imagesdir", "global", "sectids", "", "ordinary", "global"));
        final var document = parser.parse("= Example\n:imagesdir!:\n:sectids!:\n:ordinary!:\n\nbody", parser.context(EMPTY));
        assertEquals(List.of("body:null:true:true"), parser.observations);
        assertTrue(AttributeEnvironment.isExplicitlyUnset(document.header().attributes(), "ordinary"));
        assertFalse(document.header().attributes().containsKey("ordinary"));
    }

    @Test
    void callerOwnedBodyMapStillReceivesMutationsAndCanRetainProvenanceWhenTyped() {
        final var parser = new Parser();
        final var caller = new HashMap<>(Map.of("imagesdir", "one", "keep", "yes"));
        parser.parseBody(new Reader(List.of(":imagesdir!:", ":sectids!:", ":other: set", "", "body")), EMPTY, caller);
        assertEquals(Map.of("keep", "yes", "other", "set"), caller);
        final var tracked = AttributeEnvironment.copyOf(Map.of("imagesdir", "one"));
        final var body = parser.parseBody(new Reader(List.of(":imagesdir!:", "", "body")), EMPTY, tracked);
        assertEquals(new Text(List.of(), "body", Map.of()), body.children().get(0));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(tracked, "imagesdir"));
    }

    @Test
    void successivePublicBodyCallsPreserveUnsetThenClearItOnReassignment() {
        final var parser = new Parser(Map.of("imagesdir", "global", "sectids", ""));
        final var attributes = AttributeEnvironment.copyOf(Map.of("imagesdir", "one"));
        parser.parseBody(new Reader(List.of(":imagesdir!:", ":sectids!:", "", "unset")), EMPTY, attributes);
        assertTrue(AttributeEnvironment.isExplicitlyUnset(attributes, "imagesdir"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(attributes, "sectids"));
        final var snapshot = AttributeEnvironment.copyOf(attributes);
        parser.parseBody(new Reader(List.of(":imagesdir: two", ":sectids:", "", "reset")), EMPTY, attributes);
        assertEquals("two", attributes.get("imagesdir"));
        assertEquals("", attributes.get("sectids"));
        assertFalse(AttributeEnvironment.isExplicitlyUnset(attributes, "imagesdir"));
        assertFalse(AttributeEnvironment.isExplicitlyUnset(attributes, "sectids"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(snapshot, "imagesdir"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(snapshot, "sectids"));
    }

    @Test
    void parsesTheExactIndependentRubyEvidenceInputsWithoutInventingDefaults() {
        // Exact source strings are also independently executed by capture-ruby.rb in the handoff.
        final var sources = List.of(
                "= Example\n\nimage::first.png[]\n\n== First\n",
                "= Example\n:imagesdir!:\n:sectids!:\n\nimage::first.png[]\n\n== First\n",
                "= Example\n:imagesdir: one\n\nimage::first.png[]\n\n== First\n\n:imagesdir!:\n:sectids!:\n\nimage::second.png[]\n\n== Second\n\n:imagesdir: two\n:sectids:\n\nimage::third.png[]\n\n== Third\n",
                "= Example\n:imagesdir: one\n\ninclude::outer.adoc[]\n\nimage::after.png[]\n\n== After\n",
                "= Example\n\n:imagesdir!:\n:sectids!:\n\nimage::first.png[]\n\n== First\n");
        final ContentResolver resolver = (ref, charset) -> Optional.of(ref.equals("outer.adoc") ?
                List.of(":imagesdir!:", ":sectids!:", "", "include::inner.adoc[]") :
                List.of("image::inside.png[]", "", "== Inside"));
        for (final var globals : List.of(Map.<String, String>of(), Map.of("imagesdir", "global", "sectids", ""))) {
            for (int i = 0; i < sources.size(); i++) {
                final var parser = new ObservingParser(globals);
                final var document = parser.parse(sources.get(i), parser.context(resolver));
                assertFalse(document.body().children().isEmpty());
                final var unset = i == 1 || i == 3 || i == 4;
                assertEquals(unset, AttributeEnvironment.isExplicitlyUnset(parser.bodyAttributes, "imagesdir"));
                assertEquals(unset, AttributeEnvironment.isExplicitlyUnset(parser.bodyAttributes, "sectids"));
                assertEquals(i == 2 ? "two" : null, parser.bodyAttributes.get("imagesdir"));
                assertEquals(i == 2, parser.bodyAttributes.containsKey("sectids"));
                assertEquals(i == 2 || i == 3 ? "one" : null, document.header().attributes().get("imagesdir"));
                assertEquals(i == 1, AttributeEnvironment.isExplicitlyUnset(document.header().attributes(), "imagesdir"));
                assertFalse(document.header().attributes().containsKey("sectids"));
            }
        }
    }

    @Test
    void publicHeaderAndBodyOverridesStillParticipate() {
        final var parser = new Parser() {
            @Override
            public Header parseHeader(final Path document, final Reader reader, final ParserContext context) {
                final var header = super.parseHeader(document, reader, context);
                header.attributes().remove("imagesdir");
                header.attributes().put("custom", "header-hook");
                return header;
            }

            @Override
            public Body parseBody(final Reader reader, final ContentResolver resolver, final Map<String, String> attributes) {
                assertEquals("header-hook", attributes.get("custom"));
                assertTrue(AttributeEnvironment.isExplicitlyUnset(attributes, "imagesdir"));
                attributes.put("body-hook", "yes");
                return super.parseBody(reader, resolver, attributes);
            }
        };
        final var document = parser.parse("= Example\n:imagesdir: one\n\nbody", CONTEXT);
        assertEquals("header-hook", document.header().attributes().get("custom"));
        assertFalse(document.header().attributes().containsKey("body-hook"));
        assertEquals(1, document.body().children().size());
    }

    @Test
    void cellsAndConditionalBodiesKeepTheirExistingSharedAttributeScope() {
        final var parser = new Parser();
        final var attributes = AttributeEnvironment.copyOf(Map.of("imagesdir", "one"));
        parser.parseBody(new Reader(List.of("[cols=\"a\"]", "|===", "|", ":imagesdir!:", ":sectids!:", "", "inside", "|===", "", "after")), EMPTY, attributes);
        assertTrue(AttributeEnvironment.isExplicitlyUnset(attributes, "imagesdir"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(attributes, "sectids"));
        parser.parseBody(new Reader(List.of("ifndef::imagesdir[]", ":imagesdir: two", "endif::[]", "ifdef::missing[]", ":sectids:", "endif::[]", "", "after")), EMPTY, attributes);
        assertEquals("two", attributes.get("imagesdir"));
        assertFalse(AttributeEnvironment.isExplicitlyUnset(attributes, "imagesdir"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(attributes, "sectids"));
    }

    @Test
    void sectionAndFloatingTitleOptionsSnapshotUnsetBeforeParsingTheirChildren() {
        final var document = new Parser().parse("= Example\n\n== First\n\n:sectids!:\n\n=== Nested\n\n[discrete]\n==== Floating\n\n:sectids:\n\n== Last\n", CONTEXT);
        final var first = assertInstanceOf(Section.class, document.body().children().get(0));
        final var nested = assertInstanceOf(Section.class, first.children().get(0));
        final var floating = assertInstanceOf(FloatingTitle.class, nested.children().get(0));
        final var last = assertInstanceOf(Section.class, document.body().children().get(1));
        assertFalse(AttributeEnvironment.isExplicitlyUnset(first.options(), "sectids"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(nested.options(), "sectids"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(floating.options(), "sectids"));
        assertFalse(AttributeEnvironment.isExplicitlyUnset(last.options(), "sectids"));
        assertEquals(Map.of(), first.options());
        assertEquals(Map.of(), nested.options());
        assertEquals(Map.of("", "discrete"), floating.options());
        assertEquals(Map.of(), last.options());
    }

    private static final class ObservingParser extends Parser {
        private final List<String> observations = new ArrayList<>();
        private Map<String, String> bodyAttributes;

        private ObservingParser(final Map<String, String> globals) {
            super(globals);
        }

        private ParserContext context(final ContentResolver resolver) {
            return new ParserContext(resolver, (element, span) -> {
                if (element instanceof Text text) {
                    observations.add(text.value() + ':' + bodyAttributes.get("imagesdir") + ':' +
                            AttributeEnvironment.isExplicitlyUnset(bodyAttributes, "imagesdir") + ':' +
                            AttributeEnvironment.isExplicitlyUnset(bodyAttributes, "sectids"));
                }
            });
        }

        @Override
        public Body parseBody(final Reader reader, final ContentResolver resolver, final Map<String, String> attributes) {
            bodyAttributes = attributes;
            return super.parseBody(reader, resolver, attributes);
        }
    }
}
