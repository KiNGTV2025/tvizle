# Android Auto: yalnızca video oynatıcı

- `UmitCarService` manifest kaydı kaldırıldı; böylece Android Auto NAVIGATION kategorisindeki ikinci ÜmitTV girişi kaydedilmez.
- `automotive_app_desc.xml` yalnızca `projection` bildiriyor.
- Projection servisi ve araç ekranındaki video oynatma kökü korundu.
- Eski bölünmüş navigasyon tercihi açılışta kapatılıyor.
- Navigasyon için kullanılan konum izni ve foreground location servis tipi manifestten kaldırıldı.

Beklenen sonuç: Android Auto başlatıcı özelleştirme ekranında tek ÜmitTV girişi (projection/video) görünmesi. Gerçek cihazda yeni APK kurulup Android Auto yeniden başlatılarak doğrulanmalıdır.
