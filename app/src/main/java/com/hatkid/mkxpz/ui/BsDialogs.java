package com.hatkid.mkxpz.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.hatkid.mkxpz.AppPaths;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Unified Material Design 3 dialogs (RU / EN) with real Steam achievement icons.
 */
public final class BsDialogs
{
    private static final int BG_CARD        = 0xFF1A1013;
    private static final int BG_ROW         = 0xFF231519;
    private static final int BG_TONAL       = 0xFF2B161B;
    private static final int STROKE_SUBTLE  = 0xFF4A2029;
    private static final int MILK_PRIMARY   = 0xFFC22942;
    private static final int ON_MILK        = 0xFFFAF2F3;
    private static final int TEXT_PRIMARY   = 0xFFF3E9EB;
    private static final int TEXT_SECONDARY = 0xFFA88E93;

    private static List<String[]> sAchCache;

    private BsDialogs() {}

    /** Returns {id, ruName, ruDesc, enName, enDesc} loaded from assets/ach_icons/ach_meta.json. */
    public static List<String[]> getAchList(Context ctx)
    {
        if (sAchCache != null) return sAchCache;
        List<String[]> list = new ArrayList<>();
        try (InputStream in = ctx.getAssets().open("ach_icons/ach_meta.json")) {
            byte[] buf = new byte[4096];
            java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
            int n;
            while ((n = in.read(buf)) > 0) baos.write(buf, 0, n);
            JSONArray arr = new JSONArray(baos.toString("UTF-8"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                list.add(new String[] {
                    o.optString("id", ""),
                    o.optString("ru_name", ""),
                    o.optString("ru_desc", ""),
                    o.optString("en_name", ""),
                    o.optString("en_desc", "")
                });
            }
        } catch (Exception ignored) {}
        sAchCache = list;
        return list;
    }

    public static Bitmap loadIcon(Context ctx, String id)
    {
        try (InputStream in = ctx.getAssets().open("ach_icons/" + id + ".jpg")) {
            return BitmapFactory.decodeStream(in);
        } catch (Exception e) {
            return null;
        }
    }

    public static File achievementsFile(Context ctx)
    {
        return new File(AppPaths.runtime(ctx), "bs_achievements.json");
    }

    public static int countUnlocked(Context ctx)
    {
        JSONObject unlocked = readAchievements(ctx);
        int got = 0;
        for (String[] row : getAchList(ctx))
            if (unlocked.optBoolean(row[0], false)) got++;
        return got;
    }

    public static JSONObject readAchievements(Context ctx)
    {
        try {
            File f = achievementsFile(ctx);
            if (!f.isFile()) return new JSONObject();
            try (InputStream in = new FileInputStream(f)) {
                byte[] b = new byte[(int) f.length()];
                int n = 0;
                while (n < b.length) {
                    int r = in.read(b, n, b.length - n);
                    if (r < 0) break;
                    n += r;
                }
                return new JSONObject(new String(b, 0, n, "UTF-8"));
            }
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static int dp(Context ctx, int v)
    {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    private static Drawable pillBg(Context ctx, int fill, int stroke, int radiusDp, boolean ripple)
    {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fill);
        bg.setCornerRadius(dp(ctx, radiusDp));
        if (stroke != 0) bg.setStroke(Math.max(1, dp(ctx, 1)), stroke);
        if (ripple && Build.VERSION.SDK_INT >= 21) {
            int rc = (fill == MILK_PRIMARY) ? 0x33141414 : 0x26C22942;
            return new RippleDrawable(ColorStateList.valueOf(rc), bg, null);
        }
        return bg;
    }

    private static TextView txt(Context ctx, String s, float sp, int color, boolean bold)
    {
        TextView tv = new TextView(ctx);
        tv.setText(s);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private static void attachPress(View v)
    {
        v.setOnTouchListener((view, ev) -> {
            int a = ev.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN)
                view.animate().scaleX(0.95f).scaleY(0.95f).setDuration(80).start();
            else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL)
                view.animate().scaleX(1f).scaleY(1f).setDuration(110).start();
            return false;
        });
    }

    private static TextView pillBtn(Context ctx, String label, boolean primary, View.OnClickListener l)
    {
        TextView b = txt(ctx, label, 13, primary ? ON_MILK : MILK_PRIMARY, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(pillBg(ctx, primary ? MILK_PRIMARY : BG_TONAL, primary ? 0 : STROKE_SUBTLE, 20, true));
        b.setPadding(dp(ctx, 18), dp(ctx, 10), dp(ctx, 18), dp(ctx, 10));
        b.setClickable(true);
        attachPress(b);
        b.setOnClickListener(l);
        return b;
    }

    private static Dialog createBase(Context ctx, View content, int maxWidthDp)
    {
        Dialog d = new Dialog(ctx);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(content);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int sw = ctx.getResources().getDisplayMetrics().widthPixels;
            int width = Math.min(dp(ctx, maxWidthDp), (int) (sw * 0.90f));
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        content.setAlpha(0f);
        content.setScaleX(0.93f);
        content.setScaleY(0.93f);
        content.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start();
        return d;
    }

    public static void showMessage(Context ctx, String title, String message, String okLabel)
    {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(pillBg(ctx, BG_CARD, STROKE_SUBTLE, 28, false));
        int p = dp(ctx, 22);
        root.setPadding(p, p, p, dp(ctx, 18));

        root.addView(txt(ctx, title, 19, MILK_PRIMARY, true));
        TextView m = txt(ctx, message, 14, TEXT_PRIMARY, false);
        m.setLineSpacing(dp(ctx, 3), 1f);
        m.setPadding(0, dp(ctx, 12), 0, dp(ctx, 20));
        root.addView(m);

        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);

        final Dialog d = createBase(ctx, root, 400);
        actions.addView(pillBtn(ctx, okLabel, true, v -> d.dismiss()));
        root.addView(actions);
        d.show();
    }

    public static void showConfirm(Context ctx, String title, String message, String cancelLabel, String okLabel, Runnable onConfirm)
    {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(pillBg(ctx, BG_CARD, STROKE_SUBTLE, 28, false));
        int p = dp(ctx, 22);
        root.setPadding(p, p, p, dp(ctx, 18));

        root.addView(txt(ctx, title, 19, MILK_PRIMARY, true));
        TextView m = txt(ctx, message, 14, TEXT_PRIMARY, false);
        m.setLineSpacing(dp(ctx, 3), 1f);
        m.setPadding(0, dp(ctx, 12), 0, dp(ctx, 20));
        root.addView(m);

        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);

        final Dialog d = createBase(ctx, root, 380);
        TextView btnCancel = pillBtn(ctx, cancelLabel, false, v -> d.dismiss());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.rightMargin = dp(ctx, 10);
        actions.addView(btnCancel, clp);

        actions.addView(pillBtn(ctx, okLabel, true, v -> {
            d.dismiss();
            if (onConfirm != null) onConfirm.run();
        }));
        root.addView(actions);
        d.show();
    }

    public static void showAchievements(Context ctx, Runnable onReset)
    {
        boolean en = BsPrefs.isEn(ctx);
        List<String[]> all = getAchList(ctx);
        JSONObject unlocked = readAchievements(ctx);
        int got = 0;
        for (String[] row : all)
            if (unlocked.optBoolean(row[0], false)) got++;

        int total = Math.max(1, all.size());
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(pillBg(ctx, BG_CARD, STROKE_SUBTLE, 28, false));
        int p = dp(ctx, 20);
        root.setPadding(p, dp(ctx, 18), p, dp(ctx, 16));

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(txt(ctx, en ? "Achievements" : "Достижения", 19, MILK_PRIMARY, true),
            new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView countBadge = txt(ctx, got + " / " + all.size(), 12, ON_MILK, true);
        countBadge.setBackground(pillBg(ctx, MILK_PRIMARY, 0, 100, false));
        countBadge.setPadding(dp(ctx, 12), dp(ctx, 4), dp(ctx, 12), dp(ctx, 4));
        hdr.addView(countBadge);
        root.addView(hdr);

        FrameLayout track = new FrameLayout(ctx);
        track.setBackground(pillBg(ctx, BG_TONAL, 0, 100, false));
        View fill = new View(ctx);
        fill.setBackground(pillBg(ctx, MILK_PRIMARY, 0, 100, false));
        track.addView(fill, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 6));
        tlp.topMargin = dp(ctx, 12);
        tlp.bottomMargin = dp(ctx, 12);
        root.addView(track, tlp);

        final int unlockedCount = got;
        track.post(() -> {
            int tw = track.getWidth();
            if (tw > 0) {
                ViewGroup.LayoutParams flp = fill.getLayoutParams();
                flp.width = (int) (tw * Math.min(1f, unlockedCount / (float) total));
                fill.setLayoutParams(flp);
            }
        });

        ColorMatrix grayMatrix = new ColorMatrix();
        grayMatrix.setSaturation(0f);
        ColorMatrixColorFilter grayFilter = new ColorMatrixColorFilter(grayMatrix);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);

        for (String[] row : all) {
            boolean ok = unlocked.optBoolean(row[0], false);
            String name = en ? row[3] : row[1];
            String desc = en ? row[4] : row[2];

            LinearLayout item = new LinearLayout(ctx);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setBackground(pillBg(ctx, ok ? BG_ROW : 0xFF181715, ok ? STROKE_SUBTLE : 0, 16, false));
            item.setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 12), dp(ctx, 8));
            item.setAlpha(ok ? 1f : 0.6f);

