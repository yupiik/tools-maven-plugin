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
package io.yupiik.regex.compiler;

import io.yupiik.regex.api.GeneratedPattern;
import io.yupiik.regex.api.Regex;
import io.yupiik.regex.api.RegexFlags;

/**
 * Fixed production Java expressions outside asciidoc-java and simple-language-tokenizer.
 * Paths below are module-relative source paths (under src/main/java).
 * Representative configured expressions are deliberately labelled, not production constants.
 * Inline flags are retained verbatim; explicit Pattern flags use RegexFlags.
 */
public interface ProductionOtherPatterns {
    // asciidoc parser/preprocessor/IncludeParser.java: parse tag selectors.
    @GeneratedPattern("[,;]")
    Regex includeSeparators();

    // asciidoc renderer/html/AsciidoctorLikeHtmlRenderer.java: menu path.
    @GeneratedPattern(">")
    Regex menuSeparator();
    // ascii2svg/io/yupiik/tools/ascii2svg/Canvas.java:OBJ_TAG_RE (also used by Svg).
    @GeneratedPattern("(\\d+)\\s*,\\s*(\\d+)$")
    Regex coordinates();

    // codec-core/io/yupiik/tools/codec/simple/SimpleCodec.java:ENCRYPTED_PATTERN.
    @GeneratedPattern(value = ".*?[^\\\\]?\\{(?<value>.*?[^\\\\])\\}.*", flags = RegexFlags.DOTALL)
    Regex encrypted();

    // env-manager/io/yupiik/dev/provider/model/Version.java:DOT_SPLITTER;
    // html-versioning-injector/io/yupiik/tools/injector/versioning/VersioningInjector.java:110-111;
    // yupiik-tools-maven-plugin/io/yupiik/maven/mojo/SynchronizeReleasesToGithubReleasesMojo.java:429.
    @GeneratedPattern("\\.")
    Regex versionDots();

    // env-manager/io/yupiik/dev/provider/sdkman/SdkManClient.java:oldVersionsSplitter.
    @GeneratedPattern(" +")
    Regex sdkSpaces();

    // generic-static-generator/io/yupiik/tools/generator/generic/contributor/impl/JavaContributor.java:MJAR_PATTERN.
    @GeneratedPattern(".*/META-INF/versions/[0-9]+/$")
    Regex multiReleasePath();

    // minisite-core/io/yupiik/tools/minisite/MiniSite.java:linkTitleReplacement.
    @GeneratedPattern("[\"\n]")
    Regex linkTitle();

    // minisite-core/io/yupiik/tools/minisite/action/builtin/LlmEmbeddingGenerator.java:NORMALIZE_CLEAN.
    @GeneratedPattern("[\\p{InCombiningDiacriticalMarks}]")
    Regex combiningMarks();

    // Same source:NORMALIZE_CONTROL.
    @GeneratedPattern("[\\p{Cc}\\p{Cf}]")
    Regex controls();

    // Same source:PRE_TOKENIZE (default ASCII whitespace/punctuation semantics).
    @GeneratedPattern("[\\s\\p{Punct}]+")
    Regex punctuation();

    // minisite-core/io/yupiik/maven/service/action/builtin/MojoDocumentationGeneration.java:CODE.
    // The literal pipe in the character class is intentional, as in production.
    @GeneratedPattern(value = "\\{@code[ |\n]+(?<content>[^}]+)}", flags = RegexFlags.DOTALL)
    Regex javadocCode();

    // slides-core/io/yupiik/tools/slides/YupiikSlidesRenderer.java:IMAGE_BLOCK.
    @GeneratedPattern(value = "<div class=\"imageblock( [^\"]*)?\">\\s*<div class=\"content\">(.*?)</div>\\s*</div>", flags = RegexFlags.DOTALL)
    Regex imageBlock();

    // Same source:PREAMBLE; declared in production but no identified call site.
    @GeneratedPattern("(?s)<div id=\"preamble\">.*?<div class=\"sectionbody\">(.*?)</div>\\s*</div>")
    Regex preamble();

    // slides-core/io/yupiik/tools/slides/BespokeSlideRenderer.java:267 local link matcher.
    @GeneratedPattern("link:([^\\s\\[\\]]+)\\[([^\\]]*)]")
    Regex inlineLink();

    // yupiik-tools-cli/io/yupiik/tools/cli/command/AsciidocCommand.java:URI_SCHEME;
    // yupiik-tools-maven-plugin/io/yupiik/maven/mojo/AsciidocMojo.java:URI_SCHEME (identical).
    @GeneratedPattern(value = "[a-zA-Z][a-zA-Z0-9+.-]*:.*", flags = RegexFlags.DOTALL)
    Regex uriScheme();

    // html-versioning-injector/io/yupiik/tools/injector/versioning/VersioningInjectorConfiguration.java:versionFoldersPattern default.
    @GeneratedPattern("v?\\p{Digit}+\\.\\p{Digit}+(\\.\\p{Digit}+?(\\-[a-zA-Z0-9]+)?)")
    Regex defaultVersion();

    // Same source:includes default (without the configuration's regex: prefix).
    @GeneratedPattern(".+\\.html")
    Regex defaultHtmlInclude();

    // minisite-core/io/yupiik/tools/minisite/InvertedIndexService.java:282 direct String.split.
    @GeneratedPattern("[^a-z0-9]+")
    Regex indexTokens();

