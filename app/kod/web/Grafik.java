package web;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Basit cizgi grafigi: sablonda SVG polyline olarak cizilecek nokta listesi hazirlar. */
final class Grafik {

    private Grafik() {
    }

    static Map<String, Object> cizgi(List<Map<String, Object>> satirlar, String sutun, int genislik, int yukseklik) {
        Map<String, Object> g = new HashMap<>();
        g.put("genislik", genislik);
        g.put("yukseklik", yukseklik);
        if (satirlar.size() < 2) {
            g.put("noktalar", "");
            return g;
        }
        double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
        for (Map<String, Object> s : satirlar) {
            double v = ((Number) s.get(sutun)).doubleValue();
            min = Math.min(min, v);
            max = Math.max(max, v);
        }
        if (max == min) max = min + 1;
        int bosluk = 8;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < satirlar.size(); i++) {
            double v = ((Number) satirlar.get(i).get(sutun)).doubleValue();
            double x = bosluk + (genislik - 2.0 * bosluk) * i / (satirlar.size() - 1);
            double y = bosluk + (yukseklik - 2.0 * bosluk) * (1 - (v - min) / (max - min));
            sb.append(String.format(Locale.ROOT, "%.1f,%.1f ", x, y));
        }
        g.put("noktalar", sb.toString().trim());
        g.put("min", satirlar.stream().map(s -> s.get(sutun)).min((a, b) -> Double.compare(
                ((Number) a).doubleValue(), ((Number) b).doubleValue())).orElse(0));
        g.put("max", satirlar.stream().map(s -> s.get(sutun)).max((a, b) -> Double.compare(
                ((Number) a).doubleValue(), ((Number) b).doubleValue())).orElse(0));
        return g;
    }
}
