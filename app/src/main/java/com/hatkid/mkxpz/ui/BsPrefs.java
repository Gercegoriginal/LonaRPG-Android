package com.hatkid.mkxpz.ui;

import android.content.Context;

import com.hatkid.mkxpz.AppPaths;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Cross-process JSON preferences shared between BsHubActivity (main) and MainActivity (:game).
 */
public final class BsPrefs
{
    private BsPrefs() {}

    private static File file(Context ctx)
    {
        return new File(AppPaths.runtime(ctx), "bs_settings.json");
    }

    private static JSONObject read(Context ctx)
    {
        try {
            File f = file(ctx);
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

    private static synchronized void write(Context ctx, JSONObject o)
    {
        try (FileOutputStream fos = new FileOutputStream(file(ctx))) {
            fos.write(o.toString(2).getBytes("UTF-8"));
        } catch (Exception ignored) {}
    }

    public static boolean isEn(Context ctx) { return "en".equals(read(ctx).optString("lang", "ru")); }
    public static void setEn(Context ctx, boolean en)
    {
        JSONObject o = read(ctx);
        try {
            o.put("lang", en ? "en" : "ru");
            o.put("ru_buttons", !en);
        } catch (Exception ignored) {}
        write(ctx, o);
    }

    public static boolean isModerateAspect(Context ctx) { return read(ctx).optBoolean("moderate_aspect", true); }
    public static void setModerateAspect(Context ctx, boolean mod)
    {
        JSONObject o = read(ctx);
        try { o.put("moderate_aspect", mod); } catch (Exception ignored) {}
        write(ctx, o);
    }

    public static final int CONTROL_DPAD   = 0;
    public static final int CONTROL_STICK  = 1;
    public static final int CONTROL_AUTHOR = 2;

    public static int getControlMode(Context ctx)
    {
        JSONObject o = read(ctx);
        if (o.has("control_mode")) {
            int m = o.optInt("control_mode", CONTROL_STICK);
            return (m == CONTROL_DPAD || m == CONTROL_STICK) ? m : CONTROL_STICK;
        }
        return o.optBoolean("stick_mode", true) ? CONTROL_STICK : CONTROL_DPAD;
    }

    public static void setControlMode(Context ctx, int mode)
    {
        int m = (mode == CONTROL_DPAD || mode == CONTROL_STICK) ? mode : CONTROL_STICK;
        JSONObject o = read(ctx);
        try {
            o.put("control_mode", m);
            o.put("stick_mode", m == CONTROL_STICK);
        } catch (Exception ignored) {}
        write(ctx, o);
        syncTouchModeFile(ctx, m);
    }

    public static void syncTouchModeFile(Context ctx, int mode)
    {
        try (FileOutputStream fos = new FileOutputStream(new File(AppPaths.runtime(ctx), "bs_touch_mode.txt"))) {
            fos.write(String.valueOf(mode).getBytes("UTF-8"));
        } catch (Exception ignored) {}
    }

    public static boolean isStickMode(Context ctx) { return getControlMode(ctx) == CONTROL_STICK; }
    public static void setStickMode(Context ctx, boolean stick) { setControlMode(ctx, stick ? CONTROL_STICK : CONTROL_DPAD); }

    public static boolean isRuButtons(Context ctx) { return read(ctx).optBoolean("ru_buttons", false); }
    public static void setRuButtons(Context ctx, boolean ru)
    {
        JSONObject o = read(ctx);
        try { o.put("ru_buttons", ru); } catch (Exception ignored) {}
        write(ctx, o);
    }

    public static boolean isShowFps(Context ctx) { return read(ctx).optBoolean("show_fps", false); }
    public static void setShowFps(Context ctx, boolean show)
    {
        JSONObject o = read(ctx);
        try { o.put("show_fps", show); } catch (Exception ignored) {}
        write(ctx, o);
    }

    public static boolean hasLaunchModeChoice(Context ctx) { return read(ctx).optBoolean("launch_mode_chosen", false); }
    public static boolean isDirectLaunch(Context ctx) { return read(ctx).optBoolean("direct_launch", false); }
    public static void setDirectLaunch(Context ctx, boolean direct)
    {
        JSONObject o = read(ctx);
        try {
            o.put("direct_launch", direct);
            o.put("launch_mode_chosen", true);
        } catch (Exception ignored) {}
        write(ctx, o);
    }

    public static void clearTap(Context ctx)
    {
        try { new File(AppPaths.runtime(ctx), "bs_tap.txt").delete(); } catch (Exception ignored) {}
    }

    public static void writeTap(Context ctx, long seq, float x, float y, int w, int h)
    {
        if (w <= 0 || h <= 0) return;
        String s = seq + " " + x + " " + y + " " + w + " " + h + "\n";
        try (FileOutputStream fos = new FileOutputStream(new File(AppPaths.runtime(ctx), "bs_tap.txt"))) {
            fos.write(s.getBytes("UTF-8"));
        } catch (Exception ignored) {}
    }

    public static int getButtonOpacity(Context ctx)
    {
        int v = read(ctx).optInt("btn_opacity", 70);
        return Math.max(10, Math.min(100, v));
    }

    public static void setButtonOpacity(Context ctx, int pct)
    {
        int v = Math.max(10, Math.min(100, pct));
        JSONObject o = read(ctx);
        try { o.put("btn_opacity", v); } catch (Exception ignored) {}
        write(ctx, o);
    }

    public static boolean isSmoothScaling(Context ctx) {
        return read(ctx).optBoolean("smooth_scaling", false);
    }

    public static void setSmoothScaling(Context ctx, boolean v) {
        JSONObject o = read(ctx);
        try { o.put("smooth_scaling", v); } catch (Exception ignored) {}
        write(ctx, o);
    }

    public static final int SHADER_OFF    = 0;
    public static final int SHADER_CAS    = 1;
    public static final int SHADER_SMOOTH = 2;
    public static final int SHADER_CRT    = 3;

    public static int getShaderMode(Context ctx) {
        return read(ctx).optInt("shader_mode", SHADER_OFF);
    }

    public static void setShaderMode(Context ctx, int mode) {
        org.json.JSONObject o = read(ctx);
        try { o.put("shader_mode", mode); } catch (Exception ignored) {}
        write(ctx, o);
    }

    public static String getShaderModeLabel(Context ctx) {
        switch (getShaderMode(ctx)) {
            case SHADER_CAS:    return isEn(ctx) ? "CAS Sharpen" : "CAS Sharpen (Резкость)";
            case SHADER_SMOOTH: return isEn(ctx) ? "Pixel Smooth" : "Pixel Smooth (Сглаживание)";
            case SHADER_CRT:    return isEn(ctx) ? "CRT Scanlines" : "CRT Scanlines (Ретро)";
            case SHADER_OFF:
            default:            return isEn(ctx) ? "Off" : "Выкл";
        }
    }
}
