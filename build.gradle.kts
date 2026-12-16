import org.jetbrains.intellij.platform.gradle.tasks.PrepareSandboxTask

plugins {
    java
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "com.tobyjow"
version = "0.6.6"

repositories {
    mavenCentral()
    intellijPlatform { defaultRepositories() }
}

dependencies {
    intellijPlatform {
        local(providers.gradleProperty("ideaPath").getOrElse(
            "${System.getProperty("user.home")}/Applications/IntelliJ IDEA.app"
        ))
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

val bundleProjectionCli = tasks.register<Sync>("bundleProjectionCli") {
    val binary = layout.buildDirectory.file("upstream/gh-projections-darwin-arm64")
    val license = layout.buildDirectory.file("upstream/LICENSE")
    doFirst {
        check(binary.get().asFile.isFile && license.get().asFile.isFile) {
            "Run scripts/fetch-cli.sh before building."
        }
    }
    from(binary) { rename { "projections" } }
    from(license) { rename { "LICENSE-projections" } }
    into(layout.buildDirectory.dir("bundled-cli"))
}

tasks.withType<PrepareSandboxTask>().configureEach {
    dependsOn(bundleProjectionCli)
    from(bundleProjectionCli) { into("projections-idea/bin") }
}

tasks.buildPlugin {
    eachFile {
        if (path == "projections-idea/bin/projections") {
            permissions { unix("755") }
        }
    }
}
