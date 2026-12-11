package com.hatkid.mkxpz.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Top-aligned dark Material 3 drawer with sections, inline toggles (stay open) and press animations.
 */
public class SideDrawer extends FrameLayout
{
    private static final int COLOR_BG       = 0xFF1A1013;
    private static final int COLOR_HEADER   = 0xFF0E090A;
    private static final int COLOR_TONAL    = 0xFF2B161B;
    private static final int COLOR_TEXT     = 0xFFF3E9EB;
    private static final int COLOR_MILK     = 0xFFC22942;
    private static final int COLOR_ON_MILK  = 0xFFFAF2F3;
    private static final int COLOR_SUBTITLE = 0xFFA88E93;
    private static final int COLOR_DIVIDER  = 0x33C22942;
    private static final int COLOR_BORDER   = 0xFF4A2029;

    private final View scrim;
    private final LinearLayout panel;
    private final ScrollView scroll;
    private final LinearLayout items;
    private boolean open;
    private int savedScrollY = 0;

    public SideDrawer(Context ctx)
    {
        super(ctx);
        setClickable(false);

        scrim = new View(ctx);
        scrim.setBackgroundColor(0xA6000000);
        scrim.setVisibility(GONE);
        scrim.setOnClickListener(v -> close());
        addView(scrim, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClickable(true);

        float r = Ui.dp(ctx, 24);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_BG);
        bg.setStroke(Math.max(1, Ui.dp(ctx, 1)), COLOR_BORDER);
        bg.setCornerRadii(new float[] { 0f, 0f, 0f, 0f, r, r, r, r });
        panel.setBackground(bg);

        if (Build.VERSION.SDK_INT >= 21) {
            panel.setElevation(Ui.dp(ctx, 16));
            panel.setClipToOutline(true);
        }

        scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        items = new LinearLayout(ctx);
        items.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(items, new ScrollView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        panel.addView(scroll, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        View handle = new View(ctx);
        GradientDrawable handleBg = new GradientDrawable();
        handleBg.setColor(0x66C22942);
        handleBg.setCornerRadius(Ui.dp(ctx, 2));
        handle.setBackground(handleBg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Ui.dp(ctx, 42), Ui.dp(ctx, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.topMargin = Ui.dp(ctx, 6);
        hlp.bottomMargin = Ui.dp(ctx, 8);
        handle.setOnClickListener(v -> close());
        panel.addView(handle, hlp);

        int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
        int width = Math.min(Ui.dp(ctx, 430), (int) (screenW * 0.88f));
        int maxHeight = (int) (screenH * 0.88f);

        LayoutParams lp = new LayoutParams(width, maxHeight, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        addView(panel, lp);
        panel.setVisibility(INVISIBLE);
    }

    private Drawable rowBg(Context ctx)
    {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x00000000);
        bg.setCornerRadius(Ui.dp(ctx, 12));
        if (Build.VERSION.SDK_INT >= 21)
            return new RippleDrawable(ColorStateList.valueOf(0x33C22942), bg, null);
        return bg;
    }

    private Drawable pillBg(Context ctx, boolean active)
    {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(active ? COLOR_MILK : COLOR_TONAL);
        bg.setCornerRadius(Ui.dp(ctx, 100));
        if (!active) bg.setStroke(Math.max(1, Ui.dp(ctx, 1)), COLOR_BORDER);
        return bg;
    }

    private void attachPressAnim(View v)
    {
        v.setOnTouchListener((view, ev) -> {
            int a = ev.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(80).start();
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).setDuration(110).start();
            }
            return false;
        });
    }

    public void addHeader(String title, String subtitle)
    {
        Context ctx = getContext();
        LinearLayout h = new LinearLayout(ctx);
        h.setOrientation(LinearLayout.VERTICAL);
        h.setBackgroundColor(COLOR_HEADER);
        int p = Ui.dp(ctx, 20);
        h.setPadding(p, Ui.dp(ctx, 16), p, Ui.dp(ctx, 14));

        TextView t = Ui.text(ctx, title, 19, COLOR_MILK);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        h.addView(t);

        if (subtitle != null) {
            TextView s = Ui.text(ctx, subtitle, 12, COLOR_SUBTITLE);
            s.setPadding(0, Ui.dp(ctx, 3), 0, 0);
            h.addView(s);
        }
        items.addView(h);
    }

    public void addSection(String title)
    {
        Context ctx = getContext();
        View div = new View(ctx);
        div.setBackgroundColor(COLOR_DIVIDER);
        items.addView(div, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(ctx, 1))));

        TextView t = Ui.text(ctx, title.toUpperCase(), 11, COLOR_SUBTITLE);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        if (Build.VERSION.SDK_INT >= 21) t.setLetterSpacing(0.08f);
        t.setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 10), Ui.dp(ctx, 20), Ui.dp(ctx, 4));
        items.addView(t);
    }

    public View addItem(int icon, String label, Runnable action)
    {
        return addRowInternal(icon, label, null, false, true, action);
    }

    /** Toggle item: updates state in place WITHOUT closing the drawer. */
    public View addToggleItem(int icon, String label, String badge, boolean active, Runnable action)
    {
        return addRowInternal(icon, label, badge, active, false, action);
    }

    private View addRowInternal(int icon, String label, String badgeText, boolean badgeActive, boolean closeOnClick, Runnable action)
    {
        Context ctx = getContext();
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(ctx, 46));
        row.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 6), Ui.dp(ctx, 16), Ui.dp(ctx, 6));
        row.setBackground(rowBg(ctx));
        row.setClickable(true);
        attachPressAnim(row);

        ImageView iv = new ImageView(ctx);
        if (icon != 0) {
            iv.setImageResource(icon);
            iv.setColorFilter(COLOR_MILK, PorterDuff.Mode.SRC_IN);
        }
        row.addView(iv, new LinearLayout.LayoutParams(Ui.dp(ctx, 20), Ui.dp(ctx, 20)));

        TextView tv = Ui.text(ctx, label, 14, COLOR_TEXT);
        tv.setPadding(Ui.dp(ctx, 14), 0, Ui.dp(ctx, 8), 0);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (badgeText != null) {
            TextView b = Ui.text(ctx, badgeText, 11, badgeActive ? COLOR_ON_MILK : COLOR_SUBTITLE);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setBackground(pillBg(ctx, badgeActive));
            b.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 4), Ui.dp(ctx, 10), Ui.dp(ctx, 4));
            row.addView(b);
        }

        row.setOnClickListener(v -> {
            if (closeOnClick) close();
            action.run();
        });

        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(Ui.dp(ctx, 6), Ui.dp(ctx, 1), Ui.dp(ctx, 6), Ui.dp(ctx, 1));
        items.addView(row, rlp);
        return row;
    }

    public void clearItems()
    {
        savedScrollY = scroll.getScrollY();
        items.removeAllViews();
    }

    public void restoreScroll()
    {
        final int y = savedScrollY;
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    public boolean isOpen() { return open; }
    public void toggle() { if (open) close(); else open(); }

    private int slideDistance()
    {
        int h = panel.getHeight();
        if (h <= 0) h = panel.getLayoutParams().height;
        if (h <= 0) h = (int) (getContext().getResources().getDisplayMetrics().heightPixels * 0.88f);
        return h + Ui.dp(getContext(), 24);
    }

    public void open()
    {
        if (open) return;
        open = true;
        bringToFront();
        scrim.setVisibility(VISIBLE);
        scrim.setAlpha(0f);
        scrim.animate().alpha(1f).setDuration(180).start();
        panel.setVisibility(VISIBLE);
        panel.setTranslationY(-slideDistance());
        panel.animate().translationY(0f).setDuration(220).start();
    }

    public void close()
    {
        if (!open) return;
        open = false;
        scrim.animate().alpha(0f).setDuration(160)
            .withEndAction(() -> scrim.setVisibility(GONE)).start();
        panel.animate().translationY(-slideDistance()).setDuration(190)
            .withEndAction(() -> panel.setVisibility(INVISIBLE)).start();
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) { return false; }

    @Override
    public boolean onTouchEvent(MotionEvent ev) { return open && super.onTouchEvent(ev); }
}
