# DerbyDay – Fantezi Futbol Ligi Platformu (BIL372)

PostgreSQL 16 üzerinde 22 tabloluk veritabanı ve ona yalnızca JDBC ile bağlanan üç katmanlı Spring Boot web
uygulaması. Proje 4 ana klasörden oluşur:

| Klasör | Ne var | Ne zaman kullanılır |
|---|---|---|
| `db\` | Veritabanının SQL dosyaları (numara sırasıyla çalıştırılır), testler ve doğrulama | Kurulumda ve demoda |
| `datagen\` | Sentetik veri üreticisi (Python) ve toplu yükleme betiği | Kurulumda bir kez |
| `app\` | Java web uygulaması ve uçtan uca testleri | Demoda (`calistir.bat`), testte (`test_calistir.bat`) |
| `rapor\` | Son rapor (LaTeX + PDF), şekiller ve ölçüm çıktıları | Teslimde |

## Dosyalar

```
DerbyDay\
├── README.md                    ← bu dosya: kurulum
├── DENEME_REHBERI.md            ← uygulamada adım adım denenecekler (demo senaryosu)
├── db\                          VERİTABANI
│   ├── 01_schema.sql            22 tablo, anahtarlar, CHECK/UNIQUE, silme/güncelleme kuralları
│   ├── 02_seed_rules.sql        sezon + 44 puan kuralı
│   ├── 03_views.sql             5 görünüm (puan hesabı ve olay bazında puan dökümü, sıralamalar)
│   ├── test_puanlama.sql        puan hesabının elle hesaplanmış değerlerle testi (iz bırakmaz)
│   ├── 04_roles.sql             5 veritabanı rolü, GRANT/REVOKE, satır düzeyi güvenlik (RLS)
│   ├── 05_indexes.sql           7 indeks (veri yüklendikten sonra)
│   ├── 06_queries.sql           analitik sorgular S1–S8 (uygulama da bu dosyayı okur)
│   ├── 07_explain.sql           indeks öncesi / sonrası EXPLAIN ANALYZE ölçümü
│   ├── 07_explain_sorgular.sql  07'nin ölçtüğü sorgular, U1–U5 dahil (elle çalıştırılmaz)
│   └── veri_dogrulama.sql       verinin 13 iş kuralına uyumu (28 denetim, hepsi 0 olmalı)
├── datagen\                     SENTETİK VERİ
│   ├── generate.py              CSV üretir → datagen\csv\ (yaklaşık 1–2 dk)
│   ├── requirements.txt         Python bağımlılığı (Faker, sürümü sabit)
│   └── load.sql                 CSV'leri \copy ile toplu yükler, 30 haftanın puanını hesaplar
├── app\                         JAVA UYGULAMASI
│   ├── calistir.bat             ← çift tıkla, http://localhost:8080
│   ├── test_calistir.bat        uçtan uca testler (veritabanının kopyasında)
│   ├── pom.xml                  Maven ayarları ve bağımlılıklar
│   ├── kod\web\                 SUNUM KATMANI: denetleyiciler, yetki denetimi, zamanlayıcı
│   ├── kod\servis\              İŞ KATMANI: iş kuralları ve 10 transaction
│   ├── kod\db\                  VERİ KATMANI: JDBC, rol başına bağlantı havuzu, Db.islem (BEGIN/COMMIT/ROLLBACK)
│   ├── arayuz\                  Thymeleaf sayfaları, CSS, application.properties
│   └── test\uctanuca\           JUnit 5 + Spring Boot uçtan uca testleri
└── rapor\                       SON RAPOR
    ├── rapor.tex / rapor.pdf    IEEE biçiminde son rapor
    ├── rapor_overleaf.zip       Overleaf'e yüklemek için (tex + şekiller)
    ├── sekiller\                diyagramlar ve ekran görüntüleri
    └── olcumler\                rapordaki EXPLAIN ANALYZE ölçümlerinin ham çıktıları
