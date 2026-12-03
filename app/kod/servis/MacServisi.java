package servis;

import db.Db;
import db.IsKuraliHatasi;
import db.Rol;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;

/**
 * Mac Merkezi (veri editoru): mac sonucu, kadro ve olay girisi (transaction 6), erteleme, sonucu silme (transaction 10).
 * Sonuc iki yolla girilir: editor skoru, mac kadrosunu ve olaylari elle girer ya da demo icin
 * gercekci bir simulasyon uretir; iki yol da ayni transaction ve ayni tutarlilik denetimiyle yazar.
 * ROLLBACK nedenleri: gol olayi sayisi skorla tutmuyor, kadroda olmayan oyuncuya olay,
 * macin haftasi kapanmis (kural 12).
 */
public class MacServisi {

    /** Elle girilen mac kadrosu satiri: oyuncu, ilk 11'de mi, oynadigi dakika. */
    public record KadroGirdisi(int oyuncu, boolean ilk11, int dakika) {
    }

    /**
     * Elle girilen olay. tip: GOL, KART, DEGISIKLIK, KURTARIS, PENALTI_KURTARMA, PENALTI_KACIRMA.
     * GOL'de oyuncu golu atan, ilgili asist yapan; DEGISIKLIK'te oyuncu cikan, ilgili giren oyuncudur.
     */
    public record OlayGirdisi(int dakika, int oyuncu, String tip, String golTipi, String renk, boolean ikinciSari,
                              Integer ilgili) {
    }

    static final List<String> OLAY_TIPLERI =
            List.of("GOL", "KART", "DEGISIKLIK", "KURTARIS", "PENALTI_KURTARMA", "PENALTI_KACIRMA");

    private final Db db;
    private final Random rnd = new Random();

    public MacServisi(Db db) {
        this.db = db;
    }

    // ================================================================= okuma

    public List<Map<String, Object>> haftalar() {
        return db.liste(Rol.EDITOR, """
                SELECT h.hafta_id, h.hafta_no, h.durum, h.transfer_kapanis,
                       COUNT(m.*) FILTER (WHERE m.durum = 'PLANLANDI') AS bekleyen_mac
                FROM Hafta h LEFT JOIN Mac m ON m.hafta_id = h.hafta_id
                GROUP BY h.hafta_id ORDER BY h.hafta_no""");
    }

    public List<Map<String, Object>> maclar(int haftaId) {
        return db.liste(Rol.EDITOR, """
                SELECT m.mac_id, ev.ad AS ev, dep.ad AS deplasman, m.baslama_zamani,
                       m.ev_skor, m.dep_skor, m.durum,
                       (SELECT COUNT(*) FROM Olay o WHERE o.mac_id = m.mac_id) AS olay_sayisi
                FROM Mac m
                JOIN Kulup ev  ON ev.kulup_id = m.ev_kulup_id
                JOIN Kulup dep ON dep.kulup_id = m.dep_kulup_id
                WHERE m.hafta_id = ? ORDER BY m.baslama_zamani, m.mac_id""", haftaId);
    }

    public Map<String, Object> mac(int macId) {
        return db.tek(Rol.EDITOR, """
                SELECT m.mac_id, m.hafta_id, h.hafta_no, h.durum AS hafta_durumu, ev.ad AS ev, dep.ad AS deplasman,
                       m.ev_kulup_id, m.dep_kulup_id, m.ev_skor, m.dep_skor, m.durum, m.baslama_zamani
                FROM Mac m JOIN Hafta h ON h.hafta_id = m.hafta_id
                JOIN Kulup ev ON ev.kulup_id = m.ev_kulup_id JOIN Kulup dep ON dep.kulup_id = m.dep_kulup_id
                WHERE m.mac_id = ?""", macId);
    }

    /** Elle giris formu icin bir kulubun oyunculari (mevki ve fiyat sirasiyla). */
    public List<Map<String, Object>> kulupOyunculari(int kulupId) {
        return db.liste(Rol.EDITOR, """
                SELECT oyuncu_id, ad_soyad, mevki, guncel_fiyat FROM Oyuncu WHERE kulup_id = ?
                ORDER BY array_position(ARRAY['KL','DF','OS','FV'], mevki::text), guncel_fiyat DESC, oyuncu_id""", kulupId);
    }

