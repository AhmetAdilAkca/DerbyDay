package servis;

import db.Db;
import db.IsKuraliHatasi;
import db.Rol;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Liglerim menusu: ozel lig kurma (transaction 4), davet koduyla katilma, ligden
 * ayrilma, H2H fikstur olusturma (transaction 5) ve siralamalar. Kurallar: 10, 11, 13.
 */
public class LigServisi {

    private static final String KOD_HARFLERI = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RASTGELE = new SecureRandom();

    private final Db db;

    public LigServisi(Db db) {
        this.db = db;
    }

    // ================================================================= okuma

    /** Takimin uye oldugu ligler ve her birindeki sirasi. */
    public List<Map<String, Object>> liglerim(int takimId) {
        return db.liste(Rol.KULLANICI, """
                SELECT l.lig_id, l.ad, l.lig_turu, ol.lig_formati, ol.davet_kodu,
                       (ol.kurucu_takim_id = ?) AS kurucu_mu,
                       (SELECT COUNT(*) FROM LigUyeligi u WHERE u.lig_id = l.lig_id) AS takim_sayisi,
                       CASE WHEN ol.lig_formati = 'H2H'
                            THEN (SELECT h.sira FROM v_h2h_puan_durumu h WHERE h.lig_id = l.lig_id AND h.takim_id = ?)
                            ELSE (SELECT s.sira FROM v_klasik_siralama s WHERE s.lig_id = l.lig_id AND s.takim_id = ?)
                       END AS sira
                FROM LigUyeligi lu
                JOIN Lig l ON l.lig_id = lu.lig_id
                LEFT JOIN OzelLig ol ON ol.lig_id = l.lig_id
                WHERE lu.takim_id = ?
                ORDER BY l.lig_turu, l.lig_id""", takimId, takimId, takimId, takimId);
    }

    public boolean uyeMi(int ligId, int takimId) {
        return db.tek(Rol.KULLANICI, "SELECT 1 FROM LigUyeligi WHERE lig_id = ? AND takim_id = ?", ligId, takimId) != null;
    }

    public Map<String, Object> lig(int ligId) {
        return db.tek(Rol.KULLANICI, """
                SELECT l.lig_id, l.ad, l.lig_turu, ol.lig_formati, ol.davet_kodu, ol.kurucu_takim_id,
                       EXISTS (SELECT 1 FROM LigMaci m WHERE m.lig_id = l.lig_id) AS fikstur_var
                FROM Lig l LEFT JOIN OzelLig ol ON ol.lig_id = l.lig_id
                WHERE l.lig_id = ?""", ligId);
    }

    /** Klasik siralama: buyuk liglerde ilk 50 ve kullanicinin kendi satiri. */
    public List<Map<String, Object>> klasikSiralama(int ligId, int takimId) {
        return db.liste(Rol.KULLANICI, """
                SELECT sira, takim_id, takim_adi, kullanici_adi, toplam_puan
                FROM v_klasik_siralama
                WHERE lig_id = ? AND (sira <= 50 OR takim_id = ?)
                ORDER BY sira, takim_adi""", ligId, takimId);
    }

    public List<Map<String, Object>> h2hPuanDurumu(int ligId) {
        return db.liste(Rol.KULLANICI, """
                SELECT sira, takim_id, takim_adi, oynanan, galibiyet, beraberlik, maglubiyet,
                       fantezi_puani, puan
                FROM v_h2h_puan_durumu WHERE lig_id = ? ORDER BY sira""", ligId);
    }

    /** H2H fiksturu ve tamamlanan haftalarin sonuclari. */
    public List<Map<String, Object>> h2hFikstur(int ligId) {
        return db.liste(Rol.KULLANICI, """
                SELECT h.hafta_no, h.durum, ev.takim_adi AS ev, pe.puan AS ev_puan,
                       pd.puan AS dep_puan, dep.takim_adi AS deplasman
                FROM LigMaci m
                JOIN Hafta h ON h.hafta_id = m.hafta_id
                JOIN FanteziTakim ev  ON ev.takim_id = m.ev_takim_id
                JOIN FanteziTakim dep ON dep.takim_id = m.dep_takim_id
                LEFT JOIN TakimHaftaPuani pe ON pe.takim_id = m.ev_takim_id  AND pe.hafta_id = m.hafta_id
                LEFT JOIN TakimHaftaPuani pd ON pd.takim_id = m.dep_takim_id AND pd.hafta_id = m.hafta_id
                WHERE m.lig_id = ?
                ORDER BY h.hafta_no DESC, ev.takim_adi""", ligId);
    }

    // ================================================================= transaction 4: ozel lig kurma

