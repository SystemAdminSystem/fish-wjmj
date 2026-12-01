package com.fishy.noupdate2;

import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

import java.net.InetAddress;
import java.net.UnknownHostException;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 让游戏彻底以为"手机没有联网 / WiFi 已断"。
 *
 * 禁联网权限无效的原因：权限只拦真实流量，游戏查的是 ConnectivityManager 的状态，
 * 状态仍然是"已连接"，所以它会一直等 CDN 响应 -> 转圈。
 *
 * 这里从四个层面伪装：
 *   1. ConnectivityManager  -> 无活动网络
 *   2. WifiManager          -> WiFi 已关闭 / 未连接
 *   3. Cordova NetworkManager -> "none"
 *   4. DNS                  -> CDN 域名立刻 UnknownHostException（不等超时）
 *
 * 注意：localhost / 127.x 放行，否则 WebView 加载本地资源会失败。
 */
final class Net {

    /** 只拦这几个 CDN 主域，不影响其它（含 localhost） */
    private static final String[] KILL_HOSTS = {
            "xingchihuyu",
            "173funny",
            "resproxy.",
    };

    static void install(ClassLoader cl) {
        connect();
        wifi();
        dns();
        cordova(cl);
        L.i("Net: 已伪装为「无网络 / WiFi 断开」");
    }

    // =============================================================
    private static void connect() {
        Class<?> cm = ConnectivityManager.class;

        try {
            XposedBridge.hookAllMethods(cm, "getActiveNetworkInfo", new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam p) { return null; }
            });
        } catch (Throwable t) { }

        try {
            XposedBridge.hookAllMethods(cm, "getAllNetworkInfo", new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam p) {
                    return new NetworkInfo[0];
                }
            });
        } catch (Throwable t) { }

        try {
            XposedBridge.hookAllMethods(cm, "getNetworkInfo", new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam p) { return null; }
            });
        } catch (Throwable t) { }

        try {
            XposedBridge.hookAllMethods(cm, "getActiveNetwork", new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam p) { return null; }
            });
        } catch (Throwable t) { }

        try {
            XposedBridge.hookAllMethods(cm, "getNetworkCapabilities", new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam p) { return null; }
            });
        } catch (Throwable t) { }

        try {
            XposedBridge.hookAllMethods(cm, "getAllNetworks", new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam p) {
                    return new Network[0];
                }
            });
        } catch (Throwable t) { }

        try {
            XposedBridge.hookAllMethods(cm, "isActiveNetworkMetered", new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam p) { return false; }
            });
        } catch (Throwable t) { }

        try {
            XposedBridge.hookAllMethods(cm, "isDefaultNetworkActive", new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam p) { return false; }
            });
        } catch (Throwable t) { }

        L.i("Net: ConnectivityManager -> 无网络");
    }

    // =============================================================
    private static void wifi() {
        Class<?> wm = WifiManager.class;

        try {
            XposedBridge.hookAllMethods(wm, "isWifiEnabled", new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam p) { return false; }
            });
        } catch (Throwable t) { }

        try {
            XposedBridge.hookAllMethods(wm, "getWifiState", new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam p) {
                    return WifiManager.WIFI_STATE_DISABLED;
                }
            });
        } catch (Throwable t) { }

        try {
            XposedBridge.hookAllMethods(wm, "getConnectionInfo", new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam p) {
                    try {
                        Object info = XposedHelpers.newInstance(WifiInfo.class);
                        XposedHelpers.setIntField(info, "mNetworkId", -1);
                        return info;
                    } catch (Throwable t) {
                        return null;
                    }
                }
            });
        } catch (Throwable t) { }

        L.i("Net: WifiManager -> 已关闭");
    }

    // =============================================================
    private static void dns() {
        try {
            XposedBridge.hookAllMethods(InetAddress.class, "getAllByName", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    String host = null;
                    try { host = String.valueOf(p.args[0]); } catch (Throwable t) { return; }
                    if (kill(host)) {
                        L.i("Net: 断 DNS " + host);
                        p.setThrowable(new UnknownHostException(host));
                    }
                }
            });
        } catch (Throwable t) { }

        try {
            XposedBridge.hookAllMethods(InetAddress.class, "getByName", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    String host = null;
                    try { host = String.valueOf(p.args[0]); } catch (Throwable t) { return; }
                    if (kill(host)) p.setThrowable(new UnknownHostException(host));
                }
            });
        } catch (Throwable t) { }

        L.i("Net: DNS -> CDN 域名直接解析失败");
    }

    private static boolean kill(String host) {
        if (host == null) return false;
        String h = host.toLowerCase();
        if (h.equals("localhost") || h.equals("::1") || h.startsWith("127.")) return false;
        for (String k : KILL_HOSTS) {
            if (h.contains(k)) return true;
        }
        return false;
    }

    // =============================================================
    private static void cordova(ClassLoader cl) {
        try {
            Class<?> nm = XposedHelpers.findClassIfExists(
                    "org.apache.cordova.networkinformation.NetworkManager", cl);
            if (nm == null) return;
            XposedBridge.hookAllMethods(nm, "getNetworkStatus", new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam p) {
                    return "none";
                }
            });
            L.i("Net: Cordova network-information -> none");
        } catch (Throwable t) { }
    }
}
