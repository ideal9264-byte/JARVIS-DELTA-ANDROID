package com.jarvis.delta;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int REQUEST_SPEECH = 41;
    private static final int REQUEST_AUDIO = 42;
    private TextView status;
    private TextView transcript;
    private TextToSpeech tts;
    private boolean ttsReady = false;

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(5, 12, 20));
        getWindow().setNavigationBarColor(Color.rgb(5, 12, 20));
        tts = new TextToSpeech(this, result -> {
            if (result == TextToSpeech.SUCCESS) {
                tts.setLanguage(Locale.getDefault());
                ttsReady = true;
            }
        });
        buildInterface();
    }

    private TextView label(String text, int size, int color) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        return v;
    }

    private void buildInterface() {
        int bg = Color.rgb(5, 12, 20);
        int cyan = Color.rgb(62, 220, 245);
        int muted = Color.rgb(126, 165, 181);

        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(22), dp(26), dp(22), dp(24));
        page.setBackgroundColor(bg);
        scroll.addView(page);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setOrientation(LinearLayout.HORIZONTAL);
        TextView brand = label("J.A.R.V.I.S. C", 22, Color.WHITE);
        brand.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        TextView live = label("● SYSTEM ONLINE", 11, cyan);
        top.addView(live);
        page.addView(top);

        TextView subtitle = label("TACTICAL INTELLIGENCE  /  ANDROID", 10, muted);
        subtitle.setPadding(0, dp(7), 0, dp(22));
        page.addView(subtitle);

        TextView core = label("◉", 100, cyan);
        core.setGravity(Gravity.CENTER);
        core.setPadding(0, dp(18), 0, dp(8));
        page.addView(core);
        TextView assistant = label("READY WHEN YOU ARE", 13, cyan);
        assistant.setGravity(Gravity.CENTER);
        assistant.setTypeface(Typeface.DEFAULT_BOLD);
        page.addView(assistant);

        TextView line = label("────────────────────────────", 12, Color.rgb(27, 86, 105));
        line.setGravity(Gravity.CENTER);
        line.setPadding(0, dp(22), 0, dp(12));
        page.addView(line);

        TextView section = label("MISSION CONTROL", 12, cyan);
        section.setTypeface(Typeface.DEFAULT_BOLD);
        page.addView(section);

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(0, dp(12), 0, dp(18));
        grid.addView(infoCard("01  SYSTEM STATUS", "All local modules operational", muted));
        grid.addView(infoCard("02  TACTICAL MODE", "Awaiting mission input", muted));
        grid.addView(infoCard("03  NETWORK LINK", "Cloud AI connection not configured", muted));
        page.addView(grid);

        status = label("待命中。点击下方麦克风，说出你的指令。", 14, Color.WHITE);
        status.setPadding(dp(14), dp(14), dp(14), dp(14));
        status.setBackgroundColor(Color.rgb(12, 28, 40));
        page.addView(status);

        transcript = label("语音识别内容会显示在这里。", 12, muted);
        transcript.setPadding(dp(4), dp(12), dp(4), dp(16));
        page.addView(transcript);

        Button mic = actionButton("🎙  语音指令", cyan);
        mic.setOnClickListener(v -> startVoice());
        page.addView(mic);

        Button speak = actionButton("测试语音播报", Color.rgb(24, 48, 65));
        speak.setOnClickListener(v -> say("JARVIS 系统在线，等待你的指令。"));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(52));
        bp.topMargin = dp(10);
        page.addView(speak, bp);

        TextView foot = label("J.A.R.V.I.S. C  •  BUILD 0.1.0  •  LOCAL VOICE PROTOTYPE", 9, muted);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(24), 0, 0);
        page.addView(foot);

        setContentView(scroll);
    }

    private View infoCard(String title, String value, int muted) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackgroundColor(Color.rgb(10, 24, 35));
        TextView t = label(title, 11, Color.rgb(62, 220, 245));
        t.setTypeface(Typeface.DEFAULT_BOLD);
        TextView d = label(value, 12, muted);
        d.setPadding(0, dp(5), 0, 0);
        card.addView(t);
        card.addView(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(8);
        card.setLayoutParams(lp);
        return card;
    }

    private Button actionButton(String text, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color));
        b.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(54)));
        return b;
    }

    private void startVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_AUDIO);
            return;
        }
        try {
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN");
            intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "请说出你的指令");
            startActivityForResult(intent, REQUEST_SPEECH);
        } catch (ActivityNotFoundException e) {
            status.setText("当前设备没有可用的语音识别服务。");
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQUEST_AUDIO && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) startVoice();
        else if (requestCode == REQUEST_AUDIO) status.setText("未获得麦克风权限，语音指令无法使用。");
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_SPEECH && resultCode == RESULT_OK && data != null) {
            ArrayList<String> results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (results != null && !results.isEmpty()) {
                String words = results.get(0);
                transcript.setText("识别结果：" + words);
                status.setText("已收到指令，当前版本为本地语音原型，尚未连接云端 AI。");
                say("收到。" + words);
            }
        }
    }

    private void say(String words) {
        status.setText(words);
        if (ttsReady) tts.speak(words, TextToSpeech.QUEUE_FLUSH, null, "jarvis-utterance");
    }

    @Override protected void onDestroy() {
        if (tts != null) { tts.stop(); tts.shutdown(); }
        super.onDestroy();
    }
}
