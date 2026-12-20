import org.gradle.api.tasks.Copy

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
                                                                                         
val signingKeyStorePath = providers.environmentVariable("KEYSTORE_FILE").orNull
val signingKeyStorePassword = providers.environmentVariable("KEYSTORE_PASSWORD").orNull
val signingKeyAlias = providers.environmentVariable("KEY_ALIAS").orNull
val signingKeyPassword = providers.environmentVariable("KEY_PASSWORD").orNull

android {
    namespace = "tr.hizli.kurulum"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.umitm0d.tvizle.installer"
        minSdk = 26
        targetSdk = 35
        versionCode = (project.findProperty("vcode") as String?)?.toIntOrNull() ?: 1
        versionName = (project.findProperty("vname") as String?) ?: "1.0"
    }

    buildFeatures {
        aidl = true
    }

    signingConfigs {
        create("release") {
            val ksPath = signingKeyStorePath
            if (!ksPath.isNullOrBlank()) {
                storeFile = file(ksPath)
                storePassword = signingKeyStorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            if (!signingKeyStorePath.isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

                                                                                          
                                                                            
tasks.register<Copy>("prepareEmbeddedUmitTvApk") {
    dependsOn(":app:assembleAutoRelease")
    from(rootProject.file("app/build/outputs/apk/auto/release/app-auto-release.apk"))
    into(layout.projectDirectory.dir("src/main/assets"))
    rename { "app.apk" }
}

                                                                                                                
                                                                                              
tasks.register<Copy>("prepareEmbeddedShizukuApk") {
    from(layout.projectDirectory.file("shizuku/shizuku.apk"))
    into(layout.projectDirectory.dir("src/main/assets"))
    rename { "shizuku.apk" }
}

tasks.named("preBuild").configure {
    dependsOn("prepareEmbeddedUmitTvApk")
    dependsOn("prepareEmbeddedShizukuApk")
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.1")
}
