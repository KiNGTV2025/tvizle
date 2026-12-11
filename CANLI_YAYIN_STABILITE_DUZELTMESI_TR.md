# ÜmitTV – Canlı yayın stabilitesi düzeltmesi

Bu paket, önceki Android 8+ / Media3 1.11.1 / telefon ses DSP V2 kaynaklarının üzerine hazırlanmıştır.

## Değişiklikler
- IPTV HTTP taşıması Cronet yerine `DefaultHttpDataSource` olarak sabitlendi. Amaç, cihazdaki Cronet sağlayıcısı ve callback yürütme farklılıklarının canlı segment isteklerini etkilemesini önlemek.
- HTTP bağlantı zaman aşımı 10 sn, okuma zaman aşımı 15 sn.
- Başlangıç tamponu 2.5 sn, yeniden oynatmaya dönme eşiği 8 sn; minimum tampon 25 sn, maksimum 70/90 sn.
- Geri tampon kapatıldı; canlı IPTV'de gereksiz RAM tüketimi azaltıldı.
- Canlı offset hedefi 12 sn, min 8 sn, max 30 sn. Önceki 5 sn hedefi bazı HLS segment sürelerinde canlı kenarı fazla agresif takip edip yeniden tamponlamayı tetikleyebilirdi.
- Hız uyarlaması 0.97x–1.03x aralığına alındı; ağ kötüleşince daha temkinli davranır.
- HLS 404 segment tekrarları kısa ve sınırlı; 410 için aynı URL üzerinde bekleme döngüsü kaldırıldı.
- Uzun tamponlama kurtarma eşiği 18 sn'den 10 sn'ye, kurtarma soğuma süresi 45 sn'den 30 sn'ye indirildi.
- Ana oynatıcı, harici oynatıcı ve çoklu ekran HLS/DASH yapılandırmaları eşitlendi.

## Önemli test notu
Bu kaynak paketi üzerinde statik değişiklik ve ZIP bütünlük kontrolü yapılmıştır. Bu ortamda Android SDK/Gradle wrapper çalıştırılabilir dosyası bulunmadığından APK derlemesi ve gerçek kanal testi yapılamadı. Yayın sunucusunun segment üretimi, CDN yanıtları ve cihaz dekoderi de sonucu etkiler. İlk 1–2 saniyede durma devam ederse kanal URL'si ve ExoPlayer hata/HTTP kodu gereklidir; sadece tamponu büyütmek kaynak tarafındaki kesintiyi çözemez.
