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

val clientName = providers.gradleProperty("clientName").orElse("Dev").get()
val client2Name = providers.gradleProperty("client2Name").orElse("Player2").get()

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
            programArgument("--username")
            programArgument(clientName)
        }

        // Second local dev client (different nickname and separate game directory so it can run next to runClient).
        // Override the nickname with -Pclient2Name=YourNick if needed.
        register("client2") {
            gameDirectory = file("../../run2/")
            client()
            programArgument("--username")
            programArgument(client2Name)
        }

        register("server") {
            gameDirectory = file("../../run/")
            server()
            programArgument("nogui")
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
    // Make username changes invalidate ModDev's cached launch arguments.
    matching { it.name == "prepareClientRun" }.configureEach {
        inputs.property("clientName", clientName)
    }
    matching { it.name == "prepareClient2Run" }.configureEach {
        inputs.property("client2Name", client2Name)
    }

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
            // Hitboxes are edited in Blockbench (.bbmodel) with hb_/bh_/atk_ marker cubes.
            // At build time:
            //  1. extract hitbox definitions from blockbench/<species>.bbmodel into the runtime species JSON;
            //  2. remove the same marker cubes from the exported geo.json copy used by GeckoLib.
            val sourceRoot = layout.projectDirectory.dir("../../src/main/resources").asFile
            val outputRoot = layout.buildDirectory.dir("resources/main").get().asFile
            val blockbenchRoot = layout.projectDirectory.dir("../../blockbench").asFile
            val slurper = JsonSlurper()

            fun vec(value: Any?): MutableList<Double>? {
                val list = value as? List<*> ?: return null
                if (list.size < 3) return null
                return mutableListOf(
                    (list[0] as Number).toDouble(),
                    (list[1] as Number).toDouble(),
                    (list[2] as Number).toDouble()
                )
            }

            fun near(a: Double, b: Double, eps: Double = 0.02): Boolean = kotlin.math.abs(a - b) <= eps

            fun extractHitboxes(bbFile: File, species: Map<*, *>, oldHitboxes: List<*>): MutableList<MutableMap<String, Any?>> {
                val result = mutableListOf<MutableMap<String, Any?>>()
                val root = slurper.parse(bbFile) as? Map<*, *> ?: return result
                val elementsByUuid = HashMap<String, Map<*, *>>()
                val names = HashMap<String, String>()
                (root["elements"] as? List<*>)?.forEach { item ->
                    val element = item as? Map<*, *> ?: return@forEach
                    val uuid = element["uuid"] as? String ?: return@forEach
                    elementsByUuid[uuid] = element
                    (element["name"] as? String)?.let { names[uuid] = it }
                }
                (root["groups"] as? List<*>)?.forEach { item ->
                    val group = item as? Map<*, *> ?: return@forEach
                    val uuid = group["uuid"] as? String ?: return@forEach
                    (group["name"] as? String)?.let { names[uuid] = it }
                }

                val oldById = HashMap<String, Map<*, *>>()
                oldHitboxes.forEach { item ->
                    val map = item as? Map<*, *> ?: return@forEach
                    val id = map["id"] as? String ?: return@forEach
                    oldById[id] = map
                }

                fun processElement(element: Map<*, *>, path: List<String>) {
                    val name = element["name"] as? String ?: return
                    val kind: String
                    val id: String
                    when {
                        name.startsWith("atk_", ignoreCase = true) -> {
                            kind = "ATTACK"
                            id = name.substring(4)
                        }
                        name.startsWith("hb_", ignoreCase = true) -> {
                            kind = "HURT"
                            id = name.substring(3)
                        }
                        name.startsWith("bh_", ignoreCase = true) -> {
                            kind = "HURT"
                            id = name.substring(3)
                        }
                        else -> return
                    }
                    val from = vec(element["from"]) ?: return
                    val to = vec(element["to"]) ?: return
                    val rotation = vec(element["rotation"]) ?: mutableListOf(0.0, 0.0, 0.0)
                    val pivot = vec(element["origin"])

                    val origin = mutableListOf(
                        minOf(from[0], to[0]), minOf(from[1], to[1]), minOf(from[2], to[2])
                    )
                    val size = mutableListOf(
                        kotlin.math.abs(to[0] - from[0]),
                        kotlin.math.abs(to[1] - from[1]),
                        kotlin.math.abs(to[2] - from[2])
                    )
                    val pathBone = path.lastOrNull() ?: "root"
                    val old = oldById[id] ?: emptyMap<Any?, Any?>()

                    val hitbox = LinkedHashMap<String, Any?>()
                    hitbox["id"] = id
                    hitbox["bone"] = pathBone
                    hitbox["origin"] = origin
                    hitbox["size"] = size
                    hitbox["rotation"] = rotation
                    if (rotation.any { kotlin.math.abs(it) > 1.0e-6 } && pivot != null) {
                        hitbox["pivot"] = pivot
                    }
                    hitbox["kind"] = kind
                    if (kind == "ATTACK") {
                        hitbox["damage"] = (old["damage"] as? Number)?.toDouble() ?: 8.0
                        val attackAnim = (species["attack_animation"] as? String)
                            ?: (old["attack_animation"] as? String)
                        if (attackAnim != null) {
                            hitbox["attack_animation"] = attackAnim
                        }
                        hitbox["active_from"] = (old["active_from"] as? Number)?.toDouble() ?: 0.15
                        hitbox["active_to"] = (old["active_to"] as? Number)?.toDouble() ?: 0.45
                    }
                    result.add(hitbox)
                }

                fun walk(items: List<*>, path: List<String>) {
                    for (item in items) {
                        when (item) {
                            is String -> elementsByUuid[item]?.let { processElement(it, path) }
                            is Map<*, *> -> {
                                val uuid = item["uuid"] as? String
                                val groupName = uuid?.let { names[it] } ?: item["name"] as? String
                                val children = item["children"] as? List<*>
                                if (children != null) {
                                    walk(children, if (groupName.isNullOrEmpty()) path else path + groupName)
                                } else if (uuid != null) {
                                    elementsByUuid[uuid]?.let { processElement(it, path) }
                                }
                            }
                        }
                    }
                }

                val outliner = root["outliner"] as? List<*>
                if (outliner != null) {
                    walk(outliner, emptyList())
                }
                return result
            }

            val speciesDir = File(sourceRoot, "data/sonariaworld/creatures")
            val speciesFiles = speciesDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: emptyArray()
            for (speciesFile in speciesFiles) {
                val speciesSource = slurper.parse(speciesFile) as? Map<*, *> ?: continue
                val speciesId = speciesSource["id"] as? String ?: speciesFile.nameWithoutExtension
                val modelPath = speciesSource["model"] as? String ?: continue
                val modelFile = File(outputRoot, modelPath)
                if (!modelFile.exists()) continue

                val oldHitboxes = speciesSource["hitboxes"] as? List<*> ?: emptyList<Any?>()
                val bbFile = File(blockbenchRoot, "$speciesId.bbmodel")
                val effectiveSpecies = LinkedHashMap<String, Any?>()
                speciesSource.forEach { (key, value) -> if (key != null) effectiveSpecies[key.toString()] = value }
                val effectiveHitboxes: List<*>
                if (bbFile.exists()) {
                    val extracted = extractHitboxes(bbFile, speciesSource, oldHitboxes)
                    effectiveHitboxes = extracted
                    effectiveSpecies["hitboxes"] = extracted
                    val speciesOutput = File(outputRoot, "data/sonariaworld/creatures/${speciesFile.name}")
                    speciesOutput.parentFile.mkdirs()
                    speciesOutput.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(effectiveSpecies)), Charsets.UTF_8)
                } else {
                    effectiveHitboxes = oldHitboxes
                }

                val model = slurper.parse(modelFile) as? MutableMap<*, *> ?: continue
                val geometries = model["minecraft:geometry"] as? List<*> ?: continue
                val geometry = geometries.firstOrNull() as? MutableMap<*, *> ?: continue
                val bones = geometry["bones"] as? List<*> ?: continue

                var removed = 0
                for (hitboxAny in effectiveHitboxes) {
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

    // Launches both local dev clients (runClient + runClient2) concurrently via ModDev's launch scripts.
    register("runBothClients") {
        group = "minecraft"
        description = "Launches both dev clients (client + client2) at the same time."
        dependsOn("createClientLaunchScript", "createClient2LaunchScript")
        doLast {
            val modDevDir = layout.buildDirectory.dir("moddev").get().asFile
            val isWindows = org.gradle.internal.os.OperatingSystem.current().isWindows
            val processes = listOf("runClient", "runClient2").map { baseName ->
                val script = File(modDevDir, if (isWindows) "$baseName.cmd" else "$baseName.sh")
                if (!script.isFile) {
                    throw GradleException("ModDev launch script not found: ${script.absolutePath}")
                }
                val command = if (isWindows) {
                    listOf("cmd.exe", "/c", script.absolutePath)
                } else {
                    listOf("sh", script.absolutePath)
                }
                // Never inherit Gradle/IDE stdio handles: two game clients flood the pipe and deadlock on
                // System.out if the IDE/Gradle tooling API does not drain it. Game logs still go to run/logs.
                val consoleLog = File(modDevDir, "${baseName.lowercase()}-console.log")
                val process = ProcessBuilder(command)
                    .directory(modDevDir)
                    .redirectErrorStream(true)
                    .redirectOutput(consoleLog)
                    .start()
                logger.lifecycle("Launched $baseName (console output: ${consoleLog.absolutePath})")
                process
            }
            processes.forEach { it.waitFor() }
        }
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
