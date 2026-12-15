# TV Box hafifletme paketi

Bu kaynak paketi, Android TV / TV Box cihazlarında arayüz ve video oynatma yükünü azaltmaya yönelik değişiklikleri içerir.

## Yapılan değişiklikler

### HTML / WebView
- Native `setInterval` ve `MutationObserver` davranışı korunur; bunları değiştirmeye çalışan ama erken tanımlı koruma nedeniyle zaten çalışmayan global sarmalayıcılar ve bunlara bağlı gereksiz yoklama döngüleri kaldırıldı.
- Lite profilinin animasyon uyumluluk işlevi ve kullanıcı aç/kapat seçeneği korundu.
- Düşük cihaz algılama, kumanda etkinliği, klavye, odak ve kanal gezinme API'leri korundu.
- TV Box'ta poster/görsel işlenmesi `decoding=async`, `loading=lazy`, düşük öncelik ve aynı görseli tekrar taramama ile hafifletildi.
- Düşük cihazlarda efekt azaltma CSS'i (gölge, filtre, blur, animasyon) tek seferlik boşta zamanında uygulanıyor; üç kez tam stil taraması yapılmıyor.

### Android / ExoPlayer
- Yalnız düşük kapasiteli profilde ana oynatıcı tampon hedefi 64 MB'tan 32 MB'a indirildi; tampon süresi ve geriye dönük saklama azaltıldı.
- Ana oynatıcıda cihaz profiline bağlı otomatik çözünürlük tavanı kaldırıldı. Kaynak 4K ise ve cihazın donanım kod çözücüsü destekliyorsa 4K seçilebilir; ağ koşullarında ExoPlayer adaptif kaliteyi yine yönetir. Açık kullanıcı çözünürlük tercihi varsa uygulanır.
- Çoklu görüntü modunda düşük cihazlar için hücre başına tampon hedefi 8 MB olarak korunur; yapay 480p/720p çözünürlük tavanı kaldırıldı. Aynı anda birden fazla yüksek çözünürlüklü akışın donanımı zorlayabileceği unutulmamalıdır.

- 4K kare kaybı algılandığında otomatik 1080p'ye kilitleyen koruma devre dışı bırakıldı; çözünürlük otomatik olarak aşağı zorlanmaz.

## Korunan davranışlar

- Yayın URL'si, HLS/DASH kaynak çözümleme, istek başlıkları ve hata tekrar politikası değiştirilmedi.
- Kumanda tuşları, klavye, kanal geçişi ve yayın kurtarma akışlarının iş mantığı değiştirilmedi.
- Düşük cihaz olmayan telefon/TV profillerindeki ExoPlayer tampon ve çoklu ekran çözünürlük ayarları korunuyor.

## Doğrulama ve sınırlar

- Değiştirilen HTML JavaScript blokları Node.js sözdizimi kontrolünden geçirildi.
- Android tarafında kaynak değişiklikleri gözden geçirildi; ancak bu çalışma ortamında Gradle komutu, Gradle Wrapper JAR'ı ve Android SDK bulunmadığından APK derlemesi yapılamadı.
- Fiziksel TV Box testleri (özellikle 1–2 GB RAM'li cihazlar), uzun süreli canlı yayın, kanal değişimi, 2/4 ekran ve VOD testleri yapılmalıdır. Tamponu kısaltmak düşük bellek kullanımına yardım eder; zayıf veya dalgalı ağda yeniden tamponlama riskini artırabilir.

## Geri alma

Önceki HTML dosyasını ve orijinal `37.6-vod-kare-zamanlama-duzeltildi.zip` arşivini saklayın. Bu pakette değişen ana Android dosyaları `ExoConfig.kt`, `DecoderTweaks.kt` ve `GridVideo.kt` dosyalarıdır.


## 1 GB RAM Allwinner için ek UI yaması (2026-12-15)
- `MainActivity.withSpeechShim()` artık düşük RAM + TV/Allwinner tespitinde Lite sınıflarını `<head>` içine, sayfanın kendi JavaScript kodlarından önce ekler. `onPageFinished` beklenmez.
- HTML dosyasına aynı erken profil için tarayıcı tabanlı yedek algılama eklendi.
- `umit-lowend-cssslim-v3` adlı CSSOM tarayıcısı kaldırıldı: bu kod DOMContentLoaded sonrasında tüm stil sayfalarını ve kurallarını dolaşıyordu; 1 GB RAM cihazlarda ana iş parçacığını duraklatma riski vardı. Var olan düşük cihaz CSS profili korunmuştur.
- Video çözünürlüğü/4K seçimi, ExoPlayer decoder seçimi, HLS/DASH ve ağ tamponu ayarları bu UI yamasında değiştirilmedi.
- Doğrulama: HTML JavaScript sözdizimi kontrolü ve ZIP bütünlük kontrolü yapılmıştır. Android APK derlemesi ve fiziksel Allwinner test cihazı doğrulaması bu ortamda yapılmamıştır.

## Dağıtım notu
Android `MainActivity` ana sayfayı `REMOTE_URL` üzerinden sunucudan alır; ZIP içindeki HTML, canlı sunucudaki içeriği kendiliğinden değiştirmez. HTML değişikliğinin tüm kullanıcılara yansıması için sunucuda kullanılan asıl sayfa/blob da güncellenmelidir.
