package web;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import db.Db;
import servis.MacServisi;
import servis.VeriServisi;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Veri editoru menuleri: Mac Merkezi ve Veri Yonetimi (dd_editor rolu). */
@Controller
@RequestMapping("/editor")
public class EditorDenetleyici {

    private final MacServisi mac;
    private final VeriServisi veri;

    public EditorDenetleyici(MacServisi mac, VeriServisi veri) {
        this.mac = mac;
        this.veri = veri;
    }

    // ------------------------------------------------------------------ Mac Merkezi

    @GetMapping("/maclar")
    public String maclar(@RequestParam(required = false) Integer hafta, Model model) {
        List<Map<String, Object>> haftalar = mac.haftalar();
        Integer secili = hafta;
        if (secili == null) {                     // varsayilan: kilitli hafta, yoksa acik hafta
            secili = haftalar.stream().filter(h -> "KILITLI".equals(h.get("durum"))).map(h -> Db.i(h.get("hafta_id")))
                    .findFirst().orElse(haftalar.stream().filter(h -> "ACIK".equals(h.get("durum")))
                            .map(h -> Db.i(h.get("hafta_id"))).findFirst().orElse(1));
        }
        final Integer s = secili;
        model.addAttribute("haftalar", haftalar);
        model.addAttribute("secili", secili);
        model.addAttribute("seciliHafta", haftalar.stream().filter(h -> Db.i(h.get("hafta_id")) == s).findFirst().orElse(null));
        model.addAttribute("maclar", mac.maclar(secili));
        return "editor_maclar";
    }

    @GetMapping("/mac/{id}")
    public String macDetay(@PathVariable int id, Model model) {
        model.addAttribute("mac", mac.mac(id));
        model.addAttribute("kadro", mac.kadro(id));
        model.addAttribute("olaylar", mac.olaylar(id));
        return "editor_mac";
    }

    @PostMapping("/mac/{id}/sonuc")
    public String sonuc(@PathVariable int id, @RequestParam int hafta,
                        @RequestParam(required = false, defaultValue = "false") boolean hatali, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/editor/maclar?hafta=" + hafta,
                () -> "Maç sonucu kaydedildi: " + mac.macSonucuGir(id, hatali));
    }

    @PostMapping("/hafta/{hafta}/hepsi")
    public String hepsi(@PathVariable int hafta, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/editor/maclar?hafta=" + hafta, () -> {
            int n = 0;
            for (Map<String, Object> m : mac.maclar(hafta)) {
                if ("PLANLANDI".equals(m.get("durum"))) {
                    mac.macSonucuGir(Db.i(m.get("mac_id")), false);
                    n++;
                }
            }
            return n + " maçın sonucu girildi (her maç ayrı transaction).";
        });
    }

    @PostMapping("/mac/{id}/ertele")
    public String ertele(@PathVariable int id, @RequestParam int hafta, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/editor/maclar?hafta=" + hafta, () -> {
            mac.ertele(id);
            return "Maç ertelendi; turunu korur ve puana sayılmaz.";
        });
    }

    @PostMapping("/mac/{id}/sil")
    public String sil(@PathVariable int id, @RequestParam int hafta, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/editor/maclar?hafta=" + hafta, () -> {
            mac.sonucuSil(id);
            return "Maç sonucu ve tüm olayları silindi.";
        });
    }

    // ------------------------------------------------------------------ Veri Yonetimi

    @GetMapping("/veri")
    public String veri(@RequestParam(required = false) Integer kulup, Model model) {
        List<Map<String, Object>> kulupler = veri.kulupler();
        Integer secili = kulup != null ? kulup : (kulupler.isEmpty() ? null : Db.i(kulupler.get(0).get("kulup_id")));
        model.addAttribute("kulupler", kulupler);
        model.addAttribute("secili", secili);
        model.addAttribute("oyuncular", veri.oyuncular(secili));
        return "editor_veri";
    }

    @PostMapping("/kulup")
    public String kulupEkle(@RequestParam String ad, @RequestParam String kisaAd,
                            @RequestParam(required = false) String sehir, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/editor/veri", () -> {
            veri.kulupEkle(ad, kisaAd, sehir);
            return ad + " eklendi.";
        });
    }

    @PostMapping("/kulup/{id}/sil")
    public String kulupSil(@PathVariable int id, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/editor/veri", () -> {
            veri.kulupSil(id);
            return "Kulüp silindi; oyuncuları serbest kaldı.";
        });
    }

    @PostMapping("/oyuncu")
    public String oyuncuEkle(@RequestParam String adSoyad,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dogum,
                             @RequestParam String mevki, @RequestParam BigDecimal fiyat,
                             @RequestParam(required = false) Integer kulupId, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/editor/veri" + (kulupId == null ? "" : "?kulup=" + kulupId), () -> {
            veri.oyuncuEkle(adSoyad, dogum, mevki, fiyat, kulupId);
            return adSoyad + " eklendi (başlangıç fiyatı " + fiyat + ").";
        });
    }

    @PostMapping("/oyuncu/{id}/kulup")
    public String oyuncuKulubu(@PathVariable int id, @RequestParam(required = false) Integer kulupId,
                               @RequestParam(required = false) Integer geri, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/editor/veri" + (geri == null ? "" : "?kulup=" + geri), () -> {
            veri.oyuncuKulubu(id, kulupId);
            return "Oyuncunun kulübü güncellendi.";
        });
    }

    @PostMapping("/oyuncu/{id}/sil")
    public String oyuncuSil(@PathVariable int id, @RequestParam(required = false) Integer geri, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/editor/veri" + (geri == null ? "" : "?kulup=" + geri), () -> {
            veri.oyuncuSil(id);
            return "Oyuncu silindi.";
        });
    }
}
