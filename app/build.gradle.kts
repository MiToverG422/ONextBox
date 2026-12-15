import java.time.Instant

import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Isolated donor bytecode links to SystemUI's Compose runtime, never the module's Compose.
val c16Smali by configurations.creating
dependencies { c16Smali("org.smali:smali:2.5.2") }
val c16Assets = layout.buildDirectory.dir("generated/c16StackedSignal/assets")
val assembleC16StackedSignal by tasks.registering(JavaExec::class) {
    classpath = c16Smali
    mainClass.set("org.jf.smali.Main")
    inputs.dir("src/c16StackedSignal")
    outputs.file(c16Assets.map { it.file("c16-stacked-signal.dex") })
    doFirst {
        val output = c16Assets.get().file("c16-stacked-signal.dex").asFile
        output.parentFile.mkdirs()
        args = listOf("assemble", file("src/c16StackedSignal").absolutePath, "-o", output.absolutePath)
    }
}
tasks.named("preBuild").configure { dependsOn(assembleC16StackedSignal) }

val cleanupAssets = layout.buildDirectory.dir("generated/legacyCleanup/assets")
val prepareLegacyCleanup by tasks.registering(Sync::class) {
    val script = rootProject.layout.projectDirectory.file("scripts/cleanup-onextbox-props.sh")
    inputs.file(script)
    from(script)
    into(cleanupAssets)
}
tasks.named("preBuild").configure { dependsOn(prepareLegacyCleanup) }

val couiLicenseAssets = layout.buildDirectory.dir("generated/couiLicenses/assets")
val prepareCouiLicenses by tasks.registering(Sync::class) {
    from(rootProject.file("third_party/coui")) {
        include("LICENSE", "UPSTREAM.txt", "sources.json")
    }
    into(couiLicenseAssets.map { it.dir("third_party/coui") })
}
tasks.named("preBuild").configure { dependsOn(prepareCouiLicenses) }

val browserLicenseAssets = layout.buildDirectory.dir("generated/browserLicenses/assets")
val prepareBrowserLicenses by tasks.registering(Sync::class) {
    from(rootProject.file("third_party/oppo-browser-purify")) { include("LICENSE", "NOTICE") }
    into(browserLicenseAssets.map { it.dir("third_party/oppo-browser-purify") })
}
tasks.named("preBuild").configure { dependsOn(prepareBrowserLicenses) }

val twemojiLicenseAssets = layout.buildDirectory.dir("generated/twemojiLicenses/assets")
val prepareTwemojiLicenses by tasks.registering(Sync::class) {
    from(rootProject.file("third_party/discord-twemoji")) { include("LICENSE-GRAPHICS", "NOTICE", "sources.json") }
    into(twemojiLicenseAssets.map { it.dir("third_party/discord-twemoji") })
}
tasks.named("preBuild").configure { dependsOn(prepareTwemojiLicenses) }

val androidLogoLicenseAssets = layout.buildDirectory.dir("generated/androidLogoLicenses/assets")
val prepareAndroidLogoLicenses by tasks.registering(Sync::class) {
    from(rootProject.file("third_party/aosp-version-logos")) { include("LICENSE", "NOTICE", "sources.json") }
    into(androidLogoLicenseAssets.map { it.dir("third_party/aosp-version-logos") })
}
tasks.named("preBuild").configure { dependsOn(prepareAndroidLogoLicenses) }

// Bump this prefix when moving to a new release series. Git supplies the fourth segment.
val versionBase = "17.0.3"
fun gitOutput(vararg args: String): String = providers.exec {
    workingDir(rootProject.projectDir)
    commandLine("git", *args)
}.standardOutput.asText.get().trim()

check(gitOutput("rev-parse", "--is-shallow-repository") == "false") {
    "ONextBox versioning requires a complete Git history. Fetch the remaining commits before building."
}
val commitCount = gitOutput("rev-list", "--count", "HEAD").toInt()
require(commitCount in 1..9_999) { "The fourth version segment must fit in four digits." }
val buildChannel = providers.gradleProperty("ONEXTBOX_BUILD_CHANNEL").orElse("release").get()
require(buildChannel == "ci" || buildChannel == "release") { "ONEXTBOX_BUILD_CHANNEL must be ci or release." }
val baseVersionName = "$versionBase.$commitCount"
val onextBoxVersionName = if (buildChannel == "ci") "$baseVersionName-CI-${gitOutput("rev-parse", "--short=8", "HEAD")}"
    else baseVersionName
