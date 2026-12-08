# Independent AsciiDoc.py 10.2.1 / Ruby 2.0.26 evidence

These are authored plain-data inputs and independently captured processor outputs, not Java-generated expectations.
The original review had 34 candidate probes; 31 were executed and 3 remain BLOCKED.
The original classification in `manifest.properties` is a hypothesis, not a conformance verdict.
In particular, literal table comments and continuation ownership did not establish the originally proposed common subset.

## Default: OFFLINE, Java 17 integrity only

`PythonOracleTest` verifies source/included-file/output/diagnostic SHA-256 values, explicit profiles, processor versions, effective Ruby compat-mode, blocked-case exclusion, and selected concrete recorded observations.
It does not launch Python, Ruby, a shell, a network client, or Java's parser by default.
The optional test factories return no tests when not enabled; that is not an oracle replay pass.
No runtime/package artifact is bundled here and no POM change is needed.

For isolated execution without Maven or a shared target directory, supply an existing JUnit console jar and a new approved output directory:

```sh
JUNIT=/absolute/path/to/junit-platform-console-standalone-1.13.4.jar
OUT=/absolute/path/to/approved/new/classes
mkdir -p "$OUT"
javac --release 17 -cp "$JUNIT" -d "$OUT" \
  asciidoc-java/src/test/java/io/yupiik/asciidoc/conformance/python/PythonOracleTest.java
java -jar "$JUNIT" execute \
  --class-path "$OUT:asciidoc-java/src/test/resources" \
  --select-class io.yupiik.asciidoc.conformance.python.PythonOracleTest
```

This default test needs only Java 17 and the project's existing JUnit dependency.
It is not a test of the current Java processor against Python.

## Explicit Python replay

Replay is opt-in with **all** of these absolute paths:

- `-Dasciidoc.python.replay=true`
- `-Dasciidoc.python.executable=/usr/bin/python3`
- `-Dasciidoc.python.runtime=/approved/path/to/verified/wheel/extraction`
- `-Dasciidoc.python.wheel=/approved/path/to/asciidoc-10.2.1-py2.py3-none-any.whl`
- `-Dasciidoc.python.bwrap=/usr/bin/bwrap`
- `-Dasciidoc.python.output=/approved/path/to/NEW/replay-output`

Pass these JVM properties before `-jar` in the Java command above.
No path is discovered from PATH, no download/install is attempted, and an unavailable namespace or runtime fails rather than falling back to unsandboxed conversion.
Replay validates the official wheel digest, every extracted archive file, absence of extra regular runtime files, configuration hashes, and the recorded Python executable digest before launching conversion.
The installed interpreter used for these captures is Python 3.14.8; a different binary requires a separately reviewed capture rather than silently changing the pin.
The explicit executable must be visible inside the read-only `/usr`, `/lib`, `/lib64` namespace mounts.
Runtime symlinks or extra configuration should not be added to the extraction.
The output directory must not already exist.

The 65 replay cases compare **byte-identical stdout and stderr plus exit status**, including one known Python `--safe` configuration failure.
That failure is not a successful HTML golden or a counter-semantics result.
The full invocation, controlled environment, exit code and duration are retained in the explicit replay output.
The raw commands recorded in capture metadata are evidence only; replay never evaluates them as shell commands.

## Explicit Java comparison report

`PythonCandidateReportTest` is OFF by default.
With compiled current Java classes available, enable it using:

- `-Dasciidoc.python.report=true`
- `-Dasciidoc.python.report.output=/approved/path/to/NEW/report-output`
- `-Dasciidoc.python.java.metadata=/absolute/path/to/source-and-dependency-snapshot.sha256`

Select `io.yupiik.asciidoc.conformance.python.PythonCandidateReportTest` instead of `PythonOracleTest` in JUnit.
The caller must compile the Java snapshot identified by that metadata; copying an unrelated metadata file does not establish provenance.
The report renders ASCIIDOCTOR-modern, ASCIIDOCTOR-legacy and BROAD-modern separately.
It captures HTML, parser diagnostics/exceptions and elapsed time, using an in-memory resolver restricted to the staged resources (or the explicitly authored missing file).
No blocked probe is parsed.
The report compares Python HTML5, Python XHTML 1.1 and Ruby HTML5 fragments independently, normalizing only CRLF and outer whitespace.
A passing report-generation test means the report was written, NOT that parity passed.
No DOM, browser/visual, entity, internal-whitespace or wrapper normalization is performed.

