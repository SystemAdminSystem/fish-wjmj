package com.fishy.noupdate2;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.content.res.AssetManager;
import android.os.Bundle;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 无间梦境 (com.funnygames.escape.wjmj) —— resproxy 更新绕过 + 404 本地回填 + 屏上面板
 *
 * 说明（classes4.dex 实测）：
 *   启动页 = Cordova WebView + assets/www/index.html
 *   资源层 = 自研 resproxy（libresproxy.so），与"版本号接口"无关
 *
 *   detectUpdate(idx, cb)
 *     -> ResProxy.execute("detectUpdate", …)
 *     -> ResProxy.DetectUpdate(String, DetectUpdateCallback)   native stub
 *     -> NativeDetectUpdate                                    JNI
 *     -> DetectUpdateCallback.Run(int,int)                     抽象类+JNI函数指针，hook 无效
 *     -> ResProxy$$ExternalSyntheticLambda0.Run(II)            ← 唯一有效拦截点
 *          f$0=ResProxy  f$1=idxName  f$2=CallbackContext
 *          if-nez bytesDownload -> Set.add(idx) ; baseUrl="https://localhost/"+idx+"/"
 *     -> WebView 加载 https://localhost/<idx>/index.html
 *     -> ResProxy.shouldInterceptRequest(...)
 *          s_instance==null     -> "resproxy not ready yet"
 *          BeginProcessResRequest()==false -> "file not found"(404)
 */
public class Hook implements IXposedHookLoadPackage {

    static final String GAME = "com.funnygames.escape.wjmj";
    static final String LAMBDA0 = "com.nowheregames.resproxy.ResProxy$$ExternalSyntheticLambda0";
    static final String RESPROXY = "com.nowheregames.resproxy.ResProxy";

    /** 把 bytesDownload 钉成 0（走"已是最新，用本地"分支） */
    static final boolean FORCE_ZERO = true;
    /** 404 时尝试从 assets / rescache 回填，返回 200 */
    static final boolean FIX_404 = true;