val androidVersionCode = 10_000 + commitCount
val appVersionCodeLabel = "EX01"

val ciSignReleaseWithDebug = (project.findProperty("ONEXTBOX_CI_SIGN_RELEASE_WITH_DEBUG") as String?)
    ?.toBooleanStrictOrNull()
    ?: false

val isGithubCi = System.getenv("GITHUB_ACTIONS") == "true"
// Compilation/lint/tests must not invalidate BuildConfig merely because Gradle was configured.
// Packaging receives a real timestamp, or an explicit reproducible timestamp from CI/callers.
val packagingRequested = gradle.startParameter.taskNames.any { task ->
    val name = task.substringAfterLast(':').lowercase()
    name == "build" || listOf("assemble", "bundle", "package", "install").any(name::startsWith)
}
val explicitBuildTimestamp = providers.gradleProperty("ONEXTBOX_BUILD_TIMESTAMP").orNull
    ?.let { value -> value.toLongOrNull()?.also { require(it > 0) } ?: error("ONEXTBOX_BUILD_TIMESTAMP must be epoch milliseconds") }
val oNextBoxBuildTimestamp = explicitBuildTimestamp ?: if (packagingRequested) System.currentTimeMillis() else 0L
val oNextBoxBuildTime = DateTimeFormatter
    .ofPattern("yyyy-MM-dd HH:mm:ss 'UTC+8'")
    .withZone(ZoneId.of("Asia/Shanghai"))
    .format(Instant.ofEpochMilli(oNextBoxBuildTimestamp))
val libxposedApiVersion = libs.versions.libxposed.get()
val yukiHookVersion = libs.versions.yukihook.get()

// Local credentials stay ignored; CI/project properties take precedence.
val localSigningProperties = Properties().apply {
    val signingFile = rootProject.file("signing.properties")
    if (signingFile.isFile) signingFile.inputStream().use { load(it) }
}
fun releaseSigningProperty(name: String): String? =
    (project.findProperty(name) as String?)?.takeIf { it.isNotBlank() }
        ?: localSigningProperties.getProperty(name)?.takeIf { it.isNotBlank() }

val releaseStoreFilePath = releaseSigningProperty("ONEXTBOX_RELEASE_STORE_FILE")
val releaseStorePassword = releaseSigningProperty("ONEXTBOX_RELEASE_STORE_PASSWORD")
val releaseKeyAlias = releaseSigningProperty("ONEXTBOX_RELEASE_KEY_ALIAS")
val releaseKeyPassword = releaseSigningProperty("ONEXTBOX_RELEASE_KEY_PASSWORD")

val hasExternalReleaseSigning =
    !releaseStoreFilePath.isNullOrBlank() &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank() &&
    file(releaseStoreFilePath).exists()

