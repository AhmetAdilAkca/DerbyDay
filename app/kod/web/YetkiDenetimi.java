package web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;
import servis.Oturum;

import java.util.Map;
import java.util.Set;

/**
 * Menu bazli erisim: oturum acilmamissa giris sayfasina yonlendirir; hesap turunun
 * acamayacagi menulere 403 doner. (Asil yetki denetimi veritabanindaki rollerdedir.)
 */
public class YetkiDenetimi implements HandlerInterceptor {

    private static final Map<String, Set<String>> MENU_YETKILERI = Map.of(
            "/takim", Set.of("KULLANICI"),
            "/transfer", Set.of("KULLANICI"),
            "/lig", Set.of("KULLANICI"),
            "/puanlarim", Set.of("KULLANICI"),
            "/oyuncu", Set.of("KULLANICI", "ANALIST"),
            "/istatistik", Set.of("KULLANICI", "ANALIST"),
            "/editor", Set.of("EDITOR"),
            "/yonetici", Set.of("YONETICI"),
            "/rapor", Set.of("YONETICI", "ANALIST"));

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) throws Exception {
        Oturum o = (Oturum) req.getSession().getAttribute("oturum");
        if (o == null) {
            res.sendRedirect(req.getContextPath() + "/giris");
            return false;
        }
        String yol = req.getRequestURI().substring(req.getContextPath().length());
        for (var e : MENU_YETKILERI.entrySet()) {
            if (yol.startsWith(e.getKey()) && !e.getValue().contains(o.hesapTuru())) {
                res.sendError(HttpServletResponse.SC_FORBIDDEN, "Bu menü hesap türünüz için kapalı.");
                return false;
            }
        }
        return true;
    }
}
