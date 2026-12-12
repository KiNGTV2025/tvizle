# ÜmitTV 31.1 – Ses ayarları ExoPlayer'a bağlandı

Sorun: "Yeni Özellikler" sayfasındaki ekolayzer, "Ölç" (kanal seviyesi), otomatik eşitleme ve gece/normalize modu Web Audio (hls.js/MSE blob:) ile çalışıyordu. Yerel ExoPlayer'da sayfadaki video sahte olduğundan "Ses işleme yalnızca hls.js/MSE yayınlarında çalışır" uyarısı çıkıyordu.

## Yeni
- `UmitAudioFx.kt`: ExoPlayer PCM hattında EQ (100/350/1k/3.5k/10k Hz) → seviye ölçer → kanal seviyesi (trim) → kompresör (gece/normalize). Tüm değerler bayrak/bypass: düz ayarda ses işlenmeden geçer.
- `DecoderTweaks.kt`: TV, araç ve tablet/telefon kollarında zincir = UmitAudioFxProcessor + AutoGainProcessor. Tablet/telefon: AutoGainProcessor(10f, 0.26f) (cızırtısız ayar korunur).
- `MainActivity.kt`: JS köprüsüne fxSupported / fxSetEq / fxSetTrim / fxSetComp / fxLevelDb eklendi (ses gecikmesi zaten yerel: setAvDelay).
- HTML (tv-izle-sd-31_1.html): auSetup() yerel köprü varsa Web Audio yerine yerel gölge nesne kurar (A.eq / A.trim / A.comp / A.gain / A.an). X14 ve X12 kodu değişmeden çalışır; "Ölç" yerel RMS seviyesini 8 sn boyunca okur. Yerel modda "ses işlemeye izin vermiyor" otomatik kapatma denetimi atlanır.
- Tarayıcı (hls.js) davranışı aynen duruyor.

## Uyumluluk
- Eski APK + yeni HTML: köprü yöntemleri yoksa eski davranış (uyarı mesajı).
- Yeni APK + eski HTML: değişiklik yok.
- Ayarlar sayfada saklanır; kanal değişince yerel hatta yeniden uygulanır (applySaved).
- AC3/DTS HDMI passthrough'da ses işlenmez (ham gider).

Sürüm 31.1 / versionCode 3101. APK derlenmedi, cihazda test edilmedi.


## 31.2 — A/V senkron tanı ve saat düzeltmesi
- AvSync gecikmesi artık ses saati sorgusunda SharedPreferences'tan tekrar tekrar okunmaz; bellek önbelleği kullanılır. Ayar değişikliği anında etkinleşir ve kalıcı kaydedilir.
- Gecikme düzeltmesi ses örneklerinin PTS değerlerini değiştirmez; ExoPlayer'ın ses medya saatini kaydırarak video renderer'ın kare sunum zamanını düzeltir.
- Video kareleri hedef zamana 40 ms'den fazla geç yetişirse tanı kaydı üretilir. Ses tamponu underrun kaydıyla birlikte incelenerek ses yolu ve video dekoder sorunu ayrıştırılabilir.
- Bu tanı, kaynak akışın hatalı PTS zaman damgalarını otomatik düzeltemez. Farklı yayınlarda farklı kayma varsa kanal/kaynak bazlı düzeltme gerekir.