    /** Formdaki varsayilan ilk 11: 1-4-4-2, mevkisinde en pahali oyuncular (editor degistirebilir). */
    public static Set<Integer> varsayilanIlk11(List<Map<String, Object>> oyuncular) {
        Map<String, Integer> kota = new HashMap<>(Map.of("KL", 1, "DF", 4, "OS", 4, "FV", 2));
        List<Map<String, Object>> sirali = new ArrayList<>(oyuncular);
        sirali.sort((a, b) -> Db.d(b.get("guncel_fiyat")).compareTo(Db.d(a.get("guncel_fiyat"))));
        Set<Integer> ilk11 = new LinkedHashSet<>();
        for (Map<String, Object> o : sirali) {
            String m = (String) o.get("mevki");
            if (kota.getOrDefault(m, 0) > 0) {
                kota.merge(m, -1, Integer::sum);
                ilk11.add(Db.i(o.get("oyuncu_id")));
            }
        }
        return ilk11;
    }

    public List<Map<String, Object>> olaylar(int macId) {
        return db.liste(Rol.EDITOR, """
                SELECT o.sira_no, o.dakika, mk.taraf, oy.ad_soyad AS oyuncu, o.olay_tipi,
                       COALESCE(g.gol_tipi, k.renk || CASE WHEN k.ikinci_sari_mi THEN ' (2. sarı)' ELSE '' END) AS ayrinti,
                       COALESCE(a.ad_soyad, gi.ad_soyad) AS ilgili_oyuncu
                FROM Olay o
                JOIN Oyuncu oy ON oy.oyuncu_id = o.oyuncu_id
                LEFT JOIN MacKadrosu mk ON mk.mac_id = o.mac_id AND mk.oyuncu_id = o.oyuncu_id
                LEFT JOIN Gol g  ON g.mac_id = o.mac_id AND g.sira_no = o.sira_no
                LEFT JOIN Kart k ON k.mac_id = o.mac_id AND k.sira_no = o.sira_no
                LEFT JOIN Degisiklik d ON d.mac_id = o.mac_id AND d.sira_no = o.sira_no
                LEFT JOIN Oyuncu a  ON a.oyuncu_id = g.asist_oyuncu_id
                LEFT JOIN Oyuncu gi ON gi.oyuncu_id = d.giren_oyuncu_id
                WHERE o.mac_id = ? ORDER BY o.sira_no""", macId);
    }

    public List<Map<String, Object>> kadro(int macId) {
        return db.liste(Rol.EDITOR, """
                SELECT mk.taraf, o.ad_soyad, o.mevki, mk.ilk11_mi, mk.dakika
                FROM MacKadrosu mk JOIN Oyuncu o ON o.oyuncu_id = mk.oyuncu_id
                WHERE mk.mac_id = ?
                ORDER BY mk.taraf DESC, mk.ilk11_mi DESC,
                         array_position(ARRAY['KL','DF','OS','FV'], o.mevki::text)""", macId);
    }

    // ================================================================= transaction 6: mac sonucu girisi

