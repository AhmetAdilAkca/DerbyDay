# DerbyDay – Deneme Rehberi

Uygulamayı başlatmak için `app\calistir.bat` dosyasına çift tıkla, sonra tarayıcıda **http://localhost:8080** adresini aç.
Bütün hazır hesapların şifresi `derby123`.

Her satırda yapılacak işlem ve **beklenen sonuç** var. Kutuları işaretleyerek ilerle.
**❌ ile başlayanlar bilerek yapılan hatalı denemeler:** bu işlemlerin reddedilmesi ve verinin değişmemesi gerekiyor (ROLLBACK).

> Bu denemeler veriyi değiştirir (örneğin 31. hafta kapanır). Asıl demodan önce veritabanını baştan kurmak için en alttaki "Baştan kurma" bölümüne bak.

---

## 1. Giriş ve kayıt

- [ ] Yanlış şifreyle `demo1` girişi → "Kullanıcı adı ya da şifre hatalı."
- [ ] Sağdaki formdan yeni hesap aç (ör. `deneme1`, taraftarı olduğun kulüp seç) → "Hesabınız oluşturuldu"
- [ ] ❌ Aynı kullanıcı adıyla ikinci kez kayıt → "Bu kullanıcı adı zaten alınmış."
- [ ] `deneme1` ile giriş → takımı olmadığı için **kadro kurma** ekranı açılır

## 2. Kadro kurma (transaction 1) – `deneme1`

- [ ] 15 oyuncu seçerken sağ paneldeki sayaçlar ve kalan bütçe canlı değişir
- [ ] Bir kulüpten 4 oyuncu seç → uyarı çıkar, "Takımı kur" düğmesi kapanır
- [ ] Geçerli 15 oyuncuyla takımı kur → "Takımınız kuruldu; genel lige ve kulüp liginize katıldınız."
- [ ] **Liglerim:** "Genel Lig 2026" ve seçtiğin kulübün taraftar ligi listede (kural 10)

## 3. İlk 11 ve kaptan (transaction 2) – `demo1`

- [ ] Takımım: altta diziliş yazısı (ör. 1-4-4-2 ✓ geçerli)
- [ ] Farklı bir dizilişle (ör. 1-3-5-2) yeni bir kaptan seç, kaydet → "İlk 11 ve kaptan kaydedildi."
- [ ] ❌ İkinci kaleciyi de ilk 11'e al (2 kaleci) → "Geçersiz diziliş … (kural 5)"
- [ ] ❌ Yedekteki bir oyuncuyu kaptan yap → "Kaptan ilk 11'den seçilmeli (kural 6)."

## 4. Transfer (transaction 3) – `demo1`

- [ ] Transfer Pazarı: mevki = DF, sırala = form → liste değişir
- [ ] Bir oyuncunun adına tıkla → oyuncu detayı, fiyat grafiği, haftalık puanlar
- [ ] Ucuz bir defansı, kadrondaki bir defansın yerine al → "Transfer tamamlandı"; üstteki bakiye ve hak değişir, transfer geçmişinde görünür
- [ ] Hakkın 0'ken bir transfer daha yap → "… 4 puan düşülecek" (kural 8)
- [ ] ❌ Mevki = DF, sırala = "Fiyat (pahalı)" ile en pahalı defansı almayı dene → "Bakiye yetersiz … (kural 4)"; bakiye ve transfer hakkı **değişmez**
- [ ] ❌ Aynı kulüpten 4. oyuncuyu almayı dene → "… 3'ten fazla oyuncu olamaz (kural 3)"

## 5. Ligler (transaction 4 ve 5)

- [ ] `demo1` → Liglerim → "Kampüs Ligi" → sıralama ve **sıra değişimi** sütunu (S1) ile kötü transferler tablosu (S5)
- [ ] `demo1` → "TOBB H2H Ligi" → H2H puan durumu ve fikstür sonuçları
- [ ] `demo1` → yeni özel lig kur (biçim **H2H**) → davet kodu mesajda görünür
- [ ] ❌ Lig sayfasında "H2H fikstürünü oluştur" (tek takım varken) → "takım sayısı çift olmalı"
- [ ] Çıkış yap, `deneme1` ile gir → Liglerim → davet koduyla katıl
- [ ] `demo1` ile gir → aynı ligde "H2H fikstürünü oluştur" → "Fikstür oluşturuldu: … eşleşme"
- [ ] ❌ `deneme1` ile o ligden ayrıl → "H2H fikstürü oluşturulmuş ligden ayrılamazsınız (kural 11)"
      (Bu ret COMMIT anında ertelenmiş yabancı anahtardan geliyor: DEFERRABLE FK)
- [ ] ❌ Genel ligden ayrılmayı dene → "Yalnızca özel liglerden ayrılabilirsiniz"

## 6. Haftanın yaşam döngüsü (transaction 6, 7, 8, 9)

Bu sırayla yap:

- [ ] `editor` → Maç Merkezi: 31. hafta seçiliyken ❌ "Sonucu gir" → "… transferleri kilitlendikten sonra girilir"
- [ ] `yonetici` → Hafta Yönetimi → **Transferleri kilitle** → "31. hafta kilitlendi: 10001 takıma transfer hakkı eklendi, … kadro 32. haftaya kopyalandı."
      Tabloda 31 KILITLI, 32 ACIK olur.
