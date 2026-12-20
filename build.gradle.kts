import groovy.json.JsonSlurper

plugins {
    java
}

group = "pl.majkel.spidercore"
version = "1.0.0-beta.1"
val paperApi = "io.papermc.paper:paper-api:1.21.6-R0.1-SNAPSHOT"
val sqliteJdbc = "org.xerial:sqlite-jdbc:3.50.3.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/") {
        name = "PaperMC"
    }
}

dependencies {
    compileOnly(paperApi)
    implementation(sqliteJdbc)

    testImplementation(paperApi)
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.yaml:snakeyaml:2.4")
    testImplementation("org.mockito:mockito-core:5.18.0")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(21)
    options.encoding = "UTF-8"
}

tasks.processResources {
    val pluginVersion = project.version.toString()
    inputs.property("pluginVersion", pluginVersion)
    inputs.property("sqliteJdbc", sqliteJdbc)
    filteringCharset = "UTF-8"
    filesMatching("plugin.yml") {
        expand("version" to pluginVersion, "sqliteJdbc" to sqliteJdbc)
    }
}

val distributionVersion = project.version.toString().substringBefore("-beta.")

tasks.jar {
    archiveVersion.set(distributionVersion)
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

val resourcePack by tasks.registering(Zip::class) {
    group = "distribution"
    description = "Sprawdza zasoby Minecrafta i tworzy ZIP dla klienta."
    val root = layout.projectDirectory.dir("resource-pack")
    val resources = root.asFileTree.matching {
        include("pack.mcmeta", "pack.png", "assets/**/*.json", "assets/**/*.png",
                "assets/**/*.mcmeta", "assets/**/*.ogg", "assets/**/*.ttf", "assets/**/*.otf")
        exclude("**/.*", "**/.*/**", "**/*~*", "**/*.bak.*", "**/*.tmp.*", "**/backup/**")
    }
    from(resources)
    inputs.file(root.file("pack.mcmeta"))
    doFirst {
        val files = resources.files.associateBy { it.relativeTo(root.asFile).invariantSeparatorsPath }
        fun requireAsset(path: String, origin: String): File =
            files[path] ?: throw GradleException("Brak zasobu $path (odwołanie w $origin)")

        fun json(path: String): Map<*, *> {
            val file = requireAsset(path, "Resource Pack")
            return try {
                JsonSlurper().parseText(file.readText()) as Map<*, *>
            } catch (error: Exception) {
                throw GradleException("Niepoprawny JSON w $path: ${error.message}", error)
            }
        }

        val format = (json("pack.mcmeta")["pack"] as? Map<*, *>)?.get("pack_format")
        check(format == 63) { "pack.mcmeta wymaga pack_format 63" }
        val item = "assets/spidercore/items/web_shooter.json"
        val model = json(item)["model"] as? Map<*, *>
        check(model?.get("type") == "minecraft:model" && model["model"] == "spidercore:item/web_shooter") {
            "$item musi wskazywać na spidercore:item/web_shooter"
        }
        requireAsset("assets/spidercore/models/item/web_shooter.json", item)
        for (path in files.keys) {
            if (path == item || path == "pack.mcmeta" || !(path.endsWith(".json") || path.endsWith(".mcmeta"))) continue
            val data = json(path)
            if (!path.startsWith("assets/spidercore/models/")) continue
            val textures = (data["textures"] ?: emptyMap<String, String>()) as? Map<*, *>
                ?: error("Niepoprawna sekcja textures w $path")
            fun validateTexture(value: Any?) {
                var ref = value as? String ?: error("Niepoprawny identyfikator tekstury w $path")
                val visited = mutableSetOf<String>()
                while (ref.startsWith("#")) {
                    check(visited.add(ref)) { "Zapętlone odwołanie $ref w $path" }
                    val key = ref.drop(1)
                    if (key !in textures && data["parent"] != null) return
                    ref = textures[key] as? String ?: error("Brak tekstury $ref w $path")
                }
                check(ref.matches(Regex("([a-z0-9_.-]+:)?[a-z0-9_./-]+")) && !ref.endsWith(".png")) {
                    "Nieprawidłowa ścieżka '$ref' w $path. Użyj np. spidercore:item/web_shooter"
                }
                if (ref.startsWith("spidercore:")) {
                    requireAsset("assets/spidercore/textures/${ref.substringAfter(':')}.png", path)
                }
            }
            textures.values.forEach(::validateTexture)
            val elements = (data["elements"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
            for (element in elements) {
                val sides = element["faces"] as? Map<*, *> ?: continue
                for (face in sides.values) {
                    val ref = (face as? Map<*, *>)?.get("texture") as? String ?: continue
                    validateTexture(ref)
                }
            }
        }
    }
    archiveFileName.set("SpiderCore-resource-pack-${distributionVersion}.zip")
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

tasks.assemble {
    dependsOn(resourcePack)
}

tasks.test {
    val pluginJar = tasks.jar.flatMap { it.archiveFile }
    inputs.file(pluginJar).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("spidercore.jar", pluginJar.get().asFile.absolutePath)
    systemProperty("spidercore.version", project.version.toString())
    val packZip = resourcePack.flatMap { it.archiveFile }
    inputs.file(packZip).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("spidercore.resourcePack", packZip.get().asFile.absolutePath)
    useJUnitPlatform()
}
