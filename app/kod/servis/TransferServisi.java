package servis;

import db.Db;
import db.IsKuraliHatasi;
import db.Rol;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Transfer Pazari: transfer (transaction 3), transfer gecmisi, oyuncu detayi.
 * Kurallar: 3, 4, 7, 8, 9 (o gunun fiyati), 13.
 */
public class TransferServisi {

    private final Db db;

    public TransferServisi(Db db) {
        this.db = db;
    }

    /**
     * Ara Rapor Bolum 7'deki transfer akisi:
     * takim satiri kilitlenir -> hafta durumu okunur -> kadro guncellenir ->
     * Transfer yazilir -> bakiye ve transfer hakki guncellenir.
     * ROLLBACK nedenleri: transfer kapanmis, cikan oyuncu kadroda yok, farkli mevki,
     * yetersiz bakiye, kulup siniri, o gunun fiyati yazilmamis.
     *
     * @param haftaId kullanicinin transfer ekraninda gordugu hafta; bu arada transfer kilidi
     *                yapildiysa islem sonraki haftaya yazilmaz, geri alinir (null: denetlenmez)
     * @return puan cezasi (0 ya da -4)
     */
    public int transferYap(int kullaniciId, Integer haftaId, int cikanId, int girenId) {
        return db.islem(Rol.KULLANICI, kullaniciId, c -> {
            // 1) once takim satiri kilitlenir (FOR UPDATE)
            Map<String, Object> takim = Db.tek(c, """
                    SELECT takim_id, bakiye, transfer_hakki FROM FanteziTakim
                    WHERE kullanici_id = ? AND sezon_id = (SELECT sezon_id FROM Sezon ORDER BY baslangic_tarihi DESC LIMIT 1)
                    FOR UPDATE""", kullaniciId);
            if (takim == null) throw new IsKuraliHatasi("Bu sezon için takımınız yok.");
            int takimId = Db.i(takim.get("takim_id"));
            int hak = Db.i(takim.get("transfer_hakki"));

            // 2) haftanin durumu kilitten sonra okunur: 'ACIK' degilse ya da kapanis gectiyse ROLLBACK
            Map<String, Object> hafta = Ortak.acikHaftaZorunlu(c);
            Ortak.ayniHafta(hafta, haftaId);

            Map<String, Object> cikan = Db.tek(c, "SELECT mevki, kulup_id, guncel_fiyat, ad_soyad FROM Oyuncu WHERE oyuncu_id = ?", cikanId);
            Map<String, Object> giren = Db.tek(c, "SELECT mevki, kulup_id, guncel_fiyat, ad_soyad FROM Oyuncu WHERE oyuncu_id = ?", girenId);
            if (cikan == null || giren == null) throw new IsKuraliHatasi("Oyuncu bulunamadı.");
            if (!cikan.get("mevki").equals(giren.get("mevki"))) {
                throw new IsKuraliHatasi("Transfer yalnızca aynı mevkideki oyuncular arasında yapılır (kural 7).");
            }

            int acikHaftaId = Db.i(hafta.get("hafta_id"));

            // 3) kadro satiri guncellenir; ilk 11 ve kaptanlik korunur
            int n = Db.guncelle(c, """
                    UPDATE KadroSecimi SET oyuncu_id = ?
                    WHERE takim_id = ? AND hafta_id = ? AND oyuncu_id = ?""", girenId, takimId, acikHaftaId, cikanId);
            if (n != 1) throw new IsKuraliHatasi(cikan.get("ad_soyad") + " kadronuzda değil.");

            // 4) kulup siniri yeni kadroda denetlenir
            Map<String, Object> asim = Db.tek(c, """
                    SELECT k.ad FROM KadroSecimi ks
                    JOIN Oyuncu o ON o.oyuncu_id = ks.oyuncu_id
                    JOIN Kulup  k ON k.kulup_id = o.kulup_id
                    WHERE ks.takim_id = ? AND ks.hafta_id = ?
                    GROUP BY k.kulup_id, k.ad HAVING COUNT(*) > 3""", takimId, acikHaftaId);
            if (asim != null) {
                throw new IsKuraliHatasi(asim.get("ad") + " kulübünden 3'ten fazla oyuncu olamaz (kural 3).");
            }

            // 5) ucretsiz hak yoksa -4 puan (kural 8)
            int ceza = hak > 0 ? 0 : -4;
            Db.guncelle(c, """
                    INSERT INTO Transfer (takim_id, hafta_id, cikan_oyuncu_id, giren_oyuncu_id, tarih, puan_cezasi)
                    VALUES (?, ?, ?, ?, CURRENT_DATE, ?)""", takimId, acikHaftaId, cikanId, girenId, ceza);

            // 6) bakiye o gunun fiyatlariyla (kural 9): Transfer fiyat tutmaz, fiyat (oyuncu_id, tarih)
            //    anahtariyla OyuncuFiyatGecmisi'nden bulunur. Negatife duserse CHECK hatasi -> ROLLBACK (kural 4)
            //    Fiyat gecmisi hic olmayan (editorun yeni ekledigi) oyuncunun o gunku fiyati baslangic fiyatidir;
            //    gecmisi ilk gece guncellemesiyle baslar.
            Map<String, Object> fiyat = Db.tek(c, """
                    SELECT MAX(g.fiyat) FILTER (WHERE o.oyuncu_id = ?) AS cikan, MAX(g.fiyat) FILTER (WHERE o.oyuncu_id = ?) AS giren
                    FROM Oyuncu o
                    CROSS JOIN LATERAL (
                        SELECT COALESCE((SELECT f.fiyat FROM OyuncuFiyatGecmisi f
                                         WHERE f.oyuncu_id = o.oyuncu_id AND f.tarih = CURRENT_DATE),
                                        CASE WHEN NOT EXISTS (SELECT 1 FROM OyuncuFiyatGecmisi f WHERE f.oyuncu_id = o.oyuncu_id)
                                             THEN o.guncel_fiyat END) AS fiyat) g
                    WHERE o.oyuncu_id IN (?, ?)""",
                    cikanId, girenId, cikanId, girenId);
            if (fiyat.get("cikan") == null || fiyat.get("giren") == null) {
                throw new IsKuraliHatasi("Bugünün oyuncu fiyatları henüz yazılmamış (gece fiyat güncellemesi bekleniyor); "
                        + "transfer o günün fiyatıyla yapılır (kural 9).");
            }
            BigDecimal fark = Db.d(fiyat.get("cikan")).subtract(Db.d(fiyat.get("giren")));
            Db.guncelle(c, """
                    UPDATE FanteziTakim
                    SET bakiye = bakiye + ?, transfer_hakki = GREATEST(transfer_hakki - 1, 0)
                    WHERE takim_id = ?""", fark, takimId);
            return ceza;
        });
    }

