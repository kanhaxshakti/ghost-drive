buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        // Newer R8 (the one bundled with AGP 8.5.2 crashed on a similar project).
        classpath("com.android.tools:r8:8.7.18")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}
