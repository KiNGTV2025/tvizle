# Mi Box 4 – kayit.txt performans incelemesi (15.12.2026)

## Ölçümden çıkan sonuç
- Android 9 / WebView 138 / 4 çekirdek / 2 GB RAM / Mali-450 MP.
- 317,5 sn testte 444 long task, toplam 137.691 ms; en uzun kare 10.733 ms.
- Tuş→ekran ortalaması 170,1 ms, en kötü 1.820,3 ms.
- Video tarafında düşen kare 0; kayıt, video çözücüsünden çok WebView ana iş parçacığı ve DOM/layout darboğazını gösteriyor.
- En belirgin kaynaklar: global timer throttling katmanları, DPAD sırasında tekrarlanan style/layout sorguları, VOD ResizeObserver/yeniden ölçüm ve IndexedDB görsel önbelleği başlangıç taraması.

## Android ZIP tarafı
- `MainActivity` içindeki native tuş tekrarı filtresi yalnızca `repeatCount > 0` olaylarına uygulanır. Kayıttaki gecikmeli tuş olayları `repeat=hayır` olduğundan bu filtre kök neden değildir.
- Bu nedenle düşük cihaz aralığı 110 ms'ye çıkarılmadı; özgün 90 ms değeri korundu.
- WebView zaten donanım hızlandırmalı, renderer önceliği önemli, `setOffscreenPreRaster(false)` ve kaydırma çubukları kapalı. Bu alanlarda oynatıcı/decoder davranışını riske atacak değişiklik yapılmadı.

## HTML tarafı
Asıl düzeltmeler `tv-izle-umitstream-hizli-v11-deep-perf-fixed.html` dosyasındadır. ZIP'in ana sayfası uzaktan gelen şifreli HTML olduğundan bu dosyanın kullanılan web kaynağına da yayımlanması gerekir.

## Doğrulama sınırı
Bu ZIP içinde ana HTML gömülü değildir. Android SDK/Gradle ortamı olmadan APK derlemesi doğrulanamaz. `kayit.txt` içindeki en uzun `Response.json.then`/uzak sayfa görevleri, kaynağı `(adresi yok: enjekte/eval)` olarak raporlandığı için yalnızca bu kayıttan hangi JSON isteği olduğu kesin belirlenemiyor; HTML tarafında ölçülebilir layout/timer/IDB yükleri azaltılmıştır.
