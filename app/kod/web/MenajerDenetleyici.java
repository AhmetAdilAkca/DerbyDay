package web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import db.Db;
import db.IsKuraliHatasi;
import servis.*;

import java.math.BigDecimal;
import java.util.*;

/** Menajer menuleri: Takimim, Transfer Pazari, Puanlarim, oyuncu detayi. */
@Controller
@Yetki("KULLANICI")
public class MenajerDenetleyici {

    private final KadroServisi kadro;
    private final TransferServisi transfer;
    private final PuanServisi puan;

    public MenajerDenetleyici(KadroServisi kadro, TransferServisi transfer, PuanServisi puan) {
        this.kadro = kadro;
        this.transfer = transfer;
        this.puan = puan;
    }

    // ------------------------------------------------------------------ Takimim

    @GetMapping("/takim")
    public String takim(@SessionAttribute("oturum") Oturum o, Model model) {
        Map<String, Object> takim = kadro.takimim(o.kullaniciId());
        Map<String, Object> hafta = kadro.acikHafta();
        model.addAttribute("takim", takim);
        model.addAttribute("hafta", hafta);
        if (takim == null) {
            // kadro kurma ekrani: tum oyuncular, mevki sirasiyla
            List<Map<String, Object>> oyuncular = kadro.oyuncular(null, null, null, "fiyat");
            Map<String, List<Map<String, Object>>> mevkiye = new LinkedHashMap<>();
            for (String m : List.of("KL", "DF", "OS", "FV")) mevkiye.put(m, new ArrayList<>());
            oyuncular.forEach(p -> mevkiye.get((String) p.get("mevki")).add(p));
            model.addAttribute("mevkiye", mevkiye);
            return "kadro_kur";
        }
        if (hafta != null) {
            model.addAttribute("kadro", kadro.kadro(Db.i(takim.get("takim_id")), Db.i(hafta.get("hafta_id"))));
        }
        return "takim";
    }

