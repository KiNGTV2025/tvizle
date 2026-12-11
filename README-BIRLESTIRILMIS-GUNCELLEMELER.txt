ÜMİT TV - BİRLEŞTİRİLMİŞ GÜNCELLEME PAKETİ

ANDROID PROJESİ
- MainActivity.kt: fiziksel kumanda geri tuşu önce window.__umitHandleBack() çağırır; eski web sayfaları için Escape yedeği korunur.
- MainActivity.kt: görünür olmayan WebView renderer önceliği için waiveWhenNotVisible=true ayarı uygulanmıştır.
- CrashReporter.kt: UID/üyelik özeti SharedPreferences commit() ile kaydedilir, ikinci yerel JSON kopyası tutulur ve beklenmedik kapanış raporuna önceki kayıtlı kimlik eklenir. Çıkışta kayıt temizlenir.
- Projenin geri kalan dosyaları orijinal tvizle-main (3).zip içeriğinden korunmuştur.

WEB_HOTFIXES KLASÖRÜ
Bu klasör, aynı oturumda üretilmiş web tarafı HTML düzeltmelerini ayrı dağıtım dosyaları olarak içerir:
- Umitm0dTam1Ka-token-list-refresh.html: Reco/süreli token listelerini açılışta yenileme.
- umit-tv-pause-bridge-fix.html: Android pause köprüsü çağrılarıyla uyumluluk.
- umit-tv-dizi-film-back-fix.html: sayfa içindeki dizi/film sabit geri düğmesi düzeltmesi.
Bunlar Android kaynak kodu değildir ve GitHub Pages'e yüklenir. Bu HTML dosyaları farklı aşamalarda üretilmiş ayrı web çıktılarıdır; tek bir birleştirilmiş HTML olarak sunulmamaktadır. Birbirlerinin üzerine sırayla kopyalanmamalıdır.

DERLEME / DOĞRULAMA
- Bu arşiv kaynak kodudur; APK içermez.
- Gerçek cihaz testi yapılmamıştır.
- APK'yı Android Studio veya projenin mevcut CI/GitHub Actions iş akışıyla derleyin.
