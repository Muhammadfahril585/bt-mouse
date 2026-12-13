package com.fahril.btmouse;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class MainActivity extends Activity
        implements HidMouse.Listener, MousePadView.Listener {

    private static final int REQ_PERM = 1;
    private static final String PREFS = "btmouse";
    private static final String KEY_RENAME = "rename_adapter";
    private static final String KEY_ORIG = "orig_adapter_name";

    private static final String[] PERMISSIONS = buildPermissions();

    private HidMouse hid;
    private TextView status;
    private TextView speedLabel;
    private CheckBox renameBox;
    private MousePadView pad;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private int held;
    private int accX;
    private int accY;
    private int accWheel;
    private int accPan;
    private boolean flushPosted;
    private boolean offeredDiscoverable;
    private boolean ignoreRename;

    private static String[] buildPermissions() {
        List<String> list = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            list.add(Manifest.permission.BLUETOOTH_CONNECT);
            list.add(Manifest.permission.BLUETOOTH_SCAN);
            list.add(Manifest.permission.BLUETOOTH_ADVERTISE);
        }
        if (Build.VERSION.SDK_INT >= 33) {
            list.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        return list.toArray(new String[0]);
    }

    // ------------------------------------------------------------- siklus

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        hid = Hid.get(this);
        setContentView(buildUi());
        if (hasBluetoothPerms()) {
            startMouseService();
        } else {
            requestPermissions(PERMISSIONS, REQ_PERM);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        hid.addListener(this);
        hid.replay(this);
    }

    @Override
    protected void onStop() {
        hid.removeListener(this);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        // Service tetap hidup supaya mouse tidak putus saat app ditinggal.
        hid.releaseAll();
        super.onDestroy();
    }

    private void startMouseService() {
        Intent intent = new Intent(this, MouseService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }
        } catch (Exception e) {
            status.setText("Gagal menjalankan service: " + e.getMessage());
        }
    }

    private SharedPreferences getPrefs() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------ tampilan

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0E1116);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(18), dp(16), dp(18), dp(4));

        TextView title = new TextView(this);
        title.setText("Mouse Bluetooth");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title);

        status = new TextView(this);
        status.setText("Menyiapkan Bluetooth…");
        status.setTextColor(0xFF8FA3B8);
        status.setTextSize(12.5f);
        status.setLineSpacing(dp(2), 1f);
        status.setPadding(0, dp(4), 0, dp(10));
        header.addView(status);

        Button connectBtn = new Button(this);
        connectBtn.setText("Hubungkan ke PC");
        connectBtn.setAllCaps(false);
        connectBtn.setOnClickListener(v -> showDevices());
        header.addView(connectBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        renameBox = new CheckBox(this);
        renameBox.setText("Tampilkan di PC sebagai \"Fahril Mouse\"");
        renameBox.setTextColor(0xFF9FB0C4);
        renameBox.setTextSize(12.5f);
        renameBox.setChecked(getPrefs().getBoolean(KEY_RENAME, false));
        renameBox.setOnCheckedChangeListener((v, checked) -> applyRename(checked));
        LinearLayout.LayoutParams renameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        renameLp.topMargin = dp(4);
        header.addView(renameBox, renameLp);

        root.addView(header);

        pad = new MousePadView(this);
        pad.setListener(this);
        pad.setSpeed(1.5f);
        root.addView(pad, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(dp(12), dp(4), dp(12), dp(4));
        footer.addView(makeMouseButton("Kiri", MousePadView.LEFT));
        footer.addView(makeMouseButton("Tengah", MousePadView.MIDDLE));
        footer.addView(makeMouseButton("Kanan", MousePadView.RIGHT));
        root.addView(footer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout speedRow = new LinearLayout(this);
        speedRow.setOrientation(LinearLayout.VERTICAL);
        speedRow.setPadding(dp(18), dp(2), dp(18), dp(16));

        speedLabel = new TextView(this);
        speedLabel.setText("Sensitivitas 1,5×");
        speedLabel.setTextColor(0xFF8FA3B8);
        speedLabel.setTextSize(12);
        speedRow.addView(speedLabel);

        SeekBar bar = new SeekBar(this);
        bar.setMax(300);
        bar.setProgress(150);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float value = Math.max(0.2f, progress / 100f);
                pad.setSpeed(value);
                speedLabel.setText(String.format(Locale.US, "Sensitivitas %.1f×", value));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        speedRow.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(speedRow);

        return root;
    }

    private View makeMouseButton(String label, final int mask) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.setPressed(true);
                    press(mask);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.setPressed(false);
                    release(mask);
                    return true;
                default:
                    return false;
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(4), 0, dp(4), 0);
        button.setLayoutParams(lp);
        return button;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // --------------------------------------------------------- nama di PC

    private void applyRename(boolean on) {
        if (ignoreRename || hid == null) {
            return;
        }
        if (hid.adapterName() == null) {
            ignoreRename = true;
            renameBox.setChecked(false);
            ignoreRename = false;
            status.setText("Bluetooth belum siap. Tunggu sebentar lalu coba lagi.");
            return;
        }
        SharedPreferences prefs = getPrefs();
        if (on) {
            String original = prefs.getString(KEY_ORIG, null);
            if (original == null) {
                original = hid.adapterName();
                if (original != null && !original.equals(HidMouse.DEVICE_NAME)) {
                    prefs.edit().putString(KEY_ORIG, original).apply();
                }
            }
            boolean ok = hid.renameAdapter(HidMouse.DEVICE_NAME);
            prefs.edit().putBoolean(KEY_RENAME, ok).apply();
            if (ok) {
                status.setText("Nama Bluetooth HP diubah jadi \"" + HidMouse.DEVICE_NAME
                        + "\". Kalau PC masih melihat nama lama, matikan-nyalakan Bluetooth HP sekali.");
            } else {
                ignoreRename = true;
                renameBox.setChecked(false);
                ignoreRename = false;
                Toast.makeText(this, "HP ini tidak mengizinkan penggantian nama Bluetooth",
                        Toast.LENGTH_LONG).show();
            }
        } else {
            String original = prefs.getString(KEY_ORIG, null);
            if (original != null) {
                hid.renameAdapter(original);
            }
            prefs.edit().putBoolean(KEY_RENAME, false).apply();
            status.setText("Nama Bluetooth HP dikembalikan.");
        }
    }

    // ------------------------------------------------------------- tombol

    private void press(int mask) {
        held |= mask;
        sendNow();
        pad.setButtons(held);
    }

    private void release(int mask) {
        held &= ~mask;
        sendNow();
        pad.setButtons(held);
    }

    private void sendNow() {
        if (hid != null) {
            hid.send(held, 0, 0, 0, 0);
        }
    }

    // ------------------------------------------------- pengiriman gerakan

    private final Runnable flush = new Runnable() {
        @Override
        public void run() {
            flushPosted = false;
            int guard = 0;
            while (guard++ < 8) {
                int sx = clamp(accX);
                int sy = clamp(accY);
                int sw = clamp(accWheel);
                int sp = clamp(accPan);
                if (sx == 0 && sy == 0 && sw == 0 && sp == 0) {
                    return;
                }
                if (hid == null || !hid.send(held, sx, sy, sw, sp)) {
                    accX = 0;
                    accY = 0;
                    accWheel = 0;
                    accPan = 0;
                    return;
                }
                accX -= sx;
                accY -= sy;
                accWheel -= sw;
                accPan -= sp;
            }
        }
    };

    private void schedule() {
        if (flushPosted) {
            return;
        }
        flushPosted = true;
        ui.postDelayed(flush, 12);
    }

    private static int clamp(int value) {
        return Math.max(-127, Math.min(127, value));
    }

    @Override
    public void onMove(int dx, int dy) {
        accX += dx;
        accY += dy;
        schedule();
    }

    @Override
    public void onScroll(int wheel, int pan) {
        accWheel += wheel;
        accPan += pan;
        schedule();
    }

    @Override
    public void onDown(int mask) {
        press(mask);
    }

    @Override
    public void onUp(int mask) {
        release(mask);
    }

    @Override
    public void onClick(int mask) {
        if (hid == null) {
            return;
        }
        hid.send(held | mask, 0, 0, 0, 0);
        hid.send(held, 0, 0, 0, 0);
    }

    @Override
    public void onHint(String hint) {
        status.setText(hint);
    }

    // ------------------------------------------------------------ Bluetooth

    @Override
    public void onStatus(String message) {
        status.setText(message);
    }

    @Override
    public void onRegistered(boolean ok) {
        if (!ok) {
            status.setText("Gagal mendaftar sebagai mouse. Matikan-nyalakan Bluetooth, lalu buka ulang aplikasinya.");
            return;
        }
        if (renameBox != null && renameBox.isChecked() && hid != null) {
            hid.renameAdapter(HidMouse.DEVICE_NAME);
        }
        status.setText("Siap. Di PC: Bluetooth → Tambah perangkat → pilih \""
                + deviceLabel() + "\".");
        if (!offeredDiscoverable) {
            offeredDiscoverable = true;
            ui.postDelayed(this::makeDiscoverable, 600);
        }
    }

    /** Nama yang akan tampil di PC: nama Bluetooth HP, bukan nama service. */
    private String deviceLabel() {
        String name = hid == null ? null : hid.adapterName();
        return name == null ? "HP ini" : name;
    }

    @Override
    public void onConnected(BluetoothDevice device) {
        String name;
        try {
            name = device.getName();
        } catch (SecurityException e) {
            name = device.getAddress();
        }
        if (name == null) {
            name = device.getAddress();
        }
        status.setText("Tersambung ke " + name + ". Silakan gerakkan di area mouse.");
        Toast.makeText(this, "Tersambung ke " + name, Toast.LENGTH_SHORT).show();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (pad != null) {
            pad.setButtons(0);
        }
    }

    @Override
    public void onDisconnected() {
        status.setText("Terputus. Tekan \"Hubungkan ke PC\" untuk menyambung lagi.");
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (pad != null) {
            pad.setButtons(0);
        }
        held = 0;
    }

    private void showDevices() {
        if (!hasBluetoothPerms()) {
            requestPermissions(PERMISSIONS, REQ_PERM);
            return;
        }
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
        if (adapter == null) {
            status.setText("HP ini tidak punya Bluetooth.");
            return;
        }
        if (!adapter.isEnabled()) {
            status.setText("Nyalakan Bluetooth dulu.");
            try {
                startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            } catch (Exception ignored) {
            }
            return;
        }

        final List<BluetoothDevice> devices = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        try {
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            for (BluetoothDevice device : bonded) {
                String name = device.getName();
                devices.add(device);
                labels.add((name == null ? "Tanpa nama" : name) + "\n" + device.getAddress());
            }
        } catch (SecurityException ignored) {
        }
        labels.add("＋ Pasangkan dari PC (HP jadi bisa ditemukan)");

        new AlertDialog.Builder(this)
                .setTitle("Pilih PC")
                .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                    if (which == devices.size()) {
                        makeDiscoverable();
                    } else {
                        status.setText("Menghubungkan…");
                        hid.connect(devices.get(which));
                    }
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void makeDiscoverable() {
        try {
            Intent intent = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
            intent.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300);
            startActivity(intent);
            status.setText("HP bisa ditemukan 5 menit dengan nama \""
                    + deviceLabel() + "\". Di PC: Bluetooth → Tambah perangkat.");
        } catch (Exception e) {
            status.setText("Gagal membuat HP bisa ditemukan.");
        }
    }

    // ------------------------------------------------------------- izin

    private boolean hasBluetoothPerms() {
        if (Build.VERSION.SDK_INT < 31) {
            return true;
        }
        for (String permission : PERMISSIONS) {
            if (!permission.startsWith("android.permission.BLUETOOTH")) {
                continue;
            }
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_PERM) {
            return;
        }
        if (hasBluetoothPerms()) {
            status.setText("Mendaftarkan diri sebagai mouse…");
            startMouseService();
        } else {
            status.setText("Izin Bluetooth dibutuhkan supaya HP bisa jadi mouse.");
        }
    }
}
