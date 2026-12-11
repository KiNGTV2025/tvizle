# Derleme hatası düzeltmesi

GitHub Actions çıktısındaki `DecoderTweaks.kt:97:22 Unresolved reference: setOffloadMode` hatası giderildi.

- Media3 1.11.1 ile derlenmeyen `DefaultAudioSink.Builder.setOffloadMode(...)` çağrısı kaldırıldı.
- Telefon ses yükseltme işlemcisi (`PhoneAudioBoostProcessor`) korundu.
- TV/Box cihazlarında varsayılan ses yolu değiştirilmedi.
- Canlı yayın tamponu, HLS/DASH canlı gecikme ayarları ve HTTP veri kaynağı değişiklikleri korundu.

Bu paket kaynak kodudur. Bu ortamda GitHub Actions'ın aynı Android SDK/NDK ve gizli anahtarları bulunmadığından CI derlemesi burada doğrulanmış değildir.
