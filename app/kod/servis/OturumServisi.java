package servis;

import org.mindrot.jbcrypt.BCrypt;
import db.Db;
import db.IsKuraliHatasi;
import db.Rol;

import java.util.List;
import java.util.Map;

/** Giris / kayit ekrani: yalnizca dd_giris rolu kullanilir. */
public class OturumServisi {

    private final Db db;

    public OturumServisi(Db db) {
        this.db = db;
    }

    public List<Map<String, Object>> kulupler() {
        return db.liste(Rol.GIRIS, "SELECT kulup_id, ad FROM Kulup ORDER BY ad");
    }

    /** Yeni hesap; hesap_turu yazilamaz, her zaman varsayilan 'KULLANICI' olur. */
    public void kayit(String kullaniciAdi, String ePosta, String sifre, Integer favoriKulupId) {
        if (kullaniciAdi == null || !kullaniciAdi.matches("[A-Za-z0-9_.]{3,30}")) {
            throw new IsKuraliHatasi("Kullanıcı adı 3-30 karakter olmalı; harf, rakam, nokta ve alt çizgi içerebilir.");
        }
        if (ePosta == null || !ePosta.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+") || ePosta.length() > 120) {
            throw new IsKuraliHatasi("Geçerli bir e-posta adresi girin.");
        }
        if (sifre == null || sifre.length() < 6) {
            throw new IsKuraliHatasi("Şifre en az 6 karakter olmalı.");
        }
        String karma = BCrypt.hashpw(sifre, BCrypt.gensalt(10));
        db.islem(Rol.GIRIS, null, c -> Db.guncelle(c, """
                INSERT INTO Kullanici (kullanici_adi, e_posta, sifre_hash, favori_kulup_id)
                VALUES (?, ?, ?, ?)""", kullaniciAdi, ePosta, karma, favoriKulupId));
    }

    public Oturum giris(String kullaniciAdi, String sifre) {
        Map<String, Object> k = db.tek(Rol.GIRIS, """
                SELECT kullanici_id, kullanici_adi, sifre_hash, hesap_turu
                FROM Kullanici WHERE kullanici_adi = ?""", kullaniciAdi);
        if (k == null || sifre == null || !BCrypt.checkpw(sifre, (String) k.get("sifre_hash"))) {
            throw new IsKuraliHatasi("Kullanıcı adı ya da şifre hatalı.");
        }
        return new Oturum(Db.i(k.get("kullanici_id")), (String) k.get("kullanici_adi"), (String) k.get("hesap_turu"));
    }
}
