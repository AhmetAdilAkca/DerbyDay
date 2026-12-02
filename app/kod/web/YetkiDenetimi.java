package web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import servis.Oturum;

import java.util.Arrays;

/**
 * Menu bazli erisim: oturum acilmamissa giris sayfasina yonlendirir; hesap turunun acamayacagi
 * sayfalara 403 doner. Yetki, istegin eslendigi denetleyici metodundaki {@link Yetki} anotasyonundan
 * okunur (URL metninden degil). Asil yetki denetimi veritabanindaki rollerdedir; bu katman,
 * her hesap turunun yalnizca kendi menulerini (ve dolayisiyla kendi veritabani rolunu) kullanmasini saglar.
 */
public class YetkiDenetimi implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) throws Exception {
        Oturum o = (Oturum) req.getSession().getAttribute("oturum");
        if (o == null) {
            res.sendRedirect(req.getContextPath() + "/giris");
            return false;
        }
        if (handler instanceof HandlerMethod hm) {
            Yetki y = hm.getMethodAnnotation(Yetki.class);
            if (y == null) y = hm.getBeanType().getAnnotation(Yetki.class);
            if (y != null && Arrays.stream(y.value()).noneMatch(o.hesapTuru()::equals)) {
                res.sendError(HttpServletResponse.SC_FORBIDDEN, "Bu menü hesap türünüz için kapalı.");
                return false;
            }
        }
        return true;
    }
}
