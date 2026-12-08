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
package io.yupiik.asciidoc.parser.performance;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.substitution.InlineReplacements;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class MeasuredHotPathRegressionTest {
    @Test
    void replacementCandidatesRetainEveryRuleAndEscape() {
        final var cases = List.of(
                Map.entry("(C)", "\u00a9"), Map.entry("(R)", "\u00ae"), Map.entry("(TM)", "\u2122"),
                Map.entry("a -- b", "a\u2009\u2014\u2009b"), Map.entry("a--b", "a\u2014\u200bb"),
                Map.entry("...", "\u2026\u200b"), Map.entry("`'", "\u2019"), Map.entry("can't", "can\u2019t"),
                Map.entry("->", "\u2192"), Map.entry("=>", "\u21d2"),
                Map.entry("<-", "\u2190"), Map.entry("<=", "\u21d0"));
        for (final var entry : cases) {
            assertEquals(entry.getValue(), InlineReplacements.apply(entry.getKey()), entry.getKey());
            // Prefix context must not hide a candidate later in a long ordinary fragment.
            assertEquals("plain ".repeat(512) + entry.getValue(),
                    InlineReplacements.apply("plain ".repeat(512) + entry.getKey()), entry.getKey());
        }
        final var escaped = "\\(C) \\(R) \\(TM) \\... a\\--b can\\'t \\-> \\=> \\<- \\<=";
        assertEquals("(C) (R) (TM) ... a--b can't -> => <- <=", InlineReplacements.apply(escaped));
        assertEquals("plain ".repeat(512) + ".", InlineReplacements.apply("plain ".repeat(512) + "."));
        assertEquals("(c) (tm) a---b a'1", InlineReplacements.apply("(c) (tm) a---b a'1"));
        assertEquals("\u00a9 \u2026\u200b \u2192", InlineReplacements.apply("(C) ... ->"));
    }

    @Test
    void selectivePassKeepsEncodedArrowsAndOrderedReplacementEscapes() {
        assertEquals("&#169; &#174; &#8482; &#8230;&#8203; &#8217; a&#8217;b " +
                        "a&#8212;&#8203;b a&#8201;&#8212;&#8201;b &#8594; &#8658; &#8592; &#8656;",
                InlineReplacements.applyPassthrough("(C) (R) (TM) ... `' a'b a--b a -- b -&gt; =&gt; &lt;- &lt;="));
        assertEquals("-> => <- <=", InlineReplacements.applyPassthrough("-> => <- <="));
        assertEquals("-&gt; =&gt; &lt;- &lt;=", InlineReplacements.applyPassthrough("\\-&gt; \\=&gt; \\&lt;- \\&lt;="));
        // Escapes are removed in the matching rule, not fed back through that same rule.
        assertEquals("a--b", InlineReplacements.applyPassthrough("a\\--b"));
    }

    @Test
    void attributeCopiesRetainOrderAndUnsetSnapshotsWithoutSharingMutation() {
        final var caller = new LinkedHashMap<String, String>();
        caller.put("first", "one");
        caller.put("second", "two");
        final var live = AttributeEnvironment.track(caller);
        live.remove("imagesdir");
        final var snapshot = AttributeEnvironment.copyOf(live);
        final var secondSnapshot = AttributeEnvironment.copyOf(snapshot);
        assertEquals(List.of("first", "second"), new ArrayList<>(snapshot.keySet()));
        live.put("imagesdir", "later");
        live.entrySet().iterator().next().setValue("changed");
        snapshot.entrySet().iterator().next().setValue("snapshot");
        snapshot.remove("second");
        assertEquals(Map.of("first", "snapshot"), snapshot);
        assertEquals(Map.of("first", "one", "second", "two"), secondSnapshot);
        assertTrue(AttributeEnvironment.isExplicitlyUnset(snapshot, "imagesdir"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(secondSnapshot, "imagesdir"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(snapshot, "second"));
        assertFalse(AttributeEnvironment.isExplicitlyUnset(secondSnapshot, "second"));
        assertEquals("changed", caller.get("first"));
        assertEquals("two", caller.get("second"));
    }

    @Test
    void plainPhysicalLinesRetainLineFeedsAndSourceCallbacks() {
        final var spans = new ArrayList<SourceSpan>();
        final var parser = new Parser();
        final var document = parser.parse("plain first\nplain second\n\nnext +literal+ line\nlast",
                new Parser.ParserContext(null, (element, span) -> spans.add(span)));
        assertEquals(2, document.body().children().size());
        assertEquals("plain first\nplain second", assertInstanceOf(Text.class, document.body().children().get(0)).value());
        assertTrue(spans.stream().anyMatch(span -> span.startLine() == 1 && span.endLine() == 2));
        assertEquals(new Paragraph(List.of(
                        new Text(List.of(), "next ", Map.of()),
                        new Macro("pass", "literal", Map.of("pass-subs", "specialcharacters"), true),
                        new Text(List.of(), " line\nlast", Map.of())), Map.of()),
                document.body().children().get(1));
    }

    @Test
    void openerGuardDoesNotChangeCrossLineQuotesOrOpaquePlusContent() {
        final var parser = new Parser();
        final var cases = Map.<String, List<Element>>of(
                "plain *bold\nsecond* end", List.of(
                        new Text(List.of(), "plain ", Map.of()),
                        new Text(List.of(Text.Style.BOLD), "bold\nsecond", Map.of()),
                        new Text(List.of(), " end", Map.of())),
                "plain _italic\nsecond_ end", List.of(
                        new Text(List.of(), "plain ", Map.of()),
                        new Text(List.of(Text.Style.ITALIC), "italic\nsecond", Map.of()),
                        new Text(List.of(), " end", Map.of())),
                "plain `code\nsecond` end", List.of(
                        new Text(List.of(), "plain ", Map.of()),
                        new Code("code\nsecond", Map.of(), true, List.of()),
                        new Text(List.of(), " end", Map.of())),
                "plain +*literal+\nnext", List.of(
                        new Text(List.of(), "plain ", Map.of()),
                        new Macro("pass", "*literal", Map.of("pass-subs", "specialcharacters"), true),
                        new Text(List.of(), "\nnext", Map.of())));
        for (final var entry : cases.entrySet()) {
            assertEquals(List.of(new Paragraph(entry.getValue(), Map.of())),
                    parser.parse(entry.getKey(), new Parser.ParserContext(null)).body().children(), entry.getKey());
        }
    }
}
