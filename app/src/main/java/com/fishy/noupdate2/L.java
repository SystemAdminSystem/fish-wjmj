package com.fishy.noupdate2;

import android.content.Context;
import android.util.Log;

/**
 * 日志双写：HUD（屏幕上能看能复制） + logcat（如果哪天能抓到）。
 * 不再写文件 —— 不是 root 注入，写文件对使用没有意义。
 */
public final class L {

    static final String TAG = "FishRP";
    private static Context CTX;

    static void bind(Context c) {
        if (c == null) return;
        CTX = c.getApplicationContext();
        HUD.add("=== FishRP v2  " + c.getPackageName() + " ===");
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

    /** 只在日志面板里显示，不刷 logcat */
    static void h(String m) {
        HUD.add(m);
    }
}
