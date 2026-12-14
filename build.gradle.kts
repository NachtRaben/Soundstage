import dev.armadeus.armalib.gradle.Loader
import dev.armadeus.armalib.gradle.jarcheck.ReleaseJarInspector
import dev.armadeus.armalib.gradle.jarcheck.ReleaseJarRules
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import net.fabricmc.loom.api.LoomGradleExtensionAPI
import net.neoforged.moddevgradle.dsl.ModDevExtension
import org.gradle.api.logging.Logging
import org.gradle.api.tasks.testing.logging.TestExceptionFormat

import java.net.URI
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

plugins {
    id("armalib.mod")
    id("armalib.bundle")
    id("armalib.jarcheck")
    id("armalib.rig")
    id("me.modmuss50.mod-publish-plugin")
}

fun prop(key: String): String = providers.gradleProperty(key).get()
fun optProp(key: String): String? = providers.gradleProperty(key).orNull

val soundstageModId = prop("mod_id")
val armalibVersion = prop("armalib_version")
val isNeoForge = armalib.loader == Loader.NEOFORGE
val isForge = armalib.loader == Loader.FORGE
val isFabric = armalib.loader == Loader.FABRIC
val is1201 = armalib.target.minecraft == "1.20.1"

version = prop("mod_version")
group = prop("mod_group_id")

armalib {
    modId(soundstageModId)
    fabricApi("fabric-api-base", "fabric-sound-api-v1", "fabric-events-interaction-v0")
    forgeMixins("soundstage-common.mixins.json")
}

if (isFabric && !armalib.target.obfuscated) {
    dependencies { "compileOnly"("net.fabricmc.fabric-api:fabric-api:${armalib.target.fabricApi}") }
}

val rig: SourceSet = sourceSets.getByName("rig")
rig.java.srcDir(rootProject.file("src/rig/measure/java"))
sourceSets.named("test") {
    java.srcDir(rootProject.file("src/rig/measure/java"))
    resources.setSrcDirs(listOf(rootProject.file("src/test/resources")))
}

armalibRig {
    framework("dev.armadeus:armalib-rig-${project.name}:$armalibVersion")
}

val visualizersJar = optProp("visualizersJar")
val shareJar = optProp("shareJars")?.let { directory ->
    file(directory).listFiles()?.firstOrNull {
        it.name.startsWith("soundstage-share-${project.name}-") && it.name.endsWith(".jar")
                && !it.name.endsWith("-sources.jar")
    }
}
val rigMixinConfigs = mutableListOf("soundstage-rig.mixins.json")
if (visualizersJar != null) {
    dependencies {
        "runtimeOnly"(files(visualizersJar))
    }
}
if (shareJar != null) {
    rigMixinConfigs += "soundstage-rig-share.mixins.json"
    rig.java.srcDir(rootProject.file("src/rig/share/java"))
    dependencies {
        "rigCompileOnly"(files(shareJar))
        "runtimeOnly"(files(shareJar))
    }
}
optProp("addonJars")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.forEach { jar ->
    dependencies {
        "runtimeOnly"(files(jar))
    }
}
// In-game checks written against 26.3 alone; the others are in the version-processed sources.
if (project.name == "26.3-neoforge") {
    rigMixinConfigs += "soundstage-rig-armaweave.mixins.json"
    rig.resources.srcDir(rootProject.file("src/rig/armaweave/resources"))
    rig.java.srcDir(rootProject.file("src/rig/armaweave/java"))
}
if (rigMixinConfigs.size > 1) {
    armalibRig {
        mixinConfigs.set(rigMixinConfigs)
    }
}

tasks.named("build") { dependsOn(tasks.named("rigClasses")) }

repositories {
    maven("https://maven.parchmentmc.org") {
        content { includeGroupByRegex("org\\.parchmentmc.*") }
    }
    providers.gradleProperty("armalib.repo").orNull?.let { maven(uri(it)) { content { includeGroup("dev.armadeus") } } }
    if (providers.gradleProperty("armalib.local").isPresent) {
        mavenLocal { content { includeGroup("dev.armadeus") } }
    }
    maven("https://repo.armadeus.dev/snapshots") {
        content { includeGroup("dev.armadeus") }
    }
    maven("https://repo.armadeus.dev/releases") {
        content {
            includeGroup("dev.armadeus")
            includeGroup("dev.nachtraben.resonance")
        }
    }
}

tasks.withType<JavaCompile>().configureEach { options.compilerArgs.addAll(listOf("-Xmaxerrs", "5000")) }

evaluationDependsOn(":core")
evaluationDependsOn(":engine")
evaluationDependsOn(":api")
val coreMain: SourceSet = project(":core").extensions.getByType<JavaPluginExtension>().sourceSets.getByName("main")
val engineMain: SourceSet = project(":engine").extensions.getByType<JavaPluginExtension>().sourceSets.getByName("main")
val apiMain: SourceSet = project(":api").extensions.getByType<JavaPluginExtension>().sourceSets.getByName("main")

