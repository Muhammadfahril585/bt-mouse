package com.fahril.btmouse;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;

/**
 * Membuat HP Android berlaku sebagai mouse Bluetooth (HID Device).
 *
 * PC tidak perlu install apa pun: Windows / macOS / Linux sudah punya
 * driver HID bawaan, jadi HP akan tampil sebagai "mouse" biasa.
 *
 * Syarat: Android 9 (API 28) ke atas dan HP mendukung peran HID Device.
 */
@SuppressLint("MissingPermission")
public class HidMouse {

    private static final String TAG = "HidMouse";
    private static final String PREFS = "btmouse";
    private static final String KEY_LAST = "last_host";

    /** Nama service HID. Nama perangkat yang tampil di PC tetap nama Bluetooth HP. */
    public static final String DEVICE_NAME = "Fahril Mouse";

    public interface Listener {
        void onStatus(String message);

        void onRegistered(boolean ok);

        void onConnected(BluetoothDevice device);

        void onDisconnected();
    }

    /**
     * HID Report Descriptor untuk mouse:
     * byte 0 = tombol (bit0 kiri, bit1 kanan, bit2 tengah, bit3 back, bit4 forward)
     * byte 1 = gerak X (-127..127)
     * byte 2 = gerak Y (-127..127)
     * byte 3 = gulir vertikal (-127..127)
     * byte 4 = gulir horizontal / pan (-127..127)
     */
    private static final int[] REPORT_MAP = {
            0x05, 0x01,        // Usage Page (Generic Desktop)
            0x09, 0x02,        // Usage (Mouse)
            0xA1, 0x01,        // Collection (Application)
            0x09, 0x01,        //   Usage (Pointer)
            0xA1, 0x00,        //   Collection (Physical)
            0x05, 0x09,        //     Usage Page (Button)
            0x19, 0x01,        //     Usage Minimum (1)
            0x29, 0x05,        //     Usage Maximum (5)
            0x15, 0x00,        //     Logical Minimum (0)
            0x25, 0x01,        //     Logical Maximum (1)
            0x95, 0x05,        //     Report Count (5)
            0x75, 0x01,        //     Report Size (1)
            0x81, 0x02,        //     Input (Data,Var,Abs)
            0x95, 0x01,        //     Report Count (1)
            0x75, 0x03,        //     Report Size (3)
            0x81, 0x03,        //     Input (Const,Var,Abs)
            0x05, 0x01,        //     Usage Page (Generic Desktop)
            0x09, 0x30,        //     Usage (X)
            0x09, 0x31,        //     Usage (Y)
            0x15, 0x81,        //     Logical Minimum (-127)
            0x25, 0x7F,        //     Logical Maximum (127)
            0x75, 0x08,        //     Report Size (8)
            0x95, 0x02,        //     Report Count (2)
            0x81, 0x06,        //     Input (Data,Var,Rel)
            0x09, 0x38,        //     Usage (Wheel)
            0x15, 0x81,        //     Logical Minimum (-127)
            0x25, 0x7F,        //     Logical Maximum (127)
            0x75, 0x08,        //     Report Size (8)
            0x95, 0x01,        //     Report Count (1)
            0x81, 0x06,        //     Input (Data,Var,Rel)
            0x05, 0x0C,        //     Usage Page (Consumer)
            0x0A, 0x38, 0x02,  //     Usage (AC Pan)
            0x15, 0x81,        //     Logical Minimum (-127)
            0x25, 0x7F,        //     Logical Maximum (127)
            0x75, 0x08,        //     Report Size (8)
            0x95, 0x01,        //     Report Count (1)
            0x81, 0x06,        //     Input (Data,Var,Rel)
            0xC0,              //   End Collection
            0xC0               // End Collection
    };

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Executor executor = main::post;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    private final byte[] report = new byte[5];
    private final byte[] reportMap = toBytes(REPORT_MAP);

    private BluetoothAdapter adapter;
    private BluetoothHidDevice hid;
    private BluetoothDevice host;
    private boolean registered;
    private boolean started;
    private int buttons;
    private String lastStatus;

