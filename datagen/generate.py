#!/usr/bin/env python3
"""
DerbyDay - sentetik veri ureticisi (Ara Rapor Bolum 9)

Uretilen senaryo (sezon ortasi):
  * 18 kulup, kulup basina 28 oyuncu (504 oyuncu)
  * 34 haftalik cift devreli fikstur (306 mac); 1-30. haftalar oynandi,
    31. hafta transfere acik (kapanis 4 Aralik 2026 18:00), 32-34 bekliyor
  * Skorlar Poisson; gol olaylari skorla birebir tutarli
  * 10.000 kullanici ve takim; ilk kadrolar butce / mevki / kulup kurallarina uyar
  * Her gun kurallara uygun transferler, her gece ayni kuralla fiyat guncellemesi
  * Transfer kapanisinda kadro sonraki haftaya kopyalanir, +1 transfer hakki eklenir
  * Genel lig, 18 kulup ligi, 8'er takimli ozel ligler (1/4'u H2H) ve H2H fiksturu

Puanlar burada HESAPLANMAZ ve dosyaya yazilmaz: hafta kapanisi SQL ile
(load.sql) mac olaylarindan hesaplar. Buradaki "form" yalnizca sentetik
menajerlerin transfer kararlarini gercekci yapmak icin kullanilan bir sezgidir.

Kullanim:  python generate.py [cikti_klasoru]   (varsayilan: bu dosyanin yanindaki csv klasoru)
           Windows'ta "py generate.py" de olur. Takim sayisi DD_TAKIM ortam degiskeniyle
           degistirilebilir (cmd: set DD_TAKIM=2000); 10.000'in altinda Transfer tablosu
           250.000 satir sartinin altina duser.
Gereksinim: pip install -r requirements.txt   (Faker; surum sabitlendi, ayni tohumla ayni veri)
"""
import csv
import math
import os
import random
import string
import sys
from collections import Counter, defaultdict
from datetime import date, datetime, timedelta

from faker import Faker

# ----------------------------------------------------------------- ayarlar
SEED = 372
TAKIM_SAYISI = int(os.environ.get("DD_TAKIM", 10000))   # demo1, demo2 dahil
OZEL_LIG_BOYUTU = 8
H2H_ORANI = 0.25
OYNANAN_HAFTA = 30
ACIK_HAFTA = 31
TOPLAM_HAFTA = 34
SEZON_ID = 1
SEZON_BASLANGIC = date(2026, 5, 1)
ILK_KAPANIS = datetime(2026, 5, 8, 18, 0)        # 1. haftanin transfer kapanisi
BUGUN = date(2026, 11, 30)                         # verinin "su an"i
ERTELENEN = {(9, 3), (21, 6)}                      # (hafta, o haftanin kacinci maci)

# Tum sentetik hesaplarin sifresi: derby123 (BCrypt, Spring Security ile uyumlu $2a)
SIFRE_HASH = "$2a$10$GWYHPgNUzafd2D7RnzLNX.XwnSu/RI7aotSInFJ3Iv3YEVGbxXmN6"

KULUPLER = [  # ad, kisa_ad, sehir, guc (0-1)
    ("Galatasaray", "GS", "İstanbul", 0.97), ("Fenerbahçe", "FB", "İstanbul", 0.95),
    ("Beşiktaş", "BJK", "İstanbul", 0.88), ("Trabzonspor", "TS", "Trabzon", 0.84),
    ("Başakşehir", "IBFK", "İstanbul", 0.78), ("Samsunspor", "SAM", "Samsun", 0.76),
    ("Göztepe", "GOZ", "İzmir", 0.74), ("Kasımpaşa", "KAS", "İstanbul", 0.68),
    ("Eyüpspor", "EYP", "İstanbul", 0.66), ("Antalyaspor", "ANT", "Antalya", 0.66),
    ("Konyaspor", "KON", "Konya", 0.67), ("Alanyaspor", "ALN", "Antalya", 0.68),
    ("Kayserispor", "KAY", "Kayseri", 0.62), ("Gaziantep FK", "GFK", "Gaziantep", 0.65),
    ("Çaykur Rizespor", "RIZE", "Rize", 0.66), ("Gençlerbirliği", "GB", "Ankara", 0.63),
    ("Kocaelispor", "KOC", "Kocaeli", 0.64), ("Fatih Karagümrük", "FKG", "İstanbul", 0.61),
]
KADRO_YAPISI = {"KL": 3, "DF": 9, "OS": 9, "FV": 7}          # 28 oyuncu
KADRO_KOTASI = {"KL": 2, "DF": 5, "OS": 5, "FV": 3}          # kural 2
DIZILISLER = [(3, 4, 3), (3, 5, 2), (4, 4, 2), (4, 3, 3), (4, 5, 1), (5, 3, 2), (5, 4, 1)]  # kural 5
GOL_PUANI = {"KL": 6, "DF": 6, "OS": 5, "FV": 4}             # yalnizca form sezgisi icin
CS_PUANI = {"KL": 4, "DF": 4, "OS": 1, "FV": 0}

