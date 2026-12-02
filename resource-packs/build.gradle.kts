plugins {
    base
}

val packOutput = layout.buildDirectory.dir("packs")

val isWindows = System.getProperty("os.name").lowercase().contains("win")
val defaultPython = if (isWindows) "python" else "python3"

val generatePacks = tasks.register("generatePacks") {
    group = "distribution"
    description = "Compiles all 9 GameCraft games, custom emoji icon font, and flags into unified Java and Bedrock/Geyser resource packs."
    inputs.dir(layout.projectDirectory.dir("scripts"))
    inputs.dir(layout.projectDirectory.dir("src/main/reference-assets"))
    inputs.dir(layout.projectDirectory.dir("src/main/licenses"))
    outputs.dir(layout.projectDirectory.dir("src/main/packs/java-modern"))
    outputs.dir(layout.projectDirectory.dir("src/main/packs/bedrock-compiled"))
    outputs.dir(layout.projectDirectory.dir("src/main/packs/geyser-mappings"))
    val pyExe = providers.gradleProperty("pythonExecutable").orElse(defaultPython)
    val rpDir = projectDir
    val repoRoot = rootProject.projectDir
    doLast {
        val pyAvailable = runCatching {
            val proc = ProcessBuilder(pyExe.get(), "-c", "import PIL")
                .directory(rpDir)
                .redirectErrorStream(true)
                .start()
            proc.waitFor() == 0
        }.getOrDefault(false)

        if (pyAvailable) {
            val proc = ProcessBuilder(pyExe.get(), "scripts/generate_java_packs.py")
                .directory(rpDir)
                .inheritIO()
                .start()
            val code = proc.waitFor()
            if (code != 0) throw GradleException("generate_java_packs.py failed with exit code $code")
        } else {
            val javaBin = File(System.getProperty("java.home"), if (isWindows) "bin/java.exe" else "bin/java").absolutePath
            val proc = ProcessBuilder(javaBin, "resource-packs/scripts/SyncNewAssets.java")
                .directory(repoRoot)
                .inheritIO()
                .start()
            val code = proc.waitFor()
            if (code != 0) throw GradleException("SyncNewAssets.java failed with exit code $code")
        }
    }
}

// Alias kept for backwards script compatibility
tasks.register("generateJavaPacks") {
    group = "distribution"
    dependsOn(generatePacks)
}

val javaPack = tasks.register<Zip>("javaPack") {
    group = "distribution"
    description = "Packages all GameCraft 3D models, textures, and item definitions into one unified Java pack."
    from(layout.projectDirectory.dir("src/main/packs/java-modern"))
    archiveFileName.set("gamecraft-resource-pack.zip")
    destinationDirectory.set(packOutput)
    dependsOn(generatePacks)
}

val bedrockPack = tasks.register<Zip>("bedrockPack") {
    group = "distribution"
    description = "Packages all 217 GameCraft item/card/piece textures and item_texture.json into one Geyser/Bedrock .mcpack."
    from(layout.projectDirectory.dir("src/main/packs/bedrock-compiled"))
    archiveFileName.set("gamecraft-bedrock.mcpack")
    destinationDirectory.set(packOutput)
    dependsOn(generatePacks)
}

val copyGeyserMappings = tasks.register<Copy>("copyGeyserMappings") {
    group = "distribution"
    description = "Copies standalone Geyser custom_mappings JSON into build/packs."
    from(layout.projectDirectory.file("src/main/packs/geyser-mappings/gamecraft-mappings.json"))
    into(packOutput)
    dependsOn(generatePacks)
}

val buildPacks = tasks.register("buildPacks") {
    group = "distribution"
    description = "Compiles the unified Java resource pack, Geyser/Bedrock .mcpack, and Geyser mappings."
    dependsOn(javaPack, bedrockPack, copyGeyserMappings)
}

tasks.assemble {
    dependsOn(buildPacks)
}
