-- =====================================================================
-- DerbyDay - 06_queries.sql : analitik sorgular S1-S8 (Ara Rapor Bolum 8)
-- Her sorgu en az 3 tablo birlestirir, alt sorgu ve GROUP BY/HAVING ya da
-- pencere fonksiyonu icerir. Parametreler psql degiskenleridir; uygulamada
-- ayni sorgular PreparedStatement ile '?' parametreleriyle calisir.
-- =====================================================================
\encoding UTF8
\pset footer off
SELECT 1 AS sezon,
       (SELECT MAX(hafta_no) FROM Hafta WHERE sezon_id = 1 AND durum = 'TAMAMLANDI') AS hafta,
       (SELECT MIN(lig_id) FROM Lig WHERE ad = 'Kampüs Ligi')   AS lig,
       (SELECT MIN(lig_id) FROM Lig WHERE ad = 'TOBB H2H Ligi') AS h2h_lig
\gset

-- ---------------------------------------------------------------------
-- S1. Ozel lig siralamasi ve haftadan haftaya sira degisimi
--     LigUyeligi, FanteziTakim, Kullanici, TakimHaftaPuani, Hafta
--     alt sorgu: kumulatif puanlar | pencere: SUM, RANK, LAG
-- ---------------------------------------------------------------------
\echo '== S1 Ozel lig siralamasi ve sira degisimi'
SELECT sira, takim_adi, kullanici_adi, hafta_puani, kumulatif AS toplam,
       onceki_sira - sira AS sira_degisimi
FROM (
    SELECT y.*, LAG(sira) OVER (PARTITION BY takim_id ORDER BY hafta_no) AS onceki_sira
    FROM (
        SELECT x.*, RANK() OVER (PARTITION BY hafta_no ORDER BY kumulatif DESC) AS sira
        FROM (
            SELECT ft.takim_id, ft.takim_adi, k.kullanici_adi, h.hafta_no,
                   thp.puan AS hafta_puani,
                   SUM(thp.puan) OVER (PARTITION BY ft.takim_id ORDER BY h.hafta_no) AS kumulatif
            FROM LigUyeligi lu
            JOIN FanteziTakim    ft  ON ft.takim_id = lu.takim_id
            JOIN Kullanici       k   ON k.kullanici_id = ft.kullanici_id
            JOIN TakimHaftaPuani thp ON thp.takim_id = ft.takim_id
            JOIN Hafta           h   ON h.hafta_id = thp.hafta_id
            WHERE lu.lig_id = :lig AND h.sezon_id = :sezon
        ) x
    ) y
) z
WHERE hafta_no = :hafta
ORDER BY sira;

-- ---------------------------------------------------------------------
-- S2. Haftanin en cok secilen ve kaptan yapilan oyunculari
--     KadroSecimi, Oyuncu, Kulup, Hafta | alt sorgu: haftadaki takim sayisi
--     GROUP BY; HAVING sahiplik >= %10
-- ---------------------------------------------------------------------
\echo '== S2 En cok secilen ve kaptan yapilan oyuncular'
SELECT o.ad_soyad, k.kisa_ad, o.mevki,
       COUNT(*)                                   AS secen_takim,
       ROUND(100.0 * COUNT(*) / t.n, 1)           AS sahiplik_yuzde,
       COUNT(*) FILTER (WHERE ks.kaptan_mi)       AS kaptan_yapan,
       ROUND(100.0 * COUNT(*) FILTER (WHERE ks.kaptan_mi) / t.n, 1) AS kaptanlik_yuzde
FROM KadroSecimi ks
JOIN Hafta  h ON h.hafta_id = ks.hafta_id
JOIN Oyuncu o ON o.oyuncu_id = ks.oyuncu_id
JOIN Kulup  k ON k.kulup_id = o.kulup_id
CROSS JOIN (SELECT COUNT(DISTINCT ks2.takim_id) AS n
            FROM KadroSecimi ks2
            JOIN Hafta h2 ON h2.hafta_id = ks2.hafta_id
            WHERE h2.sezon_id = :sezon AND h2.hafta_no = :hafta) t
WHERE h.sezon_id = :sezon AND h.hafta_no = :hafta
GROUP BY o.oyuncu_id, o.ad_soyad, k.kisa_ad, o.mevki, t.n
HAVING COUNT(*) >= 0.10 * t.n
ORDER BY secen_takim DESC;

