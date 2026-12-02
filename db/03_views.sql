-- =====================================================================
-- DerbyDay - 03_views.sql  (Ara Rapor Bolum 8, 5 gorunum)
--   v_oyuncu_hafta_puani      oyuncunun haftalik puani ve olay dokumu
--   v_takim_hafta_detay       takimin haftalik kadrosundaki her oyuncunun puani (kaptan x2)
--   v_klasik_siralama         lig bazinda toplam puan ve sira
--   v_h2h_puan_durumu         H2H liglerinde O-G-B-M, puan ve sira
--   v_oyuncu_sezon_istatistik oyuncu basina sezon istatistikleri ve sahiplik orani
-- =====================================================================

DROP VIEW IF EXISTS v_oyuncu_sezon_istatistik, v_h2h_puan_durumu, v_klasik_siralama,
                    v_takim_hafta_detay, v_oyuncu_hafta_puani CASCADE;

-- ---------------------------------------------------------------------
-- 1) v_oyuncu_hafta_puani
--    Yalnizca oynanmis (OYNANDI) maclar ve sahada en az 1 dk kalan oyuncular.
--    Ertelenen mac puana sayilmaz (kural 12). Puan degerleri macin sezonundaki
--    PuanKurali satirlarindan okunur; hicbir puan sabit kodlanmaz.
--    p_* sutunlari puanin olay turune gore dokumudur (Puanlarim: hangi oyuncu
--    hangi olaydan kac puan aldi); puan = p_* sutunlarinin toplami.
-- ---------------------------------------------------------------------
CREATE VIEW v_oyuncu_hafta_puani AS
WITH kural AS (           -- PuanKurali'ni (sezon, mevki) basina tek satira cevir
    SELECT sezon_id, mevki,
           MAX(puan) FILTER (WHERE kural = 'OYNAMA_1_59')      AS p_oyn_1_59,
           MAX(puan) FILTER (WHERE kural = 'OYNAMA_60')        AS p_oyn_60,
           MAX(puan) FILTER (WHERE kural = 'GOL')              AS p_gol,
           MAX(puan) FILTER (WHERE kural = 'ASIST')            AS p_asist,
           MAX(puan) FILTER (WHERE kural = 'GOL_YEMEME')       AS p_gol_yememe,
           MAX(puan) FILTER (WHERE kural = 'UC_KURTARIS')      AS p_uc_kurtaris,
           MAX(puan) FILTER (WHERE kural = 'PENALTI_KURTARMA') AS p_pen_kurtarma,
           MAX(puan) FILTER (WHERE kural = 'PENALTI_KACIRMA')  AS p_pen_kacirma,
           MAX(puan) FILTER (WHERE kural = 'SARI_KART')        AS p_sari,
           MAX(puan) FILTER (WHERE kural = 'KIRMIZI_KART')     AS p_kirmizi,
           MAX(puan) FILTER (WHERE kural = 'KENDI_KALESINE')   AS p_kendi_kalesine
    FROM PuanKurali
    GROUP BY sezon_id, mevki
),
olaylar AS (              -- oyuncunun bir mactaki olay sayilari
    SELECT o.mac_id, o.oyuncu_id,
           COUNT(*) FILTER (WHERE o.olay_tipi = 'GOL' AND g.gol_tipi <> 'KENDI_KALESINE') AS gol,
           COUNT(*) FILTER (WHERE g.gol_tipi = 'KENDI_KALESINE')                         AS kendi_kalesine,
           COUNT(*) FILTER (WHERE o.olay_tipi = 'KURTARIS')                              AS kurtaris,
           COUNT(*) FILTER (WHERE o.olay_tipi = 'PENALTI_KURTARMA')                      AS pen_kurtarma,
           COUNT(*) FILTER (WHERE o.olay_tipi = 'PENALTI_KACIRMA')                       AS pen_kacirma,
           COUNT(*) FILTER (WHERE k.renk = 'SARI')                                       AS sari,
           COUNT(*) FILTER (WHERE k.renk = 'KIRMIZI' AND NOT k.ikinci_sari_mi)           AS direkt_kirmizi,
           COUNT(*) FILTER (WHERE k.ikinci_sari_mi)                                      AS ikinci_sari
    FROM Olay o
    LEFT JOIN Gol  g ON g.mac_id = o.mac_id AND g.sira_no = o.sira_no
    LEFT JOIN Kart k ON k.mac_id = o.mac_id AND k.sira_no = o.sira_no
    GROUP BY o.mac_id, o.oyuncu_id
),
asistler AS (
    SELECT mac_id, asist_oyuncu_id AS oyuncu_id, COUNT(*) AS asist
    FROM Gol
    WHERE asist_oyuncu_id IS NOT NULL
    GROUP BY mac_id, asist_oyuncu_id
),
mac_bazinda AS (          -- oyuncu x mac: olay dokumu ve puan
    SELECT mk.oyuncu_id, m.hafta_id, h.sezon_id, mk.mac_id, mk.dakika,
           COALESCE(e.gol, 0)            AS gol,
           COALESCE(a.asist, 0)          AS asist,
           (mk.dakika >= 60 AND CASE mk.taraf WHEN 'EV' THEN m.dep_skor
                                              ELSE m.ev_skor END = 0) AS gol_yememe,
           COALESCE(e.kurtaris, 0)       AS kurtaris,
           COALESCE(e.pen_kurtarma, 0)   AS pen_kurtarma,
           COALESCE(e.pen_kacirma, 0)    AS pen_kacirma,
           COALESCE(e.sari, 0)           AS sari,
           COALESCE(e.direkt_kirmizi, 0) + COALESCE(e.ikinci_sari, 0) AS kirmizi,
           COALESCE(e.kendi_kalesine, 0) AS kendi_kalesine,
           -- olay turune gore puan
           CASE WHEN mk.dakika >= 60 THEN r.p_oyn_60 ELSE r.p_oyn_1_59 END          AS p_dakika,
           COALESCE(e.gol, 0)   * r.p_gol                                            AS p_gol,
           COALESCE(a.asist, 0) * r.p_asist                                          AS p_asist,
           CASE WHEN mk.dakika >= 60
                 AND CASE mk.taraf WHEN 'EV' THEN m.dep_skor ELSE m.ev_skor END = 0
                THEN r.p_gol_yememe ELSE 0 END                                       AS p_gol_yememe,
           (COALESCE(e.kurtaris, 0) / 3) * r.p_uc_kurtaris                           AS p_kurtaris,   -- her 3 kurtaris (tam bolme)
           COALESCE(e.pen_kurtarma, 0) * r.p_pen_kurtarma
             + COALESCE(e.pen_kacirma, 0) * r.p_pen_kacirma                          AS p_penalti,
           COALESCE(e.sari, 0)           * r.p_sari
             + COALESCE(e.direkt_kirmizi, 0) * r.p_kirmizi
             -- ikinci sariden kirmizi: toplam -3 olsun diye ilk sarinin -1'i geri verilir
             + COALESCE(e.ikinci_sari, 0) * (r.p_kirmizi - r.p_sari)                 AS p_kart,
           COALESCE(e.kendi_kalesine, 0) * r.p_kendi_kalesine                        AS p_kendi_kalesine
    FROM MacKadrosu mk
    JOIN Mac    m  ON m.mac_id = mk.mac_id AND m.durum = 'OYNANDI'
    JOIN Hafta  h  ON h.hafta_id = m.hafta_id
    JOIN Oyuncu oy ON oy.oyuncu_id = mk.oyuncu_id
    JOIN kural  r  ON r.sezon_id = h.sezon_id AND r.mevki = oy.mevki
    LEFT JOIN olaylar  e ON e.mac_id = mk.mac_id AND e.oyuncu_id = mk.oyuncu_id
    LEFT JOIN asistler a ON a.mac_id = mk.mac_id AND a.oyuncu_id = mk.oyuncu_id
    WHERE mk.dakika > 0
)
SELECT oyuncu_id, hafta_id, sezon_id,
       COUNT(*)                       AS mac_sayisi,
       SUM(dakika)::int               AS dakika,
       SUM(gol)::int                  AS gol,
       SUM(asist)::int                AS asist,
       COUNT(*) FILTER (WHERE gol_yememe)::int AS gol_yememe,
       SUM(kurtaris)::int             AS kurtaris,
       SUM(pen_kurtarma)::int         AS pen_kurtarma,
       SUM(pen_kacirma)::int          AS pen_kacirma,
       SUM(sari)::int                 AS sari,
       SUM(kirmizi)::int              AS kirmizi,
       SUM(kendi_kalesine)::int       AS kendi_kalesine,
       SUM(p_dakika + p_gol + p_asist + p_gol_yememe + p_kurtaris + p_penalti + p_kart + p_kendi_kalesine)::int AS puan,
       SUM(p_dakika)::int AS p_dakika, SUM(p_gol)::int AS p_gol, SUM(p_asist)::int AS p_asist,
       SUM(p_gol_yememe)::int AS p_gol_yememe, SUM(p_kurtaris)::int AS p_kurtaris, SUM(p_penalti)::int AS p_penalti,
       SUM(p_kart)::int AS p_kart, SUM(p_kendi_kalesine)::int AS p_kendi_kalesine