    public List<Map<String, Object>> transferGecmisi(int takimId) {
        return db.liste(Rol.KULLANICI, """
                SELECT h.hafta_no, t.tarih, c.ad_soyad AS cikan, g.ad_soyad AS giren, c.mevki, t.puan_cezasi
                FROM Transfer t
                JOIN Hafta  h ON h.hafta_id = t.hafta_id
                JOIN Oyuncu c ON c.oyuncu_id = t.cikan_oyuncu_id
                JOIN Oyuncu g ON g.oyuncu_id = t.giren_oyuncu_id
                WHERE t.takim_id = ?
                ORDER BY t.transfer_id DESC""", takimId);
    }

    public Map<String, Object> oyuncu(Rol rol, int oyuncuId) {
        return db.tek(rol, """
                SELECT o.oyuncu_id, o.ad_soyad, o.mevki, o.dogum_tarihi, o.guncel_fiyat, k.ad AS kulup,
                       s.mac, s.dakika, s.gol, s.asist, s.sari, s.kirmizi, s.toplam_puan, s.sahiplik_yuzde
                FROM Oyuncu o
                LEFT JOIN Kulup k ON k.kulup_id = o.kulup_id
                LEFT JOIN v_oyuncu_sezon_istatistik s ON s.oyuncu_id = o.oyuncu_id
                WHERE o.oyuncu_id = ?""", oyuncuId);
    }

    public List<Map<String, Object>> fiyatGecmisi(Rol rol, int oyuncuId) {
        return db.liste(rol, """
                SELECT tarih, fiyat FROM OyuncuFiyatGecmisi
                WHERE oyuncu_id = ? ORDER BY tarih""", oyuncuId);
    }

    public List<Map<String, Object>> haftalikPuanlar(Rol rol, int oyuncuId) {
        return db.liste(rol, """
                SELECT h.hafta_no, p.dakika, p.gol, p.asist, p.gol_yememe, p.kurtaris,
                       p.sari, p.kirmizi, p.puan
                FROM v_oyuncu_hafta_puani p JOIN Hafta h ON h.hafta_id = p.hafta_id
                WHERE p.oyuncu_id = ? ORDER BY h.hafta_no DESC""", oyuncuId);
    }
}
