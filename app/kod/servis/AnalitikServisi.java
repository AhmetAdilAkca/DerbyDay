package servis;

import db.Db;
import db.IsKuraliHatasi;
import db.Rol;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Istatistikler ve Raporlar menuleri: S1-S8 analitik sorgulari.
 *
 * Sorgular tek bir kaynaktan, db/06_queries.sql dosyasindan okunur (Maven bu
 * dosyayi derleme sirasinda uygulamaya kopyalar). psql degiskenleri
 * (:sezon, :hafta, :lig, :h2h_lig) PreparedStatement '?' parametrelerine cevrilir.
 */
public class AnalitikServisi {

    public record Sorgu(String kod, String baslik, String aciklama, String sql, List<String> parametreler) {
    }

    private static final Pattern PARAM = Pattern.compile("(?<!:):(sezon|hafta|lig|h2h_lig)\\b");
    private static final Pattern BASLIK = Pattern.compile("^\\\\echo '== (S\\d) (.*)'$");

    private final Db db;
    private final Map<String, Sorgu> sorgular = new LinkedHashMap<>();

    public AnalitikServisi(Db db, InputStream sorguDosyasi) {
        this.db = db;
        try (sorguDosyasi) {
            ayristir(new String(sorguDosyasi.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("06_queries.sql okunamadi", e);
        }
    }

    /** 06_queries.sql'i "\echo '== Sx ...'" satirlarina gore bloklara ayirir. */
    private void ayristir(String metin) {
        String[] satirlar = metin.replace("\r", "").split("\n");
        List<String> aciklama = new ArrayList<>();
        List<String> sonAciklama = new ArrayList<>();
        for (int i = 0; i < satirlar.length; i++) {
            String s = satirlar[i];
            if (s.startsWith("-- ---")) {                 // aciklama blogu iki ayirici arasindadir
                if (!aciklama.isEmpty()) sonAciklama = new ArrayList<>(aciklama);
                aciklama.clear();
                continue;
            }
            if (s.startsWith("-- ")) {
                aciklama.add(s.substring(3).trim());
                continue;
            }
            Matcher m = BASLIK.matcher(s.trim());
            if (!m.matches()) continue;
            StringBuilder sql = new StringBuilder();
            int j = i + 1;
            for (; j < satirlar.length && !satirlar[j].startsWith("-- ---"); j++) {
                sql.append(satirlar[j]).append('\n');
            }
            i = j - 1;
            String govde = sql.toString().trim();
            if (govde.endsWith(";")) govde = govde.substring(0, govde.length() - 1);
            List<String> params = new ArrayList<>();
            Matcher pm = PARAM.matcher(govde);
            StringBuilder hazir = new StringBuilder();
            while (pm.find()) {
                params.add(pm.group(1));
                pm.appendReplacement(hazir, "?");
            }
            pm.appendTail(hazir);
            String acik = String.join(" ", sonAciklama.subList(Math.min(1, sonAciklama.size()), sonAciklama.size()));
            sonAciklama = new ArrayList<>();
            sorgular.put(m.group(1), new Sorgu(m.group(1), m.group(2), acik, hazir.toString(), params));
            aciklama.clear();
        }
        if (sorgular.size() != 8) {
            throw new IllegalStateException("06_queries.sql icinde 8 sorgu bekleniyordu, bulunan: " + sorgular.keySet());
        }
    }

    public Collection<Sorgu> sorgular() {
        return sorgular.values();
    }

    public Sorgu sorgu(String kod) {
        Sorgu s = sorgular.get(kod);
        if (s == null) throw new IsKuraliHatasi("Bilinmeyen sorgu: " + kod);
        return s;
    }

    /** Varsayilan parametreler: guncel sezon, son tamamlanan hafta, demo ligleri. */
    public Map<String, Integer> varsayilanlar(Rol rol) {
        Map<String, Object> r = db.tek(rol, """
                SELECT (SELECT sezon_id FROM Sezon ORDER BY baslangic_tarihi DESC LIMIT 1) AS sezon,
                       (SELECT COALESCE(MAX(hafta_no), 1) FROM Hafta WHERE durum = 'TAMAMLANDI') AS hafta,
                       (SELECT lig_id FROM Lig WHERE ad = 'Kampüs Ligi' LIMIT 1) AS lig,
                       (SELECT lig_id FROM OzelLig WHERE lig_formati = 'H2H'
                        ORDER BY (lig_id = (SELECT lig_id FROM Lig WHERE ad = 'TOBB H2H Ligi' LIMIT 1)) DESC, lig_id
                        LIMIT 1) AS h2h_lig""");
        Map<String, Integer> v = new HashMap<>();
        r.forEach((k, o) -> v.put(k, o == null ? 0 : Db.i(o)));
        return v;
    }

    public List<Map<String, Object>> calistir(Rol rol, String kod, Map<String, Integer> degerler) {
        Sorgu s = sorgu(kod);
        return db.liste(rol, s.sql(), degerler(s, degerler));
    }

    /** EXPLAIN ANALYZE ciktisi: sorgu plani ve gercek calisma suresi. */
    public List<String> plan(Rol rol, String kod, Map<String, Integer> degerler) {
        Sorgu s = sorgu(kod);
        List<String> satirlar = new ArrayList<>();
        for (Map<String, Object> r : db.liste(rol, "EXPLAIN (ANALYZE, COSTS, BUFFERS) " + s.sql(), degerler(s, degerler))) {
            satirlar.add(String.valueOf(r.values().iterator().next()));
        }
        return satirlar;
    }

    private static Object[] degerler(Sorgu s, Map<String, Integer> d) {
        return s.parametreler().stream().map(d::get).toArray();
    }
}
