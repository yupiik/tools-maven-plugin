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
 * The 33 fixed AsciiDoc definitions not declared in {@link AsciiDocPatterns}.
 * Source paths below are relative to asciidoc-java/src/main/java/io/yupiik/asciidoc/.
 * List entries are identified by their production literal or boundary index.
 */
public interface ProductionAsciiDocPatterns {
    // parser/substitution/InlineReplacements.java:CHARACTER_REFERENCE
    @GeneratedPattern("&amp;((?:[A-Za-z][A-Za-z0-9]*|#[0-9]+|#x[0-9A-Fa-f]+);)")
    Regex inlineCharacterReference();

    // parser/substitution/InlineReplacements.java:REPLACEMENTS, literal (C)
    @GeneratedPattern("\\\\?\\(C\\)")
    Regex copyright();

    // parser/substitution/InlineReplacements.java:REPLACEMENTS, literal (R)
    @GeneratedPattern("\\\\?\\(R\\)")
    Regex registered();

    // parser/substitution/InlineReplacements.java:REPLACEMENTS, literal (TM)
    @GeneratedPattern("\\\\?\\(TM\\)")
    Regex trademark();

    // parser/substitution/InlineReplacements.java:REPLACEMENTS[3], also DASH_BOUNDARIES[3]
    @GeneratedPattern("(?: |\\n|^|\\\\)--(?: |\\n|$)")
    Regex boundaryDash();

    // parser/substitution/InlineReplacements.java:REPLACEMENTS, word-internal --
    @GeneratedPattern("(?U)(?<=\\w)\\\\?--(?=\\w)")
    Regex wordDash();

    // parser/substitution/InlineReplacements.java:REPLACEMENTS, literal ...
    @GeneratedPattern("\\\\?\\.\\.\\.")
    Regex ellipsis();

    // parser/substitution/InlineReplacements.java:REPLACEMENTS, literal `'
    @GeneratedPattern("\\\\?`'")
    Regex backtickApostrophe();

    // parser/substitution/InlineReplacements.java:REPLACEMENTS, word-internal apostrophe
    @GeneratedPattern("(?<=[\\p{L}\\p{N}])\\\\?'(?=\\p{L})")
    Regex wordApostrophe();

    // parser/substitution/InlineReplacements.java:REPLACEMENTS, literal ->
    @GeneratedPattern("\\\\?->")
    Regex rightArrow();

    // parser/substitution/InlineReplacements.java:REPLACEMENTS, literal =>
    @GeneratedPattern("\\\\?=>")
    Regex rightDoubleArrow();

    // parser/substitution/InlineReplacements.java:REPLACEMENTS, literal <-
    @GeneratedPattern("\\\\?<-")
    Regex leftArrow();

    // parser/substitution/InlineReplacements.java:REPLACEMENTS, literal <=
    @GeneratedPattern("\\\\?<=")
    Regex leftDoubleArrow();

    // parser/substitution/InlineReplacements.java:PASS_REPLACEMENTS, literal -&gt;
    @GeneratedPattern("\\\\?-&gt;")
    Regex encodedRightArrow();

    // parser/substitution/InlineReplacements.java:PASS_REPLACEMENTS, literal =&gt;
    @GeneratedPattern("\\\\?=&gt;")
    Regex encodedRightDoubleArrow();

    // parser/substitution/InlineReplacements.java:PASS_REPLACEMENTS, literal &lt;-
    @GeneratedPattern("\\\\?&lt;-")
    Regex encodedLeftArrow();

    // parser/substitution/InlineReplacements.java:PASS_REPLACEMENTS, literal &lt;=
    @GeneratedPattern("\\\\?&lt;=")
    Regex encodedLeftDoubleArrow();

    // parser/substitution/InlineReplacements.java:DASH_BOUNDARIES[0]
    @GeneratedPattern("(?: |\\n|\\\\)--(?: |\\n)")
    Regex interiorDash();

