# DerbyDay – Deneme Rehberi (demo senaryosu)

Uygulamayı `app\calistir.bat` ile başlatın, tarayıcıda **http://localhost:8080** adresini açın.
Bütün hazır hesapların şifresi `derby123`. Kurulum için README'ye bakın.

Her satırda yapılacak işlem ve **beklenen sonuç** var. **❌ ile başlayanlar bilerek yapılan hatalı denemelerdir:** işlemin
reddedilmesi ve verinin değişmemesi (ROLLBACK) beklenir.

> Bu adımlar veriyi değiştirir (ör. 31. hafta kilitlenip kapanır). Asıl demodan önce veritabanını baştan kurmak için en
> alttaki "Baştan kurma" bölümüne bakın.

---

## 0. Hazırlık

- [ ] Aynı anda iki kullanıcıyla çalışılacaksa (ör. `demo1` ve `yonetici`) iki ayrı tarayıcı ya da biri gizli (incognito)
      pencere kullanın; aynı tarayıcının sekmeleri aynı oturumu paylaşır.
- [ ] Demo 4 Aralık 2026 18:00'den sonraysa: `yonetici` → Hafta Yönetimi → 31. haftanın transfer kapanışını ileri bir
      tarihe çekip **Değiştir**. Demo 11 Aralık 2026 18:00'den sonraysa 32. haftanın (BEKLIYOR) kapanışını da 31'inkinden
      sonraya çekin (BEKLIYOR satırlarında da aynı form var): kilit 32. haftayı açar, kapanışı geçmişse 6. bölümdeki
      eşzamanlılık gösteriminin 5. adımı "Haftanın transfer kapanışı geçti …" der.
- [ ] Gece fiyat güncellemesi (transaction 9): uygulama açılışta bitmiş günlerin gecelerini kendiliğinden işler
      (konsolda "Zamanlanmis gorev (gece fiyat guncellemesi): … gecenin fiyat güncellemesi yapıldı"). Geceleri tek tek
      göstermek isterseniz baştan kurmadan sonra uygulamayı ilk kez `calistir.bat --derbyday.zamanlayici.fiyat=false` ile
      açın; `yonetici` → Hafta Yönetimi → **Bir geceyi işle** → "… gecesi: … oyuncunun fiyatı değişti, … için 504 fiyat
      kaydı yazıldı." Bugüne yetişene kadar basın (transfer o günün fiyatıyla yapıldığı için transferlerden önce).

## 1. Giriş ve kayıt (dd_giris rolü)

- [ ] ❌ Yanlış şifreyle `demo1` girişi → "Kullanıcı adı ya da şifre hatalı."
- [ ] Sağdaki formdan yeni hesap açın (ör. `deneme1`, taraftarı olduğunuz kulübü seçin) → "Hesabınız oluşturuldu, giriş yapabilirsiniz."
- [ ] ❌ Aynı kullanıcı adıyla ikinci kez kayıt → "Bu kullanıcı adı zaten alınmış."
- [ ] `deneme1` ile giriş → takımı olmadığı için **kadro kurma** ekranı açılır. Sağ üstte bağlı olunan veritabanı rolü (`dd_kullanici`) yazar.

## 2. Kadro kurma (transaction 1) – `deneme1`

- [ ] 15 oyuncu seçerken sağ paneldeki sayaçlar ve kalan bütçe canlı değişir.
- [ ] Bir kulüpten 4 oyuncu seçin → uyarı çıkar, "Takımı kur" düğmesi kapanır (aynı denetim sunucuda da transaction içinde yapılır).
- [ ] Bir kulüpten **tam 3** oyuncu içeren geçerli 15 kişilik kadroyu kurun → "Takımınız kuruldu; genel lige ve kulüp liginize katıldınız."
- [ ] **Liglerim:** "Genel Lig 2026" ve seçtiğiniz kulübün taraftar ligi listede (kural 10).

## 3. İlk 11 ve kaptan (transaction 2) – `demo1`

- [ ] Takımım: ilk 11 sahada, yedekler altta; sağdaki panelde ve sahanın altında diziliş yazısı (ör. 1-4-3-3 ✓ geçerli).
  Oyuncuya tıklamak onu ilk 11 ile yedekler arasında taşır, pul üzerindeki **K** kaptanı seçer (aynı form "Liste" görünümünde
  işaret kutularıyla da kullanılabilir).
- [ ] Farklı bir dizilişle (ör. 1-3-5-2) yeni bir kaptan seçip kaydedin → "İlk 11 ve kaptan kaydedildi."
- [ ] ❌ Bir saha oyuncusunu yedeğe alıp yerine ikinci kaleciyi ilk 11'e alın (11 oyuncu, 2 kaleci); panel uyarır ama
  **Kaydet** açık kalır → "Geçersiz diziliş 2-… (kural 5)."
