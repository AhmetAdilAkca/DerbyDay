-- =====================================================================
-- DerbyDay - Fantezi Futbol Ligi Platformu
-- 01_schema.sql : 22 tablo, anahtarlar, CHECK/UNIQUE kisitlari,
--                 ON DELETE / ON UPDATE kurallari  (Ara Rapor Bolum 4-5)
-- VTYS: PostgreSQL 16
-- Calistirma:  psql -U postgres -d derbyday -f 01_schema.sql
-- =====================================================================

DROP SCHEMA IF EXISTS public CASCADE;
CREATE SCHEMA public;

-- =====================================================================
-- GERCEK FUTBOL KATMANI (11 tablo)
-- =====================================================================

CREATE TABLE Kulup (
    kulup_id    SERIAL       PRIMARY KEY,
    ad          VARCHAR(60)  NOT NULL UNIQUE,
    kisa_ad     VARCHAR(5)   NOT NULL UNIQUE,
    sehir       VARCHAR(40)
);

CREATE TABLE Oyuncu (
    oyuncu_id     SERIAL        PRIMARY KEY,
    ad_soyad      VARCHAR(80)   NOT NULL,
    dogum_tarihi  DATE,
    mevki         CHAR(2)       NOT NULL CHECK (mevki IN ('KL','DF','OS','FV')),
    guncel_fiyat  NUMERIC(4,1)  NOT NULL CHECK (guncel_fiyat >= 4.0),          -- kural 9
    kulup_id      INT           REFERENCES Kulup(kulup_id)
                                ON DELETE SET NULL ON UPDATE CASCADE           -- serbest oyuncu
);

CREATE TABLE Sezon (
    sezon_id          SERIAL       PRIMARY KEY,
    ad                VARCHAR(20)  NOT NULL UNIQUE,                           -- '2026-27'
    baslangic_tarihi  DATE         NOT NULL,
    bitis_tarihi      DATE         NOT NULL,
    CHECK (bitis_tarihi > baslangic_tarihi)
);

CREATE TABLE Hafta (
    hafta_id          SERIAL      PRIMARY KEY,
    sezon_id          INT         NOT NULL REFERENCES Sezon(sezon_id)
                                  ON DELETE RESTRICT ON UPDATE CASCADE,
    hafta_no          SMALLINT    NOT NULL CHECK (hafta_no BETWEEN 1 AND 38),
    transfer_kapanis  TIMESTAMP   NOT NULL,
    durum             VARCHAR(12) NOT NULL DEFAULT 'BEKLIYOR'
                      CHECK (durum IN ('BEKLIYOR','ACIK','KILITLI','TAMAMLANDI')),
    UNIQUE (sezon_id, hafta_no)
);

CREATE TABLE Mac (
    mac_id           SERIAL      PRIMARY KEY,
    hafta_id         INT         NOT NULL REFERENCES Hafta(hafta_id)
                                 ON DELETE RESTRICT ON UPDATE CASCADE,
    ev_kulup_id      INT         NOT NULL REFERENCES Kulup(kulup_id)
                                 ON DELETE RESTRICT ON UPDATE CASCADE,
    dep_kulup_id     INT         NOT NULL REFERENCES Kulup(kulup_id)
                                 ON DELETE RESTRICT ON UPDATE CASCADE,
    baslama_zamani   TIMESTAMP   NOT NULL,
    ev_skor          SMALLINT    CHECK (ev_skor  >= 0),                      -- oynanmadan NULL
    dep_skor         SMALLINT    CHECK (dep_skor >= 0),
    durum            VARCHAR(10) NOT NULL DEFAULT 'PLANLANDI'
                     CHECK (durum IN ('PLANLANDI','OYNANDI','ERTELENDI')),
    CHECK (ev_kulup_id <> dep_kulup_id),
    CHECK (durum <> 'OYNANDI' OR (ev_skor IS NOT NULL AND dep_skor IS NOT NULL)),
    UNIQUE (hafta_id, ev_kulup_id),
    UNIQUE (hafta_id, dep_kulup_id)
);

