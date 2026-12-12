# ÜmitTV 30.5 – 4K yayın düzeltmesi

Bu sürüm, 30.4 kaynakları üzerinde iki oynatma sorunu için düzeltme içerir:

1. TV/TV box cihazlarında varsayılan 1080p sınırı kaldırıldı. 4K/2160p varyantı, cihazın MediaCodec yetenekleri izin verdiğinde seçilebilir. Kullanıcının açıkça kaydettiği 360–1080p kalite sınırı korunur.
2. İlk donanım dekoderi kare üretemediğinde yazılım dekoderine geçiş artık gerçekten yazılım dekoderini önceliklendirir. Önceki `hwOnly=true` filtresi, `rebuildSoftware()` çağrısının da yalnız donanım dekoderlerini listelemesine neden oluyordu.

4K'da gerçek kare kaybı tespit edilirse mevcut `guard4k()` adaptif olarak 1080p'ye düşürme korumasını sürdürür. Bu nedenle cihazın desteklemediği bir 4K format zorla oynatılmaz.

## Değişen dosyalar
- `app/src/main/java/com/umitm0d/tvizle/DecoderTweaks.kt`
- `app/build.gradle.kts` (varsayılan sürüm 30.5 / 3005)
- `version.txt`
- `tv-izle-sd (3).html` (native oynatıcı için otomatik 1080p tavanı kaldırıldı; açık kullanıcı tercihi korunur)

Not: Bu paket kaynak kodu ve güncellenmiş HTML içerir. Bu çalışma ortamında Gradle kurulu olmadığı için imzalı APK derlemesi yapılmadı.