    // parser/substitution/InlineReplacements.java:DASH_BOUNDARIES[1]
    @GeneratedPattern("(?: |\\n|\\\\)--(?: |\\n|$)")
    Regex endDash();

    // parser/substitution/InlineReplacements.java:DASH_BOUNDARIES[2]
    @GeneratedPattern("(?: |\\n|^|\\\\)--(?: |\\n)")
    Regex startDash();

    // parser/block/HeaderParser.java:MAN_PAGE_TITLE
    @GeneratedPattern("^(\\S[^()\\s]*)\\((\\d+)\\)$")
    Regex manPageTitle();

    // parser/block/HeaderParser.java:AUTHOR_DELIMITER
    @GeneratedPattern(";(?: |$)")
    Regex authorDelimiter();

    // parser/block/HeaderParser.java:AUTHOR_INFO
    @GeneratedPattern(value = "^(?<first>\\w[\\w\\-'.]*)(?: +(?<second>\\w[\\w\\-'.]*))?(?: +(?<third>\\w[\\w\\-'.]*))?(?: +<(?<mail>[^>]+)>)?$",
            flags = {RegexFlags.UNICODE_CHARACTER_CLASS})
    Regex authorInfo();

    // parser/block/HeaderParser.java:WHITESPACES
    @GeneratedPattern("\\s+")
    Regex whitespaces();

    // parser/block/HeaderParser.java:REVISION_INFO
    @GeneratedPattern("^(?:[^\\d{]*(.*?),)? *(?!:)(.*?)(?: *(?!^),?: *(.*))?$")
    Regex revisionInfo();

    // parser/block/HeaderParser.java:XML_TAG
    @GeneratedPattern("<[^>]+>")
    Regex xmlTag();

    // parser/inline/InlineParser.java:NATIVE_MACRO_PREFIX
    @GeneratedPattern("(?:footnote:[\\p{L}\\p{N}_-]*|footnoteref:|(?:kbd|btn|indexterm2?):|" +
            "(?:pass|stem|latexmath|asciimath):(?:[a-z]+(?:,[a-z-]+)*)?|" +
            "(?:link|mailto):(?:[^:\\s\\[][^\\s\\[]*)?|" +
            "(?:image|icon):[^:\\s\\[](?:[^\\n\\[]*[^\\s\\[])?|" +
            "menu:[\\p{L}\\p{N}_&](?:[^\\n\\[]*[^\\s\\[])?|" +
            "xref:[\\p{L}\\p{N}_#/.:{][^\\[]*|" +
            "(?:https?|ftps?|irc|file)://[^\\s\\[]*|" +
            "(?<![\\p{L}\\p{N}_-])(?:include|ifdef|ifndef|ifeval|endif|image|audio|video|toc)::[^\\s\\[]*)\\[\\z")
    Regex nativeMacroPrefix();

    // renderer/pdf/FoRenderer.java:SCHEME
    @GeneratedPattern(value = "^[a-zA-Z][a-zA-Z0-9+.-]*:.*", flags = {RegexFlags.DOTALL})
    Regex scheme();

    // renderer/pdf/FoRenderer.java:ENTITIES
    @GeneratedPattern("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos|nbsp|vert|lbrack|rbrack|num);")
    Regex entities();

    // renderer/html/HtmlEscaping.java:CHARACTER_REFERENCE
    @GeneratedPattern("&(?:[a-zA-Z][a-zA-Z]+\\d{0,2}|#\\d\\d\\d{0,4}|#x[\\da-fA-F]{3,6});")
    Regex htmlCharacterReference();

    // renderer/html/TocVisitor.java:DROP_ANCHOR_RX
    @GeneratedPattern("<(?:a\\b[^>]*|/a)>")
    Regex dropAnchor();

    // model/ConditionalBlock.java:OR_SEPARATOR
    @GeneratedPattern(",")
    Regex orSeparator();

    // model/ConditionalBlock.java:AND_SEPARATOR
    @GeneratedPattern("\\+")
    Regex andSeparator();
}