- [ ] ❌ Yedekteki bir oyuncuyu kaptan yapın → "Kaptan ilk 11'den seçilmeli (kural 6)."

## 4. Transfer (transaction 3)

Transfer o günün fiyatıyla yapılır (kural 9); bugünün fiyatları yazılmamışsa transfer "Bugünün oyuncu fiyatları henüz
yazılmamış …" der (0. bölümdeki gece güncellemesine bakın).

- [ ] `deneme1` → Transfer Pazarı: mevki = DF, kulüp = Galatasaray, sırala = form → liste değişir. Bir oyuncunun adına tıklayın → oyuncu detayı, fiyat grafiği, haftalık puanlar.
- [ ] `deneme1` ucuz bir defansı kadrosundaki bir defansın yerine alır → "Transfer tamamlandı; ücretsiz hakkınız olmadığı için bu haftanın puanından 4 puan düşülecek." (yeni takımın ücretsiz hakkı 0; hak her transfer kilidinde +1 eklenir). Bakiye değişir, geçmişte görünür.
- [ ] ❌ `deneme1`, 3 oyuncusu olan kulüpten, o kulüpten olmayan bir oyuncunun yerine 4. oyuncuyu almayı dener → "… kulübünden 3'ten fazla oyuncu olamaz (kural 3)."
- [ ] ❌ `demo1` (bakiye 0,1): mevki = FV, sırala = "Fiyat (pahalı)" ile en pahalı forveti en ucuz forvetinin yerine almayı dener → "Bakiye yetersiz: bakiye negatif olamaz (kural 4)."; bakiye ve transfer hakkı **değişmez**.

## 5. Ligler (transaction 4 ve 5)

- [ ] `demo1` → Liglerim → "Kampüs Ligi" → sıralama ve **sıra değişimi** (S1) ile kötü transferler tablosu (S5).
- [ ] `demo1` → "TOBB H2H Ligi" → H2H puan durumu ve fikstür sonuçları; Liglerim'deki "Sıram" H2H puan durumundaki sıradır.
- [ ] `demo1` → yeni özel lig kurun (biçim **H2H**) → "Lig kuruldu. Davet kodu: …"
- [ ] ❌ Lig sayfasında "H2H fikstürünü oluştur" (tek takım varken) → "H2H liginde takım sayısı çift olmalı; şu an 1 (kural 11)."
- [ ] `deneme1` ile girin → Liglerim → davet koduyla katılın → "… ligine katıldınız."
- [ ] `demo1` ile girin → aynı ligde "H2H fikstürünü oluştur" → "Fikstür oluşturuldu: … eşleşme. Artık lige katılınamaz ve ligden ayrılınamaz."
- [ ] ❌ `deneme1` o ligden ayrılmayı dener → "H2H fikstürü oluşturulmuş ligden ayrılamazsınız (kural 11)." (Ret COMMIT anında ertelenmiş yabancı anahtardan gelir: DEFERRABLE FK.)
- [ ] ❌ `deneme1` → Liglerim → "Genel Lig 2026" → **Ligden ayrıl** → "Yalnızca özel liglerden ayrılabilirsiniz; genel ve kulüp liglerine üyelik otomatiktir."

## 6. Haftanın yaşam döngüsü (transaction 6, 7, 8, 9)

Bu sırayla yapın:

- [ ] ❌ `editor` → Maç Merkezi (31. hafta) → **Simüle et** → "Maç sonucu, haftanın transferleri kilitlendikten sonra girilir (hafta durumu: ACIK)."
- [ ] **Transfer kilidi** (transaction 7). İki yoldan birini seçin:
  - **Düz:** `yonetici` → Hafta Yönetimi → **Transferleri kilitle** → "31. hafta kilitlendi: … takıma transfer hakkı eklendi, … kadro 32. haftaya kopyalandı." Tabloda 31 KILITLI, 32 ACIK olur.
  - **İki eşzamanlı oturumla** (ara raporda söz verilen gösterim; transfer ve ilk 11 önce kendi takım satırını kilitler,
    kilit tüm takım satırlarını kilitlediği için süren bir transferi bekler, kilitlenme olmaz):
    1. `demo1` ile (bir tarayıcıda) Transfer Pazarı'nı açık bırakın (31. hafta formu).
    2. SQL Shell'de (`postgres` kullanıcısıyla, `\c derbyday`) demo1'in süren bir transferini taklit edin:
       ```
       BEGIN;
       SELECT takim_id FROM FanteziTakim WHERE takim_id = 1 FOR UPDATE;
       ```
    3. `yonetici` ile (diğer tarayıcıda) **Transferleri kilitle** → sayfa bekler (kilit demo1'in takım satırını bekliyor).
    4. SQL Shell'de `COMMIT;` → yönetici sayfası hemen "31. hafta kilitlendi …" der.
    5. ❌ `demo1`'in açık kalan 31. hafta formundan transfer yapmayı deneyin → "İşlem yaptığınız haftanın transferleri kilitlendi; işlem geri alındı (ROLLBACK). Şu an 32. haftanın transfer dönemi açık, sayfayı yenileyin." (Transfer sessizce sonraki haftaya yazılmaz. Mesaj "Haftanın transfer kapanışı geçti …" ise 32. haftanın kapanışı geçmiştir: Hafta Yönetimi'nde 32. haftanın kapanışını ileri çekip yeniden deneyin.)
