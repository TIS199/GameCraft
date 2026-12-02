plugins {
    java
}

description = "Geyser extension for GameCraft Bedrock resource-pack auto-loading and 217 custom item mappings."

dependencies {
    compileOnly("org.geysermc.geyser:api:2.11.2-SNAPSHOT")

    testImplementation("org.geysermc.geyser:api:2.11.2-SNAPSHOT")
    testImplementation(platform("org.junit:junit-bom:5.12.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

tasks.processResources {
    inputs.property("version", project.version)
    dependsOn(":resource-packs:buildPacks")
    from(project(":resource-packs").tasks.named<Zip>("bedrockPack").flatMap { it.archiveFile }) {
        into("packs")
    }
    filesMatching("extension.yml") {
        expand("version" to project.version)
    }
}

tasks.jar {
    archiveFileName.set("gc-geyser-addon.jar")
}
