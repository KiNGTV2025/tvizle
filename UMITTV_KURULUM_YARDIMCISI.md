# ÜmitTV Kurulum Yardımcısı

Bu depo artık iki APK üretir:

- `UmitTV.apk`: Android Auto (`autoRelease`) varyantı.
- `UmitTV-Kurulum.apk`: ÜmitTV APK'sını içine gömen kurulum ve tanılama yardımcısı.

## GitHub Actions

Mevcut `Build APK` workflow'u ikisini de aynı sürüm numarası ve aynı release keystore ile derler. Kurulum yardımcısı derlenirken `:app:assembleAutoRelease` çıktısı otomatik olarak `installer/src/main/assets/app.apk` konumuna kopyalanır; bu APK'yı depoya elle koymak gerekmez.

GitHub Actions artifact'inde iki APK birlikte bulunur. `tvizle-releases` deposundaki sürüm yayınında da `UmitTV.apk` ve `UmitTV-Kurulum.apk` birlikte eklenir.

## Kurulum yardımcısı

Yardımcı, ManOsKurulum kaynaklarındaki klasik Android paket yükleyicisi, Shizuku ve root seçeneklerini ÜmitTV paketine uyarlayarak kullanır. Kurulum kaynağı bilgisini okuyup cihaz tanılama raporu üretir. Android sürümü, üretici ve yükleyici uygulamasına göre kurulum kaynağı bilgisi değişebilir; hiçbir yöntem Android Auto'da görünmeyi garanti etmez. Android Auto geliştirici ayarlarında "Bilinmeyen kaynaklar" seçeneği de gerekebilir.

Kurulum yardımcısı ile ÜmitTV aynı release keystore ile imzalanmalıdır. Mevcut workflow bu nedenle `KEYSTORE_FILE`, `KEYSTORE_PASSWORD` ve `KEY_ALIAS=umitlauncher` değerlerini her iki modüle de verir.

## Kaynak lisansı

Kurulum yardımcısının temelindeki ManOsKurulum/KingInstaller kaynakları GPL-3.0 lisans bildirimiyle birlikte `installer/LICENSE` dosyasında korunmuştur.