dependencies {
    implementation(project(":core"))
    implementation(project(":engine"))
    implementation(project(":api"))

    compileOnly(libs.lombok)
    annotationProcessor(libs.lombok)

    compileOnly("dev.nachtraben.resonance:resonance-api:1.0.0")

    testImplementation("dev.armadeus:armalib-lavaplayer:$armalibVersion")
    testImplementation("dev.armadeus:armalib-core:$armalibVersion")

    testImplementation(libs.slf4j.api)
    testImplementation(testFixtures(project(":core")))
    testRuntimeOnly(libs.commons.io)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

if (isForge) dependencies {
    compileOnly(libs.mixinextras.common)
    annotationProcessor(libs.mixinextras.common)
    "jarJar"(libs.mixinextras.forge) {
        version {
            strictly("[0.4.1,)")
            prefer(libs.versions.mixinextras.get())
        }
    }
    runtimeOnly(libs.mixinextras.forge)
}

armalibBundle {
    nest("dev.armadeus:armalib-lavaplayer-youtube:$armalibVersion")
    nestMod("dev.armadeus:armalib-config-${project.name}:$armalibVersion")
    nestMod("dev.armadeus:armalib-media-${project.name}:$armalibVersion")
    nestMod("dev.armadeus:armalib-audio-${project.name}:$armalibVersion")
}

tasks.jar {
    from(coreMain.output)
    from(engineMain.output)
    from(apiMain.output)
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

val writeTargetVersions = tasks.register("writeTargetVersions") {
    val out = layout.buildDirectory.file("libs/target-versions.properties")
    val minecraft = armalib.target.minecraft
    val loaderLines = armalib.target.neoForge?.let { "neo_version=$it\n" }
        ?: armalib.target.forge?.let { "forge_version=$it\n" }
        ?: "fabric_loader_version=${armalib.target.fabricLoader}\nfabric_api_version=${armalib.target.fabricApi}\n"
    inputs.property("minecraft", minecraft)
    inputs.property("loader", loaderLines)
    outputs.file(out)
    doLast {
        out.get().asFile.writeText("minecraft_version=$minecraft\n" + loaderLines)
    }
}
tasks.named("assemble") { dependsOn(writeTargetVersions) }

val publishVersion = project.version.toString()
val publishLoader = when {
    isNeoForge -> "neoforge"
    isForge -> "forge"
    else -> "fabric"
}
val publishLoaderName = mapOf("neoforge" to "NeoForge", "forge" to "Forge", "fabric" to "Fabric").getValue(publishLoader)
val publishChangelog = publishVersion.let { version ->
    providers.fileContents(rootProject.layout.projectDirectory.file("CHANGELOG.md")).asText.map { text ->
    val lines = text.lines()
    val start = lines.indexOfFirst { it.trim() == "## $version" }
    require(start >= 0) { "CHANGELOG.md has no section headed \"## $version\"" }
    val end = (start + 1 until lines.size).firstOrNull { lines[it].startsWith("## ") } ?: lines.size
    lines.subList(start + 1, end).joinToString("\n").trim()
    }
}
val publishMinecraftVersions: Provider<List<String>> = run {
    val built = armalib.target.minecraft
    val range = if (isFabric) armalib.target.fabricMinecraftRange else null
    providers.provider {
        fun parts(v: String) = v.split('.').map { it.toIntOrNull() ?: 0 }
        fun compare(a: String, b: String): Int {
            val x = parts(a)
            val y = parts(b)
            for (i in 0 until maxOf(x.size, y.size)) {
                val c = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
                if (c != 0) return c
            }
            return 0
        }
        val bounds = range?.let { Regex(""">=\s*(\S+)\s+<\s*(\S+)""").matchEntire(it.trim()) }
        if (bounds == null) return@provider listOf(built)
        val (low, high) = bounds.destructured
        try {
            val manifest = URI("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json").toURL().readText()
            @Suppress("UNCHECKED_CAST")
            val versions = (JsonSlurper().parseText(manifest) as Map<String, Any?>)["versions"] as List<Map<String, Any?>>
            val releases = versions.filter { it["type"] == "release" }.map { it["id"] as String }
                .filter { compare(it, low) >= 0 && compare(it, high) < 0 }
                .sortedWith { a, b -> compare(a, b) }
            if (built in releases) releases else releases + built
        } catch (e: Exception) {
            Logging.getLogger("soundstage-publish")
                .warn("Mojang's version manifest could not be read ({}); tagging {} alone", e.toString(), built)
            listOf(built)
        }
    }
}

publishMods {
    file.set(armalib.releaseJar)
    version.set("$publishVersion+${project.name}")
    displayName.set("Soundstage $publishVersion for ${armalib.target.minecraft} $publishLoaderName")
    changelog.set(publishChangelog)
    type.set(when (providers.gradleProperty("publish.type").orNull ?: "release") {
        "beta" -> BETA
        "alpha" -> ALPHA
        else -> STABLE
    })
    modLoaders.add(publishLoader)
    dryRun.set(!providers.gradleProperty("publish.live").isPresent)
    modrinth {
        accessToken.set(providers.environmentVariable("MODRINTH_TOKEN").orElse(providers.gradleProperty("modrinth.token")))
        projectId.set("BMMPW6ZA")
        minecraftVersions.addAll(publishMinecraftVersions)
        environment.set(CLIENT_AND_SERVER)
        projectDescription.set(providers.fileContents(rootProject.layout.projectDirectory.file("README.md")).asText
            .map { it.substringAfter("\n").trimStart() })
        if (isFabric) requires { slug.set("fabric-api") }
    }
    curseforge {
        accessToken.set(providers.environmentVariable("CURSEFORGE_TOKEN").orElse(providers.gradleProperty("curseforge.token")))
        projectId.set("1727017")
        minecraftVersions.addAll(publishMinecraftVersions)
        javaVersions.add(JavaVersion.toVersion(armalib.target.java))
        client.set(true)
        server.set(true)
        if (isFabric) requires("fabric-api")
    }
}
tasks.matching { it.name in setOf("publishMods", "publishModrinth", "publishCurseforge") }.configureEach {
    dependsOn("assemble", "checkReleaseJar")
    val snapshot = publishVersion.endsWith("-SNAPSHOT")
    val minecraftVersions = publishMinecraftVersions
    doFirst {
        require(!snapshot) { "a -SNAPSHOT version is never uploaded to Modrinth or CurseForge" }
        println("Minecraft versions tagged: ${minecraftVersions.get().joinToString()}")
    }
}

armalibJarCheck {
    requiredFiles.put("META-INF/LICENSE", rootProject.file("LICENSE"))
    requiredFiles.put("META-INF/NOTICE", rootProject.file("NOTICE"))
    loaderIsolationRoot.set(rootProject.layout.projectDirectory.dir("src/main/java/com/nachtraben/soundstage"))
    loaderIsolationAllowed.add("platforms")
    // Its second run strips the media module's natives from the jars, and its decoder process must then fail to start.
    probe("com.nachtraben.soundstage.probe.ReleaseJarProbe", strip = "armaweave/media/natives/", failure = "FAIL video-")
}

if (isNeoForge || isForge) extensions.configure<ModDevExtension> {
    // Parchment's names are published for one Minecraft version; another node keeps the official ones.
    if (armalib.target.parchment && armalib.target.minecraft == prop("parchment_minecraft_version")) parchment {
        minecraftVersion = prop("parchment_minecraft_version")
        mappingsVersion = prop("parchment_mappings_version")
    }

    mods.getByName(soundstageModId).sourceSet(coreMain)
    mods.getByName(soundstageModId).sourceSet(engineMain)
    mods.getByName(soundstageModId).sourceSet(apiMain)

    addModdingDependenciesTo(sourceSets.getByName("test"))

    runs.configureEach {
        systemProperty("forge.logging.markers", "REGISTRIES")
        if (providers.gradleProperty("soundstageSyncTrace").isPresent) {
            systemProperty("soundstage.synctrace", "true")
        }
    }
}

// Before 1.21.11 Fabric opens RenderType.create with this widener; from 1.21.11 ArmaLib's render reaches it.
val fabricAccessWidener: File? = if (stonecutter.eval(stonecutter.current.version, "<1.21.11"))
    rootProject.file("src/main/resources/soundstage.accesswidener") else null
if (isFabric) {
    extensions.configure<LoomGradleExtensionAPI> {
        mods.maybeCreate(soundstageModId).sourceSet(coreMain, project(":core"))
        mods.maybeCreate(soundstageModId).sourceSet(engineMain, project(":engine"))
        mods.maybeCreate(soundstageModId).sourceSet(apiMain, project(":api"))
        if (fabricAccessWidener != null) accessWidenerPath.set(fabricAccessWidener)
    }
    tasks.named("test") { enabled = false }
    tasks.named("compileTestJava") { enabled = false }
}

val irisDevMods: Map<String, Pair<String, String>> = mapOf(
    "1.21.1-neoforge" to ("mc1.21.1-0.8.13-neoforge" to "1.8.14-beta.1+1.21.1-neoforge"),
    "1.21.1-fabric" to ("mc1.21.1-0.6.13-fabric" to "1.8.8+1.21.1-fabric"),
    "1.21.11-fabric" to ("mc1.21.11-0.8.14-fabric" to "1.10.8+1.21.11-fabric"),
    "1.21.11-neoforge" to ("mc1.21.11-0.8.14-neoforge" to "1.10.8+1.21.11-neoforge"),
    "26.1-fabric" to ("mc26.1.2-0.9.2-fabric" to "1.11.4+26.1-fabric"),
    "26.1-neoforge" to ("mc26.1.2-0.9.2-neoforge" to "1.11.4+26.1-neoforge"),
    "26.2-fabric" to ("mc26.2-0.9.2-fabric" to "1.11.4+26.2-fabric"),
    "26.2-neoforge" to ("mc26.2-0.9.2-neoforge" to "1.11.4+26.2-neoforge"),
    "26.3-fabric" to ("mc26.3-0.9.2-fabric" to "1.11.7+26.3-fabric"),
    "26.3-neoforge" to ("mc26.3-0.9.3-beta.1-neoforge" to "1.11.7+26.3-neoforge"),
    "1.20.1-fabric" to ("mc1.20.1-0.5.13-fabric" to "1.7.6+1.20.1"),
    "1.20.1-forge" to ("0.3.31+mc1.20.1" to "1.20.1-1.8.0"),
)
val irisDevMod = irisDevMods[project.name]
if (providers.gradleProperty("withIris").isPresent && irisDevMod != null) {
    val (sodium, iris) = irisDevMod
    repositories {
        maven("https://api.modrinth.com/maven") { content { includeGroup("maven.modrinth") } }
    }
    val irisLibraries = listOf("org.anarres:jcpp:1.4.14",
            "io.github.douira:glsl-transformer:" + (if (armalib.target.minecraft == "1.21.1" || is1201) "2.0.1" else "3.0.0-pre3"),
            "org.antlr:antlr4-runtime:4.13.2")
    val rigClientDir = providers.gradleProperty("armalib.rigClientDir").orNull
    if (isNeoForge && armalib.target.minecraft != "1.21.1") {
        tasks.matching { it.name == "runRigClient" }.configureEach {
            // 26.3 reads the second name; its validation fails Iris's shadow pass in a dev run.
            (this as JavaForkOptions).jvmArgs("-Dneoforge.disableGlValidation=true",
                    "-Dneoforge.disableBlaze3DValidation=true")
        }
    }
    if (providers.gradleProperty("armaweavePhases").isPresent) {
        tasks.matching { it.name == "runRigClient" }.configureEach {
            // The engine's per-phase totals, for measuring what a page costs to draw.
            (this as JavaForkOptions).jvmArgs("-Darmaweave.phases=true")
        }
    }
    if (isNeoForge && armalib.target.minecraft != "1.21.1" && rigClientDir != null) {
        tasks.matching { it.name == "runRigClient" }.configureEach {
            doFirst {
                val config = File(rigClientDir, "config/neoforge-client.toml")
                if (!config.exists()) {
                    config.parentFile.mkdirs()
                    config.writeText("enableB3DValidationLayer = false\nshowLoadWarnings = false\n")
                }
            }
        }
    }
    if (is1201) {
        tasks.matching { it.name == "runRigClient" }.configureEach {
            (this as JavaForkOptions).jvmArgs("-Dsodium.checks.issue2561=false")
        }
    }
    dependencies {
        if (isForge) {
            "modRuntimeOnly"("maven.modrinth:embeddium:$sodium")
            "modRuntimeOnly"("maven.modrinth:oculus:$iris")
            "runtimeOnly"("org.anarres:jcpp:1.4.14")
            tasks.matching { it.name == "runRigServer" }.configureEach {
                val provider = javaClass.getMethod("getClasspathProvider").invoke(this) as ConfigurableFileCollection
                val original = files(*provider.from.toTypedArray())
                provider.setFrom(original.filter { f -> "oculus" !in f.name && "embeddium" !in f.name })
            }
        } else if (isNeoForge) {
            if (armalib.target.minecraft == "1.21.1") {
                // Sodium 0.8 on 1.21.1 is a wrapper jar nesting the mod; a dev run sees no Sodium classes in the
                // wrapper's own layer, so merge the wrapper and the nested mod into one jar.
                val sodiumWrapper = configurations.detachedConfiguration(
                        dependencies.create("maven.modrinth:sodium:$sodium")).apply { isTransitive = false }
                val wrapperFile = sodiumWrapper.singleFile
                val innerJar = zipTree(wrapperFile).matching { include("META-INF/jarjar/net.caffeinemc.sodium-*.jar") }.singleFile
                val mergeSodium = tasks.register<Zip>("mergeSodium") {
                    from(zipTree(innerJar))
                    from(zipTree(wrapperFile)) { exclude("META-INF/**", "LICENSE.md") }
                    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
                    archiveFileName.set("sodium-merged.jar")
                    destinationDirectory.set(layout.buildDirectory.dir("sodium-merged"))
                }
                "runtimeOnly"(files(mergeSodium))
            } else {
                "runtimeOnly"("maven.modrinth:sodium:$sodium")
            }
            "runtimeOnly"("maven.modrinth:iris:$iris")
            if (armalib.target.minecraft != "1.21.1") irisLibraries.forEach { "runtimeOnly"(it) }
        } else {
            "modLocalRuntime"("maven.modrinth:sodium:$sodium")
            "modLocalRuntime"("maven.modrinth:iris:$iris")
            irisLibraries.forEach { "localRuntime"(it) }
        }
    }
}

// Development runs only: Sound Physics beside the mod, `-PwithSoundPhysics=remastered` or `perfected`.
val soundPhysicsDevMods: Map<String, Map<String, List<String>>> = mapOf(
    "remastered" to mapOf(
        "1.21.1-neoforge" to listOf("maven.modrinth:sound-physics-remastered:neoforge-1.21.1-1.5.2"),
        "26.3-neoforge" to listOf("maven.modrinth:sound-physics-remastered:neoforge-1.5.4+26.3"),
    ),
    "perfected" to mapOf(
        "1.21.1-neoforge" to listOf("maven.modrinth:sound-physics-perfected:ueESmGKc",
                "maven.modrinth:yacl:3.8.2+1.21.1-neoforge"),
    ),
)
optProp("withSoundPhysics")?.let { flavour ->
    val byNode = soundPhysicsDevMods[flavour]
        ?: throw GradleException("-PwithSoundPhysics takes ${soundPhysicsDevMods.keys}, not $flavour")
    byNode[project.name]?.let { coordinates ->
        repositories {
            maven("https://api.modrinth.com/maven") { content { includeGroup("maven.modrinth") } }
        }
        dependencies {
            coordinates.forEach { "runtimeOnly"(it) { isTransitive = false } }
        }
    }
}

if (isNeoForge && providers.gradleProperty("withResonance").isPresent) {
    val resonanceJarPath = optProp("resonanceJarPath")
        ?: throw GradleException("-PwithResonance needs -PresonanceJarPath=<the Resonance jar>")
    repositories {
        maven("https://maven.isxander.dev/releases") {
            content { includeGroup("dev.isxander") }
        }
    }
    dependencies {
        "runtimeOnly"(files(resonanceJarPath))
        "runtimeOnly"("dev.isxander:yet-another-config-lib:3.7.1+1.21.1-neoforge") {
            isTransitive = false
        }
    }
}

// The pages are written once for every node: they name no game class and reach the game through PageGame.
// ArmaLib's ui part, nested in its config part, carries the page engine.
val armaweaveVersion = prop("armaweave.version")
// :core compiles against the engine too; a pin moved in one script alone would split the build.
if (project(":core").extra["armaweaveVersion"] != armaweaveVersion) {
    throw GradleException(":core pins ArmaWeave ${project(":core").extra["armaweaveVersion"]}, the nodes $armaweaveVersion")
}
// -Parmaweave.repo names a folder repository of an engine build, so a dev run loads the engine ArmaLib was built with.
val armaweaveRepo = optProp("armaweave.repo")
// -Parmaweave.mirror names a folder copy of pinned engine builds: the snapshot repository keeps only its newest build.
val armaweaveMirror = optProp("armaweave.mirror")
repositories {
    if (armaweaveMirror != null) maven(uri(armaweaveMirror)) { content { includeGroup("dev.armadeus.armaweave") } }
    if (armaweaveRepo != null) {
        maven(uri(armaweaveRepo)) { content { includeGroup("dev.armadeus.armaweave") } }
    } else {
        maven("https://repo.armadeus.dev/releases") { content { includeGroup("dev.armadeus.armaweave") } }
        maven("https://repo.armadeus.dev/snapshots") { content { includeGroup("dev.armadeus.armaweave") } }
        // Private engine builds (0.3.0-dev.N) that only a local repository holds.
        mavenLocal { content { includeGroup("dev.armadeus.armaweave") } }
    }
}
// A timestamped engine build names its sibling modules as -SNAPSHOT; every configuration takes the pinned build of each.
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "dev.armadeus.armaweave" && requested.version == "0.3.0-SNAPSHOT") {
            useVersion(armaweaveVersion)
        }
    }
}
dependencies {
    "compileOnly"("dev.armadeus.armaweave:armaweave-core:$armaweaveVersion")
    "compileOnly"("dev.armadeus.armaweave:armaweave-media:$armaweaveVersion")
    "rigCompileOnly"("dev.armadeus.armaweave:armaweave-core:$armaweaveVersion")
    "rigCompileOnly"("dev.armadeus.armaweave:armaweave-opengl:$armaweaveVersion")
    "testImplementation"("dev.armadeus.armaweave:armaweave-core:$armaweaveVersion")
    // ArmaWeave's test fixtures are asked for by the capability Gradle names after its project, not the artifact id.
    "testImplementation"("dev.armadeus.armaweave:armaweave-core:$armaweaveVersion") {
        capabilities { requireCapability("dev.armadeus.armaweave:core-test-fixtures") }
    }
    "testImplementation"("dev.armadeus.armaweave:armaweave-swing:$armaweaveVersion")
    "testImplementation"("dev.armadeus.armaweave:armaweave-media:$armaweaveVersion")
    "testImplementation"("dev.armadeus:armalib-config-${project.name}:$armalibVersion")
    "testImplementation"("dev.armadeus:armalib-media-${project.name}:$armalibVersion")
}
// Page sheets draw the pages outside the game, to be looked at; only the 1.21.1-neoforge node offers them.
if (project.name == "1.21.1-neoforge" && rootProject.file("src/test/armaweave").isDirectory) {
    val sheetsOut = rootProject.file("build/page-sheets")
    // From the test source set's classes, so drawing the sheets compiles nothing the test task does not.
    tasks.register<Test>("pageSheets") {
        group = "verification"
        description = "Draws the pages with fixture data into build/page-sheets (-PpageSheetsOnly=, -PpageSheetsLang=, -PpageSheetsSizes=)."
        val tests = sourceSets.named("test")
        testClassesDirs = tests.get().output.classesDirs
        classpath = tests.get().runtimeClasspath
        workingDir = rootProject.projectDir
        filter { includeTestsMatching("*.sheets.PageSheets") }
        environment("SOUNDSTAGE_PAGE_SHEETS", sheetsOut.absolutePath)
        for ((prop, name) in listOf("pageSheetsOnly" to "_ONLY", "pageSheetsLang" to "_LANG", "pageSheetsSizes" to "_SIZES")) {
            providers.gradleProperty(prop).orNull?.let { environment("SOUNDSTAGE_PAGE_SHEETS$name", it) }
        }
        maxHeapSize = "3g"
        jvmArgs("-Djava.awt.headless=true")
        outputs.upToDateWhen { false }
        testLogging {
            events("failed")
            exceptionFormat = TestExceptionFormat.FULL
        }
    }
    // Writes out the sheets' classpath and Lombok jar, so they can be compiled and drawn again without Gradle.
    val sheetsWork = rootProject.file("build/page-sheets-work")
    tasks.register("printSheetsCp") {
        group = "verification"
        dependsOn(":core:classes", ":engine:classes", ":api:classes", "compileTestJava", "processTestResources")
        val own = listOf(":core", ":engine", ":api").map { rootProject.project(it).extensions.getByType<SourceSetContainer>()["main"].output }
        val cp = files(own) + sourceSets.getByName("test").runtimeClasspath
        val lombok = configurations.getByName("annotationProcessor").filter { it.name.startsWith("lombok") }
        doLast {
            sheetsWork.mkdirs()
            File(sheetsWork, "cp.txt").writeText(cp.asPath)
            File(sheetsWork, "lombok.txt").writeText(lombok.files.first().absolutePath)
        }
    }
}