FROM mac_bazinda
GROUP BY oyuncu_id, hafta_id, sezon_id;

-- ---------------------------------------------------------------------
-- 2) v_takim_hafta_detay
--    Kadrodaki 15 oyuncunun her biri; yalnizca ilk 11 sayilir, kaptan x2.
--    Oynamayan oyuncu (kaptan dahil) 0 puan alir; otomatik yedek yok (kural 5-6).
-- ---------------------------------------------------------------------
CREATE VIEW v_takim_hafta_detay AS
SELECT ks.takim_id, ks.hafta_id, ks.oyuncu_id,
       oy.ad_soyad, oy.mevki, ks.ilk11_mi, ks.kaptan_mi,
       COALESCE(p.puan, 0) AS ham_puan,
       CASE WHEN NOT ks.ilk11_mi THEN 0
            WHEN ks.kaptan_mi    THEN 2 * COALESCE(p.puan, 0)
            ELSE COALESCE(p.puan, 0) END AS sayilan_puan
FROM KadroSecimi ks
JOIN Oyuncu oy ON oy.oyuncu_id = ks.oyuncu_id
LEFT JOIN v_oyuncu_hafta_puani p
       ON p.oyuncu_id = ks.oyuncu_id AND p.hafta_id = ks.hafta_id;

