# ÜmitTV 32.3 — Android Auto: araç düzeni, kaydırma, takılma

## Belirtiler
- Kanal listesi çok yer kaplıyor, kanal seçilemiyor, liste kaymıyor; Ayarlar'da da kaydırma yok; arayüz kasıyor.

## Kök neden (sunucudaki tv-izle-sd-31_1-AndroidAuto-IkiPanel.html ile doğrulandı)
1. **Sayfanın araç modu devreye girmiyordu.** Sayfa araç düzenini (iki panel: solda kategori+kanal listesi, sağda oynatıcı)
   kendi algılıyor: `genişlik>=900 && en/boy>=2.0 && yükseklik<=800`. Bu araçta alan ≈2060x1050 (oran ≈1,96) olduğundan koşul
   tutmuyor, sayfa `umit-car` sınıfını kaldırıp **normal TV düzenini** açıyordu (büyük kartlar, geniş sidebar, blur/gölge → kasma).
   Ekran görüntüsündeki arayüz bu normal düzendir.
2. **Kaydırma başlangıç noktası yanlıştı.** Android Auto `onScroll`'da parmak konumu vermez; `CarMirror` sürüklemeyi son
   dokunulan noktadan başlatıyordu (Ayarlar'a dokununca dişli simgesinin üstünde). Ayrıca kaydırma olayları yalnızca araçtaki
   PAN (el) düğmesi açıkken gelir.
3. **Eski native araç CSS'i** (HizliTV düzeni) sayfanın kendi araç CSS'iyle çakışıyordu (sidebar + #mob-cats birlikte, #chlist 48px satır vs ızgara).

## Değişiklikler
### Sunucu HTML (tv-izle-sd-31_2-AndroidAuto-IkiPanel.html) — tek satır
`apply()` içinde: `var on=window.__umitCar===true||(m==='on')||(m==='auto'&&auto);`
Uygulama araçta `window.__umitCar=true` verir; sayfa artık en/boy oranına bakmadan araç düzenini açar. Yalnızca HTML'i yayınlamak bile
düzeni düzeltir (APK güncellemesi beklemeden).

### APK 32.3
- `CarMainActivity.CAR_JS`:
  - Araçta `umit_car_mode` okumaları `on` döner (yazmalar yutulur, telefon ayarı bozulmaz) → eski HTML ile de araç düzeni açılır.
  - Sayfa kendi araç CSS'ini (`#umit-car-css`) taşıyorsa eski native düzen kuralları uygulanmaz; yalnızca performans kuralları (animasyon/blur/gölge kapalı) kalır.
  - Sayfada kaydırılabilir öğeyi seçiciden bağımsız bulur (görünür + üstte olan; son dokunulan yer / yeni açılan panel öncelikli).
    `__umitCarScroll` / `__umitCarFling` doğrudan kaydırır.
  - Kaydırılabilir liste/ayar paneli açıkken o panelin sağ kenarında dokunmatik **▲ ▼** (kaydır) ve **A+ A−** (arayüz boyutu) düğmeleri
    çıkar; PAN modu gerekmez. Boyut `localStorage` (`umitCarW`) ile saklanır; varsayılan CSS genişliği 1280.
- `CarMirror`: `onScroll`/`onFling` önce bu betiği dener; kaydırılabilir öğe yoksa eski dokunuş enjeksiyonuna düşer.

## Doğrulama durumu
- Betiğin sözdizimi ve mantığı (öğe seçimi, örtülen paneli atlama, ▲▼, A±, fling yönü, araç modu zorlama, CSS koşulu) Node'da sahte DOM ile test edildi.
- Sayfa HTML'i statik incelendi (gerçek tarayıcıda çizilmedi). Kotlin derlenmedi, araçta denenmedi: CI'da `assembleAutoRelease` çalıştırın.
