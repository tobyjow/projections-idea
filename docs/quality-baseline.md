# Performance and behavior baseline

Baseline: 0.7.1 (`19c0b07`). Timings below use deterministic fixtures on Linux amd64, JDK 25, IDEA 2026.3.1 SDK and the pinned Projections CLI 0.7.0. These are measurements of individual stages, not a claim about whole-plugin or on-screen latency.

## Performance

Run `./gradlew benchmarkCommitSearch`. The benchmark compares the old linear implementation and the new chooser index over the same 2,000 commits, checks result equality, then alternates execution order. The measured unit is the **whole sequence of seven queries** with an existing index. It excludes Swing and measures index creation separately.

| Search workload | Baseline p50 | Indexed p50 |
| --- | ---: | ---: |
| Typing to narrow results | 3.332 ms | 0.230 ms |
| Typing after a miss | 3.058 ms | 0.075 ms |
| Replacing, deleting and searching multilingual subjects | 2.966 ms | 0.251 ms |

Index creation p50: 0.36–0.38 ms across two runs. Second run measured 10.8× to 33.8×, versus 11.8× to 40.9× above. The index does not depend on Git or the Projections CLI.

After `compileJava`, run `BENCH_CLI=/absolute/path/to/projections bash scripts/benchmark-java-snapshots.sh`. Add `BENCH_FILES=5000` for the larger fixture. Set `IDEA_PATH` and `JAVA_HOME` outside the prepared cloud checkout.

| Java source files | Two snapshots p50 | HTML render p50 | Combined p50 / p90 |
| --- | ---: | ---: | ---: |
| 1,000 | 176 ms | 568 ms | 743 / 869 ms |
| 5,000 | 332 ms | 483 ms | 851 / 940 ms |

The HTML stage uses the actual packaged Linux CLI. No IDE paint, CLI download, checksum verification, or first JDK startup is included. Render time was the largest stage in both fixtures. A snapshot-only cache cannot cut 743 ms by 100× while render work stays unchanged; it can also go stale if local Git archive attributes change.

A separate 12-run native CLI microbenchmark (already-loaded, two-node comparison) took 165 ms p50 without HTML versus 421 ms with HTML. The export was ~4.14 MB. The isolated experiment `python3 scripts/benchmark-viewer-shell.py /path/to/pinned-linux-cli` measured the warmed shell prototype at 309 ms versus 559 ms for full HTML (1.81×). It verified exact decoded document/provenance, unchanged renderer assets, and a new matching CSP nonce. Template initialization and JCEF are excluded. This is not in the plugin: live interaction, theme/localization, browser fallback and the Maven renderer need parity tests before adoption.

The expanded experiment ran 12 interleaved samples per arm, separately for Java (504 → 253 ms p50) and Maven with an empty POM side (466 → 218 ms p50). Both preserve the exact graph, provenance, renderer assets, and all shell bytes except the document and the fresh CSP nonce. Eight guarded mismatches were rejected, and a renderer-mismatch fallback matched the official JSON. These timings exclude template seeding.

To repeat the stand-alone file-browser comparison:

```bash
python3 scripts/benchmark-viewer-shell.py /path/to/pinned-linux-cli --artifacts build/viewer-shell-browser-fixtures
./gradlew prepareViewerBrowserFixtures
python3 scripts/verify-viewer-browser.py build/viewer-shell-browser-fixtures
```

Use an unused artifact directory, install Playwright and its Chromium, or pass `--chromium /path/to/chromium`. Chromium 151 passed raw English and the actual host adapter's dark/Simplified Chinese variants for both renderers. The graph rendered and the Diff, Side by side, Animated and Swipe modes activated; Java Changes/All, filter input and settings were verified. No browser errors or external network requests occurred. This verifies loading via `file://`, including the theme inside the renderer frame. It does not verify IDEA/JCEF, CLI compatibility on another platform, or responsiveness in the embedded tool window. Shell reuse remains off the production path.

## Startup

The tool window now populates the two commit pickers with Git-only metadata before starting CLI download and catalog discovery. During discovery the pickers can change, but comparison and refresh are still serialized. When discovery finishes, the first automatic comparison reads the current range, not the range chosen before discovery. On error or cancellation Git choices remain populated and refresh can retry. A headless test exercises the actual Git-only entry point with no IDEA application/CLI initialization; live picker responsiveness still needs a real IDE run.

