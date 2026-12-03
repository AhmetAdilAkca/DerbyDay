package uctanuca;

import db.Db;
import db.IsKuraliHatasi;
import db.Rol;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import servis.*;
import web.DerbyDayApplication;

import java.math.BigDecimal;
import java.net.URI;
import java.sql.Connection;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Uctan uca senaryo testleri: uygulamanin is katmani (10 transaction), veri katmani (rol bazli baglanti
 * havuzlari, RLS, hata cevirisi) ve sunum katmanindaki yetki denetimi gercek PostgreSQL veritabaniyla sinanir.
 * <p>
 * Testler, toplu yuklenmis derbyday veritabaninin bir KOPYASINDA (derbyday_test) calisir; kopyayi
 * app/test_calistir.bat olusturur ve sonunda siler. Senaryolar bir haftanin yasam dongusunu sirayla
 * yuruttugu icin sirali calisir (@Order). ROLLBACK senaryolarinda yalnizca hatanin gelmesi degil, ilgili
 * verinin (takim satiri, transfer, kadro, mac kaydi) degismedigi de denetlenir. Her testten once baglanilan
 * veritabaninin test kopyasi oldugu dogrulanir; asil veritabaninda hicbir test calismaz.
 */
@SpringBootTest(classes = DerbyDayApplication.class,
        properties = {"derbyday.zamanlayici.fiyat=false", "derbyday.zamanlayici.transfer-kilidi=false"})
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class UctanUcaTest {

    @Autowired Db db;
    @Autowired OturumServisi oturum;
    @Autowired KadroServisi kadro;
    @Autowired TransferServisi transfer;
    @Autowired LigServisi lig;
    @Autowired MacServisi mac;
    @Autowired HaftaServisi hafta;
    @Autowired VeriServisi veri;
    @Autowired AnalitikServisi analitik;
    @Autowired MockMvc mvc;

    static int menajer1, menajer2, menajer3, takim1, takim2, demo1, demo1Takim;
    static int acikHafta, sonrakiHafta;
    static int ozelLig;
    static String davetKodu;

    // ================================================================= yardimcilar

    private int sayi(String sql, Object... p) {
        return Db.i(db.tek(Rol.YONETICI, sql, p).values().iterator().next());
    }

    private static void ret(Executable is, String beklenenParca) {
        IsKuraliHatasi h = assertThrows(IsKuraliHatasi.class, is);
        assertTrue(h.getMessage().contains(beklenenParca),
                "beklenen mesaj parcasi: '" + beklenenParca + "', gelen: '" + h.getMessage() + "'");
    }

    private int kullaniciId(String ad) {
        return sayi("SELECT kullanici_id FROM Kullanici WHERE kullanici_adi = ?", ad);
    }

    /** Mevki kotasina ve kulup sinirina uyan, fiyat sirasina gore 15 oyuncu. */
    private List<Integer> kadroSec(boolean pahali, Integer zorunluKulup) {
        List<Map<String, Object>> oyuncular = db.liste(Rol.YONETICI,
                "SELECT oyuncu_id, mevki, kulup_id FROM Oyuncu WHERE kulup_id IS NOT NULL ORDER BY guncel_fiyat "
                        + (pahali ? "DESC" : "ASC") + ", oyuncu_id");
        Map<String, Integer> kota = new HashMap<>(Map.of("KL", 2, "DF", 5, "OS", 5, "FV", 3));
        Map<Object, Integer> kulup = new HashMap<>();
        List<Integer> secilen = new ArrayList<>();
        if (zorunluKulup != null) {          // kulup sinirini asmak icin: ayni kulupten 2 KL + 2 DF
            for (Map<String, Object> o : oyuncular) {
                String m = (String) o.get("mevki");
                if (Db.i(o.get("kulup_id")) == zorunluKulup && (m.equals("KL") || m.equals("DF"))
                        && kulup.getOrDefault(m, 0) < 2) {
                    kulup.merge(m, 1, Integer::sum);
                    kota.merge(m, -1, Integer::sum);
                    secilen.add(Db.i(o.get("oyuncu_id")));
                }
            }
            kulup.clear();
            kulup.put(zorunluKulup, 4);
        }
        for (Map<String, Object> o : oyuncular) {
            int id = Db.i(o.get("oyuncu_id"));
            String m = (String) o.get("mevki");
            if (secilen.contains(id) || kota.get(m) == 0 || kulup.getOrDefault(o.get("kulup_id"), 0) >= 3) continue;
            secilen.add(id);
            kota.merge(m, -1, Integer::sum);
            kulup.merge(o.get("kulup_id"), 1, Integer::sum);
        }
        assertEquals(15, secilen.size());
        return secilen;
    }

    private List<Map<String, Object>> kadrom(int takim, int haftaId) {
        return db.liste(Rol.YONETICI, """
                SELECT ks.oyuncu_id, o.mevki, o.kulup_id, o.guncel_fiyat, ks.ilk11_mi, ks.kaptan_mi
                FROM KadroSecimi ks JOIN Oyuncu o USING (oyuncu_id)
                WHERE ks.takim_id = ? AND ks.hafta_id = ? ORDER BY o.guncel_fiyat, ks.oyuncu_id""", takim, haftaId);
    }

    private Map<String, Object> takimSatiri(int takim) {
        return db.tek(Rol.YONETICI, "SELECT bakiye, transfer_hakki FROM FanteziTakim WHERE takim_id = ?", takim);
    }

    /** Kadroda olmayan, verilen mevkide ve kadroda 3 oyuncusu olmayan kulupten oyuncu (ucuz ya da pahali). */
    private int alinabilir(int takim, String mevki, boolean pahali) {
        return sayi("""
                SELECT o.oyuncu_id FROM Oyuncu o
                WHERE o.mevki = ? AND o.kulup_id IS NOT NULL
                  AND o.oyuncu_id NOT IN (SELECT oyuncu_id FROM KadroSecimi WHERE takim_id = ? AND hafta_id = ?)
                  AND (SELECT COUNT(*) FROM KadroSecimi ks JOIN Oyuncu x USING (oyuncu_id)
                       WHERE ks.takim_id = ? AND ks.hafta_id = ? AND x.kulup_id = o.kulup_id) < 3
                ORDER BY o.guncel_fiyat""" + (pahali ? " DESC" : " ASC") + ", o.oyuncu_id LIMIT 1",
                mevki, takim, acikHafta, takim, acikHafta);
    }

    private int mevkidekiKadroOyuncusu(int takim, String mevki, boolean enUcuz) {
        return kadrom(takim, acikHafta).stream().filter(o -> mevki.equals(o.get("mevki")))
                .map(o -> Db.i(o.get("oyuncu_id")))
                .reduce((a, b) -> enUcuz ? a : b).orElseThrow();
    }

    @BeforeEach
    void yalnizcaTestKopyasinda() {
        String ad = (String) db.tek(Rol.YONETICI, "SELECT current_database() AS ad").get("ad");
        assertTrue(ad.endsWith("_test"), "Testler yalnizca veritabaninin test kopyasinda calisir; baglanilan: " + ad);
    }

    // ================================================================= 0. hazirlik

    @Test @Order(1)
    void testKopyasindaCalisiliyor() {
        String ad = (String) db.tek(Rol.YONETICI, "SELECT current_database() AS ad").get("ad");
        assertTrue(ad.endsWith("_test"), "Testler yalnizca veritabaninin test kopyasinda calisir; baglanilan: " + ad);
        acikHafta = sayi("SELECT hafta_id FROM Hafta WHERE durum = 'ACIK' ORDER BY hafta_no LIMIT 1");
        sonrakiHafta = sayi("SELECT hafta_id FROM Hafta WHERE hafta_no = (SELECT hafta_no + 1 FROM Hafta WHERE hafta_id = ?)", acikHafta);
        // test hangi gun calisirsa calissin acik haftanin transfer donemi acik olsun (yonetici islemi)
        hafta.kapanisDegistir(acikHafta, LocalDateTime.now().plusDays(7));
        demo1 = kullaniciId("demo1");
        demo1Takim = sayi("SELECT takim_id FROM FanteziTakim WHERE kullanici_id = ?", demo1);
        // Uygulama acilista kacirilan geceleri isledigi icin kopyada fiyatlar bugune kadar yazilmis olabilir;
        // "o gunun fiyati yazilmamis" ve gece guncellemesi senaryolari her zaman denensin diye son iki gun geri alinir.
        db.islem(Rol.YONETICI, null, c -> {
            Db.guncelle(c, "DELETE FROM OyuncuFiyatGecmisi WHERE tarih >= CURRENT_DATE - 1");
            return Db.guncelle(c, """
                    UPDATE Oyuncu o SET guncel_fiyat = COALESCE((SELECT f.fiyat FROM OyuncuFiyatGecmisi f
                        WHERE f.oyuncu_id = o.oyuncu_id ORDER BY f.tarih DESC LIMIT 1), o.guncel_fiyat)""");
        });
        assertTrue(hafta.sonFiyatGunu().isBefore(LocalDate.now()));
    }

    // ================================================================= A. giris ve kayit (dd_giris)

    @Test @Order(10)
    void girisYanlisSifre() {
        ret(() -> oturum.giris("demo1", "yanlis-sifre"), "hatalı");
    }

    @Test @Order(11)
    void girisDogruSifreHesapTurunuVerir() {
        assertEquals("YONETICI", oturum.giris("yonetici", "derby123").hesapTuru());
        assertEquals(Rol.KULLANICI, oturum.giris("demo1", "derby123").rol());
    }

    @Test @Order(12)
    void kayitVeVarsayilanHesapTuru() {
        oturum.kayit("test_menajer1", "t1@test.local", "sifre123", 1);
        oturum.kayit("test_menajer2", "t2@test.local", "sifre123", null);
        oturum.kayit("test_menajer3", "t3@test.local", "sifre123", 5);
        menajer1 = kullaniciId("test_menajer1");
        menajer2 = kullaniciId("test_menajer2");
        menajer3 = kullaniciId("test_menajer3");
        assertEquals(3, sayi("SELECT COUNT(*) FROM Kullanici WHERE kullanici_adi LIKE 'test_menajer%' AND hesap_turu = 'KULLANICI'"));
    }

    @Test @Order(13)
    void ayniKullaniciAdiReddedilir() {
        ret(() -> oturum.kayit("test_menajer1", "baska@test.local", "sifre123", null), "zaten alınmış");
    }

    @Test @Order(14)
    void gecersizEpostaVeKisaSifreReddedilir() {
        ret(() -> oturum.kayit("test_x1", "epostadegil", "sifre123", null), "e-posta");
        ret(() -> oturum.kayit("test_x2", "x2@test.local", "123", null), "Şifre");
    }

    @Test @Order(15)
    void girisRoluHesapTuruYazamazVeEpostaOkuyamaz() {
        ret(() -> db.islem(Rol.GIRIS, null, c -> Db.guncelle(c, """
                INSERT INTO Kullanici (kullanici_adi, e_posta, sifre_hash, hesap_turu)
                VALUES ('test_sizma', 's@test.local', 'h', 'YONETICI')""")), "yetkisi yok");
        ret(() -> db.tek(Rol.GIRIS, "SELECT e_posta FROM Kullanici LIMIT 1"), "yetkisi yok");
    }

    // ================================================================= B. kadro olusturma (transaction 1)

    @Test @Order(20)
    void kadro_butceAsimiRollback() {
        ret(() -> kadro.kadroOlustur(menajer1, "Pahali FC", kadroSec(true, null)), "bütçe");
        assertEquals(0, sayi("SELECT COUNT(*) FROM FanteziTakim WHERE kullanici_id = ?", menajer1));
    }

    @Test @Order(21)
    void kadro_mevkiKotasiRollback() {
        List<Integer> k = new ArrayList<>(kadroSec(false, null));
        int df = sayi("SELECT oyuncu_id FROM Oyuncu WHERE oyuncu_id = ANY(?::int[]) AND mevki = 'DF' LIMIT 1", (Object) k.toArray(Integer[]::new));
        int ucuncuKl = sayi("SELECT oyuncu_id FROM Oyuncu WHERE mevki = 'KL' AND NOT (oyuncu_id = ANY(?::int[])) ORDER BY guncel_fiyat LIMIT 1",
                (Object) k.toArray(Integer[]::new));
        k.set(k.indexOf(df), ucuncuKl);
        ret(() -> kadro.kadroOlustur(menajer1, "Kota FC", k), "kural 2");
        assertEquals(0, sayi("SELECT COUNT(*) FROM FanteziTakim WHERE kullanici_id = ?", menajer1));
    }

    @Test @Order(22)
    void kadro_kulupSiniriRollback() {
        ret(() -> kadro.kadroOlustur(menajer1, "Kulup FC", kadroSec(false, 1)), "kural 3");
        assertEquals(0, sayi("SELECT COUNT(*) FROM FanteziTakim WHERE kullanici_id = ?", menajer1));
    }

    @Test @Order(23)
    void kadro_gecerliKadroVeOtomatikLigler() {
        takim1 = kadro.kadroOlustur(menajer1, "Test Birinci", kadroSec(false, null));
        assertEquals(15, sayi("SELECT COUNT(*) FROM KadroSecimi WHERE takim_id = ? AND hafta_id = ?", takim1, acikHafta));
        assertEquals(11, sayi("SELECT COUNT(*) FROM KadroSecimi WHERE takim_id = ? AND ilk11_mi", takim1));
        assertEquals(1, sayi("SELECT COUNT(*) FROM KadroSecimi WHERE takim_id = ? AND kaptan_mi", takim1));
        // kural 10: genel lig + taraftari olunan kulubun (1) ligi
        assertEquals(2, sayi("SELECT COUNT(*) FROM LigUyeligi lu JOIN GenelLig g USING (lig_id) WHERE lu.takim_id = ?", takim1));
        assertTrue(Db.d(takimSatiri(takim1).get("bakiye")).compareTo(BigDecimal.ZERO) >= 0);
        takim2 = kadro.kadroOlustur(menajer2, "Test Ikinci", kadroSec(false, null));
        // favori kulubu olmayan kullanici yalnizca genel lige katilir
        assertEquals(1, sayi("SELECT COUNT(*) FROM LigUyeligi lu JOIN GenelLig g USING (lig_id) WHERE lu.takim_id = ?", takim2));
        kadro.kadroOlustur(menajer3, "Test Ucuncu", kadroSec(false, null));
    }

    @Test @Order(24)
    void kadro_ikinciTakimReddedilir() {
        int once = sayi("SELECT COUNT(*) FROM FanteziTakim");
        ret(() -> kadro.kadroOlustur(menajer1, "Ikinci Takim", kadroSec(false, null)), "kural 1");
        assertEquals(once, sayi("SELECT COUNT(*) FROM FanteziTakim"));
        assertEquals(15, sayi("SELECT COUNT(*) FROM KadroSecimi WHERE takim_id = ?", takim1));
    }

    // ================================================================= C. ilk 11 ve kaptan (transaction 2)

    private List<Integer> ilk11(int takim, int kl, int df, int os, int fv) {
        Map<String, Integer> kota = new HashMap<>(Map.of("KL", kl, "DF", df, "OS", os, "FV", fv));
        List<Integer> l = new ArrayList<>();
        for (Map<String, Object> o : kadrom(takim, acikHafta)) {
            String m = (String) o.get("mevki");
            if (kota.get(m) > 0) {
                kota.merge(m, -1, Integer::sum);
                l.add(Db.i(o.get("oyuncu_id")));
            }
        }
        return l;
    }

    @Test @Order(30)
    void ilk11_gecerliDizilisVeKaptan() {
        List<Integer> l = ilk11(takim1, 1, 3, 5, 2);
        int kaptan = l.get(5);
        kadro.ilk11Kaydet(menajer1, acikHafta, l, kaptan);
        assertEquals(11, sayi("SELECT COUNT(*) FROM KadroSecimi WHERE takim_id = ? AND hafta_id = ? AND ilk11_mi", takim1, acikHafta));
        assertEquals(kaptan, sayi("SELECT oyuncu_id FROM KadroSecimi WHERE takim_id = ? AND hafta_id = ? AND kaptan_mi", takim1, acikHafta));
    }

    @Test @Order(31)
    void ilk11_ikiKaleciRollback() {
        List<Integer> l = ilk11(takim1, 2, 4, 3, 2);
        int onceki = sayi("SELECT oyuncu_id FROM KadroSecimi WHERE takim_id = ? AND hafta_id = ? AND kaptan_mi", takim1, acikHafta);
        ret(() -> kadro.ilk11Kaydet(menajer1, acikHafta, l, l.get(3)), "kural 5");
        assertEquals(onceki, sayi("SELECT oyuncu_id FROM KadroSecimi WHERE takim_id = ? AND hafta_id = ? AND kaptan_mi", takim1, acikHafta));
    }

    @Test @Order(32)
    void ilk11_yedekKaptanRollback() {
        List<Integer> l = ilk11(takim1, 1, 4, 4, 2);
        int yedek = kadrom(takim1, acikHafta).stream().map(o -> Db.i(o.get("oyuncu_id")))
                .filter(id -> !l.contains(id)).findFirst().orElseThrow();
        int kaptan = sayi("SELECT oyuncu_id FROM KadroSecimi WHERE takim_id = ? AND hafta_id = ? AND kaptan_mi", takim1, acikHafta);
        ret(() -> kadro.ilk11Kaydet(menajer1, acikHafta, l, yedek), "kural 6");
        assertEquals(kaptan, sayi("SELECT oyuncu_id FROM KadroSecimi WHERE takim_id = ? AND hafta_id = ? AND kaptan_mi", takim1, acikHafta));
    }

    @Test @Order(33)
    void ilk11_eskiHaftaninFormuRollback() {
        List<Integer> l = ilk11(takim1, 1, 4, 4, 2);
        int kaptan = sayi("SELECT oyuncu_id FROM KadroSecimi WHERE takim_id = ? AND hafta_id = ? AND kaptan_mi", takim1, acikHafta);
        ret(() -> kadro.ilk11Kaydet(menajer1, acikHafta - 1, l, l.get(5)), "kilitlendi");
        assertEquals(kaptan, sayi("SELECT oyuncu_id FROM KadroSecimi WHERE takim_id = ? AND hafta_id = ? AND kaptan_mi", takim1, acikHafta));
    }

    @Test @Order(34)
    void kapanisGectiktenSonraIlk11VeTransferReddedilir() {
        hafta.kapanisDegistir(acikHafta, LocalDateTime.now().minusMinutes(1));
        try {
            List<Integer> l = ilk11(takim1, 1, 4, 4, 2);
            Map<String, Object> once = takimSatiri(takim1);
            ret(() -> kadro.ilk11Kaydet(menajer1, acikHafta, l, l.get(5)), "kapanışı geçti");
            ret(() -> transfer.transferYap(menajer1, acikHafta, mevkidekiKadroOyuncusu(takim1, "DF", true),
                    alinabilir(takim1, "DF", false)), "kapanışı geçti");
            assertEquals(once, takimSatiri(takim1));
            assertEquals(0, sayi("SELECT COUNT(*) FROM Transfer WHERE takim_id = ?", takim1));
        } finally {
            hafta.kapanisDegistir(acikHafta, LocalDateTime.now().plusDays(7));
        }
    }

    // ================================================================= D. gece fiyati ve transfer (transaction 9 ve 3)

    @Test @Order(40)
    void transfer_bugununFiyatiYazilmadanReddedilir() {
        assertTrue(hafta.sonFiyatGunu().isBefore(LocalDate.now()), "hazirlik adimi bugunun fiyatlarini geri almis olmali");
        int cikan = mevkidekiKadroOyuncusu(takim1, "DF", true);
        int giren = alinabilir(takim1, "DF", false);
        Map<String, Object> once = takimSatiri(takim1);
        ret(() -> transfer.transferYap(menajer1, acikHafta, cikan, giren), "kural 9");
        assertEquals(once, takimSatiri(takim1), "bakiye ve transfer hakki degismemeli");
        assertEquals(0, sayi("SELECT COUNT(*) FROM Transfer WHERE takim_id = ?", takim1));
    }

    @Test @Order(41)
    void geceFiyat_kacirilanGecelerSiraylaIslenir() {
        LocalDate once = hafta.sonFiyatGunu();
        String m = hafta.bekleyenGeceleriIsle();
        assertEquals(LocalDate.now(), hafta.sonFiyatGunu());
        if (once.isBefore(LocalDate.now())) assertNotNull(m);
        assertEquals(0, sayi("SELECT COUNT(*) FROM Oyuncu o WHERE guncel_fiyat <> "
                + "(SELECT fiyat FROM OyuncuFiyatGecmisi f WHERE f.oyuncu_id = o.oyuncu_id AND f.tarih = CURRENT_DATE)"));
    }

    @Test @Order(42)
    void geceFiyat_bugununGecesiGunBitmedenIslenmez() {
        int kayit = sayi("SELECT COUNT(*) FROM OyuncuFiyatGecmisi");
        ret(() -> hafta.geceFiyatGuncellemesi(), "İşlenecek gece yok");
        assertEquals(kayit, sayi("SELECT COUNT(*) FROM OyuncuFiyatGecmisi"));
    }

    @Test @Order(43)
    void transfer_gecerliTransferVeCeza() {
        int cikan = mevkidekiKadroOyuncusu(takim1, "DF", true);
        int giren = alinabilir(takim1, "DF", false);
        BigDecimal bakiye = Db.d(takimSatiri(takim1).get("bakiye"));
        BigDecimal fark = Db.d(db.tek(Rol.YONETICI, "SELECT (SELECT fiyat FROM OyuncuFiyatGecmisi WHERE oyuncu_id = ? AND tarih = CURRENT_DATE)"
                + " - (SELECT fiyat FROM OyuncuFiyatGecmisi WHERE oyuncu_id = ? AND tarih = CURRENT_DATE) AS f", cikan, giren).get("f"));
        int ceza = transfer.transferYap(menajer1, acikHafta, cikan, giren);
        assertEquals(-4, ceza, "yeni takimin ucretsiz hakki 0: transfer -4 puan");
        assertEquals(1, sayi("SELECT COUNT(*) FROM Transfer WHERE takim_id = ? AND puan_cezasi = -4", takim1));
        assertEquals(0, bakiye.add(fark).compareTo(Db.d(takimSatiri(takim1).get("bakiye"))), "bakiye o gunun fiyatlariyla");
        assertEquals(1, sayi("SELECT COUNT(*) FROM KadroSecimi WHERE takim_id = ? AND hafta_id = ? AND oyuncu_id = ?", takim1, acikHafta, giren));
    }

    @Test @Order(44)
    void transfer_farkliMevkiRollback() {
        int cikan = mevkidekiKadroOyuncusu(takim1, "DF", true);
        int giren = alinabilir(takim1, "FV", false);
        Map<String, Object> once = takimSatiri(takim1);
        ret(() -> transfer.transferYap(menajer1, acikHafta, cikan, giren), "kural 7");
        assertEquals(once, takimSatiri(takim1));
        assertEquals(1, sayi("SELECT COUNT(*) FROM Transfer WHERE takim_id = ?", takim1));
    }

    @Test @Order(45)
    void transfer_kadrodaOlmayanOyuncuRollback() {
        int disarida = alinabilir(takim1, "OS", false);
        int giren = alinabilir(takim1, "OS", true);
        Map<String, Object> once = takimSatiri(takim1);
        int transferler = sayi("SELECT COUNT(*) FROM Transfer WHERE takim_id = ?", takim1);
        ret(() -> transfer.transferYap(menajer1, acikHafta, disarida, giren), "kadronuzda değil");
        assertEquals(once, takimSatiri(takim1));
        assertEquals(transferler, sayi("SELECT COUNT(*) FROM Transfer WHERE takim_id = ?", takim1));
    }

    @Test @Order(46)
    void transfer_yetersizBakiyeRollback() {
        // demo1'in bakiyesi 0,1: en ucuz forvetini en pahali forvetle degistirmek bakiyeyi eksiye dusurur
        int onceki = sayi("SELECT COUNT(*) FROM Transfer WHERE takim_id = ?", demo1Takim);
        Map<String, Object> once = takimSatiri(demo1Takim);
        int cikan = mevkidekiKadroOyuncusu(demo1Takim, "FV", true);
        int giren = alinabilir(demo1Takim, "FV", true);
        ret(() -> transfer.transferYap(demo1, acikHafta, cikan, giren), "Bakiye yetersiz");
        assertEquals(once, takimSatiri(demo1Takim), "bakiye ve transfer hakki degismedi");
        assertEquals(onceki, sayi("SELECT COUNT(*) FROM Transfer WHERE takim_id = ?", demo1Takim));
    }

    @Test @Order(47)
    void transfer_kulupSiniriRollback() {
        Map<String, Object> dolu = db.tek(Rol.YONETICI, """
                SELECT o.kulup_id FROM KadroSecimi ks JOIN Oyuncu o USING (oyuncu_id)
                WHERE ks.takim_id = ? AND ks.hafta_id = ? GROUP BY o.kulup_id HAVING COUNT(*) = 3 LIMIT 1""", takim1, acikHafta);
        Assumptions.assumeTrue(dolu != null, "kadroda 3 oyuncusu olan kulup yok");
        Map<String, Object> aday = db.tek(Rol.YONETICI, """
                SELECT o.oyuncu_id AS giren, (SELECT ks.oyuncu_id FROM KadroSecimi ks JOIN Oyuncu x USING (oyuncu_id)
                        WHERE ks.takim_id = ? AND ks.hafta_id = ? AND x.mevki = o.mevki AND x.kulup_id <> o.kulup_id LIMIT 1) AS cikan
                FROM Oyuncu o WHERE o.kulup_id = ?
                  AND o.oyuncu_id NOT IN (SELECT oyuncu_id FROM KadroSecimi WHERE takim_id = ? AND hafta_id = ?)
                ORDER BY o.guncel_fiyat LIMIT 1""", takim1, acikHafta, dolu.get("kulup_id"), takim1, acikHafta);
        Assumptions.assumeTrue(aday != null && aday.get("cikan") != null, "uygun aday yok");
        Map<String, Object> once = takimSatiri(takim1);
        int transferler = sayi("SELECT COUNT(*) FROM Transfer WHERE takim_id = ?", takim1);
        ret(() -> transfer.transferYap(menajer1, acikHafta, Db.i(aday.get("cikan")), Db.i(aday.get("giren"))), "kural 3");
        assertEquals(once, takimSatiri(takim1));
        assertEquals(transferler, sayi("SELECT COUNT(*) FROM Transfer WHERE takim_id = ?", takim1));
        assertEquals(0, sayi("SELECT COUNT(*) FROM KadroSecimi WHERE takim_id = ? AND hafta_id = ? AND oyuncu_id = ?",
                takim1, acikHafta, Db.i(aday.get("giren"))), "giren oyuncu kadroya yazilmamali");
    }

    @Test @Order(48)
    void transfer_kadrodakiOyuncuyuTekrarAlmaRollback() {
        List<Map<String, Object>> os = kadrom(takim1, acikHafta).stream().filter(o -> "OS".equals(o.get("mevki"))).toList();
        Map<String, Object> once = takimSatiri(takim1);
        ret(() -> transfer.transferYap(menajer1, acikHafta, Db.i(os.get(0).get("oyuncu_id")), Db.i(os.get(1).get("oyuncu_id"))),
                "zaten kadronuzda");
        assertEquals(once, takimSatiri(takim1));
        assertEquals(15, sayi("SELECT COUNT(*) FROM KadroSecimi WHERE takim_id = ? AND hafta_id = ?", takim1, acikHafta));
    }

    @Test @Order(49)
    void rls_baskaTakimaYazilamaz() {
        // kullanicinin kendi takimi disindaki satirlar RLS ile gorunmez: UPDATE 0 satir etkiler
        int n = db.islem(Rol.KULLANICI, menajer1, c -> Db.guncelle(c,
                "UPDATE KadroSecimi SET kaptan_mi = FALSE WHERE takim_id = ? AND hafta_id = ?", takim2, acikHafta));
        assertEquals(0, n);
        // baska takim adina transfer yazmak WITH CHECK'e takilir
        ret(() -> db.islem(Rol.KULLANICI, menajer1, c -> Db.guncelle(c, """
                INSERT INTO Transfer (takim_id, hafta_id, cikan_oyuncu_id, giren_oyuncu_id, puan_cezasi)
                VALUES (?, ?, 1, 2, 0)""", takim2, acikHafta)), "satır düzeyi güvenlik");
        // menajer rolu fiyat, takim puani ve gercek futbol tablolarina yazamaz, sifre karmasi okuyamaz
        ret(() -> db.islem(Rol.KULLANICI, menajer1, c -> Db.guncelle(c, "UPDATE Oyuncu SET guncel_fiyat = 4.0 WHERE oyuncu_id = 1")), "yetkisi yok");
        ret(() -> db.islem(Rol.KULLANICI, menajer1, c -> Db.guncelle(c, "INSERT INTO TakimHaftaPuani VALUES (?, ?, 100)", takim1, acikHafta)), "yetkisi yok");
        ret(() -> db.tek(Rol.KULLANICI, "SELECT sifre_hash FROM Kullanici LIMIT 1"), "yetkisi yok");
    }

    // ================================================================= E. ligler (transaction 4 ve 5)

    @Test @Order(50)
    void lig_ozelLigKurma() {
        davetKodu = lig.ozelLigKur(menajer1, "Test H2H Ligi", "H2H");
        ozelLig = sayi("SELECT lig_id FROM OzelLig WHERE davet_kodu = ?", davetKodu);
        assertEquals(takim1, sayi("SELECT kurucu_takim_id FROM OzelLig WHERE lig_id = ?", ozelLig));
        assertEquals(1, sayi("SELECT COUNT(*) FROM LigUyeligi WHERE lig_id = ?", ozelLig));
    }

    @Test @Order(51)
    void lig_tekTakimlaFiksturReddedilir() {
        ret(() -> lig.h2hFiksturOlustur(menajer1, ozelLig), "çift");
    }

    @Test @Order(52)
    void lig_davetKoduylaKatilmaVeTekrarKatilma() {
        lig.ligeKatil(menajer2, davetKodu.toLowerCase());
        assertEquals(2, sayi("SELECT COUNT(*) FROM LigUyeligi WHERE lig_id = ?", ozelLig));
        ret(() -> lig.ligeKatil(menajer2, davetKodu), "zaten bu ligin üyesi");
        ret(() -> lig.ligeKatil(menajer2, "YOKKOD00"), "bulunamadı");
    }

    @Test @Order(53)
    void lig_kurucuOlmayanFiksturOlusturamaz() {
        ret(() -> lig.h2hFiksturOlustur(menajer2, ozelLig), "kurucusu");
    }

    @Test @Order(54)
    void lig_h2hFiksturu() {
        int haftaSayisi = sayi("SELECT COUNT(*) FROM Hafta WHERE durum IN ('ACIK', 'BEKLIYOR')");
        int n = lig.h2hFiksturOlustur(menajer1, ozelLig);
        assertEquals(haftaSayisi, n, "iki takim: kalan her hafta tek mac");
        assertEquals(0, sayi("""
                SELECT COUNT(*) FROM (SELECT hafta_id, takim_id FROM (
                    SELECT hafta_id, ev_takim_id AS takim_id FROM LigMaci WHERE lig_id = ?
                    UNION ALL SELECT hafta_id, dep_takim_id FROM LigMaci WHERE lig_id = ?) t
                GROUP BY hafta_id, takim_id HAVING COUNT(*) > 1) x""", ozelLig, ozelLig));
        ret(() -> lig.h2hFiksturOlustur(menajer1, ozelLig), "zaten oluşturulmuş");
    }

    @Test @Order(55)
    void lig_fiksturdenSonraKatilmaVeAyrilmaReddedilir() {
        ret(() -> lig.ligeKatil(menajer3, davetKodu), "kural 11");
        // ayrilma: DELETE basarili gorunur, ertelenmis (DEFERRABLE) yabanci anahtar COMMIT aninda reddeder
        ret(() -> lig.ligdenAyril(menajer2, ozelLig), "kural 11");
        assertEquals(2, sayi("SELECT COUNT(*) FROM LigUyeligi WHERE lig_id = ?", ozelLig));
    }

    @Test @Order(56)
    void lig_genelLigdenAyrilinamaz() {
        int genel = sayi("SELECT lig_id FROM GenelLig WHERE kulup_id IS NULL LIMIT 1");
        ret(() -> lig.ligdenAyril(menajer1, genel), "Yalnızca özel liglerden");
    }

    @Test @Order(58)
    void lig_klasikLigdeFiksturVeTakimsizLigKurmaReddedilir() {
        int kampus = sayi("SELECT MIN(lig_id) FROM Lig WHERE ad = 'Kampüs Ligi'");
        ret(() -> lig.h2hFiksturOlustur(demo1, kampus), "yalnızca H2H");
        assertEquals(0, sayi("SELECT COUNT(*) FROM LigMaci WHERE lig_id = ?", kampus));
        oturum.kayit("test_takimsiz", "tt@test.local", "sifre123", null);
        int takimsiz = kullaniciId("test_takimsiz");
        int ligler = sayi("SELECT COUNT(*) FROM Lig");
        ret(() -> lig.ozelLigKur(takimsiz, "Takimsiz Lig", "KLASIK"), "takım kurmalısınız");
        assertEquals(ligler, sayi("SELECT COUNT(*) FROM Lig"));
    }

    @Test @Order(57)
    void web_uyeOlunmayanLigSayfasiAcilmaz() throws Exception {
        Oturum o3 = new Oturum(menajer3, "test_menajer3", "KULLANICI");
        String sayfa = mvc.perform(get("/lig/" + ozelLig).sessionAttr("oturum", o3))
                .andReturn().getResponse().getContentAsString();
        assertTrue(sayfa.contains("üyesi değilsiniz"));
        assertFalse(sayfa.contains(davetKodu), "davet kodu uye olmayana gosterilmez");
    }

    // ================================================================= F0. transfer kilidi (transaction 7)

    @Test @Order(60)
    void mac_acikHaftadaSonucGirilmez() {
        int m = sayi("SELECT MIN(mac_id) FROM Mac WHERE hafta_id = ? AND durum = 'PLANLANDI'", acikHafta);
        ret(() -> mac.macSonucuGir(m, false), "kilitlendikten sonra");
    }

    /**
     * Eszamanlilik: menajerin transferi takim satirini kilitlemisken yonetici transfer kilidini baslatir.
     * Kilit Hafta satirini FOR NO KEY UPDATE ile tuttugu icin transferin Transfer.hafta_id yabanci anahtar
     * denetimi (FOR KEY SHARE) beklemez; transfer biter, kilit takim satirini alip devam eder: kilitlenme
     * (deadlock) olusmaz ve kadro kopyasi transferi icerir.
     */
    @Test @Order(61)
    void transferKilidi_sureTransferleDeadlockOlusmaz() throws Exception {
        int cikan = mevkidekiKadroOyuncusu(takim2, "FV", true);
        int giren = alinabilir(takim2, "FV", false);
        int takimSayisi = sayi("SELECT COUNT(*) FROM FanteziTakim");
        try (Connection c1 = db.baglan(Rol.KULLANICI)) {
            c1.setAutoCommit(false);
            Db.tek(c1, "SELECT set_config('app.kullanici_id', ?, true)", String.valueOf(menajer2));
            Db.tek(c1, "SELECT set_config('statement_timeout', '5s', true)");
            Db.tek(c1, "SELECT takim_id FROM FanteziTakim WHERE takim_id = ? FOR UPDATE", takim2);  // transfer basladi
            CompletableFuture<String> kilit = CompletableFuture.supplyAsync(() -> hafta.transferKilidi());
            Thread.sleep(1500);
            assertFalse(kilit.isDone(), "kilit, suren transferin takim satirini beklemeli");
            // transfer devam ediyor: FK denetimi Hafta satirinda FOR KEY SHARE alir; kilitle cakismamali
            Db.guncelle(c1, "UPDATE KadroSecimi SET oyuncu_id = ? WHERE takim_id = ? AND hafta_id = ? AND oyuncu_id = ?",
                    giren, takim2, acikHafta, cikan);
            Db.guncelle(c1, """
                    INSERT INTO Transfer (takim_id, hafta_id, cikan_oyuncu_id, giren_oyuncu_id, tarih, puan_cezasi)
                    VALUES (?, ?, ?, ?, CURRENT_DATE, -4)""", takim2, acikHafta, cikan, giren);
            c1.commit();
            String m = kilit.get(60, TimeUnit.SECONDS);
            assertTrue(m.contains("kilitlendi"), m);
        }
        hafta.kapanisDegistir(sonrakiHafta, LocalDateTime.now().plusDays(7));   // test hangi gun calisirsa calissin
        assertEquals("KILITLI", db.tek(Rol.YONETICI, "SELECT durum FROM Hafta WHERE hafta_id = ?", acikHafta).get("durum"));
        assertEquals("ACIK", db.tek(Rol.YONETICI, "SELECT durum FROM Hafta WHERE hafta_id = ?", sonrakiHafta).get("durum"));
        assertEquals(takimSayisi * 15, sayi("SELECT COUNT(*) FROM KadroSecimi WHERE hafta_id = ?", sonrakiHafta));
        assertEquals(1, sayi("SELECT COUNT(*) FROM KadroSecimi WHERE takim_id = ? AND hafta_id = ? AND oyuncu_id = ?",
                takim2, sonrakiHafta, giren), "kopya, kilitten once biten transferi icerir");
        assertEquals(1, sayi("SELECT transfer_hakki FROM FanteziTakim WHERE takim_id = ?", takim1), "+1 ucretsiz transfer hakki");
        assertEquals(0, sayi("SELECT COUNT(*) FROM FanteziTakim WHERE transfer_hakki > 5"));
    }

    @Test @Order(62)
    void transferKilidi_eskiHaftaninFormuylaIslemGeriAlinir() {
        int cikan = mevkidekiKadroOyuncusu(takim1, "OS", true);
        Map<String, Object> once = takimSatiri(takim1);
        int transferler = sayi("SELECT COUNT(*) FROM Transfer WHERE takim_id = ?", takim1);
        ret(() -> transfer.transferYap(menajer1, acikHafta, cikan, alinabilir(takim1, "OS", false)), "kilitlendi");
        assertEquals(once, takimSatiri(takim1));
        assertEquals(transferler, sayi("SELECT COUNT(*) FROM Transfer WHERE takim_id = ?", takim1));
    }

    // ================================================================= F. mac sonucu girisi (transaction 6) ve fikstur

    private int planlananMac() {
        return sayi("SELECT MIN(mac_id) FROM Mac WHERE hafta_id = ? AND durum = 'PLANLANDI'", acikHafta);
    }

    private List<MacServisi.KadroGirdisi> varsayilanKadro(int macId) {
        Map<String, Object> m = mac.mac(macId);
        List<MacServisi.KadroGirdisi> k = new ArrayList<>();
        for (String t : List.of("ev_kulup_id", "dep_kulup_id")) {
            List<Map<String, Object>> oyuncular = mac.kulupOyunculari(Db.i(m.get(t)));
            Set<Integer> ilk = MacServisi.varsayilanIlk11(oyuncular);
            ilk.forEach(id -> k.add(new MacServisi.KadroGirdisi(id, true, 90)));
        }
        return k;
    }

    private int macOyuncusu(int macId, String taraf, String mevki) {
        Map<String, Object> m = mac.mac(macId);
        List<Map<String, Object>> oyuncular = mac.kulupOyunculari(Db.i(m.get("EV".equals(taraf) ? "ev_kulup_id" : "dep_kulup_id")));
        Set<Integer> ilk = MacServisi.varsayilanIlk11(oyuncular);
        return oyuncular.stream().map(o -> Db.i(o.get("oyuncu_id"))).filter(ilk::contains)
                .filter(id -> mevki.equals(db.tek(Rol.YONETICI, "SELECT mevki FROM Oyuncu WHERE oyuncu_id = ?", id).get("mevki")))
                .findFirst().orElseThrow();
    }

    @Test @Order(70)
    void mac_hataliSkorTumKaydiGeriAlir() {
        int m = planlananMac();
        ret(() -> mac.macSonucuGir(m, true), "ROLLBACK");
        assertEquals("PLANLANDI", mac.mac(m).get("durum"));
        assertEquals(0, sayi("SELECT COUNT(*) FROM Olay WHERE mac_id = ?", m));
        assertEquals(0, sayi("SELECT COUNT(*) FROM MacKadrosu WHERE mac_id = ?", m));
    }

    @Test @Order(71)
    void macElle_skorGolOlaylariylaTutmazsaRollback() {
        int m = planlananMac();
        ret(() -> mac.macSonucuElle(m, 1, 0, varsayilanKadro(m), List.of()), "skorla tutmuyor");
        assertEquals(0, sayi("SELECT COUNT(*) FROM MacKadrosu WHERE mac_id = ?", m));
    }

    @Test @Order(72)
    void macElle_kadrodaOlmayanOyuncuyaOlayRollback() {
        int m = planlananMac();
        int yedek = mac.kulupOyunculari(Db.i(mac.mac(m).get("ev_kulup_id"))).stream().map(o -> Db.i(o.get("oyuncu_id")))
                .filter(id -> varsayilanKadro(m).stream().noneMatch(k -> k.oyuncu() == id)).findFirst().orElseThrow();
        List<MacServisi.OlayGirdisi> olay = List.of(new MacServisi.OlayGirdisi(30, yedek, "KART", null, "SARI", false, null));
        ret(() -> mac.macSonucuElle(m, 0, 0, varsayilanKadro(m), olay), "kadrosunda olmayan");
        assertEquals(0, sayi("SELECT COUNT(*) FROM Olay WHERE mac_id = ?", m));
    }

    @Test @Order(73)
    void macElle_eksikIlk11Reddedilir() {
        int m = planlananMac();
        List<MacServisi.KadroGirdisi> k = new ArrayList<>(varsayilanKadro(m));
        k.remove(0);
        ret(() -> mac.macSonucuElle(m, 0, 0, k, List.of()), "tam 11");
        assertEquals("PLANLANDI", mac.mac(m).get("durum"));
        assertEquals(0, sayi("SELECT COUNT(*) FROM MacKadrosu WHERE mac_id = ?", m));
    }

    @Test @Order(74)
    void macElle_gecerliSonucKadroVeOlaylar() {
        int m = planlananMac();
        int fv = macOyuncusu(m, "EV", "FV"), os = macOyuncusu(m, "EV", "OS"), df = macOyuncusu(m, "DEP", "DF");
        List<MacServisi.OlayGirdisi> olaylar = List.of(
                new MacServisi.OlayGirdisi(23, fv, "GOL", "NORMAL", null, false, os),
                new MacServisi.OlayGirdisi(55, df, "KART", null, "SARI", false, null),
                new MacServisi.OlayGirdisi(80, df, "GOL", "KENDI_KALESINE", null, false, null));
        assertEquals("2 - 0", mac.macSonucuElle(m, 2, 0, varsayilanKadro(m), olaylar));
        assertEquals("OYNANDI", mac.mac(m).get("durum"));
        assertEquals(3, sayi("SELECT COUNT(*) FROM Olay WHERE mac_id = ?", m));
        assertEquals(22, sayi("SELECT COUNT(*) FROM MacKadrosu WHERE mac_id = ?", m));
        // puan dokumu: forvet 90 dk (2) + gol (4) = 6 ve dokum toplami puana esit
        assertEquals(6, sayi("SELECT puan FROM v_oyuncu_hafta_puani WHERE oyuncu_id = ? AND hafta_id = ?", fv, acikHafta));
        assertEquals(0, sayi("""
                SELECT COUNT(*) FROM v_oyuncu_hafta_puani WHERE hafta_id = ?
                  AND puan <> p_dakika + p_gol + p_asist + p_gol_yememe + p_kurtaris + p_penalti + p_kart + p_kendi_kalesine""", acikHafta));
    }

    @Test @Order(75)
    void mac_simulasyonSkorlaTutarli() {
        int m = planlananMac();
        String skor = mac.macSonucuGir(m, false);
        Map<String, Object> s = mac.mac(m);
        assertEquals(skor, s.get("ev_skor") + " - " + s.get("dep_skor"));
    }

    @Test @Order(76)
    void mac_ertelemeVeSonucuSilme() {
        int ertelenen = planlananMac();
        mac.ertele(ertelenen);
        assertEquals("ERTELENDI", mac.mac(ertelenen).get("durum"));
        int oynanan = sayi("SELECT MAX(mac_id) FROM Mac WHERE hafta_id = ? AND durum = 'OYNANDI'", acikHafta);
        mac.sonucuSil(oynanan);
        assertEquals("PLANLANDI", mac.mac(oynanan).get("durum"));
        assertEquals(0, sayi("SELECT COUNT(*) FROM Olay WHERE mac_id = ?", oynanan));
        ret(() -> mac.sonucuSil(oynanan), "Yalnızca sonucu girilmiş");
    }

    @Test @Order(77)
    void fikstur_cakisanMacVeErtelenenMaciYenidenPlanlama() {
        Map<String, Object> m = db.tek(Rol.YONETICI, "SELECT mac_id, ev_kulup_id, dep_kulup_id FROM Mac WHERE hafta_id = ? AND durum = 'ERTELENDI' LIMIT 1", acikHafta);
        ret(() -> veri.macEkle(acikHafta, Db.i(m.get("ev_kulup_id")), Db.i(m.get("dep_kulup_id")), LocalDateTime.now()), "haftada tek maç");
        String sonuc = veri.macZamaniDegistir(Db.i(m.get("mac_id")), LocalDateTime.now().plusDays(1));
        assertTrue(sonuc.contains("yeniden planlandı"));
        assertEquals("PLANLANDI", mac.mac(Db.i(m.get("mac_id"))).get("durum"));
        assertEquals(acikHafta, Db.i(mac.mac(Db.i(m.get("mac_id"))).get("hafta_id")), "ertelenen mac turunu korur");
        mac.ertele(Db.i(m.get("mac_id")));
    }

    @Test @Order(78)
    void rol_editorFiyatVeMevkiDegistiremezFanteziOkuyamaz() {
        ret(() -> db.islem(Rol.EDITOR, null, c -> Db.guncelle(c, "UPDATE Oyuncu SET guncel_fiyat = 9.9 WHERE oyuncu_id = 1")), "yetkisi yok");
        ret(() -> db.islem(Rol.EDITOR, null, c -> Db.guncelle(c, "UPDATE Oyuncu SET mevki = 'FV' WHERE oyuncu_id = 1")), "yetkisi yok");
        ret(() -> db.tek(Rol.EDITOR, "SELECT COUNT(*) FROM KadroSecimi"), "yetkisi yok");
        // izin verilen sutun guncellenebilir
        assertEquals(1, (int) db.islem(Rol.EDITOR, null, c -> Db.guncelle(c,
                "UPDATE Oyuncu SET ad_soyad = ad_soyad WHERE oyuncu_id = 1")));
    }

    @Test @Order(69)
    void veri_gecmisiOlanOyuncuSilinemez() {
        ret(() -> veri.oyuncuSil(1), "silinemez");
    }

    @Test @Order(79)
    void macElle_rollbackSonrasiFormGirilenOlaylarlaGeriGelir() throws Exception {
        int m = planlananMac();
        Oturum ed = new Oturum(kullaniciId("editor"), "editor", "EDITOR");
        List<MacServisi.KadroGirdisi> kadroGirdisi = varsayilanKadro(m);
        var istek = post("/editor/mac/" + m + "/gir").sessionAttr("oturum", ed).param("evSkor", "1").param("depSkor", "0");
        for (MacServisi.KadroGirdisi k : kadroGirdisi) {
            istek = istek.param("dk_" + k.oyuncu(), "90").param("ilk_" + k.oyuncu(), "on");
        }
        istek = istek.param("olay_dk", "37").param("olay_tip", "KART")
                .param("olay_oyuncu", String.valueOf(kadroGirdisi.get(3).oyuncu())).param("olay_goltipi", "NORMAL")
                .param("olay_renk", "SARI").param("olay_ikinci", "false").param("olay_ilgili", "");
        String sayfa = mvc.perform(istek).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(sayfa.contains("skorla tutmuyor"), "ROLLBACK nedeni gosterilmeli");
        assertTrue(sayfa.contains("value=\"37\""), "girilen olay satiri formda geri gelmeli");
        assertEquals("PLANLANDI", mac.mac(m).get("durum"));
        assertEquals(0, sayi("SELECT COUNT(*) FROM MacKadrosu WHERE mac_id = ?", m));
    }

    // ================================================================= G. hafta kapanisi (transaction 8) ve kural 12

    @Test @Order(80)
    void haftaKapanisi_bekleyenMacVarkenReddedilir() {
        ret(() -> hafta.haftaKapat(acikHafta), "sonucu girilmemiş");
        assertEquals(0, sayi("SELECT COUNT(*) FROM TakimHaftaPuani WHERE hafta_id = ?", acikHafta));
    }

    @Test @Order(81)
    void haftaKapanisi_puanlarOlaylardanVeCezaDahil() {
        for (Map<String, Object> m : mac.maclar(acikHafta)) {
            if ("PLANLANDI".equals(m.get("durum"))) mac.macSonucuGir(Db.i(m.get("mac_id")), false);
        }
        String sonuc = hafta.haftaKapat(acikHafta);
        assertTrue(sonuc.contains("kapandı"), sonuc);
        assertEquals("TAMAMLANDI", db.tek(Rol.YONETICI, "SELECT durum FROM Hafta WHERE hafta_id = ?", acikHafta).get("durum"));
        assertEquals(sayi("SELECT COUNT(DISTINCT takim_id) FROM KadroSecimi WHERE hafta_id = ?", acikHafta),
                sayi("SELECT COUNT(*) FROM TakimHaftaPuani WHERE hafta_id = ?", acikHafta));
        // takim puani = ilk 11 (kaptan x2) + o haftanin transfer cezasi
        assertEquals(0, sayi("""
                SELECT COUNT(*) FROM TakimHaftaPuani t
                WHERE t.hafta_id = ? AND t.puan <> (SELECT SUM(d.sayilan_puan) FROM v_takim_hafta_detay d
                                                     WHERE d.takim_id = t.takim_id AND d.hafta_id = t.hafta_id)
                      + COALESCE((SELECT SUM(puan_cezasi) FROM Transfer tr WHERE tr.takim_id = t.takim_id AND tr.hafta_id = t.hafta_id), 0)""",
                acikHafta));
    }

    @Test @Order(82)
    void kural12_kapanmisHaftaDegistirilemez() {
        int m = sayi("SELECT MAX(mac_id) FROM Mac WHERE hafta_id = ? AND durum = 'OYNANDI'", acikHafta);
        ret(() -> mac.sonucuSil(m), "kural 12");
        int ertelenen = sayi("SELECT MAX(mac_id) FROM Mac WHERE hafta_id = ? AND durum = 'ERTELENDI'", acikHafta);
        ret(() -> veri.macZamaniDegistir(ertelenen, LocalDateTime.now()), "kural 12");
        ret(() -> hafta.haftaKapat(acikHafta), "Yalnızca transferleri kilitlenmiş");
        ret(() -> mac.macSonucuGir(ertelenen, false), "kural 12");
        ret(() -> mac.macSonucuElle(ertelenen, 0, 0, List.of(), List.of()), "kural 12");
        assertEquals(0, sayi("SELECT COUNT(*) FROM Olay WHERE mac_id = ?", ertelenen));
    }

    @Test @Order(83)
    void kural12_puanKurallariVeMevkilerSezonIcindeDegismez() {
        ret(() -> hafta.puanKuraliDegistir(1, "FV", "GOL", 10), "kural 12");
        ret(() -> hafta.mevkiDegistir(1, "FV"), "kural 12");
        assertEquals(4, sayi("SELECT puan FROM PuanKurali WHERE sezon_id = 1 AND mevki = 'FV' AND kural = 'GOL'"));
    }

    // ================================================================= H. analitik sorgular, indeksler, web yetkisi

    @Test @Order(90)
    void analitik_S1denS8eVeU1denU5eAnalistRoluyleCalisir() {
        Map<String, Integer> p = analitik.varsayilanlar(Rol.ANALIST);
        int sorgu = 0;
        for (AnalitikServisi.Sorgu s : analitik.sorgular()) {
            List<Map<String, Object>> sonuc = analitik.calistir(Rol.ANALIST, s.kod(), p);
            assertNotNull(sonuc, s.kod());
            if (s.kod().equals("S8")) {
                // S8'in penceresi son fiyat gunu - 28; sentetik veri 30 Kasim 2026'da bittigi icin
                // 29 Aralik 2026'dan sonra bos donebilir. Bos olmama kosulunu birebir denetle.
                int artan = sayi("""
                        SELECT COUNT(*) FROM Oyuncu o JOIN OyuncuFiyatGecmisi f ON f.oyuncu_id = o.oyuncu_id
                        WHERE o.kulup_id IS NOT NULL AND o.guncel_fiyat > f.fiyat
                          AND f.tarih = (SELECT MAX(tarih) FROM OyuncuFiyatGecmisi) - 28""");
                assertEquals(artan > 0, !sonuc.isEmpty(),
                        "S8 yalnizca son 28 gunde fiyati artan oyuncu varsa sonuc dondurur (artan: " + artan + ")");
            } else if (!s.kod().equals("S5")) assertFalse(sonuc.isEmpty(), s.kod() + " sonuc dondurmeli");
            sorgu++;
        }
        assertEquals(13, sorgu, "8 analitik + 5 indeks deneyi sorgusu");
        assertTrue(analitik.deneydeFarkliOlanlar().isEmpty(), "07_explain_sorgular.sql'deki S kopyalari 06_queries.sql ile ayni olmali");
    }

    @Test @Order(91)
    void indeks_karsilastirmasiPlandaIndeksiGosterir() {
        Map<String, Integer> p = analitik.varsayilanlar(Rol.ANALIST);
        AnalitikServisi.Karsilastirma k = analitik.karsilastir(Rol.ANALIST, "U1", p);
        assertTrue(k.indeksli().indeksler().contains("ix_thp_hafta_puan"), k.indeksli().satirlar().toString());
        assertFalse(k.indekssiz().indeksler().contains("ix_thp_hafta_puan"));
        assertTrue(k.indeksli().maliyet().compareTo(k.indekssiz().maliyet()) < 0, "indeksli plan daha ucuz");
        AnalitikServisi.Karsilastirma s2 = analitik.karsilastir(Rol.ANALIST, "S2", p);
        assertTrue(s2.indeksli().indeksler().contains("ix_kadro_hafta_oyuncu"));
        assertTrue(s2.indekssiz().tamTaramalar().contains("kadrosecimi"));
    }

    @Test @Order(92)
    void rol_analistYazamaz() {
        ret(() -> db.islem(Rol.ANALIST, null, c -> Db.guncelle(c, "UPDATE Kulup SET sehir = sehir WHERE kulup_id = 1")), "yetkisi yok");
    }

    @Test @Order(93)
    void web_menuYetkisiUrlKodlamasiylaAsilamaz() throws Exception {
        Oturum menajer = new Oturum(menajer1, "test_menajer1", "KULLANICI");
        mvc.perform(get("/yonetici/haftalar").sessionAttr("oturum", menajer)).andExpect(status().isForbidden());
        mvc.perform(get(URI.create("/%79onetici/haftalar")).sessionAttr("oturum", menajer)).andExpect(status().isForbidden());
        mvc.perform(get("/editor/maclar").sessionAttr("oturum", menajer)).andExpect(status().isForbidden());
        mvc.perform(get("/rapor").sessionAttr("oturum", menajer)).andExpect(status().isForbidden());
        Oturum analist = new Oturum(kullaniciId("analist"), "analist", "ANALIST");
        mvc.perform(get("/takim").sessionAttr("oturum", analist)).andExpect(status().isForbidden());
        mvc.perform(get("/rapor").sessionAttr("oturum", analist)).andExpect(status().isOk());
        mvc.perform(get("/takim")).andExpect(redirectedUrl("/giris"));
    }

    @Test @Order(94)
    void web_tumMenulerHataVermedenAcilir() throws Exception {
        Oturum m1 = new Oturum(menajer1, "test_menajer1", "KULLANICI");
        for (String yol : List.of("/takim", "/transfer", "/transfer?kulup=1&mevki=DF", "/ligler", "/lig/" + ozelLig, "/puanlarim",
                "/istatistik", "/oyuncu/1")) {
            mvc.perform(get(yol).sessionAttr("oturum", m1)).andExpect(status().isOk());
        }
        Oturum ed = new Oturum(kullaniciId("editor"), "editor", "EDITOR");
        for (String yol : List.of("/editor/maclar", "/editor/veri", "/editor/veri?serbest=true", "/editor/fikstur",
                "/editor/mac/" + planlanmisBaskaMac() + "/gir")) {
            mvc.perform(get(yol).sessionAttr("oturum", ed)).andExpect(status().isOk());
        }
        Oturum yon = new Oturum(kullaniciId("yonetici"), "yonetici", "YONETICI");
        for (String yol : List.of("/yonetici/haftalar", "/yonetici/kurallar", "/yonetici/mevkiler", "/yonetici/kullanicilar",
                "/rapor?s=S2&karsilastir=true")) {
            mvc.perform(get(yol).sessionAttr("oturum", yon)).andExpect(status().isOk());
        }
    }

    private int planlanmisBaskaMac() {
        return sayi("SELECT MIN(mac_id) FROM Mac WHERE durum = 'PLANLANDI'");
    }

    @Test @Order(95)
    void veriDogrulama_veriHalaKurallaraUygun() {
        // uygulama islemlerinden sonra da: kadro, transfer, ligler ve puanlar is kurallarina uyuyor
        assertEquals(0, sayi("""
                SELECT COUNT(*) FROM (SELECT ks.takim_id, ks.hafta_id FROM KadroSecimi ks JOIN Oyuncu o USING (oyuncu_id)
                    GROUP BY ks.takim_id, ks.hafta_id
                    HAVING COUNT(*) <> 15 OR COUNT(*) FILTER (WHERE ks.kaptan_mi) <> 1 OR COUNT(*) FILTER (WHERE ks.ilk11_mi) <> 11) x"""));
        assertEquals(0, sayi("SELECT COUNT(*) FROM FanteziTakim WHERE bakiye < 0 OR transfer_hakki NOT BETWEEN 0 AND 5"));
        assertEquals(0, sayi("SELECT COUNT(*) FROM Mac m JOIN Hafta h USING (hafta_id) WHERE h.durum = 'TAMAMLANDI' AND m.durum = 'PLANLANDI'"));
    }
}
