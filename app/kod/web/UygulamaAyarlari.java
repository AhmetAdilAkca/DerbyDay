package web;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import db.Db;
import db.Rol;
import servis.*;

import javax.sql.DataSource;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.Map;

/**
 * Katmanlarin birbirine baglandigi yer: her veritabani rolu icin bir baglanti havuzu,
 * veri katmani (Db) ve is katmanindaki servisler.
 */
@Configuration
public class UygulamaAyarlari implements WebMvcConfigurer {

    /** Bes rol icin bes HikariCP havuzu; uygulama kapanirken kapatilir. */
    public static class Havuzlar implements AutoCloseable {
        final Map<Rol, HikariDataSource> havuz = new EnumMap<>(Rol.class);

        Havuzlar(String url, String sifre) {
            for (Rol rol : Rol.values()) {
                HikariConfig c = new HikariConfig();
                c.setJdbcUrl(url);
                c.setUsername(rol.veritabaniRolu);
                c.setPassword(sifre);
                c.setMaximumPoolSize(rol == Rol.KULLANICI ? 8 : 3);
                c.setMinimumIdle(1);
                c.setPoolName("havuz-" + rol.veritabaniRolu);
                havuz.put(rol, new HikariDataSource(c));
            }
        }

        @Override
        public void close() {
            havuz.values().forEach(HikariDataSource::close);
        }
    }

    @Bean(destroyMethod = "close")
    public Havuzlar havuzlar(@Value("${derbyday.db.url}") String url,
                             @Value("${derbyday.db.rol-sifresi}") String sifre) {
        return new Havuzlar(url, sifre);
    }

    @Bean
    public Db db(Havuzlar h) {
        return new Db(new EnumMap<Rol, DataSource>(h.havuz));
    }

    @Bean public OturumServisi oturumServisi(Db db)     { return new OturumServisi(db); }
    @Bean public KadroServisi kadroServisi(Db db)       { return new KadroServisi(db); }
    @Bean public TransferServisi transferServisi(Db db) { return new TransferServisi(db); }
    @Bean public LigServisi ligServisi(Db db)           { return new LigServisi(db); }
    @Bean public PuanServisi puanServisi(Db db)         { return new PuanServisi(db); }
    @Bean public MacServisi macServisi(Db db)           { return new MacServisi(db); }
    @Bean public HaftaServisi haftaServisi(Db db)       { return new HaftaServisi(db); }
    @Bean public VeriServisi veriServisi(Db db)         { return new VeriServisi(db); }

    @Bean
    public AnalitikServisi analitikServisi(Db db) {
        return new AnalitikServisi(db, kaynak("/sql/06_queries.sql"), kaynak("/sql/07_explain_sorgular.sql"));
    }

    private InputStream kaynak(String yol) {
        InputStream in = getClass().getResourceAsStream(yol);
        if (in == null) {
            throw new IllegalStateException(yol + " bulunamadi (pom.xml ../db klasorundeki sorgu dosyalarini kopyalar)");
        }
        return in;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new YetkiDenetimi())
                .addPathPatterns("/**")
                .excludePathPatterns("/css/**", "/giris", "/kayit", "/error");
    }
}
