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
        checkObservedAlias();
        try (TextRecognizer ocr = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build())) {
            StringBuilder diagnostics = new StringBuilder();
            int bannerFirst = readBanner(ocr, "即将撤离", "00:05", false, diagnostics);
            int bannerSecond = readBanner(ocr, "即将撤离", "00:04", false, diagnostics);
            int offCenter = readBanner(ocr, "即将撤离", "00:05", true, diagnostics);
            int ordinaryBanner = readBanner(ocr, "对局时间", "00:05", false, diagnostics);
            if (bannerFirst != 5 || bannerSecond != 4 || offCenter != -1 || ordinaryBanner != -1)
                throw new AssertionError("Stacked-banner recognition or negative gate failed: first="
                        + bannerFirst + ", second=" + bannerSecond + ", offCenter=" + offCenter
                        + ", ordinary=" + ordinaryBanner + "\nQA synthetic banner OCR: " + diagnostics);
            ExtractionCueTracker bannerTracker = new ExtractionCueTracker();
            if (bannerTracker.observe("stacked", true, bannerFirst, 1000) != -1
                    || bannerTracker.observe("stacked", true, bannerSecond, 2000) != 6000)
                throw new AssertionError("Stacked banner failed two-frame confirmation");
            System.out.println("Verified stacked extraction banner; rejects off-center and ordinary timer");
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

    private static void checkObservedAlias() {
        com.jarvis.delta.ReplayHudBanner.Line title = new com.jarvis.delta.ReplayHudBanner.Line("即将撒离", 378, 630, 582, 674);
        com.jarvis.delta.ReplayHudBanner.Line clock = new com.jarvis.delta.ReplayHudBanner.Line("00:05", 397, 693, 567, 735);
        com.jarvis.delta.ReplayHudBanner.Line displaced = new com.jarvis.delta.ReplayHudBanner.Line("00:05", 697, 693, 867, 735);
        com.jarvis.delta.ReplayHudBanner.Line otherTypo = new com.jarvis.delta.ReplayHudBanner.Line("即将橄离", 378, 630, 582, 674);
        if (com.jarvis.delta.ReplayHudBanner.seconds(java.util.Arrays.asList(title, clock), 960) != 5
                || com.jarvis.delta.ReplayHudBanner.seconds(java.util.Arrays.asList(title, displaced), 960) != -1
                || com.jarvis.delta.ReplayHudBanner.seconds(java.util.Arrays.asList(otherTypo, clock), 960) != -1)
            throw new AssertionError("Observed OCR alias must retain exact geometry and reject other aliases");
    }

    private static int readBanner(TextRecognizer ocr, String title, String timer,
            boolean displaced, StringBuilder diagnostics) throws Exception {
        Bitmap frame = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888);
        try {
            frame.eraseColor(0xff152820);
            Canvas canvas = new Canvas(frame);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            paint.setColor(0xff40ef89);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(21);
            canvas.drawText(title, 480, 94, paint);
            paint.setTextSize(28);
            canvas.drawText(timer, displaced ? 600 : 480, 126, paint);
            int result = ReplayReviewActivity.recognizeReplayHud(ocr, frame, 20);
            {
                Bitmap sheet = Bitmap.createBitmap(960, 845, Bitmap.Config.ARGB_8888);
                try {
                    Canvas views = new Canvas(sheet);
                    views.drawColor(Color.BLACK);
                    Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);
                    views.drawBitmap(frame, 0, 0, smooth);
                    views.drawBitmap(frame, new android.graphics.Rect(288, 43, 672, 178),
                            new android.graphics.Rect(0, 560, 960, 845), smooth);
                    com.google.mlkit.vision.text.Text read = Tasks.await(
                            ocr.process(InputImage.fromBitmap(sheet, 0)), 20, TimeUnit.SECONDS);
                    diagnostics.append("\ncase ").append(title).append(" ").append(timer)
                            .append(" displaced=").append(displaced).append(" blocks=")
                            .append(read.getTextBlocks().size()).append(" fullText=[")
                            .append(read.getText().replace("\n", "|")).append("]");
                    for (com.google.mlkit.vision.text.Text.TextBlock block : read.getTextBlocks())
                        for (com.google.mlkit.vision.text.Text.Line line : block.getLines())
                            diagnostics.append("\n  [").append(line.getText()).append("] ")
                                    .append(line.getBoundingBox());
                } finally { sheet.recycle(); }
            }
            return result;
        } finally { frame.recycle(); }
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
