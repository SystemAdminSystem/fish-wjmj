package com.fishy.noupdate2;

import android.net.ConnectivityManager;
import android.net.Network;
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
 * 伪装成"手机没有联网 / WiFi 已断开"。
 * 效果等同于用户手动关闭 WiFi —— 实测这个状态下游戏能正常进入。
 *
 * 为什么禁联网权限没用：权限只拦真实流量，
 * 游戏查的是 ConnectivityManager 的状态，状态仍然是"已连接"，
 * 所以它会一直等 CDN 响应 -> 转圈。
 */
final class Net {

    /** 拦这些域名的 DNS；localhost / 127.x 放行，否则 WebView 加载本地资源会失败 */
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

    // -------------------------------------------------------------
    private static void connect() {
        Class<?> cm = ConnectivityManager.class;

        rep(cm, "getActiveNetworkInfo", null);
        rep(cm, "getNetworkInfo", null);
        rep(cm, "getActiveNetwork", null);
        rep(cm, "getNetworkCapabilities", null);
        rep(cm, "getAllNetworkInfo", new NetworkInfo[0]);
        rep(cm, "getAllNetworks", new Network[0]);
        rep(cm, "isActiveNetworkMetered", Boolean.FALSE);
        rep(cm, "isDefaultNetworkActive", Boolean.FALSE);

        L.i("Net: ConnectivityManager -> 无网络");
    }

    // -------------------------------------------------------------
    private static void wifi() {
        Class<?> wm = WifiManager.class;

        rep(wm, "isWifiEnabled", Boolean.FALSE);
        rep(wm, "getWifiState", WifiManager.WIFI_STATE_DISABLED);

        try {
            XposedBridge.hookAllMethods(wm, "getConnectionInfo", new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam p) {
                    try {
                        Object info = XposedHelpers.newInstance(WifiInfo.class);
                        XposedHelpers.setIntField(info, "mNetworkId", -1);
                        return info;
                    } catch (Throwable t) { return null; }
                }
            });
        } catch (Throwable t) { }

        L.i("Net: WifiManager -> 已关闭");
    }

    // -------------------------------------------------------------
    private static void dns() {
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

        XposedBridge.hookAllMethods(InetAddress.class, "getByName", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                String host = null;
                try { host = String.valueOf(p.args[0]); } catch (Throwable t) { return; }
                if (kill(host)) p.setThrowable(new UnknownHostException(host));
            }
        });

        L.i("Net: DNS -> CDN 域名直接解析失败");
    }

    private static boolean kill(String host) {
        if (host == null) return false;
        String h = host.toLowerCase();
        if (h.equals("localhost") || h.equals("::1") || h.startsWith("127.")) return false;
        for (String k : KILL_HOSTS) if (h.contains(k)) return true;
        return false;
    }

    // -------------------------------------------------------------
    private static void cordova(ClassLoader cl) {
        try {
            Class<?> nm = XposedHelpers.findClassIfExists(
                    "org.apache.cordova.networkinformation.NetworkManager", cl);
            if (nm == null) { L.i("Net: 未找到 NetworkManager"); return; }
            XposedBridge.hookAllMethods(nm, "getNetworkStatus", new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam p) { return "none"; }
            });
            L.i("Net: Cordova network -> none");
        } catch (Throwable t) { }
    }

    // -------------------------------------------------------------
    private static void rep(Class<?> cls, String name, Object ret) {
        try {
            XposedBridge.hookAllMethods(cls, name, new XC_MethodReplacement() {
                @Override protected Object replaceHookedMethod(MethodHookParam p) { return ret; }
            });
        } catch (Throwable t) { }
    }
}
