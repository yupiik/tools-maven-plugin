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

public interface OpportunityPatterns {
    @GeneratedPattern("abcdef[0-9]") Regex prefix();
    @GeneratedPattern("(?:A[a-z]*Z|B[a-z]*Z|C[a-z]*Z|D[a-z]*Z|E[a-z]*Z|F[a-z]*Z|G[a-z]*Z|H[a-z]*Z|I[a-z]*Z|J[a-z]*Z|K[a-z]*Z|L[a-z]*Z|M[a-z]*Z|N[a-z]*Z|O[a-z]*Z|P[a-z]*Z)[0-9]") Regex branches();
    @GeneratedPattern("[A-Z]{3}:[0-9]{2}") Regex offset();
    @GeneratedPattern("[A-Z][0-9]Q[A-Z]") Regex offsetQ();
    @GeneratedPattern("[0-9]+0x") Regex loop();
    @GeneratedPattern("[0-9]+0x?") Regex loopControl();
    @GeneratedPattern("(a*)(b)(c)(d)(e)(f)(g)(h)(i)(j)(k)(l)(m)(n)(o)(p)(q)?") Regex snapshots();
}
