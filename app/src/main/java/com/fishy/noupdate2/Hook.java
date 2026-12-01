package com.fishy.noupdate2;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.webkit.WebResourceResponse;

import java.lang.reflect.Field;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 无间梦境 (com.funnygames.escape.wjmj)
 *
 * 核心功能：伪装"WiFi 已断"，等效于你手动关闭 WiFi。
 *   —— 实测手动关 WiFi 后游戏能正常进入，所以不需要改任何原生流程，
 *      只要让系统状态和 DNS 表现得像断了网即可。
 *
 * 刻意不做的事（上一版踩的坑）：
 *   x 不短路 DetectUpdate   -> 会破坏 native 的 preload 上下文
 *   x 不清空 CDN 列表       -> 会让 NativeStart 的状态不一致
 *   x 不改写 404 响应       -> 会把图片替换成 index.html
 *
 * 附带：屏上悬浮面板，可复制日志，不需要任何权限。
 */
public class Hook implements IXposedHookLoadPackage {

    static final String GAME = "com.funnygames.escape.wjmj";

    /** 只记录，不改行为 */
    static final boolean VERBOSE = true;

    static Context CTX;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!GAME.equals(lp.packageName)) return;
        final ClassLoader cl = lp.classLoader;

        try {
            XposedHelpers.findAndHookMethod(Application.class, "attach", Context.class,
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            CTX = (Context) p.args[0];
                            L.bind(CTX);
                            HUD.startLoop();
                        }
                    });
        } catch (Throwable t) { L.e("attach", t); }

        try {
            XposedBridge.hookAllMethods(Activity.class, "onCreate", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        Activity a = (Activity) p.thisObject;
                        CTX = a.getApplicationContext();
                        HUD.attach(a);
                    } catch (Throwable t) { }
                }
            });
        } catch (Throwable t) { }

        // ===== 唯一的功能改动：伪装断网 =====
        try {
            Net.install(cl);
        } catch (Throwable t) { L.e("Net", t); }

        // ===== 以下全部只记录，不改任何返回值 =====
        if (VERBOSE) {
            observe(cl);
        }

        L.i("=== ready (仅断网伪装) ===");
    }

    // =============================================================
    private void observe(ClassLoader cl) {
        final String RP = "com.nowheregames.resproxy.ResProxy";

        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(RP, cl), "execute",
                    new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            L.i("> " + p.args[0] + " " + p.args[1]);
                        }
                    });
        } catch (Throwable t) { }

        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(RP, cl), "DetectUpdate",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            L.i("DetectUpdate(" + p.args[0] + ") 已交给原生");
                        }
                    });
        } catch (Throwable t) { }

        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(
                            "com.nowheregames.resproxy.ResProxy$$ExternalSyntheticLambda0", cl),
                    "Run", new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            try {
                                String idx = String.valueOf(
                                        XposedHelpers.getObjectField(p.thisObject, "f$1"));
                                L.i("检测结果 " + idx + " bytes=" + p.args[0]);
                            } catch (Throwable t) { }
                        }
                    });
        } catch (Throwable t) { }

        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(RP, cl), "Preload",
                    new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            L.i("preload " + p.args[0]);
                        }
                    });
        } catch (Throwable t) { }

        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(RP, cl), "shouldInterceptRequest",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            String u = null;
                            for (Object a : p.args) if (a instanceof String) u = (String) a;
                            L.i("< " + shortUrl(u) + " => " + status(p.getResult()));
                        }
                    });
        } catch (Throwable t) { }
    }

    private static String status(Object r) {
        if (r == null) return "null";
        try {
            Field f = WebResourceResponse.class.getDeclaredField("mStatusCode");
            f.setAccessible(true);
            Object code = f.get(r);
            return String.valueOf(code);
        } catch (Throwable t) { return r.getClass().getSimpleName(); }
    }

    private static String shortUrl(String u) {
        if (u == null) return "null";
        String s = u.replace("https://localhost/", "/");
        return s.length() > 50 ? s.substring(0, 50) + "…" : s;
    }
}
