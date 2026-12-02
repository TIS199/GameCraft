plugins {
    `java-library`
}

description = "Platform-neutral API for GameCraft game modules and integrations."

tasks.jar {
    archiveBaseName.set("gamecraft-api")
    manifest {
        attributes(
            "FMLModType" to "GAMELIBRARY",
            "Automatic-Module-Name" to "io.github.tis199.gamecraft.api"
        )
    }
}