    /**
     * Mac, MacKadrosu, Olay, Gol, Kart, Degisiklik tek transaction'da yazilir.
     *
     * @param hataliSkor demo: skoru bilerek bir fazla yazar; tutarlilik denetimi ROLLBACK yapar
     */
    public String macSonucuGir(int macId, boolean hataliSkor) {
        return db.islem(Rol.EDITOR, null, c -> {
            Map<String, Object> m = Db.tek(c, """
                    SELECT m.ev_kulup_id, m.dep_kulup_id, m.durum, h.durum AS hafta_durumu
                    FROM Mac m JOIN Hafta h ON h.hafta_id = m.hafta_id
                    WHERE m.mac_id = ? FOR UPDATE OF m FOR SHARE OF h""", macId);
            if (m == null) throw new IsKuraliHatasi("Maç bulunamadı.");
            haftaYazilabilir((String) m.get("hafta_durumu"));
            if (!"PLANLANDI".equals(m.get("durum"))) throw new IsKuraliHatasi("Bu maçın sonucu zaten girilmiş ya da maç ertelenmiş.");

            List<Map<String, Object>> evOyuncu = oyuncular(c, Db.i(m.get("ev_kulup_id")));
            List<Map<String, Object>> depOyuncu = oyuncular(c, Db.i(m.get("dep_kulup_id")));
            for (List<Map<String, Object>> l : List.of(evOyuncu, depOyuncu)) {
                Map<String, Long> say = new HashMap<>();
                l.forEach(o -> say.merge((String) o.get("mevki"), 1L, Long::sum));
                if (say.getOrDefault("KL", 0L) < 1 || say.getOrDefault("DF", 0L) < 4 || say.getOrDefault("OS", 0L) < 5
                        || say.getOrDefault("FV", 0L) < 3 || l.size() < 14) {
                    throw new IsKuraliHatasi("Kulüplerden birinin kadrosu simülasyon için yetersiz; sonucu elle girin.");
                }
            }
            Simulasyon s = new Simulasyon(rnd, evOyuncu, depOyuncu);
            s.oynat();

            List<Object[]> kadro = new ArrayList<>();
            s.aralik.forEach((pid, a) -> kadro.add(new Object[]{macId, pid, s.taraf.get(pid), s.ilk11.contains(pid), a[1] - a[0]}));
            Db.toplu(c, "INSERT INTO MacKadrosu (mac_id, oyuncu_id, taraf, ilk11_mi, dakika) VALUES (?, ?, ?, ?, ?)", kadro);

            List<Object[]> olay = new ArrayList<>(), gol = new ArrayList<>(), kart = new ArrayList<>(), deg = new ArrayList<>();
            int sira = 0;
            for (Simulasyon.Olay o : s.olaylar) {
                sira++;
                olay.add(new Object[]{macId, sira, o.dakika(), o.oyuncu(), o.tip()});
                switch (o.tip()) {
                    case "GOL" -> gol.add(new Object[]{macId, sira, o.ek(), o.ilgili()});
                    case "KART" -> kart.add(new Object[]{macId, sira, o.ek(), o.ilgili() != null});
                    case "DEGISIKLIK" -> deg.add(new Object[]{macId, sira, o.ilgili()});
                    default -> { }
                }
            }
            Db.toplu(c, "INSERT INTO Olay (mac_id, sira_no, dakika, oyuncu_id, olay_tipi) VALUES (?, ?, ?, ?, ?)", olay);
            Db.toplu(c, "INSERT INTO Gol (mac_id, sira_no, gol_tipi, asist_oyuncu_id) VALUES (?, ?, ?, ?)", gol);
            Db.toplu(c, "INSERT INTO Kart (mac_id, sira_no, renk, ikinci_sari_mi) VALUES (?, ?, ?, ?)", kart);
            Db.toplu(c, "INSERT INTO Degisiklik (mac_id, sira_no, giren_oyuncu_id) VALUES (?, ?, ?)", deg);

            int ev = s.skor[0] + (hataliSkor ? 1 : 0), dep = s.skor[1];
            Db.guncelle(c, "UPDATE Mac SET ev_skor = ?, dep_skor = ?, durum = 'OYNANDI' WHERE mac_id = ?", ev, dep, macId);

            tutarlilikDenetimi(c, macId);
            return ev + " - " + dep;
        });
    }

