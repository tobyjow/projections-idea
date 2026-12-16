# Projections for IntelliJ IDEA

An unofficial IntelliJ IDEA plugin powered by the MIT-licensed Projections engine from GitHub Next. The preview targets IntelliJ IDEA 2026.3 on macOS, Windows, and Linux. It bundles upstream CLI 0.7.0 and uses the CLI's interactive HTML renderer. No GitHub account, network service or AI key is required for the core workflow. A project build may still need its own dependencies.

## Use it

1. In IDEA, open a local Git project. Open **Projections** from the tool window bar.
2. The left **Projection types** list mirrors the 14 official gallery categories. The right panel explains the active category and the current repository’s compatibility. The plugin does not link to the upstream website. Inapplicable categories stay visible without fabricating a local comparison. Java projects default to **Java package dependencies**; Maven adds direct dependencies from the root POM. Applicable upstream types, such as Terraform declarations or OpenAPI, are listed without creating definitions. The file view and repository-file map are not offered.
3. **Before** and **After** default to the previous and latest commit. Open either picker and search the current branch's latest 2,000 commits by message or full/short hash. Each picker excludes the opposite selection. Use the upstream viewer's Diff, Side by side, Animated, Swipe and Changes / All controls in the graph area. The toolbar directly exposes Refresh and Open in browser (when a graph exists). Spring configuration is available in the Service registrations panel. The UI follows IDEA’s English or Simplified Chinese language and editor theme.
4. Java graphs show internal package links based on explicit source imports. They do not infer runtime calls or run a build. Maven graphs show direct declarations, not transitive resolution. Terraform declarations do not require a plan; plan-based or runtime extractors may require tools and explicit permission.
5. For Spring Boot, **Add Spring view…** creates the definition only after confirmation. Spring extraction can build and run code from both revisions and remains opt-in. A graph failure stays on the graph screen with an error; it never switches to a file list.

## Build and install

Install Git and open a local Git project. Download or build the ZIP for the OS and CPU of the machine running IDEA. Open **Settings → Plugins → Install Plugin from Disk…** and select it.

| Platform | Desktop build matrix | Other build targets |
| --- | --- | --- |
| macOS | Apple Silicon (`darwin-arm64`) | Intel (`darwin-amd64`) |
| Windows | x64 (`windows-amd64`) | ARM64 (`windows-arm64`) |
| Linux | x64 (`linux-amd64`) | ARM64 (`linux-arm64`) |

Each ZIP includes only its platform's CLI. No runtime download or global PATH change is needed. If Git is not on PATH or in a standard install location, set `-Dprojections.git.path=/absolute/path/to/git` in IDEA's custom VM options. Use an absolute path to `git.exe` on Windows. Spring and other runtime extractors may need their own toolchains and still require explicit approval. Windows Spring extraction is experimental with CLI 0.7.0: the upstream Windows launcher expects `mvnw.cmd` for Maven and does not recognize the standard `gradlew.bat`.

For source builds, use JDK 25 and Python 3.11 or newer:

```sh
python3 scripts/fetch-cli.py
./gradlew buildPlugin verifyPluginStructure verifyDesktopPlatform
```

On Windows, use `py -3 scripts/fetch-cli.py` and `gradlew.bat buildPlugin verifyPluginStructure verifyDesktopPlatform`. Gradle uses IDEA 2026.3.1 by default. Pass `-PideaPath=/path/to/IDEA` to compile against a local copy instead. To build for a different desktop target, give the same target to `fetch-cli.py --target` and `gradlew -PtargetPlatform=`; run its CLI smoke test on the matching OS and CPU.

Install the resulting `build/distributions/projections-idea-<version>-<target>.zip`. The binary and its license are SHA-256 pinned to [upstream CLI 0.7.0](https://github.com/githubnext/projections/releases/tag/v0.7.0). Pass `--verify-attestation` when fetching to also verify GitHub's build attestation. ZIP structure and native CLI checks run in the desktop build matrix. Windows/macOS interactive IDEA behavior is not covered by the ZIP smoke test.

Uninstall preview 0.1.0 before upgrading from it. Versions 0.2.0 and later use the stable plugin ID `com.tobyjow.idea.plugin.projections`.

## Source layout

- `ui`: IDEA tool window, commit chooser and embedded viewer.
- `compare`: revision ranges, comparison orchestration, extractors and graph documents.
- `git`: Git history and repository reads.
- `cli`: desktop detection, command execution and bundled engine lookup.
- `i18n`: resource bundle shared by the UI and comparison messages.

The UI submits comparison requests; the Git and CLI adapters do not depend on the UI.
