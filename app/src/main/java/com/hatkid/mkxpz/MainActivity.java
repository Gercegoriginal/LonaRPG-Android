package com.hatkid.mkxpz;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Vibrator;
import android.os.VibrationEffect;
import android.os.storage.OnObbStateChangeListener;
import android.os.storage.StorageManager;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.RelativeLayout;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.libsdl.app.SDLActivity;

import com.hatkid.mkxpz.filemanager.FileManagerActivity;
import com.hatkid.mkxpz.gamepad.Gamepad;
import com.hatkid.mkxpz.gamepad.GamepadConfig;
import com.hatkid.mkxpz.analyzer.GameAnalyzer;
import com.hatkid.mkxpz.touch.TouchLayout;
import com.hatkid.mkxpz.touch.TouchOverlay;
import com.hatkid.mkxpz.oneshot.OneshotBridge;
import com.hatkid.mkxpz.ui.BackHandler;
import com.hatkid.mkxpz.ui.SideDrawer;
import com.hatkid.mkxpz.ui.Ui;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/**
 * Runs one game with mkxp-z (SDL). Lives in its own process (":game") so the
 * HACK of exiting the process on quit (Ruby cannot be re-initialized) does
 * not kill the launcher.
 */
public class MainActivity extends SDLActivity
{
    public static final String EXTRA_GAME_PATH = "mkxpz.game_path";
    public static final String EXTRA_GAME_TITLE = "mkxpz.game_title";
    public static final String EXTRA_GAME_ID = "mkxpz.game_id";
    public static final String EXTRA_RGSS = "mkxpz.rgss";
    public static final String EXTRA_SCRIPTS = "mkxpz.scripts";
    public static final String EXTRA_ONESHOT = "mkxpz.oneshot";
    public static final String ACTION_OPEN_JOURNAL = "com.hatkid.mkxpz.OPEN_JOURNAL";

    private static final String TAG = "mkxp-z[Activity]";

    /** Read from native code (main.cpp) when the SDL thread starts. */
    private static String GAME_PATH = AppPaths.traditional().getAbsolutePath();
    private static String OBB_MAIN_FILENAME;
    private static String CONFIG_PATH;
    private static boolean DEBUG = false;

    protected boolean mStarted = false;

    private StorageManager mStorageManager;

    // In-screen gamepad
    private final Gamepad mGamepad = new Gamepad();
    private boolean mGamepadInvisible = false;
    private boolean mGamepadWanted = true;
    // On-screen touch controls (editable, per game)
    private TouchOverlay mTouch;
    private String mGameId = "default";
    private JSONObject mAnalysis;

    // In-game Android menu
    private SideDrawer mDrawer;
    private ImageButton mMenuButton;
    private BackHandler mBack;

    private boolean mIsOneShot;
    private String mGameTitle = "mkxp-z";
    private OneshotBridge mOneshot;

    public static MainActivity instance()
    {
        return (MainActivity) mSingleton;
    }

    private void runSDLThread()
    {
        if (!mStarted)
            Log.i(TAG, "Game path: " + GAME_PATH);

        mStarted = true;

        // Run (resume) native SDL thread
        if (mHasMultiWindow)
            resumeNativeThread();
    }

