package db;

/**
 * Uygulamanin baglandigi bes veritabani rolu (db/04_roles.sql).
 * Her rol icin ayri bir baglanti havuzu vardir; oturum acan kullanici
 * hesap turune uygun rolle calisir.
 */
public enum Rol {
    GIRIS("dd_giris"),
    KULLANICI("dd_kullanici"),
    EDITOR("dd_editor"),
    YONETICI("dd_yonetici"),
    ANALIST("dd_analist");

    public final String veritabaniRolu;

    Rol(String veritabaniRolu) {
        this.veritabaniRolu = veritabaniRolu;
    }

    /** Kullanici.hesap_turu degerinden rol: KULLANICI, EDITOR, YONETICI, ANALIST */
    public static Rol hesapTurundan(String hesapTuru) {
        return Rol.valueOf(hesapTuru);
    }
}
