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
 * Eight distinct grammars from thirteen numeric Pattern.compile declarations under
 * simple-language-tokenizer/src/main/java/io/yupiik/language/tokenizer/languages/.
 * Expressions and flags intentionally preserve the production lexical rules, not language specifications.
 */
public interface ProductionTokenizerPatterns {
    // JavaTokenizer.java, JavaScriptTokenizer.java, TypeScriptTokenizer.java, PythonTokenizer.java,
    // SqlTokenizer.java: NUMBER (five identical declarations, default flags).
    @GeneratedPattern("(?:0[xX][0-9a-fA-F_]+|0[bB][01_]+|(?:[0-9][0-9_]*(?:\\.[0-9_]*)?|\\.[0-9_]+)(?:[eE][+-]?[0-9_]+)?)[fFdDlLnN]?")
    Regex commonNumber();

    // KotlinTokenizer.java, GroovyTokenizer.java: JVM_NUMBER (two identical declarations, default flags).
    @GeneratedPattern("(?:0[xX][0-9a-fA-F][0-9a-fA-F_]*|0[bB][01][01_]*|" +
            "(?:[0-9][0-9_]*(?:\\.(?!\\.)[0-9_]*)?|\\.[0-9][0-9_]*)(?:[eE][+-]?[0-9][0-9_]*)?)[uU]?[lLfFdDgG]?")
    Regex kotlinGroovyNumber();

    // GoTokenizer.java: GO_NUMBER (default flags).
    @GeneratedPattern("(?:0[xX]_?(?:[0-9a-fA-F][0-9a-fA-F_]*(?:\\.(?!\\.)[0-9a-fA-F_]*)?|\\.[0-9a-fA-F][0-9a-fA-F_]*)(?:[pP][+-]?[0-9][0-9_]*)?|" +
            "0[bB]_?[01][01_]*|0[oO]_?[0-7][0-7_]*|(?:[0-9][0-9_]*(?:\\.(?!\\.)[0-9_]*)?|\\.[0-9][0-9_]*)(?:[eE][+-]?[0-9][0-9_]*)?)i?")
    Regex goNumber();

    // JsonTokenizer.java: JSON_NUMBER (default flags).
    @GeneratedPattern("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")
    Regex jsonNumber();

    // JsonTokenizer.java: JSON5_NUMBER (default flags).
    @GeneratedPattern("[+-]?(?:Infinity|NaN|0[xX][0-9a-fA-F]+|(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?)")
    Regex json5Number();

    // IniTokenizer.java: NUMBER (default flags).
    @GeneratedPattern("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?")
    Regex iniNumber();

    // ConfigurationTokenizerSupport.java: NUMBER, used by YamlTokenizer.java.
    @GeneratedPattern(value = "[+-]?(?:0[xX][0-9a-fA-F_]+|0[oO][0-7_]+|0[bB][01_]+|(?:[0-9][0-9_]*(?:\\.[0-9_]*)?|\\.[0-9_]+)(?:[eE][+-]?[0-9_]+)?|inf|nan|\\.inf|\\.nan)",
            flags = RegexFlags.CASE_INSENSITIVE)
    Regex yamlNumber();

    // ConfigurationTokenizerSupport.java: TOML_NUMBER (default flags), used by TomlTokenizer.java.
    @GeneratedPattern("(?:0x[0-9a-fA-F_]+|0o[0-7_]+|0b[01_]+|" +
            "[+-]?(?:(?:0|[1-9][0-9_]*)(?:\\.[0-9_]+)?(?:[eE][+-]?[0-9_]+)?|inf|nan))")
    Regex tomlNumber();
}