    // minisite-core/io/yupiik/tools/minisite/MiniSiteConfiguration.java:direct String.replaceAll.
    @GeneratedPattern("[\\W]")
    Regex nonWord();

    // minisite-core/io/yupiik/tools/minisite/MiniSite.java:761 direct String.replaceFirst.
    @GeneratedPattern("^/")
    Regex leadingSlash();

    // minisite-core/io/yupiik/maven/service/action/builtin/json/JsonSchema2Adoc.java:277 direct String.replaceFirst.
    @GeneratedPattern("#/")
    Regex schemaReference();

    // slides-core/io/yupiik/tools/slides/YupiikSlidesRenderer.java:extract links direct String.replaceFirst.
    @GeneratedPattern("^mailto:")
    Regex mailtoPrefix();

    // Same source:direct String.replaceFirst (not the whole-input URI_SCHEME above).
    @GeneratedPattern("^[a-zA-Z][a-zA-Z0-9+.-]*://")
    Regex schemePrefix();

    // Same source:postProcess direct String.replaceFirst, inline DOTALL preserved.
    @GeneratedPattern("(?s)\\s*<div class=\"details\">.*?</div>\\s*")
    Regex detailsRemoval();

    // Same source:postProcess; distinct from the PREAMBLE constant above.
    @GeneratedPattern("(?s)\\s*<div id=\"preamble\">.*?</div>\\s*")
    Regex preambleRemoval();

    // slides-core/io/yupiik/tools/slides/Slides.java:render;
    // yupiik-tools-maven-plugin/io/yupiik/maven/mojo/PDFMojo.java:execute.
    // Leading dot is intentionally a wildcard, not an escaped extension separator.
    @GeneratedPattern(".adoc$")
    Regex adocSuffix();

    // yupiik-tools-maven-plugin/io/yupiik/maven/mojo/CucumberReport2Asciidoc.java:toId.
    @GeneratedPattern("[^A-Za-z0-9_-]")
    Regex cucumberId();

    // yupiik-tools-maven-plugin/io/yupiik/maven/mojo/SynchronizeReleasesToGithubReleasesMojo.java:upload URL cleanup.
    @GeneratedPattern("\\{[^}]+}")
    Regex uriTemplate();

    // ascii2svg/io/yupiik/tools/ascii2svg/Canvas.java:constructor (String.split).
    @GeneratedPattern("\n")
    Regex newline();

    // minisite-core/io/yupiik/tools/minisite/MiniSite.java:categories (String.split).
    @GeneratedPattern(",")
    Regex comma();

    // env-manager/io/yupiik/dev/command/Run.java:execute (String.split).
    @GeneratedPattern(";")
    Regex semicolon();

    // generic-static-generator/io/yupiik/tools/generator/generic/contributor/impl/HttpContributor.java:99 JSON pointer segments.
    @GeneratedPattern("/")
    Regex slash();

    // env-manager/io/yupiik/dev/provider/sdkman/SdkManClient.java:listTools.
    @GeneratedPattern("\\|")
    Regex pipe();

    // env-manager/io/yupiik/dev/provider/central/Gav.java:of.
    @GeneratedPattern(":")
    Regex colon();

    // minisite-core/io/yupiik/tools/minisite/MiniSite.java:query parameter parsing.
    @GeneratedPattern("&")
    Regex ampersand();

    // Same source:query parameter key/value parsing (default split limit, not 2).
    @GeneratedPattern("=")
    Regex equalsSign();

    // minisite-core/io/yupiik/maven/service/action/builtin/json/JsonSchema2Adoc.java:title segments.
    @GeneratedPattern("_")
    Regex underscore();

    // minisite-core/io/yupiik/tools/minisite/MiniSiteConfiguration.java:name segments (one space, not +).
    @GeneratedPattern(" ")
    Regex space();

    // generic-static-generator/io/yupiik/tools/generator/generic/contributor/impl/gitlab/GitlabService.java:255 header values.
    @GeneratedPattern(", ")
    Regex commaSpace();

    // Representative ONLY: minisite-core/io/yupiik/tools/minisite/MiniSite.java:116 ignoredPages regex: configuration;
    // also representative of html-versioning-injector configured include/exclude whole-match predicates.
    @GeneratedPattern(".*(?:draft|private).*\\.html")
    Regex representativePageFilter();

    // Representative ONLY: yupiik-tools-maven-plugin/io/yupiik/maven/mojo/GitReportMojo.java:290 user committer email predicate.
    @GeneratedPattern("[^@\\s]+@example\\.org")
    Regex representativeCommitterEmail();

    // Representative ONLY: yupiik-tools-maven-plugin/io/yupiik/maven/mojo/BaseCryptPropertiesMojo.java:140 regex: asPredicate (find).
    @GeneratedPattern("(?:password|secret|token)")
    Regex representativePropertyKey();

    // Representative ONLY: minisite-core/io/yupiik/tools/minisite/action/builtin/ReplaceInFile.java:42-44 and
    // html-versioning-injector/io/yupiik/tools/injector/versioning/VersioningInjector.java:173-197 configured replacement.
    @GeneratedPattern("version=\"([^\"]*)\"")
    Regex representativeConfiguredReplacement();

    // Representative ONLY: yupiik-tools-maven-plugin/io/yupiik/maven/service/confluence/ConfluenceService.java:130,340:
    // href expression assembled from a URL name, replacing '-' with unescaped regex '.'.
    @GeneratedPattern("href=\"guide.page.html\"")
    Regex representativeConfluenceHref();
}
