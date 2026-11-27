plugins {
    id("net.neoforged.moddev")
}

base {
    archivesName.set("gamecraft-neoforge-26.3")
}

version = "3.2467+26.3"

neoForge {
    enable {
        version = "26.3.0.118"
        isDisableRecompilation = true
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(25)
}

dependencies {
    implementation(project(":gamecraft-api"))
    implementation(project(":mod-common"))
    implementation("org.yaml:snakeyaml:2.3")
    jarJar(project(":gamecraft-api"))
    jarJar(project(":mod-common"))
    jarJar("org.yaml:snakeyaml:2.3")
}
