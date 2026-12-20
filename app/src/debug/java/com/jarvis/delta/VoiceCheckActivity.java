package com.jarvis.delta;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

/** Debug-only foreground microphone prototype. Audio is neither saved nor sent. */
public final class VoiceCheckActivity extends Activity {
    private static final int AUDIO_PERMISSION = 74, RATE = 16000;
    private static final int MAX_CAPTURE_SECONDS = 12;
    private static final String MODEL = "vosk-model-small-cn-0.22";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Button start, finish, cancel;
    private TextView status, result;
    private boolean active = false;
    private Session session;

    private static final class Session {
        volatile boolean finish, cancelled;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0xff081421);
        int edge = (int) (16 * getResources().getDisplayMetrics().density);
        page.setPadding(edge, edge, edge, edge);
        page.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(edge + insets.getSystemWindowInsetLeft(), edge + insets.getSystemWindowInsetTop(),
                edge + insets.getSystemWindowInsetRight(), edge + insets.getSystemWindowInsetBottom());
            return insets;
        });
        status = new TextView(this);
        status.setTextColor(0xff70e6ed);
        status.setText("离线中文语音内测");
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        page.addView(status);
        result = new TextView(this);
        result.setTextColor(0xffe9f5fc);
        result.setText("只在本页录音；不依赖键盘，不保存或上传音频。这里只做转写，不是 AI 对话。");
        page.addView(result);
        start = button(page, "开始说话", this::begin);
        finish = button(page, "完成并转写", () -> {
            if (session != null) session.finish = true;
            finish.setEnabled(false);
            status.setText("正在结束录音");
        });
        cancel = button(page, "取消录音", () -> cancel("录音已取消"));
        setBusy(false);
        setContentView(page);
    }

    private Button button(LinearLayout page, String name, Runnable action) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(name);
        b.setOnClickListener(view -> action.run());
        page.addView(b);
        return b;
    }

    private void begin() {
        if (!active || session != null) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, AUDIO_PERMISSION);
            return;
        }
        Session current = new Session();
        session = current;
        result.setText("");
        status.setText("正在准备本机识别");
        setBusy(true);
        finish.setEnabled(false);
        worker.execute(() -> runSession(current));
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] decisions) {
        super.onRequestPermissionsResult(request, permissions, decisions);
        if (request != AUDIO_PERMISSION) return;
        // Require a fresh deliberate tap after Android's permission UI.
        status.setText(decisions.length > 0 && decisions[0] == PackageManager.PERMISSION_GRANTED
                ? "麦克风已授权，请点开始说话" : "未授权麦克风，未录音");
    }

    @Override protected void onResume() { super.onResume(); active = true; }

    @Override protected void onPause() {
        active = false;
        cancel("离开页面，已停止录音");
        super.onPause();
    }

    @Override protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    private void cancel(String text) {
        if (session == null) return;
        session.cancelled = true;
        session = null;
        result.setText("");
        status.setText(text);
        setBusy(false);
    }

    private void setBusy(boolean busy) {
        start.setEnabled(!busy);
        finish.setEnabled(busy);
        cancel.setEnabled(busy);
    }

    private boolean stopped(Session current) {
        return current.cancelled || Thread.currentThread().isInterrupted();
    }

    private void runSession(Session current) {
        AudioRecord mic = null;
        short[] pcm = new short[2048];
        short[] capture = new short[RATE * MAX_CAPTURE_SECONDS];
        String finalText = "", failed = null;
        long captureMs = 0, largestReadGapMs = 0;
        int sampleCount = 0;
        int[] signalBySecond = new int[13];
        long[] levelsBySecond = new long[13];
        try {
            File path = preparedModel(current);
            if (stopped(current)) return;
            try (Model model = new Model(path.getPath()); Recognizer rec = new Recognizer(model, RATE)) {
                if (stopped(current)) return;
                int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                if (min <= 0) throw new IOException("No supported recording buffer");
                mic = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(RATE * Short.BYTES, min * 2));
                if (stopped(current)) return;
                if (mic.getState() != AudioRecord.STATE_INITIALIZED) throw new IOException("Microphone unavailable");
                mic.startRecording();
                if (mic.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new IOException("Not recording");
                runOnUiThread(() -> {
                    if (active && session == current) {
                        status.setText("正在听，请说话");
                        finish.setEnabled(true);
                    }
                });
                long captureStart = SystemClock.elapsedRealtime();
                long lastRead = captureStart;
                long limit = captureStart + MAX_CAPTURE_SECONDS * 1000L;
                // Drain AudioRecord without running the decoder on this hot path. A
                // slow acceptWaveForm can otherwise overrun the short input ring.
                while (!stopped(current) && !current.finish && sampleCount < capture.length
                        && SystemClock.elapsedRealtime() < limit) {
                    int requested = Math.min(pcm.length, capture.length - sampleCount);
                    int read = mic.read(pcm, 0, requested, AudioRecord.READ_NON_BLOCKING);
                    if (read < 0) throw new IOException("Microphone read failed");
                    if (read == 0) { SystemClock.sleep(18); continue; }
                    long now = SystemClock.elapsedRealtime();
                    largestReadGapMs = Math.max(largestReadGapMs, now - lastRead);
                    lastRead = now;
                    int second = (int) Math.min(12, (now - captureStart) / 1000);
                    System.arraycopy(pcm, 0, capture, sampleCount, read);
                    sampleCount += read;
                    for (int i = 0; i < read; i++) {
                        int amplitude = Math.abs((int) pcm[i]);
                        if (amplitude >= 128) signalBySecond[second]++;
                        levelsBySecond[second] += amplitude;
                    }
                }
                captureMs = SystemClock.elapsedRealtime() - captureStart;
                mic.stop();
                mic.release();
                mic = null;
                if (stopped(current)) return;
                runOnUiThread(() -> {
                    if (active && session == current) {
                        finish.setEnabled(false);
                        status.setText("正在本机转写");
                    }
                });
                StringBuilder transcript = new StringBuilder();
                for (int offset = 0; offset < sampleCount; offset += pcm.length) {
                    if (stopped(current)) return;
                    int count = Math.min(pcm.length, sampleCount - offset);
                    System.arraycopy(capture, offset, pcm, 0, count);
                    if (rec.acceptWaveForm(pcm, count)) transcript.append(text(rec.getResult()));
                }
                if (stopped(current)) return;
                finalText = transcript.append(text(rec.getFinalResult())).toString();
            }
        } catch (Exception | LinkageError error) {
            android.util.Log.w("JarvisLocalVoice", "Capture or decoding failed: " + error.getClass().getSimpleName());
            failed = "当前不能使用本机麦克风或识别引擎。";
        } finally {
            if (mic != null) mic.release();
            Arrays.fill(pcm, (short) 0);
            Arrays.fill(capture, (short) 0);
            // The handshake file is written only by instrumentation for the public fixture.
            // Report aggregate capture metrics, never PCM or recognized words.
            if (new File(getNoBackupFilesDir(), "replay-qa-voice-ready").isFile()) {
                android.util.Log.w("JarvisLocalVoice", "QA microphone durationMs=" + captureMs
                        + " samples=" + sampleCount + " largestReadGapMs=" + largestReadGapMs
                        + " signalSamplesPerSecond=" + Arrays.toString(signalBySecond)
                        + " amplitudeSumsPerSecond=" + Arrays.toString(levelsBySecond));
            }
        }
        final String words = finalText, problem = failed;
        runOnUiThread(() -> {
            if (!active || session != current || current.cancelled) return;
            session = null;
            setBusy(false);
            status.setText(problem != null ? problem : words.isEmpty() ? "没有听到可识别的语音" : "已完成本地转写");
            result.setText(problem == null ? words : "");
        });
    }

    private String text(String json) throws Exception {
        return new JSONObject(json).optString("text").replaceAll("\\s+", "");
    }

    private File preparedModel(Session owner) throws IOException {
        File dest = new File(getNoBackupFilesDir(), "mandarin-debug-vosk-cn-022");
        if (!dest.mkdirs() && !dest.isDirectory()) throw new IOException("Model directory unavailable");
        File ready = new File(dest, "verified-asset-ready-v1"), root = new File(dest, MODEL);
        if (ready.isFile() && new File(root, "am/final.mdl").isFile()) return root;
        String prefix = dest.getCanonicalPath() + File.separator;
        byte[] block = new byte[65536];
        long expanded = 0;
        try (ZipInputStream ZIP = new ZipInputStream(getAssets().open("replay-cn-model.zip"))) {
            for (ZipEntry entry; (entry = ZIP.getNextEntry()) != null; ZIP.closeEntry()) {
                if (stopped(owner)) throw new IOException("Cancelled");
                File item = new File(dest, entry.getName());
                if (!item.getCanonicalPath().startsWith(prefix)) throw new IOException("Invalid model path");
                File parent = entry.isDirectory() ? item : item.getParentFile();
                if (parent == null || (!parent.mkdirs() && !parent.isDirectory())) throw new IOException("Model write failed");
                if (entry.isDirectory()) continue;
                try (FileOutputStream out = new FileOutputStream(item)) {
                    for (int read; (read = ZIP.read(block)) > 0; ) {
                        if (stopped(owner)) throw new IOException("Cancelled");
                        expanded += read;
                        if (expanded > 150L * 1024 * 1024) throw new IOException("Model too large");
                        out.write(block, 0, read);
                    }
                }
            }
        }
        if (!new File(root, "am/final.mdl").isFile()) throw new IOException("Model incomplete");
        if (!ready.createNewFile() && !ready.isFile()) throw new IOException("Cannot mark ready");
        return root;
    }
}
