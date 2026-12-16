# Projections for IntelliJ IDEA

An unofficial IntelliJ IDEA plugin powered by the MIT-licensed Projections engine from GitHub Next. The preview targets IDEA 2026.3 on Apple Silicon. It bundles upstream CLI 0.7.0 and uses the CLI's interactive HTML renderer. No GitHub account, network service or AI key is required for the core workflow. A project build may still need its own dependencies.

## Use it

1. In IDEA, open a local Git project. Open **Projections** from the tool window bar.
2. The left **Projection types** list mirrors the 14 official gallery categories. The right panel explains the active category and the current repository’s compatibility. The plugin does not link to the upstream website. Inapplicable categories stay visible without fabricating a local comparison. Java projects default to **Java package dependencies**; Maven adds direct dependencies from the root POM. Applicable upstream types, such as Terraform declarations or OpenAPI, are listed without creating definitions. The file view and repository-file map are not offered.
3. **Before** and **After** default to the previous and latest commit. Open either picker and search the current branch's latest 2,000 commits by message or full/short hash. Each picker excludes the opposite selection. Use the upstream viewer's Diff, Side by side, Animated, Swipe and Changes / All controls in the graph area. The toolbar directly exposes Refresh and Open in browser (when a graph exists). Spring configuration is available in the Service registrations panel. The UI follows IDEA’s English or Simplified Chinese language and editor theme.
4. Java graphs show internal package links based on explicit source imports. They do not infer runtime calls or run a build. Maven graphs show direct declarations, not transitive resolution. Terraform declarations do not require a plan; plan-based or runtime extractors may require tools and explicit permission.
5. For Spring Boot, **Add Spring view…** creates the definition only after confirmation. Spring extraction can build and run code from both revisions and remains opt-in. A graph failure stays on the graph screen with an error; it never switches to a file list.

## Build and install

Use JDK 25 and IntelliJ IDEA 2026.3. Run `scripts/fetch-cli.sh` once to download and verify the pinned Mac ARM CLI, then run `./gradlew buildPlugin`. If IDEA lives elsewhere, pass `-PideaPath=/path/to/IntelliJ IDEA.app`.

Install the ZIP from `build/distributions/` via **Settings → Plugins → Install Plugin from Disk…**. Uninstall preview 0.1.0 first: 0.2.0 and later use plugin ID `com.tobyjow.idea.plugin.projections` and is a separate plugin to IDEA. The plugin finds the CLI inside its own directory and does not change PATH. The upstream license is included with the binary.

The first slice compares local Git revisions. Git Log shortcuts, source navigation and other operating systems are not part of this ZIP.
