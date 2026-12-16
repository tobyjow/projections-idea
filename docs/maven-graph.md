# Maven visual comparison

- Maven projects default to a graph rendered by the upstream Projections viewer. It compares the root POM's declared direct dependencies and scopes without executing Maven or the project. Parent-managed versions, profiles and transitive nodes are not resolved.
- The comparison builds typed graph snapshots from Git objects (or the working-tree POM), then runs the upstream comparator and renderer in a disposable local workspace. No comparison definitions or commits are written to the user's project.
- The optional Spring graph may execute project code. Approval and project trust are still required, and only then can the CLI use the configured Project SDK and bundled Maven as a fallback.
- Before and After list the latest 2,000 reachable commits. The Maven view stays available when a reachable commit contains the root POM, even if it was removed later. A missing POM on one side is an empty graph; if both are missing, the viewer reports that there is nothing to compare. An invalid POM remains an error.
- The reported checkout's latest commit modified 39 files, but the root POM was byte-identical across both commits. The extractor produces 33 direct dependency edges on both sides, so this graph correctly reports no dependency changes. No application build or execution was performed in that checkout.
- In the isolated Spring fixture, a minimal macOS GUI-like PATH reproduced the original Maven error. Adding IDEA's bundled Maven let the extractor detect the added fixture Bean.
- The IDEA 2026.3.1 sandbox opened the Maven graph automatically, decoded the rendered HTML payload to verify the added dependency, and checked both revision dropdowns default to the previous and latest commits.

Run `bash scripts/smoke-idea.sh` on the target Mac to exercise initial selection, committed POM additions and deletions, a working-tree deletion, both sides absent, and invalidation when refreshing or changing revisions. The test uses a temporary repository and a separate IDEA sandbox.
