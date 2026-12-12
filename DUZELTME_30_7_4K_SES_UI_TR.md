# ÜmitTV 30.7 – 4K ses senkronu ve arayüz akıcılığı

## Uygulanan kaynak düzeltmeleri

- 4K yayında varsayılan görüntü yüzeyi `TextureView` yerine `SurfaceView` oldu. 4K karelerin GPU kompozitine kopyalanması, eski Amlogic/Android 8 TV kutularında arayüzü kilitleyebiliyordu.
- Xiaomi/Mi Box gibi SurfaceView sorunu bilinen cihazlar için TextureView tercihi korundu. `tex4k=on` açıkça seçilirse TextureView kullanılabilir; varsayılan `off`.
- 4K sırasında native oynatıcı durumunun WebView'e gönderilme sıklığı 250/750 ms yerine 1000 ms oldu. Oynatıcı kontrolü ve video çözme döngüsü değiştirilmedi; yalnızca gereksiz JS/UI durum güncellemeleri azaltıldı.
- HTML tarafında 4K durumu algılanınca ağır animasyon, gölge, filtre ve geçişler kapatılıyor; oynat/duraklat ve kanal bilgi arayüzü yoklamaları seyrekleştirildi.
- Canlı HLS/DASH hız telafisi 0.97–1.03 aralığından 1.00 sabit hıza alındı. Böylece oynatıcı canlıya yetişmek için akış hızını değiştirmiyor; 12 saniyelik canlı tampon hedefi korunuyor.
- Ses dekoder adı ve ses tampon underrun olayları tanı kayıtlarına eklendi. Böylece ses kayması tekrarlanırsa donanım/yazılım ses yolu ve tampon besleme gecikmesi görülebilecek.
- Sürüm 30.7 / versionCode 3007 olarak yükseltildi.

## Test ve sınırlamalar

Kaynak değişiklikleri statik olarak gözden geçirildi. Bu çalışma ortamında Gradle wrapper JAR/çalıştırıcısı ve Android derleme ortamı bulunmadığından APK derlenmedi. EXN/Amlogic cihazında 4K yayının gerçek zamanlı ses-görüntü senkronu ve kumanda/UI akıcılığı henüz cihaz üzerinde doğrulanmadı. Bu nedenle paket, cihaz testine hazır kaynak sürümüdür; doğrulanmış APK değildir.
