plugins {
    `java-library`
}

group = providers.gradleProperty("mod_group_id").get()
version = providers.gradleProperty("mod_version").get()

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

tasks.named<JavaCompile>("compileJava") {
    options.release.set(17)
}

repositories {
    mavenCentral()
}

dependencies {
    api(project(":core"))
    // The game brings its own LWJGL, 3.3.1 on the oldest version; these classes are the same on every one.
    compileOnly("org.lwjgl:lwjgl:3.3.1")
    compileOnly("org.lwjgl:lwjgl-openal:3.3.1")
}
