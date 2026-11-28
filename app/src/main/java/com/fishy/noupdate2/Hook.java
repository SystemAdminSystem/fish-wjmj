package com.fishy.noupdate2;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import android.webkit.WebResourceResponse;

import java.lang.reflect.Field;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 无间梦境 (com.funnygames.escape.wjmj) resproxy 更新检测绕过 + 屏上诊断
 *
 * 引擎实测：Cordova WebView，启动页是 assets/www/index.html
 * 资源层是自研 resproxy（libresproxy.so），与"版本号"无关。
 *
 * 链路（classes4.dex）：
 *   detectUpdate(idx, cb)
 *     -> ResProxy.execute("detectUpdate", args, cb)
 *     -> ResProxy.DetectUpdate(String, DetectUpdateCallback)   [native stub, code=0]
 *     -> NativeDetectUpdate                                     [JNI]
 *     -> DetectUpdateCallback.Run(int,int)                      抽象+JNI函数指针，hook 无效
 *     -> ResProxy$$ExternalSyntheticLambda0.Run(II)   ← 唯一有效拦截点
 *          f$0=ResProxy  f$1=idxName  f$2=CallbackContext
 *          if-nez bytesDownload -> Set.add(idx) ; baseUrl="https://localhost/"+idx+"/"
 *     -> lambda$execute$0$...(String, CallbackContext, int, int)
 *     -> WebView 加载 https://localhost/app100/index.html
 *     -> ResProxy.shouldInterceptRequest(...)
 *          s_instance==null -> "resproxy not ready yet"
 *          BeginProcessResRequest()==false -> "file not found" (404)
 */
public class Hook implements IXposedHookLoadPackage {

    static final String GAME = "com.funnygames.escape.wjmj";
    static final String LAMBDA0 = "com.nowheregames.resproxy.ResProxy$$ExternalSyntheticLambda0";
    static final String RESPROXY = "com.nowheregames.resproxy.ResProxy";

    /** true = 把 bytesDownload 钉成 0；false = 只观察 */
    static final boolean FORCE_ZERO = true;

    static Context CTX;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!GAME.equals(lp.packageName)) return;
        final ClassLoader cl = lp.classLoader;

        // ---- 1. 尽早拿到 Context，挂 Activity 生命周期，建悬浮面板 ----
        try {
            XposedHelpers.findAndHookMethod(Application.class, "attach", Context.class,
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            CTX = (Context) p.args[0];
                            L.bind(CTX);
                            XposedHelpers.findAndHookMethod(Application.class,
                                    "registerActivityLifecycleCallbacks", cl,
                                    Application.ActivityLifecycleCallbacks.class,
                                    new XC_MethodHook() {
                                        @Override protected void beforeHookedMethod(MethodHookParam q) {
                                            final Application.ActivityLifecycleCallbacks orig =
                                                    (Application.ActivityLifecycleCallbacks) q.args[0];
                                            q.args[0] = new Application.ActivityLifecycleCallbacks() {
                                                public void onActivityCreated(Activity a, Bundle b) {
                                                    orig.onActivityCreated(a, b);
                                                    L.h("ActivityCreated " + a.getClass().getSimpleName());
                                                    HUD.attach(a);
                                                }
                                                public void onActivityStarted(Activity a) {
                                                    orig.onActivityStarted(a); HUD.attach(a);
                                                }
                                                public void onActivityResumed(Activity a) {
                                                    orig.onActivityResumed(a); HUD.attach(a);
                                                }
                                                public void onActivityPaused(Activity a) { orig.onActivityPaused(a); }
                                                public void onActivityStopped(Activity a) { orig.onActivityStopped(a); }
                                                public void onActivitySaveInstanceState(Activity a, Bundle b) { orig.onActivitySaveInstanceState(a, b); }
                                                public void onActivityDestroyed(Activity a) { orig.onActivityDestroyed(a); }
                                            };
                                        }
                                    });
                            L.i("lifecycle hooked");
                        }
                    });
        } catch (Throwable t) { L.e("attach", t); }

        // 有些包 Application 走 attachBaseContext，再兜一层
        try {
            XposedHelpers.findAndHookMethod(Application.class, "attachBaseContext", Context.class,
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            if (CTX == null) { CTX = (Context) p.args[0]; L.bind(CTX); }
                        }
                    });
        } catch (Throwable t) {}

        hookExecute(cl);
        hookLambda0(cl);
        hookStart(cl);
        hookIntercept(cl);
        hookBeginProcess(cl);

        L.i("hooks installed FORCE_ZERO=" + FORCE_ZERO);
    }

    // ---------------- 每个 cordova action ----------------
    private void hookExecute(ClassLoader cl) {
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(RESPROXY, cl), "execute",
                    new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            L.h("> exec " + p.args[0] + " " + p.args[1]);
                        }
                    });
            L.h("hook execute ok");
        } catch (Throwable t) { L.e("hook execute", t); }
    }

    // ---------------- 核心点 ----------------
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
                            L.h("Detect " + idx + " bytes=0 (已最新)");
                        } else {
                            L.h("Detect " + idx + " bytes=" + bytes + " flags=" + flags
                                    + (FORCE_ZERO ? "  ->0" : ""));
                            if (FORCE_ZERO) p.args[0] = 0;
                        }
                    } catch (Throwable t) { L.e("lambda0", t); }
                }
            });
            L.h("hook Lambda0 ok");
        } catch (Throwable t) { L.e("hook Lambda0", t); }
    }

    // ---------------- Start / NativeStart ----------------
    private void hookStart(ClassLoader cl) {
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(RESPROXY, cl), "Start",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            L.h("Start -> " + p.getResult() + " region=" + p.args[1]
                                    + " realm=" + p.args[2]);
                        }
                    });
        } catch (Throwable t) { L.e("hook Start", t); }
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(RESPROXY, cl), "NativeStart",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            L.h("NativeStart -> " + p.getResult());
                        }
                    });
        } catch (Throwable t) {}
    }

    // ---------------- WebView 拦截 ----------------
    private void hookIntercept(ClassLoader cl) {
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(RESPROXY, cl), "shouldInterceptRequest",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            L.h("< " + shortUrl(String.valueOf(p.args[2])) + " => " + describe(p.getResult()));
                        }
                    });
        } catch (Throwable t) { L.e("hook intercept", t); }

        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(RESPROXY, cl), "handle",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            L.h("handle " + shortUrl(String.valueOf(p.args[0])) + " => " + describe(p.getResult()));
                        }
                    });
        } catch (Throwable t) {}
    }

    // ---------------- 本地资源命中判断 ----------------
    private void hookBeginProcess(ClassLoader cl) {
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass(RESPROXY, cl), "BeginProcessResRequest",
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            L.h("BeginProcess idx=" + p.args[0] + " path=" + p.args[1]
                                    + " => " + p.getResult());
                        }
                    });
        } catch (Throwable t) { L.e("hook BeginProcess", t); }
    }

    private static String shortUrl(String u) {
        if (u == null) return "null";
        String s = u.replace("https://localhost/", "/");
        return s.length() > 60 ? s.substring(0, 60) + "…" : s;
    }

    private static String describe(Object r) {
        if (r == null) return "null";
        try {
            Field f = WebResourceResponse.class.getDeclaredField("mStatusCode");
            f.setAccessible(true);
            Object code = f.get(r);
            Field f2 = WebResourceResponse.class.getDeclaredField("mReasonPhrase");
            f2.setAccessible(true);
            return code + " " + f2.get(r);
        } catch (Throwable t) {
            return r.getClass().getSimpleName();
        }
    }
}
