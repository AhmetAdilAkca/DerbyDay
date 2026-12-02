package servis;

import db.Db;
import db.IsKuraliHatasi;
import db.Rol;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;

/**
 * Takimim menusu: kadro olusturma (transaction 1) ile ilk 11 ve kaptan secimi
 * (transaction 2). Kurallar: 2, 3, 4, 5, 6, 7, 10, 13.
 */
public class KadroServisi {

    static final Map<String, Integer> KOTA = Map.of("KL", 2, "DF", 5, "OS", 5, "FV", 3);   // kural 2
    static final BigDecimal BUTCE = new BigDecimal("100.0");                               // kural 4

    private final Db db;

    public KadroServisi(Db db) {
        this.db = db;
    }

    // ================================================================= okuma

    /** Kullanicinin guncel sezondaki takimi; yoksa null. */
    public Map<String, Object> takimim(int kullaniciId) {
        return db.tek(Rol.KULLANICI, """
                SELECT ft.takim_id, ft.takim_adi, ft.bakiye, ft.transfer_hakki,
                       (SELECT COALESCE(SUM(puan), 0) FROM TakimHaftaPuani t WHERE t.takim_id = ft.takim_id) AS toplam_puan
                FROM FanteziTakim ft
                WHERE ft.kullanici_id = ?
                  AND ft.sezon_id = (SELECT sezon_id FROM Sezon ORDER BY baslangic_tarihi DESC LIMIT 1)""",
                kullaniciId);
    }

    public Map<String, Object> acikHafta() {
        return db.islem(Rol.KULLANICI, null, Ortak::acikHafta);
    }

    /** Takimin bir haftadaki 15 kisilik kadrosu, oyuncularin sezon puaniyla. */
    public List<Map<String, Object>> kadro(int takimId, int haftaId) {
        return db.liste(Rol.KULLANICI, """
                SELECT ks.oyuncu_id, o.ad_soyad, o.mevki, COALESCE(k.kisa_ad, 'serbest') AS kisa_ad, o.guncel_fiyat,
                       ks.ilk11_mi, ks.kaptan_mi, COALESCE(s.toplam, 0) AS sezon_puani
                FROM KadroSecimi ks
                JOIN Oyuncu o ON o.oyuncu_id = ks.oyuncu_id
                LEFT JOIN Kulup k ON k.kulup_id = o.kulup_id
                LEFT JOIN (SELECT p.oyuncu_id, SUM(p.puan) AS toplam FROM v_oyuncu_hafta_puani p
                           JOIN Hafta h ON h.hafta_id = p.hafta_id AND h.durum = 'TAMAMLANDI'
                           GROUP BY p.oyuncu_id) s ON s.oyuncu_id = ks.oyuncu_id
                WHERE ks.takim_id = ? AND ks.hafta_id = ?
                ORDER BY array_position(ARRAY['KL','DF','OS','FV'], o.mevki::text), ks.ilk11_mi DESC,
                         o.guncel_fiyat DESC""", takimId, haftaId);
    }

    /** Transfer pazarindaki kulup filtresi icin. */
    public List<Map<String, Object>> kulupler() {
        return db.liste(Rol.KULLANICI, "SELECT kulup_id, ad, kisa_ad FROM Kulup ORDER BY ad");
    }

    /** Transfer pazari ve kadro kurma ekrani icin oyuncu listesi (form = son 5 hafta ortalamasi). */
    public List<Map<String, Object>> oyuncular(String mevki, Integer kulupId, BigDecimal maxFiyat, String siralama) {
        String sira = switch (siralama == null ? "" : siralama) {
            case "fiyat" -> "o.guncel_fiyat DESC";
            case "form" -> "form DESC";
            case "ucuz" -> "o.guncel_fiyat ASC";
            default -> "toplam_puan DESC";
        };
        return db.liste(Rol.KULLANICI, """
                SELECT o.oyuncu_id, o.ad_soyad, o.mevki, k.kulup_id, k.kisa_ad, o.guncel_fiyat,
                       COALESCE(s.toplam, 0) AS toplam_puan, ROUND(COALESCE(s.form, 0), 1) AS form
                FROM Oyuncu o
                JOIN Kulup k ON k.kulup_id = o.kulup_id
                LEFT JOIN (SELECT p.oyuncu_id, SUM(p.puan) AS toplam,
                                  SUM(p.puan) FILTER (WHERE h.hafta_no > son.n - 5) / 5.0 AS form
                           FROM v_oyuncu_hafta_puani p
                           JOIN Hafta h ON h.hafta_id = p.hafta_id AND h.durum = 'TAMAMLANDI'
                           CROSS JOIN (SELECT COALESCE(MAX(hafta_no), 0) AS n FROM Hafta
                                       WHERE durum = 'TAMAMLANDI') son
                           GROUP BY p.oyuncu_id) s ON s.oyuncu_id = o.oyuncu_id
                WHERE (?::char(2) IS NULL OR o.mevki = ?::char(2))
                  AND (?::int IS NULL OR o.kulup_id = ?::int)
                  AND (?::numeric IS NULL OR o.guncel_fiyat <= ?::numeric)
                """ + "ORDER BY " + sira + ", o.oyuncu_id",
                mevki, mevki, kulupId, kulupId, maxFiyat, maxFiyat);
    }