sourceSets.named("main") {
    java.srcDir(rootProject.file("src/armaweave/java"))
    resources.srcDir(rootProject.file("src/armaweave/resources"))
}
sourceSets.named("test") { java.srcDir(rootProject.file("src/test/armaweave/java")) }
if (shareJar != null) dependencies { "testRuntimeOnly"(files(shareJar)) }
// The pages' own keys join the shipped language files, each the shipped file's keys and then the pages'.
val pageLangOut = layout.buildDirectory.dir("armaweave-lang").get().asFile
val shippedLangDir = rootProject.file("src/main/resources/assets/$soundstageModId/lang")
val pageLangDir = rootProject.file("src/armaweave/lang")
val mergePageLang = tasks.register("mergePageLang") {
    val shipped = shippedLangDir
    val pages = pageLangDir
    val out = pageLangOut
    val modId = soundstageModId
    inputs.dir(shipped)
    inputs.dir(pages)
    outputs.dir(out)
    doLast {
        out.deleteRecursively()
        val names = (shipped.list().orEmpty().toList() + pages.list().orEmpty().toList())
            .filter { it.endsWith(".json") }.toSet()
        for (name in names) {
            val merged = LinkedHashMap<String, Any>()
            for (source in listOf(File(shipped, name), File(pages, name))) {
                if (!source.exists()) continue
                @Suppress("UNCHECKED_CAST")
                val words = JsonSlurper().parse(source) as Map<String, Any>
                // A key in both folders would show only the pages' text, leaving the other copy dead and misleading.
                val twice = words.keys.filter { it in merged }
                if (twice.isNotEmpty()) throw GradleException("$name: ${twice.joinToString()} in both language folders")
                merged.putAll(words)
            }
            val file = File(out, "assets/$modId/lang/$name")
            file.parentFile.mkdirs()
            file.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(merged)) + "\n")
        }
    }
}
tasks.named<ProcessResources>("processResources") {
    dependsOn(mergePageLang)
    val merged = pageLangOut
    val langPath = "assets/$soundstageModId/lang/"
    eachFile {
        if (path.startsWith(langPath) && !file.startsWith(merged)) exclude()
    }
    from(merged)
    from(rootProject.file("src/main/resources/assets/$soundstageModId")) {
        include("icon.png")
        into("assets/$soundstageModId/ui")
    }
}

