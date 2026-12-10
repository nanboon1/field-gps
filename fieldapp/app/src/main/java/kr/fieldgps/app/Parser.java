package kr.fieldgps.app;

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
        String fix = ""; int sats = -1; int fixCode = -1;
        /** SurPad 관측 시각(key_UTCTime) 원문. 같은 관측을 두 번 세지 않기 위해 웹 화면에 넘긴다 */
        String utc = "";
        /** IMU(기울기 보정): -1 = 정보 없음, 0 = 꺼짐/아님, 1 = 켜짐/됨 */
        int openTilt = -1, tiltAvail = -1;
        String latKey = "", lonKey = "", altKey = "";
        boolean ok() { if (fixCode == 0) return false; return !Double.isNaN(lat) && !Double.isNaN(lon) && Math.abs(lat) <= 90 && Math.abs(lon) <= 180 && !(lat == 0 && lon == 0); }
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
        if (v instanceof Boolean) return ((Boolean) v) ? 1.0 : 0.0;
        if (v instanceof String && (((String) v).equalsIgnoreCase("true") || ((String) v).equalsIgnoreCase("false"))) return ((String) v).equalsIgnoreCase("true") ? 1.0 : 0.0;
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof String) { try { return Double.parseDouble(((String) v).trim()); } catch (Exception e) { return null; } }
        return null;
    }

    /** 키 이름 끝부분(대소문자 무시)으로 값을 찾는다. 예: location.KEY_BLH_B */
    static Double get(Map<String, Object> m, String suffix) {
        String s = suffix.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, Object> e : m.entrySet()) {
            String k = e.getKey().toLowerCase(Locale.ROOT);
            if (k.equals(s) || k.endsWith("." + s)) return num(e.getValue());
        }
        return null;
    }

    /** SurPad 4.2 (com.geo.surpad.simple.action) 전용 항목. adb로 확인한 키 이름. */
    static Result parseSurPad(Map<String, Object> m) {
        Double b = get(m, "KEY_BLH_B"), l = get(m, "KEY_BLH_L");
        if (b == null || l == null) return null;
        Result r = new Result();
        Double h = get(m, "KEY_BLH_H"), nn = get(m, "key_neh_n"), ne = get(m, "key_neh_e"), nh = get(m, "key_neh_h");
        Double st = get(m, "solve_status"), hr = get(m, "key_Hrms"), vr = get(m, "key_Vrms"), sl = get(m, "key_GNSSSatLock");
        double[] ll = {b, l, 0}; // 2026-12-07 실측: KEY_BLH_B/L은 십진 도(degree)
        r.lat = ll[0]; r.lon = ll[1];
        r.latKey = "KEY_BLH_B" + (ll[2] == 1 ? "(라디안)" : ll[2] == 2 ? "(도분초)" : ""); r.lonKey = "KEY_BLH_L";
        // 웹 앱의 Z를 SurPad 화면의 Z와 맞추기 위해 key_neh_h(SurPad 좌표계 높이)를 우선 쓴다
        if (nh != null && nh != 0) { r.alt = nh; r.altKey = "key_neh_h"; } else if (h != null) { r.alt = h; r.altKey = "KEY_BLH_H"; }
        if (hr != null && hr > 0) r.hrms = hr;
        if (vr != null && vr > 0) r.vrms = vr;
        if (sl != null) r.sats = (int) Math.round(sl);
        for (Map.Entry<String, Object> e : m.entrySet()) {
            String k = e.getKey().toLowerCase(Locale.ROOT);
            if ((k.equals("key_utctime") || k.endsWith(".key_utctime")) && e.getValue() != null) { r.utc = String.valueOf(e.getValue()); break; }
        }
        Double ot = get(m, "key_OpenTilt"), ta = get(m, "key_TiltAvailable");
        if (ot != null) r.openTilt = ot > 0 ? 1 : 0;
        if (ta != null) r.tiltAvail = ta > 0 ? 1 : 0;
        if (st != null) {
            int s = (int) Math.round(st);
            r.fix = s == 4 ? "Fixed" : s == 5 ? "Float" : s == 2 ? "DGPS" : s == 1 ? "Single" : s == 0 ? "없음(0)" : "상태" + s;
            r.fixCode = s;
        }
        return r;
    }

    /** B/L이 도, 라디안, 도분초(dd.mmss) 중 무엇인지 모를 때 key_neh(EPSG:5186이면)와 가장 가까운 해석을 고른다. */
    static double[] pickLatLon(double b, double l, Double nn, Double ne) {
        double[][] c = {
            {b, l, 0},
            {Math.toDegrees(b), Math.toDegrees(l), 1},
            {dms(b), dms(l), 2}
        };
        if (Math.abs(b) <= Math.PI / 2 && Math.abs(l) <= Math.PI && (Math.abs(b) > 0 || Math.abs(l) > 0) && Math.abs(b) < 1.7 && Math.abs(l) < 3.2 && (nn == null || nn == 0))
            return c[1];
        if (nn == null || ne == null || nn == 0 || ne == 0) return c[0];
        double best = Double.MAX_VALUE; double[] pick = c[0];
        for (double[] k : c) {
            if (Math.abs(k[0]) > 90 || Math.abs(k[1]) > 180) continue;
            double[] ne2 = Tm.toTM(k[0], k[1]);
            double d = Math.hypot(ne2[0] - nn, ne2[1] - ne);
            if (d < best) { best = d; pick = k; }
        }
        return pick;
    }

    static double dms(double v) {
        double s = Math.signum(v), a = Math.abs(v), d = Math.floor(a), mm = Math.floor((a - d) * 100 + 1e-9), ss = ((a - d) * 100 - mm) * 100;
        return s * (d + mm / 60 + ss / 3600);
    }

    static Result parse(Map<String, Object> m) {
        Result sp = parseSurPad(m);
        if (sp != null) return sp;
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
