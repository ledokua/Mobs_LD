package net.ledok.mobs_ld.client;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/**
 * Client-side camera-shake state. Effects call {@link #trigger}, {@link #tick} decays it once per client tick,
 * and {@link net.ledok.mobs_ld.mixin.client.CameraMixin} reads {@link #vertical} / {@link #horizontal} each frame to
 * jostle the camera. Scaled by the player's Distortion Effects slider (accessibility: 0% turns it off). Purely cosmetic
 * and entirely client-local.
 */
public final class ScreenShake {
    /** Peak camera offset, in blocks, of a strength-1.0 shake felt point-blank. */
    private static final float MAX_PEAK = 0.32F;
    /** The farthest a shake is felt, in blocks. */
    private static final double MAX_RADIUS = 128.0;

    private static float magnitude = 0.0F;
    private static int ticksRemaining = 0;
    private static int duration = 1;
    /**
     * The shake's direction, a new random point per client tick and blended between ticks: the camera moves at the
     * same speed at 30 or 240 FPS instead of jumping to a new random spot every frame (audit M7).
     */
    private static final RandomSource NOISE = RandomSource.create();
    private static float prevVertical;
    private static float prevHorizontal;
    private static float vertical;
    private static float horizontal;

    private ScreenShake() {
    }

    /**
     * Shakes the local player's camera for an impact at a world position (the {@code shake <strength> <radius>}
     * animation instruction). Strength 1.0 is the hardest hit; intensity falls off quadratically to zero at
     * {@code radius} blocks, and stronger shakes also last longer.
     */
    public static void shakeAt(double x, double y, double z, float strength, double radius) {
        Minecraft mc = Minecraft.getInstance();
        // NaN or Infinity from a bad animation file would break the camera or shake the whole level (audit L23).
        if (mc.player == null || !Float.isFinite(strength) || !Double.isFinite(radius) || strength <= 0.0F
                || radius <= 0.0) {
            return;
        }
        radius = Math.min(radius, MAX_RADIUS);
        double distSqr = mc.player.distanceToSqr(x, y, z);
        if (distSqr >= radius * radius) {
            return;
        }
        float falloff = 1.0F - (float) (Math.sqrt(distSqr) / radius);
        float clamped = Math.min(strength, 1.0F);
        trigger(MAX_PEAK * clamped * falloff * falloff, 4 + Math.round(8 * clamped));
    }

    /**
     * Starts (or strengthens) a shake.
     *
     * @param strength       peak camera offset in blocks
     * @param durationTicks  how long it decays to zero over
     */
    public static void trigger(float strength, int durationTicks) {
        if (!Float.isFinite(strength) || strength <= 0.0F) {
            return;
        }
        strength = Math.min(strength, MAX_PEAK);
        if (strength <= magnitude && ticksRemaining > 0) {
            return; // don't let a weaker shake cut a stronger one short
        }
        magnitude = strength;
        duration = Math.max(1, durationTicks);
        ticksRemaining = duration;
    }

    public static void tick() {
        prevVertical = vertical;
        prevHorizontal = horizontal;
        if (ticksRemaining > 0) {
            ticksRemaining--;
            vertical = NOISE.nextFloat() * 2.0F - 1.0F;
            horizontal = NOISE.nextFloat() * 2.0F - 1.0F;
        } else {
            vertical = 0.0F;
            horizontal = 0.0F;
        }
    }

    /** This frame's vertical camera offset in blocks (see {@link #offset}). */
    public static float vertical(float partialTick) {
        return offset(Mth.lerp(partialTick, prevVertical, vertical), partialTick);
    }

    /** This frame's sideways camera offset in blocks (see {@link #offset}). */
    public static float horizontal(float partialTick) {
        return offset(Mth.lerp(partialTick, prevHorizontal, horizontal), partialTick);
    }

    /** {@code direction} (-1..1) x the eased amplitude x the player's Distortion Effects setting (0 = no shake). */
    private static float offset(float direction, float partialTick) {
        float amount = currentIntensity(partialTick);
        if (amount <= 0.0F) {
            return 0.0F;
        }
        Minecraft mc = Minecraft.getInstance();
        float scale = mc.options == null ? 1.0F : mc.options.screenEffectScale().get().floatValue();
        return direction * amount * Mth.clamp(scale, 0.0F, 1.0F);
    }

    /** Kills any active shake; a shake in progress must not carry across a disconnect into the next world. */
    public static void reset() {
        magnitude = 0.0F;
        ticksRemaining = 0;
        duration = 1;
        prevVertical = prevHorizontal = vertical = horizontal = 0.0F;
    }

    /** Current shake amplitude in blocks, eased so it fades out smoothly; 0 when idle. */
    public static float currentIntensity(float partialTick) {
        if (ticksRemaining <= 0) {
            return 0.0F;
        }
        float remaining = (ticksRemaining - partialTick) / (float) duration;
        return magnitude * Mth.clamp(remaining, 0.0F, 1.0F);
    }
}
