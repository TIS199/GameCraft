plugins {
    `java-library`
}

description = "Platform-neutral GameCraft server core shared between Fabric and NeoForge mods."

dependencies {
    api(project(":gamecraft-api"))
    api("com.google.code.gson:gson:2.13.1")
    api("org.yaml:snakeyaml:2.3")

    testImplementation(platform("org.junit:junit-bom:5.12.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

tasks.jar {
    archiveBaseName.set("gamecraft-mod-common")
    manifest {
        attributes(
            "FMLModType" to "GAMELIBRARY",
            "Automatic-Module-Name" to "io.github.tis199.gamecraft.mod"
        )
    }
}
