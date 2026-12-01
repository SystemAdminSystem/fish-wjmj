package com.fishy.noupdate2;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 无间梦境 (com.funnygames.escape.wjmj)
 *
 * 【修复的功能，不是检测】
 *   1. 联网但无外网时卡在启动页无限加载
 *      -> DetectUpdate 整个短路，不再进 native 联网，直接回调 Run(0,0)
 *      -> Start 的 CDN 列表清空，跳过所有 CDN 探测
 *      结果：有网无网都能立刻进入，不再等超时
 *   2. https://localhost/app100/index.html 链接错误 404
 *      -> shouldInterceptRequest / handle 返回 >=400 时，从本地回填 200
 *
 * 【附带】屏上悬浮面板，可复制日志，无需任何权限
 */
public class Hook implements IXposedHookLoadPackage {

    static final String GAME = "com.funnygames.escape.wjmj";
    static final String LAMBDA0 = "com.nowheregames.resproxy.ResProxy$$ExternalSyntheticLambda0";
    static final String RESPROXY = "com.nowheregames.resproxy.ResProxy";
    static final String CDNITEM = "com.nowheregames.resproxy.ResProxy$CDNItem";

    static final boolean FIX_404 = true;
    static final boolean SKIP_NETWORK = true;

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
                            L.i("模块已注入");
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
                        L.i("Activity " + a.getClass().getName());
                        HUD.attach(a);
                    } catch (Throwable t) { L.e("onCreate", t); }
                }
            });
        } catch (Throwable t) { L.e("hook Activity", t); }

        // ---- 功能2：伪装成无网络（含 WiFi 断开） ----
        try {
            Net.install(cl);
        } catch (Throwable t) { L.e("Net.install", t); }

        try {
            Class<?> rp = XposedHelpers.findClass(RESPROXY, cl);
            L.i("找到 ResProxy");
            hookStart(rp);
            hookDetect(rp);
            hookIntercept(rp);
            hookExecute(rp);
        } catch (Throwable t) {
            L.e("找不到 ResProxy: " + t);
        }

        L.i("=== hooks ready ===");
    }

    // ---- 修复1a: CDN 探测清空 ----
    private void hookStart(Class<?> rp) {
        try {
            XposedBridge.hookAllMethods(rp, "Start", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (!SKIP_NETWORK) return;
                    try {
                        Object arr = p.args[0];
                        int len = (arr == null) ? 0 : Array.getLength(arr);
                        Class<?> itemCls = Class.forName(CDNITEM, false, rp.getClassLoader());
                        p.args[0] = Array.newInstance(itemCls, 0);
                        L.i("修复: CDN " + len + " 项 -> 0 项，跳过网络探测");
                    } catch (Throwable t) { L.e("清CDN", t); }
                }
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    L.i("Start -> " + p.getResult() + "  realm=" + p.args[2]);
                }
            });
        } catch (Throwable t) { L.e("hook Start", t); }

        try {
            XposedBridge.hookAllMethods(rp, "NativeStart", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    L.i("NativeStart -> " + p.getResult());
                }
            });
        } catch (Throwable t) { }
    }

    // ---- 修复1b: DetectUpdate 短路，不停留在联网等待 ----
    private void hookDetect(Class<?> rp) {
        try {
            XposedBridge.hookAllMethods(rp, "DetectUpdate", new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam p) {
                    try {
                        String idx = String.valueOf(p.args[0]);
                        Object cb = p.args[1];
                        if (SKIP_NETWORK) {
                            L.i("修复: DetectUpdate(" + idx + ") 不发网络，直接回调 Run(0,0)");
                            XposedHelpers.callMethod(cb, "Run", 0, 0);
                            return null;
                        }
                    } catch (Throwable t) { L.e("DetectUpdate", t); }
                    return null;
                }
            });
            L.i("hook DetectUpdate ok");
        } catch (Throwable t) { L.e("hook DetectUpdate", t); }

        try {
            Class<?> lam = XposedHelpers.findClass(LAMBDA0, rp.getClassLoader());
            XposedBridge.hookAllMethods(lam, "Run", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        int b = ((Number) p.args[0]).intValue();
                        if (b != 0) {
                            String idx = String.valueOf(XposedHelpers.getObjectField(p.thisObject, "f$1"));
                            L.i("兜底: Lambda0 " + idx + " bytes=" + b + " ->0");
                            p.args[0] = 0;
                        }
                    } catch (Throwable t) { }
                }
            });
        } catch (Throwable t) { L.e("hook Lambda0", t); }
    }

    // ---- 修复2: 404 本地回填 ----
    private void hookIntercept(Class<?> rp) {
        try {
            XposedBridge.hookAllMethods(rp, "shouldInterceptRequest", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        String u = null;
                        for (Object a : p.args) if (a instanceof String) u = (String) a;
                        Object r = p.getResult();
                        L.i("< " + shortUrl(u) + " => " + status(r));
                        if (FIX_404 && isErr(r) && u != null) {
                            Object fix = serve(u);
                            if (fix != null) {
                                p.setResult(fix);
                                L.i("修复: 回填 200 " + shortUrl(u));
                            }
                        }
                    } catch (Throwable t) { L.e("intercept", t); }
                }
            });
        } catch (Throwable t) { L.e("hook shouldInterceptRequest", t); }

        try {
            XposedBridge.hookAllMethods(rp, "handle", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        String u = String.valueOf(p.args[0]);
                        Object r = p.getResult();
                        L.i("handle " + shortUrl(u) + " => " + status(r));
                        if (FIX_404 && isErr(r)) {
                            Object fix = serve(u);
                            if (fix != null) {
                                p.setResult(fix);
                                L.i("修复: 回填 200 " + shortUrl(u));
                            }
                        }
                    } catch (Throwable t) { }
                }
            });
        } catch (Throwable t) { }
    }

    private void hookExecute(Class<?> rp) {
        try {
            XposedBridge.hookAllMethods(rp, "execute", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    L.i("> " + p.args[0] + " " + p.args[1]);
                }
            });
        } catch (Throwable t) { }
    }

    // =============================================================
    private static Object serve(String url) {
        if (url == null || CTX == null) return null;
        String path;
        String idx = "";
        try {
            int i = url.indexOf("://");
            String rest = url.substring(i + 3);
            int s1 = rest.indexOf('/');
            String after = rest.substring(s1 + 1);
            int s2 = after.indexOf('/');
            if (s2 > 0) {
                idx = after.substring(0, s2);
                path = after.substring(s2 + 1);
            } else {
                idx = after;
                path = "index.html";
            }
        } catch (Throwable t) { return null; }

        if (path == null || path.isEmpty()) path = "index.html";
        int q = path.indexOf('?');
        if (q >= 0) path = path.substring(0, q);
        if (path.contains("..")) return null;

        String[] assets = { "www/" + path, path };
        for (String ap : assets) {
            try {
                InputStream is = CTX.getAssets().open(ap);
                byte[] b = readAll(is);
                L.i("  来源 assets/" + ap + " " + b.length + "B");
                return resp(mime(path), b);
            } catch (Throwable ignore) { }
        }

        String[] rels = { "rescache/" + idx + "/" + path, "rescache/" + path };
        File[] roots = { CTX.getFilesDir(), CTX.getExternalFilesDir(null), CTX.getCacheDir() };
        for (String rel : rels) {
            for (File root : roots) {
                if (root == null) continue;
                File f = new File(root, rel);
                if (f.isFile()) {
                    try {
                        byte[] b = readAll(new FileInputStream(f));
                        L.i("  来源 " + f.getAbsolutePath() + " " + b.length + "B");
                        return resp(mime(path), b);
                    } catch (Throwable ignore) { }
                }
            }
        }
        L.i("  无本地文件: " + path);
        return null;
    }

    private static byte[] readAll(InputStream is) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        try { is.close(); } catch (Throwable ignore) { }
        return bos.toByteArray();
    }

    private static WebResourceResponse resp(String mime, byte[] data) {
        Map<String, String> h = new HashMap<>();
        h.put("Access-Control-Allow-Origin", "*");
        h.put("Cache-Control", "no-store");
        return new WebResourceResponse(mime, "UTF-8", 200, "OK", h, new ByteArrayInputStream(data));
    }

    private static String mime(String p) {
        String s = p.toLowerCase();
        if (s.endsWith(".html") || s.endsWith(".htm")) return "text/html";
        if (s.endsWith(".js")) return "application/javascript";
        if (s.endsWith(".json")) return "application/json";
        if (s.endsWith(".css")) return "text/css";
        if (s.endsWith(".png")) return "image/png";
        if (s.endsWith(".jpg") || s.endsWith(".jpeg")) return "image/jpeg";
        if (s.endsWith(".webp")) return "image/webp";
        if (s.endsWith(".mp3")) return "audio/mpeg";
        if (s.endsWith(".ogg")) return "audio/ogg";
        if (s.endsWith(".wasm")) return "application/wasm";
        return "application/octet-stream";
    }

    private static String status(Object r) {
        if (r == null) return "null";
        try {
            Field f = WebResourceResponse.class.getDeclaredField("mStatusCode");
            f.setAccessible(true);
            Object code = f.get(r);
            Object reason = null;
            try {
                Field f2 = WebResourceResponse.class.getDeclaredField("mReasonPhrase");
                f2.setAccessible(true);
                reason = f2.get(r);
            } catch (Throwable ignore) { }
            return code + " " + reason;
        } catch (Throwable t) { return r.getClass().getSimpleName(); }
    }

    private static boolean isErr(Object r) {
        if (r == null) return false;
        try {
            Field f = WebResourceResponse.class.getDeclaredField("mStatusCode");
            f.setAccessible(true);
            Object c = f.get(r);
            return (c instanceof Integer) && ((Integer) c) >= 400;
        } catch (Throwable t) { return false; }
    }

    private static String shortUrl(String u) {
        if (u == null) return "null";
        String s = u.replace("https://localhost/", "/");
        return s.length() > 50 ? s.substring(0, 50) + "…" : s;
    }
}