tasks.named<ProcessResources>("processResources") {
    if (isNeoForge && stonecutter.eval(stonecutter.current.version, ">=26.2")) {
        filesMatching("META-INF/neoforge.mods.toml") { filter { it.replace("logoFile = ", "iconFile = ") } }
    }
    if (!isFabric || fabricAccessWidener == null) exclude("soundstage.accesswidener")
    if (isFabric && fabricAccessWidener == null) {
        filesMatching("fabric.mod.json") { filter { line -> if (line.contains("\"accessWidener\"")) "" else line } }
    }
    from(rootProject.projectDir) {
        include("THIRD-PARTY-NOTICES.md")
        include("licenses/**")
        into("META-INF/soundstage")
    }
    from(rootProject.projectDir) {
        include("LICENSE")
        include("NOTICE")
        into("META-INF")
    }
}

// One row per speaker kind, in the order the tags list them: its id (block, item and block entity type alike), the
// tool that mines it and its block model's particle. SpeakerKind lists the same kinds, and the two must agree.
class SpeakerResources(val id: String, val tool: String, val particle: String,
                       val lootComponents: List<String> = emptyList(), val musicSource: Boolean = true)
val woodParticle = "minecraft:block/stripped_dark_oak_log"
val speakerFamily = listOf(
    SpeakerResources("speaker", "axe", woodParticle),
    SpeakerResources("satellite_speaker", "axe", woodParticle),
    SpeakerResources("center_speaker", "axe", woodParticle),
    SpeakerResources("subwoofer", "axe", woodParticle),
    SpeakerResources("compact_subwoofer", "axe", woodParticle),
    SpeakerResources("slim_subwoofer", "axe", woodParticle),
    SpeakerResources("stage_subwoofer", "axe", "minecraft:block/black_concrete"),
    SpeakerResources("party_box", "axe", woodParticle),
    SpeakerResources("tower_speaker", "axe", woodParticle),
    SpeakerResources("soundbar", "axe", woodParticle),
    SpeakerResources("studio_monitor", "axe", woodParticle),
    SpeakerResources("stage_monitor", "axe", woodParticle),
    SpeakerResources("in_ceiling_speaker", "pickaxe", "minecraft:block/white_concrete"),
    SpeakerResources("pa_horn_speaker", "pickaxe", "minecraft:block/light_gray_concrete"),
    SpeakerResources("line_array_speaker", "pickaxe", "minecraft:block/black_concrete"),
    SpeakerResources("heritage_monitor", "axe", woodParticle),
    SpeakerResources("garden_bollard", "pickaxe", "minecraft:block/deepslate_tiles"),
    SpeakerResources("portable_mini", "axe", "minecraft:block/gray_wool",
        lootComponents = listOf("$soundstageModId:portable_session")),
    SpeakerResources("pa_top_15", "pickaxe", "minecraft:block/black_concrete"),
    SpeakerResources("cardioid_subwoofer", "axe", woodParticle),
    SpeakerResources("horn_subwoofer", "axe", woodParticle),
    SpeakerResources("sealed_bookshelf", "axe", woodParticle),
)
// The other blocks, by the tool that mines them.
val otherBlocksByTool = mapOf("pickaxe" to listOf("receiver", "screen", "speaker_stand", "sub_pole"))