            Bitmap bmp = loadIcon(ctx, row[0]);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 40));
            blp.rightMargin = dp(ctx, 12);
            if (bmp != null) {
                ImageView iv = new ImageView(ctx);
                iv.setImageBitmap(bmp);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackground(pillBg(ctx, BG_TONAL, STROKE_SUBTLE, 10, false));
                if (Build.VERSION.SDK_INT >= 21) iv.setClipToOutline(true);
                if (!ok) iv.setColorFilter(grayFilter);
                item.addView(iv, blp);
            } else {
                TextView badge = txt(ctx, ok ? "★" : "○", 16, ok ? ON_MILK : TEXT_SECONDARY, true);
                badge.setGravity(Gravity.CENTER);
                badge.setBackground(pillBg(ctx, ok ? MILK_PRIMARY : BG_TONAL, 0, 10, false));
                item.addView(badge, blp);
            }

            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(txt(ctx, name, 13, ok ? MILK_PRIMARY : TEXT_PRIMARY, true));
            if (!desc.isEmpty())
                col.addView(txt(ctx, desc, 11, TEXT_SECONDARY, false));
            item.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ilp.bottomMargin = dp(ctx, 6);
            list.addView(item, ilp);
        }
        scroll.addView(list);

        int sh = ctx.getResources().getDisplayMetrics().heightPixels;
        int listH = Math.min(dp(ctx, 380), (int) (sh * 0.52f));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, listH);
        slp.bottomMargin = dp(ctx, 14);
        root.addView(scroll, slp);

        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);

        final Dialog d = createBase(ctx, root, 440);
        TextView btnReset = pillBtn(ctx, en ? "Reset" : "Сбросить", false, v -> {
            d.dismiss();
            showConfirm(ctx,
                en ? "Reset achievements?" : "Сбросить достижения?",
                en ? "All progress across 65 achievements will be cleared." : "Весь прогресс по 65 достижениям будет очищен.",
                en ? "Cancel" : "Отмена",
                en ? "Reset" : "Сбросить",
                () -> {
                    achievementsFile(ctx).delete();
                    if (onReset != null) onReset.run();
                });
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.rightMargin = dp(ctx, 10);
        actions.addView(btnReset, rlp);

        actions.addView(pillBtn(ctx, en ? "Close" : "Закрыть", true, v -> d.dismiss()));
        root.addView(actions);
        d.show();
    }
}
