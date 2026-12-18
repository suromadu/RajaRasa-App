package id.rajarasa.pembeli;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Enkripsi nilai sensitif (password/cookie/token) sebelum disimpan di
 * SharedPreferences: AES-256-GCM dengan kunci di Android Keystore
 * (kunci tidak pernah keluar dari Keystore, tidak ikut backup aplikasi).
 *
 * Format tersimpan: "v1:<base64 IV>:<base64 ciphertext+tag>".
 * IV acak dibuat Cipher untuk tiap enkripsi (randomized encryption wajib).
 *
 * Migrasi plaintext lama: {@link #baca} dan {@link #tulis} memindahkan nilai
 * plaintext lama ke kunci terenkripsi lalu menghapus plaintext-nya, dalam
 * satu commit yang sama. Plaintext hanya dihapus setelah enkripsi berhasil;
 * bila Keystore gagal, plaintext lama dibiarkan agar layanan tidak mati dan
 * migrasi dicoba lagi pada akses berikutnya.
 */
final class PenyimpananAman {
    private static final String TAG = "PenyimpananAman";
    private static final String ALIAS_KUNCI = "rajarasa_pembeli_kunci_penyimpanan_v1";
    private static final String AWALAN = "v1:";
    private static final int TAG_BIT = 128;

    private PenyimpananAman() {}

    private static SecretKey kunci() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS_KUNCI)) {
            KeyStore.Entry entri = ks.getEntry(ALIAS_KUNCI, null);
            if (entri instanceof KeyStore.SecretKeyEntry) {
                return ((KeyStore.SecretKeyEntry) entri).getSecretKey();
            }
        }
        KeyGenerator gen = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS_KUNCI,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build());
        return gen.generateKey();
    }

    /** Enkripsi; string kosong/null dikembalikan sebagai "" (tidak disimpan). */
    static String enkripsi(String plaintext) throws Exception {
        if (plaintext == null || plaintext.isEmpty()) return "";
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, kunci());
        byte[] iv = cipher.getIV();
        byte[] hasil = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
        return AWALAN
                + Base64.encodeToString(iv, Base64.NO_WRAP) + ":"
                + Base64.encodeToString(hasil, Base64.NO_WRAP);
    }

    /** Dekripsi; nilai kosong/rusak/kunci hilang menghasilkan "" (minta login ulang). */
    static String dekripsi(String tersimpan) {
        if (tersimpan == null || tersimpan.isEmpty()) return "";
        try {
            String[] bagian = tersimpan.split(":", 3);
            if (bagian.length != 3 || !"v1".equals(bagian[0])) return "";
            byte[] iv = Base64.decode(bagian[1], Base64.NO_WRAP);
            byte[] data = Base64.decode(bagian[2], Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, kunci(), new GCMParameterSpec(TAG_BIT, iv));
            return new String(cipher.doFinal(data), StandardCharsets.UTF_8);
        } catch (Exception e) {
            // Jangan log nilai/kunci; cukup sebabnya. Pemanggil memperlakukan
            // "" sebagai belum login / token tidak ada.
            Log.w(TAG, "dekripsi gagal: " + e.getClass().getSimpleName());
            return "";
        }
    }

    /**
     * Baca nilai terenkripsi di {@code kunciEnc}; bila belum ada tetapi
     * plaintext lama di {@code kunciPlain} ada, migrasikan (enkripsi +
     * hapus plaintext, satu commit) lalu kembalikan nilainya.
     * Bila keduanya ada, plaintext (penulisan versi lama) dianggap
     * paling baru dan menimpa nilai terenkripsi.
     */
    static String baca(SharedPreferences p, String kunciEnc, String kunciPlain) {
        String enc = p.getString(kunciEnc, "");
        boolean adaPlain = p.contains(kunciPlain);
        String plain = adaPlain ? p.getString(kunciPlain, "") : "";
        if (plain == null || plain.isEmpty()) {
            if (adaPlain) p.edit().remove(kunciPlain).commit();
            return dekripsi(enc);
        }
        // Plaintext ada = penulisan versi lama (termasuk downgrade lalu
        // upgrade lagi), jadi plaintext yang paling baru: migrasikan
        // menimpa nilai terenkripsi lama di bawah.
        try {
            String hasilEnc = enkripsi(plain);
            p.edit().putString(kunciEnc, hasilEnc).remove(kunciPlain).commit();
        } catch (Exception e) {
            // Enkripsi gagal: plaintext dibiarkan (layanan tetap jalan),
            // migrasi dicoba lagi pada baca/tulis berikutnya.
            Log.w(TAG, "migrasi enkripsi gagal, dicoba lagi nanti: "
                    + e.getClass().getSimpleName());
        }
        return plain;
    }

    /**
     * Tulis nilai terenkripsi ke editor {@code e} (belum di-commit pemanggil)
     * dan jadwalkan penghapusan plaintext lama. Nilai kosong menghapus
     * keduanya. Melempar Exception bila enkripsi gagal supaya pemanggil
     * TIDAK jatuh menyimpan plaintext baru.
     */
    static void tulisKeEditor(SharedPreferences.Editor e, String kunciEnc,
                              String kunciPlain, String nilai) throws Exception {
        e.remove(kunciPlain);
        if (nilai == null || nilai.isEmpty()) {
            e.remove(kunciEnc);
        } else {
            e.putString(kunciEnc, enkripsi(nilai));
        }
    }
}
