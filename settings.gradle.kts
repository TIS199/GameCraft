pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        maven("https://maven.fabricmc.net/")
        maven("https://maven.neoforged.net/releases")
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    // Fabric Loom registers a local remapped-mod repository on the client project.
    // Allow project repositories and declare the normal dependency repositories in the root build.
    repositoriesMode.set(RepositoriesMode.PREFER_PROJECT)
    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/")
        maven("https://central.sonatype.com/repository/maven-snapshots/")
        maven("https://repo.md-5.net/content/repositories/snapshots/")
        maven("https://repo.opencollab.dev/main/")
        maven("https://repo.extendedclip.com/content/repositories/placeholderapi/")
        maven("https://jitpack.io")
    }
}

rootProject.name = "GameCraft"

include("gamecraft-api")
include("mod-common")
include("paper-core")
include("proxy-velocity")
include("proxy-bungeecord")
include("geyser-addon")
include("resource-packs")

include("games:game-engine-common")
include("games:gc-chess")
include("games:gc-checkers")
include("games:gc-ludo")
include("games:gc-chinese-checkers")
include("games:gc-monopoly")
include("games:gc-uno")
include("games:gc-solitaire")
include("games:gc-sudoku")
include("games:gc-blackjack")
include("games:gc-roulette")

// Client builds are split by Minecraft's rendering/networking ABI. 26.x uses
// unobfuscated Mojang names and a separate Loom plugin, so it cannot reuse the
// 1.21.11 binary.
listOf("1.21.11", "26.1.2", "26.2", "26.3").forEach { mc ->
    val fabricName = "fabric-$mc"
    include("client-mods:$fabricName")
    project(":client-mods:$fabricName").projectDir = file("client-mods/$fabricName")

    val neoName = "neoforge-$mc"
    include("neoforge-mods:$neoName")
    project(":neoforge-mods:$neoName").projectDir = file("neoforge-mods/$neoName")
}
