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
package io.yupiik.asciidoc.renderer.html;

import io.yupiik.asciidoc.parser.extension.MacroFields;

import io.yupiik.asciidoc.parser.block.DescriptionEntries;
import io.yupiik.asciidoc.model.Admonition;
import io.yupiik.asciidoc.model.Anchor;
import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.CallOut;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.ConditionalBlock;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.FloatingTitle;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.HorizontalRule;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.OpenBlock;
import io.yupiik.asciidoc.model.OrderedList;
import io.yupiik.asciidoc.model.PageBreak;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.PassthroughBlock;
import io.yupiik.asciidoc.model.Quote;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.block.CalloutParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.inline.PassAttributeContext;
import io.yupiik.asciidoc.parser.substitution.SelectiveAttributes;
import io.yupiik.asciidoc.parser.substitution.InlineReplacements;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.substitution.InlineIntrinsicAttributes;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.PassthroughPolicy;
import io.yupiik.asciidoc.parser.internal.LocalContextResolver;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.parser.table.TableSource;
import io.yupiik.asciidoc.renderer.UnknownMacro;
import io.yupiik.asciidoc.renderer.Visitor;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import io.yupiik.asciidoc.renderer.VisitorState;
import io.yupiik.asciidoc.renderer.a2s.YupiikA2s;
import io.yupiik.asciidoc.renderer.uri.DataResolver;
import io.yupiik.asciidoc.renderer.uri.DataUri;
import lombok.Getter;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static io.yupiik.asciidoc.model.Element.ElementType.DESCRIPTION_LIST;
import static io.yupiik.asciidoc.model.Element.ElementType.LINK;
import static io.yupiik.asciidoc.model.Element.ElementType.ORDERED_LIST;
import static io.yupiik.asciidoc.model.Element.ElementType.PARAGRAPH;
import static io.yupiik.asciidoc.model.Element.ElementType.SECTION;
import static io.yupiik.asciidoc.model.Element.ElementType.TEXT;
import static io.yupiik.asciidoc.model.Element.ElementType.UNORDERED_LIST;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Locale.ROOT;
import static java.util.Map.entry;
import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toMap;

/**
 * Important: as of today it is a highly incomplete implementation but it gives a starting point.
 * <p>
 * Trivial document renderer as HTML.
 */
public class AsciidoctorLikeHtmlRenderer implements Visitor<String> {
    private final TextScanner passthroughScanner;
    private final InlineLeafParser inlineLeafParser;
    private final Map<String, String> subParserAttributes;
    private final Map<String, String> subParserAttributeSnapshot;
    // the HTML tag of each text style, used by the hot visitText path (no stream per styled text)
    private static final java.util.Map<Text.Style, String> STYLE_TAGS = java.util.Map.of(
            Text.Style.BOLD, "strong",
            Text.Style.ITALIC, "em",
            Text.Style.EMPHASIS, "em",
            Text.Style.SUB, "sub",
            Text.Style.SUP, "sup",
            Text.Style.MARK, "mark",
            Text.Style.STRIKETHROUGH, "del");
    protected final StringBuilder builder = new StringBuilder();
    protected final Configuration configuration;
    protected final VisitorSibling sibling; // reads the model as the other renderers do
    protected final boolean dataUri;
    protected final DataResolver resolver;
    private boolean bibliographyItem;
    private int quotedCodeDepth;
    protected final State state; // the document, its index, the footnotes and the flags of this output; this is why we are not thread safe
    private String icons; // per-document caches, see icons()/voidSlash()/booleanAttr()
    private FontHandler fontHandler; // per-document cache, see fontHandler()
    private FontHandlers fontHandlers; // created by the first resolution, see fontHandlers()
    private String voidSlash;
    private Boolean xmlSyntax;
    private String tocMacroLevels;
    private Map<String, String> sectionNumbers;
    private HeadingSession headings;
    private boolean nestedRenderer;
    private HeadingCapture headingCapture;
    private boolean retainedInlineAdjacent;
    private Map<Macro, String> retainedFootnoteFields = Map.of();
    private final List<Section> numberingSections = new ArrayList<>();
    private final Map<Section, String> sectionNumberPrefixes = new IdentityHashMap<>();
    private boolean preamblePending;
    private boolean preambleOpen;
    private boolean unindentedTable;
    protected final Parser subParser;
    protected final ContentResolver subResolver;
    protected boolean usesMermaid;

    public AsciidoctorLikeHtmlRenderer() {
        this(new Configuration().setAttributes(Map.of()));
    }

    public AsciidoctorLikeHtmlRenderer(final Configuration configuration) {
        this(configuration, new VisitorSibling());
    }

    /**
     * @param sibling how the renderer reads the model, a subclass of {@link VisitorSibling} changes a reading in the
     *                renderer and in the renderers it creates for titles and labels.
     */
    public AsciidoctorLikeHtmlRenderer(final Configuration configuration, final VisitorSibling sibling) {
        this(configuration, sibling, null);
    }

    private AsciidoctorLikeHtmlRenderer(final Configuration configuration, final VisitorSibling sibling,
                                       final AsciidoctorLikeHtmlRenderer owner) {
        this.passthroughScanner = owner == null ? new TextScanner() : owner.passthroughScanner;
        this.inlineLeafParser = owner == null ? new InlineLeafParser(passthroughScanner) : owner.inlineLeafParser;
        this.configuration = configuration;
        this.sibling = sibling;
        this.state = new State(sibling, key -> configuration.getAttributes().get(key)) {
            @Override
            public ConditionalBlock.Context context() { // a subclass overriding context() changes the index too
                return headingContext(AsciidoctorLikeHtmlRenderer.this.context());
            }
        };

        final var dataUriValue = configuration.getAttributes().getOrDefault("data-uri", "false");
        this.dataUri = Boolean.parseBoolean(dataUriValue) || dataUriValue.isBlank();
        this.resolver = dataUri ?
                (configuration.getResolver() == null ? new DataResolver(assetsDir(configuration, "imagesdir")) : configuration.getResolver()) :
                null;
        this.subParserAttributes = configuration.getAttributes() == null ? Map.of() : configuration.getAttributes();
        // Parser retains the live globals map, while its registry snapshots the defaults.
        // Both bindings must match a newly constructed parser before it can be reused.
        if (owner != null && subParserAttributes == owner.subParserAttributes &&
                owner.subParserAttributeSnapshot.equals(subParserAttributes)) {
            this.subParserAttributeSnapshot = owner.subParserAttributeSnapshot;
            this.subParser = owner.subParser;
        } else {
            this.subParserAttributeSnapshot = Map.copyOf(subParserAttributes);
            this.subParser = new Parser(subParserAttributes);
        }
        this.subResolver = new LocalContextResolver(configuration.getAssetsBase());
    }

    private Path assetsDir(final Configuration configuration, final String attribute) {
        final var assetsBase = configuration.getAssetsBase();
        final var attrValue = configuration.getAttributes().get(attribute);
        if (attrValue != null && !attrValue.isBlank()) {
            return assetsBase.resolve(attrValue);
        }
        return assetsBase;
    }

    @Override
    public void visitBody(final Body body) {
        final var previous = documentRendering;
        documentRendering = true;
        try {
            writeBody(body);
        } finally {
            documentRendering = previous;
        }
    }

    private void writeBody(final Body body) {
        renderedBlockFields.clear();
        sectionNumbers = null;
        state.visitBody(body); // indexed here, so rendering only a body keeps the section titles of links
        if (!nestedRenderer || headings == null) {
            headings = new HeadingSession();
        }
        headings.prepare(body);
        state.publishHeadingFootnotes(headings.renderer == null ? List.of() : headings.renderer.state.footnotes());
        numberingSections.clear();
        sectionNumberPrefixes.clear();
        new Visitor<Void>() {
            private int capacityHint;

            @Override
            public void visitBody(final Body body) {
                Visitor.super.visitBody(body);
                // Reuse the index walk, not another traversal or a rendering/escaping dry run.
                // This is a bounded character-count hint, not an output-size guarantee.
                builder.ensureCapacity(builder.length() + Math.min(capacityHint, Integer.MAX_VALUE - builder.length()));
            }

            @Override
            public void visitElement(final Element element) {
                if (capacityHint < 1_048_576) {
                    final String content;
                    if (element instanceof Text text) {
                        content = text.value();
                    } else if (element instanceof Code code) {
                        content = code.value();
                    } else if (element instanceof Listing listing) {
                        content = listing.value();
                    } else if (element instanceof PassthroughBlock pass) {
                        content = pass.value();
                    } else {
                        content = null;
                    }
                    // Allow modest markup per node, but cap speculative reservation at 1M characters.
                    capacityHint = (int) Math.min(1_048_576L,
                            (long) capacityHint + (content == null ? 0 : content.length()) + 64);
                }
                Visitor.super.visitElement(element);
            }

            @Override
            public ConditionalBlock.Context context() {
                return AsciidoctorLikeHtmlRenderer.this.context();
            }

            @Override
            public void visitSection(final Section section) {
                numberingSections.add(section);
                Visitor.super.visitSection(section);
            }

            @Override
            public void visitAttribute(final Attribute attribute) {
                // The section-number/index walk must not execute body fields.
            }
        }.visitBody(body);
        fontHandler(); // as visit(): a wrong attribute value fails the body whether or not it holds an icon
        final var noheader = Boolean.parseBoolean(configuration.getAttributes().getOrDefault("noheader", "false"));
        final var tocAttr = attr("toc", "toc", "none", state.document().header().attributes());
        final var showToc = !"none".equals(tocAttr) &&
                "auto".equals(sibling.tocPlacement(context()));
        final var headerAttrs = state.document().header().attributes();
        final var maxWidthAttr = attr("max-width", headerAttrs);
        final var maxWidthStyle = maxWidthAttr != null ? " style=\"max-width: " + maxWidthAttr + ";\"" : "";

        if (!noheader) {
            if (showToc) {
                visitToc(body);
            }
            if (!configuration.isSkipGlobalContentWrapper()) {
                builder.append(" </div>\n");
                builder.append(" <div id=\"content\"").append(maxWidthStyle).append(">\n");
            }
        } else {
            if (showToc) {
                visitToc(body);
            }
        }

        // Ruby creates a preamble only for a titled document with sections. It contains ALL
        // introductory blocks, not just the first paragraph, and never an extra enclosing p.
        state.sawPreamble = true;
        preambleOpen = false;
        preamblePending = !state.document().header().title().isBlank() &&
                sibling.expandConditionals(body.children(), context()).stream().anyMatch(Section.class::isInstance);
        state.stackChain(body.children(), () -> Visitor.super.visitBody(body));
        closePreamble();
        preamblePending = false;

        if (!noheader && !configuration.isSkipGlobalContentWrapper()) {
            builder.append(" </div>\n");
        }

        if (!state.footnotes().isEmpty()) {
            builder.append(" <div id=\"footnotes\"").append(maxWidthStyle).append(">\n");
            builder.append("  <hr").append(voidSlash()).append(">\n");
            for (final var fn : state.footnotes()) {
                builder.append("  <div class=\"footnote\" id=\"_footnotedef_").append(fn.index()).append("\">\n");
                builder.append("   <a href=\"#_footnoteref_").append(fn.index()).append("\">").append(fn.index()).append("</a>");
                builder.append(". ").append(fn.text()).append("\n");
                builder.append("  </div>\n");
            }
            builder.append(" </div>\n");
        }
    }

    @Override
    public void visitConditionalBlock(final ConditionalBlock element) {
        final var children = sibling.renderedChildren(element, context());
        if (children.isEmpty()) {
            return;
        }
        // asciidoctor's preprocessor drops the directives and parses the content where it is written, so the children
        // render in place of the block; in a paragraph, the parser keeps the line ends around them
        state.stackChainInPlaceOf(element, children, () -> children.forEach(this::visitElement));
    }

    @Override
    public ConditionalBlock.Context context() {
        return headingContext(state.attributes());
    }

    private VisitorSibling.HeadingContext headingContext(final ConditionalBlock.Context attributes) {
        return new VisitorSibling.HeadingContext() {
            @Override
            public String attribute(final String key) {
                return attributes.attribute(key);
            }

            @Override
            public Element resolvedHeading(final Element sourceTitle) {
                final var retained = headings == null ? null : headings.values.get(sourceTitle);
                return retained == null ? sourceTitle : retained.value();
            }
        };
    }

    @Override
    public void visitElement(final Element element) {
        final var capture = headingCapture;
        if (capture != null) {
            capture.begin(element);
        }
        boolean onlyConditionals = true;
        for (int i = 0; i < state.lastElement.size(); i++) {
            if (!(state.lastElement.get(i) instanceof ConditionalBlock)) {
                onlyConditionals = false;
                break;
            }
        }
        if (onlyConditionals && !(element instanceof ConditionalBlock)) {
            if (element instanceof Section) {
                closePreamble();
                preamblePending = false;
            } else if (preamblePending) {
                builder.append(" <div id=\"preamble\">\n <div class=\"sectionbody\">\n");
                preambleOpen = true;
                preamblePending = false;
            }
        }
        state.lastElement.add(element);
        if (!state.sawPreamble && state.lastElement.size() >= 2 && element.type() != TEXT && element.type() != PARAGRAPH) {
            state.sawPreamble = true;
        }
        try {
            Visitor.super.visitElement(element);
        } finally {
            state.lastElement.remove(state.lastElement.size() - 1);
            if (capture != null) {
                capture.end(element);
            }
        }
    }

    private boolean documentRendering;

    @Override
    public void visit(final Document document) {
        headings = null;
        state.visit(document);
        icons = null; // per-document caches, see icons()/voidSlash()/booleanAttr(): header attributes are constant per document
        voidSlash = null;
        xmlSyntax = null;
        fontHandler = null;
        fontHandler(); // a wrong attribute value fails the document whether or not it holds an icon
        final var embeddedAttr = attr("embedded", document.header().attributes());
        final boolean contentOnly = Boolean.parseBoolean(configuration.getAttributes().getOrDefault("noheader", "false"))
                || "true".equals(embeddedAttr) || "".equals(embeddedAttr);
        if (!contentOnly) {
            final var attributes = document.header().attributes();

            builder.append("<!DOCTYPE html>\n");
            builder.append("<html");
            if (attr("nolang", attributes) == null) {
                final var lang = attr("lang", attributes);
                builder.append(" lang=\"").append(lang == null ? "en" : lang).append('"');
            }
            if ("xml".equals(attr("htmlsyntax", attributes))) {
                builder.append(" xmlns=\"http://www.w3.org/1999/xhtml\"");
            }
            builder.append(">\n");
            builder.append("<head>\n");

            final var encoding = attr("encoding", attributes);
            builder.append(" <meta charset=\"").append(encoding == null ? "UTF-8" : encoding).append('"').append(voidSlash()).append(">\n");
            builder.append(" <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\"").append(voidSlash()).append(">\n");
            builder.append(" <meta name=\"generator\" content=\"Asciidoctor ").append(attr("asciidoctor-version", "asciidoctor-version", "", attributes)).append('"').append(voidSlash()).append(">\n");

            final var appName = attr("app-name", attributes);
            if (appName != null) {
                builder.append(" <meta name=\"application-name\" content=\"").append(appName).append('"').append(voidSlash()).append(">\n");
            }
            final var description = attr("description", attributes);
            if (description != null) {
                builder.append(" <meta name=\"description\" content=\"").append(description).append('"').append(voidSlash()).append(">\n");
            }
            final var keywords = attr("keywords", attributes);
            if (keywords != null) {
                builder.append(" <meta name=\"keywords\" content=\"").append(keywords).append('"').append(voidSlash()).append(">\n");
            }
            final var author = attr("author", attributes);
            if (author != null) { // as of asciidoctor all the authors are listed there when there are multiple ones
                final var authors = attr("authors", attributes);
                builder.append(" <meta name=\"author\" content=\"").append(escape(authors == null ? author : authors)).append('"').append(voidSlash()).append(">\n");
            }
            final var copyright = attr("copyright", attributes);
            if (copyright != null) {
                builder.append(" <meta name=\"copyright\" content=\"").append(copyright).append('"').append(voidSlash()).append(">\n");
            }

            if (attr("asciidoctor-css", "asciidoctor-css", null, attributes) != null) {
                builder.append(" <link rel=\"stylesheet\" href=\"https://cdnjs.cloudflare.com/ajax/libs/asciidoctor.js/1.5.9/css/asciidoctor.min.css\" integrity=\"sha512-lb4ZuGfCVoGO2zu/TMakNlBgRA6mPXZ0RamTYgluFxULAwOoNnBIZaNjsdfhnlKlIbENaQbEAYEWxtzjkB8wsQ==\" crossorigin=\"anonymous\" referrerpolicy=\"no-referrer\"").append(voidSlash()).append(">\n");
            }
            builder.append(attr("custom-css", "custom-css", "", attributes));

            if ("font".equals(attr("icons", "icons", null, attributes))) {
                if (attr("iconfont-remote", "iconfont-remote", null, attributes) != null) {
                    var iconfontCdn = attr("iconfont-cdn", "iconfont-cdn", null, attributes);
                    if (iconfontCdn == null) {
                        iconfontCdn = fontHandler().stylesheet(); // the stylesheet of the classes the icons get
                    }
                    if (iconfontCdn == null) { // a handler without one: asciidoctor's default
                        iconfontCdn = FontAwesome4Handler.STYLESHEET;
                    }
                    builder.append(" <link rel=\"stylesheet\" href=\"").append(iconfontCdn).append('"').append(voidSlash()).append(">\n");
                } else {
                    final var iconfontName = attr("iconfont-name", "iconfont-name", "font-awesome", attributes) + ".css";
                    final var stylesdir = attr("stylesdir", "stylesdir", "", attributes);
                    builder.append(" <link rel=\"stylesheet\" href=\"").append(stylesdir).append(iconfontName).append('"').append(voidSlash()).append(">\n");
                }
            }

            final var favicon = attr("favicon", attributes);
            if (favicon != null) {
                final var iconHref = favicon.isBlank() ? "favicon.ico" : favicon;
                final var iconType = favicon.isBlank() || !iconHref.contains(".") ? "image/x-icon" :
                        iconHref.endsWith(".ico") ? "image/x-icon" :
                                "image/" + iconHref.substring(iconHref.lastIndexOf('.') + 1);
                builder.append(" <link rel=\"icon\" type=\"").append(iconType).append("\" href=\"").append(iconHref).append('"').append(voidSlash()).append(">\n");
            }

            final var docTitle = document.header().title();
            if (docTitle != null && !docTitle.isBlank()) {
                builder.append(" <title>").append(docTitle).append("</title>\n");
            }

            beforeHeadEnd();
            builder.append("</head>\n");

            builder.append("<body");
            final var bodyId = attr("id", attributes);
            if (bodyId != null) {
                builder.append(" id=\"").append(escape(bodyId)).append('"');
            }
            final var bodyClass = attr("body-classes", "body-classes", null, attributes);
            final var doctype = attr("doctype", attributes);
            final var defaultBodyClass = doctype == null ? "article" : doctype;
            if (bodyClass != null) {
                builder.append(" class=\"").append(bodyClass).append(" ").append(defaultBodyClass).append("\"");
            } else {
                builder.append(" class=\"").append(defaultBodyClass).append("\"");
            }
            builder.append(">\n");
            builder.append(attr("header-html", "header-html", "", document.header().attributes()));
            afterBodyStart();

            final var maxWidthAttr = attr("max-width", attributes);
            final var maxWidthStyle = maxWidthAttr != null ? " style=\"max-width: " + maxWidthAttr + ";\"" : "";

            if (!configuration.isSkipGlobalContentWrapper()) {
                builder.append(" <div id=\"header\"").append(maxWidthStyle).append(">\n");
            }
        }
        Visitor.super.visit(document);
        if (!contentOnly) {

            if (attr("nofooter", document.header().attributes()) == null) {
                final var footerMaxWidth = attr("max-width", document.header().attributes());
                final var footerMaxWidthStyle = footerMaxWidth != null ? " style=\"max-width: " + footerMaxWidth + ";\"" : "";
                builder.append(" <div id=\"footer\"").append(footerMaxWidthStyle).append(">\n");
                builder.append("  <div id=\"footer-text\">\n");
                final var revNumber = document.header().revision().number();
                if (revNumber != null && !revNumber.isBlank()) {
                    builder.append("   ").append(attr("version-label", "version-label", "Version", document.header().attributes())).append(" ").append(revNumber).append("<br").append(voidSlash()).append(">\n");
                }
                final var reproducible = attr("reproducible", document.header().attributes());
                final var lastUpdateLabel = attr("last-update-label", "last-update-label", "Last updated", document.header().attributes());
                if (lastUpdateLabel != null && reproducible == null) {
                    final var docdatetime = attr("docdatetime", "docdatetime", null, document.header().attributes());
                    if (docdatetime != null) {
                        builder.append("   ").append(escape(lastUpdateLabel)).append(" ").append(escape(docdatetime)).append("<br").append(voidSlash()).append(">\n");
                    }
                }
                builder.append("  </div>\n");
                builder.append(" </div>\n");
            }

            if (state.hasStem && attr("skip-stem-js", document.header().attributes()) == null) {
                builder.append("""
                        <script type="text/x-mathjax-config">
                        MathJax.Hub.Config({
                          messageStyle: "none",
                          tex2jax: { inlineMath: [["\\\\(", "\\\\)"]], displayMath: [["\\\\[", "\\\\]"]], ignoreClass: "nostem|nolatexmath" },
                          asciimath2jax: { delimiters: [["\\\\$", "\\\\$"]], ignoreClass: "nostem|noasciimath" },
                          TeX: { equationNumbers: { autoNumber: "none" } }
                        })
                        MathJax.Hub.Register.StartupHook("AsciiMath Jax Ready", function () {
                          MathJax.InputJax.AsciiMath.postfilterHooks.Add(function (data, node) {
                            if ((node = data.script.parentNode) && (node = node.parentNode) && node.classList.contains("stemblock")) {
                              data.math.root.display = "block"
                            }
                            return data
                          })
                        })
                        </script>
                        <script src="//cdnjs.cloudflare.com/ajax/libs/mathjax/2.7.9/MathJax.js?config=TeX-MML-AM_HTMLorMML"></script>
                        """);
            }

            Stream.of(attr("custom-js", "custom-js", "", document.header().attributes()).split(","))
                    .map(String::strip)
                    .filter(Predicate.not(String::isBlank))
                    .map(i -> " " + i + '\n')
                    .forEach(builder::append);
            beforeBodyEnd();
            builder.append("</body>\n");
            builder.append("</html>\n");
        }
    }

    @Override
    public void visitAdmonition(final Admonition element) {
        final var opts = element.options();

        final var classes = "admonitionblock " + element.level().name().toLowerCase(ROOT) +
                (opts.containsKey("role") ? ' ' + opts.get("role") : "");
        builder.append(" <div");
        if (opts.containsKey("id")) {
            builder.append(" id=\"").append(opts.get("id")).append('"');
        }
        builder.append(" class=\"").append(classes).append("\">\n");
        builder.append("  <table>\n");

        builder.append("     <tr>\n      <td class=\"icon\">\n");
        final var docAttrs = state.document() == null ? Map.<String, String>of() : state.document().header().attributes();
        final var icons = attr("icons", docAttrs);
        final var name = element.level().name().toLowerCase(ROOT);
        final var label = attr(name + "-caption", Character.toUpperCase(name.charAt(0)) + name.substring(1));
        if (icons != null) {
            if ("font".equals(icons)) {
                builder.append("     <i class=\"fa icon-").append(name).append("\" title=\"").append(escape(label)).append("\"></i>\n");
            } else {
                final var directory = attr("iconsdir", attr("imagesdir", "./images") + "/icons");
                final var type = attr("icontype", icons.isBlank() || "image".equals(icons) ? "png" : icons);
                final var target = opts.getOrDefault("icon", directory + '/' + name + '.' + type);
                builder.append("     <img src=\"").append(escape(target)).append("\" alt=\"").append(escape(label)).append('"').append(voidSlash()).append(">\n");
            }
        } else {
            builder.append("     <div class=\"title\">").append(escape(label)).append("</div>\n");
        }
        builder.append("       </td>\n")
                .append("      <td class=\"content\">\n");
        writeBlockTitle(opts);
        final var previousNowrap = state.nowrap;
        if ("simple".equals(opts.get("content-model"))) {
            // Only source-parsed simple admonitions omit the paragraph envelope. Manual ASTs
            // and delimited compound content retain their existing paragraph contracts.
            state.nowrap = true;
        }
        try {
            visitElement(element.content());
        } finally {
            state.nowrap = previousNowrap;
        }
        if (builder.charAt(builder.length() - 1) != '\n') {
            builder.append('\n');
        }
        builder.append("</td>\n");
        builder.append("   </tr>\n");

        builder.append("  </table>\n")
                .append(" </div>\n");
    }