random.seed(SEED)
fake = Faker("tr_TR")
Faker.seed(SEED)
OUT = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(os.path.abspath(__file__)), "csv")
os.makedirs(OUT, exist_ok=True)


# ----------------------------------------------------------------- yardimcilar
def poisson(lam):
    limit, k, p = math.exp(-lam), 0, 1.0
    while True:
        p *= random.random()
        if p <= limit:
            return k
        k += 1


def agirlikli_orneklem(items, weights, k):
    """Yerine koymadan agirlikli secim (Efraimidis-Spirakis)."""
    keyed = sorted(zip(items, weights), key=lambda t: random.random() ** (1.0 / max(t[1], 1e-9)),
                   reverse=True)
    return [it for it, _ in keyed[:k]]


def sec(items, weights):
    return random.choices(items, weights=weights, k=1)[0]


def kapanis(w):
    return ILK_KAPANIS + timedelta(days=7 * (w - 1))


def yazici(ad, baslik):
    f = open(os.path.join(OUT, ad + ".csv"), "w", newline="", encoding="utf-8")
    w = csv.writer(f)
    w.writerow(baslik)
    return f, w


def b(x):
    return "true" if x else "false"


TR_HARFLER = set("abcçdefgğhıijklmnoöprsştuüvyzâîûqwx" "ABCÇDEFGĞHIİJKLMNOÖPRSŞTUÜVYZÂÎÛQWX -'")


def temiz_ad():
    """Faker'in tr_TR verisindeki bozuk karakterli adlari ele."""
    while True:
        ad = f"{fake.first_name_male()} {fake.last_name()}"
        if set(ad) <= TR_HARFLER:
            return ad


def fiyat(t):  # onda bir birim (int) -> "7.5"
    return f"{t // 10}.{t % 10}"


# ================================================================= GERCEK FUTBOL
print("Kulupler ve oyuncular...")
f, w = yazici("kulup", ["kulup_id", "ad", "kisa_ad", "sehir"])
for i, (ad, kisa, sehir, _) in enumerate(KULUPLER, 1):
    w.writerow([i, ad, kisa, sehir])
f.close()

oyuncular = {}                      # oyuncu_id -> dict
kulup_oyunculari = defaultdict(list)
oid = 0
for kid, (_, _, _, guc) in enumerate(KULUPLER, 1):
    for mevki, adet in KADRO_YAPISI.items():
        for _ in range(adet):
            oid += 1
            as_oyuncu = _ < {"KL": 1, "DF": 4, "OS": 4, "FV": 2}[mevki]     # kulubun duzenli oynayanlari
            q = min(1.0, max(0.0, guc * 0.55 + random.random() * 0.45))      # oyuncu kalitesi
            if not as_oyuncu:
                q *= random.uniform(0.45, 0.7)                                # yedekler belirgin zayif
            taban, aralik = {"KL": (4.0, 2.0), "DF": (4.0, 3.5),
                             "OS": (4.5, 8.0), "FV": (4.5, 8.5)}[mevki]
            p10 = max(40, round((taban + aralik * q ** 2) * 10))
            oyuncular[oid] = dict(id=oid, mevki=mevki, kulup=kid, q=q, fiyat10=p10,
                                  ad=temiz_ad(),
                                  dogum=fake.date_between_dates(  # 18-36 yas; calistirma gunune bagli degil
                                      date_start=BUGUN.replace(year=BUGUN.year - 37) + timedelta(days=1),
                                      date_end=BUGUN.replace(year=BUGUN.year - 18)))
            kulup_oyunculari[kid].append(oyuncular[oid])
