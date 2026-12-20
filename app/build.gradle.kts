import java.util.Base64

// Otomatik güncelleme testi: bu satır 1.7 sürümünü tetiklemek için eklendi
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
// Configuration cache'in ortam değişikliklerini doğru izlemesi için sırları Gradle Provider ile oku.
val appHmacSecret = providers.environmentVariable("APP_HMAC_SECRET").orElse("").get()
val signingKeyStorePath = providers.environmentVariable("KEYSTORE_FILE").orNull
val signingKeyStorePassword = providers.environmentVariable("KEYSTORE_PASSWORD").orNull
val signingKeyAlias = providers.environmentVariable("KEY_ALIAS").orNull
val signingKeyPassword = providers.environmentVariable("KEY_PASSWORD").orNull
android {
    namespace = "com.umitm0d.tvizle"
    compileSdk = 36   // Media3 1.11.x için (targetSdk 30 aynen kalır)
    ndkVersion = "27.0.12077973"   // CI'daki (build.yml) sdkmanager kurulumuyla AYNI sürüm olmalı
    flavorDimensions += "distribution"
    productFlavors {
        create("auto") {
            dimension = "distribution"
        }
    }
    defaultConfig {
        applicationId = "com.umitm0d.tvizle"
        minSdk = 26   // Android 8.0 ve üzeri
        targetSdk = 30
        versionCode = (project.findProperty("vcode") as String?)?.toIntOrNull() ?: 4401
        versionName = (project.findProperty("vname") as String?) ?: "44.1"
        // Sayfa anahtarı isteğini imzalayan gizli (CI secret'ı APP_HMAC_SECRET; kaynakta yok, APK'da XOR'lu)
        val appSec = appHmacSecret
        val appSecEnc = Base64.getEncoder().encodeToString(
            ByteArray(appSec.length) { i -> (appSec[i].code xor ((0x5A + i) and 0xFF)).toByte() })
        buildConfigField("String", "APP_SEC", "\"$appSecEnc\"")
        // Gizli anahtar çözme + imza doğrulama artık native (.so) tarafında (NativeGuard) —
        // dex'teki kolay smali-patch yöntemlerine karşı. Yaygın cihazları kapsayan ABI'ler.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        externalNativeBuild {
            cmake { cppFlags += "-std=c++17" }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    buildFeatures { buildConfig = true }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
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
        release {
            if (!signingKeyStorePath.isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
            // Dex'in MT Manager / jadx gibi araçlarla okunsa bile anlamsız kalması için:
            // R8 ile kod küçültme + isim karartma (obfuscation) + kullanılmayan kaynakları silme.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
// Kotlin 2.2'de eski kotlinOptions DSL'i hata veriyor; yenisi:
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
dependencies {
    // Fermata ile aynı: Projection SDK yalnızca auto varyantına bağlanır.
    add("autoImplementation", "androidx.car.app:app-projected:1.7.0")
    add("autoImplementation", files("libs/aauto.aar"))
    testImplementation("junit:junit:4.13.2")
    // Android Auto template API (existing navigation surface)
    implementation("androidx.car.app:app:1.7.0")
    implementation("androidx.lifecycle:lifecycle-common:2.6.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")   // baseline-prof.txt ilk açılışta AOT derlenir (Vavoo gibi hızlı soğuk açılış)
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")   // kumanda QR tarama (WebView kamerası yerine)
    // Kendi oynatıcımız (Televizo da ExoPlayer motorunu kullanıyor; bu açık kaynak sürümü)
    // Media3 1.11.1: tüm Media3 modülleri aynı sürümde tutulur.
    // Android 8.0+ hedefi: Media3 1.11.1 ile aynı sürüm ailesindeki FFmpeg çözücüsü kullanılır.
    // io.put AAR minSdk 26 gerektirir; bu nedenle Android 6/7 artık desteklenmez.
    val media3 = "1.11.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-datasource-cronet:$media3")
    implementation("com.google.android.gms:play-services-cronet:18.0.1")
    implementation("org.chromium.net:cronet-api:101.4951.41")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-exoplayer-smoothstreaming:$media3")
    implementation("androidx.media3:media3-exoplayer-rtsp:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-datasource-rtmp:$media3")
    implementation("io.put:media3-ffmpeg-decoder:1.11.1+2")

    // ── Cloudstream (.cs3 eklenti desteği) ──
    // .cs3 eklentileri bu kütüphanenin sınıflarına (MainAPI, ExtractorApi, app/nicehttp...) bağlıdır; ana uygulamada
    // AYNI sınıflar bulunmalı. Eklenti şablonunun kullandığı JitPack yapıtı:
    // 'pre-release' hareketli bir etiket: JitPack onu derleyemeyince "Could not find ...:pre-release" hatası veriyordu.
    // Sabit (değişmeyen) sürüm etiketine sabitlendi.
    implementation("com.github.recloudstream.cloudstream:library:v4.8.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // CloudflareKiller shim (okhttp3.Interceptor) için derleme sınıf yolunda gerekli
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Eklenti ayar pencereleri (AppCompat + BottomSheet)
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
}
// Library Kotlin 2.4 ile derlenmiş olabilir; Kotlin 2.2 derleyicisi metadata sürüm denetimine takılmasın.
kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xskip-metadata-version-check")
        // DrmExtractorLink.uuid -> kotlin.uuid.Uuid (deneysel API); CsEngine.kt kullanıyor
        optIn.add("kotlin.uuid.ExperimentalUuidApi")
    }
}
