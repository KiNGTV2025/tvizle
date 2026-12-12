# ÜmitTV 30.6 – Zorunlu üyelik doğrulaması

- Uygulama oturumunun `running` durumu ile üyeliğin doğrulanma durumu ayrı raporlanır.
- Üyelik doğrulaması beklenirken ana ekran/son kanal otomatik başlatılmaz; canlı, film ve bölüm oynatma çağrıları doğrulama bitene kadar kapalı tutulur.
- UID/oturum yoksa, kullanıcı kaydı bulunamazsa veya doğrulama sunucusuna erişilemezse erişim varsayılan olarak açılmaz. Kullanıcıya üyelik doğrulanamadı mesajı gösterilir.
- Engelli, erişimi kapatılmış veya onaysız hesaplar mevcut engelleme akışında kalır.
- Geçerli kullanıcı kaydı sunucudan doğrulanınca erişim açılır ve kontrol periyodik olarak tekrarlanır.
- Android 8.1 / WebView 61 ile uyumsuz optional chaining ve nullish coalescing kullanımları eski WebView'in anlayacağı JavaScript'e dönüştürülür. Böylece üyelik denetiminin bulunduğu ana script sözdizimi hatası nedeniyle tamamen devre dışı kalmaz.
- Çökme raporuna `membershipVerificationState`, `membershipVerificationDetail` ve `membershipVerificationUid` alanları eklenir; `running` yalnızca uygulama sürecinin durumudur.
- Firebase token/parola native köprüye aktarılmaz.

Not: Üyelik veritabanının gerçek paket/son kullanma tarihi şeması bu kaynaklarda tanımlı olmadığından yeni bir alan adı varsayılmamıştır. Mevcut veritabanı kuralı (UID kaydı + banned/accessBlocked/approved denetimleri) korunmuştur. Ağ veya sunucu hatasında erişim açılmaz.