// The speakers' tags, particle-only block models and reset recipes are written from the rows above; the reset recipes
// join the hand-written recipes, which ArmaLib's resources turn into each node's form.
val speakerResourcesDir = layout.buildDirectory.dir("generated/soundstage/speakers")
val generateSpeakerResources = tasks.register("generateSpeakerResources") {
    val modId = soundstageModId
    fun quoted(values: List<String>) = values.joinToString(",\n") { "    \"$it\"" }
    fun tag(values: List<String>) = "{\n  \"replace\": false,\n  \"values\": [\n${quoted(values)}\n  ]\n}\n"
    val files = linkedMapOf<String, String>()
    for (kind in speakerFamily) {
        files["resources/assets/$modId/models/block/${kind.id}.json"] =
            "{\n  \"textures\": {\n    \"particle\": \"${kind.particle}\"\n  }\n}\n"
        val item = "$modId:${kind.id}"
        files["recipes/${kind.id}_reset.json"] = JsonOutput.prettyPrint(JsonOutput.toJson(linkedMapOf(
            "unlock" to item, "type" to "minecraft:crafting_shapeless", "category" to "redstone",
            "ingredients" to listOf(item), "result" to linkedMapOf("count" to 1, "id" to item)))) + "\n"
    }
    for (tool in listOf("axe", "pickaxe")) {
        val blocks = otherBlocksByTool[tool].orEmpty() + speakerFamily.filter { it.tool == tool }.map { it.id }
        files["resources/data/minecraft/tags/block/mineable/$tool.json"] = tag(blocks.map { "$modId:$it" })
    }
    files["resources/data/$modId/tags/block/music_source.json"] =
        tag(speakerFamily.filter { it.musicSource }.map { "$modId:${it.id}" })
    val handRecipes = rootProject.file("src/main/recipes")
    val out = speakerResourcesDir
    inputs.property("files", files)
    inputs.dir(handRecipes)
    outputs.dir(out)
    doLast {
        val root = out.get().asFile
        root.deleteRecursively()
        handRecipes.listFiles { f -> f.extension == "json" }?.forEach { it.copyTo(File(root, "recipes/${it.name}")) }
        for ((path, text) in files) File(root, path).apply { parentFile.mkdirs() }.writeText(text)
    }
}
tasks.named("generateModResources") { dependsOn(generateSpeakerResources) }
tasks.named<ProcessResources>("processResources") {
    dependsOn(generateSpeakerResources)
    from(speakerResourcesDir.map { it.dir("resources") })
}
val cabinetItemModel: File = rootProject.file("src/main/models/cabinet_item.json")
armalibResources {
    recipes.set(speakerResourcesDir.map { it.dir("recipes") })
    advancementFolder.set("redstone")
    for (kind in speakerFamily) {
        val name = kind.id
        val model = "$soundstageModId:block/$name"
        rotationBlockstate(name, linkedMapOf("true" to model, "false" to model), "grille")
        val components = listOf("$soundstageModId:speaker_finish", "$soundstageModId:speaker_settings")
        blockLoot(name, components + kind.lootComponents, listOf("grille"))
        itemModel(name, cabinetItemModel)
        specialItem(name, "$soundstageModId:block_item", template = cabinetItemModel)
    }
    val receiverTextures = mapOf("particle" to "$soundstageModId:block/receiver_casing")
    itemModel("receiver", cabinetItemModel, receiverTextures)
    specialItem("receiver", "$soundstageModId:block_item", template = cabinetItemModel, textures = receiverTextures)
    specialItem("remote", "$soundstageModId:remote", held = true, icon = true)
    plainItem("screen", "speaker_link", "speaker_stand", "sub_pole")
    rotationBlockstate("receiver", mapOf("" to "$soundstageModId:block/receiver"), turned = false)
    blockLoot("receiver", listOf("$soundstageModId:speaker_finish"))
    blockLoot("screen")
    blockLoot("speaker_stand")
    blockLoot("sub_pole")
}