CREATE TABLE MacKadrosu (
    mac_id     INT       NOT NULL REFERENCES Mac(mac_id)
                         ON DELETE CASCADE ON UPDATE CASCADE,
    oyuncu_id  INT       NOT NULL REFERENCES Oyuncu(oyuncu_id)
                         ON DELETE RESTRICT ON UPDATE CASCADE,
    taraf      CHAR(3)   NOT NULL CHECK (taraf IN ('EV','DEP')),
    ilk11_mi   BOOLEAN   NOT NULL,
    dakika     SMALLINT  NOT NULL CHECK (dakika BETWEEN 0 AND 120),         -- oynadigi sure
    PRIMARY KEY (mac_id, oyuncu_id)
);

-- Olay: Mac'in zayif varligi (kismi anahtar sira_no)
CREATE TABLE Olay (
    mac_id     INT          NOT NULL REFERENCES Mac(mac_id)
                            ON DELETE CASCADE ON UPDATE CASCADE,
    sira_no    SMALLINT     NOT NULL CHECK (sira_no > 0),
    dakika     SMALLINT     NOT NULL CHECK (dakika BETWEEN 0 AND 120),
    oyuncu_id  INT          NOT NULL REFERENCES Oyuncu(oyuncu_id)
                            ON DELETE RESTRICT ON UPDATE CASCADE,
    olay_tipi  VARCHAR(16)  NOT NULL
               CHECK (olay_tipi IN ('GOL','KART','DEGISIKLIK',
                                    'KURTARIS','PENALTI_KURTARMA','PENALTI_KACIRMA')),
    PRIMARY KEY (mac_id, sira_no)
);

-- Olay'in ayrik ve kismi alt siniflari
CREATE TABLE Gol (
    mac_id           INT          NOT NULL,
    sira_no          SMALLINT     NOT NULL,
    gol_tipi         VARCHAR(14)  NOT NULL DEFAULT 'NORMAL'
                     CHECK (gol_tipi IN ('NORMAL','PENALTI','KENDI_KALESINE')),
    asist_oyuncu_id  INT          REFERENCES Oyuncu(oyuncu_id)
                                  ON DELETE RESTRICT ON UPDATE CASCADE,       -- asistsiz gol olabilir
    PRIMARY KEY (mac_id, sira_no),
    FOREIGN KEY (mac_id, sira_no) REFERENCES Olay(mac_id, sira_no)
        ON DELETE CASCADE ON UPDATE CASCADE,
    CHECK (gol_tipi <> 'KENDI_KALESINE' OR asist_oyuncu_id IS NULL)
);

CREATE TABLE Kart (
    mac_id          INT         NOT NULL,
    sira_no         SMALLINT    NOT NULL,
    renk            VARCHAR(7)  NOT NULL CHECK (renk IN ('SARI','KIRMIZI')),
    ikinci_sari_mi  BOOLEAN     NOT NULL DEFAULT FALSE,
    PRIMARY KEY (mac_id, sira_no),
    FOREIGN KEY (mac_id, sira_no) REFERENCES Olay(mac_id, sira_no)
        ON DELETE CASCADE ON UPDATE CASCADE,
    CHECK (NOT ikinci_sari_mi OR renk = 'KIRMIZI')     -- ikinci sari => kirmizi kart
);

CREATE TABLE Degisiklik (
    mac_id           INT       NOT NULL,
    sira_no          SMALLINT  NOT NULL,
    giren_oyuncu_id  INT       NOT NULL REFERENCES Oyuncu(oyuncu_id)
                               ON DELETE RESTRICT ON UPDATE CASCADE,
    PRIMARY KEY (mac_id, sira_no),
    FOREIGN KEY (mac_id, sira_no) REFERENCES Olay(mac_id, sira_no)
        ON DELETE CASCADE ON UPDATE CASCADE
);

-- PuanKurali: Sezon'un zayif varligi (kismi anahtar mevki + kural)
CREATE TABLE PuanKurali (
    sezon_id  INT          NOT NULL REFERENCES Sezon(sezon_id)
                           ON DELETE RESTRICT ON UPDATE CASCADE,
    mevki     CHAR(2)      NOT NULL CHECK (mevki IN ('KL','DF','OS','FV')),
    kural     VARCHAR(20)  NOT NULL
              CHECK (kural IN ('OYNAMA_1_59','OYNAMA_60','GOL','ASIST','GOL_YEMEME',
                               'UC_KURTARIS','PENALTI_KURTARMA','PENALTI_KACIRMA',
                               'SARI_KART','KIRMIZI_KART','KENDI_KALESINE')),
    puan      SMALLINT     NOT NULL,
    PRIMARY KEY (sezon_id, mevki, kural)
);

