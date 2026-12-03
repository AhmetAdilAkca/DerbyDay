package web;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import db.Db;
import db.IsKuraliHatasi;
import servis.MacServisi;
import servis.VeriServisi;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/** Veri editoru menuleri: Mac Merkezi ve Veri Yonetimi (dd_editor rolu). */
@Controller
@RequestMapping("/editor")
@Yetki("EDITOR")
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
        Map<String, Object> m = mac.mac(id);
        if (m == null) throw new IsKuraliHatasi("Maç bulunamadı.");
        model.addAttribute("mac", m);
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

    // ------------------------------------------------------------------ elle sonuc, kadro ve olay girisi

    @GetMapping("/mac/{id}/gir")
    public String elleGirisFormu(@PathVariable int id, Model model) {
        return elleGirisSayfasi(id, null, model);
    }

    @PostMapping("/mac/{id}/gir")
    public String elleGiris(@PathVariable int id, @RequestParam MultiValueMap<String, String> form,
                            Model model, RedirectAttributes ra) {
        try {
            String skor = mac.macSonucuElle(id, sayi(form.getFirst("evSkor"), "Ev sahibi skoru"),
                    sayi(form.getFirst("depSkor"), "Deplasman skoru"), kadroGirdileri(form), olayGirdileri(form));
            ra.addFlashAttribute("basari", "Maç sonucu, kadrosu ve olayları tek transaction'da kaydedildi: " + skor);
            return "redirect:/editor/mac/" + id;
        } catch (IsKuraliHatasi e) {
            model.addAttribute("hata", e.getMessage());   // ROLLBACK: hicbir satir yazilmadi; form girilen degerlerle geri gelir
            return elleGirisSayfasi(id, form, model);
        }
    }

    private String elleGirisSayfasi(int id, MultiValueMap<String, String> form, Model model) {
        Map<String, Object> m = mac.mac(id);
        if (m == null) throw new IsKuraliHatasi("Maç bulunamadı.");
        List<Map<String, Object>> taraflar = new ArrayList<>();
        Map<Object, Map<String, Object>> kadroDegerleri = new HashMap<>();
        for (String t : List.of("ev", "dep")) {
            List<Map<String, Object>> oyuncular = mac.kulupOyunculari(Db.i(m.get(t + "_kulup_id")));
            Set<Integer> ilk11 = MacServisi.varsayilanIlk11(oyuncular);
            for (Map<String, Object> o : oyuncular) {
                Object oid = o.get("oyuncu_id");
                Map<String, Object> d = new HashMap<>();
                if (form == null) {                                  // ilk acilis: varsayilan ilk 11, 90 dakika
                    d.put("ilk", ilk11.contains(Db.i(oid)));
                    d.put("dk", ilk11.contains(Db.i(oid)) ? "90" : "");
                } else {                                             // ROLLBACK sonrasi: girilen degerler
                    d.put("ilk", form.containsKey("ilk_" + oid));
                    d.put("dk", Objects.toString(form.getFirst("dk_" + oid), ""));
                }
                kadroDegerleri.put(oid, d);
            }
            taraflar.add(Map.of("baslik", (String) m.get("ev".equals(t) ? "ev" : "deplasman"), "taraf", t.toUpperCase(),
                    "oyuncular", oyuncular));
        }
        List<Map<String, String>> olaySatirlari = new ArrayList<>();
        if (form != null) {
            List<String> tip = form.getOrDefault("olay_tip", List.of());
            for (int i = 0; i < tip.size(); i++) {
                Map<String, String> s = new HashMap<>();
                for (String alan : List.of("dk", "tip", "oyuncu", "goltipi", "renk", "ikinci", "ilgili")) {
                    List<String> l = form.getOrDefault("olay_" + alan, List.of());
                    s.put(alan, i < l.size() ? l.get(i) : "");
                }
                olaySatirlari.add(s);
            }
        }
        model.addAttribute("mac", m);
        model.addAttribute("taraflar", taraflar);
        model.addAttribute("kadroDegerleri", kadroDegerleri);
        model.addAttribute("olaySatirlari", olaySatirlari);
        model.addAttribute("evSkor", form == null ? "0" : form.getFirst("evSkor"));
        model.addAttribute("depSkor", form == null ? "0" : form.getFirst("depSkor"));
        return "editor_mac_gir";
    }

    /** dk_&lt;oyuncu&gt; dolu olan her oyuncu mac kadrosundadir; ilk_&lt;oyuncu&gt; isaretliyse ilk 11'dedir. */
    private static List<MacServisi.KadroGirdisi> kadroGirdileri(MultiValueMap<String, String> form) {
        List<MacServisi.KadroGirdisi> l = new ArrayList<>();
        for (String anahtar : form.keySet()) {
            if (!anahtar.startsWith("dk_")) continue;
            String dk = form.getFirst(anahtar);
            if (dk == null || dk.isBlank()) continue;
            String oid = anahtar.substring(3);
            l.add(new MacServisi.KadroGirdisi(sayi(oid, "Oyuncu"), form.containsKey("ilk_" + oid), sayi(dk, "Dakika")));
        }
        return l;
    }

    /** Olay satirlari paralel listeler olarak gelir; oyuncusu secilmemis satirlar yok sayilir. */
    private static List<MacServisi.OlayGirdisi> olayGirdileri(MultiValueMap<String, String> form) {
        List<MacServisi.OlayGirdisi> l = new ArrayList<>();
        List<String> tip = form.getOrDefault("olay_tip", List.of());
        for (int i = 0; i < tip.size(); i++) {
            String oyuncu = deger(form, "olay_oyuncu", i);
            if (oyuncu.isBlank()) continue;
            String t = tip.get(i);
            String ilgili = deger(form, "olay_ilgili", i);
            boolean ikinciOyuncu = "GOL".equals(t) || "DEGISIKLIK".equals(t);
            l.add(new MacServisi.OlayGirdisi(sayi(deger(form, "olay_dk", i), (i + 1) + ". olayın dakikası"), sayi(oyuncu, "Oyuncu"), t,
                    deger(form, "olay_goltipi", i), deger(form, "olay_renk", i), "true".equals(deger(form, "olay_ikinci", i)),
                    ikinciOyuncu && !ilgili.isBlank() ? sayi(ilgili, "İlgili oyuncu") : null));
        }
        return l;
    }

    private static String deger(MultiValueMap<String, String> form, String alan, int i) {
        List<String> l = form.getOrDefault(alan, List.of());
        return i < l.size() && l.get(i) != null ? l.get(i).trim() : "";
    }

    private static int sayi(String s, String alan) {
        try {
            return Integer.parseInt(s == null ? "" : s.trim());
        } catch (NumberFormatException e) {
            throw new IsKuraliHatasi(alan + " bir tam sayı olmalı.");
        }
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
    public String veri(@RequestParam(required = false) Integer kulup,
                       @RequestParam(required = false, defaultValue = "false") boolean serbest, Model model) {
        List<Map<String, Object>> kulupler = veri.kulupler();
        Integer secili = serbest ? null
                : kulup != null ? kulup : (kulupler.isEmpty() ? null : Db.i(kulupler.get(0).get("kulup_id")));
        model.addAttribute("kulupler", kulupler);
        model.addAttribute("secili", secili);
        model.addAttribute("serbest", secili == null);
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
        return Sonuc.calistir(ra, "/editor/veri" + (geri == null ? "?serbest=true" : "?kulup=" + geri), () -> {
            veri.oyuncuKulubu(id, kulupId);
            return "Oyuncunun kulübü güncellendi.";
        });
    }

    @PostMapping("/oyuncu/{id}/sil")
    public String oyuncuSil(@PathVariable int id, @RequestParam(required = false) Integer geri, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/editor/veri" + (geri == null ? "?serbest=true" : "?kulup=" + geri), () -> {
            veri.oyuncuSil(id);
            return "Oyuncu silindi.";
        });
    }

    // ------------------------------------------------------------------ Veri Yonetimi: fikstur

    @GetMapping("/fikstur")
    public String fikstur(@RequestParam(required = false) Integer hafta, Model model) {
        List<Map<String, Object>> haftalar = mac.haftalar();
        Integer secili = hafta;
        if (secili == null) {                     // varsayilan: transfere acik hafta
            secili = haftalar.stream().filter(h -> "ACIK".equals(h.get("durum"))).map(h -> Db.i(h.get("hafta_id")))
                    .findFirst().orElse(haftalar.isEmpty() ? 1 : Db.i(haftalar.get(0).get("hafta_id")));
        }
        final Integer s = secili;
        model.addAttribute("haftalar", haftalar);
        model.addAttribute("secili", secili);
        model.addAttribute("seciliHafta", haftalar.stream().filter(h -> Db.i(h.get("hafta_id")) == s).findFirst().orElse(null));
        model.addAttribute("maclar", mac.maclar(secili));
        model.addAttribute("kulupler", veri.kulupler());
        return "editor_fikstur";
    }

    @PostMapping("/fikstur/mac")
    public String fiksturMacEkle(@RequestParam int hafta, @RequestParam int ev, @RequestParam int dep,
                                 @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime zaman,
                                 RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/editor/fikstur?hafta=" + hafta, () -> {
            veri.macEkle(hafta, ev, dep, zaman);
            return "Maç fikstüre eklendi.";
        });
    }

    @PostMapping("/fikstur/mac/{id}/zaman")
    public String fiksturZaman(@PathVariable int id, @RequestParam int hafta,
                               @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime zaman,
                               RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/editor/fikstur?hafta=" + hafta, () -> veri.macZamaniDegistir(id, zaman));
    }

    @PostMapping("/fikstur/mac/{id}/sil")
    public String fiksturSil(@PathVariable int id, @RequestParam int hafta, RedirectAttributes ra) {
        return Sonuc.calistir(ra, "/editor/fikstur?hafta=" + hafta, () -> {
            veri.macSil(id);
            return "Maç fikstürden çıkarıldı.";
        });
    }
}
