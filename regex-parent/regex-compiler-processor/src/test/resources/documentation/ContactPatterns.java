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
// tag::declaration[]
package com.acme;

import io.yupiik.regex.api.GeneratedPattern;
import io.yupiik.regex.api.Regex;
import io.yupiik.regex.api.RegexFlags;

public interface ContactPatterns {
    ContactPatterns INSTANCE = ContactPatternsImpl.INSTANCE;

    @GeneratedPattern("(?<year>\\d{4})-(?<month>\\d{2})-(?<day>\\d{2})")
    Regex isoDate();

    @GeneratedPattern("\\s*,\\s*")
    Regex listSeparator();

    @GeneratedPattern(value = "[a-z]+", flags = {RegexFlags.CASE_INSENSITIVE})
    boolean isWord(CharSequence candidate);

    @GeneratedPattern("[0-9]{5}")
    boolean isZip(String candidate);
}
// end::declaration[]
