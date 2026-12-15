package com.hatkid.mkxpz.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.hatkid.mkxpz.AppPaths;
import com.hatkid.mkxpz.MainActivity;
import com.hatkid.mkxpz.R;
import com.hatkid.mkxpz.ui.BsPrefs;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class BsHubActivity extends Activity {

    private static final String PREFS = "lona_hub_prefs";
    private static final String ASSET_ZIP = "lona_game.zip";
    private static final String GAME_DIR_NAME = "LonaRPG";
    private static final String TG_URL = "https://t.me/gpvkr";
    private static final String DONATE_URL = "https://pay.cloudtips.ru/p/9e6f6421";
    private static final long BG_SWAP_MS = 5L * 60L * 1000L;

    private static final int REQ_IMPORT_MOD = 401;
    private static final int REQ_IMPORT_SAVES = 402;
    private static final int REQ_EXPORT_SAVES = 403;
    private static final int REQ_IMPORT_GAME_ZIP = 404;

    private static final String[] GAME_LANGS = {"RUS", "ENG", "UKR", "KOR", "CHT"};
    private static final int[] BG_RES = {R.drawable.lona_bg_darksun, R.drawable.lona_bg_niceboat};

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private ImageView mBgA;
    private ImageView mBgB;
    private boolean mShowingA = true;
    private int mBgIndex = 0;

    private TextView mPlayBtn;
    private TextView mModsBtn;
    private TextView mLangBtn;
    private TextView mStatusText;
    private TextView mSubtitle;
    private ProgressBar mProgressBar;
    private boolean mBusy = false;

    private final Runnable mBgSwapTask = new Runnable() {
        @Override
        public void run() {
            swapBackground(true);
            mHandler.postDelayed(this, BG_SWAP_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);

        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        mBgIndex = (sp.getInt("last_bg", 1) + 1) % BG_RES.length;
        sp.edit().putInt("last_bg", mBgIndex).apply();

        if (!needsBundledExtract() && isGameReady()
                && BsPrefs.isDirectLaunch(this)
                && !getIntent().getBooleanExtra("open_hub", false)) {
            launchGame();
            finish();
            return;
        }

        buildUi();
        applyGamePatchesIfNeeded();
        showChangelogIfUpdated();
        refreshDynamicLabels();

        if (needsBundledExtract()) {
            extractBundledAsset();
        } else if (!sp.getBoolean("asked_launcher_mode", false)) {
            showFirstRunLauncherPrompt(sp);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyImmersive();
        refreshDynamicLabels();
        mHandler.removeCallbacks(mBgSwapTask);
        mHandler.postDelayed(mBgSwapTask, BG_SWAP_MS);
    }

    @Override
    protected void onPause() {
        super.onPause();
        mHandler.removeCallbacks(mBgSwapTask);
    }

    private void applyImmersive() {
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        );
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private File gameDir() {
        return new File(AppPaths.games(this), GAME_DIR_NAME);
    }

    private boolean isGameReady() {
        File d = gameDir();
        return new File(d, "Data/Scripts.rvdata2").isFile()
                || new File(d, "Game.ini").isFile();
    }

    private boolean hasBundledAsset() {
        try (InputStream in = getAssets().open(ASSET_ZIP)) {
            return in != null;
        } catch (Exception e) {
            return false;
        }
    }

    private int getAppVersionCode() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    private int getExtractedVersionCode() {
        try {
            File f = new File(gameDir(), ".lona_asset_ver");
            if (!f.exists()) return -1;
            byte[] b = new byte[(int) Math.min(f.length(), 32)];
            try (java.io.FileInputStream fis = new java.io.FileInputStream(f)) {
                int n = fis.read(b);
                if (n <= 0) return -1;
                return Integer.parseInt(new String(b, 0, n).trim());
            }
        } catch (Exception e) {
            return -1;
        }
    }

    private void saveExtractedVersionCode(int vc) {
        try {
            File f = new File(gameDir(), ".lona_asset_ver");
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(String.valueOf(vc).getBytes());
            }
        } catch (Exception ignored) {}
    }


    private void copyAssetDir(String assetPath, File destDir) throws Exception {
        String[] list = getAssets().list(assetPath);
        if (list == null || list.length == 0) {
            File parent = destDir.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (InputStream in = getAssets().open(assetPath);
                 FileOutputStream out = new FileOutputStream(destDir)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
        } else {
            if (!destDir.exists()) destDir.mkdirs();
            for (String child : list) {
                copyAssetDir(assetPath + "/" + child, new File(destDir, child));
            }
        }
    }

    private void applyGamePatchesIfNeeded() {
        if (!isGameReady()) return;
        int curVer = getAppVersionCode();
        if (getExtractedVersionCode() >= curVer) return;
        try {
            String[] top = getAssets().list("game_patches");
            if (top != null && top.length > 0) {
                copyAssetDir("game_patches", gameDir());
                final String vName = getAppVersionName();
                runOnUiThread(() -> Toast.makeText(this, tr("Обновление v" + vName + " применено!", "Update v" + vName + " applied!"), Toast.LENGTH_LONG).show());
            }
            if (!hasBundledAsset()) {
                saveExtractedVersionCode(curVer);
            }
        } catch (Exception ignored) {}
    }


    private String getAppVersionName() {
        try {
            String vn = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return vn != null ? vn : String.valueOf(getAppVersionCode());
        } catch (Exception e) {
            return String.valueOf(getAppVersionCode());
        }
    }

    private void showChangelogIfUpdated() {
        try {
            android.content.SharedPreferences sp = getSharedPreferences("lona_hub_meta", MODE_PRIVATE);
            int curVer = getAppVersionCode();
            int seenVer = sp.getInt("last_changelog_ver", -1);
            if (seenVer >= curVer) return;

            String text;
            try (InputStream in = getAssets().open("changelog.txt");
                 java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream()) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) baos.write(buf, 0, n);
                text = baos.toString("UTF-8").trim();
            }
            if (text.isEmpty()) return;

            sp.edit().putInt("last_changelog_ver", curVer).apply();

            final String finalText = text;
            final String title = tr("LonaRPG v" + getAppVersionName() + " — Что нового", "LonaRPG v" + getAppVersionName() + " — What's New");
            int enIdx = text.indexOf("🇬🇧");
            if (enIdx >= 0) {
                text = isEn() ? text.substring(enIdx).trim() : text.substring(0, enIdx).trim();
            }
            runOnUiThread(() -> {
                android.widget.ScrollView sv = new android.widget.ScrollView(this);
                android.widget.TextView tv = new android.widget.TextView(this);
                tv.setText(finalText);
                tv.setTextColor(0xFFEEEEEE);
                tv.setTextSize(14f);
                int pad = (int) (18 * getResources().getDisplayMetrics().density);
                tv.setPadding(pad, pad, pad, pad);
                sv.addView(tv);
                new android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle(title)
                        .setView(sv)
                        .setPositiveButton("OK", null)
                        .show();
            });
        } catch (Exception ignored) {}
    }

    private boolean isEn() {
        return BsPrefs.isEn(this);
    }

    private String tr(String ru, String en) {
        return isEn() ? en : ru;
    }

    private boolean needsBundledExtract() {
        if (!hasBundledAsset()) return false;
        if (!isGameReady()) return true;
        return getExtractedVersionCode() < getAppVersionCode();
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        mBgA = new ImageView(this);
        mBgA.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mBgA.setImageResource(BG_RES[mBgIndex]);
        root.addView(mBgA, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mBgB = new ImageView(this);
        mBgB.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mBgB.setAlpha(0f);
        root.addView(mBgB, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View scrim = new View(this);
        GradientDrawable scrimBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xEE0B080A, 0xBB100B0E, 0x5509080A, 0x8809080A});
        scrim.setBackground(scrimBg);
        root.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ScrollView leftScroll = new ScrollView(this);
        leftScroll.setVerticalScrollBarEnabled(false);
        FrameLayout.LayoutParams leftLp = new FrameLayout.LayoutParams(
                dp(300), ViewGroup.LayoutParams.MATCH_PARENT);
        leftLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        leftLp.setMargins(dp(20), dp(14), dp(10), dp(14));

        LinearLayout sidebar = new LinearLayout(this);
        sidebar.setOrientation(LinearLayout.VERTICAL);
        sidebar.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable panelBg = new GradientDrawable();
        panelBg.setColor(0xCC120D10);
        panelBg.setCornerRadius(dp(16));
        panelBg.setStroke(dp(1), 0x66D4A359);
        sidebar.setBackground(panelBg);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.lona_title_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setAdjustViewBounds(true);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64));
        logoLp.bottomMargin = dp(4);
        sidebar.addView(logo, logoLp);

        mSubtitle = new TextView(this);
        mSubtitle.setText("ANDROID NATIVE PORT • " + readShortGameVersion());
        mSubtitle.setTextColor(0xFFD4A359);
        mSubtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        mSubtitle.setTypeface(Typeface.DEFAULT_BOLD);
        mSubtitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.bottomMargin = dp(14);
        sidebar.addView(mSubtitle, subLp);

        mPlayBtn = makeMenuButton(tr("ИГРАТЬ", "PLAY"), true);
        mPlayBtn.setOnClickListener(v -> onPlayClicked());
        sidebar.addView(mPlayBtn, menuLp(10));

        mStatusText = new TextView(this);
        mStatusText.setTextColor(0xFFDFD5C8);
        mStatusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        mStatusText.setGravity(Gravity.CENTER);
        mStatusText.setVisibility(View.GONE);
        sidebar.addView(mStatusText, menuLp(4));

        mProgressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        mProgressBar.setMax(100);
        mProgressBar.setVisibility(View.GONE);
        sidebar.addView(mProgressBar, menuLp(10));

        mModsBtn = makeMenuButton(tr("Моды", "Mods"), false);
        mModsBtn.setOnClickListener(v -> showModsDialog());
        sidebar.addView(mModsBtn, menuLp(8));

        mLangBtn = makeMenuButton(tr("Язык игры: RUS", "Game Language: RUS"), false);
        mLangBtn.setOnClickListener(v -> showLanguageDialog());
        sidebar.addView(mLangBtn, menuLp(8));

        TextView savesBtn = makeMenuButton(tr("Сохранения", "Saves"), false);
        savesBtn.setOnClickListener(v -> showSavesDialog());
        sidebar.addView(savesBtn, menuLp(8));

        TextView achBtn = makeMenuButton(tr("Достижения", "Achievements"), false);
        achBtn.setOnClickListener(v -> showAchievementsDialog());
        sidebar.addView(achBtn, menuLp(8));

        TextView verBtn = makeMenuButton(tr("Сменить версию (.zip)", "Switch Version (.zip)"), false);
        verBtn.setOnClickListener(v -> pickCustomGameZip());
        sidebar.addView(verBtn, menuLp(8));

        TextView settingsBtn = makeMenuButton(tr("Настройки", "Settings"), false);
        settingsBtn.setOnClickListener(v -> showSettingsDialog());
        sidebar.addView(settingsBtn, menuLp(2));

        leftScroll.addView(sidebar);
        root.addView(leftScroll, leftLp);

        LinearLayout bottomRight = new LinearLayout(this);
        bottomRight.setOrientation(LinearLayout.HORIZONTAL);
        bottomRight.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams brLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.gravity = Gravity.END | Gravity.BOTTOM;
        brLp.setMargins(dp(12), dp(12), dp(20), dp(18));

        TextView donateBtn = makePillButton(tr("♥ Донат", "♥ Donate"), 0xDD6B1E28, 0xFFE5B869);
        donateBtn.setOnClickListener(v -> openUrl(DONATE_URL));
        bottomRight.addView(donateBtn, pillLp(8));

        TextView tgBtn = makePillButton(tr("Канал @gpvkr", "Channel @gpvkr"), 0xCC18222D, 0xFF64B5F6);
        tgBtn.setOnClickListener(v -> openUrl(TG_URL));
        bottomRight.addView(tgBtn, pillLp(8));

        TextView aboutBtn = makePillButton(tr("О порте", "About"), 0xCC181316, 0xFFD4A359);
        aboutBtn.setOnClickListener(v -> showAboutDialog());
        bottomRight.addView(aboutBtn, pillLp(8));
        // LONA_LANG_SWITCH: ползунок переключения языка RU <-> EN в правом нижнем углу
        LinearLayout langBox = new LinearLayout(this);
        langBox.setOrientation(LinearLayout.HORIZONTAL);
        langBox.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable langBg = new GradientDrawable();
        langBg.setColor(0xCC181316);
        langBg.setCornerRadius(dp(18));
        langBg.setStroke(dp(1), 0x88D4A359);
        langBox.setBackground(langBg);
        langBox.setPadding(dp(10), dp(4), dp(10), dp(4));

        boolean curEn = isEn();
        TextView ruLbl = new TextView(this);
        ruLbl.setText("RU");
        ruLbl.setTextSize(12f);
        ruLbl.setTypeface(null, android.graphics.Typeface.BOLD);
        ruLbl.setTextColor(curEn ? 0x88CCCCCC : 0xFFE5B869);
        langBox.addView(ruLbl);

        android.widget.Switch langSw = new android.widget.Switch(this);
        langSw.setChecked(curEn);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.setMargins(dp(4), 0, dp(4), 0);
        langSw.setLayoutParams(swLp);
        langSw.setOnCheckedChangeListener((btn, checked) -> {
            if (checked != isEn()) {
                BsPrefs.setEn(this, checked);
                recreate();
            }
        });
        langBox.addView(langSw);

        TextView enLbl = new TextView(this);
        enLbl.setText("EN");
        enLbl.setTextSize(12f);
        enLbl.setTypeface(null, android.graphics.Typeface.BOLD);
        enLbl.setTextColor(curEn ? 0xFFE5B869 : 0x88CCCCCC);
        langBox.addView(enLbl);

        bottomRight.addView(langBox, pillLp(0));


        root.addView(bottomRight, brLp);
        setContentView(root);
    }

    private LinearLayout.LayoutParams menuLp(int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(bottomDp);
        return lp;
    }

    private LinearLayout.LayoutParams pillLp(int rightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(rightDp);
        return lp;
    }

    private TextView makeMenuButton(String label, boolean primary) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, primary ? 16 : 13);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(primary ? 0xFFFFF5E6 : 0xFFE8DED2);
        tv.setPadding(dp(14), dp(primary ? 13 : 10), dp(14), dp(primary ? 13 : 10));

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        if (primary) {
            bg.setColors(new int[]{0xFF9E1F2A, 0xFF6B121B});
            bg.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
            bg.setStroke(dp(1), 0xFFE5B869);
        } else {
            bg.setColor(0x99241B20);
            bg.setStroke(dp(1), 0x55A88864);
        }
        tv.setBackground(bg);
        return tv;
    }

    private TextView makePillButton(String label, int fillColor, int strokeColor) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(0xFFF5ECE0);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(14), dp(9), dp(14), dp(9));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fillColor);
        bg.setCornerRadius(dp(20));
        bg.setStroke(dp(1), strokeColor);
        tv.setBackground(bg);
        return tv;
    }

    private void swapBackground(boolean animate) {
        mBgIndex = (mBgIndex + 1) % BG_RES.length;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt("last_bg", mBgIndex).apply();
        ImageView incoming = mShowingA ? mBgB : mBgA;
        ImageView outgoing = mShowingA ? mBgA : mBgB;
        incoming.setImageResource(BG_RES[mBgIndex]);
        if (animate) {
            incoming.setAlpha(0f);
            incoming.animate().alpha(1f).setDuration(1200).start();
            outgoing.animate().alpha(0f).setDuration(1200).start();
        } else {
            incoming.setAlpha(1f);
            outgoing.setAlpha(0f);
        }
        mShowingA = !mShowingA;
    }

    private void refreshDynamicLabels() {
        if (mPlayBtn == null) return;
        if (mSubtitle != null) mSubtitle.setText("ANDROID NATIVE PORT • " + readShortGameVersion());
        if (mBusy) {
            mPlayBtn.setText(tr("ПОДГОТОВКА...", "PREPARING..."));
        } else if (isGameReady()) {
            mPlayBtn.setText(tr("ИГРАТЬ", "PLAY"));
        } else {
            mPlayBtn.setText(tr("ИМПОРТ ИГРЫ (.ZIP)", "IMPORT GAME (.ZIP)"));
        }
        mLangBtn.setText(tr("Язык игры: ", "Game Language: ") + readGameLanguage());
        mModsBtn.setText(tr("Моды (", "Mods (") + listInstalledMods().size() + ")");
    }

    private void onPlayClicked() {
        if (mBusy) return;
        if (isGameReady()) {
            launchGame();
        } else if (hasBundledAsset()) {
            extractBundledAsset();
        } else {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/zip");
            startActivityForResult(intent, REQ_IMPORT_GAME_ZIP);
        }
    }

    private void launchGame() {
        Intent i = new Intent(this, MainActivity.class);
        i.putExtra(MainActivity.EXTRA_GAME_PATH, gameDir().getAbsolutePath());
        i.putExtra(MainActivity.EXTRA_GAME_TITLE, "LonaRPG");
        i.putExtra(MainActivity.EXTRA_GAME_ID, "lonarpg");
        i.putExtra(MainActivity.EXTRA_RGSS, 3);
        i.putExtra(MainActivity.EXTRA_ONESHOT, false);
        startActivity(i);
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, url, Toast.LENGTH_SHORT).show();
        }
    }

    private File lonaIniFile() {
        return new File(gameDir(), "UserData/GameLona.ini");
    }

    private String readGameLanguage() {
        File ini = lonaIniFile();
        if (!ini.isFile()) return "RUS";
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(ini), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                String t = line.trim();
                if (t.startsWith("Language")) {
                    int eq = t.indexOf('=');
                    if (eq > 0) return t.substring(eq + 1).trim();
                }
            }
        } catch (Exception ignored) {}
        return "RUS";
    }

    private void writeGameLanguage(String lang) {
        File ini = lonaIniFile();
        try {
            File parent = ini.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            StringBuilder sb = new StringBuilder();
            boolean replaced = false;
            if (ini.isFile()) {
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(new FileInputStream(ini), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (line.trim().startsWith("Language")) {
                            sb.append("Language = ").append(lang).append("\n");
                            replaced = true;
                        } else {
                            sb.append(line).append("\n");
                        }
                    }
                }
            }
            if (!replaced) {
                sb.insert(0, "[LonaRPG]\nLanguage = " + lang + "\n");
            }
            try (FileOutputStream fos = new FileOutputStream(ini)) {
                fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            }
            refreshDynamicLabels();
            Toast.makeText(this, tr("Язык игры: ", "Game language: ") + lang, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, tr("Ошибка записи GameLona.ini", "Failed to write GameLona.ini"), Toast.LENGTH_SHORT).show();
        }
    }

    private AlertDialog createLonaDialog(String title, View body, LinearLayout footer) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(18), dp(20), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF5140D10);
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), 0x99D4A359);
        card.setBackground(bg);

        TextView titleTv = new TextView(this);
        titleTv.setText(title);
        titleTv.setTextColor(0xFFE5B869);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tLp.bottomMargin = dp(12);
        card.addView(titleTv, tLp);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(body);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        card.addView(scroll, sLp);

        if (footer != null) {
            LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            fLp.topMargin = dp(14);
            card.addView(footer, fLp);
        }

        AlertDialog dlg = new AlertDialog.Builder(this).setView(card).create();
        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            dlg.getWindow().setLayout(dp(440), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return dlg;
    }

    private TextView makeDialogRow(String text, boolean highlight) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(highlight ? 0xFFFFF5E6 : 0xFFE8DED2);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTypeface(highlight ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        tv.setPadding(dp(14), dp(11), dp(14), dp(11));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(highlight ? 0xCC7A1822 : 0xAA21171C);
        bg.setStroke(dp(1), highlight ? 0xFFE5B869 : 0x44A88864);
        tv.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        tv.setLayoutParams(lp);
        return tv;
    }

    private LinearLayout makeFooterRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        return row;
    }

    private void showLanguageDialog() {
        if (!isGameReady()) {
            Toast.makeText(this, tr("Сначала распакуйте игру", "Extract the game first"), Toast.LENGTH_SHORT).show();
            return;
        }
        String cur = readGameLanguage();
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout footer = makeFooterRow();
        final AlertDialog[] ref = new AlertDialog[1];

        for (String lang : GAME_LANGS) {
            boolean sel = lang.equals(cur);
            TextView row = makeDialogRow((sel ? "●  " : "○  ") + lang, sel);
            row.setOnClickListener(v -> {
                writeGameLanguage(lang);
                if (ref[0] != null) ref[0].dismiss();
            });
            body.addView(row);
        }

        TextView close = makePillButton(tr("Закрыть", "Close"), 0xCC241B20, 0x77A88864);
        close.setOnClickListener(v -> { if (ref[0] != null) ref[0].dismiss(); });
        footer.addView(close);
        ref[0] = createLonaDialog(tr("Язык LonaRPG (Text/)", "LonaRPG Language (Text/)"), body, footer);
    }

    private File modsDir() {
        return new File(gameDir(), "ModScripts/_Mods");
    }

    private List<File> listInstalledMods() {
        List<File> res = new ArrayList<>();
        File dir = modsDir();
        File[] list = dir.listFiles();
        if (list != null) {
            Arrays.sort(list);
            for (File f : list) {
                if (f.isDirectory() && !f.getName().startsWith(".")) {
                    res.add(f);
                }
            }
        }
        return res;
    }

    private File disabledModsDir() {
        return new File(gameDir(), "ModScripts/_Mods_Disabled");
    }

    private List<File> listDisabledMods() {
        List<File> res = new ArrayList<>();
        File dir = disabledModsDir();
        File[] list = dir.listFiles();
        if (list != null) {
            Arrays.sort(list);
            for (File f : list) {
                if (f.isDirectory() && !f.getName().startsWith(".")) res.add(f);
            }
        }
        return res;
    }

    private static final String MODS_CATALOG_URL =
            "https://raw.githubusercontent.com/Gercegoriginal/LonaRPG-Android/main/mods_catalog.json";

    private android.graphics.Bitmap decodeModThumb(File modDir, String thumbRel) {
        if (thumbRel == null || thumbRel.isEmpty()) return null;
        File f = new File(modDir, thumbRel);
        if (!f.isFile()) return null;
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int sample = 1;
            while (o.outWidth / sample > 240 || o.outHeight / sample > 120) sample *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sample;
            return android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        } catch (Exception e) {
            return null;
        }
    }

    private void showModsDialog() {
        if (!isGameReady()) {
            Toast.makeText(this, tr("Сначала распакуйте игру", "Extract the game first"), Toast.LENGTH_SHORT).show();
            return;
        }
        final List<File> enabledMods = listInstalledMods();
        final List<File> disabledMods = listDisabledMods();
        java.util.Map<String, Integer> orders = LonaModSaveManager.readLoadOrders(gameDir());
        java.util.Collections.sort(enabledMods, (a, b) -> {
            int oa = orders.containsKey(a.getName()) ? orders.get(a.getName()) : 9999;
            int ob = orders.containsKey(b.getName()) ? orders.get(b.getName()) : 9999;
            return oa != ob ? Integer.compare(oa, ob) : a.getName().compareToIgnoreCase(b.getName());
        });

        java.util.Set<String> presentIds = new java.util.HashSet<>();
        for (File md : enabledMods) {
            presentIds.add(md.getName().toLowerCase(java.util.Locale.ROOT));
            LonaModSaveManager.ModMeta mm = LonaModSaveManager.readModMeta(md);
            if (!mm.id.isEmpty()) presentIds.add(mm.id.toLowerCase(java.util.Locale.ROOT));
            if (!mm.name.isEmpty()) presentIds.add(mm.name.toLowerCase(java.util.Locale.ROOT));
        }

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout footer = makeFooterRow();
        final AlertDialog[] ref = new AlertDialog[1];

        // Верхняя панель: установка из файла + онлайн-каталог
        LinearLayout topActions = new LinearLayout(this);
        topActions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams topLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        topLp.bottomMargin = dp(10);

        TextView addFile = makePillButton(tr("+ Из файла", "+ From file"), 0xDD7A1822, 0xFFE5B869);
        addFile.setOnClickListener(v -> {
            if (ref[0] != null) ref[0].dismiss();
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, REQ_IMPORT_MOD);
        });
        LinearLayout.LayoutParams half1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        half1.rightMargin = dp(6);
        topActions.addView(addFile, half1);

        TextView openCat = makePillButton(tr("Каталог модов", "Mod Catalog"), 0xCC2B2228, 0xFFE5B869);
        openCat.setOnClickListener(v -> {
            if (ref[0] != null) ref[0].dismiss();
            showModCatalogDialog();
        });
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        topActions.addView(openCat, half2);
        body.addView(topActions, topLp);

        if (enabledMods.isEmpty() && disabledMods.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(tr("Моды пока не установлены.\nУстановите архив (.zip / .7z / .rar) или откройте каталог.", "No mods installed yet.\nInstall an archive (.zip / .7z / .rar) or open the catalog."));
            empty.setTextColor(0xAAbfb3a6);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            empty.setPadding(dp(4), dp(8), dp(4), dp(8));
            body.addView(empty);
        } else {
            for (int i = 0; i < enabledMods.size(); i++) {
                body.addView(buildModCard(enabledMods.get(i), true, i, enabledMods, presentIds, ref));
            }
            for (File target : disabledMods) {
                body.addView(buildModCard(target, false, -1, enabledMods, presentIds, ref));
            }
        }

        TextView close = makePillButton(tr("Закрыть", "Close"), 0xCC241B20, 0x77A88864);
        close.setOnClickListener(v -> { if (ref[0] != null) ref[0].dismiss(); });
        footer.addView(close);
        ref[0] = createLonaDialog(tr("Менеджер модов (" + enabledMods.size() + " вкл.)", "Mod Manager (" + enabledMods.size() + " enabled)"), body, footer);
    }

    private View buildModCard(File target, boolean isEnabled, int index, List<File> enabledMods,
                              java.util.Set<String> presentIds, AlertDialog[] dialogRef) {
        LonaModSaveManager.ModMeta meta = LonaModSaveManager.readModMeta(target);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(isEnabled ? 0xCC23181E : 0x881A1418);
        bg.setStroke(dp(1), isEnabled ? 0xAAE5B869 : 0x44A88864);
        card.setBackground(bg);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = dp(8);
        card.setLayoutParams(clp);
        if (!isEnabled) card.setAlpha(0.76f);

        // Верхняя часть: превью + текст
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        android.graphics.Bitmap thumb = decodeModThumb(target, meta.thumbnail);
        if (thumb != null) {
            android.widget.ImageView iv = new android.widget.ImageView(this);
            iv.setImageBitmap(thumb);
            iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(72), dp(46));
            ilp.rightMargin = dp(10);
            top.addView(iv, ilp);
        }

        LinearLayout infoCol = new LinearLayout(this);
        infoCol.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(this);
        String ver = meta.version.isEmpty() ? "" : "  v" + meta.version;
        title.setText((isEnabled ? "● " : "○ ") + meta.name + ver);
        title.setTextColor(isEnabled ? 0xFFF3E4CE : 0xFFB8ABA0);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        infoCol.addView(title);

        if (!meta.description.isEmpty()) {
            TextView desc = new TextView(this);
            desc.setText(meta.description.replace('\n', ' '));
            desc.setMaxLines(2);
            desc.setEllipsize(android.text.TextUtils.TruncateAt.END);
            desc.setTextColor(0xBBCEC2B5);
            desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            infoCol.addView(desc);
        }

        // Проверка зависимостей
        List<String> missing = new ArrayList<>();
        for (String dep : meta.deps) {
            if (!presentIds.contains(dep.toLowerCase(java.util.Locale.ROOT))) missing.add(dep);
        }
        if (isEnabled && !missing.isEmpty()) {
            TextView warn = new TextView(this);
            warn.setText(tr("⚠ Нет зависимости: ", "⚠ Missing dependency: ") + android.text.TextUtils.join(", ", missing));
            warn.setTextColor(0xFFFF8A65);
            warn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            infoCol.addView(warn);
        }

        top.addView(infoCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(top);

        // Кнопки управления карточкой
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.topMargin = dp(8);

        TextView toggle = makePillButton(isEnabled ? tr("Выкл.", "Disable") : tr("Вкл.", "Enable"),
                isEnabled ? 0xCC2B2228 : 0xDD2E6B3E, 0xFFE5B869);
        toggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        toggle.setOnClickListener(v -> {
            File dstParent = isEnabled ? disabledModsDir() : modsDir();
            if (!dstParent.exists()) dstParent.mkdirs();
            File dst = new File(dstParent, target.getName());
            if (dst.exists()) deleteRecursive(dst);
            boolean ok = target.renameTo(dst);
            if (ok) LonaModSaveManager.setModEnabledInIni(gameDir(), target.getName(), !isEnabled);
            if (dialogRef[0] != null) dialogRef[0].dismiss();
            refreshDynamicLabels();
            showModsDialog();
        });
        actions.addView(toggle, pillLp(6));

        if (isEnabled && enabledMods.size() > 1) {
            TextView up = makePillButton("↑", 0xCC241B20, 0x88A88864);
            up.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            up.setEnabled(index > 0);
            up.setAlpha(index > 0 ? 1f : 0.35f);
            up.setOnClickListener(v -> {
                if (index <= 0) return;
                java.util.Collections.swap(enabledMods, index, index - 1);
                LonaModSaveManager.saveLoadOrders(gameDir(), enabledMods);
                if (dialogRef[0] != null) dialogRef[0].dismiss();
                showModsDialog();
            });
            actions.addView(up, pillLp(6));

            TextView down = makePillButton("↓", 0xCC241B20, 0x88A88864);
            down.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            down.setEnabled(index < enabledMods.size() - 1);
            down.setAlpha(index < enabledMods.size() - 1 ? 1f : 0.35f);
            down.setOnClickListener(v -> {
                if (index >= enabledMods.size() - 1) return;
                java.util.Collections.swap(enabledMods, index, index + 1);
                LonaModSaveManager.saveLoadOrders(gameDir(), enabledMods);
                if (dialogRef[0] != null) dialogRef[0].dismiss();
                showModsDialog();
            });
            actions.addView(down, pillLp(6));
        }

        View spacer = new View(this);
        actions.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView del = makePillButton(tr("Удалить", "Delete"), 0xDD8C1D28, 0xFFE5B869);
        del.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        del.setOnClickListener(v -> {
            deleteRecursive(target);
            if (dialogRef[0] != null) dialogRef[0].dismiss();
            refreshDynamicLabels();
            Toast.makeText(this, tr("Мод удалён", "Mod removed"), Toast.LENGTH_SHORT).show();
            showModsDialog();
        });
        actions.addView(del);

        card.addView(actions, alp);
        return card;
    }

    private void showModCatalogDialog() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        TextView status = new TextView(this);
        status.setText(tr("Загрузка каталога с GitHub...", "Loading catalog from GitHub..."));
        status.setTextColor(0xFFE8DED2);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        status.setPadding(dp(4), dp(8), dp(4), dp(8));
        body.addView(status);

        LinearLayout footer = makeFooterRow();
        final AlertDialog[] ref = new AlertDialog[1];
        TextView back = makePillButton(tr("Назад", "Back"), 0xCC241B20, 0x77A88864);
        back.setOnClickListener(v -> {
            if (ref[0] != null) ref[0].dismiss();
            showModsDialog();
        });
        footer.addView(back);
        ref[0] = createLonaDialog(tr("Каталог модов", "Mod Catalog"), body, footer);

        new Thread(() -> {
            try {
                List<LonaModSaveManager.CatalogItem> items = LonaModSaveManager.fetchCatalog(MODS_CATALOG_URL);
                runOnUiThread(() -> {
                    if (ref[0] == null || !ref[0].isShowing()) return;
                    body.removeAllViews();
                    if (items.isEmpty()) {
                        status.setText(tr("Каталог пока пуст.\nДобавляйте моды в mods_catalog.json репозитория LonaRPG-Android.", "Catalog is empty.\nAdd mods to mods_catalog.json in LonaRPG-Android repo."));
                        body.addView(status);
                        return;
                    }
                    for (LonaModSaveManager.CatalogItem it : items) {
                        LinearLayout card = new LinearLayout(this);
                        card.setOrientation(LinearLayout.VERTICAL);
                        card.setPadding(dp(10), dp(8), dp(10), dp(8));
                        GradientDrawable bg = new GradientDrawable();
                        bg.setCornerRadius(dp(10));
                        bg.setColor(0xCC23181E);
                        bg.setStroke(dp(1), 0x88E5B869);
                        card.setBackground(bg);
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                        lp.bottomMargin = dp(8);

                        TextView t = new TextView(this);
                        t.setText(it.name + (it.version.isEmpty() ? "" : "  v" + it.version));
                        t.setTextColor(0xFFF3E4CE);
                        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                        card.addView(t);

                        if (!it.description.isEmpty()) {
                            TextView d = new TextView(this);
                            d.setText(it.description);
                            d.setTextColor(0xBBCEC2B5);
                            d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                            card.addView(d);
                        }

                        TextView install = makePillButton(tr("Установить", "Install"), 0xDD7A1822, 0xFFE5B869);
                        install.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                        blp.topMargin = dp(6);
                        install.setOnClickListener(v -> {
                            install.setEnabled(false);
                            install.setText(tr("Загрузка...", "Downloading..."));
                            new Thread(() -> {
                                try {
                                    LonaModSaveManager.ModInstallResult mr =
                                            LonaModSaveManager.installModFromUrl(this, it.url, it.fileName, modsDir());
                                    runOnUiThread(() -> {
                                        refreshDynamicLabels();
                                        install.setText(tr("Установлено", "Installed"));
                                        Toast.makeText(this, tr("Установлено: ", "Installed: ") + android.text.TextUtils.join(", ", mr.installed), Toast.LENGTH_LONG).show();
                                    });
                                } catch (Exception e) {
                                    runOnUiThread(() -> {
                                        install.setEnabled(true);
                                        install.setText(tr("Установить", "Install"));
                                        Toast.makeText(this, tr("Ошибка: ", "Error: ") + e.getMessage(), Toast.LENGTH_LONG).show();
                                    });
                                }
                            }).start();
                        });
                        card.addView(install, blp);
                        body.addView(card, lp);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> status.setText(tr("Не удалось загрузить каталог: ", "Failed to load catalog: ") + e.getMessage()));
            }
        }).start();
    }

    private void showSavesDialog() {
        if (!isGameReady()) {
            Toast.makeText(this, tr("Сначала распакуйте игру", "Extract the game first"), Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout footer = makeFooterRow();
        final AlertDialog[] ref = new AlertDialog[1];

        TextView exp = makeDialogRow(tr("Экспортировать сохранения (.ZIP)", "Export saves (.ZIP)"), false);
        exp.setOnClickListener(v -> {
            if (ref[0] != null) ref[0].dismiss();
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/zip");
            String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date());
            i.putExtra(Intent.EXTRA_TITLE, "LonaRPG_saves_" + stamp + ".zip");
            startActivityForResult(i, REQ_EXPORT_SAVES);
        });
        body.addView(exp);

        TextView imp = makeDialogRow(tr("Импортировать (.rvdata2 / .PNG / .ZIP / .7z / .RAR)", "Import (.rvdata2 / .PNG / .ZIP / .7z / .RAR)"), false);
        imp.setOnClickListener(v -> {
            if (ref[0] != null) ref[0].dismiss();
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            startActivityForResult(i, REQ_IMPORT_SAVES);
        });
        body.addView(imp);

        TextView close = makePillButton(tr("Закрыть", "Close"), 0xCC241B20, 0x77A88864);
        close.setOnClickListener(v -> { if (ref[0] != null) ref[0].dismiss(); });
        footer.addView(close);
        ref[0] = createLonaDialog(tr("Сохранения LonaRPG", "LonaRPG Saves"), body, footer);
    }

    private void showFirstRunLauncherPrompt(SharedPreferences sp) {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);

        TextView msg = new TextView(this);
        msg.setText(tr("Открывать этот хаб (моды, сохранения, настройки) при каждом запуске, или сразу запускать LonaRPG?", "Open this hub (mods, saves, settings) on every launch, or start LonaRPG directly?"));
        msg.setTextColor(0xFFE8DED2);
        msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        msg.setPadding(dp(4), dp(4), dp(4), dp(8));
        body.addView(msg);

        LinearLayout footer = makeFooterRow();
        final AlertDialog[] ref = new AlertDialog[1];

        TextView keep = makePillButton(tr("Оставить хаб", "Keep Hub"), 0xDD7A1822, 0xFFE5B869);
        keep.setOnClickListener(v -> {
            sp.edit().putBoolean("asked_launcher_mode", true).apply();
            BsPrefs.setDirectLaunch(this, false);
            if (ref[0] != null) ref[0].dismiss();
        });
        footer.addView(keep, pillLp(8));

        TextView direct = makePillButton(tr("Сразу в игру", "Launch Directly"), 0xCC241B20, 0xFFE5B869);
        direct.setOnClickListener(v -> {
            sp.edit().putBoolean("asked_launcher_mode", true).apply();
            BsPrefs.setDirectLaunch(this, true);
            if (ref[0] != null) ref[0].dismiss();
            if (isGameReady()) {
                launchGame();
                finish();
            }
        });
        footer.addView(direct);

        ref[0] = createLonaDialog(tr("Режим запуска", "Start Mode"), body, footer);
    }

    private static final Object[][] LONA_ACH_LIST = {
        {"DoneTutorial", 1, false}, {"DedTutorial", 1, true}, {"GameOver", 1, false},
        {"ArtAllBuy", 1, true}, {"ArtHopeless", 1, true}, {"ArtThinking", 1, true},
        {"ArtThisIsFine", 1, true}, {"ArtChadVsVirgin", 1, true}, {"ArtDontShit", 1, true},
        {"ArtGodEmperor", 1, true}, {"ArtSeaWitch", 1, true}, {"ArtTankMan", 1, true},
        {"Artlous2", 1, true}, {"ArtBlack", 1, true}, {"ArtPlague", 1, true},
        {"ArtFHK_pepe", 1, true}, {"GuildCompletedScoutCampOrkind_3", 1, false},
        {"SavedScoutCampOrkind_1", 1, false}, {"RecQuestC130_2", 1, false},
        {"RecQuestLisa_5", 1, true}, {"RecQuestLisa_10", 1, false},
        {"RecQuestLisaSaintCall_0", 1, false}, {"Rebirth", 1, false},
        {"Kill1Hive", 1, false}, {"RecQuestBC2_SideQu_0", 1, false},
        {"Ending20G", 1, false}, {"BankTP_T1", 20000, false}, {"BankTP_T2", 200000, false},
        {"BankTP_T3", 800000, false}, {"BankTP_T4", 2400000, true},
        {"KillTheBaby", 1, true}, {"EliseAbortion_T1", 1, false},
        {"EliseAbortion_T2", 3, true}, {"EliseAbortion_T3", 5, true},
        {"EliseAbortion_T4", 7, true}, {"UniqueCharUniqueCocona_n1", 1, false},
        {"RecQuestCocona_5", 1, true}, {"RecQuestCocona_28", 1, true},
        {"RecCoconaHeadPat", 6, true}, {"RecCoconaBath", 6, true},
        {"RecCoconaSleep", 6, true}, {"DefeatSpawnPoolWithoutDedOne", 1, false},
        {"DefeatBossMama", 1, false}, {"DefeatHorseCock", 1, false},
        {"DefeatOrkindWarboss", 1, false}, {"DefeatOrkindWarbossSTA", 1, true},
        {"QuProgSaveCecily_6", 1, false}, {"RecQuestMilo_12", 1, true},
        {"QuProgSaveCecily_12", 1, true}, {"QuProgSaveCecily_21", 1, true},
        {"RecQuestElise_5", 1, false}, {"RecQuestElise_18", 1, true},
        {"RecQuest_Df_TellerSide_4", 1, true}, {"RecQuestBoardSwordCave_1", 1, false},
        {"RecQuestHostageReturnT1", 1, false}, {"RecQuestHostageReturnT2", 10, false},
        {"RecQuestHostageReturnT3", 20, false}, {"HellModDateT1", 1, false},
        {"HellModDateT2", 1, false}, {"HellModDateT3", 1, false},
        {"DoomModDateT1", 1, false}, {"DoomModDateT2", 1, false},
        {"DoomModDateT3", 1, false}, {"record_giveup_hardcore", 1, true},
        {"record_vaginal_count_0", 1, true}, {"ArenaWin", 1, false},
        {"ArenaSexBeastKilled", 1, false}, {"RecQuestAdam_6", 1, false},
        {"RecQuestSeaWitch_4", 1, false}, {"RecQuestSeaWitch_5", 1, false},
        {"AbomLona", 1, false}, {"TrueDeepone", 1, false},
        {"SnowflakeFragged", 1, false}, {"SMRefugeeCampCBT", 1, false}
    };

    private java.util.Map<String, Integer> readAchProgress() {
        java.util.Map<String, Integer> map = new java.util.HashMap<>();
        File ini = new File(new File(gameDir(), "UserData"), "GameLona.ini");
        if (!ini.isFile()) return map;
        boolean inAch = false;
        try (java.io.BufferedReader br = new java.io.BufferedReader(
                new java.io.InputStreamReader(new java.io.FileInputStream(ini), "UTF-8"))) {
            String line;
            while ((line = br.readLine()) != null) {
                String tr = line.trim();
                if (tr.startsWith("[") && tr.endsWith("]")) {
                    inAch = tr.equalsIgnoreCase("[ACH]");
                } else if (inAch && tr.contains("=")) {
                    int eq = tr.indexOf('=');
                    String k = tr.substring(0, eq).trim();
                    String v = tr.substring(eq + 1).trim();
                    try { map.put(k, Integer.parseInt(v)); } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
        return map;
    }

    private java.util.Map<String, String> readAchNames() {
        java.util.Map<String, String> names = new java.util.HashMap<>();
        String[] langs = { "RUS", "ENG" };
        for (String lang : langs) {
            File f = new File(new File(new File(gameDir(), "Text"), lang), "DataACH.txt");
            if (!f.isFile()) continue;
            String curId = null;
            try (java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"))) {
                String line;
                while ((line = br.readLine()) != null) {
                    String tr = line.trim();
                    if (tr.endsWith("/item_name")) {
                        curId = tr.substring(0, tr.length() - "/item_name".length()).trim();
                    } else if (curId != null && !tr.isEmpty()) {
                        if (!names.containsKey(curId)) names.put(curId, tr);
                        curId = null;
                    }
                }
            } catch (Exception ignored) {}
            if (!names.isEmpty()) break;
        }
        return names;
    }

    private void showAchievementsDialog() {
        if (!isGameReady()) {
            Toast.makeText(this, tr("Сначала распакуйте игру", "Extract the game first"), Toast.LENGTH_SHORT).show();
            return;
        }
        java.util.Map<String, Integer> prog = readAchProgress();
        java.util.Map<String, String> names = readAchNames();

        int unlocked = 0;
        for (Object[] row : LONA_ACH_LIST) {
            String id = (String) row[0];
            int target = (Integer) row[1];
            if (prog.containsKey(id) && prog.get(id) >= target) unlocked++;
        }

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);

        TextView summary = new TextView(this);
        int pct = LONA_ACH_LIST.length > 0 ? (unlocked * 100 / LONA_ACH_LIST.length) : 0;
        summary.setText(tr("Открыто: ", "Unlocked: ") + unlocked + " / " + LONA_ACH_LIST.length + "  (" + pct + "%)");
        summary.setTextColor(0xFFE5B869);
        summary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        summary.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = dp(10);
        body.addView(summary, slp);

        for (Object[] row : LONA_ACH_LIST) {
            String id = (String) row[0];
            int target = (Integer) row[1];
            boolean hidden = (Boolean) row[2];
            int val = prog.containsKey(id) ? prog.get(id) : 0;
            boolean done = val >= target;

            String title = names.containsKey(id) ? names.get(id) : id;
            if (!done && hidden) title = tr("??? (Скрытое достижение)", "??? (Hidden Achievement)");

            String status = done ? "★" : (target > 1 ? (val + "/" + target) : "○");
            TextView card = new TextView(this);
            card.setText(status + "  " + title);
            card.setTextColor(done ? 0xFFF7E7CE : 0x99B8ABA0);
            card.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            if (done) card.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            card.setPadding(dp(10), dp(8), dp(10), dp(8));

            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(8));
            bg.setColor(done ? 0xCC5E1620 : 0x881C1519);
            bg.setStroke(dp(1), done ? 0xFFE5B869 : 0x33A88864);
            card.setBackground(bg);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(6);
            body.addView(card, lp);
        }

        LinearLayout footer = makeFooterRow();
        final AlertDialog[] ref = new AlertDialog[1];
        TextView close = makePillButton(tr("Закрыть", "Close"), 0xCC241B20, 0x77A88864);
        close.setOnClickListener(v -> { if (ref[0] != null) ref[0].dismiss(); });
        footer.addView(close);

        ref[0] = createLonaDialog(tr("Достижения", "Achievements"), body, footer);
    }

    private void showSettingsDialog() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout footer = makeFooterRow();
        final AlertDialog[] ref = new AlertDialog[1];

        // Выбор опционального GLSL-шейдера (4 режима)
        TextView upRow = makeDialogRow(tr("Шейдер: ", "Shader: ") + BsPrefs.getShaderModeLabel(this), true);
        upRow.setOnClickListener(v -> {
            int next = (BsPrefs.getShaderMode(this) + 1) % 4;
            BsPrefs.setShaderMode(this, next);
            upRow.setText(tr("Шейдер: ", "Shader: ") + BsPrefs.getShaderModeLabel(this));
        });
        body.addView(upRow);

        final boolean[] states = {
                BsPrefs.getControlMode(this) == BsPrefs.CONTROL_STICK,
                BsPrefs.isShowFps(this),
                BsPrefs.isDirectLaunch(this)
        };
        String[] labels = {
                tr("Виртуальный стик вместо крестовины", "Virtual stick instead of D-Pad"),
                tr("Показывать счётчик FPS", "Show FPS counter"),
                tr("Сразу запускать игру без хаба", "Launch game directly without hub")
        };

        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView row = makeDialogRow((states[idx] ? "☑  " : "☐  ") + labels[idx], states[idx]);
            row.setOnClickListener(v -> {
                states[idx] = !states[idx];
                if (idx == 0) BsPrefs.setControlMode(this, states[idx] ? BsPrefs.CONTROL_STICK : BsPrefs.CONTROL_DPAD);
                else if (idx == 1) BsPrefs.setShowFps(this, states[idx]);
                else if (idx == 2) BsPrefs.setDirectLaunch(this, states[idx]);
                row.setText((states[idx] ? "☑  " : "☐  ") + labels[idx]);
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(dp(10));
                bg.setColor(states[idx] ? 0xCC7A1822 : 0xAA21171C);
                bg.setStroke(dp(1), states[idx] ? 0xFFE5B869 : 0x44A88864);
                row.setBackground(bg);
            });
            body.addView(row);
        }

        TextView done = makePillButton(tr("Готово", "Done"), 0xDD7A1822, 0xFFE5B869);
        done.setOnClickListener(v -> { if (ref[0] != null) ref[0].dismiss(); });
        footer.addView(done);
        ref[0] = createLonaDialog(tr("Настройки порта", "Port Settings"), body, footer);
    }

    private void showAboutDialog() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        TextView msg = new TextView(this);
        msg.setText(tr(
                "Нативный порт LonaRPG (" + readInstalledGameVersion() + ") на Android.\n\n"
                + "• Движок: mkxp-z (OpenGL ES + нативный C++ рендер света и теней KGL2)\n"
                + "• Поддержка модов (ModScripts/_Mods) и встроенных языков\n"
                + "• Автор порта: Gerceg\n"
                + "• Тестер: Мамин⸙ Шнырь (@EgaLadoshka)\n"
                + "• Telegram-канал: @gpvkr",
                "Native Android port of LonaRPG (" + readInstalledGameVersion() + ").\n\n"
                + "• Engine: mkxp-z (OpenGL ES + native C++ KGL2 lighting & shadows)\n"
                + "• Full mod support (ModScripts/_Mods) and built-in languages\n"
                + "• Ported by: Gerceg\n"
                + "• Tester: Мамин⸙ Шнырь (@EgaLadoshka)\n"
                + "• Telegram channel: @gpvkr"));
        msg.setTextColor(0xFFE8DED2);
        msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        msg.setLineSpacing(dp(3), 1f);
        body.addView(msg);

        LinearLayout footer = makeFooterRow();
        final AlertDialog[] ref = new AlertDialog[1];

        TextView tg = makePillButton(tr("Канал @gpvkr", "Channel @gpvkr"), 0xCC18222D, 0xFF64B5F6);
        tg.setOnClickListener(v -> openUrl(TG_URL));
        footer.addView(tg, pillLp(8));

        TextView donate = makePillButton(tr("♥ Поддержать", "♥ Support"), 0xDD6B1E28, 0xFFE5B869);
        donate.setOnClickListener(v -> openUrl(DONATE_URL));
        footer.addView(donate, pillLp(8));

        TextView close = makePillButton(tr("Закрыть", "Close"), 0xCC241B20, 0x77A88864);
        close.setOnClickListener(v -> { if (ref[0] != null) ref[0].dismiss(); });
        footer.addView(close);

        ref[0] = createLonaDialog(tr("О порте LonaRPG", "About LonaRPG Port"), body, footer);
    }

    private void showImportAutoPatchDialog(final Uri uri) {
        final android.app.Dialog[] ref = new android.app.Dialog[1];
        android.widget.LinearLayout body = new android.widget.LinearLayout(this);
        body.setOrientation(android.widget.LinearLayout.VERTICAL);

        TextView msg = new TextView(this);
        msg.setText(tr(
                "Автопатчер v2.0.0 автоматически очистит игру от ПК-мусора, DLL и следов LonaRPGRUS, добавит корейский шрифт и фиксы заметок.\n\nСжать графику (PNG) для уменьшения веса?",
                "AutoPatcher v2.0.0 will automatically remove PC junk, DLLs and LonaRPGRUS traces, add Korean font fallback and fix notes.\n\nCompress graphics (PNG) to reduce size?"));
        msg.setTextColor(0xFFEADCC5);
        msg.setTextSize(14f);
        body.addView(msg);

        android.widget.LinearLayout footer = new android.widget.LinearLayout(this);
        footer.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        footer.setGravity(android.view.Gravity.END);

        TextView btnYes = makePillButton(tr("Да, сжать", "Yes, compress"), 0xDD6B1E28, 0xFFE5B869);
        btnYes.setOnClickListener(v -> {
            if (ref[0] != null) ref[0].dismiss();
            startGameZipImport(uri, true);
        });
        footer.addView(btnYes, pillLp(8));

        TextView btnNo = makePillButton(tr("Без сжатия", "No compression"), 0xCC241B20, 0x77A88864);
        btnNo.setOnClickListener(v -> {
            if (ref[0] != null) ref[0].dismiss();
            startGameZipImport(uri, false);
        });
        footer.addView(btnNo);

        ref[0] = createLonaDialog(tr("Автопатчер LonaRPG", "LonaRPG AutoPatcher"), body, footer);
    }

    private void startGameZipImport(final Uri uri, final boolean compressPng) {
        mBusy = true;
        refreshDynamicLabels();
        mStatusText.setVisibility(View.VISIBLE);
        mProgressBar.setVisibility(View.VISIBLE);
        mProgressBar.setIndeterminate(true);
        mStatusText.setText(tr("Импорт архива игры...", "Importing game archive..."));
        new Thread(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                boolean hadGame = isGameReady();
                if (hadGame) cleanGameFilesKeepUserData(gameDir());
                unzipStream(in, gameDir(), hadGame);
                try { copyAssetDir("game_patches", gameDir()); } catch (Exception ignored) {}
                autoPatchGameDir(gameDir(), compressPng);
                saveExtractedVersionCode(getAppVersionCode());
                runOnUiThread(() -> {
                    mBusy = false;
                    mStatusText.setVisibility(View.GONE);
                    mProgressBar.setVisibility(View.GONE);
                    refreshDynamicLabels();
                    Toast.makeText(this, tr("Игра импортирована и пропатчена!", "Game imported and patched!"), Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    mBusy = false;
                    mProgressBar.setVisibility(View.GONE);
                    mStatusText.setText(tr("Ошибка импорта: ", "Import error: ") + e.getMessage());
                    refreshDynamicLabels();
                });
            }
        }).start();
    }

    private void autoPatchGameDir(File dir, boolean compressPng) {
        runOnUiThread(() -> mStatusText.setText(tr("Автопатчер: чистка мусора и DRM...", "AutoPatcher: cleaning junk & DRM...")));

        // 1. ПК-мусор, ненужные DLL и DRM
        String[] junkPaths = {
                "_CommonRedist", "Game.exe", "Console.bat", "_Linux Readme",
                "_ResetRMsetting.reg", "Gamescope readme.txt",
                "msacm32.dll", "msvcp140.dll", "msvcr120.dll",
                "logs.txt", "patches.json", "settings.json", "manifest.json",
                "System/Cache.rvdata2", "System/RGSS301.dll", "System/F1AltEnterF12.dll",
                "System/LonaMouseWheel.dll", "System/MouseWheeOLD.dll",
                "ModScripts/_Mods/RusLocFix", "Graphics/System/bak"
        };
        for (String rel : junkPaths) deleteRec(new File(dir, rel));

        // Удаляем LinuxStart*.sh и error_log*.txt в корне
        File[] rootFiles = dir.listFiles();
        if (rootFiles != null) {
            for (File f : rootFiles) {
                String n = f.getName().toLowerCase(java.util.Locale.US);
                if (n.startsWith("linuxstart") || n.startsWith("error_log")) deleteRec(f);
            }
        }

        // 2. Чистим Game.ini от LonaRPGRUS Edition
        File ini = new File(dir, "Game.ini");
        if (ini.isFile()) {
            try {
                byte[] raw = new byte[(int) ini.length()];
                try (java.io.FileInputStream fis = new java.io.FileInputStream(ini)) { fis.read(raw); }
                String txt = new String(raw, StandardCharsets.UTF_8);
                String fixed = txt.replaceAll("(?i)LonaRPGRUS\s*Edition", "LonaRPG");
                if (!fixed.equals(txt)) {
                    try (FileOutputStream fos = new FileOutputStream(ini)) {
                        fos.write(fixed.getBytes(StandardCharsets.UTF_8));
                    }
                }
            } catch (Exception ignored) {}
        }

        // 3. Удаляем кривые пиксельные шрифты и добавляем системный корейский/CJK шрифт при отсутствии
        File fontsDir = new File(dir, "Fonts");
        if (!fontsDir.exists()) fontsDir.mkdirs();
        boolean hasKorFont = false;
        File[] fList = fontsDir.listFiles();
        if (fList != null) {
            for (File f : fList) {
                String n = f.getName().toLowerCase(java.util.Locale.US);
                if (n.contains("puzzle-tale") || n.contains("pixel-7")) {
                    f.delete();
                } else if (n.contains("kr") || n.contains("sourcehan") || n.contains("cjk-regular")) {
                    hasKorFont = true;
                }
            }
        }
        if (!hasKorFont) {
            String[] sysFonts = {
                    "/system/fonts/NotoSansCJK-Regular.ttc",
                    "/system/fonts/NotoSansKR-Regular.otf",
                    "/system/fonts/DroidSansFallback.ttf"
            };
            for (String sf : sysFonts) {
                File src = new File(sf);
                if (src.isFile() && src.canRead()) {
                    File dst = new File(fontsDir, "NotoSansKR-Fallback" + sf.substring(sf.lastIndexOf('.')));
                    try (java.io.FileInputStream fis = new java.io.FileInputStream(src);
                         FileOutputStream fos = new FileOutputStream(dst)) {
                        byte[] b = new byte[65536];
                        int r;
                        while ((r = fis.read(b)) != -1) fos.write(b, 0, r);
                        break;
                    } catch (Exception ignored) {}
                }
            }
        }

        // 4. Нормализуем CRLF и BOM в Text/RUS/mail/*.txt (фикс +:TextLog1/... в 0.9.5)
        File mailDir = new File(dir, "Text/RUS/mail");
        if (mailDir.isDirectory()) {
            File[] mFiles = mailDir.listFiles();
            if (mFiles != null) {
                for (File mf : mFiles) {
                    if (!mf.isFile() || !mf.getName().toLowerCase(java.util.Locale.US).endsWith(".txt")) continue;
                    try {
                        byte[] raw = new byte[(int) mf.length()];
                        try (java.io.FileInputStream fis = new java.io.FileInputStream(mf)) { fis.read(raw); }
                        String s = new String(raw, StandardCharsets.UTF_8);
                        if (s.startsWith("\uFEFF")) s = s.substring(1);
                        String norm = s.replace("\r\n", "\n").replace("\r", "\n");
                        if (!norm.equals(s)) {
                            try (FileOutputStream fos = new FileOutputStream(mf)) {
                                fos.write(norm.getBytes(StandardCharsets.UTF_8));
                            }
                        }
                    } catch (Exception ignored) {}
                }
            }
        }

        // 5. Опциональное многопоточное нативное сжатие PNG и OGG
        if (compressPng) {
            String natDir = getApplicationInfo().nativeLibraryDir;
            final File pngBin = new File(natDir, "libpngquant.so");
            final File oggBin = new File(natDir, "liboggreenc.so");
            int cores = Math.max(2, Math.min(8, Runtime.getRuntime().availableProcessors()));

            if (!pngBin.exists() || !pngBin.canExecute()) {
                final String msg = "libpngquant.so: exists=" + pngBin.exists() + " exec=" + pngBin.canExecute();
                runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
            } else {
                List<File> pngs = new ArrayList<>();
                collectPngs(new File(dir, "Graphics"), pngs);
                final int totalP = pngs.size();
                final java.util.concurrent.atomic.AtomicInteger doneP = new java.util.concurrent.atomic.AtomicInteger(0);
                runOnUiThread(() -> mStatusText.setText(tr("Сжатие графики: 0/", "Compressing PNG: 0/") + totalP));
                java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(cores);
                for (final File pf : pngs) {
                    pool.submit(() -> {
                        File tmp = new File(pf.getAbsolutePath() + ".opt.png");
                        try {
                            Process p = new ProcessBuilder(pngBin.getAbsolutePath(), pf.getAbsolutePath(), tmp.getAbsolutePath()).start();
                            if (p.waitFor() == 0 && tmp.isFile() && tmp.length() > 0 && tmp.length() < pf.length()) {
                                pf.delete(); tmp.renameTo(pf);
                            } else { tmp.delete(); }
                        } catch (Throwable ignored) { tmp.delete(); }
                        int cur = doneP.incrementAndGet();
                        if (cur % 50 == 0 || cur == totalP) {
                            runOnUiThread(() -> mStatusText.setText(tr("Сжатие графики: ", "Compressing PNG: ") + cur + "/" + totalP));
                        }
                    });
                }
                pool.shutdown();
                try { pool.awaitTermination(15, java.util.concurrent.TimeUnit.MINUTES); } catch (InterruptedException ignored) {}
            }

            if (oggBin.exists() && oggBin.canExecute()) {
                List<File> oggs = new ArrayList<>();
                collectLargeOggs(new File(dir, "Audio"), oggs);
                final int totalO = oggs.size();
                final java.util.concurrent.atomic.AtomicInteger doneO = new java.util.concurrent.atomic.AtomicInteger(0);
                runOnUiThread(() -> mStatusText.setText(tr("Сжатие аудио: 0/", "Compressing OGG: 0/") + totalO));
                java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(cores);
                for (final File of : oggs) {
                    pool.submit(() -> {
                        File tmp = new File(of.getAbsolutePath() + ".opt.ogg");
                        try {
                            Process p = new ProcessBuilder(oggBin.getAbsolutePath(), of.getAbsolutePath(), tmp.getAbsolutePath()).start();
                            if (p.waitFor() == 0 && tmp.isFile() && tmp.length() > 0 && tmp.length() < of.length()) {
                                of.delete(); tmp.renameTo(of);
                            } else { tmp.delete(); }
                        } catch (Throwable ignored) { tmp.delete(); }
                        int cur = doneO.incrementAndGet();
                        if (cur % 5 == 0 || cur == totalO) {
                            runOnUiThread(() -> mStatusText.setText(tr("Сжатие аудио: ", "Compressing OGG: ") + cur + "/" + totalO));
                        }
                    });
                }
                pool.shutdown();
                try { pool.awaitTermination(15, java.util.concurrent.TimeUnit.MINUTES); } catch (InterruptedException ignored) {}
            }
        }
    }

    private void collectLargeOggs(File dir, List<File> out) {
        if (dir == null || !dir.isDirectory()) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.isDirectory()) collectLargeOggs(f, out);
            else if (f.getName().toLowerCase(java.util.Locale.US).endsWith(".ogg") && f.length() > 512000) out.add(f);
        }
    }

    private void collectPngs(File dir, List<File> out) {
        if (dir == null || !dir.isDirectory()) return;
        String low = dir.getName().toLowerCase(java.util.Locale.US);
        if (low.equals("system") || low.equals("lights") || low.equals("pictures")) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.isDirectory()) {
                collectPngs(f, out);
            } else if (f.getName().toLowerCase(java.util.Locale.US).endsWith(".png") && f.length() > 4096) {
                out.add(f);
            }
        }
    }

    private void pickCustomGameZip() {
        if (mBusy) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        startActivityForResult(intent, REQ_IMPORT_GAME_ZIP);
    }

    private String readShortGameVersion() {
        String full = readInstalledGameVersion();
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?i)(?:B\\.|v)?0\\.\\d+\\.\\d+(?:\\.\\d+)*")
                .matcher(full);
        if (m.find()) {
            String v = m.group();
            return Character.isDigit(v.charAt(0)) ? ("v" + v) : v;
        }
        return full.toUpperCase(java.util.Locale.US);
    }

    private String readInstalledGameVersion() {
        File ini = new File(gameDir(), "Game.ini");
        if (ini.isFile()) {
            try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(ini))) {
                String line;
                while ((line = br.readLine()) != null) {
                    String t = line.trim();
                    if (t.toLowerCase(java.util.Locale.US).startsWith("title=")) {
                        String val = t.substring(6).trim();
                        if (!val.isEmpty()) return val;
                    }
                }
            } catch (Exception ignored) {}
        }
        return "Universal";
    }

    private void deleteRec(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File c : kids) deleteRec(c);
        }
        f.delete();
    }

    private void cleanGameFilesKeepUserData(File dir) {
        if (dir == null || !dir.isDirectory()) return;
        String[] wipeDirs = {"Data", "Graphics", "Audio", "Text", "Fonts", "System"};
        for (String d : wipeDirs) deleteRec(new File(dir, d));
        File ms = new File(dir, "ModScripts");
        if (ms.isDirectory()) {
            File[] kids = ms.listFiles();
            if (kids != null) {
                for (File c : kids) {
                    String low = c.getName().toLowerCase(java.util.Locale.US);
                    if (low.equals("_mods") || low.equals("_mods_disabled")) continue;
                    deleteRec(c);
                }
            }
        }
    }

    private void extractBundledAsset() {
        mBusy = true;
        refreshDynamicLabels();
        mStatusText.setVisibility(View.VISIBLE);
        mProgressBar.setVisibility(View.VISIBLE);
        final boolean isUpdate = isGameReady();
        mStatusText.setText(isUpdate ? tr("Обновление файлов LonaRPG...", "Updating LonaRPG files...") : tr("Распаковка LonaRPG...", "Extracting LonaRPG..."));
        new Thread(() -> {
            try (InputStream raw = getAssets().open(ASSET_ZIP)) {
                if (isUpdate) cleanGameFilesKeepUserData(gameDir());
                unzipStream(raw, gameDir(), isUpdate);
                try { copyAssetDir("game_patches", gameDir()); } catch (Exception ignored) {}
                saveExtractedVersionCode(getAppVersionCode());
                runOnUiThread(() -> {
                    mBusy = false;
                    mStatusText.setVisibility(View.GONE);
                    mProgressBar.setVisibility(View.GONE);
                    refreshDynamicLabels();
                    Toast.makeText(this, tr("LonaRPG готова к запуску!", "LonaRPG is ready to play!"), Toast.LENGTH_SHORT).show();
                    SharedPreferences spDone = getSharedPreferences(PREFS, MODE_PRIVATE);
                    if (!spDone.getBoolean("asked_launcher_mode", false)) {
                        showFirstRunLauncherPrompt(spDone);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    mBusy = false;
                    mStatusText.setText(tr("Ошибка распаковки: ", "Extraction error: ") + e.getMessage());
                    refreshDynamicLabels();
                });
            }
        }).start();
    }

    private void unzipStream(InputStream raw, File destDir) throws Exception {
        unzipStream(raw, destDir, false);
    }

    private void unzipStream(InputStream raw, File destDir, boolean preserveUserData) throws Exception {
        if (!destDir.exists()) destDir.mkdirs();
        String destCanon = destDir.getCanonicalPath() + File.separator;
        byte[] buf = new byte[65536];
        int count = 0;
        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(raw, 65536))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName().replace('\\', '/');
                while (name.startsWith("/")) name = name.substring(1);
                String[] parts = name.split("/");
                int rootIdx = -1;
                for (int pi = 0; pi < parts.length; pi++) {
                    String seg = parts[pi].toLowerCase(java.util.Locale.US);
                    if (seg.equals("game.ini") || seg.equals("data") || seg.equals("graphics")
                            || seg.equals("audio") || seg.equals("fonts") || seg.equals("text")
                            || seg.equals("modscripts") || seg.equals("userdata") || seg.equals("system")
                            || seg.equals("patches.json") || seg.equals("settings.json")) {
                        rootIdx = pi;
                        break;
                    }
                }
                if (rootIdx > 0) {
                    StringBuilder sb = new StringBuilder();
                    for (int pi = rootIdx; pi < parts.length; pi++) {
                        if (pi > rootIdx) sb.append('/');
                        sb.append(parts[pi]);
                    }
                    if (entry.isDirectory()) sb.append('/');
                    name = sb.toString();
                } else if (rootIdx == -1 && parts.length > 1) {
                    name = name.substring(name.indexOf('/') + 1);
                }
                if (name.isEmpty()) continue;
                File out = new File(destDir, name);
                if (!out.getCanonicalPath().startsWith(destCanon)) continue;
                if (preserveUserData && out.exists()) {
                    String lower = name.toLowerCase(java.util.Locale.US);
                    if (lower.startsWith("userdata/") || lower.startsWith("modscripts/_mods/")
                            || (lower.startsWith("save") && lower.endsWith(".rvdata2"))) {
                        continue;
                    }
                }
                if (entry.isDirectory()) {
                    out.mkdirs();
                } else {
                    File parent = out.getParentFile();
                    if (parent != null && !parent.exists()) parent.mkdirs();
                    try (FileOutputStream fos = new FileOutputStream(out)) {
                        int n;
                        while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                    }
                }
                count++;
                if (count % 150 == 0) {
                    final int c = count;
                    runOnUiThread(() -> {
                        mStatusText.setText(tr("Распаковано файлов: ", "Files extracted: ") + c);
                        mProgressBar.setIndeterminate(true);
                    });
                }
            }
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        Uri uri = data.getData();

        if (req == REQ_IMPORT_GAME_ZIP && uri != null) {
            showImportAutoPatchDialog(uri);
            return;
        }
 else if (req == REQ_IMPORT_MOD && uri != null) {
            Toast.makeText(this, tr("Установка мода...", "Installing mod..."), Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                try {
                    LonaModSaveManager.ModInstallResult mr =
                            LonaModSaveManager.installModArchive(this, uri, modsDir());
                    runOnUiThread(() -> {
                        refreshDynamicLabels();
                        if (!mr.missingDeps.isEmpty()) {
                            LinearLayout b = new LinearLayout(this);
                            b.setOrientation(LinearLayout.VERTICAL);
                            TextView t = new TextView(this);
                            t.setText(tr("Установлено: ", "Installed: ") + android.text.TextUtils.join(", ", mr.installed)
                                    + tr("\n\nНе найдены зависимости:\n• ", "\n\nMissing dependencies:\n• ")
                                    + android.text.TextUtils.join("\n• ", mr.missingDeps)
                                    + tr("\n\nУстановите недостающие моды, чтобы избежать ошибок.", "\n\nInstall missing mods to avoid errors."));
                            t.setTextColor(0xFFE8DED2);
                            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                            b.addView(t);
                            LinearLayout f = makeFooterRow();
                            final AlertDialog[] dref = new AlertDialog[1];
                            TextView ok = makePillButton(tr("Понятно", "Got it"), 0xCC2B2228, 0xFFE5B869);
                            ok.setOnClickListener(v -> { if (dref[0] != null) dref[0].dismiss(); });
                            f.addView(ok);
                            dref[0] = createLonaDialog(tr("Проверка зависимостей", "Dependency Check"), b, f);
                        } else {
                            Toast.makeText(this, tr("Установлено: ", "Installed: ") + android.text.TextUtils.join(", ", mr.installed), Toast.LENGTH_LONG).show();
                        }
                    });
                } catch (Exception e) {
                    final String err = e.getMessage() != null ? e.getMessage() : tr("неизвестная ошибка", "unknown error");
                    runOnUiThread(() -> Toast.makeText(this, tr("Ошибка установки мода: ", "Mod install error: ") + err, Toast.LENGTH_LONG).show());
                }
            }).start();
        } else if (req == REQ_EXPORT_SAVES && uri != null) {
            new Thread(() -> {
                int saved = 0, previews = 0;
                try (OutputStream os = getContentResolver().openOutputStream(uri);
                     ZipOutputStream zos = new ZipOutputStream(os)) {
                    File ud = new File(gameDir(), "UserData");
                    File[] files = ud.listFiles();
                    byte[] buf = new byte[16384];
                    if (files != null) {
                        for (File f : files) {
                            if (!f.isFile()) continue;
                            String low = f.getName().toLowerCase(java.util.Locale.ROOT);
                            boolean isSav = low.endsWith(".rvdata2");
                            boolean isPng = low.endsWith(".png") && (low.startsWith("save") || low.startsWith("sav"));
                            if (isSav || isPng) {
                                zos.putNextEntry(new ZipEntry("UserData/" + f.getName()));
                                try (FileInputStream fis = new FileInputStream(f)) {
                                    int n;
                                    while ((n = fis.read(buf)) > 0) zos.write(buf, 0, n);
                                }
                                zos.closeEntry();
                                if (isSav) saved++; else previews++;
                            }
                        }
                    }
                } catch (Exception ignored) {}
                final int totalS = saved, totalP = previews;
                runOnUiThread(() -> Toast.makeText(this,
                        totalS > 0 ? tr("Экспортировано: " + totalS + " сейв., " + totalP + " превью", "Exported: " + totalS + " saves, " + totalP + " previews") : tr("Сохранения в UserData не найдены", "No saves found in UserData"),
                        Toast.LENGTH_LONG).show());
            }).start();
        } else if (req == REQ_IMPORT_SAVES) {
            final List<Uri> uris = new ArrayList<>();
            android.content.ClipData clip = data.getClipData();
            if (clip != null && clip.getItemCount() > 0) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    Uri u = clip.getItemAt(i).getUri();
                    if (u != null) uris.add(u);
                }
            } else if (uri != null) {
                uris.add(uri);
            }
            if (uris.isEmpty()) return;
            Toast.makeText(this, tr("Импорт сохранений...", "Importing saves..."), Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                LonaModSaveManager.SaveImportResult sr =
                        LonaModSaveManager.importSaves(this, uris, gameDir());
                runOnUiThread(() -> {
                    String msg;
                    if (sr.savesCount > 0 || sr.previewsCount > 0) {
                        msg = tr("Импортировано: " + sr.savesCount + " сейв., " + sr.previewsCount + " превью", "Imported: " + sr.savesCount + " saves, " + sr.previewsCount + " previews");
                    } else if (sr.errorsCount > 0) {
                        msg = tr("Ошибка импорта: ", "Import error: ") + sr.lastError;
                    } else {
                        msg = tr("Сохранения (.rvdata2) не найдены", "No save files (.rvdata2) found");
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                });
            }).start();
        }
    }

    private void deleteRecursive(File f) {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        f.delete();
    }
}
