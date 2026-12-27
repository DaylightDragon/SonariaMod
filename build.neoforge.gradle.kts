import dev.kikugie.stonecutter.controller.task.StonecutterTaskMutexService
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.io.File

plugins {
    id("net.neoforged.moddev") version "2.0.148"
}

version = "${sc.properties["mod.version"]}+${sc.current.version}"
base.archivesName = "${sc.properties["mod.id"]}-neoforge"

val requiredJava = when {
    sc.current.parsed >= "26.1" -> JavaVersion.VERSION_25
    sc.current.parsed >= "1.20.5" -> JavaVersion.VERSION_21
    sc.current.parsed >= "1.18" -> JavaVersion.VERSION_17
    sc.current.parsed >= "1.17" -> JavaVersion.VERSION_16
    else -> JavaVersion.VERSION_1_8
}

repositories {
    /**
     * Restricts dependency search of the given [groups] to the [maven URL][url],
     * improving the setup speed.
     */
    fun strictMaven(url: String, alias: String, vararg groups: String) = exclusiveContent {
        forRepository { maven(url) { name = alias } }
        filter { groups.forEach(::includeGroup) }
    }
    strictMaven("https://www.cursemaven.com", "CurseForge", "curse.maven")
    strictMaven("https://api.modrinth.com/maven", "Modrinth", "maven.modrinth")
    exclusiveContent {
        forRepository {
            maven {
                name = "GeckoLib"
                url = uri("https://dl.cloudsmith.io/public/geckolib3/geckolib/maven/")
            }
        }
        filter { includeGroup("com.geckolib") }
    }
}

dependencies {
    val geckolib = sc.properties["deps.geckolib"]
    implementation("com.geckolib:geckolib-neoforge-${sc.current.version}:$geckolib")
    interfaceInjectionData("com.geckolib:geckolib-neoforge-${sc.current.version}:$geckolib")
}

neoForge {
    version = sc.properties["deps.neo_loader"]

    mods {
        register("sonariaworld") {
            sourceSet(sourceSets.main.get())
        }
    }

    runs {
        register("client") {
            gameDirectory = file("../../run/")
            client()
        }

        register("server") {
            gameDirectory = file("../../run/")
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
        fun MutableMap<String, String>.register(key: String, value: String) {
            inputs.property(key, value)
            set(key, value)
        }

        val props = buildMap {
            register("id", sc.properties["mod.id"])
            register("name", sc.properties["mod.name"])
            register("version", sc.properties["mod.version"])

//            register("minecraft", sc.properties["mod.mc_compat"])
            val mcCompat = sc.properties.getOrNull("mod.mc_compat") ?: when {
                sc.current.parsed >= "26.1.2" -> "[26.1,27)"
                sc.current.parsed >= "1.21.11" -> "[1.21.11,26.1.2)"
                sc.current.parsed >= "1.21.9" -> "[1.21.9,1.21.11)"
                sc.current.parsed >= "1.21.6" -> "[1.21.6,1.21.9)"
                else -> "[1.21,1.21.6)"
            }
            register("minecraft", mcCompat)

            val iconEntries = if (sc.current.parsed >= "26.2") {
                """
    bannerFile = "assets/sonariaworld/icon.png"
    iconFile = "assets/sonariaworld/icon.png"
    """.trimIndent()
            } else {
                """
    logoFile = "assets/sonariaworld/icon.png"
    """.trimIndent()
            }
            register("iconEntries", iconEntries)
        }

        filesMatching("META-INF/neoforge.mods.toml") { expand(props) }

        val mixinJava = "JAVA_${requiredJava.majorVersion}"
        filesMatching("*.mixins.json") { expand("java" to mixinJava) }

        exclude("fabric.mod.json", "*.ct", "*.classtweaker")

        doLast {
            // Remove hitbox marker cubes (hb_/bh_/atk_) from exported geo models before the game sees them.
            // Hitbox definitions themselves live in data/sonariaworld/creatures/<species>.json.
            val sourceRoot = layout.projectDirectory.dir("../../src/main/resources").asFile
            val outputRoot = layout.buildDirectory.dir("resources/main").get().asFile
            val slurper = JsonSlurper()

            fun vec(value: Any?): DoubleArray? {
                val list = value as? List<*> ?: return null
                if (list.size < 3) return null
                return doubleArrayOf(
                    (list[0] as Number).toDouble(),
                    (list[1] as Number).toDouble(),
                    (list[2] as Number).toDouble()
                )
            }

            fun near(a: Double, b: Double, eps: Double = 0.02): Boolean = kotlin.math.abs(a - b) <= eps

            val speciesDir = File(sourceRoot, "data/sonariaworld/creatures")
            val speciesFiles = speciesDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray()
            for (speciesFile in speciesFiles) {
                val species = slurper.parse(speciesFile) as? MutableMap<*, *> ?: continue
                val modelPath = species["model"] as? String ?: continue
                val modelFile = File(outputRoot, modelPath)
                if (!modelFile.exists()) continue

                val model = slurper.parse(modelFile) as? MutableMap<*, *> ?: continue
                val geometries = model["minecraft:geometry"] as? List<*> ?: continue
                val geometry = geometries.firstOrNull() as? MutableMap<*, *> ?: continue
                val bones = geometry["bones"] as? List<*> ?: continue
                val hitboxes = species["hitboxes"] as? List<*> ?: continue

                var removed = 0
                for (hitboxAny in hitboxes) {
                    val hitbox = hitboxAny as? Map<*, *> ?: continue
                    val boneName = hitbox["bone"] as? String ?: continue
                    val origin = vec(hitbox["origin"]) ?: continue
                    val size = vec(hitbox["size"]) ?: continue
                    val boneMap = bones
                        .mapNotNull { it as? MutableMap<*, *> }
                        .firstOrNull { it["name"] == boneName } ?: continue
                    val cubes = boneMap["cubes"] as? MutableList<*> ?: continue

                    val expectedGeoOrigin = doubleArrayOf(-(origin[0] + size[0]), origin[1], origin[2])
                    val iterator = cubes.iterator()
                    while (iterator.hasNext()) {
                        val cube = iterator.next() as? Map<*, *> ?: continue
                        val cubeOrigin = vec(cube["origin"]) ?: continue
                        val cubeSize = vec(cube["size"]) ?: continue
                        if (near(cubeSize[0], size[0]) && near(cubeSize[1], size[1]) && near(cubeSize[2], size[2])
                            && near(cubeOrigin[0], expectedGeoOrigin[0])
                            && near(cubeOrigin[1], expectedGeoOrigin[1])
                            && near(cubeOrigin[2], expectedGeoOrigin[2])
                        ) {
                            iterator.remove()
                            removed++
                            break
                        }
                    }
                }
                if (removed > 0) {
                    modelFile.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(model)), Charsets.UTF_8)
                }
            }
        }
    }

    named("createMinecraftArtifacts") {
        dependsOn("stonecutterGenerate")
        usesService(StonecutterTaskMutexService.create(gradle, name))
    }

    // Includes the license file in the built mod
    withType<Jar> {
        val name = sc.properties["mod.id"]
        inputs.property("mod_id", name)
        from("../../LICENSE") { rename { "$it-$name" } }
    }

    register<Copy>("buildAndCollect") {
        group = "build"
        description = "Builds mod jars and copies results to `build/libs/{mod version}/`"

        inputs.property("version", sc.properties["mod.version"])
        from(jar.flatMap { it.archiveFile }, named<Jar>("sourcesJar").flatMap { it.archiveFile })
        into(rootProject.layout.buildDirectory.file("libs/${sc.properties["mod.version"]}"))
    }
}
