package dev.upgears.arena.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HitFeedbackStateTest {

    @Test
    void markerExpiresAfterLifetime() {
        HitFeedbackState state = new HitFeedbackState();
        state.push(false, false, 1000L);

        assertTrue(state.visible(1000L));
        assertTrue(state.visible(1000L + HitFeedbackState.MARKER_LIFETIME_MS - 1));
        assertFalse(state.visible(1000L + HitFeedbackState.MARKER_LIFETIME_MS));

        // A newer hit restarts the marker instead of letting it slide off.
        state.push(false, false, 1000L + HitFeedbackState.MARKER_LIFETIME_MS);
        assertTrue(state.visible(1000L + HitFeedbackState.MARKER_LIFETIME_MS));
    }

    @Test
    void alphaFadesMonotonicallyToZero() {
        HitFeedbackState state = new HitFeedbackState();
        assertFalse(state.visible(0L), "no marker before the first hit");
        assertEquals(0.0F, state.alpha(0L));

        state.push(false, false, 0L);
        assertEquals(1.0F, state.alpha(0L));

        float previous = Float.MAX_VALUE;
        for (long age = 0L; age < HitFeedbackState.MARKER_LIFETIME_MS; age += 20L) {
            float alpha = state.alpha(age);
            assertTrue(alpha >= 0.0F && alpha <= 1.0F, "alpha out of range at " + age + ": " + alpha);
            assertTrue(alpha <= previous, "alpha must not rise at " + age + ": " + alpha + " > " + previous);
            previous = alpha;
        }
        assertEquals(0.0F, state.alpha(HitFeedbackState.MARKER_LIFETIME_MS));
        assertEquals(0.0F, state.alpha(HitFeedbackState.MARKER_LIFETIME_MS * 3L));
    }

    @Test
    void headshotKillReportsBothFlags() {
        HitFeedbackState state = new HitFeedbackState();
        state.push(true, true, 0L);

        assertTrue(state.headshot());
        assertTrue(state.killed());
        assertEquals(1L, state.hitCount(), "a kill also means the shot connected");
        assertEquals(1L, state.killCount());

        // The newest payload wins: an ordinary follow-up hit clears the headshot styling.
        state.push(false, false, 60L);
        assertFalse(state.headshot());
        assertFalse(state.killed());
        assertEquals(2L, state.hitCount());
        assertEquals(1L, state.killCount());
    }

    @Test
    void plainHitsAreRateLimitedInsideCooldown() {
        HitFeedbackState state = new HitFeedbackState();
        assertTrue(state.shouldPlaySound(false, 0L), "the first cue always plays");
        assertFalse(state.shouldPlaySound(false, 10L), "pellets of the same shot stay silent");
        assertFalse(state.shouldPlaySound(false, HitFeedbackState.SOUND_COOLDOWN_MS - 1));
        assertTrue(state.shouldPlaySound(false, HitFeedbackState.SOUND_COOLDOWN_MS));
        assertFalse(state.shouldPlaySound(false, HitFeedbackState.SOUND_COOLDOWN_MS + 5));
    }

    @Test
    void killCueIsNotSwallowedByHitCooldown() {
        HitFeedbackState state = new HitFeedbackState();
        assertTrue(state.shouldPlaySound(false, 0L));
        assertTrue(state.shouldPlaySound(true, 5L), "a kill right after a hit always plays");

        // Once the kill has played, repeated cues inside its window stay quiet.
        assertFalse(state.shouldPlaySound(true, 15L));
        assertFalse(state.shouldPlaySound(false, 20L));
        assertTrue(state.shouldPlaySound(false, 5L + HitFeedbackState.SOUND_COOLDOWN_MS));
    }

    @Test
    void clearResetsEverything() {
        HitFeedbackState state = new HitFeedbackState();
        state.push(true, true, 100L);
        state.push(true, true, 200L);
        assertTrue(state.shouldPlaySound(false, 200L));

        state.clear();

        assertFalse(state.visible(200L));
        assertEquals(0.0F, state.alpha(200L));
        assertFalse(state.headshot());
        assertFalse(state.killed());
        assertEquals(0L, state.hitCount());
        assertEquals(0L, state.killCount());
        assertTrue(state.shouldPlaySound(false, 200L), "the cooldown is forgotten as well");
    }
}
