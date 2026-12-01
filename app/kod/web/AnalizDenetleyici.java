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
 * Raporlar (yonetici, analist): S1-S8 ve EXPLAIN ANALYZE ile sorgu plani.
 */
@Controller
public class AnalizDenetleyici {

    private static final List<String> ISTATISTIKLER = List.of("S3", "S2", "S4", "S7", "S8");

    private final AnalitikServisi analitik;

    public AnalizDenetleyici(AnalitikServisi analitik) {
        this.analitik = analitik;
    }

    @GetMapping("/istatistik")
    public String istatistik(@SessionAttribute("oturum") Oturum o,
                             @RequestParam(required = false, defaultValue = "S3") String s, Model model) {
        String kod = ISTATISTIKLER.contains(s) ? s : "S3";
        model.addAttribute("sekmeler", ISTATISTIKLER.stream().map(analitik::sorgu).toList());
        model.addAttribute("sorgu", analitik.sorgu(kod));
        model.addAttribute("sonuc", analitik.calistir(o.rol(), kod, analitik.varsayilanlar(o.rol())));
        return "istatistik";
    }

    @GetMapping("/rapor")
    public String rapor(@SessionAttribute("oturum") Oturum o,
                        @RequestParam(required = false, defaultValue = "S1") String s,
                        @RequestParam(required = false) Integer hafta,
                        @RequestParam(required = false) Integer lig,
                        @RequestParam(name = "h2h_lig", required = false) Integer h2hLig,
                        @RequestParam(required = false, defaultValue = "false") boolean plan,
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
        model.addAttribute("sonuc", analitik.calistir(o.rol(), s, p));
        model.addAttribute("sure", (System.nanoTime() - t) / 1_000_000);
        if (plan) model.addAttribute("plan", analitik.plan(o.rol(), s, p));
        return "rapor";
    }
}
