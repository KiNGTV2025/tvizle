# ÜmitTV – açılış ve derleme optimizasyonları

## Uygulama açılışı ve güncelleme
- Açılış logosu, WebView'in ilk commit/finish olayında kaldırılmıyor; sayfanın `pageReady()` sinyali bekleniyor. Erken TV yayınında ilk kare davranışı korunuyor.
- İlk açılış mevcut şifreli yerel HTML önbelleğini kullanarak hemen yanıt verebiliyor. Güncel sayfa blob'u arka planda alınır ve atomik dosya değişimiyle saklanır.
- Kullanıcı yenileme yaptığında ağdaki yeni blob önceliklidir; ağ erişilemiyorsa eski şifreli önbelleğe geri dönülür.
- Worker anahtar URL'leri sırayla uzun süre beklenmek yerine eşzamanlı denenir; ilk geçerli anahtar kullanılır.
- Başarısız açılışta 20 saniyelik emniyet yolu boş ekran yerine çevrimdışı/yeniden dene ekranını gösterir.
- HTML'deki açılış güvenlik kontrolü `isEarly` fonksiyonunun varlığını değil gerçek dönüş değerini kontrol eder.

## Derleme
- R8, Kotlin 2.4 metadata uyumluluğu için 9.1.29'a sabitlenir. AGP ve Gradle ana sürümleri değiştirilmemiştir.
- Gradle build cache, paralel görevler ve configuration cache etkinleştirilmiştir.
- NDK 27.0.12077973 ve CMake 3.22.1 GitHub Actions önbelleğine alınır; kurulum yalnızca eksikse yapılır.
- Birim testleri, uygulama ve kurulum APK'sı tek Gradle çağrısında çalıştırılır.

## Değişen dosyalar
- `app/src/main/java/com/umitm0d/tvizle/MainActivity.kt`
- `app/src/main/java/com/umitm0d/tvizle/SecurePage.kt`
- `settings.gradle.kts`
- `app/build.gradle.kts`
- `installer/build.gradle.kts`
- `gradle.properties`
- `.github/workflows/build.yml`

HTML tarafındaki ayrı değişiklik `tv-izle-optimized.html` dosyasındadır.

## Doğrulama sınırı
- SecurePage Kotlin kaynak kodu yerel Kotlin derleyicisi ve Android API stub'larıyla kontrol edildi.
- GitHub Actions YAML dosyası YAML parser ile doğrulandı.
- Bu ortamda Android SDK/Gradle yürütücüsü ve `gradlew` betikleri bulunmadığından tam Android derlemesi ve yeni APK üretimi yapılamadı. CI derlemesi tamamlanmadan süre kazanımı ve cihaz davranışı kesinleşmiş sayılmamalıdır.


## 2026-12-14 — Uydu alıcısı tarzı zap / ExoPlayer arayüz hafifletmesi

- Canlı ExoPlayer yayını ekranda tek başına oynarken veya kanal paneli açıkken `setUiQuietMode(true)` ile gereksiz periyodik native durum paketleri WebView'e gönderilmez; gerçek oynatma/tampon/iz değişiklikleri Player.Listener üzerinden anında iletilmeye devam eder. OSD/kumanda kontrolleri görünür olduğunda tek bir güncel durum paketi gönderilir.
- Düşük donanım profilinde 4K TextureView varsayılanı kapatıldı; SurfaceView donanım overlay yolu kullanılır. `tex4k=on/off` açık kullanıcı tercihi ve Xiaomi/Mi Box uyumluluk istisnaları korunur.
- Yayın arayüzü sessizken kısa aralıklı arka plan UI yoklamaları ve EPG ısıtma askıya alınır. Zap listesinde ayrıca satır başına EPG/progress oluşturma ve yeni logo indirme işleri de askıya alınır. Kanal adı/numarası/seçim/favori işlevleri ve sanal liste korunur; panel kapanınca görünür satırlar normal EPG/logo görünümüne döner.
- Dekoratif animasyon/gölge/bulanıklık yalnızca canlı kanal panelinde kapatılır. Decoder sağlık denetimi, ilk kare kontrolü ve takılma kurtarma döngüsü durdurulmaz.
