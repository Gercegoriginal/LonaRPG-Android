package com.hatkid.mkxpz.touch;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.hatkid.mkxpz.R;
import com.hatkid.mkxpz.ui.Ui;

import org.libsdl.app.SDLActivity;

/**
 * On-screen controls drawn from a {@link TouchLayout}. Play mode sends keys (and
 * mouse events in mouse mode) to the game; edit mode lets the player move,
 * resize, fade, add and remove controls.
 */
public class TouchOverlay extends FrameLayout
{
    public interface Listener
    {
        void onLayoutSaved(TouchLayout layout);
        void onEditorClosed();
    }

    private final Context ctx;
    private final String gameId;
    private final boolean oneshot;
    private TouchLayout layout;
    private Listener listener;

    /** Global multipliers from the launcher settings. */
    private float globalOpacity = 0.3f;
    private float globalScale = 1f;
    private boolean diagonal;

    private boolean editing;
    private boolean autoHidden;
    private TouchControl selected;
    private LinearLayout toolbar;
    private SeekBar sizeBar;
    private static final int KEYCODE_SKILL_FOLDER = -101;
    private boolean skillFolderOpen = false;
    private final TouchControl[] folderItems = new TouchControl[] {
        new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_F, "F", 0.15f, 0.56f, 44),
        new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_E, "E", 0.23f, 0.56f, 44),
        new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_R, "R", 0.31f, 0.56f, 44),
        new TouchControl(TouchControl.BUTTON, KeyEvent.KEYCODE_SPACE, "SP", 0.39f, 0.56f, 44)
    };

    private TouchControl findSkillFolder()
    {
        for (TouchControl c : layout.controls) {
            if (c.key == KEYCODE_SKILL_FOLDER) return c;
        }
        return null;
    }

    private void syncSkillFolderPositions()
    {
        TouchControl f = findSkillFolder();
        if (f == null) return;
        int vw = Math.max(1, getWidth());
        float btnPx = Ui.dp(ctx, f.size) * globalScale;
        float stepX = (btnPx * 1.22f) / vw;
        float dir = (f.x <= 0.55f) ? 1f : -1f;
        float gap = (Ui.dp(ctx, 6) / vw) * dir;
        for (int i = 0; i < folderItems.length; i++) {
            folderItems[i].x = f.x + dir * stepX * (i + 1) + gap;
            folderItems[i].y = f.y;
            folderItems[i].size = f.size;
            folderItems[i].opacity = f.opacity;
        }
    }

    private SeekBar alphaBar;
    private TextView selLabel;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Path iconPath = new android.graphics.Path();
    private final RectF rect = new RectF();

    // pointer id -> what it is holding
    private final SparseArray<TouchControl> held = new SparseArray<>();
    private final SparseArray<int[]> dpadKeys = new SparseArray<>();
    private int controlMode = com.hatkid.mkxpz.ui.BsPrefs.CONTROL_STICK;
    private float stickDx = 0f, stickDy = 0f;
    private boolean stickActive = false;
    private Bitmap bmpStickRing, bmpStickRingRun, bmpStickKnob, bmpMenu, bmpMenuPressed;
    private boolean authorBitmapsLoaded;
    private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private int authorMenuPtr = -1;
    private boolean authorMenuPressed = false;
    private int authorStickPtr = -1;
    private boolean authorStickVisible = false;
    private float authorStickOriginX, authorStickOriginY, authorStickDx, authorStickDy;
    private long authorStickDownTime = 0L;
    private Runnable authorStickShowRunnable;
    private int[] authorStickKeys = new int[0];
    private boolean authorSprintHeld = false;
    private long lastLeftTapTime = 0L;
    private float lastLeftTapX, lastLeftTapY;
    private int authorTapPtr = -1;
    private float authorTapDownX, authorTapDownY;
    private boolean authorTapMoved = false;
    private float tapFxX, tapFxY, tapFxAlpha = 0f;
    private int authorActPtr = -1;
    private float authorActDownX, authorActDownY;
    private boolean authorActSwiped = false, authorActSkipHeld = false;
    private Runnable authorActHoldRunnable;
    private Runnable pendingMouseUp;
    private int mousePointer = -1;
    private boolean mouseRight;
    private float dragDx, dragDy;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable longPress;
    private float mouseStartX, mouseStartY;
    private final int touchSlop;
    private boolean russianLabels;

    private void cancelMouseLongPress()
    {
        if (longPress != null) handler.removeCallbacks(longPress);
        longPress = null;
    }

    public void refreshLabels()
    {
        russianLabels = com.hatkid.mkxpz.ui.BsPrefs.isRuButtons(ctx);
        invalidate();
    }

    public TouchOverlay(Context c, String gameId, boolean oneshot)
    {
        super(c);
        ctx = c;
        touchSlop = android.view.ViewConfiguration.get(c).getScaledTouchSlop();
        refreshLabels();
        this.gameId = gameId;
        this.oneshot = oneshot;
        setWillNotDraw(false);
        layout = TouchLayout.load(c, gameId, oneshot);
        controlMode = com.hatkid.mkxpz.ui.BsPrefs.getControlMode(c);
        stroke.setStyle(Paint.Style.STROKE);
        textP.setTextAlign(Paint.Align.CENTER);
        textP.setFakeBoldText(true);
    }

    public void setListener(Listener l) { listener = l; }

    public void setGlobal(int opacityPct, int scalePct, boolean diagonal)
    {
        globalOpacity = Math.max(5, opacityPct) / 100f;
        globalScale = Math.max(30, scalePct) / 100f;
        this.diagonal = diagonal;
        invalidate();
    }

    public TouchLayout getLayout() { return layout; }

    public int getControlMode() { return controlMode; }
    public void setControlMode(int mode) {
        if (mode != com.hatkid.mkxpz.ui.BsPrefs.CONTROL_DPAD && mode != com.hatkid.mkxpz.ui.BsPrefs.CONTROL_STICK) mode = com.hatkid.mkxpz.ui.BsPrefs.CONTROL_STICK;
        releaseAll();
        controlMode = (mode >= 0 && mode <= 2) ? mode : com.hatkid.mkxpz.ui.BsPrefs.CONTROL_STICK;
        stickDx = 0f; stickDy = 0f; stickActive = false;
        com.hatkid.mkxpz.ui.BsPrefs.setControlMode(ctx, controlMode);
        invalidate();
    }
    public void cycleControlMode() { setControlMode((controlMode + 1) % 2); }
    public boolean isStickMode() { return controlMode == com.hatkid.mkxpz.ui.BsPrefs.CONTROL_STICK; }
    public void setStickMode(boolean on) { setControlMode(on ? com.hatkid.mkxpz.ui.BsPrefs.CONTROL_STICK : com.hatkid.mkxpz.ui.BsPrefs.CONTROL_DPAD); }
    private Bitmap loadAssetBmp(String name) {
        try (java.io.InputStream in = ctx.getAssets().open("touch_author/" + name)) { return BitmapFactory.decodeStream(in); }
        catch (Exception e) { return null; }
    }
    private void ensureAuthorBitmaps() {
        if (authorBitmapsLoaded) return;
        authorBitmapsLoaded = true;
        bmpStickRing = loadAssetBmp("stick_ring.png");
        bmpStickRingRun = loadAssetBmp("stick_ring_run.png");
        bmpStickKnob = loadAssetBmp("stick_knob.png");
        bmpMenu = loadAssetBmp("btn_menu.png");
        bmpMenuPressed = loadAssetBmp("btn_menu_pressed.png");
    }
    private float authorMenuRadius() { return Ui.dp(ctx, 25) * globalScale; }
    private float authorMenuCx() { return Ui.dp(ctx, 20) + authorMenuRadius(); }
    private float authorMenuCy() { return Ui.dp(ctx, 18) + authorMenuRadius(); }

    public boolean isMouseMode() { return layout.mouseMode; }

    public void setMouseMode(boolean on)
    {
        layout.mouseMode = on;
        layout.save(ctx, gameId);
        invalidate();
    }

    /** Hidden while a physical controller / keyboard is used. */
    public void setAutoHidden(boolean hidden)
    {
        if (autoHidden == hidden)
            return;
        autoHidden = hidden;
        if (hidden)
            releaseAll();
        invalidate();
    }

    public boolean isAutoHidden() { return autoHidden; }

    // ------------------------------------------------------------ geometry

    private float px(TouchControl c) { return c.x * getWidth(); }
    private float py(TouchControl c) { return c.y * getHeight(); }
    private float radius(TouchControl c) { return Ui.dp(ctx, c.size) * (editing ? 1f : globalScale) / 2f; }

    private TouchControl hit(float x, float y)
    {
        TouchControl best = null;
        float bestD = Float.MAX_VALUE;
        for (TouchControl c : layout.controls) {
            float r = radius(c) * 1.15f;
            float dx = x - px(c), dy = y - py(c);
            float d = dx * dx + dy * dy;
            if (d <= r * r && d < bestD) {
                best = c;
                bestD = d;
            }
        }
        if (!editing && skillFolderOpen && findSkillFolder() != null) {
            syncSkillFolderPositions();
            for (TouchControl fc : folderItems) {
                float r = radius(fc) * 1.15f;
                float dx = x - px(fc), dy = y - py(fc);
                float d = dx * dx + dy * dy;
                if (d <= r * r && d < bestD) {
                    best = fc;
                    bestD = d;
                }
            }
        }
        return best;
    }

    // -------------------------------------------------------------- drawing

    @Override
    protected void onDraw(Canvas canvas)
    {
        super.onDraw(canvas);
        if (autoHidden && !editing)
            return;
        if (getVisibility() != VISIBLE)
            return;
        if (controlMode == com.hatkid.mkxpz.ui.BsPrefs.CONTROL_AUTHOR && !editing) {
            drawAuthorOverlay(canvas);
            return;
        }
        for (TouchControl c : layout.controls)
            drawControl(canvas, c);
        if (!editing && skillFolderOpen && findSkillFolder() != null) {
            syncSkillFolderPositions();
            float r0 = radius(folderItems[0]);
            float pad = Ui.dp(ctx, 7);
            float xA = px(folderItems[0]);
            float xB = px(folderItems[folderItems.length - 1]);
            float left = Math.min(xA, xB) - r0 - pad;
            float right = Math.max(xA, xB) + r0 + pad;
            float top = py(folderItems[0]) - r0 - pad;
            float bottom = py(folderItems[0]) + r0 + pad;
            int pAlpha = (int) (255 * Math.min(1f, globalOpacity));
            fill.setColor(0xFF140D10);
            fill.setAlpha(Math.max(14, (int) (pAlpha * 0.82f)));
            rect.set(left, top, right, bottom);
            canvas.drawRoundRect(rect, r0 + pad, r0 + pad, fill);
            stroke.setColor(0xFFD4A359);
            stroke.setStrokeWidth(Ui.dp(ctx, 1.2f));
            stroke.setAlpha(Math.min(255, (int) (pAlpha * 1.35f)));
            canvas.drawRoundRect(rect, r0 + pad, r0 + pad, stroke);
            for (TouchControl fc : folderItems)
                drawControl(canvas, fc);
        }
        if (layout.mouseMode && !editing) {
            textP.setTextSize(Ui.dp(ctx, 11));
            textP.setColor(0x99FFFFFF);
            canvas.drawText("🖱", getWidth() / 2f, Ui.dp(ctx, 62), textP);
        }
    }

    private void drawControl(Canvas cv, TouchControl c)
    {
        float cx = px(c), cy = py(c), r = radius(c);
        float a = editing ? Math.max(0.35f, c.opacity / 100f) : globalOpacity * c.opacity / 100f;
        boolean on = c.pressed || c.latched;
        int alpha = (int) (255 * Math.min(1f, a * (on ? 1.55f : 1f)));
        boolean isSel = (c == selected);

        if (TouchControl.DPAD.equals(c.type)) {
            if (controlMode == com.hatkid.mkxpz.ui.BsPrefs.CONTROL_STICK) {
                float baseR = r * 0.90f;
                fill.setShader(new android.graphics.RadialGradient(
                        cx, cy, baseR,
                        new int[]{0xCC1E1216, 0xDD110A0D, 0xEE090507},
                        new float[]{0f, 0.72f, 1f},
                        android.graphics.Shader.TileMode.CLAMP));
                fill.setAlpha(Math.max(12, (int) (alpha * 0.85f)));
                cv.drawCircle(cx, cy, baseR, fill);
                fill.setShader(null);

                stroke.setColor(isSel ? 0xFFF5C542 : 0xBBD4A359);
                stroke.setAlpha(isSel ? 255 : Math.min(255, (int) (alpha * 1.30f)));
                stroke.setStrokeWidth(Ui.dp(ctx, isSel ? 2.5f : 1.5f));
                cv.drawCircle(cx, cy, baseR, stroke);

                stroke.setColor(0x558C3B4A);
                stroke.setStrokeWidth(Ui.dp(ctx, 1f));
                cv.drawCircle(cx, cy, baseR * 0.84f, stroke);

                float knobR = baseR * 0.42f;
                float kx = cx + (stickActive ? stickDx : 0f);
                float ky = cy + (stickActive ? stickDy : 0f);
                fill.setShader(new android.graphics.RadialGradient(
                        kx - knobR * 0.28f, ky - knobR * 0.28f, knobR * 1.2f,
                        stickActive ? new int[]{0xFFE84A5F, 0xFF9E1B2E, 0xFF4A0A14}
                                    : new int[]{0xFFB83244, 0xFF6E1420, 0xFF2E080E},
                        new float[]{0f, 0.6f, 1f},
                        android.graphics.Shader.TileMode.CLAMP));
                fill.setAlpha(Math.min(255, Math.max(18, (int) (alpha * (stickActive ? 1.65f : 1.25f)))));
                cv.drawCircle(kx, ky, knobR, fill);
                fill.setShader(null);

                stroke.setColor(stickActive ? 0xFFF5C542 : 0xFFD4A359);
                stroke.setAlpha(Math.min(255, (int) (alpha * 1.50f)));
                stroke.setStrokeWidth(Ui.dp(ctx, 1.5f));
                cv.drawCircle(kx, ky, knobR, stroke);
                return;
            }
            float w = r * 0.34f;
            float gap = r * 0.26f;
            float corner = w * 0.36f;
            textP.setTextSize(w * 0.82f);
            float mid = (gap + r) * 0.5f;
            drawStyledDpad(cv, cx, cy, r, alpha, isSel);
            return;
        }

        boolean isMouseOn = TouchControl.MOUSE.equals(c.type) && layout.mouseMode;
        int[] colors = isMouseOn
                ? new int[]{0xFFE8C068, 0xFFB07D2B, 0xFF5A3B0E}
                : (on ? new int[]{0xFFD93B4E, 0xFF8C1828, 0xFF420912}
                      : new int[]{0xDD2E1D23, 0xDD1A1014, 0xEE0D070A});
        fill.setShader(new android.graphics.RadialGradient(
                cx - r * 0.28f, cy - r * 0.30f, r * 1.25f,
                colors, new float[]{0f, 0.62f, 1f},
                android.graphics.Shader.TileMode.CLAMP));
        fill.setAlpha(on ? Math.min(255, (int) (alpha * 1.55f) + 20) : alpha);
        cv.drawCircle(cx, cy, r, fill);
        fill.setShader(null);

        // Внешняя бронзово-золотая окантовка
        stroke.setColor(isSel ? 0xFFF5C542 : (on ? 0xFFF5D07A : 0xFFD4A359));
        stroke.setAlpha(isSel ? 255 : Math.min(255, (int) (alpha * 1.35f)));
        stroke.setStrokeWidth(Ui.dp(ctx, isSel ? 2.8f : (on ? 2.0f : 1.5f)));
        cv.drawCircle(cx, cy, r, stroke);

        // Внутреннее декоративное кольцо
        stroke.setColor(on ? 0x88FFE6A3 : 0x44D4A359);
        stroke.setStrokeWidth(Ui.dp(ctx, 1f));
        cv.drawCircle(cx, cy, r * 0.86f, stroke);

        int fgColor = on ? 0xFFFFF8E8 : 0xFFF0DFC8;
        int fgAlpha = Math.min(255, (int) (alpha * 1.75f));
        boolean hasIcon = !TouchControl.MOUSE.equals(c.type)
                && drawButtonIcon(cv, c.key, cx, cy - r * 0.08f, r, fgColor, fgAlpha);

        if (hasIcon) {
            String sub = keySubLabel(c.key, c.label);
            textP.setTextSize(r * 0.26f);
            textP.setColor(on ? 0xFFFFE6A3 : 0xFFD4A359);
            textP.setAlpha(Math.min(255, (int) (alpha * 1.60f)));
            cv.drawText(sub, cx, cy + r * 0.68f, textP);
            if (c.toggle) {
                textP.setTextSize(r * 0.22f);
                textP.setColor(c.latched ? 0xFFF5C542 : 0xAA9E8A78);
                cv.drawText(c.latched ? "●" : "○", cx, cy - r * 0.62f, textP);
            }
        } else {
            String t = TouchControl.MOUSE.equals(c.type) ? "🖱" : c.label;
            if (!TouchControl.MOUSE.equals(c.type) && russianLabels) {
                if ("RUN".equals(t)) t = "БЕГ";
                else if ("SKIP".equals(t)) t = "ПРОП";
                else if ("OK".equals(t)) t = "ОК";
            }
            float ts = r * (t.length() <= 2 ? 0.76f : t.length() <= 4 ? 0.48f : 0.36f);
            textP.setTextSize(ts);
            textP.setColor(fgColor);
            textP.setAlpha(fgAlpha);
            cv.drawText(t, cx, cy + ts * 0.35f, textP);
            if (c.toggle) {
                textP.setTextSize(r * 0.26f);
                textP.setColor(c.latched ? 0xFFF5C542 : 0xAA9E8A78);
                cv.drawText(c.latched ? "●" : "○", cx, cy + r * 0.74f, textP);
            }
        }
    }


    private String keySubLabel(int key, String fallback)
    {
        if (russianLabels) {
            if (key == KeyEvent.KEYCODE_Z) return "ОК";
            if (key == KeyEvent.KEYCODE_SHIFT_LEFT) return "БЕГ";
            if (key == KeyEvent.KEYCODE_CTRL_LEFT) return "ПРОП";
        }
        switch (key) {
            case KeyEvent.KEYCODE_Z: return "Z";
            case KeyEvent.KEYCODE_X: return "X";
            case KeyEvent.KEYCODE_SHIFT_LEFT: return "SHIFT";
            case KeyEvent.KEYCODE_CTRL_LEFT: return "CTRL";
            case KeyEvent.KEYCODE_ALT_LEFT: return "ALT";
            case KeyEvent.KEYCODE_A: return "A";
            case KeyEvent.KEYCODE_S: return "S";
            case KeyEvent.KEYCODE_D: return "D";
            case KeyEvent.KEYCODE_Q: return "Q";
            case KeyEvent.KEYCODE_W: return "W";
            default: return fallback;
        }
    }

    private boolean drawButtonIcon(Canvas cv, int key, float cx, float cy, float r, int color, int alpha)
    {
        float s = r * 0.40f;
        float sw = Math.max(Ui.dp(ctx, 1.7f), r * 0.085f);
        iconP.reset();
        iconP.setAntiAlias(true);
        iconP.setColor(color);
        iconP.setAlpha(alpha);
        iconP.setStrokeCap(Paint.Cap.ROUND);
        iconP.setStrokeJoin(Paint.Join.ROUND);
        iconP.setStrokeWidth(sw);
        iconPath.reset();

        switch (key) {
            case KeyEvent.KEYCODE_Z: {
                // Звезда взаимодействия ✦
                iconPath.moveTo(cx, cy - s * 1.05f);
                iconPath.quadTo(cx, cy, cx + s * 1.05f, cy);
                iconPath.quadTo(cx, cy, cx, cy + s * 1.05f);
                iconPath.quadTo(cx, cy, cx - s * 1.05f, cy);
                iconPath.quadTo(cx, cy, cx, cy - s * 1.05f);
                iconPath.close();
                iconP.setStyle(Paint.Style.FILL);
                cv.drawPath(iconPath, iconP);
                iconP.setStyle(Paint.Style.STROKE);
                iconP.setStrokeWidth(sw * 0.65f);
                cv.drawCircle(cx, cy, s * 0.95f, iconP);
                return true;
            }
            case KeyEvent.KEYCODE_X: {
                // Стилизованный крест отмены / меню
                float d = s * 0.72f;
                iconP.setStyle(Paint.Style.STROKE);
                iconP.setStrokeWidth(sw * 1.25f);
                cv.drawLine(cx - d, cy - d, cx + d, cy + d, iconP);
                cv.drawLine(cx + d, cy - d, cx - d, cy + d, iconP);
                return true;
            }
            case KeyEvent.KEYCODE_SHIFT_LEFT: {
                // Бег / Рывок (двойной шеврон + линии скорости)
                iconP.setStyle(Paint.Style.STROKE);
                iconP.setStrokeWidth(sw * 1.15f);
                iconPath.moveTo(cx - s * 0.15f, cy - s * 0.65f);
                iconPath.lineTo(cx + s * 0.45f, cy);
                iconPath.lineTo(cx - s * 0.15f, cy + s * 0.65f);
                iconPath.moveTo(cx + s * 0.35f, cy - s * 0.65f);
                iconPath.lineTo(cx + s * 0.95f, cy);
                iconPath.lineTo(cx + s * 0.35f, cy + s * 0.65f);
                cv.drawPath(iconPath, iconP);
                iconP.setStrokeWidth(sw * 0.9f);
                cv.drawLine(cx - s * 0.95f, cy - s * 0.28f, cx - s * 0.35f, cy - s * 0.28f, iconP);
                cv.drawLine(cx - s * 0.80f, cy + s * 0.28f, cx - s * 0.30f, cy + s * 0.28f, iconP);
                return true;
            }
            case KeyEvent.KEYCODE_CTRL_LEFT: {
                // Перемотка / Пропуск ▶▶
                iconP.setStyle(Paint.Style.FILL);
                iconPath.moveTo(cx - s * 0.85f, cy - s * 0.65f);
                iconPath.lineTo(cx - s * 0.05f, cy);
                iconPath.lineTo(cx - s * 0.85f, cy + s * 0.65f);
                iconPath.close();
                iconPath.moveTo(cx + s * 0.05f, cy - s * 0.65f);
                iconPath.lineTo(cx + s * 0.85f, cy);
                iconPath.lineTo(cx + s * 0.05f, cy + s * 0.65f);
                iconPath.close();
                cv.drawPath(iconPath, iconP);
                return true;
            }
            case KeyEvent.KEYCODE_ALT_LEFT: {
                // Поворот на месте ↻ + точка в центре
                iconP.setStyle(Paint.Style.STROKE);
                iconP.setStrokeWidth(sw * 1.1f);
                float ar = s * 0.72f;
                rect.set(cx - ar, cy - ar, cx + ar, cy + ar);
                cv.drawArc(rect, -55f, 275f, false, iconP);
                // Наконечник стрелки справа сверху
                float ax = cx + ar * 0.57f;
                float ay = cy - ar * 0.82f;
                iconPath.moveTo(ax - s * 0.42f, ay - s * 0.06f);
                iconPath.lineTo(ax + s * 0.08f, ay + s * 0.08f);
                iconPath.lineTo(ax - s * 0.06f, ay - s * 0.42f);
                cv.drawPath(iconPath, iconP);
                iconP.setStyle(Paint.Style.FILL);
                cv.drawCircle(cx, cy, s * 0.20f, iconP);
                return true;
            }
            case KeyEvent.KEYCODE_A: {
                // Меч (атака / слот A)
                iconP.setStyle(Paint.Style.STROKE);
                iconP.setStrokeWidth(sw * 1.25f);
                cv.drawLine(cx - s * 0.70f, cy + s * 0.70f, cx + s * 0.78f, cy - s * 0.78f, iconP);
                iconP.setStrokeWidth(sw * 1.1f);
                cv.drawLine(cx - s * 0.55f, cy - s * 0.02f, cx + s * 0.02f, cy + s * 0.55f, iconP);
                iconP.setStyle(Paint.Style.FILL);
                cv.drawCircle(cx - s * 0.74f, cy + s * 0.74f, sw * 0.85f, iconP);
                return true;
            }
            case KeyEvent.KEYCODE_S: {
                // Геральдический щит (защита / слот S)
                iconPath.moveTo(cx - s * 0.72f, cy - s * 0.72f);
                iconPath.lineTo(cx + s * 0.72f, cy - s * 0.72f);
                iconPath.lineTo(cx + s * 0.72f, cy + s * 0.02f);
                iconPath.quadTo(cx + s * 0.65f, cy + s * 0.62f, cx, cy + s * 0.92f);
                iconPath.quadTo(cx - s * 0.65f, cy + s * 0.62f, cx - s * 0.72f, cy + s * 0.02f);
                iconPath.close();
                iconP.setStyle(Paint.Style.STROKE);
                iconP.setStrokeWidth(sw * 1.1f);
                cv.drawPath(iconPath, iconP);
                iconP.setStrokeWidth(sw * 0.7f);
                cv.drawLine(cx, cy - s * 0.70f, cx, cy + s * 0.88f, iconP);
                return true;
            }
            case KeyEvent.KEYCODE_D: {
                // Молния (уворот / навык D)
                iconPath.moveTo(cx + s * 0.18f, cy - s * 0.90f);
                iconPath.lineTo(cx - s * 0.58f, cy + s * 0.08f);
                iconPath.lineTo(cx + s * 0.04f, cy + s * 0.08f);
                iconPath.lineTo(cx - s * 0.22f, cy + s * 0.92f);
                iconPath.lineTo(cx + s * 0.60f, cy - s * 0.12f);
                iconPath.lineTo(cx - s * 0.02f, cy - s * 0.12f);
                iconPath.close();
                iconP.setStyle(Paint.Style.FILL);
                cv.drawPath(iconPath, iconP);
                return true;
            }
            case KeyEvent.KEYCODE_Q: {
                // Флакон зелья (слот Q)
                iconP.setStyle(Paint.Style.STROKE);
                iconP.setStrokeWidth(sw * 1.05f);
                cv.drawCircle(cx, cy + s * 0.24f, s * 0.56f, iconP);
                cv.drawLine(cx - s * 0.22f, cy - s * 0.30f, cx - s * 0.22f, cy - s * 0.72f, iconP);
                cv.drawLine(cx + s * 0.22f, cy - s * 0.30f, cx + s * 0.22f, cy - s * 0.72f, iconP);
                cv.drawLine(cx - s * 0.36f, cy - s * 0.74f, cx + s * 0.36f, cy - s * 0.74f, iconP);
                return true;
            }
            case KeyEvent.KEYCODE_W: {
                // Магический кристалл / руна (слот W)
                iconPath.moveTo(cx, cy - s * 0.92f);
                iconPath.lineTo(cx + s * 0.62f, cy);
                iconPath.lineTo(cx, cy + s * 0.92f);
                iconPath.lineTo(cx - s * 0.62f, cy);
                iconPath.close();
                iconP.setStyle(Paint.Style.STROKE);
                iconP.setStrokeWidth(sw * 1.05f);
                cv.drawPath(iconPath, iconP);
                iconP.setStyle(Paint.Style.FILL);
                cv.drawCircle(cx, cy, s * 0.22f, iconP);
                return true;
            }
            case KEYCODE_SKILL_FOLDER: {
                // Папка навыков (4 точки в сетке / крестик когда открыта)
                if (skillFolderOpen) {
                    float d = s * 0.62f;
                    iconP.setStyle(Paint.Style.STROKE);
                    iconP.setStrokeWidth(sw * 1.2f);
                    cv.drawLine(cx - d, cy - d, cx + d, cy + d, iconP);
                    cv.drawLine(cx + d, cy - d, cx - d, cy + d, iconP);
                } else {
                    // Стилизованная папка + 2 точки
                    iconP.setStyle(Paint.Style.STROKE);
                    iconP.setStrokeWidth(sw * 1.0f);
                    iconPath.moveTo(cx - s * 0.85f, cy - s * 0.55f);
                    iconPath.lineTo(cx - s * 0.20f, cy - s * 0.55f);
                    iconPath.lineTo(cx + s * 0.05f, cy - s * 0.25f);
                    iconPath.lineTo(cx + s * 0.85f, cy - s * 0.25f);
                    iconPath.lineTo(cx + s * 0.85f, cy + s * 0.65f);
                    iconPath.lineTo(cx - s * 0.85f, cy + s * 0.65f);
                    iconPath.close();
                    cv.drawPath(iconPath, iconP);
                    iconP.setStyle(Paint.Style.FILL);
                    cv.drawCircle(cx - s * 0.28f, cy + s * 0.22f, s * 0.13f, iconP);
                    cv.drawCircle(cx + s * 0.28f, cy + s * 0.22f, s * 0.13f, iconP);
                }
                return true;
            }
            case KeyEvent.KEYCODE_F: {
                // Пламя / Боевой приём (слот F)
                iconPath.moveTo(cx, cy - s * 0.95f);
                iconPath.quadTo(cx + s * 0.85f, cy - s * 0.15f, cx + s * 0.55f, cy + s * 0.65f);
                iconPath.quadTo(cx, cy + s * 1.05f, cx - s * 0.55f, cy + s * 0.65f);
                iconPath.quadTo(cx - s * 0.85f, cy - s * 0.15f, cx, cy - s * 0.95f);
                iconPath.close();
                iconP.setStyle(Paint.Style.STROKE);
                iconP.setStrokeWidth(sw * 1.05f);
                cv.drawPath(iconPath, iconP);
                iconP.setStyle(Paint.Style.FILL);
                cv.drawCircle(cx, cy + s * 0.25f, s * 0.24f, iconP);
                return true;
            }
            case KeyEvent.KEYCODE_E: {
                // Око / Особый навык (слот E)
                iconPath.moveTo(cx - s * 0.95f, cy);
                iconPath.quadTo(cx, cy - s * 0.85f, cx + s * 0.95f, cy);
                iconPath.quadTo(cx, cy + s * 0.85f, cx - s * 0.95f, cy);
                iconPath.close();
                iconP.setStyle(Paint.Style.STROKE);
                iconP.setStrokeWidth(sw * 1.05f);
                cv.drawPath(iconPath, iconP);
                iconP.setStyle(Paint.Style.FILL);
                cv.drawCircle(cx, cy, s * 0.28f, iconP);
                return true;
            }
            case KeyEvent.KEYCODE_R: {
                // Круговая стрелка / Восстановление (слот R)
                iconP.setStyle(Paint.Style.STROKE);
                iconP.setStrokeWidth(sw * 1.1f);
                rect.set(cx - s * 0.72f, cy - s * 0.72f, cx + s * 0.72f, cy + s * 0.72f);
                cv.drawArc(rect, -60f, 290f, false, iconP);
                iconPath.moveTo(cx + s * 0.50f, cy - s * 0.92f);
                iconPath.lineTo(cx + s * 0.86f, cy - s * 0.42f);
                iconPath.lineTo(cx + s * 0.26f, cy - s * 0.38f);
                iconPath.close();
                iconP.setStyle(Paint.Style.FILL);
                cv.drawPath(iconPath, iconP);
                return true;
            }
            case KeyEvent.KEYCODE_SPACE: {
                // Рывок / Пробел (слот SP — крыло / двойной шеврон вверх)
                iconP.setStyle(Paint.Style.STROKE);
                iconP.setStrokeWidth(sw * 1.15f);
                iconPath.moveTo(cx - s * 0.72f, cy + s * 0.15f);
                iconPath.lineTo(cx, cy - s * 0.65f);
                iconPath.lineTo(cx + s * 0.72f, cy + s * 0.15f);
                iconPath.moveTo(cx - s * 0.55f, cy + s * 0.62f);
                iconPath.lineTo(cx + s * 0.55f, cy + s * 0.62f);
                cv.drawPath(iconPath, iconP);
                return true;
            }
            default:
                return false;
        }
    }

    private boolean isDpadKeyHeld(int keyCode)
    {
        for (int i = 0; i < dpadKeys.size(); i++) {
            int[] ks = dpadKeys.valueAt(i);
            if (ks != null) {
                for (int k : ks) if (k == keyCode) return true;
            }
        }
        return false;
    }

    private void drawStyledDpad(Canvas cv, float cx, float cy, float r, int alpha, boolean isSel)
    {
        boolean up = isDpadKeyHeld(KeyEvent.KEYCODE_DPAD_UP);
        boolean dn = isDpadKeyHeld(KeyEvent.KEYCODE_DPAD_DOWN);
        boolean lf = isDpadKeyHeld(KeyEvent.KEYCODE_DPAD_LEFT);
        boolean rt = isDpadKeyHeld(KeyEvent.KEYCODE_DPAD_RIGHT);

        // Внешняя тёмная подложка-диск с золотой каймой
        fill.setColor(0xFF140D10);
        fill.setAlpha(Math.max(10, (int) (alpha * 0.72f)));
        cv.drawCircle(cx, cy, r * 1.02f, fill);

        stroke.setColor(isSel ? 0xFFF5C542 : 0xFFD4A359);
        stroke.setStrokeWidth(Ui.dp(ctx, isSel ? 2.4f : 1.4f));
        stroke.setAlpha(isSel ? 255 : Math.min(255, (int) (alpha * 1.35f)));
        cv.drawCircle(cx, cy, r * 1.02f, stroke);

        stroke.setStrokeWidth(Ui.dp(ctx, 0.9f));
        stroke.setAlpha(Math.min(255, (int) (alpha * 0.45f)));
        cv.drawCircle(cx, cy, r * 0.88f, stroke);

        // Цельный силуэт креста
        float armW = r * 0.31f;
        float armL = r * 0.86f;
        float rad  = Ui.dp(ctx, 7);

        fill.setColor(0xFF21161A);
        fill.setAlpha(Math.min(255, (int) (alpha * 1.15f)));
        rect.set(cx - armW, cy - armL, cx + armW, cy + armL);
        cv.drawRoundRect(rect, rad, rad, fill);
        rect.set(cx - armL, cy - armW, cx + armL, cy + armW);
        cv.drawRoundRect(rect, rad, rad, fill);

        // Подсветка нажатых лучей
        int hiCol = 0xFF7A1822;
        if (up) {
            fill.setColor(hiCol); fill.setAlpha(Math.min(255, alpha + 95));
            rect.set(cx - armW, cy - armL, cx + armW, cy - armW * 0.65f);
            cv.drawRoundRect(rect, rad, rad, fill);
        }
        if (dn) {
            fill.setColor(hiCol); fill.setAlpha(Math.min(255, alpha + 95));
            rect.set(cx - armW, cy + armW * 0.65f, cx + armW, cy + armL);
            cv.drawRoundRect(rect, rad, rad, fill);
        }
        if (lf) {
            fill.setColor(hiCol); fill.setAlpha(Math.min(255, alpha + 95));
            rect.set(cx - armL, cy - armW, cx - armW * 0.65f, cy + armW);
            cv.drawRoundRect(rect, rad, rad, fill);
        }
        if (rt) {
            fill.setColor(hiCol); fill.setAlpha(Math.min(255, alpha + 95));
            rect.set(cx + armW * 0.65f, cy - armW, cx + armL, cy + armW);
            cv.drawRoundRect(rect, rad, rad, fill);
        }

        // Тонкая золотая окантовка лучей креста
        stroke.setColor(0xFFD4A359);
        stroke.setStrokeWidth(Ui.dp(ctx, 1.1f));
        stroke.setAlpha(Math.min(255, (int) (alpha * 1.25f)));
        rect.set(cx - armW, cy - armL, cx + armW, cy + armL);
        cv.drawRoundRect(rect, rad, rad, stroke);
        rect.set(cx - armL, cy - armW, cx + armL, cy + armW);
        cv.drawRoundRect(rect, rad, rad, stroke);

        // Центральный медальон
        fill.setColor(0xFF140D10);
        fill.setAlpha(Math.min(255, alpha + 45));
        cv.drawCircle(cx, cy, armW * 0.52f, fill);
        stroke.setColor(0xFFD4A359);
        stroke.setAlpha(Math.min(255, alpha + 40));
        cv.drawCircle(cx, cy, armW * 0.52f, stroke);

        // Векторные шевроны-стрелки по 4 направлениям
        float mid = r * 0.60f;
        float aw  = r * 0.14f;
        float ah  = r * 0.11f;
        drawDpadChevron(cv, cx, cy - mid, aw, ah, 0, up, alpha);
        drawDpadChevron(cv, cx, cy + mid, aw, ah, 1, dn, alpha);
        drawDpadChevron(cv, cx - mid, cy, aw, ah, 2, lf, alpha);
        drawDpadChevron(cv, cx + mid, cy, aw, ah, 3, rt, alpha);
    }

    private void drawDpadChevron(Canvas cv, float x, float y, float w, float h, int dir, boolean on, int alpha)
    {
        iconPath.reset();
        switch (dir) {
            case 0: iconPath.moveTo(x, y - h); iconPath.lineTo(x + w, y + h); iconPath.lineTo(x - w, y + h); break;
            case 1: iconPath.moveTo(x, y + h); iconPath.lineTo(x + w, y - h); iconPath.lineTo(x - w, y - h); break;
            case 2: iconPath.moveTo(x - h, y); iconPath.lineTo(x + h, y - w); iconPath.lineTo(x + h, y + w); break;
            default: iconPath.moveTo(x + h, y); iconPath.lineTo(x - h, y - w); iconPath.lineTo(x - h, y + w); break;
        }
        iconPath.close();
        iconP.reset();
        iconP.setAntiAlias(true);
        iconP.setStyle(Paint.Style.FILL);
        iconP.setColor(on ? 0xFFFFF8E8 : 0xFFE5B869);
        iconP.setAlpha(Math.min(255, (int) (alpha * (on ? 2.0f : 1.65f))));
        cv.drawPath(iconPath, iconP);
    }

    private void drawDpadArm(Canvas cv, float l, float t, float rr, float b, float corner,
                             String arrow, float ax, float ay, boolean pressed, int alpha, boolean isSel)
    {
        rect.set(l, t, rr, b);
        fill.setShader(new android.graphics.LinearGradient(
                l, t, l, b,
                pressed ? new int[]{0xFFD93B4E, 0xFF7A1422} : new int[]{0xDD2B1B21, 0xEE120A0D},
                null, android.graphics.Shader.TileMode.CLAMP));
        fill.setAlpha(pressed ? Math.min(255, alpha + 80) : alpha);
        cv.drawRoundRect(rect, corner, corner, fill);
        fill.setShader(null);

        stroke.setColor(isSel ? 0xFFF5C542 : (pressed ? 0xFFF5D07A : 0xFFD4A359));
        stroke.setAlpha(isSel ? 255 : Math.min(255, (int) (alpha * 1.35f)));
        stroke.setStrokeWidth(Ui.dp(ctx, isSel ? 2.4f : 1.4f));
        cv.drawRoundRect(rect, corner, corner, stroke);

        textP.setColor(pressed ? 0xFFFFF8E8 : 0xFFE8D5BE);
        textP.setAlpha(Math.min(255, alpha + 85));
        cv.drawText(arrow, ax, ay, textP);
    }

    // ---------------------------------------------------------------- input

    private void keyDown(int code) { SDLActivity.onNativeKeyDown(code); }
    private void keyUp(int code) { SDLActivity.onNativeKeyUp(code); }

    private void press(TouchControl c, int pointerId, float x, float y)
    {
        held.put(pointerId, c);
        if (TouchControl.DPAD.equals(c.type)) {
            updateDpad(c, pointerId, x, y);
            return;
        }
        if (TouchControl.MOUSE.equals(c.type)) {
            c.pressed = true;
            setMouseMode(!layout.mouseMode);
            return;
        }
        c.pressed = true;
        if (c.toggle) {
            c.latched = !c.latched;
            if (c.latched) keyDown(c.key); else keyUp(c.key);
        } else {
            keyDown(c.key);
        }
        invalidate();
    }

    private void release(int pointerId)
    {
        TouchControl c = held.get(pointerId);
        held.remove(pointerId);
        if (c == null)
            return;
        if (TouchControl.DPAD.equals(c.type)) {
            int[] keys = dpadKeys.get(pointerId);
            if (keys != null)
                for (int k : keys)
                    keyUp(k);
            dpadKeys.remove(pointerId);
            c.pressed = false;
            stickDx = 0f;
            stickDy = 0f;
            stickActive = false;
        } else {
            c.pressed = false;
            if (!c.toggle && !TouchControl.MOUSE.equals(c.type))
                keyUp(c.key);
        }
        invalidate();
    }

    private void updateDpad(TouchControl c, int pointerId, float x, float y)
    {
        float dx = x - px(c), dy = y - py(c);
        if (controlMode == com.hatkid.mkxpz.ui.BsPrefs.CONTROL_STICK) {
            float maxR = radius(c) * 0.52f;
            float dist = (float) Math.hypot(dx, dy);
            if (dist > maxR && dist > 0f) {
                stickDx = dx * (maxR / dist);
                stickDy = dy * (maxR / dist);
            } else {
                stickDx = dx;
                stickDy = dy;
            }
            stickActive = true;
            invalidate();
        }
        float dead = radius(c) * 0.2f;
        java.util.ArrayList<Integer> want = new java.util.ArrayList<>();
        if (Math.hypot(dx, dy) > dead) {
            double ang = Math.toDegrees(Math.atan2(dy, dx)); // 0 = right, 90 = down
            if (diagonal) {
                if (ang > -67.5 && ang < 67.5) want.add(KeyEvent.KEYCODE_DPAD_RIGHT);
                if (ang > 112.5 || ang < -112.5) want.add(KeyEvent.KEYCODE_DPAD_LEFT);
                if (ang > 22.5 && ang < 157.5) want.add(KeyEvent.KEYCODE_DPAD_DOWN);
                if (ang < -22.5 && ang > -157.5) want.add(KeyEvent.KEYCODE_DPAD_UP);
            } else {
                if (ang >= -45 && ang < 45) want.add(KeyEvent.KEYCODE_DPAD_RIGHT);
                else if (ang >= 45 && ang < 135) want.add(KeyEvent.KEYCODE_DPAD_DOWN);
                else if (ang >= -135 && ang < -45) want.add(KeyEvent.KEYCODE_DPAD_UP);
                else want.add(KeyEvent.KEYCODE_DPAD_LEFT);
            }
        }
        int[] old = dpadKeys.get(pointerId, new int[0]);
        for (int k : old)
            if (!want.contains(k))
                keyUp(k);
        int[] now = new int[want.size()];
        for (int i = 0; i < now.length; i++) {
            now[i] = want.get(i);
            boolean had = false;
            for (int k : old) had |= k == now[i];
            if (!had)
                keyDown(now[i]);
        }
        dpadKeys.put(pointerId, now);
        c.pressed = now.length > 0;
        invalidate();
    }

    private void releaseAll()
    {
        cancelMouseLongPress();
        for (int i = held.size() - 1; i >= 0; i--)
            release(held.keyAt(i));
        for (TouchControl c : layout.controls)
            if (c.latched) {
                c.latched = false;
                keyUp(c.key);
            }
        if (mousePointer >= 0) {
            SDLActivity.onNativeMouse(mouseRight ? 2 : 1, MotionEvent.ACTION_UP, 0, 0, false);
            mousePointer = -1;
        }
        if (authorMenuPtr >= 0 || authorMenuPressed) { authorMenuPtr = -1; authorMenuPressed = false; keyUp(KeyEvent.KEYCODE_ESCAPE); }
        if (authorActHoldRunnable != null) { handler.removeCallbacks(authorActHoldRunnable); authorActHoldRunnable = null; }
        if (authorActSkipHeld) { authorActSkipHeld = false; keyUp(KeyEvent.KEYCODE_CTRL_LEFT); }
        authorActPtr = -1; authorActSwiped = false;
        if (authorStickShowRunnable != null) { handler.removeCallbacks(authorStickShowRunnable); authorStickShowRunnable = null; }
        releaseAuthorStick();
        authorTapPtr = -1;
        if (pendingMouseUp != null) { handler.removeCallbacks(pendingMouseUp); pendingMouseUp.run(); }
    }
    private float authorActRadius() { return Ui.dp(ctx, 31) * globalScale; }
    private float authorActCx() { return getWidth() - Ui.dp(ctx, 54) * globalScale; }
    private float authorActCy() { return getHeight() - Ui.dp(ctx, 54) * globalScale; }

    private void drawAuthorOverlay(Canvas cv)
    {
        boolean en = com.hatkid.mkxpz.ui.BsPrefs.isEn(ctx);
        int baseAlpha = Math.max(150, Math.min(255, (int) (255 * Math.max(0.6f, globalOpacity * 1.55f))));
        float mr = authorMenuRadius(), mcx = authorMenuCx(), mcy = authorMenuCy();
        fill.setColor(authorMenuPressed ? 0xFFC22942 : 0xCC160D10);
        fill.setAlpha(authorMenuPressed ? 245 : baseAlpha);
        cv.drawCircle(mcx, mcy, mr, fill);
        stroke.setColor(authorMenuPressed ? 0xFFFAF2F3 : 0xFF8C3B4A);
        stroke.setStrokeWidth(Ui.dp(ctx, 1.6f));
        stroke.setAlpha(230);
        cv.drawCircle(mcx, mcy, mr, stroke);
        textP.setTextSize(Ui.dp(ctx, 11) * globalScale);
        textP.setColor(0xFFF3E9EB);
        textP.setAlpha(240);
        cv.drawText("ESC", mcx, mcy + textP.getTextSize() * 0.35f, textP);

        float ar = authorActRadius(), acx = authorActCx(), acy = authorActCy();
        boolean actDown = (authorActPtr >= 0);
        if (authorActSkipHeld || authorActSwiped) {
            fill.setColor(0x55C22942);
            cv.drawCircle(acx, acy, ar * 1.28f, fill);
        }
        fill.setColor(actDown ? 0xE6C22942 : 0xCC160D10);
        fill.setAlpha(actDown ? 245 : baseAlpha);
        cv.drawCircle(acx, acy, ar, fill);
        stroke.setColor(authorActSkipHeld ? 0xFFFAF2F3 : (actDown ? 0xFFF3E9EB : 0xFFC22942));
        stroke.setStrokeWidth(Ui.dp(ctx, 2.0f));
        stroke.setAlpha(240);
        cv.drawCircle(acx, acy, ar, stroke);
        stroke.setStrokeWidth(Ui.dp(ctx, 1.0f));
        stroke.setAlpha(120);
        cv.drawCircle(acx, acy, ar * 0.78f, stroke);

        String glyph = authorActSkipHeld ? "⏩" : (authorActSwiped ? "↩" : "✦");
        textP.setTextSize(Ui.dp(ctx, 16) * globalScale);
        textP.setColor(0xFFFAF2F3);
        textP.setAlpha(245);
        cv.drawText(glyph, acx, acy + textP.getTextSize() * 0.34f, textP);

        textP.setTextSize(Ui.dp(ctx, 9.5f) * globalScale);
        textP.setColor(0xFFA88E93);
        textP.setAlpha(Math.min(220, baseAlpha));
        String hint = authorActSkipHeld ? (en ? "SKIP" : "ПРОПУСК")
            : (authorActSwiped ? (en ? "BACK" : "НАЗАД") : (en ? "ACT • ↩" : "ДЕЙСТ • ↩"));
        cv.drawText(hint, acx, acy + ar + Ui.dp(ctx, 12) * globalScale, textP);

        if (authorStickVisible) {
            float sr = Ui.dp(ctx, 76) * globalScale, kr = sr * 0.36f;
            fill.setColor(0x99120A0C);
            cv.drawCircle(authorStickOriginX, authorStickOriginY, sr, fill);
            stroke.setColor(0xFF6E2B37);
            stroke.setStrokeWidth(Ui.dp(ctx, 1.2f));
            stroke.setAlpha(170);
            cv.drawCircle(authorStickOriginX, authorStickOriginY, sr * 0.80f, stroke);
            stroke.setColor(authorSprintHeld ? 0xFFC22942 : 0xFF8C3B4A);
            stroke.setStrokeWidth(Ui.dp(ctx, authorSprintHeld ? 2.6f : 1.6f));
            stroke.setAlpha(235);
            cv.drawCircle(authorStickOriginX, authorStickOriginY, sr, stroke);
            float kx = authorStickOriginX + authorStickDx, ky = authorStickOriginY + authorStickDy;
            fill.setColor(authorSprintHeld ? 0xFFC22942 : 0xFFE8B4BC);
            fill.setAlpha(235);
            cv.drawCircle(kx, ky, kr, fill);
            stroke.setColor(0xFFFAF2F3);
            stroke.setStrokeWidth(Ui.dp(ctx, 1.5f));
            cv.drawCircle(kx, ky, kr, stroke);
            if (authorSprintHeld) {
                textP.setTextSize(Ui.dp(ctx, 11));
                textP.setColor(0xFFF3E9EB);
                textP.setAlpha(245);
                cv.drawText(en ? "RUN" : "БЕГ", authorStickOriginX, authorStickOriginY - sr - Ui.dp(ctx, 7), textP);
            }
        }
        if (tapFxAlpha > 0.02f) {
            float tr = Ui.dp(ctx, 12) + (1f - tapFxAlpha) * Ui.dp(ctx, 20);
            stroke.setColor(0xFFC22942);
            stroke.setAlpha((int) (tapFxAlpha * 200));
            stroke.setStrokeWidth(Ui.dp(ctx, 2.0f));
            cv.drawCircle(tapFxX, tapFxY, tr, stroke);
            tapFxAlpha *= 0.80f;
            postInvalidateOnAnimation();
        } else tapFxAlpha = 0f;
    }

    private long lastTapSeq = 0L;
    private void sendAuthorTap(float x, float y)
    {
        tapFxX = x; tapFxY = y; tapFxAlpha = 1f;
        invalidate();
        long seq = System.currentTimeMillis();
        if (seq <= lastTapSeq) seq = lastTapSeq + 1L;
        lastTapSeq = seq;
        com.hatkid.mkxpz.ui.BsPrefs.writeTap(ctx, seq, x, y, getWidth(), getHeight());
    }

    private void updateAuthorStick(float dx, float dy)
    {
        float maxR = Ui.dp(ctx, 58) * globalScale, dist = (float) Math.hypot(dx, dy);
        if (dist > maxR && dist > 0f) { authorStickDx = dx * (maxR / dist); authorStickDy = dy * (maxR / dist); }
        else { authorStickDx = dx; authorStickDy = dy; }
        boolean wantRun = dist > maxR * 0.92f;
        if (wantRun && !authorSprintHeld) { authorSprintHeld = true; keyDown(KeyEvent.KEYCODE_SHIFT_LEFT); }
        else if (!wantRun && authorSprintHeld && lastLeftTapTime != -1L) { authorSprintHeld = false; keyUp(KeyEvent.KEYCODE_SHIFT_LEFT); }

        float dead = Ui.dp(ctx, 12) * globalScale;
        java.util.ArrayList<Integer> want = new java.util.ArrayList<>();
        if (dist > dead) {
            double ang = Math.toDegrees(Math.atan2(dy, dx));
            if (diagonal) {
                if (ang > -67.5 && ang < 67.5) want.add(KeyEvent.KEYCODE_DPAD_RIGHT);
                if (ang > 112.5 || ang < -112.5) want.add(KeyEvent.KEYCODE_DPAD_LEFT);
                if (ang > 22.5 && ang < 157.5) want.add(KeyEvent.KEYCODE_DPAD_DOWN);
                if (ang < -22.5 && ang > -157.5) want.add(KeyEvent.KEYCODE_DPAD_UP);
            } else {
                if (ang >= -45 && ang < 45) want.add(KeyEvent.KEYCODE_DPAD_RIGHT);
                else if (ang >= 45 && ang < 135) want.add(KeyEvent.KEYCODE_DPAD_DOWN);
                else if (ang >= -135 && ang < -45) want.add(KeyEvent.KEYCODE_DPAD_UP);
                else want.add(KeyEvent.KEYCODE_DPAD_LEFT);
            }
        }
        for (int k : authorStickKeys) if (!want.contains(k)) keyUp(k);
        int[] now = new int[want.size()];
        for (int i = 0; i < now.length; i++) {
            now[i] = want.get(i);
            boolean had = false;
            for (int k : authorStickKeys) had |= (k == now[i]);
            if (!had) keyDown(now[i]);
        }
        authorStickKeys = now;
        invalidate();
    }

    private void releaseAuthorStick()
    {
        for (int k : authorStickKeys) keyUp(k);
        authorStickKeys = new int[0];
        if (authorSprintHeld) { authorSprintHeld = false; keyUp(KeyEvent.KEYCODE_SHIFT_LEFT); }
        if (lastLeftTapTime == -1L) lastLeftTapTime = 0L;
        authorStickPtr = -1; authorStickVisible = false; authorStickDx = 0f; authorStickDy = 0f;
    }

    private boolean authorTouch(MotionEvent e)
    {
        int action = e.getActionMasked(), idx = e.getActionIndex(), pid = e.getPointerId(idx);
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                float x = e.getX(idx), y = e.getY(idx);
                if (authorMenuPtr < 0 && Math.hypot(x - authorMenuCx(), y - authorMenuCy()) <= authorMenuRadius() * 1.35f) {
                    authorMenuPtr = pid; authorMenuPressed = true; keyDown(KeyEvent.KEYCODE_ESCAPE); invalidate();
                    return true;
                }
                if (authorActPtr < 0 && Math.hypot(x - authorActCx(), y - authorActCy()) <= authorActRadius() * 1.40f) {
                    authorActPtr = pid; authorActDownX = x; authorActDownY = y;
                    authorActSwiped = false; authorActSkipHeld = false;
                    if (authorActHoldRunnable != null) { handler.removeCallbacks(authorActHoldRunnable); authorActHoldRunnable = null; }
                    final int fpid = pid;
                    authorActHoldRunnable = () -> {
                        if (authorActPtr == fpid && !authorActSwiped) { authorActSkipHeld = true; keyDown(KeyEvent.KEYCODE_CTRL_LEFT); invalidate(); }
                    };
                    handler.postDelayed(authorActHoldRunnable, 260);
                    invalidate();
                    return true;
                }
                if (x < getWidth() * 0.50f && authorStickPtr < 0) {
                    long now = SystemClock.uptimeMillis();
                    boolean dbl = (now - lastLeftTapTime) <= 340L && Math.hypot(x - lastLeftTapX, y - lastLeftTapY) <= Ui.dp(ctx, 76);
                    authorStickPtr = pid; authorStickOriginX = x; authorStickOriginY = y;
                    authorStickDx = 0f; authorStickDy = 0f; authorStickDownTime = now;
                    if (authorStickShowRunnable != null) { handler.removeCallbacks(authorStickShowRunnable); authorStickShowRunnable = null; }
                    if (dbl) {
                        lastLeftTapTime = -1L; authorStickVisible = true;
                        if (!authorSprintHeld) { authorSprintHeld = true; keyDown(KeyEvent.KEYCODE_SHIFT_LEFT); }
                        invalidate();
                    } else {
                        authorStickVisible = false;
                        final int fpid = pid;
                        authorStickShowRunnable = () -> { if (authorStickPtr == fpid) { authorStickVisible = true; invalidate(); } };
                        handler.postDelayed(authorStickShowRunnable, 130);
                    }
                    return true;
                }
                if (authorTapPtr < 0) { authorTapPtr = pid; authorTapDownX = x; authorTapDownY = y; authorTapMoved = false; }
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) {
                    int id = e.getPointerId(i);
                    float x = e.getX(i), y = e.getY(i);
                    if (id == authorActPtr) {
                        if (!authorActSwiped && !authorActSkipHeld && Math.hypot(x - authorActDownX, y - authorActDownY) > Ui.dp(ctx, 22)) {
                            authorActSwiped = true;
                            if (authorActHoldRunnable != null) { handler.removeCallbacks(authorActHoldRunnable); authorActHoldRunnable = null; }
                            invalidate();
                        }
                    } else if (id == authorStickPtr) {
                        float dx = x - authorStickOriginX, dy = y - authorStickOriginY;
                        if (!authorStickVisible && Math.hypot(dx, dy) > Ui.dp(ctx, 12)) {
                            if (authorStickShowRunnable != null) { handler.removeCallbacks(authorStickShowRunnable); authorStickShowRunnable = null; }
                            authorStickVisible = true;
                        }
                        if (authorStickVisible) updateAuthorStick(dx, dy);
                    } else if (id == authorTapPtr && Math.hypot(x - authorTapDownX, y - authorTapDownY) > Ui.dp(ctx, 26)) {
                        authorTapMoved = true;
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_CANCEL:
                if (action == MotionEvent.ACTION_CANCEL) { releaseAll(); return true; }
                if (pid == authorMenuPtr) {
                    authorMenuPtr = -1; authorMenuPressed = false; keyUp(KeyEvent.KEYCODE_ESCAPE); invalidate();
                } else if (pid == authorActPtr) {
                    if (authorActHoldRunnable != null) { handler.removeCallbacks(authorActHoldRunnable); authorActHoldRunnable = null; }
                    if (authorActSkipHeld) { authorActSkipHeld = false; keyUp(KeyEvent.KEYCODE_CTRL_LEFT); }
                    else {
                        final int keyToPulse = authorActSwiped ? KeyEvent.KEYCODE_X : KeyEvent.KEYCODE_Z;
                        keyDown(keyToPulse);
                        handler.postDelayed(() -> keyUp(keyToPulse), 55);
                    }
                    authorActPtr = -1; authorActSwiped = false; invalidate();
                } else if (pid == authorStickPtr) {
                    if (authorStickShowRunnable != null) { handler.removeCallbacks(authorStickShowRunnable); authorStickShowRunnable = null; }
                    boolean wasStick = authorStickVisible;
                    long dur = SystemClock.uptimeMillis() - authorStickDownTime;
                    releaseAuthorStick();
                    if (!wasStick && dur <= 320L) {
                        lastLeftTapTime = SystemClock.uptimeMillis();
                        lastLeftTapX = e.getX(idx); lastLeftTapY = e.getY(idx);
                        sendAuthorTap(e.getX(idx), e.getY(idx));
                    }
                    invalidate();
                } else if (pid == authorTapPtr) {
                    authorTapPtr = -1;
                    if (!authorTapMoved) sendAuthorTap(e.getX(idx), e.getY(idx));
                }
                return true;
        }
        return true;
    }

    private void mouse(int action, float x, float y)
    {
        // the SDL surface has the same size and position as this overlay
        int button = mouseRight ? 2 : 1;
        SDLActivity.onNativeMouse(action == MotionEvent.ACTION_MOVE ? 0 : button, action, x, y, false);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e)
    {
        if (getVisibility() != VISIBLE)
            return false;
        if (editing)
            return editTouch(e);
        if (autoHidden)
            return false;
        if (controlMode == com.hatkid.mkxpz.ui.BsPrefs.CONTROL_AUTHOR)
            return authorTouch(e);
        int action = e.getActionMasked();
        int idx = e.getActionIndex();
        int pid = e.getPointerId(idx);
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                float x = e.getX(idx), y = e.getY(idx);
                TouchControl c = hit(x, y);
                if (c != null) {
                    if (c.key == KEYCODE_SKILL_FOLDER) {
                        skillFolderOpen = !skillFolderOpen;
                        invalidate();
                        return true;
                    }
                    press(c, pid, x, y);
                    return true;
                }
                if (layout.mouseMode && mousePointer < 0) {
                    mousePointer = pid;
                    mouseRight = false;
                    mouse(MotionEvent.ACTION_MOVE, x, y);
                    mouse(MotionEvent.ACTION_DOWN, x, y);
                    mouseStartX = x;
                    mouseStartY = y;
                    final float fx = x, fy = y;
                    longPress = () -> {
                        if (mousePointer != pid) return;
                        longPress = null;
                        // long press: turn it into a right click
                        mouse(MotionEvent.ACTION_UP, fx, fy);
                        mouseRight = true;
                        mouse(MotionEvent.ACTION_DOWN, fx, fy);
                    };
                    handler.postDelayed(longPress, 550);
                    return true;
                }
                // first finger outside the controls: let the game get it
                return action == MotionEvent.ACTION_POINTER_DOWN;
            }
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) {
                    int id = e.getPointerId(i);
                    float x = e.getX(i), y = e.getY(i);
                    if (id == mousePointer) {
                        if (longPress != null && Math.hypot(x - mouseStartX, y - mouseStartY) > touchSlop)
                            cancelMouseLongPress();
                        mouse(MotionEvent.ACTION_MOVE, x, y);
                        continue;
                    }
                    TouchControl c = held.get(id);
                    if (c == null)
                        continue;
                    if (TouchControl.DPAD.equals(c.type)) {
                        updateDpad(c, id, x, y);
                    } else if (!c.toggle && !TouchControl.MOUSE.equals(c.type)) {
                        // slide from one button to another
                        TouchControl n = hit(x, y);
                        if (n != null && n != c && n.key != KEYCODE_SKILL_FOLDER && TouchControl.BUTTON.equals(n.type) && !n.toggle) {
                            release(id);
                            press(n, id, x, y);
                        }
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_CANCEL:
                if (action == MotionEvent.ACTION_CANCEL) {
                    releaseAll();
                    return true;
                }
                if (pid == mousePointer) {
                    cancelMouseLongPress();
                    mouse(MotionEvent.ACTION_UP, e.getX(idx), e.getY(idx));
                    mousePointer = -1;
                    mouseRight = false;
                } else {
                    release(pid);
                }
                return true;
        }
        return true;
    }

    // --------------------------------------------------------------- editor

    public boolean isEditing() { return editing; }

    public void startEditor()
    {
        if (editing)
            return;
        releaseAll();
        editing = true;
        setVisibility(VISIBLE);
        buildToolbar();
        select(null);
        invalidate();
    }

    public void stopEditor(boolean save)
    {
        if (!editing)
            return;
        editing = false;
        if (save) {
            layout.save(ctx, gameId);
            if (listener != null)
                listener.onLayoutSaved(layout);
        } else {
            layout = TouchLayout.load(ctx, gameId, oneshot);
        }
        if (toolbar != null) {
            removeView(toolbar);
            toolbar = null;
        }
        selected = null;
        invalidate();
        if (listener != null)
            listener.onEditorClosed();
    }

    private Button tb(String text, View.OnClickListener l)
    {
        Button b = new Button(ctx);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setTextColor(0xFF141414);
        b.setBackground(Ui.rounded(0xFFC22942, Ui.dp(ctx, 8)));
        b.setPadding(Ui.dp(ctx, 8), 0, Ui.dp(ctx, 8), 0);
        b.setMinHeight(0);
        b.setMinimumHeight(Ui.dp(ctx, 34));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 34));
        lp.setMargins(Ui.dp(ctx, 3), 0, Ui.dp(ctx, 3), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private void buildToolbar()
    {
        toolbar = new LinearLayout(ctx);
        toolbar.setOrientation(LinearLayout.VERTICAL);
        toolbar.setBackgroundColor(0xEB141414);
        int p = Ui.dp(ctx, 6);
        toolbar.setPadding(p, p, p, p);

        LinearLayout row1 = new LinearLayout(ctx);
        row1.setGravity(Gravity.CENTER_VERTICAL);
        row1.addView(tb("+ Кнопка", v -> addDialog()));
        row1.addView(tb("Правка", v -> { if (selected != null) editDialog(selected); }));
        row1.addView(tb("Удалить", v -> {
            if (selected != null) {
                layout.controls.remove(selected);
                select(null);
            }
        }));
        CheckBox mouse = new CheckBox(ctx);
        mouse.setText("Мышь");
        mouse.setTextColor(0xFFF3E9EB);
        mouse.setChecked(layout.mouseMode);
        mouse.setOnCheckedChangeListener((b, on) -> layout.mouseMode = on);
        row1.addView(mouse);
        row1.addView(tb("Сброс", v -> {
            layout = oneshot ? TouchLayout.oneshotDefault() : TouchLayout.genericDefault();
            mouse.setChecked(layout.mouseMode);
            select(null);
        }));
        row1.addView(tb("Отмена", v -> stopEditor(false)));
        row1.addView(tb("Готово", v -> stopEditor(true)));
        toolbar.addView(row1);

        LinearLayout row2 = new LinearLayout(ctx);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        selLabel = Ui.text(ctx, "", 12, Color.WHITE);
        selLabel.setPadding(Ui.dp(ctx, 4), 0, Ui.dp(ctx, 8), 0);
        row2.addView(selLabel);
        row2.addView(Ui.text(ctx, "Размер", 12, 0xFFB8B4AE));
        sizeBar = new SeekBar(ctx);
        sizeBar.setMax(260); // 30..290 dp
        sizeBar.setOnSeekBarChangeListener(new Seek(v -> { if (selected != null) { selected.size = 30 + v; invalidate(); } }));
        row2.addView(sizeBar, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row2.addView(Ui.text(ctx, "Прозр.", 12, 0xFFB8B4AE));
        alphaBar = new SeekBar(ctx);
        alphaBar.setMax(100);
        alphaBar.setOnSeekBarChangeListener(new Seek(v -> { if (selected != null) { selected.opacity = Math.max(5, v); invalidate(); } }));
        row2.addView(alphaBar, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        toolbar.addView(row2);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        addView(toolbar, lp);
    }

    private static class Seek implements SeekBar.OnSeekBarChangeListener
    {
        interface F { void set(int v); }
        private final F f;
        Seek(F f) { this.f = f; }
        @Override public void onProgressChanged(SeekBar s, int v, boolean user) { if (user) f.set(v); }
        @Override public void onStartTrackingTouch(SeekBar s) {}
        @Override public void onStopTrackingTouch(SeekBar s) {}
    }

    private void select(TouchControl c)
    {
        selected = c;
        if (selLabel != null) {
            selLabel.setText(c == null ? "Выбери кнопку"
                : (TouchControl.DPAD.equals(c.type) ? (isStickMode() ? "Стик" : "Крест") : TouchControl.MOUSE.equals(c.type) ? "Мышь" : c.label));
            sizeBar.setEnabled(c != null);
            alphaBar.setEnabled(c != null);
            if (c != null) {
                sizeBar.setProgress((int) c.size - 30);
                alphaBar.setProgress(c.opacity);
            }
        }
        invalidate();
    }

    private boolean editTouch(MotionEvent e)
    {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                TouchControl c = hit(x, y);
                select(c);
                if (c != null) {
                    dragDx = px(c) - x;
                    dragDy = py(c) - y;
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (selected != null && getWidth() > 0 && getHeight() > 0) {
                    selected.x = clamp((x + dragDx) / getWidth());
                    selected.y = clamp((y + dragDy) / getHeight());
                    invalidate();
                }
                return true;
        }
        return true;
    }

    private static float clamp(float v) { return Math.max(0.02f, Math.min(0.98f, v)); }

    private android.app.AlertDialog showStyledTouchDialog(String title, View body, LinearLayout footer)
    {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(ctx, 16);
        card.setPadding(p, p, p, p);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(Ui.dp(ctx, 14));
        bg.setColor(0xF2181116);
        bg.setStroke(Ui.dp(ctx, 1), 0xFFE5B869);
        card.setBackground(bg);

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextColor(0xFFE5B869);
        tvTitle.setTextSize(17);
        tvTitle.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.bottomMargin = Ui.dp(ctx, 12);
        card.addView(tvTitle, tlp);

        android.widget.ScrollView sv = new android.widget.ScrollView(ctx);
        sv.addView(body);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        card.addView(sv, slp);

        if (footer != null) {
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            flp.topMargin = Ui.dp(ctx, 12);
            card.addView(footer, flp);
        }

        AlertDialog dlg = new AlertDialog.Builder(ctx).setView(card).create();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
        }
        dlg.show();
        return dlg;
    }

    private TextView makeStyledTouchBtn(String label, int fillColor, int strokeColor)
    {
        TextView b = new TextView(ctx);
        b.setText(label);
        b.setTextColor(0xFFF3E4CE);
        b.setTextSize(13);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setGravity(android.view.Gravity.CENTER);
        b.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 9), Ui.dp(ctx, 14), Ui.dp(ctx, 9));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(Ui.dp(ctx, 10));
        bg.setColor(fillColor);
        bg.setStroke(Ui.dp(ctx, 1), strokeColor);
        b.setBackground(bg);
        return b;
    }

    private void addDialog()
    {
        String[] names = new String[TouchLayout.KEYS.length + 2];
        names[0] = "D-pad";
        names[1] = ctx.getString(R.string.touch_mouse_button);
        for (int i = 0; i < TouchLayout.KEYS.length; i++)
            names[i + 2] = (String) TouchLayout.KEYS[i][0];

        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        final AlertDialog[] ref = new AlertDialog[1];

        for (int i = 0; i < names.length; i++) {
            final int which = i;
            TextView row = makeStyledTouchBtn(names[i], 0xAA23181E, 0x55A88864);
            row.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = Ui.dp(ctx, 6);
            row.setOnClickListener(v -> {
                if (ref[0] != null) ref[0].dismiss();
                TouchControl c;
                if (which == 0)
                    c = new TouchControl(TouchControl.DPAD, 0, "", 0.5f, 0.5f, 150);
                else if (which == 1)
                    c = new TouchControl(TouchControl.MOUSE, 0, "", 0.5f, 0.5f, 50);
                else {
                    Object[] k = TouchLayout.KEYS[which - 2];
                    String label = ((String) k[0]).replaceAll(" \\(.*\\)", "");
                    c = new TouchControl(TouchControl.BUTTON, (Integer) k[1], label, 0.5f, 0.5f, 54);
                }
                layout.controls.add(c);
                select(c);
                if (TouchControl.BUTTON.equals(c.type))
                    editDialog(c);
            });
            body.addView(row, rlp);
        }

        LinearLayout footer = new LinearLayout(ctx);
        footer.setGravity(android.view.Gravity.END);
        TextView cancel = makeStyledTouchBtn(ctx.getString(R.string.cancel), 0xCC241B20, 0x77A88864);
        cancel.setOnClickListener(v -> { if (ref[0] != null) ref[0].dismiss(); });
        footer.addView(cancel);

        ref[0] = showStyledTouchDialog(ctx.getString(R.string.touch_add), body, footer);
    }

    /** Change the text and the hold-toggle of a button. */
    private void editDialog(TouchControl c)
    {
        if (!TouchControl.BUTTON.equals(c.type))
            return;
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);

        EditText name = new EditText(ctx);
        name.setSingleLine(true);
        name.setText(c.label);
        name.setTextColor(0xFFF3E4CE);
        name.setHintTextColor(0x88CEC2B5);
        name.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 10), Ui.dp(ctx, 12), Ui.dp(ctx, 10));
        android.graphics.drawable.GradientDrawable ebg = new android.graphics.drawable.GradientDrawable();
        ebg.setCornerRadius(Ui.dp(ctx, 8));
        ebg.setColor(0xCC23181E);
        ebg.setStroke(Ui.dp(ctx, 1), 0x88E5B869);
        name.setBackground(ebg);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nlp.bottomMargin = Ui.dp(ctx, 10);
        box.addView(name, nlp);

        final boolean[] isToggle = { c.toggle };
        TextView toggleBtn = makeStyledTouchBtn(
                (isToggle[0] ? "☑  " : "☐  ") + ctx.getString(R.string.touch_toggle),
                isToggle[0] ? 0xCC7A1822 : 0xAA23181E,
                isToggle[0] ? 0xFFE5B869 : 0x55A88864);
        toggleBtn.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
        toggleBtn.setOnClickListener(v -> {
            isToggle[0] = !isToggle[0];
            toggleBtn.setText((isToggle[0] ? "☑  " : "☐  ") + ctx.getString(R.string.touch_toggle));
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(Ui.dp(ctx, 10));
            bg.setColor(isToggle[0] ? 0xCC7A1822 : 0xAA23181E);
            bg.setStroke(Ui.dp(ctx, 1), isToggle[0] ? 0xFFE5B869 : 0x55A88864);
            toggleBtn.setBackground(bg);
        });
        box.addView(toggleBtn);

        LinearLayout footer = new LinearLayout(ctx);
        footer.setGravity(android.view.Gravity.END);
        final AlertDialog[] ref = new AlertDialog[1];

        TextView cancel = makeStyledTouchBtn(ctx.getString(R.string.cancel), 0xCC241B20, 0x77A88864);
        cancel.setOnClickListener(v -> { if (ref[0] != null) ref[0].dismiss(); });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.rightMargin = Ui.dp(ctx, 8);
        footer.addView(cancel, clp);

        TextView ok = makeStyledTouchBtn("OK", 0xDD7A1822, 0xFFE5B869);
        ok.setOnClickListener(v -> {
            c.label = name.getText().toString().trim();
            c.toggle = isToggle[0];
            invalidate();
            if (ref[0] != null) ref[0].dismiss();
        });
        footer.addView(ok);

        ref[0] = showStyledTouchDialog(ctx.getString(R.string.touch_edit_button), box, footer);
    }
}
