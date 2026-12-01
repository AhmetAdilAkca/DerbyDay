package servis;

import db.Rol;

import java.io.Serializable;

/** Oturum acmis kullanici; HTTP oturumunda saklanir. */
public record Oturum(int kullaniciId, String kullaniciAdi, String hesapTuru) implements Serializable {

    public Rol rol() {
        return Rol.hesapTurundan(hesapTuru);
    }

    public boolean menajer()  { return "KULLANICI".equals(hesapTuru); }
    public boolean editor()   { return "EDITOR".equals(hesapTuru); }
    public boolean yonetici() { return "YONETICI".equals(hesapTuru); }
    public boolean analist()  { return "ANALIST".equals(hesapTuru); }
}
