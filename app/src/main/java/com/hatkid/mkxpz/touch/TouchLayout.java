package com.hatkid.mkxpz.touch;

import android.content.Context;
import android.view.KeyEvent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** A set of touch controls, saved per game as JSON (files/touch/<game id>.json). */
public class TouchLayout
{
    public final List<TouchControl> controls = new ArrayList<>();
    /** Touches outside the controls act as a mouse (left click, long press = right). */
    public boolean mouseMode;

    /** Keys offered by the editor's "Add button" list: label -> Android key code. */
    public static final Object[][] KEYS = {
        {"OK (Действие)", KeyEvent.KEYCODE_Z},
        {"X (Отмена / Меню)", KeyEvent.KEYCODE_X},
        {"RUN (Бег / Shift)", KeyEvent.KEYCODE_SHIFT_LEFT},
        {"SKIP (Пропуск / Ctrl)", KeyEvent.KEYCODE_CTRL_LEFT},
        {"ALT (Поворот)", KeyEvent.KEYCODE_ALT_LEFT},
        {"A (Меч / Слот 1)", KeyEvent.KEYCODE_A},
        {"S (Щит / Слот 2)", KeyEvent.KEYCODE_S},
        {"D (Уворот / Слот 3)", KeyEvent.KEYCODE_D},
        {"L (Страница ←)", KeyEvent.KEYCODE_Q},
        {"R (Страница →)", KeyEvent.KEYCODE_W},
        {"Enter", KeyEvent.KEYCODE_ENTER},
        {"F12 (Сброс)", KeyEvent.KEYCODE_F12},
    };

    public static File fileFor(Context c, String gameId)
    {
        File dir = new File(c.getFilesDir(), "touch");
        if (!dir.isDirectory())
            dir.mkdirs();
        return new File(dir, gameId.replaceAll("[^A-Za-z0-9._-]", "_") + ".json");
    }

    public static TouchLayout load(Context c, String gameId, boolean oneshot)
    {
        File f = fileFor(c, gameId);
        if (f.isFile()) {
            try (InputStream in = new FileInputStream(f)) {
                byte[] b = new byte[(int) f.length()];
                int n = 0;
                while (n < b.length) {
                    int r = in.read(b, n, b.length - n);
                    if (r < 0) break;
                    n += r;
                }
                return fromJson(new JSONObject(new String(b, 0, n, "UTF-8")));
            } catch (Exception ignored) {}
        }
        return oneshot ? oneshotDefault() : genericDefault();
    }

    public void save(Context c, String gameId)
    {
        try (OutputStream out = new FileOutputStream(fileFor(c, gameId))) {
            out.write(toJson().toString(2).getBytes("UTF-8"));
        } catch (Exception ignored) {}
    }

    public JSONObject toJson() throws Exception
    {
        JSONObject o = new JSONObject();
        o.put("version", 1);
        o.put("mouseMode", mouseMode);
        JSONArray a = new JSONArray();
        for (TouchControl t : controls)
            a.put(t.toJson());
        o.put("controls", a);
        return o;
    }

