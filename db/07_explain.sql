-- =====================================================================
-- DerbyDay - 07_explain.sql : indeks oncesi / sonrasi sorgu maliyeti
-- (Ara Rapor Bolum 5 indeks plani; proje rehberi "Execution Plan" sarti)
--
-- 1) 7 indeksi kaldirir, istatistikleri tazeler, S1-S8 ve U1-U5'i
--    EXPLAIN ANALYZE ile calistirir                        -> INDEKSSIZ planlar
-- 2) 05_indexes.sql ile indeksleri yeniden kurar, ayni sorgulari
--    tekrar calistirir                                      -> INDEKSLI planlar
--
-- Calistirma (db klasorunde):
--     psql -U postgres -d derbyday -f 07_explain.sql > explain_sonuc.txt
-- Karsilastirma icin her bolumdeki "Execution Time" ve plandaki
-- "Seq Scan" / "Index Scan" / "Bitmap Index Scan" satirlarina bakin.
-- Ilk calistirmada disk okumalari sureyi sisirebilir; olcumu iki kez alin.
-- =====================================================================
\pset footer off
SELECT 1 AS sezon,
       (SELECT MAX(hafta_no) FROM Hafta WHERE sezon_id = 1 AND durum = 'TAMAMLANDI') AS hafta,
       (SELECT lig_id FROM Lig WHERE ad = 'Kampüs Ligi')   AS lig,
       (SELECT lig_id FROM Lig WHERE ad = 'TOBB H2H Ligi') AS h2h_lig
\gset

\echo '=================================================================='
\echo '  INDEKSSIZ'
\echo '=================================================================='
DROP INDEX IF EXISTS ix_kadro_hafta_oyuncu, ix_thp_hafta_puan, ix_transfer_takim_hafta,
                     ix_olay_oyuncu_tip, ix_mackadrosu_oyuncu, ix_liguyeligi_takim, ix_transfer_tarih;
ANALYZE;
\ir 07_explain_sorgular.sql

\echo '=================================================================='
\echo '  INDEKSLI'
\echo '=================================================================='
\ir 05_indexes.sql
\ir 07_explain_sorgular.sql
