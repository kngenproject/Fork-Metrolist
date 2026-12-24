@file:Suppress("UnstableApiUsage")

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.testing.Test
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaToolchainService
import org.gradle.process.CommandLineArgumentProvider
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.File
import java.net.URI
import java.util.Base64
import java.util.Locale
import java.util.Properties
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.ksp)
}

compose {
    dependencyCompatibility {
        exclude("io.coil-kt.coil3")
    }
}

composeCompiler {
    includeTraceMarkers.set(false)
}

abstract class GenerateRoomMigrationTestSchemas : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val schemaDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val output = outputDirectory.file("com/metrolist/shared/db/HistoricalRoomSchemas.kt").get().asFile
        output.parentFile.mkdirs()
        output.writeText(
            buildString {
                appendLine("package com.metrolist.shared.db")
                appendLine("import kotlin.io.encoding.Base64")
                appendLine("internal fun historicalRoomSchema(version: Int): String = when (version) {")
                schemaDirectory
                    .get()
                    .asFile
                    .listFiles()
                    .orEmpty()
                    .filter { it.extension == "json" }
                    .sortedBy { it.nameWithoutExtension.toInt() }
                    .forEach { schema ->
                        val encoded = Base64.getEncoder().encodeToString(schema.readLines().joinToString("") { it.trim() }.toByteArray())
                        appendLine("${schema.nameWithoutExtension} -> Base64.decode(\"$encoded\").decodeToString()")
                    }
                appendLine("else -> error(\"No exported Room schema for version \" + version)")
                appendLine("}")
            },
        )
    }
}

val generateRoomMigrationTestSchemas =
    tasks.register<GenerateRoomMigrationTestSchemas>("generateRoomMigrationTestSchemas") {
        schemaDirectory.set(layout.projectDirectory.dir("schemas/com.metrolist.shared.db.MusicDatabase"))
        outputDirectory.set(layout.buildDirectory.dir("generated/source/roomMigrationTest/kotlin"))
    }

tasks.matching { it.name == "lintAnalyzeAndroidHostTest" || it.name == "generateAndroidHostTestLintModel" }.configureEach {
    dependsOn(generateRoomMigrationTestSchemas)
}

val appVersion = providers.gradleProperty("appVersion").get()
val innerTubeXVersion = providers.gradleProperty("innerTubeXVersion").get()
val bundledLanguageXmlFactory =
    XMLInputFactory.newInstance().apply {
        setProperty(XMLInputFactory.SUPPORT_DTD, false)
        setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
    }

fun catalogHasEntries(catalog: File): Boolean =
    catalog.inputStream().buffered().use { stream ->
        val reader = bundledLanguageXmlFactory.createXMLStreamReader(stream)
        try {
            while (reader.hasNext()) {
                if (reader.next() == XMLStreamConstants.START_ELEMENT) {
                    val name = reader.localName
                    if (name == "string" || name == "plurals") return true
                }
            }
            false
        } finally {
            reader.close()
        }
    }

val bundledLanguageTags =
    file("src/commonMain/composeResources")
        .listFiles()
        .orEmpty()
        .asSequence()
        .filter { it.isDirectory && it.name.startsWith("values-") && it.name != "values-xml" }
        .filter { directory ->
            val catalog = File(directory, "strings.xml").takeIf(File::isFile) ?: return@filter false
            catalogHasEntries(catalog)
        }.map { directory ->
            val qualifier = directory.name.removePrefix("values-")
            val languageTag =
                if (qualifier.startsWith("b+")) {
                    qualifier.removePrefix("b+").replace('+', '-')
                } else {
                    qualifier.replace(Regex("-r(?=[A-Z]{2}(?:$|-))"), "-")
                }
            Locale.forLanguageTag(languageTag).toLanguageTag()
        }.filter { it.isNotBlank() && it != "und" }
        .distinct()
        .sorted()
        .toList()

