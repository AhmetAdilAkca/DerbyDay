-- =====================================================================
-- DerbyDay - 04_roles.sql : rol bazli erisim (Ara Rapor Bolum 6)
--   dd_giris     giris / kayit ekrani
--   dd_kullanici menajer (fantezi katmaninda yazma, RLS ile yalnizca kendi takimi)
--   dd_editor    gercek futbol verisi (kulup, oyuncu, fikstur, mac olaylari)
--   dd_yonetici  tum yetkiler, RLS'ye takilmaz (transfer kilidi, hafta kapanisi, fiyat guncellemesi)
--   dd_analist   salt okunur raporlar
--
-- Uygulama veritabanina her rolle ayri baglanti havuzu uzerinden baglanir (LOGIN).
-- Son kullanicilar bu rollerin sifrelerini bilmez; sifreler yalnizca uygulamanin
-- yapilandirmasinda durur. Gelistirme sifresi: derbyday (canli ortamda degistirilir).
--
-- Tekrar calistirilabilir: once rolleri ve yetkilerini temizler.
-- =====================================================================

-- ---------------------------------------------------------------- temizlik
DO $$
DECLARE r text;
BEGIN
    FOREACH r IN ARRAY ARRAY['dd_giris','dd_kullanici','dd_editor','dd_yonetici','dd_analist'] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = r) THEN
            EXECUTE format('DROP OWNED BY %I', r);      -- bu veritabanindaki yetkilerini kaldirir
            EXECUTE format('DROP ROLE %I', r);
        END IF;
    END LOOP;
END $$;

CREATE ROLE dd_giris     LOGIN PASSWORD 'derbyday';
CREATE ROLE dd_kullanici LOGIN PASSWORD 'derbyday';
CREATE ROLE dd_editor    LOGIN PASSWORD 'derbyday';
CREATE ROLE dd_yonetici  LOGIN PASSWORD 'derbyday' BYPASSRLS;   -- tum takimlara yazar
CREATE ROLE dd_analist   LOGIN PASSWORD 'derbyday';

-- Varsayilan olarak kimse hicbir seye erisemesin; her rol yalnizca asagida verileni alir
REVOKE ALL ON ALL TABLES    IN SCHEMA public FROM PUBLIC;
REVOKE ALL ON ALL SEQUENCES IN SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO dd_giris, dd_kullanici, dd_editor, dd_yonetici, dd_analist;

-- ---------------------------------------------------------------- dd_giris
-- Kayit: yalnizca bu dort sutun yazilir; hesap_turu her zaman varsayilan 'KULLANICI' olur.
GRANT INSERT (kullanici_adi, e_posta, sifre_hash, favori_kulup_id) ON Kullanici TO dd_giris;
-- Giris: kullanici adina gore sifre karmasi ve hesap turu okunur (e_posta okunamaz)
GRANT SELECT (kullanici_id, kullanici_adi, sifre_hash, hesap_turu) ON Kullanici TO dd_giris;
GRANT SELECT ON Kulup TO dd_giris;                                     -- taraftari olunan kulup listesi
GRANT USAGE ON SEQUENCE kullanici_kullanici_id_seq TO dd_giris;

-- ---------------------------------------------------------------- dd_kullanici
GRANT SELECT ON ALL TABLES IN SCHEMA public TO dd_kullanici;          -- gorunumler dahil
REVOKE SELECT ON Kullanici FROM dd_kullanici;
GRANT SELECT (kullanici_id, kullanici_adi, favori_kulup_id) ON Kullanici TO dd_kullanici;

GRANT INSERT ON FanteziTakim TO dd_kullanici;                         -- kadro olusturma
GRANT UPDATE (takim_adi, bakiye, transfer_hakki) ON FanteziTakim TO dd_kullanici;
GRANT INSERT, UPDATE, DELETE ON KadroSecimi TO dd_kullanici;          -- ilk 11, kaptan, transfer
GRANT INSERT ON Transfer TO dd_kullanici;
GRANT INSERT ON Lig, OzelLig TO dd_kullanici;                         -- ozel lig kurma (silme yok)
GRANT INSERT, DELETE ON LigUyeligi TO dd_kullanici;                   -- katilma / ayrilma
GRANT INSERT ON LigMaci TO dd_kullanici;                              -- H2H fiksturu (kurucu)
GRANT USAGE ON SEQUENCE fantezitakim_takim_id_seq, transfer_transfer_id_seq, lig_lig_id_seq
      TO dd_kullanici;

