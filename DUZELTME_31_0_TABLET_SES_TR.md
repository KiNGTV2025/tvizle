# ÜmitTV 31.0 – Tablet/telefon ses yükseltme (cızırtısız)

- `DecoderTweaks.isHandheld()`: Wi-Fi'lı tabletler isTv() tarafından kutu sayılıp 4x kazançta kalıyordu; el cihazları artık ayrı algılanıyor (isTv değişmedi).
- `AutoGainProcessor` RMS (ses yüksekliği) tabanlı moda kavuştu (`targetRms`); 0 ise eski davranış aynen korunur (TV/araç).
- Tablet/telefon: `AutoGainProcessor(10f, 0.26f)`. Kazanç, tepe tavanı aşmayacak biçimde sınırlanır; sınırlayıcı eski ayarla (diz 0.80, 3 ms/800 ms) çalışır → sert kırpılma/cızırtı yok.
- Simülasyon: kısık yayında ≈ +5 dB, normalde ≈ +0,4 dB; sınırlayıcıya giren örnek oranı %0,7 altı (önceki denemede %6,6'ydı).
- Ayar: daha yüksek için 0.26f → 0.30f (sınırlayıcı biraz daha çalışır).
- Sürüm 31.0 / versionCode 3100. APK derlenmedi, cihazda test edilmedi.