    // ================================================================= transaction 1: kadro olusturma

    /**
     * FanteziTakim + KadroSecimi (15 satir) + LigUyeligi (genel lig ve kulup ligi).
     * ROLLBACK nedenleri: butce asimi, mevki kotasi, kulup siniri, ayni sezonda ikinci takim.
     */
    public int kadroOlustur(int kullaniciId, String takimAdi, List<Integer> oyuncuIdleri) {
        if (takimAdi == null || takimAdi.isBlank() || takimAdi.length() > 40) {
            throw new IsKuraliHatasi("Takım adı 1-40 karakter olmalı.");
        }
        Set<Integer> secilen = new LinkedHashSet<>(oyuncuIdleri);
        if (secilen.size() != 15) {
            throw new IsKuraliHatasi("Kadro 15 farklı oyuncudan oluşmalı; seçilen: " + secilen.size() + " (kural 2).");
        }
        return db.islem(Rol.KULLANICI, kullaniciId, c -> {
            // Transfer kilidiyle ayni anda calisirsa yeni takimin kadrosu sonraki haftaya kopyalanmadan kalmasin:
            // kilit bu anahtarla ozel (exclusive), kadro olusturma paylasimli kilit alir; biri digerini bekler.
            Db.tek(c, "SELECT pg_advisory_xact_lock_shared(372, 7)");
            Map<String, Object> hafta = Ortak.acikHaftaZorunlu(c);
            int sezonId = Db.i(hafta.get("sezon_id"));
            int haftaId = Db.i(hafta.get("hafta_id"));

            List<Map<String, Object>> oyuncular = Db.liste(c, """
                    SELECT oyuncu_id, mevki, kulup_id, guncel_fiyat FROM Oyuncu
                    WHERE oyuncu_id = ANY(?)
                    ORDER BY guncel_fiyat DESC""", Db.intDizi(c, secilen));
            if (oyuncular.size() != 15) throw new IsKuraliHatasi("Seçilen oyunculardan bazıları bulunamadı.");
            kadroKurallari(oyuncular);
            BigDecimal toplam = oyuncular.stream().map(o -> Db.d(o.get("guncel_fiyat")))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            if (toplam.compareTo(BUTCE) > 0) {
                throw new IsKuraliHatasi("Kadro değeri " + toplam + " birim; bütçe 100,0 (kural 4).");
            }

            int takimId = Db.i(Db.tek(c, """
                    INSERT INTO FanteziTakim (kullanici_id, sezon_id, takim_adi, bakiye, transfer_hakki)
                    VALUES (?, ?, ?, ?, 0) RETURNING takim_id""",
                    kullaniciId, sezonId, takimAdi.trim(), BUTCE.subtract(toplam)).get("takim_id"));

            // Varsayilan ilk 11: 1-4-4-2, en pahali oyuncular; kaptan en pahali saha oyuncusu
            Map<String, Integer> ilk11Kota = Map.of("KL", 1, "DF", 4, "OS", 4, "FV", 2);
            Map<String, Integer> sayac = new HashMap<>();
            Integer kaptan = null;
            List<Object[]> satirlar = new ArrayList<>();
            for (Map<String, Object> o : oyuncular) {                       // fiyata gore azalan
                String m = (String) o.get("mevki");
                int n = sayac.merge(m, 1, Integer::sum);
                boolean ilk11 = n <= ilk11Kota.get(m);
                int id = Db.i(o.get("oyuncu_id"));
                boolean kap = ilk11 && kaptan == null && !"KL".equals(m);
                if (kap) kaptan = id;
                satirlar.add(new Object[]{takimId, haftaId, id, ilk11, kap});
            }
            Db.toplu(c, "INSERT INTO KadroSecimi (takim_id, hafta_id, oyuncu_id, ilk11_mi, kaptan_mi) VALUES (?, ?, ?, ?, ?)",
                    satirlar);

            // Kural 10: genel lige ve taraftari olunan kulubun ligine otomatik katilim
            Db.guncelle(c, """
                    INSERT INTO LigUyeligi (lig_id, takim_id)
                    SELECT l.lig_id, ? FROM Lig l JOIN GenelLig g ON g.lig_id = l.lig_id
                    WHERE l.sezon_id = ?
                      AND (g.kulup_id IS NULL
                           OR g.kulup_id = (SELECT favori_kulup_id FROM Kullanici WHERE kullanici_id = ?))""",
                    takimId, sezonId, kullaniciId);
            return takimId;
        });
    }