    @PostMapping("/takim/olustur")
    public String olustur(@SessionAttribute("oturum") Oturum o, @RequestParam String takimAdi,
                          @RequestParam(name = "oyuncu", required = false) List<Integer> oyuncular,
                          RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/takim", () -> {
            kadro.kadroOlustur(o.kullaniciId(), takimAdi, oyuncular == null ? List.of() : oyuncular);
            return "Takımınız kuruldu; genel lige ve (kayıtta seçtiyseniz) taraftarı olduğunuz kulübün ligine katıldınız.";
        });
    }

    @PostMapping("/takim/ilk11")
    public String ilk11(@SessionAttribute("oturum") Oturum o,
                        @RequestParam(name = "ilk11", required = false) List<Integer> ilk11,
                        @RequestParam(required = false) Integer kaptan,
                        @RequestParam(required = false) Integer hafta, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/takim", () -> {
            kadro.ilk11Kaydet(o.kullaniciId(), hafta, ilk11 == null ? List.of() : ilk11, kaptan == null ? -1 : kaptan);
            return "İlk 11 ve kaptan kaydedildi.";
        });
    }

    // ------------------------------------------------------------------ Transfer Pazari

    @GetMapping("/transfer")
    public String transferPazari(@SessionAttribute("oturum") Oturum o,
                                 @RequestParam(required = false) String mevki,
                                 @RequestParam(required = false) Integer kulup,
                                 @RequestParam(required = false) BigDecimal maxFiyat,
                                 @RequestParam(required = false, defaultValue = "puan") String sirala,
                                 Model model) {
        Map<String, Object> takim = kadro.takimim(o.kullaniciId());
        if (takim == null) return "redirect:/takim";
        Map<String, Object> hafta = kadro.acikHafta();
        String m = (mevki == null || mevki.isBlank()) ? null : mevki;
        List<Map<String, Object>> liste = kadro.oyuncular(m, kulup, maxFiyat, sirala);
        model.addAttribute("takim", takim);
        model.addAttribute("hafta", hafta);
        model.addAttribute("oyuncular", liste.size() > 150 ? liste.subList(0, 150) : liste);
        model.addAttribute("toplamOyuncu", liste.size());
        model.addAttribute("mevki", m);
        model.addAttribute("kulup", kulup);
        model.addAttribute("kulupler", kadro.kulupler());
        model.addAttribute("maxFiyat", maxFiyat);
        model.addAttribute("sirala", sirala);
        model.addAttribute("gecmis", transfer.transferGecmisi(Db.i(takim.get("takim_id"))));

        // kadrom: transfer formunda yalnizca ayni mevkideki oyuncular satilabilir
        Map<String, List<Map<String, Object>>> kadromMevkiye = new HashMap<>();
        Set<Object> kadromdakiler = new HashSet<>();
        if (hafta != null) {
            for (Map<String, Object> p : kadro.kadro(Db.i(takim.get("takim_id")), Db.i(hafta.get("hafta_id")))) {
                kadromMevkiye.computeIfAbsent((String) p.get("mevki"), k -> new ArrayList<>()).add(p);
                kadromdakiler.add(p.get("oyuncu_id"));
            }
        }
        model.addAttribute("kadromMevkiye", kadromMevkiye);
        model.addAttribute("kadromdakiler", kadromdakiler);
        return "transfer";
    }

    @PostMapping("/transfer/yap")
    public String transferYap(@SessionAttribute("oturum") Oturum o, @RequestParam int cikan, @RequestParam int giren,
                              @RequestParam(required = false) Integer hafta,
                              @RequestParam(required = false, defaultValue = "") String geri, RedirectAttributes ra) {
        // geri yalnizca bu sayfanin sorgu dizgisi olabilir (baska adrese yonlendirme yok)
        String sorgu = geri.matches("\\?[A-Za-z0-9_=&.,%-]*") ? geri : "";
        return Sonuc.calistir(ra, "/transfer" + sorgu, () -> {
            int ceza = transfer.transferYap(o.kullaniciId(), hafta, cikan, giren);
            return ceza == 0 ? "Transfer tamamlandı (ücretsiz hak kullanıldı)."
                    : "Transfer tamamlandı; ücretsiz hakkınız olmadığı için bu haftanın puanından 4 puan düşülecek.";
        });
    }

    @GetMapping("/oyuncu/{id}")
    @Yetki({"KULLANICI", "ANALIST"})
    public String oyuncu(@SessionAttribute("oturum") Oturum o, @PathVariable int id, Model model) {
        Map<String, Object> oyuncu = transfer.oyuncu(o.rol(), id);
        if (oyuncu == null) throw new IsKuraliHatasi("Oyuncu bulunamadı.");
        model.addAttribute("oyuncu", oyuncu);
        List<Map<String, Object>> fiyatlar = transfer.fiyatGecmisi(o.rol(), id);
        model.addAttribute("fiyatlar", fiyatlar);
        model.addAttribute("grafik", Grafik.cizgi(fiyatlar, "fiyat", 640, 160));
        model.addAttribute("puanlar", transfer.haftalikPuanlar(o.rol(), id));
        return "oyuncu";
    }

    // ------------------------------------------------------------------ Puanlarim

    @GetMapping("/puanlarim")
    public String puanlarim(@SessionAttribute("oturum") Oturum o, @RequestParam(required = false) Integer hafta,
                            Model model) {
        Map<String, Object> takim = kadro.takimim(o.kullaniciId());
        if (takim == null) return "redirect:/takim";
        int takimId = Db.i(takim.get("takim_id"));
        List<Map<String, Object>> haftalar = puan.tamamlananHaftalar();
        model.addAttribute("takim", takim);
        model.addAttribute("haftalar", haftalar);
        Integer secili = hafta != null ? hafta : (haftalar.isEmpty() ? null : Db.i(haftalar.get(0).get("hafta_id")));
        model.addAttribute("secili", secili);
        if (secili != null) {
            model.addAttribute("ozet", puan.haftaOzeti(takimId, secili));
            model.addAttribute("detay", puan.haftaDetayi(takimId, secili));
        }
        List<Map<String, Object>> sezon = puan.sezonGrafigi(takimId);
        model.addAttribute("sezon", sezon);
        model.addAttribute("grafik", Grafik.cizgi(sezon, "puan", 640, 160));
        return "puanlarim";
    }
}
