pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral(); maven("https://jitpack.io") } }   // Cloudstream library (JitPack)
rootProject.name = "UmitTV"
include(":app", ":installer")
