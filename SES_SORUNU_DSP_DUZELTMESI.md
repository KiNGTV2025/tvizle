# ÜmitTV — Telefon ses seviyesi düzeltmesi

## Önceki denemenin neden yeterli olmayabileceği

Önceki sürüm yalnızca Android `LoudnessEnhancer` efektine güveniyordu. Bu efekt bazı telefon/codec ses yollarında etkisiz kalabilir veya ses oturumu/üretici uygulaması nedeniyle devreye girmeyebilir. Bu nedenle +8 dB hedefi kodda yazsa da duyulan sesin artması garanti değildi.

## Bu sürümde

- Telefonlarda `DefaultAudioSink` içine özel Media3 PCM işlemcisi bağlandı.
- PCM 16-bit ve PCM float örnekleri işleniyor.
- Düşük ve orta seviyeli sesler yaklaşık 2.35x'e kadar yükseltilirken yüksek tepe seviyeleri yumuşak dinamik sıkıştırmayla sınırlandırılıyor.
- Telefonlarda audio offload kapatıldı; aksi halde PCM işlemcisi atlanabilirdi.
- Android TV / TV Box cihazlarında mevcut ses yolu korunuyor.
- Eski `LoudnessEnhancer` yolu kapatıldı; çift kazanç ve cızırtı riski azaltıldı.
- Ortak renderer factory kullanıldığı için ana oynatıcı, tam ekran oynatıcı ve çoklu ekran oynatıcı aynı ses işlem hattını kullanır.

## Test durumu

Kaynak kod statik olarak kontrol edildi ve ZIP bütünlüğü doğrulandı. Bu çalışma ortamında Android SDK/Gradle derleme aracı ve wrapper çalıştırıcısı bulunmadığından APK derlenmedi; gerçek telefonda ses ölçümü yapılmadı. Ayrıca PCM dışı passthrough/harici ses çıkış yollarında bu işlemci uygulanmayabilir. Bu paket, cihaz testi gerektiren kaynak adayıdır; doğrulanmış APK değildir.
