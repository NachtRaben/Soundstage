plugins {
    `java-library`
    `maven-publish`
}

group = providers.gradleProperty("mod_group_id").get()
version = providers.gradleProperty("api_version").get()

base {
    archivesName.set("soundstage-api")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
    withSourcesJar()
    withJavadocJar()
}

tasks.named<JavaCompile>("compileJava") {
    options.release.set(17)
}

// Broken references and malformed documentation fail the build; members without any are allowed.
tasks.named<Javadoc>("javadoc") {
    (options as StandardJavadocDocletOptions).apply {
        addStringOption("Xdoclint:all,-missing", "-quiet")
        addBooleanOption("Werror", true)
    }
}

// Every jar of the API carries the licence and notice it is published under.
tasks.withType<Jar>().configureEach {
    from(rootProject.file("LICENSE")) { into("META-INF") }
    from(rootProject.file("NOTICE")) { into("META-INF") }
}

// A small add-on written against the API, compiled with every check so the API's own example never stops building.
val example: SourceSet = sourceSets.create("example") {
    compileClasspath += sourceSets.main.get().output
}
tasks.named<JavaCompile>("compileExampleJava") {
    options.release.set(17)
}
tasks.named("check") { dependsOn(tasks.named("compileExampleJava"), tasks.named("javadoc")) }

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}

// The version add-ons are checked against at run time is the artifact's own, without its -SNAPSHOT.
val apiVersionSource = layout.buildDirectory.dir("generated/sources/apiVersion")
val generateApiVersion = tasks.register("generateApiVersion") {
    val numbered = version.toString().removeSuffix("-SNAPSHOT")
    val out = apiVersionSource
    inputs.property("version", numbered)
    outputs.dir(out)
    doLast {
        val file = out.get().file("com/nachtraben/soundstage/api/ApiVersion.java").asFile
        file.parentFile.mkdirs()
        file.writeText("package com.nachtraben.soundstage.api;\n\nfinal class ApiVersion {\n" +
            "    static final String VALUE = \"$numbered\";\n\n    private ApiVersion() {}\n\n" +
            "    static String value() {\n        return VALUE;\n    }\n}\n")
    }
}
sourceSets.named("main") { java.srcDir(generateApiVersion) }

publishing {
    publications {
        create<MavenPublication>("api") {
            artifactId = "soundstage-api"
            from(components["java"])
            pom {
                name.set("Soundstage add-on API")
                description.set("The API other mods use to extend Soundstage and control its receivers.")
                url.set("https://github.com/NachtRaben/Soundstage")
                licenses {
                    license {
                        name.set("Apache License, Version 2.0")
                        url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                    }
                }
                developers {
                    developer {
                        id.set("NachtRaben")
                        name.set("NachtRaben")
                    }
                }
                scm {
                    url.set("https://github.com/NachtRaben/Soundstage")
                    connection.set("scm:git:https://github.com/NachtRaben/Soundstage.git")
                }
            }
        }
    }
    repositories {
        // Snapshots of the API, for add-ons built against a Soundstage that isn't released yet.
        maven("https://repo.armadeus.dev/snapshots") {
            name = "ArmadeusSnapshots"
            credentials {
                username = System.getenv("MAVEN_USER")
                password = System.getenv("MAVEN_PWD")
            }
        }
        // The released API, published with a Soundstage release.
        maven("https://repo.armadeus.dev/releases") {
            name = "ArmadeusReleases"
            credentials {
                username = System.getenv("MAVEN_USER")
                password = System.getenv("MAVEN_PWD")
            }
        }
    }
}
