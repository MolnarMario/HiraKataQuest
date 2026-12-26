import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.Base64
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Release signing is driven by a gitignored keystore.properties at the repo root
// (storeFile/storePassword/keyAlias/keyPassword). When it's absent (e.g. a fresh
// clone or CI without the secret), the release build still ASSEMBLES but the APK
// is UNSIGNED (app-release-unsigned.apk) — it cannot be installed until signed,
// and must never be published to the update channel. Only build a release on a
// machine that has the keystore.
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}

// Build a fast catalog from the canonical character files. The original
// assets stay available for the resilient per-file fallback and parity test.
val catalogDirectory = layout.buildDirectory.dir("generated/kanaCatalog")
val generateKanaCatalog by tasks.registering {
    val assets = layout.projectDirectory.dir("src/main/assets")
    inputs.files(assets.asFileTree.matching { include("hiragana/*.json", "katakana/*.json") })
    outputs.dir(catalogDirectory)
    doLast {
        val output = catalogDirectory.get().asFile.apply { mkdirs() }
        for (script in listOf("hiragana", "katakana")) {
            val catalog = output.resolve("$script-catalog.json")
            val dir = assets.dir(script).asFile
            val parser = JsonSlurper()
            try {
                val index = parser.parse(dir.resolve("index.json"), "UTF-8") as Map<*, *>
                val entries = (index["characters"] as List<*>).map { id ->
                    val entry = parser.parse(dir.resolve("$id.json"), "UTF-8") as Map<*, *>
                    val timing = (entry["strokeAnimations"] as List<*>).mapIndexed { i, stroke ->
                        stroke as Map<*, *>
                        require(stroke["order"] == i + 1)
                        val bytes = ByteArrayOutputStream()
                        DataOutputStream(bytes).use { stream ->
                            for (point in stroke["points"] as List<*>) {
                                point as Map<*, *>
                                stream.writeFloat((point["x"] as Number).toFloat())
                                stream.writeFloat((point["y"] as Number).toFloat())
                                stream.writeLong((point["time"] as Number).toLong())
                            }
                        }
                        Base64.getEncoder().encodeToString(bytes.toByteArray())
                    }
                    entry.filterKeys { it != "strokeAnimations" } + mapOf("id" to id, "frames" to timing)
                }
                catalog.writeText(JsonOutput.toJson(entries))
            } catch (e: Exception) {
                catalog.delete()
                logger.warn("Using individual $script files because catalog generation failed", e)
            }
        }
    }
}

android {
    namespace = "com.hive.hiragana"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.hive.hiragana"
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk = 34
        versionCode = 19
        versionName = "0.4.0"
    }

    sourceSets["main"].assets.srcDir(catalogDirectory)
    tasks.named("preBuild").configure { dependsOn(generateKanaCatalog) }
    sourceSets["androidTest"].assets.srcDir("schemas")

    signingConfigs {
        if (keystorePropsFile.exists()) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Keep emulator smoke tests isolated from an installed practice database.
            if (providers.gradleProperty("isolatedSmoke").isPresent) applicationIdSuffix = ".smoke"
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Use the release keystore when configured; otherwise leave unset,
            // producing an UNSIGNED release APK (must be signed before install —
            // see the note at the top of this file), rather than failing the build.
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlinOptions {
        jvmTarget = "11"
    }

    buildFeatures {
        compose = true
        // Generates BuildConfig.VERSION_NAME / VERSION_CODE for the updater's
        // "am I older than the latest release?" comparison.
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // On-device handwriting recognition (Japanese). Downloads its model at
    // runtime; the scoring feature degrades to geometry-only if unavailable.
    implementation(libs.mlkit.digital.ink)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    // Compose UI tests pull in an older Espresso that crashes on Android 17.
    androidTestImplementation(libs.androidx.test.espresso)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.test)
    debugImplementation(libs.androidx.compose.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