- [ ] ❌ `yonetici` → 31. haftayı kapat → "9 maçın sonucu girilmemiş …"
- [ ] `editor` → Maç Merkezi (31. hafta) → bir maçta ❌ **Hatalı skorla dene** → "Gol olayı sayısı skorla tutmuyor … ROLLBACK"; maç hâlâ PLANLANDI, olay sayısı 0
- [ ] Aynı maçta **Sonucu gir (simüle et)** → skor yazılır; skora tıklayınca olaylar ve maç kadrosu görünür
- [ ] Bir maçı **Ertele** → ERTELENDI
- [ ] **Haftayı simüle et** → kalan maçlar girilir
- [ ] (İsteğe bağlı) Bir maçta **Sonucu sil** → olaylar silinir, maç PLANLANDI'ya döner; sonra tekrar gir
- [ ] `yonetici` → 31. haftayı kapat → "31. hafta kapandı: … takımın puanı hesaplandı."
- [ ] ❌ `editor` → kapanmış 31. haftada "Sonucu sil" → "kapanmış hafta değiştirilemez (kural 12)"
- [ ] `yonetici` → **Fiyat güncellemesini çalıştır** → "30.11.2026 gecesi: … oyuncunun fiyatı değişti …"
      Her basış bir geceyi işler; verideki son fiyat günü 30 Kasım olduğu için kaçırılan geceler sırayla işlenir.
      Üstteki "Son fiyat günü" yazısı her basışta bir gün ilerler.
- [ ] ❌ Bugüne yetişince bir kez daha bas → "Bugünün (…) güncellemesi zaten yapılmış"
- [ ] `demo1` → Puanlarım → 31. hafta: oyuncu bazında puan dökümü, kaptan ×2, yedekler soluk

## 7. Diğer yönetim ve veri ekranları

- [ ] `yonetici` → Puan Kuralları → ❌ bir kuralı değiştir → "Sezon başladı; … (kural 12)"
- [ ] `yonetici` → Kullanıcılar → `deneme1` ara, hesap türünü ANALIST yap (yeniden girişte geçerli)
- [ ] `editor` → Veri Yönetimi → yeni oyuncu ekle (başlangıç fiyatı 5.0) → listede görünür → Sil → silinir
- [ ] ❌ `editor` → geçmişi olan bir oyuncuyu Sil → "bağlı kayıtlar olduğu için silinemez (ON DELETE RESTRICT …)"

## 8. Raporlar ve indeksler (demoda gösterilecek kısım)

- [ ] `analist` → Raporlar → S1…S8 sekmeleri, her biri sonuç verir; altta "SQL" açılınca sorgu görünür
- [ ] S2 → **EXPLAIN ANALYZE** → planda `Bitmap Index Scan on ix_kadro_hafta_oyuncu`
- [ ] `analist` ile Takımım adresine git (`/takim`) → 403 (menü kapalı)
- [ ] SQL Shell'de indeks karşılaştırması:
      ```
      \cd 'C:/Users/aadil/Desktop/BIL372/derbyday/db'
      \o explain_sonuc.txt
      \i 07_explain.sql
      \o
      ```
      `db\explain_sonuc.txt` içinde her sorgu iki kez var (İNDEKSSİZ / İNDEKSLİ); `Execution Time` değerlerini karşılaştır.

## 9. Rapor için ekran görüntüleri

Görüntüleri `rapor\sekiller\` klasörüne şu adlarla koyarsan rapora kendiliğinden yerleşir (yeniden derlemek yeterli):

| Dosya adı | Ne çekilecek |
|---|---|
| `ekran_takim.png` | `demo1` Takımım: ilk 11 ve kaptan tablosu |
| `ekran_mac_merkezi.png` | Maç Merkezi: "Hatalı skorla dene" sonrası kırmızı ROLLBACK mesajı |
| `ekran_rapor.png` | Raporlar: S2 sonucu ve EXPLAIN ANALYZE planı |

## Baştan kurma (demodan önce)

SQL Shell'de `postgres` veritabanına bağlıyken:

```
DROP DATABASE derbyday;
CREATE DATABASE derbyday ENCODING 'UTF8' TEMPLATE template0;
\c derbyday
\encoding UTF8
\cd 'C:/Users/aadil/Desktop/BIL372/derbyday/db'
\i 01_schema.sql
\i 02_seed_rules.sql
\i 03_views.sql
\cd ../datagen
\i load.sql
\cd ../db
\i 04_roles.sql
\i 05_indexes.sql
```

CSV dosyaları zaten `datagen\csv` klasöründe olduğu için `generate.py`'yi yeniden çalıştırmaya gerek yok. Uygulama açıksa önce `calistir.bat` penceresini kapat (Ctrl+C), yoksa `DROP DATABASE` "başka oturumlar bağlı" hatası verir.

**Demo tarihi notu:** 31. haftanın transfer kapanışı 4 Aralık 2026 18:00. Demo bu tarihten sonraysa transfer ekranı "kapanış geçti" der. O durumda `yonetici` → Hafta Yönetimi'nde 31. haftanın kapanış zamanını ileri bir tarihe çek.
