package web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import db.IsKuraliHatasi;
import servis.Oturum;
import servis.OturumServisi;

/** Giris / Kayit menusu (dd_giris rolu). */
@Controller
public class GirisDenetleyici {

    private final OturumServisi servis;

    public GirisDenetleyici(OturumServisi servis) {
        this.servis = servis;
    }

    @GetMapping("/")
    public String anaSayfa(HttpSession session) {
        Oturum o = (Oturum) session.getAttribute("oturum");
        if (o == null) return "redirect:/giris";
        return switch (o.hesapTuru()) {
            case "EDITOR" -> "redirect:/editor/maclar";
            case "YONETICI" -> "redirect:/yonetici/haftalar";
            case "ANALIST" -> "redirect:/rapor";
            default -> "redirect:/takim";
        };
    }

    @GetMapping("/giris")
    public String girisSayfasi(Model model) {
        model.addAttribute("kulupler", servis.kulupler());
        return "giris";
    }

    @PostMapping("/giris")
    public String giris(@RequestParam String kullaniciAdi, @RequestParam String sifre,
                        HttpServletRequest istek, HttpSession session, RedirectAttributes ra) {
        try {
            session.setAttribute("oturum", servis.giris(kullaniciAdi.trim(), sifre));
            istek.changeSessionId();                 // oturum sabitleme (session fixation) saldirisina karsi
            return "redirect:/";
        } catch (IsKuraliHatasi e) {
            ra.addFlashAttribute("hata", e.getMessage());
            return "redirect:/giris";
        }
    }

    @PostMapping("/kayit")
    public String kayit(@RequestParam String kullaniciAdi, @RequestParam String ePosta, @RequestParam String sifre,
                        @RequestParam(required = false) Integer favoriKulupId, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/giris", () -> {
            servis.kayit(kullaniciAdi.trim(), ePosta.trim(), sifre, favoriKulupId);
            return "Hesabınız oluşturuldu, giriş yapabilirsiniz.";
        });
    }

    @GetMapping("/cikis")
    public String cikis(HttpSession session) {
        session.invalidate();
        return "redirect:/giris";
    }
}