kotlin {
    android {
        namespace = "com.metrolist.shared"
        compileSdk {
            version = release(37) { minorApiLevel = 2 }
        }
        minSdk = 24
        androidResources.enable = true
        lint { ignoreTestSources = true }
        withHostTest {}
        withDeviceTestBuilder {
            sourceSetTreeName = "test"
        }.configure {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
        compilerOptions.jvmTarget.set(JvmTarget.JVM_21)
    }

    jvmToolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
    applyDefaultHierarchyTemplate()

    sourceSets {
        all {
            languageSettings.optIn("kotlin.RequiresOptIn")
            languageSettings.optIn("kotlin.ExperimentalStdlibApi")
        }
        getByName("commonMain") {
            dependencies {
                implementation("com.github.nyxiereal.glyphmind:glyphmind:0.3.0")
                api("com.github.MetrolistGroup.innertubex:innertubex:$innerTubeXVersion")
                api(libs.runtime)
                api(libs.foundation)
                api(libs.androidx.navigationevent.compose)
                api(libs.material3)
                api(libs.material3.adaptive)
                api(libs.material3.adaptive.navigation.suite)
                api(libs.components.resources)
                implementation(libs.ui.tooling.preview)
                implementation(libs.compose.reorderable)
                implementation(libs.swipe)
                api(libs.markdown.renderer)
                implementation(libs.markdown.renderer.m3)
                implementation(libs.markdown.renderer.coil3)
                implementation(libs.ktor.client.core)
                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.client.encoding)
                implementation(libs.ktor.client.websockets)
                implementation(libs.ktor.serialization.json)

                implementation(libs.kotlinx.serialization.json)
                implementation(libs.kaml)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.datetime)

                implementation(libs.datastore)

                implementation(libs.room.runtime)

                implementation(libs.koin.core)

                api(libs.androidx.navigation3.runtime)

                api(libs.multiplatform.settings)
                implementation(libs.multiplatform.settings.datastore)

                implementation(libs.materialKolor)

                api(libs.shimmer)

                implementation("io.coil-kt.coil3:coil-compose:${libs.versions.coil.get()}") {
                    exclude(group = "org.jetbrains.skiko", module = "skiko")
                }
                implementation("io.coil-kt.coil3:coil-network-core:${libs.versions.coil.get()}")
            }
        }
        getByName("commonTest") {
            kotlin.srcDir(generateRoomMigrationTestSchemas)
            dependencies {
                implementation(kotlin("test"))
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:${libs.versions.kotlinxCoroutines.get()}")
                implementation(libs.ktor.client.mock)
                implementation(libs.multiplatform.settings.test)
            }
        }
        val jvmSharedTest =
            create("jvmSharedTest") {
                dependsOn(getByName("commonTest"))
            }
        getByName("androidHostTest") {
            dependsOn(jvmSharedTest)
            dependencies {
                implementation(libs.robolectric)
            }
        }
        getByName("androidDeviceTest") {
            dependencies {
                implementation(libs.androidx.test.runner)
            }
        }
        val jvmSharedMain =
            create("jvmSharedMain") {
                dependsOn(getByName("commonMain"))
                dependencies {
                    implementation(project(":listenTogetherProto"))
                    compileOnly(libs.sentry)
                    implementation(libs.ktor.client.logging)
                    implementation(libs.ktor.client.cio)
                    implementation(libs.okhttp)
                }
            }
        getByName("androidMain") {
            dependsOn(jvmSharedMain)
            dependencies {
                api(libs.androidx.compose.animation)
                api(libs.androidx.compose.foundation)
                api(libs.androidx.compose.material.ripple)
                api(libs.androidx.compose.material3)
                api(libs.androidx.compose.runtime)
                api(libs.androidx.compose.ui)
                implementation(libs.multiplatform.settings.coroutines)
                implementation(libs.androidx.core.ktx)
                implementation(libs.browser)
                api(libs.room.runtime)
                implementation(libs.coil.network.okhttp)
                implementation(libs.ktor.client.okhttp)
                implementation(libs.ktor.server.cio)
                implementation(libs.ktor.server.websockets)
                implementation(libs.timber)

                implementation(libs.media3.exoplayer)
                implementation(libs.media3.common)
                implementation(libs.media3.datasource)
                implementation(libs.media3.okhttp)
            }
        }
    }

    targets.all {
        compilations.all {
            compileTaskProvider.configure {
                compilerOptions {
                    freeCompilerArgs.add("-Xexpect-actual-classes")
                }
            }
        }
    }
}

compose.resources {
    packageOfResClass = "com.metrolist.shared.generated.resources"
    publicResClass = true
}

