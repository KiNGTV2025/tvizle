# Android Auto – HizliTV tarzı arayüz

Bu güncellemede yalnızca `CarMainActivity.kt` içindeki Android Auto WebView arayüz enjeksiyonu düzenlendi.

- Sol tarafta Canlı TV, Filmler, Diziler ve Yeni için sabit, hafif ikon menüsü eklendi.
- Menü seçimleri mevcut `setMediaMode()` akışını kullanır; mevcut içerik yükleme ve oynatma fonksiyonları değiştirilmedi.
- Canlı TV'de kategori şeridi yatay, kanal listesi dikey kaydırılabilir; oynatıcı sağda geniş alanı kullanır.
- Film/dizi ekranında kategori şeridi yatay, afiş alanı dikey kaydırılabilir hale getirildi.
- Gereksiz animasyon, gölge ve bulanıklık kullanılmadı; menü seçimi kumanda odağıyla da kullanılabilir.

ExoPlayer, yayın yükleme, ses ve VOD oynatma kodlarına dokunulmadı. Android Gradle derlemesi bu çalışma ortamında yapılamadı; gerçek araç ekranında Toyota C-HR üzerinde doğrulama gereklidir.
