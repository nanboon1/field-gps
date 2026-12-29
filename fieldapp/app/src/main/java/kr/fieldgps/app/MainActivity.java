package kr.fieldgps.app;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.WindowManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

/** 현장 GPS: 웹 화면(index.html)을 앱 안에 넣고, SurPad 신호를 직접 받아 화면에 넘겨준다. 모의 위치 설정이 필요 없다. */
public class MainActivity extends Activity {
    static final String SURPAD_ACTION = "com.geo.surpad.simple.action";
    static final String HOST = "appassets.androidplatform.net";
    static final String HOME = "https://" + HOST + "/index.html";
    private static final int PICK = 7;

    private WebView web;
    private ValueCallback<Uri[]> pending;
    private boolean pageReady = false;
    private ToneGenerator tone;

    private final BroadcastReceiver rx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (!pageReady || web == null) return;
            Parser.Result r = Parser.parse(Parser.flatten(i.getExtras()));
            if (!r.ok()) return;
            String js = String.format(Locale.ROOT, "window.__spFix&&__spFix(%.10f,%.10f,%s,%.4f,'%s','%s')",
                    r.lat, r.lon, Double.isNaN(r.alt) ? "null" : String.format(Locale.ROOT, "%.4f", r.alt),
                    r.accuracy(), r.fixLabel().replace("'", ""), r.utc.replaceAll("[^0-9A-Za-z:.\\- ]", ""));
            js += String.format(Locale.ROOT, ";window.__spImu&&__spImu(%d,%d)", r.openTilt, r.tiltAvail);
            web.evaluateJavascript(js, null);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setVolumeControlStream(AudioManager.STREAM_MUSIC); // 음량 버튼 = 저장 소리 크기
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setGeolocationEnabled(true);
        s.setAllowFileAccess(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        // 배경지도(오픈스트리트맵) 이용 정책: 어떤 앱인지 알 수 있는 이름을 붙여 접속한다
        s.setUserAgentString(s.getUserAgentString() + " FieldGPS/" + appVersion() + " (kr.fieldgps.app)");
        web.addJavascriptInterface(new Bridge(), "FieldApp");
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (!HOST.equals(u.getHost())) return null;
                return asset(u.getPath());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (HOST.equals(u.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                return true;
            }
            @Override public void onPageFinished(WebView v, String url) { pageReady = true; }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
                cb.invoke(origin, true, false);
            }
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (pending != null) pending.onReceiveValue(null);
                pending = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                try { startActivityForResult(Intent.createChooser(i, "파일 선택"), PICK); }
                catch (Exception e) { pending = null; return false; }
                return true;
            }
        });
        IntentFilter f = new IntentFilter(SURPAD_ACTION);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rx, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(rx, f);
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
        if (b != null) web.restoreState(b);
        if (web.getUrl() == null) web.loadUrl(HOME);
    }

    private WebResourceResponse asset(String path) {
        if (path == null || path.equals("/") || path.isEmpty()) path = "/index.html";
        String name = path.substring(1);
        try (InputStream in = getAssets().open(name)) {
            byte[] data = readAll(in);
            if (name.equals("index.html")) {
                String html = new String(data, StandardCharsets.UTF_8);
                int at = html.indexOf("<head>");
                String tag = "<script src=\"/shim.js\"></script>";
                html = at >= 0 ? html.substring(0, at + 6) + tag + html.substring(at + 6) : tag + html;
                data = html.getBytes(StandardCharsets.UTF_8);
            }
            return new WebResourceResponse(mime(name), "utf-8", new ByteArrayInputStream(data));
        } catch (Exception e) {
            WebResourceResponse r = new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
            r.setStatusCodeAndReasonPhrase(404, "Not Found");
            return r;
        }
    }

    private static String mime(String n) {
        n = n.toLowerCase(Locale.ROOT);
        if (n.endsWith(".html")) return "text/html";
        if (n.endsWith(".js")) return "application/javascript";
        if (n.endsWith(".css")) return "text/css";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".json")) return "application/json";
        return "application/octet-stream";
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[16384]; int n;
        while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
        return o.toByteArray();
    }

    /** 웹 화면에서 부르는 기능 (shim.js 참고) */
    final class Bridge {
        @JavascriptInterface public void saveFile(String name, String mime, String b64) {
            byte[] data = Base64.decode(b64, Base64.DEFAULT);
            String safe = name.replaceAll("[\\\\/:*?\"<>|]", "_");
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Downloads.DISPLAY_NAME, safe);
                    cv.put(MediaStore.Downloads.MIME_TYPE, mime == null || mime.isEmpty() ? "application/octet-stream" : mime.split(";")[0]);
                    cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) { out.write(data); }
                } else {
                    File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                    dir.mkdirs();
                    try (OutputStream out = new FileOutputStream(new File(dir, safe))) { out.write(data); }
                }
                toast("다운로드 폴더에 저장: " + safe);
            } catch (Exception e) {
                toast("저장 실패: " + e.getMessage());
            }
        }
        /** 다운로드/<폴더>/<이름> 에 저장. 같은 이름이 있으면 덮어쓴다 (관리번호별 파일 BT-110.csv 등) */
        @JavascriptInterface public void saveFileIn(String dir, String name, String mime, String b64) {
            byte[] data = Base64.decode(b64, Base64.DEFAULT);
            String safe = name.replaceAll("[\\\\/:*?\"<>|]", "_");
            String sub = dir.replaceAll("[\\\\/:*?\"<>|.]", "_");
            String type = mime == null || mime.isEmpty() ? "application/octet-stream" : mime.split(";")[0];
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    String rel = Environment.DIRECTORY_DOWNLOADS + "/" + sub + "/";
                    Uri uri = null;
                    try (android.database.Cursor c = getContentResolver().query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            new String[]{MediaStore.MediaColumns._ID},
                            MediaStore.MediaColumns.RELATIVE_PATH + "=? AND " + MediaStore.MediaColumns.DISPLAY_NAME + "=?",
                            new String[]{rel, safe}, null)) {
                        if (c != null && c.moveToFirst())
                            uri = android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0));
                    }
                    if (uri == null) {
                        ContentValues cv = new ContentValues();
                        cv.put(MediaStore.Downloads.DISPLAY_NAME, safe);
                        cv.put(MediaStore.Downloads.MIME_TYPE, type);
                        cv.put(MediaStore.Downloads.RELATIVE_PATH, rel);
                        uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                    }
                    try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) { out.write(data); }
                } else {
                    File d = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), sub);
                    d.mkdirs();
                    try (OutputStream out = new FileOutputStream(new File(d, safe))) { out.write(data); }
                }
            } catch (Exception e) {
                toast("저장 실패: " + e.getMessage());
            }
        }
        /** 다운로드/<폴더>/<이름> 파일 내용을 base64로 돌려준다. 없거나 읽을 수 없으면 빈 글자 (덮어쓰기 전에 예전 파일 확인용) */
        @JavascriptInterface public String readFileIn(String dir, String name) {
            String safe = name.replaceAll("[\\\\/:*?\"<>|]", "_");
            String sub = dir.replaceAll("[\\\\/:*?\"<>|.]", "_");
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    String rel = Environment.DIRECTORY_DOWNLOADS + "/" + sub + "/";
                    try (android.database.Cursor c = getContentResolver().query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            new String[]{MediaStore.MediaColumns._ID},
                            MediaStore.MediaColumns.RELATIVE_PATH + "=? AND " + MediaStore.MediaColumns.DISPLAY_NAME + "=?",
                            new String[]{rel, safe}, null)) {
                        if (c == null || !c.moveToFirst()) return "";
                        Uri uri = android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0));
                        try (InputStream in = getContentResolver().openInputStream(uri)) {
                            return in == null ? "" : Base64.encodeToString(readAll(in), Base64.NO_WRAP);
                        }
                    }
                } else {
                    File f = new File(new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), sub), safe);
                    if (!f.exists()) return "";
                    try (InputStream in = new java.io.FileInputStream(f)) { return Base64.encodeToString(readAll(in), Base64.NO_WRAP); }
                }
            } catch (Exception e) { return ""; }
        }
        @JavascriptInterface public void share(String text) {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, text);
            runOnUiThread(() -> { try { startActivity(Intent.createChooser(i, "보내기")); } catch (Exception ignored) { } });
        }
        @JavascriptInterface public void copy(String text) {
            runOnUiThread(() -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("현장 GPS", text));
            });
        }
        /** 점 저장 소리: 짧게 '삐빅' (미디어 음량을 따름) */
        @JavascriptInterface public void beep() {
            try {
                if (tone == null) tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 100);
                tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 220);
            } catch (Exception ignored) { }
        }
        /** 진동: "60,40,60" = 60ms 울림, 40ms 쉼, 60ms 울림 (진동 모터가 없는 태블릿은 아무 일도 없음) */
        @JavascriptInterface public void vibrate(String pattern) {
            try {
                Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
                if (v == null || !v.hasVibrator()) return;
                String[] a = pattern.split(",");
                long[] t = new long[a.length + 1];
                for (int i = 0; i < a.length; i++) t[i + 1] = Long.parseLong(a[i].trim());
                v.vibrate(VibrationEffect.createWaveform(t, -1));
            } catch (Exception ignored) { }
        }
        /** 다른 앱(SurPad)을 앞으로 불러낸다. 이미 켜져 있으면 새로 시작하지 않고 그 화면 그대로 앞으로 나온다 */
        @JavascriptInterface public boolean openApp(String pkg) {
            try {
                Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
                if (i == null) return false;
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                runOnUiThread(() -> { try { startActivity(i); } catch (Exception ignored) { } });
                return true;
            } catch (Exception e) { return false; }
        }
        @JavascriptInterface public String version() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
        }
    }

    private String appVersion() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
    }

    private void toast(String m) { runOnUiThread(() -> Toast.makeText(this, m, Toast.LENGTH_LONG).show()); }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (req == PICK && pending != null) {
            Uri[] r = null;
            if (res == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    r = new Uri[data.getClipData().getItemCount()];
                    for (int i = 0; i < r.length; i++) r[i] = data.getClipData().getItemAt(i).getUri();
                } else if (data.getData() != null) r = new Uri[]{data.getData()};
            }
            pending.onReceiveValue(r);
            pending = null;
            return;
        }
        super.onActivityResult(req, res, data);
    }

    @Override protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); web.saveState(o); }

    /** 뒤로 가기로 앱이 꺼져서 작업이 날아가지 않도록, 끄지 않고 뒤로 보내기만 한다 */
    @Override public void onBackPressed() { moveTaskToBack(true); }

    @Override protected void onDestroy() {
        try { unregisterReceiver(rx); } catch (Exception ignored) { }
        if (tone != null) tone.release();
        if (web != null) web.destroy();
        super.onDestroy();
    }
}