android {
    sourceSets.getByName("main").assets.srcDir(c16Assets.get().asFile)
    sourceSets.getByName("main").assets.srcDir(cleanupAssets.get().asFile)
    sourceSets.getByName("main").assets.srcDir(couiLicenseAssets.get().asFile)
    sourceSets.getByName("main").assets.srcDir(browserLicenseAssets.get().asFile)
    sourceSets.getByName("main").assets.srcDir(twemojiLicenseAssets.get().asFile)
    sourceSets.getByName("main").assets.srcDir(androidLogoLicenseAssets.get().asFile)
    namespace = "com.mi.onextbox"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.mi.onextbox"
        minSdk = 35
        targetSdk = 36
        versionCode = androidVersionCode
        versionName = onextBoxVersionName
        buildConfigField("String", "APP_VERSION_CODE_LABEL", "\"$appVersionCodeLabel\"")
        buildConfigField("String", "APP_BUILD_TIME", "\"$oNextBoxBuildTime\"")
        buildConfigField("long", "APP_BUILD_TIMESTAMP", "${oNextBoxBuildTimestamp}L")
        buildConfigField("String", "LIBXPOSED_API_VERSION", "\"$libxposedApiVersion\"")
        buildConfigField("String", "YUKIHOOK_VERSION", "\"$yukiHookVersion\"")
        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasExternalReleaseSigning) {
            create("ciRelease") {
                storeFile = file(releaseStoreFilePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            if (isGithubCi) {
                // Optimized CI debug build.
                isMinifyEnabled = true
                isShrinkResources = true
                if (hasExternalReleaseSigning) {
                    // Shared certificate for CI variants.
                    signingConfig = signingConfigs.getByName("ciRelease")
                }
                proguardFiles(
                    getDefaultProguardFile("proguard-android-optimize.txt"),
                    "proguard-rules.pro"
                )
            }
        }
        create("debugSlim") {
            initWith(getByName("debug"))
            matchingFallbacks += listOf("debug")
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (hasExternalReleaseSigning) {
                signingConfigs.getByName("ciRelease")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            when {
                hasExternalReleaseSigning -> {
                    signingConfig = signingConfigs.getByName("ciRelease")
                }
                ciSignReleaseWithDebug -> {
                    // CI fallback signing so release APK can be installed for testing.
                    signingConfig = signingConfigs.getByName("debug")
                }
                else -> {
                    // Release signing must be configured explicitly.
                    signingConfig = null
                }
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    packaging {
        resources {
            excludes += "META-INF/AL2.0"
            excludes += "META-INF/LGPL2.1"
            excludes += "META-INF/LICENSE*"
            excludes += "META-INF/NOTICE*"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures {
        aidl = true
        compose = true
        buildConfig = true
    }
    androidResources {
        localeFilters += listOf(
            "en",
            "zh-rCN",
            "zh-rHK",
            "zh-rMO",
            "zh-rTW",
            "b+yue+Hant",
            // The novelty Japanese locale uses CN resources so AGP retains it independently
            // from normal Japanese, including builds that filter out locale variants.
            "ja-rCN",
            "b+zh+CN+catgirl",
            "ja",
            "ko",
            "b+ko+KP",
            "vi",
            "ru",
            "de",
            "fr",
            "b+id",
        )
    }
    bundle {
        // Runtime language switching needs every declared locale in the installed APK.
        language {
            enableSplit = false
        }
    }
    lint {
        // Community locale packs are intentionally allowed to fall back to the
        // complete base resources while translations are filled incrementally.
        warning += "MissingTranslation"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    doFirst {
        check(hasExternalReleaseSigning || ciSignReleaseWithDebug) {
            "Configure release signing, or explicitly enable ONEXTBOX_CI_SIGN_RELEASE_WITH_DEBUG for a test build"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation("androidx.compose.material:material-icons-extended")
    implementation(libs.androidx.palette.ktx)
    implementation(libs.androidx.dynamicanimation)
    implementation(libs.androidx.recyclerview)
    implementation(project(":coui-ui"))
    implementation(project(":coui-preference"))
    implementation(project(":coui-blur"))
    implementation(project(":coui-icons"))
    implementation(project(":coui-navigation3-ui"))
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kyant.shapes)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    // Root (Magisk) support
    implementation(libs.libsu.core)
    implementation(libs.libsu.service)

    // LSPosed ecosystem utility
    implementation(libs.hidden.api.bypass)
    implementation(libs.dexkit)
    // A single hand-written entry keeps existing API 102 v5 hot-reload handoffs readable.
    implementation(libs.yukihook.core)
    implementation(libs.yukihook.runtime.libxposed)
    // Modern Xposed API is supplied by the framework in hooked processes.
    compileOnly(libs.libxposed.api)
    testImplementation(libs.libxposed.api)
    androidTestImplementation(libs.libxposed.api)
    // Module-app communication for modern remote preferences.
    implementation(libs.libxposed.service)
}

val verifyLocalCoui by tasks.registering {
    group = "verification"
    description = "Verifies that every app variant uses the bundled COUI source modules."
    doLast {
        val expected = setOf(
            ":coui-core", ":coui-shader", ":coui-squircle", ":coui-ui",
            ":coui-preference", ":coui-icons", ":coui-blur", ":coui-navigation3-ui"
        )
        listOf("debug", "debugSlim", "release").forEach { variant ->
            val components = configurations.getByName("${variant}RuntimeClasspath")
                .incoming.resolutionResult.allComponents.map { it.id }
            val remote = components.filterIsInstance<org.gradle.api.artifacts.component.ModuleComponentIdentifier>()
                .filter { it.group == "io.github.suqi8.coui.kmp" }
            check(remote.isEmpty()) { "$variant still depends on remote COUI artifacts: $remote" }
            val local = components.filterIsInstance<org.gradle.api.artifacts.component.ProjectComponentIdentifier>()
                .map { it.projectPath }.toSet()
            check(local.containsAll(expected)) { "$variant is missing local COUI modules: ${expected - local}" }
        }
        logger.lifecycle("All app variants use the eight bundled COUI modules; no remote COUI artifacts remain.")
    }
}
tasks.named("check").configure { dependsOn(verifyLocalCoui) }
tasks.named("preBuild").configure { dependsOn(verifyLocalCoui) }
