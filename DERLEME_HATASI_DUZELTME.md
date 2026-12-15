# Derleme hatası düzeltmesi

- Build logundaki `NativeVideo.kt:852:103 Unresolved reference 'win4kAt'` hatası giderildi.
- `win4kAt = 0L` ataması kaldırıldı; proje içinde bu sembolün başka bir tanımı veya kullanımı bulunmuyordu.
- 4K yayınlar için otomatik çözünürlük düşürme/kısıtlama eklenmedi. `guard4k()` mevcut haliyle çözünürlüğü düşürmez.
- TV Box performans yaması ve `umit_tvbox_hafifletilmis.html` korunmuştur.

Not: Bu çalışma ortamında Gradle executable / Gradle Wrapper çalıştırılabilir dosyası bulunmadığından Android APK derlemesi burada doğrulanamadı. Kaynak kod ve ZIP bütünlüğü kontrol edilmiştir.
