package com.teleprompter.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

public class TeleprompterService extends Service {

    public static final String PREFS = "prompter";
    public static final String KEY_TEXT = "script";
    public static final String KEY_FONT = "font_size";
    public static final String KEY_SPEED = "speed";
    public static final String KEY_CTRL_X = "control_x";
    public static final String KEY_CTRL_Y = "control_y";

    public static final int MIN_FONT = 16;
    public static final int MAX_FONT = 96;
    public static final int DEFAULT_FONT = 28;
    public static final int MIN_SPEED = 10;
    public static final int MAX_SPEED = 200;
    public static final int DEFAULT_SPEED = 60;

    public static final String ACTION_START = "com.teleprompter.app.action.START";
    public static final String ACTION_STOP = "com.teleprompter.app.action.STOP";

    private static final String CHANNEL_ID = "prompter_overlay";
    private static final int NOTIFICATION_ID = 1;

    private WindowManager windowManager;
    private SharedPreferences prefs;
    private float density;
    private int screenWidth;
    private int screenHeight;

    private LinearLayout textPanel;
    private FrameLayout scrollArea;
    private TextView textView;
    private WindowManager.LayoutParams textLayoutParams;

    private DragControlBar controlBar;
    private WindowManager.LayoutParams controlLayoutParams;
    private TextView playButton;

    private String script = "";
    private int fontSp = DEFAULT_FONT;
    private float speedDps = DEFAULT_SPEED;
    private boolean playing = true;
    private boolean overlaysShown = false;