-- ---------------------------------------------------------------------
-- S3. Son 5 haftanin en formda oyunculari
--     v_oyuncu_hafta_puani, Hafta, Oyuncu, Kulup
--     alt sorgu: oyuncu x hafta izgarasi (oynanmayan hafta 0), son kapanan hafta
--     pencere: AVG OVER (ROWS BETWEEN 4 PRECEDING)
-- ---------------------------------------------------------------------
\echo '== S3 Son 5 haftanin en formda oyunculari'
SELECT o.ad_soyad, k.kisa_ad, o.mevki, o.guncel_fiyat, ROUND(f.form, 2) AS form
FROM (
    SELECT g.oyuncu_id, g.hafta_no,
           AVG(COALESCE(p.puan, 0)) OVER (PARTITION BY g.oyuncu_id ORDER BY g.hafta_no
                                          ROWS BETWEEN 4 PRECEDING AND CURRENT ROW) AS form
    FROM (SELECT oy.oyuncu_id, h.hafta_id, h.hafta_no          -- her oyuncu x her tamamlanan hafta
          FROM Oyuncu oy CROSS JOIN Hafta h
          WHERE h.sezon_id = :sezon AND h.durum = 'TAMAMLANDI') g
    LEFT JOIN v_oyuncu_hafta_puani p                            -- oynamadigi hafta 0 puan sayilir
           ON p.oyuncu_id = g.oyuncu_id AND p.hafta_id = g.hafta_id
) f
JOIN Oyuncu o ON o.oyuncu_id = f.oyuncu_id
JOIN Kulup  k ON k.kulup_id = o.kulup_id
WHERE f.hafta_no = (SELECT MAX(hafta_no) FROM Hafta
                    WHERE durum = 'TAMAMLANDI' AND sezon_id = :sezon)
ORDER BY f.form DESC
LIMIT 20;

-- ---------------------------------------------------------------------
-- S4. Mevki ortalamasindan iyi fiyat/performans sunan oyuncular
--     Oyuncu, Kulup, MacKadrosu, Mac, Hafta, v_oyuncu_hafta_puani
--     alt sorgu: mevki ortalamasi (iliskili) | GROUP BY; HAVING en az 5 macta 60+ dk
-- ---------------------------------------------------------------------
\echo '== S4 Fiyat/performans: mevki ortalamasinin ustundekiler'
WITH oyuncu_ozet AS (
    SELECT o.oyuncu_id, o.ad_soyad, o.mevki, k.kisa_ad, o.guncel_fiyat,
           COUNT(*) FILTER (WHERE mk.dakika >= 60)          AS mac_60,
           COALESCE(SUM(p.puan), 0)                          AS toplam_puan,
           ROUND(COALESCE(SUM(p.puan), 0) / o.guncel_fiyat, 2) AS puan_per_birim
    FROM Oyuncu o
    JOIN Kulup      k  ON k.kulup_id = o.kulup_id
    JOIN MacKadrosu mk ON mk.oyuncu_id = o.oyuncu_id
    JOIN Mac        m  ON m.mac_id = mk.mac_id AND m.durum = 'OYNANDI'
    JOIN Hafta      h  ON h.hafta_id = m.hafta_id AND h.sezon_id = :sezon
    LEFT JOIN v_oyuncu_hafta_puani p ON p.oyuncu_id = o.oyuncu_id AND p.hafta_id = m.hafta_id
    GROUP BY o.oyuncu_id, o.ad_soyad, o.mevki, k.kisa_ad, o.guncel_fiyat
    HAVING COUNT(*) FILTER (WHERE mk.dakika >= 60) >= 5
)
SELECT ad_soyad, kisa_ad, mevki, guncel_fiyat, mac_60, toplam_puan, puan_per_birim,
       (SELECT ROUND(AVG(x.puan_per_birim), 2) FROM oyuncu_ozet x
        WHERE x.mevki = oz.mevki) AS mevki_ortalamasi
FROM oyuncu_ozet oz
WHERE puan_per_birim > (SELECT AVG(x.puan_per_birim) FROM oyuncu_ozet x WHERE x.mevki = oz.mevki)
ORDER BY puan_per_birim DESC
LIMIT 20;

