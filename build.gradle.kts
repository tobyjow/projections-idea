plugins {
    java
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "com.tobyjow"
version = "0.7.1"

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

tasks.buildPlugin {
    archiveFileName.set("projections-idea-${project.version}.zip")
}

val verifyDesktopPlatform = tasks.register<JavaExec>("verifyDesktopPlatform") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.tobyjow.projections.cli.DesktopPlatformTest")
}
tasks.check { dependsOn(verifyDesktopPlatform) }

val verifyCliDownload = tasks.register<JavaExec>("verifyCliDownload") {
    classpath = sourceSets.test.get().runtimeClasspath + sourceSets.main.get().compileClasspath
    mainClass.set("com.tobyjow.projections.cli.CliDownloadTest")
    if (providers.gradleProperty("onlineCliSmoke").orNull == "true") {
        args(layout.buildDirectory.dir("online-cli-smoke").get().asFile.absolutePath)
    }
}
tasks.check { dependsOn(verifyCliDownload) }
