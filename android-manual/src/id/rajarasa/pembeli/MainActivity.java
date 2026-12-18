package id.rajarasa.pembeli;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.view.Gravity;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import android.media.MediaScannerConnection;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {
    private WebView webView;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("pesanan-aktif", Context.MODE_PRIVATE);
    }

    // Token pesanan disimpan terenkripsi (AES-GCM Keystore, kunci
    // "tokenEnc"); plaintext lama "token" dimigrasikan lalu dihapus.
    static String tokenPesanan(Context c) {
        return PenyimpananAman.baca(prefs(c), "tokenEnc", "token");
    }

    static void migrasiToken(Context c) {
        tokenPesanan(c);
    }

    // Launch tidak boleh crash: semua langkah dibungkus, izin & service
    // ditunda sampai UI tampil, dan hanya jalan kalau memang perlu.
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            tampilkanWebView();
        } catch (Throwable t) {
            tampilkanFallback();
            return;
        }
        // Minta izin notifikasi SETELAH UI tampil (bukan sebelum setContentView,
        // yang di sebagian ROM/XOS bisa mengganggu launch profil utama).
        webView.post(() -> {
            try {
                if (Build.VERSION.SDK_INT >= 33
                        && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                                != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
                }
            } catch (Throwable ignored) {}
            // Migrasi token plaintext lama -> terenkripsi (plaintext dihapus).
            try { migrasiToken(this); } catch (Throwable ignored) {}
            // Service pemantau hanya kalau ada pesanan aktif.
            try {
                if (!prefs(this).getString("id", "").isEmpty()
                        && (!"selesai".equals(prefs(this).getString("status", ""))
                            || !prefs(this).getBoolean("strukKasir", false))) {
                    LayananStatus.mulai(this);
                }
            } catch (Throwable ignored) {}
        });
    }

    private void tampilkanWebView() {
        webView = new WebView(this);
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        // Akses file dimatikan; file:///android_asset tetap termuat
        // (pengecualian assets/resources di WebSettings). Perlu uji HP.
        s.setAllowFileAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        webView.setWebViewClient(new WebViewClient() {
            // Renderer WebView mati (memori/ROM) tidak boleh membunuh app:
            // buat ulang WebView-nya.
            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                try {
                    if (view != null) view.destroy();
                    tampilkanWebView();
                } catch (Throwable t) {
                    tampilkanFallback();
                }
                return true;
            }
        });
        webView.addJavascriptInterface(new Bridge(), "AndroidNative");
        setContentView(webView);
        webView.loadUrl("file:///android_asset/www/index.html");
    }

    private void tampilkanFallback() {
        try {
            LinearLayout layout = new LinearLayout(this);
            layout.setOrientation(LinearLayout.VERTICAL);
            layout.setGravity(Gravity.CENTER);
            int pad = (int) (24 * getResources().getDisplayMetrics().density);
            layout.setPadding(pad, pad, pad, pad);
            TextView teks = new TextView(this);
            teks.setText("Soto Raja Rasa belum bisa dibuka.\nKetuk Coba Lagi ya.");
            teks.setTextSize(17);
            teks.setGravity(Gravity.CENTER);
            Button tombol = new Button(this);
            tombol.setText("Coba Lagi");
            tombol.setOnClickListener(v -> {
                try { tampilkanWebView(); } catch (Throwable t) { tampilkanFallback(); }
            });
            layout.addView(teks);
            layout.addView(tombol);
            setContentView(layout);
        } catch (Throwable ignored) {}
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    public class Bridge {
        /**
         * Bridge HTTP untuk www: http(id, url, method, headersJson, body),
         * hasil ke window.__httpDone(id, status, headersJson, body)
         * (headers respons nama huruf kecil; status 0 + body {"error":...}
         * bila gagal/ditolak; respons image/* dikirim sebagai base64).
         * headersJson objek JSON nama->nilai (mis. Authorization), boleh
         * kosong/null. URL hanya boleh ke origin allowlist (BatasanUrl).
         */
        @JavascriptInterface
        public void http(String id, String url, String method, String headersJson, String body) {
            new Thread(() -> {
                int status = 0;
                String respBody = "";
                JSONObject respHeaders = new JSONObject();
                HttpURLConnection conn = null;
                try {
                    if (!BatasanUrl.httpDiizinkan(url)) {
                        throw new IllegalArgumentException(BatasanUrl.pesanTolakHttp());
                    }
                    String metode = method == null ? "GET" : method.trim().toUpperCase(java.util.Locale.US);
                    if (!metode.equals("GET") && !metode.equals("POST")
                            && !metode.equals("PUT") && !metode.equals("PATCH")
                            && !metode.equals("DELETE")) {
                        throw new IllegalArgumentException("metode HTTP ditolak: " + metode);
                    }
                    conn = (HttpURLConnection) new URL(url.trim()).openConnection();
                    conn.setRequestMethod(metode);
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(30000);
                    conn.setInstanceFollowRedirects(false);
                    terapkanHeaders(conn, headersJson);
                    if (body != null && !body.isEmpty() && !"GET".equals(metode)) {
                        conn.setDoOutput(true);
                        try (OutputStream out = conn.getOutputStream()) {
                            out.write(body.getBytes(StandardCharsets.UTF_8));
                        }
                    }
                    status = conn.getResponseCode();
                    for (Map.Entry<String, List<String>> e : conn.getHeaderFields().entrySet()) {
                        if (e.getKey() != null && !e.getValue().isEmpty()) {
                            respHeaders.put(e.getKey().toLowerCase(java.util.Locale.US),
                                    String.join(", ", e.getValue()));
                        }
                    }
                    InputStream in = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
                    if (in != null) {
                        // Gambar struk kasir (PNG) dikirim ke JS sebagai base64
                        // agar tidak rusak dibaca sebagai teks UTF-8.
                        String tipe = conn.getContentType() == null ? "" : conn.getContentType();
                        if (status < 400 && tipe.startsWith("image/")) {
                            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                            byte[] buf = new byte[8192]; int n;
                            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                            respBody = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
                        } else {
                            StringBuilder sb = new StringBuilder();
                            try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                                String line;
                                while ((line = r.readLine()) != null) sb.append(line);
                            }
                            respBody = sb.toString();
                        }
                    }
                } catch (Exception e) {
                    status = 0;
                    respBody = bodyError(e);
                } finally {
                    if (conn != null) conn.disconnect();
                }
                final int fStatus = status;
                final String fBody = respBody;
                final String fHeaders = respHeaders.toString();
                runOnUiThread(() -> { if (webView == null) return; try { webView.evaluateJavascript(
                        "window.__httpDone(" + JSONObject.quote(id) + "," + fStatus + ","
                                + JSONObject.quote(fHeaders) + "," + JSONObject.quote(fBody) + ")", null); } catch (Throwable ignored) {} });
            }).start();
        }

        /** Terapkan headers JSON dari www (termasuk Authorization). */
        private void terapkanHeaders(HttpURLConnection conn, String headersJson) throws Exception {
            if (headersJson == null || headersJson.trim().isEmpty()
                    || "null".equals(headersJson.trim())) return;
            JSONObject headers;
            try {
                headers = new JSONObject(headersJson);
            } catch (Exception e) {
                throw new IllegalArgumentException("headers JSON tidak valid");
            }
            Iterator<String> keys = headers.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                if (k == null || k.trim().isEmpty() || headers.isNull(k)) continue;
                String nama = k.trim();
                String nilai = headers.optString(k, "");
                if (nama.indexOf('\r') >= 0 || nama.indexOf('\n') >= 0
                        || nama.indexOf(':') >= 0
                        || nilai.indexOf('\r') >= 0 || nilai.indexOf('\n') >= 0) {
                    throw new IllegalArgumentException("header ditolak: " + nama);
                }
                String kecil = nama.toLowerCase(java.util.Locale.US);
                if (kecil.equals("host") || kecil.equals("content-length")
                        || kecil.equals("connection")) continue;
                conn.setRequestProperty(nama, nilai);
            }
        }

        private String bodyError(Exception e) {
            try {
                String pesan = e.getMessage();
                if (pesan == null || pesan.isEmpty()) pesan = e.getClass().getSimpleName();
                return new JSONObject().put("error", pesan).toString();
            } catch (Exception ignored) {
                return "{\"error\":\"gagal\"}" ;
            }
        }

        @JavascriptInterface
        public void simpanPesananAktif(String server, String id, String token, String status) {
            try {
                // Server hanya origin allowlist; token hanya terenkripsi.
                String srv = server == null ? "" : server.trim();
                while (srv.endsWith("/")) srv = srv.substring(0, srv.length() - 1);
                if (!BatasanUrl.serverDiizinkan(srv)) return;
                SharedPreferences.Editor e = prefs(MainActivity.this).edit()
                        .putString("server", srv).putString("id", id)
                        .putString("status", status)
                        .putBoolean("strukKasir", false);
                PenyimpananAman.tulisKeEditor(e, "tokenEnc", "token", token);
                e.apply();
                if (!"selesai".equals(status)) LayananStatus.mulai(MainActivity.this);
            } catch (Throwable ignored) {}
        }


        private byte[] decodePng(String base64) {
            if (base64 == null || base64.isEmpty()) throw new IllegalArgumentException("data PNG kosong");
            byte[] data = Base64.decode(base64, Base64.DEFAULT);
            if (data.length < 8 || (data[0] & 0xFF) != 0x89 || data[1] != 'P'
                    || data[2] != 'N' || data[3] != 'G') {
                throw new IllegalArgumentException("data bukan PNG valid");
            }
            return data;
        }

        private String namaUnikStruk(String nama) {
            String bersih = String.valueOf(nama).replaceAll("[^A-Za-z0-9._-]", "-");
            if (!bersih.toLowerCase().endsWith(".png")) bersih += ".png";
            String dasar = bersih.substring(0, bersih.length() - 4);
            java.text.SimpleDateFormat fmt =
                    new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US);
            return dasar + "-" + fmt.format(new java.util.Date()) + ".png";
        }

        @JavascriptInterface
        public String simpanPng(String base64, String nama) {
            final byte[] data;
            try { data = decodePng(base64); }
            catch (Throwable e) { return "error|PNG tidak valid: " + e.getMessage(); }
            String namaFile = namaUnikStruk(nama);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Uri uri = null;
                try {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Images.Media.DISPLAY_NAME, namaFile);
                    values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                    values.put(MediaStore.Images.Media.RELATIVE_PATH,
                            Environment.DIRECTORY_PICTURES + "/SotoRajaRasa");
                    values.put(MediaStore.Images.Media.IS_PENDING, 1);
                    uri = getContentResolver().insert(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                    if (uri == null) throw new IllegalStateException("MediaStore menolak");
                    try (OutputStream out = getContentResolver().openOutputStream(uri, "w")) {
                        if (out == null) throw new IllegalStateException("tidak bisa menulis file");
                        out.write(data); out.flush();
                    }
                    ContentValues selesai = new ContentValues();
                    selesai.put(MediaStore.Images.Media.IS_PENDING, 0);
                    if (getContentResolver().update(uri, selesai, null, null) < 1) {
                        throw new IllegalStateException("gagal menerbitkan file ke galeri");
                    }
                    return "ok|galeri Pictures/SotoRajaRasa/" + namaFile;
                } catch (Throwable e) {
                    if (uri != null) {
                        try { getContentResolver().delete(uri, null, null); } catch (Throwable ignored) {}
                    }
                }
            }
            try {
                File induk = getExternalFilesDir(Environment.DIRECTORY_PICTURES);
                if (induk == null) induk = new File(getFilesDir(), Environment.DIRECTORY_PICTURES);
                File dir = new File(induk, "SotoRajaRasa");
                if (!dir.exists() && !dir.mkdirs()) throw new IllegalStateException("folder simpan tidak bisa dibuat");
                File file = new File(dir, namaFile);
                int nomor = 2;
                while (file.exists()) file = new File(dir, namaFile.replace(".png", "-" + nomor++ + ".png"));
                try (FileOutputStream out = new FileOutputStream(file)) { out.write(data); out.flush(); }
                MediaScannerConnection.scanFile(MainActivity.this,
                        new String[]{file.getAbsolutePath()}, new String[]{"image/png"}, null);
                return "ok|folder aplikasi Pictures/SotoRajaRasa/" + file.getName();
            } catch (Throwable e) {
                return "error|simpan struk gagal: " + e.getMessage();
            }
        }

        @JavascriptInterface
        public String bagikanPng(String base64, String nama) {
            try {
                File dir = new File(getCacheDir(), "struk");
                if (!dir.exists() && !dir.mkdirs()) return "error|folder sementara tidak bisa dibuat";
                File file = new File(dir, namaUnikStruk(nama));
                try (FileOutputStream out = new FileOutputStream(file)) {
                    out.write(decodePng(base64)); out.flush();
                }
                Uri uri = Uri.parse("content://id.rajarasa.pembeli.fileprovider/struk/" + file.getName());
                CountDownLatch selesai = new CountDownLatch(1);
                AtomicReference<Throwable> gagal = new AtomicReference<>();
                runOnUiThread(() -> {
                    try {
                        Intent intent = new Intent(Intent.ACTION_SEND);
                        intent.setType("image/png");
                        intent.putExtra(Intent.EXTRA_STREAM, uri);
                        intent.putExtra(Intent.EXTRA_SUBJECT, "Struk Soto Ayam Raja Rasa Lamongan");
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(Intent.createChooser(intent, "Bagikan struk"));
                    } catch (Throwable e) { gagal.set(e); }
                    finally { selesai.countDown(); }
                });
                if (!selesai.await(15, TimeUnit.SECONDS)) return "error|Android tidak merespons";
                if (gagal.get() != null) return "error|bagikan gagal: " + gagal.get().getMessage();
                return "ok";
            } catch (Throwable e) {
                return "error|bagikan gagal: " + e.getMessage();
            }
        }

        @JavascriptInterface
        public void openUrl(String url) {
            // Hanya https WhatsApp/Google Maps (lihat BatasanUrl).
            if (!BatasanUrl.openUrlDiizinkan(url)) return;
            runOnUiThread(() -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url.trim()))); } catch (Exception ignored) {}
            });
        }

        @JavascriptInterface
        public void notify(String title, String body) {
            try { LayananStatus.notifikasi(MainActivity.this, title, body, 2002); }
            catch (Throwable ignored) {}
        }
    }
}
