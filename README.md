# DerbyDay – Fantezi Futbol Ligi Platformu (BIL372)

Proje 5 ana klasörden oluşur. Her klasör tek bir işi yapar:

| Klasör | Ne var | Ne zaman kullanılır |
|---|---|---|
| `db\` | Veritabanının SQL dosyaları (01–07), numara sırasıyla çalıştırılır | Kurulumda ve demoda |
| `datagen\` | Sentetik veri üreticisi (Python) ve toplu yükleme betiği | Kurulumda bir kez |
| `app\` | Java web uygulaması | Demoda (`calistir.bat`) |
| `rapor\` | Son rapor (LaTeX + PDF) ve şekiller | Teslimde |
| (kök) | `README.md` bu dosya, `DENEME_REHBERI.md` denenecekler listesi | — |

## Dosyalar tek tek

```
derbyday\
├── README.md                    ← bu dosya
├── DENEME_REHBERI.md            ← uygulamada adım adım denenecekler
│
├── db\                          VERİTABANI (01→05 sırayla çalıştırılır)
│   ├── 01_schema.sql            22 tablo, anahtarlar, CHECK/UNIQUE, silme kuralları
│   ├── 02_seed_rules.sql        sezon + 44 puan kuralı
│   ├── 03_views.sql             5 görünüm (puan hesabı, sıralamalar)
│   ├── 04_roles.sql             5 veritabanı rolü, GRANT/REVOKE, RLS
│   ├── 05_indexes.sql           7 indeks (veri yüklendikten sonra)
│   ├── 06_queries.sql           analitik sorgular S1–S8
│   ├── 07_explain.sql           indeks öncesi/sonrası ölçüm
│   ├── 07_explain_sorgular.sql  07'nin kullandığı sorgular (elle çalıştırılmaz)
│   ├── test_puanlama.sql        puan hesabının elle doğrulanması (boş veritabanında)
│   └── veri_dogrulama.sql       yüklenen verinin 13 iş kuralına uyumu
│
├── datagen\                     SENTETİK VERİ
│   ├── generate.py              CSV üretir → datagen\csv\
│   ├── load.sql                 CSV'leri toplu yükler, 30 haftanın puanını hesaplar
│   └── csv\                     (generate.py oluşturur)
│
├── app\                         JAVA UYGULAMASI
│   ├── calistir.bat             ← çift tıkla, http://localhost:8080
│   ├── pom.xml                  Maven ayarları ve bağımlılıklar
│   ├── kod\
│   │   ├── web\                 SUNUM KATMANI: sayfa denetleyicileri, başlangıç sınıfı
│   │   ├── servis\              İŞ KATMANI: iş kuralları ve 9 transaction
│   │   └── db\                  VERİ KATMANI: JDBC, Db.islem (BEGIN/COMMIT/ROLLBACK)
│   └── arayuz\
│       ├── application.properties   veritabanı adresi ve rol şifresi
│       ├── templates\           HTML sayfaları
│       └── static\css\          stil dosyası
│
└── rapor\                       SON RAPOR
    ├── rapor.tex                IEEE formatında LaTeX kaynak
    ├── rapor.pdf                derlenmiş hâli
    ├── rapor_overleaf.zip       Overleaf'e yüklemek için (tex + şekiller)
    └── sekiller\                diyagramlar; ekran görüntüleri buraya
```

Uygulama çalışınca `app\target\` klasörü oluşur: Maven'ın derleme çıktısıdır, silinebilir, her çalıştırmada yeniden oluşur.

## Kurulum (bir kez)

Gereken: PostgreSQL 16+, Python 3 (`pip install faker`), Java 17+.

**1. SQL Shell (psql)** aç, dört kez Enter'a bas, şifreni gir:
```
CREATE DATABASE derbyday ENCODING 'UTF8' TEMPLATE template0;
\c derbyday
\encoding UTF8
\cd 'C:/Users/aadil/Desktop/BIL372/derbyday/db'
\i 01_schema.sql
\i 02_seed_rules.sql
\i 03_views.sql
```

**2. cmd** penceresinde veriyi üret (yaklaşık 1 dk):
```
cd C:\Users\aadil\Desktop\BIL372\derbyday\datagen
python generate.py
```

**3. SQL Shell'e dön:** yükle (yaklaşık 2 dk), rolleri ve indeksleri kur, doğrula:
```
\cd ../datagen
\i load.sql
\cd ../db
\i 04_roles.sql
\i 05_indexes.sql
\i veri_dogrulama.sql
```
Doğrulamada her satır `0` olmalı.

**4. Uygulama:** `app\calistir.bat` → http://localhost:8080

## Hazır hesaplar (şifre `derby123`)

| Kullanıcı adı | Hesap türü | Bağlandığı veritabanı rolü |
|---|---|---|
| `demo1`, `demo2` | KULLANICI | `dd_kullanici` |
| `editor` | EDITOR | `dd_editor` |
| `yonetici` | YONETICI | `dd_yonetici` |
| `analist` | ANALIST | `dd_analist` |

Veritabanı rollerinin şifresi `derbyday` (`app\arayuz\application.properties`).

## Veri senaryosu

Bugün = 30 Kasım 2026. 1–30. haftalar oynandı ve kapandı; 31. hafta transfere açık (kapanış 4 Aralık 18:00).
18 kulüp, 504 oyuncu, 10.000 takım, 2.500 özel lig (yaklaşık 1/4'ü H2H).
Satır sayıları: KadroSecimi 4,65 M · TakimHaftaPuani 300 K · Transfer 267 K · OyuncuFiyatGecmisi 108 K.

## Rapor

`rapor\rapor.pdf` hazır. Düzenlemek için iki yol var:
- **Overleaf:** `rapor_overleaf.zip` dosyasını "New Project → Upload Project" ile yükle, derleyici pdfLaTeX.
- **Kendi bilgisayarında:** MiKTeX kuruluysa `rapor` klasöründe `pdflatex rapor.tex` (iki kez).

Ekran görüntülerini `rapor\sekiller\` altına `ekran_takim.png`, `ekran_mac_merkezi.png`, `ekran_rapor.png` adlarıyla
koyunca rapordaki yer tutucuların yerine kendiliğinden geçer.
