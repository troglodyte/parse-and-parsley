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
        versionCode = 1
        versionName = "0.1"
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
