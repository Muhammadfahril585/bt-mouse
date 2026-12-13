package com.fahril.btmouse;

import android.content.Context;

/**
 * Satu instance HidMouse yang dipakai bersama oleh UI dan service,
 * supaya pendaftaran HID tidak putus saat aplikasi ditinggal sebentar.
 */
public final class Hid {

    private static HidMouse instance;

    private Hid() {
    }

    public static synchronized HidMouse get(Context context) {
        if (instance == null) {
            instance = new HidMouse(context.getApplicationContext());
        }
        return instance;
    }
}