    public HidMouse(Context context) {
        this.context = context.getApplicationContext();
    }

    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /** Kirim ulang status terakhir ke listener yang baru masuk. */
    public void replay(Listener listener) {
        if (listener == null) {
            return;
        }
        if (lastStatus != null) {
            listener.onStatus(lastStatus);
        }
        if (registered) {
            listener.onRegistered(true);
        }
        if (host != null) {
            listener.onConnected(host);
        }
    }

    // ---------------------------------------------------------------- hidup

    public boolean start() {
        if (started) {
            return true;
        }
        BluetoothManager bm = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = bm == null ? null : bm.getAdapter();
        if (adapter == null) {
            emit("HP ini tidak punya Bluetooth.");
            return false;
        }
        if (!adapter.isEnabled()) {
            emit("Bluetooth masih mati. Nyalakan dulu, lalu buka lagi aplikasinya.");
            return false;
        }
        started = true;
        adapter.getProfileProxy(context, proxyListener, BluetoothProfile.HID_DEVICE);
        return true;
    }

    public void stop() {
        try {
            if (hid != null) {
                hid.unregisterApp();
                if (host != null) {
                    hid.disconnect(host);
                }
                if (adapter != null) {
                    adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "stop(): " + e);
        }
        hid = null;
        host = null;
        registered = false;
        started = false;
    }

    private final BluetoothProfile.ServiceListener proxyListener = new BluetoothProfile.ServiceListener() {
        @Override
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            hid = (BluetoothHidDevice) proxy;
            register();
        }

        @Override
        public void onServiceDisconnected(int profile) {
            hid = null;
            host = null;
            registered = false;
            emit("Layanan HID terputus.");
            fireDisconnected();
        }
    };