-- ---------------------------------------------------------------------
-- 3) v_klasik_siralama : her ligde toplam puan (kapanmis haftalar) ve sira
-- ---------------------------------------------------------------------
CREATE VIEW v_klasik_siralama AS
SELECT lu.lig_id, l.ad AS lig_adi, lu.takim_id, ft.takim_adi, k.kullanici_adi,
       COALESCE(SUM(thp.puan), 0)::int AS toplam_puan,
       RANK() OVER (PARTITION BY lu.lig_id
                    ORDER BY COALESCE(SUM(thp.puan), 0) DESC) AS sira
FROM LigUyeligi lu
JOIN Lig          l  ON l.lig_id = lu.lig_id
JOIN FanteziTakim ft ON ft.takim_id = lu.takim_id
JOIN Kullanici    k  ON k.kullanici_id = ft.kullanici_id
LEFT JOIN TakimHaftaPuani thp ON thp.takim_id = lu.takim_id
GROUP BY lu.lig_id, l.ad, lu.takim_id, ft.takim_adi, k.kullanici_adi;

-- ---------------------------------------------------------------------
-- 4) v_h2h_puan_durumu : galibiyet 3, beraberlik 1 (kural 11)
--    Her LigMaci iki satira acilir (ev ve deplasman bakis acisi).
--    Yalnizca puani hesaplanmis (TAMAMLANDI) haftalar sayilir.
-- ---------------------------------------------------------------------
CREATE VIEW v_h2h_puan_durumu AS
WITH sonuc AS (
    SELECT lm.lig_id, lm.ev_takim_id AS takim_id, pe.puan AS attigi, pd.puan AS yedigi
    FROM LigMaci lm
    JOIN TakimHaftaPuani pe ON pe.takim_id = lm.ev_takim_id  AND pe.hafta_id = lm.hafta_id
    JOIN TakimHaftaPuani pd ON pd.takim_id = lm.dep_takim_id AND pd.hafta_id = lm.hafta_id
    UNION ALL
    SELECT lm.lig_id, lm.dep_takim_id, pd.puan, pe.puan
    FROM LigMaci lm
    JOIN TakimHaftaPuani pe ON pe.takim_id = lm.ev_takim_id  AND pe.hafta_id = lm.hafta_id
    JOIN TakimHaftaPuani pd ON pd.takim_id = lm.dep_takim_id AND pd.hafta_id = lm.hafta_id
)
SELECT s.lig_id, s.takim_id, ft.takim_adi,
       COUNT(*)::int                                   AS oynanan,
       COUNT(*) FILTER (WHERE attigi >  yedigi)::int   AS galibiyet,
       COUNT(*) FILTER (WHERE attigi =  yedigi)::int   AS beraberlik,
       COUNT(*) FILTER (WHERE attigi <  yedigi)::int   AS maglubiyet,
       SUM(attigi)::int                                AS fantezi_puani,
       (3 * COUNT(*) FILTER (WHERE attigi > yedigi)
          + COUNT(*) FILTER (WHERE attigi = yedigi))::int AS puan,
       RANK() OVER (PARTITION BY s.lig_id
                    ORDER BY 3 * COUNT(*) FILTER (WHERE attigi > yedigi)
                               + COUNT(*) FILTER (WHERE attigi = yedigi) DESC,
                             SUM(attigi) DESC) AS sira