    /** Lig + OzelLig + LigUyeligi. ROLLBACK: davet kodu cakisiyor, takimin o sezonda kaydi yok. */
    public String ozelLigKur(int kullaniciId, String ad, String format) {
        if (ad == null || ad.isBlank() || ad.length() > 60) throw new IsKuraliHatasi("Lig adı 1-60 karakter olmalı.");
        if (!"KLASIK".equals(format) && !"H2H".equals(format)) throw new IsKuraliHatasi("Lig biçimi KLASIK ya da H2H olmalı.");
        String kod = davetKodu();
        db.islem(Rol.KULLANICI, kullaniciId, c -> {
            Map<String, Object> t = Db.tek(c, """
                    SELECT takim_id, sezon_id FROM FanteziTakim
                    WHERE kullanici_id = ? AND sezon_id = (SELECT sezon_id FROM Sezon ORDER BY baslangic_tarihi DESC LIMIT 1)""",
                    kullaniciId);
            if (t == null) throw new IsKuraliHatasi("Lig kurmak için önce bu sezon takım kurmalısınız.");
            int ligId = Db.i(Db.tek(c, """
                    INSERT INTO Lig (ad, sezon_id, lig_turu) VALUES (?, ?, 'OZEL') RETURNING lig_id""",
                    ad.trim(), t.get("sezon_id")).get("lig_id"));
            Db.guncelle(c, "INSERT INTO OzelLig (lig_id, davet_kodu, lig_formati, kurucu_takim_id) VALUES (?, ?, ?, ?)",
                    ligId, kod, format, t.get("takim_id"));
            Db.guncelle(c, "INSERT INTO LigUyeligi (lig_id, takim_id) VALUES (?, ?)", ligId, t.get("takim_id"));
            return null;
        });
        return kod;
    }

