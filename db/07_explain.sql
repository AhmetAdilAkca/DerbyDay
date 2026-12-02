-- =====================================================================
-- DerbyDay - 07_explain.sql : indeks oncesi / sonrasi sorgu maliyeti
-- (Ara Rapor Bolum 5 indeks plani; proje rehberi "Execution Plan" sarti)
--
-- 1) Bir transaction icinde 7 indeksi siler (DROP INDEX), S1-S8 ve U1-U5'i
--    EXPLAIN ANALYZE ile calistirir, sonra ROLLBACK yapar     -> INDEKSSIZ planlar
--    PostgreSQL'de DDL de transaction'a dahildir: ROLLBACK indeksleri yeniden
--    kurmadan geri getirir; betik yarida kesilse de indeksler kaybolmaz.
-- 2) Ayni sorgulari indeksler yerindeyken tekrar calistirir  -> INDEKSLI planlar
--
-- Calistirma (db klasorunde; uygulama kapaliyken, cunku indekssiz asamada
-- tablolar kilitlidir):
--     psql -U postgres -d derbyday -f 07_explain.sql -o explain_sonuc.txt
-- ya da psql icinde:  \o explain_sonuc.txt  \i 07_explain.sql  \o
-- Karsilastirma icin her bolumdeki "Execution Time" ve plandaki
-- "Seq Scan" / "Index Scan" / "Bitmap Index Scan" satirlarina bakin.
-- Ilk calistirmada disk okumalari sureyi sisirebilir; olcumu birkac kez alin.
-- =====================================================================
\encoding UTF8
\pset footer off
SELECT 1 AS sezon,
       (SELECT MAX(hafta_no) FROM Hafta WHERE sezon_id = 1 AND durum = 'TAMAMLANDI') AS hafta,
       (SELECT MIN(lig_id) FROM Lig WHERE ad = 'Kampüs Ligi')   AS lig,
       (SELECT MIN(lig_id) FROM Lig WHERE ad = 'TOBB H2H Ligi') AS h2h_lig
\gset

\qecho '=================================================================='
\qecho '  INDEKSSIZ'
\qecho '=================================================================='
BEGIN;
DROP INDEX IF EXISTS ix_kadro_hafta_oyuncu, ix_thp_hafta_puan, ix_transfer_takim_hafta,
                     ix_olay_oyuncu_tip, ix_mackadrosu_oyuncu, ix_liguyeligi_takim, ix_transfer_tarih;
\ir 07_explain_sorgular.sql
ROLLBACK;

\qecho '=================================================================='
\qecho '  INDEKSLI'
\qecho '=================================================================='
\ir 07_explain_sorgular.sql
