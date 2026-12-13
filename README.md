# GüzelFoto

Kamera açıkken ışığı ve açıyı canlı değerlendirip tavsiye veren Android uygulaması.
Tüm analiz cihazda yapılır; uygulamanın internet izni yoktur.

## Sekmeler
| Sekme | Kamera | Ne yapar |
|---|---|---|
| Portre | Ön | Selfie: mesafe, kadraj, alttan çekim, çene/baş açısı, yüz ışığı, arkadan ışık, yanak dengesi, renk |
| Görüşme | Ön | Görüntülü görüşme: daha sıkı göz hizası ve ışık dengesi, **5 sn Kontrol** butonu ve özet skor |
| Ürün | Arka | Pozlama, yanık/koyu bölgeler, kenarlarda ışık düzensizliği (hangi taraf karanlık), su terazisi, tepeden çekim |
| Kişi | Arka | Başkasını çekerken: tavsiyeler fotoğrafçıya ("kişiyi ışığa döndür", "telefonu sola çevir") |

Ortak özellikler: üçler kuralı ızgarası, su terazisi çizgisi, 0–100 skor, her şey uygunsa yeşil çerçeve,
deklanşör ve **Otomatik çek** (koşullar 1,2 sn uygun kalınca çeker). Fotoğraflar galerinin ana Kamera klasörüne (DCIM/Camera) kaydedilir.

## Derleme
1. Android Studio'da **Open** ile `GuzelFoto` klasörünü aç; Gradle senkronizasyonu bağımlılıkları indirir.
2. Studio sürüm güncellemesi önerirse kabul et.
3. Uygulama ikonu: `app` > New > Image Asset.
4. Telefona: Run. Play için: Build > Generate Signed App Bundle (.aab).

## Kalibrasyon
Eşikler `Coach.kt` içinde (`luma < 75`, `ratio > 0.35` vb.). İlk denemelerde farklı ortamlarda
(pencere önü, gece sarı ışık, arkadan ışık) test edip ayarlamak gerekecek.
Not: Telefonun otomatik beyaz dengesi renk kaymasının çoğunu gizler; renk uyarıları bu yüzden düşük ağırlıklı.

## Play Store'a hazırlık
- Kişisel hesap Kasım 2023'ten sonra açıldıysa: en az 12 test kullanıcısıyla 14 gün kesintisiz kapalı test.
- Gizlilik politikası URL'si (kamera izni var; "görüntü toplanmaz/paylaşılmaz" yazması yeterli).
- Veri güvenliği formu: veri toplanmıyor.
- Sonraki adım: Play Billing ile tek seferlik "Pro" (otomatik çekim, Kişi/Ürün sekmeleri gibi).
