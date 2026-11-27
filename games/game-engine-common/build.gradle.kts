plugins {
    `java-library`
}

description = "Platform-neutral common framework for GameCraft game modules."

dependencies {
    compileOnly(project(":gamecraft-api"))
}

tasks.jar {
    archiveBaseName.set("game-engine-common")
}
