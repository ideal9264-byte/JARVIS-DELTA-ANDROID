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
import android.speech.SpeechRecognizer;
import android.speech.RecognitionService;
import android.speech.RecognitionListener;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;

public class MainActivity extends Activity {
    private static final int REQUEST_SPEECH = 41;
    private static final int REQUEST_AUDIO = 42;
    private TextView status;
    private TextView transcript;
    private LinearLayout messages;
    private ScrollView chatScroll;
    private EditText messageInput;
    private TextToSpeech tts;
    private SpeechRecognizer speechRecognizer;
    private boolean ttsReady = false;
    private boolean speechEnabled = true;
    private boolean restoringHistory = false;
    private String lastAssistantReply = "";
    private Button speechToggle;
    private static final String PREFS_NAME = "jarvis_local_data";
    private static final String HISTORY_KEY = "chat_history_v1";
    private static final int MAX_HISTORY = 80;

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(5, 12, 20));
        getWindow().setNavigationBarColor(Color.rgb(5, 12, 20));
        speechEnabled = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .getBoolean("speech_enabled", true);
        tts = new TextToSpeech(this, result -> {
            if (result == TextToSpeech.SUCCESS) {
                int languageResult = tts.setLanguage(Locale.SIMPLIFIED_CHINESE);
                ttsReady = languageResult != TextToSpeech.LANG_MISSING_DATA
                        && languageResult != TextToSpeech.LANG_NOT_SUPPORTED;
                if (status != null && !ttsReady) {
                    status.setText("语音引擎暂不支持普通话播报；文字回复仍可正常使用。请检查手机文字转语音设置。");
                }
            } else if (status != null) {
                status.setText("语音引擎启动失败；文字回复仍可正常使用。");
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

        ScrollView pageScroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(24), dp(20), dp(24));
        page.setBackgroundColor(bg);
        pageScroll.addView(page);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setOrientation(LinearLayout.HORIZONTAL);
        TextView brand = label("J.A.R.V.I.S. C", 22, Color.WHITE);
        brand.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(label("● LOCAL CORE ONLINE", 10, cyan));
        page.addView(top);

        TextView subtitle = label("PERSONAL AI ASSISTANT  /  BUILD 4.7.0", 10, muted);
        subtitle.setPadding(0, dp(7), 0, dp(18));
        page.addView(subtitle);

        TextView core = label("◉", 82, cyan);
        core.setGravity(Gravity.CENTER);
        core.setPadding(0, dp(8), 0, dp(4));
        page.addView(core);
        TextView assistant = label("READY WHEN YOU ARE", 13, cyan);
        assistant.setGravity(Gravity.CENTER);
        assistant.setTypeface(Typeface.DEFAULT_BOLD);
        page.addView(assistant);

        TextView section = label("MISSION CONTROL", 12, cyan);
        section.setTypeface(Typeface.DEFAULT_BOLD);
        section.setPadding(0, dp(22), 0, dp(10));
        page.addView(section);

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.addView(infoCard("01  SYSTEM", "本地语音与对话模块已启动", muted));
        grid.addView(infoCard("02  AI LINK", "云端 AI 尚未配置；当前使用本地指令助手", muted));
        grid.addView(infoCard("03  GAME SUPPORT", "公平辅助模式：仅处理用户主动提供的信息", muted));
        page.addView(grid);

        Button replay = actionButton("打开本地录屏复盘", Color.rgb(17, 60, 74));
        replay.setOnClickListener(v -> startActivity(new Intent(this, ReplayReviewActivity.class)));
        page.addView(replay, new LinearLayout.LayoutParams(-1, dp(54)));
        Button timer = actionButton("手动撤离倒计时", Color.rgb(17, 60, 74));
        timer.setOnClickListener(v -> startActivity(new Intent(this, ExtractionTimerActivity.class)));
        page.addView(timer, new LinearLayout.LayoutParams(-1, dp(54)));
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            Button voiceLab = actionButton("离线语音内测", Color.rgb(17, 60, 74));
            voiceLab.setOnClickListener(v -> startActivity(new Intent().setClassName(
                getPackageName(), "com.jarvis.delta.VoiceCheckActivity")));
            page.addView(voiceLab, new LinearLayout.LayoutParams(-1, dp(54)));
        }

        status = label("系统待命。你可以输入文字，或点击语音指令。", 13, Color.WHITE);
        status.setPadding(dp(13), dp(12), dp(13), dp(12));
        status.setBackgroundColor(Color.rgb(12, 28, 40));
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(-1, -2);
        statusLp.topMargin = dp(8);
        page.addView(status, statusLp);

        TextView chatTitle = label("ASSISTANT CONVERSATION", 11, cyan);
        chatTitle.setTypeface(Typeface.DEFAULT_BOLD);
        chatTitle.setPadding(0, dp(20), 0, dp(8));
        page.addView(chatTitle);

        chatScroll = new ScrollView(this);
        chatScroll.setFillViewport(false);
        chatScroll.setBackgroundColor(Color.rgb(8, 19, 29));
        messages = new LinearLayout(this);
        messages.setOrientation(LinearLayout.VERTICAL);
        messages.setPadding(dp(12), dp(10), dp(12), dp(10));
        chatScroll.addView(messages);
        LinearLayout.LayoutParams chatLp = new LinearLayout.LayoutParams(-1, dp(220));
        page.addView(chatScroll, chatLp);
        restoreHistory();
        if (messages.getChildCount() == 0) {
            addMessage("JARVIS", "你好，我已就绪。3.0 已支持本地聊天记录保存。记录仅保存在本机，你可以随时清空。", false);
        }

        transcript = label("语音识别结果会显示在对话中。", 11, muted);
        transcript.setPadding(0, dp(8), 0, dp(6));
        page.addView(transcript);

        messageInput = new EditText(this);
        messageInput.setSingleLine(false);
        messageInput.setMinLines(1);
        messageInput.setMaxLines(3);
        messageInput.setTextSize(14);
        messageInput.setTextColor(Color.WHITE);
        messageInput.setHintTextColor(muted);
        messageInput.setHint("输入消息，例如：你能做什么？");
        messageInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        messageInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        messageInput.setBackgroundColor(Color.rgb(15, 34, 47));
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(-1, -2);
        inputLp.topMargin = dp(10);
        page.addView(messageInput, inputLp);

        Button send = actionButton("发送消息", cyan);
        send.setOnClickListener(v -> sendTypedMessage());
        LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(-1, dp(50));
        sendLp.topMargin = dp(8);
        page.addView(send, sendLp);

        Button mic = actionButton("🎙  使用键盘语音输入", Color.rgb(24, 48, 65));
        mic.setOnClickListener(v -> startVoice());
        LinearLayout.LayoutParams micLp = new LinearLayout.LayoutParams(-1, dp(50));
        micLp.topMargin = dp(8);
        page.addView(mic, micLp);

        Button diagnose = actionButton("检查语音识别服务", Color.rgb(18, 39, 52));
        diagnose.setOnClickListener(v -> diagnoseSpeechServices());
        LinearLayout.LayoutParams diagnoseLp = new LinearLayout.LayoutParams(-1, dp(50));
        diagnoseLp.topMargin = dp(8);
        page.addView(diagnose, diagnoseLp);

        speechToggle = actionButton("语音播报：" + (speechEnabled ? "开启" : "关闭"), Color.rgb(18, 39, 52));
        speechToggle.setOnClickListener(v -> toggleSpeech());
        LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(-1, dp(50));
        toggleLp.topMargin = dp(8);
        page.addView(speechToggle, toggleLp);

        Button speak = actionButton("测试语音播报", Color.rgb(18, 39, 52));
        speak.setOnClickListener(v -> say("JARVIS 系统在线，语音播报测试正常。"));
        LinearLayout.LayoutParams speakLp = new LinearLayout.LayoutParams(-1, dp(50));
        speakLp.topMargin = dp(8);
        page.addView(speak, speakLp);

        Button repeat = actionButton("重复上一条回复", Color.rgb(18, 39, 52));
        repeat.setOnClickListener(v -> {
            if (lastAssistantReply.isEmpty()) {
                status.setText("还没有可重复的回复。");
            } else {
                say(lastAssistantReply);
            }
        });
        LinearLayout.LayoutParams repeatLp = new LinearLayout.LayoutParams(-1, dp(50));
        repeatLp.topMargin = dp(8);
        page.addView(repeat, repeatLp);

        Button clearHistory = actionButton("清空本机聊天记录", Color.rgb(55, 38, 42));
        clearHistory.setOnClickListener(v -> clearLocalHistory());
        LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(-1, dp(50));
        clearLp.topMargin = dp(8);
        page.addView(clearHistory, clearLp);

        TextView foot = label("J.A.R.V.I.S. C  •  4.7.0  •  LOCAL REPLAY REVIEW", 9, muted);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(20), 0, 0);
        page.addView(foot);
        setContentView(pageScroll);
    }

    private View infoCard(String title, String value, int muted) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(13), dp(10), dp(13), dp(10));
        card.setBackgroundColor(Color.rgb(10, 24, 35));
        TextView t = label(title, 10, Color.rgb(62, 220, 245));
        t.setTypeface(Typeface.DEFAULT_BOLD);
        TextView d = label(value, 12, muted);
        d.setPadding(0, dp(4), 0, 0);
        card.addView(t);
        card.addView(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(7);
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
        b.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(52)));
        return b;
    }

    private void addMessage(String speaker, String text, boolean user) {
        TextView bubble = label(speaker + "  ·  " + text, 13,
                user ? Color.WHITE : Color.rgb(190, 225, 235));
        bubble.setPadding(dp(10), dp(9), dp(10), dp(9));
        bubble.setBackgroundColor(user ? Color.rgb(18, 54, 70) : Color.rgb(13, 34, 46));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(7);
        messages.addView(bubble, lp);
        if (!restoringHistory) persistHistory();
        if (chatScroll != null) chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    // Conversation history stays on this device in app-private SharedPreferences.
    private void persistHistory() {
        if (messages == null) return;
        JSONArray history = new JSONArray();
        int start = Math.max(0, messages.getChildCount() - MAX_HISTORY);
        for (int i = start; i < messages.getChildCount(); i++) {
            View child = messages.getChildAt(i);
            if (child instanceof TextView) history.put(((TextView) child).getText().toString());
        }
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                .putString(HISTORY_KEY, history.toString()).apply();
    }

    private void restoreHistory() {
        String raw = getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getString(HISTORY_KEY, "[]");
        try {
            JSONArray history = new JSONArray(raw);
            restoringHistory = true;
            int start = Math.max(0, history.length() - MAX_HISTORY);
            for (int i = start; i < history.length(); i++) {
                String item = history.optString(i, "");
                int split = item.indexOf("  ·  ");
                if (split > 0) {
                    String speaker = item.substring(0, split);
                    String body = item.substring(split + 5);
                    addMessage(speaker, body, "你".equals(speaker));
                }
            }
        } catch (JSONException ignored) {
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().remove(HISTORY_KEY).apply();
        } finally {
            restoringHistory = false;
        }
    }

    private void clearLocalHistory() {
        if (messages != null) messages.removeAllViews();
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().remove(HISTORY_KEY).apply();
        addMessage("JARVIS", "本机聊天记录已清空。新的对话不会包含之前的记录。", false);
        if (status != null) status.setText("本机聊天记录已清空。");
    }

    private void sendTypedMessage() {
        String text = messageInput.getText().toString().trim();
        if (text.isEmpty()) return;
        messageInput.setText("");
        ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(messageInput.getWindowToken(), 0);
        handleUserMessage(text);
    }

    private void handleUserMessage(String words) {
        transcript.setText("最近输入：" + words);
        addMessage("你", words, true);
        String answer = localReply(words);
        addMessage("JARVIS", answer, false);
        lastAssistantReply = answer;
        status.setText("已处理请求 · 本地助手模式");
        say(answer);
    }

    private void toggleSpeech() {
        speechEnabled = !speechEnabled;
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                .putBoolean("speech_enabled", speechEnabled).apply();
        if (!speechEnabled && tts != null) tts.stop();
        if (speechToggle != null) {
            speechToggle.setText("语音播报：" + (speechEnabled ? "开启" : "关闭"));
        }
        status.setText(speechEnabled ? "语音播报已开启。" : "语音播报已关闭；文字回复不受影响。");
    }

    private String localReply(String input) {
        String q = input.toLowerCase(Locale.ROOT);
        if (q.contains("你是谁") || q.contains("介绍") || q.contains("你能做什么") || q.contains("功能")) {
            return "我是 JARVIS C 手机版助手。目前支持本地录屏复盘、手动标注、中文文字对话和语音播报。云端大模型、实时价格数据和游戏声音分析仍在开发中。";
        }
        if (q.contains("再说一遍") || q.contains("重复上一条") || q.contains("重播")) {
            return lastAssistantReply.isEmpty() ? "目前还没有上一条回复可以重复。" : lastAssistantReply;
        }
        if (q.contains("状态") || q.contains("版本") || q.contains("进度")) {
            return "当前版本 4.7.0。已支持豆包键盘语音转文字、本地文字对话、普通话语音播报开关、重复上一条回复和本机聊天记录。当前仍是本地规则助手，尚未接入云端大模型。";
        }
        if (q.contains("价格") || q.contains("物价") || q.contains("值多少")) {
            return "物品价格查询模块尚未连接实时数据源。我不会编造价格；你可以告诉我物品名称和你看到的价格，我可以帮你整理或计算。";
        }
        if (q.contains("脚步") || q.contains("枪声") || q.contains("声音") || q.contains("方向")) {
            return "声音辅助分析还未接入。后续版本会先评估设备麦克风与系统音频的可用性，只提供合规的声音提示，不读取游戏内存、不注入游戏，也不绕过反作弊。";
        }
        if (q.contains("帮助") || q.contains("怎么用") || q.contains("使用说明")) {
            return "使用方法：点“打开豆包语音输入”后，再点豆包键盘上的麦克风说中文；识别文字进入输入框后点“发送消息”。也可以直接输入文字。点“测试语音播报”检查声音。";
        }
        if (q.contains("隐私") || q.contains("记录") || q.contains("上传") || q.contains("安全吗")) {
            return "隐私说明：聊天记录保存在本应用的私有本机存储中，最多保留最近 80 条；本版本没有联网聊天功能，不会把对话自动发送到云端。你可以使用“清空本机聊天记录”删除记录。";
        }
        if (q.contains("能不能联网") || q.contains("云端") || q.contains("大模型")) {
            return "当前版本 仍采用本地规则助手，尚未连接云端大模型。复杂问题的理解能力有限，我会明确说明能力边界，不会假装联网或编造实时信息。";
        }
        if (q.contains("游戏") || q.contains("三角洲") || q.contains("反作弊")) {
            return "游戏辅助坚持公平与安全：只处理你主动提供、且系统允许访问的信息；不读取游戏内存、不注入游戏、不自动操作，也不绕过反作弊。实时游戏音频分析目前尚未接入。";
        }
        if (q.contains("谢谢") || q.contains("感谢")) {
            return "不客气。JARVIS 本地助手随时待命。";
        }
        if (q.contains("你好") || q.equals("嗨") || q.contains("在吗")) {
            return "你好，我在。你可以输入文字或使用语音指令；也可以问我当前版本、隐私设置和已支持的功能。";
        }
        return "我收到你的问题了。目前我是 JARVIS C 4.7.0 本地助手，可以处理部分常见指令；这条问题超出了现有本地规则的理解范围。我不会编造答案。你可以换一种说法，或询问“帮助”“版本状态”“隐私说明”。";
    }

    // Use the user's selected keyboard IME for dictation (e.g. Doubao Input Method).
    // Android does not expose a generic API for an app to start a third-party IME's private voice engine.
    private void startVoice() {
        if (messageInput == null) return;
        messageInput.requestFocus();
        messageInput.setSelection(messageInput.getText().length());
        status.setText("已打开输入法。请点击豆包键盘上的麦克风，说完后识别文字会进入输入框，再点发送消息。");
        transcript.setText("使用当前键盘的语音输入；JARVIS 不再直接启动系统 SpeechRecognizer。");
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(messageInput, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void diagnoseSpeechServices() {
        try {
            Intent serviceIntent = new Intent(RecognitionService.SERVICE_INTERFACE);
            java.util.List<android.content.pm.ResolveInfo> services =
                    getPackageManager().queryIntentServices(serviceIntent, PackageManager.MATCH_ALL);
            if (services == null || services.isEmpty()) {
                status.setText("未发现可供第三方应用调用的 RecognitionService。");
                transcript.setText("蓝心小微可独立工作，但系统未向 JARVIS 暴露语音识别服务。");
                return;
            }
            StringBuilder details = new StringBuilder("检测到语音识别服务：");
            for (android.content.pm.ResolveInfo item : services) {
                if (item.serviceInfo != null) {
                    details.append("\\n• ").append(item.serviceInfo.packageName)
                            .append(" / ").append(item.serviceInfo.name);
                }
            }
            status.setText("语音服务检查完成，共 " + services.size() + " 项。");
            transcript.setText(details.toString());
        } catch (Exception e) {
            status.setText("无法读取系统语音服务列表。");
            transcript.setText("诊断失败：" + e.getClass().getSimpleName());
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
                handleUserMessage(results.get(0));
            } else {
                status.setText("没有识别到语音内容，请再试一次，或使用文字输入。");
            }
        } else if (requestCode == REQUEST_SPEECH && resultCode == RESULT_CANCELED) {
            status.setText("语音输入已结束。若未识别成功，请检查系统语音服务或改用文字输入。");
        }
    }

    private void say(String words) {
        if (status != null) status.setText(words);
        if (speechEnabled && ttsReady && tts != null) {
            tts.speak(words, TextToSpeech.QUEUE_FLUSH, null, "jarvis-utterance");
        }
    }

    @Override protected void onDestroy() {
        if (speechRecognizer != null) { speechRecognizer.cancel(); speechRecognizer.destroy(); speechRecognizer = null; }
        if (tts != null) { tts.stop(); tts.shutdown(); }
        super.onDestroy();
    }
}
