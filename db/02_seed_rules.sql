-- =====================================================================
-- DerbyDay - 02_seed_rules.sql
-- Sezon kaydi ve o sezonun puan kurallari (Ara Rapor Bolum 2, puanlama tablosu)
-- Sezon 1 Mayis'ta acilir; 1. hafta transfer kapanisi 8 Mayis 18:00, 34. hafta 25 Aralik.
-- Demo icin 30 hafta kapanmis, 31. hafta (kapanis 4 Aralik 2026) transfere acik.
-- =====================================================================

INSERT INTO Sezon (ad, baslangic_tarihi, bitis_tarihi)
VALUES ('2026', DATE '2026-05-01', DATE '2026-12-27');

-- Her kural icin KL / DF / OS / FV puanlari; ilgili sezon ad ile bulunur
INSERT INTO PuanKurali (sezon_id, mevki, kural, puan)
SELECT s.sezon_id, m.mevki, r.kural,
       CASE m.mevki WHEN 'KL' THEN r.kl WHEN 'DF' THEN r.df
                    WHEN 'OS' THEN r.os ELSE r.fv END
FROM Sezon s
CROSS JOIN (VALUES ('KL'),('DF'),('OS'),('FV')) AS m(mevki)
CROSS JOIN (VALUES
    --  kural               KL  DF  OS  FV
    ('OYNAMA_1_59',          1,  1,  1,  1),
    ('OYNAMA_60',            2,  2,  2,  2),
    ('GOL',                  6,  6,  5,  4),
    ('ASIST',                3,  3,  3,  3),
    ('GOL_YEMEME',           4,  4,  1,  0),   -- en az 60 dk + takim gol yemedi
    ('UC_KURTARIS',          1,  0,  0,  0),   -- her 3 kurtaris
    ('PENALTI_KURTARMA',     5,  0,  0,  0),
    ('PENALTI_KACIRMA',     -2, -2, -2, -2),
    ('SARI_KART',           -1, -1, -1, -1),
    ('KIRMIZI_KART',        -3, -3, -3, -3),   -- ikinci sariden gelen: toplam -3
    ('KENDI_KALESINE',      -2, -2, -2, -2)
) AS r(kural, kl, df, os, fv)
WHERE s.ad = '2026';
