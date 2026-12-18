package id.rajarasa.pembeli;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.VibrationEffect;
import android.os.Vibrator;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

// Memantau status pesanan pembeli tiap 25 detik walau app tertutup,
// notifikasi lokal saat status berubah. Berhenti setelah selesai.
public class LayananStatus extends Service {
    private volatile boolean jalan = false;
    private Thread utas;

    // Hanya mulai kalau ada pesanan aktif DAN (Android 13+) izin notifikasi
    // diberikan. Kegagalan service tidak boleh menjatuhkan app.
    static void mulai(Context c) {
        try {
            MainActivity.migrasiToken(c);
            SharedPreferences p = MainActivity.prefs(c);
            if (p.getString("id", "").isEmpty()
                    || ("selesai".equals(p.getString("status", ""))
                        && "lunas".equals(p.getString("bayarStatus", ""))
                        && p.getBoolean("strukKasir", false))) return;
            if (Build.VERSION.SDK_INT >= 33
                    && c.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                            != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
            Intent i = new Intent(c, LayananStatus.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Throwable ignored) {}
    }

    static void notifikasi(Context c, String judul, String isi, int id) {
      try {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        String channel = "status-pesanan";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(channel, "Status pesanan",
                    NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Perubahan status pesanan Soto Raja Rasa");
            nm.createNotificationChannel(ch);
        }
        Intent intent = new Intent(c, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(c, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, channel) : new Notification.Builder(c);
        b.setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(judul).setContentText(isi)
                .setStyle(new Notification.BigTextStyle().bigText(isi))
                .setContentIntent(pi).setAutoCancel(true)
                .setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE);
        nm.notify(id, b.build());
        try {
            Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) {
                if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(250, VibrationEffect.DEFAULT_AMPLITUDE));
                else v.vibrate(250);
            }
        } catch (Exception ignored) {}
      } catch (Throwable ignored) {}
    }

    private Notification notifikasiAktif() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        String channel = "layanan-aktif";
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(channel, "Layanan aktif",
                    NotificationManager.IMPORTANCE_LOW));
        }
        Intent intent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 1, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, channel) : new Notification.Builder(this);
        return b.setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Soto Raja Rasa aktif")
                .setContentText("Memantau status pesananmu")
                .setContentIntent(pi).setOngoing(true).build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(1001, notifikasiAktif(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1001, notifikasiAktif(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(1001, notifikasiAktif());
            }
        } catch (Throwable e) {
            try { stopSelf(); } catch (Throwable ignored) {}
            return START_NOT_STICKY;
        }
        if (!jalan) {
            jalan = true;
            utas = new Thread(this::pantau);
            utas.start();
        }
        return START_STICKY;
    }

    private void pantau() {
        while (jalan) {
            try {
                SharedPreferences p = MainActivity.prefs(this);
                String server = p.getString("server", "");
                String id = p.getString("id", "");
                String token = MainActivity.tokenPesanan(this);
                String statusLama = p.getString("status", "");
                if (!BatasanUrl.serverDiizinkan(server) || id.isEmpty() || token.isEmpty()
                        || "batal".equals(statusLama) || "ditolak".equals(statusLama)
                        || ("selesai".equals(statusLama) && "lunas".equals(p.getString("bayarStatus", ""))
                            && p.getBoolean("strukKasir", false))) break;
                String url = server + "/pesan-api/status?id=" + URLEncoder.encode(id, "UTF-8");
                HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setRequestProperty("Authorization", "Bearer " + token);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                if (conn.getResponseCode() == 200) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = r.readLine()) != null) sb.append(line);
                    }
                    JSONObject order = new JSONObject(sb.toString()).optJSONObject("order");
                    String status = order != null ? order.optString("status", "") : "";
                    String bayarStatus = order != null ? order.optString("bayarStatus", "belum") : "belum";
                    boolean jadiLunas = !"lunas".equals(p.getString("bayarStatus", ""))
                            && "lunas".equals(bayarStatus);
                    boolean strukKasir = order != null && order.optBoolean("strukKasirTersedia", false);
                    if (strukKasir && !p.getBoolean("strukKasir", false)) {
                        p.edit().putBoolean("strukKasir", true).apply();
                        notifikasi(this, "Struk dari kasir diterima 🧾",
                                "Gambar struk buatan kasir sudah masuk. Buka tab Pesanan untuk melihatnya.", 2004);
                    }
                    if (jadiLunas && status.equals(statusLama)) {
                        p.edit().putString("bayarStatus", bayarStatus).apply();
                        String metode = order.optString("bayarMetode", "").toUpperCase();
                        notifikasi(this, "Pembayaran diterima 💰",
                                "Pesananmu LUNAS" + (metode.isEmpty() ? "" : " (" + metode + ")") + ". Terima kasih ya 🙏", 2003);
                        if ("selesai".equals(status) && strukKasir) break;
                    }
                    if (!status.isEmpty() && !status.equals(statusLama)) {
                        p.edit().putString("status", status).putString("bayarStatus", bayarStatus).apply();
                        String judul, isi;
                        switch (status) {
                            case "dibuat": judul = "Pesananmu sedang dibuat 👨‍🍳"; isi = "Soto Ayam Raja Rasa lagi menyiapkan pesananmu."; break;
                            case "siap": judul = "Pesananmu siap diambil ✅"; isi = "Silakan ambil di warung ya, ditunggu 🙏"; break;
                            case "batal":
                            case "ditolak": judul = "Pesanan dibatalkan ❌"; isi = "Pesananmu dibatalkan warung. Hubungi warung bila perlu."; break;
                            case "selesai": judul = "Terima kasih 🙏"; isi = "lunas".equals(bayarStatus)
                                    ? "Pesanan selesai dan LUNAS. Gambar struk dari kasir menyusul di tab Pesanan."
                                    : "Pesanan selesai, pembayaran BELUM BAYAR. Gambar struk dari kasir menyusul di tab Pesanan."; break;
                            default: judul = "Status pesanan: " + status; isi = "Buka aplikasi untuk melihatnya."; break;
                        }
                        notifikasi(this, judul, isi, 2002);
                        if ("batal".equals(status) || "ditolak".equals(status)) break;
                        if ("selesai".equals(status) && "lunas".equals(bayarStatus) && strukKasir) break;
                    }
                }
            } catch (Exception ignored) {}
            try { Thread.sleep(25000); } catch (InterruptedException e) { break; }
        }
        jalan = false;
        try { stopForeground(true); } catch (Throwable ignored) {}
        try { stopSelf(); } catch (Throwable ignored) {}
    }

    @Override
    public void onDestroy() {
        jalan = false;
        if (utas != null) utas.interrupt();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
