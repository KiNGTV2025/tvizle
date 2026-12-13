## ÜmitTV 33.0

- **Cloudstream (.cs3) desteği.** Üst çubukta (YouTube'dan önce) yeni **ÜmitStream** düğmesi: Store'daki "Eklentiler → CS" repo listesini (Firebase `csRepos`) çeker, repo seç → eklenti kur → sağlayıcıda ara → bölüm seç → ÜmitTV oynatıcısında (ExoPlayer) oynat. Repo linkini elle de ekleyebilirsin (cloudstreamrepo:// de olur).
- Yeni dosyalar: `app/src/main/java/com/umitm0d/tvizle/cs/CsEngine.kt` (repo.json çözme, .cs3 indirme + sha256 doğrulama, PathClassLoader ile yükleme, search/load/loadLinks), `cs/CsBridge.kt` (WebView köprüsü `window.UmitCS`), `com/lagradost/cloudstream3/plugins/Plugin.kt` (eklentilerin türediği Android `Plugin` sınıfı; paket adı değişmemeli).
- `MainActivity`: `UmitCS` köprüsü eklendi; `VideoBridge.load` Cloudstream bağlantılarında eklentinin Referer/User-Agent değerini kullanır.
- `app/build.gradle.kts`: `com.github.recloudstream.cloudstream:library:pre-release` (JitPack) + coroutines; `settings.gradle.kts`: JitPack deposu; `proguard-rules.pro`: eklentilerin bağlandığı kütüphane sınıfları için keep kuralları (APK büyür).
- Sayfa dosyası: `tv-izle-sd-33_0-Cloudstream.html` (31_4 üzerine Cloudstream ekranı eklendi; uzak sayfa adresine bunu yükle).
- `version.txt`: 33.0 (versionCode 3300).

## ÜmitTV 32.5

- Sesli komut: mikrofona basınca "Sizi dinliyorum" modalı, oynatıcı gizliyken (Diziler/Filmler/Keşfet gibi listeler) görünmüyordu; modal oynatıcının (#pw) içindeydi. Dinlerken gövdeye (tam ekranda tam ekran öğesine) taşınıyor. Sayfa dosyası: `tv-izle-sd-31_4-AndroidAuto-IkiPanel.html`.
- `version.txt`: 32.5 (versionCode 3205). Kotlin tarafında değişiklik yok.

## ÜmitTV 32.4

- Liste açılışı (sayfa `tv-izle-sd-31_3-AndroidAuto-IkiPanel.html`): Reco gibi süreli/tokenli listeler artık her açılışta ağdan sıfırdan indirilip beklenmiyor; kayıtlı snapshot'tan anında açılır, yeni liste arkaplanda tek sefer indirilip Worker'da ayrıştırılır ve yayın adresleri ekran yeniden çizilmeden yerinde güncellenir.
- Aynı listeyi art arda açma / aynı URL'yi eşzamanlı indirme engellendi (tek indirme, mevcut yüklemeye katılır). Yarım kalan eski yükleme artık sonradan "Kayıtlı listeler" ekranını açıp arkada yayın sesi bırakamaz.
- `version.txt`: 32.4 (versionCode 3204). Uygulama (Kotlin) tarafında davranış değişmedi; düzeltme sayfa dosyasında.

## ÜmitTV 24.7

- Ses: seviye ayarı yayın sesinde duyulur değişiklik yapmıyordu. Sebep: ExoPlayer çıkışına doğrusal (lineer) genlik uygulanıyordu; kulak sesi logaritmik algıladığı için %72 → %50 gibi düşüşler yalnızca -3/-6 dB idi ve +4.5 dB ses yükseltici farkı daha da örtüyordu. Artık seviye algısal (kare) eğriyle uygulanır: genlik = seviye^1.5, 0'dan büyük her seviyede en az -38 dB: %5 hafif duyulur, %15 ≈ -25 dB, %50 ≈ -9 dB, %72 ≈ -4.3 dB; yalnızca %0/sessiz tam susturur (önceki kare eğri %15 altında sesi tamamen kesiyordu).
- Ses modalı yeniden tasarlandı: tek satırlık, küçük cam kapsül (ikon/sessize al + kaydırıcı + yüzde); TV'de saydamlık efekti yok, daha büyük ve okunaklı.
- Kumanda/telefon SES +/- tuşları basılı tutulunca kademeli (tekrarlı) değişir.
- Çökme (Onvo TV, VOD detay penceresi): afişsiz içerikte `<img src="">`/`img.src=''` atamaları kaldırıldı (boş src sayfanın kendi adresini görsel olarak istiyordu); TV/düşük donanımda detay penceresinin 3B döndürme + uçan afiş animasyonu kapatıldı.
- Çökme kök nedeni (Onvo onvolog.txt): `NATIVE_PREV_EXIT reason=3` = LOW_MEMORY (Android uygulamayı bellek yetersizliğinden öldürüyor), `NATIVE_RENDERER_GONE crashed=false` = WebView renderer'ı bellek baskısıyla öldürülüyor, `TRIM_MEMORY level=15` art arda. Önceki `recreate()` yeni Activity'yi eskisi yok edilmeden kurduğundan iki WebView + iki ExoPlayer aynı anda bellekte kalıyordu.
- Düzeltme (uygulama): renderer kaybında `recreate()` yerine önce Activity kapatılıp 1,2 sn (art arda ise 6 sn) sonra temiz yeniden açılır; `setOffscreenPreRaster(false)`; `onTrimMemory`'de sayfaya `__umitFreeMemory` çağrılır.
- Düzeltme (sayfa, TV/düşük donanım): afişler w342 → w185 (proxy 260×390 → 180×270), afiş ön yükleme (prefetch) kapalı, detay arka plan görseli kapalı, hafif mod kuralları (`vcIsWeak`) TV'de açık; bellek baskısında görünmeyen kartların görselleri boşaltılır.
- Tanılama: açılışta Android'in önceki süreç çıkış nedeni (`NATIVE_PREV_EXIT`: düşük bellek, yerel çökme, ANR…), `NATIVE_TRIM_MEMORY` ve renderer kayıpları güven denetimi olmadan `Download/onvolog.txt`'ye yazılır; kritik bellek baskısında WebView önbelleği boşaltılır.
- `version.txt`: 24.7 (versionCode 2407). Sayfa dosyası: `tv-izle-24_7-premium-ses-modal.html`.

## ÜmitTV 20.3

- Sesli komut: mikrofon tuşuna basınca ses günlüğünü dışa aktarma (dosya okuma, İndirilenler'e yazma, 60 KB JS aktarımı) ana iş parçacığını bloke edip tanımayı geciktiriyordu. Artık önce dinleme başlıyor, dışa aktarma 20 sn sonraya ertelendi.
- Sesli komut: her yeni tuş basışında "üst üste sessiz oturum" sayacı sıfırlanıyor; eski başarısız oturumlar yüzünden tanıyıcının tam sıfırlanıp ~1,3 sn gecikmesi önlendi.
- Sesli komut: hata yolundaki günlük dışa aktarma da ertelendi (sayfanın "tekrar dinliyorum" denemesini geciktirmesin).
- `version.txt`: 20.3.

## ÜmitTV 20.2

- Ses: açılışta sistem medya sesini %90’a çıkaran kod (`raiseSystemVolume`) ve yayın sesine eklenen +7 dB yükseltici (`LoudnessEnhancer`, `boost_mb`) kaldırıldı. Ses artık TV/alıcıda ne ayarlıysa o seviyede kalır. Kumanda SES +/− tuşları uygulama içi seviyeyi (%5 adım) yönetmeye devam eder; varsayılan %100.
- `version.txt`: 20.2 (versionCode 2002).

## ÜmitTV 20.1

- Cihazlar arası devam (telefon ⇄ TV): telefonda izlenen dizi/film TV’de (ya da tersi) kaldığı dakikadan sürdürülür. Kumanda (D-pad) destekli modal; rakam tuşları ve dokunma da çalışır. Eşleştirme: iki cihazda aynı 6 haneli kod (birinde “Yeni kod oluştur”, diğerinde “Kod gir”).
  - Dizi/film otomatik paylaşılır (başlayınca, duraklatınca, 2 dk’da bir). Diğer cihaz boştaysa ya da uygulama yeni açıldıysa “Telefonda izleniyor — Burada devam et” modalı çıkar. Canlı yayın yalnızca “Bu yayını diğer cihazda devam ettir” ile gönderilir.
  - “Burada devam et”e basılınca diğer cihazdaki oynatma otomatik duraklatılır.
  - Girişler: Ayarlar > “Cihazlar arası devam et”, tam ekranda OK (kısa basış) panelindeki “Cihazlar arası devam”.
  - Sunucu: `handoff-worker/` (Cloudflare Worker + KV). Kurulum: `wrangler kv namespace create HO` → id’yi `wrangler.toml`’a yaz → `wrangler deploy`. Sayfadaki `HO_URL` (`umit-handoff-v1` betiği) worker adresiyle aynı olmalı. Kayıtlar 12 saat sonra silinir.
  - Bilinen sınır: dizi bölümü tek parça açılır (sonraki bölüm otomatiği bu cihazda yok).
- Sayfa dosyası: `tv-izle-lowend-v4-pinch-fit-16.html`. `version.txt`: 20.1 (versionCode 2001).

## ÜmitTV 20.0

- Kumanda OK tuşu (tam ekran canlı yayın): kısa basış artık doğrudan kısa yol panelini açar (Favorilere ekle, Kanalı gizle, Kısayollar, çözünürlük); uzun basış favoriyi ekler/çıkarır. Neden: kısa basışı yakalayan `umit-lp-modal`, OK'u sentetik Enter olarak yeniden oynatıyor, gerçek keyup `tvx-script` işleyicisine ulaşmadığı için onun 600 ms'lik uzun basış sayacı iptal olmuyor ve kısa basışta favori değişiyordu. Artık tam ekran canlı yayında OK'u yalnızca `tvx-script` yönetir (`window.__umitFsOkOwn`), kısa basışta `window.__umitLpOpen` paneli açar.
- Güncelleme şeridi (native, `MainActivity.dispatchKeyEvent`): şerit açıkken odak web sayfasına kaçmışsa ilk yön/OK tuşu odağı şeride geri alır; böylece otomatik çıkan şerit kumandayla da "Güncelle / Sonra" olarak kullanılabilir.
- Sayfa dosyası: `tv-izle-lowend-v4-pinch-fit-15.html` (depo kökünde). `version.txt`: 20.0 (versionCode 2000).

## ÜmitTV 19.12

- Hiremco Matrix Pro 4K: kutu model/marka adından TV sayılır (`DecoderTweaks.isTv`); UI modu/leanback bildirmese de TV arayüzü ilk açılıştan itibaren gelir. Kanal geçişinde görünen mobil banner (ilk kumanda tuşuna kadar telefon düzeni) bundan kaynaklanıyordu. Sayfa da TV modunu (body.tv) varsayılan açar, telefon düzeni TV'de hiç tetiklenmez.
- Açılışta siyah ekran + "duraklatıldı": kullanıcı tuşa basmadıkça ilk 30 sn'deki otomatik pause yok sayılıp oynatma sürdürülür (hem native `pause()` hem sayfa).
- Ses: kumanda SES +/−/SESSİZ tuşları uygulama içi ses seviyesini (%5 adım, kalıcı) değiştirir, ekranda "Ses: %NN" yazar. Yayın sesine LoudnessEnhancer ile +7 dB yükseltme eklendi (SharedPreferences `umit_audio/boost_mb`, 0 = kapalı). Açılışta sistem medya sesi %85'in altındaysa %90'a çekilir.
- Takılma: zayıf kutularda tampon 10→20 sn min, devam eşiği 3→4 sn.
- Sayfa dosyası: `tv-izle-lowend-v4-pinch-fit-9.html`. `version.txt`: 19.12.

## ÜmitTV 19.2

- Canlı TV tam ekran kanal listesinde (ızgara görünümü) kartların ~20 px'lik dar dikey şeritlere sıkışması düzeltildi (ONVO / WebView 83 tanı ekranındaki görüntü). Neden: `.chi{max-width:100%}` yüzdesi `#chlist-spacer` genişliğine göre çözülüyordu; spacer daralınca kartlar dolgu kadar (≈22 px) kalıyordu. Sayfa dosyası `tv-izle-lowend-v4-pinch-fit-4.html` (sayfa sürümü 19.2): spacer her zaman %100, ızgara kartları inline `!important` genişlikle sabitlendi, ResizeObserver liste genişliği değişince yeniden ölçüyor, 2 sn'lik bekçi dar kartı fark edip düzeni sıfırlıyor.
- `version.txt`: 19.2 (versionCode 1902). Uygulama (APK) tarafında davranış değişmedi; düzeltme sayfa dosyasında.

## ÜmitTV 19.1

- Tanı ekranı tetikleyicisi değişti: MENU tuşu Mi Box'ta sistemi (uygulama listesini) açıp uygulamadan çıkardığı için kaldırıldı. Yeni gizli dizi: SOL, SOL, SAĞ, SAĞ, YUKARI, YUKARI (6 sn içinde). Sayfa 45 sn içinde hazır olmazsa yine otomatik açılır.
- `version.txt`: 19.1 (versionCode 1901).

## ÜmitTV 19.0

- Geri tuşu bekleme süresi: sayfa hazırsa (yavaş TV) 12 sn, hazır değilse 2,5 sn. 18.7'deki 2 sn, yavaş cihazda uygulamayı gereksiz kapatıyordu.
- Tanı ekranı: kumandada SOL,SOL,SAĞ,SAĞ,YUKARI,YUKARI dizisi (19.1; ya da sayfa 45 sn içinde hazır olmazsa otomatik) → ÜmitTV sürümü, Android, WebView sürümü, RAM, sayfa durumu ve son JS hataları gösterilir. Ekran görüntüsü alınıp gönderilebilir.
- `version.txt`: 19.0 (versionCode 1900).

## ÜmitTV 18.9

- 18.8 derlemesi GitHub'da `string/umit_mic_desc not found` ile kırılıyordu: zip depoya üstüne kopyalanınca silinen `res/xml/umit_mic_access.xml` eski depoda kalmıştı. `umit_mic_desc` metni geri eklendi (kullanılmıyor, APK'ya girmez) ve `build.yml`'e silinen dosyaları (dpi/, byedpi, jniLibs, umit_mic_access.xml, umitdpi_*.list) derlemeden önce temizleyen adım eklendi. Böylece eski `libbyedpi.so` / `libhev-socks5-tunnel.so` dosyaları APK'ya yanlışlıkla girmez.
- `version.txt`: 18.9 (versionCode 1809).

## ÜmitTV 18.8

- Banka uygulamalarının "zararlı yazılım" uyarısı için daha kökten çözüm: erişilebilirlik servisi (`AccessibilityService`) APK'dan TAMAMEN kaldırıldı (manifest kaydı, `umit_mic_access.xml` ve servis sınıfı yok). 18.5'te yalnızca kapalı bırakılmıştı; statik APK taramaları yine de görebilirdi.
- Kumandanın mikrofon tuşu artık `dispatchKeyEvent` ve ASSIST / VOICE_ASSIST niyet yedeğiyle yakalanır (Ayarlar'dan servis açmaya gerek yok).
- `version.txt`: 18.8 (versionCode 1808).

## ÜmitTV 18.7

- Zayıf TV'lerde (ör. ONVO Smart TV, 1.5 GB RAM) 4K/8K yayında arayüzün donması düzeltildi: bu cihazlarda 4K video artık TextureView yerine donanım katmanı (SurfaceView) ile çizilir; TextureView yalnızca Mi Box gibi gerektiren cihazlarda, görüntü ayarı açıkken veya kare hatası algılanınca kullanılır.
- Güvenli açılış: önceki açılışta sayfa "hazırım" demeden kapandıysa (donma) ya da son yayın zayıf cihaz için ağır (>1088p) ise son kanal sayfadan önce başlatılmaz; arayüz önce açılır.
- Geri tuşu: sayfa kilitlenirse 2 sn sonra uygulamadan çıkar; 2 sn içinde 3 kez Geri her durumda çıkış yapar.
- `version.txt`: 18.7 (versionCode 1807).

## ÜmitTV 18.6

- Yayın Bilgisi'nde "Bit Hızı: -0 kbps" düzeltildi: ExoPlayer bilinmeyen bit hızını -1 bildiriyordu, sayfa bunu geçerli sayıp yazıyordu. Native taraf artık negatif değer göndermiyor; sayfa bilinmiyorsa ExoPlayer'ın ölçtüğü gerçek indirme hızını gösteriyor.
- `version.txt`: 18.6 (versionCode 1806).

## ÜmitTV 18.5

- Banka uygulamalarının "zararlı yazılım" uyarısı için düzeltme: Mikrofon tuşu erişilebilirlik servisi (`MicAccessibility`) manifestte varsayılan KAPALI; yalnızca Android TV'de uygulama açılırken etkinleştirilir. Telefon/tabletlerde servis cihazdaki erişilebilirlik listesinde ve paket taramasında görünmez.
- Hiçbir yerden çağrılmayan DPI/VPN kodu ve yerel kütüphaneleri kaldırıldı (`dpi/`, `byedpi`, `libbyedpi.so`, `libhev-socks5-tunnel.so`, `umitdpi_*.list`). Bu ikili dosyalar antivirüs/banka taramalarında "riskware" olarak işaretlenebiliyordu; uygulama davranışı değişmedi.
- `version.txt`: 18.5 (versionCode 1805).

## ÜmitTV 18.3

- Xiaomi Mi Box / Xiaomi TV firmware'lerinde ana yayın yüzeyi ilk açılıştan itibaren TextureView olarak seçilir. SurfaceView overlay'inin WebView altında siyah kalması ve donuk kare geçişlerinin siyaha düşmesi için cihaz bazlı görüntü yolu değiştirildi.
- Mi Box üzerinde donuk kare yakalama TextureView bitmap'i üzerinden yapılır; yeni yayın ilk kareyi üretinceye kadar eski kare üst katmanda korunur.
- Android TV kumanda ses +/- tuşları `STREAM_MUSIC` ses akışına bağlandı; cihazın medya ses seviyesi uygulama oynatımıyla birlikte değişir.
- Erişilebilirlik mikrofon filtresinde `runningAppProcesses` kontrolü kaldırıldı. Bazı TV ROM'larında ayrı servis sürecine eksik süreç listesi dönmesi nedeniyle ön plan tuş filtresinin Google Asistan'a bırakması önlenir; ana Activity'nin senkron ön plan bayrağı esas alınır.
- `version.txt`: 18.3 (versionCode 1803).


## ÜmitTV 18.2

- Kanal geçişinde SurfaceView'in son karesi PixelCopy ile alınmadan önce `stop()` / `clearMediaItems()` ve yeni MediaSource kurulumu ertelenir. Böylece eski kare, yeni yayın ilk karesini üretmeye başlayana kadar ekranda tutulur.
- Native donuk-kare yakalama başarısızsa JavaScript tarafı HTML video/canvas yedeğine geçebilir.
- Android TV kumandalarında `ASSIST`, `VOICE_ASSIST`, `SEARCH`, `MEDIA_PLAY_PAUSE (179)` ve ilgili mikrofon scan code'ları erişilebilirlik servisinde ÜmitTV ön plandayken tüketilir; olay ACTION_DOWN'da uygulamanın kendi SpeechRecognizer'ına iletilir.
- Ön plan bayrağı senkron güncellenir; eski process-importance filtresi nedeniyle Google Asistan'a kaçan tuşlar önlenir.
- `version.txt`: 18.2 (versionCode 1802).

Selamünaleyküm 
## 10.6
- Sesli komut: 2./3. denemede dinlememe düzeltildi. SpeechRecognizer artık her oturum bitince kapatılıyor,
  yeni oturum 350 ms bekleme ile açılıyor, ERROR_BUSY/CLIENT durumunda yerelde otomatik yeniden deneniyor.
- Sayfa tarafı (tv-izle html): çift tetiklenen tuş/tıklama yutuluyor, eski dinleyici tamamen susturuluyor.

## 10.7
- Zaplama: kanal geçişinde oynatma için gereken ilk tampon 2,5 sn → 1,5 sn (düşük donanımda 1 sn → 0,8 sn).
- Sayfa: zap onayından sonra fazladan 70 ms bekleme kaldırıldı; hızlı zaplarken her önizleme kanalının logosu
  indirilip çözülmüyor (tuş sakinleşince bir kez); saat metni ağır Intl biçimleyici yerine hızlı biçimde üretiliyor.

## 10.8
- Anlık güncelleme: sayfa şifreli (.dat) sunulmaya başlayınca "yeni sürüm" şeridi sessizce çalışmaz olmuştu
  (sayfa kendi düz kopyasını okuyamıyordu). Artık sayfa, kendi build numarasını (HTML v<N>) 20 sn'de bir
  version.json'daki build ile karşılaştırıyor. Şerit "Yenile"ye basınca taze sayfa/şifreli blob çekiliyor.
- SecurePage: şifreli blob indirilirken CDN önbelleği atlanıyor (?_=zaman damgası).

## 11.1
- Hızlı açılış (TV box): uygulama açılırken sayfa yüklenmesini beklemeden son canlı kanal ExoPlayer'da hemen başlar
  (sayfa arkada yüklenir, hazır olunca arayüz yayının üstüne yumuşakça açılır). Sayfa aynı kanalı isterse yayın
  yeniden yüklenmeden devralınır. Gerekli sayfa güncellemesi: tv-izle HTML (lastLive / pageReady çağrıları).

## 11.2
- Sesli komut: 1 kez kullanınca mikrofonun/ses tanıma servisinin kilitlenip Google Asistan ve YouTube'da da çalışmaz hale gelmesi (TV box'ı kapatıp açana kadar) düzeltildi.
  SpeechRecognizer artık cancel()+destroy() ile aynı anda ve geri çağrının içinden kapatılmıyor; dinleyici sökülür, cancel gönderilir, destroy gecikmeli yapılır (Google servisinde hayalet oturum kalmaz).
  Servis bağlantısı takılırsa (6 sn içinde hazır olmazsa) oturum temiz kapatılıp yeniden denenir; stopListening sonrası yanıt gelmezse 4 sn'de mikrofon zorla bırakılır.

## 11.3
- Erken başlatma: son kanal açıldıktan sonra "YÜKLENİYOR" ekranının tekrar görünmesi ve arayüzün kasması düzeltildi.
  Arayüz artık sayfa kanal listesini hazırlayıp "hazırım" (pageReady) demeden açılmıyor (eski 2,5 sn'lik zorla açma kaldırıldı;
  yalnızca 25-30 sn'lik güvenlik ağı kaldı). Açılış geçişi alpha animasyonu yerine anında yapılıyor.

## 11.4
- Sesli komut (mikrofon takılması): oturum başlamadan sistem mikrofonu mute/ses modu kontrol edilip onarılıyor; mikrofon henüz açılırken ani durdurma (800 ms'den önce) engellendi.
- Üst üste 3 "ses gelmedi" oturumunda Google'ın kendi ses tanıma penceresi (RecognizerIntent) yedek olarak açılıyor.
- Tanı günlüğü: Android/data/com.umitm0d.tvizle/files/speech_log.txt (giriş cihazları, aktif kayıt sayısı, sessize alınan kayıt, hata kodları). Sorun sürerse bu dosya gönderilsin.
- Sayfa: bip sesi için açılan WebAudio bağlamı bip bitince kapatılıyor.

## 11.5
- Erken başlatma: sayfa artık WebView'i alpha=0 ile gizleyerek değil, şeffaf + içeriği görünmez yaparak arkada yükleniyor.
  (alpha=0 iken Android WebView'i hiç çizmiyor; sayfa animasyon/kare üretemiyor, yükleme ekranı 0%'da takılı görünüyor ve hazır olunca birikmiş iş kasma yapıyordu.)
  Yükleme ekranı yayının üstüne hiç çıkmıyor; hazır olunca arayüz açılıyor ve odak WebView'e veriliyor (kumanda tuşları için).
- Köprüye UmitVideo.isEarly() eklendi (HTML <head> içinden sorulur).

## 16.2
- Gömülü YouTube Pro: ana sayfada gri iskelet kutularında takılma düzeltmesi. Reklam engelleyici/ÜmitTV düğmesi betikleri artık sayfa HTML'ine gömülmüyor (sayfa orijinal YouTube Pro ile aynı geliyor), sayfa yüklenince enjekte ediliyor.
- Araya girilen yanıtlardaki Set-Cookie başlıkları artık CookieManager'a kaydediliyor (YSC/VISITOR_INFO1_LIVE vb. eksikti).
- ytpro betikleri orijinal gibi UA "YTPRO" + önbelleksiz çekiliyor; köprüde getInfo/getVolume/setVolume orijinal YouTube Pro ile aynı değerleri/birimi veriyor.
- Güvenlik ağı: ana sayfa 12 sn sonra hâlâ video bağlantısı göstermiyorsa eklentisiz düz m.youtube.com ile yeniden açılır (6 saat boyunca düz mod hatırlanır). Düz modda da boşsa bağlantı uyarısı çıkar.

## 16.3
- YouTube Pro iskelet ekranı: tanı günlüğü eklendi (İndirilenler/ytpro_log.txt — JS hataları, ağ/HTTP hataları, ytpro indirme sonuçları). Takılırsa bu dosya gönderilsin.
- Güvenlik ağı 8 sn'ye indi ve 3 aşamalı: eklentili → düz m.youtube.com → YouTube çerez/site verisi temizlenip yeniden dene → bağlantı uyarısı (son hata satırıyla).

## 16.4
- Güvenlik ağı artık sayfa yüklenmesi bitmese de çalışır (önceden yalnızca onPageFinished sonrası kuruluyordu; sayfa hiç bitmeyince hiç tetiklenmiyordu). 10 sn.
- Günlüğe ilk 70 istek, ana sayfa indirme süresi/boyutu ve yükleme ilerlemesi eklendi (hangi isteğin takıldığını görmek için).

## 16.5
- YouTube ekranı %70'te takılıp gri iskelet kutularında kalıyordu (eklentili ve düz modda da). Sebep: ÜmitTV ana ekranı arka plana geçerken `WebView.pauseTimers()` çağırıyor; bu çağrı süreçteki TÜM WebView'leri durdurur, YouTube sayfasının ayrıştırma ve JS'i de donuyordu (günlükte JS hatası olmaması bundandı).
- MainActivity.onStop artık YouTube ekranı açıkken zamanlayıcıları durdurmuyor; YouTubeActivity de açılırken/öne gelirken `resumeTimers()` çağırıyor.

## 16.6
- YouTube Pro (gömülü) artık her zaman öncelikli: eski sürümlerin kaydettiği "6 saat düz mod" ayarı silinir, takılma olursa düz moda kalıcı geçilmez; Pro önbellek/veri temizlenerek yeniden denenir.

## 16.8
- YouTube Pro ayar ekranı: Türkçe çeviri, Instagram bağlantısı yerine Telegram (@umitmod, gerçek Telegram logosu), imza "By ÜmitMod", disclaimer/kaynak kodu yazısı silindi.


## 18.0
- Kanal geçişlerinde siyah ekran: donuk son kare artık yavaş yayın çözümleme/yükleme sırasında daha uzun korunuyor; yeni yayın ilk karesi gelmeden kısa zaman aşımıyla kaldırılmıyor.
- Kumanda sesli komut: MediaPlayPause / keyCode 179, TV cihazlarında uygulamanın kendi `toggleVoiceCommand()` akışına yönlendiriliyor; oynat/duraklat ve sistem Asistanı tetiklemesi engelleniyor.

### Mikrofon tuşu – Android TV sistem ayarı

Android'in bazı Mi Box/Google TV sürümlerinde özel Asistan tuşu uygulamalara gönderilmeden doğrudan varsayılan sistem asistanını açar. Bu durumda uygulama kodu tek başına Google Asistan'ı engelleyemez. ÜmitTV ön plandayken tuşu ÜmitTV'ye yönlendirmek için **Ayarlar → Uygulamalar → Varsayılan uygulamalar → Dijital asistan uygulaması** bölümünde cihaz izin veriyorsa ÜmitTV'yi varsayılan asistan seçin; ayrıca **Ayarlar → Erişilebilirlik → ÜmitTV Mikrofon Tuşu** hizmeti açık olmalıdır. Varsayılan asistanı değiştirmek cihaz genelindeki davranışı etkiler.

### Ses seviyesi

Kumandanın ses +/− tuşları Android `STREAM_MUSIC` medya sesini değiştirir. ÜmitTV'nin oynatma sesi cihazın medya ses seviyesiyle birlikte ayarlanır; uygulama içindeki ses kaydırıcısı ayrıca ince ayar olarak kalır.
