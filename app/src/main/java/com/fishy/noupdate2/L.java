package com.fishy.noupdate2;

import android.content.Context;
import android.util.Log;

public final class L {

    static final String TAG = "FishRP";

    static void bind(Context c) {
        HUD.add("=== FishRP v3  " + (c == null ? "?" : c.getPackageName()) + " ===");
    }

    static void i(String m) {
        Log.i(TAG, m);
        HUD.add(m);
    }

    static void e(String m) {
        Log.e(TAG, m);
        HUD.add("E " + m);
    }

    static void e(String m, Throwable t) {
        e(m + " : " + t);
    }
}
