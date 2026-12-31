package com.teleprompter.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.Button;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private static final int REQ_NOTIFICATION = 100;

    private EditText scriptInput;
    private SeekBar fontSeek;
    private SeekBar speedSeek;
    private TextView fontLabel;
    private TextView speedLabel;
    private TextView permissionStatus;
    private Button permissionButton;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences(TeleprompterService.PREFS, MODE_PRIVATE);
        requestNotificationPermissionIfNeeded();

        scriptInput = findViewById(R.id.scriptInput);
        fontSeek = findViewById(R.id.fontSeek);
        speedSeek = findViewById(R.id.speedSeek);
        fontLabel = findViewById(R.id.fontLabel);
        speedLabel = findViewById(R.id.speedLabel);
        permissionStatus = findViewById(R.id.permissionStatus);
        permissionButton = findViewById(R.id.permissionButton);
        Button startButton = findViewById(R.id.startButton);
        Button stopButton = findViewById(R.id.stopButton);

        int font = prefs.getInt(TeleprompterService.KEY_FONT, TeleprompterService.DEFAULT_FONT);
        int speed = prefs.getInt(TeleprompterService.KEY_SPEED, TeleprompterService.DEFAULT_SPEED);
        fontSeek.setProgress(font - TeleprompterService.MIN_FONT);
        speedSeek.setProgress(speed - TeleprompterService.MIN_SPEED);
        updateLabels();

        scriptInput.setText(prefs.getString(TeleprompterService.KEY_TEXT, ""));
        scriptInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                prefs.edit().putString(TeleprompterService.KEY_TEXT, s.toString()).apply();
            }
        });

        fontSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                prefs.edit().putInt(TeleprompterService.KEY_FONT, currentFont()).apply();
                updateLabels();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
        });

        speedSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                prefs.edit().putInt(TeleprompterService.KEY_SPEED, currentSpeed()).apply();
                updateLabels();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
        });

        permissionButton.setOnClickListener(v -> openOverlaySettings());

        startButton.setOnClickListener(v -> startPrompter());
        stopButton.setOnClickListener(v -> stopPrompter());
    }

    @Override
    protected void onResume() {
        super.onResume();
        updatePermissionUi();
    }

    private int currentFont() {
        return TeleprompterService.MIN_FONT + fontSeek.getProgress();
    }

    private int currentSpeed() {
        return TeleprompterService.MIN_SPEED + speedSeek.getProgress();
    }

    private void updateLabels() {
        fontLabel.setText("字体大小：" + currentFont());
        speedLabel.setText("滚动速度：" + currentSpeed());
    }

    private void updatePermissionUi() {
        boolean granted = Settings.canDrawOverlays(this);
        permissionStatus.setText(granted
                ? "悬浮窗权限：已开启，可以开始提词"
                : "悬浮窗权限：未开启，请先点击上方按钮授权");
        permissionButton.setText(granted ? "悬浮窗权限已开启（可重新设置）" : "开启悬浮窗权限");
    }

    private void openOverlaySettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
        }
    }

    private void startPrompter() {
        String text = scriptInput.getText().toString();
        if (text.trim().isEmpty()) {
            Toast.makeText(this, "请先输入要提的词", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "请先开启悬浮窗权限", Toast.LENGTH_SHORT).show();
            openOverlaySettings();
            return;
        }
        prefs.edit()
                .putString(TeleprompterService.KEY_TEXT, text)
                .putInt(TeleprompterService.KEY_FONT, currentFont())
                .putInt(TeleprompterService.KEY_SPEED, currentSpeed())
                .apply();

        Intent intent = new Intent(this, TeleprompterService.class)
                .setAction(TeleprompterService.ACTION_START);
        startForegroundService(intent);
        Toast.makeText(this, "提词已开始，切到系统相机拍摄吧", Toast.LENGTH_SHORT).show();
        moveTaskToBack(true);
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
                && !prefs.getBoolean("asked_notifications", false)) {
            prefs.edit().putBoolean("asked_notifications", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATION);
        }
    }

    private void stopPrompter() {
        Intent intent = new Intent(this, TeleprompterService.class)
                .setAction(TeleprompterService.ACTION_STOP);
        try {
            startService(intent);
        } catch (Exception e) {
            stopService(intent);
        }
        Toast.makeText(this, "已停止提词", Toast.LENGTH_SHORT).show();
    }
}
