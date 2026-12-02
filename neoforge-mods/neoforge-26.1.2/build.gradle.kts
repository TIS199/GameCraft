plugins {
    id("net.neoforged.moddev")
}

base {
    archivesName.set("gamecraft-neoforge-26.1.2")
}

version = "${rootProject.version}+26.1.2"

val gamecraftBundledLibs = configurations.create("gamecraftBundledLibs")

neoForge {
    enable {
        version = "26.1.2.130"
        isDisableRecompilation = true
    }

    runs {
        configureEach {
            additionalRuntimeClasspathConfiguration.extendsFrom(gamecraftBundledLibs)
        }
        create("client") {
            client()
        }
        create("server") {
            server()
            programArgument("--nogui")
        }
    }

    mods {
        create("gamecraft") {
            sourceSet(sourceSets.main.get())
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(25)
}

tasks.named<ProcessResources>("processResources") {
    val expandProps = mapOf("version" to project.version.toString().replace('+', '-'))
    inputs.properties(expandProps)
    filesMatching("META-INF/neoforge.mods.toml") {
        expand(expandProps)
    }
}

dependencies {
    implementation(project(":gamecraft-api"))
    implementation(project(":mod-common"))
    implementation("org.yaml:snakeyaml:2.3")

    gamecraftBundledLibs(project(":gamecraft-api"))
    gamecraftBundledLibs(project(":mod-common"))
    gamecraftBundledLibs("org.yaml:snakeyaml:2.3")

    jarJar(project(":gamecraft-api"))
    jarJar(project(":mod-common"))
    jarJar("org.yaml:snakeyaml:2.3")
}
