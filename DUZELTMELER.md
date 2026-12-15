# ÜmitTV / ÜmitStream düzeltmeleri

## 37.0 — "Yağ gibi" izleme modu (yayın açıkken arayüz hafif, kumanda seri)

Şikâyet: ExoPlayer yayını açıkken kanal listesinde gezinirken yayın kasıyor, zap yavaş/tutuk. Kök neden ölçümle (Chromium + 4× CPU kısma, 400 kanallı liste, ExoPlayer köprüsü taklit edilerek) bulundu:

- Tam ekran canlı yayında her tuş ~60-120 ayrı pencere dinleyicisinden geçiyordu (zap'ta tuş başına 124, listede 58 çağrı). Dinleyicilerin çoğu (modal/odak/sanal klavye/ayarlar yamaları) her tuşta `querySelectorAll`, `getComputedStyle`, `scrollTop` okuyup zorunlu stil+yerleşim hesabı yapıyor, şeffaf WebView de SurfaceView üzerinde her tuşta yeniden birleştiriliyordu.
- Her zap'ta yerel köprü `emptied` x3, `resize` x3, `canplay` x2 olayı atıyor; 12+ dinleyici aynı değerleri DOM'a tekrar tekrar yazıyordu (zap başına ~200 DOM değişikliği).
- Her kanalda `markActive()` tüm ata zincirini tarıyor (`getComputedStyle` + `clearAncestors`), `startNative` sonunda `pushRect(true)` DOM yazımlarının ortasında zorunlu yerleşim yapıyordu.
- Her `focusin`'de `umit-noscroll-shell-js` scrollTop okuyup zorunlu yerleşim yaptırıyordu (TV'de `#app/#vodview` zaten `overflow:clip`).
- Ağ rozeti (`upd`) yayın açıkken saniyede bir 5 `getBoundingClientRect` + 4 `getComputedStyle` çalıştırıyordu.
- Native taraf her 250 ms'de `evaluateJavascript` ile durum yazıyor, sayfada her seferinde ~12 `timeupdate` dinleyicisi çalışıyordu.

Yapılanlar:

- **HTML** (`tv-izle-umitstream-hizli-v11-yagfisi.html`): sayfanın İLK betiği `umit-wm-core`: (1) liste kapalı, kontrol odaksız, tam ekran canlı izlemede Yukarı/Aşağı/Kanal+/Kanal-/PageUp/PageDown doğrudan `nextCh()/prevCh()` çağırır, arada hiçbir dinleyici çalışmaz; (2) kanal listesinde hızlı basış/basılı tutmada kaydırma motoru (`__chHoldKey`) tuşu ilk dinleyici olarak işler. Koşullar tutmazsa olay eskisi gibi tüm zincirden geçer; kumanda etkinlik izleyicileri (`__umitMarkInput`) korunur.
- `markActive(true)` hızlı yeniden giriş, `startNative` rect okuması kareye ertelendi, `ev()` tekrar eden `emptied/resize/canplay` olaylarını birleştirir, canlıda `timeupdate/progress` ~2/sn, `umit-noscroll-shell-js` TV/lite'ta `focusin` okuması yapmaz, ağ rozeti konumu yalnızca geometri değişince hesaplanır.
- **Kotlin** (`NativeVideo.kt`): `pushState(fromTick)` — tik kaynaklı durum bildirimi, durum/kalite/boyut değişmedikçe canlıda ~1 sn, VOD'da ~0,5 sn aralıkla WebView'e yazılır; olay kaynaklı çağrılar (seek, oynat/duraklat, durum değişimi) anında gider. İlk kare/4K/watchdog denetimleri 250 ms'de kalır.
- **Çökme düzeltmesi (WatchParty / `NoClassDefFoundError: androidx.appcompat.app.AppCompatActivity`)**: Cloudstream eklentileri `Application`'a `ActivityLifecycleCallbacks` kaydeder; WatchParty'nin dinleyicisi uygulamanın kendi `YouTubeActivity.onResume`'unda ÜmitTV'de olmayan `AppCompatActivity`'ye başvurup ana iş parçacığında uygulamayı düşürüyordu. Yeni `UmitApp` (manifestte `android:name=".UmitApp"`) eklenti sınıf yükleyicisinden gelen dinleyicileri `Throwable` yakalayan sarmalayıcıyla kaydeder (uygulama/kütüphane dinleyicilerine dokunmaz). Ek olarak `CsEngine.loadFile` yalnızca CloudStream arayüzüne bağlı `com.phisher98.WatchParty.*` eklentisini yüklemeyi reddeder ve dosyasını siler (kurulu olan da bir sonraki açılışta temizlenir).
- Sürüm 37.0 (`version.txt`, `app/build.gradle.kts` varsayılanı, versionCode 3700).
- Ölçüm (4× CPU kısma, göreli): zap'ta tuş işleyici çağrısı 992→8 (8 basış), liste gezintisinde 1759→279 (30 basış); liste gezintisi ana iş parçacığı yükü ~%14, zap ~%14, boşta izleme ~%27 azaldı; zap başına DOM değişikliği ~%12 azaldı. Gerçek cihaz kare süresi ölçülmedi.
- Kotlin burada derlenemedi; CI derlemesiyle doğrulanmalı. HTML ayrıca sunucuya (REMOTE_URL) yayımlanmalı.

