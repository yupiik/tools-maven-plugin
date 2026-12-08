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
package io.yupiik.asciidoc.parser.block;

import io.yupiik.asciidoc.model.Admonition;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.ConditionalBlock;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.OpenBlock;
import io.yupiik.asciidoc.model.OrderedList;
import io.yupiik.asciidoc.model.PageBreak;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Quote;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import java.util.Map;

import static io.yupiik.asciidoc.parser.inline.InlineModel.removeEmptyKey;
import static io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram.merge;

/** Model envelope policies shared by block, cell and inline projections. */
public final class BlockProjection {
    private BlockProjection() {
    }

    public static Element paragraphElement(final Paragraph paragraph, final boolean keepParagraphs) {
        // A parsed inline pass is paragraph content. Do not change the general inline/manual
        // Macro projection, which is also used for link labels and extension callers.
        if (isInlinePassParagraph(paragraph) || isRetainedInlineBlockParagraph(paragraph)) {
            return paragraph;
        }
        if (keepParagraphs && paragraph.children().size() == 1) {
            final var child = paragraph.children().get(0);
            if (child instanceof Text || child instanceof Link || child instanceof Code c && c.inline() || child instanceof Macro m && m.inline() ||
                    child instanceof Paragraph code && code.options().containsKey(InlineSource.QUOTED_CODE)) {
                return paragraph;
            }
        }
        return unwrapElementIfPossible(paragraph);
    }

    private static boolean isRetainedInlineBlockParagraph(final Element element) {
        if (!(element instanceof Paragraph paragraph) || paragraph.children().size() != 1 ||
                !(paragraph.options().containsKey("id") || paragraph.options().containsKey("title") || paragraph.options().containsKey("role"))) {
            return false;
        }
        final var child = paragraph.children().get(0);
        return child instanceof Link || child instanceof Code code && code.inline() ||
                child instanceof Macro macro && macro.inline() && "image".equals(macro.name());
    }

    private static boolean isInlinePassParagraph(final Element element) {
        return element instanceof Paragraph paragraph && paragraph.children().size() == 1 &&
                paragraph.children().get(0) instanceof Macro macro && macro.inline() && "pass".equals(macro.name());
    }

    private static boolean isInlineCodeBlock(final Element element) {
        if (!(element instanceof Paragraph paragraph) || paragraph.children().size() != 1) {
            return false;
        }
        final var child = paragraph.children().get(0);
        return child instanceof Code code && code.inline() || child instanceof Paragraph quoted && quoted.options().containsKey(InlineSource.QUOTED_CODE);
    }

    public static boolean keepsParagraphs(final Map<String, String> currentAttributes, final Map<String, String> globalAttributes) {
        final var value = currentAttributes.getOrDefault("keep-paragraphs", globalAttributes.get("keep-paragraphs"));
        return value == null || !"false".equalsIgnoreCase(value.strip());
    }

    public static Element unwrapElementIfPossible(final Element parsed) {
        if (!(parsed instanceof Paragraph element) || element.children().size() != 1) {
            return parsed;
        }

        final var first = element.children().get(0);
        if (first instanceof UnOrderedList l) {
            return new UnOrderedList(l.children(), merge(l.options(), element.options()));
        }
        if (first instanceof OrderedList l) {
            return new OrderedList(l.children(), merge(l.options(), element.options()));
        }
        if (first instanceof Section s) {
            return new Section(s.level(), s.title(), s.children(),
                    AttributeEnvironment.projectUnset(merge(s.options(), element.options()), s.options(), "sectids"));
        }
        if (first instanceof Text t) {
            return new Text(t.style(), t.value(), merge(t.options(), element.options()));
        }
        if (first instanceof Code c) {
            return new Code(c.value(), merge(c.options(), element.options()), c.inline(), c.lineCallOuts());
        }
        if (first instanceof Link l) {
            return new Link(l.url(), l.label(), merge(l.options(), element.options()));
        }
        if (first instanceof Macro m) { // the positional values of a macro are inside its own brackets, not the paragraph's
            final var paragraphOptions = element.options().get("") == null ? element.options() : removeEmptyKey(element.options());
            return new Macro(m.name(), m.label(), merge(m.options(), paragraphOptions), m.inline());
        }
        if (first instanceof Quote q) {
            return new Quote(q.children(), merge(q.options(), element.options()));
        }
        if (first instanceof OpenBlock b) {
            return new OpenBlock(b.children(), merge(b.options(), element.options()));
        }
        if (first instanceof PageBreak p) {
            return new PageBreak(merge(p.options(), element.options()));
        }
        if (first instanceof LineBreak l) {
            return l;
        }
        if (first instanceof DescriptionList d) {
            return new DescriptionList(d.children(), merge(d.options(), element.options()));
        }
        if (first instanceof ConditionalBlock c) {
            return new ConditionalBlock(c.evaluator(), c.children(), merge(c.options(), element.options()));
        }
        if (first instanceof Admonition a) {
            return new Admonition(a.level(), a.content(), merge(a.options(), element.options()));
        }

        return element;
    }

    public static Element unwrapBlock(final Element element, final boolean unwrapSingle) {
        return unwrapSingle && !isInlinePassParagraph(element) && !isRetainedInlineBlockParagraph(element) && !isInlineCodeBlock(element) ? unwrapElementIfPossible(element) : element;
    }
}
