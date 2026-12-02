-- =====================================================================
-- DerbyDay - veri_dogrulama.sql
-- Veritabanindaki verinin 13 is kuralina (Ara Rapor Bolum 2) uydugunu denetler.
-- Her satirda "ihlal" sutunu 0 olmalidir. Denetimler sabit hafta ya da tarih
-- kullanmaz; toplu yuklemeden hemen sonra da, uygulama kullanildiktan sonra da
-- (transfer, kilit, mac sonucu, hafta kapanisi, gece guncellemesi) calistirilabilir.
-- Tek tabloya ait kurallar zaten CHECK/UNIQUE kisitlariyla korunur; burada
-- ozellikle birden fazla tabloya bakan kurallar denetlenir.
-- Not: kulup gecmisi tutulmadigi icin K3 oyuncunun BUGUNKU kulubune gore sayar; editor sezon icinde
-- bir oyuncunun kulubunu degistirirse, secildigi gun gecerli olan eski kadrolar ihlal gorunebilir.
-- =====================================================================
\encoding UTF8
\pset footer off

SELECT * FROM (
-- Kural 1: kullanicinin bir sezonda tek takimi var (UNIQUE kisitiyla da korunur)
SELECT 'K1  sezonda tek takim' AS kural, COUNT(*) AS ihlal FROM (
    SELECT 1 FROM FanteziTakim GROUP BY kullanici_id, sezon_id HAVING COUNT(*) > 1) x
UNION ALL
-- Kural 2: her takim-hafta kadrosu 15 oyuncu, 2 KL / 5 DF / 5 OS / 3 FV
SELECT 'K2  kadro 15 = 2/5/5/3', COUNT(*) FROM (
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
    WHERE o.kulup_id IS NOT NULL
    GROUP BY ks.takim_id, ks.hafta_id, o.kulup_id HAVING COUNT(*) > 3) x
UNION ALL
-- Kural 4: sezonun ilk haftasinda kurulan kadro, sezonun ilk gununun fiyatlariyla 100,0'i asmaz
-- (bakiye >= 0 ise CHECK kisitiyla korunur)
SELECT 'K4  ilk kadro <= 100.0', COUNT(*) FROM (
    SELECT ks.takim_id FROM KadroSecimi ks
    JOIN Hafta h ON h.hafta_id = ks.hafta_id AND h.hafta_no = 1
    JOIN Sezon s ON s.sezon_id = h.sezon_id
    JOIN OyuncuFiyatGecmisi f ON f.oyuncu_id = ks.oyuncu_id AND f.tarih = s.baslangic_tarihi
    GROUP BY ks.takim_id HAVING SUM(f.fiyat) > 100.0) x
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
-- Kural 7: transfer, haftanin transfer donemi icinde (onceki haftanin kapanisi .. kendi kapanisi)
SELECT 'K7  transfer donemi icinde', COUNT(*)
FROM Transfer t JOIN Hafta h ON h.hafta_id = t.hafta_id
JOIN Sezon s ON s.sezon_id = h.sezon_id
LEFT JOIN Hafta onceki ON onceki.sezon_id = h.sezon_id AND onceki.hafta_no = h.hafta_no - 1
WHERE t.tarih > h.transfer_kapanis::date
   OR t.tarih < COALESCE(onceki.transfer_kapanis::date, s.baslangic_tarihi)
UNION ALL
-- Kural 8: haftada en fazla 5 ucretsiz transfer kullanilabilir
SELECT 'K8  ucretsiz transfer <= 5', COUNT(*) FROM (
    SELECT 1 FROM Transfer GROUP BY takim_id, hafta_id
    HAVING COUNT(*) FILTER (WHERE puan_cezasi = 0) > 5) x
UNION ALL
-- Kural 8: takimin ucretsiz hakki ilk kadro haftasinda 0'dan baslar, her transfer kilidinde +1 eklenir
-- (en fazla 5); haftanin transferleri once kalan haklari kullanir, hakki asan her transfer -4 puandir.
-- Takim takim, hafta hafta yeniden hesaplanir; acik haftadaki kalan hak FanteziTakim.transfer_hakki'na esit olmali.
SELECT 'K8  hak birikimi, -4 cezasi, kalan hak', (
    WITH RECURSIVE
    ilk AS (SELECT ks.takim_id, MIN(h.hafta_no)::int AS hafta_no
            FROM KadroSecimi ks JOIN Hafta h USING (hafta_id) GROUP BY ks.takim_id),
    say AS (SELECT t.takim_id, h.hafta_no::int AS hafta_no, COUNT(*)::int AS n, (COUNT(*) FILTER (WHERE t.puan_cezasi = 0))::int AS bedava
            FROM Transfer t JOIN Hafta h USING (hafta_id) GROUP BY t.takim_id, h.hafta_no),
    hak (takim_id, hafta_no, kalan, ihlal) AS (
        SELECT i.takim_id, i.hafta_no, 0, (COALESCE(s.bedava, 0) <> 0)::int
        FROM ilk i LEFT JOIN say s ON s.takim_id = i.takim_id AND s.hafta_no = i.hafta_no
        UNION ALL
        SELECT h.takim_id, h.hafta_no + 1,
               LEAST(h.kalan + 1, 5) - LEAST(COALESCE(s.n, 0), LEAST(h.kalan + 1, 5)),
               (COALESCE(s.bedava, 0) <> LEAST(COALESCE(s.n, 0), LEAST(h.kalan + 1, 5)))::int
        FROM hak h
        LEFT JOIN say s ON s.takim_id = h.takim_id AND s.hafta_no = h.hafta_no + 1
        WHERE h.hafta_no < (SELECT MAX(hafta_no) FROM Hafta WHERE durum <> 'BEKLIYOR'))
    SELECT COALESCE(SUM(ihlal), 0)
         + (SELECT COUNT(*) FROM hak k JOIN FanteziTakim ft ON ft.takim_id = k.takim_id
            WHERE k.hafta_no = (SELECT hafta_no FROM Hafta WHERE durum = 'ACIK' ORDER BY hafta_no LIMIT 1)
              AND ft.transfer_hakki <> k.kalan)
    FROM hak)
UNION ALL
-- Kural 9: fiyat her gun en fazla 0,1 degisir (4,0 alt siniri CHECK ile korunur)
SELECT 'K9  gunluk degisim <= 0.1', COUNT(*) FROM (
    SELECT fiyat - LAG(fiyat) OVER (PARTITION BY oyuncu_id ORDER BY tarih) AS fark
    FROM OyuncuFiyatGecmisi) x WHERE ABS(fark) > 0.1
UNION ALL
-- Kural 9: fiyat degisimi, onceki gunun net transferinin takim sayisinin %1'ini asmasiyla birebir uyumlu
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
-- Kural 10: her takim sezonunun genel ligine ve (sectiyse) taraftari oldugu kulubun ligine uye
SELECT 'K10 genel ve kulup ligine uyelik', COUNT(*)
FROM FanteziTakim ft JOIN Kullanici k ON k.kullanici_id = ft.kullanici_id
WHERE NOT EXISTS (SELECT 1 FROM LigUyeligi lu JOIN Lig l ON l.lig_id = lu.lig_id
                  JOIN GenelLig g ON g.lig_id = l.lig_id
                  WHERE lu.takim_id = ft.takim_id AND l.sezon_id = ft.sezon_id AND g.kulup_id IS NULL)
   OR (k.favori_kulup_id IS NOT NULL
       AND EXISTS (SELECT 1 FROM Lig l JOIN GenelLig g ON g.lig_id = l.lig_id
                   WHERE l.sezon_id = ft.sezon_id AND g.kulup_id = k.favori_kulup_id)
       AND NOT EXISTS (SELECT 1 FROM LigUyeligi lu JOIN Lig l ON l.lig_id = lu.lig_id
                       JOIN GenelLig g ON g.lig_id = l.lig_id
                       WHERE lu.takim_id = ft.takim_id AND l.sezon_id = ft.sezon_id
                         AND g.kulup_id = k.favori_kulup_id))
UNION ALL
-- Ozellestirme: Lig'in alt siniflari ayrik ve tam (her lig tam olarak birinde, lig_turu ile uyumlu)
SELECT 'K10 lig ozellestirmesi ayrik ve tam', COUNT(*)
FROM Lig l
LEFT JOIN GenelLig g ON g.lig_id = l.lig_id
LEFT JOIN OzelLig o ON o.lig_id = l.lig_id
WHERE (g.lig_id IS NOT NULL)::int + (o.lig_id IS NOT NULL)::int <> 1
   OR (l.lig_turu = 'GENEL' AND g.lig_id IS NULL) OR (l.lig_turu = 'OZEL' AND o.lig_id IS NULL)
UNION ALL
-- Kural 11: H2H liginde her takim her hafta tek mac yapar
SELECT 'K11 H2H haftada tek mac', COUNT(*) FROM (
    SELECT lig_id, hafta_id, takim_id FROM (
        SELECT lig_id, hafta_id, ev_takim_id AS takim_id FROM LigMaci
        UNION ALL SELECT lig_id, hafta_id, dep_takim_id FROM LigMaci) t
    GROUP BY lig_id, hafta_id, takim_id HAVING COUNT(*) > 1) x
UNION ALL
-- Kural 11: fiksturu olan H2H liginde takim sayisi cift ve fiksturun her haftasinda her takim oynuyor
SELECT 'K11 H2H ligleri cift ve fikstur tam', COUNT(*) FROM (
    SELECT lu.lig_id FROM LigUyeligi lu JOIN OzelLig o ON o.lig_id = lu.lig_id AND o.lig_formati = 'H2H'
    WHERE EXISTS (SELECT 1 FROM LigMaci m WHERE m.lig_id = lu.lig_id)
    GROUP BY lu.lig_id
    HAVING COUNT(*) % 2 = 1
        OR COUNT(*) / 2 * (SELECT COUNT(DISTINCT m.hafta_id) FROM LigMaci m WHERE m.lig_id = lu.lig_id)
           <> (SELECT COUNT(*) FROM LigMaci m WHERE m.lig_id = lu.lig_id)) x
UNION ALL
SELECT 'K11 yalnizca ozel H2H liginde fikstur', COUNT(*)
FROM LigMaci m JOIN OzelLig o ON o.lig_id = m.lig_id
WHERE o.lig_formati <> 'H2H'
UNION ALL
-- Kural 12: tamamlanan haftalarda sonucu girilmemis (ve ertelenmemis) mac kalmamis
SELECT 'K12 tamamlanan haftada acik mac', COUNT(*)
FROM Mac m JOIN Hafta h USING (hafta_id)
WHERE h.durum = 'TAMAMLANDI' AND m.durum = 'PLANLANDI'
UNION ALL
-- Kural 12: kadrosu olan her takimin her tamamlanan haftada puani var; tamamlanmamis haftada puan yok
SELECT 'K12 eksik haftalik puan', COUNT(*) FROM (
    SELECT DISTINCT ks.takim_id, ks.hafta_id
    FROM KadroSecimi ks JOIN Hafta h ON h.hafta_id = ks.hafta_id AND h.durum = 'TAMAMLANDI') x
LEFT JOIN TakimHaftaPuani t USING (takim_id, hafta_id)
WHERE t.takim_id IS NULL
UNION ALL
SELECT 'K12 kapanmamis haftaya puan', COUNT(*)
FROM TakimHaftaPuani t JOIN Hafta h USING (hafta_id)
WHERE h.durum <> 'TAMAMLANDI'
UNION ALL
-- Kural 12: ertelenen ya da oynanmamis macin olayi ve kadrosu yok (puana sayilmaz)
SELECT 'K12 oynanmamis macta olay', COUNT(*)
FROM Mac m
WHERE m.durum <> 'OYNANDI'
  AND (EXISTS (SELECT 1 FROM Olay o WHERE o.mac_id = m.mac_id)
       OR EXISTS (SELECT 1 FROM MacKadrosu mk WHERE mk.mac_id = m.mac_id))
UNION ALL
-- Kural 13: kadro, transfer, lig uyeligi ve lig maci ayni sezona ait
SELECT 'K13 ayni sezon (kadro)', COUNT(*)
FROM KadroSecimi ks JOIN FanteziTakim ft USING (takim_id) JOIN Hafta h USING (hafta_id)
WHERE ft.sezon_id <> h.sezon_id
UNION ALL
SELECT 'K13 ayni sezon (transfer)', COUNT(*)
FROM Transfer t JOIN FanteziTakim ft USING (takim_id) JOIN Hafta h USING (hafta_id)
WHERE ft.sezon_id <> h.sezon_id
UNION ALL
SELECT 'K13 ayni sezon (lig uyeligi)', COUNT(*)
FROM LigUyeligi lu JOIN FanteziTakim ft USING (takim_id) JOIN Lig l USING (lig_id)
WHERE ft.sezon_id <> l.sezon_id
UNION ALL
SELECT 'K13 ayni sezon (lig maci)', COUNT(*)
FROM LigMaci m JOIN Lig l USING (lig_id) JOIN Hafta h USING (hafta_id)
WHERE l.sezon_id <> h.sezon_id
UNION ALL
-- Mac skorlari gol olaylariyla tutarli (kendi kalesine gol rakibe yazilir)
SELECT 'Skor = gol olaylari', COUNT(*)
FROM Mac m
LEFT JOIN (SELECT o.mac_id,
                  COUNT(*) FILTER (WHERE (mk.taraf = 'EV')  = (g.gol_tipi <> 'KENDI_KALESINE')) AS ev_gol,
                  COUNT(*) FILTER (WHERE (mk.taraf = 'DEP') = (g.gol_tipi <> 'KENDI_KALESINE')) AS dep_gol
           FROM Gol g
           JOIN Olay o        ON o.mac_id = g.mac_id AND o.sira_no = g.sira_no
           JOIN MacKadrosu mk ON mk.mac_id = o.mac_id AND mk.oyuncu_id = o.oyuncu_id
           GROUP BY o.mac_id) s ON s.mac_id = m.mac_id
WHERE m.durum = 'OYNANDI'
  AND (m.ev_skor <> COALESCE(s.ev_gol, 0) OR m.dep_skor <> COALESCE(s.dep_gol, 0))
UNION ALL
-- Ardisik haftalar: bir onceki haftada da kadrosu olan takimin kadro farki, o haftanin transfer sayisini asmaz
SELECT 'Kadro kopyasi + transferler tutarli', COUNT(*) FROM (
    SELECT ks.takim_id, ks.hafta_id, COUNT(*) FILTER (WHERE onceki.oyuncu_id IS NULL) AS yeni
    FROM KadroSecimi ks
    JOIN Hafta h  ON h.hafta_id = ks.hafta_id
    JOIN Hafta hp ON hp.sezon_id = h.sezon_id AND hp.hafta_no = h.hafta_no - 1
    LEFT JOIN KadroSecimi onceki ON onceki.takim_id = ks.takim_id
         AND onceki.hafta_id = hp.hafta_id AND onceki.oyuncu_id = ks.oyuncu_id
    WHERE EXISTS (SELECT 1 FROM KadroSecimi p WHERE p.takim_id = ks.takim_id AND p.hafta_id = hp.hafta_id)
    GROUP BY ks.takim_id, ks.hafta_id) x
LEFT JOIN (SELECT takim_id, hafta_id, COUNT(*) AS n FROM Transfer GROUP BY takim_id, hafta_id) t
       USING (takim_id, hafta_id)
WHERE x.yeni > COALESCE(t.n, 0)
) denetim;

-- Genel tablo: haftalik takim puani dagilimi
SELECT MIN(puan), ROUND(AVG(puan), 1) AS ortalama, MAX(puan),
       ROUND(100.0 * COUNT(*) FILTER (WHERE puan < 0) / COUNT(*), 2) AS negatif_yuzde
FROM TakimHaftaPuani;