    /**
     * Elle sonuc girisi: editorun girdigi skor, mac kadrosu ve olaylar ayni transaction'da yazilir.
     * Tek satira bakan kurallar burada, skor-gol ve olay-kadro tutarliligi yazildiktan sonra
     * veritabaninda denetlenir; herhangi biri tutmazsa tum mac kaydi ROLLBACK ile geri alinir.
     */
    public String macSonucuElle(int macId, int evSkor, int depSkor, List<KadroGirdisi> kadro, List<OlayGirdisi> olaylar) {
        if (evSkor < 0 || depSkor < 0 || evSkor > 30 || depSkor > 30) {
            throw new IsKuraliHatasi("Skor 0-30 arasında olmalı.");
        }
        return db.islem(Rol.EDITOR, null, c -> {
            Map<String, Object> m = Db.tek(c, """
                    SELECT m.ev_kulup_id, m.dep_kulup_id, m.durum, h.durum AS hafta_durumu
                    FROM Mac m JOIN Hafta h ON h.hafta_id = m.hafta_id
                    WHERE m.mac_id = ? FOR UPDATE OF m FOR SHARE OF h""", macId);
            if (m == null) throw new IsKuraliHatasi("Maç bulunamadı.");
            haftaYazilabilir((String) m.get("hafta_durumu"));
            if (!"PLANLANDI".equals(m.get("durum"))) throw new IsKuraliHatasi("Bu maçın sonucu zaten girilmiş ya da maç ertelenmiş.");

            // taraf: oyuncunun mac anindaki kulubu (ev ya da deplasman)
            int evKulup = Db.i(m.get("ev_kulup_id"));
            Map<Integer, String> taraf = new HashMap<>();
            for (Map<String, Object> o : Db.liste(c, "SELECT oyuncu_id, kulup_id FROM Oyuncu WHERE kulup_id IN (?, ?)",
                    evKulup, Db.i(m.get("dep_kulup_id")))) {
                taraf.put(Db.i(o.get("oyuncu_id")), Db.i(o.get("kulup_id")) == evKulup ? "EV" : "DEP");
            }

            Map<Integer, KadroGirdisi> kadroMap = new LinkedHashMap<>();
            Map<String, Integer> ilk11 = new HashMap<>(Map.of("EV", 0, "DEP", 0));
            for (KadroGirdisi k : kadro) {
                String t = taraf.get(k.oyuncu());
                if (t == null) throw new IsKuraliHatasi("Oyuncu " + k.oyuncu() + " bu maçtaki iki kulübün de oyuncusu değil.");
                if (k.dakika() < 0 || k.dakika() > 120) throw new IsKuraliHatasi("Oynanan dakika 0-120 arasında olmalı.");
                if (kadroMap.put(k.oyuncu(), k) != null) throw new IsKuraliHatasi("Bir oyuncu kadroya iki kez yazılamaz.");
                if (k.ilk11()) ilk11.merge(t, 1, Integer::sum);
            }
            if (ilk11.get("EV") != 11 || ilk11.get("DEP") != 11) {
                throw new IsKuraliHatasi("Her takımın ilk 11'i tam 11 oyuncu olmalı (ev " + ilk11.get("EV")
                        + ", deplasman " + ilk11.get("DEP") + ").");
            }

            List<OlayGirdisi> sirali = new ArrayList<>(olaylar);
            sirali.sort(Comparator.comparingInt(OlayGirdisi::dakika));          // sira_no dakika sirasiyla verilir
            for (OlayGirdisi o : sirali) olayKurali(o, taraf, kadroMap);

            List<Object[]> kadroSatirlari = new ArrayList<>();
            kadroMap.values().forEach(k -> kadroSatirlari.add(
                    new Object[]{macId, k.oyuncu(), taraf.get(k.oyuncu()), k.ilk11(), k.dakika()}));
            Db.toplu(c, "INSERT INTO MacKadrosu (mac_id, oyuncu_id, taraf, ilk11_mi, dakika) VALUES (?, ?, ?, ?, ?)", kadroSatirlari);

            List<Object[]> olay = new ArrayList<>(), gol = new ArrayList<>(), kart = new ArrayList<>(), deg = new ArrayList<>();
            int sira = 0;
            for (OlayGirdisi o : sirali) {
                sira++;
                olay.add(new Object[]{macId, sira, o.dakika(), o.oyuncu(), o.tip()});
                switch (o.tip()) {
                    case "GOL" -> gol.add(new Object[]{macId, sira, o.golTipi(), o.ilgili()});
                    case "KART" -> kart.add(new Object[]{macId, sira, o.renk(), o.ikinciSari()});
                    case "DEGISIKLIK" -> deg.add(new Object[]{macId, sira, o.ilgili()});
                    default -> { }
                }
            }
            Db.toplu(c, "INSERT INTO Olay (mac_id, sira_no, dakika, oyuncu_id, olay_tipi) VALUES (?, ?, ?, ?, ?)", olay);
            Db.toplu(c, "INSERT INTO Gol (mac_id, sira_no, gol_tipi, asist_oyuncu_id) VALUES (?, ?, ?, ?)", gol);
            Db.toplu(c, "INSERT INTO Kart (mac_id, sira_no, renk, ikinci_sari_mi) VALUES (?, ?, ?, ?)", kart);
            Db.toplu(c, "INSERT INTO Degisiklik (mac_id, sira_no, giren_oyuncu_id) VALUES (?, ?, ?)", deg);
            Db.guncelle(c, "UPDATE Mac SET ev_skor = ?, dep_skor = ?, durum = 'OYNANDI' WHERE mac_id = ?", evSkor, depSkor, macId);

            tutarlilikDenetimi(c, macId);                 // skor = gol olaylari; olaylar mac kadrosunda
            return evSkor + " - " + depSkor;
        });
    }

