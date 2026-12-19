import org.gradle.process.CommandLineArgumentProvider
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    testImplementation(libs.junit)
}

val sampleWavOutDir = providers.gradleProperty("outDir")
    .orElse(rootProject.layout.projectDirectory.dir("dist/sample-wavs").asFile.absolutePath)

tasks.register<JavaExec>("renderSampleWavs") {
    group = "application"
    description = "Renders sample exhaust WAV files via SampleWavCliMain."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.avas.core.wav.SampleWavCliMain")
    argumentProviders.add(CommandLineArgumentProvider { listOf(sampleWavOutDir.get()) })
}
