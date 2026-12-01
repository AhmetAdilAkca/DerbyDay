package web;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * DerbyDay - uc katmanli web uygulamasi:
 *   sunum katmani  : kod/web     (Spring MVC denetleyicileri) + arayuz/ (Thymeleaf sayfalari)
 *   is katmani     : kod/servis  (is kurallari ve transaction'lar)
 *   veri katmani   : kod/db      (JDBC, PreparedStatement) -> PostgreSQL
 *
 * Calistirma: calistir.bat  ya da  mvn spring-boot:run   ->  http://localhost:8080
 */
@SpringBootApplication
public class DerbyDayApplication {
    public static void main(String[] args) {
        SpringApplication.run(DerbyDayApplication.class, args);
    }
}