-- ---------------------------------------------------------------------
-- S5. Kotu transferler: satilan oyuncunun sonraki 3 haftada alinandan
--     cok puan getirdigi transferler (ligdeki takimlar icin)
--     Transfer, Oyuncu (2 kez), Hafta, FanteziTakim, LigUyeligi, v_oyuncu_hafta_puani
--     alt sorgu: sonraki 3 haftanin puan toplami | GROUP BY takim; HAVING >= 3
-- ---------------------------------------------------------------------
\echo '== S5 Kotu transferler (lig bazinda)'
WITH sonraki3 AS (          -- oyuncunun transfer haftasi + sonraki 2 haftadaki puani
    SELECT g.oyuncu_id, g.hafta_no,
           SUM(COALESCE(p.puan, 0)) OVER (PARTITION BY g.oyuncu_id ORDER BY g.hafta_no
                                          ROWS BETWEEN CURRENT ROW AND 2 FOLLOWING) AS puan3
    FROM (SELECT oy.oyuncu_id, h.hafta_id, h.hafta_no
          FROM Oyuncu oy CROSS JOIN Hafta h
          WHERE h.sezon_id = :sezon AND h.durum = 'TAMAMLANDI') g
    LEFT JOIN v_oyuncu_hafta_puani p ON p.oyuncu_id = g.oyuncu_id AND p.hafta_id = g.hafta_id
)
SELECT ft.takim_adi,
       COUNT(*)                          AS kotu_transfer,
       SUM(sc.puan3 - sg.puan3)          AS kaybedilen_puan,
       STRING_AGG(oc.ad_soyad || ' -> ' || og.ad_soyad, '; ' ORDER BY sc.puan3 - sg.puan3 DESC)
                                         AS ornekler
FROM LigUyeligi lu
JOIN FanteziTakim ft ON ft.takim_id = lu.takim_id
JOIN Transfer     t  ON t.takim_id = ft.takim_id
JOIN Hafta        h  ON h.hafta_id = t.hafta_id AND h.sezon_id = :sezon
                    AND h.hafta_no <= :hafta - 2                -- 3 haftasi tamamlanmis transferler
JOIN Oyuncu       oc ON oc.oyuncu_id = t.cikan_oyuncu_id
JOIN Oyuncu       og ON og.oyuncu_id = t.giren_oyuncu_id
JOIN sonraki3     sc ON sc.oyuncu_id = t.cikan_oyuncu_id AND sc.hafta_no = h.hafta_no
JOIN sonraki3     sg ON sg.oyuncu_id = t.giren_oyuncu_id AND sg.hafta_no = h.hafta_no
WHERE lu.lig_id = :lig
  AND sc.puan3 > sg.puan3
GROUP BY ft.takim_id, ft.takim_adi
HAVING COUNT(*) >= 3
ORDER BY kaybedilen_puan DESC;

-- ---------------------------------------------------------------------
-- S6. H2H puan durumu
--     LigMaci, TakimHaftaPuani (2 kez), FanteziTakim
--     alt sorgu: mac basina iki satir (UNION ALL) | GROUP BY; RANK OVER
-- ---------------------------------------------------------------------
\echo '== S6 H2H puan durumu'
SELECT RANK() OVER (ORDER BY SUM(s.lig_puani) DESC, SUM(s.attigi) DESC) AS sira,
       ft.takim_adi,
       COUNT(*)                                  AS o,
       COUNT(*) FILTER (WHERE s.lig_puani = 3)   AS g,
       COUNT(*) FILTER (WHERE s.lig_puani = 1)   AS b,
       COUNT(*) FILTER (WHERE s.lig_puani = 0)   AS m,
       SUM(s.attigi)                             AS fantezi_puani,
       SUM(s.lig_puani)                          AS puan
FROM (
    SELECT lm.ev_takim_id AS takim_id, pe.puan AS attigi,
           CASE WHEN pe.puan > pd.puan THEN 3 WHEN pe.puan = pd.puan THEN 1 ELSE 0 END AS lig_puani
    FROM LigMaci lm
    JOIN TakimHaftaPuani pe ON pe.takim_id = lm.ev_takim_id  AND pe.hafta_id = lm.hafta_id
    JOIN TakimHaftaPuani pd ON pd.takim_id = lm.dep_takim_id AND pd.hafta_id = lm.hafta_id
    WHERE lm.lig_id = :h2h_lig
    UNION ALL
    SELECT lm.dep_takim_id, pd.puan,
           CASE WHEN pd.puan > pe.puan THEN 3 WHEN pd.puan = pe.puan THEN 1 ELSE 0 END
    FROM LigMaci lm
    JOIN TakimHaftaPuani pe ON pe.takim_id = lm.ev_takim_id  AND pe.hafta_id = lm.hafta_id
    JOIN TakimHaftaPuani pd ON pd.takim_id = lm.dep_takim_id AND pd.hafta_id = lm.hafta_id
    WHERE lm.lig_id = :h2h_lig
) s
JOIN FanteziTakim ft ON ft.takim_id = s.takim_id
GROUP BY ft.takim_id, ft.takim_adi
ORDER BY sira;

