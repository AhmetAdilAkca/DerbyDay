package web;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import db.Db;
import servis.HaftaServisi;

import java.time.LocalDateTime;

/** Yonetici menuleri: Hafta Yonetimi, puan kurallari, oyuncu mevkileri, kullanicilar (dd_yonetici rolu). */
@Controller
@RequestMapping("/yonetici")
@Yetki("YONETICI")
public class YoneticiDenetleyici {

    private final HaftaServisi hafta;
    private final Zamanlayici zamanlayici;

    public YoneticiDenetleyici(HaftaServisi hafta, Zamanlayici zamanlayici) {
        this.hafta = hafta;
        this.zamanlayici = zamanlayici;
    }

    @GetMapping("/haftalar")
    public String haftalar(Model model) {
        model.addAttribute("haftalar", hafta.haftalar());
        model.addAttribute("fiyat", hafta.fiyatDurumu());
        model.addAttribute("zamanlayici", zamanlayici);
        return "yonetici_haftalar";
    }

    @PostMapping("/kilit")
    public String kilit(RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/yonetici/haftalar", hafta::transferKilidi);
    }

    @PostMapping("/kapat/{id}")
    public String kapat(@PathVariable int id, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/yonetici/haftalar", () -> hafta.haftaKapat(id));
    }

    @PostMapping("/fiyat")
    public String fiyat(@RequestParam(required = false, defaultValue = "false") boolean hepsi, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/yonetici/haftalar", () -> {
            if (!hepsi) return hafta.geceFiyatGuncellemesi();
            String m = hafta.bekleyenGeceleriIsle();
            return m != null ? m : "İşlenecek gece yok; fiyatlar güncel.";
        });
    }

    @PostMapping("/kapanis/{id}")
    public String kapanis(@PathVariable int id,
                          @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime zaman,
                          RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/yonetici/haftalar", () -> {
            hafta.kapanisDegistir(id, zaman);
            return "Transfer kapanışı " + zaman + " olarak güncellendi.";
        });
    }

    @GetMapping("/kurallar")
    public String kurallar(Model model) {
        model.addAttribute("kurallar", hafta.puanKurallari());
        return "yonetici_kurallar";
    }

    @PostMapping("/kurallar")
    public String kuralDegistir(@RequestParam int sezonId, @RequestParam String mevki, @RequestParam String kural,
                                @RequestParam int puan, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/yonetici/kurallar", () -> {
            hafta.puanKuraliDegistir(sezonId, mevki, kural, puan);
            return "Kural güncellendi.";
        });
    }

    @GetMapping("/mevkiler")
    public String mevkiler(@RequestParam(required = false) Integer kulup, Model model) {
        var kulupler = hafta.kulupler();
        Integer secili = kulup != null ? kulup : (kulupler.isEmpty() ? null : Db.i(kulupler.get(0).get("kulup_id")));
        model.addAttribute("kulupler", kulupler);
        model.addAttribute("secili", secili);
        model.addAttribute("oyuncular", hafta.oyuncuMevkileri(secili));
        return "yonetici_mevkiler";
    }

    @PostMapping("/mevkiler/{id}")
    public String mevkiDegistir(@PathVariable int id, @RequestParam String mevki,
                                @RequestParam(required = false) Integer geri, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/yonetici/mevkiler" + (geri == null ? "" : "?kulup=" + geri), () -> {
            hafta.mevkiDegistir(id, mevki);
            return "Oyuncunun mevkii " + mevki + " yapıldı.";
        });
    }

    @GetMapping("/kullanicilar")
    public String kullanicilar(@RequestParam(required = false, defaultValue = "") String ara, Model model) {
        model.addAttribute("ara", ara);
        model.addAttribute("kullanicilar", hafta.kullanicilar(ara));
        return "yonetici_kullanicilar";
    }

    @PostMapping("/kullanicilar/{id}")
    public String hesapTuru(@PathVariable int id, @RequestParam String hesapTuru, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/yonetici/kullanicilar", () -> {
            hafta.hesapTuruDegistir(id, hesapTuru);
            return "Hesap türü " + hesapTuru + " yapıldı (kullanıcı yeniden giriş yapınca geçerli olur).";
        });
    }
}