```

Uygulama çalışınca oluşan `app\target\` Maven'ın derleme çıktısıdır; silinebilir.

## Kurulum (bir kez)

Gereken: **PostgreSQL 16+**, **Python 3.10+** ve **Java 17+** (JDK). Maven gerekmez: `calistir.bat` yoksa bir kez indirir.
Arayüz yazı tiplerini Google Fonts'tan yükler; internet yoksa ya da yazı tipi sunucusuna 3 saniyede ulaşılamazsa
sistemdeki yedek yazı tipleri kullanılır (görünüm rapordaki ekran görüntülerinden biraz farklı olur).

Aşağıda `<PROJE>` reponun bilgisayarınızdaki klasörüdür (ör. `C:/Users/ad/Desktop/DerbyDay`).
psql içindeki yollarda ters bölü yerine `/` kullanın.

**1. SQL Shell (psql)** açın, varsayılanlar için Enter'a basıp `postgres` şifresini girin:
```
CREATE DATABASE derbyday ENCODING 'UTF8' TEMPLATE template0;
\c derbyday
\encoding UTF8
\cd '<PROJE>/db'
\i 01_schema.sql
\i 02_seed_rules.sql
\i 03_views.sql
\i test_puanlama.sql
```
`test_puanlama.sql` sonunda "beklenen degerlerle ayni" bildirimi görülmeli; veritabanında satır bırakmaz.

**2. Komut satırında (cmd)** veriyi üretin:
```
cd /d <PROJE>\datagen
py -m pip install -r requirements.txt
py generate.py
```
(`py` yoksa `python`.) Çıktı `datagen\csv\` klasörüne yazılır (yaklaşık 125 MB; Git'e girmez).

**3. SQL Shell'e dönün:** toplu yükleyin (yaklaşık 2–3 dk), rolleri ve indeksleri kurun, doğrulayın:
```
\cd '<PROJE>/datagen'
\i load.sql
\cd '<PROJE>/db'
\i 04_roles.sql
\i 05_indexes.sql
\i veri_dogrulama.sql
```
Doğrulamada her satırın `ihlal` değeri `0` olmalı.

**4. Uygulama:** `app\calistir.bat` → http://localhost:8080

> `03_views.sql` sonradan yeniden çalıştırılırsa görünümlerin yetkileri için `04_roles.sql` de yeniden çalıştırılmalıdır.

## Hazır hesaplar (şifre `derby123`)

| Kullanıcı adı | Hesap türü | Bağlandığı veritabanı rolü |
|---|---|---|
| `demo1`, `demo2` | KULLANICI (menajer) | `dd_kullanici` |
| `editor` | EDITOR | `dd_editor` |
| `yonetici` | YONETICI | `dd_yonetici` |
| `analist` | ANALIST | `dd_analist` |

Giriş ve kayıt ekranı `dd_giris` rolünü kullanır. Veritabanı rollerinin geliştirme şifresi `derbyday`
(`app\arayuz\application.properties`); gerçek kurulumda değiştirilmelidir.

## Veri senaryosu

Verinin "bugünü" 30 Kasım 2026: 1–30. haftalar oynandı ve kapandı, 31. hafta transfere açık (kapanış 4 Aralık 2026 18:00),
32–34. haftalar bekliyor. 18 kulüp, 504 oyuncu, 10.000 takım, 2.500 özel lig (614'ü H2H).
Satır sayıları: KadroSecimi 4,65 M · TakimHaftaPuani 300 K · Transfer 267 K · OyuncuFiyatGecmisi 108 K · LigMaci 83,5 K.

Demo 4 Aralık 18:00'den sonra yapılacaksa yönetici, Hafta Yönetimi'nde 31. haftanın kapanış zamanını ileri bir tarihe çeker.
Demo 11 Aralık 18:00'den sonraysa, kilitten sonra açılacak 32. haftanın kapanışını da 31'inkinden sonraya çeker.
S8 (son 28 günde fiyatı yükselenler) tarihe bağlıdır: verideki son fiyat hareketi 1 Aralık 2026'da olduğu için
29 Aralık 2026'dan itibaren sonuç döndürmez.

## Zamanlanmış görevler

`app\arayuz\application.properties`:

- `derbyday.zamanlayici.fiyat=true` – gece fiyat güncellemesi her gece 00:05'te ve uygulama açılışında, bitmiş ama
  işlenmemiş günler için kendiliğinden çalışır (transfer o günün fiyatıyla yapıldığı için açık kalmalı).
- `derbyday.zamanlayici.transfer-kilidi=false` – açılırsa transfer kapanışı gelen hafta her dakika denetlenip
  kendiliğinden kilitlenir. Demo verisi geçmiş bir takvime göre üretildiği için kapalıdır; kilit Hafta Yönetimi'nden yapılır.

Ayar komut satırından da verilebilir: `calistir.bat --derbyday.zamanlayici.fiyat=false`

## Testler

`app\test_calistir.bat`: `derbyday`'in bir kopyasını (`derbyday_test`) oluşturur, 60 uçtan uca testi (10 transaction'ın
başarılı durumu ve ROLLBACK nedenleri, ret durumlarında verinin değişmediği, RLS ve rol yetkileri, eşzamanlı transfer ile
transfer kilidi, analitik sorgular, indeks planları, menü yetkileri) çalıştırır ve kopyayı siler. Asıl veritabanı değişmez.

Çalıştırmadan önce: uygulamayı kapatın ve SQL Shell / pgAdmin'de `derbyday`'e bağlı pencere bırakmayın (kopya alınırken
başka bağlantı olmamalı). PostgreSQL'in `bin` klasörü (ör. `C:\Program Files\PostgreSQL\16\bin`) PATH'te olmalı;
`postgres` şifresi başta ve sonda sorulur (bir kez girmek için önce `set PGPASSWORD=...`). Beklenen sonuç: "Tests run: 60, Failures: 0, Errors: 0" ve
"TUM TESTLER GECTI."

## İndeks ölçümü

SQL Shell'de, uygulama kapalıyken:
```
\c derbyday
\cd '<PROJE>/db'
\o explain_sonuc.txt
\i 07_explain.sql
\o
```
`explain_sonuc.txt` içinde her sorgu iki kez var (INDEKSSIZ / INDEKSLI). İndeksler bir transaction içinde silinip
ROLLBACK ile geri getirildiği için betik yarıda kesilse de indeksler kaybolmaz. Raporda kullanılan ölçümler
`rapor\olcumler\` klasöründedir. Uygulamada aynı karşılaştırma Raporlar → "İndeks etkisi" düğmesindedir.

## Rapor

`rapor\rapor.pdf` hazır. Düzenlemek için:
- **Overleaf:** `rapor_overleaf.zip` → New Project → Upload Project, derleyici pdfLaTeX.
- **Kendi bilgisayarında:** `rapor` klasöründe `pdflatex rapor.tex` (iki kez) ya da `tectonic rapor.tex`.