-- ---------------------------------------------------------------------
-- S7. 90 dakika basina gol katkisi en yuksek oyuncular (mevki bazinda ilk 5, kaleciler haric)
--     Olay, Gol, MacKadrosu, Oyuncu, Kulup
--     alt sorgu: oyuncunun toplam dakikasi | GROUP BY; HAVING >= 900 dk; RANK OVER mevki (kaleciler haric, mevki basina ilk 5)
-- ---------------------------------------------------------------------
\echo '== S7 90 dakika basina gol katkisi'
SELECT * FROM (
    SELECT o.ad_soyad, k.kisa_ad, o.mevki, d.dakika,
           COUNT(*) FILTER (WHERE c.tur = 'GOL')   AS gol,
           COUNT(*) FILTER (WHERE c.tur = 'ASIST') AS asist,
           ROUND(90.0 * COUNT(c.tur) / d.dakika, 2) AS katki_90,
           RANK() OVER (PARTITION BY o.mevki ORDER BY COUNT(c.tur)::numeric / d.dakika DESC) AS sira
    FROM Oyuncu o
    JOIN Kulup k ON k.kulup_id = o.kulup_id
    JOIN (SELECT oyuncu_id, SUM(dakika) AS dakika FROM MacKadrosu GROUP BY oyuncu_id) d
         ON d.oyuncu_id = o.oyuncu_id
    LEFT JOIN (SELECT ol.oyuncu_id, 'GOL' AS tur
               FROM Olay ol JOIN Gol g ON g.mac_id = ol.mac_id AND g.sira_no = ol.sira_no
               WHERE ol.olay_tipi = 'GOL' AND g.gol_tipi <> 'KENDI_KALESINE'
               UNION ALL
               SELECT g.asist_oyuncu_id, 'ASIST' FROM Gol g WHERE g.asist_oyuncu_id IS NOT NULL) c
         ON c.oyuncu_id = o.oyuncu_id
    WHERE o.mevki <> 'KL'                                       -- kalecilerin gol katkisi anlamsiz
    GROUP BY o.oyuncu_id, o.ad_soyad, k.kisa_ad, o.mevki, d.dakika
    HAVING d.dakika >= 900
) x
WHERE sira <= 5
ORDER BY mevki, sira;

-- ---------------------------------------------------------------------
-- S8. Son 4 haftada fiyati en cok yukselen oyuncular ve bu donemde
--     onlari kadrosuna alan takim sayisi (mevki bazinda ilk 5)
--     OyuncuFiyatGecmisi, Oyuncu, Kulup, Transfer
--     alt sorgu: 28 gun onceki fiyat | GROUP BY; RANK OVER mevki
-- ---------------------------------------------------------------------
\echo '== S8 Son 4 haftada fiyati en cok yukselenler'
SELECT * FROM (
    SELECT o.ad_soyad, k.kisa_ad, o.mevki, eski.fiyat AS fiyat_28_gun_once, o.guncel_fiyat,
           o.guncel_fiyat - eski.fiyat AS artis,
           COUNT(DISTINCT t.takim_id)  AS alan_takim,
           RANK() OVER (PARTITION BY o.mevki ORDER BY o.guncel_fiyat - eski.fiyat DESC) AS sira
    FROM Oyuncu o
    JOIN Kulup k ON k.kulup_id = o.kulup_id
    JOIN OyuncuFiyatGecmisi eski
         ON eski.oyuncu_id = o.oyuncu_id
        AND eski.tarih = (SELECT MAX(tarih) FROM OyuncuFiyatGecmisi) - 28
    LEFT JOIN Transfer t
         ON t.giren_oyuncu_id = o.oyuncu_id
        AND t.tarih > (SELECT MAX(tarih) FROM OyuncuFiyatGecmisi) - 28
    GROUP BY o.oyuncu_id, o.ad_soyad, k.kisa_ad, o.mevki, eski.fiyat, o.guncel_fiyat
) x
WHERE sira <= 5 AND artis > 0
ORDER BY mevki, sira;
