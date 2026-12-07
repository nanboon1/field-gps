package kr.fieldgps.bridge;

import android.os.Bundle;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** SurPad 브로드캐스트의 extras를 펼쳐서 위경도/높이/해 상태를 찾아낸다. 항목 이름을 모르므로 이름으로 추측한다. */
final class Parser {
    static final class Result {
        double lat = Double.NaN, lon = Double.NaN, alt = Double.NaN, hrms = Double.NaN, vrms = Double.NaN;
        String fix = ""; int sats = -1;
        String latKey = "", lonKey = "", altKey = "";
        boolean ok() { return !Double.isNaN(lat) && !Double.isNaN(lon) && Math.abs(lat) <= 90 && Math.abs(lon) <= 180 && !(lat == 0 && lon == 0); }
        String fixLabel() {
            String f = fix.toLowerCase(Locale.ROOT);
            if (f.contains("float") || f.equals("5") || f.contains("부동")) return "Float";
            if (f.contains("fix") || f.equals("4") || f.contains("고정")) return "Fixed";
            if (f.contains("dgps") || f.contains("diff") || f.equals("2")) return "DGPS";
            if (f.contains("single") || f.contains("auto") || f.equals("1") || f.contains("단독")) return "Single";
            return fix.isEmpty() ? "?" : fix;
        }
        float accuracy() {
            if (!Double.isNaN(hrms) && hrms > 0 && hrms < 100) return (float) hrms;
            switch (fixLabel()) { case "Fixed": return 0.02f; case "Float": return 0.3f; case "DGPS": return 1f; default: return 5f; }
        }
    }

    static Map<String, Object> flatten(Bundle b) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (b != null) walk("", b, out);
        return out;
    }

    private static void walk(String prefix, Object v, Map<String, Object> out) {
        if (v instanceof Bundle) {
            Bundle b = (Bundle) v;
            for (String k : b.keySet()) walk(prefix.isEmpty() ? k : prefix + "." + k, b.get(k), out);
        } else if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v;
            for (Iterator<String> it = o.keys(); it.hasNext(); ) { String k = it.next(); walk(prefix.isEmpty() ? k : prefix + "." + k, o.opt(k), out); }
        } else if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            for (int i = 0; i < a.length(); i++) walk(prefix + "[" + i + "]", a.opt(i), out);
        } else if (v instanceof String) {
            String s = ((String) v).trim();
            out.put(prefix, s);
            try {
                if (s.startsWith("{")) walk(prefix, new JSONObject(s), out);
                else if (s.startsWith("[")) walk(prefix, new JSONArray(s), out);
            } catch (Exception ignored) { }
        } else {
            out.put(prefix, v);
        }
    }

    static Double num(Object v) {
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof String) { try { return Double.parseDouble(((String) v).trim()); } catch (Exception e) { return null; } }
        return null;
    }

    static Result parse(Map<String, Object> m) {
        Result r = new Result();
        for (Map.Entry<String, Object> e : m.entrySet()) {
            Object v = e.getValue();
            if (v instanceof String && ((String) v).startsWith("$") && ((String) v).contains("GGA")) parseGga((String) v, r);
        }
        for (Map.Entry<String, Object> e : m.entrySet()) {
            String full = e.getKey().toLowerCase(Locale.ROOT);
            String k = full.substring(full.lastIndexOf('.') + 1);
            Object v = e.getValue(); Double d = num(v);
            if (k.contains("lat") && d != null && Double.isNaN(r.lat) || k.equals("b") && d != null && Double.isNaN(r.lat)) { r.lat = d; r.latKey = e.getKey(); }
            else if ((k.contains("lon") || k.contains("lng")) && d != null && Double.isNaN(r.lon) || k.equals("l") && d != null && Double.isNaN(r.lon)) { r.lon = d; r.lonKey = e.getKey(); }
            else if ((k.contains("alt") || k.contains("height") || k.equals("h") || k.contains("elev")) && d != null && Double.isNaN(r.alt) && !k.contains("antenna") && !k.contains("pole")) { r.alt = d; r.altKey = e.getKey(); }
            else if (k.contains("hrms") && d != null) r.hrms = d;
            else if (k.contains("vrms") && d != null) r.vrms = d;
            else if ((k.contains("sat") && !k.contains("status")) && d != null && r.sats < 0) r.sats = (int) Math.round(d);
            else if ((k.contains("status") || k.contains("solution") || k.contains("fix") || k.contains("quality") || k.contains("state")) && r.fix.isEmpty() && v != null) r.fix = String.valueOf(v);
        }
        return r;
    }

    private static void parseGga(String s, Result r) {
        try {
            String[] f = s.split("\\*")[0].split(",");
            if (f.length < 10 || f[2].isEmpty()) return;
            double la = Double.parseDouble(f[2].substring(0, 2)) + Double.parseDouble(f[2].substring(2)) / 60.0;
            if ("S".equals(f[3])) la = -la;
            double lo = Double.parseDouble(f[4].substring(0, 3)) + Double.parseDouble(f[4].substring(3)) / 60.0;
            if ("W".equals(f[5])) lo = -lo;
            r.lat = la; r.lon = lo; r.latKey = "NMEA GGA"; r.lonKey = "NMEA GGA";
            r.fix = f[6]; if (!f[7].isEmpty()) r.sats = Integer.parseInt(f[7]);
            if (!f[9].isEmpty()) { r.alt = Double.parseDouble(f[9]) + (f.length > 11 && !f[11].isEmpty() ? Double.parseDouble(f[11]) : 0); r.altKey = "NMEA GGA (타원체고)"; }
        } catch (Exception ignored) { }
    }

    static String dump(Map<String, Object> m) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Object> e : m.entrySet()) {
            Object v = e.getValue();
            sb.append(e.getKey()).append(" = ").append(String.valueOf(v));
            if (v != null) sb.append("   (").append(v.getClass().getSimpleName()).append(')');
            sb.append('\n');
        }
        return sb.toString();
    }
}
