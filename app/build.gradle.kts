import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.google.devtools.ksp)
    alias(libs.plugins.jetbrains.kotlin.plugin.serialization)
    alias(libs.plugins.dagger.hilt.android)
    alias(libs.plugins.jlleitschuh.ktlint)
    alias(libs.plugins.androidx.room)
}

// Room writes each database version's schema here, to be checked in: migrations are tested
// against these files, and a schema change shows up in review.
room {
    schemaDirectory("$projectDir/schemas")
}

// Read via the Provider API (not a plain File/InputStream read) so the Configuration
// Cache tracks local.properties as an input and correctly invalidates when it changes.
val localProperties =
    Properties().apply {
        providers
            .fileContents(rootProject.layout.projectDirectory.file("local.properties"))
            .asText
            .orNull
            ?.let { load(it.byteInputStream()) }
    }

val releaseProperties =
    Properties().apply {
        providers
            .fileContents(rootProject.layout.projectDirectory.file("cert/release.properties"))
            .asText
            .orNull
            ?.let { load(it.byteInputStream()) }
    }

/** Shared output name for both the per-variant APK and its AAB counterpart, e.g. "MyPassMan-1.0-release.apk". */
fun artifactFileName(
    versionName: String?,
    variantName: String,
    extension: String,
): String = "MyPassMan-$versionName-$variantName.$extension"

android {
    namespace = "my.passman"
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 1
            }
    }

    defaultConfig {
        applicationId = "my.passman"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        manifestPlaceholders["YANDEX_CLIENT_ID"] = localProperties.getProperty("YANDEX_CLIENT_ID", "")
    }

    signingConfigs {
        create("release") {
            storeFile = rootProject.file("cert/release.keystore")
            storePassword = releaseProperties.getProperty("store_password")
            keyAlias = releaseProperties.getProperty("alias")
            keyPassword = releaseProperties.getProperty("key_password")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            optimization {
                enable = true
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes +=
                setOf(
                    "META-INF/INDEX.LIST",
                    "META-INF/DEPENDENCIES",
                    "META-INF/LICENSE.md",
                    "META-INF/LICENSE-notice.md",
                )
        }
    }
}

/**
 * Copies the Russian resources (values-ru) under the qualifiers of the languages named in
 * [languages], so their speakers get Russian rather than the English default, from one source.
 */
abstract class CopyRussianResources : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val russian: DirectoryProperty

    @get:Input
    abstract val languages: ListProperty<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        languages.get().forEach { language ->
            russian.get().asFile.copyRecursively(out.resolve("values-$language"))
        }
    }
}

// Ukrainian, Belarusian and Kazakh: the app has no strings of its own for them yet.
val copyRussianResources =
    tasks.register<CopyRussianResources>("copyRussianResources") {
        russian.set(layout.projectDirectory.dir("src/main/res/values-ru"))
        languages.set(listOf("uk", "be", "kk"))
    }

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            output.outputFileName.set(artifactFileName(android.defaultConfig.versionName, variant.name, "apk"))
        }
        variant.sources.res?.addGeneratedSourceDirectory(copyRussianResources, CopyRussianResources::outputDir)
    }
}

// variant.outputs (above) only renames APKs — bundleXxx's .aab has no equivalent
// "outputFileName" hook. AGP tasks further down the graph (e.g. the IDE bundle model
// listing) depend on that .aab staying at its original fixed path, so this adds a
// same-named copy alongside it rather than renaming/deleting the original.
// Runs in afterEvaluate: bundleDebug/bundleRelease aren't registered yet while
// androidComponents.onVariants above is still executing.
afterEvaluate {
    // Both captured into plain, config-cache-safe values before entering doLast below:
    // referencing `android` or the bare `layout` extension from inside a task action would
    // drag the whole Project into the task's captured state, which the Configuration Cache
    // refuses to serialize.
    val versionName = android.defaultConfig.versionName
    val buildDir = layout.buildDirectory
    listOf("debug", "release").forEach { variantName ->
        val capitalizedName = variantName.replaceFirstChar { it.uppercase() }
        val bundleDirProvider = buildDir.dir("outputs/bundle/$variantName")
        // Resolved to a plain String here, outside doLast: calling a script-level function
        // (like artifactFileName) from inside a task action captures the whole script object,
        // which the Configuration Cache refuses to serialize.
        val targetFileName = artifactFileName(versionName, variantName, "aab")
        tasks.named("bundle$capitalizedName").configure {
            doLast {
                val bundleDir = bundleDirProvider.get().asFile
                bundleDir
                    .listFiles { file -> file.extension == "aab" && !file.name.startsWith("MyPassMan-") }
                    ?.firstOrNull()
                    ?.copyTo(File(bundleDir, targetFileName), overwrite = true)
            }
        }
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.compose.adaptive)
    implementation(libs.androidx.compose.adaptive.layout)
    implementation(libs.androidx.compose.adaptive.navigation3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.runtime)
    implementation(libs.sqlcipher.android)
    implementation(libs.bouncycastle.bcprov)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.material)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    ksp(libs.kotlinmetadata.jvm)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    implementation(libs.yandex.authsdk)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.play.services.auth)
    implementation(libs.google.api.client) {
        exclude(group = "org.apache.httpcomponents")
    }
    implementation(libs.google.api.services.drive)
    implementation(libs.google.http.client.gson)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.zxing.core)
    testImplementation(libs.androidx.core)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.mockk)
    testImplementation(libs.turbine)
    testRuntimeOnly(libs.junit.platform.launcher)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.runner)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    "ksp"(libs.androidx.room.compiler)
}