    /** Tek bir olayin kendi icindeki kurallari (olayin oyuncusunun mac kadrosunda olmasi sonra denetlenir). */
    private static void olayKurali(OlayGirdisi o, Map<Integer, String> taraf, Map<Integer, KadroGirdisi> kadro) {
        if (!OLAY_TIPLERI.contains(o.tip())) throw new IsKuraliHatasi("Bilinmeyen olay tipi: " + o.tip());
        if (o.dakika() < 0 || o.dakika() > 120) throw new IsKuraliHatasi("Olay dakikası 0-120 arasında olmalı.");
        String t = taraf.get(o.oyuncu());
        switch (o.tip()) {
            case "GOL" -> {
                if (!List.of("NORMAL", "PENALTI", "KENDI_KALESINE").contains(o.golTipi())) {
                    throw new IsKuraliHatasi("Gol tipi NORMAL, PENALTI ya da KENDI_KALESINE olmalı.");
                }
                if (o.ilgili() != null) {
                    if ("KENDI_KALESINE".equals(o.golTipi())) throw new IsKuraliHatasi("Kendi kalesine golde asist olmaz.");
                    if (o.ilgili() == o.oyuncu()) throw new IsKuraliHatasi("Oyuncu kendi golüne asist yapamaz.");
                    if (t != null && !t.equals(taraf.get(o.ilgili()))) throw new IsKuraliHatasi("Asist yapan, golü atanla aynı takımdan olmalı.");
                }
            }
            case "KART" -> {
                if (!"SARI".equals(o.renk()) && !"KIRMIZI".equals(o.renk())) throw new IsKuraliHatasi("Kart rengi SARI ya da KIRMIZI olmalı.");
                if (o.ikinciSari() && !"KIRMIZI".equals(o.renk())) throw new IsKuraliHatasi("İkinci sarıdan gelen kart kırmızıdır.");
            }
            case "DEGISIKLIK" -> {
                if (o.ilgili() == null) throw new IsKuraliHatasi("Oyuncu değişikliğinde giren oyuncu seçilmeli.");
                if (o.ilgili() == o.oyuncu()) throw new IsKuraliHatasi("Oyuncu kendisiyle değiştirilemez.");
                if (t != null && !t.equals(taraf.get(o.ilgili()))) throw new IsKuraliHatasi("Giren ve çıkan oyuncu aynı takımdan olmalı.");
                KadroGirdisi giren = kadro.get(o.ilgili());
                if (giren != null && giren.ilk11()) throw new IsKuraliHatasi("Oyuna giren oyuncu ilk 11'de olamaz.");
            }
            default -> {
                if (o.ilgili() != null) throw new IsKuraliHatasi(o.tip() + " olayında ikinci oyuncu seçilmez.");
            }
        }
    }

    /** Ara Rapor Bolum 7: skor gol olaylariyla, olaylar mac kadrosuyla tutarli olmali. */
    static void tutarlilikDenetimi(Connection c, int macId) throws SQLException {
        // Once kadro denetimi: kadroda olmayan golcunun golu skor sorgusunda sayilmaz, bu yuzden
        // skor denetimi once calisirsa yaniltici "gol olayi sayisi tutmuyor" mesaji cikar.
        Map<String, Object> disarida = Db.tek(c, """
                SELECT COUNT(*) AS n FROM (
                    SELECT oyuncu_id FROM Olay WHERE mac_id = ?
                    UNION ALL SELECT g.asist_oyuncu_id FROM Gol g WHERE g.mac_id = ? AND g.asist_oyuncu_id IS NOT NULL
                    UNION ALL SELECT d.giren_oyuncu_id FROM Degisiklik d WHERE d.mac_id = ?) x
                WHERE NOT EXISTS (SELECT 1 FROM MacKadrosu mk WHERE mk.mac_id = ? AND mk.oyuncu_id = x.oyuncu_id)""",
                macId, macId, macId, macId);
        if (Db.i(disarida.get("n")) > 0) {
            throw new IsKuraliHatasi("Maç kadrosunda olmayan oyuncuya olay girildi; işlem geri alındı.");
        }
        Map<String, Object> r = Db.tek(c, """
                SELECT m.ev_skor, m.dep_skor,
                       COUNT(g.*) FILTER (WHERE (mk.taraf = 'EV')  = (g.gol_tipi <> 'KENDI_KALESINE')) AS ev_gol,
                       COUNT(g.*) FILTER (WHERE (mk.taraf = 'DEP') = (g.gol_tipi <> 'KENDI_KALESINE')) AS dep_gol
                FROM Mac m
                LEFT JOIN Olay o        ON o.mac_id = m.mac_id
                LEFT JOIN Gol g         ON g.mac_id = o.mac_id AND g.sira_no = o.sira_no
                LEFT JOIN MacKadrosu mk ON mk.mac_id = o.mac_id AND mk.oyuncu_id = o.oyuncu_id
                WHERE m.mac_id = ? GROUP BY m.mac_id""", macId);
        if (Db.i(r.get("ev_skor")) != Db.i(r.get("ev_gol")) || Db.i(r.get("dep_skor")) != Db.i(r.get("dep_gol"))) {
            throw new IsKuraliHatasi("Gol olayı sayısı skorla tutmuyor (skor " + r.get("ev_skor") + "-" + r.get("dep_skor")
                    + ", gol olayları " + r.get("ev_gol") + "-" + r.get("dep_gol") + "). Tüm maç kaydı geri alındı (ROLLBACK).");
        }
    }

