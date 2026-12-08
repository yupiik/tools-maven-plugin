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
'use strict';

// Verifies that the browser query stemmer embedded in minisite.js produces exactly the same
// stems as the Java indexer (io.yupiik.tools.minisite.stem.PorterStemmer) for every word of
// the shared corpus. The Java side is checked by PorterStemmerTest; this script checks the JS
// side against the same file so neither implementation can silently drift.
//
// Run with: node minisite-core/src/test/js/porter-stemmer-parity.js

const fs = require('fs');
const path = require('path');

const minisiteJs = path.join(__dirname,
  '../../main/resources/yupiik-tools-maven-plugin/minisite/assets/js/minisite.js');
const corpusPath = path.join(__dirname, '../resources/stem-corpus.txt');

const src = fs.readFileSync(minisiteJs, 'utf8');
const marker = 'var PorterStemmer = ';
const markerIndex = src.indexOf(marker);
if (markerIndex === -1) {
  console.error('FAIL: could not locate "' + marker + '" in ' + minisiteJs);
  process.exit(1);
}

// minisite.js is an IIFE, so the object is extracted by brace matching and evaluated on its
// own; the literal is self-contained (its methods only reference each other through `this`)
// and contains no braces inside string literals.
const objStart = src.indexOf('{', markerIndex + marker.length);
let depth = 0;
let objEnd = -1;
for (let i = objStart; i < src.length; i++) {
  if (src[i] === '{') {
    depth++;
  } else if (src[i] === '}') {
    depth--;
    if (depth === 0) {
      objEnd = i;
      break;
    }
  }
}
if (objEnd === -1) {
  console.error('FAIL: could not brace-match the PorterStemmer object literal');
  process.exit(1);
}
// eslint-disable-next-line no-eval
const PorterStemmer = eval('(' + src.slice(objStart, objEnd + 1) + ')');

const entries = fs.readFileSync(corpusPath, 'utf8')
  .split('\n')
  .map(it => it.trim())
  .filter(it => it !== '' && !it.startsWith('#'))
  .map(it => {
    const tab = it.indexOf('\t');
    return { word: it.slice(0, tab), expected: it.slice(tab + 1) };
  });

let failures = 0;
for (const entry of entries) {
  const actual = PorterStemmer.stem(entry.word);
  if (actual !== entry.expected) {
    failures++;
    console.error('FAIL: stem("' + entry.word + '") = "' + actual + '", expected "' + entry.expected + '"');
  }
}
if (failures > 0) {
  console.error(failures + ' stemmer parity failure(s): the JS query stemmer drifted from the Java indexer.');
  process.exit(1);
}
console.log('OK: ' + entries.length + ' words, JS and Java stemmers agree.');