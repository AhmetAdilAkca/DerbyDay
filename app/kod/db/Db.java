package db;

import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.*;
import java.util.*;

/**
 * Veri erisim katmani: JDBC ile PostgreSQL'e baglanir. ORM yoktur; tum SQL elle
 * yazilir ve PreparedStatement ile calistirilir.
 *
 * Transaction yonetimi tek bir yerde, {@link #islem} metodundadir:
 * <pre>
 *   setAutoCommit(false)            -- BEGIN
 *   set_config('app.kullanici_id')  -- satir duzeyi guvenlik (RLS) icin oturumdaki kullanici
 *   ... is adimlari ...
 *   commit()                        -- COMMIT
 *   hata olursa rollback()          -- ROLLBACK: hicbir degisiklik kalmaz
 * </pre>
 */
public class Db {

    /** Bir transaction icinde calisacak is. */
    @FunctionalInterface
    public interface Islem<T> {
        T calistir(Connection c) throws SQLException;
    }

    private final Map<Rol, DataSource> havuzlar;

    public Db(Map<Rol, DataSource> havuzlar) {
        this.havuzlar = new EnumMap<>(havuzlar);
    }

    public Connection baglan(Rol rol) throws SQLException {
        return havuzlar.get(rol).getConnection();
    }

    // ------------------------------------------------------------------ transaction