    static void haftaYazilabilir(String haftaDurumu) {
        if ("TAMAMLANDI".equals(haftaDurumu)) {
            throw new IsKuraliHatasi("Maçın haftası kapanmış; kapanmış hafta değiştirilemez (kural 12).");
        }
        if (!"KILITLI".equals(haftaDurumu)) {
            throw new IsKuraliHatasi("Maç sonucu, haftanın transferleri kilitlendikten sonra girilir (hafta durumu: " + haftaDurumu + ").");
        }
    }

    private static List<Map<String, Object>> oyuncular(Connection c, int kulupId) throws SQLException {
        return Db.liste(c, "SELECT oyuncu_id, mevki, guncel_fiyat FROM Oyuncu WHERE kulup_id = ? ORDER BY guncel_fiyat DESC", kulupId);
    }

    // ================================================================= erteleme ve sonucu silme

    /** Ertelenen mac turunu korur ve puana sayilmaz (kural 12). */
    public void ertele(int macId) {
        db.islem(Rol.EDITOR, null, c -> {
            Map<String, Object> m = Db.tek(c, """
                    SELECT m.durum, h.durum AS hafta_durumu FROM Mac m JOIN Hafta h ON h.hafta_id = m.hafta_id
                    WHERE m.mac_id = ? FOR UPDATE OF m FOR SHARE OF h""", macId);
            if (m == null) throw new IsKuraliHatasi("Maç bulunamadı.");
            if ("TAMAMLANDI".equals(m.get("hafta_durumu"))) throw new IsKuraliHatasi("Kapanmış haftadaki maç ertelenemez (kural 12).");
            if (!"PLANLANDI".equals(m.get("durum"))) throw new IsKuraliHatasi("Yalnızca oynanmamış maç ertelenebilir.");
            Db.guncelle(c, "UPDATE Mac SET durum = 'ERTELENDI' WHERE mac_id = ?", macId);
            return null;
        });
    }

    /** Hatali girilen sonucu kaldirir: olaylar (alt siniflariyla, CASCADE) ve kadro silinir. */
    public void sonucuSil(int macId) {
        db.islem(Rol.EDITOR, null, c -> {
            Map<String, Object> m = Db.tek(c, """
                    SELECT m.durum, h.durum AS hafta_durumu FROM Mac m JOIN Hafta h ON h.hafta_id = m.hafta_id
                    WHERE m.mac_id = ? FOR UPDATE OF m FOR SHARE OF h""", macId);
            if (m == null) throw new IsKuraliHatasi("Maç bulunamadı.");
            if ("TAMAMLANDI".equals(m.get("hafta_durumu"))) throw new IsKuraliHatasi("Kapanmış haftanın sonuçları silinemez (kural 12).");
            if (!"OYNANDI".equals(m.get("durum"))) throw new IsKuraliHatasi("Yalnızca sonucu girilmiş (OYNANDI) maçın sonucu silinebilir.");
            Db.guncelle(c, "DELETE FROM Olay WHERE mac_id = ?", macId);          // Gol, Kart, Degisiklik CASCADE
            Db.guncelle(c, "DELETE FROM MacKadrosu WHERE mac_id = ?", macId);
            Db.guncelle(c, "UPDATE Mac SET ev_skor = NULL, dep_skor = NULL, durum = 'PLANLANDI' WHERE mac_id = ?", macId);
            return null;
        });
    }

    // ================================================================= simulasyon

    /** datagen/generate.py'deki mac simulasyonunun Java karsiligi (oyuncu kalitesi yerine fiyat). */
    static final class Simulasyon {
        record Olay(int dakika, int oyuncu, String tip, String ek, Integer ilgili) {
        }

