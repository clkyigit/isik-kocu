# NaysPic — YZ düzenleme kurulumu (bir kez yapılır)

Bu adımlardan sonra sistem kendi kendine çalışır. Kullanıcı kredi satın alır, Play satın almayı doğrular, sunucu krediyi ekler. Her düzenlemede 1 kredi düşülür, düzenleme başarısız olursa kredi iade edilir. Senin elle yapman gereken bir şey kalmaz. Google'ın yapay zekâ ücreti senin Firebase faturana yansır, kredi satışları da bu ücreti karşılar.

## A. Firebase projesi

1. https://console.firebase.google.com adresinden **Proje ekle** → ad: `NaysPic` (Google Analytics'i kapatabilirsin).
2. **Blaze planına geç** (sol altta "Yükselt"). Ardından Google Cloud → Faturalandırma → **Bütçeler ve uyarılar** bölümünden aylık bir bütçe ve uyarı koy (ör. 20 $).
3. **Authentication → Başlayın → Oturum açma yöntemi** bölümünde iki yöntemi etkinleştir:
   - **Anonim:** kullanıcı YZ ekranını açınca görünmez bir misafir hesapla başlar.
   - **E-posta/Şifre:** kullanıcı kredi satın alırken uygulama içinde hesap oluşturur.
   - **Google (isteğe bağlı):** destek e-postası olarak kendi adresini gir. "Google ile devam et" seçeneğini açar.
4. **Firestore Database → Veritabanı oluştur** → *Üretim modu* → konum `eur3 (europe-west)`.
5. **Proje ayarları → Uygulamalarınız → Android simgesi**:
   - Paket adı: `com.clkyigit.nayspic`
   - **SHA-1 ve SHA-256** parmak izlerini ekle (ikisini de, iki anahtar için):
     - *Yükleme anahtarı:* bilgisayarda `keytool -list -v -keystore guzelfoto.jks -alias <alias>`
     - *Play imzalama anahtarı:* Play Console → **Test ve yayınla → Uygulama bütünlüğü → Uygulama imzalama** → "Uygulama imzalama anahtarı sertifikası"
   - **google-services.json** dosyasını indir. Google girişini etkinleştirdikten *sonra* indirmen gerekiyor.
6. **App Check → Uygulamalar → NaysPic → Play Integrity → Kaydet**.
7. Google Cloud Console'da (https://console.cloud.google.com, aynı proje seçili) şu iki API'yi **Etkinleştir**:
   - **Vertex AI API**
   - **Google Play Android Developer API**

## B. Play satın alma doğrulama izni

1. Google Cloud → **IAM ve yönetici → Hizmet hesapları** bölümünde `…-compute@developer.gserviceaccount.com` adresini kopyala.
2. Play Console → **Kullanıcılar ve izinler → Yeni kullanıcıları davet et** → bu adresi yapıştır.
   - Uygulama izinleri → NaysPic → **Finansal verileri görüntüleme** ve **Siparişleri ve abonelikleri yönetme** → Davet et.

## C. Sunucu fonksiyonlarını yayınla (bilgisayardan, bir kez)

1. https://nodejs.org adresinden Node.js'in LTS sürümünü kur.
2. Proje klasöründe (ör. `C:\Projeler\NaysPic`) bir komut penceresi aç:
   ```
   npm install -g firebase-tools
   firebase login
   npm install --prefix functions
   firebase deploy --only functions,firestore:rules --project <PROJE-KIMLIGI>
   ```
   Proje kimliği Firebase'de Proje ayarları → **Proje kimliği** satırında yazar.

## D. Uygulamayı derle

1. İndirdiğin `google-services.json` dosyasını `C:\Projeler\NaysPic\app\` klasörüne koy.
   Aynı dosyayı GitHub'da `app/google-services.json` olarak da yüklersen test APK'ları da YZ özelliğiyle derlenir.
2. Android Studio → Gradle sync → **Build → Generate Signed App Bundle** (sürüm 1.2, sürüm kodu 4).

## E. Play Console

1. **Para kazanma → Uygulama içi ürünler** bölümünde şu ürünleri oluştur ve etkinleştir:

   | Ürün kimliği | Ad | Türkiye | Diğer ülkeler |
   |---|---|---|---|
   | `nayspic_pro` | NaysPic Pro (+10 YZ kredisi) | 149,99 TL (ilk ay 99,99 TL) | 4,99 $ |
   | `nayspic_credits_3` | 3 YZ kredisi | 29,99 TL | 0,99 $ |
   | `nayspic_credits_10` | 10 YZ kredisi | 79,99 TL | 2,99 $ |
   | `nayspic_credits_30` | 30 YZ kredisi | 199,99 TL | 6,99 $ |
   | `nayspic_credits_100` | 100 YZ kredisi | 549,99 TL | 19,99 $ |

   YZ ekranını ilk kez açan her kullanıcıya otomatik olarak **1 deneme kredisi** verilir; giriş gerekmez. Kötüye kullanıma karşı aynı internet adresinden günde en fazla 3 yeni hesaba kredi verilir. Kredi satın alırken ve Pro'nun hediye kredisini alırken kullanıcıdan e-posta ve şifreyle hesap oluşturması istenir; isteyen Google'ı da seçebilir.

2. **Uygulama içeriği → Veri güvenliği** formunu güncelle:
   - Veri toplanıyor: **Evet**. Aktarım sırasında şifreleniyor: **Evet**. Kullanıcı silme isteyebilir: **Evet**.
   - **Kişisel bilgiler → E-posta adresi** ve **Kullanıcı kimlikleri** (hesap oluşturma): toplanıyor, isteğe bağlı; amaç: *Hesap yönetimi*.
   - **Fotoğraflar:** toplanıyor, *geçici olarak işleniyor*, isteğe bağlı; amaç: *Uygulama işlevselliği*.
   - **Finansal bilgiler → Satın alma geçmişi:** toplanıyor; amaç: *Uygulama işlevselliği*.
   - Hesap silme bağlantısı: `https://clkyigit.github.io/isik-kocu/delete-account.html`
3. **Uygulama erişimi:** "Tüm özellikler girişsiz kullanılabilir. YZ düzenleme kredi ile çalışır; ilk kredi hediyedir. Kredi satın almak için uygulama içinde e-posta ve şifreyle hesap oluşturulur."
4. **İçerik derecelendirmesi** anketinde yapay zekâ ile içerik üretimi sorusu çıkarsa **Evet** de. Uygulama içinde bildirme düğmesi var.
5. **Ayarlar → Lisans testi** bölümüne kendi Gmail adresini ekle. Krediyi ücret ödemeden test edebilirsin.

## Test APK'sında (debug) App Check

Test sürümü App Check için "debug" anahtarı kullanır. Bu anahtarı kaydetmek için:

1. Uygulamayı Android Studio'dan çalıştır.
2. Logcat'te `DebugAppCheckProvider` ara ve çıkan gizli anahtarı kopyala.
3. Firebase → **App Check → Uygulamalar → ⋮ → Hata ayıklama jetonlarını yönet** bölümüne ekle.

Play'den indirilen sürümde bu adım gerekmez.
