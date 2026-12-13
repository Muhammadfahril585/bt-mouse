package com.fahril.btmouse;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothDevice;
import android.content.Intent;
import android.os.IBinder;

/**
 * Service foreground yang menjaga aplikasi tetap "di depan" dari sudut pandang
 * Android. Tanpa ini, pendaftaran HID otomatis dibatalkan ketika aplikasi
 * ditinggal (misalnya saat memasangkan mouse dari pengaturan Bluetooth PC).
 */
public class MouseService extends Service implements HidMouse.Listener {

    private static final String CHANNEL = "mouse";
    private static final int NOTIF_ID = 42;

    private HidMouse hid;

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        startForeground(NOTIF_ID, buildNotification("Menyiapkan mouse…"));

        hid = Hid.get(this);
        hid.addListener(this);
        hid.start();
        hid.replay(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (hid != null) {
            hid.removeListener(this);
            hid.releaseAll();
            hid.stop();
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ------------------------------------------------------------ notifikasi

    @Override
    public void onStatus(String message) {
        update(message);
    }

    @Override
    public void onRegistered(boolean ok) {
        update(ok ? "Siap dipasangkan dari PC" : "Gagal mendaftar sebagai mouse");
    }

    @Override
    public void onConnected(BluetoothDevice device) {
        update("Tersambung: " + name(device));
    }

    @Override
    public void onDisconnected() {
        update("Terputus — buka aplikasi untuk menyambung lagi");
    }

    private String name(BluetoothDevice device) {
        try {
            String name = device.getName();
            return name == null ? device.getAddress() : name;
        } catch (SecurityException e) {
            return device.getAddress();
        }
    }

    private void update(String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.notify(NOTIF_ID, buildNotification(text));
        }
    }

    private void createChannel() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL, "Mouse Bluetooth", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Menjaga HP tetap terdaftar sebagai mouse untuk PC");
        channel.setShowBadge(false);
        nm.createNotificationChannel(channel);
    }

    private Notification buildNotification(String text) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setContentTitle("Mouse BT")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setOngoing(true)
                .setContentIntent(pending)
                .build();
    }
}