    private float offsetPx = 0f;
    private long lastFrameNanos = 0L;

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (textView == null) {
                return;
            }
            if (lastFrameNanos == 0L) {
                lastFrameNanos = frameTimeNanos;
            }
            float dt = (frameTimeNanos - lastFrameNanos) / 1000000000f;
            lastFrameNanos = frameTimeNanos;
            if (dt > 0.1f) {
                dt = 0.1f;
            }
            offsetPx -= speedDps * density * dt;
            if (offsetPx + textView.getHeight() < 0) {
                offsetPx = scrollArea != null ? scrollArea.getHeight() : 0;
            }
            textView.setTranslationY(offsetPx);
            if (playing) {
                Choreographer.getInstance().postFrameCallback(this);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        density = getResources().getDisplayMetrics().density;
        createNotificationChannel();
        updateScreenMetrics();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;
        if (ACTION_STOP.equals(action)) {
            stopSelf();
            return START_NOT_STICKY;
        }

        startForegroundCompat();

        script = prefs.getString(KEY_TEXT, "");
        fontSp = clamp(prefs.getInt(KEY_FONT, DEFAULT_FONT), MIN_FONT, MAX_FONT);
        speedDps = clamp(prefs.getInt(KEY_SPEED, DEFAULT_SPEED), MIN_SPEED, MAX_SPEED);

        if (script.trim().isEmpty()) {
            stopSelf();
            return START_NOT_STICKY;
        }

        if (!overlaysShown) {
            showOverlays();
        } else {
            applySettings(true);
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        updateScreenMetrics();
        if (overlaysShown) {
            removeOverlays();
            showOverlays();
        }
    }

    @Override
    public void onDestroy() {
        removeOverlays();
        try {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private void updateScreenMetrics() {
        DisplayMetrics metrics = new DisplayMetrics();
        windowManager.getDefaultDisplay().getRealMetrics(metrics);
        screenWidth = metrics.widthPixels;
        screenHeight = metrics.heightPixels;
    }

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.notif_channel_desc));
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.createNotificationChannel(channel);
        }
    }

    private void startForegroundCompat() {
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_prompter)
                .setContentTitle(getString(R.string.notif_title))
                .setContentText(getString(R.string.notif_text))
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics()));
    }

    private void showOverlays() {
        updateScreenMetrics();
        removeOverlays();

        // ---- Scrolling text panel ----
        textPanel = new LinearLayout(this);
        textPanel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable panelBg = new GradientDrawable();
        panelBg.setShape(GradientDrawable.RECTANGLE);
        panelBg.setColor(0x8C000000);
        panelBg.setCornerRadius(dp(18));
        textPanel.setBackground(panelBg);

        // A grip bar at the top of the panel: drag it to move the whole panel.
        TextView grip = new TextView(this);
        grip.setText("≡  拖这里移动面板");
        grip.setTextColor(0xCCFFFFFF);
        grip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        grip.setGravity(Gravity.CENTER);
        grip.setPadding(0, dp(4), 0, dp(4));
        grip.setOnTouchListener(new View.OnTouchListener() {
            private float downRawY;
            private int startY;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawY = event.getRawY();
                        startY = textLayoutParams.y;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int maxY = Math.max(0, screenHeight - textLayoutParams.height);
                        textLayoutParams.y = (int) clamp(startY + (event.getRawY() - downRawY), 0, maxY);
                        try {
                            windowManager.updateViewLayout(textPanel, textLayoutParams);
                        } catch (Exception ignored) {
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        return true;
                    default:
                        return false;
                }
            }
        });
        textPanel.addView(grip, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(28)));

        // The text lives inside this clipped area. Swiping vertically scrubs the text.
        scrollArea = new FrameLayout(this);
        scrollArea.setClipChildren(true);
        textPanel.addView(scrollArea, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        textView = new FullHeightTextView(this);
        textView.setTextColor(Color.WHITE);
        textView.setTypeface(Typeface.DEFAULT_BOLD);
        textView.setGravity(Gravity.CENTER_HORIZONTAL);
        textView.setIncludeFontPadding(false);
        textView.setLineSpacing(0f, 1.35f);
        textView.setPadding(dp(20), dp(14), dp(20), dp(14));
        textView.setShadowLayer(10f, 0f, 3f, 0xFF000000);

        FrameLayout.LayoutParams tvParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        tvParams.gravity = Gravity.TOP | Gravity.START;
        scrollArea.addView(textView, tvParams);

        scrollArea.setOnTouchListener(new View.OnTouchListener() {
            private float downRawY;
            private float startOffset;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawY = event.getRawY();
                        startOffset = offsetPx;
                        Choreographer.getInstance().removeFrameCallback(frameCallback);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dy = event.getRawY() - downRawY;
                        float maxOffset = scrollArea.getHeight();
                        float minOffset = -Math.max(0f, textView.getHeight() - dp(48));
                        offsetPx = clamp(startOffset + dy, minOffset, maxOffset);
                        textView.setTranslationY(offsetPx);
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        // Resume auto-scrolling from where the finger left the text.
                        lastFrameNanos = 0L;
                        if (playing) {
                            startScrolling();
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });

        textLayoutParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                (int) (screenHeight * 0.42f),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        textLayoutParams.gravity = Gravity.TOP | Gravity.START;
        textLayoutParams.x = 0;
        textLayoutParams.y = (int) (screenHeight * 0.10f);

        try {
            windowManager.addView(textPanel, textLayoutParams);
        } catch (Exception e) {
            removeOverlays();
            stopSelf();
            return;
        }

        // ---- Draggable control bar ----
        controlBar = new DragControlBar(this);
        controlBar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setShape(GradientDrawable.RECTANGLE);
        barBg.setColor(0xCC000000);
        barBg.setCornerRadius(dp(24));
        controlBar.setBackground(barBg);
        controlBar.setPadding(dp(6), dp(4), dp(6), dp(4));

        addGripLabel(controlBar);
        playButton = addControlButton("开始", v -> togglePlay());
        addControlButton("字−", v -> changeFont(-2));
        addControlButton("字+", v -> changeFont(2));
        addControlButton("慢", v -> changeSpeed(-10));
        addControlButton("快", v -> changeSpeed(10));
        addControlButton("关闭", v -> stopSelf());

        // Restore the control bar position saved by a previous drag, if any.
        final boolean restorePosition = prefs.contains(KEY_CTRL_X) && prefs.contains(KEY_CTRL_Y);
        final int savedX = prefs.getInt(KEY_CTRL_X, 0);
        final int savedY = prefs.getInt(KEY_CTRL_Y, 0);
        controlLayoutParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        controlLayoutParams.gravity = Gravity.TOP | Gravity.START;
        controlLayoutParams.x = restorePosition ? savedX : 0;
        controlLayoutParams.y = restorePosition ? savedY : Math.max(0, screenHeight - dp(140));

        try {
            windowManager.addView(controlBar, controlLayoutParams);
        } catch (Exception e) {
            removeOverlays();
            stopSelf();
            return;
        }
        controlBar.post(() -> {
            if (controlBar == null || controlLayoutParams == null) {
                return;
            }
            int maxX = Math.max(0, screenWidth - controlBar.getWidth());
            int maxY = Math.max(0, screenHeight - controlBar.getHeight());
            if (restorePosition) {
                // Clamp to the current screen in case resolution/orientation changed.
                controlLayoutParams.x = clamp(savedX, 0, maxX);
                controlLayoutParams.y = clamp(savedY, 0, maxY);
            } else {
                controlLayoutParams.x = Math.max(0, (screenWidth - controlBar.getWidth()) / 2);
                controlLayoutParams.y = clamp(controlLayoutParams.y, 0, maxY);
            }
            try {
                windowManager.updateViewLayout(controlBar, controlLayoutParams);
            } catch (Exception ignored) {
            }
            saveControlPosition();
        });

        overlaysShown = true;
        applySettings(true);
    }

    private void applySettings(boolean resetScroll) {
        if (textView == null) {
            return;
        }
        // Two blank lines at the very beginning give the speaker a moment to prepare
        // before the first words scroll into view.
        textView.setText("\n\n" + script);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp);
        if (resetScroll) {
            // Always open at the very beginning and stay paused until the user taps "开始".
            offsetPx = 0f;
            lastFrameNanos = 0L;
            textView.setTranslationY(0f);
            playing = false;
            if (playButton != null) {
                playButton.setText("开始");
            }
            Choreographer.getInstance().removeFrameCallback(frameCallback);
        } else {
            startScrolling();
        }
    }

    private void startScrolling() {
        if (!playing) {
            return;
        }
        Choreographer.getInstance().removeFrameCallback(frameCallback);
        Choreographer.getInstance().postFrameCallback(frameCallback);
    }

    private void togglePlay() {
        playing = !playing;
        if (playButton != null) {
            playButton.setText(playing ? "暂停" : "开始");
        }
        if (playing) {
            lastFrameNanos = 0L;
            startScrolling();
        } else {
            Choreographer.getInstance().removeFrameCallback(frameCallback);
        }
    }

    private void changeFont(int delta) {
        fontSp = clamp(fontSp + delta, MIN_FONT, MAX_FONT);
        prefs.edit().putInt(KEY_FONT, fontSp).apply();
        if (textView != null) {
            textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp);
            offsetPx = 0f;
            lastFrameNanos = 0L;
            textView.setTranslationY(0f);
            startScrolling();
        }
    }

    private void changeSpeed(int delta) {
        speedDps = clamp(speedDps + delta, MIN_SPEED, MAX_SPEED);
        prefs.edit().putInt(KEY_SPEED, (int) speedDps).apply();
    }

    private TextView addControlButton(String label, View.OnClickListener listener) {
        TextView button = new TextView(this);
        button.setText(label);
        button.setTextColor(Color.WHITE);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        button.setGravity(Gravity.CENTER);
        button.setBackgroundResource(R.drawable.bg_control_button);
        button.setPadding(dp(8), dp(7), dp(8), dp(7));
        button.setClickable(true);
        button.setFocusable(false);
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.leftMargin = dp(2);
        params.rightMargin = dp(2);
        controlBar.addView(button, params);
        return button;
    }

    private void saveControlPosition() {
        if (controlLayoutParams == null) {
            return;
        }
        prefs.edit()
                .putInt(KEY_CTRL_X, controlLayoutParams.x)
                .putInt(KEY_CTRL_Y, controlLayoutParams.y)
                .apply();
    }

    private void addGripLabel(LinearLayout parent) {
        TextView handle = new TextView(this);
        handle.setText("≡");
        handle.setTextColor(0xFFCCCCCC);
        handle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        handle.setGravity(Gravity.CENTER);
        handle.setPadding(dp(6), dp(4), dp(6), dp(4));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.leftMargin = dp(2);
        params.rightMargin = dp(2);
        parent.addView(handle, params);
    }

    private void removeOverlays() {
        Choreographer.getInstance().removeFrameCallback(frameCallback);
        playing = true;
        if (textPanel != null) {
            try {
                windowManager.removeView(textPanel);
            } catch (Exception ignored) {
            }
        }
        if (controlBar != null) {
            try {
                windowManager.removeView(controlBar);
            } catch (Exception ignored) {
            }
        }
        textPanel = null;
        scrollArea = null;
        textView = null;
        controlBar = null;
        playButton = null;
        overlaysShown = false;
    }

    /**
     * TextView that always measures itself at its full content height, ignoring the
     * parent's height limit. Without this, a long script inside the fixed-height panel
     * is measured with AT_MOST and its tail is silently cut off (more so at large fonts).
     */
    private static class FullHeightTextView extends TextView {
        FullHeightTextView(Context context) {
            super(context);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec,
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        }
    }

    /**
     * Horizontal bar whose whole area can be dragged to any screen position.
     * Buttons still receive normal clicks when the finger does not move past the touch slop;
     * once a drag starts, the bar intercepts the gesture so buttons do not trigger.
     */
    private class DragControlBar extends LinearLayout {
        private float downRawX;
        private float downRawY;
        private int startX;
        private int startY;
        private boolean dragging;

        DragControlBar(Context context) {
            super(context);
            setOrientation(HORIZONTAL);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downRawX = ev.getRawX();
                downRawY = ev.getRawY();
                startX = controlLayoutParams.x;
                startY = controlLayoutParams.y;
                dragging = false;
                return false;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                if (!dragging
                        && (Math.abs(ev.getRawX() - downRawX) > dp(6)
                        || Math.abs(ev.getRawY() - downRawY) > dp(6))) {
                    dragging = true;
                    return true;
                }
                return dragging;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_MOVE: {
                    float dx = ev.getRawX() - downRawX;
                    float dy = ev.getRawY() - downRawY;
                    int maxX = Math.max(0, screenWidth - getWidth());
                    int maxY = Math.max(0, screenHeight - getHeight());
                    controlLayoutParams.x = (int) clamp(startX + dx, 0, maxX);
                    controlLayoutParams.y = (int) clamp(startY + dy, 0, maxY);
                    try {
                        windowManager.updateViewLayout(controlBar, controlLayoutParams);
                    } catch (Exception ignored) {
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    saveControlPosition();
                    return true;
                default:
                    return true;
            }
        }
    }
}
