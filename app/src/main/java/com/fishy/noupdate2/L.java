package com.fishy.noupdate2;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class L {
    static final String TAG = "FishRP";
    private static File f;
    private static final SimpleDateFormat F = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);

    static synchronized void init(Context c) {
        if (c == null || f != null) return;
        try {
            File d = c.getExternalFilesDir(null);
            if (d == null) d = c.getFilesDir();
            f = new File(d, "resproxy.log");
            w("=== " + new Date() + " ===");
        } catch (Throwable t) {}
    }

    static void i(String m) { Log.i(TAG, m); w("I " + m); }
    static void e(String m) { Log.e(TAG, m); w("E " + m); }
    static void e(String m, Throwable t) { e(m + " : " + t); }

    private static void w(String m) {
        if (f == null) return;
        try (FileWriter o = new FileWriter(f, true)) {
            o.write(F.format(new Date()) + " " + m + "\n");
        } catch (Throwable t) {}
    }
}
