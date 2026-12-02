-- DerbyDay - Puanlama ve gorunum testi
-- Bos bir veritabaninda 01, 02, 03 calistirildiktan sonra (toplu yuklemeden ONCE) calistirilir.
-- Tek transaction'dir ve ROLLBACK ile biter: veritabaninda hicbir satir birakmaz. Sonuclari
-- asagidaki beklenen degerlerle kendisi karsilastirir; tutmazsa hata verir.
-- Beklenen: kl_A 2, df_A -1, os_A 10, fv_A 7, kl_B 8, df_B 0, fv_B 5, os_B -1 (hafta 1);
--           kl_A 6, os_A 1, df_B 6, fv_B 2 (hafta 2); ertelenen mactaki os_C puan almaz.
--           Takim puanlari T1: 31, 13  T2: 5 (-4 transfer cezasi dahil), 10. H2H: T1 6 puan.

\set ON_ERROR_STOP 1
\encoding UTF8
BEGIN;
-- id'ler acikca verilir: SERIAL sayaclari kullanilmaz, betik tekrar tekrar calistirilabilir
INSERT INTO Kulup(kulup_id,ad,kisa_ad) VALUES (1,'A','AAA'),(2,'B','BBB'),(3,'C','CCC'),(4,'D','DDD');
INSERT INTO Oyuncu(oyuncu_id,ad_soyad,mevki,guncel_fiyat,kulup_id) VALUES
 (1,'kl_A','KL',5,1),(2,'df_A','DF',5,1),(3,'os_A','OS',8,1),(4,'fv_A','FV',9,1),(5,'fv_A2','FV',5,1),
 (6,'kl_B','KL',5,2),(7,'df_B','DF',5,2),(8,'fv_B','FV',7,2),(9,'os_B','OS',6,2),(10,'os_C','OS',6,3);
INSERT INTO Hafta(hafta_id,sezon_id,hafta_no,transfer_kapanis,durum) VALUES (1,1,1,'2026-08-07','KILITLI'),(2,1,2,'2026-08-14','KILITLI');
INSERT INTO Mac(mac_id,hafta_id,ev_kulup_id,dep_kulup_id,baslama_zamani,ev_skor,dep_skor,durum) VALUES
 (1,1,1,2,'2026-08-08 20:00',3,1,'OYNANDI'),
 (2,2,2,1,'2026-08-15 20:00',0,0,'OYNANDI'),
 (3,2,3,4,'2026-08-15 20:00',NULL,NULL,'ERTELENDI');
INSERT INTO MacKadrosu VALUES
 (1,1,'EV',true,90),(1,2,'EV',true,70),(1,3,'EV',true,90),(1,4,'EV',true,90),(1,5,'EV',false,0),
 (1,6,'DEP',true,90),(1,7,'DEP',true,90),(1,8,'DEP',true,45),(1,9,'DEP',true,85),
 (2,1,'DEP',true,90),(2,3,'DEP',true,59),(2,7,'EV',true,60),(2,8,'EV',true,90),
 (3,10,'EV',true,90);
INSERT INTO Olay VALUES
 (1,1,10,4,'GOL'),(1,2,20,6,'KURTARIS'),(1,3,21,6,'KURTARIS'),(1,4,22,6,'KURTARIS'),(1,5,23,6,'KURTARIS'),
 (1,6,30,7,'GOL'),(1,7,40,2,'KART'),(1,8,70,2,'KART'),(1,9,50,8,'GOL'),
 (1,10,60,4,'PENALTI_KACIRMA'),(1,11,60,6,'PENALTI_KURTARMA'),(1,12,80,3,'GOL'),(1,13,85,9,'KART');
INSERT INTO Gol VALUES (1,1,'NORMAL',3),(1,6,'KENDI_KALESINE',NULL),(1,9,'PENALTI',NULL),(1,12,'NORMAL',4);
INSERT INTO Kart VALUES (1,7,'SARI',false),(1,8,'KIRMIZI',true),(1,13,'KIRMIZI',false);
-- fantezi
INSERT INTO Kullanici(kullanici_id,kullanici_adi,e_posta,sifre_hash) VALUES (1,'u1','u1@x','h'),(2,'u2','u2@x','h');
INSERT INTO FanteziTakim(takim_id,kullanici_id,sezon_id,takim_adi) VALUES (1,1,1,'T1'),(2,2,1,'T2');
INSERT INTO KadroSecimi VALUES
 (1,1,4,true,true),(1,1,3,true,false),(1,1,2,true,false),(1,1,6,true,false),(1,1,7,false,false),
 (2,1,1,true,true),(2,1,8,true,false),
 (1,2,1,true,true),(1,2,3,true,false),
 (2,2,7,true,false),(2,2,8,true,true);
