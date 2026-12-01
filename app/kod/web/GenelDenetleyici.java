package web;

import jakarta.servlet.http.HttpSession;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.servlet.ModelAndView;
import db.IsKuraliHatasi;
import servis.Oturum;

/** Tum sayfalara oturum bilgisini ekler; sayfa yuklenirken olusan is kurali hatalarini gosterir. */
@ControllerAdvice
public class GenelDenetleyici {

    @ModelAttribute("oturum")
    public Oturum oturum(HttpSession session) {
        return (Oturum) session.getAttribute("oturum");
    }

    @ExceptionHandler(IsKuraliHatasi.class)
    public ModelAndView hata(IsKuraliHatasi e, HttpSession session) {
        ModelAndView mv = new ModelAndView("hata");
        mv.addObject("oturum", session.getAttribute("oturum"));
        mv.addObject("mesaj", e.getMessage());
        return mv;
    }
}
