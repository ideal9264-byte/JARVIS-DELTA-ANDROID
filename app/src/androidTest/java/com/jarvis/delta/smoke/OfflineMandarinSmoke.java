package com.jarvis.delta.smoke;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

/** Instrumentation-only: real local Mandarin decoding, no microphone or IME involved. */
final class OfflineMandarinSmoke {
    private static final int SAMPLE_RATE = 16000;

    static String run(Context testAssets, Context target) throws Exception {
        // Instrumentation runs under the target app UID. The test assets are
        // readable, but only the target app's private cache is writable.
        File cache = java.nio.file.Files.createTempDirectory(
                target.getCacheDir().toPath(), "mandarin-smoke-").toFile();
        try {
            expandFixture(testAssets, cache);
            try (Model model = new Model(new File(cache, "vosk-model-small-cn-0.22").getPath());
                 Recognizer speech = new Recognizer(model, SAMPLE_RATE)) {
                String transcript = recognized(testAssets, speech, "replay-voice-qa.pcm");
                String normalized = transcript.replace("9", "九").replace("5", "五").replaceAll("[。！？，、.!,?]", "");
                if (!normalized.equals("开放时间早上九点至下午五点"))
                    throw new AssertionError("Native Mandarin decode differs from the spoken fixture: " + transcript);
                try (Recognizer silence = new Recognizer(model, SAMPLE_RATE)) {
                    byte[] quiet = new byte[SAMPLE_RATE * 2];
                    silence.acceptWaveForm(quiet, quiet.length);
                    if (!extract(silence.getFinalResult()).isEmpty())
                        throw new AssertionError("Silence created a transcript");
                }
                return transcript;
            }
        } finally {
            deleteTree(cache);
        }
    }

    private static String recognized(Context context, Recognizer speech, String name) throws Exception {
        StringBuilder text = new StringBuilder();
        try (InputStream pcm = context.getAssets().open(name)) {
            byte[] data = new byte[4096];
            int used;
            while ((used = pcm.read(data)) >= 0) {
                if (used == 0) continue;
                if (speech.acceptWaveForm(data, used)) text.append(extract(speech.getResult()));
            }
        }
        return text.append(extract(speech.getFinalResult())).toString();
    }

    private static String extract(String result) throws Exception {
        return new JSONObject(result).optString("text").replaceAll("\\s+", "");
    }

    private static void expandFixture(Context context, File destination) throws IOException {
        long expanded = 0;
        byte[] bytes = new byte[65536];
        String base = destination.getCanonicalPath() + File.separator;
        try (ZipInputStream model = new ZipInputStream(context.getAssets().open("replay-cn-model.zip"))) {
            for (ZipEntry entry; (entry = model.getNextEntry()) != null; model.closeEntry()) {
                File file = new File(destination, entry.getName());
                if (!file.getCanonicalPath().startsWith(base))
                    throw new IOException("Invalid model entry");
                File parent = entry.isDirectory() ? file : file.getParentFile();
                if (parent == null || (!parent.mkdirs() && !parent.isDirectory()))
                    throw new IOException("Cannot create test model entry");
                if (entry.isDirectory()) continue;
                try (FileOutputStream output = new FileOutputStream(file)) {
                    for (int n; (n = model.read(bytes)) >= 0; ) {
                        expanded += n;
                        if (expanded > 160L * 1024 * 1024) throw new IOException("Test model exceeds size limit");
                        output.write(bytes, 0, n);
                    }
                }
            }
        }
    }

    private static void deleteTree(File src) {
        File[] children = src.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        src.delete();
    }
}
