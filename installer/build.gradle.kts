import org.gradle.api.tasks.Copy

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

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

    // Release derlemesinde lintVital çalışmasın (CI'da boşuna süre; uygulama modülünde zaten kapalı).
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    signingConfigs {
        create("release") {
            val ksPath = System.getenv("KEYSTORE_FILE")
            if (!ksPath.isNullOrBlank()) {
                storeFile = file(ksPath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            if (!System.getenv("KEYSTORE_FILE").isNullOrBlank()) {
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

// Kurulum yardımcısının içine aynı workflow'da üretilen, aynı imza anahtarıyla imzalanmış
// ÜmitTV autoRelease APK'sını göm. Böylece kullanıcı iki ayrı dosya aramaz.
tasks.register<Copy>("prepareEmbeddedUmitTvApk") {
    dependsOn(":app:assembleAutoRelease")
    from(rootProject.file("app/build/outputs/apk/auto/release/app-auto-release.apk"))
    into(layout.projectDirectory.dir("src/main/assets"))
    rename { "app.apk" }
}

// Shizuku-Next APK'sı (varsa) kurulum yardımcısına gömülür: installer/shizuku/shizuku.apk -> assets/shizuku.apk
// Dosya yoksa görev sessizce atlanır ve uygulama eski "Shizuku-Next'i indir" düğmesine döner.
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
