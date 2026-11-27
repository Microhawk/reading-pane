plugins {
    id("org.jetbrains.kotlin.jvm") version "2.4.10"
    id("org.jetbrains.intellij.platform") version "2.18.1"
}

group = "io.github.microhawk"
version = "0.1.0"

repositories {
    mavenCentral()
    intellijPlatform { defaultRepositories() }
}

val localIdePath = providers.gradleProperty("localIdePath")

dependencies {
    intellijPlatform {
        if (localIdePath.isPresent) local(localIdePath.get()) else intellijIdea("2026.2")
        bundledModule("intellij.platform.ui.jcef")
        bundledModule("intellij.libraries.jcef")
    }
}

kotlin { jvmToolchain(21) }

tasks.jar { from("LICENSE") { into("META-INF") } }
tasks.named("verifyPluginSignature") { dependsOn("signPlugin") }

intellijPlatform {
    buildSearchableOptions = false

    pluginConfiguration {
        ideaVersion {
            sinceBuild = "262"
            untilBuild = "263.*"
        }
    }

    signing {
        privateKeyFile = layout.projectDirectory.file(".signing/private.pem")
        certificateChainFile = layout.projectDirectory.file("certificates/release.pem")
        password = providers.environmentVariable("READING_PANE_SIGNING_PASSWORD")
    }
}
