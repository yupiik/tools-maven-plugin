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
package io.yupiik.asciidoc.parser.rework;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.PassthroughBlock;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class SourceExpansionTest {
    @Test
    void enclosingAndIncludedItemsJoinInBothDirectionsWithOneResolution() {
        final var calls = new ArrayList<String>();
        final var body = new Parser().parseBody("* before\ninclude::items.adoc[]\n* after", new Parser.ParserContext((ref, charset) -> {
            calls.add(ref);
            return Optional.of(List.of("* included"));
        }));
        assertEquals(List.of("items.adoc"), calls);
        assertEquals(1, body.children().size());
        assertEquals(3, assertInstanceOf(UnOrderedList.class, body.children().get(0)).children().size());
    }

    @Test
    void headerDoesNotReexpandEscapedOrDepthLimitedSource() {
        final var calls = new ArrayList<String>();
        final ContentResolver resolver = (ref, charset) -> {
            calls.add(ref);
            return Optional.of(List.of(":x: one", "include::leaf.adoc[]"));
        };
        final var limited = new Parser(Map.of("include-extension-maxdepth", "1")).parse(
                "= Title\ninclude::header.adoc[]\n\nbody", new Parser.ParserContext(resolver));
        assertEquals(List.of("header.adoc"), calls);
        assertEquals("one", limited.header().attributes().get("x"));
        calls.clear();
        new Parser().parse("= Title\n\\include::leaf.adoc[]\n\nbody", new Parser.ParserContext(resolver));
        assertEquals(List.of(), calls);
    }

    @Test
    void includedHeaderCommitsDerivedAttributesBeforeBodyExpansion() {
        final var calls = new ArrayList<String>();
        final var document = new Parser().parse("include::document.adoc[]", new Parser.ParserContext((ref, charset) -> {
            calls.add(ref);
            return Optional.of(ref.equals("document.adoc") ?
                    List.of("= Included title", "Ada Lovelace", "", "ifdef::firstname[]", "include::{firstname}.adoc[]", "endif::[]") :
                    List.of("resolved after the header"));
        }));
        assertEquals("Included title", document.header().title());
        assertEquals("Ada", document.header().attributes().get("firstname"));
        assertEquals(List.of("document.adoc", "Ada.adoc"), calls);
        assertEquals(List.of(new Text(List.of(), "resolved after the header", Map.of())), document.body().children());
    }

    @Test
    void includePolicyAndOriginSurviveStrippingTheListMarker() {
        final var root = Path.of("virtual/root.adoc");
        final var child = Path.of("virtual/parts/child.adoc");
        final var parents = new ArrayList<Path>();
        final RelativeContentResolver resolver = (parent, ref, charset) -> {
            parents.add(parent);
            return Optional.of(ref.equals("child.adoc") ?
                    new RelativeContentResolver.Resolved(child, List.of("* include::leaf.adoc[]")) :
                    new RelativeContentResolver.Resolved(Path.of("virtual/parts/leaf.adoc"), List.of("leaf")));
        };
        final var limited = new Parser(Map.of("include-extension-maxdepth", "1")).parse(root,
                List.of("include::child.adoc[]"), new Parser.ParserContext(resolver));
        assertEquals(List.of(root), parents);
        final var literal = assertInstanceOf(UnOrderedList.class, limited.body().children().get(0));
        assertEquals(new Text(List.of(), "include::leaf.adoc[]", Map.of()), literal.children().get(0));
        parents.clear();
        final var expanded = new Parser().parse(root, List.of("include::child.adoc[]"), new Parser.ParserContext(resolver));
        assertEquals(List.of(root, child), parents);
        final var list = assertInstanceOf(UnOrderedList.class, expanded.body().children().get(0));
        assertEquals(new Text(List.of(), "leaf", Map.of()), list.children().get(0));
    }

    @Test
    void nestedIncludesKeepTheirResolvedVirtualParentAndFeedTheSameFence() {
        final var root = Path.of("virtual/root.adoc");
        final var child = Path.of("virtual/parts/child.adoc");
        final var parents = new ArrayList<Path>();
        final RelativeContentResolver resolver = (parent, ref, charset) -> {
            parents.add(parent);
            return Optional.of(ref.equals("child.adoc") ?
                    new RelativeContentResolver.Resolved(child, List.of("----", "first", "include::leaf.adoc[]")) :
                    new RelativeContentResolver.Resolved(Path.of("virtual/parts/leaf.adoc"), List.of("second")));
        };
        final var document = new Parser().parse(root, List.of("= Title", "", "include::child.adoc[]", "third", "----"),
                new Parser.ParserContext(resolver));
        assertEquals(List.of(root, child), parents);
        assertEquals("first\nsecond\nthird\n", assertInstanceOf(Code.class, document.body().children().get(0)).value());
        assertEquals(1, document.body().children().size());
    }

    @Test
    void assignmentsInAnIncludedFenceAreNotVisibleToItsFollowingConditional() {
        final var body = new Parser().parseBody("include::source.adoc[]\n----\nifdef::feature[]\nwrong\nendif::[]\nright",
                new Parser.ParserContext((ref, charset) -> Optional.of(List.of("----", ":feature: no"))));
        assertEquals(List.of(new Code(":feature: no\n", Map.of(), false, List.of()), new Text(List.of(), "right", Map.of())), body.children());
    }

    @Test
    void longFenceContextCrossesTheIncludeBoundaryWithoutCommittingAssignments() {
        final var body = new Parser().parseBody("include::source.adoc[]\n-----\nifdef::feature[]\nwrong\nendif::[]\nright",
                new Parser.ParserContext((ref, charset) -> Optional.of(List.of("-----", ":feature: no"))));
        assertEquals(List.of(new Code(":feature: no\n", Map.of(), false, List.of()), new Text(List.of(), "right", Map.of())), body.children());
    }

    @Test
    void unmatchedLongRuleDoesNotHideTheFollowingAssignment() {
        final var body = new Parser().parseBody("-----\n:feature:\nifdef::feature[]\nright\nendif::[]", new Parser.ParserContext(null));
        assertEquals(new Text(List.of(), "right", Map.of()), body.children().get(body.children().size() - 1));
    }

    @Test
    void includedAssignmentControlsNestedConditionalBeforeAnotherIncludeIsResolved() {
        final var calls = new ArrayList<String>();
        final var body = new Parser().parseBody("ifdef::enabled[]\ninclude::attributes.adoc[]\nifdef::feature[]\ninclude::{target}[]\nendif::[]\nendif::[]",
                new Parser.ParserContext((ref, charset) -> {
                    calls.add(ref);
                    return Optional.of(ref.equals("attributes.adoc") ? List.of(":feature:", ":target: text.adoc") : List.of("visible"));
                }));
        // No parser/global attribute enables the outer branch: no source in it may be resolved.
        assertEquals(List.of(), calls);
        assertEquals(List.of(), body.children());
        final var enabled = new Parser(Map.of("enabled", ""));
        final var visible = enabled.parseBody("ifdef::enabled[]\ninclude::attributes.adoc[]\nifdef::feature[]\ninclude::{target}[]\nendif::[]\nendif::[]",
                new Parser.ParserContext((ref, charset) -> {
                    calls.add(ref);
                    return Optional.of(ref.equals("attributes.adoc") ? List.of(":feature:", ":target: text.adoc") : List.of("visible"));
                }));
        assertEquals(List.of("attributes.adoc", "text.adoc"), calls);
        assertEquals(List.of(new Text(List.of(), "visible", Map.of())), visible.children());
    }

    @Test
    void commentIncludesAreNotResolvedAndEscapedCodeDirectivesRemainLiteral() {
        final var calls = new ArrayList<String>();
        final var body = new Parser().parseBody("////\ninclude::comment.adoc[]\n////\n----\n\\include::sample.adoc[]\n----",
                new Parser.ParserContext((ref, charset) -> {
                    calls.add(ref);
                    return Optional.empty();
                }));
        assertEquals(List.of(), calls);
        assertEquals("include::sample.adoc[]\n", assertInstanceOf(Code.class, body.children().get(0)).value());
    }

    @Test
    void parsedPassthroughNormalizesTheIncludeBoundaryWithoutAnotherResolution() {
        final var calls = new ArrayList<String>();
        final var body = new Parser().parseBody("++++\nbefore\ninclude::payload.txt[]\nafter\n++++", new Parser.ParserContext((ref, charset) -> {
            calls.add(ref);
            return Optional.of(List.of("{", "}"));
        }));
        assertEquals(List.of("payload.txt"), calls);
        assertEquals("before\n{\n}\nafter", assertInstanceOf(PassthroughBlock.class, body.children().get(0)).value());
    }

    @Test
    void sourceCallbacksKeepTheUnexpandedConditionalAndEscapedDirective() {
        final var events = new IdentityHashMap<Element, SourceSpan>();
        final var body = new Parser(Map.of("feature", "")).parseBody(
                "ifdef::feature[visible]\n\n----\n\\include::sample.adoc[]\n----", new Parser.ParserContext(null, events::put));
        assertEquals(new SourceSpan(null, 1, 1, "ifdef::feature[visible]"), events.get(body.children().get(0)));
        assertEquals(new SourceSpan(null, 3, 5, "----\n\\include::sample.adoc[]\n----"), events.get(body.children().get(1)));
    }

    @Test
    void resolverSuppliesSourceAndVerbatimContentDoesNotResolveAgain() {
        final var calls = new ArrayList<String>();
        final var body = new Parser().parseBody("include::absent.adoc[]", new Parser.ParserContext((ref, charset) -> {
            calls.add(ref);
            return Optional.of(List.of("----", "\\include::never.adoc[]", "----"));
        }));
        assertEquals(List.of("absent.adoc"), calls);
        assertEquals(List.of(new Code("include::never.adoc[]\n", Map.of(), false, List.of())), body.children());
    }
}
