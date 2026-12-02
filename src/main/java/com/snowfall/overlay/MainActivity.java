package com.snowfall.overlay;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

public class MainActivity extends Activity {

    private static final int NIGHT = 0xFF0A1430;
    private static final int INK = 0xFFEAF1FF;
    private static final int MUTED = 0xFFA9BBDC;

    private SharedPreferences prefs;
    private Button toggle;
    private TextView status;
    private boolean pendingStart = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(SnowService.PREFS, MODE_PRIVATE);
        getWindow().setBackgroundDrawable(new ColorDrawable(NIGHT));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(NIGHT);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(32), dp(24), dp(32));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = label("Снегопад", 36, INK);
        title.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        root.addView(title, rowParams(0));

        TextView lead = label("Снег падает поверх всех приложений. Касания проходят сквозь него.", 15, MUTED);
        root.addView(lead, rowParams(8));

        status = label("", 15, INK);
        status.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        root.addView(status, rowParams(28));

        toggle = new Button(this);
        toggle.setAllCaps(false);
        toggle.setTextSize(17);
        toggle.setTextColor(NIGHT);
        toggle.setMinHeight(dp(56));
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(INK);
        pill.setCornerRadius(dp(28));
        toggle.setBackground(pill);
        toggle.setOnClickListener(v -> onToggle());
        root.addView(toggle, rowParams(12));

        addSlider(root, "Густота", "density", 0, 100, 55);
        addSlider(root, "Скорость", "speed", 0, 100, 45);
        addSlider(root, "Ветер", "wind", -100, 100, 15);

        TextView note = label(
                "После перезагрузки телефона снег нужно включить заново. "
                        + "Выключить его можно кнопкой выше или в шторке уведомлений.",
                13, MUTED);
        root.addView(note, rowParams(32));

        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pendingStart && Settings.canDrawOverlays(this)) {
            pendingStart = false;
            startSnow();
        }
        refreshUi();
    }

    private void onToggle() {
        if (SnowService.running) {
            stopService(new Intent(this, SnowService.class));
            SnowService.running = false;
            refreshUi();
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            pendingStart = true;
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        startSnow();
    }

    private void startSnow() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        startForegroundService(new Intent(this, SnowService.class));
        SnowService.running = true;
        refreshUi();
    }

    private void refreshUi() {
        boolean on = SnowService.running;
        toggle.setText(on ? "Выключить снег" : "Включить снег");
        if (on) {
            status.setText("Снег идёт");
        } else if (Settings.canDrawOverlays(this)) {
            status.setText("Снег выключен");
        } else {
            status.setText("Нужно разрешение «Поверх других окон»");
        }
    }

    private void addSlider(LinearLayout parent, String name, String key,
                           int min, int max, int def) {
        parent.addView(label(name, 14, MUTED), rowParams(24));

        SeekBar bar = new SeekBar(this);
        bar.setMax(max - min);
        bar.setProgress(prefs.getInt(key, def) - min);
        bar.setProgressTintList(ColorStateList.valueOf(INK));
        bar.setThumbTintList(ColorStateList.valueOf(INK));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    prefs.edit().putInt(key, progress + min).apply();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        parent.addView(bar, rowParams(4));
    }

    private TextView label(String text, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private LinearLayout.LayoutParams rowParams(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
