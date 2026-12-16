# Projections for IntelliJ IDEA

**Unofficial plugin.** Projections for IntelliJ IDEA is an independent plugin by Toby Jow. It is not affiliated with or endorsed by GitHub, GitHub Next, or JetBrains. It uses the MIT-licensed GitHub Next Projections CLI.

## Install

- Requires IntelliJ IDEA 2026.3.x and Git. In IDEA, go to **Settings → Plugins → Marketplace** and search for **Projections** by **Toby Jow** once the listing is available. For manual installation, select **Install Plugin from Disk…** and choose the ZIP without extracting it.
- The same ZIP works on macOS, Windows and Linux (x64 and ARM64). On first use, the plugin downloads the CLI for your OS and CPU from the project's public GitHub releases, verifies its SHA-256, and caches it locally. No GitHub account, API key or AI service is required. Your repository is processed locally.
- Later opens check for compatible CLI patches. A failed check or download leaves the previously verified CLI usable offline. The IDEA plugin updates separately through Marketplace.

## Compare two revisions

1. Open a local Git project, then click **Projections** in IDEA’s tool window bar. **Before** defaults to the preceding entry in the current branch’s Git log and **After** to the latest commit.
2. Choose a projection on the left. For Java projects, start with **Codebase architecture**. To compare a different range, search the **Before** and **After** pickers by commit message or hash.
3. In the graph, switch between **Diff**, **Side by side**, **Animated**, and **Swipe**. Use **Changes / All** to include or hide unchanged context. The tool window follows IDEA’s theme and supports English and Simplified Chinese.

Java package graphs are based on explicit imports, not runtime calls. Maven graphs compare direct root-POM declarations, not resolved transitive dependencies. Unsupported projection types explain why no graph is available. Spring extraction is opt-in because it can build and run code from both revisions. On Windows, Spring extraction is experimental: upstream CLI 0.7.0 supports `mvnw.cmd`, but does not recognize `gradlew.bat`.

## 使用说明

**本插件由 Toby Jow 独立开发，并非 GitHub、GitHub Next 或 JetBrains 的官方插件，也未获其背书。** 插件使用 GitHub Next 的 MIT 许可 Projections CLI。

1. 在 IntelliJ IDEA 2026.3.x 打开 **设置 → 插件**，从 Marketplace 安装发布者为 **Toby Jow** 的 **Projections**，或选择**从磁盘安装插件**并选中 ZIP。需要本机安装 Git。macOS、Windows、Linux 共用一个安装包。
2. 打开本地 Git 项目，在工具窗口栏点击 **Projections**。默认比较最新提交和它的上一个提交，也可按提交说明或哈希搜索。Java 项目可以先选「代码库架构」。
3. 在图中切换差异、并排、动画或滑动对比。首次使用需联网下载并校验对应平台的 CLI；已缓存的版本可离线使用。不需要 GitHub 登录或 AI API。代码在本地处理。Spring 提取可能构建和运行仓库代码，仅在明确同意后执行。

## Build from source

Build with JDK 25. Use `gradlew.bat` on Windows.

```sh
./gradlew check buildPlugin verifyPluginStructure
```

Gradle uses IDEA 2026.3.1 by default; pass `-PideaPath=/path/to/IDEA` for a local SDK. The ZIP is in `build/distributions/`. Add `-PonlineCliSmoke=true` to exercise the real CLI download. [Desktop CI](.github/workflows/desktop.yml) verifies the shared ZIP on Windows x64, Linux x64 and macOS Apple Silicon.

## Source layout

- `ui`: IDEA tool window, commit chooser and embedded viewer.
- `compare`: revision ranges, comparison orchestration, extractors and graph documents.
- `git`: Git history and repository reads.
- `cli`: desktop detection, command execution and bundled engine lookup.
- `i18n`: resource bundle shared by the UI and comparison messages.

The UI submits comparison requests; the Git and CLI adapters do not depend on the UI.

## License

The IntelliJ IDEA plugin is [MIT-licensed](LICENSE). The upstream CLI remains under its [own MIT notice](src/main/resources/META-INF/LICENSE-projections).