-- =====================================================================
-- FANTEZI KATMANI (11 tablo)
-- =====================================================================

CREATE TABLE Kullanici (
    kullanici_id     SERIAL        PRIMARY KEY,
    kullanici_adi    VARCHAR(30)   NOT NULL UNIQUE,
    e_posta          VARCHAR(120)  NOT NULL UNIQUE,
    sifre_hash       VARCHAR(100)  NOT NULL,
    hesap_turu       VARCHAR(10)   NOT NULL DEFAULT 'KULLANICI'
                     CHECK (hesap_turu IN ('KULLANICI','EDITOR','YONETICI','ANALIST')),
    favori_kulup_id  INT           REFERENCES Kulup(kulup_id)
                                   ON DELETE SET NULL ON UPDATE CASCADE,
    kayit_tarihi     TIMESTAMP     NOT NULL DEFAULT now()
);

CREATE TABLE FanteziTakim (
    takim_id        SERIAL        PRIMARY KEY,
    kullanici_id    INT           NOT NULL REFERENCES Kullanici(kullanici_id)
                                  ON DELETE CASCADE ON UPDATE CASCADE,
    sezon_id        INT           NOT NULL REFERENCES Sezon(sezon_id)
                                  ON DELETE RESTRICT ON UPDATE CASCADE,
    takim_adi       VARCHAR(40)   NOT NULL,
    bakiye          NUMERIC(4,1)  NOT NULL DEFAULT 100.0 CHECK (bakiye >= 0),            -- kural 4
    transfer_hakki  SMALLINT      NOT NULL DEFAULT 0 CHECK (transfer_hakki BETWEEN 0 AND 5), -- kural 8
    UNIQUE (kullanici_id, sezon_id)                                                    -- kural 1
);

-- Uclu iliski: Fantezi Takim - Hafta - Oyuncu
CREATE TABLE KadroSecimi (
    takim_id   INT      NOT NULL REFERENCES FanteziTakim(takim_id)
                        ON DELETE CASCADE ON UPDATE CASCADE,
    hafta_id   INT      NOT NULL REFERENCES Hafta(hafta_id)
                        ON DELETE RESTRICT ON UPDATE CASCADE,
    oyuncu_id  INT      NOT NULL REFERENCES Oyuncu(oyuncu_id)
                        ON DELETE RESTRICT ON UPDATE CASCADE,
    ilk11_mi   BOOLEAN  NOT NULL DEFAULT FALSE,
    kaptan_mi  BOOLEAN  NOT NULL DEFAULT FALSE,
    PRIMARY KEY (takim_id, hafta_id, oyuncu_id),
    CHECK (NOT kaptan_mi OR ilk11_mi)                 -- kaptan ilk 11'dedir
);
-- Haftada en fazla bir kaptan (kural 6). Is kurali oldugu icin semayla birlikte kurulur.
CREATE UNIQUE INDEX ux_kadro_tek_kaptan ON KadroSecimi (takim_id, hafta_id) WHERE kaptan_mi;

CREATE TABLE Transfer (
    transfer_id      SERIAL    PRIMARY KEY,
    takim_id         INT       NOT NULL REFERENCES FanteziTakim(takim_id)
                               ON DELETE CASCADE ON UPDATE CASCADE,
    hafta_id         INT       NOT NULL REFERENCES Hafta(hafta_id)
                               ON DELETE RESTRICT ON UPDATE CASCADE,
    cikan_oyuncu_id  INT       NOT NULL REFERENCES Oyuncu(oyuncu_id)
                               ON DELETE RESTRICT ON UPDATE CASCADE,
    giren_oyuncu_id  INT       NOT NULL REFERENCES Oyuncu(oyuncu_id)
                               ON DELETE RESTRICT ON UPDATE CASCADE,
    tarih            DATE      NOT NULL DEFAULT CURRENT_DATE,
    puan_cezasi      SMALLINT  NOT NULL DEFAULT 0 CHECK (puan_cezasi IN (0, -4)),   -- kural 8
    CHECK (cikan_oyuncu_id <> giren_oyuncu_id)
);