        final Random r;
        final Map<Integer, int[]> aralik = new LinkedHashMap<>();   // oyuncu -> [girdigi dk, ciktigi dk]
        final Map<Integer, String> taraf = new HashMap<>();
        final Map<Integer, String> mevki = new HashMap<>();
        final Map<Integer, Double> fiyat = new HashMap<>();
        final Set<Integer> ilk11 = new HashSet<>();
        final Map<String, Integer> kaleci = new HashMap<>();
        final List<Olay> olaylar = new ArrayList<>();
        final int[] skor = new int[2];
        final double[] guc = new double[2];
        final List<List<Map<String, Object>>> kulupler;

        Simulasyon(Random r, List<Map<String, Object>> ev, List<Map<String, Object>> dep) {
            this.r = r;
            this.kulupler = List.of(ev, dep);
        }

        void oynat() {
            String[] taraflar = {"EV", "DEP"};
            for (int t = 0; t < 2; t++) kadroKur(kulupler.get(t), taraflar[t], t);
            for (String t : taraflar) kartlar(t);
            skor[0] = poisson(1.45 * Math.pow(guc[0] / guc[1], 1.3));
            skor[1] = poisson(1.10 * Math.pow(guc[1] / guc[0], 1.3));
            for (int t = 0; t < 2; t++) {
                for (int g = 0; g < skor[t]; g++) gol(taraflar[t], taraflar[1 - t]);
            }
            for (int t = 0; t < 2; t++) kurtarislar(taraflar[t], taraflar[1 - t]);
            olaylar.sort(Comparator.comparingInt(Olay::dakika));
        }

        private void kadroKur(List<Map<String, Object>> pl, String tr, int t) {
            Map<String, List<Integer>> by = new HashMap<>();
            for (Map<String, Object> p : pl) {
                int id = Db.i(p.get("oyuncu_id"));
                mevki.put(id, (String) p.get("mevki"));
                fiyat.put(id, Db.d(p.get("guncel_fiyat")).doubleValue());
                by.computeIfAbsent((String) p.get("mevki"), k -> new ArrayList<>()).add(id);
            }
            int[][] dizilisler = {{4, 4, 2}, {4, 3, 3}, {4, 5, 1}, {3, 5, 2}};
            int[] d = dizilisler[r.nextInt(dizilisler.length)];
            List<Integer> xi = new ArrayList<>();
            xi.addAll(enIyi(by.get("KL"), 1, 0.2));
            xi.addAll(enIyi(by.get("DF"), d[0], 0.6));
            xi.addAll(enIyi(by.get("OS"), d[1], 0.6));
            xi.addAll(enIyi(by.get("FV"), d[2], 0.6));
            kaleci.put(tr, xi.get(0));
            for (int id : xi) {
                aralik.put(id, new int[]{0, 90});
                taraf.put(id, tr);
                ilk11.add(id);
                guc[t] += fiyat.get(id);
            }
            List<Integer> yedek = new ArrayList<>();
            for (Map<String, Object> p : pl) {
                int id = Db.i(p.get("oyuncu_id"));
                if (!xi.contains(id) && !"KL".equals(mevki.get(id))) yedek.add(id);
            }
            List<Integer> saha = new ArrayList<>(xi.subList(1, xi.size()));
            Collections.shuffle(saha, r);
            for (int cikan : saha.subList(0, 3)) {                   // 3 oyuncu degisikligi
                int dk = 46 + r.nextInt(43);
                List<Integer> aday = yedek.stream().filter(y -> !aralik.containsKey(y) && mevki.get(y).equals(mevki.get(cikan))).toList();
                if (aday.isEmpty()) aday = yedek.stream().filter(y -> !aralik.containsKey(y)).toList();
                if (aday.isEmpty()) continue;
                int giren = aday.get(r.nextInt(aday.size()));
                aralik.get(cikan)[1] = dk;
                aralik.put(giren, new int[]{dk, 90});
                taraf.put(giren, tr);
                olaylar.add(new Olay(dk, cikan, "DEGISIKLIK", null, giren));
            }
            if (r.nextDouble() < 0.06) {                              // direkt kirmizi
                List<Integer> aday = xi.subList(1, xi.size()).stream().filter(p -> aralik.get(p)[1] == 90).toList();
                if (!aday.isEmpty()) {
                    int p = aday.get(r.nextInt(aday.size())), dk = 20 + r.nextInt(70);
                    aralik.get(p)[1] = dk;
                    olaylar.add(new Olay(dk, p, "KART", "KIRMIZI", null));
                }
            }
        }

