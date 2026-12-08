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
package compatibility.binary.fixture;

import io.yupiik.asciidoc.model.Author;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Revision;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceListener;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.asciidoc.renderer.DelegatingVisitor;
import io.yupiik.asciidoc.renderer.Visitor;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;

import java.io.BufferedReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Client compiled only against the previous release, outside Maven's test source roots. */
public final class LegacyClient {
    private LegacyClient() {
        // No instances.
    }

    public static void main(final String[] args) throws Exception {
        for (final var scenario : List.of("parser", "model", "visitor", "html", "markdown")) {
            System.out.println(run(scenario, Path.of(args[0])));
        }
    }

    public static String run(final String scenario, final Path directory) throws Exception {
        return switch (scenario) {
            case "parser" -> parser(directory);
            case "model" -> model();
            case "visitor" -> visitor();
            case "html" -> html();
            case "markdown" -> markdown();
            default -> throw new IllegalArgumentException(scenario);
        };
    }

    private static String parser(final Path directory) throws Exception {
        final var calls = new ArrayList<String>();
        final ContentResolver resolver = (name, charset) -> {
            calls.add(name);
            return Optional.of(List.of("Resolved marker"));
        };
        final var spans = new ArrayList<String>();
        final SourceListener listener = (element, span) -> spans.add(element.type().name());
        final var context = new Parser.ParserContext(resolver, listener);
        require(context.resolver() == resolver && context.sourceListener() == listener, "context record accessors");
        final var simpleContext = new Parser.ParserContext(resolver);
        require(simpleContext.resolver() == resolver, "one-argument context constructor");
        final var configuration = new Parser.Configuration()
                .setGlobalAttributes(Map.of("legacy", "attribute-marker"))
                .setWarning(calls::add);
        require(configuration.getGlobalAttributes().containsKey("legacy") && configuration.getWarning() != null,
                "configuration accessors");
        final var parser = new Parser(configuration);
        final var source = "= Legacy title\n\nParser marker\n";
        final var lines = source.lines().toList();
        final var file = directory.resolve("legacy.adoc");
        final var documents = new ArrayList<Document>();
        documents.add(parser.parse(source, context));
        documents.add(new Parser().parse(lines, simpleContext));
        documents.add(new Parser(Map.of("legacy", "attribute-marker")).parse(file, lines, context));
        try (final var reader = buffered(source)) {
            documents.add(parser.parse(reader, context));
        }
        try (final var reader = buffered(source)) {
            documents.add(parser.parse(file, reader, context));
        }
        for (final var document : documents) {
            require("Legacy title".equals(document.header().title()), "parse overload title");
            require(plain(document).contains("Parser marker"), "parse overload body");
        }
        require("Legacy title".equals(parser.parseHeader(new Reader(lines)).title()), "parseHeader(Reader)");
        require("Legacy title".equals(parser.parseHeader(new Reader(lines), context).title()), "parseHeader context");
        require("Legacy title".equals(parser.parseHeader(file, new Reader(lines), context).title()), "parseHeader path");
        require(!parser.parseBody("Body marker", context).children().isEmpty(), "parseBody string");
        try (final var reader = buffered("Body marker")) {
            require(!parser.parseBody(reader, context).children().isEmpty(), "parseBody buffered");
        }
        require(!parser.parseBody(new Reader(List.of("Body marker")), resolver).children().isEmpty(), "parseBody resolver");
        require(!parser.parseBody(new Reader(List.of("{legacy}")), resolver, Map.of("legacy", "Body marker"))
                .children().isEmpty(), "parseBody attributes");
        require(plain(parser.parse("include::virtual.adoc[]", context)).contains("Resolved marker"), "resolver SAM dispatch");
        require(calls.contains("virtual.adoc"), "resolver called by parser");
        require(!spans.isEmpty(), "source listener SAM dispatch");

        final var included = directory.resolve("included.adoc");
        Files.writeString(included, "File resolver marker\n", StandardCharsets.UTF_8);
        require(ContentResolver.of(directory).resolve("included.adoc", StandardCharsets.UTF_8).orElseThrow()
                .contains("File resolver marker"), "ContentResolver factory");
        final var resolved = RelativeContentResolver.of(directory)
                .resolve(file, "included.adoc", StandardCharsets.UTF_8).orElseThrow();
        require(resolved.path().equals(included) && resolved.content().contains("File resolver marker"), "relative factory");
        final var relativeCalls = new ArrayList<Path>();
        final RelativeContentResolver relative = (from, name, charset) -> {
            relativeCalls.add(from);
            return Optional.of(new RelativeContentResolver.Resolved(included, List.of("Relative marker")));
        };
        require(relative.resolve("virtual.adoc", StandardCharsets.UTF_8).orElseThrow().contains("Relative marker"),
                "relative default method");
        require(plain(parser.parse(file, List.of("include::virtual.adoc[]"), new Parser.ParserContext(relative)))
                .contains("Relative marker"), "relative resolver SAM dispatch");
        require(relativeCalls.size() >= 2, "relative resolver called by parser and default method");
        return "parser:constructors-overloads-resolvers-listener";
    }

    private static BufferedReader buffered(final String value) {
        return new BufferedReader(new StringReader(value));
    }