    OnObbStateChangeListener obbListener = new OnObbStateChangeListener()
    {
        @Override
        public void onObbStateChange(String path, int state)
        {
            super.onObbStateChange(path, state);
            Log.v(TAG, "OBB state of " + path + " changed to " + state);

            switch (state) {
                case OnObbStateChangeListener.MOUNTED:
                    GAME_PATH = mStorageManager.getMountedObbPath(path);
                    break;
                case OnObbStateChangeListener.UNMOUNTED:
                    break;
                default:
                    Log.e(TAG, "Failed to mount OBB " + path + ": Got state " + state);
                    break;
            }
            runSDLThread();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState)
    {
        // Everything the native side reads at startup must be ready before
        // SDLActivity.onCreate() (which loads the libraries).
        prepareLaunch(getIntent());

        super.onCreate(savedInstanceState);

        mStorageManager = (StorageManager) getSystemService(STORAGE_SERVICE);
        OBB_MAIN_FILENAME = getObbDir() + "/main.1." + getPackageName() + ".obb";

        try {
            ActivityInfo actInfo = getPackageManager().getActivityInfo(getComponentName(), PackageManager.GET_META_DATA);
            if (actInfo.metaData != null)
                DEBUG = actInfo.metaData.getBoolean("mkxp_debug");
        } catch (PackageManager.NameNotFoundException e) {
            Log.w(TAG, "Failed to read debug flag: " + e);
        }

        if (mLayout == null)
            return; // broken libraries, SDL shows the error

        // In-screen gamepad
        mGamepadWanted = Prefs.showGamepad(this);
        mGamepadInvisible = (isAndroidTV() || isChromebook());
        GamepadConfig gpadConfig = new GamepadConfig();
        gpadConfig.opacity = Prefs.gamepadOpacity(this);
        gpadConfig.scale = Prefs.gamepadScale(this);
        gpadConfig.diagonalMovement = Prefs.gamepadDiagonal(this);
        if (mIsOneShot) {
            gpadConfig.labels.put(gpadConfig.keycodeC, "OK");
            gpadConfig.labels.put(gpadConfig.keycodeB, "BACK");
            gpadConfig.labels.put(gpadConfig.keycodeA, "RUN");
            gpadConfig.labels.put(gpadConfig.keycodeX, "MENU");
            gpadConfig.labels.put(gpadConfig.keycodeY, "ITEMS");
            gpadConfig.labels.put(gpadConfig.keycodeR, "FAST");
        }
        // Physical controllers still go through Gamepad; its fixed on-screen
        // layout is replaced by the editable TouchOverlay.
        mGamepad.init(gpadConfig, true);
        mGamepad.setOnKeyDownListener(SDLActivity::onNativeKeyDown);
        mGamepad.setOnKeyUpListener(SDLActivity::onNativeKeyUp);
        mGamepad.attachTo(this, mLayout);
        mGamepad.setVisible(false);

        mTouch = new TouchOverlay(this, mGameId, mIsOneShot);
        mTouch.setGlobal(com.hatkid.mkxpz.ui.BsPrefs.getButtonOpacity(this), 100, true);
        mTouch.setListener(new TouchOverlay.Listener() {
            @Override public void onLayoutSaved(TouchLayout layout) {
                Toast.makeText(MainActivity.this, R.string.touch_done, Toast.LENGTH_SHORT).show();
            }
            @Override public void onEditorClosed() {
                mTouch.setVisibility(mGamepadWanted ? android.view.View.VISIBLE : android.view.View.GONE);
                if (mMenuButton != null) mMenuButton.setVisibility(android.view.View.VISIBLE);
            }
        });
        mLayout.addView(mTouch, new RelativeLayout.LayoutParams(
            RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT));
        if (!mGamepadWanted || mGamepadInvisible)
            mTouch.setVisibility(android.view.View.GONE);

        buildOverlay();

        if (mIsOneShot) {
            mOneshot = new OneshotBridge(this, new File(GAME_PATH), (RelativeLayout) mLayout);
            // The drawer was built by buildOverlay() before the bridge existed:
            // rebuild it so the OneShot section (journal, desktop) shows up.
            rebuildDrawer();
        }

        mBack = new BackHandler(this, () -> {
            onGameBack();
            return true;
        });

        handleIntentAction(getIntent());
    }

    /** Resolves the game folder and writes the launcher config for mkxp-z. */
    private void prepareLaunch(Intent intent)
    {
        String path = intent == null ? null : intent.getStringExtra(EXTRA_GAME_PATH);
        if (path == null)
            path = AppPaths.traditional().getAbsolutePath();
        GAME_PATH = path;

        String title = intent == null ? null : intent.getStringExtra(EXTRA_GAME_TITLE);
        mGameTitle = title == null ? new File(path).getName() : title;
        mIsOneShot = intent != null && intent.getBooleanExtra(EXTRA_ONESHOT, false);
        int rgss = intent == null ? 0 : intent.getIntExtra(EXTRA_RGSS, 0);
        String scripts = intent == null ? null : intent.getStringExtra(EXTRA_SCRIPTS);
        String id = intent == null ? null : intent.getStringExtra(EXTRA_GAME_ID);
        if (id == null)
            id = "default";
        mGameId = id;

        // Game analyzer: engine, scripts file and compatibility patches
        try {
            mAnalysis = GameAnalyzer.loadOrAnalyze(this, new File(path), id, false);
            if (rgss <= 0)
                rgss = mAnalysis.optInt("rgssVersion", 0);
            // Game.ini missing or pointing at the wrong scripts file: write a
            // working one (the original is kept as Game.ini.orig)
            if (!"ok".equals(mAnalysis.optString("iniStatus", "ok"))) {
                if (title != null && !title.isEmpty())
                    mAnalysis.put("title", title);
                String st = GameAnalyzer.ensureIni(new File(path), mAnalysis);
                Log.i(TAG, "Game.ini: " + st);
                try (OutputStream o = new FileOutputStream(GameAnalyzer.fileFor(this, id))) {
                    o.write(mAnalysis.toString(2).getBytes("UTF-8"));
                } catch (Exception ignored) {}
            }
            // and tell mkxp-z directly in any case (read-only folders, archives)
            if (scripts == null && mAnalysis.has("scripts"))
                scripts = mAnalysis.optString("scripts");
            if ("oneshot".equals(mAnalysis.optString("game")))
                mIsOneShot = true;
        } catch (Exception e) {
            Log.w(TAG, "Game analysis failed", e);
        }

        try {
            JSONObject conf = new JSONObject();
            if (rgss > 0)
                conf.put("rgssVersion", rgss);
            if (scripts != null)
                conf.put("gameScripts", scripts);
            if (title != null) {
                conf.put("gameTitle", title);
                conf.put("windowTitle", title);
            }
            JSONArray preload = new JSONArray();
            // Real fullscreen: hides status and navigation bars (immersive)
            conf.put("fullscreen", true);
            // Mobile GPU drivers often need these to draw tilemaps/text right
            conf.put("subImageFix", Prefs.gpuFix(this));
            if (mIsOneShot) {
                File script = extractAsset("oneshot/oneshot_android.rb", "oneshot_android.rb");
                if (script != null)
                    preload.put(script.getAbsolutePath());
                // OneShot always runs at 60 FPS with its own pacing
                conf.put("fixedFramerate", 60);
                conf.put("frameSkip", false);
                conf.put("smoothScaling", com.hatkid.mkxpz.ui.BsPrefs.isSmoothScaling(this));
            }
            if (mAnalysis != null && GameAnalyzer.contains(mAnalysis.optJSONArray("patches"), "win32api")) {
                File script = extractAsset("patches/win32api.rb", "patch_win32api.rb");
                if (script != null)
                    preload.put(script.getAbsolutePath());
            }
            boolean moderate = com.hatkid.mkxpz.ui.BsPrefs.isModerateAspect(this);
            writeWideFlag(moderate);
            com.hatkid.mkxpz.ui.BsPrefs.syncTouchModeFile(this, com.hatkid.mkxpz.ui.BsPrefs.getControlMode(this));
            com.hatkid.mkxpz.ui.BsPrefs.clearTap(this);
            conf.put("fixedAspectRatio", true);
            conf.put("solidFonts", false);
            int upMode = com.hatkid.mkxpz.ui.BsPrefs.getUpscaleMode(this);
            conf.put("smoothScaling", upMode == com.hatkid.mkxpz.ui.BsPrefs.UPSCALE_SHARP || upMode == com.hatkid.mkxpz.ui.BsPrefs.UPSCALE_SMOOTH);
            conf.put("integerScalingActive", upMode == com.hatkid.mkxpz.ui.BsPrefs.UPSCALE_SHARP || upMode == com.hatkid.mkxpz.ui.BsPrefs.UPSCALE_INTEGER);
            conf.put("integerScalingLastMile", upMode == com.hatkid.mkxpz.ui.BsPrefs.UPSCALE_SHARP);
            File bsPatch = extractAsset("patches/lona_patch.rb", "patch_lona.rb");
        extractAsset("patches/CryptoWallet.png", "CryptoWallet.png");
            if (bsPatch != null)
                preload.put(bsPatch.getAbsolutePath());
            if (preload.length() > 0)
                conf.put("preloadScript", preload);

            // RTP (standard RPG Maker graphics/sounds most XP/VX games need):
            // mkxp-z/RTP/<Standard|RPGVX|RPGVXAce> on the storage or in app storage
            JSONArray rtp = new JSONArray();
            int rv = rgss > 0 ? rgss : 1;
            String rtpName = rv == 3 ? "RPGVXAce" : rv == 2 ? "RPGVX" : "Standard";
            for (File base : new File[] {new File(AppPaths.traditional(), "RTP"), new File(AppPaths.root(this), "RTP")}) {
                File d = new File(base, rtpName);
                if (new File(d, "Graphics").isDirectory())
                    rtp.put(d.getAbsolutePath());
                else if (new File(base, "Graphics").isDirectory())
                    rtp.put(base.getAbsolutePath());
            }
            if (rtp.length() > 0)
                conf.put("RTP", rtp);

            File out = new File(AppPaths.runtime(this), "launch_" + id + ".json");
            try (OutputStream os = new FileOutputStream(out)) {
                os.write(conf.toString(2).getBytes("UTF-8"));
            }
            CONFIG_PATH = out.getAbsolutePath();
        } catch (Exception e) {
            Log.e(TAG, "Cannot write launcher config", e);
            CONFIG_PATH = null;
        }
    }

    private File extractAsset(String asset, String name)
    {
        File out = new File(AppPaths.runtime(this), name);
        try (InputStream in = getAssets().open(asset); OutputStream os = new FileOutputStream(out)) {
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) > 0)
                os.write(buf, 0, r);
            return out;
        } catch (Exception e) {
            Log.e(TAG, "Cannot extract " + asset, e);
            return null;
        }
    }

    private static volatile boolean sShowFps;
    private android.widget.TextView mFpsView;

    /** Called by the Ruby layer about once per second ("fps" bridge command). */
    public void reportFps(final String fps)
    {
        if (!sShowFps || mFpsView == null)
            return;
        runOnUiThread(() -> mFpsView.setText(fps + " FPS"));
    }

    /** Saves this game's log (logcat) to Documents and offers to share it. */
    private void exportLog()
    {
        new Thread(() -> {
            File out = new File(AppPaths.documents(this), "mkxp-z-log.txt");
            try {
                String[] cmd = Build.VERSION.SDK_INT >= 24
                    ? new String[] {"logcat", "-d", "-v", "time", "--pid=" + android.os.Process.myPid()}
                    : new String[] {"logcat", "-d", "-v", "time"};
                Process proc = Runtime.getRuntime().exec(cmd);
                try (InputStream in = proc.getInputStream(); OutputStream os = new FileOutputStream(out)) {
                    String header = "mkxp-z " + Build.MANUFACTURER + " " + Build.MODEL + " Android "
                        + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\nGame: " + GAME_PATH + "\n\n";
                    os.write(header.getBytes("UTF-8"));
                    byte[] buf = new byte[65536];
                    int r;
                    while ((r = in.read(buf)) > 0)
                        os.write(buf, 0, r);
                }
                runOnUiThread(() -> {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("text/plain");
                    share.putExtra(Intent.EXTRA_STREAM, com.hatkid.mkxpz.provider.FilesProvider.uriFor(this, out));
                    share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try {
                        startActivity(Intent.createChooser(share, getString(R.string.export_log)));
                    } catch (Exception e) {
                        android.widget.Toast.makeText(this, out.getAbsolutePath(), android.widget.Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Ui.error(this, String.valueOf(e.getMessage())));
            }
        }, "mkxpz-log").start();
    }

    /**
     * Games run at 60 FPS: on 90/120 Hz screens, ask for a 60 Hz mode so
     * every frame is shown for the same time (no judder / stutter).
     */
    private void preferSixtyHertz()
    {
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                android.view.Display d = getWindowManager().getDefaultDisplay();
                android.view.Display.Mode cur = d.getMode();
                for (android.view.Display.Mode m : d.getSupportedModes()) {
                    if (m.getPhysicalWidth() == cur.getPhysicalWidth()
                        && m.getPhysicalHeight() == cur.getPhysicalHeight()
                        && Math.abs(m.getRefreshRate() - 60f) < 1f) {
                        android.view.WindowManager.LayoutParams lp = getWindow().getAttributes();
                        if (lp.preferredDisplayModeId != m.getModeId()) {
                            lp.preferredDisplayModeId = m.getModeId();
                            getWindow().setAttributes(lp);
                        }
                        break;
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= 30 && mSurface != null) {
                android.view.Surface s = mSurface.getHolder().getSurface();
                if (s != null && s.isValid())
                    s.setFrameRate(60f, android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Cannot set 60 Hz: " + t);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus)
    {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus)
            preferSixtyHertz();
    }

    private void buildOverlay()
    {
        sShowFps = com.hatkid.mkxpz.ui.BsPrefs.isShowFps(this);
        mFpsView = new android.widget.TextView(this);
        mFpsView.setTextColor(0xFFE5B869);
        mFpsView.setTextSize(11);
        android.graphics.drawable.GradientDrawable fpsBg = new android.graphics.drawable.GradientDrawable();
        fpsBg.setColor(0xC8140D10);
        fpsBg.setStroke(Math.max(1, Ui.dp(this, 1)), 0x88D4A359);
        fpsBg.setCornerRadius(Ui.dp(this, 10));
        mFpsView.setBackground(fpsBg);
        mFpsView.setPadding(Ui.dp(this, 8), Ui.dp(this, 3), Ui.dp(this, 8), Ui.dp(this, 3));
        mFpsView.setText("-- FPS");
        mFpsView.setVisibility(sShowFps ? android.view.View.VISIBLE : android.view.View.GONE);
        RelativeLayout.LayoutParams flp = new RelativeLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        // Translucent dark-gold menu button (top-right)
        mMenuButton = new ImageButton(this);
        mMenuButton.setImageResource(R.drawable.ic_menu);
        android.graphics.drawable.GradientDrawable mbBg = new android.graphics.drawable.GradientDrawable();
        mbBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        mbBg.setColor(0xC8140D10);
        mbBg.setStroke(Math.max(1, Ui.dp(this, 1)), 0xBBD4A359);
        mMenuButton.setBackground(mbBg);
        mMenuButton.setColorFilter(0xFFE5B869, android.graphics.PorterDuff.Mode.SRC_IN);
        mMenuButton.setAlpha(0.55f);
        int p = Ui.dp(this, 8);
        mMenuButton.setPadding(p, p, p, p);
        mMenuButton.setContentDescription(getString(R.string.menu));
        mMenuButton.setId(android.view.View.generateViewId());
        mMenuButton.setOnClickListener(v -> { if (!mDrawer.isOpen()) rebuildDrawer(); mDrawer.toggle(); });
        RelativeLayout.LayoutParams lp = new RelativeLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36));
        lp.addRule(RelativeLayout.ALIGN_PARENT_TOP);
        lp.addRule(RelativeLayout.ALIGN_PARENT_RIGHT);
        lp.setMargins(0, Ui.dp(this, 8), Ui.dp(this, 10), 0);
        mLayout.addView(mMenuButton, lp);

        // FPS badge placed to the left of the menu button
        flp.addRule(RelativeLayout.ALIGN_PARENT_TOP);
        flp.addRule(RelativeLayout.LEFT_OF, mMenuButton.getId());
        flp.setMargins(0, Ui.dp(this, 14), Ui.dp(this, 8), 0);
        mLayout.addView(mFpsView, flp);
        startFpsWatcher();

        mDrawer = new SideDrawer(this);
        mLayout.addView(mDrawer, new RelativeLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (mLayout != null) mLayout.setBackgroundColor(0xFF000000);
        rebuildDrawer();
    }

    /** View id of the ☰ button, so other overlay buttons can sit next to it. */
    public int menuButtonId()
    {
        return mMenuButton != null ? mMenuButton.getId() : android.view.View.NO_ID;
    }

    private boolean isEn()
    {
        return com.hatkid.mkxpz.ui.BsPrefs.isEn(this);
    }

    private void startFpsWatcher()
    {
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isFinishing()) return;
                updateFpsLabel();
                h.postDelayed(this, 1000);
            }
        }, 1000);
    }

    private void updateFpsLabel()
    {
        if (!sShowFps || mFpsView == null) return;
        try {
            File f = new File(AppPaths.runtime(this), "bs_fps.txt");
            if (f.isFile()) {
                try (InputStream in = new java.io.FileInputStream(f)) {
                    byte[] b = new byte[(int) Math.min(16, f.length())];
                    int n = in.read(b);
                    if (n > 0) mFpsView.setText(new String(b, 0, n, "UTF-8").trim() + " FPS");
                }
            }
        } catch (Exception ignored) {}
    }

    public void rebuildDrawer()
    {
        boolean en = isEn();
        boolean ruBtns = com.hatkid.mkxpz.ui.BsPrefs.isRuButtons(this);

        mDrawer.clearItems();
        mDrawer.addHeader("Red Hood's Woods", en ? "Android Port by Gerceg" : "Порт разработал: Gerceg");

        // Раздел 1: Игра
        mDrawer.addSection(en ? "Game" : "Игра");
        mDrawer.addItem(R.drawable.ic_play, en ? "Resume" : "Продолжить игру", () -> {});

        // Раздел 2: Управление (переключатели НЕ закрывают меню)
        mDrawer.addSection(en ? "Controls" : "Управление");
        if (mTouch != null) {
            int cm = mTouch.getControlMode();
            String cmLabel = en
                ? (cm == 1 ? "Stick" : "D-Pad")
                : (cm == 1 ? "Стик" : "Крестовина");
            mDrawer.addToggleItem(R.drawable.ic_gamepad,
                en ? "Control Type" : "Тип управления",
                cmLabel,
                true, () -> {
                    mTouch.cycleControlMode();
                    rebuildDrawer();
                });
        }
        mDrawer.addToggleItem(R.drawable.ic_gamepad,
            en ? "Button Labels" : "Подписи кнопок",
            ruBtns ? (en ? "RU" : "РУС") : (en ? "EN" : "ENG"),
            true, () -> {
                com.hatkid.mkxpz.ui.BsPrefs.setRuButtons(this, !ruBtns);
                if (mTouch != null) mTouch.invalidate();
                rebuildDrawer();
            });
        mDrawer.addToggleItem(R.drawable.ic_gamepad,
            en ? "On-Screen Buttons" : "Кнопки на экране",
            en ? (mGamepadWanted ? "On" : "Off") : (mGamepadWanted ? "Вкл" : "Выкл"),
            mGamepadWanted, () -> {
                mGamepadWanted = !mGamepadWanted;
                Prefs.setShowGamepad(this, mGamepadWanted);
                if (mTouch != null)
                    mTouch.setVisibility(mGamepadWanted ? android.view.View.VISIBLE : android.view.View.GONE);
                rebuildDrawer();
            });
        mDrawer.addItem(R.drawable.ic_gamepad, en ? "Edit Layout" : "Редактор кнопок", () -> {
            if (mTouch == null) return;
            if (mMenuButton != null) mMenuButton.setVisibility(android.view.View.GONE);
            mTouch.startEditor();
        });

        // Раздел 3: Экран и система
        mDrawer.addSection(en ? "Display & System" : "Экран и система");
        int curOp = com.hatkid.mkxpz.ui.BsPrefs.getButtonOpacity(this);
        mDrawer.addToggleItem(R.drawable.ic_gamepad,
            en ? "Button Opacity" : "Прозрачность кнопок",
            curOp + "%",
            true, () -> {
                int[] steps = {10, 25, 45, 65, 85, 100};
                int next = steps[0];
                for (int s : steps) {
                    if (s > curOp) { next = s; break; }
                }
                com.hatkid.mkxpz.ui.BsPrefs.setButtonOpacity(this, next);
                if (mTouch != null) {
                    mTouch.setGlobal(next, 100, true);
                    mTouch.invalidate();
                }
                rebuildDrawer();
            });
        mDrawer.addToggleItem(R.drawable.ic_info,
            en ? "FPS Counter" : "Счётчик FPS",
            en ? (sShowFps ? "On" : "Off") : (sShowFps ? "Вкл" : "Выкл"),
            sShowFps, () -> {
                sShowFps = !sShowFps;
                com.hatkid.mkxpz.ui.BsPrefs.setShowFps(this, sShowFps);
                if (mFpsView != null)
                    mFpsView.setVisibility(sShowFps ? android.view.View.VISIBLE : android.view.View.GONE);
                rebuildDrawer();
            });
        mDrawer.addToggleItem(R.drawable.ic_info,
            en ? "Language" : "Язык интерфейса",
            en ? "EN" : "RU",
            true, () -> {
                com.hatkid.mkxpz.ui.BsPrefs.setEn(this, !en);
                if (mTouch != null) mTouch.invalidate();
                rebuildDrawer();
            });
        boolean direct = com.hatkid.mkxpz.ui.BsPrefs.isDirectLaunch(this);
        mDrawer.addToggleItem(R.drawable.ic_play,
            en ? "Start Mode" : "Режим запуска",
            direct ? (en ? "Direct" : "Сразу в игру") : (en ? "Launcher" : "Лаунчер"),
            true, () -> {
                com.hatkid.mkxpz.ui.BsPrefs.setDirectLaunch(this, !direct);
                rebuildDrawer();
            });
        mDrawer.addItem(R.drawable.ic_info, en ? "About Port" : "О порте / Telegram", () -> {
            com.hatkid.mkxpz.ui.BsDialogs.showConfirm(
                this,
                "LonaRPG — Android Port",
                en
                    ? "Developed by Gerceg (admin of Telegram channel «Геймпад в кармане»)\n\nEngine base: mkxp-z\n• 2 control modes (Stick & D-Pad)\n• Adjustable button opacity & vector icons\n• RU / EN switcher & save export"
                    : "Разработал Gerceg (админ телеграм-канала «Геймпад в кармане»)\n\nОснова: движок mkxp-z\n• 2 режима управления (Стик и Крестовина)\n• Настройка прозрачности и векторные иконки\n• Переключение RU / EN и экспорт сохранений",
                en ? "Close" : "Закрыть",
                "Telegram",
                () -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://t.me/gpvkr")));
                    } catch (Exception ignored) {}
                }
            );
        });
        mDrawer.addItem(R.drawable.ic_exit, en ? "Quit Game" : "Выход", this::requestQuit);
        mDrawer.restoreScroll();
    }

    private void writeWideFlag(boolean wide)
    {
        try (FileOutputStream fos = new FileOutputStream(new File(AppPaths.runtime(this), "bs_wide.txt"))) {
            fos.write(wide ? "1".getBytes("UTF-8") : "0".getBytes("UTF-8"));
        } catch (Exception ignored) {}
    }

    private File achievementsFile()
    {
        return new File(AppPaths.runtime(this), "bs_achievements.json");
    }

    private JSONObject readAchievements()
    {
        try {
            File f = achievementsFile();
            if (!f.isFile()) return new JSONObject();
            try (InputStream in = new java.io.FileInputStream(f)) {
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

    private int countUnlockedAchievements()
    {
        return com.hatkid.mkxpz.ui.BsDialogs.countUnlocked(this);
    }

    private final java.util.Set<String> mKnownAch = new java.util.HashSet<>();
    private final java.util.ArrayDeque<String[]> mAchQueue = new java.util.ArrayDeque<>();
    private android.os.Handler mAchHandler;
    private boolean mAchToastShowing = false;
    private android.view.View mAchToastView;

    private void startAchievementWatcher()
    {
        JSONObject initial = readAchievements();
        java.util.Iterator<String> it = initial.keys();
        while (it.hasNext()) mKnownAch.add(it.next());
        if (mAchHandler == null) mAchHandler = new android.os.Handler(android.os.Looper.getMainLooper());
        mAchHandler.postDelayed(new Runnable() {
            @Override public void run() {
                if (isFinishing()) return;
                JSONObject cur = readAchievements();
                for (String[] row : com.hatkid.mkxpz.ui.BsDialogs.getAchList(MainActivity.this)) {
                    if (cur.optBoolean(row[0], false) && !mKnownAch.contains(row[0])) {
                        mKnownAch.add(row[0]);
                        mAchQueue.add(row);
                    }
                }
                if (!mAchToastShowing && !mAchQueue.isEmpty()) showNextAchToast();
                updateFpsLabel();
                mAchHandler.postDelayed(this, 1000);
            }
        }, 1500);
    }

    private void showNextAchToast()
    {
        String[] row = mAchQueue.poll();
        if (row == null || mLayout == null) { mAchToastShowing = false; return; }
        mAchToastShowing = true;
        boolean en = isEn();
        String title = en ? row[3] : row[1];
        String desc  = en ? row[4] : row[2];

        android.widget.LinearLayout card = new android.widget.LinearLayout(this);
        card.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        card.setGravity(android.view.Gravity.CENTER_VERTICAL);
        int pad = Ui.dp(this, 10);
        card.setPadding(pad, pad, Ui.dp(this, 14), pad);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xEE141414);
        bg.setStroke(Ui.dp(this, 1), 0xFFF3E9EB);
        bg.setCornerRadius(Ui.dp(this, 10));
        card.setBackground(bg);
        if (android.os.Build.VERSION.SDK_INT >= 21) card.setElevation(Ui.dp(this, 12));

        android.graphics.Bitmap bmp = com.hatkid.mkxpz.ui.BsDialogs.loadIcon(this, row[0]);
        android.widget.LinearLayout.LayoutParams blp = new android.widget.LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44));
        blp.rightMargin = Ui.dp(this, 10);
        if (bmp != null) {
            android.widget.ImageView iv = new android.widget.ImageView(this);
            iv.setImageBitmap(bmp);
            iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            android.graphics.drawable.GradientDrawable ibg = new android.graphics.drawable.GradientDrawable();
            ibg.setCornerRadius(Ui.dp(this, 8));
            ibg.setStroke(Math.max(1, Ui.dp(this, 1)), 0xFFF3E9EB);
            iv.setBackground(ibg);
            if (android.os.Build.VERSION.SDK_INT >= 21) iv.setClipToOutline(true);
            card.addView(iv, blp);
        } else {
            android.widget.TextView badge = new android.widget.TextView(this);
            badge.setText("★");
            badge.setTextSize(20);
            badge.setTextColor(0xFFFAF2F3);
            badge.setGravity(android.view.Gravity.CENTER);
            android.graphics.drawable.GradientDrawable badgeBg = new android.graphics.drawable.GradientDrawable();
            badgeBg.setColor(0xFFC22942);
            badgeBg.setCornerRadius(Ui.dp(this, 8));
            badge.setBackground(badgeBg);
            card.addView(badge, blp);
        }

        android.widget.LinearLayout col = new android.widget.LinearLayout(this);
        col.setOrientation(android.widget.LinearLayout.VERTICAL);
        col.addView(Ui.text(this, en ? "ACHIEVEMENT UNLOCKED" : "ДОСТИЖЕНИЕ ПОЛУЧЕНО", 10, 0xFFA8A298));
        col.addView(Ui.text(this, title, 14, 0xFFF3E9EB));
        if (!desc.isEmpty()) col.addView(Ui.text(this, desc, 11, 0xFFB8B2A6));
        card.addView(col);

        RelativeLayout.LayoutParams lp = new RelativeLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.addRule(RelativeLayout.ALIGN_PARENT_TOP);
        lp.addRule(RelativeLayout.ALIGN_PARENT_RIGHT);
        lp.setMargins(Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12), 0);
        mAchToastView = card;
        mLayout.addView(card, lp);
        card.bringToFront();
        card.setTranslationY(-Ui.dp(this, 90));
        card.setAlpha(0f);
        card.animate().translationY(0f).alpha(1f).setDuration(260).start();

        mAchHandler.postDelayed(() -> {
            if (card.getParent() == null) { showNextAchToast(); return; }
            card.animate().translationY(-Ui.dp(this, 90)).alpha(0f).setDuration(240).withEndAction(() -> {
                mLayout.removeView(card);
                mAchToastView = null;
                showNextAchToast();
            }).start();
        }, 3500);
    }

    private void showAchievementsDialog()
    {
        com.hatkid.mkxpz.ui.BsDialogs.showAchievements(this, () -> {
            mKnownAch.clear();
            rebuildDrawer();
            android.widget.Toast.makeText(this, "Достижения сброшены", android.widget.Toast.LENGTH_SHORT).show();
        });
    }

    private long mLastBack;

    /**
     * Back (gesture, button or key): close overlays, else toggle the in-game
     * menu. Debounced because some Android versions deliver both the key
     * event and the predictive back callback.
     */
    private void onGameBack()
    {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - mLastBack < 400)
            return;
        mLastBack = now;
        if (mOneshot != null && mOneshot.onBack())
            return;
        if (mDrawer != null) { if (!mDrawer.isOpen()) rebuildDrawer(); mDrawer.toggle(); }
    }

    /** Game drawer "Quit": games that block exiting get an in-game quit request. */
    private void requestQuit()
    {
        if (mOneshot != null && !OneshotBridge.allowExit) {
            nativeRequestQuit();
            return;
        }
        boolean en = isEn(); com.hatkid.mkxpz.ui.BsDialogs.showConfirm(this, en ? "Quit Game?" : "Выйти из игры?", en ? "Unsaved progress will be lost." : "Несохранённый прогресс будет потерян.", en ? "Cancel" : "Отмена", en ? "Quit" : "Выйти", this::finish);
    }

    public static native void nativeRequestQuit();

    public OneshotBridge oneshot()
    {
        return mOneshot;
    }

    public Gamepad gamepad()
    {
        return mGamepad;
    }

    public TouchOverlay touch()
    {
        return mTouch;
    }

    public boolean gamepadWanted()
    {
        return mGamepadWanted;
    }

    @Override
    protected void onNewIntent(Intent intent)
    {
        super.onNewIntent(intent);
        String path = intent == null ? null : intent.getStringExtra(EXTRA_GAME_PATH);
        if (path != null && !path.equals(GAME_PATH)) {
            // Only one game can run per process (Ruby cannot be restarted)
            android.widget.Toast.makeText(this, getString(R.string.another_game_running, mGameTitle),
                android.widget.Toast.LENGTH_LONG).show();
        }
        handleIntentAction(intent);
    }

    private void handleIntentAction(Intent intent)
    {
        if (intent != null && ACTION_OPEN_JOURNAL.equals(intent.getAction()) && mOneshot != null)
            mOneshot.openJournal();
    }

    @Override
    protected void onStart()
    {
        super.onStart();

        if (!mStarted) {
            if (new File(OBB_MAIN_FILENAME).exists() && getIntent().getStringExtra(EXTRA_GAME_PATH) == null) {
                Log.v(TAG, "Main OBB file found, starting with main OBB mount");
                mStorageManager.mountObb(OBB_MAIN_FILENAME, null, obbListener);
            } else {
                runSDLThread();
            }
        } else {
            runSDLThread();
        }
    }

    @Override
    protected void onDestroy()
    {
        if (mBack != null)
            mBack.unregister();
        if (mOneshot != null)
            mOneshot.onDestroy();
        super.onDestroy();

        // HACK: Exiting the JVM (process) since Ruby does not like being
        // re-initialized in the same process. The game runs in ":game", so
        // the launcher is not affected.
        System.exit(0);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed()
    {
        if (mBack != null)
            mBack.handle();
        else
            super.onBackPressed();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent evt)
    {
        int code = evt.getKeyCode();
        if (code == KeyEvent.KEYCODE_BACK) {
            // Pre-Android 13 back key: open the in-game menu instead of quitting
            if (evt.getAction() == KeyEvent.ACTION_UP && mDrawer != null)
                onGameBack();
            return true;
        }

        if (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN
            && code != KeyEvent.KEYCODE_VOLUME_MUTE) {
            // Hide gamepad view on physical key events
            if (!mGamepadInvisible && evt.getDevice() != null && !evt.getDevice().isVirtual()) {
                if (mTouch != null) mTouch.setAutoHidden(true);
                mGamepadInvisible = true;
            }
        }

        if (mGamepad.processGamepadEvent(evt))
            return true;

        return super.dispatchKeyEvent(evt);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent evt)
    {
        if (mGamepadInvisible && mGamepadWanted) {
            if (mTouch != null) mTouch.setAutoHidden(false);
            mGamepadInvisible = false;
        }
        return super.dispatchTouchEvent(evt);
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent evt)
    {
        if (mGamepad.processDPadEvent(evt))
            return true;
        return super.onGenericMotionEvent(evt);
    }

    /** Arguments for native mkxp-z (main.cpp / config.cpp). */
    @Override
    protected String[] getArguments()
    {
        java.util.ArrayList<String> args = new java.util.ArrayList<>();
        if (DEBUG)
            args.add("debug");
        if (CONFIG_PATH != null)
            args.add("--conf=" + CONFIG_PATH);
        return args.toArray(new String[0]);
    }

    // ---------------------------------------------------------------------
    // Static methods called from native code (JNI)
    // ---------------------------------------------------------------------

    /** systemImpl.cpp: current device locale tag (e.g. "es_CO"). */
    @SuppressWarnings("unused")
    private static String getSystemLanguage()
    {
        return Locale.getDefault().toString();
    }

    /** systemImpl.cpp: "user name" = player name from settings or the device name. */
    @SuppressWarnings("unused")
    public static String getUserName()
    {
        Context ctx = getContext();
        return ctx == null ? "Android" : Prefs.playerName(ctx);
    }

    /**
     * android-binding.cpp: generic bridge used by the Ruby compatibility
     * layers (Android.bridge). Called without the Ruby GVL, may block.
     */
    @SuppressWarnings("unused")
    public static byte[] bridge(String cmd, byte[] arg)
    {
        String a;
        try {
            a = new String(arg == null ? new byte[0] : arg, "UTF-8");
        } catch (Exception e) {
            a = "";
        }
        String result;
        try {
            result = OneshotBridge.handle(instance(), cmd, a);
        } catch (Throwable t) {
            Log.e(TAG, "bridge(" + cmd + ") failed", t);
            result = "";
        }
        try {
            return (result == null ? "" : result).getBytes("UTF-8");
        } catch (Exception e) {
            return new byte[0];
        }
    }

    @SuppressWarnings("unused")
    private static boolean hasVibrator()
    {
        Vibrator vib = (Vibrator) getContext().getSystemService(Context.VIBRATOR_SERVICE);
        return vib != null && vib.hasVibrator();
    }

    @SuppressWarnings({"unused", "deprecation"})
    public static void vibrate(int duration)
    {
        Vibrator vib = (Vibrator) getContext().getSystemService(Context.VIBRATOR_SERVICE);
        if (vib == null)
            return;
        if (Build.VERSION.SDK_INT >= 26)
            vib.vibrate(VibrationEffect.createOneShot(duration, VibrationEffect.DEFAULT_AMPLITUDE));
        else
            vib.vibrate(duration);
    }

    @SuppressWarnings("unused")
    private static void vibrateStop()
    {
        Vibrator vib = (Vibrator) getContext().getSystemService(Context.VIBRATOR_SERVICE);
        if (vib != null)
            vib.cancel();
    }

    @SuppressWarnings("unused")
    private static boolean inMultiWindow(Activity activity)
    {
        return Build.VERSION.SDK_INT >= 24 && activity.isInMultiWindowMode();
    }

    public static String gamePath()
    {
        return GAME_PATH;
    }
}
