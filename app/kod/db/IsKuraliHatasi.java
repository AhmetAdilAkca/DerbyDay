package db;

/**
 * Bir is kurali ihlal edildiginde firlatilir. Transaction icinde firlatilirsa
 * Db.islem(...) tum degisiklikleri ROLLBACK ile geri alir; mesaj kullaniciya gosterilir.
 */
public class IsKuraliHatasi extends RuntimeException {
    public IsKuraliHatasi(String mesaj) {
        super(mesaj);
    }

    public IsKuraliHatasi(String mesaj, Throwable neden) {
        super(mesaj, neden);
    }
}