-- ---------------------------------------------------------------- dd_editor
GRANT SELECT, INSERT, UPDATE, DELETE
      ON Kulup, Sezon, Hafta, Mac, MacKadrosu, Olay, Gol, Kart, Degisiklik TO dd_editor;
GRANT SELECT, INSERT, DELETE ON Oyuncu TO dd_editor;
GRANT UPDATE (ad_soyad, dogum_tarihi, kulup_id) ON Oyuncu TO dd_editor;   -- mevki ve guncel_fiyat haric
GRANT SELECT ON PuanKurali TO dd_editor;
GRANT USAGE ON SEQUENCE kulup_kulup_id_seq, oyuncu_oyuncu_id_seq, sezon_sezon_id_seq,
                        hafta_hafta_id_seq, mac_mac_id_seq TO dd_editor;

-- ---------------------------------------------------------------- dd_yonetici
GRANT ALL ON ALL TABLES    IN SCHEMA public TO dd_yonetici;
GRANT ALL ON ALL SEQUENCES IN SCHEMA public TO dd_yonetici;

-- ---------------------------------------------------------------- dd_analist
GRANT SELECT ON ALL TABLES IN SCHEMA public TO dd_analist;
REVOKE SELECT ON Kullanici FROM dd_analist;
GRANT SELECT (kullanici_id, kullanici_adi) ON Kullanici TO dd_analist;

-- =====================================================================
-- Satir duzeyi guvenlik (RLS)
-- Uygulama her transaction'in basinda oturumdaki kullaniciyi bildirir:
--     SELECT set_config('app.kullanici_id', '42', true);
-- Okuma herkese aciktir (siralamalar, sahiplik oranlari); yazma yalnizca
-- oturumdaki kullanicinin takiminda yapilabilir. dd_yonetici BYPASSRLS'dir.
-- =====================================================================
CREATE OR REPLACE FUNCTION oturum_kullanici() RETURNS int
LANGUAGE sql STABLE AS
$$ SELECT NULLIF(current_setting('app.kullanici_id', true), '')::int $$;

-- FanteziTakim
ALTER TABLE FanteziTakim ENABLE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS ft_okuma ON FanteziTakim;
DROP POLICY IF EXISTS ft_sahip ON FanteziTakim;
CREATE POLICY ft_okuma ON FanteziTakim FOR SELECT USING (true);
CREATE POLICY ft_sahip ON FanteziTakim FOR ALL TO dd_kullanici
    USING (kullanici_id = oturum_kullanici())
    WITH CHECK (kullanici_id = oturum_kullanici());

-- KadroSecimi, Transfer, LigUyeligi: takim_id oturumdaki kullanicinin takimi olmali
DO $$
DECLARE t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['kadrosecimi','transfer','liguyeligi'] LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('DROP POLICY IF EXISTS %I ON %I', t || '_okuma', t);
        EXECUTE format('DROP POLICY IF EXISTS %I ON %I', t || '_sahip', t);
        EXECUTE format('CREATE POLICY %I ON %I FOR SELECT USING (true)', t || '_okuma', t);
        EXECUTE format($p$
            CREATE POLICY %I ON %I FOR ALL TO dd_kullanici
                USING      (takim_id IN (SELECT takim_id FROM FanteziTakim
                                         WHERE kullanici_id = oturum_kullanici()))
                WITH CHECK (takim_id IN (SELECT takim_id FROM FanteziTakim
                                         WHERE kullanici_id = oturum_kullanici()))$p$,
            t || '_sahip', t);
    END LOOP;
END $$;

GRANT EXECUTE ON FUNCTION oturum_kullanici() TO dd_kullanici, dd_editor, dd_yonetici, dd_analist;
