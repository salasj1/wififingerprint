// Top-level build file

// Este bloque asegura que Gradle encuentre los plugins necesarios.
buildscript {

    repositories {
        google()
        mavenCentral()
    }
}

plugins {
    id("com.android.application") version "8.11.1" apply false
    id("com.android.library") version "8.2.2" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.0"
    id("com.google.devtools.ksp") version "2.0.0-1.0.21" apply false
    id("androidx.room") version "2.6.1" apply false
}