tasks.matching { it.name == "generateResourceAccessorsForCommonMain" }.configureEach {
    outputs.cacheIf { true }
    doLast {
        val catalogs = linkedMapOf<String, Int>()
        val aliases = mapOf("in" to "id", "iw" to "he")
        val lazyResource =
            Regex(
                """by\s+lazy\s*\{\s*(StringResource|PluralStringResource)\(\s*"([^"]+)",\s*"([^"]+)",\s*setOf\(\n((?: +ResourceItem\(.+\),\n)+) +\)\s*\)\s*\}""",
            )
        val item = Regex("""ResourceItem\((setOf\(.*\)), ("[^"]+\.cvr"), (\d+), (\d+)\),""")

        fun appendVlq(
            value: Long,
            out: StringBuilder,
        ) {
            require(value >= 0L) { "Negative Compose resource value: $value" }
            var remaining = value
            while (true) {
                var chunk = (remaining and 31L).toInt()
                remaining = remaining ushr 5
                if (remaining != 0L) chunk = chunk or 32
                out.append((if (chunk <= 42) chunk + 48 else chunk + 54).toChar())
                if (remaining == 0L) break
            }
        }

        val sources =
            outputs.files.asFileTree
                .matching { include("**/String*.commonMain.kt", "**/Plurals*.commonMain.kt") }
                .sortedBy { it.name }
        sources.forEach { source ->
            val code = source.readText()
            val compact =
                lazyResource.replace(code) { match ->
                    val type = match.groupValues[1]
                    val id = match.groupValues[2]
                    val key = match.groupValues[3]
                    val prefix = if (type == "StringResource") "string:" else "plurals:"
                    check(id == "$prefix$key") { "Unexpected Compose resource id '$id' for key '$key' in ${source.name}" }
                    val encoded = StringBuilder()
                    match.groupValues[4].trim().lines().forEach { line ->
                        val (qualifiers, path, offsetStr, sizeStr) =
                            requireNotNull(item.matchEntire(line.trim())) { "Unexpected Compose resource in ${source.name}" }
                                .destructured
                        val offset = offsetStr.toLong()
                        val size = sizeStr.toLong()
                        val typed = qualifiers.replaceFirst("setOf(", "setOf<Qualifier>(")

                        fun appendEntry(locale: String) {
                            val index = catalogs.getOrPut("$locale to $path") { catalogs.size }
                            appendVlq(index.toLong(), encoded)
                            appendVlq(offset, encoded)
                            appendVlq(size, encoded)
                        }
                        val legacy = path.substringAfter("values-").substringBefore('/')
                        val modern = aliases[legacy]
                        if (modern == null) {
                            appendEntry(typed)
                        } else {
                            val alternate = typed.replace("\"$legacy\"", "\"$modern\"")
                            check(alternate != typed) { "Missing language qualifier for $path" }
                            appendEntry(alternate)
                            appendEntry(typed)
                        }
                    }
                    val helper = if (type == "StringResource") "lazyString" else "lazyPlurals"
                    "by $helper(\"$key\", \"$encoded\")"
                }
            check("ResourceItem(" !in compact) { "Unrecognized Compose string accessor in ${source.name}" }
            source.writeText(compact)
        }
        check(catalogs.isNotEmpty()) { "No Compose string catalogs found" }
        val first = sources.first()
        val firstText = first.readText()
        val extraImports =
            buildString {
                appendLine("import org.jetbrains.compose.resources.Qualifier")
                appendLine("import org.jetbrains.compose.resources.ResourceItem")
                if ("import org.jetbrains.compose.resources.StringResource" !in firstText) {
                    appendLine("import org.jetbrains.compose.resources.StringResource")
                }
                if ("import org.jetbrains.compose.resources.PluralStringResource" !in firstText) {
                    appendLine("import org.jetbrains.compose.resources.PluralStringResource")
                }
            }.trimEnd()
        val code =
            firstText.replace(
                "import org.jetbrains.compose.resources.ResourceItem",
                extraImports,
            )
        first.writeText(
            code +
                """

                private val stringCatalogs = arrayOf<Pair<Set<Qualifier>, String>>(
                    ${catalogs.keys.joinToString(",\n                    ")}
                )

                internal fun lazyString(key: String, encoded: String): Lazy<StringResource> =
                    lazy { StringResource("string:${'$'}key", key, stringItems(encoded)) }

                internal fun lazyPlurals(key: String, encoded: String): Lazy<PluralStringResource> =
                    lazy { PluralStringResource("plurals:${'$'}key", key, stringItems(encoded)) }

                internal fun stringItems(encoded: String): Set<ResourceItem> {
                    val items = LinkedHashSet<ResourceItem>()
                    var i = 0
                    val length = encoded.length
                    while (i < length) {
                        var index = 0
                        var shift = 0
                        while (true) {
                            val c = encoded[i++].code
                            val digit = if (c >= 97) c - 54 else c - 48
                            index = index or ((digit and 31) shl shift)
                            if ((digit and 32) == 0) break
                            shift += 5
                        }
                        var offset = 0L
                        shift = 0
                        while (true) {
                            val c = encoded[i++].code
                            val digit = if (c >= 97) c - 54 else c - 48
                            offset = offset or ((digit and 31).toLong() shl shift)
                            if ((digit and 32) == 0) break
                            shift += 5
                        }
                        var size = 0L
                        shift = 0
                        while (true) {
                            val c = encoded[i++].code
                            val digit = if (c >= 97) c - 54 else c - 48
                            size = size or ((digit and 31).toLong() shl shift)
                            if ((digit and 32) == 0) break
                            shift += 5
                        }
                        val (qualifiers, path) = stringCatalogs[index]
                        items.add(ResourceItem(qualifiers, path, offset, size))
                    }
                    return items
                }
                """.trimIndent() + "\n",
        )
    }
}