FROM sonuc s
JOIN FanteziTakim ft ON ft.takim_id = s.takim_id
GROUP BY s.lig_id, s.takim_id, ft.takim_adi;

-- ---------------------------------------------------------------------
-- 5) v_oyuncu_sezon_istatistik
--    Sahiplik orani: sezonun guncel haftasinda (durumu BEKLIYOR olmayan en buyuk
--    hafta) oyuncuyu kadrosunda bulunduran takimlarin yuzdesi.
-- ---------------------------------------------------------------------
CREATE VIEW v_oyuncu_sezon_istatistik AS
WITH guncel_hafta AS (
    SELECT DISTINCT ON (sezon_id) sezon_id, hafta_id
    FROM Hafta
    WHERE durum <> 'BEKLIYOR'
    ORDER BY sezon_id, hafta_no DESC
),
takim_sayisi AS (
    SELECT sezon_id, COUNT(*) AS n FROM FanteziTakim GROUP BY sezon_id
),
sahiplik AS (
    SELECT gh.sezon_id, ks.oyuncu_id, COUNT(*) AS secen
    FROM guncel_hafta gh
    JOIN KadroSecimi ks ON ks.hafta_id = gh.hafta_id
    GROUP BY gh.sezon_id, ks.oyuncu_id
),
toplam AS (
    SELECT oyuncu_id, sezon_id,
           SUM(mac_sayisi) AS mac, SUM(dakika) AS dakika, SUM(gol) AS gol,
           SUM(asist) AS asist, SUM(sari) AS sari, SUM(kirmizi) AS kirmizi,
           SUM(puan) AS toplam_puan
    FROM v_oyuncu_hafta_puani
    GROUP BY oyuncu_id, sezon_id
)
SELECT s.sezon_id, o.oyuncu_id, o.ad_soyad, o.mevki, o.kulup_id, o.guncel_fiyat,
       COALESCE(t.mac, 0)::int         AS mac,
       COALESCE(t.dakika, 0)::int      AS dakika,
       COALESCE(t.gol, 0)::int         AS gol,
       COALESCE(t.asist, 0)::int       AS asist,
       COALESCE(t.sari, 0)::int        AS sari,
       COALESCE(t.kirmizi, 0)::int     AS kirmizi,
       COALESCE(t.toplam_puan, 0)::int AS toplam_puan,
       ROUND(100.0 * COALESCE(sh.secen, 0) / NULLIF(ts.n, 0), 1) AS sahiplik_yuzde
FROM Oyuncu o
CROSS JOIN Sezon s
LEFT JOIN toplam       t  ON t.oyuncu_id = o.oyuncu_id AND t.sezon_id = s.sezon_id
LEFT JOIN sahiplik     sh ON sh.oyuncu_id = o.oyuncu_id AND sh.sezon_id = s.sezon_id
LEFT JOIN takim_sayisi ts ON ts.sezon_id = s.sezon_id;