    static Context CTX;
    static Activity ACT;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!GAME.equals(lp.packageName)) return;
        final ClassLoader cl = lp.classLoader;

        // ============ 1. 面板挂载：三重保险 ============
        // Activity.onCreate / onResume（直接 hook 基类）
        try {
            XposedBridge.hookAllMethods(Activity.class, "onCreate", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        Activity a = (Activity) p.thisObject;
                        ACT = a;
                        CTX = a.getApplicationContext();
                        HUD.add("Activity.onCreate " + a.getClass().getName());
                        HUD.attach(a);
                    } catch (Throwable t) {}
                }
            });
            XposedBridge.hookAllMethods(Activity.class, "onResume", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        Activity a = (Activity) p.thisObject;
                        ACT = a;
                        HUD.attach(a);
                    } catch (Throwable t) {}
                }
            });
        } catch (Throwable t) { L.e("hook Activity", t); }

        // Instrumentation 兜底（有些 Activity 不调 super）
        try {
            XposedBridge.hookAllMethods(Instrumentation.class, "callActivityOnCreate",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            try {
                                Activity a = (Activity) p.args[0];
                                ACT = a;
                                CTX = a.getApplicationContext();
                                HUD.attach(a);
                            } catch (Throwable t) {}
                        }
                    });
        } catch (Throwable t) {}

        // Application.attach：拿 Context 并起面板（最早时机）
        try {
            XposedHelpers.findAndHookMethod(Application.class, "attach", Context.class,
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            CTX = (Context) p.args[0];
                            L.bind(CTX);
                            L.i("Application.attach ok, 模块已注入");
                        }
                    });
        } catch (Throwable t) { L.e("attach", t); }

        // WebView 创建时也能拿到 Activity
        try {
            XposedBridge.hookAllConstructors(WebView.class, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        if (p.args.length > 0 && p.args[0] instanceof Activity) {
                            Activity a = (Activity) p.args[0];
                            ACT = a;
                            HUD.attach(a);
                        }
                    } catch (Throwable t) {}
                }
            });
        } catch (Throwable t) {}

        // ============ 2. resproxy 相关 ============
        hookExecute(cl);
        hookLambda0(cl);
        hookStart(cl);
        hookIntercept(cl);
        hookBeginProcess(cl);

        L.i("hooks installed  FORCE_ZERO=" + FORCE_ZERO + " FIX_404=" + FIX_404);
    }

    // ---------------------------------------------------------------
    private void hookExecute(ClassLoader cl) {
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(RESPROXY, cl), "execute",
                    new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            L.i("> exec " + p.args[0] + " " + p.args[1]);
                        }
                    });
        } catch (Throwable t) { L.e("hook execute", t); }
    }

    // ---------------------------------------------------------------
    private void hookLambda0(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClass(LAMBDA0, cl);
            XposedBridge.hookAllMethods(c, "Run", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        String idx = "?";
                        try { idx = String.valueOf(XposedHelpers.getObjectField(p.thisObject, "f$1")); }
                        catch (Throwable ignore) {}
                        int bytes = ((Number) p.args[0]).intValue();
                        int flags = ((Number) p.args[1]).intValue();
                        if (bytes == 0) {
                            L.i("Detect " + idx + " bytes=0 (原生已判定最新)");
                        } else {
                            L.i("Detect " + idx + " bytes=" + bytes + " flags=" + flags
                                    + (FORCE_ZERO ? "  -> 强改为0" : ""));
                            if (FORCE_ZERO) p.args[0] = 0;
                        }
                    } catch (Throwable t) { L.e("lambda0", t); }
                }
            });
            L.i("hook Lambda0 ok");
        } catch (Throwable t) { L.e("hook Lambda0", t); }
    }

    // ---------------------------------------------------------------
    private void hookStart(ClassLoader cl) {
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(RESPROXY, cl), "Start",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            L.i("Start -> " + p.getResult() + "  region=" + p.args[1]
                                    + " realm=" + p.args[2]);
                        }
                    });
        } catch (Throwable t) { L.e("hook Start", t); }

        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(RESPROXY, cl), "NativeStart",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            L.i("NativeStart -> " + p.getResult());
                        }
                    });
        } catch (Throwable t) {}
    }

    // ---------------------------------------------------------------
    private void hookIntercept(ClassLoader cl) {
        // handle(String) -> WebResourceResponse
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(RESPROXY, cl), "handle",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            String u = String.valueOf(p.args[0]);
                            Object r = p.getResult();
                            String st = status(r);
                            L.i("handle " + shortUrl(u) + " => " + st);
                            if (FIX_404 && is404(r)) {
                                Object fixed = serve(u);
                                if (fixed != null) {
                                    p.setResult(fixed);
                                    L.i("  ★ 404 回填成功: " + shortUrl(u));
                                }
                            }
                        }
                    });
        } catch (Throwable t) { L.e("hook handle", t); }

        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(RESPROXY, cl), "shouldInterceptRequest",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            String u = null;
                            for (Object a : p.args) if (a instanceof String) u = (String) a;
                            Object r = p.getResult();
                            String st = status(r);
                            L.i("< " + shortUrl(u) + " => " + st);
                            if (FIX_404 && is404(r) && u != null) {
                                Object fixed = serve(u);
                                if (fixed != null) {
                                    p.setResult(fixed);
                                    L.i("  ★ 404 回填成功: " + shortUrl(u));
                                }
                            }
                        }
                    });
        } catch (Throwable t) { L.e("hook shouldInterceptRequest", t); }
    }

    // ---------------------------------------------------------------
    private void hookBeginProcess(ClassLoader cl) {
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(RESPROXY, cl), "BeginProcessResRequest",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            L.i("BeginProcess idx=" + p.args[0] + " path=" + p.args[1]
                                    + " => " + p.getResult());
                        }
                    });
        } catch (Throwable t) { L.e("hook BeginProcess", t); }
    }

    // =============================================================
    //  404 回填：从 assets / rescache 找同名文件
    // =============================================================
    private static Object serve(String url) {
        if (url == null || CTX == null) return null;
        String path = null;
        int i = url.indexOf("://");
        if (i > 0) {
            String rest = url.substring(i + 3);
            int slash = rest.indexOf('/');
            if (slash >= 0) {
                String afterHost = rest.substring(slash + 1);   // app100/index.html
                int s2 = afterHost.indexOf('/');
                path = s2 >= 0 ? afterHost.substring(s2 + 1) : afterHost;
            }
        }
        if (path == null || path.isEmpty()) return null;
        if (path.contains("?")) path = path.substring(0, path.indexOf('?'));
        if (path.contains("../")) return null;

        String idx = "";
        try {
            String rest = url.substring(url.indexOf("://") + 3);
            idx = rest.substring(rest.indexOf('/') + 1);
            idx = idx.substring(0, idx.indexOf('/'));
        } catch (Throwable ignore) {}

        // 候选来源
        String[] assetPaths = {
                "www/" + path,
                path,
        };
        for (String ap : assetPaths) {
            try {
                InputStream is = CTX.getAssets().open(ap);
                byte[] b = readAll(is);
                L.i("  回填来源 assets/" + ap + " (" + b.length + "B)");
                return resp(mime(path), 200, b);
            } catch (Throwable ignore) {}
        }

        String[] dirs = {
                "rescache/" + idx + "/" + path,
                "rescache/" + path,
        };
        for (String rel : dirs) {
            File[] roots = { CTX.getFilesDir(), CTX.getExternalFilesDir(null), CTX.getCacheDir() };
            for (File root : roots) {
                if (root == null) continue;
                File f = new File(root, rel);
                if (f.exists() && f.isFile()) {
                    try {
                        byte[] b = readAll(new FileInputStream(f));
                        L.i("  回填来源 " + f.getAbsolutePath() + " (" + b.length + "B)");
                        return resp(mime(path), 200, b);
                    } catch (Throwable ignore) {}
                }
            }
        }
        L.i("  回填失败，无本地文件: " + path);
        return null;
    }

    private static byte[] readAll(InputStream is) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        try { is.close(); } catch (Throwable ignore) {}
        return bos.toByteArray();
    }

    private static WebResourceResponse resp(String mime, int code, byte[] data) {
        Map<String, String> h = new HashMap<>();
        h.put("Access-Control-Allow-Origin", "*");
        h.put("Cache-Control", "no-store");
        return new WebResourceResponse(mime, "UTF-8", code, "OK", h,
                new ByteArrayInputStream(data));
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

    // =============================================================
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
            } catch (Throwable ignore) {}
            Object mime = null;
            try { mime = XposedHelpers.callMethod(r, "getMimeType"); } catch (Throwable ignore) {}
            return code + " " + reason + " [" + mime + "]";
        } catch (Throwable t) {
            return r.getClass().getSimpleName();
        }
    }

    private static boolean is404(Object r) {
        if (r == null) return false;
        try {
            Field f = WebResourceResponse.class.getDeclaredField("mStatusCode");
            f.setAccessible(true);
            Object c = f.get(r);
            return (c instanceof Integer) && ((Integer) c) >= 400;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String shortUrl(String u) {
        if (u == null) return "null";
        String s = u.replace("https://localhost/", "/");
        return s.length() > 55 ? s.substring(0, 55) + "…" : s;
    }
}
