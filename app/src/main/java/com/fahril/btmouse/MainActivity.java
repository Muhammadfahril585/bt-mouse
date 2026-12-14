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
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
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

    // HID key codes
    private static final int KEY_BACKSPACE = 0x2A;
    private static final int KEY_TAB = 0x2B;
    private static final int KEY_ENTER = 0x28;
    private static final int KEY_LEFT = 0x50;
    private static final int KEY_RIGHT = 0x4F;
    private static final int KEY_UP = 0x52;
    private static final int KEY_DOWN = 0x51;
    private static final int KEY_DELETE = 0x4C;

    private static final String[] PERMISSIONS = buildPermissions();

    private HidMouse hid;
    private TextView status;
    private TextView speedLabel;
    private CheckBox renameBox;
    private MousePadView pad;

    private LinearLayout mousePage;
    private LinearLayout keyboardPage;
    private Button tabMouse;
    private Button tabKeyboard;
    private TypeBox typeBox;
    private boolean keyboardShown;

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

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0E1116);

        root.addView(buildHeader());
        root.addView(buildTabs());

        mousePage = buildMousePage();
        keyboardPage = buildKeyboardPage();
        root.addView(mousePage, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(keyboardPage, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        keyboardPage.setVisibility(View.GONE);
        showMouse();
        return root;
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(18), dp(16), dp(18), dp(4));

        TextView title = new TextView(this);
        title.setText("Mouse & Keyboard Bluetooth");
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

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        Button connectBtn = new Button(this);
        connectBtn.setText("Hubungkan ke PC");
        connectBtn.setAllCaps(false);
        connectBtn.setOnClickListener(v -> showDevices());
        row.addView(connectBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button disconnectBtn = new Button(this);
        disconnectBtn.setText("Putuskan");
        disconnectBtn.setAllCaps(false);
        disconnectBtn.setOnClickListener(v -> {
            if (hid != null) hid.disconnect();
            status.setText("Diputuskan. Tekan \"Hubungkan ke PC\" untuk menyambung lagi.");
        });
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.leftMargin = dp(8);
        row.addView(disconnectBtn, dlp);
        header.addView(row);

        renameBox = new CheckBox(this);
        renameBox.setText("Tampilkan di PC sebagai \"Fahril Mouse\"");
        renameBox.setTextColor(0xFF9FB0C4);
        renameBox.setTextSize(12.5f);
        renameBox.setChecked(getPrefs().getBoolean(KEY_RENAME, false));
        renameBox.setOnCheckedChangeListener((v, checked) -> applyRename(checked));
        LinearLayout.LayoutParams renameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        renameLp.topMargin = dp(4);
        header.addView(renameBox, renameLp);
        return header;
    }

    private View buildTabs() {
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(dp(18), dp(6), dp(18), dp(6));

        tabMouse = makeTab("Mouse", true);
        tabKeyboard = makeTab("Keyboard", false);
        tabMouse.setOnClickListener(v -> showMouse());
        tabKeyboard.setOnClickListener(v -> showKeyboard());

        tabs.addView(tabMouse, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams k = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        k.leftMargin = dp(8);
        tabs.addView(tabKeyboard, k);
        return tabs;
    }

    private Button makeTab(String text, boolean active) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        styleTab(b, active);
        return b;
    }

    private void styleTab(Button b, boolean active) {
        b.setTextColor(active ? 0xFFFFFFFF : 0xFF9FB0C4);
        b.setBackgroundColor(active ? 0xFF2F7BFF : 0xFF232A34);
    }

    private void showMouse() {
        keyboardShown = false;
        mousePage.setVisibility(View.VISIBLE);
        keyboardPage.setVisibility(View.GONE);
        styleTab(tabMouse, true);
        styleTab(tabKeyboard, false);
        hideIme();
    }

    private void showKeyboard() {
        keyboardShown = true;
        mousePage.setVisibility(View.GONE);
        keyboardPage.setVisibility(View.VISIBLE);
        styleTab(tabMouse, false);
        styleTab(tabKeyboard, true);
        typeBox.postDelayed(() -> {
            typeBox.requestFocus();
            showIme(typeBox);
        }, 120);
    }

    // ------------------------------------------------------------- mouse page

    private LinearLayout buildMousePage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        pad = new MousePadView(this);
        pad.setListener(this);
        pad.setSpeed(1.5f);
        page.addView(pad, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(dp(12), dp(4), dp(12), dp(4));
        footer.addView(makeMouseButton("Kiri", MousePadView.LEFT));
        footer.addView(makeMouseButton("Tengah", MousePadView.MIDDLE));
        footer.addView(makeMouseButton("Kanan", MousePadView.RIGHT));
        page.addView(footer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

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
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float value = Math.max(0.2f, progress / 100f);
                pad.setSpeed(value);
                speedLabel.setText(String.format(Locale.US, "Sensitivitas %.1f×", value));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
        });
        speedRow.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(speedRow);
        return page;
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
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(4), 0, dp(4), 0);
        button.setLayoutParams(lp);
        return button;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // ---------------------------------------------------------- keyboard page

    private LinearLayout buildKeyboardPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(12), dp(4), dp(12), dp(8));

        TextView hint = new TextView(this);
        hint.setText("Ketik di sini. Teks tampil di halaman ini dan dikirim ke PC. Sentuh posisi teks untuk memindahkan kursor di sini dan di PC (panah kiri/kanan).");
        hint.setTextColor(0xFF8FA3B8);
        hint.setTextSize(12);
        hint.setPadding(dp(4), 0, dp(4), dp(8));
        page.addView(hint);

        typeBox = new TypeBox(this);
        typeBox.setBackgroundColor(0xFFFFFFFF);
        typeBox.setTextColor(0xFF111111);
        typeBox.setTextSize(18);
        typeBox.setPadding(dp(14), dp(14), dp(14), dp(14));
        typeBox.setGravity(Gravity.TOP | Gravity.START);
        typeBox.setMinLines(8);
        typeBox.setHint("Sentuh di sini lalu ketik…");
        typeBox.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        typeBox.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        page.addView(typeBox, boxLp);

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setPadding(0, dp(8), 0, 0);
        tools.addView(makeKeyButton("←", () -> { if (hid!=null) hid.tapKey(KEY_LEFT); }));
        tools.addView(makeKeyButton("→", () -> { if (hid!=null) hid.tapKey(KEY_RIGHT); }));
        tools.addView(makeKeyButton("↑", () -> { if (hid!=null) hid.tapKey(KEY_UP); }));
        tools.addView(makeKeyButton("↓", () -> { if (hid!=null) hid.tapKey(KEY_DOWN); }));
        tools.addView(makeKeyButton("Backspace", () -> { if (hid!=null) hid.tapKey(KEY_BACKSPACE); }));
        tools.addView(makeKeyButton("Enter", () -> { if (hid!=null) hid.tapKey(KEY_ENTER); }));
        page.addView(tools);

        TextView note = new TextView(this);
        note.setText("Catatan: sinkron kursor HP↔PC pakai panah kiri/kanan (akurat untuk teks satu baris/paragraf sederhana). Untuk teks kompleks, pakai tombol panah.");
        note.setTextColor(0xFF6F7E90);
        note.setTextSize(11);
        note.setPadding(dp(4), dp(8), dp(4), 0);
        page.addView(note);
        return page;
    }

    private View makeKeyButton(String label, final Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(2), 0, dp(2), 0);
        b.setLayoutParams(lp);
        return b;
    }

    // --------------------------------------------------------- nama di PC

    private void applyRename(boolean on) {
        if (ignoreRename || hid == null) return;
        if (hid.adapterName() == null) {
            ignoreRename = true; renameBox.setChecked(false); ignoreRename = false;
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
                ignoreRename = true; renameBox.setChecked(false); ignoreRename = false;
                Toast.makeText(this, "HP ini tidak mengizinkan penggantian nama Bluetooth", Toast.LENGTH_LONG).show();
            }
        } else {
            String original = prefs.getString(KEY_ORIG, null);
            if (original != null) hid.renameAdapter(original);
            prefs.edit().putBoolean(KEY_RENAME, false).apply();
            status.setText("Nama Bluetooth HP dikembalikan.");
        }
    }

    // ------------------------------------------------------------- mouse

    private void press(int mask) { held |= mask; sendNow(); pad.setButtons(held); }
    private void release(int mask) { held &= ~mask; sendNow(); pad.setButtons(held); }
    private void sendNow() { if (hid != null) hid.send(held, 0, 0, 0, 0); }

    private final Runnable flush = new Runnable() {
        @Override public void run() {
            flushPosted = false;
            int guard = 0;
            while (guard++ < 8) {
                int sx = clamp(accX), sy = clamp(accY), sw = clamp(accWheel), sp = clamp(accPan);
                if (sx == 0 && sy == 0 && sw == 0 && sp == 0) return;
                if (hid == null || !hid.send(held, sx, sy, sw, sp)) { accX = accY = accWheel = accPan = 0; return; }
                accX -= sx; accY -= sy; accWheel -= sw; accPan -= sp;
            }
        }
    };

    private void schedule() { if (flushPosted) return; flushPosted = true; ui.postDelayed(flush, 12); }
    private static int clamp(int value) { return Math.max(-127, Math.min(127, value)); }

    @Override public void onMove(int dx, int dy) { accX += dx; accY += dy; schedule(); }
    @Override public void onScroll(int wheel, int pan) { accWheel += wheel; accPan += pan; schedule(); }
    @Override public void onDown(int mask) { press(mask); }
    @Override public void onUp(int mask) { release(mask); }
    @Override public void onClick(int mask) { if (hid == null) return; hid.send(held | mask, 0, 0, 0, 0); hid.send(held, 0, 0, 0, 0); }
    @Override public void onHint(String hint) { status.setText(hint); }

    // ------------------------------------------------------------ Bluetooth

    @Override public void onStatus(String message) { status.setText(message); }

    @Override
    public void onRegistered(boolean ok) {
        if (!ok) { status.setText("Gagal mendaftar sebagai mouse/keyboard. Matikan-nyalakan Bluetooth, lalu buka ulang aplikasinya."); return; }
        if (renameBox != null && renameBox.isChecked() && hid != null) hid.renameAdapter(HidMouse.DEVICE_NAME);
        status.setText("Siap. Di PC: Bluetooth → Tambah perangkat → pilih \"" + deviceLabel() + "\".");
        if (!offeredDiscoverable) { offeredDiscoverable = true; ui.postDelayed(this::makeDiscoverable, 600); }
    }

    private String deviceLabel() { String name = hid == null ? null : hid.adapterName(); return name == null ? "HP ini" : name; }

    @Override
    public void onConnected(BluetoothDevice device) {
        String name; try { name = device.getName(); } catch (SecurityException e) { name = device.getAddress(); }
        if (name == null) name = device.getAddress();
        status.setText("Tersambung ke " + name + ". Gunakan tab Mouse/Keyboard.");
        Toast.makeText(this, "Tersambung ke " + name, Toast.LENGTH_SHORT).show();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (pad != null) pad.setButtons(0);
    }

    @Override
    public void onDisconnected() {
        status.setText("Terputus. Tekan \"Hubungkan ke PC\" untuk menyambung lagi.");
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (pad != null) pad.setButtons(0);
        held = 0;
    }

    private void showDevices() {
        if (!hasBluetoothPerms()) { requestPermissions(PERMISSIONS, REQ_PERM); return; }
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
        if (adapter == null) { status.setText("HP ini tidak punya Bluetooth."); return; }
        if (!adapter.isEnabled()) {
            status.setText("Nyalakan Bluetooth dulu.");
            try { startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)); } catch (Exception ignored) {}
            return;
        }
        final List<BluetoothDevice> devices = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        try {
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            for (BluetoothDevice device : bonded) {
                String name = device.getName(); devices.add(device);
                labels.add((name == null ? "Tanpa nama" : name) + "\n" + device.getAddress());
            }
        } catch (SecurityException ignored) {}
        labels.add("＋ Pasangkan dari PC (HP jadi bisa ditemukan)");

        new AlertDialog.Builder(this).setTitle("Pilih PC")
                .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                    if (which == devices.size()) { makeDiscoverable(); }
                    else { status.setText("Menghubungkan…"); hid.connect(devices.get(which)); }
                }).setNegativeButton("Batal", null).show();
    }

    private void makeDiscoverable() {
        try {
            Intent intent = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
            intent.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300);
            startActivity(intent);
            status.setText("HP bisa ditemukan 5 menit dengan nama \"" + deviceLabel() + "\". Di PC: Bluetooth → Tambah perangkat.");
        } catch (Exception e) { status.setText("Gagal membuat HP bisa ditemukan."); }
    }

    private boolean hasBluetoothPerms() {
        if (Build.VERSION.SDK_INT < 31) return true;
        for (String permission : PERMISSIONS) {
            if (!permission.startsWith("android.permission.BLUETOOTH")) continue;
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_PERM) return;
        if (hasBluetoothPerms()) { status.setText("Mendaftarkan diri sebagai mouse/keyboard…"); startMouseService(); }
        else { status.setText("Izin Bluetooth dibutuhkan supaya HP bisa jadi mouse/keyboard."); }
    }

    // ------------------------------------------------------ keyboard helper

    private void hideIme() {
        try { InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            View v = getCurrentFocus(); if (imm != null && v != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
        } catch (Exception ignored) {}
    }
    private void showIme(View v) {
        try { InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT);
        } catch (Exception ignored) {}
    }

    /** Kirim teks biasa ke PC sebagai kombinasi tombol HID (layout US). */
    private void sendTextToPc(CharSequence text) {
        if (text == null || hid == null) return;
        for (int i = 0; i < text.length(); i++) sendCharToPc(text.charAt(i));
    }

    private void sendCharToPc(char c) {
        if (hid == null) return;
        if (c >= 'a' && c <= 'z') { hid.tapKey(0, 0x04 + (c - 'a')); return; }
        if (c >= 'A' && c <= 'Z') { hid.tapKey(0x02, 0x04 + (c - 'A')); return; }
        if (c == ' ') { hid.tapKey(0x2C); return; }
        if (c == '\n') { hid.tapKey(KEY_ENTER); return; }
        if (c == '\t') { hid.tapKey(KEY_TAB); return; }
        if (c >= '1' && c <= '9') { hid.tapKey(0x1E + (c - '1')); return; }
        if (c == '0') { hid.tapKey(0x27); return; }
        switch (c) {
            case '!': hid.tapKey(0x02, 0x1E); return; case '@': hid.tapKey(0x02, 0x1F); return;
            case '#': hid.tapKey(0x02, 0x20); return; case '$': hid.tapKey(0x02, 0x21); return;
            case '%': hid.tapKey(0x02, 0x22); return; case '^': hid.tapKey(0x02, 0x23); return;
            case '&': hid.tapKey(0x02, 0x24); return; case '*': hid.tapKey(0x02, 0x25); return;
            case '(': hid.tapKey(0x02, 0x26); return; case ')': hid.tapKey(0x02, 0x27); return;
            case '-': hid.tapKey(0x2D); return; case '_': hid.tapKey(0x02, 0x2D); return;
            case '=': hid.tapKey(0x2E); return; case '+': hid.tapKey(0x02, 0x2E); return;
            case '[': hid.tapKey(0x2F); return; case '{': hid.tapKey(0x02, 0x2F); return;
            case ']': hid.tapKey(0x30); return; case '}': hid.tapKey(0x02, 0x30); return;
            case '\\': hid.tapKey(0x31); return; case '|': hid.tapKey(0x02, 0x31); return;
            case ';': hid.tapKey(0x33); return; case ':': hid.tapKey(0x02, 0x33); return;
            case '\'': hid.tapKey(0x34); return; case '"': hid.tapKey(0x02, 0x34); return;
            case '`': hid.tapKey(0x35); return; case '~': hid.tapKey(0x02, 0x35); return;
            case ',': hid.tapKey(0x36); return; case '<': hid.tapKey(0x02, 0x36); return;
            case '.': hid.tapKey(0x37); return; case '>': hid.tapKey(0x02, 0x37); return;
            case '/': hid.tapKey(0x38); return; case '?': hid.tapKey(0x02, 0x38); return;
            default: break; // non-ASCII dilewati
        }
    }

    /** EditText khusus: kirim ketikan ke PC, dan sinkronkan gerak kursor. */
    class TypeBox extends EditText {
        private int lastSelStart = 0;
        private int lastSelEnd = 0;
        private boolean suppressSelection;

        TypeBox(Context context) { super(context); }

        @Override
        protected void onSelectionChanged(int selStart, int selEnd) {
            super.onSelectionChanged(selStart, selEnd);
            if (suppressSelection || hid == null) { lastSelStart = selStart; lastSelEnd = selEnd; return; }
            // Sinkron hanya saat tidak ada seleksi range: kirim panah kiri/kanan.
            if (selStart == selEnd && lastSelStart == lastSelEnd) {
                int delta = selStart - lastSelStart;
                if (delta > 0) { for (int i = 0; i < delta && i < 200; i++) hid.tapKey(KEY_RIGHT); }
                else if (delta < 0) { for (int i = 0; i < -delta && i < 200; i++) hid.tapKey(KEY_LEFT); }
            }
            lastSelStart = selStart; lastSelEnd = selEnd;
        }

        @Override
        public boolean onKeyDown(int keyCode, KeyEvent event) {
            if (hid != null && event.getAction() == KeyEvent.ACTION_DOWN) {
                switch (keyCode) {
                    case KeyEvent.KEYCODE_DEL: hid.tapKey(KEY_BACKSPACE); break;
                    case KeyEvent.KEYCODE_ENTER: hid.tapKey(KEY_ENTER); break;
                    case KeyEvent.KEYCODE_TAB: hid.tapKey(KEY_TAB); break;
                    case KeyEvent.KEYCODE_DPAD_LEFT: hid.tapKey(KEY_LEFT); break;
                    case KeyEvent.KEYCODE_DPAD_RIGHT: hid.tapKey(KEY_RIGHT); break;
                    case KeyEvent.KEYCODE_DPAD_UP: hid.tapKey(KEY_UP); break;
                    case KeyEvent.KEYCODE_DPAD_DOWN: hid.tapKey(KEY_DOWN); break;
                    case KeyEvent.KEYCODE_FORWARD_DEL: hid.tapKey(KEY_DELETE); break;
                    default: break;
                }
            }
            suppressSelection = true;
            boolean r = super.onKeyDown(keyCode, event);
            suppressSelection = false;
            syncSel();
            return r;
        }

        @Override
        public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
            InputConnection base = super.onCreateInputConnection(outAttrs);
            return new TypingConnection(base, true, this);
        }

        void syncSel() { lastSelStart = getSelectionStart(); lastSelEnd = getSelectionEnd(); }
        void setSuppress(boolean v) { suppressSelection = v; }
    }

    /** Menangkap commitText/deleteSurroundingText dari IME (keyboard Android). */
    class TypingConnection extends android.view.inputmethod.InputConnectionWrapper {
        private final TypeBox box;
        TypingConnection(InputConnection target, boolean mutable, TypeBox box) { super(target, mutable); this.box = box; }

        @Override
        public boolean commitText(CharSequence text, int newCursorPosition) {
            box.setSuppress(true);
            boolean ok = super.commitText(text, newCursorPosition);
            box.setSuppress(false);
            sendTextToPc(text);
            box.syncSel();
            return ok;
        }

        @Override
        public boolean setComposingText(CharSequence text, int newCursorPosition) {
            // Kirim composing sebagai teks biasa sederhana (agar Gboard/IME tetap bekerja).
            // Untuk menghindari duplikasi rumit, kita biarkan super yang mengubah buffer,
            // lalu sinkronkan selisih lewat onSelectionChanged tidak dipakai di sini.
            return super.setComposingText(text, newCursorPosition);
        }

        @Override
        public boolean finishComposingText() {
            return super.finishComposingText();
        }

        @Override
        public boolean deleteSurroundingText(int beforeLength, int afterLength) {
            box.setSuppress(true);
            boolean ok = super.deleteSurroundingText(beforeLength, afterLength);
            box.setSuppress(false);
            for (int i = 0; i < beforeLength; i++) if (hid != null) hid.tapKey(KEY_BACKSPACE);
            for (int i = 0; i < afterLength; i++) if (hid != null) hid.tapKey(KEY_DELETE);
            box.syncSel();
            return ok;
        }

        @Override
        public boolean deleteSurroundingTextInCodePoints(int beforeLength, int afterLength) {
            return deleteSurroundingText(beforeLength, afterLength);
        }

        @Override
        public boolean sendKeyEvent(KeyEvent event) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && hid != null) {
                switch (event.getKeyCode()) {
                    case KeyEvent.KEYCODE_DEL: hid.tapKey(KEY_BACKSPACE); break;
                    case KeyEvent.KEYCODE_ENTER: hid.tapKey(KEY_ENTER); break;
                    case KeyEvent.KEYCODE_DPAD_LEFT: hid.tapKey(KEY_LEFT); break;
                    case KeyEvent.KEYCODE_DPAD_RIGHT: hid.tapKey(KEY_RIGHT); break;
                    case KeyEvent.KEYCODE_DPAD_UP: hid.tapKey(KEY_UP); break;
                    case KeyEvent.KEYCODE_DPAD_DOWN: hid.tapKey(KEY_DOWN); break;
                    default: break;
                }
            }
            box.setSuppress(true);
            boolean ok = super.sendKeyEvent(event);
            box.setSuppress(false);
            box.syncSel();
            return ok;
        }

        @Override
        public boolean performEditorAction(int editorAction) {
            if (hid != null) hid.tapKey(KEY_ENTER);
            return super.performEditorAction(editorAction);
        }
    }
}
