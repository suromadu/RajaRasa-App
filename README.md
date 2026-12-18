# Soto Raja Rasa — APK Pembeli

APK Android khusus pembeli Soto Ayam Raja Rasa Lamongan: menu live per
kategori, keranjang, pesan langsung (nama + jam ambil + catatan), status
pesanan baru/dibuat/siap/selesai/batal dengan notifikasi, badge
LUNAS/BELUM BAYAR, gambar struk PNG dari APK kasir, QRIS, alamat/maps,
tombol WhatsApp warung dan saluran WhatsApp.

- Package: `id.rajarasa.pembeli`
- Versi saat ini: **1.7** (versionCode 8), min Android 6.0, target API 35
- Menu live: `https://rajarasa-nota.vercel.app/api/menu`
- Pesanan/status/struk: `https://whatsapp-bot-xqzh.go.altare.global/pesan-api/*`
  Harga dihitung server dari menu live; APK hanya mengirim id menu + qty.
  Token pesanan dikirim lewat header `Authorization: Bearer`.

## Update otomatis dari GitHub Releases

Saat aplikasi dibuka, APK mengecek update maksimal 1x per 6 jam. Ada juga
tombol **Cek Update** di tab Info.

APK membaca:

```text
https://api.github.com/repos/<OWNER>/<REPO>/releases/latest
```

Tag release dibandingkan dengan versi aplikasi. Bila tag lebih baru
(contoh aplikasi 1.7, release `v1.8`), muncul popup **Update tersedia**
berisi catatan rilis, tombol **Download Update** yang membuka asset
`.apk` pada release tersebut, dan tombol **Nanti**.

### Menghubungkan repo

Di `www/index.html`, ganti satu baris konfigurasi ini:

```js
let GITHUB_REPO = 'suromadu/RajaRasa-App';
```

Repo rilis resmi: https://github.com/suromadu/RajaRasa-App (publik).

## Cara membuat rilis baru

1. Naikkan versi di tiga tempat agar sama:
   - `APP_VERSION` di `www/index.html`
   - `--version-name` dan `--version-code` di `build-apk.sh`
     (`versionCode` harus selalu naik, tidak boleh sama/turun)
   - versi pada README ini
2. Pastikan `GITHUB_REPO` di `www/index.html` sudah owner/repo yang benar.
3. Build APK resmi di mesin Muse (lihat bagian Signing di bawah).
4. Di GitHub repo: **Releases → Draft a new release**.
5. Buat tag sesuai versi, contoh `v1.8`.
6. Tulis catatan rilis yang akan tampil di popup update.
7. Upload file APK hasil build sebagai asset release. Nama file harus
   berakhiran `.apk`, contoh `apk-pembeli-raja-rasa-v1.8.apk`.
8. Publish release. APK versi lama akan melihat popup update saat dibuka
   (maksimal 1x per 6 jam) atau saat tombol Cek Update ditekan.

Jangan membuat release dengan tag lebih baru tanpa asset `.apk`; popup
tetap muncul tetapi tombol Download hanya membuka halaman release.

## Signing — penting

Signing keystore **tidak ada di repo ini** dan tidak boleh diupload ke
GitHub. Key lama tetap disimpan di mesin Muse agar APK update bisa
menimpa instalasi versi sebelumnya. APK yang ditandatangani key berbeda
tidak bisa dipasang sebagai update di atas aplikasi lama.

`build-apk.sh` tidak membuat key baru dan tidak menyimpan password.
Build resmi di mesin Muse memakai key lama dari path lokal yang
di-gitignore, dengan password diberikan lewat environment:

```bash
KEYSTORE_PASSWORD='...' ./build-apk.sh
```

Path key dan output bisa diganti lewat `KEYSTORE_PATH` dan `APK_OUT`.
Toolchain lokal yang dipakai: `~/workspace/tools/android-toolchain`
(aapt2, javac, d8, zipalign, apksigner; tanpa Gradle).

## Struktur proyek

```text
www/index.html          UI + logika aplikasi (satu file)
android-manual/         AndroidManifest, Java native WebView/bridge/service, res
assets/                 logo dan QRIS sumber
test/ui-test.js         UI test jsdom (termasuk popup update GitHub)
build-apk.sh            build + signing APK
```

## Test

```bash
npm install   # hanya untuk jsdom test, bila belum ada
node test/ui-test.js
```
