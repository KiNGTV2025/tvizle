pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    // Cloudstream bağımlılığının Kotlin 2.4 metadata'sını küçültmek için güncel R8.
    // AGP 8.13 korunur; yalnızca AGP'nin gömülü R8 motoru resmi R8 Maven deposundan override edilir.
    buildscript {
        repositories {
            google()
            mavenCentral()
            maven("https://storage.googleapis.com/r8-releases/raw")
        }
        dependencies {
            classpath("com.android.tools:r8:9.1.29")
        }
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io") // Cloudstream library (JitPack)
    }
}

rootProject.name = "UmitTV"
include(":app", ":installer")