        private List<Integer> enIyi(List<Integer> liste, int n, double rotasyon) {
            List<Integer> l = new ArrayList<>(liste);
            Map<Integer, Double> skorlar = new HashMap<>();
            for (int id : l) skorlar.put(id, fiyat.get(id) + r.nextGaussian() * rotasyon);
            l.sort((a, b) -> Double.compare(skorlar.get(b), skorlar.get(a)));
            return l.subList(0, Math.min(n, l.size()));
        }

        private List<Integer> sahada(String tr, int dk) {
            List<Integer> l = new ArrayList<>();
            aralik.forEach((p, a) -> {
                if (tr.equals(taraf.get(p)) && a[0] <= dk && dk <= a[1]) l.add(p);
            });
            return l;
        }

        private Integer sec(List<Integer> adaylar, Map<String, Double> mevkiAgirlik) {
            double toplam = 0;
            double[] w = new double[adaylar.size()];
            for (int i = 0; i < w.length; i++) {
                w[i] = mevkiAgirlik.get(mevki.get(adaylar.get(i))) * fiyat.get(adaylar.get(i));
                toplam += w[i];
            }
            if (toplam <= 0) return null;
            double x = r.nextDouble() * toplam;
            for (int i = 0; i < w.length; i++) {
                x -= w[i];
                if (x <= 0) return adaylar.get(i);
            }
            return adaylar.get(w.length - 1);
        }

        private void kartlar(String tr) {
            Set<Integer> sarili = new HashSet<>();
            for (int i = poisson(1.9); i > 0; i--) {
                int dk = 5 + r.nextInt(86);
                List<Integer> aday = sahada(tr, dk).stream().filter(p -> !sarili.contains(p)).toList();
                Integer p = sec(new ArrayList<>(aday), Map.of("KL", 0.2, "DF", 3.0, "OS", 3.0, "FV", 1.5));
                if (p == null) continue;
                sarili.add(p);
                olaylar.add(new Olay(dk, p, "KART", "SARI", null));
                if (!p.equals(kaleci.get(tr)) && aralik.get(p)[1] == 90 && dk < 89 && r.nextDouble() < 0.05) {
                    int dk2 = dk + 1 + r.nextInt(90 - dk);
                    aralik.get(p)[1] = dk2;
                    olaylar.add(new Olay(dk2, p, "KART", "KIRMIZI", 1));   // ilgili != null: ikinci sari
                }
            }
        }

        private void gol(String tr, String rakip) {
            int dk = 1 + r.nextInt(90);
            double x = r.nextDouble();
            if (x < 0.03) {
                Integer p = sec(sahada(rakip, dk), Map.of("KL", 0.3, "DF", 3.0, "OS", 1.0, "FV", 0.5));
                olaylar.add(new Olay(dk, p, "GOL", "KENDI_KALESINE", null));
                return;
            }
            boolean penalti = x < 0.13;
            Integer atan = sec(sahada(tr, dk), Map.of("KL", 0.0, "DF", 0.8, "OS", 2.5, "FV", 5.0));
            Integer asist = null;
            if (!penalti && r.nextDouble() < 0.75) {
                List<Integer> aday = new ArrayList<>(sahada(tr, dk));
                aday.remove(atan);
                asist = sec(aday, Map.of("KL", 0.1, "DF", 1.5, "OS", 4.0, "FV", 2.5));
            }
            olaylar.add(new Olay(dk, atan, "GOL", penalti ? "PENALTI" : "NORMAL", asist));
        }

        private void kurtarislar(String tr, String rakip) {
            int kl = kaleci.get(tr);
            for (int i = poisson(2.6); i > 0; i--) olaylar.add(new Olay(1 + r.nextInt(90), kl, "KURTARIS", null, null));
            if (r.nextDouble() < 0.035) {
                int dk = 1 + r.nextInt(90);
                Integer atan = sec(sahada(rakip, dk), Map.of("KL", 0.0, "DF", 0.3, "OS", 2.0, "FV", 4.0));
                if (atan != null) {
                    olaylar.add(new Olay(dk, atan, "PENALTI_KACIRMA", null, null));
                    olaylar.add(new Olay(dk, kl, "PENALTI_KURTARMA", null, null));
                }
            }
        }

        private int poisson(double lam) {
            double l = Math.exp(-lam), p = 1;
            int k = 0;
            do {
                k++;
                p *= r.nextDouble();
            } while (p > l);
            return k - 1;
        }
    }
}
