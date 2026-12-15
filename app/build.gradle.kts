import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// The release signing key stays out of the repository: keystore.properties (git-ignored) says where it is.
// Every release must be signed with the same key, or Android refuses to install it over the previous one.
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "io.github.daanishsuhood.morphplayer"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.daanishsuhood.morphplayer"
        minSdk = 26
        targetSdk = 36
        versionCode = 4
        versionName = "1.1.1"
    }

    signingConfigs {
        if (keystoreProperties.containsKey("storeFile")) {
            create("release") {
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // x86_64 too, for the emulator.
            ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86_64") }
        }
        release {
            // Phones and tablets are ARM; some older or cheaper ones still run 32-bit Android.
            ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        // Android classes return defaults in plain JVM tests instead of throwing.
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        // LibVLC is about 40 MB per ABI uncompressed. Compressing it in the APK roughly halves the download.
        jniLibs { useLegacyPackaging = true }
    }
}

// LICENSE and THIRD-PARTY-NOTICES.md live at the repository root, where GitHub shows them. This copies them into
// the APK's assets at build time, so the app carries its licences (Settings → Open-source licences shows them) and there is still
// only one copy of each to keep up to date.
abstract class CopyLicences : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val licences: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val dir = outputDir.get().asFile
        dir.deleteRecursively()
        dir.mkdirs()
        licences.forEach { it.copyTo(dir.resolve(it.name)) }
    }
}

val copyLicences = tasks.register<CopyLicences>("copyLicences") {
    licences.from(rootProject.file("LICENSE"), rootProject.file("THIRD-PARTY-NOTICES.md"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyLicences, CopyLicences::outputDir)
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.libvlc)
    testImplementation(libs.junit)
}
