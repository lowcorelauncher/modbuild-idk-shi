buildscript {
    repositories {
        mavenCentral()
    }
    dependencies {
        classpath("com.guardsquare:proguard-gradle:7.10.0")
    }
}

plugins {
    id("net.fabricmc.fabric-loom-remap") version "1.19.3"
    java
}

version = project.property("mod_version") as String
group = project.property("maven_group") as String

base {
    archivesName.set(project.property("archives_base_name") as String)
}

repositories {
    mavenCentral()
}

dependencies {
    minecraft("com.mojang:minecraft:${project.property("minecraft_version")}")
    mappings("net.fabricmc:yarn:${project.property("yarn_mappings")}")
    modImplementation("net.fabricmc:fabric-loader:${project.property("loader_version")}")
    modImplementation("net.fabricmc.fabric-api:fabric-api:${project.property("fabric_version")}")
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
    withSourcesJar()
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(21)
    options.encoding = "UTF-8"
}

loom {
    mixin {
        useLegacyMixinAp.set(true)
        defaultRefmapName.set("lowcore.refmap.json")
    }
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("fabric.mod.json") {
        expand("version" to project.version)
    }
}

val proguardOutJar = layout.buildDirectory.file("tmp/proguard/obfuscated-dev.jar")

val proguardObfuscate by tasks.registering(proguard.gradle.ProGuardTask::class) {
    dependsOn(tasks.named("jar"))
    configuration(file("proguard-rules.pro"))

    injars(tasks.named<AbstractArchiveTask>("jar").flatMap { it.archiveFile })
    outjars(proguardOutJar.get().asFile)

    val jmodsDir = File(System.getProperty("java.home"), "jmods")
    if (jmodsDir.exists()) {
        jmodsDir.listFiles()
            ?.filter { it.name.endsWith(".jmod") }
            ?.sortedBy { it.name }
            ?.forEach { jmod ->
                libraryjars(mapOf("jarfilter" to "!**.jar", "filter" to "!module-info.class"), jmod)
            }
    }
    libraryjars(sourceSets.main.get().compileClasspath)
}

tasks.named<net.fabricmc.loom.task.RemapJarTask>("remapJar") {
    dependsOn(proguardObfuscate)
    inputFile.set(proguardOutJar)
}
