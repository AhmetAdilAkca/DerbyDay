-- =====================================================================
-- DerbyDay - load.sql : sentetik verinin toplu yuklenmesi (Ara Rapor Bolum 9)
--
-- Onkosul: 01_schema.sql, 02_seed_rules.sql, 03_views.sql calistirilmis olmali.
-- datagen klasorunde calistirin (CSV yollari bu klasore goredir):
--     python generate.py
--     psql -U postgres -d derbyday -f load.sql
--
-- \copy, psql'in COPY ... FROM STDIN sarmalayicisidir: dosya istemcide okunur,
-- satirlar sunucuya tek bir COPY akisiyla gonderilir (tekli INSERT yok).
-- Indeksler (05_indexes.sql) bu yuklemeden SONRA olusturulur.
-- =====================================================================
\set ON_ERROR_STOP 1
\encoding UTF8
\timing on

BEGIN;
-- gercek futbol katmani
\copy Kulup              FROM 'csv/kulup.csv'              WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
\copy Oyuncu             FROM 'csv/oyuncu.csv'             WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
\copy Hafta              FROM 'csv/hafta.csv'              WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
\copy Mac                FROM 'csv/mac.csv'                WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
\copy MacKadrosu         FROM 'csv/mackadrosu.csv'         WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
\copy Olay               FROM 'csv/olay.csv'               WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
\copy Gol                FROM 'csv/gol.csv'                WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
\copy Kart               FROM 'csv/kart.csv'               WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
\copy Degisiklik         FROM 'csv/degisiklik.csv'         WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
-- fantezi katmani
\copy Kullanici          FROM 'csv/kullanici.csv'          WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
\copy FanteziTakim       FROM 'csv/fantezitakim.csv'       WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
\copy KadroSecimi        FROM 'csv/kadrosecimi.csv'        WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
\copy Transfer           FROM 'csv/transfer.csv'           WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
\copy Lig                FROM 'csv/lig.csv'                WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
\copy GenelLig           FROM 'csv/genellig.csv'           WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
\copy OzelLig            FROM 'csv/ozellig.csv'            WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
\copy LigUyeligi         FROM 'csv/liguyeligi.csv'         WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
\copy LigMaci            FROM 'csv/ligmaci.csv'            WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
\copy OyuncuFiyatGecmisi FROM 'csv/oyuncufiyatgecmisi.csv' WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')

-- Mac skorlari gol olaylariyla tutarli mi? (kendi kalesine gol rakibe yazilir)
DO $$
DECLARE hatali int;
BEGIN
    SELECT COUNT(*) INTO hatali
    FROM Mac m
    LEFT JOIN (SELECT o.mac_id,
                      COUNT(*) FILTER (WHERE (mk.taraf = 'EV')  = (g.gol_tipi <> 'KENDI_KALESINE')) AS ev_gol,
                      COUNT(*) FILTER (WHERE (mk.taraf = 'DEP') = (g.gol_tipi <> 'KENDI_KALESINE')) AS dep_gol
               FROM Gol g
               JOIN Olay o        ON o.mac_id = g.mac_id AND o.sira_no = g.sira_no
               JOIN MacKadrosu mk ON mk.mac_id = o.mac_id AND mk.oyuncu_id = o.oyuncu_id
               GROUP BY o.mac_id) s ON s.mac_id = m.mac_id
    WHERE m.durum = 'OYNANDI'
      AND (m.ev_skor <> COALESCE(s.ev_gol, 0) OR m.dep_skor <> COALESCE(s.dep_gol, 0));
    IF hatali > 0 THEN
        RAISE EXCEPTION '% macin skoru gol olaylariyla tutmuyor', hatali;
    END IF;
END $$;
COMMIT;

-- SERIAL sayaclarini yuklenen en buyuk id'den devam ettir
SELECT setval(pg_get_serial_sequence('kulup', 'kulup_id'),        (SELECT MAX(kulup_id) FROM Kulup));
SELECT setval(pg_get_serial_sequence('oyuncu', 'oyuncu_id'),      (SELECT MAX(oyuncu_id) FROM Oyuncu));
SELECT setval(pg_get_serial_sequence('hafta', 'hafta_id'),        (SELECT MAX(hafta_id) FROM Hafta));
SELECT setval(pg_get_serial_sequence('mac', 'mac_id'),            (SELECT MAX(mac_id) FROM Mac));
SELECT setval(pg_get_serial_sequence('kullanici', 'kullanici_id'),(SELECT MAX(kullanici_id) FROM Kullanici));
SELECT setval(pg_get_serial_sequence('fantezitakim', 'takim_id'), (SELECT MAX(takim_id) FROM FanteziTakim));
SELECT setval(pg_get_serial_sequence('transfer', 'transfer_id'),  (SELECT MAX(transfer_id) FROM Transfer));
SELECT setval(pg_get_serial_sequence('lig', 'lig_id'),            (SELECT MAX(lig_id) FROM Lig));

ANALYZE;

-- ---------------------------------------------------------------------
-- Kilitli (1-30.) haftalarin kapanisi: puanlar yalnizca mac olaylarindan,
-- uygulamadaki "Hafta kapanisi" islemiyle ayni SQL ile hesaplanir (kural 12).
-- Takim puani = ilk 11'in puanlari (kaptan x2) + o haftanin transfer cezalari.
-- ---------------------------------------------------------------------
BEGIN;
INSERT INTO TakimHaftaPuani (takim_id, hafta_id, puan)
SELECT d.takim_id, d.hafta_id, SUM(d.sayilan_puan) + COALESCE(MAX(c.ceza), 0)
FROM v_takim_hafta_detay d
JOIN Hafta h ON h.hafta_id = d.hafta_id AND h.durum = 'KILITLI'
LEFT JOIN (SELECT takim_id, hafta_id, SUM(puan_cezasi) AS ceza
           FROM Transfer GROUP BY takim_id, hafta_id) c
       ON c.takim_id = d.takim_id AND c.hafta_id = d.hafta_id
GROUP BY d.takim_id, d.hafta_id;

UPDATE Hafta SET durum = 'TAMAMLANDI' WHERE durum = 'KILITLI';
COMMIT;

ANALYZE TakimHaftaPuani;

-- ozet
SELECT 'KadroSecimi' AS tablo, COUNT(*) AS satir FROM KadroSecimi
UNION ALL SELECT 'TakimHaftaPuani', COUNT(*) FROM TakimHaftaPuani
UNION ALL SELECT 'Transfer', COUNT(*) FROM Transfer
UNION ALL SELECT 'OyuncuFiyatGecmisi', COUNT(*) FROM OyuncuFiyatGecmisi
UNION ALL SELECT 'LigMaci', COUNT(*) FROM LigMaci
UNION ALL SELECT 'LigUyeligi', COUNT(*) FROM LigUyeligi
UNION ALL SELECT 'Olay', COUNT(*) FROM Olay
UNION ALL SELECT 'MacKadrosu', COUNT(*) FROM MacKadrosu
ORDER BY satir DESC;
