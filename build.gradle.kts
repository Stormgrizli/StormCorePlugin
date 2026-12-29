plugins {
    id("java-library")
    id("xyz.jpenilla.run-paper") version "3.0.2"
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.3.build.+")
    // Provided by the Oculus plugin at runtime, see docs/NPC_API.md
    if (gradle.parent != null) {
        // Inside the Oculus project: straight from its sources.
        compileOnly("derti:Oculus") { targetConfiguration = "oculusApi" }
    } else {
        compileOnly(files("libs/oculus-api-1.jar"))
    }
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

tasks {
    runServer {
        // Configure the Minecraft version for our task.
        // This is the only required configuration besides applying the plugin.
        // Your plugin's jar (or shadowJar if present) will be used automatically.
        minecraftVersion("26.3")
        jvmArgs("-Xms2G", "-Xmx2G", "-Dcom.mojang.eula.agree=true")
    }

    processResources {
        val props = mapOf("version" to version.toString(), "description" to (project.description ?: ""))
        // Declare the values as inputs, otherwise Gradle keeps serving a stale plugin.yml after a version bump.
        inputs.properties(props)
        filesMatching("plugin.yml") {
            expand(props)
        }
    }
}
