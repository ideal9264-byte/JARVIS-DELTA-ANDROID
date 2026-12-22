package com.jarvis.delta;

import java.text.Normalizer;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Conservative parser for vertically stacked extraction banners in imported replay frames. */
public final class ReplayHudBanner {
    private static final Pattern CLOCK = Pattern.compile("^([0-9]{1,2}):([0-5][0-9])$");

    private ReplayHudBanner() {}

    public static final class Line {
        final String text;
        final int left, top, right, bottom;
        public Line(String text, int left, int top, int right, int bottom) {
            this.text = Normalizer.normalize(text, Normalizer.Form.NFKC)
                    .replaceAll("[\\s\\p{Z}]+", "");
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }
        int height() { return bottom - top; }
        int width() { return right - left; }
        float center() { return (left + right) / 2f; }
    }

    public static int seconds(List<Line> lines, int imageWidth) {
        int found = -1;
        // One observed ML Kit substitution in the enlarged center crop only.
        // Geometric association and exact clock requirements still apply.
        for (Line title : lines) {
            if (!("即将撤离".equals(title.text) || "即将撒离".equals(title.text)) || title.height() <= 0 || title.width() <= 0
                    || Math.abs(title.center() - imageWidth / 2f) > imageWidth * .16f) continue;
            for (Line timer : lines) {
                Matcher m = CLOCK.matcher(timer.text);
                int gap = timer.top - title.bottom;
                if (timer.height() <= 0 || timer.width() <= 0 || gap < 0
                        || gap > Math.max(title.height(), timer.height()) * 1.4f
                        || Math.abs(timer.center() - title.center()) >
                           Math.max(timer.width(), title.width()) * .28f
                        || !m.matches()) continue;
                int seconds = Integer.parseInt(m.group(1)) * 60 + Integer.parseInt(m.group(2));
                if (seconds < 1 || seconds > 600 || (found >= 0 && found != seconds)) return -1;
                found = seconds;
            }
        }
        return found;
    }
}
