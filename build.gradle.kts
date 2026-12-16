import org.jetbrains.intellij.platform.gradle.tasks.PrepareSandboxTask

plugins {
    java
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "com.tobyjow"
version = "0.7.0"

val desktopTargets = setOf("darwin-amd64", "darwin-arm64", "linux-amd64", "linux-arm64",
    "windows-amd64", "windows-arm64")

fun hostTarget(): String {
    val name = System.getProperty("os.name").lowercase()
    val os = when {
        name.startsWith("windows") -> "windows"
        name.startsWith("mac") || name.startsWith("darwin") -> "darwin"
        name.startsWith("linux") -> "linux"
        else -> error("Unsupported build OS: $name")
    }
    val arch = System.getProperty("os.arch").lowercase()
    val cpu = when (arch) {
        "amd64", "x86_64", "x64" -> "amd64"
        "aarch64", "arm64" -> "arm64"
        else -> error("Unsupported build architecture: $arch")
    }
    return "$os-$cpu"
}

val targetPlatform = providers.gradleProperty("targetPlatform").orElse(providers.provider { hostTarget() }).get()
require(targetPlatform in desktopTargets) { "Unknown target platform: $targetPlatform" }
val executable = if (targetPlatform.startsWith("windows-")) "projections.exe" else "projections"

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
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "263"
            untilBuild = "263.*"
        }
    }
}

val platformMarker = layout.buildDirectory.file("desktop/$targetPlatform/platform.txt")
val writePlatformMarker = tasks.register("writePlatformMarker") {
    inputs.property("platform", targetPlatform)
    outputs.file(platformMarker)
    doLast {
        val marker = platformMarker.get().asFile
        marker.parentFile.mkdirs()
        marker.writeText("$targetPlatform\n")
    }
}

val bundleProjectionCli = tasks.register<Sync>("bundleProjectionCli") {
    dependsOn(writePlatformMarker)
    val asset = "gh-projections-$targetPlatform" + if (executable.endsWith(".exe")) ".exe" else ""
    val binary = layout.buildDirectory.file("upstream/$asset")
    val license = layout.buildDirectory.file("upstream/LICENSE")
    doFirst {
        check(binary.get().asFile.isFile && license.get().asFile.isFile) {
            "Run python scripts/fetch-cli.py --target $targetPlatform before building."
        }
    }
    from(binary) { rename { executable } }
    from(license) { rename { "LICENSE-projections" } }
    from(platformMarker)
    into(layout.buildDirectory.dir("bundled-cli/$targetPlatform"))
}

tasks.withType<PrepareSandboxTask>().configureEach {
    dependsOn(bundleProjectionCli)
    from(bundleProjectionCli) { into("projections-idea/bin") }
}

tasks.runIde {
    doFirst {
        check(targetPlatform == hostTarget()) { "runIde requires the host target ${hostTarget()}, not $targetPlatform." }
    }
}

tasks.buildPlugin {
    archiveFileName.set("projections-idea-${project.version}-$targetPlatform.zip")
    eachFile {
        if (executable == "projections" && path == "projections-idea/bin/$executable") {
            permissions { unix("755") }
        }
    }
}

val verifyDesktopPlatform = tasks.register<JavaExec>("verifyDesktopPlatform") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.tobyjow.projections.cli.DesktopPlatformTest")
}
tasks.check { dependsOn(verifyDesktopPlatform) }
