package com.fishy.noupdate2;

import android.content.Context;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 无间梦境 (com.funnygames.escape.wjmj) resproxy 更新检测绕过
 *
 * 真实链路（由 classes4.dex 反编译确认）：
 *
 *   assets/www/index.html
 *     cordova.plugins.resproxy.detectUpdate(idxName, cb)
 *       -> ResProxy.execute("detectUpdate", args, callbackContext)
 *       -> ResProxy.DetectUpdate(String, DetectUpdateCallback)     [native stub]
 *       -> ResProxy.NativeDetectUpdate(...)                        [JNI]
 *       -> DetectUpdateCallback.Run(int bytesDownload, int flags)   [abstract, native 实现]
 *          ^ 这里不能 hook：JNI 已注册函数指针，绕过 Java 分派
 *       -> ResProxy$$ExternalSyntheticLambda0.Run(II)
 *          0x0000 if-nez v7, +7         <- bytesDownload != 0 就跳去下载
 *          0x0004 iget-object m_loadedIndexes
 *          0x0008 Set.add(idxName)
 *          0x000e StringBuilder("https://localhost/" + idxName + "/")
 *          0x005c PluginResult(Status, baseUrl).sendPluginResult()
 *       -> ResProxy.lambda$execute$0$...(String, CallbackContext, int, int)
 *
 * 结论：Lambda0.Run 的 args[0] 就是 bytesDownload，
 *       改成 0 -> 走"已是最新、直接使用本地 https://localhost/<idx>/"分支。
 */
public class Hook implements IXposedHookLoadPackage {

    static final String GAME = "com.funnygames.escape.wjmj";
    static final String CLS_LAMBDA0 =
            "com.nowheregames.resproxy.ResProxy$$ExternalSyntheticLambda0";
    static final String CLS_RESPROXY =
            "com.nowheregames.resproxy.ResProxy";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!GAME.equals(lp.packageName)) return;

        final ClassLoader cl = lp.classLoader;
        L.i("=== loaded into " + lp.packageName + " pid=" + android.os.Process.myPid());

        try {
            XposedHelpers.findAndHookMethod("android.app.Application", cl, "attach",
                    Context.class, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            L.init((Context) p.args[0]);
                            L.i("context ready");
                        }
                    });
        } catch (Throwable t) { L.e("attach", t); }

        // 主攻点
        hookLambda0(cl);
        // 内层兜底（同一份 int 会再传一次）
        hookInner(cl);
        // 调试：把每次 cordova exec 的动作打出来
        hookExecute(cl);

        L.i("hooks installed");
    }

    /** ★ 核心：Lambda0.Run(int bytesDownload, int flags) */
    private void hookLambda0(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClass(CLS_LAMBDA0, cl);
            XposedBridge.hookAllMethods(c, "Run", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        int orig = ((Number) p.args[0]).intValue();
                        int flags = ((Number) p.args[1]).intValue();
                        L.i("Lambda0.Run bytes=" + orig + " flags=" + flags);
                        if (orig != 0) {
                            L.i("  >>> 强制改为 0（已是最新，用本地资源）");
                        }
                        p.args[0] = 0;
                    } catch (Throwable t) { L.e("lambda0 body", t); }
                }
            });
            L.i("hooked " + CLS_LAMBDA0 + ".Run");
        } catch (Throwable t) { L.e("hook Lambda0", t); }
    }

    /** 内层 lambda：args = [idxName, CallbackContext, bytesDownload, flags] */
    private void hookInner(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClass(CLS_RESPROXY, cl);
            XposedBridge.hookAllMethods(c,
                    "lambda$execute$0$com-nowheregames-resproxy-ResProxy",
                    new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            try {
                                if (p.args.length >= 3) {
                                    int v = ((Number) p.args[2]).intValue();
                                    L.i("inner lambda idx=" + p.args[0] + " bytes=" + v);
                                    p.args[2] = 0;
                                }
                            } catch (Throwable t) {}
                        }
                    });
            L.i("hooked inner lambda");
        } catch (Throwable t) { L.e("hook inner", t); }
    }

    /** 只做日志：把 cordova 收到的 action 和参数打出来，便于确认关卡检测走的是哪条 */
    private void hookExecute(ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClass(CLS_RESPROXY, cl);
            XposedBridge.hookAllMethods(c, "execute", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        L.i("exec action=" + p.args[0] + " args=" + p.args[1]);
                    } catch (Throwable t) {}
                }
            });
            L.i("hooked execute (log only)");
        } catch (Throwable t) { L.e("hook execute", t); }
    }
}
