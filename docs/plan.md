# Projections for IntelliJ IDEA

Goal: open the project, pick a projection and two local revisions, and see what changed without installing a separate CLI or logging in to GitHub.

## Smallest useful release

- Apple Silicon and IDEA 2026.3 first. Bundle the verified upstream CLI and notices; never modify PATH or download at runtime.
- Reuse the upstream extraction, comparison, and interactive viewer. IDEA owns the project, inputs, process lifecycle and progress. Start with one thin tool window and a browser fallback.
- Model the comparison as repository + definition ID + base + head. Capture arguments once per run. Do not let a stale or cancelled process replace a newer result.
- Start with existing projection definitions and an explicit Add Spring view action; no automatic repo writes. Run project code only if both IDEA and the user explicitly allow it.
- First verify the real Git-to-viewer path. Then verify the install ZIP and IDE entry point. Source navigation (with revision awareness), Git Log integration, live refresh, platform expansion and Marketplace publishing are separate follow-ups unless proven by the first slice.

## Gates

- Blocking first steps: confirm the pinned CLI's accepted arguments, loopback URL, and trust behavior before connecting the UI.
- Independent workstreams: build packaging and viewer integration are independently verifiable, but use one owner for this small first slice.
- Shared mutable state: one comparison subprocess per tool window. Keep only the latest HTML preview; no persistent viewer or local server.
- Smallest safe decomposition: CLI boundary plus a single tool window. No renderer rewrite, AI API, or CI setup.

## First-slice validation

- Verified the pinned upstream binary's checksum and GitHub attestation.
- Built and checked the plugin ZIP with `verifyPluginStructure`.
- `scripts/smoke-zip.sh` unpacks the ZIP and runs its executable. It checks two Git commits produce the expected CI graph changes, and verifies that the Spring extractor refuses to run without trust.
- Tested the trusted Spring extractor with a standalone two-commit Spring Boot 3.4.3 fixture. The renderer generated HTML for the added `auditService` bean.
- IDEA 2026.3.1 loaded the plugin in a disposable Gradle sandbox. An interactive click-through of the embedded panel was not verified; no existing project or normal IDEA installation was changed.
- Independent review and Marketplace publication are outside this local first slice.