- [ ] ❌ `yonetici` → 31. haftayı kapat → "9 maçın sonucu girilmemiş ve ertelenmemiş; hafta kapatılamaz."
- [ ] `editor` → Maç Merkezi → bir maçta ❌ **Hatalı skorla dene** → "Gol olayı sayısı skorla tutmuyor … Tüm maç kaydı geri alındı (ROLLBACK)."; maç hâlâ PLANLANDI, olay sayısı 0.
- [ ] `editor` → bir maçta **Elle gir**: ev skorunu 1 yapın, "+ Olay ekle" ile bir kart girip kaydedin → ❌ "Gol olayı sayısı skorla tutmuyor …"; form, girilen skor, kadro ve olaylarla geri gelir. Bir gol olayı (atan + asist) ekleyip kaydedin → "Maç sonucu, kadrosu ve olayları tek transaction'da kaydedildi: 1 - 0". Skora tıklayınca olaylar ve maç kadrosu görünür.
- [ ] ❌ Elle girişte kadrosunda olmayan (dakikası boş) bir oyuncuya kart girin → "Maç kadrosunda olmayan oyuncuya olay girildi; işlem geri alındı."
- [ ] Bir maçı **Ertele** → ERTELENDI. (İsteğe bağlı: Veri Yönetimi → **Fikstür** → 31. hafta → ertelenen maça yeni tarih verip **Yeniden planla** → "Ertelenen maç yeniden planlandı; turunu (haftasını) korur." Maç yeniden PLANLANDI olur; ya sonucunu girin ya da tekrar erteleyin, yoksa hafta kapanmaz.)
- [ ] ❌ Fikstür → 31. haftaya o hafta zaten oynayan bir kulüple maç eklemeyi deneyin → "… bu hafta zaten bir maç yapıyor; bir kulüp haftada tek maç yapar."
- [ ] Maç Merkezi → **Haftayı simüle et** → kalan maçlar girilir.
- [ ] (İsteğe bağlı) Bir maçta **Sonucu sil** → olaylar silinir, maç PLANLANDI'ya döner; sonra tekrar girin.
- [ ] `yonetici` → 31. haftayı kapat → "31. hafta kapandı: … takımın puanı hesaplandı."
- [ ] ❌ `editor` → kapanmış 31. haftada **Sonucu sil** → "Kapanmış haftanın sonuçları silinemez (kural 12)."
- [ ] ❌ `yonetici` → Hafta Yönetimi → **Bir geceyi işle** → "İşlenecek gece yok: fiyatlar … gününe kadar yazılmış; bugünün (…) gecesi gün bitince (zamanlayıcı her gece 00:05'te) işlenir." (Başarılı çalışma için 0. bölüme bakın.)
- [ ] `demo1` → Puanlarım → 31. hafta: her oyuncu için olay sayısı ve parantez içinde o olaydan gelen puan; kaptan ×2, yedekler soluk.

## 7. Diğer yönetim ve veri ekranları

- [ ] ❌ `yonetici` → **Puan Kuralları** menüsü (Kurallar ve mevkiler sayfası) → Puan kuralları sekmesi: bir kuralı değiştirin → "Sezon başladı; puan kuralları yalnızca sezon başlamadan değiştirilebilir (kural 12)."
- [ ] ❌ Aynı sayfada **Oyuncu mevkileri** sekmesi: bir oyuncunun mevkiini değiştirin → "Sezon başladı; oyuncu mevkileri sezon içinde değiştirilmez (kural 12)."
- [ ] `yonetici` → Kullanıcılar → `deneme1` arayın, hesap türünü ANALIST yapın (yeniden girişte geçerli).
- [ ] `editor` → Veri Yönetimi → yeni oyuncu ekleyin (başlangıç fiyatı 5.0) → listede görünür → Sil → silinir. "Serbest oyuncular" bağlantısı kulübü olmayanları listeler; oyuncunun kulübü seçilip **Değiştir** ile güncellenir.
- [ ] ❌ `editor` → geçmişi olan bir oyuncuyu Sil → "Bu kayda bağlı kayıtlar olduğu için silinemez (ON DELETE RESTRICT: …)."

