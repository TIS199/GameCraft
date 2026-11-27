plugins {
    java
    id("com.gradleup.shadow")
}

description = "BungeeCord companion for GameCraft cross-server rooms, invites, and network status."

dependencies {
    compileOnly("net.md-5:bungeecord-api:26.1-R0.1-SNAPSHOT")
    implementation("com.google.code.gson:gson:2.13.1")

    testImplementation("net.md-5:bungeecord-api:26.1-R0.1-SNAPSHOT")
    testImplementation(platform("org.junit:junit-bom:5.12.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("bungee.yml") {
        expand("version" to project.version)
    }
}

tasks.named<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar>("shadowJar") {
    archiveFileName.set("gc-bungeecord.jar")
    relocate("com.google.gson", "io.github.tis199.gamecraft.bungee.internal.gson")
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
}

tasks.named<Jar>("jar") {
    dependsOn("shadowJar")
}