tasks.named<Test>("test") {
    workingDir = rootProject.projectDir
    // The engine's fetcher takes a name under .test, which no resolver answers, as a public host on 127.0.0.1.
    systemProperty("armaweave.test.hostSuffix", "test")
    testLogging {
        events("failed")
        exceptionFormat = TestExceptionFormat.FULL
    }
}

val checkSoftDependencyIsolation = tasks.register("checkSoftDependencyIsolation") {
    dependsOn(tasks.named("classes"))
    val classesDir = layout.buildDirectory.dir("classes/java/main")
    val planted = layout.buildDirectory.dir("soundstage/isolation-red-control")
    inputs.dir(classesDir)
    outputs.upToDateWhen { true }
    doLast {
        // Each prefix may be named only by the classes `allowed` accepts: the Resonance bridge, or client code.
        fun clientOnly(path: String) = path.startsWith("com/nachtraben/soundstage/client/") ||
            path.startsWith("com/nachtraben/soundstage/mixin/client/")
        class Isolated(val prefix: String, val allowed: (String) -> Boolean, val where: String)
        val bridge = "com/nachtraben/soundstage/client/audio/resonance/ResonanceStreamingSoundInstance"
        val isolated = listOf(
            Isolated("dev/nachtraben/resonance/api/", { it == bridge || it.startsWith("$bridge$") }, bridge),
            Isolated("com/nachtraben/soundstage/engine/", ::clientOnly, "client code"),
            Isolated("org/lwjgl/openal/", ::clientOnly, "client code")
        )
        fun offenders(root: File, rule: Isolated) = root.walkTopDown()
            .filter { it.isFile && it.extension == "class" }
            .filter { it.readBytes().toString(Charsets.ISO_8859_1).contains(rule.prefix) }
            .map { it.relativeTo(root).path.removeSuffix(".class") }
            .filterNot(rule.allowed)
            .toList()
        val root = classesDir.get().asFile
        if (!root.exists()) return@doLast

        val failures = mutableListOf<String>()
        for (rule in isolated) {
            val found = offenders(root, rule)
            if (found.isNotEmpty()) {
                failures += "${rule.prefix} must be referenced only by ${rule.where}, but is also referenced by:\n" +
                    found.joinToString("\n") { "  $it" }
            }
        }
        if (failures.isNotEmpty()) {
            throw GradleException(
                failures.joinToString("\n\n") +
                    "\n\nThis makes an optional or client-only dependency mandatory: the mod will fail to load " +
                    "for anyone without it installed, or on a dedicated server. Reach a Resonance type through " +
                    "the bridge class instead, resolved by name; keep the engine and OpenAL in client code."
            )
        }
        val red = planted.get().asFile.apply { deleteRecursively(); mkdirs() }
        for (rule in isolated) {
            File(red, "Planted.class").writeBytes("${rule.prefix}Planted".toByteArray(Charsets.ISO_8859_1))
            if (offenders(red, rule) != listOf("Planted")) {
                throw GradleException(
                    "planted fault not caught: a class naming ${rule.prefix} outside ${rule.where} passed"
                )
            }
        }
        println("checkSoftDependencyIsolation: clean; planted fault caught as it must be")
    }
}

