package com.xyb.voxcoach;

/**
 * Spaced-repetition scheduling with FSRS-5 (open-spaced-repetition, default parameters), written from the published
 * formulas. Pure Java so it can be unit-tested on the JVM.
 *
 * A sentence's shadowing score becomes the rating: &lt;60 again, 60-74 hard, 75-89 good, &ge;90 easy.
 * "Again" brings the sentence back after 10 minutes; everything else is scheduled in whole days for 90 % recall.
 */
final class Srs {
    static final int AGAIN = 1, HARD = 2, GOOD = 3, EASY = 4;

    static final double[] W = {0.40255, 1.18385, 3.173, 15.69105, 7.1949, 0.5345, 1.4604, 0.0046, 1.54575, 0.1192,
            1.01925, 1.9395, 0.11, 0.29605, 2.2698, 0.2315, 2.9898, 0.51655, 0.6621};
    static final double DECAY = -0.5, FACTOR = 19.0 / 81.0, RETENTION = 0.9;
    static final double MAX_DAYS = 365;
    static final long MIN = 60000L, DAY = 86400000L, AGAIN_DELAY = 10 * MIN;

    /** Memory state of one sentence. {@code reps == 0}: never scheduled. */
    static final class Card {
        double s, d;          // stability (days), difficulty (1..10)
        long last, due;       // epoch ms
        int reps, lapses;
    }

    static int rating(int score) {
        return score < 60 ? AGAIN : score < 75 ? HARD : score < 90 ? GOOD : EASY;
    }

    /** Probability of recalling the card {@code days} after its last review. */
    static double retrievability(double days, double s) {
        return Math.pow(1 + FACTOR * Math.max(0, days) / s, DECAY);
    }

    /** Days until recall drops to {@link #RETENTION}. */
    static double interval(double s) {
        return s / FACTOR * (Math.pow(RETENTION, 1 / DECAY) - 1);
    }

    /** Applies one review at {@code now}; returns the same card. */
    static Card review(Card c, int g, long now) {
        if (c.reps == 0) {
            c.s = W[g - 1];
            c.d = clampD(initD(g));
        } else {
            double elapsed = (now - c.last) / (double) DAY;
            if (elapsed < 1) {
                // same-day review (FSRS-5 short-term stability)
                c.s = c.s * Math.exp(W[17] * (g - 3 + W[18]));
            } else {
                double r = retrievability(elapsed, c.s);
                c.s = g == AGAIN ? forgetS(c.d, c.s, r) : recallS(c.d, c.s, r, g);
            }
            c.d = nextD(c.d, g);
        }
        c.s = Math.max(0.1, c.s);
        if (g == AGAIN) c.lapses++;
        c.reps++;
        c.last = now;
        if (g == AGAIN) c.due = now + AGAIN_DELAY;
        else c.due = now + Math.round(Math.max(1, Math.min(MAX_DAYS, Math.round(interval(c.s)))) * DAY);
        return c;
    }

    private static double initD(int g) { return W[4] - Math.exp(W[5] * (g - 1)) + 1; }

    private static double clampD(double d) { return Math.max(1, Math.min(10, d)); }

    private static double nextD(double d, int g) {
        double delta = -W[6] * (g - 3);
        double next = d + delta * (10 - d) / 9;                 // linear damping
        return clampD(W[7] * initD(EASY) + (1 - W[7]) * next);  // mean reversion
    }

    private static double recallS(double d, double s, double r, int g) {
        double hard = g == HARD ? W[15] : 1, easy = g == EASY ? W[16] : 1;
        return s * (1 + Math.exp(W[8]) * (11 - d) * Math.pow(s, -W[9]) * (Math.exp(W[10] * (1 - r)) - 1) * hard * easy);
    }

    private static double forgetS(double d, double s, double r) {
        double f = W[11] * Math.pow(d, -W[12]) * (Math.pow(s + 1, W[13]) - 1) * Math.exp(W[14] * (1 - r));
        return Math.min(f, s);
    }
}
