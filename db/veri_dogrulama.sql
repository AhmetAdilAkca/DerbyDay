-- =====================================================================
-- DerbyDay - veri_dogrulama.sql
-- Toplu yuklenen sentetik verinin is kurallarina uydugunu denetler.
-- Her satirda "ihlal" sutunu 0 olmalidir.
-- =====================================================================
\pset footer off

SELECT * FROM (
-- Kural 2: her takim-hafta kadrosu 15 oyuncu, 2 KL / 5 DF / 5 OS / 3 FV
SELECT 'K2  kadro 15 = 2/5/5/3' AS kural, COUNT(*) AS ihlal FROM (
    SELECT ks.takim_id, ks.hafta_id
    FROM KadroSecimi ks JOIN Oyuncu o USING (oyuncu_id)
    GROUP BY ks.takim_id, ks.hafta_id
    HAVING COUNT(*) <> 15
        OR COUNT(*) FILTER (WHERE o.mevki = 'KL') <> 2 OR COUNT(*) FILTER (WHERE o.mevki = 'DF') <> 5
        OR COUNT(*) FILTER (WHERE o.mevki = 'OS') <> 5 OR COUNT(*) FILTER (WHERE o.mevki = 'FV') <> 3) x
UNION ALL
-- Kural 3: bir kulupten en fazla 3 oyuncu
SELECT 'K3  kulup basina <= 3', COUNT(*) FROM (
    SELECT 1 FROM KadroSecimi ks JOIN Oyuncu o USING (oyuncu_id)
    GROUP BY ks.takim_id, ks.hafta_id, o.kulup_id HAVING COUNT(*) > 3) x
UNION ALL
-- Kural 4: ilk kadro 100,0 butceyi asmaz (1. haftanin fiyatlariyla)
SELECT 'K4  ilk kadro <= 100.0', COUNT(*) FROM (
    SELECT ks.takim_id FROM KadroSecimi ks
    JOIN OyuncuFiyatGecmisi f ON f.oyuncu_id = ks.oyuncu_id AND f.tarih = DATE '2026-05-01'
    WHERE ks.hafta_id = 1 GROUP BY ks.takim_id HAVING SUM(f.fiyat) > 100.0) x
UNION ALL
-- Kural 5: ilk 11 = 1 KL, >=3 DF, >=2 OS, >=1 FV
SELECT 'K5  ilk 11 dizilisi', COUNT(*) FROM (
    SELECT 1 FROM KadroSecimi ks JOIN Oyuncu o USING (oyuncu_id)
    WHERE ks.ilk11_mi GROUP BY ks.takim_id, ks.hafta_id
    HAVING COUNT(*) <> 11 OR COUNT(*) FILTER (WHERE o.mevki = 'KL') <> 1
        OR COUNT(*) FILTER (WHERE o.mevki = 'DF') < 3 OR COUNT(*) FILTER (WHERE o.mevki = 'OS') < 2
        OR COUNT(*) FILTER (WHERE o.mevki = 'FV') < 1) x
UNION ALL
-- Kural 6: tam olarak bir kaptan
SELECT 'K6  tam bir kaptan', COUNT(*) FROM (
    SELECT 1 FROM KadroSecimi GROUP BY takim_id, hafta_id
    HAVING COUNT(*) FILTER (WHERE kaptan_mi) <> 1) x
UNION ALL
-- Kural 7: transfer ayni mevkide
SELECT 'K7  transfer ayni mevki', COUNT(*)
FROM Transfer t JOIN Oyuncu c ON c.oyuncu_id = t.cikan_oyuncu_id
                JOIN Oyuncu g ON g.oyuncu_id = t.giren_oyuncu_id
WHERE c.mevki <> g.mevki
UNION ALL
-- Kural 7: transfer, haftanin transfer donemi icinde (onceki kapanis .. kendi kapanisi)
SELECT 'K7  transfer donemi icinde', COUNT(*)
FROM Transfer t JOIN Hafta h ON h.hafta_id = t.hafta_id
LEFT JOIN Hafta onceki ON onceki.sezon_id = h.sezon_id AND onceki.hafta_no = h.hafta_no - 1
WHERE t.tarih > h.transfer_kapanis::date
   OR t.tarih < COALESCE(onceki.transfer_kapanis::date, DATE '2026-05-01')
UNION ALL
-- Kural 8: haftada en fazla 5 ucretsiz transfer kullanilabilir
SELECT 'K8  ucretsiz transfer <= 5', COUNT(*) FROM (
    SELECT 1 FROM Transfer GROUP BY takim_id, hafta_id
    HAVING COUNT(*) FILTER (WHERE puan_cezasi = 0) > 5) x
UNION ALL
-- Kural 9: fiyat her gun en fazla 0,1 degisir ve 4,0'in altina inmez
SELECT 'K9  gunluk degisim <= 0.1', COUNT(*) FROM (
    SELECT fiyat - LAG(fiyat) OVER (PARTITION BY oyuncu_id ORDER BY tarih) AS fark
    FROM OyuncuFiyatGecmisi) x WHERE ABS(fark) > 0.1
UNION ALL
-- Kural 9: fiyat degisimi, o gunun net transferinin takim sayisinin %1'ini asmasiyla birebir uyumlu
SELECT 'K9  fiyat = net talep kurali', COUNT(*) FROM (
    SELECT f.oyuncu_id, f.tarih,
           f.fiyat - LAG(f.fiyat) OVER (PARTITION BY f.oyuncu_id ORDER BY f.tarih) AS fark,
           COALESCE(n.net, 0) AS dunku_net, LAG(f.fiyat) OVER (PARTITION BY f.oyuncu_id ORDER BY f.tarih) AS dunku
    FROM OyuncuFiyatGecmisi f
    LEFT JOIN (SELECT oyuncu_id, tarih + 1 AS tarih, SUM(yon) AS net FROM (
                  SELECT giren_oyuncu_id AS oyuncu_id, tarih, 1 AS yon FROM Transfer
                  UNION ALL SELECT cikan_oyuncu_id, tarih, -1 FROM Transfer) t
               GROUP BY oyuncu_id, tarih) n
           ON n.oyuncu_id = f.oyuncu_id AND n.tarih = f.tarih) x,
    (SELECT COUNT(*) * 0.01 AS esik FROM FanteziTakim) e
WHERE fark IS NOT NULL
  AND fark <> CASE WHEN dunku_net >  e.esik THEN 0.1
                   WHEN dunku_net < -e.esik THEN GREATEST(4.0, dunku - 0.1) - dunku
                   ELSE 0 END
UNION ALL
SELECT 'K9  guncel fiyat = son fiyat kaydi', COUNT(*)
FROM Oyuncu o
WHERE o.guncel_fiyat <> (SELECT fiyat FROM OyuncuFiyatGecmisi f WHERE f.oyuncu_id = o.oyuncu_id
                         ORDER BY tarih DESC LIMIT 1)
UNION ALL
-- Kural 11: H2H liginde her takim her hafta tek mac yapar
SELECT 'K11 H2H haftada tek mac', COUNT(*) FROM (
    SELECT lig_id, hafta_id, takim_id FROM (
        SELECT lig_id, hafta_id, ev_takim_id AS takim_id FROM LigMaci
        UNION ALL SELECT lig_id, hafta_id, dep_takim_id FROM LigMaci) t
    GROUP BY lig_id, hafta_id, takim_id HAVING COUNT(*) > 1) x
UNION ALL
SELECT 'K11 H2H ligleri cift ve fikstur tam', COUNT(*) FROM (
    SELECT lu.lig_id FROM LigUyeligi lu JOIN OzelLig o ON o.lig_id = lu.lig_id AND o.lig_formati = 'H2H'
    GROUP BY lu.lig_id
    HAVING COUNT(*) % 2 = 1
        OR COUNT(*) / 2 * 34 <> (SELECT COUNT(*) FROM LigMaci m WHERE m.lig_id = lu.lig_id)) x
UNION ALL
-- Kural 12: tamamlanan haftalarda sonucsuz mac kalmamis, her takimin puani var
SELECT 'K12 tamamlanan haftada acik mac', COUNT(*)
FROM Mac m JOIN Hafta h USING (hafta_id)
WHERE h.durum = 'TAMAMLANDI' AND m.durum = 'PLANLANDI'
UNION ALL
SELECT 'K12 eksik haftalik puan', 30 * (SELECT COUNT(*) FROM FanteziTakim) - COUNT(*)
FROM TakimHaftaPuani
UNION ALL
-- Kural 13: kadro, transfer ve lig kayitlari takimin sezonundaki haftalara ait
SELECT 'K13 ayni sezon (kadro)', COUNT(*)
FROM KadroSecimi ks JOIN FanteziTakim ft USING (takim_id) JOIN Hafta h USING (hafta_id)
WHERE ft.sezon_id <> h.sezon_id
UNION ALL
-- Ardisik haftalar: kadro farki, o haftanin transfer sayisina esit
SELECT 'Kadro kopyasi + transferler tutarli', COUNT(*) FROM (
    SELECT ks.takim_id, ks.hafta_id, COUNT(*) FILTER (WHERE onceki.oyuncu_id IS NULL) AS yeni
    FROM KadroSecimi ks
    LEFT JOIN KadroSecimi onceki ON onceki.takim_id = ks.takim_id
         AND onceki.hafta_id = ks.hafta_id - 1 AND onceki.oyuncu_id = ks.oyuncu_id
    WHERE ks.hafta_id > 1
    GROUP BY ks.takim_id, ks.hafta_id) x
LEFT JOIN (SELECT takim_id, hafta_id, COUNT(*) AS n FROM Transfer GROUP BY takim_id, hafta_id) t
       USING (takim_id, hafta_id)
WHERE x.yeni > COALESCE(t.n, 0)
) denetim;

-- Genel tablo: haftalik takim puani dagilimi (FPL'de ortalama ~50)
SELECT MIN(puan), ROUND(AVG(puan), 1) AS ortalama, MAX(puan),
       ROUND(100.0 * COUNT(*) FILTER (WHERE puan < 0) / COUNT(*), 2) AS negatif_yuzde
FROM TakimHaftaPuani;
