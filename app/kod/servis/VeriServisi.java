package servis;

import db.Db;
import db.IsKuraliHatasi;
import db.Rol;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Veri Yonetimi (veri editoru, dd_editor rolu): kulup ve oyuncu yonetimi.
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
}