    /** Kural 2 ve 3: mevki kotasi, kulup basina en fazla 3 oyuncu. */
    static void kadroKurallari(List<Map<String, Object>> oyuncular) {
        Map<String, Integer> mevki = new HashMap<>();
        Map<Object, Integer> kulup = new HashMap<>();
        for (Map<String, Object> o : oyuncular) {
            mevki.merge((String) o.get("mevki"), 1, Integer::sum);
            kulup.merge(o.get("kulup_id"), 1, Integer::sum);
        }
        for (var k : KOTA.entrySet()) {
            if (!k.getValue().equals(mevki.getOrDefault(k.getKey(), 0))) {
                throw new IsKuraliHatasi("Kadro 2 KL, 5 DF, 5 OS, 3 FV olmalı; " + k.getKey() + " sayısı "
                        + mevki.getOrDefault(k.getKey(), 0) + " (kural 2).");
            }
        }
        if (kulup.values().stream().anyMatch(n -> n > 3)) {
            throw new IsKuraliHatasi("Bir kulüpten en fazla 3 oyuncu alınabilir (kural 3).");
        }
    }

    // ================================================================= transaction 2: ilk 11 ve kaptan

    /**
     * KadroSecimi (15 satir) guncellenir.
     * ROLLBACK nedenleri: dizilis kurala uymuyor, kaptan ilk 11'de degil, transfer kapanisi gecmis.
     */
    public void ilk11Kaydet(int kullaniciId, Integer beklenenHaftaId, Collection<Integer> ilk11, int kaptanId) {
        Set<Integer> secilen = new HashSet<>(ilk11);
        db.islem(Rol.KULLANICI, kullaniciId, c -> {
            int takimId = takimiKilitle(c, kullaniciId);           // once takim satiri kilitlenir
            Map<String, Object> hafta = Ortak.acikHaftaZorunlu(c);  // durum kilitten sonra okunur
            Ortak.ayniHafta(hafta, beklenenHaftaId);               // form kilitten once acildiysa geri al
            int haftaId = Db.i(hafta.get("hafta_id"));

            List<Map<String, Object>> kadro = Db.liste(c, """
                    SELECT ks.oyuncu_id, o.mevki FROM KadroSecimi ks
                    JOIN Oyuncu o ON o.oyuncu_id = ks.oyuncu_id
                    WHERE ks.takim_id = ? AND ks.hafta_id = ?""", takimId, haftaId);
            Map<String, Integer> dizilis = new HashMap<>();
            int bulunan = 0;
            for (Map<String, Object> o : kadro) {
                if (secilen.contains(Db.i(o.get("oyuncu_id")))) {
                    bulunan++;
                    dizilis.merge((String) o.get("mevki"), 1, Integer::sum);
                }
            }
            if (secilen.size() != 11 || bulunan != 11) {
                throw new IsKuraliHatasi("İlk 11 kadronuzdan tam 11 oyuncu olmalı (kural 5).");
            }
            dizilisKontrol(dizilis);
            if (!secilen.contains(kaptanId)) {
                throw new IsKuraliHatasi("Kaptan ilk 11'den seçilmeli (kural 6).");
            }
            // Iki adim: tek kaptan indeksi her satirda denetlendigi icin once tum kaptanliklar kaldirilir
            int n = Db.guncelle(c, """
                    UPDATE KadroSecimi SET ilk11_mi = (oyuncu_id = ANY(?)), kaptan_mi = FALSE
                    WHERE takim_id = ? AND hafta_id = ?""", Db.intDizi(c, secilen), takimId, haftaId);
            if (n != 15) throw new IsKuraliHatasi("Kadro 15 oyuncu değil; işlem geri alındı.");
            Db.guncelle(c, "UPDATE KadroSecimi SET kaptan_mi = TRUE WHERE takim_id = ? AND hafta_id = ? AND oyuncu_id = ?",
                    takimId, haftaId, kaptanId);
            return null;
        });
    }

    /** Kural 5: 1 KL, en az 3 DF, en az 2 OS, en az 1 FV. */
    static void dizilisKontrol(Map<String, Integer> d) {
        int kl = d.getOrDefault("KL", 0), df = d.getOrDefault("DF", 0),
                os = d.getOrDefault("OS", 0), fv = d.getOrDefault("FV", 0);
        if (kl != 1 || df < 3 || os < 2 || fv < 1) {
            throw new IsKuraliHatasi("Geçersiz diziliş " + kl + "-" + df + "-" + os + "-" + fv
                    + ": 1 kaleci, en az 3 defans, 2 orta saha, 1 forvet gerekli (kural 5).");
        }
    }

    /** Kullanicinin takim satirini FOR UPDATE ile kilitler; takim_id dondurur. */
    static int takimiKilitle(Connection c, int kullaniciId) throws SQLException {
        Map<String, Object> t = Db.tek(c, """
                SELECT takim_id FROM FanteziTakim
                WHERE kullanici_id = ? AND sezon_id = (SELECT sezon_id FROM Sezon ORDER BY baslangic_tarihi DESC LIMIT 1)
                FOR UPDATE""", kullaniciId);
        if (t == null) throw new IsKuraliHatasi("Bu sezon için takımınız yok; önce kadro kurun.");
        return Db.i(t.get("takim_id"));
    }
}