    private static String model() {
        final var document = manual();
        final var section = (Section) document.body().children().get(0);
        final var paragraph = (Paragraph) section.children().get(0);
        final var text = (Text) paragraph.children().get(0);
        require(text.equals(new Text(List.of(Text.Style.BOLD), "Manual marker", Map.of())), "record equality");
        require(text.hashCode() == new Text(text.style(), text.value(), text.options()).hashCode(), "record hashCode");
        require(text.toString().contains("Manual marker") && text.type() == Element.ElementType.TEXT, "record and enum linkage");
        require(section.level() == 1 && section.options().containsKey("id"), "section accessors");
        require(document.header().author().get(0).name().equals("Legacy Author"), "author convenience constructor");
        require(document.header().revision().number().equals("1"), "revision record");
        final var table = (Table) section.children().get(2);
        require(table.elements().size() == 1 && table.options().isEmpty(), "released table constructor and accessors");
        final var link = new Link("https://example.invalid", text, Map.of());
        require(link.url().contains("example.invalid") && link.label() == text, "link element constructor");
        final var code = (Code) section.children().get(1);
        require(!code.inline() && code.lineCallOuts().isEmpty() && code.callOuts().isEmpty(), "code record");
        return "model:manual-ast-records-enums";
    }

    private static Document manual() {
        final var text = new Text(List.of(Text.Style.BOLD), "Manual marker", Map.of());
        final var paragraph = new Paragraph(List.of(text,
                new Link("https://example.invalid", "Legacy link", Map.of())), Map.of());
        final var section = new Section(1, new Text(List.of(), "Legacy section", Map.of()),
                List.of(paragraph, new Code("code-marker", Map.of("language", "java"), false, List.of()),
                        new Table(List.of(List.of(new Text(List.of(), "Cell marker", Map.of()))), Map.of())),
                Map.of("id", "legacy-section"));
        return new Document(new Header("Legacy document", List.of(new Author("Legacy Author", "legacy@example.invalid")),
                new Revision("1", "2026-01-01", "legacy"), Map.of()), new Body(List.of(section)));
    }

    private static String plain(final Document document) {
        final Visitor<String> visitor = new Visitor<>() {
            private final StringBuilder text = new StringBuilder();

            @Override
            public void visitText(final Text element) {
                text.append(element.value());
            }

            @Override
            public String result() {
                return text.toString();
            }
        };
        visitor.visit(document);
        return visitor.result();
    }

    private static String visitor() {
        final var document = manual();
        final var target = new TextVisitor();
        final var wrapper = new LegacyDelegate(target);
        wrapper.visit(document);
        require(wrapper.result().contains("Manual marker"), "delegating visit and result");
        wrapper.visitElement(new Text(List.of(), "Dispatch marker", Map.of()));
        wrapper.visitText(new Text(List.of(), "Direct marker", Map.of()));
        require(wrapper.result().contains("Dispatch markerDirect marker"), "element and direct forwarding");
        require(wrapper.delegateResult().equals(target.result()), "protected delegate field");
        require(wrapper.context() != null, "delegated context");
        return "visitor:default-dispatch-delegation-result";
    }

    private static final class TextVisitor implements Visitor<String> {
        private final StringBuilder builder = new StringBuilder();

        @Override
        public void visitText(final Text element) {
            builder.append(element.value());
        }

        @Override
        public String result() {
            return builder.toString();
        }
    }

    private static final class LegacyDelegate extends DelegatingVisitor<String> {
        private LegacyDelegate(final Visitor<String> delegate) {
            super(delegate);
        }

        private String delegateResult() {
            return delegate.result();
        }
    }

    private static String html() {
        final var renderer = new LegacyHtml();
        renderer.visit(manual());
        final Visitor<String> asVisitor = renderer;
        final var output = asVisitor.result(); // Also links the generic result bridge.
        require(output.contains("Manual marker") && output.contains("Cell marker"), "HTML semantic content");
        require(output.contains("https://example.invalid"), "HTML link");
        require(output.contains("<!--legacy-head-->") && output.contains("<!--legacy-start-->") &&
                output.contains("<!--legacy-end-->"), "HTML lifecycle hook dispatch");
        require(renderer.cells > 0, "HTML protected table hook dispatch");
        return "html:subclass-lifecycle-table-hooks";
    }

    private static final class LegacyHtml extends AsciidoctorLikeHtmlRenderer {
        private int cells;

        private LegacyHtml() {
            super(new Configuration().setAttributes(Map.of("nofooter", "")));
        }

        @Override
        protected void beforeHeadEnd() {
            super.beforeHeadEnd();
            builder.append("<!--legacy-head-->");
        }

        @Override
        protected void afterBodyStart() {
            super.afterBodyStart();
            builder.append("<!--legacy-start-->");
        }

        @Override
        protected void beforeBodyEnd() {
            super.beforeBodyEnd();
            builder.append("<!--legacy-end-->");
        }

        @Override
        protected void writeTableCell(final String tag, final Element cell, final String halign, final String valign) {
            cells++;
            super.writeTableCell(tag, cell, halign, valign);
        }
    }

    private static String markdown() {
        final var renderer = new LegacyMarkdown();
        renderer.visit(manual());
        final Visitor<String> asVisitor = renderer;
        final var output = asVisitor.result();
        require(output.contains("Manual marker") && output.contains("code-marker") && output.contains("Cell marker"),
                "Markdown semantic content");
        require(output.contains("https://example.invalid"), "Markdown link");
        require(renderer.headings > 0 && renderer.fences > 0 && renderer.texts > 0, "Markdown protected hook dispatch");
        return "markdown:subclass-heading-fence-text-hooks";
    }

    private static final class LegacyMarkdown extends GithubFlavoredMarkdownRenderer {
        private int headings;
        private int fences;
        private int texts;

        private LegacyMarkdown() {
            super(new Configuration().setAttributes(Map.of()));
        }

        @Override
        protected void heading(final int level, final Element title, final Map<String, String> options) {
            headings++;
            super.heading(level, title, options);
        }

        @Override
        protected void fence(final String language, final String value) {
            fences++;
            super.fence(language, value);
        }

        @Override
        protected String text(final Text text) {
            texts++;
            return super.text(text);
        }
    }

    private static void require(final boolean condition, final String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
