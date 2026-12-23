plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.android.kmp.library)
}

kotlin {
    jvmToolchain(21)
    jvm()
    android {
        namespace = "com.recipeapp.importer"
        compileSdk = 36
        minSdk = 26 // ML Kit GenAI Prompt API
        withHostTest { isIncludeAndroidResources = true } // Robolectric (pdfbox-android needs its assets)
    }

    sourceSets {
        // jsoup runs on both JVM and Android. applyDefaultHierarchyTemplate did not create this group.
        val jvmAndAndroidMain by creating { dependsOn(commonMain.get()) }
        jvmMain.get().dependsOn(jvmAndAndroidMain)
        androidMain.get().dependsOn(jvmAndAndroidMain)
        jvmAndAndroidMain.dependencies {
            implementation(libs.jsoup)
        }
        commonMain.dependencies {
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.ktor.client.core)
        }
        androidMain.dependencies {
            implementation(libs.mlkit.genai.prompt)
            implementation(libs.pdfbox.android)
        }
        jvmMain.dependencies {
            implementation(libs.pdfbox)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.robolectric)
            implementation(libs.junit4)
            implementation(libs.androidx.test.core)
            runtimeOnly(libs.junit.vintage) // the Test tasks run on the JUnit Platform
        }
        jvmTest.dependencies {
            implementation(libs.junit.jupiter.params)
        }
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

tasks.withType<Test>().configureEach {
    systemProperty("corpus.dir", rootProject.layout.projectDirectory.dir("corpus").asFile.absolutePath)
}