    private static String davetKodu() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 8; i++) sb.append(KOD_HARFLERI.charAt(RASTGELE.nextInt(KOD_HARFLERI.length())));
        return sb.toString();
    }

    // ================================================================= katilma / ayrilma

    /** Kural 11: fikstur olusturulmus H2H ligine katilinamaz; kural 13: ayni sezon. */
    public String ligeKatil(int kullaniciId, String davetKodu) {
        return db.islem(Rol.KULLANICI, kullaniciId, c -> {
            Map<String, Object> lig = Db.tek(c, """
                    SELECT l.lig_id, l.ad, l.sezon_id,
                           EXISTS (SELECT 1 FROM LigMaci m WHERE m.lig_id = l.lig_id) AS fikstur_var
                    FROM OzelLig ol JOIN Lig l ON l.lig_id = ol.lig_id
                    WHERE ol.davet_kodu = ?""", davetKodu == null ? "" : davetKodu.trim().toUpperCase());
            if (lig == null) throw new IsKuraliHatasi("Bu davet koduyla bir lig bulunamadı.");
            ligKilidi(c, Db.i(lig.get("lig_id")));
            // fikstur kilidi beklenmis olabilir: durum kilitten sonra yeniden okunur
            lig.put("fikstur_var", Db.tek(c, "SELECT 1 FROM LigMaci WHERE lig_id = ? LIMIT 1", lig.get("lig_id")) != null);
            if ((Boolean) lig.get("fikstur_var")) {
                throw new IsKuraliHatasi("Fikstürü oluşturulmuş H2H ligine katılınamaz (kural 11).");
            }
            Map<String, Object> t = Db.tek(c, "SELECT takim_id FROM FanteziTakim WHERE kullanici_id = ? AND sezon_id = ?",
                    kullaniciId, lig.get("sezon_id"));
            if (t == null) throw new IsKuraliHatasi("Ligin sezonunda takımınız yok (kural 13).");
            Db.guncelle(c, "INSERT INTO LigUyeligi (lig_id, takim_id) VALUES (?, ?)", lig.get("lig_id"), t.get("takim_id"));
            return (String) lig.get("ad");
        });
    }

    /**
     * Ozel ligden ayrilma. Fikstur varsa LigMaci'nin ertelenmis (DEFERRABLE) yabanci anahtari
     * COMMIT aninda hata verir ve islem ROLLBACK ile geri alinir (kural 11).
     */
    public void ligdenAyril(int kullaniciId, int ligId) {
        db.islem(Rol.KULLANICI, kullaniciId, c -> {
            Map<String, Object> lig = Db.tek(c, "SELECT lig_turu FROM Lig WHERE lig_id = ?", ligId);
            if (lig == null || !"OZEL".equals(lig.get("lig_turu"))) {
                throw new IsKuraliHatasi("Yalnızca özel liglerden ayrılabilirsiniz; genel ve kulüp liglerine üyelik otomatiktir.");
            }
            ligKilidi(c, ligId);
            int n = Db.guncelle(c, """
                    DELETE FROM LigUyeligi
                    WHERE lig_id = ? AND takim_id IN (SELECT takim_id FROM FanteziTakim WHERE kullanici_id = ?)""",
                    ligId, kullaniciId);
            if (n == 0) throw new IsKuraliHatasi("Bu ligin üyesi değilsiniz.");
            return null;                                   // ertelenmis FK denetimi commit'te
        });
    }

    // ================================================================= transaction 5: H2H fikstur

    /**
     * Acik haftadan sezon sonuna kadar her hafta tek mac (kural 11), cift devreli daire yontemi.
     * ROLLBACK: lig H2H degil, takim sayisi tek, fikstur zaten var, kurucu degil.
     */
    public int h2hFiksturOlustur(int kullaniciId, int ligId) {
        return db.islem(Rol.KULLANICI, kullaniciId, c -> {
            ligKilidi(c, ligId);                         // ayni anda katilan / ayrilan takim fiksturu bozmasin
            Map<String, Object> lig = Db.tek(c, """
                    SELECT ol.lig_formati, ol.kurucu_takim_id, l.sezon_id
                    FROM OzelLig ol JOIN Lig l ON l.lig_id = ol.lig_id WHERE ol.lig_id = ?""", ligId);
            if (lig == null) throw new IsKuraliHatasi("Lig bulunamadı.");
            if (!"H2H".equals(lig.get("lig_formati"))) throw new IsKuraliHatasi("Fikstür yalnızca H2H liglerinde oluşturulur.");
            Map<String, Object> benim = Db.tek(c, "SELECT takim_id FROM FanteziTakim WHERE kullanici_id = ? AND sezon_id = ?",
                    kullaniciId, lig.get("sezon_id"));
            if (benim == null || !benim.get("takim_id").equals(lig.get("kurucu_takim_id"))) {
                throw new IsKuraliHatasi("Fikstürü yalnızca ligin kurucusu oluşturabilir.");
            }
            if (Db.tek(c, "SELECT 1 FROM LigMaci WHERE lig_id = ? LIMIT 1", ligId) != null) {
                throw new IsKuraliHatasi("Bu ligin fikstürü zaten oluşturulmuş.");
            }
            List<Integer> takimlar = new ArrayList<>();
            for (Map<String, Object> r : Db.liste(c, "SELECT takim_id FROM LigUyeligi WHERE lig_id = ? ORDER BY takim_id", ligId)) {
                takimlar.add(Db.i(r.get("takim_id")));
            }
            if (takimlar.size() < 2 || takimlar.size() % 2 == 1) {
                throw new IsKuraliHatasi("H2H liginde takım sayısı çift olmalı; şu an " + takimlar.size() + " (kural 11).");
            }
            List<Map<String, Object>> haftalar = Db.liste(c, """
                    SELECT hafta_id FROM Hafta
                    WHERE sezon_id = ? AND durum IN ('ACIK', 'BEKLIYOR') ORDER BY hafta_no""", lig.get("sezon_id"));
            if (haftalar.isEmpty()) throw new IsKuraliHatasi("Sezonda fikstür kurulacak hafta kalmadı.");

            List<List<int[]>> turlar = daireYontemi(takimlar);
            List<Object[]> satirlar = new ArrayList<>();
            for (int w = 0; w < haftalar.size(); w++) {
                boolean ters = (w / turlar.size()) % 2 == 1;           // ikinci devrede ev/deplasman degisir
                for (int[] e : turlar.get(w % turlar.size())) {
                    satirlar.add(new Object[]{ligId, haftalar.get(w).get("hafta_id"),
                            ters ? e[1] : e[0], ters ? e[0] : e[1]});
                }
            }
            return Db.toplu(c, "INSERT INTO LigMaci (lig_id, hafta_id, ev_takim_id, dep_takim_id) VALUES (?, ?, ?, ?)",
                    satirlar);
        });
    }

    /**
     * Bir ligin uyelik degisiklikleri (katilma, ayrilma) ile H2H fikstur olusturma ayni anda calisamaz
     * (kural 11). dd_kullanici'nin OzelLig'de UPDATE yetkisi olmadigi icin satir kilidi (FOR UPDATE)
     * yerine transaction'a bagli danisma kilidi (advisory lock) kullanilir; COMMIT/ROLLBACK'te birakilir.
     */
    private static void ligKilidi(java.sql.Connection c, int ligId) throws java.sql.SQLException {
        Db.tek(c, "SELECT pg_advisory_xact_lock(373, ?)", ligId);
    }

    /** n takim icin n-1 tur; her turda her takim tam bir mac yapar. */
    static List<List<int[]>> daireYontemi(List<Integer> takimlar) {
        List<Integer> t = new ArrayList<>(takimlar);
        int n = t.size();
        List<List<int[]>> turlar = new ArrayList<>();
        for (int r = 0; r < n - 1; r++) {
            List<int[]> tur = new ArrayList<>();
            for (int i = 0; i < n / 2; i++) {
                int a = t.get(i), b = t.get(n - 1 - i);
                tur.add(r % 2 == 0 ? new int[]{a, b} : new int[]{b, a});
            }
            turlar.add(tur);
            t.add(1, t.remove(n - 1));                                  // ilk takim sabit, digerleri doner
        }
        return turlar;
    }
}