    @Override
    public void visitParagraph(final Paragraph element) {
        if (visitRetainedScope(element, element.options())) {
            return;
        }
        if ((element.options().containsKey(InlineSource.QUOTED_CODE) ||
                "m".equals(element.options().get("table-cell-style")))) {
            builder.append("<code");
            writeCommonAttributes(element.options(), null);
            builder.append('>');
            final var nowrap = state.nowrap;
            state.nowrap = true;
            final boolean quoted = element.options().containsKey(InlineSource.QUOTED_CODE);
            if (quoted) {
                quotedCodeDepth++;
            }
            try {
                state.stackChain(element.children(), () -> Visitor.super.visitParagraph(element));
            } finally {
                if (quoted) {
                    quotedCodeDepth--;
                }
                state.nowrap = nowrap;
            }
            builder.append("</code>");
            return;
        }
        if (!state.nowrap &&
                allInline(element.children(), true) &&
                visitNavigationParagraph(element.children(), element.options())) {
            return;
        }
        final var styles = sibling.spanStyles(element);
        if (!styles.isEmpty()) { // a span is inline: written alone, it stays inside a paragraph, which writes the preamble
            visitStyledSpan(element, styles);
            return;
        }
        if (allInline(element.children(), false)) {
            // Paragraph is also the model's grouping container (list continuations and block content).
            // Such a group has no paragraph/div of its own in Ruby HTML5.
            state.stackChain(element.children(), () -> Visitor.super.visitParagraph(element));
            return;
        }
        state.stackChain(element.children(), () -> {
            final boolean nowrap = Boolean.parseBoolean(element.options().getOrDefault("nowrap", "false"));
            handlePreamble(!nowrap, element, () -> {
                if (!state.nowrap && !nowrap) {
                    builder.append(" <div");
                    writeCommonAttributes(element.options(), c -> "paragraph" + (c != null ? ' ' + c : ""));
                    builder.append(">\n");
                    writeBlockTitle(element.options());
                }

                final boolean addP = !state.nowrap && !nowrap &&
                        allInline(element.children(), true);
                if (addP) {
                    builder.append(" <p>");
                }
                final boolean previousNowrap = state.nowrap;
                if (addP || nowrap) {
                    // This paragraph owns the envelope, including when visited directly rather than
                    // through visitElement. Its inline children must not create block wrappers.
                    state.nowrap = true;
                }
                try {
                    Visitor.super.visitParagraph(element);
                } finally {
                    state.nowrap = previousNowrap;
                }
                if (addP) {
                    builder.append("</p>\n");
                }

                if (!state.nowrap && !nowrap) {
                    builder.append(" </div>\n");
                }
            });
        });
    }