f, w = yazici("oyuncu", ["oyuncu_id", "ad_soyad", "dogum_tarihi", "mevki", "guncel_fiyat", "kulup_id"])
oyuncu_satirlari = w     # guncel_fiyat simulasyon sonunda yazilir
oyuncu_dosyasi = f

f, w = yazici("hafta", ["hafta_id", "sezon_id", "hafta_no", "transfer_kapanis", "durum"])
for h in range(1, TOPLAM_HAFTA + 1):
    durum = "KILITLI" if h <= OYNANAN_HAFTA else ("ACIK" if h == ACIK_HAFTA else "BEKLIYOR")
    w.writerow([h, SEZON_ID, h, kapanis(h).strftime("%Y-%m-%d %H:%M:%S"), durum])
f.close()


def fikstur(takimlar):
    """Daire yontemiyle cift devreli lig fiksturu: (n-1)*2 tur."""
    t = list(takimlar)
    n = len(t)
    ilk_yari = []
    for r in range(n - 1):
        tur = []
        for i in range(n // 2):
            a, c = t[i], t[n - 1 - i]
            if (i == 0 and r % 2 == 1) or (i > 0 and i % 2 == 1):
                a, c = c, a
            tur.append((a, c))
        ilk_yari.append(tur)
        t = [t[0], t[-1]] + t[1:-1]
    return ilk_yari + [[(c, a) for a, c in tur] for tur in ilk_yari]


# --------------------------------------------------------------- mac simulasyonu
def sahada(aralik, dk):
    return aralik[0] <= dk <= aralik[1]


def takim_kadrosu(kid):
    pl = kulup_oyunculari[kid]
    by = {m: [p for p in pl if p["mevki"] == m] for m in KADRO_YAPISI}
    d, o, fv = random.choice([(4, 4, 2), (4, 3, 3), (4, 5, 1), (3, 5, 2), (4, 4, 2)])
    def en_iyiler(liste, n, rotasyon):        # kalite + kucuk rotasyon gurultusu
        return sorted(liste, key=lambda p: -(p["q"] + random.gauss(0, rotasyon)))[:n]
    ilk11 = (en_iyiler(by["KL"], 1, 0.03) + en_iyiler(by["DF"], d, 0.08)
             + en_iyiler(by["OS"], o, 0.08) + en_iyiler(by["FV"], fv, 0.08))
    yedek = [p for p in pl if p not in ilk11 and p["mevki"] != "KL"]
    return ilk11, yedek


def mac_simule(ev, dep):
    """Bir maci uretir: (kadro satirlari, olaylar, ev_skor, dep_skor, form puanlari)."""
    aralik, taraf, ilk = {}, {}, {}
    olaylar = []                    # (dakika, oyuncu_id, tip, ek)
    kaleci = {}
    for kid, tr in ((ev, "EV"), (dep, "DEP")):
        ilk11, yedek = takim_kadrosu(kid)
        for p in ilk11:
            aralik[p["id"]] = [0, 90]
            taraf[p["id"]], ilk[p["id"]] = tr, True
        kaleci[tr] = ilk11[0]["id"]
        # 3 oyuncu degisikligi (mac basina 28 kadro kaydi)
        cikanlar = random.sample(ilk11[1:], 3)
        for c in cikanlar:
            dk = random.randint(46, 88)
            adaylar = [p for p in yedek if p["mevki"] == c["mevki"] and p["id"] not in aralik] or \
                      [p for p in yedek if p["id"] not in aralik]
            g = sec(adaylar, [p["q"] + 0.1 for p in adaylar])
            aralik[c["id"]][1] = dk
            aralik[g["id"]] = [dk, 90]
            taraf[g["id"]], ilk[g["id"]] = tr, False
            olaylar.append((dk, c["id"], "DEGISIKLIK", g["id"]))
        # direkt kirmizi kart
        if random.random() < 0.06:
            adaylar = [p["id"] for p in ilk11[1:] if aralik[p["id"]] == [0, 90]]
            if adaylar:
                pid, dk = random.choice(adaylar), random.randint(20, 89)
                aralik[pid][1] = dk
                olaylar.append((dk, pid, "KART", ("KIRMIZI", False)))

    def sahadakiler(tr, dk, agirlik):
        ids = [pid for pid, a in aralik.items() if taraf[pid] == tr and sahada(a, dk)]
        return ids, [agirlik[oyuncular[pid]["mevki"]] * (oyuncular[pid]["q"] + 0.3) for pid in ids]

    # sari kartlar ve ikinci sariden kirmizi
    for tr in ("EV", "DEP"):
        sarili = {}
        for _ in range(poisson(1.9)):
            dk = random.randint(5, 90)
            ids, ws = sahadakiler(tr, dk, {"KL": 0.2, "DF": 3, "OS": 3, "FV": 1.5})
            secilebilir = [(i, x) for i, x in zip(ids, ws) if i not in sarili]
            if not secilebilir:
                continue
            pid = sec([i for i, _ in secilebilir], [x for _, x in secilebilir])
            sarili[pid] = dk
            olaylar.append((dk, pid, "KART", ("SARI", False)))
        for pid, dk1 in sarili.items():
            if pid != kaleci[tr] and aralik[pid][1] == 90 and dk1 < 89 and random.random() < 0.05:
                dk2 = random.randint(dk1 + 1, 90)
                aralik[pid][1] = dk2
                olaylar.append((dk2, pid, "KART", ("KIRMIZI", True)))

    # skor ve goller
    g_ev = KULUPLER[ev - 1][3]
    g_dep = KULUPLER[dep - 1][3]
    skor = {"EV": poisson(1.45 * (g_ev / g_dep) ** 1.3), "DEP": poisson(1.10 * (g_dep / g_ev) ** 1.3)}
    rakip = {"EV": "DEP", "DEP": "EV"}
    for tr in ("EV", "DEP"):
        for _ in range(skor[tr]):
            dk = random.randint(1, 90)
            r = random.random()
            if r < 0.03:                                              # kendi kalesine
                ids, ws = sahadakiler(rakip[tr], dk, {"KL": 0.3, "DF": 3, "OS": 1, "FV": 0.5})
                olaylar.append((dk, sec(ids, ws), "GOL", ("KENDI_KALESINE", None)))
                continue
            penalti = r < 0.13
            ids, ws = sahadakiler(tr, dk, {"KL": 0.0, "DF": 0.8, "OS": 2.5, "FV": 5}
                                  if not penalti else {"KL": 0.0, "DF": 0.3, "OS": 2, "FV": 4})
            atan = sec(ids, ws)
            asist = None
            if not penalti and random.random() < 0.75:
                ids2, ws2 = sahadakiler(tr, dk, {"KL": 0.1, "DF": 1.5, "OS": 4, "FV": 2.5})
                adaylar = [(i, x) for i, x in zip(ids2, ws2) if i != atan]
                if adaylar:
                    asist = sec([i for i, _ in adaylar], [x for _, x in adaylar])
            olaylar.append((dk, atan, "GOL", ("PENALTI" if penalti else "NORMAL", asist)))

    # kurtarislar, kurtarilan ve kacan penaltilar
    for tr in ("EV", "DEP"):
        kl = kaleci[tr]
        for _ in range(poisson(2.6)):
            olaylar.append((random.randint(1, 90), kl, "KURTARIS", None))
        if random.random() < 0.035:
            dk = random.randint(1, 90)
            ids, ws = sahadakiler(rakip[tr], dk, {"KL": 0.0, "DF": 0.3, "OS": 2, "FV": 4})
            olaylar.append((dk, sec(ids, ws), "PENALTI_KACIRMA", None))
            olaylar.append((dk, kl, "PENALTI_KURTARMA", None))
        if random.random() < 0.015:                                  # auta giden penalti
            dk = random.randint(1, 90)
            ids, ws = sahadakiler(rakip[tr], dk, {"KL": 0.0, "DF": 0.3, "OS": 2, "FV": 4})
            olaylar.append((dk, sec(ids, ws), "PENALTI_KACIRMA", None))

    olaylar.sort(key=lambda e: e[0])

    # form sezgisi (transfer kararlari icin; veritabanina yazilmaz)
    form = Counter()
    for pid, a in aralik.items():
        dk = a[1] - a[0]
        m = oyuncular[pid]["mevki"]
        form[pid] += 2 if dk >= 60 else 1
        if dk >= 60 and skor[rakip[taraf[pid]]] == 0:
            form[pid] += CS_PUANI[m]
    for _, pid, tip, ek in olaylar:
        if tip == "GOL" and ek[0] != "KENDI_KALESINE":
            form[pid] += GOL_PUANI[oyuncular[pid]["mevki"]]
            if ek[1]:
                form[ek[1]] += 3
        elif tip == "KART":
            form[pid] -= 1 if ek[0] == "SARI" else 3

    kadro = [(pid, taraf[pid], ilk[pid], a[1] - a[0]) for pid, a in aralik.items()]
    return kadro, olaylar, skor["EV"], skor["DEP"], form


print("Fikstur ve maclar...")
kulup_idleri = list(range(1, 19))
random.shuffle(kulup_idleri)
turlar = fikstur(kulup_idleri)
fm, wm = yazici("mac", ["mac_id", "hafta_id", "ev_kulup_id", "dep_kulup_id", "baslama_zamani",
                        "ev_skor", "dep_skor", "durum"])
fk, wk = yazici("mackadrosu", ["mac_id", "oyuncu_id", "taraf", "ilk11_mi", "dakika"])
fo, wo = yazici("olay", ["mac_id", "sira_no", "dakika", "oyuncu_id", "olay_tipi"])
fg, wg = yazici("gol", ["mac_id", "sira_no", "gol_tipi", "asist_oyuncu_id"])
fc, wc = yazici("kart", ["mac_id", "sira_no", "renk", "ikinci_sari_mi"])
fd, wd = yazici("degisiklik", ["mac_id", "sira_no", "giren_oyuncu_id"])
hafta_formu = defaultdict(Counter)       # hafta -> oyuncu -> form puani
mac_id = 0
for h, tur in enumerate(turlar, 1):
    for j, (ev, dep) in enumerate(tur, 1):
        mac_id += 1
        gun = kapanis(h).date() + timedelta(days=1 + (j > 5))
        saat = datetime.combine(gun, datetime.min.time()) + timedelta(hours=17 + (j % 3) * 1.5)
        if h > OYNANAN_HAFTA:
            wm.writerow([mac_id, h, ev, dep, saat, "", "", "PLANLANDI"])
            continue
        if (h, j) in ERTELENEN:
            wm.writerow([mac_id, h, ev, dep, saat, "", "", "ERTELENDI"])
            continue
        kadro, olaylar, es, ds, form = mac_simule(ev, dep)
        wm.writerow([mac_id, h, ev, dep, saat, es, ds, "OYNANDI"])
        for pid, tr, ilk11, dk in kadro:
            wk.writerow([mac_id, pid, tr, b(ilk11), dk])
        for sira, (dk, pid, tip, ek) in enumerate(olaylar, 1):
            wo.writerow([mac_id, sira, dk, pid, tip])
            if tip == "GOL":
                wg.writerow([mac_id, sira, ek[0], ek[1] or ""])
            elif tip == "KART":
                wc.writerow([mac_id, sira, ek[0], b(ek[1])])
            elif tip == "DEGISIKLIK":
                wd.writerow([mac_id, sira, ek])
        hafta_formu[h].update(form)
for fh in (fm, fk, fo, fg, fc, fd):
    fh.close()

# ================================================================= FANTEZI
print(f"Kullanicilar ve {TAKIM_SAYISI} takim...")
fu, wu = yazici("kullanici", ["kullanici_id", "kullanici_adi", "e_posta", "sifre_hash",
                              "hesap_turu", "favori_kulup_id", "kayit_tarihi"])
personel = [("yonetici", "YONETICI", None), ("editor", "EDITOR", None), ("analist", "ANALIST", None),
            ("demo1", "KULLANICI", 1), ("demo2", "KULLANICI", 2)]
ilk_gun = datetime.combine(SEZON_BASLANGIC, datetime.min.time())
for i, (ad, tur, fav) in enumerate(personel, 1):
    wu.writerow([i, ad, f"{ad}@derbyday.local", SIFRE_HASH, tur, fav or "", ilk_gun])

takimlar = []           # takim_id -> dict ; takim t <-> kullanici t+3
kullanilan_adlar = set(p[0] for p in personel)
for t in range(1, TAKIM_SAYISI + 1):
    uid = t + 3
    if t <= 2:
        ad, fav = personel[t + 2][0], personel[t + 2][2]
    else:
        temel = fake.user_name()[:22]
        ad = temel if temel not in kullanilan_adlar else f"{temel}{t}"
        fav = random.randint(1, 18) if random.random() < 0.7 else None
        hesap = ilk_gun + timedelta(minutes=random.randint(0, 7 * 24 * 60 - 1))
    kullanilan_adlar.add(ad)
    kayit = ilk_gun + timedelta(minutes=random.randint(0, 7 * 24 * 60 - 1))
    if t > 2:
        # takim, hesap acildiktan sonra kurulur: iki zamanin kucugu hesap, buyugu takim (ve lig
        # uyelikleri) zamani olur. Rastgele sayi cagrilarinin sirasi degismedigi icin verinin geri
        # kalani (transferler, fiyatlar, ligler) ayni tohumla ayni kalir.
        hesap, kayit = min(hesap, kayit), max(hesap, kayit)
        wu.writerow([uid, ad, f"{ad}@example.com", SIFRE_HASH, "KULLANICI", fav or "", hesap])
    takimlar.append(dict(id=t, uid=uid, fav=fav, kayit=kayit,
                         ad=(f"{ad} FC" if t <= 2 else
                             f"{fake.last_name()} {random.choice(['FC', 'United', 'Spor', 'Gücü', 'Yıldızları', 'Kartalları', 'Aslanları', 'City'])}"),
                         aktiflik=random.uniform(0.3, 1.7), hak=0))
fu.close()

fiyat10 = {pid: p["fiyat10"] for pid, p in oyuncular.items()}
mevki_oyunculari = defaultdict(list)
for p in oyuncular.values():
    mevki_oyunculari[p["mevki"]].append(p["id"])


def ilk_kadro(tk):
    for _ in range(50):
        kadro, butce, kulup_say = [], 1000, Counter()
        slotlar = [m for m, n in KADRO_KOTASI.items() for _ in range(n)]
        random.shuffle(slotlar)
        tamam = True
        for idx, m in enumerate(slotlar):
            rezerv = sum(min(fiyat10[x] for x in mevki_oyunculari[k]) for k in slotlar[idx + 1:])
            adaylar = [pid for pid in mevki_oyunculari[m] if pid not in kadro
                       and kulup_say[oyuncular[pid]["kulup"]] < 3
                       and fiyat10[pid] <= butce - rezerv]
            if not adaylar:
                tamam = False
                break
            pid = sec(adaylar, [oyuncular[x]["q"] ** 3 + 0.05 for x in adaylar])
            kadro.append(pid)
            butce -= fiyat10[pid]
            kulup_say[oyuncular[pid]["kulup"]] += 1
        if tamam:
            return kadro, butce
    raise RuntimeError("ilk kadro kurulamadi")


for tk in takimlar:
    tk["kadro"], tk["bakiye10"] = ilk_kadro(tk)

form = Counter()          # oyuncunun son 3 haftalik form puani


def form_guncelle(son_hafta):
    form.clear()
    for h in range(max(1, son_hafta - 2), son_hafta + 1):
        form.update(hafta_formu.get(h, {}))


def ilk11_sec(kadro):
    skor = {pid: oyuncular[pid]["q"] + 0.06 * form[pid] + random.random() * 0.4 for pid in kadro}
    by = defaultdict(list)
    for pid in kadro:
        by[oyuncular[pid]["mevki"]].append(pid)
    for m in by:
        by[m].sort(key=lambda x: -skor[x])
    d, o, fv = random.choice(DIZILISLER)
    ilk11 = by["KL"][:1] + by["DF"][:d] + by["OS"][:o] + by["FV"][:fv]
    kaptan = max(ilk11[1:], key=lambda x: skor[x] + random.random() * 0.3)
    return set(ilk11), kaptan


fks, wks = yazici("kadrosecimi", ["takim_id", "hafta_id", "oyuncu_id", "ilk11_mi", "kaptan_mi"])


def kadro_yaz(hafta):
    for tk in takimlar:
        ilk11, kaptan = ilk11_sec(tk["kadro"])
        for pid in tk["kadro"]:
            wks.writerow([tk["id"], hafta, pid, b(pid in ilk11), b(pid == kaptan)])


# --------------------------------------------------------------- transfer planlamasi
print("Gunluk transferler ve gece fiyat guncellemeleri...")
plan = defaultdict(list)           # (tarih, hafta) -> [takim, ...]
for h in range(2, ACIK_HAFTA + 1):
    bas, son = kapanis(h - 1).date(), kapanis(h).date()
    gunler = [bas + timedelta(days=i) for i in range((son - bas).days + 1)]
    for tk in takimlar:
        for _ in range(min(4, poisson(1.1 * tk["aktiflik"]))):
            # gun agirliklari: Cuma(kapanis sonrasi) Cmt Paz Pzt Sal Car Per Cuma(kapanis oncesi)
            gun = random.choices(gunler, weights=[1, 1, 2, 7, 4, 2, 3, 6][:len(gunler)])[0]
            if gun <= BUGUN:
                plan[(gun, h)].append(tk)

ftr, wtr = yazici("transfer", ["transfer_id", "takim_id", "hafta_id", "cikan_oyuncu_id",
                               "giren_oyuncu_id", "tarih", "puan_cezasi"])
ffy, wfy = yazici("oyuncufiyatgecmisi", ["oyuncu_id", "tarih", "fiyat"])
transfer_id = 0
ESIK = TAKIM_SAYISI * 0.01                                    # kural 9: takim sayisinin %1'i


def transfer_yap(tk, hafta, gun, net):
    global transfer_id
    if tk["hak"] == 0 and random.random() > 0.35:              # ceza almamak icin cogu menajer vazgecer
        return
    kadro = tk["kadro"]
    cikan = sec(kadro, [math.exp(-0.5 * form[p]) + 0.01 for p in kadro])     # formsuzlar satilir
    m = oyuncular[cikan]["mevki"]
    kulup_say = Counter(oyuncular[p]["kulup"] for p in kadro if p != cikan)
    ust = tk["bakiye10"] + fiyat10[cikan]
    adaylar = [p for p in mevki_oyunculari[m] if p not in kadro and fiyat10[p] <= ust
               and kulup_say[oyuncular[p]["kulup"]] < 3]               # kural 3, 4, 7
    if not adaylar:
        return
    giren = sec(adaylar, [math.exp(0.5 * form[p]) * (oyuncular[p]["q"] + 0.2) for p in adaylar])  # formdakilere akin
    ceza = 0
    if tk["hak"] > 0:
        tk["hak"] -= 1
    else:
        ceza = -4                                                      # kural 8
    tk["kadro"][kadro.index(cikan)] = giren
    tk["bakiye10"] = ust - fiyat10[giren]
    transfer_id += 1
    wtr.writerow([transfer_id, tk["id"], hafta, cikan, giren, gun, ceza])
    net[giren] += 1
    net[cikan] -= 1


gun = SEZON_BASLANGIC
for pid in oyuncular:
    wfy.writerow([pid, gun, fiyat(fiyat10[pid])])
while gun <= BUGUN:
    net = Counter()
    for h in range(1, ACIK_HAFTA + 1):
        bas = kapanis(h - 1).date() if h > 1 else SEZON_BASLANGIC
        if not (bas <= gun <= kapanis(h).date()):
            continue
        gunun = plan.get((gun, h), [])
        random.shuffle(gunun)
        for tk in gunun:
            transfer_yap(tk, h, gun, net)
        if gun == kapanis(h).date() and h <= OYNANAN_HAFTA:           # transfer kilidi
            form_guncelle(h - 1)
            kadro_yaz(h)
            for tk in takimlar:
                tk["hak"] = min(5, tk["hak"] + 1)
    if gun == BUGUN:            # bu gecenin guncellemesini demoda yonetici calistirir
        break
    # gece fiyat guncellemesi (kural 9)
    for pid, n in net.items():
        if n > ESIK:
            fiyat10[pid] += 1
        elif n < -ESIK:
            fiyat10[pid] = max(40, fiyat10[pid] - 1)
    gun += timedelta(days=1)
    if gun <= BUGUN:
        for pid in oyuncular:
            wfy.writerow([pid, gun, fiyat(fiyat10[pid])])
form_guncelle(OYNANAN_HAFTA)
kadro_yaz(ACIK_HAFTA)               # acik haftanin bugunku kadrolari
for fh in (fks, ftr, ffy):
    fh.close()

for p in oyuncular.values():
    oyuncu_satirlari.writerow([p["id"], p["ad"], p["dogum"], p["mevki"], fiyat(fiyat10[p["id"]]), p["kulup"]])
oyuncu_dosyasi.close()

f, w = yazici("fantezitakim", ["takim_id", "kullanici_id", "sezon_id", "takim_adi", "bakiye", "transfer_hakki"])
for tk in takimlar:
    w.writerow([tk["id"], tk["uid"], SEZON_ID, tk["ad"][:40], fiyat(tk["bakiye10"]), tk["hak"]])
f.close()

# ================================================================= LIGLER
print("Ligler ve H2H fiksturleri...")
fl, wl = yazici("lig", ["lig_id", "ad", "sezon_id", "lig_turu", "olusturma_tarihi"])
fgl, wgl = yazici("genellig", ["lig_id", "kulup_id"])
fol, wol = yazici("ozellig", ["lig_id", "davet_kodu", "lig_formati", "kurucu_takim_id"])
flu, wlu = yazici("liguyeligi", ["lig_id", "takim_id", "katilma_tarihi"])
flm, wlm = yazici("ligmaci", ["lig_id", "hafta_id", "ev_takim_id", "dep_takim_id"])

wl.writerow([1, "Genel Lig 2026", SEZON_ID, "GENEL", ilk_gun])
wgl.writerow([1, ""])
for tk in takimlar:
    wlu.writerow([1, tk["id"], tk["kayit"]])
for kid, (ad, *_rest) in enumerate(KULUPLER, 1):
    lid = kid + 1
    wl.writerow([lid, f"{ad} Taraftar Ligi", SEZON_ID, "GENEL", ilk_gun])
    wgl.writerow([lid, kid])
for tk in takimlar:
    if tk["fav"]:
        wlu.writerow([tk["fav"] + 1, tk["id"], tk["kayit"]])

kodlar = set()
lig_id = 19
ozel_lig_sayisi = 0
h2h_listesi = []
demo_ligleri = {0: ("Kampüs Ligi", "KLASIK"), 1: ("TOBB H2H Ligi", "H2H")}
for tur_no in range(2):                     # her takim 2 ozel lige girer
    sira = [1, 2] + random.sample(range(3, TAKIM_SAYISI + 1), TAKIM_SAYISI - 2)
    for k in range(0, TAKIM_SAYISI - OZEL_LIG_BOYUTU + 1, OZEL_LIG_BOYUTU):
        uyeler = [takimlar[t - 1] for t in sira[k:k + OZEL_LIG_BOYUTU]]
        lig_id += 1
        ozel_lig_sayisi += 1
        if k == 0:
            ad, bicim = demo_ligleri[tur_no]
        else:
            ad = f"{fake.city()} {random.choice(['Dostlar', 'Ofis', 'Mahalle', 'Kuzenler', 'Yurt', 'Sınıf'])} Ligi"
            bicim = "H2H" if random.random() < H2H_ORANI else "KLASIK"
        while True:
            kod = "".join(random.choices(string.ascii_uppercase + string.digits, k=8))
            if kod not in kodlar:
                kodlar.add(kod)
                break
        kurulus = max(u["kayit"] for u in uyeler[:1])
        wl.writerow([lig_id, ad[:60], SEZON_ID, "OZEL", kurulus])
        wol.writerow([lig_id, kod, bicim, uyeler[0]["id"]])
        son_katilim = kapanis(1) - timedelta(hours=6)
        for u in uyeler:
            bas = max(u["kayit"], kurulus)
            katilma = bas + (son_katilim - bas) * random.random() if son_katilim > bas else bas
            wlu.writerow([lig_id, u["id"], katilma])
        if bicim == "H2H":
            ids = [u["id"] for u in uyeler]
            yarim = fikstur(ids)[:OZEL_LIG_BOYUTU - 1]            # tek devre: 7 tur
            for h in range(1, TOPLAM_HAFTA + 1):
                for a, c in yarim[(h - 1) % len(yarim)]:
                    if ((h - 1) // len(yarim)) % 2 == 1:
                        a, c = c, a
                    wlm.writerow([lig_id, h, a, c])
for fh in (fl, fgl, fol, flu, flm):
    fh.close()

print(f"Bitti. {mac_id} mac, {transfer_id} transfer, {ozel_lig_sayisi} ozel lig -> {OUT}/")
