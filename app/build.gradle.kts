import java.util.Base64

                                                                           
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
                                                                                                     
val appHmacSecret = providers.environmentVariable("APP_HMAC_SECRET").orElse("").get()
val signingKeyStorePath = providers.environmentVariable("KEYSTORE_FILE").orNull
val signingKeyStorePassword = providers.environmentVariable("KEYSTORE_PASSWORD").orNull
val signingKeyAlias = providers.environmentVariable("KEY_ALIAS").orNull
val signingKeyPassword = providers.environmentVariable("KEY_PASSWORD").orNull
android {
    namespace = "com.umitm0d.tvizle"
    compileSdk = 36                                                   
    ndkVersion = "27.0.12077973"                                                                  
    flavorDimensions += "distribution"
    productFlavors {
        create("auto") {
            dimension = "distribution"
        }
    }
    defaultConfig {
        applicationId = "com.umitm0d.tvizle"
        minSdk = 26                          
        targetSdk = 30
        versionCode = (project.findProperty("vcode") as String?)?.toIntOrNull() ?: 4808
        versionName = (project.findProperty("vname") as String?) ?: "48.8e"
                                                                                                             
        val appSec = appHmacSecret
        val appSecEnc = Base64.getEncoder().encodeToString(
            ByteArray(appSec.length) { i -> (appSec[i].code xor ((0x5A + i) and 0xFF)).toByte() })
        buildConfigField("String", "APP_SEC", "\"$appSecEnc\"")
                                                                                            
                                                                                            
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
                                                               
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
dependencies {
                                                                          
    add("autoImplementation", "androidx.car.app:app-projected:1.7.0")
    add("autoImplementation", files("libs/aauto.aar"))
    testImplementation("junit:junit:4.13.2")
                                                              
    implementation("androidx.car.app:app:1.7.0")
    implementation("androidx.lifecycle:lifecycle-common:2.6.2")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")                                                                                 
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")                                                 
                                                                                           
                                                                
                                                                                                
                                                                                  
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

                                               
                                                                                                                     
                                                                             
                                                                                                                        
                                                     
    implementation("com.github.recloudstream.cloudstream:library:v4.8.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
                                                                                     
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
                                                         
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
}
                                                                                                          
kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xskip-metadata-version-check")
                                                                                           
        optIn.add("kotlin.uuid.ExperimentalUuidApi")
    }
}
