plugins {
    java
}

description = "Velocity companion for GameCraft cross-server rooms, invites, and network status."

dependencies {
    compileOnly("com.velocitypowered:velocity-api:3.4.0")
    annotationProcessor("com.velocitypowered:velocity-api:3.4.0")

    testImplementation("com.velocitypowered:velocity-api:3.4.0")
    testImplementation(platform("org.junit:junit-bom:5.12.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    // Velocity 4.x targets Java 21+ (4.3.1 classfiles are Java 25 compatible on our JDK 25 toolchain)
    options.release.set(21)
}

tasks.test {
    useJUnitPlatform()
}

tasks.jar {
    archiveFileName.set("gc-velocity.jar")
}
