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

/**
 * Fixed AsciiDoc corpus patterns, with the original default flags.
 */
public interface AsciiDocPatterns {
    // parser/attribute/HeaderAttributeEffects.java:INTEGER
    @GeneratedPattern("[+-]?[0-9]+")
    Regex integer();

    // renderer/pdf/FoRenderer.java:LENGTH
    @GeneratedPattern("[0-9]+(?:\\.[0-9]+)?(?:%|pt|pc|px|mm|cm|in|em)?")
    Regex length();

    // parser/internal/ParserSibling.java:ATTRIBUTE_DEFINITION
    @GeneratedPattern("^:(?<name>[^\\n\\t:]+):([ \\t]+(?<value>.+))?[ \\t]*$")
    Regex attributeDefinition();

    // parser/block/HeaderParser.java:HEADER_MACRO
    @GeneratedPattern("^[a-zA-Z0-9_+:.-]+::[^\\[]*\\[.*\\]\\s*$")
    Regex headerMacro();

    // parser/internal/ParserSibling.java:ATTRIBUTE_VALUE
    @GeneratedPattern("\\{(?<name>[^ }]+)}")
    Regex attributeReference();

    // parser/inline/InlineParser.java:EMAIL_PATTERN
    @GeneratedPattern("[\\w.+-]+@[\\w.-]+\\.[a-zA-Z]{2,}")
    Regex email();

    // renderer/pdf/FoRenderer.java:GRAPHEME
    @GeneratedPattern("\\X")
    Regex grapheme();
}