    /**
     * Isi tek bir transaction icinde calistirir.
     *
     * @param rol         baglanilacak veritabani rolu
     * @param kullaniciId RLS icin oturumdaki kullanici (null olabilir)
     */
    public <T> T islem(Rol rol, Integer kullaniciId, Islem<T> is) {
        try (Connection c = baglan(rol)) {
            c.setAutoCommit(false);                                   // BEGIN
            boolean tamamlandi = false;
            try {
                if (kullaniciId != null) {
                    tek(c, "SELECT set_config('app.kullanici_id', ?, true)", kullaniciId.toString());
                }
                T sonuc = is.calistir(c);
                c.commit();                                           // COMMIT
                tamamlandi = true;
                return sonuc;
            } catch (SQLException | RuntimeException e) {
                throw cevir(e);                                       // ROLLBACK asagida (finally)
            } finally {
                // Her hata turunde (Error dahil) ve basarisiz COMMIT'te once ROLLBACK: setAutoCommit(true)
                // acik bir transaction'i COMMIT edecegi icin yarim kalan is asla kalici olmaz.
                if (!tamamlandi) {
                    try {
                        c.rollback();                                 // ROLLBACK
                    } catch (SQLException ignored) {
                        // baglanti kopmussa transaction zaten sunucuda geri alinir
                    }
                }
                c.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw cevir(e);
        }
    }

    /** Tek bir okuma sorgusu (otomatik commit). */
    public List<Map<String, Object>> liste(Rol rol, String sql, Object... p) {
        try (Connection c = baglan(rol)) {
            return liste(c, sql, p);
        } catch (SQLException e) {
            throw cevir(e);
        }
    }

    public Map<String, Object> tek(Rol rol, String sql, Object... p) {
        List<Map<String, Object>> l = liste(rol, sql, p);
        return l.isEmpty() ? null : l.get(0);
    }

    // ------------------------------------------------------------------ baglanti uzerinde yardimcilar

    public static List<Map<String, Object>> liste(Connection c, String sql, Object... p) throws SQLException {
        try (PreparedStatement ps = hazirla(c, sql, p); ResultSet rs = ps.executeQuery()) {
            ResultSetMetaData md = rs.getMetaData();
            List<Map<String, Object>> sonuc = new ArrayList<>();
            while (rs.next()) {
                Map<String, Object> satir = new LinkedHashMap<>();
                for (int i = 1; i <= md.getColumnCount(); i++) {
                    satir.put(md.getColumnLabel(i), rs.getObject(i));
                }
                sonuc.add(satir);
            }
            return sonuc;
        }
    }

    /** Ilk satir; satir yoksa null. */
    public static Map<String, Object> tek(Connection c, String sql, Object... p) throws SQLException {
        List<Map<String, Object>> l = liste(c, sql, p);
        return l.isEmpty() ? null : l.get(0);
    }

    /** INSERT / UPDATE / DELETE: etkilenen satir sayisi. */
    public static int guncelle(Connection c, String sql, Object... p) throws SQLException {
        try (PreparedStatement ps = hazirla(c, sql, p)) {
            return ps.executeUpdate();
        }
    }

    /** Ayni SQL'i bir cok parametre satiriyla toplu (batch) calistirir. */
    public static int toplu(Connection c, String sql, List<Object[]> satirlar) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (Object[] p : satirlar) {
                parametreler(ps, p);
                ps.addBatch();
            }
            int n = 0;
            for (int x : ps.executeBatch()) n += Math.max(x, 0);
            return n;
        }
    }

    public static Array intDizi(Connection c, Collection<Integer> degerler) throws SQLException {
        return c.createArrayOf("integer", degerler.toArray());
    }

    private static PreparedStatement hazirla(Connection c, String sql, Object... p) throws SQLException {
        PreparedStatement ps = c.prepareStatement(sql);
        parametreler(ps, p);
        return ps;
    }

    private static void parametreler(PreparedStatement ps, Object[] p) throws SQLException {
        for (int i = 0; i < p.length; i++) {
            ps.setObject(i + 1, p[i]);
        }
    }

    // ------------------------------------------------------------------ tip donusumleri

    public static int i(Object o) {
        return ((Number) o).intValue();
    }

    public static BigDecimal d(Object o) {
        return o instanceof BigDecimal b ? b : new BigDecimal(o.toString());
    }

    // ------------------------------------------------------------------ hata cevirisi

    /** Veritabani hatalarini kullaniciya gosterilecek anlasilir mesajlara cevirir. */
    public static RuntimeException cevir(Exception e) {
        if (e instanceof IsKuraliHatasi h) return h;
        if (e instanceof RuntimeException r && !(e.getCause() instanceof SQLException)) return r;
        SQLException s = e instanceof SQLException se ? se : (SQLException) e.getCause();
        // Toplu (batch) INSERT hatasinda asil sunucu hatasi (kisit adi ile) zincirdeki sonraki istisnadadir
        if (s instanceof BatchUpdateException && s.getNextException() != null) s = s.getNextException();
        String durum = s.getSQLState() == null ? "" : s.getSQLState();
        String kisit = "";
        String detay = s.getMessage();
        String rutin = "";
        if (s instanceof PSQLException p && p.getServerErrorMessage() != null) {
            ServerErrorMessage m = p.getServerErrorMessage();
            kisit = m.getConstraint() == null ? "" : m.getConstraint();
            detay = m.getMessage();
            rutin = m.getRoutine() == null ? "" : m.getRoutine();
        }
        // Mesaj metinleri sunucunun lc_messages diline gore degisir (04_roles.sql uygulama rollerinde 'C' yapar);
        // bu yuzden once dilden bagimsiz alanlara (SQLSTATE, kisit adi, hatayi ureten rutin) bakilir.
        String metin = detay == null ? "" : detay;
        boolean silmeEngeli = metin.startsWith("update or delete") || metin.contains("update veya delete");
        boolean satirGuvenligi = "ExecWithCheckOptions".equals(rutin) || metin.contains("row-level security");
        String mesaj = switch (durum) {
            case "23505" -> switch (kisit) {                                 // UNIQUE
                case "kullanici_kullanici_adi_key" -> "Bu kullanıcı adı zaten alınmış.";
                case "kullanici_e_posta_key" -> "Bu e-posta ile kayıtlı bir hesap var.";
                case "fantezitakim_kullanici_id_sezon_id_key" -> "Bu sezon için zaten bir takımınız var (kural 1).";
                case "ozellig_davet_kodu_key" -> "Davet kodu çakıştı, lütfen tekrar deneyin.";
                case "liguyeligi_pkey" -> "Takımınız zaten bu ligin üyesi.";
                case "kadrosecimi_pkey" -> "Bu oyuncu zaten kadronuzda.";
                case "ligmaci_pkey", "ligmaci_lig_id_hafta_id_dep_takim_id_key" -> "Bu ligin fikstürü zaten oluşturulmuş.";
                case "oyuncufiyatgecmisi_pkey" -> "Bu günün fiyat güncellemesi zaten yapılmış.";
                case "takimhaftapuani_pkey" -> "Bu haftanın puanları zaten hesaplanmış.";
                case "ux_kadro_tek_kaptan" -> "Bir haftada yalnızca bir kaptan olabilir (kural 6).";
                default -> "Tekil olması gereken bir değer tekrarlandı (" + kisit + ").";
            };
            case "23514" -> switch (kisit) {                                 // CHECK
                case "fantezitakim_bakiye_check" -> "Bakiye yetersiz: bakiye negatif olamaz (kural 4).";
                case "fantezitakim_transfer_hakki_check" -> "Transfer hakkı 0-5 aralığında olmalı (kural 8).";
                case "oyuncu_guncel_fiyat_check", "oyuncufiyatgecmisi_fiyat_check" -> "Fiyat 4,0'ın altına inemez (kural 9).";
                default -> "Kısıt ihlali: " + kisit;
            };
            case "23503" -> kisit.startsWith("ligmaci_")                    // FOREIGN KEY
                    ? "H2H fikstürü oluşturulmuş ligden ayrılamazsınız (kural 11)."
                    : silmeEngeli
                    ? "Bu kayda bağlı kayıtlar olduğu için silinemez (ON DELETE RESTRICT: " + kisit + ")."
                    : "Başvurulan kayıt bulunamadı (" + kisit + ").";
            case "23502" -> "Zorunlu bir alan boş bırakıldı: " + detay;     // NOT NULL
            case "22001", "22003" -> "Değer izin verilen uzunluk ya da aralığın dışında: " + detay;
            case "42501" -> satirGuvenligi
                    ? "Yalnızca kendi takımınızda işlem yapabilirsiniz (satır düzeyi güvenlik)."
                    : "Bu işlem için veritabanı rolünüzün yetkisi yok: " + detay;
            case "40P01", "40001" -> "İşlem eşzamanlı başka bir işlemle çakıştı ve geri alındı; lütfen tekrar deneyin.";
            case "25006" -> "Salt okunur transaction içinde yazma yapılamaz.";
            default -> "Veritabanı hatası: " + detay;
        };
        return new IsKuraliHatasi(mesaj, s);
    }
}
