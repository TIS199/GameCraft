plugins {
    id("net.neoforged.moddev")
}

base {
    archivesName.set("gamecraft-neoforge-1.21.11")
}

version = "3.2467+1.21.11"

neoForge {
    enable {
        version = "21.11.48"
        isDisableRecompilation = true
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(21)
}

dependencies {
    implementation(project(":gamecraft-api"))
    implementation(project(":mod-common"))
    implementation("org.yaml:snakeyaml:2.3")
    jarJar(project(":gamecraft-api"))
    jarJar(project(":mod-common"))
    jarJar("org.yaml:snakeyaml:2.3")
}
