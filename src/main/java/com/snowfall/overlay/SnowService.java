package com.snowfall.overlay;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import java.util.Random;

public class SnowService extends Service {

    static final String PREFS = "snow";
    static final String ACTION_STOP = "com.snowfall.overlay.STOP";

    private static final String CHANNEL_ID = "snow";
    private static final int NOTIFICATION_ID = 1;

    // MainActivity reads this to show the current state.
    static volatile boolean running = false;

    private SharedPreferences prefs;
    private WindowManager windowManager;
    private SnowView view;

    private final SharedPreferences.OnSharedPreferenceChangeListener prefsListener =
            (sp, key) -> applyPrefs();

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(prefsListener);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }

        if (!Settings.canDrawOverlays(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }

        if (view == null) {
            addSnowView();
        }
        running = view != null;
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener);
        if (view != null) {
            try {
                windowManager.removeView(view);
            } catch (RuntimeException ignored) {
                // The window is already gone.
            }
            view = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void addSnowView() {
        windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        view = new SnowView(this);
        applyPrefs();

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        // Android 12+ blocks taps that pass through an overlay more opaque than 0.8.
        lp.alpha = 0.79f;
        lp.setTitle("Snowfall");
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }

        try {
            windowManager.addView(view, lp);
        } catch (RuntimeException e) {
            view = null;
            stopSelf();
        }
    }

    private void applyPrefs() {
        if (view != null) {
            view.setParams(
                    prefs.getInt("density", 55),
                    prefs.getInt("speed", 45),
                    prefs.getInt("wind", 15));
        }
    }

    private Notification buildNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "Снегопад", NotificationManager.IMPORTANCE_LOW);
        nm.createNotificationChannel(channel);

        PendingIntent open = PendingIntent.getActivity(
                this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Intent stopIntent = new Intent(this, SnowService.class).setAction(ACTION_STOP);
        PendingIntent stop = PendingIntent.getService(
                this, 1, stopIntent, PendingIntent.FLAG_IMMUTABLE);

        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Снег идёт")
                .setContentText("Нажмите, чтобы изменить настройки")
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Выключить", stop)
                .build();
    }

    /** Full-screen transparent view that draws and animates the snowflakes. */
    private static class SnowView extends View implements Choreographer.FrameCallback {

        private static final int MAX = 600;

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Bitmap sprite = makeSprite();
        private final Rect src = new Rect(0, 0, 64, 64);
        private final RectF dst = new RectF();
        private final Random rnd = new Random();
        private final float dp;

        private final float[] fx = new float[MAX];
        private final float[] fy = new float[MAX];
        private final float[] fz = new float[MAX];
        private final float[] fph = new float[MAX];
        private final float[] ffq = new float[MAX];
        private int count = 0;

        private int density = 55;
        private int speed = 45;
        private int wind = 15;

        private float w = 0f;
        private float h = 0f;
        private long lastNanos = 0L;
        private double clock = 0.0;
        private boolean active = false;

        SnowView(Context context) {
            super(context);
            dp = context.getResources().getDisplayMetrics().density;
        }

        private static Bitmap makeSprite() {
            Bitmap b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new RadialGradient(32f, 32f, 32f,
                    new int[]{0xFFFFFFFF, 0xD9F0F6FF, 0x00DCEAFF},
                    new float[]{0f, 0.35f, 1f},
                    Shader.TileMode.CLAMP));
            c.drawCircle(32f, 32f, 32f, p);
            return b;
        }

        void setParams(int density, int speed, int wind) {
            this.density = density;
            this.speed = speed;
            this.wind = wind;
            recount();
        }

        private void recount() {
            if (w <= 0f || h <= 0f) {
                return;
            }
            float areaDp = (w / dp) * (h / dp);
            int n = Math.min(MAX,
                    Math.round(areaDp / 1800f * (0.12f + (density / 100f) * 1.65f)));
            while (count < n) {
                newFlake(count, true);
                count++;
            }
            if (count > n) {
                count = n;
            }
        }

        private void newFlake(int i, boolean anywhere) {
            fx[i] = rnd.nextFloat() * w;
            fy[i] = anywhere ? rnd.nextFloat() * h : -(20f + rnd.nextFloat() * 40f) * dp;
            fz[i] = (float) Math.pow(rnd.nextFloat(), 1.6);
            fph[i] = rnd.nextFloat() * 6.2832f;
            ffq[i] = 0.4f + rnd.nextFloat() * 0.8f;
        }

        private float spawnX() {
            float wd = wind / 100f;
            float extra = Math.abs(wd) * h * 0.8f;
            return rnd.nextFloat() * (w + extra) - (wd > 0f ? extra : 0f);
        }

        @Override
        protected void onSizeChanged(int newW, int newH, int oldW, int oldH) {
            super.onSizeChanged(newW, newH, oldW, oldH);
            w = newW;
            h = newH;
            recount();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            active = true;
            lastNanos = 0L;
            Choreographer.getInstance().postFrameCallback(this);
        }

        @Override
        protected void onDetachedFromWindow() {
            active = false;
            Choreographer.getInstance().removeFrameCallback(this);
            super.onDetachedFromWindow();
        }

        @Override
        public void doFrame(long frameTimeNanos) {
            if (!active) {
                return;
            }
            float dt = lastNanos == 0L ? 0f : Math.min(0.05f, (frameTimeNanos - lastNanos) / 1.0e9f);
            lastNanos = frameTimeNanos;
            clock += dt;
            step(dt);
            invalidate();
            Choreographer.getInstance().postFrameCallback(this);
        }

        private void step(float dt) {
            float spd = 0.3f + (speed / 100f) * 1.7f;
            float wd = wind / 100f;
            for (int i = 0; i < count; i++) {
                float z = fz[i];
                float sway = (float) Math.sin(clock * ffq[i] + fph[i]) * (10f + z * 14f) * dp;
                fy[i] += (28f + z * 85f) * spd * dp * dt;
                fx[i] += (wd * (30f + z * 90f) * spd * dp + sway) * dt;

                float d = (4f + z * 10f) * dp;
                if (fy[i] > h + d) {
                    fy[i] = -d;
                    fx[i] = spawnX();
                }
                if (fx[i] > w + d) {
                    fx[i] = -d;
                } else if (fx[i] < -d) {
                    fx[i] = w + d;
                }
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            for (int i = 0; i < count; i++) {
                float z = fz[i];
                float d = (4f + z * 10f) * dp;
                paint.setAlpha((int) ((0.4f + z * 0.6f) * 255f));
                dst.set(fx[i] - d / 2f, fy[i] - d / 2f, fx[i] + d / 2f, fy[i] + d / 2f);
                canvas.drawBitmap(sprite, src, dst, paint);
            }
        }
    }
}