## Profiles and provenance

- Python: official PyPI wheel **10.2.1**, SHA-256 `3f277a636b617c9ce7e0b87bcaea51f144500e9a5c8a6488421ee24594850d40`, tag commit `21e33efe96ba9a51d99d1150691dae750afd6ed1`.
- Python COMPAT_MODE: **1**, unmodified package default; the CLI's future-compat handling is commented out upstream.
  The fixture named `attribute-list-legacy-vs-future` captures mode 1 only; it is not evidence that mode 2 was executed.
- Python invocation: `python3 -S -B -m asciidoc -e`, explicit wheel-provided `asciidoc.conf`, backend config and `lang-en.conf`, explicit backend, `-s` for fragments, `-o -`, file input.
  `-e` disables automatic local/user config and filter loading; no plugin/filter is selected.
  Full commands, config hashes and environment are retained per capture/in the manifest.
- Ruby: independently loaded **Asciidoctor 2.0.26**, reference commit `0b99b39c9df884d4aec13bba45f03cdbab505769`, installed Ruby **4.0.10**.
  Cached gem SHA-256 `16e3accf1fc206bbd6335848649d7fd65f31d2daa60d85af13d47a8ee4b071c1` matches official RubyGems metadata; all 99 archive files matched the installed gem.
  `capture.rb` uses HTML5, `safe: :safe`, staged-source base directory, `showtitle=false`, explicit fragment/standalone selection and recorded external attributes.
  This is deliberately **not** the existing include-disabled SECURE Ruby oracle profile.
- Both capture processes ran with a clean environment, controlled empty HOME, network/PID namespaces and read-only input/runtime mounts using bubblewrap.
  `/tmp` was private; only the per-capture result directory was writable.
  Ruby additionally required its existing read-only `/snap` runtime and gem mount.
  These controls are not a claim that either processor's own safe mode is a security sandbox.
- No authored execution, shell, arbitrary evaluation, injection, traversal or network-dependent probes were run.
  `comment-directives-opaque`, `ifeval-expression-scope` and `security-escaping-versus-raw` remain BLOCKED with no captured goldens.
  Ordinary counters and ifdef/ifndef directives were source-reviewed first.
- Captures comprise 103 invocations: 101 exit-zero results and 2 explicit failures.
  Exit zero is not evidence of no diagnostics: Ruby's API emits an ERROR for the missing include while the wrapper still exits zero.
- The first Ruby standalone invocation mounted only the gem's `lib` and failed to locate stylesheet data.
  Its failure is preserved; `ruby-html5-standalone-complete-gem` is the separately captured successful retry with the full gem mounted read-only.
- Python `--safe` fails on stock config `ifeval` before processing the authored counter source.
  No upstream code/configuration was patched to hide this.

Python XHTML 1.1 is not Ruby HTML5: it has a different doctype, namespace/language declarations, void syntax and templates.
Even Python HTML5 uses different paragraph layout, preambles, monospace spans, table styles and standalone assets from Ruby HTML5.
Java's `setLegacyHtml(true)` selects historical Java renderer behavior (including highlightjs/list/preamble conventions), not Python grammar or an XHTML backend.
See the isolated Java report for concrete counter, plus-span, title, attribute-precedence and CSV differences; no blanket `python` or `legacy` parity flag is justified.

The full acquisition metadata, source-review record, raw captures, isolated source snapshot/build, differential matrix, replay logs and final report are retained only under the approved `.yca/outputs/asciidoc-python-oracle/` directory.
The resources here retain authored inputs, processor outputs, diagnostics and provenance only, not the upstream wheel/runtime.
No existing tests/manifests, core/parser/renderers, POM or workflow were changed by this lane.
