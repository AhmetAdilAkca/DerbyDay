-- =====================================================================
-- DerbyDay - 05_indexes.sql  (Ara Rapor Bolum 5, indeks plani)
-- Toplu yuklemeden SONRA calistirilir. (ux_kadro_tek_kaptan bir is kurali
-- oldugu icin 01_schema.sql'de kurulur.)
-- =====================================================================

-- Haftalik sahiplik ve kaptanlik oranlari (S2, v_oyuncu_sezon_istatistik)
CREATE INDEX IF NOT EXISTS ix_kadro_hafta_oyuncu   ON KadroSecimi (hafta_id, oyuncu_id);
-- Haftalik siralamalar (en yuksek puanli takimlar)
CREATE INDEX IF NOT EXISTS ix_thp_hafta_puan       ON TakimHaftaPuani (hafta_id, puan DESC);
-- Transfer gecmisi ve hak kontrolu (S5, transfer ekrani)
CREATE INDEX IF NOT EXISTS ix_transfer_takim_hafta ON Transfer (takim_id, hafta_id);
-- Oyuncu istatistikleri ve puan hesabi (S7, oyuncu detayi)
CREATE INDEX IF NOT EXISTS ix_olay_oyuncu_tip      ON Olay (oyuncu_id, olay_tipi);
-- Oynanan dakika toplamlari (S4, S7)
CREATE INDEX IF NOT EXISTS ix_mackadrosu_oyuncu    ON MacKadrosu (oyuncu_id);
-- Bir takimin ligleri (birincil anahtar lig_id ile basladigi icin gerekli)
CREATE INDEX IF NOT EXISTS ix_liguyeligi_takim     ON LigUyeligi (takim_id);
-- Gece fiyat guncellemesindeki gunluk talep hesabi (S8)
CREATE INDEX IF NOT EXISTS ix_transfer_tarih       ON Transfer (tarih);

ANALYZE KadroSecimi, TakimHaftaPuani, Transfer, Olay, MacKadrosu, LigUyeligi;
