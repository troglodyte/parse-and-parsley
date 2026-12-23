plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(21)
    jvm("desktop")
    android {
        namespace = "com.recipeapp.app"
        compileSdk = 36
        minSdk = 26
        withHostTest { isIncludeAndroidResources = true } // Robolectric
        androidResources { enable = true } // without this the Compose resources (fonts) are left out of the APK
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":app-core"))
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation("org.jetbrains.compose.ui:ui-backhandler:1.10.3")
            implementation(libs.navigation.compose)
            implementation(libs.lifecycle.viewmodel.compose)
            implementation(libs.lifecycle.runtime.compose)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.ktor.client.core)
            implementation(libs.kotlinx.io.core)
        }
        androidMain.dependencies {
            implementation(libs.androidx.core)
            implementation(libs.androidx.activity)
            implementation(libs.mlkit.text.recognition)
            implementation(libs.mlkit.document.scanner)
            implementation(libs.ktor.client.cio)
        }
        val desktopMain by getting {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(libs.ktor.client.cio)
                implementation(libs.kotlinx.coroutines.swing)
            }
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.robolectric)
            implementation(libs.junit4)
            implementation(libs.androidx.test.core)
            runtimeOnly(libs.junit.vintage) // the Test tasks run on the JUnit Platform
        }
        val desktopTest by getting {
            dependencies {
                implementation(libs.slf4j.nop)
                implementation(libs.sqldelight.sqlite.driver)
                // Already in the app through Compose; named so that a test can press the system's Back.
                implementation("androidx.navigationevent:navigationevent:1.0.2")
                @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
                implementation(compose.uiTest)
            }
        }
    }
}

compose.resources {
    packageOfResClass = "com.recipeapp.app.resources"
}

compose.desktop {
    application {
        // `run` starts in app/, so tell the harness where the repo root (and corpus/) is.
        jvmArgs("-Drecipe.repoRoot=${rootProject.layout.projectDirectory.asFile.absolutePath}")
        mainClass = "com.recipeapp.app.DesktopMainKt"
        nativeDistributions {
            packageName = "Parse and Parsley"
        }
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    systemProperty("corpus.dir", rootProject.layout.projectDirectory.dir("corpus").asFile.absolutePath)
}
