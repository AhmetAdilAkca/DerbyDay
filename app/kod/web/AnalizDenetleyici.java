package web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.SessionAttribute;
import servis.AnalitikServisi;
import servis.Oturum;

import java.util.List;
import java.util.Map;

/**
 * Istatistikler (menajer, analist): oyuncu secimine yardimci S2, S3, S4, S7, S8.
 * Raporlar (yonetici, analist): S1-S8, indeks deneyi sorgulari U1-U5, EXPLAIN ANALYZE ile
 * sorgu plani ve indeksli / indeks taramalari kapali planlarin karsilastirmasi.
 */
@Controller
public class AnalizDenetleyici {

    private static final List<String> ISTATISTIKLER = List.of("S3", "S2", "S4", "S7", "S8");

    private final AnalitikServisi analitik;

    public AnalizDenetleyici(AnalitikServisi analitik) {
        this.analitik = analitik;
    }

    @GetMapping("/istatistik")
    @Yetki({"KULLANICI", "ANALIST"})
    public String istatistik(@SessionAttribute("oturum") Oturum o,
                             @RequestParam(required = false, defaultValue = "S3") String s, Model model) {
        String kod = ISTATISTIKLER.contains(s) ? s : "S3";
        model.addAttribute("sekmeler", ISTATISTIKLER.stream().map(analitik::sorgu).toList());
        model.addAttribute("sorgu", analitik.sorgu(kod));
        model.addAttribute("sonuc", analitik.calistir(o.rol(), kod, analitik.varsayilanlar(o.rol())));
        return "istatistik";
    }

    @GetMapping("/rapor")
    @Yetki({"YONETICI", "ANALIST"})
    public String rapor(@SessionAttribute("oturum") Oturum o,
                        @RequestParam(required = false, defaultValue = "S1") String s,
                        @RequestParam(required = false) Integer hafta,
                        @RequestParam(required = false) Integer lig,
                        @RequestParam(name = "h2h_lig", required = false) Integer h2hLig,
                        @RequestParam(required = false, defaultValue = "false") boolean plan,
                        @RequestParam(required = false, defaultValue = "false") boolean karsilastir,
                        Model model) {
        AnalitikServisi.Sorgu sorgu = analitik.sorgu(s);
        Map<String, Integer> p = analitik.varsayilanlar(o.rol());
        if (hafta != null) p.put("hafta", hafta);
        if (lig != null) p.put("lig", lig);
        if (h2hLig != null) p.put("h2h_lig", h2hLig);
        model.addAttribute("sorgular", analitik.sorgular());
        model.addAttribute("sorgu", sorgu);
        model.addAttribute("p", p);
        long t = System.nanoTime();
        List<Map<String, Object>> sonuc = analitik.calistir(o.rol(), s, p);
        model.addAttribute("sure", (System.nanoTime() - t) / 1_000_000);
        model.addAttribute("toplamSatir", sonuc.size());
        model.addAttribute("sonuc", sonuc.size() > 200 ? sonuc.subList(0, 200) : sonuc);
        if (karsilastir) {
            model.addAttribute("karsilastirma", analitik.karsilastir(o.rol(), s, p));
        } else if (plan) {
            model.addAttribute("plan", analitik.plan(o.rol(), s, p, false));
        }
        return "rapor";
    }
}
