package com.jarvis.delta;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.VideoView;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Local review of a recording explicitly chosen by the player. Nothing is uploaded. */
public final class ReplayReviewActivity extends Activity {
    private static final int OPEN_VIDEO = 68;
    private static final String PREFS = "replay_review";
    private static final int MAX_EVENTS = 200;
    private static final String[] EVENT_TYPES = {"听见脚步", "听见枪声", "可见队友", "可见剩余弹量",
        "可见击倒或结算", "待复核", "其他观察"};
    private static final int DARK = 0xff081421, CYAN = 0xff70e6ed, LIGHT = 0xffe9f5fc;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayList<Marker> markers = new ArrayList<>();
    private final java.util.concurrent.ExecutorService audioWorker = java.util.concurrent.Executors.newSingleThreadExecutor();
    private java.util.concurrent.Future<?> audioTask;
    private final java.util.concurrent.ExecutorService cueWorker = java.util.concurrent.Executors.newSingleThreadExecutor();
    private java.util.concurrent.Future<?> cueTask;
    private int cueTicket;
    private boolean foreground, cueFinished;
    private TextView cueStatus;
    private static final int CUE_WINDOW_MS = 30_000, CUE_STEP_MS = 1000;
    private int audioTicket;
    private Button audioButton;
    private VideoView video;
    private TextView status;
    private LinearLayout timeline;
    private Uri clip;
    private boolean ready;
    private int position;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (ready && video.isPlaying()) {
                position = video.getCurrentPosition();
                updateClock();
            }
            main.postDelayed(this, 200);
        }
    };

    private static final class Marker {
        final int position;
        final String type;
        Marker(int position, String type) { this.position = position; this.type = type; }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(DARK);
        root.setPadding(dp(14), dp(14), dp(14), dp(12));
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(dp(14) + insets.getSystemWindowInsetLeft(),
              dp(14) + insets.getSystemWindowInsetTop(), dp(14) + insets.getSystemWindowInsetRight(),
              dp(12) + insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(root);
        TextView title = label("JARVIS  /  录屏复盘", 22, CYAN);
        root.addView(title);
        root.addView(label("仅分析你主动选择的本地录屏。标注是你的观察，不是自动识别结果。", 13, LIGHT));
        addButton(root, "打开录屏", this::pickVideo);

        video = new VideoView(this);
        root.addView(video, new LinearLayout.LayoutParams(-1, dp(180)));
        MediaController media = new MediaController(this);
        media.setAnchorView(video);
        video.setMediaController(media);
        video.setOnPreparedListener(player -> {
            ready = true;
            seek(position);
            video.pause();
            startCueScan();
        });
        video.setOnCompletionListener(player -> { position = video.getDuration(); updateClock(); });
        video.setOnErrorListener((player, what, extra) -> {
            ready = false;
            status.setText("录屏暂不可播放。请重新选择已保存在手机里的 MP4。");
            return true;
        });
        status = label("请选择一段录屏", 14, CYAN);
        root.addView(status);
        cueStatus = label("", 13, LIGHT);
        cueStatus.setVisibility(android.view.View.GONE);
        root.addView(cueStatus);

        LinearLayout controls = new LinearLayout(this);
        root.addView(controls);
        addButton(controls, "播放 / 暂停", () -> {
            if (!ready) return;
            if (video.isPlaying()) { video.pause(); position = video.getCurrentPosition(); updateClock(); }
            else video.start();
        });
        addButton(controls, "← 0.25 秒", () -> step(-250));
        addButton(controls, "0.25 秒 →", () -> step(250));
        LinearLayout actions = new LinearLayout(this);
        root.addView(actions);
        addButton(actions, "添加当前时间标注", this::pickMarker);
        addButton(actions, "查看复盘摘要", this::showSummary);
        audioButton = addButton(root, "检查片段声音", this::checkAudio);
        ScrollView events = new ScrollView(this);
        timeline = new LinearLayout(this);
        timeline.setOrientation(LinearLayout.VERTICAL);
        events.addView(timeline);
        root.addView(events, new LinearLayout.LayoutParams(-1, 0, 1));
        if (state != null) position = state.getInt("position", 0);
        String saved = getSharedPreferences(PREFS, MODE_PRIVATE).getString("selected_uri", null);
        if (saved != null) open(Uri.parse(saved));
        else drawMarkers();
    }

    @Override protected void onResume() {
        super.onResume(); foreground = true; main.post(tick); startCueScan();
    }
    @Override protected void onPause() {
        main.removeCallbacks(tick);
        foreground = false;
        stopCueScan();
        stopAudioCheck();
        if (ready) { position = currentPosition(); video.pause(); }
        super.onPause();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        out.putInt("position", currentPosition());
        super.onSaveInstanceState(out);
    }
    @Override protected void onDestroy() {
        main.removeCallbacks(tick);
        stopCueScan();
        cueWorker.shutdownNow();
        audioWorker.shutdownNow();
        if (video != null) video.stopPlayback();
        super.onDestroy();
    }

    private int currentPosition() { return ready && video.isPlaying() ? video.getCurrentPosition() : position; }
    private void pickVideo() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("video/*")
          .addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(intent, OPEN_VIDEO); }
        catch (android.content.ActivityNotFoundException unavailable) { status.setText("手机上没有可用的文件选择器。"); }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != OPEN_VIDEO || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri next = data.getData();
        if (!"content".equals(next.getScheme())) return;
        try {
            getContentResolver().takePersistableUriPermission(next, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("selected_uri", next.toString()).apply();
        } catch (SecurityException temporary) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove("selected_uri").apply();
        }
        position = 0;
        open(next);
    }
    private void open(Uri input) {
        stopAudioCheck();
        stopCueScan();
        cueFinished = false;
        cueStatus.setVisibility(android.view.View.GONE);
        cueStatus.setOnClickListener(null);
        clip = input;
        ready = false;
        markers.clear();
        String raw = getSharedPreferences(PREFS, MODE_PRIVATE).getString("events:" + clip, "[]");
        try {
            JSONArray data = new JSONArray(raw);
            for (int i = 0; i < data.length() && i < MAX_EVENTS; i++) {
                JSONObject m = data.getJSONObject(i);
                markers.add(new Marker(m.getInt("ms"), m.getString("type")));
            }
        } catch (org.json.JSONException ignored) { markers.clear(); }
        status.setText("正在打开录屏…");
        video.setVideoURI(input);
        drawMarkers();
    }
    private void stopCueScan() {
        cueTicket++;
        if (cueTask != null) cueTask.cancel(true);
        cueTask = null;
    }
    // For long clips, inspect their last 15 seconds first, then the first 15.
    // Keep contiguous one-second samples for the two-reading confirmation.
    public static int replayCueSampleAt(int duration, int index) {
        if (index < 0 || index >= CUE_WINDOW_MS / CUE_STEP_MS || duration < 2 * CUE_STEP_MS) return -1;
        int offset = index * CUE_STEP_MS;
        if (duration <= CUE_WINDOW_MS) return offset < duration ? offset : -1;
        int half = CUE_WINDOW_MS / 2;
        return offset < half ? duration - half + offset : offset - half;
    }

    private void startCueScan() {
        if (!foreground || !ready || clip == null || cueTask != null || cueFinished) return;
        final int duration = video.getDuration();
        if (replayCueSampleAt(duration, 0) < 0) return;
        final Uri source = clip;
        final int request = ++cueTicket;
        cueStatus.setVisibility(android.view.View.VISIBLE);
        cueStatus.setText("正在本机抽查录屏的撤离提示…");
        cueTask = cueWorker.submit(() -> {
            String label;
            int foundAt = -1;
            int frames = 0;
            final long until = android.os.SystemClock.elapsedRealtime() + 45_000;
            android.media.MediaMetadataRetriever media = new android.media.MediaMetadataRetriever();
            try (com.google.mlkit.vision.text.TextRecognizer recognizer =
                    com.google.mlkit.vision.text.TextRecognition.getClient(
                        new com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions.Builder().build())) {
                media.setDataSource(getApplicationContext(), source);
                ExtractionCueTracker tracker = new ExtractionCueTracker();
                for (int index = 0; android.os.SystemClock.elapsedRealtime() < until; index++) {
                    if (Thread.currentThread().isInterrupted()) return;
                    int at = replayCueSampleAt(duration, index);
                    if (at < 0) break;
                    if (duration > CUE_WINDOW_MS && index == CUE_WINDOW_MS / (2 * CUE_STEP_MS)) {
                        tracker = new ExtractionCueTracker(); // Never confirm across disjoint time ranges.
                    }
                    android.graphics.Bitmap frame = android.os.Build.VERSION.SDK_INT >= 27
                            ? media.getScaledFrameAtTime(at * 1000L,
                                android.media.MediaMetadataRetriever.OPTION_CLOSEST, 960, 540)
                            : media.getFrameAtTime(at * 1000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST);
                    int reading = -1;
                    if (frame != null) {
                        try { reading = recognizeReplayHud(recognizer, frame, 8); }
                        finally { frame.recycle(); }
                        frames++;
                    }
                    if (tracker.observe("local-replay", reading >= 0, reading, at) >= 0) {
                        foundAt = at;
                        break;
                    }
                }
                if (foundAt >= 0) label = "检测到撤离倒计时 · " + clock(foundAt) + " · 点此复核";
                else if (frames < 2) label = "未能读取足够画面，未判断撤离倒计时。";
                else label = "已抽查 " + frames + " 帧，未发现可确认的撤离倒计时；不代表整段没有。";
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception unavailable) {
                label = "录屏画面暂时无法自动检查；仍可手动复盘。";
            } finally {
                try { media.release(); } catch (Exception ignored) { /* Already stopped. */ }
            }
            final String result = label;
            final int timestamp = foundAt;
            main.post(() -> {
                if (request != cueTicket || !foreground || isDestroyed() || !source.equals(clip)) return;
                cueTask = null;
                cueFinished = true;
                cueStatus.setText(result);
                if (timestamp >= 0) cueStatus.setOnClickListener(v -> {
                    if (ready) { video.pause(); seek(timestamp); }
                });
            });
        });
    }

    // One OCR submission per frame: preserve a whole-frame pass and append an enlarged
    // top-centre crop. Only the crop may use the stacked game-banner grammar.
    public static int recognizeReplayHud(com.google.mlkit.vision.text.TextRecognizer recognizer,
            android.graphics.Bitmap frame, int timeoutSeconds) throws Exception {
        final int width = 960;
        final int fullHeight = Math.max(1, Math.min(720,
                Math.round(width * frame.getHeight() / (float) frame.getWidth())));
        final int insetAt = fullHeight + 20;
        final int insetHeight = 285;
        android.graphics.Bitmap sheet = android.graphics.Bitmap.createBitmap(
                width, insetAt + insetHeight, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(sheet);
        canvas.drawColor(android.graphics.Color.BLACK);
        android.graphics.Paint smooth = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(frame, null, new android.graphics.Rect(0, 0, width, fullHeight), smooth);
        final int w = frame.getWidth(), h = frame.getHeight();
        if (w >= 10 && h >= 10) {
            canvas.drawBitmap(frame, new android.graphics.Rect(
                    (int) (.30f*w), (int) (.08f*h), (int) (.70f*w), (int) (.33f*h)),
                    new android.graphics.Rect(0, insetAt, width, insetAt + insetHeight), smooth);
        }
        com.google.android.gms.tasks.Task<com.google.mlkit.vision.text.Text> work =
                recognizer.process(com.google.mlkit.vision.common.InputImage.fromBitmap(sheet, 0));
        try {
            com.google.mlkit.vision.text.Text recognized = com.google.android.gms.tasks.Tasks.await(
                    work, timeoutSeconds, java.util.concurrent.TimeUnit.SECONDS);
            StringBuilder full = new StringBuilder();
            java.util.List<ReplayHudBanner.Line> banner = new java.util.ArrayList<>();
            for (com.google.mlkit.vision.text.Text.TextBlock block : recognized.getTextBlocks()) {
                for (com.google.mlkit.vision.text.Text.Line line : block.getLines()) {
                    android.graphics.Rect bounds = line.getBoundingBox();
                    if (bounds == null) continue;
                    if (bounds.bottom <= fullHeight) full.append(line.getText()).append('\n');
                    else if (bounds.top >= insetAt) banner.add(new ReplayHudBanner.Line(
                            line.getText(), bounds.left, bounds.top, bounds.right, bounds.bottom));
                }
            }
            int inline = extractionSeconds(full.toString());
            int stacked = ReplayHudBanner.seconds(banner, width);
            if (inline >= 0 && stacked >= 0 && inline != stacked) return -1;
            return inline >= 0 ? inline : stacked;
        } finally {
            if (work.isComplete()) sheet.recycle();
            else work.addOnCompleteListener(done -> sheet.recycle());
        }
    }

    // Require the explicit label and adjacent clock on the same OCR line. A naked match
    // clock, unrelated text elsewhere on the frame, or multiple conflicting clocks cannot trigger.
    private static final java.util.regex.Pattern EXTRACTION_CLOCK = java.util.regex.Pattern.compile(
        "^撤离倒计时[:：]?([0-9]{1,2})[:：]([0-5][0-9])$");
    public static int extractionSeconds(String text) {
        int found = -1;
        for (String raw : text.split("\\R")) {
            String line = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFKC)
                .replaceAll("[\\s\\p{Z}]+", "");
            java.util.regex.Matcher match = EXTRACTION_CLOCK.matcher(line);
            if (!match.matches()) continue;
            int seconds = Integer.parseInt(match.group(1)) * 60 + Integer.parseInt(match.group(2));
            if (seconds < 1 || seconds > 600 || (found >= 0 && found != seconds)) return -1;
            found = seconds;
        }
        return found;
    }

    private void step(int delta) {
        if (!ready) return;
        int target = currentPosition() + delta;
        video.pause();
        seek(target);
    }
    private void seek(int absoluteMs) {
        if (!ready) return;
        position = Math.min(Math.max(absoluteMs, 0), Math.max(0, video.getDuration()));
        video.seekTo(position);
        updateClock();
    }
    private void updateClock() { status.setText(clock(position) + " / " + clock(video.getDuration())); }
    private void pickMarker() {
        if (!ready) { status.setText("先打开录屏再标注。"); return; }
        if (markers.size() >= MAX_EVENTS) { status.setText("这段录屏的标注已达到上限。"); return; }
        final int at = currentPosition();
        video.pause();
        seek(at);
        new android.app.AlertDialog.Builder(this).setTitle("记录 " + clock(at))
            .setItems(EVENT_TYPES, (dialog, index) -> {
                String type = EVENT_TYPES[index];
                for (Marker previous : markers) {
                    if (previous.position == at && previous.type.equals(type)) {
                        android.widget.Toast.makeText(this, "同一时间已有这类标注", android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                }
                markers.add(new Marker(at, type));
                saveMarkers();
                drawMarkers();
            }).setNegativeButton("取消", null).show();
    }

    private void stopAudioCheck() {
        audioTicket++;
        if (audioTask != null) audioTask.cancel(true);
        audioTask = null;
        if (audioButton != null) {
            audioButton.setText("检查片段声音");
            audioButton.setEnabled(true);
        }
    }

    private void checkAudio() {
        if (!ready || clip == null) {
            android.widget.Toast.makeText(this, "先选择录屏", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        final int positionMs = currentPosition();
        video.pause();
        seek(positionMs);
        final Uri input = clip;
        final int request = ++audioTicket;
        audioButton.setText("正在检查…");
        audioButton.setEnabled(false);
        audioTask = audioWorker.submit(() -> {
            String detail;
            try {
                ReplayAudioProbe.Result audio = ReplayAudioProbe.read(getApplicationContext(), input, positionMs * 1000L);
                if (audio == null) detail = "这段录屏没有音轨。";
                else if (audio.frames == 0) detail = "这里没有可读取的声音，向前跳转再试。";
                else {
                    String channels = audio.channels == 1 ? "单声道"
                            : (audio.channels == 2 ? "双声道" : audio.channels + " 声道");
                    String levels = audio.channels == 1 ? String.format(Locale.ROOT, "声音幅度：%.1f%%", audio.leftRms * 100)
                            : String.format(Locale.ROOT, "声道 1：%.1f%%  ·  声道 2：%.1f%%",
                                audio.leftRms * 100, audio.rightRms * 100);
                    detail = String.format(Locale.ROOT, "从 %s 开始 · 已读 %.2f 秒 · %s / %d Hz\n%s\n\n"
                            + "只检查本机录屏的声音信号，不判断脚步、枪声或方位。",
                            clock(positionMs), (double) audio.frames / audio.rate, channels, audio.rate, levels);
                }
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
                return;
            } catch (java.io.IOException | RuntimeException error) {
                android.util.Log.w("JarvisReplayAudio", "Bounded replay decode failed: " + error.getClass().getSimpleName());
                detail = "这段录屏的音轨暂时读不了。请试用另一段本地录屏。";
            }
            final String result = detail;
            main.post(() -> {
                if (request != audioTicket || isFinishing() || isDestroyed()) return;
                stopAudioCheck();
                new android.app.AlertDialog.Builder(this).setTitle("录屏音轨")
                    .setMessage(result).setPositiveButton("返回", null).show();
            });
        });
    }

    private void showSummary() {
        if (!ready) {
            android.widget.Toast.makeText(this, "先选择录屏", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        if (video.isPlaying()) {
            int at = video.getCurrentPosition();
            video.pause();
            seek(at);
        }
        int audible = 0, visible = 0, review = 0;
        java.util.Set<String> unique = new java.util.HashSet<>();
        for (Marker marker : markers) {
            String fingerprint = marker.position + ":" + marker.type;
            if (!unique.add(fingerprint)) continue;
            switch (marker.type) {
                case "听见脚步": case "听见枪声": audible++; break;
                case "可见队友": case "可见剩余弹量": case "可见击倒或结算": visible++; break;
                default: review++; break;
            }
        }
        String summary = String.format(Locale.ROOT,
                "声音标注：%d 条\n画面标注：%d 条\n待复核或其他：%d 条\n\n"
                + "仅统计你的标注，不是自动识别结果，也不代表对局人数、开枪次数或击倒人数。",
                audible, visible, review);
        new android.app.AlertDialog.Builder(this).setTitle("本段录屏摘要")
            .setMessage(summary).setPositiveButton("返回时间轴", null).show();
    }
    private void saveMarkers() {
        JSONArray data = new JSONArray();
        for (Marker m : markers) {
            JSONObject item = new JSONObject();
            try { item.put("ms", m.position); item.put("type", m.type); data.put(item); }
            catch (org.json.JSONException impossible) { throw new IllegalStateException(impossible); }
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("events:" + clip, data.toString()).apply();
    }
    private void drawMarkers() {
        markers.sort(Comparator.comparingInt(m -> m.position));
        timeline.removeAllViews();
        if (markers.isEmpty()) timeline.addView(label("还没有标注。点击标注可跳回对应画面。", 13, LIGHT));
        for (Marker m : markers) {
            Button row = new Button(this);
            row.setText(clock(m.position) + "  " + m.type);
            row.setOnClickListener(v -> { if (ready) { video.pause(); seek(m.position); } });
            row.setOnLongClickListener(v -> {
                new android.app.AlertDialog.Builder(this).setMessage("删除这条标注？")
                  .setPositiveButton("删除", (d, w) -> { markers.remove(m); saveMarkers(); drawMarkers(); })
                  .setNegativeButton("取消", null).show(); return true;
            });
            timeline.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
    }
    private TextView label(String s, int size, int color) {
        TextView view = new TextView(this); view.setText(s); view.setTextSize(size); view.setTextColor(color); return view;
    }
    private Button addButton(LinearLayout box, String text, Runnable action) {
        Button b = new Button(this); b.setText(text); b.setAllCaps(false); b.setOnClickListener(v -> action.run());
        boolean horizontal = box.getOrientation() == LinearLayout.HORIZONTAL;
        box.addView(b, new LinearLayout.LayoutParams(horizontal ? 0 : ViewGroup.LayoutParams.MATCH_PARENT,
               ViewGroup.LayoutParams.WRAP_CONTENT, horizontal ? 1 : 0));
        return b;
    }
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private static String clock(int ms) {
        int n = Math.max(0, ms);
        return String.format(Locale.ROOT, "%02d:%02d.%02d", n / 60000, (n / 1000) % 60, (n % 1000) / 10);
    }
}