val localPropertiesFile = rootProject.file("local.properties")
val localProperties = Properties()
if (localPropertiesFile.exists()) {
    localPropertiesFile.inputStream().use { localProperties.load(it) }
}

val lastFmPropertiesFile = rootProject.file("lastfm.properties")
val lastFmProperties = Properties()
if (lastFmPropertiesFile.exists()) {
    lastFmPropertiesFile.inputStream().use { lastFmProperties.load(it) }
}
val committedLastFmKey = lastFmProperties.getProperty("LASTFM_API_KEY").orEmpty().trim()
val committedLastFmSecret = lastFmProperties.getProperty("LASTFM_SECRET").orEmpty().trim()

val buildsFoss = objects.property<Boolean>()
gradle.taskGraph.whenReady {
    val foss = hasTask(":androidApp:compileFossReleaseKotlin")
    if (foss) {
        require(committedLastFmKey.isNotEmpty() && committedLastFmSecret.isNotEmpty()) {
            "lastfm.properties must define LASTFM_API_KEY and LASTFM_SECRET for the FOSS build"
        }
    }
    buildsFoss.set(foss)
}

val generateBuildConfig =
    tasks.register("generateBuildConfig") {
        val outputDir =
            layout.buildDirectory
                .dir("generated/source/config/main/kotlin")
                .get()
                .asFile

        inputs.files(localPropertiesFile, lastFmPropertiesFile)

        val lastFmKey =
            providers
                .gradleProperty("LASTFM_API_KEY")
                .filter { it.isNotEmpty() }
                .orElse(providers.environmentVariable("LASTFM_API_KEY").filter { it.isNotEmpty() })
                .orElse(providers.provider { localProperties.getProperty("LASTFM_API_KEY").orEmpty() }.filter { it.isNotEmpty() })
                .orElse(committedLastFmKey)
                .get()
                .trim()
        val lastFmSecret =
            providers
                .gradleProperty("LASTFM_SECRET")
                .filter { it.isNotEmpty() }
                .orElse(providers.environmentVariable("LASTFM_SECRET").filter { it.isNotEmpty() })
                .orElse(providers.provider { localProperties.getProperty("LASTFM_SECRET").orEmpty() }.filter { it.isNotEmpty() })
                .orElse(committedLastFmSecret)
                .get()
                .trim()
        val isReleaseTask =
            gradle.startParameter.taskNames.any { name ->
                name.contains("Foss", ignoreCase = true) ||
                    name.contains("Release", ignoreCase = true) ||
                    name.contains("Benchmark", ignoreCase = true) ||
                    (name.contains("package", ignoreCase = true) && !name.contains("Debug", ignoreCase = true)) ||
                    name.contains("Distributable", ignoreCase = true)
            }
        val metrolistDebugProp =
            providers
                .gradleProperty("metrolist.debug")
                .orNull
                ?.toBooleanStrictOrNull()
        val debugValue: Boolean = metrolistDebugProp ?: !isReleaseTask
        val lyprioBaseUrl =
            providers
                .gradleProperty("LYPRIO_BASE_URL")
                .filter { it.isNotEmpty() }
                .orElse(providers.environmentVariable("LYPRIO_BASE_URL").filter { it.isNotEmpty() })
                .orElse(providers.provider { localProperties.getProperty("LYPRIO_BASE_URL").orEmpty() }.filter { it.isNotEmpty() })
                .orElse(providers.provider { "" })
                .get()
                .trim()
        val lyprioHmacKey =
            providers
                .gradleProperty("LYPRIO_HMAC_KEY")
                .filter { it.isNotEmpty() }
                .orElse(providers.environmentVariable("LYPRIO_HMAC_KEY").filter { it.isNotEmpty() })
                .orElse(providers.provider { localProperties.getProperty("LYPRIO_HMAC_KEY").orEmpty() }.filter { it.isNotEmpty() })
                .orElse(providers.provider { "" })
                .get()
                .trim()
        require(lyprioBaseUrl.isBlank() == lyprioHmacKey.isBlank()) {
            "LYPRIO_BASE_URL and LYPRIO_HMAC_KEY must be configured together"
        }
        if (lyprioBaseUrl.isNotBlank()) {
            val uri = URI(lyprioBaseUrl)
            require(
                !uri.host.isNullOrBlank() &&
                    uri.rawUserInfo == null &&
                    uri.rawQuery == null &&
                    uri.rawFragment == null &&
                    (
                        (uri.scheme == "https" && (uri.port == -1 || uri.port == 443)) ||
                            (debugValue && uri.scheme == "http")
                    ),
            ) { "LYPRIO_BASE_URL must use HTTPS on port 443; HTTP is allowed only in debug builds" }
            require(Base64.getDecoder().decode(lyprioHmacKey).size == 32) {
                "LYPRIO_HMAC_KEY must be a base64-encoded 32-byte key"
            }
        }
        inputs.property("lastFmKey", buildsFoss.map { if (it) committedLastFmKey else lastFmKey })
        inputs.property("lastFmSecret", buildsFoss.map { if (it) committedLastFmSecret else lastFmSecret })
        inputs.property("lyprioBaseUrl", buildsFoss.map { if (it) "" else lyprioBaseUrl })
        inputs.property("lyprioHmacKey", buildsFoss.map { if (it) "" else lyprioHmacKey })
        inputs.property("appVersion", appVersion)
        inputs.property("bundledLanguageTags", bundledLanguageTags.joinToString(","))
        inputs.property("debug", buildsFoss.map { metrolistDebugProp ?: (!it && !isReleaseTask) })

        outputs.dir(outputDir)
        outputs.cacheIf { false }

        doLast {
            val configFile = outputDir.resolve("com/metrolist/shared/BuildConfig.kt")
            configFile.parentFile.mkdirs()
            configFile.writeText(
                """
                package com.metrolist.shared

                object BuildConfig {
                    const val LASTFM_API_KEY = "${inputs.properties["lastFmKey"]}"
                    const val LASTFM_SECRET = "${inputs.properties["lastFmSecret"]}"
                    const val LYPRIO_BASE_URL = "${inputs.properties["lyprioBaseUrl"]}"
                    const val LYPRIO_HMAC_KEY = "${inputs.properties["lyprioHmacKey"]}"
                    const val APP_VERSION = "${inputs.properties["appVersion"]}"
                    const val BUNDLED_LANGUAGE_TAGS = "${inputs.properties["bundledLanguageTags"]}"
                    const val DEBUG = ${inputs.properties["debug"]}
                }
                """.trimIndent(),
            )
        }
    }

kotlin {
    sourceSets {
        getByName("commonMain") {
            kotlin.srcDir(generateBuildConfig)
        }
    }
}

dependencies {
    add("androidRuntimeClasspath", libs.ui.tooling)
    add("kspAndroid", libs.room.compiler)
}

class RoomSchemaArgProvider(
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val schemaDirectory: File,
) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> = listOf("room.schemaLocation=${schemaDirectory.path}")
}

ksp {
    arg(RoomSchemaArgProvider(layout.projectDirectory.dir("schemas").asFile))
}

val javaToolchainService = extensions.getByType<JavaToolchainService>()

tasks.withType<Test>().configureEach {
    jvmArgs("--enable-native-access=ALL-UNNAMED", "--sun-misc-unsafe-memory-access=allow")
    val androidHostTest = name == "testAndroidHostTest"
    javaLauncher.set(
        javaToolchainService.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(25))
            if (!androidHostTest) vendor.set(JvmVendorSpec.ADOPTIUM)
        },
    )
}
