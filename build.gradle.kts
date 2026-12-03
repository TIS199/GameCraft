plugins {
    base
    id("com.gradleup.shadow") version "9.3.1" apply false
    id("net.neoforged.moddev") version "2.0.148" apply false
}

group = "io.github.tis199.gamecraft"
version = providers.gradleProperty("gamecraftVersion").orElse("3.3.3").get()

subprojects {
    group = rootProject.group
    version = rootProject.version

    plugins.withId("java") {
        extensions.configure<JavaPluginExtension> {
            toolchain.languageVersion.set(JavaLanguageVersion.of(25))
            withSourcesJar()
        }
        tasks.withType<JavaCompile>().configureEach {
            options.encoding = "UTF-8"
            options.release.set(21)
        }
        tasks.withType<Jar>().configureEach {
            manifest.attributes["Implementation-Title"] = project.name
            manifest.attributes["Implementation-Version"] = project.version
        }
    }
}

allprojects {
    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/") {
            content { excludeGroupByRegex("net\\.neoforged(\\..+)?") }
        }
        maven("https://central.sonatype.com/repository/maven-snapshots/")
        maven("https://repo.md-5.net/content/repositories/snapshots/")
        maven("https://repo.opencollab.dev/main/")
        maven("https://repo.extendedclip.com/content/repositories/placeholderapi/")
        maven("https://jitpack.io")
        maven("https://maven.fabricmc.net/")
        maven("https://maven.neoforged.net/releases")
        exclusiveContent {
            forRepository { maven("https://maven.neoforged.net/releases") }
            filter {
                includeModule("net.neoforged", "neoforge")
                includeModule("net.neoforged", "neoform")
                includeModule("net.neoforged", "neoform-runtime")
                // Keep NeoForm's Forge tools on the NeoForge Maven repository.
                includeModule("net.minecraftforge", "mergetool")
                includeModule("net.minecraftforge", "srgutils")
            }
        }
    }
}

val modTargets = listOf("1.21.11", "26.1.2", "26.2", "26.3")
val fabricModTasks = modTargets.map { mc ->
    if (mc.startsWith("26.")) ":client-mods:fabric-$mc:jar" else ":client-mods:fabric-$mc:remapJar"
}
val neoforgeModTasks = modTargets.map { mc -> ":neoforge-mods:neoforge-$mc:jar" }

val installableArtifacts = listOf(
    ":paper-core:jar",
    ":proxy-velocity:jar",
    ":proxy-bungeecord:jar",
    ":geyser-addon:jar",
    ":resource-packs:buildPacks",
    ":games:gc-chess:jar",
    ":games:gc-ludo:jar",
    ":games:gc-chinese-checkers:jar",
    ":games:gc-checkers:jar",
    ":games:gc-monopoly:jar",
    ":games:gc-uno:jar",
    ":games:gc-solitaire:jar",
    ":games:gc-sudoku:jar",
    ":games:gc-blackjack:jar",
    ":games:gc-roulette:jar",
) + fabricModTasks + neoforgeModTasks

tasks.register<Sync>("assembleClientMods") {
    group = "build"
    description = "Builds all version-specific GameCraft Fabric and NeoForge universal mods into build/client-mods."
    dependsOn(fabricModTasks + neoforgeModTasks)
    into(layout.buildDirectory.dir("client-mods"))
}

tasks.register<Sync>("assembleDistribution") {
    group = "distribution"
    description = "Builds the GameCraft Paper core, Fabric & NeoForge universal mods, game modules, proxy companions, Geyser extension, developer API, and resource packs."
    dependsOn(installableArtifacts)
    dependsOn(":gamecraft-api:jar")
    into(layout.buildDirectory.dir("distributions"))

    from(project(":paper-core").layout.buildDirectory.file("libs/GameCraft.jar"))
    from(project(":gamecraft-api").layout.buildDirectory.file("libs/gamecraft-api-${project.version}.jar"))
    from(project(":proxy-velocity").layout.buildDirectory.file("libs/gc-velocity.jar"))
    from(project(":proxy-bungeecord").layout.buildDirectory.file("libs/gc-bungeecord.jar"))
    from(project(":geyser-addon").layout.buildDirectory.file("libs/gc-geyser-addon.jar"))
    from(project(":games:gc-chess").layout.buildDirectory.file("libs/chess.jar"))
    from(project(":games:gc-ludo").layout.buildDirectory.file("libs/ludo.jar"))
    from(project(":games:gc-chinese-checkers").layout.buildDirectory.file("libs/chinese-checkers.jar"))
    from(project(":games:gc-checkers").layout.buildDirectory.file("libs/checkers.jar"))
    from(project(":games:gc-monopoly").layout.buildDirectory.file("libs/monopoly.jar"))
    from(project(":games:gc-uno").layout.buildDirectory.file("libs/uno.jar"))
    from(project(":games:gc-solitaire").layout.buildDirectory.file("libs/solitaire.jar"))
    from(project(":games:gc-sudoku").layout.buildDirectory.file("libs/sudoku.jar"))
    from(project(":games:gc-blackjack").layout.buildDirectory.file("libs/blackjack.jar"))
    from(project(":games:gc-roulette").layout.buildDirectory.file("libs/roulette.jar"))
    from(project(":resource-packs").layout.buildDirectory.dir("packs")) {
        include("gamecraft-resource-pack.zip", "gamecraft-bedrock.mcpack", "gamecraft-mappings.json")
    }
}

tasks.named("build") {
    dependsOn("assembleDistribution")
}

// Resolve the version-specific archive tasks only after Loom and ModDevGradle have created them.
// Using the task outputs instead of the whole libs directory prevents sources JARs and avoids Gradle
// treating unrelated directory-producing tasks as implicit inputs to the distribution copy.
gradle.projectsEvaluated {
    val fabricArtifactTasks = modTargets.map { mc ->
        val clientProject = project(":client-mods:fabric-$mc")
        clientProject.tasks.getByName(if (mc.startsWith("26.")) "jar" else "remapJar")
    }
    val neoforgeArtifactTasks = modTargets.map { mc ->
        val neoProject = project(":neoforge-mods:neoforge-$mc")
        neoProject.tasks.named("processResources").configure {
            dependsOn(":resource-packs:generateJavaPacks")
        }
        neoProject.tasks.getByName("jar")
    }
    val allModArtifactTasks = fabricArtifactTasks + neoforgeArtifactTasks

    tasks.named<Sync>("assembleClientMods") {
        dependsOn(allModArtifactTasks)
        allModArtifactTasks.forEach { from(it.outputs.files) }
    }
    tasks.named<Sync>("assembleDistribution") {
        dependsOn(allModArtifactTasks)
        allModArtifactTasks.forEach { from(it.outputs.files) }
    }
}
