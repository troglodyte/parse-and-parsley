import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

fun propertiesOf(file: File) = Properties().apply { if (file.isFile) file.inputStream().use(::load) }

// The release key lives outside the repository: local.properties (git-ignored) says where. Without it, release builds are unsigned.
val signing: Properties? = propertiesOf(rootProject.file("local.properties")).getProperty("signing.properties")?.let { path ->
    val file = rootProject.file(path)
    require(file.isFile) { "local.properties sets signing.properties to $file, which does not exist" }
    propertiesOf(file)
}

android {
    namespace = "com.recipeapp.androidapp"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.parseandparsley.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.2"
    }
    if (signing != null) {
        val releaseKey = signingConfigs.create("release") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
        buildTypes.getByName("release") { signingConfig = releaseKey }
    }
    buildTypes.getByName("release") {
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        // Phones are ARM; the x86 copies of the text reader are only of use to emulators, and debug builds keep them.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    packaging {
        // Compressed in the APK and unpacked on install: a smaller download for about the same space on the phone.
        jniLibs.useLegacyPackaging = true
        // Tables of post-quantum ciphers, which PDFs don't use.
        resources.excludes += "org/bouncycastle/pqc/**"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":app"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.core)
}
