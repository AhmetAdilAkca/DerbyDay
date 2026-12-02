package servis;

import db.Db;
import db.Rol;

import java.util.List;
import java.util.Map;

/** Puanlarim menusu: haftalik puan dokumu (hangi oyuncu hangi olaydan kac puan aldi). */
public class PuanServisi {

    private final Db db;

    public PuanServisi(Db db) {
        this.db = db;
    }

    public List<Map<String, Object>> tamamlananHaftalar() {
        return db.liste(Rol.KULLANICI,
                "SELECT hafta_id, hafta_no FROM Hafta WHERE durum = 'TAMAMLANDI' ORDER BY hafta_no DESC");
    }

    /** Takimin haftalik puani, transfer cezasi ve o haftadaki genel sirasi. */
    public Map<String, Object> haftaOzeti(int takimId, int haftaId) {
        return db.tek(Rol.KULLANICI, """
                SELECT t.puan,
                       COALESCE((SELECT SUM(puan_cezasi) FROM Transfer tr
                                 WHERE tr.takim_id = t.takim_id AND tr.hafta_id = t.hafta_id), 0) AS transfer_cezasi,
                       (SELECT COUNT(*) + 1 FROM TakimHaftaPuani x
                        WHERE x.hafta_id = t.hafta_id AND x.puan > t.puan) AS haftanin_sirasi,
                       (SELECT ROUND(AVG(puan), 1) FROM TakimHaftaPuani x WHERE x.hafta_id = t.hafta_id) AS ortalama,
                       (SELECT MAX(puan) FROM TakimHaftaPuani x WHERE x.hafta_id = t.hafta_id) AS en_yuksek
                FROM TakimHaftaPuani t
                WHERE t.takim_id = ? AND t.hafta_id = ?""", takimId, haftaId);
    }

    /** Kadrodaki 15 oyuncunun o haftaki olay dokumu ve sayilan puani (kaptan x2). */
    public List<Map<String, Object>> haftaDetayi(int takimId, int haftaId) {
        return db.liste(Rol.KULLANICI, """
                SELECT d.ad_soyad, d.mevki, d.ilk11_mi, d.kaptan_mi,
                       COALESCE(p.dakika, 0) AS dakika, COALESCE(p.gol, 0) AS gol, COALESCE(p.asist, 0) AS asist,
                       COALESCE(p.gol_yememe, 0) AS gol_yememe, COALESCE(p.kurtaris, 0) AS kurtaris,
                       COALESCE(p.pen_kurtarma, 0) AS pen_kurtarma, COALESCE(p.pen_kacirma, 0) AS pen_kacirma,
                       COALESCE(p.sari, 0) AS sari, COALESCE(p.kirmizi, 0) AS kirmizi,
                       COALESCE(p.kendi_kalesine, 0) AS kendi_kalesine,
                       COALESCE(p.p_dakika, 0) AS p_dakika, COALESCE(p.p_gol, 0) AS p_gol, COALESCE(p.p_asist, 0) AS p_asist,
                       COALESCE(p.p_gol_yememe, 0) AS p_gol_yememe, COALESCE(p.p_kurtaris, 0) AS p_kurtaris,
                       COALESCE(p.p_penalti, 0) AS p_penalti, COALESCE(p.p_kart, 0) AS p_kart,
                       COALESCE(p.p_kendi_kalesine, 0) AS p_kendi_kalesine,
                       d.ham_puan, d.sayilan_puan
                FROM v_takim_hafta_detay d
                LEFT JOIN v_oyuncu_hafta_puani p ON p.oyuncu_id = d.oyuncu_id AND p.hafta_id = d.hafta_id
                WHERE d.takim_id = ? AND d.hafta_id = ?
                ORDER BY d.ilk11_mi DESC, array_position(ARRAY['KL','DF','OS','FV'], d.mevki::text), d.sayilan_puan DESC""",
                takimId, haftaId);
    }

    /** Sezon boyunca haftalik puanlar (grafik/tablo icin). */
    public List<Map<String, Object>> sezonGrafigi(int takimId) {
        return db.liste(Rol.KULLANICI, """
                SELECT h.hafta_no, t.puan,
                       SUM(t.puan) OVER (ORDER BY h.hafta_no) AS kumulatif
                FROM TakimHaftaPuani t JOIN Hafta h ON h.hafta_id = t.hafta_id
                WHERE t.takim_id = ? ORDER BY h.hafta_no""", takimId);
    }
}
