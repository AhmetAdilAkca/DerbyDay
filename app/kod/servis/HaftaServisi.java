package servis;

import db.Db;
import db.IsKuraliHatasi;
import db.Rol;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Hafta Yonetimi (yonetici, dd_yonetici rolu, RLS'ye takilmaz):
 * transfer kilidi (transaction 7), hafta kapanisi (transaction 8),
 * gece fiyat guncellemesi (transaction 9), puan kurallari ve kullanicilar.
 */
public class HaftaServisi {

    private final Db db;

    public HaftaServisi(Db db) {
        this.db = db;
    }

    public List<Map<String, Object>> haftalar() {
        return db.liste(Rol.YONETICI, """
                SELECT h.hafta_id, h.hafta_no, h.durum, h.transfer_kapanis,
                       COUNT(m.*) FILTER (WHERE m.durum = 'OYNANDI')   AS oynanan,
                       COUNT(m.*) FILTER (WHERE m.durum = 'ERTELENDI') AS ertelenen,
                       COUNT(m.*) FILTER (WHERE m.durum = 'PLANLANDI') AS bekleyen,
                       (SELECT COUNT(*) FROM Transfer t WHERE t.hafta_id = h.hafta_id) AS transfer_sayisi,
                       (SELECT ROUND(AVG(puan), 1) FROM TakimHaftaPuani p WHERE p.hafta_id = h.hafta_id) AS ortalama_puan
                FROM Hafta h LEFT JOIN Mac m ON m.hafta_id = h.hafta_id
                GROUP BY h.hafta_id ORDER BY h.hafta_no""");
    }

    public Map<String, Object> fiyatDurumu() {
        return db.tek(Rol.YONETICI, """
                SELECT MAX(tarih) AS son_fiyat_tarihi, CURRENT_DATE AS bugun,
                       (SELECT COUNT(*) FROM Transfer WHERE tarih = (SELECT MAX(tarih) FROM OyuncuFiyatGecmisi)) AS o_gunun_transferi,
                       (SELECT COUNT(*) FROM FanteziTakim) * 0.01 AS esik
                FROM OyuncuFiyatGecmisi""");
    }

    // ================================================================= transaction 7: transfer kilidi

    /** Yonetici ekranindan: acik hafta, kapanisi beklenmeden kilitlenir. */
    public String transferKilidi() {
        return transferKilidi(false);
    }

    /**
     * Acik hafta KILITLI olur; tum takim satirlari kilitlenip transfer haklari +1 (en fazla 5)
     * eklenir; kadrolar sonraki haftaya kopyalanir; sonraki haftanin transfer donemi acilir.
     * ROLLBACK: kopyalanan kadro satiri sayisi beklenenle tutmuyor ya da sonraki hafta zaten acik.
     * <p>
     * Hafta satirlari FOR NO KEY UPDATE ile kilitlenir: bu kilit, ayni anda suren bir transferin
     * Transfer.hafta_id yabanci anahtar denetiminin aldigi FOR KEY SHARE kilidiyle cakismaz. (FOR UPDATE
     * cakisirdi: transfer Hafta satirini, kilit de transferin tuttugu takim satirini bekler ve kilitlenme
     * (deadlock) olusurdu.) Boylece suren transfer kadro kopyasindan once biter ya da takim satirini
     * kilitten sonra alip haftayi KILITLI gorerek geri alinir.
     *
     * @param zamanlanmis true ise yalnizca transfer kapanisi gecmis acik hafta kilitlenir; yoksa null doner
     */
    public String transferKilidi(boolean zamanlanmis) {
        return db.islem(Rol.YONETICI, null, c -> {
            Db.tek(c, "SELECT pg_advisory_xact_lock(372, 7)");     // suren kadro olusturmalar biter, yenileri bekler
            Map<String, Object> h = Db.tek(c, """
                    SELECT hafta_id, sezon_id, hafta_no FROM Hafta
                    WHERE durum = 'ACIK' AND (NOT ? OR transfer_kapanis <= now())
                    ORDER BY hafta_no LIMIT 1 FOR NO KEY UPDATE""", zamanlanmis);
            if (h == null) {
                if (zamanlanmis) return null;
                throw new IsKuraliHatasi("Transfer dönemi açık bir hafta yok.");
            }
            int haftaId = Db.i(h.get("hafta_id"));
            Map<String, Object> sonraki = Db.tek(c, """
                    SELECT hafta_id, durum FROM Hafta WHERE sezon_id = ? AND hafta_no = ? FOR NO KEY UPDATE""",
                    h.get("sezon_id"), Db.i(h.get("hafta_no")) + 1);
            if (sonraki != null && !"BEKLIYOR".equals(sonraki.get("durum"))) {
                throw new IsKuraliHatasi("Sonraki hafta zaten açık; kilit geri alındı.");
            }

            // 1) once hafta KILITLI: suren transferler takim kilidini aldiktan sonra bu durumu gorup geri alinir
            Db.guncelle(c, """
                    UPDATE Hafta SET durum = 'KILITLI', transfer_kapanis = LEAST(transfer_kapanis, LOCALTIMESTAMP(0))
                    WHERE hafta_id = ?""", haftaId);
            // 2) tum takim satirlari kilitlenir ve transfer haklari eklenir (kural 8)
            int takim = Db.guncelle(c, """
                    UPDATE FanteziTakim SET transfer_hakki = LEAST(transfer_hakki + 1, 5)
                    WHERE sezon_id = ?""", h.get("sezon_id"));
            if (sonraki == null) return h.get("hafta_no") + ". hafta kilitlendi (sezonun son haftası).";

            // 3) kadrolar sonraki haftaya kopyalanir
            int sonrakiId = Db.i(sonraki.get("hafta_id"));
            int beklenen = Db.i(Db.tek(c, "SELECT COUNT(*) AS n FROM KadroSecimi WHERE hafta_id = ?", haftaId).get("n"));
            int kopya = Db.guncelle(c, """
                    INSERT INTO KadroSecimi (takim_id, hafta_id, oyuncu_id, ilk11_mi, kaptan_mi)
                    SELECT takim_id, ?, oyuncu_id, ilk11_mi, kaptan_mi
                    FROM KadroSecimi WHERE hafta_id = ?""", sonrakiId, haftaId);
            if (kopya != beklenen || kopya % 15 != 0) {
                throw new IsKuraliHatasi("Kopyalanan kadro satırı sayısı (" + kopya + ") beklenenle (" + beklenen + ") tutmuyor.");
            }
            // 4) sonraki haftanin transfer donemi acilir
            Db.guncelle(c, "UPDATE Hafta SET durum = 'ACIK' WHERE hafta_id = ?", sonrakiId);
            return h.get("hafta_no") + ". hafta kilitlendi: " + takim + " takıma transfer hakkı eklendi, "
                    + kopya / 15 + " kadro " + (Db.i(h.get("hafta_no")) + 1) + ". haftaya kopyalandı.";
        });
    }

    // ================================================================= transaction 8: hafta kapanisi

    /**
     * Puanlar yalnizca o haftanin mac olaylarindan hesaplanir; hafta TAMAMLANDI olur (kural 12).
     * ROLLBACK: sonucu girilmemis ve ertelenmemis mac var.
     */
    public String haftaKapat(int haftaId) {
        return db.islem(Rol.YONETICI, null, c -> {
            // Mac Merkezi islemleri haftanin satirini FOR SHARE ile tutar; kapanis onlar bitene kadar bekler
            Map<String, Object> h = Db.tek(c, "SELECT hafta_no, durum FROM Hafta WHERE hafta_id = ? FOR NO KEY UPDATE", haftaId);
            if (h == null) throw new IsKuraliHatasi("Hafta bulunamadı.");
            if (!"KILITLI".equals(h.get("durum"))) {
                throw new IsKuraliHatasi("Yalnızca transferleri kilitlenmiş hafta kapatılabilir (durum: " + h.get("durum") + ").");
            }
            int bekleyen = Db.i(Db.tek(c, "SELECT COUNT(*) AS n FROM Mac WHERE hafta_id = ? AND durum = 'PLANLANDI'", haftaId).get("n"));
            if (bekleyen > 0) {
                throw new IsKuraliHatasi(bekleyen + " maçın sonucu girilmemiş ve ertelenmemiş; hafta kapatılamaz.");
            }
            int n = Db.guncelle(c, """
                    INSERT INTO TakimHaftaPuani (takim_id, hafta_id, puan)
                    SELECT d.takim_id, d.hafta_id, SUM(d.sayilan_puan) + COALESCE(MAX(t.ceza), 0)
                    FROM v_takim_hafta_detay d
                    LEFT JOIN (SELECT takim_id, SUM(puan_cezasi) AS ceza FROM Transfer
                               WHERE hafta_id = ? GROUP BY takim_id) t ON t.takim_id = d.takim_id
                    WHERE d.hafta_id = ?
                    GROUP BY d.takim_id, d.hafta_id""", haftaId, haftaId);
            Db.guncelle(c, "UPDATE Hafta SET durum = 'TAMAMLANDI' WHERE hafta_id = ?", haftaId);
            return h.get("hafta_no") + ". hafta kapandı: " + n + " takımın puanı hesaplandı.";
        });
    }

    // ================================================================= transaction 9: gece fiyat guncellemesi

    /** Fiyati yazilmis son gun (gece guncellemesi bu gunun gecesini henuz islememistir). */
    public LocalDate sonFiyatGunu() {
        Object t = db.tek(Rol.YONETICI, "SELECT MAX(tarih) AS t FROM OyuncuFiyatGecmisi").get("t");
        return t == null ? null : ((java.sql.Date) t).toLocalDate();
    }

    /**
     * Ara Rapor Bolum 7'deki kume islemi: o gunun net talebi takim sayisinin %1'ini
     * asan oyuncunun fiyati 0,1 artar / azalir (en az 4,0); ertesi gunun fiyati yazilir.
     * Hata olursa hicbir oyuncunun fiyati degismez. Her cagri, bitmis ama islenmemis en eski
     * gunun gecesini isler; bugun bitmeden bugunun gecesi islenmez (transfer o gunun fiyatiyla yapilir, kural 9).
     */
    public String geceFiyatGuncellemesi() {
        return db.islem(Rol.YONETICI, null, c -> {
            // ayni gecenin iki kez islenmemesi icin (zamanlayici ile yonetici ayni anda) islem siraya girer
            Db.tek(c, "SELECT pg_advisory_xact_lock(372, 9)");
            LocalDate gun = ((java.sql.Date) Db.tek(c, "SELECT MAX(tarih) AS t FROM OyuncuFiyatGecmisi").get("t")).toLocalDate();
            if (!gun.isBefore(LocalDate.now())) {
                throw new IsKuraliHatasi("İşlenecek gece yok: fiyatlar " + gun + " gününe kadar yazılmış; bugünün ("
                        + LocalDate.now() + ") gecesi gün bitince (zamanlayıcı her gece 00:05'te) işlenir.");
            }
            Object esik = Db.tek(c, "SELECT COUNT(*) * 0.01 AS e FROM FanteziTakim").get("e");
            int degisen = Db.guncelle(c, """
                    WITH talep AS (
                        SELECT oyuncu_id, SUM(yon) AS net
                        FROM (SELECT giren_oyuncu_id AS oyuncu_id, 1 AS yon FROM Transfer WHERE tarih = ?
                              UNION ALL
                              SELECT cikan_oyuncu_id, -1 FROM Transfer WHERE tarih = ?) t
                        GROUP BY oyuncu_id
                    )
                    UPDATE Oyuncu o
                    SET guncel_fiyat = GREATEST(4.0, o.guncel_fiyat +
                            CASE WHEN t.net > ? THEN 0.1 WHEN t.net < -? THEN -0.1 ELSE 0 END)
                    FROM talep t
                    WHERE t.oyuncu_id = o.oyuncu_id AND (t.net > ? OR t.net < -?)""",
                    java.sql.Date.valueOf(gun), java.sql.Date.valueOf(gun), esik, esik, esik, esik);
            int yazilan = Db.guncelle(c, """
                    INSERT INTO OyuncuFiyatGecmisi (oyuncu_id, tarih, fiyat)
                    SELECT oyuncu_id, ?::date + 1, guncel_fiyat FROM Oyuncu""", java.sql.Date.valueOf(gun));
            return gun + " gecesi: " + degisen + " oyuncunun fiyatı değişti, " + gun.plusDays(1) + " için "
                    + yazilan + " fiyat kaydı yazıldı.";
        });
    }

    /** Kacirilan (bitmis ama islenmemis) butun geceleri sirayla isler; her gece ayri bir transaction'dir. */
    public String bekleyenGeceleriIsle() {
        int n = 0;
        String son = null;
        for (LocalDate g = sonFiyatGunu(); g != null && g.isBefore(LocalDate.now()) && n < 400; g = sonFiyatGunu()) {
            son = geceFiyatGuncellemesi();
            n++;
        }
        return n == 0 ? null : n + " gecenin fiyat güncellemesi yapıldı (her gece ayrı transaction). Son: " + son;
    }

    // ================================================================= diger yonetim islemleri

    /** Demo icin: acik ya da bekleyen haftanin transfer kapanisini degistirir. */
    public void kapanisDegistir(int haftaId, LocalDateTime yeni) {
        db.islem(Rol.YONETICI, null, c -> {
            int n = Db.guncelle(c, """
                    UPDATE Hafta SET transfer_kapanis = ?
                    WHERE hafta_id = ? AND durum IN ('ACIK', 'BEKLIYOR')""", Timestamp.valueOf(yeni), haftaId);
            if (n == 0) throw new IsKuraliHatasi("Yalnızca açık ya da bekleyen haftanın kapanışı değiştirilebilir.");
            return null;
        });
    }

    public List<Map<String, Object>> puanKurallari() {
        return db.liste(Rol.YONETICI, """
                SELECT s.sezon_id, s.ad AS sezon, p.kural,
                       MAX(p.puan) FILTER (WHERE p.mevki = 'KL') AS kl,
                       MAX(p.puan) FILTER (WHERE p.mevki = 'DF') AS df,
                       MAX(p.puan) FILTER (WHERE p.mevki = 'OS') AS os,
                       MAX(p.puan) FILTER (WHERE p.mevki = 'FV') AS fv,
                       EXISTS (SELECT 1 FROM Hafta h WHERE h.sezon_id = s.sezon_id AND h.durum <> 'BEKLIYOR') AS basladi
                FROM PuanKurali p JOIN Sezon s ON s.sezon_id = p.sezon_id
                GROUP BY s.sezon_id, s.ad, p.kural
                ORDER BY s.sezon_id DESC,
                         array_position(ARRAY['OYNAMA_1_59','OYNAMA_60','GOL','ASIST','GOL_YEMEME','UC_KURTARIS',
                                              'PENALTI_KURTARMA','PENALTI_KACIRMA','SARI_KART','KIRMIZI_KART',
                                              'KENDI_KALESINE'], p.kural::text)""");
    }

    /** Yonetici: oyuncu mevkileri; kulupId null ise serbest oyuncular. */
    public List<Map<String, Object>> oyuncuMevkileri(Integer kulupId) {
        return db.liste(Rol.YONETICI, """
                SELECT o.oyuncu_id, o.ad_soyad, o.mevki, k.kisa_ad, o.guncel_fiyat
                FROM Oyuncu o LEFT JOIN Kulup k ON k.kulup_id = o.kulup_id
                WHERE (?::int IS NULL AND o.kulup_id IS NULL) OR o.kulup_id = ?::int
                ORDER BY array_position(ARRAY['KL','DF','OS','FV'], o.mevki::text), o.ad_soyad""", kulupId, kulupId);
    }

    public List<Map<String, Object>> kulupler() {
        return db.liste(Rol.YONETICI, "SELECT kulup_id, ad, kisa_ad FROM Kulup ORDER BY ad");
    }

    /**
     * Kural 12: oyuncu mevkileri sezon icinde degistirilmez (mevki kotasi, puan kurallari ve gecmis
     * puanlar mevkiye baglidir). Editor rolunde Oyuncu.mevki guncellemesi zaten kapalidir.
     */
    public void mevkiDegistir(int oyuncuId, String mevki) {
        db.islem(Rol.YONETICI, null, c -> {
            if (Db.tek(c, """
                    SELECT 1 FROM Hafta WHERE durum <> 'BEKLIYOR'
                      AND sezon_id = (SELECT sezon_id FROM Sezon ORDER BY baslangic_tarihi DESC LIMIT 1) LIMIT 1""") != null) {
                throw new IsKuraliHatasi("Sezon başladı; oyuncu mevkileri sezon içinde değiştirilmez (kural 12).");
            }
            int n = Db.guncelle(c, "UPDATE Oyuncu SET mevki = ? WHERE oyuncu_id = ?", mevki, oyuncuId);
            if (n != 1) throw new IsKuraliHatasi("Oyuncu bulunamadı.");
            return null;
        });
    }

    /** Kural 12: puan kurallari sezon icinde degistirilmez. */
    public void puanKuraliDegistir(int sezonId, String mevki, String kural, int puan) {
        db.islem(Rol.YONETICI, null, c -> {
            if (Db.tek(c, "SELECT 1 FROM Hafta WHERE sezon_id = ? AND durum <> 'BEKLIYOR' LIMIT 1", sezonId) != null) {
                throw new IsKuraliHatasi("Sezon başladı; puan kuralları yalnızca sezon başlamadan değiştirilebilir (kural 12).");
            }
            int n = Db.guncelle(c, "UPDATE PuanKurali SET puan = ? WHERE sezon_id = ? AND mevki = ? AND kural = ?",
                    puan, sezonId, mevki, kural);
            if (n != 1) throw new IsKuraliHatasi("Kural bulunamadı.");
            return null;
        });
    }

    public List<Map<String, Object>> kullanicilar(String arama) {
        return db.liste(Rol.YONETICI, """
                SELECT k.kullanici_id, k.kullanici_adi, k.e_posta, k.hesap_turu, k.kayit_tarihi, ft.takim_adi
                FROM Kullanici k LEFT JOIN FanteziTakim ft ON ft.kullanici_id = k.kullanici_id
                WHERE ? = '' OR k.kullanici_adi ILIKE '%' || ? || '%'
                ORDER BY (k.hesap_turu = 'KULLANICI'), k.kullanici_id
                LIMIT 50""", arama == null ? "" : arama, arama == null ? "" : arama);
    }

    public void hesapTuruDegistir(int kullaniciId, String hesapTuru) {
        db.islem(Rol.YONETICI, null, c -> Db.guncelle(c,
                "UPDATE Kullanici SET hesap_turu = ? WHERE kullanici_id = ?", hesapTuru, kullaniciId));
    }
}