## 36.2

- ÜmitStream toplu eklenti kurulumu hızlandı ve kurulum sırasında kanal değiştirme (zap) kasması azaltıldı. `CsEngine.install`: indirme `loadLock` dışına alındı (paralel), yalnızca dex yükleme kilit içinde sıralı; kurulum thread'i düşük önceliğe (THREAD_PRIORITY_BACKGROUND) alınıp iş bitince eski önceliğine döner; aynı sürüm + aynı hash zaten yüklüyse tekrar indirilmez; indirme doğrudan geçici dosyaya yapılır (fazladan kopya yok), tampon 64 KB.
- HTML tarafında `bulkInstall` 3 paralel kurulum yapar, buton yazısı en çok ~4/sn güncellenir (HTML ayrıca sunucuya yayımlanmalı).
- Sürüm 36.2 (`version.txt`, `build.gradle.kts` varsayılanı, versionCode 3602).
- Kotlin burada derlenemedi; CI derlemesiyle doğrulanmalı.

## 35.2

- Arka plandan dönünce / "Yenile" sonrası ses geliyor ama görüntü gelmiyordu; PiP'e geçince mini oynatıcı saydam kalıyordu. Eski denetimler yalnızca ilk kare hiç gelmediyse çalışıyordu (`firstFrame` zaten true olduğundan atlanıyordu). `NativeVideo` içine dekoder sayacıyla kare akışını ölçen bekçi (`ensureVideoOutput`) eklendi: kare yoksa önce yüzey yeniden bağlanır, sürerse çözücü sıfırdan kurulur (3 sn sonra TextureView yedeği). Bekçi ön plana dönüş, sayfa yenileme (`onPageFinished`), çoklu ekran/PiP dönüşü ve PiP giriş/çıkışında çalışır.

## 35.1

- Kaynak seçim ekranı geç geliyordu: `CsEngine.links()` tüm çıkarıcıların bitmesini (en fazla 35 sn) bekliyordu. Artık ilk link geldikten 1,2 sn sonra toplanan liste döndürülür, kalan çıkarıcılar iptal edilir.

Bu kaynak pakette aşağıdaki değişiklikler uygulanmıştır:

