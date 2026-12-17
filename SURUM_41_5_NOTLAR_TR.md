# ÜmitTV 41.5

- **Derleme hatası (Invalid AES key length: 48 bytes):** `.github/workflows/build.yml` artık `GRADLE_ENCRYPTION_KEY` secret'ını SHA-256 ile geçerli 32 baytlık AES anahtarına çeviriyor. Secret'ı değiştirmek gerekmiyor.
- **ÜmitStream ana sayfada hep 3 kategori:** `CsEngine.mainPage` ilk çağrıda artık 5 kategori getiriyor (düşük donanımda 1). Kalan kategoriler arayüzde "Daha fazla kategori" ile kaydırdıkça 2'şer 2'şer yükleniyor.
- **Arayüz (`web/tv-izle-arayuz-v41_5.html`):** kayıt stili bloğunun içine karışan başka bir `<style>` bloğu düzeltildi (CSS'in sayfada düz yazı olarak görünmesi sorunu) ve kategori yükleme kodu eklendi. Bu dosya APK'nın içinde değil; mevcut sayfa yayın hattından (şifreleme) yayınlanmalı.
- **Kategoriler düğmesi görünmüyordu:** `cs-provider-selected` sınıfı `#umitCs`'e değil `#csBodyEl`'e eklendiği için CSS düğmeyi hep gizliyordu; seçiciler düzeltildi. Çekmece tüm kategorileri listeler, ana sayfa ilk 5'i gösterip kalanları "Daha fazla kategori" ile yükler.
