plugins {
    java
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "com.tobyjow"
version = "1.0.1"

repositories {
    mavenCentral()
    intellijPlatform { defaultRepositories() }
}

dependencies {
    intellijPlatform {
        val localIdea = providers.gradleProperty("ideaPath").orNull
        if (localIdea != null) local(localIdea)
        else intellijIdea("2026.3.1")
        bundledPlugin("com.intellij.modules.jcef")
    }
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

intellijPlatform {
    publishing {
        token = providers.environmentVariable("intellijPlatformPublishingToken")
    }
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "263"
            untilBuild = "263.*"
        }
    }
}

tasks.processResources {
    val pluginVersion = project.version.toString()
    inputs.property("pluginVersion", pluginVersion)
    filesMatching("projection-build.properties") { expand("pluginVersion" to pluginVersion) }
}

tasks.buildPlugin {
    archiveFileName.set("projections-idea-${project.version}.zip")
}

// These checks are JavaExec entry points; no JUnit engine discovers them.
tasks.test { failOnNoDiscoveredTests = false }

fun registerCheck(name: String, main: String, configure: JavaExec.() -> Unit = {}) {
    val task = tasks.register<JavaExec>(name) {
        classpath = sourceSets.test.get().runtimeClasspath + sourceSets.main.get().compileClasspath
        mainClass.set("com.tobyjow.projections.$main")
        configure()
    }
    tasks.check { dependsOn(task) }
}

registerCheck("verifyDesktopPlatform", "cli.DesktopPlatformTest")
registerCheck("verifyCliDownload", "cli.CliDownloadTest") {
    if (providers.gradleProperty("onlineCliSmoke").orNull == "true") {
        args(layout.buildDirectory.dir("online-cli-smoke").get().asFile.absolutePath)
    }
}
registerCheck("verifyCommitSearch", "ui.CommitSearchProperties")
registerCheck("verifyMavenHistory", "compare.MavenHistoryProperties")
registerCheck("verifyJavaHistory", "compare.JavaHistoryProperties")
registerCheck("verifyPreviewCache", "ui.PreviewCacheProperties")

tasks.register<JavaExec>("benchmarkCommitSearch") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.tobyjow.projections.ui.CommitSearchBenchmark")
}

tasks.register<JavaExec>("prepareViewerBrowserFixtures") {
    classpath = sourceSets.test.get().runtimeClasspath + sourceSets.main.get().compileClasspath
    mainClass.set("com.tobyjow.projections.ui.ViewerBrowserFixtures")
    args(providers.gradleProperty("viewerFixtures")
        .orElse(layout.buildDirectory.dir("viewer-shell-browser-fixtures").get().asFile.absolutePath).get())
}
