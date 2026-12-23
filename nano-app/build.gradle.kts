plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.recipeapp.nanoeval"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.recipeapp.nanoeval"
        minSdk = 26 // ML Kit GenAI Prompt API
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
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
    implementation(project(":import-core"))
    implementation(libs.mlkit.genai.prompt)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.lifecycle.runtime)
}
