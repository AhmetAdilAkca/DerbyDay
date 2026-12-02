package servis;

import db.Db;
import db.IsKuraliHatasi;
import db.Rol;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Veri Yonetimi (veri editoru, dd_editor rolu): kulup, oyuncu ve fikstur yonetimi.
 * Editor oyuncunun mevkiini ve guncel fiyatini degistiremez (GRANT UPDATE yalnizca
 * ad_soyad, dogum_tarihi, kulup_id); baslangic fiyatini yalnizca eklerken belirler (kural 9).
 */
public class VeriServisi {

    private final Db db;

    public VeriServisi(Db db) {
        this.db = db;
    }

    public List<Map<String, Object>> kulupler() {
        return db.liste(Rol.EDITOR, """
                SELECT k.kulup_id, k.ad, k.kisa_ad, k.sehir, COUNT(o.oyuncu_id) AS oyuncu_sayisi
                FROM Kulup k LEFT JOIN Oyuncu o ON o.kulup_id = k.kulup_id
                GROUP BY k.kulup_id ORDER BY k.ad""");
    }

    public List<Map<String, Object>> oyuncular(Integer kulupId) {
        return db.liste(Rol.EDITOR, """
                SELECT o.oyuncu_id, o.ad_soyad, o.dogum_tarihi, o.mevki, o.guncel_fiyat, o.kulup_id, k.kisa_ad
                FROM Oyuncu o LEFT JOIN Kulup k ON k.kulup_id = o.kulup_id
                WHERE (?::int IS NULL AND o.kulup_id IS NULL) OR o.kulup_id = ?::int
                ORDER BY array_position(ARRAY['KL','DF','OS','FV'], o.mevki::text), o.guncel_fiyat DESC""",
                kulupId, kulupId);
    }

    public void kulupEkle(String ad, String kisaAd, String sehir) {
        if (ad == null || ad.isBlank() || kisaAd == null || kisaAd.isBlank() || kisaAd.length() > 5) {
            throw new IsKuraliHatasi("Kulüp adı zorunlu; kısa ad 1-5 karakter olmalı.");
        }
        db.islem(Rol.EDITOR, null, c -> Db.guncelle(c,
                "INSERT INTO Kulup (ad, kisa_ad, sehir) VALUES (?, ?, ?)", ad.trim(), kisaAd.trim().toUpperCase(), sehir));
    }

    public void oyuncuEkle(String adSoyad, LocalDate dogum, String mevki, BigDecimal fiyat, Integer kulupId) {
        if (adSoyad == null || adSoyad.isBlank()) throw new IsKuraliHatasi("Oyuncu adı zorunlu.");
        db.islem(Rol.EDITOR, null, c -> Db.guncelle(c, """
                INSERT INTO Oyuncu (ad_soyad, dogum_tarihi, mevki, guncel_fiyat, kulup_id)
                VALUES (?, ?, ?, ?, ?)""",
                adSoyad.trim(), dogum == null ? null : java.sql.Date.valueOf(dogum), mevki, fiyat, kulupId));
    }

    /** Oyuncu sezon icinde kulup degistirebilir (MacKadrosu.taraf bu yuzden ayrica tutulur). */
    public void oyuncuKulubu(int oyuncuId, Integer kulupId) {
        db.islem(Rol.EDITOR, null, c -> Db.guncelle(c,
                "UPDATE Oyuncu SET kulup_id = ? WHERE oyuncu_id = ?", kulupId, oyuncuId));
    }

    /** Puan gecmisi olan oyuncu silinemez: Oyuncu'ya basvuran anahtarlar RESTRICT. */
    public void oyuncuSil(int oyuncuId) {
        db.islem(Rol.EDITOR, null, c -> Db.guncelle(c, "DELETE FROM Oyuncu WHERE oyuncu_id = ?", oyuncuId));
    }

    /** Verisi olmayan kulup silinebilir; oyunculari serbest kalir (ON DELETE SET NULL). */
    public void kulupSil(int kulupId) {
        db.islem(Rol.EDITOR, null, c -> Db.guncelle(c, "DELETE FROM Kulup WHERE kulup_id = ?", kulupId));
    }

    // ================================================================= fikstur yonetimi

