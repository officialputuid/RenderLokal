package com.minz.render;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * Foreground service RenderLokal: menjaga proses render tetap hidup saat
 * aplikasi diminimalkan / layar mati, menampilkan notifikasi progres
 * (persen + ETA + tombol Batal), dan memegang partial wake lock selama render.
 * Mesin rendernya sendiri tetap thread di MainActivity (proses yang sama).
 */
public class RenderService extends Service {
    private String tr(String id, String en) {
        // Bahasa mengikuti pilihan di aplikasi: default EN, switch ID.
        String lang = getSharedPreferences("renderlokal", MODE_PRIVATE).getString("lang", "en");
        return "id".equals(lang) ? id : en;
    }
    public static final String ACTION_START = "com.minz.render.START";
    public static final String ACTION_UPDATE = "com.minz.render.UPDATE";
    public static final String ACTION_STOP = "com.minz.render.STOP";
    public static final String ACTION_CANCEL = "com.minz.render.CANCEL";
    private static final String CHANNEL = "renderlokal";
    private static final int NOTIF_ID = 77;
    private PowerManager.WakeLock wakeLock;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_CANCEL.equals(action)) {
            MainActivity.requestCancelFromNotification();
            updateNotification(-1, tr("Membatalkan render…","Cancelling render…"));
            return START_STICKY;
        }
        if (ACTION_STOP.equals(action)) {
            releaseWakeLock();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        // START / UPDATE
        ensureChannel();
        acquireWakeLock();
        int pct = intent != null ? intent.getIntExtra("pct", 0) : 0;
        String text = intent != null ? intent.getStringExtra("text") : null;
        Notification notif = buildNotification(pct, text != null ? text : tr("Render berjalan…","Rendering…"));
        boolean started = false;
        if (Build.VERSION.SDK_INT >= 29) {
            // startForeground(id, notif, type) via refleksi (jar compile API 23);
            // type 2 = FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK, wajib di Android 14+.
            try {
                getClass().getMethod("startForeground", int.class, Notification.class, int.class)
                    .invoke(this, NOTIF_ID, notif, 2);
                started = true;
            } catch (Exception ignored) {}
        }
        if (!started) {
            // Jangan pernah force close hanya karena notifikasi foreground
            // ditolak OS (mis. Android 14 tanpa tipe service di manifest):
            // render tetap jalan, hanya tanpa notifikasi progres.
            try { startForeground(NOTIF_ID, notif); }
            catch (Exception ignored) {}
        }
        return START_STICKY;
    }

    private void updateNotification(int pct, String text) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIF_ID, buildNotification(pct, text));
    }

    private Notification buildNotification(int pct, String text) {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent cancel = new Intent(this, RenderService.class);
        cancel.setAction(ACTION_CANCEL);
        PendingIntent cancelPi = PendingIntent.getService(this, 1, cancel,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this);
        if (Build.VERSION.SDK_INT >= 26) {
            try { b.getClass().getMethod("setChannelId", String.class).invoke(b, CHANNEL); }
            catch (Exception ignored) {}
        }
        b.setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(tr("RenderLokal — render berjalan","RenderLokal — rendering"))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, tr("Batalkan","Cancel"), cancelPi);
        if (pct >= 0) b.setProgress(100, pct, false);
        else b.setProgress(0, 0, true);
        return b.build();
    }

    private void ensureChannel() {
        // NotificationChannel (API 26+) dibuat lewat refleksi: jar compile kita API 23.
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            Object existing = nm.getClass().getMethod("getNotificationChannel", String.class)
                .invoke(nm, CHANNEL);
            if (existing != null) return;
            Class<?> chCls = Class.forName("android.app.NotificationChannel");
            Object ch = chCls.getConstructor(String.class, CharSequence.class, int.class)
                .newInstance(CHANNEL, tr("Progres render","Render progress"), 2 /* IMPORTANCE_LOW */);
            chCls.getMethod("setDescription", String.class)
                .invoke(ch, tr("Notifikasi progres render video RenderLokal","RenderLokal video render progress notifications"));
            nm.getClass().getMethod("createNotificationChannel", chCls).invoke(nm, ch);
        } catch (Exception ignored) {}
    }

    private void acquireWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) return;
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm == null) return;
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RenderLokal:render");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire(2 * 60 * 60 * 1000L); // maks 2 jam, dilepas saat render selesai
    }
    private void releaseWakeLock() {
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); }
        catch (Exception ignored) {}
        wakeLock = null;
    }
    @Override public void onDestroy() {
        releaseWakeLock();
        super.onDestroy();
    }
}