tasks.named("check") { dependsOn(checkSoftDependencyIsolation) }

val checkSoundstageNotices = tasks.register("checkSoundstageNotices") {
    group = "verification"
    description = "Fails if a jar nested in the release jar, at any depth, has no entry in THIRD-PARTY-NOTICES.md, " +
        "if a library a wrap bundles is not named there at the version it bundles, " +
        "or if the nested page engine is not the one this build compiles against."
    val releaseJar = armalib.releaseJar
    val notices = rootProject.file("THIRD-PARTY-NOTICES.md")
    val node = project.name
    val engine = armaweaveVersion
    inputs.file(releaseJar)
    inputs.file(notices)
    inputs.property("engine", engine)
    outputs.upToDateWhen { true }
    doLast {
        val jar = releaseJar.get().asFile
        fun json(text: String): Map<String, Any> {
            @Suppress("UNCHECKED_CAST")
            return JsonSlurper().parseText(text) as Map<String, Any>
        }
        fun isNested(name: String) =
            (name.startsWith("META-INF/jarjar/") || name.startsWith("META-INF/jars/")) && name.endsWith(".jar")
        val index = "META-INF/armalib/licenses/INDEX.txt"
        fun wanted(name: String) =
            isNested(name) || name == "META-INF/jarjar/metadata.json" || name == "fabric.mod.json" || name == index
        fun contents(bytes: ByteArray): Map<String, ByteArray> = ZipInputStream(bytes.inputStream()).use { input ->
            generateSequence { input.nextEntry }.filter { wanted(it.name) }.associate { it.name to input.readBytes() }.toMap()
        }
        class Nested(val id: String, val version: String, val depth: Int)
        val found = mutableListOf<Nested>()
        val miscounted = mutableListOf<String>()
        val bundled = mutableListOf<Pair<String, String>>()
        // NeoForge and Forge name nested jars in jarjar metadata; Fabric by file, with the version in the jar.
        fun walk(files: Map<String, ByteArray>, where: String, depth: Int) {
            val listed: List<Triple<String, String, String>> = files["META-INF/jarjar/metadata.json"]?.let { metadata ->
                @Suppress("UNCHECKED_CAST")
                (json(metadata.toString(Charsets.UTF_8))["jars"] as List<Map<String, Any>>).map { entry ->
                    @Suppress("UNCHECKED_CAST")
                    val id = entry["identifier"] as Map<String, String>
                    @Suppress("UNCHECKED_CAST")
                    val version = (entry["version"] as Map<String, String>)["artifactVersion"].toString()
                    Triple("${id["group"]}:${id["artifact"]}", version, entry["path"].toString())
                }
            } ?: files["fabric.mod.json"]?.let { mod ->
                @Suppress("UNCHECKED_CAST")
                ((json(mod.toString(Charsets.UTF_8))["jars"] as? List<Map<String, String>>) ?: emptyList()).map { entry ->
                    val file = entry.getValue("file")
                    val inner = files[file]?.let { contents(it)["fabric.mod.json"] }
                        ?: throw GradleException("$file, nested in $where, has no fabric.mod.json")
                    val version = json(inner.toString(Charsets.UTF_8))["version"].toString()
                    Triple(":" + file.substringAfterLast('/').removeSuffix(".jar").removeSuffix("-$version"), version, file)
                }
            } ?: emptyList()
            // A wrap lists the libraries it bundles, one "group:artifact:version" first on each line.
            files[index]?.toString(Charsets.UTF_8)?.lines()?.map { it.substringBefore('\t').trim() }
                ?.filter { it.count { c -> c == ':' } >= 2 }?.forEach { bundled += it to where }
            val jars = files.keys.filter(::isNested)
            if (jars.size != listed.size) miscounted += "$where nests ${jars.size} jars but its metadata names ${listed.size}"
            for ((id, version, path) in listed) {
                found += Nested(id, version, depth)
                files[path]?.let { walk(contents(it), "$where > ${path.substringAfterLast('/')}", depth + 1) }
            }
        }
        val entries = ZipFile(jar).use { zip ->
            val names = zip.entries().toList().map { it.name }
            walk(names.filter(::wanted).associateWith { zip.getInputStream(zip.getEntry(it)).readBytes() }, jar.name, 0)
            names
        }
        // Fabric names a nested jar by file and version, so a version suffix is dropped before matching the notices.
        val version = Regex("-\\d+(\\.\\d+)*(\\.Final|-rc\\.\\d+|-SNAPSHOT)?$")
        val ids = found.map { it.id.replace(version, "") }.distinct()

        // A part nested for every node is named once in the notices with <node> in place of the node's name.
        fun problems(text: String): List<String> {
            val problems = miscounted.toMutableList()
            ids.filterNot { text.contains(it) || text.contains(it.replace(node, "<node>")) }.forEach {
                problems += "nests $it, which THIRD-PARTY-NOTICES.md does not name"
            }
            for ((coordinate, where) in bundled.distinct()) {
                // Whole names only: a stale 2.2.41 must not pass for a bundled 2.2.4.
                val named = Regex("(?<![\\w.+-])" + Regex.escape(coordinate.substringAfter(':')) + "(?![\\w.+-])")
                if (!named.containsMatchIn(text)) {
                    problems += "$where bundles $coordinate, which THIRD-PARTY-NOTICES.md does not name at that version"
                }
            }
            if ("META-INF/soundstage/THIRD-PARTY-NOTICES.md" !in entries) {
                problems += "does not carry META-INF/soundstage/THIRD-PARTY-NOTICES.md"
            }
            if (entries.none { it.startsWith("META-INF/soundstage/licenses/") }) {
                problems += "carries no licence texts under META-INF/soundstage/licenses/"
            }
            return problems
        }

        val text = notices.readText()
        val green = problems(text)
        if (green.isNotEmpty()) {
            throw GradleException("${jar.name}'s third-party notices are incomplete:\n  - " +
                green.joinToString("\n  - "))
        }
        val engines = found.filter { it.id.endsWith(":armaweave-core") }.map { it.version }.distinct()
        if (engines != listOf(engine)) {
            throw GradleException("${jar.name} nests the page engine $engines, but this build compiles against $engine")
        }
        // The planted fault is a part only a walk below the top level finds.
        val deep = found.firstOrNull { it.depth >= 2 }?.id?.replace(version, "")
            ?: throw GradleException("${jar.name} nests nothing two levels down, so the walk below the top is unchecked")
        val red = problems(text.replace(deep, "").replace(deep.replace(node, "<node>"), ""))
        if (red.none { it.contains(deep) }) {
            throw GradleException("planted fault not caught: with $deep removed from the notices the check reported " +
                "nothing about it")
        }
        val stale = bundled.firstOrNull()?.first?.substringAfter(':')
            ?: throw GradleException("${jar.name} nests no wrap listing what it bundles, so library versions are unchecked")
        // A longer version holds the bundled one as a prefix, so only a whole-name match catches it.
        val older = stale + "1"
        if (problems(text.replace(stale, older)).none { it.contains(stale.substringBeforeLast(':')) }) {
            throw GradleException("planted fault not caught: with $stale named as $older the check reported nothing")
        }
        println("checkSoundstageNotices: ${jar.name} OK, ${ids.size} nested jars named, " +
            "${bundled.distinct().size} bundled libraries at their versions, engine $engine")
        println("checkSoundstageNotices: planted faults ($deep removed, $stale named as $older) caught as they must be")
    }
}
tasks.named("check") { dependsOn(checkSoundstageNotices) }

