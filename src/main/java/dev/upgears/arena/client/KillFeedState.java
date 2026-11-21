package dev.upgears.arena.client;

import dev.upgears.arena.network.ArenaPayloads.KillFeedEntry;
import dev.upgears.arena.network.ArenaPayloads.KillFeedUpdate;

import java.util.ArrayList;
import java.util.List;

/**
 * Client-side kill feed model: newest line first, capped, expiring, deduplicated by entry id.
 *
 * <p>Deliberately free of Minecraft classes so the feed rules (line limit, lifetime, ordering,
 * text layout) can be unit tested without a client environment.</p>
 */
public final class KillFeedState {
    /** CS shows a short stack of lines; older ones slide out of view. */
    public static final int MAX_LINES = 5;
    /** Total on-screen lifetime of one line. */
    public static final long LIFETIME_MS = 7500L;
    /** Portion of {@link #LIFETIME_MS} spent fading out. */
    public static final long FADE_OUT_MS = 900L;

    public enum SegmentKind { KILLER, WEAPON, VICTIM }

    public record Segment(String text, SegmentKind kind) {}

    public record Line(KillFeedEntry entry, long createdAt) {
        public long age(long now) {
            return Math.max(0L, now - createdAt);
        }
    }

    private final List<Line> lines = new ArrayList<>();

    /** Applies a server update. Replace payloads arrive newest first, appended kills are single entries. */
    public void apply(KillFeedUpdate update, long now) {
        if (update == null || update.entries() == null) return;
        if (update.replace()) lines.clear();
        for (KillFeedEntry entry : update.entries()) {
            if (entry == null || indexOf(entry.id()) >= 0) continue;
            if (update.replace()) {
                lines.add(new Line(entry, now));
            } else {
                lines.add(0, new Line(entry, now));
            }
        }
        trim();
    }

    public void prune(long now) {
        lines.removeIf(line -> line.age(now) > LIFETIME_MS);
    }

    public void clear() {
        lines.clear();
    }

    public List<Line> lines() {
        return List.copyOf(lines);
    }

    public int size() {
        return lines.size();
    }

    public boolean isEmpty() {
        return lines.isEmpty();
    }

    /** 1.0 while the line is fresh, easing to 0.0 over the last {@link #FADE_OUT_MS} milliseconds. */
    public static float alpha(Line line, long now) {
        long age = line.age(now);
        if (age >= LIFETIME_MS) return 0.0F;
        long fadeStart = LIFETIME_MS - FADE_OUT_MS;
        if (age <= fadeStart) return 1.0F;
        return (float) (LIFETIME_MS - age) / (float) FADE_OUT_MS;
    }

    /**
     * CS-style layout pieces of one line: {@code killer weapon victim}. The weapon segment carries the
     * bare weapon name; the client draws the weapon icon in its place and only falls back to bracketed
     * text when no icon can be resolved. Blank parts are skipped, so environment deaths render as
     * {@code Причина victim}.
     */
    public static List<Segment> segments(KillFeedEntry entry) {
        List<Segment> segments = new ArrayList<>(3);
        if (!entry.killerName().isBlank()) {
            segments.add(new Segment(entry.killerName(), SegmentKind.KILLER));
        }
        if (!entry.weaponName().isBlank()) {
            segments.add(new Segment(entry.weaponName(), SegmentKind.WEAPON));
        }
        if (!entry.victimName().isBlank()) {
            segments.add(new Segment(entry.victimName(), SegmentKind.VICTIM));
        }
        return List.copyOf(segments);
    }

    /**
     * Plain single-line rendering used by tests and debug output. Weapon names stay bracketed here so
     * text logs keep the {@code killer [weapon] victim} shape even though the HUD shows an icon.
     */
    public static String plainText(KillFeedEntry entry) {
        StringBuilder builder = new StringBuilder();
        for (Segment segment : segments(entry)) {
            if (builder.length() > 0) builder.append(' ');
            if (segment.kind() == SegmentKind.WEAPON) {
                builder.append('[').append(segment.text()).append(']');
            } else {
                builder.append(segment.text());
            }
        }
        return builder.toString();
    }

    private int indexOf(int id) {
        for (int index = 0; index < lines.size(); index++) {
            if (lines.get(index).entry().id() == id) return index;
        }
        return -1;
    }

    private void trim() {
        while (lines.size() > MAX_LINES) lines.remove(lines.size() - 1);
    }
}
