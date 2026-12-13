package com.fahril.btmouse;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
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
import android.widget.Button;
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

    private static final String[] PERMISSIONS = Build.VERSION.SDK_INT >= 31
            ? new String[]{
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_ADVERTISE}
            : new String[0];

    private HidMouse hid;
    private TextView status;
    private TextView speedLabel;
    private Button connectBtn;
    private MousePadView pad;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private int held;
    private int accX;
    private int accY;
    private int accWheel;
    private int accPan;
    private boolean flushPosted;
    private boolean offeredDiscoverable;

    // ------------------------------------------------------------- siklus

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        hid = new HidMouse(this);
        hid.setListener(this);
        setContentView(buildUi());
        if (hasPerms()) {
            hid.start();
        } else {
            requestPermissions(PERMISSIONS, REQ_PERM);
        }
    }

    @Override
    protected void onDestroy() {
        if (hid != null) {
            hid.releaseAll();
            hid.stop();
        }
        super.onDestroy();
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

        connectBtn = new Button(this);
        connectBtn.setText("Hubungkan ke PC");
        connectBtn.setAllCaps(false);
        connectBtn.setOnClickListener(v -> showDevices());
        header.addView(connectBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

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
        status.setText("Siap. Di PC: Bluetooth → Tambah perangkat → pilih \""
                + HidMouse.DEVICE_NAME + "\".");
        if (!offeredDiscoverable) {
            offeredDiscoverable = true;
            ui.postDelayed(this::makeDiscoverable, 400);
        }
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
        if (pad != null) {
            pad.setButtons(0);
        }
    }

    @Override
    public void onDisconnected() {
        status.setText("Terputus. Tekan \"Hubungkan ke PC\" untuk menyambung lagi.");
        if (pad != null) {
            pad.setButtons(0);
        }
        held = 0;
    }

    private void showDevices() {
        if (!hasPerms()) {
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
            status.setText("HP bisa ditemukan selama 5 menit. Di PC: Bluetooth → "
                    + "Tambah perangkat → \"" + HidMouse.DEVICE_NAME + "\".");
        } catch (Exception e) {
            status.setText("Gagal membuat HP bisa ditemukan.");
        }
    }

    // ------------------------------------------------------------- izin

    private boolean hasPerms() {
        if (Build.VERSION.SDK_INT < 31) {
            return true;
        }
        for (String permission : PERMISSIONS) {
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
        if (hasPerms()) {
            status.setText("Mendaftarkan diri sebagai mouse…");
            hid.start();
        } else {
            status.setText("Izin Bluetooth dibutuhkan supaya HP bisa jadi mouse.");
        }
    }
}
