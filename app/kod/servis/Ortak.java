package servis;

import db.Db;
import db.IsKuraliHatasi;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;

/** Servislerin ortak kullandigi sezon / hafta sorgulari. */
final class Ortak {

    private Ortak() {
    }

    /** Guncel sezon (tek aktif sezon modellenir). */
    static int aktifSezon(Connection c) throws SQLException {
        return Db.i(Db.tek(c, "SELECT sezon_id FROM Sezon ORDER BY baslangic_tarihi DESC LIMIT 1").get("sezon_id"));
    }

    /** Transfer donemi acik olan hafta; yoksa null. */
    static Map<String, Object> acikHafta(Connection c) throws SQLException {
        return Db.tek(c, """
                SELECT hafta_id, sezon_id, hafta_no, transfer_kapanis, durum,
                       now() < transfer_kapanis AS suresi_var
                FROM Hafta WHERE durum = 'ACIK'
                ORDER BY hafta_no LIMIT 1""");
    }

    /** Kural 7: transfer ve kadro degisikligi yalnizca acik haftada, kapanistan once. */
    static Map<String, Object> acikHaftaZorunlu(Connection c) throws SQLException {
        Map<String, Object> h = acikHafta(c);
        if (h == null) {
            throw new IsKuraliHatasi("Şu anda transfer dönemi açık bir hafta yok.");
        }
        if (!(Boolean) h.get("suresi_var")) {
            throw new IsKuraliHatasi("Haftanın transfer kapanışı geçti (" + h.get("transfer_kapanis") + ").");
        }
        return h;
    }

    /**
     * Kullanici formu acikken transfer kilidi yapildiysa (form eski haftaya aitse) islem sonraki haftaya
     * yazilmaz: Ara Rapor Bolum 7'deki gibi durumu kilitten sonra okuyup geri alinir.
     */
    static void ayniHafta(Map<String, Object> acik, Integer beklenenHaftaId) {
        if (beklenenHaftaId != null && beklenenHaftaId != Db.i(acik.get("hafta_id"))) {
            throw new IsKuraliHatasi("İşlem yaptığınız haftanın transferleri kilitlendi; işlem geri alındı (ROLLBACK). Şu an "
                    + acik.get("hafta_no") + ". haftanın transfer dönemi açık, sayfayı yenileyin.");
        }
    }

    /** Puanlari hesaplanmis son hafta numarasi (yoksa 0). */
    static int sonTamamlananHaftaNo(Connection c) throws SQLException {
        Object o = Db.tek(c, "SELECT COALESCE(MAX(hafta_no), 0) AS n FROM Hafta WHERE durum = 'TAMAMLANDI'").get("n");
        return Db.i(o);
    }
}