    /**
     * Maca baska bir haftada yer acmak icin haftanin satiri kilitlenir (ayni haftaya ayni anda iki mac
     * eklenmesi siraya girer). Kapanmis haftanin fiksturu degismez (kural 12).
     */
    private static Map<String, Object> haftaKilitle(Connection c, int haftaId) throws SQLException {
        Map<String, Object> h = Db.tek(c, "SELECT hafta_no, durum FROM Hafta WHERE hafta_id = ? FOR NO KEY UPDATE", haftaId);
        if (h == null) throw new IsKuraliHatasi("Hafta bulunamadı.");
        if ("TAMAMLANDI".equals(h.get("durum"))) {
            throw new IsKuraliHatasi("Kapanmış haftanın fikstürü değiştirilemez (kural 12).");
        }
        return h;
    }

    /**
     * Fikstüre mac ekler. UNIQUE (hafta_id, ev_kulup_id) ve (hafta_id, dep_kulup_id) ayni roldeki tekrari
     * engeller; bir kulubun ayni hafta hem ev sahibi hem deplasman olmasi iki satira baktigi icin burada denetlenir.
     */
    public void macEkle(int haftaId, int evKulupId, int depKulupId, LocalDateTime baslama) {
        if (evKulupId == depKulupId) throw new IsKuraliHatasi("Bir kulüp kendisiyle oynayamaz.");
        if (baslama == null) throw new IsKuraliHatasi("Başlama zamanı girilmeli.");
        db.islem(Rol.EDITOR, null, c -> {
            haftaKilitle(c, haftaId);
            Map<String, Object> cakisan = Db.tek(c, """
                    SELECT k.ad FROM Mac m JOIN Kulup k ON k.kulup_id IN (m.ev_kulup_id, m.dep_kulup_id)
                    WHERE m.hafta_id = ? AND k.kulup_id IN (?, ?) LIMIT 1""", haftaId, evKulupId, depKulupId);
            if (cakisan != null) {
                throw new IsKuraliHatasi(cakisan.get("ad") + " bu hafta zaten bir maç yapıyor; bir kulüp haftada tek maç yapar.");
            }
            return Db.guncelle(c, """
                    INSERT INTO Mac (hafta_id, ev_kulup_id, dep_kulup_id, baslama_zamani) VALUES (?, ?, ?, ?)""",
                    haftaId, evKulupId, depKulupId, Timestamp.valueOf(baslama));
        });
    }

    /**
     * Macin baslama zamanini degistirir. Ertelenen mac turunu (hafta_id) korur: yeni tarihi girilince
     * yeniden PLANLANDI olur ve haftasi kapanmadan sonucu girilebilir (kural 12).
     */
    public String macZamaniDegistir(int macId, LocalDateTime baslama) {
        if (baslama == null) throw new IsKuraliHatasi("Başlama zamanı girilmeli.");
        return db.islem(Rol.EDITOR, null, c -> {
            Map<String, Object> m = Db.tek(c, "SELECT hafta_id, durum FROM Mac WHERE mac_id = ? FOR UPDATE", macId);
            if (m == null) throw new IsKuraliHatasi("Maç bulunamadı.");
            haftaKilitle(c, Db.i(m.get("hafta_id")));
            if ("OYNANDI".equals(m.get("durum"))) throw new IsKuraliHatasi("Oynanmış maçın zamanı değiştirilemez.");
            Db.guncelle(c, "UPDATE Mac SET baslama_zamani = ?, durum = 'PLANLANDI' WHERE mac_id = ?", Timestamp.valueOf(baslama), macId);
            return "ERTELENDI".equals(m.get("durum"))
                    ? "Ertelenen maç yeniden planlandı; turunu (haftasını) korur."
                    : "Maçın başlama zamanı güncellendi.";
        });
    }

    /** Oynanmamis mac fiksturden cikarilabilir; oynanmis macin once sonucu silinmelidir. */
    public void macSil(int macId) {
        db.islem(Rol.EDITOR, null, c -> {
            Map<String, Object> m = Db.tek(c, "SELECT hafta_id, durum FROM Mac WHERE mac_id = ? FOR UPDATE", macId);
            if (m == null) throw new IsKuraliHatasi("Maç bulunamadı.");
            haftaKilitle(c, Db.i(m.get("hafta_id")));
            if ("OYNANDI".equals(m.get("durum"))) {
                throw new IsKuraliHatasi("Oynanmış maç fikstürden çıkarılamaz; önce Maç Merkezi'nden sonucunu silin.");
            }
            return Db.guncelle(c, "DELETE FROM Mac WHERE mac_id = ?", macId);
        });
    }
}