INSERT INTO Transfer(transfer_id,takim_id,hafta_id,cikan_oyuncu_id,giren_oyuncu_id,tarih,puan_cezasi) VALUES (1,2,1,9,8,'2026-08-06',-4);
-- hafta kapanisi (her iki hafta)
INSERT INTO TakimHaftaPuani(takim_id,hafta_id,puan)
SELECT d.takim_id, d.hafta_id,
       SUM(d.sayilan_puan) + COALESCE((SELECT SUM(t.puan_cezasi) FROM Transfer t
                                       WHERE t.takim_id=d.takim_id AND t.hafta_id=d.hafta_id),0)
FROM v_takim_hafta_detay d GROUP BY d.takim_id, d.hafta_id;
UPDATE Hafta SET durum='TAMAMLANDI';
INSERT INTO Lig(lig_id,ad,sezon_id,lig_turu) VALUES (1,'H2H',1,'OZEL');
INSERT INTO OzelLig VALUES (1,'ABCDEFGH','H2H',1);
INSERT INTO LigUyeligi(lig_id,takim_id) VALUES (1,1),(1,2);
INSERT INTO LigMaci VALUES (1,1,1,2),(1,2,2,1);
\echo '== v_oyuncu_hafta_puani'
SELECT o.ad_soyad, p.hafta_id h, p.dakika, p.gol, p.asist, p.gol_yememe gy, p.kurtaris k, p.pen_kurtarma pk, p.pen_kacirma pkac, p.sari, p.kirmizi, p.kendi_kalesine kk, p.puan
FROM v_oyuncu_hafta_puani p JOIN Oyuncu o USING(oyuncu_id) ORDER BY h, oyuncu_id;
\echo '== TakimHaftaPuani'
SELECT * FROM TakimHaftaPuani ORDER BY 2,1;
\echo '== v_klasik_siralama'
SELECT lig_adi, takim_adi, toplam_puan, sira FROM v_klasik_siralama;
\echo '== v_h2h_puan_durumu'
SELECT takim_adi, oynanan, galibiyet, beraberlik, maglubiyet, fantezi_puani, puan, sira FROM v_h2h_puan_durumu;
\echo '== v_oyuncu_sezon_istatistik'
SELECT ad_soyad, mac, dakika, gol, asist, sari, kirmizi, toplam_puan, sahiplik_yuzde FROM v_oyuncu_sezon_istatistik ORDER BY oyuncu_id;

-- Kendi kendini dogrulama: hesaplanan degerler elle hesaplanan beklenen degerlerle ayni mi?
DO $$
DECLARE bulunan text;
BEGIN
    SELECT string_agg(o.ad_soyad || ':' || p.hafta_id || ':' || p.puan, ',' ORDER BY p.hafta_id, p.oyuncu_id)
      INTO bulunan FROM v_oyuncu_hafta_puani p JOIN Oyuncu o USING (oyuncu_id);
    IF bulunan IS DISTINCT FROM 'kl_A:1:2,df_A:1:-1,os_A:1:10,fv_A:1:7,kl_B:1:8,df_B:1:0,fv_B:1:5,os_B:1:-1,kl_A:2:6,os_A:2:1,df_B:2:6,fv_B:2:2' THEN
        RAISE EXCEPTION 'oyuncu puanlari beklenenden farkli: %', bulunan;
    END IF;
    SELECT string_agg(takim_id || ':' || hafta_id || ':' || puan, ',' ORDER BY hafta_id, takim_id)
      INTO bulunan FROM TakimHaftaPuani;
    IF bulunan IS DISTINCT FROM '1:1:31,2:1:5,1:2:13,2:2:10' THEN
        RAISE EXCEPTION 'takim puanlari beklenenden farkli: %', bulunan;
    END IF;
    SELECT string_agg(takim_adi || ':' || galibiyet || ':' || puan || ':' || sira, ',' ORDER BY sira)
      INTO bulunan FROM v_h2h_puan_durumu;
    IF bulunan IS DISTINCT FROM 'T1:2:6:1,T2:0:0:2' THEN
        RAISE EXCEPTION 'H2H puan durumu beklenenden farkli: %', bulunan;
    END IF;
    IF EXISTS (SELECT 1 FROM v_oyuncu_hafta_puani
               WHERE puan <> p_dakika + p_gol + p_asist + p_gol_yememe + p_kurtaris + p_penalti + p_kart + p_kendi_kalesine) THEN
        RAISE EXCEPTION 'olay bazli puan dokumu toplam puanla tutmuyor';
    END IF;
    RAISE NOTICE 'test_puanlama: 12 oyuncu puani, 4 takim puani ve H2H puan durumu beklenen degerlerle ayni.';
END $$;
ROLLBACK;
