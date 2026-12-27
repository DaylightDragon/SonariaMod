plugins {
    id("net.neoforged.moddev") version "2.0.148"
}

fun prop(name: String): String = project.findProperty(name)?.toString()
    ?: error("Missing Gradle property: $name")

val modId = prop("mod_id")
val modName = prop("mod_name")
val modVersion = prop("mod_version")
val modGroup = prop("mod_group")
val minecraftVersion = prop("minecraft_version")
val neoVersion = prop("neo_version")
val geckolibVersion = prop("geckolib_version")

group = modGroup
version = "$modVersion+$minecraftVersion"

base {
    archivesName = "$modId-neoforge"
}

val requiredJava = JavaVersion.VERSION_25

repositories {
    exclusiveContent {
        forRepository {
            maven {
                name = "GeckoLib"
                url = uri("https://dl.cloudsmith.io/public/geckolib3/geckolib/maven/")
            }
        }
        filter {
            includeGroup("com.geckolib")
        }
    }
    mavenCentral()
}

dependencies {
    implementation("com.geckolib:geckolib-neoforge-$minecraftVersion:$geckolibVersion")
    interfaceInjectionData("com.geckolib:geckolib-neoforge-$minecraftVersion:$geckolibVersion")
}

neoForge {
    version = neoVersion

    mods {
        register(modId) {
            sourceSet(sourceSets.main.get())
        }
    }

    runs {
        register("client") {
            gameDirectory = file("run/")
            client()
        }
        register("server") {
            gameDirectory = file("run/")
            server()
        }
    }
}

java {
    withSourcesJar()
    targetCompatibility = requiredJava
    sourceCompatibility = requiredJava

    toolchain {
        vendor = JvmVendorSpec.ADOPTIUM
        languageVersion = JavaLanguageVersion.of(requiredJava.majorVersion)
    }
}

tasks {
    processResources {
        val props = mapOf(
            "id" to modId,
            "name" to modName,
            "version" to modVersion,
            "minecraft" to "[26.4,27)",
            "iconEntries" to """
                bannerFile = "assets/sonariaworld/icon.png"
                iconFile = "assets/sonariaworld/icon.png"
            """.trimIndent()
        )
        inputs.properties(props)

        filesMatching("META-INF/neoforge.mods.toml") {
            expand(props)
        }
        filesMatching("*.mixins.json") {
            expand("java" to "JAVA_${requiredJava.majorVersion}")
        }
        exclude("fabric.mod.json", "*.ct", "*.classtweaker", "*.bbmodel")
    }

    withType<Jar> {
        from("LICENSE") {
            rename { "$it-$modId" }
        }
    }
}
