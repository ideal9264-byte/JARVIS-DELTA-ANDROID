package com.jarvis.delta;

/** Confirms countdown cues before announcing one. Independent of where observations originate. */
public final class ExtractionCueTracker {
    private static final long MAX_GAP_MS = 2400L;
    private String pendingKey, confirmedKey;
    private int pendingSeconds;
    private long pendingAt, lastSeen = -1, due = -1;
    private int alerts;

    /** An upstream source must explicitly recognize both the extraction context and visible clock. */
    public long observe(String key, boolean recognizedExtraction, int seconds, long atMs) {
        if (atMs < 0 || atMs <= lastSeen) return -1L;
        lastSeen = atMs;
        if (!recognizedExtraction || key == null || key.isEmpty() || seconds < 1 || seconds > 600) {
            pendingKey = null;
            return -1L;
        }
        if (key.equals(confirmedKey) && due > atMs) {
            if (Math.abs(due - (atMs + seconds * 1000L)) <= 1250L) return due;
            // An implausible jump cannot restart, prolong or overwrite an active timer.
            return -1L;
        }
        if (due > atMs) return -1L;
        long elapsed = atMs - pendingAt;
        int removed = pendingSeconds - seconds;
        boolean consistent = key.equals(pendingKey) && elapsed >= 550 && elapsed <= MAX_GAP_MS
                && removed >= 1 && Math.abs(removed * 1000L - elapsed) <= 900L;
        if (!key.equals(pendingKey) || elapsed > MAX_GAP_MS || seconds != pendingSeconds) {
            pendingKey = key;
            pendingSeconds = seconds;
            pendingAt = atMs;
        }
        if (!consistent) return -1L;
        confirmedKey = key;
        pendingKey = null;
        due = atMs + seconds * 1000L;
        alerts = 0;
        return due;
    }

    /** 30, 20, 0 (finished), or -1. After interruption, do not replay older warnings. */
    public int poll(long nowMs) {
        if (due < 0 || nowMs < lastSeen) return -1;
        long left = due - nowMs;
        if (left <= 0) {
            reset();
            return 0;
        }
        if (left <= 20_000 && (alerts & 2) == 0) { alerts |= 3; return 20; }
        if (left <= 30_000 && (alerts & 1) == 0) { alerts |= 1; return 30; }
        return -1;
    }

    /** Call when a recording/source ends or changes, or the user tells the app to stop. */
    public void reset() {
        pendingKey = confirmedKey = null;
        pendingAt = 0;
        pendingSeconds = 0;
        lastSeen = due = -1;
        alerts = 0;
    }
}