- ÜmitStream sağlayıcı seçimi, dikey kaydırılabilir bir açılır çekmeceye taşındı. Seçili sağlayıcı adı gösterilir; TV kumandasıyla gezinme ve geri tuşuyla çekmeceyi kapatma desteklenir.
- Repo eklenti kurma/kaldırma akışında eklenti kimliği tek kurala bağlandı. `internalName` boşsa Android tarafındaki `safeName(name)` kuralı kullanılır. Böylece seçilenleri kur/kaldır işlemleri aynı eklenti kimliğini hedefler.
- Toplu kaldırma sıralı çalışır; her eklenti için başarı/hata sayılır, işlem sonunda kurulu eklenti listesi yeniden okunur. Kaldırma öncesi onay ve işlem sürerken yinelenen çağrı engeli vardır.
- CS3 bağlantılarında eklentinin verdiği Referer ve HTTP başlıkları yerel oynatıcıya aktarılır. HLS/DASH tür bilgisi URL uzantısından bağımsız kullanılır.
- CS3 `DrmExtractorLink` meta verileri (DRM UUID, ClearKey KID/key, lisans URL'si ve anahtar isteği parametreleri) standart Media3 DRM oturumuna aktarılır. HLS AES şifreleme ve lisans sunucusuyla kullanılan DRM türleri, cihaz/codec ve sağlayıcı desteği ölçüsünde işlenir. Koruma/erişim kontrolü atlatılmaz.

## Kontrol durumu

- ÜmitStream JavaScript bloğu `node --check` ile sözdizimi kontrolünden geçti.
- Kotlin kaynakları, Android/Media3 bağımlılıkları bu çalışma ortamında olmadığı için tam derlenemedi. `kotlinc` denetiminde Kotlin sözdizimi/parse hatası bulunmadı; Android API ve Gradle derlemesi ayrıca yapılmalıdır.
- Proje, CI yapılandırmasındaki Gradle 8.13, Android SDK 36, NDK 27.0.12077973 ve CMake 3.22.1 ortamıyla derlenmelidir. İmzalama ve HMAC değerleri kaynakta tutulmaz; CI ortam değişkenleriyle verilmelidir.

## HTML sayfası

`umitstream-fixed.html`, yüklenen HTML dosyasının güncellenmiş sürümüdür. Uygulamanın ana sayfası uzaktan şifreli sayfa mekanizmasıyla alındığı için bu HTML'nin kullanılan web sayfası/deployment kaynağına da yayımlanması gerekir; yalnızca APK kaynak koduna eklemek sayfayı otomatik değiştirmez.

## 36.1 (açılış hızı, kumanda odağı)

- Film/dizi de "uydu alıcısı" gibi açılır: sayfa `lastVod` ile bildirir, yerel taraf konumu `onPause`'da kaydeder; sonraki açılışta `earlyStart` ExoPlayer'ı kaldığı dakikadan sayfa yüklenmeden başlatır (yalnızca TV; canlıdaki gibi).
- Açılış zaman aşımı: şifreli sayfa hâlâ iniyor/çözülüyorsa 20. saniyede "Sunucuya ulaşılamadı" ekranına düşmez, en çok 45 sn daha bekler.
- Not: Kotlin burada derlenemedi; CI derlemesiyle doğrulanmalı. HTML tarafı (`tv-izle-umitstream-hizli.html`) sunucuya yayımlanmalı.
- Baseline profile (`app/src/main/baseline-prof.txt`) + `profileinstaller`: ilk kurulumda sıcak yollar AOT derlenir; Vavoo APK'sındaki `assets/dexopt/baseline.prof` ile aynı yaklaşım.
- `UiScale`: TV'de cihaza göre otomatik yoğunluk (boyut) ayarı kaldırıldı (zaten varsayılan kapalıydı).
- Yerel hızlı kanal çubuğu (TV, erken başlatma sürerken): kumandada Yukarı/Aşağı (veya CH+/CH−) = kanal değiştir, OK = yerel kanal listesi, Geri/Sol = arayüzü aç. Eskiden bu tuşlar henüz hazır olmayan boş WebView'i açıyordu. Kanal listesi sayfadan (`umitNativeChPush` → `UmitVideo.chList`) bir kez alınıp `filesDir/ch.json` içine yazılır; ilk kullanım için sayfanın bir kez tam yüklenmesi (yaklaşık 15 sn) gerekir. Yerelde seçilen kanal sayfa hazır olunca `umitPlayByUrl` ile sayfaya aktarılır; sayfanın eski "son kanal" yüklemesi bunu geri almaz.
- Kotlin derlenemedi (yalnızca gözle kontrol); CI derlemesiyle doğrulanmalı.
- Player'da kumanda odağı (HTML): odaklanan Oynat/Duraklat düğmesi, vurgu rengi açık temalarda siyah daireye dönüşüp ikon görünmez oluyordu (arka plan ve ikon aynı `--fc-on` rengini alıyordu). Düğme artık vurgu rengiyle (`--fc`) doldurulur, ikon `--fc-on` ile çizilir; üst satırdaki küçük düğmelerde (genişlet, kontroller) aynı düzeltme uygulandı.
- Sürüm 36.1 (`version.txt`, `build.gradle.kts` varsayılanı).
