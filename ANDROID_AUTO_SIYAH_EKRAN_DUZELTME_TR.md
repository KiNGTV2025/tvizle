# ÜmitTV 27.8 — Android Auto'da siyah ekran düzeltmesi

**Belirti:** Araç ekranında ÜmitTV (aslan simgesi) listede görünüyor, açınca ekran siyah kalıyor.
ManOs/HizliTV (proje.zip) aynı araçta çalışıyor.

## Neden ManOs çalışıyor, ÜmitTV çalışmıyordu
1. **R8 küçültme / karartma.** ManOs `minifyEnabled false`. ÜmitTV `isMinifyEnabled = true` + `-repackageclasses ''`.
   Derlenmiş APK'da (27.4) Android Auto SDK'sının `CarActivity`, `CarActivityService` ve `android.support.car.*`
   sınıfları yeniden adlandırılmıştı (dex'te `com/google/android/apps/auto/sdk/CarActivity` ve `android/support/car/*` yok).
   Google Play Hizmetleri'ndeki araç hostu bu sınıflarla isim/yansıma üzerinden konuşur. Siyah ekranın en olası kök nedeni.
2. **Sessiz bekleme.** `UmitProjectionActivity`, telefondaki `CarMainActivity`'yi başlatıp arayüzü 20 sn bekliyor, gelmezse
   hiçbir şey göstermeden siyah bırakıyordu (hata da loglanmıyordu; başlatma `CarActivity.startActivity` ile yapılıyordu).
3. **Tema.** ManOs manifestte `com.google.android.gms.car.application.theme` (CarTheme) tanımlıyor, ÜmitTV tanımlamıyordu.

## Yapılan değişiklikler
- `app/proguard-rules.pro`: Android Auto SDK'sı (`com.google.android.apps.auto.sdk.**`, `com.google.android.gms.car.**`,
  `android.support.car.**`, `android.support.v4.**`), `UmitProjectionService/Activity`, `CarKeepAliveService` korunur.
- `app/src/main/res/values/styles.xml` (yeni) + `AndroidManifest.xml`: `CarTheme` ve bildirim küçük simgesi meta-data.
- `app/src/auto/.../UmitProjectionActivity.kt`: yeniden yazıldı — `applicationContext` ile başlatma, hatalar logcat "UmitCar",
  ekranda durum yazısı (siyah yerine), 6 sn'de bir yeniden deneme, 6 sn sonra tam ekran bildirim yedeği, dokununca yeniden
  deneme, sınırsız bekleme.
- `CarMainActivity.attachToProjectionHost`: kök görünür yapılır, yerleşimi yenilenir, telefon etkinliği arka plana alınır.
- `app/src/main/.../UmitProjectionActivity.kt` ve `UmitProjectionService.kt` kopyaları silindi (auto varyantındakilerle çift
  tanımlıydı; CI zaten siliyordu).
- `version.txt`: 27.5.

## Araçta ne görmelisiniz
- Aslan simgesine dokununca önce "ÜmitTV başlatılıyor…" yazısı, birkaç sn sonra arayüz.
- Yazı takılı kalırsa yazıdaki mesaj hangi adımda kaldığını söyler (telefonda açılamadı / hata sınıfı).
- Logcat filtresi: `UmitCar`. Beklenen: "CarMainActivity telefon ekranında başlatıldı" → "Arayüz araç penceresine bağlandı".

## Dürüst not
Bu ortamda Android SDK/Gradle yok: **derlenmedi, araçta denenmedi.** Kök neden APK'nın dex analizine ve ManOs ile
karşılaştırmaya dayanıyor; kesin doğrulama CI derlemesi + araç testiyle olur. Hâlâ siyah kalırsa ekrandaki yazı ve
`UmitCar` logcat çıktısı bir sonraki adımı gösterir.

---
# Ek (27.5): "İndirilen dosya eski sürüm (kod 2705, kurulu 2704)" — güncelleme inmiyordu
Neden: Release'te iki APK var (`UmitTV.apk` ve `UmitTV-Kurulum.apk`, ikisi de kod 2705). `update-worker/worker.js` ilk `.apk`'yı
seçiyordu; alfabetik sırada `UmitTV-Kurulum.apk` önce geldiği için uygulamaya KURULUM yardımcısı indiriliyordu (paket farklı).
Uygulama paket adı uyuşmazlığını da "eski sürüm" diye gösteriyordu.
Düzeltme: worker artık `UmitTV.apk`'yı seçer (Kurulum/installer'ı atlar); uygulama paket uyuşmazlığını doğru mesajla bildirir.
**update-worker'ı Cloudflare'e yeniden dağıtın** (wrangler deploy) — mevcut 2705 release'i yeniden yayınlamaya gerek yok.

---
# Ek (27.8): Kurulum Merkezi başlığı hep 27.4 gösteriyordu
Başlık, kurulum yardımcısının içine gömülü ÜmitTV APK'sının sürümünü gösteriyordu (derleme anında sabit). Uygulama içinden
27.7'ye güncellense bile "v27.4" kalıyordu. Artık başlık; gömülü paket, kurulu ÜmitTV ve en son görülen sunucu sürümü
arasındaki EN YÜKSEĞİ gösterir (sunucu sürümü saklanır; uygulama kapatılıp açılınca da güncel kalır).

---
# Ek (27.8): Uygulama içi güncellemeden sonra "Android Auto bu kurulumu kabul etmiyor"
Neden: ÜmitTV'nin kendi güncellemesi APK'yı düz `ACTION_VIEW` ile kuruyordu → "Installed by" = com.google.android.packageinstaller.
Android Auto yalnızca Installed by = com.android.vending olanları listeler (bu yüzden Kurulum uygulaması var).
Düzeltme: `MainActivity.installApk` artık Kurulum'daki "klasik yöntem" ile aynı intent'i kullanır (ACTION_INSTALL_PACKAGE +
EXTRA_INSTALLER_PACKAGE_NAME=com.android.vending); açılamazsa eski yola döner.
Mevcut kurulu 27.x için: Kurulum Merkezi → "GÜNCELLEMEYİ KONTROL ET" → GÜNCELLE / "Normal yöntem ile dene" ile bir kez yeniden kurun.

---
# Ek (27.9): Araçta sıkışık arayüz
Belirti: arayüz araç penceresinde üst çubuk/sağ taraf kesilmiş, öğeler üst üste. Neden: WebView telefonun yoğunluğuyla kurulup araç
penceresine taşındığı için sayfa yalnızca ~580 CSS px genişlikte düzenleniyordu. Düzeltme: `CarMainActivity.CAR_JS` içine sabit
viewport (`CAR_CSS_W = 1100`) eklendi; sayfa 1100 CSS px'te düzenlenip pencereye sığdırılır. Yazı çok küçük/büyükse
`CAR_CSS_W` değerini değiştirin (900 = daha büyük yazı, 1300 = daha küçük).
Tam ekran notu: sağdaki "Açık uygulama yok" sütunu Android Auto'nun kendi widget alanıdır; bu SDK (CarActivity) uygulamaya yalnızca
sol bölmeyi verir, pencere boyutunu uygulama belirleyemez.
