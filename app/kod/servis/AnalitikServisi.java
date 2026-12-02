package servis;

import db.Db;
import db.IsKuraliHatasi;
import db.Rol;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Istatistikler ve Raporlar menuleri.
 * <ul>
 *   <li>S1-S8 analitik sorgulari tek kaynaktan, db/06_queries.sql dosyasindan okunur.</li>
 *   <li>U1-U5 indeks deneyi sorgulari ve her sorgunun hizlandirmasi beklenen indeksler
 *       db/07_explain_sorgular.sql dosyasindan okunur.</li>
 * </ul>
 * Maven iki dosyayi da derleme sirasinda uygulamaya kopyalar. psql degiskenleri
 * (:sezon, :hafta, :lig, :h2h_lig) PreparedStatement '?' parametrelerine cevrilir.
 */
public class AnalitikServisi {

    /** Bir sorgu; indeksler: 07_explain_sorgular.sql'de sorgunun yanina yazilan, hizlandirmasi beklenen indeksler. */
    public record Sorgu(String kod, String baslik, String aciklama, String sql, List<String> parametreler,
                        String indeksler) {
        public boolean analitik() {
            return kod.startsWith("S");
        }
    }

    /** EXPLAIN ANALYZE ciktisi ve ozeti: ust dugumun tahmini maliyeti, gercek sure, kullanilan indeksler. */
    public record Plan(List<String> satirlar, BigDecimal maliyet, BigDecimal sureMs,
                       Set<String> indeksler, Set<String> tamTaramalar) {
    }

    /** Ayni sorgunun indeksli ve indeks taramalari kapali planlari. */
    public record Karsilastirma(Plan indeksli, Plan indekssiz) {
        public String sureOrani() {
            return oran(indekssiz.sureMs(), indeksli.sureMs());
        }

        public String maliyetOrani() {
            return oran(indekssiz.maliyet(), indeksli.maliyet());
        }

        private static String oran(BigDecimal once, BigDecimal sonra) {
            if (once == null || sonra == null || sonra.signum() == 0) return "-";
            BigDecimal x = once.divide(sonra, 2, RoundingMode.HALF_UP);
            return (x.compareTo(BigDecimal.TEN) >= 0 ? x.setScale(0, RoundingMode.HALF_UP) : x.setScale(1, RoundingMode.HALF_UP))
                    .toPlainString().replace('.', ',') + "×";
        }
    }

    private static final Pattern PARAM = Pattern.compile("(?<!:):(sezon|hafta|lig|h2h_lig)\\b");
    private static final Pattern BASLIK = Pattern.compile("^\\\\echo '== (S\\d) (.*)'$");
    private static final Pattern DENEY = Pattern.compile("^\\\\q?echo '### ([SU]\\d) (.*?)\\s*(?:\\[(.*)])?'$");
    private static final Pattern MALIYET = Pattern.compile("cost=[\\d.]+\\.\\.([\\d.]+)");
    private static final Pattern SURE = Pattern.compile("^Execution Time: ([\\d.]+) ms");
    private static final Pattern INDEKS =
            Pattern.compile("(?:Index Scan|Index Only Scan|Bitmap Index Scan)(?: Backward)? (?:using|on) (\\w+)");
    private static final Pattern TAM_TARAMA = Pattern.compile("Seq Scan on (\\w+)");

    /** Indekssiz plan icin kapatilan planlayici ayarlari (yalnizca o transaction icin: SET LOCAL). */
    static final List<String> INDEKS_AYARLARI = List.of("enable_indexscan", "enable_bitmapscan", "enable_indexonlyscan");

    private final Db db;
    private final Map<String, Sorgu> sorgular = new LinkedHashMap<>();
    private final Set<String> deneydeFarkliOlanlar = new TreeSet<>();

    public AnalitikServisi(Db db, InputStream sorguDosyasi, InputStream deneyDosyasi) {
        this.db = db;
        ayristir(oku(sorguDosyasi, "06_queries.sql"));
        if (sorgular.size() != 8) {
            throw new IllegalStateException("06_queries.sql icinde 8 sorgu bekleniyordu, bulunan: " + sorgular.keySet());
        }
        deneyleriAyristir(oku(deneyDosyasi, "07_explain_sorgular.sql"));
    }