val checkShippedLicenceRedControl = tasks.register("checkShippedLicenceRedControl") {
    group = "verification"
    description = "Plants an altered and a missing LICENSE/NOTICE in copies of the release jar; each must fail the licence rule."
    val releaseJar = armalib.releaseJar
    val licence = rootProject.file("LICENSE")
    val notice = rootProject.file("NOTICE")
    val work = layout.buildDirectory.dir("soundstage/licence-red-control")
    inputs.file(releaseJar)
    inputs.file(licence)
    inputs.file(notice)
    outputs.dir(work)
    doLast {
        val jar = releaseJar.get().asFile
        val required = mapOf("META-INF/LICENSE" to licence.readBytes(), "META-INF/NOTICE" to notice.readBytes())
        val rules = ReleaseJarRules(requiredFiles = required)
        val dir = work.get().asFile.apply { deleteRecursively(); mkdirs() }

        fun requiredProblems(file: File) =
            ReleaseJarInspector.inspect(file, rules).filter { "META-INF/LICENSE" in it || "META-INF/NOTICE" in it }

        val green = requiredProblems(jar)
        if (green.isNotEmpty()) throw GradleException("${jar.name} fails the licence rule itself: $green")

        fun plant(name: String, change: (String, ByteArray) -> ByteArray?): File {
            val copy = File(dir, "$name.jar")
            ZipFile(jar).use { zip ->
                ZipOutputStream(copy.outputStream()).use { out ->
                    for (entry in zip.entries()) {
                        val bytes = zip.getInputStream(entry).use { it.readBytes() }
                        val changed = if (entry.isDirectory) bytes else change(entry.name, bytes) ?: continue
                        out.putNextEntry(ZipEntry(entry.name))
                        out.write(changed)
                        out.closeEntry()
                    }
                }
            }
            return copy
        }
        fun flipped(bytes: ByteArray) = bytes.copyOf().also { it[it.size / 2] = (it[it.size / 2].toInt() xor 1).toByte() }

        val controls = listOf(
            Triple("NOTICE altered", "META-INF/NOTICE", plant("notice-altered") { name, b -> if (name == "META-INF/NOTICE") flipped(b) else b }),
            Triple("LICENSE altered", "META-INF/LICENSE", plant("licence-altered") { name, b -> if (name == "META-INF/LICENSE") flipped(b) else b }),
            Triple("NOTICE missing", "META-INF/NOTICE", plant("notice-missing") { name, b -> if (name == "META-INF/NOTICE") null else b }),
        )
        for ((what, path, copy) in controls) {
            val found = requiredProblems(copy).filter { path in it }
            if (found.isEmpty()) {
                throw GradleException("planted fault '$what' not caught: the licence rule reported nothing for ${copy.name}")
            }
            println("checkShippedLicenceRedControl: planted fault '$what' caught as it must be: ${found.first()}")
        }
    }
}
tasks.named("check") { dependsOn(checkShippedLicenceRedControl) }

// The pages' own strings, merged into the shipped files, are held to the same rule.
armalibTranslations {
    dirs.from(rootProject.file("src/armaweave/lang"))
}

val checkPagesGameFree = tasks.register("checkPagesGameFree") {
    group = "verification"
    description = "Fails if the pages' sources name a game or LWJGL class: they are compiled unchanged on every node."
    val pages = rootProject.file("src/armaweave/java")
    inputs.dir(pages)
    outputs.upToDateWhen { true }
    doLast {
        val game = Regex("""\b(?:net\.minecraft|com\.mojang|org\.lwjgl)\.""")
        fun offences(name: String, text: String) = text.lineSequence().withIndex()
            .filter { game.containsMatchIn(it.value) }
            .map { "$name:${it.index + 1}: ${it.value.trim()}" }.toList()
        val found = pages.walkTopDown().filter { it.isFile && it.extension == "java" }
            .flatMap { offences(it.relativeTo(pages).path, it.readText()) }.toList()
        if (found.isNotEmpty()) {
            throw GradleException("The pages name game classes; reach the game through PageGame instead:\n  " +
                    found.joinToString("\n  "))
        }
        val planted = offences("Planted.java", "package com.example;\n\nimport net.minecraft.core.BlockPos;\n")
        if (planted.isEmpty()) {
            throw GradleException("planted fault not caught: a page importing net.minecraft.core.BlockPos passed")
        }
        println("checkPagesGameFree: no page names a game class; planted fault caught as it must be: ${planted.first()}")
    }
}
tasks.named("check") { dependsOn(checkPagesGameFree) }
