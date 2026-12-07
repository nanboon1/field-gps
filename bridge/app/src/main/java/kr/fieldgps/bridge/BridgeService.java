package kr.fieldgps.bridge;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.location.Criteria;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import java.util.Map;

public class BridgeService extends Service {
    static final String ACTION = "com.geo.surpad.simple.action";
    static final String TAG = "SurPadBridge";
    static volatile boolean running = false;
    static volatile long count = 0, lastAt = 0;
    static volatile String lastRaw = "", lastStatus = "아직 신호 없음", mockError = "";
    static volatile Parser.Result last = null;

    private LocationManager lm;
    private PowerManager.WakeLock wake;
    private boolean mockReady = false;
    private final String[] providers = Build.VERSION.SDK_INT >= 31
            ? new String[]{LocationManager.GPS_PROVIDER, LocationManager.FUSED_PROVIDER}
            : new String[]{LocationManager.GPS_PROVIDER};

    private final BroadcastReceiver rx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            count++; lastAt = System.currentTimeMillis();
            Map<String, Object> m = Parser.flatten(i.getExtras());
            String raw = "action: " + i.getAction() + "\n" + (i.getDataString() != null ? "data: " + i.getDataString() + "\n" : "") + Parser.dump(m);
            lastRaw = raw;
            if (count <= 20 || count % 50 == 0) Log.i(TAG, "#" + count + "\n" + raw);
            Parser.Result r = Parser.parse(m);
            last = r;
            if (r.ok()) push(r); else lastStatus = "신호는 오지만 위경도를 찾지 못함 (아래 원문 참고)";
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("bridge", "SurPad 브릿지", NotificationManager.IMPORTANCE_LOW));
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "bridge").setContentTitle("SurPad 위치 전달 중")
                .setContentText("SurPad 좌표를 태블릿 위치로 보내고 있습니다").setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentIntent(pi).setOngoing(true).build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        else startForeground(1, n);
        wake = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bridge:rx");
        wake.acquire();
        IntentFilter f = new IntentFilter(ACTION);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rx, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(rx, f);
        setupMock();
        running = true;
    }

    private void setupMock() {
        mockReady = false; mockError = "";
        for (String p : providers) {
            try {
                try { lm.removeTestProvider(p); } catch (Exception ignored) { }
                lm.addTestProvider(p, false, false, false, false, true, true, true, Criteria.POWER_LOW, Criteria.ACCURACY_FINE);
                lm.setTestProviderEnabled(p, true);
                mockReady = true;
            } catch (SecurityException e) {
                mockError = "모의 위치 앱으로 선택되지 않았습니다. 개발자 옵션 → 모의 위치 앱 선택 → 'SurPad 브릿지'를 고르세요.";
            } catch (Exception e) {
                if (p.equals(LocationManager.GPS_PROVIDER)) mockError = "모의 위치 준비 실패: " + e.getMessage();
            }
        }
    }

    private void push(Parser.Result r) {
        if (!mockReady) { setupMock(); if (!mockReady) { lastStatus = "신호 수신 중 · 위치 전달 안 됨"; return; } }
        for (String p : providers) {
            try {
                Location l = new Location(p);
                l.setLatitude(r.lat); l.setLongitude(r.lon);
                if (!Double.isNaN(r.alt)) l.setAltitude(r.alt);
                l.setAccuracy(r.accuracy());
                if (!Double.isNaN(r.vrms) && r.vrms > 0) l.setVerticalAccuracyMeters((float) r.vrms);
                l.setTime(System.currentTimeMillis());
                l.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
                lm.setTestProviderLocation(p, l);
            } catch (SecurityException e) {
                mockReady = false; mockError = "모의 위치 앱으로 선택되지 않았습니다. 개발자 옵션 → 모의 위치 앱 선택 → 'SurPad 브릿지'를 고르세요.";
            } catch (Exception ignored) { }
        }
        lastStatus = mockReady ? "위치 전달 중 · " + r.fixLabel() : "신호 수신 중 · 위치 전달 안 됨";
    }

    @Override public int onStartCommand(Intent i, int flags, int id) { return START_STICKY; }

    @Override public void onDestroy() {
        running = false;
        try { unregisterReceiver(rx); } catch (Exception ignored) { }
        for (String p : providers) { try { lm.removeTestProvider(p); } catch (Exception ignored) { } }
        if (wake != null && wake.isHeld()) wake.release();
        lastStatus = "중지됨";
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
