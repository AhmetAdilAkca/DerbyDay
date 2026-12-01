package web;

import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import db.IsKuraliHatasi;

import java.util.function.Supplier;

/** Form islemleri icin: isi calistirir, sonucu (basari ya da ROLLBACK nedeni) mesaj olarak tasir. */
final class Sonuc {

    private Sonuc() {
    }

    static String calistir(RedirectAttributes ra, String hedef, Supplier<String> is) {
        try {
            String mesaj = is.get();
            if (mesaj != null) ra.addFlashAttribute("basari", mesaj);
        } catch (IsKuraliHatasi e) {
            ra.addFlashAttribute("hata", e.getMessage());
        }
        return "redirect:" + hedef;
    }
}