## 8. Raporlar ve indeksler (demoda gösterilecek kısım)

- [ ] `analist` → Raporlar → S1…S8 ve indeks deneyi sorguları U1…U5; her biri sonuç verir, altta "SQL" açılınca sorgu görünür.
      (S8 tarihe bağlıdır: son 28 günde fiyatı artan oyuncuları gösterir. Sentetik verideki son fiyat hareketi 1 Aralık
      2026'da olduğu için satır sayısı Aralık boyunca azalır, 29 Aralık 2026'dan itibaren S8 "Sonuç yok." gösterir; bu
      ara rapordaki "son 4 hafta" tanımının sonucudur, hata değildir. Planı ve indeks karşılaştırması yine çalışır.)
- [ ] S2 → **İndeks etkisi: indeksli / indekssiz** → iki plan yan yana: indekssizde `Parallel Seq Scan on kadrosecimi`, indekslide `Bitmap Index Scan on ix_kadro_hafta_oyuncu`; tahmini maliyet ve gerçek süre oranları ortadaki koyu kartta.
- [ ] U1 → **İndeks etkisi** → indeksli planda `Index Scan using ix_thp_hafta_puan`: ilk 10 satır indeksten sıralı okunur; maliyet yüzlerce kat düşer.
- [ ] `analist` ile `/takim` adresine gidin → 403 "Erişim yok" (menü kapalı). `/%79onetici/haftalar` gibi kodlanmış adresler de 403 döner.
- [ ] SQL Shell'de gerçek indeks karşılaştırması (uygulama kapalıyken; indeksler bir transaction içinde silinip ROLLBACK ile geri gelir):
      ```
      \c derbyday
      \cd '<PROJE>/db'
      \o explain_sonuc.txt
      \i 07_explain.sql
      \o
      ```
      `db\explain_sonuc.txt` içinde her sorgu iki kez var (INDEKSSIZ / INDEKSLI); `Execution Time` değerlerini karşılaştırın.

## 9. Testler

- [ ] Uygulamayı kapatın ve SQL Shell'i kapatın (ya da `\c postgres` yapın): kopya alınırken `derbyday`'e bağlı oturum
      olmamalı. PostgreSQL'in `bin` klasörü PATH'te olmalı. `app\test_calistir.bat` → `postgres` şifresi başta ve sonda
      sorulur (bir kez girmek için önce `set PGPASSWORD=...`) → "Tests run: 60, Failures: 0, Errors: 0" ve "TUM TESTLER GECTI."

## Baştan kurma (demodan önce)

Uygulama açıksa önce `calistir.bat` penceresini kapatın (Ctrl+C); yoksa `DROP DATABASE` "başka oturumlar bağlı" hatası verir.
SQL Shell'de `postgres` veritabanına bağlıyken:

```
DROP DATABASE derbyday;
CREATE DATABASE derbyday ENCODING 'UTF8' TEMPLATE template0;
\c derbyday
\encoding UTF8
\cd '<PROJE>/db'
\i 01_schema.sql
\i 02_seed_rules.sql
\i 03_views.sql
\cd '<PROJE>/datagen'
\i load.sql
\cd '<PROJE>/db'
\i 04_roles.sql
\i 05_indexes.sql
```

CSV dosyaları `datagen\csv` klasöründe durduğu için `generate.py`'yi yeniden çalıştırmaya gerek yoktur. Kurulumdan
sonra 31. hafta ACIK, 32. hafta BEKLIYOR ve KadroSecimi 4.650.000 satır olmalıdır. Uygulama ilk açılışta 30 Kasım'dan
bugüne kadar olan gecelerin fiyatlarını kendisi yazar.

**Provalar arasında hızlı dönüş (isteğe bağlı).** Baştan kurma biter bitmez, uygulamayı açmadan, temiz bir kopya alın:

```
VACUUM ANALYZE;
\c postgres
CREATE DATABASE derbyday_temiz TEMPLATE derbyday;
```

Her provadan sonra uygulamayı kapatıp `postgres` veritabanına bağlıyken birkaç saniyede başa dönün:

```
DROP DATABASE derbyday;
CREATE DATABASE derbyday TEMPLATE derbyday_temiz;
```
