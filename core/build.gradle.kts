plugins {
    `java-library`
    `java-test-fixtures`
}

group = providers.gradleProperty("mod_group_id").get()
version = providers.gradleProperty("mod_version").get()

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

tasks.named<JavaCompile>("compileJava") {
    options.release.set(17)
}

tasks.named<JavaCompile>("compileTestFixturesJava") {
    options.release.set(17)
}

repositories {
    mavenCentral()
    providers.gradleProperty("armalib.repo").orNull?.let { maven(uri(it)) { content { includeGroup("dev.armadeus") } } }
    if (providers.gradleProperty("armalib.local").isPresent) {
        mavenLocal { content { includeGroup("dev.armadeus") } }
    }
    maven("https://repo.armadeus.dev/snapshots") {
        content { includeGroup("dev.armadeus") }
    }
    maven("https://repo.armadeus.dev/releases") {
        content { includeGroup("dev.armadeus") }
    }
}

val armalibVersion = providers.gradleProperty("armalib_version").get()

// The ArmaLib version nested beside Soundstage, which the running YouTube part is compared with.
tasks.named<ProcessResources>("processResources") {
    val version = armalibVersion
    inputs.property("armalibVersion", version)
    filesMatching("soundstage/armalib.properties") { expand("armalib_version" to version) }
}

val armaweaveVersion = providers.gradleProperty("armaweave.version").get()
extra["armaweaveVersion"] = armaweaveVersion
// The engine's snapshot repository keeps only its newest build, so a pinned build may come from a folder copy.
providers.gradleProperty("armaweave.mirror").orNull?.let { mirror ->
    repositories { maven(uri(mirror)) { content { includeGroup("dev.armadeus.armaweave") } } }
}
providers.gradleProperty("armaweave.repo").orNull?.let { repo ->
    repositories { maven(uri(repo)) { content { includeGroup("dev.armadeus.armaweave") } } }
}
repositories {
    maven("https://repo.armadeus.dev/releases") { content { includeGroup("dev.armadeus.armaweave") } }
    maven("https://repo.armadeus.dev/snapshots") { content { includeGroup("dev.armadeus.armaweave") } }
    mavenLocal { content { includeGroup("dev.armadeus.armaweave") } }
}

// A timestamped engine build names its sibling modules as -SNAPSHOT; the pinned build of each is taken instead.
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "dev.armadeus.armaweave" && requested.version == "0.3.0-SNAPSHOT") {
            useVersion(armaweaveVersion)
        }
    }
}

dependencies {
    compileOnly(libs.armalib.core) { version { require(armalibVersion) } }
    compileOnly(libs.armalib.lavaplayer) { version { require(armalibVersion) } }
    compileOnly(libs.armalib.net) { version { require(armalibVersion) } }
    compileOnly(libs.armalib.lavaplayer.youtube) { version { require(armalibVersion) } }

    compileOnly(libs.slf4j.api)

    compileOnly("dev.armadeus.armaweave:armaweave-media:$armaweaveVersion")
    compileOnly("dev.armadeus.armaweave:armaweave-core:$armaweaveVersion")
    testImplementation("dev.armadeus.armaweave:armaweave-media:$armaweaveVersion")


    testImplementation(libs.armalib.core) { version { require(armalibVersion) } }
    testImplementation(libs.armalib.lavaplayer) { version { require(armalibVersion) } }
    testImplementation(libs.armalib.net) { version { require(armalibVersion) } }
    testImplementation(libs.armalib.lavaplayer.youtube) { version { require(armalibVersion) } }
    testImplementation(libs.slf4j.api)
    testRuntimeOnly(libs.commons.io)
    // armalib-net uses the game's Netty, so code run outside the game brings its own.
    testRuntimeOnly(platform(libs.netty.bom))
    listOf("common", "buffer", "transport", "resolver", "handler", "codec-base", "codec-compression", "codec-http",
        "codec-http2", "transport-native-unix-common").forEach { testRuntimeOnly("io.netty:netty-$it") }
    // Only to decode H.264 pictures outside the game, to compare against; the jar does not carry it.
    testImplementation(libs.jcodec)
    testFixturesApi(libs.jcodec)
    // LavaPlayer's native libraries are unpacked through ArmaLib's audio part, whose classes are alike on every node.
    testFixturesCompileOnly("dev.armadeus:armalib-audio-1.20.1-forge:$armalibVersion") { isTransitive = false }
    testRuntimeOnly("dev.armadeus:armalib-audio-1.20.1-forge:$armalibVersion") { isTransitive = false }
    testFixturesCompileOnly(platform(libs.junit.bom))
    testFixturesCompileOnly(libs.junit.platform.launcher)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

sourceSets.named("test") {
    java.srcDir(rootProject.file("src/rig/measure/java"))
}

tasks.test {
    useJUnitPlatform()
    // The engine's fetcher takes a name under .test, which no resolver answers, as a public host on 127.0.0.1.
    systemProperty("armaweave.test.hostSuffix", "test")
    // Real picture subtitle tracks kept outside the repository, read only where they are given.
    providers.gradleProperty("soundstage.pictureMedia").orNull?.let { systemProperty("soundstage.pictureMedia", it) }
    // The mod's vertex stages are read as inputs, so a change to one is checked again.
    inputs.dir(rootProject.file("src/main/resources/assets/soundstage/shaders/core"))
        .withPropertyName("vertexStages").withPathSensitivity(PathSensitivity.RELATIVE)
}
