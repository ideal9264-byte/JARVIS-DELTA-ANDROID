package com.jarvis.delta.smoke;

import com.jarvis.delta.ExtractionCueTracker;

final class ExtractionCueSmoke {
    static void run() {
        ExtractionCueTracker timer = new ExtractionCueTracker();
        expect(-1, timer.observe("replay-a", false, 35, 100));
        expect(-1, timer.observe("replay-a", true, 35, 200));
        expect(-1, timer.observe("replay-a", true, 35, 400));
        expect(-1, timer.observe("replay-a", false, 34, 600)); // context covered
        expect(-1, timer.observe("replay-a", true, 34, 1200));
        expect(-1, timer.observe("replay-a", true, 33, 1199)); // stale
        expect(35200, timer.observe("replay-a", true, 33, 2200));
        expect(-1, timer.observe("replay-a", true, 90, 2900)); // false OCR jump
        expect(-1, timer.observe("replay-b", true, 50, 3000)); // no overlapping timer
        expect(-1, timer.poll(5199));
        expect(30, timer.poll(5200));
        expect(-1, timer.poll(5300));
        expect(20, timer.poll(15200));
        expect(-1, timer.poll(15300));
        expect(0, timer.poll(35200));
        expect(-1, timer.poll(35201));
        expect(-1, timer.observe("replay-b", true, 37, 36000));
        expect(73000, timer.observe("replay-b", true, 36, 37000));
        timer.reset();
        expect(-1, timer.poll(73000));
    }

    private static void expect(long expected, long actual) {
        if (expected != actual) throw new AssertionError("Extraction cue: expected " + expected + ", got " + actual);
    }
}
