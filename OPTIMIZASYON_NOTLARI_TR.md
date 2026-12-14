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

## 3.04 – açılış, son kanal ve odak düzeltmeleri
- `MainActivity.kt`: 20 sn'lik sabit "çevrimdışı" kararı kaldırıldı. Sayfa gelmeye başladıysa logo kalkar ve sayfanın kendi yükleme ekranı görünür; sayfa hiç başlamazsa 45 sn sonra çevrimdışı ekran açılır.
- HTML: `umitInstantStart()` artık son 3 gün içinde sunucuda doğrulanmış üyeye ön izin verir (`umit_member_ok_at`). Doğrulama arka planda sürer; ret gelirse `umitMemberBlock` yayını durdurur. Doğrulama ekranı bu durumda hiç gösterilmez.
- HTML: `umit-focus-final` ile tek odak dili. Odaktaki öğe beyaz dolgu, koyu ikon/yazı ve siyah/beyaz çift halka olur. Seçili/oynayan öğe tema rengini korur.
- Doğrulama sınırı: Android derlemesi yapılmadı; HTML odak kuralları headless Chromium'da hesaplanmış stille doğrulandı, TV kutusunda gerçek cihaz testi gerekir.

## 3.04 – Çızırtısız %200 ses (Wuffy benzeri)
- Wuffy Player 3.5.7, ijkplayer oynatıcı oturumuna Android `LoudnessEnhancer` (sistem ses efekti, `setTargetGain`) takıyor. Bizde aynı iş PCM'de `UmitBoostProcessor` ile yapılıyor; böylece cihazın efekt desteğine bağlı değil.
- Çızırtı nedeni: eski 5 ms'lik "tepe yakalayan" sınırlayıcı kazancı her tepede aniden kısıp 150 ms'de bırakıyordu. Kazanç her tonun periyodunda oynadığı için harmonik bozulma doğuyordu. Ayrıca tablette sistem `LoudnessEnhancer` (+10 dB) PCM yükseltmesinin üstüne biniyordu.
- Yeni `UmitBoostProcessor`: 8 ms ileri bakışlı kayan-minimum + kayan-ortalama sınırlayıcı. Tepede aşım matematiksel olarak imkânsız, sert kırpma devreye girmez. Bırakma 180 ms.
- RMS tabanlı ek kazanç artık TV kutusunda da var (üst sınır 3x, el cihazlarında 6x); yalnızca sessiz yayınları yükseltir. Hedef seviye -11.7 dBFS'ten -14 dBFS'e indi ve sessizlik tabanı -44 dBFS'ten -40 dBFS'e çıktı. Böylece hışırtı şişmesi azalır.
- `NativeVideo.syncEnhancer`: tablet sistem kazancı yükseltme arttıkça sıfıra iner. `setBoost` bunu anında uygular.
- Ölçüm (tools/boost_sim, Python'da aynı algoritma; Kotlin derlenmedi): 0,9 genlikli 440 Hz sinüs %200'de harmonik bozulma eski -46,8 dB, yeni -114 dB; tepe her iki durumda 0,98'i aşmıyor. %100'de kazanç tam 0 dB.
- Doğrulama sınırı: Kotlin derleyicisi ve cihaz yok. Derleme ve TV kutusunda kulakla test gerekir.
