/*
 * Copyright (c) 2020 - Yupiik SAS - https://www.yupiik.com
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
package io.yupiik.tools.minisite;

import io.yupiik.fusion.framework.handlebars.helper.SafeString;
import io.yupiik.tools.minisite.action.builtin.LlmEmbeddingGenerator;
import io.yupiik.tools.minisite.handlebars.Handlebars;
import io.yupiik.tools.minisite.language.Asciidoc;
import lombok.RequiredArgsConstructor;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Collections.emptyList;
import static java.util.Comparator.comparing;
import static java.util.Locale.ROOT;
import static java.util.Map.entry;
import static java.util.Objects.requireNonNull;
import static java.util.Optional.of;
import static java.util.Optional.ofNullable;
import static java.util.function.Function.identity;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toMap;

public class MiniSite implements Runnable {
    private static final String DEFAULT_LOGO = "images/logo.svg";
    private static final String DEFAULT_THEME_CSS = "css/theme.css";

    private final MiniSiteConfiguration configuration;
    private final ReadingTimeComputer readingTimeComputer = new ReadingTimeComputer();
    private final Gravatar gravatar = new Gravatar();
    private final Pattern linkTitleReplacement = Pattern.compile("[\"\n]");
    private final Urlifier urlifier = new Urlifier();
    private final Handlebars handlebars;

    // default theme fragments shipped on classpath under yupiik-tools-maven-plugin/minisite/_partials/
    private static final List<String> DEFAULT_THEME_PARTIALS = List.of(
            "search", "searchModal", "blogLink", "highlightJs", "highlightJsCss", "llmChatCss", "llmChatScripts");

    public MiniSite(final MiniSiteConfiguration configuration) {
        this.configuration = configuration;
        this.configuration.fixConfig();
        this.handlebars = new Handlebars(discoverPartials(), Map.of(
                "gravatar", ctx -> ofNullable(Handlebars.single(ctx)).map(String::valueOf)
                        .map(it -> gravatar.toUrl(configuration.getGravatar(), it))
                        .<Object>map(SafeString::new).orElse("")));
    }

    private record PageRef(String location, String name) {
    }

    private static Predicate<PageRef> ignoredPage(final String pattern) {
        final Predicate<String> matcher;
        if (pattern.startsWith("regex:")) {
            matcher = Pattern.compile(pattern.substring("regex:".length())).asMatchPredicate();
        } else if (pattern.startsWith("prefix:")) {
            final String value = pattern.substring("prefix:".length());
            matcher = s -> s.startsWith(value);
        } else {
            matcher = pattern::equals;
        }
        // a slash in the value targets the (target-relative, '/'-normalized) location, otherwise the file name
        return pattern.contains("/") ?
                ref -> matcher.test(ref.location()) :
                ref -> matcher.test(ref.name());
    }

    @Override
    public void run() {
        executePreActions();
        if (configuration.isSkipRendering()) {
            configuration.getAsciidoctorConfiguration().info().accept("Rendering (and upload) skipped");
            return;
        }

        final Object options = createOptions();
        configuration.getAsciidoc().withInstance(configuration.getAsciidoctorConfiguration(), a -> {
            executeInMinisiteClassLoader(() -> doRender(a, options));
            return null;
        });
    }

    public void executeInMinisiteClassLoader(final Runnable task) {
        final Thread thread = Thread.currentThread();
        final ClassLoader old = thread.getContextClassLoader();
        try {
            thread.setContextClassLoader(MiniSite.class.getClassLoader());
            task.run();
        } finally {
            thread.setContextClassLoader(old);
        }
    }

    public void executePreActions() {
        if (configuration.getPreActions() == null || configuration.getPreActions().isEmpty()) {
            return;
        }
        final ActionExecutor executor = new ActionExecutor();
        final Thread thread = Thread.currentThread();
        final ClassLoader parentLoader = thread.getContextClassLoader();
        final Supplier<ClassLoader> actionClassLoader = configuration.getActionClassLoader();
        final ClassLoader classLoader = ofNullable(actionClassLoader.get())
                .orElseGet(Thread.currentThread()::getContextClassLoader);
        try {
            thread.setContextClassLoader(classLoader);
            configuration.getPreActions().forEach(it -> executor.execute(it, configuration.getSource(), configuration.getTarget()));
        } finally {
            if (URLClassLoader.class.isInstance(classLoader) && actionClassLoader != null) {
                try {
                    URLClassLoader.class.cast(classLoader).close();
                } catch (final IOException e) {
                    configuration.getAsciidoctorConfiguration().error().accept(e.getMessage());
                }
            }
            thread.setContextClassLoader(parentLoader);
        }
    }

    protected Consumer<Function<Page, String>> render(final Page page, final Path html,
                                                      final Asciidoc.AsciidocInstance asciidoctor, final Object options,
                                                      final boolean withLeftMenuIfConfigured,
                                                      final Map<Page, Path> files,
                                                      final Map<Path, Supplier<String>> leftMenus,
                                                      final Function<String, String> postProcessor,
                                                      final Function<String, String> customInterpolations,
                                                      final Function<Page, String> footerNavTemplate) {
        final Path templates = getTemplatesDir();
        final String titleTemplate = findPageTemplate(templates, "page-title");
        final String contentTemplate = findPageTemplate(templates, "page-content");
        return template -> {
            try {
                final Map<String, String> attrs = new HashMap<>(Map.of("minisite-passthrough", "true"));
                attrs.putAll(page.attributes);
                final String title = ofNullable(page.title)
                        .map(t -> {
                            final Map<String, Object> titleModel = buildInterpolationModel(page, asciidoctor, options, null);
                            titleModel.put("title", t);
                            return handlebars.render(titleTemplate, titleModel);
                        })
                        .orElse("");
                final Map<String, Object> bodyModel = buildInterpolationModel(page, asciidoctor, options, customInterpolations);
                bodyModel.put("title", title);
                bodyModel.put("pageFooterNav", footerNavTemplate.apply(page));
                final String body = handlebars.render(contentTemplate, bodyModel);
                final String content = template.apply(new Page(
                        '/' + configuration.getTarget().relativize(html).toString().replace(File.separatorChar, '/'),
                        ofNullable(page.title).orElseGet(() -> getTitle(options)),
                        attrs, body));
                final String rendered;
                if (configuration.isTemplateAddLeftMenu() && withLeftMenuIfConfigured && content.contains("<minisite-menu-placeholder/>")) {
                    final Supplier<String> own = leftMenus.get(html); // the page defines its menu with minisite-menu-<position> attributes
                    rendered = content.replace("<minisite-menu-placeholder/>", own != null ? own.get() : leftMenu(files, page));
                } else if (configuration.isTemplateAddLeftMenu()) {
                    rendered = dropLeftMenu(content);
                } else {
                    rendered = content;
                }
                Files.writeString(html, postProcessor.apply(rendered));
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
        };
    }

    protected String findPageTemplate(final Path templates, final String name) {
        return requireNonNull(findTemplate(templates, name + ".hb"), "can't find " + name + " template")
                .collect(joining("\n"));
    }

    protected Path getTemplatesDir() {
        return configuration.getSource().resolve("templates");
    }

    /**
     * Deduces the handlebars partials from the theme directory and the configuration.
     * Partials are resolved from:
     * <ul>
     *   <li>the {@code templateExtensionPoints} configuration entries (keys are the partial names);</li>
     *   <li>the {@code _partials} folder of the theme {@code templates} directory (each {@code *.hb} file
     *       is a partial named after its file name without the {@code .hb} extension).</li>
     * </ul>
     *
     * @return the partials map (name to template content).
     */
    protected Map<String, String> discoverPartials() {
        final Map<String, String> partials = new HashMap<>(configuration.getTemplateExtensionPoints());
        // theme / classpath default fragments (site override wins via findTemplate ordering)
        DEFAULT_THEME_PARTIALS.forEach(name -> ofNullable(findTemplate(getTemplatesDir(), "_partials/" + name + ".hb"))
                .map(s -> s.collect(joining("\n")))
                .ifPresent(content -> partials.put(name, content)));
        partials.putAll(loadThemePartials("_partials"));
        partials.putAll(loadThemePartials("extension-points"));
        return partials;
    }

    private Map<String, String> loadThemePartials(final String folder) {
        final Path dir = getTemplatesDir().resolve(folder);
        if (!Files.isDirectory(dir)) {
            return Map.of();
        }
        try (final Stream<Path> files = Files.list(dir)) {
            return files
                    .filter(it -> it.getFileName().toString().endsWith(".hb"))
                    .collect(toMap(
                            it -> partialName(it.getFileName()),
                            it -> ofNullable(findTemplate(getTemplatesDir(), folder + '/' + it.getFileName()))
                                    .map(s -> s.collect(joining("\n")))
                                    .orElse("")));
        } catch (final IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private String partialName(final Path filename) {
        final String name = filename.toString();
        return name.endsWith(".hb") ? name.substring(0, name.length() - 3) : name;
    }

    protected String getIcon(final Page it) {
        return of(it)
                .flatMap(p -> isBlogPage(p) ?
                        findFirstBlogCategoryIcon(p) :
                        ofNullable(p.attributes.get("minisite-index-icon"))
                                .map(String::valueOf))
                .map(this::toIcon)
                .orElse("fas fa-download");
    }

    protected Optional<String> findFirstBlogCategoryIcon(final Page p) {
        return ofNullable(getPageCategories(p))
                .map(String::valueOf)
                .map(this::parseCsv)
                .flatMap(cats -> cats
                        .map(c -> {
                            final Map<String, MiniSiteConfiguration.BlogCategoryConfiguration> customizations = configuration.getBlogCategoriesCustomizations();
                            return ofNullable(customizations.get(c))
                                    // for complex names (with slashes or so) we normalize it to make it conf friendly)
                                    .orElseGet(() -> customizations.get(toClassName(c)));
                        })
                        .filter(Objects::nonNull)
                        .map(MiniSiteConfiguration.BlogCategoryConfiguration::getIcon)
                        .filter(Objects::nonNull)
                        .findFirst());
    }

    protected Object getPageCategories(final Page p) {
        return p.attributes.get("minisite-blog-categories");
    }

    protected String toIcon(final String i) {
        if (i.startsWith("fa") && i.contains(" ")) { // fa fa-blog, fas fa-home: the classes as written
            return i;
        }
        return i.startsWith("fa-") ? "fas " + i : "fas fa-" + i;
    }

    protected String getTitle(final Page it) {
        return ofNullable(it.attributes.get("minisite-index-title")).map(String::valueOf).orElse(it.title);
    }

    protected String leftMenu(final Map<Page, Path> files) {
        return leftMenu(files, null);
    }

    /**
     * Renders the left menu. When {@code currentPage} is provided the matching item is marked active in the
     * handlebars model ({@code active=true}), which enables per-page menu templates (e.g. highlight the current page)
     * without a second write pass over all rendered files.
     *
     * @param files       the rendered pages to draw the menu from.
     * @param currentPage the page currently rendered, or {@code null} for a static (global) menu.
     */
    protected String leftMenu(final Map<Page, Path> files, final Page currentPage) {
        final var templatesDir = getTemplatesDir();
        final var template = findPageTemplate(templatesDir, "left-menu");
        final var itemTemplate = findPageTemplate(templatesDir, "left-menu-item");
        final var output = configuration.getTarget();
        final var listItems = findIndexPages(files).map(it -> toMenuItem(output, it, itemTemplate, currentPage)).collect(joining());
        return handlebars.render(template, Map.of("listItems", listItems));
    }

    /**
     * Builds the left menu of the pages defining one with {@code minisite-menu-<position>} attributes, read from the
     * page attributes, else from the configuration attributes, attribute by attribute.
     * A page without {@code minisite-menu-1} keeps the menu of {@link #leftMenu(Map)}, built from the {@code minisite-index}
     * attributes, whose template model has {@code listItems} only.
     * The entries are built once the page index is complete, since an entry reads the title and the icon of its page, and
     * each page renders its menu when {@link #render} writes it in its {@code <minisite-menu-placeholder/>}, so the rendering
     * runs on the page workers; the other pages get the legacy menu.
     *
     * @param files       the pages and their output file.
     * @param pagesByPath the pages by relative path.
     * @return the rendering of the menu of each page defining one, by output file.
     */
    protected Map<Path, Supplier<String>> leftMenus(final Map<Page, Path> files, final Map<String, Page> pagesByPath) {
        final Path templatesDir = getTemplatesDir();
        final String template = findPageTemplate(templatesDir, "left-menu");
        final String itemTemplate = findPageTemplate(templatesDir, "left-menu-item");
        final boolean nestedEntriesRendered = !template.contains("listItems") || itemTemplate.contains("children") || itemTemplate.contains("items");
        final Map<String, Object> globalAttributes = ofNullable(configuration.getAttributes()).orElseGet(Map::of);
        final String siteBase = menuSiteBase();
        final Map<Map.Entry<String, List<MenuEntry>>, List<Map<String, Object>>> models = new HashMap<>(); // the pages sharing a menu build its items once
        final Map<Path, Supplier<String>> menus = new HashMap<>();
        final List<String> legacy = new ArrayList<>();
        boolean nestedEntriesDropped = false;
        for (final Map.Entry<Page, Path> file : files.entrySet()) {
            final Page page = file.getKey();
            if (isBlogPage(page)) { // blog pages have no left menu
                continue;
            }
            final Function<String, String> attributes = name -> { // the page attributes win over the configuration ones
                final String local = page.attributes.get(name);
                if (local != null) {
                    return local;
                }
                final Object global = globalAttributes.get(name);
                return global == null ? null : String.valueOf(global);
            };
            final List<MenuEntry> entries = readMenuEntries(attributes, "minisite-menu-");
            if (entries.isEmpty()) {
                legacy.add(page.relativePath);
                continue;
            }
            if (!nestedEntriesRendered && !nestedEntriesDropped) {
                nestedEntriesDropped = hasChildren(entries);
            }
            final String prefix = attributes.apply("minisite-left-menu-prefix");
            final Map.Entry<String, List<MenuEntry>> menu = entry(withoutTrailingSlash(prefix == null ? "" : prefix.trim()), entries);
            final List<Map<String, Object>> items = models.computeIfAbsent(menu, key -> {
                final List<Map<String, Object>> built = menuItems(key.getValue(), key.getKey(), siteBase, pagesByPath);
                leftMenu(built, "", siteBase, template, itemTemplate); // a broken template fails here, before the parallel rendering
                return built;
            });
            menus.put(file.getValue(), () -> leftMenu(items, page.relativePath, siteBase, template, itemTemplate));
        }
        if (nestedEntriesDropped) {
            configuration.getAsciidoctorConfiguration().warn().accept(
                    "The left-menu-item template writes neither {{{children}}} nor the items, the nested menu entries are not rendered");
        }
        if (!legacy.isEmpty()) {
            final List<Map.Entry<Page, Path>> indexPages = findIndexPages(files).collect(toList());
            if (!indexPages.isEmpty()) {
                final StringBuilder asciidoc = new StringBuilder(); // the attributes giving the legacy menu, titles and icons come from the pages
                for (int i = 0; i < indexPages.size(); i++) {
                    final Page page = indexPages.get(i).getKey();
                    asciidoc.append(":minisite-menu-").append(i + 1).append(": ").append(page.relativePath).append('\n')
                            .append(":minisite-menu-").append(i + 1).append("-title: ").append(getTitle(page)).append('\n')
                            .append(":minisite-menu-").append(i + 1).append("-icon: ").append(getIcon(page)).append('\n');
                }
                configuration.getAsciidoctorConfiguration().warn().accept(
                        "The left menu built from the minisite-index attributes is deprecated.\n" +
                                "These pages no longer define their left menu with minisite-menu attributes and should be migrated; " +
                                "the full new syntax is at the end of this message:\n" +
                                legacy.stream().sorted().map(it -> "- " + it).collect(joining("\n")) +
                                "\n\nTo apply the migration, add these attributes to the minisite configuration " +
                                "or to a file included in the header of each page:\n\nAsciidoc:\n" +
                                asciidoc);
            }
        }
        return menus;
    }

    private boolean hasChildren(final List<MenuEntry> entries) {
        for (final MenuEntry entry : entries) {
            if (!entry.children().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reads the entries {@code <prefix>1}, {@code <prefix>2}, ... until a missing one, each with its {@code -title},
     * its {@code -icon} and the entries under it ({@code <prefix>1-1}, {@code <prefix>1-2}, ...). A gap in the numbering ends the list.
     *
     * @param attributes the attribute lookup.
     * @param prefix     the attribute name before the position, {@code minisite-menu-} at the top level.
     * @return the entries, in the order of their position.
     */
    protected List<MenuEntry> readMenuEntries(final Function<String, String> attributes, final String prefix) {
        final List<MenuEntry> entries = new ArrayList<>();
        for (int i = 1; ; i++) {
            final String name = prefix + i;
            final String target = attributes.apply(name);
            if (target == null) {
                return entries;
            }
            entries.add(new MenuEntry(
                    target.trim(), attributes.apply(name + "-title"), attributes.apply(name + "-icon"),
                    readMenuEntries(attributes, name + "-")));
        }
    }

    /**
     * Builds the models of the entries of a menu, each one being the model of
     * {@link #toMenuItem(MenuEntry, String, String, Map, Function)}, shared by the pages using the menu.
     *
     * @param entries      the entries of the menu.
     * @param prefix       the {@code minisite-left-menu-prefix} attribute without its trailing slash, or an empty string.
     * @param siteBase     the site base without its trailing slash.
     * @param pagesByPath  the pages of the site by path.
     * @return the models of the entries.
     */
    protected List<Map<String, Object>> menuItems(final List<MenuEntry> entries, final String prefix, final String siteBase,
                                                  final Map<String, Page> pagesByPath) {
        final List<Map<String, Object>> items = new ArrayList<>(entries.size());
        for (final MenuEntry entry : entries) {
            items.add(toMenuItem(entry, prefix, siteBase, pagesByPath, this::getIcon));
        }
        return items;
    }

    /**
     * Renders the left menu of a page. The {@code left-menu} template gets {@code siteBase}, the entries as {@code items},
     * and {@code listItems}, the entries rendered with the {@code left-menu-item} template when the template reads it.
     * The entry of the page has {@code active} set to {@code true}, as the legacy menu does, and a template tests it with
     * {@code {{#if active}}...{{/if}}}.
     *
     * @param items        the models of the entries, shared by the pages using the menu.
     * @param pagePath     the path of the page the menu is rendered for, from the site root ({@code /docs/child.html}).
     * @param siteBase     the site base without its trailing slash.
     * @param template     the {@code left-menu} template.
     * @param itemTemplate the {@code left-menu-item} template.
     * @return the rendered menu.
     */
    protected String leftMenu(final List<Map<String, Object>> items, final String pagePath, final String siteBase,
                              final String template, final String itemTemplate) {
        final List<Map<String, Object>> pageItems = withActive(items, pagePath, itemTemplate);
        final Map<String, Object> model = new HashMap<>();
        model.put("siteBase", siteBase);
        model.put("items", pageItems);
        model.put("listItems", (Supplier<String>) () -> renderMenuItems(pageItems, itemTemplate));
        return handlebars.render(template, model);
    }

    /**
     * Copies the models of the entries for one page, each copy carrying {@code active}, {@code true} for the entry whose
     * {@code path} is the path of the page, at every level, and {@code children} rendering the copies of the entries under it.
     *
     * @param items    the shared models of the entries.
     * @param pagePath the path of the page the menu is rendered for, from the site root.
     * @param template the {@code left-menu-item} template.
     * @return the copied models.
     */
    protected List<Map<String, Object>> withActive(final List<Map<String, Object>> items, final String pagePath, final String template) {
        final List<Map<String, Object>> copies = new ArrayList<>(items.size());
        for (final Map<String, Object> item : items) {
            final Map<String, Object> copy = new HashMap<>(item);
            @SuppressWarnings("unchecked")
            final List<Map<String, Object>> children = withActive((List<Map<String, Object>>) item.get("items"), pagePath, template);
            copy.put("active", pagePath.equals(item.get("path")));
            copy.put("items", children);
            copy.put("children", childrenList(children, template));
            copies.add(copy);
        }
        return copies;
    }

    /**
     * @param children the models of the entries under one entry.
     * @param template the {@code left-menu-item} template.
     * @return the {@code children} value of the entry: the nested list, rendered when the template reads it.
     */
    protected Supplier<String> childrenList(final List<Map<String, Object>> children, final String template) {
        return () -> children.isEmpty() ? "" : "<ul>\n" + renderMenuItems(children, template) + "</ul>\n";
    }

    /**
     * @return the site base without its trailing slash, so that a path starting with a slash can follow it.
     */
    protected String menuSiteBase() {
        final String siteBase = configuration.getSiteBase();
        return siteBase == null ? "" : withoutTrailingSlash(siteBase);
    }

    protected String withoutTrailingSlash(final String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    /**
     * Builds the model of one entry: the model of the page it links to, with
     * {@code path} (the prefix and the target, with {@code .html} when the page is found that way, or the URL as written),
     * {@code siteBase} (empty for an entry linked as written), {@code href} ({@code siteBase} then {@code path}),
     * {@code text}, {@code title} and {@code icon}, and {@code items}, the models of the entries under it;
     * {@link #withActive(List, String, String)} adds {@code active} and {@code children} for the {@code left-menu-item} template.
     * An entry starting with a slash is a path from the site root, so it gets the site base and the prefix, and names
     * its page with or without {@code .html} ({@code /} and {@code /docs/} name the {@code index.html} there); any other
     * entry ({@code https://...}) is linked as written.
     *
     * @param entry       the entry.
     * @param prefix      the {@code minisite-left-menu-prefix} attribute without its trailing slash, or an empty string.
     * @param siteBase    the site base without its trailing slash.
     * @param pagesByPath the pages of the site by path.
     * @param defaultIcon the icon of an entry without {@code -icon}: the icon of its page at the top level, none below nor for a target which is not a page.
     * @return the model.
     */
    protected Map<String, Object> toMenuItem(final MenuEntry entry, final String prefix, final String siteBase,
                                             final Map<String, Page> pagesByPath, final Function<Page, String> defaultIcon) {
        final boolean fromRoot = entry.target().startsWith("/");
        final String written = fromRoot ? prefix + entry.target() : entry.target();
        final Page asWritten = pagesByPath.get(written);
        // /getting-started names /getting-started.html and /docs/ names /docs/index.html
        final String completed = written.endsWith("/") ? written + "index.html" : written + ".html";
        final Page withExtension = asWritten == null ? pagesByPath.get(completed) : null;
        final String path = withExtension == null ? written : completed;
        final Page target = asWritten != null ? asWritten : withExtension;
        final String text = entry.title() != null ? entry.title() : target != null ? getTitle(target) : entry.target();
        final Page page = target != null ? target : new Page(path, text, Map.of(), null);
        final List<Map<String, Object>> children = new ArrayList<>(entry.children().size());
        for (final MenuEntry child : entry.children()) {
            children.add(toMenuItem(child, prefix, siteBase, pagesByPath, it -> ""));
        }
        final Map<String, Object> model = buildInterpolationModel(page, null, null, k -> null);
        model.put("title", toLinkTitle(page));
        model.put("text", text);
        final String base = fromRoot ? siteBase : ""; // an entry linked as written gets no site base
        model.put("path", path);
        model.put("siteBase", base);
        model.put("href", base + path);
        model.put("icon", entry.icon() != null ? toIcon(entry.icon()) : target != null ? defaultIcon.apply(target) : "");
        model.put("items", children);
        return model;
    }

    protected String renderMenuItems(final List<Map<String, Object>> items, final String template) {
        final StringBuilder out = new StringBuilder();
        for (final Map<String, Object> item : items) {
            out.append(handlebars.render(template, item));
        }
        return out.toString();
    }

    protected String toMenuItem(final Path output, final Map.Entry<Page, Path> it, final String template) {
        return toMenuItem(output, it, template, null);
    }

    protected String toMenuItem(final Path output, final Map.Entry<Page, Path> it, final String template, final Page currentPage) {
        final var model = buildInterpolationModel(it.getKey(), null, null, k -> null);
        model.put("title", toLinkTitle(it.getKey()));
        model.put("text", getTitle(it.getKey()));
        final String siteBase = menuSiteBase();
        final String path = '/' + output.relativize(it.getValue()).toString().replace(File.separatorChar, '/');
        model.put("path", path);
        model.put("siteBase", siteBase);
        model.put("href", siteBase + path);
        model.put("active", currentPage != null && Objects.equals(currentPage.relativePath, it.getKey().relativePath));
        return handlebars.render(template, model);
    }

    protected String toLinkTitle(final Page page) {
        if (page.title == null) {
            return "";
        }
        return linkTitleReplacement.matcher(page.title).replaceAll(" ");
    }

    /**
     * Logic there is to use attributes to find {@code minisite-index} attributes.
     * The value is an integer to sort the pages.
     * Then all these pages (others are ignored) are added on index page.
     *
     * @param htmls          pages.
     * @param template       mapper from a page meta to html.
     * @param blogCategories available categories for blog part.
     * @param options
     * @return the index.html content.
     */
    protected String generateIndex(final Map<Page, Path> htmls, final Function<Page, String> template,
                                   final boolean hasBlog, final List<String> blogCategories, final Object options) {
        final Path output = configuration.getTarget();
        final Path templatesDir = getTemplatesDir();
        final String itemTemplate = findPageTemplate(templatesDir, "index-item");
        final String contentTemplate = findPageTemplate(templatesDir, "index-content");
        final String indexText = getIndexText(options);
        final String indexContent = (hasBlog ?
                Stream.concat(
                        findIndexPages(htmls),
                        Stream.concat(
                                configuration.isAddIndexRegistrationPerCategory() ? blogCategories.stream()
                                        .sorted(Comparator.<String, Integer>comparing(c -> {
                                            final MiniSiteConfiguration.BlogCategoryConfiguration configuration = this.configuration.getBlogCategoriesCustomizations().get(toClassName(c));
                                            return configuration == null ? -1 : configuration.getOrder();
                                        }).thenComparing(identity()))
                                        .map(category -> {
                                            final MiniSiteConfiguration.BlogCategoryConfiguration categoryConf = this.configuration.getBlogCategoriesCustomizations().get(toClassName(category));
                                            final String link = "blog/category/" + toUrlName(category) + "/page-1.html";
                                            return Map.entry(
                                                    new Page(
                                                            "/" + link,
                                                            "Blog",
                                                            Map.of(
                                                                    "minisite-keywords", "Blog, " + indexText + ", " + category,
                                                                    "minisite-blog-categories", category,
                                                                    "minisite-index-icon", toIcon(ofNullable(categoryConf).map(MiniSiteConfiguration.BlogCategoryConfiguration::getIcon).orElse("fa fa-blog")),
                                                                    "minisite-index-title", ofNullable(categoryConf).map(MiniSiteConfiguration.BlogCategoryConfiguration::getHomePageName).orElse(category),
                                                                    "minisite-index-description", ofNullable(categoryConf).map(MiniSiteConfiguration.BlogCategoryConfiguration::getDescription).orElseGet(() -> category + " category.")),
                                                            null),
                                                    output.resolve(link));
                                        }) :
                                        Stream.empty(),
                                // add blog last for now
                                Stream.of(
                                        Map.entry(
                                                new Page(
                                                        "/blog/index.html",
                                                        "Blog",
                                                        Map.of(
                                                                "minisite-keywords", "Blog, " + indexText,
                                                                "minisite-index-icon", "fa fa-blog",
                                                                "minisite-index-title", "Blog",
                                                                "minisite-index-description", configuration.isAddIndexRegistrationPerCategory() ?
                                                                        "All posts." : "Blogging area."),
                                                        null),
                                                output.resolve("blog/index.html"))))) :
                findIndexPages(htmls))
                .map(p -> {
                    final Map<String, Object> itemModel = buildInterpolationModel(p.getKey(), null, null, k -> null);
                    itemModel.put("href", configuration.getSiteBase() + '/' + output.relativize(p.getValue()));
                    itemModel.put("title", getTitle(p.getKey()));
                    return handlebars.render(itemTemplate, itemModel);
                })
                .collect(joining(""));

        final Map<String, Object> contentModel = new HashMap<>();
        contentModel.put("title", indexText +
                (!indexText.toLowerCase(Locale.ROOT).endsWith("documentation") && !configuration.isSkipIndexTitleDocumentationText() ?
                        " Documentation" : ""));
        contentModel.put("subTitle", getIndexSubTitle(options));
        contentModel.put("content", indexContent);

        final String content = dropLeftMenu(
                template.apply(new Page(
                        "/index.html",
                        ofNullable(configuration.getTitle()).orElse("Index"), Map.of(
                        "minisite-keywords", indexText,
                        "minisite-passthrough", "true"),
                        handlebars.render(contentTemplate, contentModel))));
        return dropRightColumn(content);
    }

    protected String getDefaultInterpolation(final String key, final Page page,
                                             final Asciidoc.AsciidocInstance asciidoctor, final Object options,
                                             final Function<String, String> customInterpolations) {
        final int idx = key.lastIndexOf('?');
        if (idx < 0) {
            return getDefaultInterpolation(key, page, asciidoctor, options, false, customInterpolations);
        }
        final Map<String, String> params = Stream.of(key.substring(idx + 1).split("&"))
                .map(it -> it.split("="))
                .collect(toMap(it -> it[0], it -> it[1]));
        final boolean ignoreErrors = Boolean.parseBoolean(params.getOrDefault("ignoreErrors", "false"));
        try {
            return getDefaultInterpolation(
                    key.substring(0, idx), page, asciidoctor, options,
                    Boolean.parseBoolean(params.getOrDefault("emptyIfMissing", "false")),
                    customInterpolations);
        } catch (final RuntimeException re) {
            if (ignoreErrors) {
                return "";
            }
            throw re;
        }
    }

    protected String getDefaultInterpolation(final String key, final Page page,
                                             final Asciidoc.AsciidocInstance asciidoctor, final Object options,
                                             final boolean emptyIfMissing,
                                             final Function<String, String> customInterpolations) {
        if (customInterpolations != null) {
            final String value = customInterpolations.apply(key);
            if (value != null) {
                return value;
            }
        }
        switch (key) {
            case "metaAuthor":
                return ofNullable(page.attributes.get("minisite-blog-authors"))
                        .map(String::valueOf)
                        .map(String::strip)
                        .orElse("Yupiik Minisite Generator");
            case "metaKeywords":
                return ofNullable(page.attributes.get("minisite-keywords"))
                        .map(String::valueOf)
                        .map(String::strip)
                        .map(it -> "<meta name=\"keywords\" content=\"" + it + "\">\n")
                        .orElse("");
            case "isBlogClass":
                return isBlogPage(page) ? "is-blog" : "";
            case "categoryClass":
                return getCategoryClass(getPageCategories(page));
            case "icon":
                return getIcon(page);
            case "title":
                return getTitle(page);
            case "description":
                return ofNullable(page.attributes.get("minisite-index-description")).map(String::valueOf).orElse(page.title);
            case "hrefTitle":
                return toLinkTitle(page);
            case "pageClass":
                return toUrlName(page.relativePath).replaceFirst("^/", "").replace('/', '-');
            case "body":
                if (asciidoctor == null) {
                    throw new IllegalArgumentException("'body' no available");
                }
                return renderAdoc(page, asciidoctor, options).strip();
            case "defaultEndOfContent": // used for blog OOTB so ensure it does not fail for standard pages
                return "";
            case "href":
                return page.relativePath;
            case "author":
                return ofNullable(page.attributes.get("minisite-blog-authors"))
                        .map(String::valueOf)
                        .flatMap(a -> Stream.of(a.split(",")).findFirst())
                        .orElse("");
            case "authors":
                return ofNullable(page.attributes.get("minisite-blog-authors"))
                        .map(String::valueOf)
                        .map(a -> "by " + String.join(" and ", a.split(",")))
                        .orElse("");
            case "authors-list":
                return ofNullable(page.attributes.get("minisite-blog-authors"))
                        .map(String::valueOf)
                        .map(a -> String.join(" and ", a.split(",")))
                        .orElse("");
            case "gravatar":
                return ofNullable(page.attributes.get("minisite-blog-gravatar"))
                        .map(String::valueOf)
                        .map(String::strip)
                        .or(() -> ofNullable(page.attributes.get("minisite-blog-authors"))
                                .map(String::valueOf)
                                .map(it -> it.split(","))
                                .flatMap(it -> Stream.of(it).map(String::strip).filter(n -> !n.isBlank()).findFirst()))
                        .map(a -> gravatar.toUrl(configuration.getGravatar(), a))
                        .orElse("");
            case "publishedDate":
                return readPublishedDate(page).toLocalDate().toString();
            case "summary":
                return ofNullable(page.attributes.get("minisite-blog-summary"))
                        .map(String::valueOf)
                        .orElse("");
            case "readingTime":
                return readingTimeComputer.toReadingTime(page.content);
            case "xyz": // passthrough
                return "{{xyz}}";
            case "breadcrumb":
                String def = page.attributes.get("minisite-breadcrumb");
                if (def == null || def.isBlank()) {
                    return "";
                }
                // parse: Home[#] > Another Page[link-to-another-page.html] > This page
                final StringBuilder out = new StringBuilder("<nav aria-label=\"breadcrumb\" style=\"padding-left: 0;\">\n" +
                        "  <ol class=\"breadcrumb\" style=\"margin-left: 0;background-color: unset;padding-left: 0;\">\n");
                int from = 0;
                def = def.replace("&gt;", ">");
                while (from < def.length()) {
                    final int end = def.indexOf('>', from);
                    final String segment;
                    if (end < 0) {
                        segment = def.substring(from).strip();
                        from = def.length();
                    } else {
                        segment = def.substring(from, end).strip();
                        from = end + 1;
                    }

                    out.append("    <li class=\"breadcrumb-item")
                            .append(from == def.length() ? " active" : "").append("\"")
                            .append(from == def.length() ? " aria-current=\"page\"" : "")
                            .append(">");
                    final int link = segment.indexOf('[');
                    if (link < 0) {
                        out.append(segment);
                    } else {
                        final int endLink = segment.indexOf(']', link);
                        if (endLink < 0) {
                            out.append(segment);
                        } else {
                            final String text = segment.substring(0, link).strip();
                            out.append("<a href=\"").append(segment.substring(link + 1, endLink).strip()).append("\">")
                                    .append("Home".equalsIgnoreCase(text) ? // home is worth an icon cause it is particular
                                            "<svg viewBox=\"0 0 24 24\" " +
                                                    "style=\"height: 1.4rem;position: relative;top: 1px;vertical-align: top;width: 1.1rem;\">" +
                                                    "<path d=\"M10 19v-5h4v5c0 .55.45 1 1 1h3c.55 0 1-.45 1-1v-7h1.7c.46 0 .68-.57.33-.87L12.67 3.6c-.38-.34-.96-.34-1.34 0l-8.36 7.53c-.34.3-.13.87.33.87H5v7c0 .55.45 1 1 1h3c.55 0 1-.45 1-1z\"" +
                                                    " fill=\"currentColor\"></path>" +
                                                    "</svg>" :
                                            text)
                                    .append("</a>");
                        }
                    }
                    out.append("</li>\n");
                }
                return out.append("  </ol>\n</nav>").toString();
            default:
                try {
                    return findPageTemplate(getTemplatesDir(), key);
                } catch (final RuntimeException re) {
                    if (emptyIfMissing) {
                        return "";
                    }
                    throw new IllegalArgumentException("Unknown template key '" + key + "'");
                }
        }
    }

    protected Map<String, Object> buildInterpolationModel(final Page page, final Asciidoc.AsciidocInstance asciidoctor,
                                                          final Object options, final Function<String, String> customInterpolations) {
        final Map<String, Object> model = new HashMap<>();
        for (final String key : List.of(
                "metaAuthor", "metaKeywords", "isBlogClass", "categoryClass", "icon", "description",
                "hrefTitle", "pageClass", "href", "author", "authors", "authors-list", "gravatar",
                "publishedDate", "summary", "readingTime", "xyz", "breadcrumb")) {
            model.put(key, getDefaultInterpolation(key, page, asciidoctor, options, customInterpolations));
        }
        if (asciidoctor != null) {
            model.put("body", getDefaultInterpolation("body", page, asciidoctor, options, customInterpolations));
        } else {
            model.put("body", page.content == null ? "" : page.content);
        }
        model.put("defaultEndOfContent", "");
        return model;
    }

    protected String getCategoryClass(final Object categories) {
        return "category-" + ofNullable(categories)
                .map(String::valueOf)
                .map(this::parseCsv)
                .flatMap(Stream::findFirst)
                .map(this::toClassName)
                .map(it -> it.toLowerCase(Locale.ROOT))
                .orElse("default");
    }

    private String toClassName(final String value) {
        return value.replace(" ", "").replace("/", "");
    }

    protected String dropRightColumn(final String content) {
        final int navRight = content.indexOf("<div class=\"page-navigation-right\">");
        if (navRight > 0) {
            return content.substring(0, navRight) + content.substring(content.indexOf("</div>", navRight) + "</div>".length());
        }
        return content;
    }

    protected String dropLeftMenu(final String content) {
        return content.replace("<minisite-menu-placeholder/>\n", "");
    }

    protected Stream<Map.Entry<Page, Path>> findIndexPages(final Map<Page, Path> htmls) {
        return htmls.entrySet().stream()
                .filter(p -> p.getKey().attributes.containsKey("minisite-index"))
                .sorted(comparing(p -> Integer.parseInt(String.valueOf(p.getKey().attributes.get("minisite-index")).trim())));
    }

    protected String generateSiteMap(final Map<Page, Path> pages) {
        final String now = LocalDate.now().toString();
        final Path output = configuration.getTarget();
        return pages.entrySet().stream()
                .sorted(comparing(p -> p.getKey().title == null ? "" : p.getKey().title))
                .map(it -> "" +
                        "    <url>\n" +
                        "        <loc>" + configuration.getSiteBase() + '/' + output.relativize(it.getValue()) + "</loc>\n" +
                        "        <lastmod>" + ofNullable(it.getKey().attributes.get("minisite-lastmod")).map(String::valueOf).orElse(now) + "</lastmod>\n" +
                        "    </url>\n")
                .collect(joining("",
                        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                                "<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\" " +
                                "xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" " +
                                "xsi:schemaLocation=\"http://www.sitemaps.org/schemas/sitemap/0.9 http://www.sitemaps.org/schemas/sitemap/0.9/sitemap.xsd\">\n",
                        "</urlset>\n"));
    }

    public void doRender(final Asciidoc.AsciidocInstance asciidoctor, final Object options) {
        final Path content = configuration.getSource().resolve("content");
        final Map<Page, Path> files = new HashMap<>();
        final Map<String, Page> pagesByPath = new HashMap<>();
        final Path output = configuration.getTarget();
        final OffsetDateTime now = configuration.getRuntimeBlogPublicationDate() == null ?
                OffsetDateTime.now() : configuration.getRuntimeBlogPublicationDate();
        if (!Files.exists(output)) {
            try {
                Files.createDirectories(output);
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
        }
        final Collection<Page> pages = findPages(asciidoctor, options);
        Function<Page, String> template = null;
        boolean hasBlog = false;
        List<String> categories = emptyList();
        final Map<Path, Supplier<String>> leftMenus = new HashMap<>();
        // Whether the LLM embeddings phase should reuse the exact rendering pool instance. True when the feature is on
        // AND the embeddings setting either inherits the rendering threads (-2) or selects the very same pool size.
        // When true and rendering ran, the pool is kept open until after the embedding pass and closed at the end of
        // this method; otherwise it is closed right after the page renders below.
        final boolean shareEmbeddingPool = configuration.isLlmChatEnabled()
                && (configuration.getEmbeddingsThreads() == -2
                || configuration.getEmbeddingsThreads() == configuration.getRenderingThreads());
        RenderingExecutor rendering = null;
        if (Files.exists(content)) {
            final List<BlogPage> blog = new ArrayList<>();
            final Function<Page, String> footerNavTemplate = loadNavTemplates();
            // Pre-pass: `files`, `blog` and `leftMenus` are fully populated (sequential) BEFORE the parallel render below.
            // From here on they are only READ by the concurrent workers (never mutated), so publication is safe.
            final List<Consumer<Function<Page, String>>> pageToRender = pages.stream()
                    .map(page -> onVisitedFile(page, asciidoctor, options, files, pagesByPath, leftMenus, now, blog, footerNavTemplate))
                    .toList();
            if (configuration.isTemplateAddLeftMenu()) {
                leftMenus.putAll(leftMenus(files, pagesByPath));
            }
            hasBlog = (!blog.isEmpty() && configuration.isGenerateBlog());
            template = createTemplate(options, asciidoctor, hasBlog);
            final Function<Page, String> tpl = template;
            final var blogCategories = new AtomicReference<List<String>>(categories);
            rendering = new RenderingExecutor(
                    configuration.getRenderingThreads(),
                    configuration.getAsciidoctorConfiguration().warn(), configuration.getAsciidoctorConfiguration().error());
            final var renderingExecutor = rendering;
            // page renders and blog generation can run concurrently on the shared executor.
            pageToRender.forEach(it -> renderingExecutor.route(() -> executeInMinisiteClassLoader(() -> it.accept(tpl))));
            if (hasBlog) {
                final var blogSnapshot = new ArrayList<>(blog);
                renderingExecutor.route(() -> executeInMinisiteClassLoader(() -> blogCategories.set(generateBlog(blogSnapshot, asciidoctor, options, tpl))));
            }
            renderingExecutor.await(); // wait for every page render and, when present, the blog generation
            categories = blogCategories.get();
            if (!shareEmbeddingPool) { // close now unless the LLM embeddings share this same pool
                rendering.close();
                rendering = null;
            }
        }
        if (configuration.isGenerateIndex()) {
            if (template == null) {
                template = createTemplate(options, asciidoctor, false);
            }
            try {
                Files.write(output.resolve("index.html"), generateIndex(files, template, hasBlog, categories, options).getBytes(StandardCharsets.UTF_8));
                configuration.getAsciidoctorConfiguration().debug().accept("Generated index.html");
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
        }
        if (configuration.isGenerateSiteMap()) { // ignore blog virtual pages since we want to index the content
            try {
                Files.write(output.resolve("sitemap.xml"), generateSiteMap(files).getBytes(StandardCharsets.UTF_8));
                configuration.getAsciidoctorConfiguration().debug().accept("Generated sitemap.xml");
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
        }
        if (configuration.isUseDefaultAssets()) {
            Stream.of(
                            "yupiik-tools-maven-plugin/minisite/assets/" + DEFAULT_THEME_CSS,
                            "yupiik-tools-maven-plugin/minisite/assets/css/syntax-highlighting.css",
                            "yupiik-tools-maven-plugin/minisite/assets/js/minisite.js",
                            "yupiik-tools-maven-plugin/minisite/assets/" + DEFAULT_LOGO)
                    .forEach(resource -> {
                        final Path out = output.resolve(resource.substring("yupiik-tools-maven-plugin/minisite/assets/".length()));
                        try (final BufferedReader buffer = new BufferedReader(new InputStreamReader(requireNonNull(MiniSite.class.getClassLoader()
                                .getResourceAsStream(resource)), StandardCharsets.UTF_8))) {
                            Files.createDirectories(out.getParent());
                            Files.writeString(out, buffer.lines().collect(joining("\n"))
                                    .replace("{{base}}", configuration.getSiteBase()));
                        } catch (final IOException e) {
                            throw new IllegalStateException(e);
                        }
                    });

            copyDefaultBinaryAsset(output,
                    "yupiik-tools-maven-plugin/minisite/assets/images/favicon.png",
                    configuration.getAsciidoctorConfiguration());
            copyDefaultBinaryAsset(output,
                    "yupiik-tools-maven-plugin/minisite/assets/images/logo-light.png",
                    configuration.getAsciidoctorConfiguration());
            copyDefaultBinaryAsset(output,
                    "yupiik-tools-maven-plugin/minisite/assets/images/logo-dark.png",
                    configuration.getAsciidoctorConfiguration());

            if (configuration.isLlmChatEnabled()) {
                // The frontend bundle is split: the bootstrap (js/llm-chat.js), the lazy async chunks
                // (js/async/*.js — web-llm + @huggingface/transformers), llm-chat-sw.js and llm-chat.css.
                // The async chunk names are hashed/numeric so the js dir must be copied as a whole tree
                // rather than a hardcoded file list (a fixed list would 404 on the async chunks).
                // 'minisite.js' is skipped here because the block above already copies it with the
                // {{base}} substitution. minisite.js is the only non-LLM file under assets/js.
                copyDefaultTreeAsset(configuration,
                        "yupiik-tools-maven-plugin/minisite/assets/js", "js", output, "minisite.js");
                copyDefaultBinaryAsset(output,
                        "yupiik-tools-maven-plugin/minisite/assets/css/llm-chat.css",
                        configuration.getAsciidoctorConfiguration());
                copyDefaultBinaryAsset(output,
                        "yupiik-tools-maven-plugin/minisite/assets/llm-chat-sw.js",
                        configuration.getAsciidoctorConfiguration());

                // The onnxruntime-web wasm pair (static/wasm/ort-wasm-simd-threaded.{wasm,mjs}) is NOT
                // copied from the classpath. In default (CDN) mode transformers.js fetches it from
                // jsdelivr at runtime. In self-host mode the Maven plugin resolves a released minisite-core
                // artifact and extracts the pair before this block runs. For CLI / programmatic usage we
                // assume the user has prepared the wasm in their own site assets; if it is absent we only
                // warn (the frontend will fail to embed/chat without it).
                if (configuration.isSelfHostLlmAssets()) {
                    final Path wasmDir = output.resolve("static/wasm");
                    final boolean wasmPresent = Files.exists(wasmDir.resolve("ort-wasm-simd-threaded.wasm"));
                    if (!wasmPresent) {
                        configuration.getAsciidoctorConfiguration().warn().accept(
                                "LLM chat is configured for self-hosted assets but no onnxruntime wasm was found at "
                                        + wasmDir + "/. For CLI/programmatic usage copy ort-wasm-simd-threaded.{wasm,mjs} "
                                        + "into your site's static/wasm/ (or use the Maven plugin which resolves it).");
                    }
                }
            }
        }

        final Path assets = configuration.getSource().resolve("assets");
        if (Files.exists(assets)) {
            try {
                Files.walkFileTree(assets, new SimpleFileVisitor<Path>() {
                    @Override
                    public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) throws IOException {
                        final Path out = output.resolve(assets.relativize(file));
                        if (out.getParent() != null) {
                            Files.createDirectories(out.getParent());
                        }
                        Files.copy(file, out, StandardCopyOption.REPLACE_EXISTING);
                        configuration.getAsciidoctorConfiguration().debug().accept("Copying " + file + " to " + out);
                        return super.visitFile(file, attrs);
                    }
                });
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
        }

        if (hasSearch()) {
            final Predicate<PageRef> ignoredPages = notIndexedPagesPredicate();
            final InvertedIndexService indexer = new InvertedIndexService();
            indexer.write(indexer.index(output, configuration.getSiteBase(), path -> {
                final String location = configuration.getTarget().relativize(path).toString().replace(File.separatorChar, '/');
                final String name = path.getFileName().toString();
                return !ignoredPages.test(new PageRef(location, name));
            }), output.resolve(configuration.getSearchIndexName()));
        }
        if (configuration.getRssFeedFile() != null) {
            final Path out = output.resolve(configuration.getRssFeedFile());
            try {
                Files.createDirectories(out.getParent());
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
            try (final BufferedWriter rss = Files.newBufferedWriter(out, UTF_8)) {
                final String rssContent = generateRssFeed(files, options);
                rss.write(rssContent);
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
        }
        if (configuration.isCreateADefault404Page() && !Files.exists(output.resolve("404.html"))) {
            if (template == null) {
                template = createTemplate(options, asciidoctor, false);
            }
            try {
                String base = URI.create(configuration.getSiteBase()).getPath();
                if (!base.endsWith("/")) {
                    base += '/';
                }

                // todo: here we use a real link assuming we can find home from the sitebase but we could also check if we can find a ref
                //       /!\ some page are virtual and not a adoc so xref does not always work so we must keep a link fallback if we do
                final String content404 = template.apply(new Page("404.html", "Page not found", Map.of(), "# Page not found\n\nGo back on link:" + base +  "[home].\n"));
                Files.writeString(output.resolve("404.html"), content404);
                configuration.getAsciidoctorConfiguration().debug().accept("Generated 404.html");
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
        }
        if (configuration.isCreateRobotsTxt() && !Files.exists(output.resolve("robots.txt"))) {
            try {
                String base = configuration.getSiteBase();
                if (base.endsWith("/")) {
                    base = base.substring(0, base.length() - 1);
                }

                Files.writeString(output.resolve("robots.txt"), "User-agent: *\n" +
                        "Allow: /\n" +
                        "\n" +
                        (configuration.isGenerateSiteMap() ? "Sitemap: " + base + "/sitemap.xml" : ""));
                configuration.getAsciidoctorConfiguration().debug().accept("Generated robots.txt");
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
        }
        if (configuration.isCreateLlmsTxt() && !Files.exists(output.resolve("llms.txt"))) {
            try {
                String base = configuration.getSiteBase();
                if (base.endsWith("/")) {
                    base = base.substring(0, base.length() - 1);
                }

                Files.writeString(output.resolve("llms.txt"), "# Site: " + getTitle(options) + "\n" +
                        "# Description: " + ofNullable(configuration.getDescription()).orElseGet(() -> getTitle(options)) + "\n" +
                        "# Canonical: " + base + "\n" +
                        "\n" +
                        pages.stream()
                                .map(it -> it.relativePath)
                                .sorted()
                                .collect(joining("\n")));
                configuration.getAsciidoctorConfiguration().debug().accept("Generated llms.txt");
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
        }

        if (configuration.isLlmChatEnabled()) {
            try {
                final Predicate<PageRef> ignoredPages = notIndexedPagesPredicate();
                final var embeddings = embeddingExecutor(rendering);
                try {
                    new LlmEmbeddingGenerator(configuration.getLlmModel(), Map.of(), configuration.getSource(), configuration.getTarget(),
                            file -> {
                                final String location = configuration.getTarget().relativize(file).toString().replace(File.separatorChar, '/');
                                return ignoredPages.test(new PageRef(location, file.getFileName().toString()));
                            },
                            embeddings.executor)
                            .run();
                } finally {
                    // release any dedicated executor created for the embeddings only; no-op when sharing the rendering pool
                    embeddings.close();
                }
            } catch (final RuntimeException e) {
                configuration.getAsciidoctorConfiguration().error().accept("Failed to generate LLM embeddings: " + e.getMessage());
                throw e;
            } finally {
                // when the embeddings reused the rendering pool, it was kept open until now — close it
                if (rendering != null) {
                    rendering.close();
                    rendering = null;
                }
            }
        }

        configuration.getAsciidoctorConfiguration().info().accept("Rendered minisite '" + configuration.getSource().getFileName() + "'");
    }

    private String generateRssFeed(final Map<Page, Path> files, final Object options) {
        final List<Map.Entry<Page, OffsetDateTime>> all = files.keySet().stream()
                .filter(it -> {
                    final String name = files.get(it).getFileName().toString();
                    return !(name.startsWith("page-") || name.equals("index.html")) && name.endsWith(".html");
                })
                .map(it -> entry(it, readPublishedDate(it)))
                .sorted(Map.Entry.<Page, OffsetDateTime>comparingByValue().reversed())
                .collect(toList());

        final Function<String, String> escaper = findXmlEscaper();
        final DateTimeFormatter formatter = DateTimeFormatter.RFC_1123_DATE_TIME;
        final String baseSite = configuration.getSiteBase() + (!configuration.getSiteBase().endsWith("/") ? "/" : "");
        final String items = all.stream()
                .map(Map.Entry::getKey)
                .map(it -> {
                    final String title = getTitle(it);
                    return "" +
                            "   <item>\n" +
                            "    <title>" + escaper.apply(title) + "</title>\n" +
                            "    <description>" + escaper.apply(ofNullable(it.attributes.get("minisite-blog-summary")).map(String::valueOf).orElse(title)) + "</description>\n" +
                            "    <link>" + baseSite + it.relativePath.substring(1) + "</link>\n" +
                            "    <guid isPermaLink=\"false\">" + it.relativePath + "</guid>\n" +
                            "    <pubDate>" + readPublishedDate(it).format(formatter) + "</pubDate>\n" +
                            "   </item>";
                })
                .collect(joining("\n", "", "\n"));
        final String lastDate = all.stream().limit(1).findFirst().map(Map.Entry::getValue).orElseGet(OffsetDateTime::now).format(formatter);
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<rss version=\"2.0\" xmlns:atom=\"http://www.w3.org/2005/Atom\">\n" +
                "  <channel>\n" +
                "   <atom:link href=\"" + baseSite + configuration.getRssFeedFile() + "\" rel=\"self\" type=\"application/rss+xml\" />\n" +
                "   <title>" + escaper.apply(getTitle(options)) + "</title>\n" +
                "   <description>" + escaper.apply(getIndexSubTitle(false)) + "</description>\n" +
                "   <link>" + baseSite + configuration.getRssFeedFile() + "</link>\n" +
                "   <lastBuildDate>" + lastDate + "</lastBuildDate>\n" +
                "   <pubDate>" + lastDate + "</pubDate>\n" +
                "   <ttl>1800</ttl>\n" +
                items +
                "  </channel>\n" +
                "</rss>\n";
    }

    private Function<String, String> findXmlEscaper() {
        try { // todo: absorb it there to avoid the need of the dep
            final Class<?> clazz = MiniSite.class.getClassLoader().loadClass("org.apache.commons.lang3.StringEscapeUtils");
            final Method escapeXml11 = clazz.getMethod("escapeXml11", String.class);
            if (!escapeXml11.isAccessible()) {
                escapeXml11.setAccessible(true);
            }
            return s -> {
                try {
                    return String.valueOf(escapeXml11.invoke(null, s));
                } catch (final IllegalAccessException e) {
                    throw new IllegalStateException(e);
                } catch (final InvocationTargetException e) {
                    throw new IllegalStateException(e.getTargetException());
                }
            };
        } catch (final Exception cnfe) {
            configuration.getAsciidoctorConfiguration().info()
                    .accept("Can't load StringEscapeUtils " +
                            "(ensure you added commons-lang3 if you use rss feature with unsafe characters in titles/descriptions).");
            return this::xmlEscape;
        }
    }

    protected String xmlEscape(final String text) {
        return text
                // https://www.htmlhelp.com/reference/html40/entities/special.html
                .replace("&", "&#x26;")
                .replace("<", "&#x3C;")
                .replace(">", "&#x3E;");
    }

    protected Consumer<Function<Page, String>> onVisitedFile(final Page page, final Asciidoc.AsciidocInstance asciidoctor, final Object options,
                                                             final Map<Page, Path> files, final OffsetDateTime now, final List<BlogPage> blog,
                                                             final Function<Page, String> footerNavTemplate) {
        return onVisitedFile(page, asciidoctor, options, files, new HashMap<>(), Map.of(), now, blog, footerNavTemplate);
    }

    /**
     * @param pagesByPath receives the page by relative path, next to {@code files}.
     * @param leftMenus   the rendering of the menu of the pages defining one with {@code minisite-menu-<position>} attributes,
     *                    by output file, read when the page is rendered, so it can be filled after this call and before the rendering.
     */
    protected Consumer<Function<Page, String>> onVisitedFile(final Page page, final Asciidoc.AsciidocInstance asciidoctor, final Object options,
                                                             final Map<Page, Path> files, final Map<String, Page> pagesByPath,
                                                             final Map<Path, Supplier<String>> leftMenus,
                                                             final OffsetDateTime now, final List<BlogPage> blog,
                                                             final Function<Page, String> footerNavTemplate) {
        if (page.attributes.containsKey("minisite-skip")) {
            return t -> {
            };
        }
        final Path out = configuration.getTarget().resolve(page.relativePath.substring(1));
        if (out.getParent() != null && !Files.exists(out.getParent())) {
            try {
                Files.createDirectories(out.getParent());
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
        }
        final boolean isBlog = isBlogPage(page);
        files.put(page, out);
        pagesByPath.put(page.relativePath, page);
        if (isBlog) {
            final OffsetDateTime publishedDate = readPublishedDate(page);
            if (now.isAfter(publishedDate)) {
                blog.add(new BlogPage(page, publishedDate));
            }
            return t -> {
            };
        } else {
            return template -> {
                render(page, out, asciidoctor, options, true, files, leftMenus, identity(), null, footerNavTemplate).accept(template);
                configuration.getAsciidoctorConfiguration().debug().accept("Rendered " + page.relativePath + " to " + out);
            };
        }
    }

    protected boolean isBlogPage(final Page page) {
        return page.attributes.keySet().stream().anyMatch(k -> k.startsWith("minisite-blog"));
    }

    protected OffsetDateTime readPublishedDate(final Page page) {
        return ofNullable(page.attributes.get("minisite-blog-published-date"))
                .map(String::valueOf)
                .map(String::trim)
                .map(value -> {
                    switch (value.length()) {
                        case 10: // yyyy-MM-dd HH:mm
                            return LocalDate.parse(value).atTime(LocalTime.MIN).atOffset(ZoneOffset.UTC);
                        default:
                            if (value.length() > 19) { // with offset
                                return OffsetDateTime.parse(value.replace(' ', 'T'));
                            }
                            // yyyy-MM-dd HH:mm[:ss]
                            return LocalDateTime.parse(value.replace(' ', 'T')).atOffset(ZoneOffset.UTC);
                    }
                })
                .orElseGet(OffsetDateTime::now);
    }

    protected List<String> generateBlog(final List<BlogPage> blog, final Asciidoc.AsciidocInstance asciidoctor, final Object options,
                                        final Function<Page, String> template) {
        Comparator<BlogPage> pageComparator = comparing(p -> p.publishedDate);
        if (configuration.isReverseBlogOrder()) {
            pageComparator = pageComparator.reversed();
        }
        blog.sort(pageComparator);
        final Path baseBlog = configuration.getTarget().resolve("blog");
        try {
            Files.createDirectories(baseBlog);
        } catch (final IOException e) {
            throw new IllegalArgumentException(e);
        }

        final Path templateDir = getTemplatesDir();
        final String blogItemTemplate = findPageTemplate(templateDir, "blog-list-item.adoc");
        final String blogTemplate = findPageTemplate(templateDir, "blog-list.adoc");

        paginateBlogPages((number, total) -> "Blog Page " + number + "/" + total, "", blog, asciidoctor, options, template, baseBlog, blogItemTemplate, blogTemplate);
        final List<String> allCategories = new ArrayList<>(paginatePer("category", "categories", blog, asciidoctor, options, template, baseBlog, blogItemTemplate, blogTemplate));
        paginatePer("author", "authors", blog, asciidoctor, options, template, baseBlog, blogItemTemplate, blogTemplate);

        // render all blog pages
        blog.forEach(bp -> {
            final Path out = configuration.getTarget().resolve(bp.page.relativePath.substring(1));
            final int idx = blog.indexOf(bp);
            render(new Page( // add links to other posts
                            bp.page.relativePath,
                            bp.page.title,
                            bp.page.attributes,
                            (configuration.isInjectBlogMeta() ? injectBlogMeta(bp) : bp.page.content) + "\n"),
                    out, asciidoctor, options, false, null, Map.of(), this::markPageAsBlog, key -> {
                        switch (key) {
                            case "hasPreviousLinkClass":
                                return "has-previous-link-" + (idx > 0);
                            case "hasNextLinkClass":
                                return "has-next-link-" + (idx < (blog.size() - 1));
                            case "previousLinkHref":
                                return configuration.getSiteBase() + blog.get(idx - 1).page.relativePath;
                            case "nextLinkHref":
                                return configuration.getSiteBase() + blog.get(idx + 1).page.relativePath;
                            case "blogHomeLinkHref":
                                return configuration.getSiteBase() + "/blog/index.html";
                            case "categoriesList":
                                return getCategoriesList(bp);
                            case "authorsList":
                                return getAuthorsList(bp);
                            case "navigationLinks":
                                return getNavigationLinks(blog, idx);
                            case "defaultEndOfContent":
                                return "\n" +
                                        getAuthorsList(bp) + '\n' +
                                        getCategoriesList(bp) + '\n' +
                                        getNavigationLinks(blog, idx);
                            default:
                                return null;
                        }
                    }, p -> "").accept(template);
            configuration.getAsciidoctorConfiguration().debug().accept("Rendered " + bp.page.relativePath + " to " + out);
        });
        return allCategories;
    }

    private String getHtmlList(final String urlMarker, final Function<String, String> prefixText,
                               final Object value) {
        return ofNullable(value)
                .map(String::valueOf)
                .map(categories -> parseCsv(categories)
                        .map(category -> "<li><p><a href=\"" + configuration.getSiteBase() + "/blog/" + urlMarker + "/" + toUrlName(category) + "/page-1.html\">" + toHumanName(category) + "</a></p></li>")
                        .collect(joining("\n",
                                "\n\n<div class=\"paragraph blog-categories\">\n" +
                                        prefixText.apply(categories) +
                                        "</div>\n" +
                                        "<div class=\"ulist blog-links blog-categories\">\n" +
                                        "<ul>\n", "</ul>\n</div>\n\n\n")))
                .orElse("");
    }

    private String getCategoriesList(final BlogPage bp) {
        return getHtmlList("category", categories -> "<p>In the same categor" + (categories.contains(",") ? "ies" : "y") + ":</p>\n", getPageCategories(bp.page));
    }

    private String getAuthorsList(final BlogPage bp) {
        return getHtmlList("author", authors -> "<p>From the same author" + (authors.contains(",") ? "s" : "") + ":<p>\n", bp.page.attributes.get("minisite-blog-authors"));
    }

    private String getNavigationLinks(final List<BlogPage> blog, final int idx) {
        return "\n\n<div class=\"ulist blog-links\">\n" +
                "<ul>\n" +
                (idx > 0 ? "<li class=\"blog-link-previous\"><p><a href=\"" + configuration.getSiteBase() + blog.get(idx - 1).page.relativePath + "\">Previous</a></p></li>\n" : "") +
                "<li class=\"blog-link-all\"><p><a href=\"" + configuration.getSiteBase() + "/blog/index.html\">All posts</a></p></li>\n" +
                (idx < (blog.size() - 1) ? "<li class=\"blog-link-next\"><p><a href=\"" + configuration.getSiteBase() + blog.get(idx + 1).page.relativePath + "\">Next</a></p></li>\n" : "") +
                "</ul>\n" +
                "</div>\n\n";
    }

    private Stream<String> parseCsv(final String categories) {
        return Stream.of(categories.split(","))
                .map(String::trim)
                .filter(c -> !c.isBlank());
    }

    private String injectBlogMeta(final BlogPage bp) {
        final List<String> lines;
        try (final BufferedReader reader = new BufferedReader(new StringReader(bp.page.content))) {
            lines = reader.lines().collect(toList());
        } catch (final IOException e) {
            throw new IllegalStateException(e);
        }
        int idx = 0;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).isBlank()) {
                idx = i;
                break;
            }
        }
        lines.addAll(idx, List.of(
                "",
                Stream.of(
                                findFirstBlogCategoryIcon(bp.page)
                                        .map(this::toIcon)
                                        .map(icon -> "[.mr-2." + getCategoryClass(getPageCategories(bp.page)) + "]#icon:" + icon + "[]#")
                                        .orElse(""),
                                ofNullable(bp.page.attributes.get("minisite-blog-authors"))
                                        .map(value -> Stream.of(value.split(","))
                                                .map(String::strip)
                                                .filter(it -> !it.isBlank())
                                                .map(it -> "link:" + configuration.getSiteBase() + "/blog/author/" + toUrlName(it) + "/page-1.html[" + toHumanName(it) + "]")
                                                .collect(joining(" ")))
                                        .map(it -> "[.metadata-authors]#" + it + "#")
                                        .orElse(""),
                                "[.metadata-published]#" + bp.publishedDate.format(DateTimeFormatter.ISO_LOCAL_DATE) + "#",
                                "[.metadata-readingtime]#" + readingTimeComputer.toReadingTime(bp.page.content) + "#")
                        .filter(it -> !it.isBlank())
                        .collect(joining(", ", "[.metadata]\n", "")),
                ""));
        return String.join("\n", lines);
    }

    protected Collection<String> paginatePer(final String singular, final String plural,
                                             final List<BlogPage> blog,
                                             final Asciidoc.AsciidocInstance asciidoctor, final Object options,
                                             final Function<Page, String> template,
                                             final Path baseBlog, final String itemTemplate, final String contentTemplate) {
        // per category pagination /category/<name>/page-<x>.html
        final Map<String, List<BlogPage>> perCriteria = blog.stream()
                .filter(it -> it.page.attributes.containsKey("minisite-blog-" + plural))
                .flatMap(it -> parseCsv(String.valueOf(it.page.attributes.get("minisite-blog-" + plural)))
                        .map(c -> new AbstractMap.SimpleImmutableEntry<>(c, it)))
                .collect(groupingBy(Map.Entry::getKey, mapping(Map.Entry::getValue, toList())));
        perCriteria.forEach((key, posts) -> {
            final String humanName = toHumanName(key);
            final String urlName = toUrlName(key);
            paginateBlogPages(
                    (current, total) -> "Blog " + humanName + " (page " + current + "/" + total + ")",
                    singular + "/" + urlName + '/',
                    posts, asciidoctor, options, template, baseBlog, itemTemplate, contentTemplate);
        });
        if (perCriteria.values().stream().mapToLong(Collection::size).sum() == 0) {
            return perCriteria.keySet();
        }
        // /category/index.html
        render(
                new Page(
                        '/' + configuration.getTarget().relativize(baseBlog).toString().replace(File.separatorChar, '/') +
                                "/" + singular + "/index.html",
                        "Blog " + plural,
                        Map.of(),
                        "= Blog " + plural + "\n" +
                                perCriteria.keySet().stream()
                                        .map(it -> "* link:" + toUrlName(it) + "/page-1.html[" + toHumanName(it) + ']')
                                        .collect(joining("\n"))),
                baseBlog.resolve(singular + "/index.html"), asciidoctor, options,
                false,
                null, Map.of(),
                this::markPageAsBlog, null, p -> "").accept(template);
        return perCriteria.keySet();
    }

    protected String toHumanName(final String string) {
        char previousChar = string.charAt(0);
        final StringBuilder out = new StringBuilder()
                .append(Character.toUpperCase(previousChar));
        for (int i = 1; i < string.length(); i++) {
            final char c = string.charAt(i);
            if (Character.isUpperCase(c) && Character.isJavaIdentifierPart(previousChar) && !Character.isUpperCase(previousChar)) {
                out.append(' ').append(c);
            } else {
                out.append(c);
            }
            previousChar = c;
        }
        return out.toString();
    }

    protected String toUrlName(final String string) {
        return urlifier.toUrlName(string);
    }

    protected void paginateBlogPages(final BiFunction<Integer, Integer, String> prefix,
                                     final String pageRelativeFolder,
                                     final List<BlogPage> blogPages,
                                     final Asciidoc.AsciidocInstance asciidoctor,
                                     final Object options,
                                     final Function<Page, String> template,
                                     final Path baseBlog,
                                     final String itemTemplate, final String contentTemplate) {
        if (blogPages.isEmpty()) {
            return;
        }
        if (!pageRelativeFolder.isBlank()) {
            try {
                Files.createDirectories(baseBlog.resolve(pageRelativeFolder));
            } catch (final IOException e) {
                throw new IllegalArgumentException(e);
            }
        }
        final int pageSize = configuration.getBlogPageSize() <= 0 ? 10 : configuration.getBlogPageSize();
        final List<List<BlogPage>> pages = splitByPage(blogPages, pageSize);
        IntStream.rangeClosed(1, pages.size()).forEach(page -> {
            final Path output = baseBlog.resolve(pageRelativeFolder + "page-" + page + ".html");
            final String items = pages.get(page - 1).stream()
                    .map(it -> {
                        final Map<String, Object> itemModel = buildInterpolationModel(it.page, asciidoctor, options, null);
                        itemModel.put("title", it.page.title);
                        return handlebars.render(itemTemplate, itemModel);
                    })
                    .collect(joining("\n", "\n", "\n"));
            final String links = "\n" +
                    "[role=\"blog-links blog-links-page\"]\n" +
                    (page > 1 ? "* link:" + configuration.getSiteBase() + "/blog/page-" + (page - 1) + ".html[Previous,role=\"blog-link-previous\"]\n" : "") +
                    "* link:" + configuration.getSiteBase() + "/blog/index.html[All posts,role=\"blog-link-all\"]\n" +
                    (page < pages.size() ? "* link:" + configuration.getSiteBase() + "/blog/page-" + (page + 1) + ".html[Next,role=\"blog-link-next\"]\n" : "");
            final Map<String, Object> model = new HashMap<>();
            model.put("title", prefix.apply(page, pages.size()));
            model.put("items", items);
            model.put("links", links);
            render(
                    new Page(
                            '/' + configuration.getTarget().relativize(output).toString().replace(File.separatorChar, '/'),
                            prefix.apply(page, pages.size()),
                            Map.of(),
                            handlebars.render(contentTemplate, model)),
                    output, asciidoctor, options, false,
                    null, Map.of(),
                    this::markPageAsBlog, null, p -> "").accept(template);
        });

        final Path indexRedirect = baseBlog.resolve(pageRelativeFolder + "index.html");
        if (!Files.exists(indexRedirect)) {
            try {
                Files.writeString(
                        indexRedirect,
                        "<html><head><meta http-equiv=\"refresh\" content=\"0; URL=page-1.html\" /></head><body></body></html>",
                        StandardOpenOption.CREATE);
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    protected String markPageAsBlog(final String html) {
        return html.replace("<body>", "<body class=\"blog\">");
    }

    protected List<List<BlogPage>> splitByPage(final List<BlogPage> sortedPages, final int pageSize) {
        final int totalPages = (int) Math.ceil(sortedPages.size() * 1. / pageSize);
        return IntStream.rangeClosed(1, totalPages)
                .mapToObj(page -> sortedPages.subList(configuration.getBlogPageSize() * (page - 1), Math.min(configuration.getBlogPageSize() * page, sortedPages.size())))
                .collect(toList());
    }

    protected boolean hasSearch() {
        return !"none".equals(configuration.getSearchIndexName()) && configuration.getSearchIndexName() != null;
    }

    /**
     * Resolves the {@link Executor} used to run the LLM embedding batch inference, and whether it is owned by the
     * embedding phase (and therefore must be closed once the embeddings are written).
     * <ul>
     *   <li>{@code embeddingsThreads == -2} (inherit) and the rendering pool exists: reuse the exact rendering pool
     *       instance so embeddings share the rendering thread budget instead of doubling it.</li>
     *   <li>{@code embeddingsThreads > -2} and equals {@code renderingThreads}: same-instance reuse as above.</li>
     *   <li>{@code embeddingsThreads == 0}: sequential ({@link Runnable#run()}-executing executor), nothing to close.</li>
     *   <li>otherwise: a dedicated executor (virtual threads when {@code -1}, otherwise a fixed pool of the given
     *       size) owned and closed by the caller.</li>
     * </ul>
     */
    private EmbeddingExecutor embeddingExecutor(final RenderingExecutor rendering) {
        final int threads = configuration.getEmbeddingsThreads();
        final int renderingThreads = configuration.getRenderingThreads();
        final boolean share = threads == -2 || threads == renderingThreads;
        if (share && rendering != null) {
            return new EmbeddingExecutor(rendering.executor(), null); // shared instance — closed by caller, not here
        }
        // -3 is the "default ONNX behaviour": a dedicated fixed pool of the core count, so the bounded pool of
        // ONNX sessions that LlmEmbeddingGenerator reuses never runs more sessions in parallel than cores.
        final int effective = threads == -3 ? Math.max(1, Runtime.getRuntime().availableProcessors())
                : threads == -2 ? renderingThreads : threads;
        if (effective == 0) {
            return new EmbeddingExecutor(LlmEmbeddingGenerator.SEQUENTIAL, null);
        }
        final var owned = new RenderingExecutor(effective,
                configuration.getAsciidoctorConfiguration().warn(), configuration.getAsciidoctorConfiguration().error());
        return new EmbeddingExecutor(owned.executor(), owned);
    }

    /**
     * Pair of an {@link Executor} and an optional owner whose lifecycle belongs to the embedding phase;
     * {@link #close()} releases the owned executor (a no-op when the executor is shared or sequential).
     */
    private static final class EmbeddingExecutor implements AutoCloseable {
        private final Executor executor;
        private final AutoCloseable cleanup;

        private EmbeddingExecutor(final Executor executor, final AutoCloseable cleanup) {
            this.executor = executor;
            this.cleanup = cleanup;
        }

        @Override
        public void close() {
            if (cleanup != null) {
                try {
                    cleanup.close(); // RenderingExecutor.close() never throws
                } catch (final Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        }
    }

    /**
     * Builds the predicate over a rendered page ({@link PageRef location/name}) for pages excluded from the
     * search index and the LLM embedding pass ({@code notIndexedPages}, computed via {@link #ignoredPage(String)}).
     * A single code path is shared by the search index and the LLM embedding generator so de-indexed pages are
     * not embedded either.
     */
    protected Predicate<PageRef> notIndexedPagesPredicate() {
        if (configuration.getNotIndexedPages() == null || configuration.getNotIndexedPages().isEmpty()) {
            return p -> false;
        }
        return configuration.getNotIndexedPages().stream()
                .map(MiniSite::ignoredPage)
                .reduce(p -> false, Predicate::or);
    }

    protected Function<Page, String> loadNavTemplates() {
        final Path templatesDir = getTemplatesDir();
        final String globalTemplate = findPageTemplate(templatesDir, "page-footer-nav");
        final String linkTemplate = findPageTemplate(templatesDir, "page-footer-nav-link");
        return page -> {
            if (page.attributes == null) {
                return "";
            }

            final NavLink prev = new NavLink(page.attributes, "minisite-nav-prev-");
            final NavLink next = new NavLink(page.attributes, "minisite-nav-next-");
            if (prev.link == null && next.link == null) {
                return "";
            }

            final Map<String, Object> model = new HashMap<>();
            model.put("previousLink", renderNavLink(prev, "prev", "Previous", linkTemplate));
            model.put("nextLink", renderNavLink(next, "next", "Next", linkTemplate));
            return handlebars.render(globalTemplate, model);
        };
    }

    private String renderNavLink(final NavLink nav, final String clazz, final String subLabel, final String linkTemplate) {
        if (nav.link == null || nav.link.isBlank()) {
            return "";
        }
        final Map<String, Object> model = new HashMap<>();
        model.put("class", "page-footer-nav-link-" + clazz);
        model.put("link", nav.link);
        model.put("subLabel", subLabel);
        model.put("label", nav.label);
        return handlebars.render(linkTemplate, model);
    }

    public Function<Page, String> createTemplate(final Object options,
                                                 final Asciidoc.AsciidocInstance asciidoctor,
                                                 final boolean hasBlog) {
        final Path layout = getTemplatesDir();
        final String prefixTemplate = joinTemplates(layout, configuration.getTemplatePrefixes());
        final String suffixTemplate = joinTemplates(layout, configuration.getTemplateSuffixes());

        final boolean search = hasSearch();
        final Map<String, Object> globalModel = new HashMap<>();
        globalModel.put("blogLink", hasBlog);
        globalModel.put("search", search);
        globalModel.put("searchModal", search);
        globalModel.put("highlightJs", true); // enabled unless the page opts out (see per-page override below)
        globalModel.put("highlightJsCss", true);
        globalModel.put("llmChat", configuration.isLlmChatEnabled());
        globalModel.put("selfHostLlm", configuration.isLlmChatEnabled() && configuration.isSelfHostLlmAssets());
        globalModel.put("llmModelId", configuration.getLlmModelId());
        globalModel.put("llmEmbedding", embeddingModelModel(configuration.getLlmModel()));
        globalModel.put("addCodeCopyButton", configuration.isAddCodeCopyButton());
        globalModel.put("addLeftMenu", configuration.isTemplateAddLeftMenu());
        final String siteBase = configuration.getSiteBase();
        // values coming from the mojo defaults or the user configuration can embed the {{base}} placeholder
        // (e.g. "{{base}}/images/logo.svg" or a customHead stylesheet link): resolve it against the real
        // siteBase since handlebars would otherwise leave it raw
        globalModel.put("customHead", withBase(ofNullable(configuration.getCustomHead()).orElse(""), siteBase));
        globalModel.put("customMenu", withBase(ofNullable(configuration.getCustomMenu()).orElse(""), siteBase));
        globalModel.put("projectVersion", configuration.getProjectVersion()); // enables to invalidate browser cache
        globalModel.put("logoText", getLogoText());
        globalModel.put("logoSideText", getLogoSideText());
        final String defaultLogo = siteBase + '/' + DEFAULT_LOGO;
        final String logo = withBase(ofNullable(configuration.getLogo()).orElse(defaultLogo), siteBase);
        final Path siteAssets = configuration.getSource().resolve("assets");
        globalModel.put("logo", logo);
        // The bundled CSS selects the visible variant. A local replacement keeps the single-logo markup.
        globalModel.put("useThemeLogos", configuration.isUseDefaultAssets()
                && defaultLogo.equals(logo)
                && !Files.isRegularFile(siteAssets.resolve(DEFAULT_LOGO))
                && !Files.isRegularFile(siteAssets.resolve(DEFAULT_THEME_CSS)));
        globalModel.put("favicon", withBase(ofNullable(configuration.getFavicon())
                .orElse(siteBase + "/images/favicon.png"), siteBase));
        globalModel.put("base", siteBase);
        globalModel.put("siteBase", siteBase);
        globalModel.put("linkedInCompany", ofNullable(configuration.getLinkedInCompany()).orElse("yupiik"));
        globalModel.put("copyright", ofNullable(configuration.getCopyright()).orElse("Yupiik &copy;"));
        globalModel.put("customScripts", withBase(ofNullable(configuration.getCustomScripts()).orElse("").trim() + "\n", siteBase));

        return page -> {
            final Map<String, Object> model = new HashMap<>(globalModel);
            final boolean skipHighlightJs = page.attributes != null && page.attributes.containsKey("minisite-highlightjs-skip");
            model.put("highlightJsCss", !skipHighlightJs);
            model.put("highlightJs", !skipHighlightJs);
            model.put("title", getDefaultInterpolation("title", page, null, null, null));
            model.put("metaAuthor", getDefaultInterpolation("metaAuthor", page, null, null, null));
            model.put("metaKeywords", getDefaultInterpolation("metaKeywords", page, null, null, null));
            model.put("description", ofNullable(page.attributes)
                    .map(a -> a.get("minisite-description"))
                    .map(String::valueOf)
                    .orElseGet(() -> ofNullable(configuration.getDescription()).orElseGet(() -> {
                        final String content = getIndexSubTitle(false, options).replace('\n', ' ');
                        return content.startsWith("adoc:") ? content.substring("adoc:".length()) : content;
                    })));

            final String body = page.attributes != null && page.attributes.containsKey("minisite-passthrough") ?
                    page.content : renderAdoc(page, asciidoctor, options);
            return String.join("\n",
                    handlebars.render(prefixTemplate, model),
                    body,
                    handlebars.render(suffixTemplate, model));
        };
    }

    /**
     * Exposes the embedding-model configuration to the page templates (as a flat map the frontend partials can turn
     * into {@code data-*} attributes on the chat container), so the in-browser embedder stays in the same vector
     * space as the on-disk embeddings computed at build time.
     */
    private Map<String, Object> embeddingModelModel(final MiniSiteConfiguration.LlmModelConfiguration cfg) {
        final var model = new HashMap<String, Object>();
        model.put("id", cfg.getModel());
        model.put("model", cfg.getModel());
        model.put("dimension", cfg.getDimension());
        model.put("pooling", cfg.getPooling() == null ? MiniSiteConfiguration.Pooling.MEAN.name() : cfg.getPooling().name());
        model.put("queryPrefix", cfg.getQueryPrefix() == null ? "" : cfg.getQueryPrefix());
        final var retrieval = cfg.getRetrieval();
        if (retrieval != null) {
            model.put("minScore", retrieval.getMinScore());
            model.put("lexWeight", retrieval.getLexWeight());
            model.put("synonymWeight", retrieval.getSynonymWeight());
            model.put("topK", retrieval.getTopK());
        }
        return model;
    }

    protected Collection<Page> findPages(final Asciidoc.AsciidocInstance asciidoctor, final Object options) {
        try {
            final Path content = configuration.getSource().resolve("content");
            final Collection<Page> pages = new ArrayList<>();
            Files.walkFileTree(content, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) throws IOException {
                    final String filename = file.getFileName().toString();
                    if (!filename.endsWith(".adoc")) {
                        return FileVisitResult.CONTINUE;
                    }
                    if (content.relativize(file).toString().startsWith("_partials")) {
                        return FileVisitResult.CONTINUE;
                    }
                    final String contentString = Files.readString(file);
                    final Asciidoc.AsciidocInstance.Header header = asciidoctor.header(contentString, options);
                    final Path out = ofNullable(header.getAttributes().get("minisite-path"))
                            .map(it -> configuration.getTarget().resolve(it))
                            .orElseGet(() -> configuration.getTarget().resolve(content.relativize(file)).getParent().resolve(
                                    filename.substring(0, filename.length() - ".adoc".length()) + ".html"));
                    final Page page = new Page(
                            '/' + configuration.getTarget().relativize(out).toString().replace(File.separatorChar, '/'),
                            header.getTitle(),
                            header.getAttributes(),
                            contentString);
                    pages.add(page);
                    return super.visitFile(file, attrs);
                }
            });
            return pages;
        } catch (final IOException e) {
            throw new IllegalStateException(e);
        }
    }

    protected String renderText(final String text, final Object options) {
        if (text.startsWith("adoc:")) {
            return configuration.getAsciidoc().withInstance(
                    configuration.getAsciidoctorConfiguration(),
                    a -> a.convert(text.substring("adoc:".length()), options));
        }
        return text;
    }

    protected String getLogoText() {
        return ofNullable(configuration.getLogoText())
                .orElseGet(() -> ofNullable(configuration.getProjectName())
                        .map(it -> it.replace("Yupiik ", ""))
                        .orElse(configuration.getProjectArtifactId()));
    }

    protected String getLogoSideText() {
        return ofNullable(configuration.getLogoSideText())
                .orElse("Docs");
    }

    protected String getIndexText(final Object options) {
        return ofNullable(configuration.getIndexText())
                .map(it -> renderText(it, options))
                .orElseGet(() -> ofNullable(configuration.getProjectName())
                        .map(it -> it.replace("Yupiik ", ""))
                        .orElseGet(() -> getLogoText() + " Documentation"));
    }

    protected String getIndexSubTitle(final Object options) {
        return getIndexSubTitle(true, options);
    }

    protected String getIndexSubTitle(final boolean render, final Object options) {
        return ofNullable(configuration.getIndexSubTitle())
                .map(it -> render ? renderText(it, options) : it)
                .orElseGet(() -> ofNullable(configuration.getProjectName())
                        .map(it -> it.replace("Yupiik ", ""))
                        .orElse(configuration.getProjectArtifactId()));
    }

    protected String getTitle(final Object options) {
        return ofNullable(configuration.getTitle())
                .map(it -> renderText(it, options))
                .orElseGet(() -> "Yupiik " + getLogoText());
    }

    protected String renderAdoc(final Page page, final Asciidoc.AsciidocInstance asciidoctor, final Object options) {
        return asciidoctor.convert(page.content, options);
    }

    protected String joinTemplates(final Path layout, final List<String> names) {
        return names.stream()
                .flatMap(it -> findTemplate(layout, it))
                .filter(Objects::nonNull)
                .collect(joining("\n"));
    }

    private static String withBase(final String value, final String siteBase) {
        return value == null ? null : value.replace("{{base}}", siteBase);
    }

    private static void copyDefaultBinaryAsset(final Path output, final String resource,
                                               final io.yupiik.tools.common.asciidoctor.AsciidoctorConfiguration asciidoctorConfiguration) {
        try (final InputStream stream = MiniSite.class.getClassLoader().getResourceAsStream(resource)) {
            final Path out = output.resolve(resource.substring("yupiik-tools-maven-plugin/minisite/assets/".length()));
            Files.createDirectories(out.getParent());
            Files.copy(requireNonNull(stream), out, StandardCopyOption.REPLACE_EXISTING);
        } catch (final IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Copies every entry under the given classpath resource prefix to {@code output}, preserving the
     * relative layout and stripping the {@code assets/} prefix from the destination path. The prefix may
     * sit on the filesystem (unpacked classes) or inside a jar (jar protocol); both are handled by walking
     * the resolved URL. Entries whose file name matches {@code exclude} are skipped. This is how the split
     * frontend bundle (js/llm-chat.js + js/async/*.js with hashed chunk names) is copied without a hardcoded
     * file list.
     *
     * @param configuration the site configuration (for site base and debug logging).
     * @param resource      the classpath resource prefix to copy, e.g. {@code .../minisite/assets/js}.
     * @param stripPrefix   the leading {@code assets/} sub-path to strip from destinations, e.g. {@code js}.
     * @param output        the site output directory.
     * @param exclude       a file name to skip (may be {@code null}); used to avoid overwriting files the
     *                      caller already copied with template substitution.
     */
    private void copyDefaultTreeAsset(final MiniSiteConfiguration configuration, final String resource,
                                      final String stripPrefix, final Path output, final String exclude) {
        final ClassLoader loader = MiniSite.class.getClassLoader();
        try {
            final var urls = loader.getResources(resource).asIterator();
            while (urls.hasNext()) {
                final URI uri = urls.next().toURI();
                collectResourceEntries(loader, uri, resource).forEach(entry -> {
                    if (exclude != null && Path.of(entry).getFileName().toString().equals(exclude)) {
                        return;
                    }
                    String rel = entry.substring(resource.length()).replace('\\', '/');
                    while (rel.startsWith("/")) {
                        rel = rel.substring(1);
                    }
                    final Path out = output.resolve(stripPrefix + "/" + rel);
                    try (final InputStream stream = loader.getResourceAsStream(entry)) {
                        Files.createDirectories(out.getParent());
                        Files.copy(requireNonNull(stream), out, StandardCopyOption.REPLACE_EXISTING);
                        configuration.getAsciidoctorConfiguration().debug().accept("Copying " + entry + " to " + out);
                    } catch (final IOException e) {
                        throw new IllegalStateException(e);
                    }
                });
            }
        } catch (final IOException | java.net.URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    private static java.util.List<String> collectResourceEntries(final ClassLoader loader, final URI uri,
                                                                 final String prefix) throws IOException {
        final java.util.List<String> result = new ArrayList<>();
        if (uri.getScheme().equals("jar")) {
            final String path = uri.getRawSchemeSpecificPart();
            final int bang = path.indexOf("!/");
            if (bang < 0) {
                return result;
            }
            final URI jarUri = URI.create(path.substring(0, bang));
            try (final java.util.jar.JarFile jar = new java.util.jar.JarFile(new java.io.File(jarUri))) {
                jar.stream()
                        .filter(je -> !je.isDirectory() && je.getName().startsWith(prefix))
                        .forEach(je -> result.add(je.getName()));
            }
        } else {
            final Path dir = Path.of(uri);
            if (Files.isDirectory(dir)) {
                try (final Stream<Path> walk = Files.walk(dir)) {
                    walk.filter(Files::isRegularFile)
                            .map(p -> prefix + "/" + dir.relativize(p).toString().replace('\\', '/'))
                            .forEach(result::add);
                }
            } else if (Files.isRegularFile(dir)) {
                result.add(prefix);
            }
        }
        return result;
    }

    private Stream<String> findTemplate(final Path layout, final String it) {
        final Path resolved = layout.resolve(it);
        if (Files.exists(resolved)) {
            try (final BufferedReader r = Files.newBufferedReader(resolved, StandardCharsets.UTF_8)) {
                // materialize it to close the stream there
                return r.lines().collect(toList()).stream();
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
        }
        final InputStream stream = MiniSite.class.getClassLoader()
                .getResourceAsStream("yupiik-tools-maven-plugin/minisite/" + it);
        if (stream == null) {
            configuration.getAsciidoctorConfiguration().info().accept("No '" + it + "' template found");
            return null;
        }
        try (final BufferedReader r = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            // materialize it to close the stream there
            return r.lines().collect(toList()).stream();
        } catch (final IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public Object createOptions() {
        return configuration.getAsciidoc().createOptions(configuration);
    }

    /**
     * Owns the rendering executor based on the configured thread count and submits page/blog renders concurrently.
     * Implements {@link AutoCloseable} so a {@code try}-with-resources can route tasks, wait for completion and
     * release any service it created. Used for:
     * <ul>
     *   <li>{@code > 0} a fixed thread pool of that size (owned: shut down by {@link #close()});</li>
     *   <li>{@code 0} sequential - each task runs inline on the caller thread via {@code Runnable::run};</li>
     *   <li>{@code < 0} virtual threads when available, otherwise the shared {@link ForkJoinPool#commonPool()}
     *       (the shared pool is not owned so it is never shut down).</li>
     * </ul>
     */
    protected static final class RenderingExecutor implements AutoCloseable {
        private final Executor executor;
        private final ExecutorService owned;
        private final Consumer<String> warn;
        private final Consumer<String> error;
        private final Lock lock = new ReentrantLock();
        private final Condition pendingDone = lock.newCondition();
        private final IllegalStateException failures = new IllegalStateException("Minisite rendering failed, see the suppressed exceptions");
        private int pending;

        protected RenderingExecutor(final int threads, final Consumer<String> warn, final Consumer<String> error) {
            this.warn = warn;
            this.error = error;
            if (threads > 0) {
                owned = Executors.newFixedThreadPool(threads);
                executor = owned;
            } else if (threads == 0) {
                owned = null;
                executor = Runnable::run; // sequential: each task runs on the caller thread
            } else { // < 0: virtual threads when available, otherwise the shared common pool
                owned = virtualThreadExecutorIfAvailable();
                executor = owned == null ? ForkJoinPool.commonPool() : owned;
            }
        }

        /**
         * The underlying {@link Executor} this rendering executor runs tasks on, exposed so other phases (such as the
         * LLM embedding computation) can share the exact same pool instance instead of allocating a second one.
         */
        protected Executor executor() {
            return executor;
        }

        protected void route(final Runnable task) {
            lock.lock();
            try {
                pending++;
            } finally {
                lock.unlock();
            }
            executor.execute(() -> {
                try {
                    task.run();
                } catch (final Throwable failure) {
                    failures.addSuppressed(failure); // Throwable#addSuppressed is synchronized, so the workers can share it
                    error.accept("Rendering failed: " + failure); // Maven prints the suppressed exceptions only with -e
                } finally {
                    lock.lock();
                    try {
                        pending--;
                        if (pending == 0) {
                            pendingDone.signalAll();
                        }
                    } finally {
                        lock.unlock();
                    }
                }
            });
        }

        /**
         * Blocks until every task routed so far has completed, then throws when any of them failed:
         * one {@link IllegalStateException} whose suppressed exceptions are the failures of all the tasks.
         * An interruption while waiting is added to the same exception.
         */
        protected void await() {
            lock.lock();
            try {
                while (pending > 0) {
                    try {
                        pendingDone.await();
                    } catch (final InterruptedException e) {
                        Thread.currentThread().interrupt();
                        failures.addSuppressed(e);
                        throw failures;
                    }
                }
            } finally {
                lock.unlock();
            }
            if (failures.getSuppressed().length > 0) {
                throw failures;
            }
        }

        @Override
        public void close() {
            if (owned == null) {
                return; // sequential or shared common pool: not owned, never shut down
            }
            owned.shutdown();
            try {
                if (!owned.awaitTermination(1, TimeUnit.DAYS)) {
                    warn.accept("Minisite rendering did not terminate within 1 day");
                }
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                owned.shutdownNow();
            }
        }
    }

    /**
     * Returns a per-task virtual-thread executor on JDK 21+, or {@code null} when unavailable so the callers
     * fall back to {@link ForkJoinPool#commonPool()}. Reflection is required because this module is compiled
     * with a Java 8 source/target while virtual threads only exist on JDK 21+.
     */
    private static ExecutorService virtualThreadExecutorIfAvailable() {
        try {
            final var threadClass = Thread.class;
            final var ofVirtual = threadClass.getMethod("ofVirtual");
            if (ofVirtual.invoke(null) != null) { // Thread.ofVirtual() exists -> JDK 21+
                final var factory = Executors.class.getMethod("newVirtualThreadPerTaskExecutor");
                return (ExecutorService) factory.invoke(null);
            }
        } catch (final ReflectiveOperationException ignored) {
            // not JDK 21+, fall back to the common pool
        }
        return null;
    }

    @RequiredArgsConstructor
    public static class BlogPage {
        private final Page page;
        private final OffsetDateTime publishedDate;
    }

    @RequiredArgsConstructor
    public static class Page {
        private final String relativePath;
        private final String title;
        private final Map<String, String> attributes;
        private final String content;
    }

    /**
     * One entry of a left menu: the value of its {@code minisite-menu-<position>} attribute, its {@code -title} and
     * {@code -icon} attributes, or {@code null}, and the entries under it.
     */
    protected record MenuEntry(String target, String title, String icon, List<MenuEntry> children) {
    }

    private static class NavLink {
        private final String label;
        private final String link;

        private NavLink(final Map<String, String> props, final String prefix) {
            this.label = props.get(prefix + "label");
            this.link = ofNullable(props.get(prefix + "link"))
                    .filter(Predicate.not(String::isBlank))
                    .orElseGet(() -> label == null || label.isBlank() ? null : label.toLowerCase(ROOT).replace(' ', '-') + ".html");
        }
    }
}
