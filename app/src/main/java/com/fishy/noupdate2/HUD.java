package com.fishy.noupdate2;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

public final class HUD {

    private static final int MAX = 1500;
    private static final String TAG = "fish_hud_panel";
    private static final String TAG_BALL = "fish_hud_ball";

    private static final ArrayList<String> BUF = new ArrayList<>();
    private static final SimpleDateFormat F = new SimpleDateFormat("HH:mm:ss", Locale.US);
    private static final Handler H = new Handler(Looper.getMainLooper());

    private static Activity ACT;
    private static LinearLayout PANEL;
    private static TextView BALL;
    private static TextView TEXT;
    private static ScrollView SCROLL;
    private static boolean LOOP;

    public static void add(final String s) {
        if (s == null) return;
        final String line = F.format(new Date()) + "  " + s;
        synchronized (BUF) {
            BUF.add(line);
            while (BUF.size() > MAX) BUF.remove(0);
        }
        H.post(new Runnable() { @Override public void run() { render(); } });
    }

    public static void attach(Activity a) {
        if (a == null) return;
        ACT = a;
        H.post(new Runnable() {
            @Override public void run() {
                try { build(); } catch (Throwable t) { add("HUD.fail " + t); }
            }
        });
    }

    /** 不依赖任何 hook 的挂载方式：轮询 ActivityThread.mActivities */
    public static synchronized void startLoop() {
        if (LOOP) return;
        LOOP = true;
        H.postDelayed(new Runnable() {
            int n = 0;
            @Override public void run() {
                n++;
                try {
                    Activity a = top();
                    if (a != null) attach(a);
                } catch (Throwable ignore) {}
                if (n < 200) H.postDelayed(this, 250);
            }
        }, 200);
    }

    private static Activity top() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object cur = at.getMethod("currentActivityThread").invoke(null);
            java.lang.reflect.Field fm = at.getDeclaredField("mActivities");
            fm.setAccessible(true);
            Object mapObj = fm.get(cur);
            if (!(mapObj instanceof java.util.Map)) return null;
            Activity best = null;
            for (Object rec : ((java.util.Map<?, ?>) mapObj).values()) {
                try {
                    java.lang.reflect.Field fa = rec.getClass().getDeclaredField("activity");
                    fa.setAccessible(true);
                    Object a = fa.get(rec);
                    if (a instanceof Activity) {
                        Activity act = (Activity) a;
                        if (!act.isFinishing()) best = act;
                    }
                } catch (Throwable ignore) {}
            }
            return best;
        } catch (Throwable t) { return null; }
    }

    private static int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                ACT.getResources().getDisplayMetrics());
    }

    private static void build() {
        Activity a = ACT;
        if (a == null) return;
        ViewGroup root = (ViewGroup) a.getWindow().getDecorView();
        if (root == null) return;
        if (root.findViewWithTag(TAG) != null) { render(); return; }

        LinearLayout panel = new LinearLayout(a);
        panel.setTag(TAG);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(new ColorDrawable(0xEE0A0E12));
        panel.setPadding(dp(8), dp(6), dp(8), dp(6));
        panel.setElevation(dp(16));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                dp(320), dp(260), Gravity.TOP | Gravity.END);
        lp.topMargin = dp(44);
        lp.rightMargin = dp(4);
        panel.setLayoutParams(lp);

        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(a);
        title.setText("鱼の日志");
        title.setTextColor(0xFF7FD4FF);
        title.setTextSize(13);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        bar.addView(mkBtn(a, "复制", new View.OnClickListener() {
            @Override public void onClick(View v) { copyAll(v.getContext()); }
        }));
        bar.addView(mkBtn(a, "清空", new View.OnClickListener() {
            @Override public void onClick(View v) {
                synchronized (BUF) { BUF.clear(); }
                render();
            }
        }));
        bar.addView(mkBtn(a, "收", new View.OnClickListener() {
            @Override public void onClick(View v) { collapse(true); }
        }));

        final View dragT = panel;
        bar.setOnTouchListener(new View.OnTouchListener() {
            float sx, sy, ox, oy;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = e.getRawX(); sy = e.getRawY();
                        ox = dragT.getX(); oy = dragT.getY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        dragT.setX(ox + (e.getRawX() - sx));
                        dragT.setY(oy + (e.getRawY() - sy));
                        return true;
                }
                return false;
            }
        });
        panel.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(30)));

        SCROLL = new ScrollView(a);
        TEXT = new TextView(a);
        TEXT.setTextColor(0xFFDCE8F0);
        TEXT.setTextSize(9.5f);
        TEXT.setTypeface(Typeface.MONOSPACE);
        TEXT.setTextIsSelectable(true);
        SCROLL.addView(TEXT);
        panel.addView(SCROLL, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView ball = new TextView(a);
        ball.setTag(TAG_BALL);
        ball.setText("鱼");
        ball.setTextSize(13);
        ball.setTextColor(0xFF7FD4FF);
        ball.setGravity(Gravity.CENTER);
        ball.setBackground(new ColorDrawable(0xEE0A0E12));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.TOP | Gravity.END);
        blp.topMargin = dp(44);
        blp.rightMargin = dp(4);
        ball.setLayoutParams(blp);
        ball.setVisibility(View.GONE);
        ball.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { collapse(false); }
        });

        root.addView(panel);
        root.addView(ball);
        PANEL = panel;
        BALL = ball;
        render();
    }

    private static Button mkBtn(Context c, String t, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(t);
        b.setTextSize(10);
        b.setAllCaps(false);
        b.setTextColor(0xFFB8E0FF);
        b.setBackground(new ColorDrawable(0x33FFFFFF));
        b.setPadding(dp(9), 0, dp(9), 0);
        b.setMinWidth(0); b.setMinHeight(0);
        b.setMinimumWidth(0); b.setMinimumHeight(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(26));
        lp.leftMargin = dp(4);
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    private static void collapse(boolean on) {
        if (PANEL != null) PANEL.setVisibility(on ? View.GONE : View.VISIBLE);
        if (BALL != null) BALL.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    private static void render() {
        if (TEXT == null) return;
        StringBuilder sb = new StringBuilder();
        synchronized (BUF) {
            int start = Math.max(0, BUF.size() - 500);
            for (int i = start; i < BUF.size(); i++) sb.append(BUF.get(i)).append('\n');
        }
        TEXT.setText(sb.toString());
        final ScrollView sc = SCROLL;
        if (sc != null) sc.post(new Runnable() {
            @Override public void run() { sc.fullScroll(View.FOCUS_DOWN); }
        });
    }

    private static void copyAll(Context ctx) {
        StringBuilder sb = new StringBuilder();
        int n;
        synchronized (BUF) {
            n = BUF.size();
            for (String s : BUF) sb.append(s).append('\n');
        }
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("fish", sb.toString()));
            Toast.makeText(ctx, "已复制 " + n + " 行", Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Toast.makeText(ctx, "复制失败", Toast.LENGTH_SHORT).show();
        }
    }
}
