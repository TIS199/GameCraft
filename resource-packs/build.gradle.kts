plugins {
    base
}

val packOutput = layout.buildDirectory.dir("packs")

val generatePacks = tasks.register<Exec>("generatePacks") {
    group = "distribution"
    description = "Compiles all 8 GameCraft games into unified Java and Bedrock/Geyser resource packs at once."
    workingDir = projectDir
    executable = providers.gradleProperty("pythonExecutable").orElse("python3").get()
    args("scripts/generate_java_packs.py")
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
    description = "Packages all 200 GameCraft item/card/piece textures and item_texture.json into one Geyser/Bedrock .mcpack."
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
