package com.jarvis.delta;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Locale;

/** Foreground practice timer. The deadline comes only from the user. */
public final class ExtractionTimerActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView clock, status;
    private EditText seconds;
    private Button start, cancel;
    private long deadline;
    private int previous;
    private String statusText = "未开始";
    private TextToSpeech voice;
    private boolean chineseVoice;
    private boolean destroyed;
    private ToneGenerator tone;
    private final Runnable pulse = this::tick;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(0xff0a1720);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(22);
        body.setPadding(pad, pad, pad, pad);
        scroll.addView(body);
        body.addView(label("手动撤离倒计时", 26));
        body.addView(label("手动输入剩余秒数。仅在此页提醒，不读取游戏；离开此页会停止计时。", 16));
        clock = label("00:00", 54);
        clock.setGravity(Gravity.CENTER);
        body.addView(clock);
        status = label(statusText, 20);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(status);
        seconds = new EditText(this);
        seconds.setSingleLine();
        seconds.setInputType(InputType.TYPE_CLASS_NUMBER);
        seconds.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        seconds.setTextColor(Color.WHITE);
        seconds.setHintTextColor(0xffbbd1d9);
        seconds.setHint("剩余秒数（1–3600）");
        seconds.setText("30");
        body.addView(seconds);
        LinearLayout presets = new LinearLayout(this);
        for (int value : new int[]{30, 60, 120}) {
            Button preset = button(value + " 秒");
            preset.setOnClickListener(v -> seconds.setText(Integer.toString(value)));
            presets.addView(preset, new LinearLayout.LayoutParams(0, -2, 1));
        }
        body.addView(presets);
        start = button("开始倒计时");
        start.setOnClickListener(v -> begin());
        body.addView(start);
        cancel = button("取消倒计时");
        cancel.setOnClickListener(v -> clear("倒计时已取消"));
        cancel.setEnabled(false);
        body.addView(cancel);
        body.setFocusableInTouchMode(true);
        body.requestFocus();
        setContentView(scroll);
        if (state != null) {
            seconds.setText(state.getString("seconds", "30"));
        }
        Object retained = getLastNonConfigurationInstance();
        if (retained instanceof TimerState) {
            TimerState timer = (TimerState) retained;
            deadline = timer.deadline;
            previous = timer.previous;
            updateStatus(timer.status);
        }
        voice = new TextToSpeech(this, result -> main.post(() -> {
            if (destroyed || voice == null || result != TextToSpeech.SUCCESS) return;
            java.util.Set<android.speech.tts.Voice> available = voice.getVoices();
            if (available == null) return;
            chineseVoice = available.stream()
                    .filter(v -> !v.isNetworkConnectionRequired()
                            && "zh".equals(v.getLocale().getLanguage())
                            && "CN".equals(v.getLocale().getCountry())
                            && (v.getFeatures() == null || !v.getFeatures().contains(
                                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)))
                    .sorted(java.util.Comparator.comparingInt(android.speech.tts.Voice::getQuality).reversed())
                    .anyMatch(v -> voice.setVoice(v) == TextToSpeech.SUCCESS);
        }));
        try {
            tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 65);
        } catch (RuntimeException ignored) {
            // Visible alerts still work when audio is unavailable.
        }
    }

    @Override protected void onStart() {
        super.onStart();
        if (deadline > 0) {
            setRunning(true);
            tick();
        }
    }

    private void begin() {
        int duration;
        try { duration = Integer.parseInt(seconds.getText().toString()); }
        catch (NumberFormatException bad) { duration = 0; }
        if (duration < 1 || duration > 3600) {
            seconds.setError("请输入 1 到 3600 秒");
            return;
        }
        InputMethodManager keyboard = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(seconds.getWindowToken(), 0);
        seconds.clearFocus();
        hush();
        previous = duration + 1;
        deadline = SystemClock.elapsedRealtime() + duration * 1000L;
        updateStatus("倒计时运行中");
        setRunning(true);
        tick();
    }

    private void tick() {
        main.removeCallbacks(pulse);
        if (deadline <= 0) return;
        long remaining = Math.max(0, deadline - SystemClock.elapsedRealtime());
        int display = (int) ((remaining + 999) / 1000);
        clock.setText(String.format(Locale.ROOT, "%02d:%02d", display / 60, display % 60));
        if (display == 0) {
            deadline = 0;
            setRunning(false);
            signal("倒计时结束", true);
            return;
        }
        // If the screen is busy and both boundaries pass, speak only the more recent one.
        if (previous > 20 && display <= 20) signal("撤离倒计时：剩余 20 秒以内", false);
        else if (previous > 30 && display <= 30) signal("撤离倒计时：剩余 30 秒以内", false);
        previous = display;
        main.postDelayed(pulse, Math.max(35, remaining % 1000 + 12));
    }

    private void signal(String value, boolean end) {
        updateStatus(value);
        if (chineseVoice && voice != null
                && voice.speak(value, TextToSpeech.QUEUE_FLUSH, null, "extraction-timer") == TextToSpeech.SUCCESS) return;
        if (tone != null) tone.startTone(end ? ToneGenerator.TONE_PROP_ACK : ToneGenerator.TONE_PROP_BEEP, 220);
    }

    private void updateStatus(String value) {
        statusText = value;
        status.setText(value);
    }

    private void setRunning(boolean running) {
        start.setEnabled(!running);
        cancel.setEnabled(running);
        seconds.setEnabled(!running);
        if (running) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void clear(String result) {
        deadline = 0;
        previous = 0;
        main.removeCallbacks(pulse);
        hush();
        clock.setText("00:00");
        updateStatus(result);
        setRunning(false);
    }

    private void hush() {
        if (voice != null) voice.stop();
        if (tone != null) tone.stopTone();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("seconds", seconds.getText().toString());
        super.onSaveInstanceState(out);
    }

    private static final class TimerState {
        final long deadline;
        final int previous;
        final String status;
        TimerState(long deadline, int previous, String status) {
            this.deadline = deadline;
            this.previous = previous;
            this.status = status;
        }
    }

    @Override public Object onRetainNonConfigurationInstance() {
        return new TimerState(deadline, previous, statusText);
    }

    @Override protected void onStop() {
        if (isChangingConfigurations()) {
            main.removeCallbacks(pulse);
            hush();
        } else if (deadline > 0) clear("已离开计时页，倒计时已停止");
        else hush();
        super.onStop();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        main.removeCallbacksAndMessages(null);
        if (voice != null) voice.shutdown();
        if (tone != null) tone.release();
        super.onDestroy();
    }

    private TextView label(String text, int size) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(0xffe3f7fb);
        view.setTextSize(size);
        view.setPadding(0, dp(7), 0, dp(7));
        return view;
    }

    private Button button(String title) {
        Button button = new Button(this);
        button.setText(title);
        button.setAllCaps(false);
        return button;
    }

    private int dp(int pixels) {
        return Math.round(pixels * getResources().getDisplayMetrics().density);
    }
}
