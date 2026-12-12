# ÜmitTV 27.6 — Android Auto'da siyah ekran düzeltmesi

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
