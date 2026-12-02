plugins {
    java
    id("com.gradleup.shadow")
}

description = "Paper/Folia server-side GameCraft core."

dependencies {
    implementation(project(":gamecraft-api"))
    implementation(project(":mod-common"))
    compileOnly("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    compileOnly("me.clip:placeholderapi:2.11.6")
    compileOnly("org.geysermc.geyser:api:2.11.2-SNAPSHOT")
    compileOnly("org.geysermc.floodgate:api:2.2.4-SNAPSHOT")

    implementation("org.bstats:bstats-bukkit:3.2.1")
    implementation("com.google.code.gson:gson:2.13.1")
    implementation("org.xerial:sqlite-jdbc:3.50.3.0")
    implementation("org.mariadb.jdbc:mariadb-java-client:3.5.11")

    testCompileOnly("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    testRuntimeOnly("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    testCompileOnly("org.geysermc.geyser:api:2.11.2-SNAPSHOT")
    testCompileOnly("org.geysermc.floodgate:api:2.2.4-SNAPSHOT")
    testImplementation(platform("org.junit:junit-bom:5.12.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

tasks.named<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar>("shadowJar") {
    archiveFileName.set("GameCraft.jar")
    configurations = project.configurations.runtimeClasspath.map { setOf(it) }
    dependencies {
        exclude { dependency -> dependency.moduleGroup != "org.bstats" }
    }
    // The server plugin loads the platform-neutral API and shared common engine from its own classloader;
    // retain those project classes while filtering all non-bStats external libraries.
    from(project(":gamecraft-api").layout.buildDirectory.dir("classes/java/main"))
    from(project(":mod-common").layout.buildDirectory.dir("classes/java/main"))
    dependsOn(":gamecraft-api:classes", ":mod-common:classes")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
    // bStats documents relocation for shaded integrations so another plugin's bStats
    // classes cannot collide with this plugin's copy.
    relocate("org.bstats", "io.github.tis199.gamecraft.internal.bstats")
}

// Keep the existing :paper-core:jar entry point useful while the shaded artifact is
// produced by Shadow's dedicated task.
tasks.named<Jar>("jar") {
    dependsOn("shadowJar")
}

tasks.processResources {
    inputs.property("version", project.version)
    dependsOn(":resource-packs:buildPacks")
    from(project(":resource-packs").tasks.named<Zip>("javaPack").flatMap { it.archiveFile }) {
        into("packs")
    }
    filesMatching("paper-plugin.yml") {
        expand("version" to project.version)
    }
}
