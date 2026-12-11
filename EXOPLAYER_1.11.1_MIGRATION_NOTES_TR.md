# ÜmitTV — Media3 / ExoPlayer 1.11.1 geçiş notları

## Platform ve oynatıcı
- Tüm AndroidX Media3 modülleri `1.11.1` sürümüne sabitlendi.
- `minSdk = 26` yapıldı: desteklenen en düşük Android sürümü Android 8.0. Android 6/7 artık desteklenmez.
- FFmpeg çözücüsü `io.put:media3-ffmpeg-decoder:1.11.1+2` olarak güncellendi; Media3 1.11.1 ile aynı sürüm ailesindedir ve Android 8.0+ tabanını gerektirir.
- HLS, DASH, SmoothStreaming, RTSP, RTMP ve Cronet modülleri korunmuştur.
- Donanım çözücü önceliği ve mevcut FFmpeg ses uzantısı kullanımı korunmuştur.

## Tampon ve kurtarma
- Düşük bellek profili: 20 sn hedef alt tampon, 50 sn üst tampon, 1 sn ilk oynatma, 4 sn yeniden tamponlama, 32 MiB hedef yükleme belleği.
- Yüksek profil: 20 sn hedef alt tampon, 70 sn üst tampon, 1.2 sn ilk oynatma, 4 sn yeniden tamponlama, 96 MiB hedef yükleme belleği ve 15 sn geri tampon.
- Mevcut uyarlanabilir ağ profili, takılma algılama ve sınırlı yeniden deneme/kurtarma mantığı korunmuştur.

## Doğrulama durumu
Bu paket kaynak kod geçişidir; doğrulanmış APK değildir. Bu çalışma ortamında Android SDK/Gradle derlemesi ve gerçek cihaz oynatma testi yapılamadı. Dağıtımdan önce CI'da `assembleRelease`/test derlemesi alınmalı ve Android 8, 9, 10+ cihazlarda HLS canlı yayın, VOD, DASH, RTSP/RTMP (kullanılan kaynaklara göre), kanal değiştirme, donanım video çözme ve FFmpeg destekli ses codec'leri test edilmelidir. Eski TV Box'larda gerçek performans, cihaz testleriyle doğrulanmalıdır.
