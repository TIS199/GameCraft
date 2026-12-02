plugins {
    `java-library`
}

description = "Chess game module for GameCraft."

dependencies {
    compileOnly(project(":gamecraft-api"))
    implementation(project(":games:game-engine-common"))
    implementation("com.github.bhlangonijr:chesslib:1.3.7")

    testImplementation(project(":gamecraft-api"))
    testImplementation(platform("org.junit:junit-bom:5.12.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

tasks.jar {
    archiveFileName.set("chess.jar")
    dependsOn(":games:game-engine-common:jar")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) })
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
}
