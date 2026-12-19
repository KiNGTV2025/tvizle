# ───────────────────────────────────────────────────────────────────────────
# ÜmitTV / tvizle — R8 kuralları
# Amaç: (1) build'in kırılmaması (reflection/annotation ile çağrılan sınıfları
# koru), (2) geri kalan HER ŞEYİN adını karart (MT Manager/jadx ile açılsa bile
# a.b.c gibi anlamsız kalsın).
# ───────────────────────────────────────────────────────────────────────────

# Satır numaraları obfuscate sürümde de gerçek dosya adını göstermesin diye
# kaynak dosya adını gizle (crash raporlarında sadece "SourceFile" görünür).
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile

# ── WebView <-> JS köprüleri (MainActivity içindeki SpeechBridge/VideoBridge/
#    GridBridge vb.) — WebView bu metodları JS tarafından reflection ile
#    çağırır; isimleri değişirse "UmitNative.*"/"UmitVideo.*" JS çağrıları
#    sessizce bozulur (video/sesli komut çalışmaz hale gelir).
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.umitm0d.tvizle.MainActivity$VideoBridge { *; }
# GMS Car host resolves this legacy support class reflectively.
-keep class android.support.v4.** { *; }

# ── Android Auto / Car App Library — servis ve şablonlar framework tarafından
#    isimle (manifest + reflection) bulunuyor; kütüphane kendi consumer-rules
#    dosyasını getirir ama proje sınıflarını (CarMainActivity, UmitCarService,
#    UmitCarScreen) açıkça koruyoruz.
-keep class com.umitm0d.tvizle.UmitCarService { *; }
-keep class com.umitm0d.tvizle.UmitCarScreen { *; }
-keep class com.umitm0d.tvizle.CarMainActivity { *; }
-dontwarn androidx.car.app.**

# ── media3 / ExoPlayer — DefaultRenderersFactory, EXTENSION_RENDERER_MODE_PREFER
#    ile FFmpeg ses dekoderini (ve diğer uzantı renderer'ları) sınıf adıyla
#    (Class.forName) arayıp yükler; adı karartılırsa dekoder sessizce bulunamaz.
-dontwarn androidx.media3.**
-keep class androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer { *; }
-keep class androidx.media3.decoder.ffmpeg.FfmpegLibrary { *; }
-keep class androidx.media3.exoplayer.ext.ffmpeg.FfmpegAudioRenderer { *; }
-keep class org.jellyfin.media3.ffmpegdecoder.** { *; }
# NativeVideo.kt: Class.forName("androidx.media3.decoder.ffmpeg.FfmpegLibrary").getMethod("isAvailable")...
-keep class * extends androidx.media3.exoplayer.Renderer
-keep class * extends androidx.media3.exoplayer.audio.AudioSink

# ── Android Keystore / kripto (SecurePage.kt) — Cipher/KeyGenerator Provider
#    tarafından sınıf adıyla aranan algoritma sağlayıcılarını etkilemesin diye
#    javax.crypto ve java.security ağaçlarına dokunma.
-dontwarn javax.crypto.**
-keep class com.umitm0d.tvizle.SecurePage { *; }