-- Lig: ayrik ve tam ozellestirme (GenelLig, OzelLig)
CREATE TABLE Lig (
    lig_id            SERIAL       PRIMARY KEY,
    ad                VARCHAR(60)  NOT NULL,
    sezon_id          INT          NOT NULL REFERENCES Sezon(sezon_id)
                                   ON DELETE RESTRICT ON UPDATE CASCADE,
    lig_turu          VARCHAR(5)   NOT NULL CHECK (lig_turu IN ('GENEL','OZEL')),
    olusturma_tarihi  TIMESTAMP    NOT NULL DEFAULT now()
);

CREATE TABLE GenelLig (
    lig_id    INT  PRIMARY KEY REFERENCES Lig(lig_id)
                   ON DELETE CASCADE ON UPDATE CASCADE,
    kulup_id  INT  REFERENCES Kulup(kulup_id)          -- NULL: sezonun genel ligi
                   ON DELETE RESTRICT ON UPDATE CASCADE
);

CREATE TABLE OzelLig (
    lig_id           INT          PRIMARY KEY REFERENCES Lig(lig_id)
                                  ON DELETE CASCADE ON UPDATE CASCADE,
    davet_kodu       CHAR(8)      NOT NULL UNIQUE,
    lig_formati      VARCHAR(6)   NOT NULL CHECK (lig_formati IN ('KLASIK','H2H')),
    kurucu_takim_id  INT          REFERENCES FanteziTakim(takim_id)
                                  ON DELETE SET NULL ON UPDATE CASCADE   -- kurucu ayrilsa da lig surer
);

CREATE TABLE LigUyeligi (
    lig_id         INT        NOT NULL REFERENCES Lig(lig_id)
                              ON DELETE CASCADE ON UPDATE CASCADE,
    takim_id       INT        NOT NULL REFERENCES FanteziTakim(takim_id)
                              ON DELETE CASCADE ON UPDATE CASCADE,
    katilma_tarihi TIMESTAMP  NOT NULL DEFAULT now(),
    PRIMARY KEY (lig_id, takim_id)
);

-- H2H eslesmesi: takimlar yalnizca o ligin uyeleri olabilir, lig yalnizca ozel lig olabilir
CREATE TABLE LigMaci (
    lig_id        INT  NOT NULL REFERENCES OzelLig(lig_id)
                       ON DELETE CASCADE ON UPDATE CASCADE,
    hafta_id      INT  NOT NULL REFERENCES Hafta(hafta_id)
                       ON DELETE RESTRICT ON UPDATE CASCADE,
    ev_takim_id   INT  NOT NULL,
    dep_takim_id  INT  NOT NULL,
    PRIMARY KEY (lig_id, hafta_id, ev_takim_id),
    UNIQUE (lig_id, hafta_id, dep_takim_id),
    CHECK (ev_takim_id <> dep_takim_id),
    FOREIGN KEY (lig_id, ev_takim_id)  REFERENCES LigUyeligi(lig_id, takim_id)
        ON DELETE NO ACTION ON UPDATE CASCADE DEFERRABLE INITIALLY DEFERRED,
    FOREIGN KEY (lig_id, dep_takim_id) REFERENCES LigUyeligi(lig_id, takim_id)
        ON DELETE NO ACTION ON UPDATE CASCADE DEFERRABLE INITIALLY DEFERRED
);

CREATE TABLE TakimHaftaPuani (
    takim_id  INT       NOT NULL REFERENCES FanteziTakim(takim_id)
                        ON DELETE CASCADE ON UPDATE CASCADE,
    hafta_id  INT       NOT NULL REFERENCES Hafta(hafta_id)
                        ON DELETE RESTRICT ON UPDATE CASCADE,
    puan      SMALLINT  NOT NULL,
    PRIMARY KEY (takim_id, hafta_id)
);

-- Oyuncu Fiyati: Oyuncu'nun zayif varligi (kismi anahtar tarih)
CREATE TABLE OyuncuFiyatGecmisi (
    oyuncu_id  INT           NOT NULL REFERENCES Oyuncu(oyuncu_id)
                             ON DELETE RESTRICT ON UPDATE CASCADE,
    tarih      DATE          NOT NULL,
    fiyat      NUMERIC(4,1)  NOT NULL CHECK (fiyat >= 4.0),                  -- kural 9
    PRIMARY KEY (oyuncu_id, tarih)
);