    private void register() {
        if (hid == null) {
            return;
        }
        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                DEVICE_NAME,
                "Mouse nirkabel dari HP Android",
                "Fahril",
                BluetoothHidDevice.SUBCLASS1_MOUSE,
                reportMap);
        try {
            hid.registerApp(sdp, null, null, executor, callback);
        } catch (SecurityException e) {
            emit("Izin Bluetooth belum diberikan.");
        } catch (Exception e) {
            emit("Gagal mendaftar sebagai mouse: " + e.getMessage());
        }
    }

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        @Override
        public void onAppStatusChanged(BluetoothDevice pluggedDevice, boolean isRegistered) {
            registered = isRegistered;
            Log.d(TAG, "onAppStatusChanged registered=" + isRegistered + " plugged=" + pluggedDevice);
            for (Listener listener : listeners) {
                listener.onRegistered(isRegistered);
            }
            if (isRegistered) {
                if (pluggedDevice != null) {
                    hid.connect(pluggedDevice);
                } else {
                    connectLastSilently();
                }
            } else {
                host = null;
            }
        }

        @Override
        public void onConnectionStateChanged(BluetoothDevice device, int state) {
            Log.d(TAG, "onConnectionStateChanged " + state + " " + device);
            if (state == BluetoothProfile.STATE_CONNECTED) {
                host = device;
                saveLast(device);
                for (Listener listener : listeners) {
                    listener.onConnected(device);
                }
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                if (host != null && host.equals(device)) {
                    host = null;
                }
                fireDisconnected();
            }
        }

        @Override
        public void onGetReport(BluetoothDevice device, byte type, byte id, int bufferSize) {
            // PC kadang minta laporan awal. Balas dengan laporan kosong.
            if (hid == null) {
                return;
            }
            if (type == BluetoothHidDevice.REPORT_TYPE_OUTPUT) {
                hid.reportError(device, BluetoothHidDevice.ERROR_RSP_UNSUPPORTED_REQ);
            } else {
                int size = Math.max(0, Math.min(bufferSize, 64));
                hid.replyReport(device, type, id, new byte[size]);
            }
        }

        @Override
        public void onSetReport(BluetoothDevice device, byte type, byte id, byte[] data) {
            // Tidak dipakai untuk mouse; abaikan dengan tenang.
            Log.d(TAG, "onSetReport type=" + type + " id=" + id);
        }

        @Override
        public void onSetProtocol(BluetoothDevice device, byte protocol) {
            // Kita hanya mendukung report protocol (5 byte). Kalau host minta
            // boot protocol, tolak supaya host tetap di report protocol.
            if (protocol == BluetoothHidDevice.PROTOCOL_BOOT_MODE && hid != null) {
                hid.reportError(device, BluetoothHidDevice.ERROR_RSP_UNSUPPORTED_REQ);
            }
        }

        @Override
        public void onInterruptData(BluetoothDevice device, byte reportId, byte[] data) {
            // Data dari PC ke mouse (misalnya LED) - tidak dipakai.
        }

        @Override
        public void onVirtualCableUnplug(BluetoothDevice device) {
            host = null;
            fireDisconnected();
        }
    };

    // ------------------------------------------------------------ koneksi

    public boolean connect(BluetoothDevice device) {
        if (hid == null || !registered) {
            emit("Profil mouse belum siap. Tunggu sebentar lalu coba lagi.");
            return false;
        }
        try {
            return hid.connect(device);
        } catch (SecurityException e) {
            emit("Izin Bluetooth belum diberikan.");
            return false;
        } catch (Exception e) {
            emit("Gagal menyambung: " + e.getMessage());
            return false;
        }
    }

    /** Coba sambung lagi ke PC terakhir tanpa mengganggu UI. */
    public void connectLastSilently() {
        String mac = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_LAST, null);
        if (mac == null || adapter == null) {
            return;
        }
        try {
            BluetoothDevice device = adapter.getRemoteDevice(mac);
            if (hid != null && registered && !isConnected()) {
                hid.connect(device);
            }
        } catch (Exception ignored) {
        }
    }

    public boolean isConnected() {
        return hid != null && host != null;
    }

    public void disconnect() {
        if (hid != null && host != null) {
            try {
                hid.disconnect(host);
            } catch (Exception ignored) {
            }
        }
    }

    public String hostName() {
        if (host == null) {
            return null;
        }
        try {
            String name = host.getName();
            return name == null ? host.getAddress() : name;
        } catch (SecurityException e) {
            return host.getAddress();
        }
    }

    public boolean isRegistered() {
        return registered;
    }

    // ------------------------------------------------------ nama Bluetooth

    /** Nama Bluetooth HP saat ini (yang dilihat PC saat mencari perangkat). */
    public String adapterName() {
        try {
            return adapter == null ? null : adapter.getName();
        } catch (SecurityException e) {
            return null;
        }
    }

    /**
     * Mengubah nama Bluetooth HP. Ini nama perangkat yang tampil di PC,
     * bukan nama service HID.
     */
    public boolean renameAdapter(String name) {
        try {
            return adapter != null && adapter.setName(name);
        } catch (SecurityException e) {
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    public BluetoothAdapter adapter() {
        return adapter;
    }

    // -------------------------------------------------------------- input

    /**
     * Kirim satu laporan ke PC.
     *
     * @param buttonMask bit0 kiri, bit1 kanan, bit2 tengah, bit3 back, bit4 forward
     * @param dx         gerak horizontal, -127..127
     * @param dy         gerak vertikal, -127..127
     * @param wheel      gulir vertikal, -127..127 (positif = ke atas)
     * @param pan        gulir horizontal, -127..127 (positif = ke kanan)
     */
    public boolean send(int buttonMask, int dx, int dy, int wheel, int pan) {
        if (hid == null || host == null) {
            return false;
        }
        buttons = buttonMask & 0x1F;
        report[0] = (byte) buttons;
        report[1] = (byte) clamp(dx);
        report[2] = (byte) clamp(dy);
        report[3] = (byte) clamp(wheel);
        report[4] = (byte) clamp(pan);
        try {
            return hid.sendReport(host, 0, report);
        } catch (SecurityException e) {
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /** Lepas semua tombol (dipakai saat aplikasi ditutup). */
    public void releaseAll() {
        if (buttons != 0) {
            send(0, 0, 0, 0, 0);
        }
    }

    // ------------------------------------------------------------- bantu

    private void fireDisconnected() {
        for (Listener listener : listeners) {
            listener.onDisconnected();
        }
    }

    private void saveLast(BluetoothDevice device) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST, device.getAddress())
                .apply();
    }

    private void emit(String message) {
        lastStatus = message;
        for (Listener listener : listeners) {
            listener.onStatus(message);
        }
    }

    private static int clamp(int value) {
        return Math.max(-127, Math.min(127, value));
    }

    private static byte[] toBytes(int[] values) {
        byte[] out = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = (byte) values[i];
        }
        return out;
    }
}
