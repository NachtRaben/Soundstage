pluginManagement {
    providers.gradleProperty("armalib.buildLogic").orNull?.let { includeBuild(it) }
    val armalibVersion = providers.gradleProperty("armalib_version").get()
    repositories {
        providers.gradleProperty("armalib.repo").orNull?.let {
            maven(uri(it)) { content { includeGroupByRegex("dev\\.armadeus.*|armalib\\..*") } }
        }
        mavenCentral()
        gradlePluginPortal()
        maven("https://repo.armadeus.dev/snapshots") {
            content { includeGroupByRegex("dev\\.armadeus.*|armalib\\..*") }
        }
        maven("https://repo.armadeus.dev/releases") {
            content { includeGroupByRegex("dev\\.armadeus.*|armalib\\..*") }
        }
        maven("https://maven.neoforged.net/releases/")
        maven("https://maven.fabricmc.net/")
        maven("https://maven.kikugie.dev/releases")
    }
    plugins {
        id("armalib.mod") version armalibVersion
        id("armalib.bundle") version armalibVersion
        id("armalib.jarcheck") version armalibVersion
        id("armalib.rig") version armalibVersion
        id("armalib.stonecutter") version armalibVersion
        id("armalib.nodes") version armalibVersion
        id("armalib.dependencies") version armalibVersion
        id("me.modmuss50.mod-publish-plugin") version "2.2.1"
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
    id("dev.kikugie.stonecutter") version "0.10.1"
    id("dev.kikugie.loom-back-compat") version "0.4.3"
    // The nodes come from ArmaLib's node table, so a new node is one entry there.
    id("armalib.nodes")
}

rootProject.name = "Soundstage"

stonecutter {
    create(rootProject)
}

include("core")
include("api")
include("engine")
// Optional module; built only where its folder exists.
if (file("bench").isDirectory) include("bench")
