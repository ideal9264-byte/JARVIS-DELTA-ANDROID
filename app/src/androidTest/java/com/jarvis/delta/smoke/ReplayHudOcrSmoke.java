package com.jarvis.delta.smoke;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import com.jarvis.delta.ExtractionCueTracker;
import com.jarvis.delta.ReplayReviewActivity;
import java.util.concurrent.TimeUnit;

/** UI-free Android instrumentation on drawn practice frames, not captured game footage. */
final class ReplayHudOcrSmoke {

    static void run() throws Exception {
        if (ReplayReviewActivity.extractionSeconds("撤离倒计时\n00:35") != -1
            || ReplayReviewActivity.extractionSeconds("撤离倒计时 00:35\n撤离倒计时 00:50") != -1
            || ReplayReviewActivity.extractionSeconds("撤离倒计时 ００：３５") != 35) {
            throw new AssertionError("Local OCR parser accepted an ambiguous reading or rejected a full-width clock");
        }
        try (TextRecognizer ocr = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build())) {
            ExtractionCueTracker tracked = new ExtractionCueTracker();
            int ordinary = read(ocr, "对局剩余时间", "00:35");
            if (ordinary >= 0) throw new AssertionError("Match timer mistaken for extraction");
            int first = read(ocr, "撤离倒计时", "00:35");
            int second = read(ocr, "撤离倒计时", "00:34");
            if (first != 35 || second != 34)
                throw new AssertionError("Chinese timer frames didn't yield distinct values: " + first + ", " + second);
            if (tracked.observe("synthetic-clip", true, first, 1000) != -1
                    || tracked.observe("synthetic-clip", true, second, 2000) != 36000
                    || tracked.poll(6000) != 30)
                throw new AssertionError("Recognized cue did not trigger a correctly timed alert");
        }
    }

    private static int read(TextRecognizer ocr, String title, String timer) throws Exception {
        Bitmap frame = Bitmap.createBitmap(960, 340, Bitmap.Config.ARGB_8888);
        try {
            frame.eraseColor(0xff151d28);
            Canvas canvas = new Canvas(frame);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(Color.WHITE);
            paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            paint.setTextSize(64);
            canvas.drawText(title + "  " + timer, 52, 155, paint);
            String recognized = Tasks.await(ocr.process(InputImage.fromBitmap(frame, 0)), 20, TimeUnit.SECONDS).getText();
            String observed = recognized.replaceAll("\\s+", "");
            int seconds = ReplayReviewActivity.extractionSeconds(recognized);
            if (seconds < 0 && title.equals("撤离倒计时"))
                throw new AssertionError("Synthetic extraction frame text: " + recognized);
            if (seconds < 0 && !title.equals("撤离倒计时")
                && !observed.contains("00:35") && !observed.contains("00：35"))
                throw new AssertionError("Negative frame clock wasn't actually recognized: " + recognized);
            return seconds;
        } finally { frame.recycle(); }
    }
}
