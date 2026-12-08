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
package com.acme;

import java.util.ArrayList;
import java.util.List;

public final class Examples {
    private Examples() {
        // no instantiation
    }

    public static List<String> run() {
        final var output = new ArrayList<String>();
        // tag::usage[]
        final var patterns = ContactPatterns.INSTANCE;

        // Validate the whole input, without constructing a Matcher.
        output.add(Boolean.toString(patterns.isWord("Hello")));
        output.add(Boolean.toString(patterns.isZip("75001")));

        // Capture named groups.
        final var date = patterns.isoDate().matcher("2024-01-31");
        if (date.matches()) {
            output.add(date.group("year") + "/" + date.group("month"));
        }

        // Split and replace.
        output.add(String.join("|", patterns.listSeparator().split("a, b ,c")));
        output.add(patterns.listSeparator().matcher("a, b ,c").replaceAll(";"));

        // Each stream result is a snapshot, independent of later matcher movement.
        patterns.isoDate().matcher("2024-01-31 and 2025-02-01").results()
                .map(result -> result.group("year") + "@" + result.start())
                .forEach(output::add);
        // end::usage[]
        return output;
    }
}
