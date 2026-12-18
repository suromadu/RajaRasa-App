package id.rajarasa.pembeli;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        // LayananStatus.mulai sudah memeriksa pesanan aktif + izin notifikasi
        // dan menelan semua kegagalan; receiver tidak boleh crash.
        try { LayananStatus.mulai(context); } catch (Throwable ignored) {}
    }
}
