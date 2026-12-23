plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

kotlin {
    jvmToolchain(21)
}

application {
    mainClass = "com.recipeapp.eval.MainKt"
}

dependencies {
    implementation(project(":import-core"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.pdfbox)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.cio)
    runtimeOnly(libs.slf4j.nop)
    testImplementation(kotlin("test"))
}

val corpusDir = rootProject.layout.projectDirectory.dir("corpus").asFile.absolutePath

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    systemProperty("corpus.dir", corpusDir)
}

tasks.named<JavaExec>("run") {
    systemProperty("corpus.dir", corpusDir)
}
