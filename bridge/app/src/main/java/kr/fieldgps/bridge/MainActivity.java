package kr.fieldgps.bridge;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Locale;

public class MainActivity extends Activity {
    private TextView status, coords, raw;
    private Button toggle;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() { public void run() { refresh(); h.postDelayed(this, 500); } };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        int pad = dp(16);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL); root.setPadding(pad, pad, pad, pad);
        TextView title = text("SurPad 브릿지", 26, true); root.addView(title);
        root.addView(text("SurPad의 실시간 위치 신호를 받아 태블릿 위치로 넘겨줍니다. 현장 측설 웹 앱이 이 위치를 읽습니다.", 15, false));
        status = text("", 22, true); status.setPadding(0, dp(12), 0, dp(4)); root.addView(status);
        coords = text("", 18, false); coords.setTypeface(Typeface.MONOSPACE); root.addView(coords);
        toggle = button("", v -> onToggle()); root.addView(toggle);
        root.addView(button("개발자 옵션 열기 (모의 위치 앱 선택)", v -> {
            try { startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)); }
            catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
        }));
        root.addView(button("측설 웹 앱 열기", v -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://nanboon1.github.io/field-gps/")))));
        root.addView(button("신호 원문 복사", v -> {
            ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("surpad", BridgeService.lastRaw));
            Toast.makeText(this, "복사했습니다", Toast.LENGTH_SHORT).show();
        }));
        root.addView(text("받은 신호 원문", 16, true));
        raw = text("", 13, false); raw.setTypeface(Typeface.MONOSPACE); raw.setTextIsSelectable(true); root.addView(raw);
        ScrollView sv = new ScrollView(this); sv.addView(root); setContentView(sv);
    }

    @Override protected void onResume() { super.onResume(); h.post(tick); }
    @Override protected void onPause() { super.onPause(); h.removeCallbacks(tick); }

    private void onToggle() {
        if (BridgeService.running) { stopService(new Intent(this, BridgeService.class)); return; }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                || Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            String[] p = Build.VERSION.SDK_INT >= 33
                    ? new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS}
                    : new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
            requestPermissions(p, 1); return;
        }
        startForegroundService(new Intent(this, BridgeService.class));
    }

    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED)
            startForegroundService(new Intent(this, BridgeService.class));
        else Toast.makeText(this, "위치 권한이 있어야 동작합니다", Toast.LENGTH_LONG).show();
    }

    private void refresh() {
        boolean on = BridgeService.running;
        toggle.setText(on ? "위치 전달 중지" : "위치 전달 시작");
        long age = BridgeService.lastAt == 0 ? -1 : (System.currentTimeMillis() - BridgeService.lastAt) / 1000;
        String st = !on ? "꺼짐 — '위치 전달 시작'을 누르세요"
                : BridgeService.count == 0 ? "SurPad 신호 기다리는 중… (SurPad에서 broadcast 켜고 수신기 연결)"
                : age > 3 ? "SurPad 신호 끊김 (" + age + "초 전)" : BridgeService.lastStatus;
        status.setText(st);
        status.setTextColor(st.startsWith("위치 전달 중") ? Color.rgb(10, 157, 74) : Color.rgb(201, 90, 0));
        Parser.Result r = BridgeService.last;
        StringBuilder sb = new StringBuilder();
        sb.append("받은 신호: ").append(BridgeService.count).append("개\n");
        if (r != null) {
            sb.append(String.format(Locale.ROOT, "위도  %s\n경도  %s\n높이  %s\n해    %s  위성 %s  HRMS %s\n",
                    Double.isNaN(r.lat) ? "-" : String.format(Locale.ROOT, "%.9f", r.lat),
                    Double.isNaN(r.lon) ? "-" : String.format(Locale.ROOT, "%.9f", r.lon),
                    Double.isNaN(r.alt) ? "-" : String.format(Locale.ROOT, "%.3f", r.alt),
                    r.fixLabel(), r.sats < 0 ? "-" : String.valueOf(r.sats), Double.isNaN(r.hrms) ? "-" : String.format(Locale.ROOT, "%.3f", r.hrms)));
            if (!r.latKey.isEmpty()) sb.append("(항목: ").append(r.latKey).append(", ").append(r.lonKey).append(r.altKey.isEmpty() ? "" : ", " + r.altKey).append(")\n");
        }
        if (!BridgeService.mockError.isEmpty()) sb.append("\n⚠ ").append(BridgeService.mockError).append('\n');
        coords.setText(sb.toString());
        raw.setText(BridgeService.lastRaw.isEmpty() ? "(아직 없음)" : BridgeService.lastRaw);
    }

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(Color.rgb(17, 17, 17));
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD); t.setPadding(0, dp(4), 0, dp(4)); return t;
    }
    private Button button(String s, android.view.View.OnClickListener l) {
        Button b = new Button(this); b.setText(s); b.setTextSize(18); b.setAllCaps(false); b.setMinHeight(dp(60)); b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8); b.setLayoutParams(lp); b.setGravity(Gravity.CENTER); return b;
    }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
