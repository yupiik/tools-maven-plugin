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

import java.util.List;

import static io.yupiik.regex.compiler.ProductionWorkload.Operation.MATCHES;
import static io.yupiik.regex.compiler.ProductionWorkload.Operation.REGION_LOOKING_AT;

/**
 * Eight seeds per production grammar; corpus-length expansion belongs to the parent harness.
 * Source paths below are relative to simple-language-tokenizer/src/main/java/io/yupiik/language/tokenizer/languages/.
 * Region workloads model a retained matcher with region(position, source.length()).lookingAt() and end().
 * They exercise the regex primitive, not the tokenizer's comment, quote, identifier or numeric-start dispatch.
 * Malformed numbers can therefore still yield valid numeric prefixes in region workloads.
 */
public final class ProductionTokenizerCases {
    private ProductionTokenizerCases() {
        // No instances.
    }

    public static List<ProductionWorkload> cases() {
        final var patterns = ProductionTokenizerPatternsImpl.INSTANCE;
        return List.of(
                // JavaTokenizer.java, JavaScriptTokenizer.java, TypeScriptTokenizer.java,
                // PythonTokenizer.java and SqlTokenizer.java: Tokenization.step(), NUMBER region + end.
                new ProductionWorkload("tokenizer-common-number", patterns.commonNumber(), REGION_LOOKING_AT,
                        new String[]{
                                "42",
                                "int count = 0xCA_FE; double ratio = .125e+2D;\n",
                                "const n = 0b1010_0101n; let total = 12_345.67e-8;\n",
                                "SELECT price * 1.25, 0xFF FROM items WHERE id = 42;\n",
                                "value = " + "1234567890_".repeat(16) + "e+123;\n",
                                "0x_; 0b_; 12e+; 1__2; ._; 123abc;\n",
                                "name = \"\u6f22\u5b57\ud83d\ude00\"; \u0661\u0662 + 7; \ud8009\udc00;\n",
                                ". 1..2 0x 0b 3e- 9"
                        }, "", 0),
                // KotlinTokenizer.java and GroovyTokenizer.java: Tokenization.step(), JVM_NUMBER region + end.
                new ProductionWorkload("tokenizer-kotlin-groovy-number", patterns.kotlinGroovyNumber(), REGION_LOOKING_AT,
                        new String[]{
                                "42uL",
                                "val range = 1..10; val mask = 0xCA_FEuL;\n",
                                "def amount = .125G; def scale = 12_345.67e-8D;\n",
                                "val bits = 0b1010_0101L; val tail = 9.\n",
                                "val huge = " + "1234567890_".repeat(16) + "e+123F;\n",
                                "0x_; 0b_; 12e+; ._; 1__2; 7uLL;\n",
                                "val \u03c0 = 3.14; \"\ud83d\ude00\"; \u0661\u0662; \ud8009\udc00;\n",
                                ". 1...2 0x 0b 3e- 9"
                        }, "", 0),
                // GoTokenizer.java: Tokenization.step(), GO_NUMBER region + end (including imaginary suffix).
                new ProductionWorkload("tokenizer-go-number", patterns.goNumber(), REGION_LOOKING_AT,
                        new String[]{
                                "42i",
                                "z := 0x_1.fp+2i; mask := 0b_1010; mode := 0o_755\n",
                                "ratio := .125e-2; count := 12_345; z := 2.5i\n",
                                "x := 1..2; y := 0x.8p-1; z := 9.\n",
                                "huge := " + "1234567890_".repeat(16) + "e+123i\n",
                                "0x_; 0b_; 0o8; 0x1p+; 12e+; ._;\n",
                                "\u03c0 := 3.14; s := \"\ud83d\ude00\"; \u0661\u0662; \ud8009\udc00;\n",
                                ". 1...2 0x 0b 3e- 9"
                        }, "", 0),
                // JsonTokenizer.java: Tokenization.step(), extended=false, JSON_NUMBER region + end.
                new ProductionWorkload("tokenizer-json-number", patterns.jsonNumber(), REGION_LOOKING_AT,
                        new String[]{
                                "-42",
                                "{\"count\":42,\"ratio\":-0.125e+2,\"items\":[0,1,2]}",
                                "[1.25,2E-3,-0,1234567890]",
                                "{\"bad\":[01,1.,1e+,--2,+3,.5]}",
                                "{\"huge\":" + "1234567890".repeat(16) + ".125e+123}",
                                "{\"text\":\"no numeric value\",\"value\":null}",
                                "{\"\u6f22\u5b57\ud83d\ude00\":[\u0661\u0662,7],\"bad\":\"\ud8009\udc00\"}",
                                "- . 1e- 00 9"
                        }, "", 0),
                // JsonTokenizer.java: Tokenization.step(), extended=true, JSON5_NUMBER region + end.
                // Bare Infinity/NaN take the identifier path in production; signed forms exercise this regex.
                new ProductionWorkload("tokenizer-json5-number", patterns.json5Number(), REGION_LOOKING_AT,
                        new String[]{
                                "+42",
                                "{count:0xCAFE,ratio:+.125e+2,tail:9.,}",
                                "[+Infinity,-Infinity,+NaN,-NaN,0Xff,.5]",
                                "{bad:[0x,1e+,--2,+.,0x_G,1_000]}",
                                "{huge:" + "1234567890".repeat(16) + ".125e+123}",
                                "{text:'no numeric value',value:null}",
                                "{\u03c0:3.14,text:'\ud83d\ude00',bad:[\u0661\u0662,\ud8009\udc00]}",
                                "+ - . 1e- 0x 9"
                        }, "", 0),
                // IniTokenizer.java: assignment(), NUMBER.matcher(trimmed value substring).matches().
                new ProductionWorkload("tokenizer-ini-number", patterns.iniNumber(), MATCHES,
                        new String[]{
                                "42", "-12.5e+3", "+.125", "1234567890".repeat(16) + ".25E-123",
                                "1234567890".repeat(16) + "e+", "0xFF", "\u0661\u0662\ud83d\ude00", "\ud8009\udc00"
                        }, "", 0),
                // YamlTokenizer.java -> ConfigurationTokenizerSupport.java: scalar(), NUMBER.matches().
                // This isolates the numeric predicate, excluding the preceding YAML literal lookup.
                new ProductionWorkload("tokenizer-yaml-number", patterns.yamlNumber(), MATCHES,
                        new String[]{
                                "-12_345.5e+2", "+.INF", ".NaN", "0xCA_FE",
                                "1234567890_".repeat(16) + "5e-123",
                                "1234567890_".repeat(16) + "e+", "\u0661\u0662\ud83d\ude00", "\ud8009\udc00"
                        }, "", 0),
                // TomlTokenizer.java: tokenize() -> ConfigurationTokenizerSupport.java: tomlScalar(), TOML_NUMBER.matches().
                // Regex only: the production method additionally validates underscore placement iteratively.
                new ProductionWorkload("tokenizer-toml-number", patterns.tomlNumber(), MATCHES,
                        new String[]{
                                "-12_345.5e+2", "+inf", "0xCA_FE", "1234567890_".repeat(16) + "5e-123",
                                "1234567890_".repeat(16) + "e+", "01", "\u0661\u0662\ud83d\ude00", "\ud8009\udc00"
                        }, "", 0));
    }
}
