package web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Bir denetleyicinin (sinif) ya da sayfanin (metot) hangi hesap turlerine acik oldugunu belirtir.
 * YetkiDenetimi istegin eslendigi metoda bakar; URL'nin nasil yazildigindan (buyuk/kucuk harf,
 * %-kodlama, cift egik cizgi) etkilenmez. Metottaki anotasyon siniftakini gecersiz kilar.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface Yetki {
    /** Izin verilen hesap turleri: KULLANICI, EDITOR, YONETICI, ANALIST */
    String[] value();
}
