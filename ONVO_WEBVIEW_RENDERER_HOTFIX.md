# ÜMİT TV – ONVO WebView renderer hotfix (Android kaynak paketi)

Bu paket, verilen `tvizle-main` kaynak ZIP'i üzerine Android tarafında sınırlı bir bellek/renderer ayarı uygular.

## Değişiklik

`app/src/main/java/com/umitm0d/tvizle/MainActivity.kt` içinde:

- `WebView.setRendererPriorityPolicy(RENDERER_PRIORITY_IMPORTANT, false)` çağrısı
- `setRendererPriorityPolicy(RENDERER_PRIORITY_IMPORTANT, true)` olarak değiştirildi.

Böylece WebView görünür değilken renderer'ın önemi düşürülebilir. Bu, düşük RAM'li TV cihazlarında arka planda görünmeyen WebView renderer'ının gereksiz yere yüksek öncelikte tutulmasını önlemeye yardımcı olabilir. Görünürken renderer önemli kalır.

Mevcut `onRenderProcessGone` toparlanma mekanizması korundu; kaynakta zaten bulunuyordu. `onTrimMemory` bellek baskısı davranışı da korundu.

## APK derleme

Bu ZIP bir Android Studio/Gradle kaynak projesidir; içinde hazır APK bulunmuyordu. Kaynakta `gradlew` wrapper betiği de bulunmuyor. Projenin `.github/workflows/build.yml` dosyası GitHub Actions üzerinde Gradle 8.13, JDK 17, Android NDK 27.0.12077973 ve CMake 3.22.1 ile `assembleAutoRelease` çalıştırıyor. İmzalı release APK üretimi için GitHub depo secrets'ları (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `APP_HMAC_SECRET`, `RELEASE_TOKEN`) gerekir.

Sürüm `version.txt` içinde 25.9 olarak bırakıldı; sürüm numarası ve otomatik güncelleme davranışı sahibinin yayın planına göre artırılmalıdır.

## Sınırlar

- Bu ortamda Android SDK/NDK ve release keystore olmadığı için APK derlenmedi ve imzalanmadı.
- Değişiklik gerçek ONVO cihazında henüz doğrulanmadı.
- Bu Android ayarı, HTML içindeki `Maximum call stack size exceeded` hatasını tek başına düzeltmez. Önceki HTML hotfix ayrıca yayınlanmalıdır.