    public static TouchLayout fromJson(JSONObject o)
    {
        TouchLayout l = new TouchLayout();
        l.mouseMode = o.optBoolean("mouseMode", false);
        JSONArray a = o.optJSONArray("controls");
        if (a != null)
            for (int i = 0; i < a.length(); i++) {
                JSONObject c = a.optJSONObject(i);
                if (c != null)
                    l.controls.add(TouchControl.fromJson(c));
            }
        boolean altMigrated = false;
        for (TouchControl c : l.controls) {
            if (c.key == KeyEvent.KEYCODE_ALT_LEFT) {
                altMigrated = true;
                if (Math.abs(c.x - 0.24f) < 0.04f && Math.abs(c.y - 0.85f) < 0.04f) {
                    c.x = 0.71f;
                    c.y = 0.70f;
                    c.size = 48;
                }
            }
        }
        if (!altMigrated && !l.controls.isEmpty()) {
            l.controls.add(new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_ALT_LEFT, "ALT", 0.71f, 0.70f, 48));
        }
        boolean hasCombatKeys = false;
        for (TouchControl c : l.controls) {
            if (c.key == KeyEvent.KEYCODE_A || c.key == KeyEvent.KEYCODE_S || c.key == KeyEvent.KEYCODE_D) {
                hasCombatKeys = true;
                break;
            }
        }
        if (!l.controls.isEmpty()) {
            boolean hasQ = false, hasW = false, hasA = false, hasS = false, hasD = false, hasFolder = false;
            for (TouchControl c : l.controls) {
                if (c.key == KeyEvent.KEYCODE_Q) hasQ = true;
                else if (c.key == KeyEvent.KEYCODE_W) hasW = true;
                else if (c.key == KeyEvent.KEYCODE_A) hasA = true;
                else if (c.key == KeyEvent.KEYCODE_S) hasS = true;
                else if (c.key == KeyEvent.KEYCODE_D) hasD = true;
                else if (c.key == -101) hasFolder = true;
            }
            if (!hasQ) l.controls.add(new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_Q, "Q", 0.07f, 0.28f, 44));
            if (!hasW) l.controls.add(new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_W, "W", 0.07f, 0.43f, 44));
            if (!hasFolder) l.controls.add(new TouchControl(TouchControl.BUTTON, -101, "", 0.07f, 0.56f, 44));
            if (!hasA) l.controls.add(new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_A, "A", 0.92f, 0.33f, 46));
            if (!hasS) l.controls.add(new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_S, "S", 0.82f, 0.43f, 46));
            if (!hasD) l.controls.add(new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_D, "D", 0.72f, 0.53f, 44));
        }
        return l;
    }

    private static TouchControl b(int key, String label, float x, float y)
    {
        return new TouchControl(TouchControl.BUTTON, key, label, x, y, 54);
    }

    /** Standard RPG Maker layout: D-pad + A B C X Y Z L R + modifiers. */
    public static TouchLayout genericDefault()
    {
        TouchLayout l = new TouchLayout();
        l.controls.add(new TouchControl(TouchControl.DPAD, 0, "", 0.13f, 0.72f, 130));
        l.controls.add(new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_Z, "OK", 0.90f, 0.74f, 62));
        l.controls.add(new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_X, "X", 0.79f, 0.84f, 54));
        TouchControl run = new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_SHIFT_LEFT, "RUN", 0.80f, 0.60f, 48);
        run.toggle = true;
        l.controls.add(run);
        l.controls.add(new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_ALT_LEFT, "ALT", 0.71f, 0.70f, 48));
        l.controls.add(new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_CTRL_LEFT, "SKIP", 0.92f, 0.53f, 48));
        l.controls.add(new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_Q, "Q", 0.07f, 0.28f, 44));
        l.controls.add(new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_W, "W", 0.07f, 0.43f, 44));
        l.controls.add(new TouchControl(TouchControl.BUTTON, -101, "", 0.07f, 0.56f, 44));
        l.controls.add(new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_A, "A", 0.92f, 0.33f, 46));
        l.controls.add(new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_S, "S", 0.82f, 0.43f, 46));
        l.controls.add(new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_D, "D", 0.72f, 0.53f, 44));
        return l;
    }

    /** OneShot: every key the PC version uses. */
    public static TouchLayout oneshotDefault()
    {
        TouchLayout l = new TouchLayout();
        l.controls.add(new TouchControl(TouchControl.DPAD, 0, "", 0.13f, 0.68f, 150));
        l.controls.add(b(KeyEvent.KEYCODE_C, "OK", 0.93f, 0.62f));        // ACTION
        l.controls.add(b(KeyEvent.KEYCODE_X, "BACK", 0.85f, 0.76f));      // CANCEL
        TouchControl run = b(KeyEvent.KEYCODE_Z, "RUN", 0.77f, 0.88f);    // RUN (hold)
        run.toggle = true;
        l.controls.add(run);
        l.controls.add(b(KeyEvent.KEYCODE_A, "MENU", 0.85f, 0.48f));      // MENU
        l.controls.add(b(KeyEvent.KEYCODE_S, "ITEMS", 0.93f, 0.36f));     // ITEMS
        l.controls.add(b(KeyEvent.KEYCODE_D, "DESEL", 0.77f, 0.62f));     // DEACTIVATE item
        l.controls.add(b(KeyEvent.KEYCODE_W, "FAST", 0.94f, 0.12f));      // fast text (R)
        l.controls.add(b(KeyEvent.KEYCODE_F1, "KEYS", 0.06f, 0.12f));     // F1: configure controls
        return l;
    }
}
