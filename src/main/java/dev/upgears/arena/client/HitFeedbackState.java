package dev.upgears.arena.client;

/**
 * Client-side hit marker model: which marker is on screen, how faded it is, and whether a cue may play.
 *
 * <p>Deliberately free of Minecraft classes so the timing rules (marker lifetime, fade, cue rate limit)
 * can be unit tested without a client environment.</p>
 */
public final class HitFeedbackState {
    /** How long the marker stays on screen after the newest hit. */
    public static final long MARKER_LIFETIME_MS = 260L;
    /**
     * Minimum gap between two cues. Shotguns register several pellets per shot, so without a limit the
     * stack of payloads would turn into a burst of overlapping sounds.
     */
    public static final long SOUND_COOLDOWN_MS = 40L;

    private boolean active;
    private boolean headshot;
    private boolean killed;
    private long lastEventAt;

    private long hitCount;
    private long killCount;

    private boolean hasCue;
    private boolean lastCueWasKill;
    private long lastCueAt;

    /**
     * Records a new marker. A kill payload also means the shot connected, so it refreshes the marker and
     * counts as a hit too; the headshot flag of the newest payload wins, which keeps a headshot kill
     * showing the headshot styling.
     */
    public void push(boolean headshot, boolean killed, long nowMillis) {
        this.active = true;
        this.headshot = headshot;
        this.killed = killed;
        this.lastEventAt = nowMillis;
        this.hitCount++;
        if (killed) this.killCount++;
    }

    /** The marker is on screen for {@link #MARKER_LIFETIME_MS} after the newest event. */
    public boolean visible(long nowMillis) {
        return active && age(nowMillis) < MARKER_LIFETIME_MS;
    }

    /** 1.0 right after the hit, fading linearly to 0.0 over the marker lifetime. */
    public float alpha(long nowMillis) {
        if (!active) return 0.0F;
        long age = age(nowMillis);
        if (age >= MARKER_LIFETIME_MS) return 0.0F;
        return 1.0F - (float) age / (float) MARKER_LIFETIME_MS;
    }

    public boolean headshot() {
        return headshot;
    }

    public boolean killed() {
        return killed;
    }

    /** Number of markers recorded, including kills. */
    public long hitCount() {
        return hitCount;
    }

    public long killCount() {
        return killCount;
    }

    /**
     * Decides whether this event may play a cue. At most one cue per {@link #SOUND_COOLDOWN_MS}, except
     * that a kill is never swallowed by a cooldown started by an ordinary hit: only repeated hits inside
     * the window are suppressed.
     */
    public boolean shouldPlaySound(boolean killed, long nowMillis) {
        boolean play;
        if (!hasCue) {
            play = true;
        } else {
            long since = nowMillis - lastCueAt;
            // A backwards clock jump must not mute the cues for a whole window.
            if (since < 0L || since >= SOUND_COOLDOWN_MS) {
                play = true;
            } else {
                play = killed && !lastCueWasKill;
            }
        }
        if (play) {
            hasCue = true;
            lastCueWasKill = killed;
            lastCueAt = nowMillis;
        }
        return play;
    }

    public void clear() {
        active = false;
        headshot = false;
        killed = false;
        lastEventAt = 0L;
        hitCount = 0L;
        killCount = 0L;
        hasCue = false;
        lastCueWasKill = false;
        lastCueAt = 0L;
    }

    private long age(long nowMillis) {
        long age = nowMillis - lastEventAt;
        return age < 0L ? 0L : age;
    }
}
