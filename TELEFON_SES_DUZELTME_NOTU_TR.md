# Telefon hoparlörü ses düzeltmesi

YouTube sesi normal, ÜmitTV sesi düşük olduğunda sorun uygulamanın ses yolundadır.

Bu sürümde PhoneAudioBoostProcessor telefonlarda DefaultAudioSink'e bağlıdır ve PCM ses üzerinde kanal-bağlantılı dinamik kompresör uygular:
- yaklaşık -18 dBFS eşik
- 4:1 kompresyon
- +12 dB makeup gain
- 10 ms attack / 220 ms release
- 0.985 tepe sınırı
- PCM16 ve PCM float desteği

TV/Android TV/TV Box cihazlarında işlemci devre dışıdır. Ses offload kapalıdır; böylece PCM işlemcisi atlanmaz.

Not: Bu kaynak değişikliğidir. Bu ortamda Android SDK/Gradle derlemesi ve gerçek telefon testi yapılamadı. APK üretildikten sonra aynı kanalda YouTube ile karşılaştırılmalı; ses bozulursa gain/threshold ayarlanmalıdır.
