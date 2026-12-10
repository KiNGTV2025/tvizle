# ÜMİT TV – Otomatik çökme raporlama

## Çalışma şekli
- Uygulama açılırken önceki oturumun `running` kaldığı görülürse beklenmedik kapanma raporu oluşturulur.
- Native yakalanmamış istisnalar uygulama özel alanına anında `umit_crash_pending.json` olarak yazılır.
- Her çökme/renderer/beklenmedik kapanma raporunun okunabilir TXT kopyası ortak depolamada `Download/Ümittv/umit-crash-YYYYMMDD-HHMMSS.txt` konumuna kaydedilir (Android 10+ MediaStore kullanır; geniş depolama izni istemez).
- WebView renderer kapanması ve JavaScript konsol hataları oturum olay zaman çizelgesine eklenir.
- Sonraki açılışta bekleyen rapor `https://sorun.umittv.workers.dev/report` adresine arka plan iş parçacığında gönderilir.
- Worker başarılı `{ "ok": true }` yanıtı verene kadar rapor cihazda tutulur ve sonraki açılışlarda yeniden denenir.
- Kullanıcıdan düğmeye basması veya tanılama ekranını açması istenmez.

## Cloudflare Worker secrets
Worker'da şu secret'lar tanımlı olmalı:
- `BOT_TOKEN`
- `CHAT_ID`

Worker kodu proje kökündeki `../worker.js` teslim dosyasıdır. Cloudflare Worker `sorun` için deploy edin ve secret'ları `wrangler secret put` ile girin.

## Kapsam / sınırlar
- Native uncaught exception ve WebView renderer kaybı doğrudan yakalanır.
- Android'in uygulama sürecini bellek baskısı nedeniyle öldürmesi gibi yakalanamayan sonlandırmalar, bir sonraki açılışta önceki oturumun `running` kalmasından anlaşılır ve `unexpected_process_exit` olarak raporlanır. Bu her zaman kesin crash kanıtı değildir; kullanıcı uygulamayı zorla kapatmış da olabilir.
- Elektrik kesintisi, cihazın uzun süre yeniden açılmaması veya ağ olmaması durumunda rapor ancak uygulama yeniden açılıp internete bağlanınca gönderilebilir.
- Gönderim kuyruğu uygulamanın özel depolamasında tutulur; kullanıcı tarafından görülebilen rapor kopyaları `Download/Ümittv` klasörüne kaydedilir. Telegram bot token'ı APK'ya eklenmez.
- Raporlar cihaz modeli, Android/WebView sürümü, RAM özeti, hata/stack trace ve son olayları içerir.
- Güvenilir üyelik sayfası, Firebase oturumundan yalnızca UID değerini ve kullanıcı kaydındaki kullanıcı adı/paket alanlarını yerel köprüye iletir; üyelik durumu (aktif/engelli/onaysız) rapora eklenir.
- Firebase refresh token, ID token, parola, e-posta, Xtream kullanıcı adı/şifresi ve yayın listesi URL'leri rapora eklenmez. Üye kimliği uygulamanın özel SharedPreferences alanında saklanır; oturumdan çıkışta temizlenir.

## Doğrulama
Bu ortamda Gradle wrapper/Gradle çalıştırılabilir dosyası bulunmadığından APK derlemesi ve gerçek TV/Telegram uçtan uca testi yapılamadı. Worker JavaScript sözdizimi ayrıca kontrol edilmelidir; deploy sonrası `GET /` sağlık kontrolü ve kontrollü test raporu gönderimi yapılmalıdır.

## Üyelik kimliğinin bağlanması
- Android tarafında `UmitCrash` JavaScript köprüsü yalnızca uygulamanın güvenilir ana sayfasından çağrı kabul eder.
- Web sayfası Firebase kullanıcı kaydı doğrulandığında UID'yi ve varsa kullanıcı adı/paket etiketini gönderir. Desteklenen olası alan adları: `username`, `userName`, `displayName`, `fullName`, `memberName`, `name`; paket için `packageName`, `package`, `planName`, `plan`, `subscriptionPlan`, `membershipPlan`, `tariff`.
- Kullanıcı adı/paket alanı veritabanında farklı adla tutuluyorsa Telegram raporunda bu alan `-` görünür; UID ve üyelik durumu yine gönderilir. Gerçek Firebase alan adları doğrulanmadan yeni alan adı varsayılmamalıdır.
- Güncellenmiş web kaynağı `web/tv-izle-watchnext-optimized.html` içindedir. APK, sayfayı güvenli/şifreli Worker akışından aldığı için bu HTML'nin kullanılan web dağıtımına da aktarılması gerekir; yalnızca APK ZIP'ini derlemek web sayfasındaki köprü kodunu canlı sunucuya kendiliğinden yüklemez.