# ── Native (.so) köprüsü — JNI, Kotlin "external fun" imzalarını metot adıyla
#    bulur; isim karartılırsa UnsatisfiedLinkError ile çöker.
-keep class com.umitm0d.tvizle.NativeGuard { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# ── FileProvider (manifest'te adı geçiyor; AGP genelde otomatik korur ama
#    garanti olsun).
-keep class androidx.core.content.FileProvider

# ── Genel: enum'ların values()/valueOf() kullanımı bazı kütüphanelerde
#    reflection ile yapılabiliyor.
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ── Parcelable CREATOR alanları (Android framework bunları reflection ile
#    bulur; isim karartılsa bile alan adı CREATOR sabit kalmalı).
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

# ── Release derlemede hata ayıklama log'larını (Log.d/.v) tamamen sil:
#    hem APK'yı küçültür hem de dex içinde kalabilecek açıklayıcı debug
#    metinlerini (akış adresleri, token durum mesajları vb.) azaltır.
#    NOT: updDbg() gibi KENDİ fonksiyonlarınız Log kullanmıyorsa bu kural
#    onları etkilemez; sadece android.util.Log çağrılarını hedefler.
-assumenosideeffects class android.util.Log {
    public static *** v(...);
    public static *** d(...);
}

# ── Daha agresif karartma: paketleri tek bir düz pakette topla, erişim
#    belirleyicilerini (public/private) optimizasyon için gevşet.
-repackageclasses ''
-allowaccessmodification
-overloadaggressively

# Kotlin metadata'sı dex'te kalmaya devam eder (kaldırılamaz) ama onu
# gerektiren bir reflection kullanmıyoruz; yine de coroutines/kotlin runtime
# için standart uyarıları sustur.
-dontwarn kotlin.**
-dontwarn kotlinx.coroutines.**

# ── Android Auto PROJECTION SDK (aauto.aar) ─────────────────────────────────
# 27.5: araçta SİYAH EKRAN düzeltmesi. R8, SDK'nın CarActivity / CarActivityService /
# android.support.car.* sınıflarını yeniden adlandırıp küçültüyordu; Google Play Hizmetleri
# (GMS) araç hostu bu sınıflarla isim/yansıma (reflection) üzerinden konuşuyor. ManOs/HizliTV
# (çalışan) derlemesi küçültmesiz olduğu için sorun yaşamıyordu. Bu kurallar SDK'yı olduğu gibi bırakır.
-keep class com.google.android.apps.auto.sdk.** { *; }
-keep class com.google.android.gms.car.** { *; }
-keep class android.support.car.** { *; }
-keep class android.support.v4.** { *; }
-keep class * extends com.google.android.apps.auto.sdk.CarActivity { *; }
-keep class * extends com.google.android.apps.auto.sdk.CarActivityService { *; }
-keep class com.umitm0d.tvizle.UmitProjectionService { *; }
-keep class com.umitm0d.tvizle.UmitProjectionActivity { *; }
-keep class com.umitm0d.tvizle.CarKeepAliveService { *; }
-dontwarn com.google.android.apps.auto.sdk.**
-dontwarn com.google.android.gms.car.**
-dontwarn android.support.car.**
# SDK'nın tamamı artık korunduğu için, SDK'nın başvurup da projede olmayan (kullanılmayan) sınıfları derlemeyi
# "Missing class" ile kırmasın.
-ignorewarnings


# ── Cloudstream (.cs3) eklentileri ──────────────────────────────────────────
# WatchParty ve benzeri .cs3 eklentileri bu Activity sınıfını doğrudan isimle çözer.
# ÜmitTV MainActivity de bu sınıftan türediği için sınıf/kurucu kesinlikle silinmemeli veya yeniden adlandırılmamalı.
-keep,allowoptimization class com.lagradost.cloudstream3.MainActivity { public <init>(); }
-keepnames class com.lagradost.cloudstream3.MainActivity
# Eklentiler (DEX) çalışma anında yüklenir ve kütüphane sınıflarına İSİMLE bağlanır (reflection/linkage).
# R8 bunları silerse ya da adını değiştirirse eklentiler NoClassDefFoundError ile yüklenemez.
-keep class com.lagradost.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keep class org.jsoup.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.** { *; }
-keep class io.ktor.** { *; }
-keep class org.schabi.newpipe.** { *; }
-keep class dev.whyoleg.** { *; }
-keep class com.ionspin.** { *; }
-keep class me.xdrop.** { *; }
-keep class com.google.gson.** { *; }
-keep class com.umitm0d.tvizle.cs.** { *; }
-dontwarn com.lagradost.**
-dontwarn org.mozilla.javascript.**
-dontwarn org.schabi.newpipe.**
-dontwarn javax.script.**
-dontwarn java.lang.invoke.**
-dontwarn io.ktor.**
-dontwarn dev.whyoleg.**
-dontwarn org.jsoup.**
-dontwarn com.fasterxml.jackson.**

# Eklenti ayar pencereleri bu sınıflara isimle bağlanır.
-keep class androidx.appcompat.** { *; }
-keep class androidx.fragment.** { *; }
-keep class androidx.activity.** { *; }
-keep class androidx.recyclerview.** { *; }
-keep class androidx.constraintlayout.** { *; }
-keep class androidx.lifecycle.** { *; }
-keep class com.google.android.material.** { *; }

# Eklentiler bu arayüz sınıflarını isimle kullanır; R8 üyelerini silerse/sadeleştirirse çöker (NestedScrollView NPE).
-keep class androidx.core.** { *; }
-keep class androidx.customview.** { *; }
-keep class androidx.coordinatorlayout.** { *; }
-keep class androidx.drawerlayout.** { *; }
-keep class androidx.viewpager.** { *; }
-keep class androidx.viewpager2.** { *; }
-keep class androidx.cardview.** { *; }
-keep class androidx.transition.** { *; }
-keep class androidx.vectordrawable.** { *; }
-keep class androidx.collection.** { *; }
-keep class androidx.swiperefreshlayout.** { *; }
