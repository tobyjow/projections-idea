# First-run repair

IDEA MCP confirms the reported project has a Java module and a Git root. It is a legacy WAR with no Maven/Gradle build file and no projection definitions. In 0.1.0 the selector was populated only from definitions, so the panel disabled Compare and pointed at a Spring Boot action that does not fit this project.

The smallest useful path is a built-in **Changed files** view using local Git. It starts automatically on the last commit, never runs application code or writes a projection definition, and keeps the original CLI renderer for saved views. One-click presets avoid typing Git refs. Existing custom views retain their explicit trust requirement. The empty states distinguish missing Git, no commits, no changes, and a failed comparison.

Validate first in the report's project without modifying it, then verify the install ZIP and the IDEA component. Rollout is a local preview, not Marketplace release.

## Verification

- The attached IDEA 2026.3.1 MCP server identified the reported checkout as a Java module with a Git VCS root. The real checkout's last-commit comparison contains one modified file; no views or config were written there.
- A real IDEA sandbox opened the revised panel against a separate Git fixture with no projection definitions. After activation, without pressing Compare, the list displayed the one file changed in the last commit. Switching the preset displayed the one untracked file.
- The install ZIP passed the plugin structure check and CLI smoke test. Its descriptor uses `com.tobyjow.idea.plugin.projections` and contains the new SVG icons.
- Upgrading from 0.1.0 requires removing the older plugin first because the ID changed. No change was applied to the installed plugin during verification.

## 0.2.2 toolbar

- Put Before/After on an always-visible second row. Populate once when the panel opens, select the previous and latest commit, then compare automatically.
- Separate Graph and Files from the range controls. Switching modes keeps the selected revisions. Setup, presets, refresh, and browser preview live in the overflow menu.
- Tested in the IDEA 2026.3.1 sandbox: both selectors were visible and correctly preselected, the Maven graph loaded automatically, and one click on Files showed the changed POM from the same comparison. The local install ZIP passed the plugin structure check and bundled CLI smoke test.
