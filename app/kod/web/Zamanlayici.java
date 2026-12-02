package web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import servis.HaftaServisi;

/**
 * Zamanlanmis gorevler (Ara Rapor Bolum 7: "Baslatan: zamanlanmis gorev ya da yonetici").
 * Ikisi de HaftaServisi'ndeki ayni transaction'lari dd_yonetici rolüyle calistirir; hata olursa
 * transaction geri alinir ve bir sonraki calismada yeniden denenir.
 * <ul>
 *   <li>Gece fiyat guncellemesi: her gece 00:05'te ve uygulama acilisinda, bitmis ama islenmemis
 *       gunler sirayla islenir (derbyday.zamanlayici.fiyat, varsayilan acik).</li>
 *   <li>Transfer kilidi: her dakika, transfer kapanisi gecmis acik hafta kilitlenir ve sonraki haftanin
 *       transfer donemi acilir (derbyday.zamanlayici.transfer-kilidi). Demo verisi gecmis bir takvime
 *       gore uretildigi icin varsayilan olarak kapalidir; kilit Hafta Yonetimi'nden elle yapilir.</li>
 * </ul>
 */
@Component
public class Zamanlayici {

    private static final Logger LOG = LoggerFactory.getLogger(Zamanlayici.class);

    private final HaftaServisi hafta;
    private final boolean fiyat;
    private final boolean kilit;

    public Zamanlayici(HaftaServisi hafta,
                       @Value("${derbyday.zamanlayici.fiyat:true}") boolean fiyat,
                       @Value("${derbyday.zamanlayici.transfer-kilidi:false}") boolean kilit) {
        this.hafta = hafta;
        this.fiyat = fiyat;
        this.kilit = kilit;
    }

    public boolean fiyat() {
        return fiyat;
    }

    public boolean kilit() {
        return kilit;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void acilis() {
        if (fiyat) bekleyenGeceler();
    }

    @Scheduled(cron = "0 5 0 * * *")
    public void gece() {
        if (fiyat) bekleyenGeceler();
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 10_000)
    public void transferKapanisi() {
        if (!kilit) return;
        try {
            String m = hafta.transferKilidi(true);
            if (m != null) LOG.info("Zamanlanmis gorev (transfer kilidi): {}", m);
        } catch (RuntimeException e) {
            LOG.warn("Zamanlanmis transfer kilidi geri alindi: {}", e.getMessage());
        }
    }

    private void bekleyenGeceler() {
        try {
            String m = hafta.bekleyenGeceleriIsle();
            if (m != null) LOG.info("Zamanlanmis gorev (gece fiyat guncellemesi): {}", m);
        } catch (RuntimeException e) {
            LOG.warn("Zamanlanmis gece fiyat guncellemesi geri alindi: {}", e.getMessage());
        }
    }
}