## Invariants already exercised

| Historical behavior | Verification |
| --- | --- |
| Before and After chooser search finds hash and subject, keeps order, and excludes all entries with the opposite ID. Edits do not leak old search state. | `verifyCommitSearch`: 15,000 generated query steps with old implementation as the oracle, varying queries, edits and excluded ID. |
| A POM introduced, removed, or retained only in reachable side history is still comparable. Missing one side is not invalid XML; missing both is an error. | `verifyMavenHistory`: 24 generated edits on real Git, UTF-8 subjects, working-tree vs committed equivalence, merge and bad XML cases. Mutating either full-history traversal or one-sided absence handling makes it fail. |
| Release metadata must describe a newer compatible patch, the exact platform asset, official download URL and SHA-256. Failed downloads or probes must not activate a release. | `verifyCliDownload`: release metadata cases for all six targets and bounded, sequential installer/cache traces; see [bounds](cli-update-properties.md). |
| Refresh and revision change must not leave an old comparison actionable; the generated package must retain the supported IDEA flow. | Existing `scripts/smoke-idea.sh` real-IDE scenario; cloud IDEA launch was blocked by sandboxed Unix sockets, so GUI behavior was not revalidated. |
| An in-flight result predating an update is never published; a changed working-tree CLI definition is never served by the plugin preview cache. | `verifyPreviewCache`: 32,768 bounded traces, 1,000 fixed-seed longer traces, LRU eviction and 24 caching-policy combinations. Real CLI ZIP smoke mutates a definition without moving either commit and checks the output changes. |
| Matching graph changes should render with the existing architecture viewer. | Real native CLI renders ran in both Java benchmark fixtures; this confirms HTML output, not browser interaction or full platform support. |

### Commit-search prefix proof

Let `N(q)` be the trimmed, locale-independent lowercase query, and let a revision match if its normalized hash/title contains every ASCII-whitespace-delimited token of `N(q)`. If `N(old)` is a prefix of `N(new)`, every completed old token is an unchanged new token, and the last old token either stays unchanged or is a prefix of one new token. A string containing a token contains its prefixes, so every new match was an old match. A non-prefix edit must search the whole index. Both scans preserve original ordering. Opposite-ID exclusion is applied after this calculation, so changing the opposite selection cannot alter the stored candidates.

The proof is about **normalized** text, not raw text: case conversion can change preceding characters, so raw prefix checks would not justify reuse. The model test exhaustively checks a finite alphabet in addition to the generated differential tests, including non-ASCII cases in the latter.

### Preview ownership and publication

Window jobs are serialized on the EDT; only the CLI updater can invalidate the cache independently of an in-flight comparison. A render records the cache epoch at dispatch. Invalidation increments the epoch before clearing entries, so an older completion cannot be stored or displayed. It releases its output and asks for a fresh comparison. An already visible artifact survives an update until the user switches away, so it is not deleted while visible. Every render owns a unique directory; the only shared references are display and cache pointing at the same file. Release deletes a file only when the cache has no reference; invalidation and eviction release entries no longer referenced. The trace model checks these paths under its serialized-event assumptions, including late success after disposal; it is not a proof about arbitrary thread scheduling or disk errors.

The original CLI cache key omitted the mutable working-tree definition. Changing just the definition title while keeping both commit IDs fixed changes the documented comparison output. The plugin now caches committed Java/Maven views only. Removing the epoch guard or reverting CLI cache eligibility causes the model test to fail in isolated mutation checks.

## Remaining work

- Measure time to interactive picker, cold downloaded/cached CLI, first visible graph and cached graph reopen in a real IDEA session. Then profile the native renderer and measure how much repeated work can be avoided without changing the comparison.
- Audit production Java separately from tests, generated resources and third-party code. Baseline: 2,287 tracked production Java lines. This pass centralizes graph serialization and drops an unused result wrapper; the new index and metadata checks add code. No claim of a net halving. Verify black-box equivalence before larger deletions.
- Inventory regressions from pre-Git docs and conversation as well as repository commits. Still to cover in the actual IDE: asynchronous UI callback scheduling and cancellation; project-code trust gating and Maven toolchain discovery; viewer theme/language/interaction; and packaging/IDE entry points on Windows and macOS. Treat concurrency and filesystem failure bounds separately from sequential checks.
