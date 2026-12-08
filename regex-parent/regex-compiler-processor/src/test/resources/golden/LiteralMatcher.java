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
// tag::literal[]
    // Match a run of case-sensitive BMP literals.
    static int m$1(final CharSequence in, final int pos, final int start, final int end, final boolean anchoring, final boolean transparent, final int[] caps, final int depth, final int[] state) {
        final var literal = "abc";
        if (in instanceof String && end - pos >= literal.length()) {
            if (!((String) in).startsWith(literal, pos)) { return -1; }
        } else {
            for (var i = 0; i < literal.length(); i++) {
                if (i >= end - pos) {
                    if (state != null) { state[0] = 1; }
                    return -1;
                }
                if (in.charAt(pos + i) != literal.charAt(i)) { return -1; }
            }
        }
        return pos + literal.length();
    }
// end::literal[]
