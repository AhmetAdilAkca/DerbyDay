package web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import db.Db;
import db.IsKuraliHatasi;
import db.Rol;
import servis.*;

import java.util.Map;

/** Liglerim menusu: ozel lig kurma, davet koduyla katilma, ayrilma, siralama, H2H fiksturu. */
@Controller
@Yetki("KULLANICI")
public class LigDenetleyici {

    private final LigServisi lig;
    private final KadroServisi kadro;
    private final AnalitikServisi analitik;

    public LigDenetleyici(LigServisi lig, KadroServisi kadro, AnalitikServisi analitik) {
        this.lig = lig;
        this.kadro = kadro;
        this.analitik = analitik;
    }

    @GetMapping("/ligler")
    public String ligler(@SessionAttribute("oturum") Oturum o, Model model) {
        Map<String, Object> takim = kadro.takimim(o.kullaniciId());
        if (takim == null) return "redirect:/takim";
        model.addAttribute("takim", takim);
        model.addAttribute("ligler", lig.liglerim(Db.i(takim.get("takim_id"))));
        return "ligler";
    }

    @PostMapping("/ligler/kur")
    public String kur(@SessionAttribute("oturum") Oturum o, @RequestParam String ad, @RequestParam String format,
                      RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/ligler", () ->
                "Lig kuruldu. Davet kodu: " + lig.ozelLigKur(o.kullaniciId(), ad, format));
    }

    @PostMapping("/ligler/katil")
    public String katil(@SessionAttribute("oturum") Oturum o, @RequestParam String davetKodu, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/ligler", () -> lig.ligeKatil(o.kullaniciId(), davetKodu) + " ligine katıldınız.");
    }

    @GetMapping("/lig/{id}")
    public String ligSayfasi(@SessionAttribute("oturum") Oturum o, @PathVariable int id, Model model) {
        Map<String, Object> takim = kadro.takimim(o.kullaniciId());
        if (takim == null) return "redirect:/takim";
        int takimId = Db.i(takim.get("takim_id"));
        Map<String, Object> l = lig.lig(id);
        // Ozel liglere yalnizca davet koduyla girilir (kural 10): uye olmayan, ligin sayfasini ve davet kodunu goremez
        if (l == null || !lig.uyeMi(id, takimId)) {
            throw new IsKuraliHatasi("Bu ligin üyesi değilsiniz; özel liglere davet koduyla katılabilirsiniz.");
        }
        model.addAttribute("lig", l);
        model.addAttribute("takim", takim);
        boolean h2h = "H2H".equals(l.get("lig_formati"));
        if (h2h) {
            model.addAttribute("puanDurumu", lig.h2hPuanDurumu(id));
            model.addAttribute("fikstur", lig.h2hFikstur(id));
        } else if ("OZEL".equals(l.get("lig_turu"))) {
            // ozel klasik lig: S1 (sira degisimi) ve S5 (kotu transferler) analitik sorgulari
            Map<String, Integer> p = analitik.varsayilanlar(Rol.KULLANICI);
            p.put("lig", id);
            model.addAttribute("siralama", analitik.calistir(Rol.KULLANICI, "S1", p));
            model.addAttribute("kotuTransferler", analitik.calistir(Rol.KULLANICI, "S5", p));
        } else {
            model.addAttribute("siralama", lig.klasikSiralama(id, takimId));
        }
        return "lig";
    }

    @PostMapping("/lig/{id}/ayril")
    public String ayril(@SessionAttribute("oturum") Oturum o, @PathVariable int id, RedirectAttributes ra) {
        try {
            lig.ligdenAyril(o.kullaniciId(), id);
            ra.addFlashAttribute("basari", "Ligden ayrıldınız.");
            return "redirect:/ligler";
        } catch (IsKuraliHatasi e) {
            ra.addFlashAttribute("hata", e.getMessage());
            return "redirect:/lig/" + id;
        }
    }

    @PostMapping("/lig/{id}/fikstur")
    public String fikstur(@SessionAttribute("oturum") Oturum o, @PathVariable int id, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/lig/" + id, () ->
                "Fikstür oluşturuldu: " + lig.h2hFiksturOlustur(o.kullaniciId(), id) + " eşleşme. Artık lige katılınamaz ve ligden ayrılınamaz.");
    }
}