    private static String oku(InputStream in, String ad) {
        try (in) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
        } catch (IOException e) {
            throw new IllegalStateException(ad + " okunamadi", e);
        }
    }

    /** 06_queries.sql'i "\echo '== Sx ...'" satirlarina gore bloklara ayirir. */
    private void ayristir(String metin) {
        String[] satirlar = metin.split("\n");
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
            String acik = String.join(" ", sonAciklama.subList(Math.min(1, sonAciklama.size()), sonAciklama.size()));
            sonAciklama = new ArrayList<>();
            String[] hazir = parametreli(sql.toString());
            sorgular.put(m.group(1), new Sorgu(m.group(1), m.group(2), acik, hazir[0], liste(hazir[1]), ""));
            aciklama.clear();
        }
    }

    /**
     * 07_explain_sorgular.sql: "\echo '### Kod Baslik [indeksler]'" + EXPLAIN satiri + sorgu (bos satira kadar).
     * U sorgulari eklenir; S sorgularina yalnizca beklenen indeksler islenir (SQL 06_queries.sql'den gelir).
     */
    private void deneyleriAyristir(String metin) {
        String[] satirlar = metin.split("\n");
        String aciklama = "";
        for (int i = 0; i < satirlar.length; i++) {
            String s = satirlar[i].trim();
            if (s.startsWith("-- ---")) {
                aciklama = "";
                continue;
            }
            if (s.startsWith("-- ")) {
                aciklama = s.substring(3).trim();
                continue;
            }
            Matcher m = DENEY.matcher(s);
            if (!m.matches()) continue;
            StringBuilder sql = new StringBuilder();
            int j = i + 1;
            for (; j < satirlar.length && !satirlar[j].isBlank(); j++) {
                if (!satirlar[j].trim().startsWith("EXPLAIN")) sql.append(satirlar[j]).append('\n');
            }
            i = j - 1;
            String kod = m.group(1);
            String indeks = m.group(3) == null ? "" : m.group(3).trim();
            String[] hazir = parametreli(sql.toString());
            Sorgu mevcut = sorgular.get(kod);
            if (mevcut != null) {
                if (!bosluksuz(mevcut.sql()).equals(bosluksuz(hazir[0]))) deneydeFarkliOlanlar.add(kod);
                sorgular.put(kod, new Sorgu(kod, mevcut.baslik(), mevcut.aciklama(), mevcut.sql(), mevcut.parametreler(), indeks));
            } else if (kod.startsWith("U")) {
                sorgular.put(kod, new Sorgu(kod, m.group(2).trim(), aciklama, hazir[0], liste(hazir[1]), indeks));
            }
            aciklama = "";
        }
    }

    /** psql :degisken -> ?; donen dizi: [sql, virgulle ayrilmis parametre adlari]. */
    private static String[] parametreli(String govde) {
        String g = govde.trim();
        if (g.endsWith(";")) g = g.substring(0, g.length() - 1);
        List<String> params = new ArrayList<>();
        Matcher pm = PARAM.matcher(g);
        StringBuilder hazir = new StringBuilder();
        while (pm.find()) {
            params.add(pm.group(1));
            pm.appendReplacement(hazir, "?");
        }
        pm.appendTail(hazir);
        return new String[]{hazir.toString(), String.join(",", params)};
    }

    private static List<String> liste(String virgullu) {
        return virgullu.isEmpty() ? List.of() : List.of(virgullu.split(","));
    }

    private static String bosluksuz(String sql) {
        return sql.replaceAll("--[^\n]*", "").replaceAll("\\s+", " ").trim();
    }

    // ================================================================= sorgular

    public Collection<Sorgu> sorgular() {
        return sorgular.values();
    }

    /** 07_explain_sorgular.sql'deki kopyasi 06_queries.sql'den farkli olan S sorgulari (bos olmali). */
    public Set<String> deneydeFarkliOlanlar() {
        return Collections.unmodifiableSet(deneydeFarkliOlanlar);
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

    // ================================================================= sorgu plani ve indeks etkisi

    /**
     * EXPLAIN (ANALYZE, COSTS, BUFFERS): sorgu plani ve gercek calisma suresi. Salt okunur bir
     * transaction'da calisir. indekssiz = true ise planlayicinin indeks taramalari yalnizca bu
     * transaction icin kapatilir (SET LOCAL enable_indexscan / enable_bitmapscan / enable_indexonlyscan = off);
     * indeksler silinmez, transaction bitince ayarlar eski haline doner.
     */
    public Plan plan(Rol rol, String kod, Map<String, Integer> degerler, boolean indekssiz) {
        Sorgu s = sorgu(kod);
        Object[] p = degerler(s, degerler);
        return db.islem(rol, null, c -> {
            Db.guncelle(c, "SET TRANSACTION READ ONLY");
            if (indekssiz) {
                for (String ayar : INDEKS_AYARLARI) Db.tek(c, "SELECT set_config(?, 'off', true)", ayar);
            }
            List<String> satirlar = new ArrayList<>();
            for (Map<String, Object> r : Db.liste(c, "EXPLAIN (ANALYZE, COSTS, BUFFERS) " + s.sql(), p)) {
                satirlar.add(String.valueOf(r.values().iterator().next()));
            }
            return ozetle(satirlar);
        });
    }

    /** Ayni sorgu once indeks taramalari kapali, sonra normal (indeksli) calistirilir. */
    public Karsilastirma karsilastir(Rol rol, String kod, Map<String, Integer> degerler) {
        Plan indekssiz = plan(rol, kod, degerler, true);
        Plan indeksli = plan(rol, kod, degerler, false);
        return new Karsilastirma(indeksli, indekssiz);
    }

    static Plan ozetle(List<String> satirlar) {
        BigDecimal maliyet = null, sure = null;
        Set<String> indeksler = new LinkedHashSet<>(), tam = new LinkedHashSet<>();
        for (String s : satirlar) {
            Matcher m = MALIYET.matcher(s);
            if (maliyet == null && m.find()) maliyet = new BigDecimal(m.group(1));
            m = SURE.matcher(s.trim());
            if (m.find()) sure = new BigDecimal(m.group(1));
            m = INDEKS.matcher(s);
            while (m.find()) indeksler.add(m.group(1));
            m = TAM_TARAMA.matcher(s);
            while (m.find()) tam.add(m.group(1));
        }
        return new Plan(satirlar, maliyet, sure, indeksler, tam);
    }

    private static Object[] degerler(Sorgu s, Map<String, Integer> d) {
        return s.parametreler().stream().map(d::get).toArray();
    }
}
