pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
                                                                                    
                                                                                                     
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
        maven("https://jitpack.io")                                 
    }
}

rootProject.name = "UmitTV"
include(":app", ":installer")
