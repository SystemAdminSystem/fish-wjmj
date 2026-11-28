package com.fishy.noupdate2;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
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

/**
 * 应用内悬浮面板。
 * 直接 addView 到 Activity 的 decorView，属于游戏自己的窗口，
 * 不需要 SYSTEM_ALERT_WINDOW，不需要 root，不需要任何权限。
 *
 * 功能：滚动查看、拖动、复制全部到剪贴板、清空、收起成小球。
 */
public final class HUD {

    private static final int MAX = 800;
    private static final ArrayList<String> BUF = new ArrayList<>();
    private static final SimpleDateFormat F = new SimpleDateFormat("HH:mm:ss", Locale.US);

    private static Activity ACT;
    private static View PANEL;
    private static View BALL;
    private static TextView TEXT;
    private static ScrollView SCROLL;
    private static boolean COLLAPSED;
    private static boolean ATTACHED;
    private static Handler H;

    // ---------------------------------------------------------------
    public static void add(String s) {
        if (s == null) return;
        final String line = F.format(new Date()) + " " + s;
        synchronized (BUF) {
            BUF.add(line);
            while (BUF.size() > MAX) BUF.remove(0);
        }
        if (H != null) {
            H.post(new Runnable() {
                @Override public void run() { render(); }
            });
        }
    }

    // ---------------------------------------------------------------
    public static void attach(final Activity a) {
        if (a == null) return;
        if (H == null) H = new Handler(Looper.getMainLooper());
        ACT = a;
        if (ATTACHED) { render(); return; }
        ATTACHED = true;
        H.post(new Runnable() {
            @Override public void run() {
                try { build(a); } catch (Throwable t) { ATTACHED = false; }
            }
        });
    }

    // ---------------------------------------------------------------
    private static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics());
    }

    private static void build(Activity a) {
        ViewGroup root = (ViewGroup) a.getWindow().getDecorView();
        final Context ctx = a;

        // ---------- 主体的悬浮面板 ----------
        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(new ColorDrawable(0xE6101418));
        panel.setPadding(dp(ctx, 8), dp(ctx, 6), dp(ctx, 8), dp(ctx, 6));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                dp(ctx, 300), dp(ctx, 230), Gravity.TOP | Gravity.END);
        lp.topMargin = dp(ctx, 60);
        lp.rightMargin = dp(ctx, 8);
        panel.setLayoutParams(lp);
        panel.setElevation(dp(ctx, 12));

        // ---------- 标题栏（拖动把手） ----------
        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(ctx);
        title.setText("鱼の日志");
        title.setTextColor(0xFF7FD4FF);
        title.setTextSize(13);
        title.setPadding(dp(ctx, 2), 0, 0, 0);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bar.addView(title, tlp);

        bar.addView(mkBtn(ctx, "复制", new View.OnClickListener() {
            @Override public void onClick(View v) { copyAll(v.getContext()); }
        }));
        bar.addView(mkBtn(ctx, "清空", new View.OnClickListener() {
            @Override public void onClick(View v) {
                synchronized (BUF) { BUF.clear(); }
                render();
            }
        }));
        bar.addView(mkBtn(ctx, "收", new View.OnClickListener() {
            @Override public void onClick(View v) { collapse(true); }
        }));
        panel.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---------- 日志区 ----------
        SCROLL = new ScrollView(ctx);
        SCROLL.setVerticalScrollBarEnabled(true);
        TEXT = new TextView(ctx);
        TEXT.setTextColor(0xFFD8E4EC);
        TEXT.setTextSize(10);
        TEXT.setTypeface(android.graphics.Typeface.MONOSPACE);
        TEXT.setTextIsSelectable(true);
        TEXT.setMovementMethod(new ScrollingMovementMethod());
        SCROLL.addView(TEXT, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(SCROLL, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---------- 拖动 ----------
        View.OnTouchListener drag = new View.OnTouchListener() {
            float sx, sy, ox, oy;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        sx = e.getRawX(); sy = e.getRawY();
                        ox = v.getX(); oy = v.getY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        ((View) v.getParent()).setX(ox + (e.getRawX() - sx));
                        ((View) v.getParent()).setY(oy + (e.getRawY() - sy));
                        return true;
                }
                return false;
            }
        };
        bar.setOnTouchListener(drag);

        // ---------- 收起后的小球 ----------
        TextView ball = new TextView(ctx);
        ball.setText("鱼");
        ball.setTextSize(13);
        ball.setTextColor(0xFF7FD4FF);
        ball.setGravity(Gravity.CENTER);
        ball.setBackground(new ColorDrawable(0xE6101418));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                dp(ctx, 40), dp(ctx, 40), Gravity.TOP | Gravity.END);
        blp.topMargin = dp(ctx, 60);
        blp.rightMargin = dp(ctx, 8);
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

    private static Button mkBtn(Context ctx, String t, View.OnClickListener l) {
        Button b = new Button(ctx);
        b.setText(t);
        b.setTextSize(10);
        b.setAllCaps(false);
        b.setTextColor(0xFFB8E0FF);
        b.setBackground(new ColorDrawable(0x22FFFFFF));
        b.setPadding(dp(ctx, 8), 0, dp(ctx, 8), 0);
        b.setMinWidth(0);
        b.setMinHeight(0);
        b.setMinimumWidth(0);
        b.setMinimumHeight(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 28));
        lp.leftMargin = dp(ctx, 4);
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    private static void collapse(boolean on) {
        COLLAPSED = on;
        if (PANEL != null) PANEL.setVisibility(on ? View.GONE : View.VISIBLE);
        if (BALL != null) BALL.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    private static void render() {
        if (TEXT == null) return;
        StringBuilder sb = new StringBuilder();
        synchronized (BUF) {
            int start = Math.max(0, BUF.size() - 400);
            for (int i = start; i < BUF.size(); i++) sb.append(BUF.get(i)).append('\n');
        }
        TEXT.setText(sb.toString());
        if (SCROLL != null) {
            SCROLL.post(new Runnable() {
                @Override public void run() { SCROLL.fullScroll(View.FOCUS_DOWN); }
            });
        }
    }

    private static void copyAll(Context ctx) {
        StringBuilder sb = new StringBuilder();
        synchronized (BUF) {
            for (String s : BUF) sb.append(s).append('\n');
        }
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("fish", sb.toString()));
            Toast.makeText(ctx, "已复制 " + BUF.size() + " 行", Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Toast.makeText(ctx, "复制失败", Toast.LENGTH_SHORT).show();
        }
    }
}
