# Projections for IntelliJ IDEA

An unofficial IntelliJ IDEA plugin powered by the MIT-licensed Projections engine from GitHub Next. The preview targets IntelliJ IDEA 2026.3. One universal ZIP works across macOS, Windows, and Linux. The first use needs access to GitHub's public releases; no GitHub account or API key is required.

## Use it

1. In IDEA, open a local Git project. Open **Projections** from the tool window bar.
2. The left **Projection types** list mirrors the 14 official gallery categories. The right panel explains the active category and the current repository’s compatibility. The plugin does not link to the upstream website. Inapplicable categories stay visible without fabricating a local comparison. Java projects default to **Java package dependencies**; Maven adds direct dependencies from the root POM. Applicable upstream types, such as Terraform declarations or OpenAPI, are listed without creating definitions. The file view and repository-file map are not offered.
3. **Before** and **After** default to the previous and latest commit. Open either picker and search the current branch's latest 2,000 commits by message or full/short hash. Each picker excludes the opposite selection. Use the upstream viewer's Diff, Side by side, Animated, Swipe and Changes / All controls in the graph area. The toolbar directly exposes Refresh and Open in browser (when a graph exists). Spring configuration is available in the Service registrations panel. The UI follows IDEA’s English or Simplified Chinese language and editor theme.
4. Java graphs show internal package links based on explicit source imports. They do not infer runtime calls or run a build. Maven graphs show direct declarations, not transitive resolution. Terraform declarations do not require a plan; plan-based or runtime extractors may require tools and explicit permission.
5. For Spring Boot, **Add Spring view…** creates the definition only after confirmation. Spring extraction can build and run code from both revisions and remains opt-in. A graph failure stays on the graph screen with an error; it never switches to a file list.

## Build and install

Install Git, then install the same `projections-idea-<version>.zip` via **Settings → Plugins → Install Plugin from Disk…** on any supported x64 or ARM64 desktop. Open **Projections** in a local Git project.

On first use, the plugin downloads only the GitHub Next CLI for the host OS and CPU, checks its SHA-256, and caches it under IDEA's system directory. Subsequent opens check the project's official latest release. A stable patch in the supported CLI series is activated only after verification and a local HTML-rendering compatibility check. If offline, rate-limited, or an update fails, the existing verified CLI still works. A newer minor CLI series requires a plugin update. The plugin itself is updated separately through IDEA.

Git is discovered on PATH or in a standard install location. For a custom Git installation, set the IDEA VM option `-Dprojections.git.path=/absolute/path/to/git`; use the path to `git.exe` on Windows. Spring and other runtime extractors still require explicit approval. Windows Spring extraction remains experimental: upstream CLI 0.7.0 expects `mvnw.cmd` and does not recognize the standard `gradlew.bat`.

Build with JDK 25. The build itself does not download or package a native CLI.

```sh
./gradlew buildPlugin verifyPluginStructure verifyDesktopPlatform verifyCliDownload
```

On Windows, use `gradlew.bat`. Gradle uses IDEA 2026.3.1 by default; pass `-PideaPath=/path/to/IDEA` for a local SDK. The ZIP is in `build/distributions/`. To exercise the real download in addition to fixture tests, pass `-PonlineCliSmoke=true`. The [desktop CI workflow](.github/workflows/desktop.yml) downloads and tests the same ZIP on Windows x64, Linux x64 and macOS Apple Silicon.

Uninstall preview 0.1.0 before upgrading from it. Versions 0.2.0 and later use plugin ID `com.tobyjow.idea.plugin.projections`.

## Source layout

- `ui`: IDEA tool window, commit chooser and embedded viewer.
- `compare`: revision ranges, comparison orchestration, extractors and graph documents.
- `git`: Git history and repository reads.
- `cli`: desktop detection, command execution and bundled engine lookup.
- `i18n`: resource bundle shared by the UI and comparison messages.

The UI submits comparison requests; the Git and CLI adapters do not depend on the UI.