    // Preserve virtual classification and its short-circuit order without per-paragraph pipelines.
    private boolean allInline(final List<Element> children, final boolean expected) {
        for (final var child : children) {
            if (isInline(child) != expected) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void visitHeader(final Header header) {
        var showTitle = Boolean.parseBoolean(attr("showtitle", "false"))
                        && attr("notitle", (String) null) == null;
        var noHeader = Boolean.parseBoolean(attr("noheader", "false"));

        // showTitle has priority over noHeader (noTitle and showTitle are supposed to be mutually exclusive)
        if ((showTitle || !noHeader) && !header.title().isBlank()) {
            builder.append(" <h1>").append(escape(header.title())).append("</h1>\n");
        }

        final var details = new StringBuilder();
        final var br = "<br" + voidSlash() + ">";
        int authorIdx = 1;
        for (final var a : header.author()) {
            final var suffix = authorIdx == 1 ? "" : String.valueOf(authorIdx);
            details.append("<span id=\"author").append(suffix).append("\" class=\"author\">")
                    .append(escape(a.name())).append("</span>").append(br).append('\n');
            if (!a.mail().isBlank()) {
                details.append("<span id=\"email").append(suffix).append("\" class=\"email\">")
                        .append(mailLink(a.mail())).append("</span>").append(br).append('\n');
            }
            authorIdx++;
        }
        // as of asciidoctor the revision is rendered from the attributes and the number is prefixed by its label
        final var revnumber = attr("revnumber", header.attributes());
        final var revdate = attr("revdate", header.attributes());
        final var revremark = attr("revremark", header.attributes());
        if (revnumber != null) {
            details.append("<span id=\"revnumber\">")
                    .append(attr("version-label", "version-label", "Version", header.attributes()).toLowerCase(ROOT))
                    .append(' ').append(escape(revnumber)).append(revdate != null ? "," : "").append("</span>\n");
        }
        if (revdate != null) {
            details.append("<span id=\"revdate\">").append(escape(revdate)).append("</span>\n");
        }
        if (revremark != null) {
            details.append("<br").append(voidSlash()).append("><span id=\"revremark\">").append(escape(revremark)).append("</span>\n");
        }
        if ("manpage".equals(attr("doctype", header.attributes()))) {
            details.append("<span class=\"manname\">").append(escape(attr("manname", header.attributes()))).append("</span>\n");
            details.append("<span class=\"mansection\">").append(escape(attr("mansection", header.attributes()))).append("</span>\n");
        }
        if (!details.isEmpty()) {
            builder.append("  <div class=\"details\">\n").append(details.toString().indent(3)).append("  </div>\n");
        }
    }

    @Override
    public void visitSection(final Section element) {
        executeStandaloneHeading(element.title());
        state.stackChain(element.children(), () -> {
            var title = retainedHeading(element.title()).html();

            title = sectionNumber(element) + title;

            final var sectionStyle = element.options().get("");
            final var explicitId = element.options().get("id");
            final boolean hasExplicitId = explicitId != null && !explicitId.isBlank();
            final var id = state.sectionId(element.options(), element.title());
            final var docAttrs = state.document().header().attributes();
            final var sectanchors = attr("sectanchors", docAttrs);
            if (id != null && sectanchors != null) {
                final var anchor = "<a class=\"anchor\" href=\"#" + id + "\"></a>";
                if ("after".equals(sectanchors)) {
                    title = title + anchor;
                } else {
                    title = anchor + title;
                }
            }
            if (id != null && attr("sectlinks", docAttrs) != null) {
                title = "<a class=\"link\" href=\"#" + id + "\">" + title + "</a>";
            }

            if (element.level() == 1) {
                final var topOptions = new HashMap<>(element.options());
                if (id != null) {
                    topOptions.put("id", id);
                }
                builder.append(" <h1");
                writeCommonAttributes(topOptions, c -> c == null ? "sect0" : "sect0 " + c);
                builder.append('>').append(title).append("</h1>\n");
                Visitor.super.visitSection(element);
                return;
            }
            builder.append(" <").append(configuration.getSectionTag());
            final Map<String, String> sectionOptions;
            if (explicitId != null && (configuration.isSectionIdOnTitle() || !hasExplicitId)) {
                sectionOptions = new HashMap<>(element.options());
                sectionOptions.remove("id");
            } else if (hasExplicitId && !explicitId.equals(id)) { // the id of the links, stripped
                sectionOptions = new HashMap<>(element.options());
                sectionOptions.put("id", id);
            } else {
                sectionOptions = element.options();
            }
            writeCommonAttributes(sectionOptions, c -> {
                var cls = "sect" + (element.level() - 1);
                if (sectionStyle != null && !sectionStyle.isBlank() &&
                        !"unnumbered".equals(sectionStyle)) {
                    cls += " " + sectionStyle;
                }
                return c == null ? cls : cls + " " + c;
            });
            if (id != null && !configuration.isSectionIdOnTitle() && !hasExplicitId) {
                builder.append(" id=\"").append(id).append('"');
            }
            builder.append(">\n");
            builder.append("  <h").append(element.level());
            if (id != null && configuration.isSectionIdOnTitle()) {
                builder.append(" id=\"").append(id).append('"');
            }
            builder.append(">");
            builder.append(title);
            builder.append("</h").append(element.level()).append(">\n");
            final boolean sectionBody = !configuration.isSkipSectionBody() &&
                    element.level() <= 2;
            if (sectionBody) {
                builder.append(" <div class=\"sectionbody\">\n");
            }
            Visitor.super.visitSection(element);
            if (sectionBody) {
                builder.append(" </div>\n");
            }
            builder.append(" </").append(configuration.getSectionTag()).append(">\n");
        });
    }

    @Override
    public void visitFloatingTitle(final FloatingTitle element) {
        executeStandaloneHeading(element.title());
        final var title = retainedHeading(element.title()).html();

        final var style = element.options().getOrDefault("", "discrete");
        final var id = state.sectionId(element.options(), element.title());
        final var explicitId = element.options().get("id");
        final Map<String, String> options;
        if (explicitId != null && !explicitId.isBlank() && !explicitId.equals(id)) { // the id of the links, stripped
            options = new HashMap<>(element.options());
            options.put("id", id);
        } else {
            options = element.options();
        }
        builder.append(" <h").append(element.level()).append("");
        writeCommonAttributes(options,
                c -> style + (c == null ? "" : (' ' + c)));
        if (id != null && (explicitId == null || explicitId.isBlank())) {
            builder.append(" id=\"").append(id).append('"');
        }
        builder.append(">");
        builder.append(title);
        builder.append("</h").append(element.level()).append(">\n");
    }

    @Override
    public void visitHorizontalRule(final HorizontalRule element) {
        builder.append(" <hr");
        writeCommonAttributes(element.options(), null);
        builder.append(voidSlash()).append(">\n");
    }

    @Override
    public void visitLineBreak(final LineBreak element) {
        builder.append("<br").append(voidSlash()).append(">\n");
    }

    @Override
    public void visitPageBreak(final PageBreak element) {
        builder.append(" <div style=\"page-break-after: always;\"></div>\n");
    }

    @Override
    public void visitLink(final Link element) {
        if (visitRetainedScope(element, element.options())) {
            return;
        }
        final boolean parentNeedsP = !state.nowrap &&
                state.lastElement.size() > 1 && isList(state.lastElement.get(state.lastElement.size() - 2).type());
        if (parentNeedsP) { // really to mimic asciidoctor
            builder.append(" <p>");
        }

        final boolean code = element.options().getOrDefault("role", "").contains("inline-code");
        if (code) {
            builder.append("<code>");
        }

        final boolean block = isBlockLink();
        writeLinkStart(element, block);

        if (state.visitingWrapperLink) {
            builder.append("\n ");
        }

        var label = element.label();
        final var list = ParsingOptions.optionList(element.options());
        final var channel = list == null ? null : list.channels().get("");
        if (channel != null && channel.events() != null) {
            writeRetainedEvents(list.program(), channel.events(), true);
            builder.append(block ? "</a>\n" : "</a>");
            if (code) {
                builder.append("</code>");
            }
            if (parentNeedsP) {
                builder.append("</p>\n");
            }
            return;
        }
        if (label instanceof Code codeLabel && channel != null && channel.label() instanceof Paragraph paragraph &&
                paragraph.children().size() == 1 && paragraph.children().get(0) instanceof Code lexicalLabel) {
            label = new Code(codeLabel.value(), lexicalLabel.options(), codeLabel.inline(), codeLabel.lineCallOuts());
        }
        // The link parser can reuse its attribute map for a code label. Those attributes
        // belong to the anchor, not to the code it contains.
        if (label instanceof Code c && c.options().equals(element.options())) {
            final var labelOptions = new HashMap<>(c.options());
            labelOptions.remove("role");
            labelOptions.remove("id");
            label = new Code(c.value(), labelOptions, c.inline(), c.lineCallOuts());
        }
        if (label instanceof Text t && attr("hide-uri-scheme", element.options()) != null) {
            if (t.value().contains("://")) {
                label = new Text(t.style(), t.value().substring(t.value().indexOf("://") + "://".length()), t.options());
            } else if (t.value().contains(":")) { // mailto for ex
                label = new Text(t.style(), t.value().substring(t.value().indexOf(":") + 1), t.options());
            }
        }
        if (label instanceof Text t && t.style().isEmpty() && (t.options().isEmpty() || Map.of("nowrap", "true").equals(t.options()))) {
            builder.append(quotedCodeDepth > 0 ? parsedCodeText(t.value()) : escape(t.value()));
        } else {
            visitElement(label);
        }
        builder.append(block ? "</a>\n" : "</a>");

        if (code) {
            builder.append("</code>");
        }
        if (parentNeedsP) {
            builder.append("</p>");
            builder.append('\n');
        }
    }

    @Override
    public void visitDescriptionList(final DescriptionList element) {
        if (element.children().isEmpty()) {
            return;
        }
        final var style = element.options().get("");
        if ("qanda".equals(style)) {
            renderQAndADescriptionList(element);
        } else if ("horizontal".equals(style)) {
            renderHorizontalDescriptionList(element);
        } else {
            renderDefaultDescriptionList(element);
        }
    }

    private void renderDefaultDescriptionList(final DescriptionList element) {
        final var entries = DescriptionEntries.groups(element.children());
        state.stackChain(new ArrayList<>(entries.stream().map(DescriptionEntries.Group::description).toList()), () -> {
            final var style = element.options().get("");
            final var role = element.options().get("role");
            final var classes = "dlist" + (style != null ? " " + style : "") + (role != null ? " " + role : "");
            builder.append(" <div class=\"").append(classes).append("\">\n");
            writeBlockTitle(element.options());
            builder.append("  <dl");
            writeCommonAttributes(element.options(), null);
            builder.append(">\n");
            for (final var elt : entries) {
                for (final var term : elt.terms()) {
                    builder.append("    <dt");
                    if (style == null) {
                        builder.append(" class=\"hdlist1\"");
                    }
                    builder.append(">");
                    visitInlineContent(term);
                    builder.append("</dt>\n");
                }
                builder.append("    <dd>\n");
                final var ddValue = elt.description();
                if (renderParsedDescriptionPrincipal(ddValue, ParsingOptions.descriptionPrincipals(element.options()))) {
                    // The parsed principal owns a direct p; attached blocks keep their own envelopes.
                } else if (elt.terms().size() > 1 && (isInline(ddValue) ||
                        ddValue instanceof Paragraph paragraph && allInline(paragraph.children(), true) &&
                                !paragraph.options().containsKey("id") && !paragraph.options().containsKey("role") && !paragraph.options().containsKey("title"))) {
                    builder.append("<p>");
                    visitInlineContent(ddValue);
                    builder.append("</p>\n");
                } else if (ddValue instanceof Text || ddValue instanceof Code || ddValue instanceof Link || ddValue instanceof Macro || ddValue instanceof Quote) {
                    builder.append("<p>");
                    visitElement(ddValue);
                    builder.append("</p>\n");
                } else {
                    visitElement(ddValue);
                }
                builder.append("</dd>\n");
            }
            builder.append("  </dl>\n");
            builder.append(" </div>\n");
        });
    }

    private void renderQAndADescriptionList(final DescriptionList element) {
        final var entries = DescriptionEntries.groups(element.children());
        state.stackChain(new ArrayList<>(entries.stream().map(DescriptionEntries.Group::description).toList()), () -> {
            final var role = element.options().get("role");
            final var classes = "qlist qanda" + (role != null ? ' ' + role : "");
            builder.append(" <div class=\"").append(classes).append("\">\n");
            writeBlockTitle(element.options());
            builder.append("  <ol>\n");
            for (final var elt : entries) {
                builder.append("   <li>\n");
                for (final var term : elt.terms()) {
                    builder.append("    <p><em>");
                    visitInlineContent(term);
                    builder.append("</em></p>\n");
                }
                if (renderParsedDescriptionPrincipal(elt.description(), ParsingOptions.descriptionPrincipals(element.options()))) {
                    // Already rendered with its parser-owned principal boundary.
                } else if (elt.terms().size() > 1 && !isInline(elt.description()) &&
                        !(elt.description() instanceof Paragraph paragraph && paragraph.children().stream().allMatch(this::isInline) &&
                                !paragraph.options().containsKey("id") && !paragraph.options().containsKey("role") && !paragraph.options().containsKey("title"))) {
                    visitElement(elt.description());
                } else {
                    builder.append("    <p>");
                    if (elt.terms().size() > 1) {
                        visitInlineContent(elt.description());
                    } else {
                        visitElement(elt.description());
                    }
                    builder.append("</p>\n");
                }
                builder.append("   </li>\n");
            }
            builder.append("  </ol>\n");
            builder.append(" </div>\n");
        });
    }

    private void renderHorizontalDescriptionList(final DescriptionList element) {
        final var entries = DescriptionEntries.groups(element.children());
        final var grouped = entries.stream().anyMatch(entry -> entry.terms().size() > 1);
        state.stackChain(new ArrayList<>(entries.stream().map(DescriptionEntries.Group::description).toList()), () -> {
            final var role = element.options().get("role");
            final var classes = "hdlist" + (role != null ? ' ' + role : "");
            builder.append(" <div class=\"").append(classes).append("\">\n");
            writeBlockTitle(element.options());
            builder.append("  <table>\n");
            for (final var elt : entries) {
                builder.append("   <tr>\n");
                final var strongOption = element.options().containsKey("strong");
                builder.append("    <td class=\"hdlist1").append(strongOption ? " strong" : "").append("\">");
                for (int i = 0; i < elt.terms().size(); i++) {
                    if (i > 0) {
                        builder.append("<br").append(voidSlash()).append('>');
                    }
                    visitInlineContent(elt.terms().get(i));
                }
                builder.append("</td>\n");
                builder.append("    <td class=\"hdlist2\">\n");
                if (renderParsedDescriptionPrincipal(elt.description(), ParsingOptions.descriptionPrincipals(element.options()))) {
                    // Already rendered with its parser-owned principal boundary.
                } else if (grouped && (isInline(elt.description()) ||
                        elt.description() instanceof Paragraph paragraph && paragraph.children().stream().allMatch(this::isInline) &&
                                !paragraph.options().containsKey("id") && !paragraph.options().containsKey("role") && !paragraph.options().containsKey("title"))) {
                    builder.append("<p>");
                    visitInlineContent(elt.description());
                    builder.append("</p>\n");
                } else {
                    visitElement(elt.description());
                }
                builder.append("    </td>\n");
                builder.append("   </tr>\n");
            }
            builder.append("  </table>\n");
            builder.append(" </div>\n");
        });
    }

    private boolean renderParsedDescriptionPrincipal(final Element description,
                                                      final List<ParsingOptions.DescriptionPrincipal> principals) {
        if (!(description instanceof Paragraph paragraph)) {
            return false;
        }
        final var principal = principals.stream().filter(origin -> origin.element() == description).findFirst().orElse(null);
        if (principal != null) {
            builder.append("<p>");
            visitInlineContent(new Paragraph(paragraph.children().subList(0, principal.inlineChildren()), paragraph.options()));
            builder.append("</p>\n");
            paragraph.children().subList(principal.inlineChildren(), paragraph.children().size()).forEach(this::visitElement);
            return true;
        }
        if (!paragraph.children().isEmpty() && renderParsedDescriptionPrincipal(paragraph.children().get(0), principals)) {
            paragraph.children().subList(1, paragraph.children().size()).forEach(this::visitElement);
            return true;
        }
        return false;
    }

    @Override
    public void visitUnOrderedList(final UnOrderedList element) {
        if (element.children().isEmpty()) {
            return;
        }
        final var isChecklist = element.options().containsKey("checklist");
        state.stackChain(element.children(), () -> {
            builder.append(" <div");
            writeCommonAttributes(element.options(), c ->
                    isChecklist ? "ulist checklist" + (c != null ? ' ' + c : "") : "ulist" + (c != null ? ' ' + c : ""));
            builder.append(">\n");
            writeBlockTitle(element.options());
            builder.append(isChecklist ? " <ul class=\"checklist\">\n" : " <ul>\n");
            visitListElements(element.children(), element.options());
            builder.append(" </ul>\n");
            builder.append(" </div>\n");
        });
    }

    @Override
    public void visitOrderedList(final OrderedList element) {
        if (element.children().isEmpty()) {
            return;
        }
        final var style = element.options().getOrDefault("style", defaultOrderedListStyle(element));
        final var start = element.options().get("start");
        state.stackChain(element.children(), () -> {
            builder.append(" <div");
            writeCommonAttributes(element.options(), c -> {
                final var base = "olist" + (c != null ? ' ' + c : "");
                return style != null ? "olist " + style + (c != null ? " " + c : "") : base;
            });
            builder.append(">\n");
            writeBlockTitle(element.options());
            builder.append(" <ol");
            if (style != null) {
                final var role = element.options().get("role");
                builder.append(" class=\"").append(style);
                if (role != null) {
                    builder.append(" ").append(role.replace('.', ' '));
                }
                builder.append("\"");
                final var type = switch (style) {
                    case "loweralpha" -> "a";
                    case "upperalpha" -> "A";
                    case "lowerroman" -> "i";
                    case "upperroman" -> "I";
                    default -> null;
                };
                if (type != null) {
                    builder.append(" type=\"").append(type).append("\"");
                }
            } else {
                writeCommonAttributes(element.options(), null);
            }
            if (start != null) {
                builder.append(" start=\"").append(start).append("\"");
            }
            builder.append(">\n");
            visitListElements(element.children(), Map.of());
            builder.append(" </ol>\n");
            builder.append(" </div>\n");
        });
    }

    private String defaultOrderedListStyle(final OrderedList element) {
        final var styles = List.of("arabic", "loweralpha", "lowerroman", "upperalpha", "upperroman");
        final long depth = state.lastElement.stream().filter(parent -> parent instanceof OrderedList && parent != element).count();
        return styles.get((int) (depth % styles.size()));
    }

    /**
     * Runs {@code run} with {@code next} pushed onto the current element chain, restoring the previous chain
     * afterwards (see {@link State#stackChain}). Exposed as a renderer-level method so a subclass in another
     * package can drive the content stack through {@code this} (a {@code protected static} nested {@link State}
     * field is not accessible through the inherited {@code this.state} reference from another package).
     */
    protected void stackChain(final List<Element> next, final Runnable run) {
        state.stackChain(next, run);
    }

    protected void visitListElements(final List<Element> element, final Map<String, String> listOptions) {
        final var isChecklist = listOptions.containsKey("checklist");
        final var isInteractive = listOptions.containsKey("interactive") ||
                sibling.hasOption(listOptions, "interactive");
        for (final var elt : element) {
            builder.append("  <li>\n");
            visitHtml5ListItem(elt, isChecklist, isInteractive);
            if (!builder.isEmpty() && builder.charAt(builder.length() - 1) != '\n') {
                builder.append('\n');
            }
            builder.append("  </li>\n");
        }
    }

    private void visitHtml5ListItem(final Element element, final boolean checklist, final boolean interactive) {
        if (!(element instanceof Paragraph paragraph)) {
            final boolean previous = bibliographyItem;
            bibliographyItem = inBibliographyList();
            try {
                // xref:a.adoc[A] or `code` alone: the item text is a p, as for a text or a link
                if (element instanceof Macro macro && macro.inline() || element instanceof Code code && code.inline()) {
                    builder.append("   <p>");
                    visitInlineContent(element);
                    builder.append("</p>\n");
                } else {
                    visitElement(element);
                }
            } finally {
                bibliographyItem = previous;
            }
            return;
        }
        final var grouped = !allInline(paragraph.children(), true);
        int principalEnd = 0;
        if (grouped) {
            while (principalEnd < paragraph.children().size() && isInline(paragraph.children().get(principalEnd))) {
                principalEnd++;
            }
            // Legacy/manual ASTs may wrap the principal in its own block Paragraph.
            if (principalEnd == 0 && !paragraph.children().isEmpty()) {
                principalEnd = 1;
            }
        }
        final var first = !grouped ? paragraph : principalEnd == 1 ? paragraph.children().get(0) :
                new Paragraph(paragraph.children().subList(0, principalEnd), Map.of());
        builder.append("   <p>");
        if (checklist && sibling.isChecklistItem(element)) {
            final var checked = sibling.isChecked(element);
            builder.append(interactive ? (checked ?
                    "<input type=\"checkbox\" data-item-complete=\"1\" checked> " :
                    "<input type=\"checkbox\" data-item-complete=\"0\"> ") :
                    (checked ? "&#10003; " : "&#10063; "));
        }
        final boolean previous = bibliographyItem;
        bibliographyItem = inBibliographyList();
        try {
            visitInlineContent(first);
        } finally {
            bibliographyItem = previous;
        }
        builder.append("</p>\n");
        if (grouped) {
            for (int i = principalEnd; i < paragraph.children().size(); i++) {
                visitElement(paragraph.children().get(i));
            }
        }
    }

    private void visitInlineContent(final Element element) {
        final var nowrap = state.nowrap;
        state.nowrap = true;
        try {
            visitElement(element);
        } finally {
            state.nowrap = nowrap;
        }
    }

    @Override
    public void visitText(final Text element) {
        if (visitRetainedScope(element, element.options())) {
            return;
        }
        writeText(element, null);
    }

    private void writeText(final Text element, final Runnable retainedContent) {
        final var useWrappers = element.options().get("nowrap") == null;
        if (!state.nowrap && useWrappers &&
                (state.lastElement.size() <= 1 || state.lastElement.get(state.lastElement.size() - 2) instanceof Section || isBlockTextParent())) {
            if (visitNavigationParagraph(List.of(new Text(element.style(), element.value(), Map.of())), element.options(), retainedContent)) {
                return;
            }
            final var style = element.options().get("");
            if ("sidebar".equals(style) || "example".equals(style)) {
                builder.append(" <div");
                writeCommonAttributes(element.options(), c -> style + "block" + (c == null ? "" : ' ' + c));
                builder.append(">\n");
                if ("example".equals(style)) {
                    writeBlockTitle(element.options(), blockTitleCaption(element.options(), "example-caption", "Example"));
                }
                builder.append("<div class=\"content\">\n");
                if ("sidebar".equals(style)) {
                    writeBlockTitle(element.options());
                }
                if (retainedContent == null) {
                    writeStyledText(element, false);
                } else {
                    retainedContent.run();
                }
                builder.append("\n</div>\n </div>\n");
                return;
            }
            final var admonition = sibling.admonitionLevel(style);
            if (admonition != null) {
                visitElement(new Admonition(admonition, new Text(element.style(), element.value(), Map.of()), element.options()));
                return;
            }
            if ("listing".equals(style) && element.style().isEmpty()) {
                visitCode(new Code(element.value(), element.options(), false, List.of()));
                return;
            }
        }
        handlePreamble(useWrappers, element, () -> {
            if (element.options().containsKey("bibliography") || element.options().containsKey("anchor")) {
                final boolean outside = ParsingOptions.anchorSyntax(element.options()) == ParsingOptions.AnchorSyntax.BIBLIOGRAPHY &&
                        (!bibliographyItem || !element.style().isEmpty() || state.lastElement.stream().anyMatch(sibling::isStyledSpan));
                final boolean styledAnchor = outside && !element.style().isEmpty();
                final var styleOptions = new HashMap<>(element.options());
                styleOptions.remove("id");
                styleOptions.remove("bibliography");
                styleOptions.remove("reftext");
                final boolean paragraph = outside && !state.nowrap && useWrappers &&
                        (state.lastElement.size() <= 1 || state.lastElement.get(state.lastElement.size() - 2) instanceof Section);
                if (paragraph) {
                    builder.append(" <div class=\"paragraph\">\n <p>");
                }
                if (styledAnchor) {
                    writeStyleStart(element.style(), styleOptions, true);
                }
                if (outside) {
                    builder.append('[');
                }
                builder.append("<a id=\"").append(escape(element.options().get("id"))).append("\"></a>");
                if (outside) {
                    builder.append(']');
                } else if (element.options().containsKey("bibliography")) {
                    builder.append('[');
                    final var field = ParsingOptions.anchorField(element.options());
                    if (field != null && field.nativeReftext() && field.reftext() != null && element.options().containsKey("reftext")) {
                        writeRetainedEvents(field.program(), field.reftext());
                    } else {
                        builder.append(escape(element.options().getOrDefault("reftext", element.options().get("id"))));
                    }
                    builder.append(']');
                }
                if (styledAnchor) {
                    writeStyleEnd(element.style(), styleOptions);
                }
                if (paragraph) {
                    builder.append("</p>\n </div>\n");
                }
                return;
            }
            if (Objects.equals("abstract", element.options().get("role"))) { // we unwrapped the paragraph in some cases so add it back

                // not 100% sure of why asciidoctor does it sometimes (open blocks) but trying to behave the same to keep existing theme
                final var title = element.options().get("title");
                final var quote = new Quote(
                        List.of(new Text(element.style(), element.value(), Map.of())),
                        NormalSubstitutionProgram.project(title == null ? Map.of("role", "quoteblock abstract") :
                                Map.of("role", "quoteblock abstract", "title", title), element.options()));
                if (retainedContent == null) {
                    visitQuote(quote);
                } else {
                    writeQuote(quote, retainedContent);
                }

                return;
            }

            final boolean isParagraph = !state.nowrap && !state.inCallOut && useWrappers &&
                    (state.lastElement.size() <= 1 || state.lastElement.get(state.lastElement.size() - 2).type() == SECTION ||
                            isBlockTextParent());
            if (isParagraph) {
                builder.append(" <div");
                writeCommonAttributes(element.options(), c -> "paragraph" + (c == null ? "" : ' ' + c));
                builder.append(">\n");
            }
            if (useWrappers && !state.nowrap) { // a block title has no place in a title, a label or a cell written inline
                writeBlockTitle(element.options());
            }

            final boolean parentNeedsP = state.lastElement.size() > 1 && isList(state.lastElement.get(state.lastElement.size() - 2).type());
            // a multi-style text which is inline content of a paragraph must not be re-wrapped in its own
            // block <p>; it only gets one when it stands alone (isParagraph) or in a list/callout (parentNeedsP/inCallOut),
            // and never inside a styled span, whose tag already holds it
            final boolean wrap = useWrappers && (!state.nowrap) &&
                    (parentNeedsP || (isParagraph) ||
                            (element.style().size() != 1 && (isParagraph || state.inCallOut))) &&
                    (state.lastElement.size() < 2 || !sibling.isStyledSpan(state.lastElement.get(state.lastElement.size() - 2)));
            final boolean useP = parentNeedsP || isParagraph || !state.inCallOut;
            if (wrap) {
                builder.append(" <").append(useP ? "p" : "span");
                if (!isParagraph) {
                    writeCommonAttributes(element.options(), null);
                }
                builder.append(">");
            }
            // style tags: static map + direct loop, no stream pipelines (this is the hottest per-text path)
            if (retainedContent == null) {
                writeStyledText(element, !wrap);
            } else {
                retainedContent.run();
            }
            if (wrap) {
                builder.append("</")
                        .append(useP ? "p" : "span").append(">\n");
            }

            if (isParagraph) {
                builder.append(" </div>\n");
            }
        });
    }

    private boolean inBibliographyList() {
        for (int i = state.lastElement.size() - 1; i >= 0; i--) {
            final var parent = state.lastElement.get(i);
            if (parent instanceof UnOrderedList list) {
                final var style = list.options().get("");
                return "bibliography".equals(style) || (style == null && i > 0 &&
                        state.lastElement.get(i - 1) instanceof Section section &&
                        "bibliography".equals(section.options().get("")));
            }
            if (parent instanceof OrderedList list) {
                return "bibliography".equals(list.options().get(""));
            }
        }
        return false;
    }

    private boolean isBlockTextParent() {
        if (state.lastElement.size() < 2) {
            return false;
        }
        final var parent = state.lastElement.get(state.lastElement.size() - 2);
        return parent instanceof OpenBlock || (parent instanceof Quote quote &&
                !"verseblock".equals(quote.options().get("role")) &&
                !"verse".equals(quote.options().get("")) &&
                !"quoteblock abstract".equals(quote.options().get("role")));
    }

    private boolean visitNavigationParagraph(final List<Element> children, final Map<String, String> options) {
        return visitNavigationParagraph(children, options, null);
    }

    private boolean visitNavigationParagraph(final List<Element> children, final Map<String, String> options,
                                             final Runnable content) {
        // The parser represents paragraph-form block styles with their normalized block role.
        // Do not infer a style from arbitrary options (notably a source language from "opts").
        final var style = options.get("");
        final var role = options.get("role");
        final var quoteRole = role != null && ("quoteblock".equals(role) || role.startsWith("quoteblock "));
        if ("quote".equals(style) || quoteRole) {
            final var quoteOptions = new HashMap<>(options);
            if ("quote".equals(style) && !quoteRole) {
                quoteOptions.put("role", "quoteblock" + (role == null ? "" : " " + role));
            }
            final var nowrap = state.nowrap;
            state.nowrap = true; // paragraph-form quotes have raw inline content, not a nested paragraph
            try {
                if (content == null) {
                    visitQuote(new Quote(children, quoteOptions));
                } else {
                    writeQuote(new Quote(children, quoteOptions), content);
                }
            } finally {
                state.nowrap = nowrap;
            }
            return true;
        }
        final var exampleRole = role != null && ("exampleblock".equals(role) || role.startsWith("exampleblock "));
        if (("example".equals(style) || exampleRole) && sibling.hasOption(options, "collapsible")) {
            final var blockOptions = new HashMap<>(options);
            if ("exampleblock".equals(role)) {
                blockOptions.remove("role");
            } else if (exampleRole) {
                blockOptions.put("role", role.substring("exampleblock ".length()));
            }
            writeCollapsibleExample(NormalSubstitutionProgram.project(blockOptions, options),
                    content == null ? () -> children.forEach(this::visitInlineContent) : content);
            return true;
        }
        return false;
    }

    private void writeCollapsibleExample(final Map<String, String> options, final Runnable content) {
        builder.append(" <details");
        writeCommonAttributes(options, null);
        if (sibling.hasOption(options, "open")) {
            builder.append(" open");
        }
        builder.append(">\n<summary class=\"title\">")
                .append(options.containsKey("title") ? renderBlockField(options, options.get("title")) : "Details")
                .append("</summary>\n<div class=\"content\">\n");
        content.run();
        if (builder.charAt(builder.length() - 1) != '\n') {
            builder.append('\n');
        }
        builder.append("</div>\n</details>\n");
    }

    /**
     * Writes the inline (styled) content of a text element - the style spans and the escaped value - without the
     * surrounding block wrappers ({@code <p>}, {@code div.paragraph}). Reused by the slides renderer to emit
     * inline text in the deck body.
     *
     * @param element              the text to render.
     * @param writeCommonAttributes whether to write the element role/id/class attributes on the first style span.
     */
    protected void writeStyledText(final Text element, final boolean writeCommonAttributes) {
        final var quotedCode = element.options().containsKey(InlineSource.QUOTED_CODE);
        if (quotedCode) {
            // A single styled child can be unwrapped to Text by the parser, retaining the code origin.
            builder.append("<code");
            writeCommonAttributes(element.options(), null);
            builder.append('>');
        }
        final var styles = element.style();
        final var options = quotedCode ? Map.<String, String>of() : element.options();
        if (!styles.isEmpty()) {
            writeStyleStart(styles, options, !quotedCode && writeCommonAttributes);
        }
        builder.append(quotedCode || quotedCodeDepth > 0 ? parsedCodeText(element.value()) : escape(element.value()));
        if (!styles.isEmpty()) {
            writeStyleEnd(styles, options);
        }
        if (quotedCode) {
            builder.append("</code>");
        }
    }

    // a styled span writes the tag of its style around its children, with the options that are not a style name
    protected void visitStyledSpan(final Paragraph element, final List<Text.Style> styles) {
        final var options = element.options().size() == styles.size() ? Map.<String, String>of() : withoutStyles(element.options(), styles);
        writeStyleStart(styles, options, true);
        state.stackChain(element.children(), () -> Visitor.super.visitParagraph(element));
        writeStyleEnd(styles, options);
    }

    protected Map<String, String> withoutStyles(final Map<String, String> options, final List<Text.Style> styles) {
        final var withoutStyles = new HashMap<>(options);
        for (final var style : styles) {
            withoutStyles.remove(style.name());
        }
        return withoutStyles;
    }

    // as asciidoctor, a [#…]/#mark# span prefixed by any option ([red], [.role], [#id]...) is a
    // <span>, only the bare #text# without a prefix is a <mark>
    protected boolean isSpan(final List<Text.Style> styles, final Map<String, String> options) {
        if (styles.get(0) != Text.Style.MARK) {
            return false;
        }
        for (final var key : options.keySet()) {
            if (!"nowrap".equals(key)) { // a renderer-only flag is not an AsciiDoc attribute prefix
                return true;
            }
        }
        return false;
    }

    protected void writeStyleStart(final List<Text.Style> styles, final Map<String, String> options, final boolean writeCommonAttributes) {
        builder.append('<').append(isSpan(styles, options) ? "span" : STYLE_TAGS.get(styles.get(0)));
        if (writeCommonAttributes) {
            writeCommonAttributes(options, null);
        }
        builder.append('>');
        for (int si = 1; si < styles.size(); si++) {
            builder.append('<').append(STYLE_TAGS.get(styles.get(si))).append('>');
        }
    }

    protected void writeStyleEnd(final List<Text.Style> styles, final Map<String, String> options) {
        for (int si = styles.size() - 1; si >= 1; si--) {
            builder.append("</").append(STYLE_TAGS.get(styles.get(si))).append('>');
        }
        builder.append("</").append(isSpan(styles, options) ? "span" : STYLE_TAGS.get(styles.get(0))).append('>');
    }

    @Override
    public void visitCode(final Code element) {
        if (visitRetainedScope(element, element.options())) {
            return;
        }
        if (element.inline()) {
            builder.append("<code");
            writeCommonAttributes(element.options(), null);
            builder.append('>').append(ParsingOptions.lexical(element.options()) == null ?
                    escape(element.value()) : parsedCodeText(element.value())).append("</code>");
            return;
        }

        final var carbonNowBaseUrl = element.options().get("carbonNowBaseUrl");
        if (carbonNowBaseUrl != null) { // consider the code block as an image
            final var frame = "  <iframe\n" +
                    "    src=\"" + (carbonNowBaseUrl.isBlank() || "auto".equals(carbonNowBaseUrl) ?
                    // todo: this needs to be tuned/tunable
                    "https://carbon.now.sh/embed?bg=rgba%28171%2C184%2C195%2C100%29&t=vscode&wt=none&l=text%2Fx-java&width=680&ds=true&dsyoff=20px&dsblur=68px&wc=true&wa=true&pv=48px&ph=32px&ln=true&fl=1&fm=Droid+Sans+Mono&fs=13px&lh=133%25&si=false&es=2x&wm=false&code=" :
                    carbonNowBaseUrl) + URLEncoder.encode(element.value(), UTF_8) + "\"\n" +
                    "    style=\"width: 1024px; height: 473px; border:0; transform: scale(1); overflow:hidden;\"\n" +
                    "    sandbox=\"allow-scripts allow-same-origin\">\n" +
                    "  </iframe>";
            visitPassthroughBlock(new PassthroughBlock(frame, element.options()));
            return;
        }

        final var language = sibling.language(element.options());
        final var lang = language.isEmpty() ? null : language;
        final var style = element.options().get("");

        final var source = lang != null || "source".equals(style);
        final var highlighter = attr("source-highlighter", (String) null);
        final var highlightjs = "highlightjs".equals(highlighter) || "highlight.js".equals(highlighter); // Asciidoctor accepts both names
        final var codeTag = source;
        // Code is a listing even without a source language; literal blocks arrive as Listing
        // (or carry an explicit literal style).
        final var isListing = source || "listing".equals(style) || !"literal".equals(style);
        if (isListing) {
            builder.append(" <div");
            writeCommonAttributes(element.options(), c -> "listingblock" + (c == null ? "" : ' ' + c));
            builder.append(">\n");
            writeBlockTitle(element.options());
            builder.append(" <div class=\"content\">\n");
            final var nowrap = sibling.hasOption(element.options(), "nowrap");
            builder.append(" <pre");
            if (codeTag || nowrap) {
                builder.append(" class=\"");
                if (codeTag) {
                    builder.append(highlightjs ? "highlightjs highlight" : "highlight");
                }
                if (nowrap) {
                    builder.append(codeTag ? " nowrap" : "nowrap");
                }
                builder.append('"');
            }
            builder.append('>');
            if (codeTag) {
                builder.append("<code");
                if (lang != null || highlightjs) {
                    builder.append(" class=\"");
                    if (lang != null) {
                        builder.append("language-").append(lang);
                    }
                    if (highlightjs) {
                        builder.append(lang != null ? " hljs" : "hljs");
                    }
                    builder.append('"');
                }
                if (lang != null) {
                    builder.append(" data-lang=\"").append(lang).append("\"");
                }
                builder.append('>');
            }
            // the parser removed the markers from the code and says which callouts ended each line
            final var highlight = !"false".equalsIgnoreCase(element.options().get("hightlight-callouts"));
            final var icons = icons();
            // escape the whole block once, then split the escaped value: escaping per line would run a full
            // HtmlEscaping pass (scan + possible Matcher/StringBuilder) for every line, which is 2x slower on
            // callout-rich or escape-heavy code blocks; splitting after escaping is byte-identical
            final var value = element.value().endsWith("\n") ?
                    element.value().substring(0, element.value().length() - 1) : element.value();
            final var retainedCode = NormalSubstitutionProgram.from(element.options());
            if (!element.lineCallOuts().isEmpty() && retainedCode != null && retainedCode.verbatim()) {
                writeRetainedCalloutCode(element, retainedCode, icons, highlight, source);
            } else if (!element.lineCallOuts().isEmpty() || !writeRetainedVerbatim(element.options())) {
                final var verbatim = NormalSubstitutionProgram.from(element.options());
                // Run the same retained invocation with and without callouts, in this renderer's
                // counter session. Only the backend marker serialization happens afterwards.
                final var rendered = verbatim != null && verbatim.verbatim() ?
                        capturePassthrough(() -> writeRetainedVerbatim(element.options())) : escape(value);
                final var lines = (rendered.endsWith("\n") ? rendered.substring(0, rendered.length() - 1) : rendered).split("\n", -1);
                for (int i = 0; i < lines.length; i++) {
                    final boolean hasCallout = i < element.lineCallOuts().size() && !element.lineCallOuts().get(i).isEmpty();
                    builder.append(hasCallout && "font".equals(icons) ? withoutCalloutCommentShell(lines[i]) : lines[i]);
                    if (hasCallout) {
                        builder.append(' '); // markers sat at the end of the line, `a=b <1><2>` in the source
                        final var references = element.lineCallOuts().get(i);
                        boolean emitted = false;
                        for (int index = 0; index < references.size(); index++) {
                            if (!CalloutParser.marker(references, index)) {
                                continue;
                            }
                            final var callOut = references.get(index);
                            if (emitted && (documentRendering || !source || references instanceof CalloutParser.MarkerList)) {
                                builder.append(' ');
                            }
                            final boolean xml = icons == null && references instanceof CalloutParser.MarkerList origins && origins.xml(index);
                            if (xml) {
                                builder.append("&lt;!--");
                            }
                            builder.append(highlight ? callOutMarker(icons, callOut.number(), false) : "(" + callOut.number() + ")");
                            if (xml) {
                                builder.append("--&gt;");
                            }
                            emitted = true;
                        }
                    }
                    if (i < lines.length - 1) {
                        builder.append('\n');
                    }
                }
            }
            if (codeTag) {
                builder.append("</code>");
            }
            builder.append("</pre>\n </div>\n </div>\n");
        } else {
            final var nowrap = sibling.hasOption(element.options(), "nowrap") || state.nowrap;
            builder.append(" <div");
            writeCommonAttributes(element.options(), c -> "literalblock" + (c == null ? "" : ' ' + c));
            builder.append(">\n");
            writeBlockTitle(element.options());
            builder.append(" <div class=\"content\">\n");
            builder.append(" <pre").append(nowrap ? " class=\"nowrap\"" : "").append(">");
            if (!writeRetainedVerbatim(element.options())) {
                builder.append(escape(element.value()));
            }
            builder.append("</pre>\n </div>\n </div>\n");
        }

        final var callOuts = CalloutParser.descriptions(element); // retain parsed description identities
        if (!callOuts.isEmpty()) {
            final var icons = icons();
            builder.append(" <div class=\"colist arabic\">\n");
            if (icons == null) {
                builder.append("  <ol>\n");
                callOuts.forEach(c -> {
                    builder.append("   <li>\n");
                    visitCallOutText(c);
                    builder.append("   </li>\n");
                });
                builder.append("  </ol>\n");
            } else { // as of asciidoctor, with icons the list is a table using the same markers as the code
                builder.append("  <table>\n");
                callOuts.forEach(c -> {
                    builder.append("   <tr>\n");
                    builder.append("    <td>").append(callOutMarker(icons, c.number(), true)).append("</td>\n");
                    builder.append("    <td>\n");
                    visitCallOutText(c);
                    builder.append("    </td>\n");
                    builder.append("   </tr>\n");
                });
                builder.append("  </table>\n");
            }
            builder.append(" </div>\n");
        }
    }

    protected void visitCallOutText(final CallOut callOut) {
        final var text = callOut.text();
        final var children = text instanceof Paragraph p && p.children().stream().anyMatch(child -> !isInline(child)) ?
                p.children() : List.of(text);
        if (!children.isEmpty()) {
            final var paragraph = icons() == null;
            if (paragraph) {
                builder.append("<p>");
            }
            visitInlineContent(children.get(0));
            if (paragraph) {
                builder.append("</p>\n");
            }
            for (int i = 1; i < children.size(); i++) {
                visitElement(children.get(i));
            }
        }
    }

    @Override
    public void visitTable(final Table element) {
        final var previous = unindentedTable;
        final var rawWidth = element.options().get("width");
        final var pcWidth = element.options().getOrDefault("tablepcwidth",
                rawWidth != null && rawWidth.endsWith("%") ? rawWidth.substring(0, rawWidth.length() - 1) : null);
        // A style-bearing table preserves descendant whitespace. Keep ordinary/manual table
        // serialization unchanged, but propagate this scope through nested tables.
        unindentedTable = (previous || (pcWidth != null && !"100".equals(pcWidth)));
        try {
            writeTable(element);
        } finally {
            unindentedTable = previous;
        }
    }

    private void writeTable(final Table element) {
        final var autowidth = element.options().containsKey("autowidth") ||
                sibling.hasOption(element.options(), "autowidth");
        final var frame = "ends".equals(attr("frame", "table-frame", "all", element.options())) ? "ends"
                : "topbot".equals(attr("frame", "table-frame", "all", element.options())) ? "ends"
                : attr("frame", "table-frame", "all", element.options());
        final var rawWidth = element.options().get("width");
        final var pcWidth = element.options().getOrDefault("tablepcwidth",
                rawWidth != null && rawWidth.endsWith("%") ?
                        rawWidth.substring(0, rawWidth.length() - 1) : null);
        final var tableClasses = new StringBuilder("tableblock");
        tableClasses.append(" frame-").append(frame);
        tableClasses.append(" grid-").append(attr("grid", "table-grid", "all", element.options()));
        final var stripes = attr("stripes", "table-stripes", null, element.options());
        if (stripes != null) {
            tableClasses.append(" stripes-").append(stripes);
        }
        if (autowidth && !element.options().containsKey("width")) {
            tableClasses.append(" fit-content");
        } else if (pcWidth == null || "100".equals(pcWidth)) {
            tableClasses.append(" stretch");
        }
        if (element.options().containsKey("float")) {
            tableClasses.append(" float");
        }

        final var tableStyleAttr = pcWidth != null && !"100".equals(pcWidth) ? " style=\"width: " + pcWidth + "%;\"" : "";
        final var classes = tableClasses.toString();

        builder.append(" <table");
        writeCommonAttributes(element.options(), c -> classes + (c == null ? "" : (' ' + c)));
        builder.append(tableStyleAttr);
        builder.append(">\n");

        final var title = element.options().get("title");
        if (title != null) {
            builder.append(unindentedTable ? "<caption class=\"title\">" : "  <caption class=\"title\">");
            final var customCaption = element.options().get("caption");
            if (customCaption != null) {
                builder.append(renderTitle(customCaption));
            } else {
                final var caption = attr("table-caption", "Table");
                if (!caption.isEmpty()) {
                    builder.append(escape(caption)).append(' ').append(state.counters.merge("table-caption", 1, Integer::sum)).append(". ");
                }
            }
            builder.append(renderBlockField(element.options(), title));
            builder.append("</caption>\n");
        }

        if (!element.elements().isEmpty()) { // has row(s)
            final var firstRow = element.elements().get(0);
            final var columns = element.columns();

            builder.append(unindentedTable ? "<colgroup>\n" : "  <colgroup>\n");
            if (autowidth) {
                IntStream.range(0, firstRow.size()).forEach(i -> builder.append(unindentedTable ? "<col>\n" : "   <col>\n"));
            } else if (columns.isEmpty() && !element.options().containsKey("cols")) {
                int columnCount = 0;
                for (final var cell : firstRow) {
                    columnCount = Math.addExact(columnCount, Integer.parseInt(getCellOptions(cell).getOrDefault("colspan", "1")));
                }
                if (columnCount > 0) {
                    final var width = BigDecimal.valueOf(100).divide(BigDecimal.valueOf(columnCount), 4, RoundingMode.HALF_UP);
                    for (int i = 0; i < columnCount; i++) {
                        final var columnWidth = i + 1 == columnCount ?
                                BigDecimal.valueOf(100).subtract(width.multiply(BigDecimal.valueOf(columnCount - 1))) : width;
                        builder.append(unindentedTable ? "<col style=\"width: " : "   <col style=\"width: ").append(columnWidth.stripTrailingZeros().toPlainString()).append("%;\">\n");
                    }
                }
            } else {
                long totalWidth = 0;
                int columnCount = 0;
                boolean autowidthColumn = false;
                for (final var column : columns) {
                    columnCount += column.multiplier();
                    if (column.width() == Table.ColumnSpec.AUTOWIDTH) {
                        autowidthColumn = true;
                    } else {
                        totalWidth += (long) column.width() * column.multiplier();
                    }
                }
                final var fractionalWidths = !TableSource.isMarkdown(element.options()) && element.options().containsKey("cols");
                var remainingWidth = BigDecimal.valueOf(100);
                int columnIndex = 0;
                for (final var column : columns) {
                    for (int i = 0; i < column.multiplier(); i++) {
                        columnIndex++;
                        if (column.width() == Table.ColumnSpec.AUTOWIDTH) {
                            builder.append(unindentedTable ? "<col>\n" : "   <col>\n");
                        } else {
                            // as asciidoctor: next to an autowidth column (~) widths summing to 100 at most are percentages,
                            // else each width is its share of their sum, and widths which are all zero spread the table evenly
                            final var width = fractionalWidths ?
                                    (autowidthColumn && totalWidth <= 100 ? BigDecimal.valueOf(column.width()) :
                                            !autowidthColumn && columnIndex == columnCount ? remainingWidth :
                                                    BigDecimal.valueOf(100L * (totalWidth == 0 ? 1 : column.width()))
                                                            .divide(BigDecimal.valueOf(totalWidth == 0 ? columnCount : totalWidth), 4, RoundingMode.DOWN)) :
                                    BigDecimal.valueOf(autowidthColumn && totalWidth <= 100 ? column.width() :
                                            totalWidth == 0 ? 100 / columnCount : (int) (100L * column.width() / totalWidth));
                            remainingWidth = remainingWidth.subtract(width);
                            builder.append(unindentedTable ? "<col style=\"width: " : "   <col style=\"width: ").append(width.stripTrailingZeros().toPlainString()).append("%;\">\n");
                        }
                    }
                }
            }
            builder.append(unindentedTable ? "</colgroup>\n" : "  </colgroup>\n");

            final var noheader = sibling.hasOption(element.options(), "noheader") ||
                    !sibling.hasOption(element.options(), "header");
            if (!noheader) {
                builder.append(unindentedTable ? "<thead>\n<tr>\n" : "  <thead>\n   <tr>\n");
                final boolean inTableHeaderRow = state.inTableHeaderRow;
                state.inTableHeaderRow = true;
                try {
                    int colIdx = 0;
                    for (final var it : firstRow) {
                        final var column = element.column(colIdx);
                        final var halign = cellHalign(it, column);
                        writeTableCell("th", it, halign, alignmentClasses(halign, cellValign(it, column)), false);
                        colIdx++;
                    }
                } finally {
                    state.inTableHeaderRow = inTableHeaderRow;
                }
                builder.append(unindentedTable ? "</tr>\n</thead>\n" : "   </tr>\n  </thead>\n");
            }

            if (noheader || element.elements().size() > 1) {
                final var startRow = noheader ? 0 : 1;
                builder.append(unindentedTable ? "<tbody>\n" : "  <tbody>\n");
                final var rows = element.elements();
                for (int r = startRow; r < rows.size(); r++) {
                    builder.append(unindentedTable ? "<tr>\n" : "   <tr>\n");
                    final var row = rows.get(r);
                    int colIdx = 0;
                    for (final var col : row) {
                        final var column = element.column(colIdx);
                        final var role = getCellOptions(col).get("role");
                        final var halign = cellHalign(col, column);
                        writeTableCell("header".equals(role) ? "th" : "td", col, halign, alignmentClasses(halign, cellValign(col, column)),
                                column != null && "a".equals(column.style()) || "a".equals(getCellOptions(col).get("table-cell-style")));
                        colIdx++;
                    }
                    builder.append(unindentedTable ? "</tr>\n" : "   </tr>\n");
                }
                builder.append(unindentedTable ? "</tbody>\n" : "  </tbody>\n");
            }
        }

        builder.append(unindentedTable ? "</table>\n" : " </table>\n");
    }

    @Override
    public void visitQuote(final Quote element) {
        writeQuote(element, () -> Visitor.super.visitQuote(element));
    }

    private void writeQuote(final Quote element, final Runnable content) {
        final var opts = element.options();
        final var layout = ParsingOptions.layout(opts);
        final var isVerseblock = layout == null ? "verseblock".equals(opts.get("role")) || "verse".equals(opts.get("")) :
                layout == ParsingOptions.Layout.VERSE;
        final var documentQuote = documentRendering;

        builder.append(" <div");
        writeCommonAttributes(opts, layout == null ? null : c -> c == null ?
                (layout == ParsingOptions.Layout.VERSE ? "verseblock" : "quoteblock") :
                layout == ParsingOptions.Layout.VERSE && !"verseblock".equals(c) && !c.startsWith("verseblock ") ? "verseblock " + c : c);
        builder.append(">\n");

        writeBlockTitle(opts);

        final var attribution = opts.get("attribution");
        final var citetitle = opts.get("citetitle");
        if (isVerseblock) {
            builder.append("  <pre class=\"content\">");
            final var nowrap = state.nowrap;
            state.nowrap = true;
            try {
                content.run();
            } finally {
                state.nowrap = nowrap;
            }
            builder.append("</pre>\n");
        } else {
            builder.append(documentQuote ? "<blockquote>\n" : "  <blockquote>\n");
            content.run();
            if (builder.charAt(builder.length() - 1) != '\n') {
                builder.append('\n');
            }
            builder.append("</blockquote>\n");
        }

        if (attribution != null) {
            builder.append("<div class=\"attribution\">\n");
            builder.append("&#8212; ").append(escape(attribution));
            if (citetitle != null) {
                builder.append("<br").append(voidSlash()).append(">\n").append("<cite>").append(escape(citetitle)).append("</cite>");
            }
            builder.append("\n</div>\n");
        }

        builder.append((documentQuote ? "</div>\n" : " </div>\n"));
    }

    @Override
    public void visitAnchor(final Anchor element) {
        final var reference = sibling.shorthandCrossReference((element.value() == null ? "" : element.value()).strip(), state.asciidocExtensions());
        final var target = crossReferenceTarget(reference);
        final var label = element.label();
        final var text = label == null || label.isBlank() ? crossReferenceText(reference, target) : label;
        visitLink(new Link(target, new Text(List.of(), text, Map.of()), Map.of()));
    }

    @Override
    public void visitPassthroughBlock(final PassthroughBlock element) {
        switch (element.options().getOrDefault("", "")) {
            case "stem", "latexmath", "asciimath" -> visitStem(new Macro("stem", element.value(), element.options(), false));
            default -> {
                final var program = NormalSubstitutionProgram.from(element.options());
                if (program != null) {
                    writeRetainedEvents(program, executeRetained(program,
                            "drop-line".equals(program.attribute("attribute-missing", key -> context().attribute(key)))));
                } else {
                    builder.append("\n").append(element.value()).append("\n");
                }
            }
        }
    }

    @Override
    public void visitOpenBlock(final OpenBlock element) {
        final var level = sibling.admonitionLevel(sibling.styleName(element.options()));
        if (level != null) {
            visitAsAdmonition(level, element);
            return;
        }
        state.stackChain(element.children(), () -> {
            boolean collapsibleHandled = false;
            boolean innerContent = false;
            if (element.options().get("abstract") != null) {
                builder.append(" <div");
                writeCommonAttributes(element.options(), c -> "quoteblock abstract" + (c == null ? "" : (' ' + c)));
                builder.append(">\n");
            } else if ("sidebar".equals(element.options().get(""))) {
                builder.append(" <div");
                writeCommonAttributes(element.options(), c -> "sidebarblock" + (c == null ? "" : (' ' + c)));
                builder.append(">\n");
                innerContent = true;
            } else if ("example".equals(element.options().get(""))) {
                final var collapsible = sibling.hasOption(element.options(), "collapsible");
                if (collapsible) {
                    writeCollapsibleExample(element.options(), () -> Visitor.super.visitOpenBlock(element));
                    collapsibleHandled = true;
                } else {
                    builder.append(" <div");
                    writeCommonAttributes(element.options(), c -> "exampleblock" + (c == null ? "" : (' ' + c)));
                    builder.append(">\n");
                    innerContent = true;
                }
            } else if ("listing".equals(element.options().get(""))) {
                builder.append(" <div");
                writeCommonAttributes(element.options(), c -> "listingblock" + (c == null ? "" : (' ' + c)));
                builder.append(">\n");
                innerContent = true;
            } else {
                builder.append(" <div");
                writeCommonAttributes(element.options(), c -> "openblock" + (c == null ? "" : (' ' + c)));
                builder.append(">\n");
                innerContent = true;
            }
            if (!collapsibleHandled) {
                final boolean sidebarTitle = "sidebar".equals(element.options().get(""));
                if (!sidebarTitle) {
                    writeBlockTitle(element.options(), "example".equals(element.options().get("")) ?
                            blockTitleCaption(element.options(), "example-caption", "Example") : "");
                }
                builder.append("  <div");
                if (innerContent) {
                    builder.append(" class=\"content\""); // roles and ids belong to the outer block, not its content
                }
                builder.append(">\n");
                if (sidebarTitle) {
                    writeBlockTitle(element.options());
                }
                Visitor.super.visitOpenBlock(element);
                builder.append("  </div>\n");
                builder.append(" </div>\n");
            }
        });
    }

    @Override
    public void visitAttribute(final Attribute element) {
        final var name = element.attribute();
        if (name.startsWith("counter:") || name.startsWith("counter2:")) {
            final boolean silent = name.startsWith("counter2:");
            final var target = name.substring(silent ? "counter2:".length() : "counter:".length());
            final int colon = target.indexOf(':');
            final var counterName = (colon > 0 ? target.substring(0, colon) : target).strip();
            final var value = nextCounter(counterName, colon > 0 ? target.substring(colon + 1).strip() : null);
            if (!silent) {
                builder.append(value);
                if (headingCapture != null) {
                    headingCapture.add(new Text(List.of(), value, Map.of()));
                }
            }
            return;
        }
        final var counter = state.inlineCounterNames.contains(name) ? counterValue(name) : null;
        final var attribute = counter == null ? context().attribute(name) : counter;
        if (attribute == null) { // an unresolvable reference is kept literal, as asciidoctor does
            builder.append('{').append(name).append('}');
            if (headingCapture != null) {
                headingCapture.add(new Text(List.of(), '{' + name + '}', Map.of()));
            }
            return;
        }
        element.evaluator().apply(attribute).forEach(this::visitElement);
    }

    private String counterValue(final String name) {
        final var integer = state.counters.get(name);
        return integer == null ? state.extendedCounters.get(name) : integer.toString();
    }

    private String nextCounter(final String name, final String seed) {
        final var stored = counterValue(name);
        final var current = stored == null ? context().attribute(name) : stored;
        final String next;
        if (current == null || current.isEmpty()) {
            next = seed == null ? "1" : seed;
        } else {
            final var integer = counterInteger(current);
            next = integer == null ? counterSuccessor(current) : integer.add(BigInteger.ONE).toString();
        }
        final var integer = counterInteger(next);
        if (integer != null && integer.bitLength() < Integer.SIZE) {
            state.counters.put(name, integer.intValue());
            state.extendedCounters.remove(name);
        } else {
            state.counters.remove(name);
            state.extendedCounters.put(name, next);
        }
        state.inlineCounterNames.add(name);
        return next;
    }

    private BigInteger counterInteger(final String value) {
        try {
            final var integer = new BigInteger(value);
            return integer.toString().equals(value) ? integer : null;
        } catch (final NumberFormatException invalid) {
            return null;
        }
    }

    // Ruby String#succ carries through alphanumeric runs, including punctuation-separated runs of the same kind.
    private String counterSuccessor(final String value) {
        final var next = new StringBuilder(value);
        int insertion = -1;
        char carry = 0;
        boolean digit = false;
        boolean separated = false;
        for (int i = next.length() - 1; i >= 0; i--) {
            final char c = next.charAt(i);
            final boolean isDigit = c >= '0' && c <= '9';
            final boolean lower = c >= 'a' && c <= 'z';
            final boolean upper = c >= 'A' && c <= 'Z';
            if (!isDigit && !lower && !upper) {
                separated = insertion >= 0;
                continue;
            }
            if (separated && digit != isDigit) {
                break;
            }
            insertion = i;
            digit = isDigit;
            separated = false;
            if (c != '9' && c != 'z' && c != 'Z') {
                next.setCharAt(i, (char) (c + 1));
                return next.toString();
            }
            next.setCharAt(i, isDigit ? '0' : lower ? 'a' : 'A');
            carry = isDigit ? '1' : lower ? 'a' : 'A';
        }
        if (insertion >= 0) {
            return next.insert(insertion, carry).toString();
        }
        final int last = value.offsetByCodePoints(value.length(), -1);
        return value.substring(0, last) + new String(Character.toChars(value.codePointAt(last) + 1));
    }

    @Override
    public void visitListing(final Listing element) {
        switch (element.options().getOrDefault("", "")) {
            case "a2s" -> {
                if (configuration.isDataUriForAscii2Svg()) {
                    visitImage(new Macro(
                            "image",
                            new DataUri(() -> new ByteArrayInputStream(YupiikA2s.svg(element.value(), element.options()).getBytes(UTF_8)), "image/svg+xml").base64(),
                            element.options(), false));
                } else {
                    final var clazz = element.options().get("role");
                    if (clazz != null) {
                        builder.append(" <div class=\"").append(clazz.replace('.', ' ').strip()).append("\">\n");
                    }
                    visitPassthroughBlock(new PassthroughBlock(YupiikA2s.svg(element.value(), element.options()), Map.of()));
                    if (clazz != null) {
                        builder.append(" </div>\n");
                    }
                }
            }
            case "mermaid" -> visitMermaid(element);
            default -> {
                final Map<String, String> options;
                final var style = element.options().get("");
                if (!"source".equals(style) && !"listing".equals(style) && !"literal".equals(style)) {
                    // The model's Listing represents literal content. Preserve that distinction
                    // when delegating to the Code converter, without changing the caller's options.
                    options = new HashMap<>(element.options());
                    options.put("", "literal");
                } else {
                    options = element.options();
                }
                visitCode(new Code(element.value(), NormalSubstitutionProgram.project(options, element.options()), false, List.of()));
            }
        }
    }

    @Override
    public String result() {
        release();
        return builder.toString();
    }

    @Override
    public void visitMacro(final Macro element) {
        if (visitRetainedScope(element, element.options())) {
            return;
        }
        if ("indexterm".equals(element.name()) || "indexterm2".equals(element.name())) {
            if ("indexterm2".equals(element.name())) {
                builder.append(escape(sibling.content(element)));
            }
            return;
        }
        if ("counter".equals(element.name())) {
            final var counterName = element.label();
            final var value = element.options().getOrDefault("", "1");
            state.counters.put(counterName, Integer.parseInt(value));
            state.extendedCounters.remove(counterName);
            return;
        }
        if ("toc".equals(element.name())) {
            if ("macro".equals(sibling.tocPlacement(context()))) {
                tocMacroLevels = element.options().get("levels");
                try {
                    visitToc(state.document().body());
                } finally {
                    tocMacroLevels = null;
                }
            } else {
                builder.append("<!-- toc disabled -->\n");
            }
            return;
        }
        final Consumer<Macro> rendering = switch (element.name()) {
            case "kbd" -> this::visitKbd;
            case "btn" -> this::visitBtn;
            case "menu" -> this::visitMenu;
            case "stem", "latexmath", "asciimath" -> this::visitStem;
            case "pass" -> this::visitPassthroughInline;
            case "icon" -> this::visitIcon;
            case "image" -> this::visitImage;
            case "audio" -> this::visitAudio;
            case "video" -> this::visitVideo;
            case "xref" -> this::visitXref;
            case "footnote", "footnoteref", "doublefootnote" -> this::visitFootnote;
            case "link" -> this::visitLinkMacro;
            case "ifdef", "ifndef", "ifeval", "endif", "include" -> this::visitPreprocessorDirective;
            default -> null;
        };
        if (rendering == null) { // no block wrapper either: asciidoctor writes an unregistered macro as text in both forms
            onMissingMacro(element);
            return;
        }
        if (!element.inline()) {
            final var opts = element.options();
            builder.append(" <div");
            writeCommonAttributes(opts, c -> {
                final var base = element.name() + "block";
                final var f = opts.get("float");
                final var a = opts.get("align");
                final var extra = (f != null ? " " + f : "") + (a != null ? " text-" + a : "");
                return base + extra + (c != null ? " " + c : "");
            });
            builder.append(">\n");
            if (!"image".equals(element.name())) {
                writeBlockTitle(opts);
            }
            builder.append(" <div class=\"content\">\n");
        }
        rendering.accept(element);
        if (!element.inline()) {
            builder.append(" </div>\n");
            if ("image".equals(element.name())) {
                writeNativeImageCaption(element);
            }
            builder.append(" </div>\n");
        }
    }

    /**
     * A preprocessor directive the parser did not consume, such as an {@code endif::[]} line right after a list item:
     * asciidoctor removes the line before it parses the document, so the directive has no output. The empty block
     * written around it is what the previous versions wrote.
     */
    protected void visitPreprocessorDirective(final Macro element) {
        // no output, see the javadoc
    }

    /**
     * Renders a {@code link:} macro as a link, its text parsed again when it holds an image macro.
     */
    protected void visitLinkMacro(final Macro element) {
        final var label = element.options().getOrDefault("", element.label());
        final var lexical = ParsingOptions.lexical(element.options());
        if (lexical != null) {
            final var children = lexical.parseNormal(label, passthroughGrammarAttributes());
            final Element parsed = children.size() == 1 ? children.get(0) : new Paragraph(children, Map.of());
            visitLink(new Link(element.label(), parsed, element.options()));
            return;
        }
        if (label.contains("image:")) { // FIXME: ...we don't want options to be parsed but this looks required
            try {
                final var body = subParser.parseBody(new Reader(List.of(label)), subResolver);
                if (body.children().size() == 1 && body.children().get(0) instanceof Text t && t.style().isEmpty()) {
                    visitLink(new Link(element.label(), new Text(List.of(), t.value(), Map.of()), element.options()));
                } else {
                    final var html = render(body).result();
                    visitLink(new Link(element.label(), new Text(List.of(), html, Map.of()), Stream.concat(element.options().entrySet().stream(), Stream.of(entry("unsafeHtml", "true")))
                            .collect(toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> b))));
                }
            } catch (final RuntimeException re) {
                visitLink(new Link(element.label(), new Text(List.of(), label, Map.of()), element.options()));
            }
        } else {
            visitLink(new Link(element.label(), new Text(List.of(), label, Map.of()), element.options()));
        }
    }

    protected void visitMermaid(final Listing element) {
        builder
                .append("  <pre class=\"mermaid\">\n")
                .append(element.value().strip())
                .append('\n')
                .append("  </pre>\n");
        usesMermaid = true;
    }

    protected void afterBodyStart() {
        builder.append(attr("renderer-afterBodyStart", ""));
    }

    protected void beforeBodyEnd() {
        if (usesMermaid && !Boolean.parseBoolean(attr("mermaid-skipCdn", "false"))) {
            builder.append("<script type=\"module\">import mermaid from 'https://cdn.jsdelivr.net/npm/mermaid@11/dist/mermaid.esm.min.mjs';</script>");
        }
        builder.append(attr("renderer-beforeBodyEnd", ""));
    }

    protected void beforeHeadEnd() {
        builder.append(attr("renderer-beforeHeadEnd", ""));
    }

    protected void visitToc(final Body body) {
        final int toclevels = sibling.tocLevels(tocMacroLevels, context());
        if (toclevels < 1) {
            return;
        }

        final var toc = new TocVisitor(new TocVisitor.Configuration()
                .setState(state)
                .setToclevels(toclevels)
                .setCurrentLevel(1)
                .setSectionNumbers(sectionNumbers())
                .setTitleRenderer(this::renderTocTitle)
                .setFontHandler(fontHandler()));
        toc.visitBody(body);
        final var entries = toc.result();
        if (entries.isEmpty()) {
            return;
        }
        builder.append(" <div id=\"toc\" class=\"").append(attr("toc-class", "toc-class", "toc", state.document().header().attributes())).append("\">\n");
        final var tocTitle = attr("toc-title", "toc-title", "Table of Contents", state.document().header().attributes());
        if (tocTitle != null && !tocTitle.isBlank()) {
            builder.append("  <div id=\"toctitle\"").append("macro".equals(sibling.tocPlacement(context())) ? " class=\"title\"" : "").append('>').append(tocTitle).append("</div>\n");
        }
        builder.append(entries);
        builder.append(" </div>\n");
    }

    private String sectionNumber(final Section section) {
        sectionNumbers();
        return sectionNumberPrefixes.getOrDefault(section, "");
    }

    private Map<String, String> sectionNumbers() {
        if (sectionNumbers != null) {
            return sectionNumbers;
        }
        sectionNumbers = new HashMap<>();

        final var counters = new int[7];
        for (final var section : numberingSections) {
            final var snapshot = ParsingOptions.sectionNumbering(section.options());
            final boolean enabled = snapshot == null ? context().attribute("sectnums") != null : snapshot.enabled();
            final int level = section.level() - 1;
            if (!enabled || level < 1 || level >= counters.length || "unnumbered".equals(section.options().get(""))) {
                continue;
            }
            counters[level]++;
            for (int child = level + 1; child < counters.length; child++) {
                counters[child] = 0;
            }
            // Ruby captures body depth at the heading, but TOC depth at the header.
            final int tocLevels = AttributeEnvironment.isExplicitlyUnset(state.document().header().attributes(), "sectnumlevels") ?
                    3 : Integer.parseInt(attr("sectnumlevels", "3"));
            final int levels = snapshot == null ? tocLevels : snapshot.levels();
            final var number = new StringBuilder();
            for (int parent = 1; parent <= level; parent++) {
                if (!number.isEmpty()) {
                    number.append('.');
                }
                number.append(counters[parent]);
            }
            final var prefix = number.append(". ").toString();
            if (level <= levels) {
                sectionNumberPrefixes.put(section, prefix);
            }
            final var id = state.sectionId(section.options(), section.title());
            if (id != null && level <= tocLevels) {
                sectionNumbers.put(id, prefix);
            }
        }
        return sectionNumbers;
    }

    /**
     * @return where a cross reference points: {@code #id} in the same page; else the rendered document,
     * {@code relfileprefix} + document + {@code relfilesuffix}, the suffix defaulting to {@code outfilesuffix} then to
     * {@code .html}, or any other file as it is, followed by {@code #} and the fragment when there is one.
     */
    protected String crossReferenceTarget(final VisitorSibling.CrossReference reference) {
        if (reference.id() != null) {
            return "#" + state.referenceId(reference.id());
        }
        final var path = reference.document() != null ?
                sibling.documentPath(reference.document(), context(), ".html") :
                sibling.relativeFile(reference.file(), context());
        return reference.fragment().isEmpty() ? path : path + '#' + reference.fragment();
    }

    protected void visitXref(final Macro element) {
        final var reference = xrefReference(element);
        final var target = crossReferenceTarget(reference);
        final var label = element.options().get("");
        final boolean block = isBlockLink();
        builder.append(block ? " <a href=\"" : "<a href=\"").append(target).append('"');
        writeLinkAttributes(element.options(), false);
        builder.append('>');
        final var field = ParsingOptions.inlineField(element.options());
        if (field != null) {
            final boolean nowrap = state.nowrap;
            state.nowrap = true;
            try {
                if (field.events() != null) {
                    writeRetainedEvents(field.program(), field.events());
                } else if (field.label() instanceof Paragraph paragraph) {
                    paragraph.children().forEach(this::visitElement);
                } else {
                    visitElement(field.label());
                }
            } finally {
                state.nowrap = nowrap;
            }
        } else {
            builder.append(label != null ? parseLabel(label) : escape(crossReferenceText(reference, target)));
        }
        builder.append(block ? "</a>\n" : "</a>");
    }

    private VisitorSibling.CrossReference xrefReference(final Macro macro) {
        final var name = (macro.label() == null ? "" : macro.label()).strip();
        return ParsingOptions.anchorSyntax(macro.options()) == ParsingOptions.AnchorSyntax.SHORTHAND_REFERENCE ?
                sibling.shorthandCrossReference(name, state.asciidocExtensions()) : sibling.crossReference(name, state.asciidocExtensions());
    }

    /**
     * @return true for a link or a cross reference that is a block of its own, a paragraph holding nothing else: it
     * keeps the space and the line end that set it apart from the blocks around it. Inside a paragraph, an item of
     * a list or of a description list, a title or a label, the texts next to the link already hold the blanks of the
     * source, so nothing is added.
     */
    protected boolean isBlockLink() {
        if (state.nowrap) {
            return false;
        }
        final int parent = state.lastElement.size() - 2;
        if (parent < 0) {
            return true;
        }
        final var type = state.lastElement.get(parent).type();
        return type != PARAGRAPH && type != DESCRIPTION_LIST && !isList(type);
    }

    /**
     * @return what a cross reference without a text of its own shows, as asciidoctor writes it: in the same page, the
     * reference text of the target, else its id between square brackets; for another page or file, the target without
     * its fragment.
     */
    protected String crossReferenceText(final VisitorSibling.CrossReference reference, final String target) {
        if (reference.id() != null) {
            final var referenceText = state.referenceText(reference.id());
            return referenceText != null ? referenceText : '[' + reference.id() + ']';
        }
        return reference.fragment().isEmpty() ? target : target.substring(0, target.length() - reference.fragment().length() - 1);
    }

    // FIXME: should it be done in Parser? but macro label isn't supposed to be interpreted in parser....
    private String parseLabel(final String label) {
        try {
            final var body = subParser.parseBody(new Reader(List.of(label)), subResolver);
            if (body.children().size() == 1 && body.children().get(0) instanceof Text t && t.style().isEmpty()) {
                return label;
            }
            return render(body).result();
        } catch (final RuntimeException re) {
            return label;
        }
    }

    /**
     * @return a renderer for a part of the document (a title, a cell) reading it as this one does: same configuration,
     * same sibling, and the icon font picked for the document, which the part alone could not know.
     */
    protected AsciidoctorLikeHtmlRenderer nested() {
        final var nested = new AsciidoctorLikeHtmlRenderer(configuration, sibling, this);
        nested.state.visit(state.document()); // read header modes and references without parsing the document again
        nested.headings = headings;
        nested.nestedRenderer = true;
        nested.fontHandler = fontHandler();
        nested.state.sawPreamble = true;
        return nested;
    }

    private AsciidoctorLikeHtmlRenderer render(final Body body) {
        final var nested = nested();
        nested.state.nowrap = true; // the content of a label or of a pass macro is inline
        (body.children().size() == 1 && body.children().get(0) instanceof Paragraph p ?
                p.children() :
                body.children()).forEach(nested::visitElement);
        return nested;
    }

    // todo: enhance
    protected void visitImage(final Macro element) {
        if (dataUri && !element.label().startsWith("data:") && !element.options().containsKey("skip-data-uri") &&
                ((!isHttpImageTarget(element.label()) &&
                        !isHttpImageTarget(sibling.imageTarget(element, context()))) || allowsUriRead(element))) {
            visitImage(new Macro(
                    element.name(), resolver.apply(element.label()).base64(),
                    !element.options().containsKey("") ?
                            Stream.of(element.options(), Map.of("", element.label()))
                                    .filter(Objects::nonNull)
                                    .map(Map::entrySet)
                                    .flatMap(Collection::stream)
                                    .collect(toMap(Map.Entry::getKey, Map.Entry::getValue)) :
                            element.options(),
                    element.inline()));
            return;
        }

        final var resolvedSrc = element.label().startsWith("data:") ? element.label() : sibling.imageTarget(element, context());

        if (!this.state.visitingWrapperLink) {
            String linkValue = element.options().get("link");
            if (linkValue != null) {
                this.state.visitingWrapperLink = true;
                Macro image = new Macro(element.name(), element.label(), element.options(), true);
                // The native option list belongs to the image, not its synthetic
                // wrapper link. Its positional channel is alt text, not link text.
                final var linkOptions = new HashMap<>(element.options());
                linkOptions.remove("title");
                Link link = new Link(linkValue, image, ParsingOptions.retainOptionList(
                        ParsingOptions.project(linkOptions, element.options()), null));
                this.visitLink(link);
                this.state.visitingWrapperLink = false;

                // Do not render the image yet : it will be rendered as part of the link element
                return;
            }

        }

        final boolean addSpan = element.inline() && !state.visitingWrapperLink;
        // A retained single-image block paragraph owns both metadata and whitespace.
        // Leave the historical mixed/manual macro serializer outside this bounded envelope.
        final boolean inlineContent = state.nowrap && element.inline() &&
                state.lastElement.stream().anyMatch(parent -> parent instanceof Paragraph paragraph &&
                        !paragraph.options().isEmpty() && paragraph.children().size() == 1 && paragraph.children().get(0) == element);
        if (addSpan) {
            final var opts = element.options();
            final var f = opts.get("float");
            final var r = opts.get("role");
            final var spanClass = "image" + (r != null ? (f != null ? " " + f + " " + r : " " + r) : "") + (f != null && r == null ? " " + f : "");
            builder.append(inlineContent ? "<span class=\"" : " <span class=\"").append(spanClass).append("\">");
        }

        builder.append(addSpan || inlineContent ? "" : " ").append("<img src=\"")
                .append(resolvedSrc)
                .append("\" alt=\"").append(nativeImageAlt(element))
                .append('"');
        if (element.options().containsKey("width")) {
            builder.append(" width=\"").append(element.options().get("width")).append('"');
        }
        if (element.options().containsKey("height")) {
            builder.append(" height=\"").append(element.options().get("height")).append('"');
        }
        if (element.inline() && state.lastElement.stream().noneMatch(parent ->
                parent instanceof Macro macro && "image".equals(macro.name()) && !macro.inline()) &&
                ParsingOptions.optionList(element.options()) != null &&
                ParsingOptions.optionList(element.options()).channels().containsKey("title") && element.options().containsKey("title")) {
            builder.append(" title=\"").append(optionValue(element.options(), "title")).append('"');
        }
        builder.append(voidSlash()).append(">");

        if (addSpan) {
            builder.append("</span>");
        }
        if (!inlineContent) {
            builder.append('\n');
        }

        if (state.visitingWrapperLink && !inlineContent) {
            builder.append(" ");
        }
    }

    private static boolean isHttpImageTarget(final String target) {
        return target.startsWith("http://") || target.startsWith("https://");
    }

    private boolean allowsUriRead(final Macro element) {
        if (ParsingOptions.isExplicitlyUnset(element.options(), "allow-uri-read")) {
            return false;
        }
        final var document = state.document();
        final var header = document == null ? null : document.header();
        if (header != null && header.attributes() != null &&
                AttributeEnvironment.isExplicitlyUnset(header.attributes(), "allow-uri-read")) {
            return false;
        }
        return context().attribute("allow-uri-read") != null;
    }

    protected void visitAudio(final Macro element) {
        if (element.inline()) {
            builder.append(" <div");
            writeCommonAttributes(element.options(), c -> "audioblock" + (c == null ? "" : (' ' + c)));
            builder.append(">\n");
            writeBlockTitle(element.options());
        }
        final var audioOpts = element.options();
        builder.append("  <audio src=\"").append(element.label()).append("\"")
                .append(audioOpts.get("autoplay") != null ? booleanAttr("autoplay") : "")
                .append(audioOpts.get("nocontrols") != null ? "" : booleanAttr("controls"))
                .append(audioOpts.get("loop") != null ? booleanAttr("loop") : "")
                .append(audioOpts.get("muted") != null ? booleanAttr("muted") : "")
                .append(audioOpts.containsKey("preload") ? " preload=\"" + audioOpts.get("preload") + '"' : "")
                .append(">\n");
        builder.append("  Your browser does not support the audio tag.\n");
        builder.append("  </audio>\n");
        if (element.inline()) {
            builder.append(" </div>\n");
        }
    }

    protected void visitVideo(final Macro element) {
        final var options = element.options();
        final var poster = options.getOrDefault("", options.get("poster"));
        final var widthAttr = options.containsKey("width") ? " width=\"" + options.get("width") + '"' : "";
        final var heightAttr = options.containsKey("height") ? " height=\"" + options.get("height") + '"' : "";
        final var docAttrs = state.document().header().attributes();
        final var assetScheme = attr("asset-uri-scheme", "asset-uri-scheme", "https", docAttrs);
        final var assetSchemePrefix = assetScheme.isEmpty() ? "//" : assetScheme + "://";
        if (element.inline()) {
            builder.append(" <div");
            writeCommonAttributes(options, c -> "videoblock" + (c == null ? "" : (' ' + c)));
            builder.append(">\n");
            writeBlockTitle(options);
        }
        if ("youtube".equals(poster) || "vimeo".equals(poster)) {
            final var autoplayParam = options.containsKey("autoplay") ? "&amp;autoplay=1" : "";
            if ("vimeo".equals(poster)) {
                final var videoId = element.label();
                final var startAnchor = options.containsKey("start") ? "#at=" + options.get("start") : "";
                final var loopParam = options.containsKey("loop") ? "&amp;loop=1" : "";
                final var mutedParam = options.containsKey("muted") ? "&amp;muted=1" : "";
                final var hashParam = options.containsKey("hash") ? "&amp;h=" + options.get("hash") : "";
                builder.append("  <iframe").append(widthAttr).append(heightAttr)
                        .append(" src=\"").append(assetSchemePrefix).append("player.vimeo.com/video/").append(videoId)
                        .append(autoplayParam).append(loopParam).append(mutedParam).append(hashParam).append(startAnchor)
                        .append("\" frameborder=\"0\"")
                        .append(options.containsKey("nofullscreen") ? "" : booleanAttr("allowfullscreen"))
                        .append(">\n  </iframe>\n");
            } else { // youtube
                final var relParamVal = options.containsKey("related") ? 1 : 0;
                final var startParam = options.containsKey("start") ? "&amp;start=" + options.get("start") : "";
                final var endParam = options.containsKey("end") ? "&amp;end=" + options.get("end") : "";
                final var loopParam = options.containsKey("loop") ? "&amp;loop=1" : "";
                final var muteParam = options.containsKey("muted") ? "&amp;mute=1" : "";
                final var controlsParam = options.containsKey("nocontrols") ? "&amp;controls=0" : "";
                final var fsParam = options.containsKey("nofullscreen") ? "&amp;fs=0" : "";
                final var fsAttribute = options.containsKey("nofullscreen") ? "" : booleanAttr("allowfullscreen");
                final var modestParam = options.containsKey("modest") ? "&amp;modestbranding=1" : "";
                final var themeParam = options.containsKey("theme") ? "&amp;theme=" + options.get("theme") : "";
                final var hlParam = options.containsKey("lang") ? "&amp;hl=" + options.get("lang") : "";
                final var videoId = element.label();
                final var playlistParam = options.containsKey("list") ? "&amp;list=" + options.get("list") : "";
                builder.append("  <iframe").append(widthAttr).append(heightAttr)
                        .append(" src=\"").append(assetSchemePrefix).append("www.youtube.com/embed/").append(videoId)
                        .append("?rel=").append(relParamVal)
                        .append(startParam).append(endParam)
                        .append(autoplayParam).append(loopParam).append(muteParam)
                        .append(controlsParam).append(playlistParam).append(fsParam)
                        .append(modestParam).append(themeParam).append(hlParam)
                        .append("\" frameborder=\"0\"").append(fsAttribute)
                        .append(">\n  </iframe>\n");
            }
        } else {
            final var startT = options.get("start");
            final var endT = options.get("end");
            final var timeAnchor = (startT != null || endT != null) ? "#t=" + (startT != null ? startT : "") + (endT != null ? "," + endT : "") : "";
            final var posterAttr = poster != null && !poster.isBlank() ? " poster=\"" + poster + '"' : "";
            final var preloadAttr = options.containsKey("preload") ? " preload=\"" + options.get("preload") + '"' : "";
            builder.append("  <video src=\"").append(element.label()).append(timeAnchor).append("\"")
                    .append(widthAttr).append(heightAttr)
                    .append(posterAttr)
                    .append(preloadAttr)
                    .append(options.get("autoplay") != null ? booleanAttr("autoplay") : "")
                    .append(options.get("muted") != null ? booleanAttr("muted") : "")
                    .append(options.get("nocontrols") != null ? "" : booleanAttr("controls"))
                    .append(options.get("loop") != null ? booleanAttr("loop") : "")
                    .append(">\n");
            builder.append("  Your browser does not support the video tag.\n");
            builder.append("  </video>\n");
        }
        if (element.inline()) {
            builder.append(" </div>\n");
        }
    }

    // Output policy only: the source projection still retains the comment prefix for other consumers.
    private String withoutCalloutCommentShell(final String line) {
        int end = line.length();
        while (end > 0 && (line.charAt(end - 1) == ' ' || line.charAt(end - 1) == '\t')) {
            end--;
        }
        final int shellStart;
        if (end > 0 && line.charAt(end - 1) == '#') {
            shellStart = end - 1;
        } else if (end > 1 && line.charAt(end - 1) == '/' && line.charAt(end - 2) == '/') {
            shellStart = end - 2;
        } else {
            return line;
        }
        end = shellStart;
        while (end > 0 && (line.charAt(end - 1) == ' ' || line.charAt(end - 1) == '\t')) {
            end--;
        }
        return line.substring(0, end);
    }

    protected void visitPassthroughInline(final Macro element) {
        if (visitRetainedScope(element, element.options())) {
            return;
        }
        final var plan = InlineSubstitutionPlan.resolve(element.options().get(Parser.PASS_SUBS_OPTION), message -> { });
        final var lexical = ParsingOptions.lexical(element.options(), inlineLeafParser);
        builder.append(plan.executeWithOrigins(element.label(), lexical.scanner(), (family, source) -> {
            if (family != Family.QUOTES && family != Family.MACROS) {
                return InlineSource.literal(applyPassthroughFamily(family, source.text(), PassthroughPolicy.LITERAL, element.options()));
            }
            final var ranges = new ArrayList<InlineSource.OpaqueRange>();
            final int start = builder.length();
            final var html = capturePassthrough(() -> lexical.parse(source, family,
                    PassAttributeContext.grammarAttributes(element.options(), passthroughGrammarAttributes()))
                    .forEach(leaf -> writePassthroughLeaf(leaf, ranges, start)));
            return new InlineSource(html, ranges);
        }, source -> substitutePassthroughAttributes(source, lexical.scanner(), element.options())));
    }

    private String applyPassthroughFamily(final Family family, final String source, final PassthroughPolicy passthroughs,
                                          final Map<String, String> options) {
        return switch (family) {
            case SPECIAL_CHARACTERS -> passSpecialCharacters(source);
            case ATTRIBUTES -> substitutePassthroughAttributes(source, options);
            case REPLACEMENTS -> InlineReplacements.applyPassthrough(source);
            case QUOTES, MACROS -> capturePassthrough(() -> ParsingOptions.lexical(options, inlineLeafParser).parse(source, family,
                    PassAttributeContext.grammarAttributes(options, passthroughGrammarAttributes()), passthroughs).forEach(this::writePassthroughLeaf));
            case POST_REPLACEMENTS -> source.replace(" +\n", "<br>\n");
        };
    }

    private String substitutePassthroughAttributes(final String source, final Map<String, String> options) {
        return substitutePassthroughAttributes(InlineSource.literal(source), passthroughScanner, options).text();
    }

    private InlineSource substitutePassthroughAttributes(final InlineSource source, final TextScanner scanner,
                                                          final Map<String, String> options) {
        final boolean dropLine = "drop-line".equals(PassAttributeContext.resolve("attribute-missing", options,
                key -> context().attribute(key)));
        return SelectiveAttributes.apply(source, scanner, name -> {
            if (name.startsWith("counter:") || name.startsWith("counter2:") || state.inlineCounterNames.contains(name)) {
                return capturePassthrough(() -> visitAttribute(new Attribute(name,
                        value -> List.of(new Macro("pass", value, Map.of(), true)))));
            }
            return PassAttributeContext.resolve(name, options, key -> {
                final var value = context().attribute(key);
                return value != null && state.document() != null && state.document().header().attributes().containsKey(key) ?
                        passSpecialCharacters(value) : value;
            });
        }, dropLine);
    }

    private Map<String, String> passthroughGrammarAttributes() {
        final var attributes = new HashMap<>(configuration.getAttributes());
        for (final var name : List.of("unstyled-hash-format", "imagesdir", "blank-target-macros", "inline-macro-raw-content")) {
            final var value = context().attribute(name);
            if (value != null) {
                attributes.put(name, value);
            }
        }
        return attributes;
    }

    private boolean visitRetainedScope(final Element element, final Map<String, String> options) {
        final var program = NormalSubstitutionProgram.from(options);
        if (program == null) {
            return false;
        }
        final boolean dropLine = "drop-line".equals(program.attribute("attribute-missing", key -> context().attribute(key)));
        if (!program.requiresExecution(dropLine)) {
            return false;
        }
        if (program.verbatim()) {
            return false;
        }
        if (element instanceof Code code && code.inline() && !program.requiresStageExecution(dropLine)) {
            writeRetainedInline(program, dropLine);
            return true;
        }
        if (element instanceof Text text) {
            writeText(text, () -> writeRetainedCellInline(program, dropLine, options));
            return true;
        }
        final boolean wrap = !state.nowrap && !Boolean.parseBoolean(program.blockOptions().getOrDefault("nowrap", "false"));
        handlePreamble(wrap, element, () -> {
            if (wrap && visitNavigationParagraph(List.of(), program.blockOptions(), () -> writeRetainedCellInline(program, dropLine, options))) {
                return;
            }
            if (wrap) {
                builder.append(" <div");
                writeCommonAttributes(program.blockOptions(), role -> "paragraph" + (role == null ? "" : ' ' + role));
                builder.append(">\n");
                writeBlockTitle(program.blockOptions());
                builder.append(" <p>");
            }
            writeRetainedCellInline(program, dropLine, options);
            if (wrap) {
                builder.append("</p>\n </div>\n");
            }
        });
        return true;
    }

    private void writeRetainedCellInline(final NormalSubstitutionProgram program, final boolean dropLine,
                                         final Map<String, String> options) {
        final var style = ParsingOptions.cellStyle(options);
        final var tag = style == null ? null : switch (style) {
            case EMPHASIS -> "em";
            case STRONG -> "strong";
            case MONOSPACE -> "code";
        };
        if (tag != null) {
            builder.append('<').append(tag).append('>');
        }
        writeRetainedInline(program, dropLine);
        if (tag != null) {
            builder.append("</").append(tag).append('>');
        }
    }

    private void writeRetainedInline(final NormalSubstitutionProgram program, final boolean dropLine) {
        final boolean previous = state.nowrap;
        state.nowrap = true;
        try {
            final boolean ordinaryText = !program.requiresStageExecution(dropLine);
            writeRetainedEvents(program, executeRetained(program, dropLine, ordinaryText), ordinaryText);
        } finally {
            state.nowrap = previous;
        }
    }

    private RetainedExecution executeRetained(final NormalSubstitutionProgram program, final boolean dropLine) {
        return executeRetained(program, dropLine, false);
    }

    private RetainedExecution executeRetained(final NormalSubstitutionProgram program, final boolean dropLine,
                                              final boolean physicalLines) {
        final var execution = new RetainedExecution(program, physicalLines);
        // Intermediate attribute callbacks are not visible heading leaves.
        final var capture = headingCapture;
        headingCapture = null;
        try {
            execution.events = program.execute(execution, dropLine);
            return execution;
        } finally {
            headingCapture = capture;
        }
    }

    private final class RetainedExecution extends NormalSubstitutionProgram.Session {
        private final NormalSubstitutionProgram program;
        private final Map<Macro, VisitorState.Footnote> notes = new IdentityHashMap<>();
        private List<NormalSubstitutionProgram.Event> events;
        private final boolean physicalLines;
        private final boolean anchors;

        private RetainedExecution(final NormalSubstitutionProgram program, final boolean physicalLines) {
            this(program, physicalLines, false);
        }

        private RetainedExecution(final NormalSubstitutionProgram program, final boolean physicalLines, final boolean anchors) {
            this.program = program;
            this.physicalLines = physicalLines;
            this.anchors = anchors;
        }

        @Override
        protected boolean lineAnchors() {
            return anchors;
        }

        @Override
        protected boolean physicalLineBoundaries() {
            return physicalLines;
        }

        @Override
        protected String attribute(final String name) {
            if (name.startsWith("counter:") || name.startsWith("counter2:") || state.inlineCounterNames.contains(name)) {
                return capturePassthrough(() -> visitAttribute(new Attribute(name,
                        value -> List.of(new Macro("pass", value, Map.of(), true)))));
            }
            final var value = program.attribute(name, key -> {
                final var resolved = context().attribute(key);
                return resolved == null ? InlineIntrinsicAttributes.value(key) : resolved;
            });
            return value == null || program.preservesAttributeReplacementText() ? value : passSpecialCharacters(value);
        }

        @Override
        protected String replace(final String value, final boolean start, final boolean end) {
            return InlineReplacements.characterReferences(InlineReplacements.applyEncoded(value, start, end,
                    AsciidoctorLikeHtmlRenderer.this::escape));
        }

        @Override
        protected void macros(final List<NormalSubstitutionProgram.Event> events) {
            program.completeEncodedReferences(events, edge -> capturePassthrough(() -> {
                if (edge.code()) {
                    builder.append(edge.start() ? "<code>" : "</code>");
                } else if (edge.start()) {
                    writeStyleStart(edge.styles(), edge.options(), true);
                } else {
                    writeStyleEnd(edge.styles(), edge.options());
                }
            }), anchor -> new Macro("xref", anchor.value(), ParsingOptions.retainAnchorSyntax(
                    anchor.label().isEmpty() ? Map.of() : Map.of("", anchor.label().strip()),
                    ParsingOptions.AnchorSyntax.SHORTHAND_REFERENCE), true), inlineLeafParser);
            prepareNotes(events);
        }

        private void prepareNotes(final List<NormalSubstitutionProgram.Event> events) {
            for (final var event : events) {
                if (event instanceof NormalSubstitutionProgram.Leaf leaf && leaf.element() instanceof Macro macro &&
                        "xref".equals(macro.name())) {
                    final var field = ParsingOptions.inlineField(macro.options());
                    if (field != null && field.events() != null) {
                        prepareNotes(field.events());
                    }
                }
                if (event instanceof NormalSubstitutionProgram.Leaf leaf && leaf.element() instanceof Macro macro &&
                        ("footnote".equals(macro.name()) || "footnoteref".equals(macro.name())) &&
                        ParsingOptions.inlineField(macro.options()) != null && !notes.containsKey(macro)) {
                    final var id = sibling.footnoteId(macro);
                    if (!id.isEmpty() && state.footnote(id) != null) {
                        continue;
                    }
                    notes.put(macro, state.footnote(id, renderFootnoteText(macro, sibling.footnoteText(macro))));
                }
            }
        }

        private RetainedExecution escapeQuotes() {
            events = events.stream().map(event -> event instanceof NormalSubstitutionProgram.Source text ?
                    new NormalSubstitutionProgram.Source(text.value().replace("\"", "&quot;")) : event).toList();
            return this;
        }
    }

    private Map<Macro, VisitorState.Footnote> phaseFootnotes = Map.of();

    private void writeRetainedEvents(final NormalSubstitutionProgram program, final RetainedExecution execution) {
        writeRetainedEvents(program, execution, false);
    }

    private void writeRetainedEvents(final NormalSubstitutionProgram program, final RetainedExecution execution,
                                     final boolean ordinaryText) {
        final var previous = phaseFootnotes;
        phaseFootnotes = execution.notes;
        try {
            writeRetainedEvents(program, execution.events, ordinaryText);
        } finally {
            phaseFootnotes = previous;
        }
    }

    private void writeRetainedEvents(final NormalSubstitutionProgram program, final List<NormalSubstitutionProgram.Event> events) {
        writeRetainedEvents(program, events, false);
    }

    private void writeRetainedEvents(final NormalSubstitutionProgram program, final List<NormalSubstitutionProgram.Event> events,
                                     final boolean ordinaryText) {
        final var previous = retainedFootnoteFields;
        retainedFootnoteFields = new IdentityHashMap<>();
        try {
            // Field tapes without an active stage session still prepare surviving nested
            // fields before outside slots. Stage-completed definitions are never revisited;
            // their effects remain registered even if a later outer stage dropped the leaf.
            final var named = new HashSet<String>();
            for (final var event : events) {
                if (event instanceof NormalSubstitutionProgram.Leaf leaf && leaf.element() instanceof Macro macro &&
                        ("footnote".equals(macro.name()) || "footnoteref".equals(macro.name())) &&
                        ParsingOptions.inlineField(macro.options()) != null && !phaseFootnotes.containsKey(macro)) {
                    final var id = sibling.footnoteId(macro);
                    if (!id.isEmpty() && (state.footnote(id) != null || !named.add(id))) {
                        continue;
                    }
                    retainedFootnoteFields.put(macro, renderFootnoteText(macro, sibling.footnoteText(macro)));
                }
            }
            writeRetainedTape(program, events, ordinaryText);
        } finally {
            retainedFootnoteFields = previous;
        }
    }

    /** Render a producer-declared consumed field using its originating event tape. */
    protected final void writeRegisteredField(final Macro macro, final String key) {
        final var fields = MacroFields.from(macro.options());
        if (fields == null) { throw new IllegalArgumentException("No registered fields"); }
        final var field = fields.fields().stream().filter(it -> it.key().equals(key)).findFirst().orElseThrow();
        if (field.mode() == MacroFields.Mode.UNUSED) {
            throw new IllegalArgumentException("Cannot render explicitly unused field");
        }
        if (field.events() == null) { visitElement(field.label()); }
        else { writeRetainedTape(field.program(), field.events()); }
    }

    private void writeRetainedTape(final NormalSubstitutionProgram program, final List<NormalSubstitutionProgram.Event> events) {
        writeRetainedTape(program, events, false);
    }

    private void writeRetainedTape(final NormalSubstitutionProgram program, final List<NormalSubstitutionProgram.Event> events,
                                   final boolean ordinaryText) {
        boolean adjacent = false;
        int codeDepth = 0;
        int fieldDepth = 0;
        for (int eventIndex = 0; eventIndex < events.size(); eventIndex++) {
            final var event = events.get(eventIndex);
            if (event instanceof NormalSubstitutionProgram.Source text) {
                builder.append(program.originalOptions() ?
                        (capturingOptionValue ? InlineSubstitutionPlan.specialCharacters(text.value()) :
                                InlineReplacements.characterReferences(InlineSubstitutionPlan.specialCharacters(text.value()))
                                        .replace("\"", "&quot;")) :
                        ordinaryText && fieldDepth == 0 ?
                                (codeDepth > 0 ? parsedCodeText(text.value()) : escape(text.value())) : text.value());
                if (!text.value().isEmpty()) {
                    adjacent = !Character.isWhitespace(text.value().charAt(text.value().length() - 1));
                }
                if (headingCapture != null) {
                    headingCapture.add(new Text(List.of(), text.value(), Map.of()));
                }
            } else if (event instanceof NormalSubstitutionProgram.Slot slot) {
                final var macro = slot.macro();
                if (headingCapture != null) {
                    headingCapture.begin(macro);
                }
                visitMacro(new Macro(macro.name(), macro.label(), program.passOptions(macro), true));
                if (headingCapture != null) {
                    headingCapture.end(macro);
                }
            } else if (event instanceof NormalSubstitutionProgram.Edge edge) {
                if (headingCapture != null) {
                    final var options = new HashMap<>(edge.options());
                    edge.styles().forEach(style -> options.put(style.name(), ""));
                    final var span = new Paragraph(List.of(), options);
                    if (edge.start()) {
                        headingCapture.begin(span);
                    } else {
                        headingCapture.end(span);
                    }
                }
                if (edge.start()) {
                    if (edge.code()) {
                        builder.append("<code");
                        writeCommonAttributes(edge.options(), null);
                        builder.append('>');
                        codeDepth++;
                    }
                    if (!edge.styles().isEmpty()) {
                        writeStyleStart(edge.styles(), edge.options(), true);
                    }
                } else {
                    if (!edge.styles().isEmpty()) {
                        writeStyleEnd(edge.styles(), edge.options());
                    }
                    if (edge.code()) {
                        builder.append("</code>");
                        codeDepth--;
                    }
                }
            } else if (event instanceof NormalSubstitutionProgram.LinkEdge edge) {
                if (headingCapture != null) {
                    if (edge.start()) {
                        headingCapture.begin(edge.link());
                    } else {
                        headingCapture.end(edge.link());
                    }
                }
                if (edge.start()) {
                    var link = edge.link();
                    if (ParsingOptions.optionList(link.options()) != null) {
                        fieldDepth++;
                    }
                    // The ordinary native projection gives a sole direct URL in a code
                    // span its inline-code role. Retained quote edges carry the same syntax.
                    if (ordinaryText && eventIndex > 0 && eventIndex + 3 < events.size() &&
                            events.get(eventIndex - 1) instanceof NormalSubstitutionProgram.Edge open && open.code() && open.start() &&
                            events.get(eventIndex + 1) instanceof NormalSubstitutionProgram.Source label && label.value().equals(link.url()) &&
                            events.get(eventIndex + 2) instanceof NormalSubstitutionProgram.LinkEdge end && !end.start() && end.link() == link &&
                            events.get(eventIndex + 3) instanceof NormalSubstitutionProgram.Edge close && close.code() && !close.start()) {
                        final var options = new HashMap<>(link.options());
                        options.put("role", (options.getOrDefault("role", "") + " inline-code").strip());
                        link = new Link(link.url(), link.label(), NormalSubstitutionProgram.project(options, link.options()));
                    }
                    writeLinkStart(link, false);
                } else {
                    builder.append("</a>");
                    if (ParsingOptions.optionList(edge.link().options()) != null) {
                        fieldDepth--;
                    }
                }
            } else if (event instanceof NormalSubstitutionProgram.Leaf leaf) {
                final boolean previous = retainedInlineAdjacent;
                retainedInlineAdjacent = adjacent;
                try {
                    writePassthroughLeaf(leaf.element());
                } finally {
                    retainedInlineAdjacent = previous;
                }
                adjacent = true;
            }
        }
    }

    private boolean writeRetainedVerbatim(final Map<String, String> options) {
        final var program = NormalSubstitutionProgram.from(options);
        if (program == null || !program.verbatim()) {
            return false;
        }
        writeRetainedEvents(program, executeRetained(program,
                "drop-line".equals(program.attribute("attribute-missing", key -> context().attribute(key)))));
        return true;
    }

    private void writeRetainedCalloutCode(final Code code, final NormalSubstitutionProgram program,
                                          final String icons, final boolean highlight, final boolean source) {
        final var execution = new RetainedExecution(program, false, true);
        final var capture = headingCapture;
        headingCapture = null;
        try {
            final var events = program.execute(execution,
                    "drop-line".equals(program.attribute("attribute-missing", key -> context().attribute(key))));
            final var anchored = new ArrayList<NormalSubstitutionProgram.Event>();
            for (final var event : events) {
                if (!(event instanceof NormalSubstitutionProgram.LineAnchor anchor)) {
                    anchored.add(event);
                    continue;
                }
                if (anchor.line() >= code.lineCallOuts().size()) {
                    continue;
                }
                final var references = code.lineCallOuts().get(anchor.line());
                if (references.isEmpty()) {
                    continue;
                }
                if ("font".equals(icons) && !anchored.isEmpty() &&
                        anchored.get(anchored.size() - 1) instanceof NormalSubstitutionProgram.Source text) {
                    final int start = text.value().lastIndexOf('\n') + 1;
                    anchored.set(anchored.size() - 1, new NormalSubstitutionProgram.Source(
                            text.value().substring(0, start) + withoutCalloutCommentShell(text.value().substring(start))));
                }
                final var markers = capturePassthrough(() -> {
                    boolean emitted = false;
                    for (int i = 0; i < references.size(); i++) {
                        if (!CalloutParser.marker(references, i)) {
                            continue;
                        }
                        if (!emitted || documentRendering || !source || references instanceof CalloutParser.MarkerList) {
                            builder.append(' ');
                        }
                        final boolean xml = icons == null && references instanceof CalloutParser.MarkerList origins && origins.xml(i);
                        if (xml) {
                            builder.append("&lt;!--");
                        }
                        final int number = references.get(i).number();
                        builder.append(highlight ? callOutMarker(icons, number, false) : "(" + number + ")");
                        if (xml) {
                            builder.append("--&gt;");
                        }
                        emitted = true;
                    }
                });
                anchored.add(new NormalSubstitutionProgram.Source(markers));
            }
            execution.events = anchored;
            final int start = builder.length();
            writeRetainedEvents(program, execution);
            if (builder.length() > start && builder.charAt(builder.length() - 1) == '\n') {
                builder.setLength(builder.length() - 1);
            }
        } finally {
            headingCapture = capture;
        }
    }

    // Capturing generated inline markup does not create another renderer/document or reset counters.
    // This is a one-way substitution pipeline, not escaped-HTML reparsing or placeholder masking.
    private String capturePassthrough(final Runnable render) {
        final int start = builder.length();
        try {
            render.run();
            return builder.substring(start);
        } finally {
            builder.setLength(start);
        }
    }

    private String passSpecialCharacters(final String value) {
        return InlineSubstitutionPlan.specialCharacters(value);
    }

    private void writePassthroughLeaf(final Element element) {
        writePassthroughLeaf(element, null, 0);
    }

    private void writePassthroughLeaf(final Element element, final List<InlineSource.OpaqueRange> ranges, final int base) {
        final var capture = headingCapture;
        if (capture != null) {
            capture.begin(element);
        }
        try {
            writePassthroughHeadingLeaf(element, ranges, base);
        } finally {
            if (capture != null) {
                capture.end(element);
            }
        }
    }

    private void writePassthroughHeadingLeaf(final Element element, final List<InlineSource.OpaqueRange> ranges, final int base) {
        if (element instanceof Text text) {
            if (ranges != null && text.options().containsKey(InlineSource.OPAQUE_SIGNS)) {
                final int start = builder.length() - base;
                builder.append(text.value());
                ranges.add(new InlineSource.OpaqueRange(start, builder.length() - base,
                        Integer.parseInt(text.options().get(InlineSource.OPAQUE_SIGNS))));
            } else if (text.options().containsKey("anchor") || text.options().containsKey("bibliography")) {
                visitText(text);
            } else if (text.style().isEmpty()) {
                builder.append(text.value());
            } else {
                writeStyleStart(text.style(), text.options(), true);
                builder.append(text.value());
                writeStyleEnd(text.style(), text.options());
            }
        } else if (element instanceof Paragraph paragraph) {
            final var styles = sibling.spanStyles(paragraph);
            final boolean code = paragraph.options().containsKey(InlineSource.QUOTED_CODE);
            if (code) {
                builder.append("<code>");
            }
            if (!styles.isEmpty()) {
                writeStyleStart(styles, withoutStyles(paragraph.options(), styles), true);
            }
            paragraph.children().forEach(child -> writePassthroughLeaf(child, ranges, base));
            if (!styles.isEmpty()) {
                writeStyleEnd(styles, withoutStyles(paragraph.options(), styles));
            }
            if (code) {
                builder.append("</code>");
            }
        } else if (element instanceof Code code) {
            builder.append("<code>").append(code.value()).append("</code>");
        } else if (element instanceof Link link) {
            builder.append("<a href=\"").append(link.url()).append('"');
            final boolean bare = link.label() instanceof Text text && text.value().equals(link.url()) && link.options().isEmpty();
            writeCommonAttributes(link.options(), role -> bare ? "bare" + (role == null ? "" : " " + role) : role);
            final var window = link.options().get("window");
            if (window != null) {
                builder.append(" target=\"").append(escape(window)).append('"');
                if ("_blank".equals(window)) {
                    builder.append(" rel=\"noopener\"");
                }
            }
            builder.append('>');
            writePassthroughLeaf(link.label(), ranges, base);
            builder.append("</a>");
        } else if (element instanceof Macro macro) {
            if ("xref".equals(macro.name())) {
                final var reference = xrefReference(macro);
                final var target = crossReferenceTarget(reference);
                final var label = macro.options().get("");
                final var fallback = label != null ? label : state.document() == null && reference.id() != null ?
                        '[' + reference.id() + ']' : crossReferenceText(reference, target);
                builder.append("<a href=\"").append(target).append('"');
                writeLinkAttributes(macro.options(), false);
                builder.append('>');
                final var field = ParsingOptions.inlineField(macro.options());
                if (field != null && field.events() != null) {
                    writeRetainedEvents(field.program(), field.events());
                } else if (field != null) {
                    writePassthroughLeaf(field.label());
                } else {
                    builder.append(fallback);
                }
                builder.append("</a>");
            } else if (Set.of("include", "ifdef", "ifndef", "ifeval").contains(macro.name())) {
                builder.append(macro.name()).append(':').append(macro.label()).append("[]");
            } else {
                visitMacro(macro);
            }
        } else {
            visitElement(element);
        }
    }

    private void writeNativeImageCaption(final Macro element) {
        final var options = element.options();
        final var list = ParsingOptions.optionList(options);
        final var caption = blockTitleCaption(options, "figure-caption", "Figure");
        if (list == null || !list.channels().containsKey("title")) {
            writeBlockTitle(options, caption);
        } else if (options.containsKey("title")) {
            // A title authored in the native block-image list owns this caption
            // field. Its quote edges have already been selected and must not be
            // discarded or reparsed as plain option text.
            builder.append(documentRendering ? "<div class=\"title\">" : "  <div class=\"title\">")
                    .append(renderTitle(caption)).append(optionValue(options, "title")).append("</div>\n");
        }
    }

    private String nativeImageAlt(final Macro element) {
        final var key = element.options().containsKey("alt") ? "alt" : "";
        final var list = ParsingOptions.optionList(element.options());
        final var value = element.options().get(key);
        return list != null && list.channels().containsKey(key) && (value == null || value.isEmpty() || !value.isBlank()) ? optionValue(element.options(), key) :
                sibling.imageAlt(element, element.label());
    }

    private String nativeFieldContent(final Macro macro, final String fallback) {
        final var field = ParsingOptions.inlineField(macro.options());
        if (field == null) {
            return escape(fallback);
        }
        final boolean nowrap = state.nowrap;
        state.nowrap = true;
        try {
            return capturePassthrough(() -> {
                if (field.events() != null) {
                    writeRetainedEvents(field.program(), field.events());
                } else if (field.label() instanceof Paragraph paragraph) {
                    paragraph.children().forEach(this::visitElement);
                } else {
                    visitElement(field.label());
                }
            });
        } finally {
            state.nowrap = nowrap;
        }
    }

    protected void visitBtn(final Macro element) {
        builder.append(" <b class=\"button\">").append(nativeFieldContent(element, sibling.content(element))).append("</b>\n");
    }

    protected void visitKbd(final Macro element) {
        if (ParsingOptions.inlineField(element.options()) != null) {
            final var value = nativeFieldContent(element, "").strip();
            final int comma = value.indexOf(',', 1);
            final int plus = value.indexOf('+', 1);
            final int delimiter = comma < 0 ? plus : plus < 0 ? comma : Math.min(comma, plus);
            if (delimiter < 0) {
                builder.append(" <kbd>").append(value).append("</kbd>\n");
            } else {
                final char separator = value.charAt(delimiter);
                final boolean trailing = value.charAt(value.length() - 1) == separator;
                final int end = trailing ? value.length() - 1 : value.length();
                final boolean formatted = !value.equals(escape(element.label().strip()));
                if (formatted) {
                    builder.append("<span class=\"keyseq\">");
                }
                int from = 0;
                boolean emitted = false;
                for (int i = 0; i <= end; i++) {
                    if (i == end || value.charAt(i) == separator) {
                        final var key = value.substring(from, i).strip() + (trailing && i == end ? separator : "");
                        if (!key.isEmpty()) {
                            if (emitted) {
                                builder.append(formatted ? "+" : " + ");
                            }
                            builder.append("<kbd>").append(key).append("</kbd>");
                            emitted = true;
                        }
                        from = i + 1;
                    }
                }
                builder.append(formatted ? "</span>" : "\n");
            }
            return;
        }
        final var keys = sibling.kbdKeys(element);
        if (keys.size() > 1) {
            for (int i = 0; i < keys.size(); i++) {
                if (i > 0) {
                    builder.append(" + ");
                }
                builder.append("<kbd>").append(escape(keys.get(i))).append("</kbd>");
            }
            builder.append('\n');
        } else {
            builder.append(" <kbd>").append(escape(keys.isEmpty() ? "" : keys.get(0))).append("</kbd>\n");
        }
    }

    protected void visitMenu(final Macro element) {
        final var caret = "&#160;<b class=\"caret\">&#8250;</b> ";
        final var menuPath = element.label();
        final var menuitem = nativeFieldContent(element, element.options().getOrDefault("", ""));
        final var parts = Stream.of(menuPath.split(">")).map(String::strip).toList();
        final var menu = parts.get(parts.size() - 1);
        final var submenus = parts.subList(0, parts.size() - 1);

        if (submenus.isEmpty()) {
            if (!menuitem.isEmpty()) {
                builder.append(" <span class=\"menuseq\">");
                builder.append("<b class=\"menu\">").append(escape(menu)).append("</b>");
                builder.append(caret).append("<b class=\"menuitem\">").append(menuitem).append("</b>");
                builder.append("</span>\n");
            } else {
                builder.append(" <b class=\"menuref\">").append(escape(menu)).append("</b>\n");
            }
        } else {
            final var submenuJoiner = "</b>" + caret + "<b class=\"submenu\">";
            builder.append(" <span class=\"menuseq\">");
            builder.append("<b class=\"menu\">").append(escape(menu)).append("</b>");
            builder.append(caret).append("<b class=\"submenu\">");
            builder.append(submenus.stream().map(this::escape).collect(joining(submenuJoiner)));
            builder.append("</b>");
            builder.append(caret).append("<b class=\"menuitem\">").append(menuitem).append("</b>");
            builder.append("</span>\n");
        }
    }

    protected void visitFootnote(final Macro element) {
        final int headingNoteStart = builder.length();
        final boolean adjacent = retainedInlineAdjacent || hasAdjacentInlinePredecessor(element);
        final var prefix = adjacent ? "<sup" : " <sup";
        final var suffix = adjacent ? "</sup>" : "</sup>\n";
        final var id = sibling.footnoteId(element);
        final var text = sibling.footnoteText(element);
        final var prepared = phaseFootnotes.get(element);
        final var existing = prepared != null || id.isEmpty() ? null : state.footnote(id);
        if (existing != null) { // a later use of the id refers to the footnote, as asciidoctor does, even with a text
            builder.append(prefix).append(" class=\"footnoteref\">[");
            builder.append("<a class=\"footnote\" href=\"#_footnotedef_").append(existing.index()).append("\" title=\"View footnote.\">");
            builder.append(existing.index()).append("</a>]").append(suffix);
            if (headingCapture != null) {
                headingCapture.note(headingNoteStart, builder.length(), Integer.toString(existing.index()), adjacent);
            }
        } else if (!id.isEmpty() && text.isEmpty()) {
            builder.append(prefix).append(" class=\"footnoteref red\" title=\"Unresolved footnote reference.\">[");
            builder.append(escape(id)).append(']').append(suffix);
            if (headingCapture != null) {
                headingCapture.note(headingNoteStart, builder.length(), id, adjacent);
            }
        } else {
            final var footnote = prepared != null ? prepared : state.footnote(id, renderFootnoteText(element, text));
            builder.append(prefix).append(" class=\"footnote\"");
            if (footnote.id() != null) {
                builder.append(" id=\"_footnote_").append(escape(footnote.id())).append("\"");
            }
            builder.append(">[");
            builder.append("<a id=\"_footnoteref_").append(footnote.index()).append("\" class=\"footnote\" href=\"#_footnotedef_").append(footnote.index()).append("\" title=\"View footnote.\">");
            builder.append(footnote.index()).append("</a>]").append(suffix);
            if (headingCapture != null) {
                headingCapture.note(headingNoteStart, builder.length(), Integer.toString(footnote.index()), adjacent);
            }
        }
    }

    private boolean hasAdjacentInlinePredecessor(final Element element) {
        if (state.currentChain != null) {
            for (int i = 1; i < state.currentChain.size(); i++) {
                if (state.currentChain.get(i) == element) {
                    return endsAdjacentInline(state.currentChain.get(i - 1));
                }
            }
        }
        return false;
    }

    private boolean endsAdjacentInline(final Element element) {
        if (element instanceof Text text) {
            return !text.value().isEmpty() && !Character.isWhitespace(text.value().charAt(text.value().length() - 1));
        }
        if (element instanceof Paragraph paragraph && !paragraph.children().isEmpty()) {
            return endsAdjacentInline(paragraph.children().get(paragraph.children().size() - 1));
        }
        return isInline(element);
    }

    private String renderFootnoteText(final Macro macro, final String text) {
        final var prepared = retainedFootnoteFields.get(macro);
        if (prepared != null) {
            return prepared;
        }
        final var attributes = passthroughGrammarAttributes();
        final boolean nowrap = state.nowrap;
        final boolean adjacent = retainedInlineAdjacent;
        final var capture = headingCapture;
        headingCapture = null; // definition content is not visible heading content
        state.nowrap = true;
        retainedInlineAdjacent = false;
        try {
            // Only the note's inline content is parsed. No synthetic macro/document,
            // resolver, source callback, speculative visit or nested renderer is involved.
            final var field = ParsingOptions.inlineField(macro.options());
            return capturePassthrough(() -> {
                if (field != null && field.events() != null) {
                    writeRetainedEvents(field.program(), field.events());
                } else if (field != null && field.label() != null) {
                    visitElement(field.label());
                } else {
                    ParsingOptions.lexical(macro.options(), inlineLeafParser).parseNormal(text, attributes).forEach(this::visitElement);
                }
            });
        } finally {
            state.nowrap = nowrap;
            retainedInlineAdjacent = adjacent;
            headingCapture = capture;
        }
    }

    protected void visitIcon(final Macro element) {
        visitHtml5Icon(element);
    }

    private void visitHtml5Icon(final Macro element) {
        final var options = element.options();
        final var mode = icons();
        final var font = "font".equals(mode) || (mode == null &&
                (configuration.getFontHandler() != null || context().attribute(FontHandlers.ATTRIBUTE) != null));
        builder.append("<span");
        writeCommonAttributes(options, role -> "icon" + (role == null ? "" : ' ' + role));
        builder.append('>');
        final var link = options.get("link");
        if (link != null) {
            builder.append("<a class=\"image\" href=\"").append(escape(link)).append("\">");
        }
        final var title = options.containsKey("title") ? ParsingOptions.optionList(options) == null ?
                escape(options.get("title")) : optionValue(options, "title") : null;
        if (font) {
            builder.append("<i class=\"").append(escape(fontHandler().classes(element.label(), options))).append('"');
            if (title != null) {
                builder.append(" title=\"").append(title).append('"');
            }
            builder.append("></i>");
        } else {
            final var alt = options.getOrDefault("alt", element.label().replace('-', ' ').replace('_', ' '));
            if (mode == null) {
                builder.append('[').append(escape(alt)).append("&#93;");
            } else {
                final var directory = attr("iconsdir", attr("imagesdir", "./images") + "/icons");
                builder.append("<img src=\"").append(escape(directory)).append('/')
                        .append(URLEncoder.encode(element.label(), UTF_8).replace("+", "%20"))
                        .append('.').append(escape(attr("icontype", "png"))).append("\" alt=\"")
                        .append(escape(alt)).append('"');
                if (title != null) {
                    builder.append(" title=\"").append(title).append('"');
                }
                builder.append(voidSlash()).append('>');
            }
        }
        if (link != null) {
            builder.append("</a>");
        }
        builder.append("</span>");
    }

    protected void visitStem(final Macro element) {
        state.hasStem = true;
        final var payload = element.inline() && ParsingOptions.lexical(element.options()) != null ?
                InlineSubstitutionPlan.specialCharacters(element.label()) : element.label();
        if (!element.inline()) {
            builder.append(" <div");
            writeCommonAttributes(element.options(), c -> "stemblock" + (c == null ? "" : (' ' + c)));
            builder.append(">\n");
            writeBlockTitle(element.options());
            builder.append("  <div class=\"content\">\n");
        }

        final var stemType = element.inline() ? element.name() : element.options().getOrDefault("", "stem");
        final boolean latex = "latexmath".equals(stemType) ||
                "latexmath".equals(attr("stem", state.document() == null ? Map.of() : state.document().header().attributes()));
        if (latex) {
            if (element.inline()) {
                builder.append("\\(").append(payload).append("\\)");
            } else {
                builder.append(" \\[").append(element.label()).append("\\] ");
            }
        } else if (element.inline()) {
            builder.append("\\$").append(payload).append("\\$");
        } else {
            builder.append(" \\$").append(element.label()).append("\\$ ");
        }

        if (!element.inline()) {
            builder.append("  </div>\n");
            builder.append(" </div>\n");
        }
    }

    private void writeLinkStart(final Link element, final boolean block) {
        final var query = sibling.mailtoQuery(NormalSubstitutionProgram.queryLink(element)); // empty for every link but a mailto: with a subject
        builder.append(block ? " <a href=\"" : "<a href=\"").append(linkTarget(element.url()));
        if (!query.isEmpty()) {
            builder.append(escape(query));
        }
        builder.append("\"");
        writeLinkAttributes(element.options(), true);

        var noFollow = false;
        var noOpener = false;
        final var window = optionValue(element.options(), "window");
        if (window != null) {
            if ("_blank".equals(NormalSubstitutionProgram.lexicalOptionValue(element.options(), "window"))) {
                noOpener = true;
            }
            builder.append(" target=\"").append(window).append("\"");
        }

        final var optsAttribute = NormalSubstitutionProgram.lexicalOptionValue(element.options(), "opts");
        if (optsAttribute != null) {
            for (final var optValue : optsAttribute.split(",")) {
                switch (optValue.trim()) { // opts="nofollow, noopener" keeps its blank
                    case "nofollow" -> noFollow = true;
                    case "noopener" -> noOpener = true;
                }
            }
        }

        if (noFollow || noOpener) {

            builder.append(" rel=\"");

            if (noFollow) {
                builder.append("nofollow");
            }
            if (noOpener) {
                if (noFollow) {
                    builder.append(" ");
                }
                builder.append("noopener");
            }

            builder.append("\"");
        }

        builder.append(">");
    }

    private boolean capturingOptionValue;

    private String optionValue(final Map<String, String> options, final String key) {
        final var list = ParsingOptions.optionList(options);
        final var channel = list == null ? null : list.channels().get(key);
        if (channel == null) {
            return options.get(key);
        }
        final boolean previous = capturingOptionValue;
        capturingOptionValue = true;
        try {
            return capturePassthrough(() -> {
            if (channel.events() != null) {
                writeRetainedEvents(list.program(), channel.events());
            } else if (channel.label() instanceof Paragraph paragraph) {
                paragraph.children().forEach(this::visitElement);
            } else {
                visitElement(channel.label());
            }
            }).replace("\"", "&quot;");
        } finally {
            capturingOptionValue = previous;
        }
    }

    private void writeLinkAttributes(final Map<String, String> options, final boolean title) {
        if (!title && ParsingOptions.optionList(options) == null) {
            return;
        }
        final var rendered = new HashMap<>(options);
        if (options.containsKey("role")) {
            rendered.put("role", optionValue(options, "role"));
        }
        if (title && options.containsKey("id")) {
            rendered.put("id", optionValue(options, "id"));
        } else if (!title) {
            rendered.remove("id");
        }
        writeCommonAttributes(rendered, null);
        if (!title && options.containsKey("window")) {
            builder.append(" target=\"").append(optionValue(options, "window")).append('"');
            if ("_blank".equals(NormalSubstitutionProgram.lexicalOptionValue(options, "window"))) {
                builder.append(" rel=\"noopener\"");
            }
        }
        if (title && ParsingOptions.optionList(options) != null && options.containsKey("title")) {
            builder.append(" title=\"").append(optionValue(options, "title")).append('"');
        }
    }

    protected void writeCommonAttributes(final Map<String, String> options, final Function<String, String> classProcessor) {
        var classes = options.get("role");
        if (classes != null) {
            classes = classes.replace('.', ' ');
        }
        if (classProcessor != null) {
            classes = classProcessor.apply(classes);
        }
        if (classes != null && !classes.isBlank()) {
            builder.append(" class=\"").append(classes).append("\"");
        }

        final var id = options.get("id");
        if (id != null && !id.isBlank()) {
            builder.append(" id=\"").append(id).append("\"");
        }

        if (configuration.isSupportDataAttributes() && !options.isEmpty()) {
            for (final var entry : options.entrySet()) {
                if (entry.getKey().startsWith("data-") && entry.getValue() != null) {
                    builder.append(' ').append(entry.getKey()).append("=\"")
                            .append(entry.getValue()).append('"');
                }
            }
        }
    }

    protected void handlePreamble(final boolean enableWrappers, final Element next, final Runnable child) {
        child.run();
    }

    private void closePreamble() {
        if (preambleOpen) {
            builder.append(" </div>\n </div>\n");
            preambleOpen = false;
        }
    }

    private final Map<NormalSubstitutionProgram, String> renderedBlockFields = new IdentityHashMap<>();
    private String blockTitleCaptionPrefix = "";

    protected void writeBlockTitle(final Map<String, String> options) {
        final var title = options.get("title");
        if (title != null) {
            final var field = NormalSubstitutionProgram.fieldFrom(options, "title");
            final var prefix = blockTitleCaptionPrefix;
            blockTitleCaptionPrefix = "";
            try {
                builder.append(documentRendering ? "<div class=\"title\">" : "  <div class=\"title\">");
                if (field != null && field.program() != null) {
                    if (!prefix.isEmpty()) {
                        builder.append(renderTitle(prefix));
                    }
                    builder.append(renderBlockField(options, title));
                } else {
                    builder.append(renderTitle(title));
                }
                builder.append("</div>\n");
            } finally {
                blockTitleCaptionPrefix = prefix;
            }
        }
    }

    private void writeBlockTitle(final Map<String, String> options, final String caption) {
        if (caption.isEmpty()) {
            writeBlockTitle(options);
            return;
        }
        final var titled = new HashMap<>(options);
        titled.put("title", caption + options.get("title"));
        final var previous = blockTitleCaptionPrefix;
        blockTitleCaptionPrefix = caption;
        try {
            writeBlockTitle(NormalSubstitutionProgram.project(titled, options));
        } finally {
            blockTitleCaptionPrefix = previous;
        }
    }

    private String blockTitleCaption(final Map<String, String> options,
                                     final String attribute, final String defaultCaption) {
        final var title = options.get("title");
        if (title == null) {
            return "";
        }
        final String prefix;
        if (options.containsKey("caption")) {
            prefix = options.get("caption");
        } else {
            final var caption = attr(attribute, defaultCaption);
            prefix = caption.isEmpty() ? "" : caption + ' ' + state.counters.merge(attribute, 1, Integer::sum) + ". ";
        }
        return prefix;
    }

    private String renderBlockField(final Map<String, String> options, final String title) {
        final var field = NormalSubstitutionProgram.fieldFrom(options, "title");
        if (field == null || field.program() == null) {
            return renderTitle(title);
        }
        final var program = field.program();
        return renderedBlockFields.computeIfAbsent(program, invocation -> {
            final boolean nowrap = state.nowrap;
            state.nowrap = true;
            try {
                final boolean dropLine = "drop-line".equals(invocation.attribute("attribute-missing", key -> context().attribute(key)));
                return capturePassthrough(() -> writeRetainedEvents(invocation, executeRetained(invocation, dropLine).escapeQuotes()));
            } finally {
                state.nowrap = nowrap;
            }
        });
    }

    private String renderTitle(final String title) {
        final var body = subParser.parseBody(new Reader(List.of(title.replace("{", "\\{"))), subResolver);
        final boolean nowrap = state.nowrap;
        state.nowrap = true;
        try {
            // A caption belongs to this document's footnote scope, not a fresh renderer.
            return capturePassthrough(() -> (body.children().size() == 1 && body.children().get(0) instanceof Paragraph p ?
                    p.children() : body.children()).forEach(this::visitElement));
        } finally {
            state.nowrap = nowrap;
        }
    }

    private String renderTocTitle(final Element title) {
        return retainedHeading(title).tocHtml();
    }

    private RetainedHeading retainedHeading(final Element title) {
        return Objects.requireNonNull(headings == null ? null : headings.values.get(title), "Heading was not executed before indexing");
    }

    private void executeStandaloneHeading(final Element title) {
        if (documentRendering) {
            return; // the body's source-order execution is already complete
        }
        if (headings == null) {
            headings = new HeadingSession();
        }
        headings.execute(title);
        state.publishHeadingFootnotes(headings.renderer.state.footnotes());
    }

    private record RetainedHeading(Element value, String html, String tocHtml) { }

    /** One actual title execution domain per body, independent of the body counter/note domain. */
    private final class HeadingSession {
        private final Map<Element, RetainedHeading> values = new IdentityHashMap<>();
        private AsciidoctorLikeHtmlRenderer renderer;

        private void prepare(final Body body) {
            new Visitor<Void>() {
                @Override
                public ConditionalBlock.Context context() {
                    return AsciidoctorLikeHtmlRenderer.this.context();
                }

                @Override
                public void visitSection(final Section section) {
                    execute(section.title());
                    Visitor.super.visitSection(section);
                }

                @Override
                public void visitFloatingTitle(final FloatingTitle title) {
                    execute(title.title());
                }

                @Override
                public void visitCode(final Code code) {
                    // A callout description can hold a floating title, rendered with the code block.
                    for (final var callOut : CalloutParser.descriptions(code)) {
                        visitElement(callOut.text());
                    }
                }

                @Override
                public void visitAttribute(final Attribute attribute) {
                    // This walk discovers headings, never executes body attributes.
                }
            }.visitBody(body);
        }

        private RetainedHeading execute(final Element title) {
            final var retained = values.get(title);
            if (retained != null) {
                return retained;
            }
            if (renderer == null) {
                renderer = nested(); // preserve the subclass's title-renderer customization hook
                renderer.headings = this;
                renderer.state.nowrap = true;
            }
            final var capture = new HeadingCapture();
            final int start = renderer.builder.length();
            renderer.headingCapture = capture;
            try {
                renderer.visitElement(title);
            } finally {
                renderer.headingCapture = null;
            }
            var tocHtml = capture.toc(renderer.builder, start);
            if (sibling.tocPlacement(context()) != null) {
                // Preserve the nested/protected output hook for a TOC title, but give it
                // only the completed fragment. Empty pass substitutions serialize it
                // verbatim: no parsing, title replay or counter/note registration.
                final var tocRenderer = nested();
                tocRenderer.state.nowrap = true;
                tocRenderer.visitPassthroughInline(new Macro("pass", tocHtml, Map.of(), true));
                tocHtml = tocRenderer.result();
            }
            final var result = new RetainedHeading(capture.value(), renderer.builder.substring(start), tocHtml);
            values.put(title, result);
            return result;
        }
    }

    /** Records resolved inline values alongside the real visitor/event execution, never from HTML. */
    private static final class HeadingCapture {
        private final List<List<Element>> frames = new ArrayList<>();
        private final List<NoteSpan> notes = new ArrayList<>();

        private HeadingCapture() {
            frames.add(new ArrayList<>());
        }

        private void begin(final Element element) {
            frames.add(new ArrayList<>());
        }

        private void add(final Element element) {
            frames.get(frames.size() - 1).add(element);
        }

        private void end(final Element source) {
            final var children = List.copyOf(frames.remove(frames.size() - 1));
            final Element resolved;
            if (source instanceof Paragraph paragraph) {
                resolved = new Paragraph(children, Map.copyOf(paragraph.options()));
            } else if (source instanceof Link link && !children.isEmpty()) {
                resolved = new Link(link.url(), inline(children), Map.copyOf(link.options()));
            } else if (source instanceof Attribute || source instanceof ConditionalBlock || !children.isEmpty()) {
                if (source instanceof Text text && !text.style().isEmpty()) {
                    final var options = new HashMap<>(text.options());
                    text.style().forEach(style -> options.put(style.name(), ""));
                    resolved = new Paragraph(children, Map.copyOf(options));
                } else {
                    resolved = inline(children);
                }
            } else if (source instanceof Text text) {
                resolved = new Text(text.style(), text.value(), Map.copyOf(text.options()));
            } else {
                resolved = source;
            }
            add(resolved);
        }

        private static Element inline(final List<Element> children) {
            return children.size() == 1 ? children.get(0) : new Paragraph(children, Map.of());
        }

        private Element value() {
            return inline(List.copyOf(frames.get(0)));
        }

        private void note(final int start, final int end, final String label, final boolean adjacent) {
            add(new Text(List.of(Text.Style.SUP), '[' + label + ']', Map.of()));
            notes.add(new NoteSpan(start, end, label, adjacent));
        }

        private String toc(final StringBuilder html, final int start) {
            final var out = new StringBuilder();
            int copied = start;
            for (final var note : notes) {
                out.append(html, copied, note.start()).append(note.adjacent() ? "<sup" : " <sup").append(" class=\"footnote\">[")
                        .append(note.label()).append("]</sup>");
                copied = note.end();
            }
            return out.append(html, copied, html.length()).toString();
        }

        private record NoteSpan(int start, int end, String label, boolean adjacent) { }
    }

    /**
     * Writes a cell, {@code baseClass} holding its alignment classes ({@code halign-left valign-middle}) from its
     * specifier or its column, see {@link #alignmentClasses(String, String)}; {@code halign} is the horizontal one
     * alone, kept for the subclasses which compose their own classes, and the vertical alignment of the cell
     * specifier is added when {@code baseClass} has none, as before.
     */
    private boolean asciidocTableCell;

    private void writeTableCell(final String tagName, final Element cell, final String halign,
                                final String baseClass, final boolean asciidoc) {
        final boolean previous = asciidocTableCell;
        asciidocTableCell = asciidoc;
        try {
            writeTableCell(tagName, cell, halign, baseClass);
        } finally {
            asciidocTableCell = previous;
        }
    }

    protected void writeTableCell(final String tagName, final Element cell,
                                  final String halign, final String baseClass) {
        final var cellOptions = getCellOptions(cell);
        final var colspan = cellOptions.get("colspan");
        final var rowspan = cellOptions.get("rowspan");
        final var valign = cellOptions.get("valign");
        builder.append(unindentedTable ? "<" : "    <").append(tagName).append(" class=\"tableblock ").append(baseClass);
        if (valign != null && (baseClass == null || !baseClass.contains("valign-"))) {
            builder.append(" valign-").append(valign);
        }
        builder.append('"');
        if (colspan != null) {
            builder.append(" colspan=\"").append(colspan).append('"');
        }
        if (rowspan != null) {
            builder.append(" rowspan=\"").append(rowspan).append('"');
        }
        final var cellBgColor = state.document() == null ? null : state.document().header().attributes().get("cellbgcolor");
        if (cellBgColor != null) {
            builder.append(" style=\"background-color: ").append(cellBgColor).append(";\"");
        }
        builder.append(">");
        if (!isEmptyCell(cell)) { // as asciidoctor, an empty cell has no content
            writeTableCellContent(cell);
        }
        builder.append("</").append(tagName).append(">\n");
    }

    private void writeTableCellContent(final Element cell) {
        if (state.inTableHeaderRow) { // as asciidoctor, a cell of the header row holds its text, without a paragraph
            if (isInlineCell(cell)) {
                writeInlineCellContent(cell instanceof Code c ? new Text(List.of(), c.value(), c.options()) : cell);
            } else {
                visitElement(withoutCellOptions(cell));
            }
        } else if (asciidocTableCell) {
            writeBlockCellContent(cell);
        } else if (isInlineCell(cell)) { // as asciidoctor, the text of a cell is in a paragraph
            builder.append("<p class=\"tableblock\">");
            writeInlineCellContent(cell);
            builder.append("</p>");
        } else if (isParagraphGroup(cell)) { // one paragraph each, as asciidoctor does for a cell that is not an a| cell
            boolean first = true;
            for (final var paragraph : ((Paragraph) cell).children()) {
                if (!first) {
                    builder.append('\n');
                }
                first = false;
                builder.append("<p class=\"tableblock\">");
                writeInlineCellContent(paragraph);
                builder.append("</p>");
            }
        } else { // as asciidoctor, the blocks of a cell (a list, an admonition, a listing...) are in a div, not in a paragraph
            writeBlockCellContent(cell);
        }
    }

    private void writeBlockCellContent(final Element cell) {
        builder.append("<div class=\"content\">\n");
        final boolean nowrap = state.nowrap;
        state.nowrap = false;
        try {
            if (cell instanceof Paragraph p && hasOnlyCellOptions(p) && !allInline(p.children(), true)) {
                p.children().forEach(this::visitCellBlock);
            } else {
                visitCellBlock(withoutCellOptions(cell));
            }
        } finally {
            state.nowrap = nowrap;
        }
        builder.append("</div>\n");
    }

    private void visitCellBlock(final Element element) {
        final var options = element instanceof Text text && text.options().containsKey("title") ?
                NormalSubstitutionProgram.project(Map.of("title", text.options().get("title")), text.options()) : Map.<String, String>of();
        visitElement(isInline(element) ? new Paragraph(List.of(element), options) : element);
    }

    // the text, links and inline code of a cell, without a paragraph or a div around them
    private void writeInlineCellContent(final Element content) {
        final boolean nowrap = state.nowrap;
        state.nowrap = true;
        try {
            final var inline = withoutCellOptions(content);
            if (inline instanceof Paragraph p && !sibling.isStyledSpan(p) &&
                    !p.options().containsKey(InlineSource.QUOTED_CODE) && !"m".equals(p.options().get("table-cell-style"))) {
                p.children().forEach(this::visitElement);
            } else {
                // A Paragraph can also be an inline style container. Unwrapping it loses roles and
                // nested styles (including sub/superscript), both in header and body cells.
                visitElement(inline);
            }
        } finally {
            state.nowrap = nowrap;
        }
    }

    // an empty cell with an id or a role of its own still writes them
    private boolean isEmptyCell(final Element cell) {
        return (cell instanceof Paragraph p && p.children().isEmpty() && hasOnlyCellOptions(p)) ||
                (cell instanceof Text t && t.value().isBlank() && hasOnlyCellOptions(t.options()));
    }

    private boolean isInlineCell(final Element cell) {
        return isInline(cell) || (cell instanceof Paragraph p &&
                ("m".equals(p.options().get("table-cell-style")) || hasOnlyCellOptions(p)) &&
                p.children().stream().allMatch(this::isInline));
    }

    // several paragraphs: the parser groups the blocks of a cell in a Paragraph, whose children are then texts and
    // Paragraphs of inline elements; the inline elements of one paragraph hold a Paragraph only with options (a role span)
    private boolean isParagraphGroup(final Element cell) {
        return cell instanceof Paragraph group && hasOnlyCellOptions(group) &&
                group.children().stream().anyMatch(Paragraph.class::isInstance) &&
                group.children().stream().allMatch(child -> isInline(child) ||
                        (child instanceof Paragraph p && p.options().isEmpty() && p.children().stream().allMatch(this::isInline)));
    }

    // a paragraph or a cell made of inline elements only gets a <p>; a conditional block is transparent so its rendered children decide
    protected boolean isInline(final Element element) {
        if (element instanceof Paragraph paragraph &&
                paragraph.options().containsKey(InlineSource.QUOTED_CODE)) {
            return true;
        }
        if (element instanceof ConditionalBlock block) { // through this method, so an override applies inside the block too
            for (final var child : sibling.renderedChildren(block, context())) {
                if (!isInline(child)) {
                    return false;
                }
            }
            return true;
        }
        return sibling.isInline(element);
    }

    // a paragraph with an id or a role of its own, set on an a| cell with a block attribute line, is a block
    private boolean hasOnlyCellOptions(final Paragraph paragraph) {
        return hasOnlyCellOptions(paragraph.options());
    }

    private boolean hasOnlyCellOptions(final Map<String, String> options) {
        if (options.isEmpty()) {
            return true;
        }
        // Count only entries removed by withoutCellOptions, without copying the map or allocating an iterator.
        final int cellOptions = (options.containsKey("colspan") ? 1 : 0) +
                (options.containsKey("rowspan") ? 1 : 0) +
                (options.containsKey("halign") ? 1 : 0) +
                (options.containsKey("valign") ? 1 : 0) +
                ("header".equals(options.get("role")) ? 1 : 0);
        return options.size() == cellOptions;
    }

    // the span, the alignment and the header role of a cell are written on its td or th, not on its content
    private Element withoutCellOptions(final Element element) {
        if (element instanceof Text t) {
            return hasCellOptions(t.options()) ? new Text(t.style(), t.value(), withoutCellOptions(t.options())) : element;
        }
        if (element instanceof Link l) {
            return hasCellOptions(l.options()) ? new Link(l.url(), l.label(), withoutCellOptions(l.options())) : element;
        }
        if (element instanceof Code c) {
            return hasCellOptions(c.options()) ? new Code(c.value(), withoutCellOptions(c.options()), c.inline(), c.lineCallOuts()) : element;
        }
        if (element instanceof Macro m) {
            return hasCellOptions(m.options()) ? new Macro(m.name(), m.label(), withoutCellOptions(m.options()), m.inline()) : element;
        }
        if (element instanceof Paragraph p) {
            return hasCellOptions(p.options()) ? new Paragraph(p.children(), withoutCellOptions(p.options())) : element;
        }
        return element;
    }

    private static final Set<String> CELL_OPTION_KEYS = Set.of("colspan", "rowspan", "halign", "valign");

    private boolean hasCellOptions(final Map<String, String> options) {
        if (options.isEmpty()) {
            return false;
        }
        return options.containsKey("colspan") || options.containsKey("rowspan") ||
                options.containsKey("halign") || options.containsKey("valign") ||
                "header".equals(options.get("role"));
    }

    private Map<String, String> withoutCellOptions(final Map<String, String> options) {
        if (options.isEmpty() || !hasCellOptions(options)) {
            return options;
        }
        final var copy = new HashMap<>(options);
        copy.keySet().removeAll(CELL_OPTION_KEYS);
        if ("header".equals(copy.get("role"))) {
            copy.remove("role");
        }
        return copy;
    }

    /**
     * @param cell   a cell.
     * @param column the specifier of its column, {@link Table#column(int)}, {@code null} when the table has none for it.
     * @return the horizontal alignment of the cell specifier ({@code ^|}), else the one of the column ({@code cols="^"}), else {@code left}.
     */
    protected String cellHalign(final Element cell, final Table.ColumnSpec column) {
        final var halign = getCellOptions(cell).get("halign");
        if (halign != null) {
            return halign;
        }
        return column == null || column.halign() == null ? "left" : column.halign();
    }

    /**
     * @param cell   a cell.
     * @param column the specifier of its column, {@link Table#column(int)}, {@code null} when the table has none for it.
     * @return the vertical alignment of the cell specifier ({@code .^|}), else the one of the column ({@code cols=".^"}),
     * {@code top} by default in HTML5 compatibility mode, {@code null} otherwise.
     */
    protected String cellValign(final Element cell, final Table.ColumnSpec column) {
        final var valign = getCellOptions(cell).get("valign");
        if (valign != null) {
            return valign;
        }
        if (column != null && column.valign() != null) {
            return column.valign();
        }
        return "top";
    }

    /**
     * @param halign the horizontal alignment of a cell, {@link #cellHalign(Element, Table.ColumnSpec)}.
     * @param valign the vertical one, {@link #cellValign(Element, Table.ColumnSpec)}, {@code null} for none.
     * @return the alignment classes of the cell, {@code halign-left} or {@code halign-left valign-middle}.
     */
    protected String alignmentClasses(final String halign, final String valign) {
        return valign == null ? "halign-" + halign : "halign-" + halign + " valign-" + valign;
    }

    // the parser puts the span, the alignment and the style of a cell in the options of its element, whatever it is
    private Map<String, String> getCellOptions(final Element cell) {
        return switch (cell.type()) {
            case TEXT -> ((Text) cell).options();
            case PARAGRAPH -> ((Paragraph) cell).options();
            case CODE -> ((Code) cell).options();
            case UNORDERED_LIST -> ((UnOrderedList) cell).options();
            case ORDERED_LIST -> ((OrderedList) cell).options();
            case DESCRIPTION_LIST -> ((DescriptionList) cell).options();
            case LINK -> ((Link) cell).options();
            case MACRO -> ((Macro) cell).options();
            case LISTING -> ((Listing) cell).options();
            case ADMONITION -> ((Admonition) cell).options();
            case TABLE -> ((Table) cell).options();
            case OPEN_BLOCK -> ((OpenBlock) cell).options();
            case QUOTE -> ((Quote) cell).options();
            case PASS_BLOCK -> ((PassthroughBlock) cell).options();
            case CONDITIONAL_BLOCK -> ((ConditionalBlock) cell).options();
            case SECTION -> ((Section) cell).options();
            case PAGE_BREAK -> ((PageBreak) cell).options();
            case HORIZONTAL_RULE -> ((HorizontalRule) cell).options();
            case FLOATING_TITLE -> ((FloatingTitle) cell).options();
            default -> Map.of();
        };
    }

    /**
     * Renders a macro the renderer has no {@code visitX} method for, as {@link #unknownMacro()} says: fails, writes
     * nothing, or writes the macro as text (escaped, in a paragraph for the block form) as asciidoctor writes a macro no
     * extension registers. A subclass overrides it to render its own macros.
     */
    protected void onMissingMacro(final Macro element) {
        switch (unknownMacro()) {
            case FAIL -> throw new IllegalArgumentException(
                    "Unknown macro '" + element.name() + "' in '" + sibling.macroSource(element) + "', set the attribute " +
                            UNKNOWN_MACRO_ATTRIBUTE + " or Configuration.setUnknownMacro() to 'text' or 'ignore' to render it");
            case IGNORE -> {
                // nothing to write, see UnknownMacro.IGNORE
            }
            case TEXT -> {
                if (element.inline()) {
                    builder.append(escape(sibling.macroSource(element)));
                } else {
                    visitText(new Text(List.of(), sibling.macroSource(element), Map.of()));
                }
            }
        }
    }

    /**
     * @return what to do with a macro the renderer has no method for: the value of {@link #UNKNOWN_MACRO_ATTRIBUTE}
     * in the document, else in the attributes of the configuration, else {@link Configuration#setUnknownMacro(UnknownMacro)}.
     */
    protected UnknownMacro unknownMacro() {
        return sibling.unknownMacro(UNKNOWN_MACRO_ATTRIBUTE, context(), configuration.getUnknownMacro());
    }

    /**
     * @deprecated the parser records where the callouts sit ({@link Code#lineCallOuts()}) so the renderer no longer
     * looks for markers in the code text; kept for subclasses, not called anymore.
     */
    @Deprecated
    protected String highlightCallOuts(final List<CallOut> callOuts, final String value) {
        if (callOuts.isEmpty()) {
            return value;
        }
        var out = value;
        for (int i = 1; i <= callOuts.size(); i++) {
            out = out.replace(" (" + i + ")", " <b class=\"conum\">(" + i + ")</b>");
        }
        return out;
    }

    // as of asciidoctor: plain `(N)` without icons, a conum with font icons, an image otherwise;
    // in the callout list the number has no parentheses
    protected String callOutMarker(final String icons, final int number, final boolean inList) {
        final var label = inList ? Integer.toString(number) : "(" + number + ")";
        if (icons == null) {
            return "<b class=\"conum\">" + label + "</b>";
        }
        if ("font".equals(icons)) {
            return "<i class=\"conum\" data-value=\"" + number + "\"></i><b>" + label + "</b>";
        }
        final var directory = attr("iconsdir", attr("imagesdir", "./images") + "/icons");
        return "<img src=\"" + directory + "/callouts/" + number + "." + attr("icontype", "png") + "\" alt=\"" + number + '"' + voidSlash() + ">";
    }

    /**
     * @return the handler of the icon macros for this document, picked by {@link FontHandlers}: the one the document
     * or the configuration attributes name with {@link FontHandlers#ATTRIBUTE}, else the one of the configuration,
     * else Ruby HTML5 Font Awesome 4 classes.
     */
    protected FontHandler fontHandler() {
        if (fontHandler == null) {
            fontHandler = fontHandlers().resolve(context(), configuration.getFontHandler());
        }
        return fontHandler;
    }

    /**
     * @return the resolver of the built-in handlers, created by the first resolution and never for a renderer that
     * {@link #nested()} gives the handler of its document.
     */
    protected FontHandlers fontHandlers() {
        if (fontHandlers == null) {
            fontHandlers = new FontHandlers() {
                @Override
                protected FontHandler defaultHandler() {
                    return new FontAwesome4Handler();
                }
            };
        }
        return fontHandlers;
    }

    protected String icons() {
        // htmlsyntax/icons are header attributes, constant for the whole document render (never mutated mid-render)
        if (icons == null) {
            icons = attr("icons", state.document() == null ? Map.<String, String>of() : state.document().header().attributes());
        }
        return icons;
    }

    protected String escape(final String name) {
        return HtmlEscaping.INSTANCE.apply(name);
    }

    // Attribute syntax needs escaping, but Unicode URL/id bytes must not become named
    // HTML text entities. Existing source entities keep escape()'s restoration policy.
    private String linkTarget(final String value) {
        StringBuilder result = null;
        int start = 0;
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) > 127) {
                if (result == null) {
                    result = new StringBuilder(value.length());
                }
                result.append(escape(value.substring(start, i))).append(value.charAt(i));
                start = i + 1;
            }
        }
        return result == null ? escape(value) : result.append(escape(value.substring(start))).toString();
    }

    // Quotes are ordinary text in parser-produced code, not attribute delimiters.
    // Escape each source chunk without decoding an authored &quot; entity.
    private String parsedCodeText(final String value) {
        int next = value.indexOf('"');
        if (next < 0) {
            return escape(value);
        }
        final var result = new StringBuilder(value.length());
        int start = 0;
        do {
            result.append(escape(value.substring(start, next))).append('"');
            start = next + 1;
            next = value.indexOf('"', start);
        } while (next >= 0);
        return result.append(escape(value.substring(start))).toString();
    }

    // as of asciidoctor the author mail is a link, a bare one when it is an url
    private String mailLink(final String mail) {
        final var escaped = escape(mail);
        return mail.contains("://") || mail.startsWith("mailto:") ?
                "<a href=\"" + escaped + "\" class=\"bare\">" + escaped + "</a>" :
                "<a href=\"mailto:" + escaped + "\">" + escaped + "</a>";
    }

    private String voidSlash() {
        // htmlsyntax is a header attribute, constant for the whole document render
        if (voidSlash == null) {
            final var attrs = state.document() == null ? Map.<String, String>of() : state.document().header().attributes();
            voidSlash = "xml".equals(attr("htmlsyntax", attrs)) ? "/" : "";
        }
        return voidSlash;
    }

    private String booleanAttr(final String name) {
        // htmlsyntax is a header attribute, constant for the whole document render
        if (xmlSyntax == null) {
            final var attrs = state.document() == null ? Map.<String, String>of() : state.document().header().attributes();
            xmlSyntax = "xml".equals(attr("htmlsyntax", attrs));
        }
        return xmlSyntax ? " " + name + "=\"" + name + "\"" : " " + name;
    }

    protected String attr(final String key, final String defaultValue) {
        return attr(key, key, defaultValue, state.document().header().attributes());
    }

    protected String attr(final String key, final String defaultKey, final String defaultValue, final Map<String, String> mainMap) {
        return mainMap.getOrDefault(key, configuration.getAttributes().getOrDefault(defaultKey, defaultValue));
    }

    protected String attr(final String key, final Map<String, String> defaultMap) {
        return attr(key, key, null, defaultMap);
    }

    // the keep-paragraphs parser attribute keeps a paragraph of one inline element in the blocks of an item;
    // a checklist item and a callout item write that element as without the attribute, with the paragraph options
    protected Element unwrapKeptParagraph(final Element element) {
        if (!(element instanceof Paragraph kept) || kept.children().size() != 1 || sibling.isStyledSpan(kept)) {
            return element;
        }
        final var child = kept.children().get(0);
        if (child instanceof Text t) {
            return new Text(t.style(), t.value(), withParagraphOptions(t.options(), kept));
        }
        if (child instanceof Link l) {
            return new Link(l.url(), l.label(), withParagraphOptions(l.options(), kept));
        }
        if (child instanceof Code c && c.inline()) {
            return new Code(c.value(), withParagraphOptions(c.options(), kept), true, c.lineCallOuts());
        }
        if (child instanceof Macro m && m.inline()) {
            return new Macro(m.name(), m.label(), withParagraphOptions(m.options(), kept), true);
        }
        return element;
    }

    private Map<String, String> withParagraphOptions(final Map<String, String> options, final Paragraph paragraph) {
        if (paragraph.options().isEmpty()) {
            return options;
        }
        final var merged = new HashMap<>(paragraph.options());
        merged.putAll(options);
        return merged;
    }

    protected boolean isList(final Element.ElementType type) {
        return type == UNORDERED_LIST || type == ORDERED_LIST;
    }

    /**
     * @deprecated the texts of cross reference links come from {@link VisitorState#referenceText(String)}, see
     * {@link io.yupiik.asciidoc.renderer.VisitorSibling#plainText(Element, ConditionalBlock.Context)}; kept for subclasses,
     * not called anymore.
     */
    @Deprecated
    protected String extractPlainText(final Element element) {
        if (element instanceof Text t) {
            return t.value();
        }
        if (element instanceof Paragraph p) {
            final var sb = new StringBuilder();
            for (final var child : p.children()) {
                sb.append(extractPlainText(child));
            }
            return sb.toString();
        }
        if (element instanceof Code c) {
            return c.value();
        }
        if (element instanceof Link l) {
            return extractPlainText(l.label());
        }
        if (element instanceof Macro m) {
            return m.label();
        }
        return "";
    }

    /**
     * @deprecated the texts of cross reference links come from {@link VisitorState#referenceText(String)}; kept for subclasses,
     * not called anymore.
     */
    @Deprecated
    protected Map<String, String> buildXrefCatalog(final List<Element> children) {
        final var catalog = new HashMap<String, String>();
        buildXrefCatalog(children, catalog);
        return Map.copyOf(catalog);
    }

    private void buildXrefCatalog(final List<Element> children, final HashMap<String, String> catalog) {
        for (final var child : children) {
            if (child instanceof Section s) {
                final var id = s.options().get("id");
                if (id != null) {
                    catalog.putIfAbsent(id, extractPlainText(s.title()).strip());
                }
                buildXrefCatalog(s.children(), catalog);
            } else if (child instanceof FloatingTitle ft) {
                final var id = ft.options().get("id");
                if (id != null) {
                    catalog.putIfAbsent(id, extractPlainText(ft.title()).strip());
                }
            } else if (child instanceof OpenBlock ob) {
                buildXrefCatalog(ob.children(), catalog);
            } else if (child instanceof Quote q) {
                buildXrefCatalog(q.children(), catalog);
            } else if (child instanceof Paragraph p) {
                final var id = p.options().get("id");
                if (id != null) {
                    catalog.putIfAbsent(id, extractPlainText(p).strip());
                }
            }
        }
    }

    /**
     * @deprecated the texts of cross reference links come from {@link VisitorState#referenceText(String)}; kept for subclasses,
     * not called anymore.
     */
    @Deprecated
    protected void ensureXrefCatalog() {
        if (state.xrefCatalog == null && state.document() != null) {
            state.xrefCatalog = buildXrefCatalog(state.document().body().children());
        }
    }

    private void release() {
        headings = null;
        state.close();
        icons = null; // per-document caches, see visit()
        voidSlash = null;
        xmlSyntax = null;
        fontHandler = null;
        if (resolver != null) {
            resolver.close();
        }
    }

    private void visitAsAdmonition(final Admonition.Level level, final OpenBlock element) {
        var options = element.options();
        final var id = sibling.id(options);
        if (id != null && options.get("id") == null) { // written in the style, [NOTE#id]
            final var withId = new HashMap<>(options);
            withId.put("id", id);
            options = withId;
        }
        visitAdmonition(new Admonition(
                level, element.children().size() == 1 ?
                element.children().get(0) :
                new Paragraph(element.children(),
                        element.options().size() == 1 ?
                                Map.of() :
                                element.options().entrySet().stream()
                                        .filter(it -> !"".equals(it.getKey()))
                                        .collect(toMap(Map.Entry::getKey, Map.Entry::getValue))),
                options));
    }

    /**
     * The attribute holding an {@link UnknownMacro} value, in any case: {@code
     * :yupiik-renderer-asciidoctorlikehtml-unknownMacro: text}.
     */
    public static final String UNKNOWN_MACRO_ATTRIBUTE = "yupiik-renderer-asciidoctorlikehtml-unknownMacro";

    @Getter
    public static class Configuration {
        private String sectionTag = "div";
        private boolean sectionIdOnTitle = true;
        private boolean dataUriForAscii2Svg = true;
        private boolean skipSectionBody = false;
        private boolean skipGlobalContentWrapper = false;
        private boolean supportDataAttributes = true;
        private DataResolver resolver;
        private Path assetsBase;
        private Map<String, String> attributes = Map.of();
        private UnknownMacro unknownMacro = UnknownMacro.TEXT;
        private FontHandler fontHandler;

        /**
         * @param fontHandler writes the classes of the {@code <i>} tag of an icon macro for the icon font the site
         *                    loads, when neither the document nor the attributes name one with {@link FontHandlers#ATTRIBUTE};
         *                    {@link FontAwesome4Handler} when unset.
         * @return this.
         */
        public Configuration setFontHandler(final FontHandler fontHandler) {
            this.fontHandler = fontHandler;
            return this;
        }

        /**
         * @param unknownMacro what the renderer does with a macro it has no method for, {@link UnknownMacro#TEXT} by
         *                     default, as asciidoctor writes a macro no extension registers; the attribute
         *                     {@link #UNKNOWN_MACRO_ATTRIBUTE} wins over it when set.
         * @return this.
         */
        public Configuration setUnknownMacro(final UnknownMacro unknownMacro) {
            this.unknownMacro = unknownMacro;
            return this;
        }

        public Configuration setDataUriForAscii2Svg(final boolean dataUriForAscii2Svg) {
            this.dataUriForAscii2Svg = dataUriForAscii2Svg;
            return this;
        }

        public Configuration setSectionTag(final String sectionTag) {
            this.sectionTag = sectionTag;
            return this;
        }

        /**
         * @param sectionIdOnTitle {@code true} writes the id of a section on its title tag ({@code h2}...) as asciidoctor does,
         *                         {@code false} writes it on the section tag.
         * @return this.
         */
        public Configuration setSectionIdOnTitle(final boolean sectionIdOnTitle) {
            this.sectionIdOnTitle = sectionIdOnTitle;
            return this;
        }

        public Configuration setSkipGlobalContentWrapper(final boolean skipGlobalContentWrapper) {
            this.skipGlobalContentWrapper = skipGlobalContentWrapper;
            return this;
        }

        public Configuration setSkipSectionBody(final boolean skipSectionBody) {
            this.skipSectionBody = skipSectionBody;
            return this;
        }

        /**
         * @param supportDataAttributes should {@code data-xxx} attributes be forwarded on div level.
         * @return this.
         */
        public Configuration setSupportDataAttributes(final boolean supportDataAttributes) {
            this.supportDataAttributes = supportDataAttributes;
            return this;
        }

        public Configuration setResolver(final DataResolver resolver) {
            this.resolver = resolver;
            return this;
        }

        public Configuration setAssetsBase(final Path assetsBase) {
            this.assetsBase = assetsBase;
            return this;
        }

        public Configuration setAttributes(final Map<String, String> attributes) {
            this.attributes = attributes;
            return this;
        }
    }

    /**
     * The state of a rendering: what {@link VisitorState} keeps for every renderer, the document, its index and the
     * footnotes, plus the flags of the HTML output.
     */
    protected static class State extends VisitorState implements AutoCloseable {
        protected List<Element> currentChain = null;
        protected boolean hasStem = false;
        protected boolean nowrap = false;
        protected boolean sawPreamble = false;
        protected boolean inCallOut = false;
        protected boolean inTableHeaderRow = false;
        protected int indexTermCount = 0;
        protected final Map<String, Integer> counters = new HashMap<>();
        // Keep the protected integer counter hook intact; only non-integer/large modern values live here.
        private final Map<String, String> extendedCounters = new HashMap<>();
        private final Set<String> inlineCounterNames = new HashSet<>();
        protected final Map<Integer, Integer> sectionNumberCounters = new HashMap<>();

        // Indicates that we currently are visiting a link wrapping an element (like an image)
        protected boolean visitingWrapperLink = false;

        protected final List<Element> lastElement = new ArrayList<>(4);

        // Catalog of id → title for xref resolution
        protected Map<String, String> xrefCatalog = null;

        protected State(final VisitorSibling sibling, final ConditionalBlock.Context fallback) {
            super(sibling, fallback);
        }

        @Override
        public void visitBody(final Body body) { // the footnotes start with the body
            resetFootnotes();
            indexedBody = body; // the walk itself is lazy: it runs on the first read that needs it
        }

        @Override
        public void close() {
            visit(EMPTY_DOCUMENT); // forgets the document, its index and its footnotes
            currentChain = null;
            sawPreamble = false;
            inCallOut = false;
            inTableHeaderRow = false;
            lastElement.clear();
            indexTermCount = 0;
            counters.clear();
            extendedCounters.clear();
            inlineCounterNames.clear();
            sectionNumberCounters.clear();
        }

        protected void stackChain(final List<Element> next, final Runnable run) {
            final var current = currentChain;
            try {
                currentChain = next;
                run.run();
            } finally {
                currentChain = current;
            }
        }

        // the children of an element which writes nothing of its own render in its place: it leaves the element stack
        // while they are visited, so they see its parent as theirs
        protected void stackChainInPlaceOf(final Element element, final List<Element> children, final Runnable run) {
            final int top = lastElement.size() - 1;
            final boolean stacked = top >= 0 && lastElement.get(top) == element;
            if (stacked) {
                lastElement.remove(top);
            }
            try {
                stackChain(children, run);
            } finally {
                if (stacked) {
                    lastElement.add(element);
                }
            }
        }
    }
}
