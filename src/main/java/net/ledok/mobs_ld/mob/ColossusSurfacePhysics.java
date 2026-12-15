package net.ledok.mobs_ld.mob;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Reusable, deterministic, client+server continuous 3D surface collision physics for colossal walkable bosses
 * (e.g., Deathwing / Molten World-Breaker fallen spine climbing and midair Sky-Ride flight).
 *
 * <p>Unlike spawning dozens of networked {@link BossPartEntity} solid cubes (which desync under client prediction,
 * snag player hitboxes at box seams, and rubberband during flight), this physics engine evaluates a smooth continuous
 * heightfield {@code surfaceY(localFwd, localRight)} directly from the boss's live {@code position()} and
 * {@code yBodyRot} inside {@link Entity#move} on <b>both client and server identically</b>:
 * <ul>
 *   <li>Zero invisible entity blocks, zero network packet lag, zero seam rubberbanding!</li>
 *   <li>Walk smoothly up the dragon's real physical tail (from tip OR sides) and real wings (from tip, front, or back)
 *       straight onto his dorsal spine — like genuine sloped 3D mesh collision!</li>
 *   <li>During Sky-Ride flight, riders stay locked smoothly onto his rising/descending spine, wings, and tail locally
 *       on the client without 20Hz server {@code teleportTo} resets!</li>
 * </ul>
 */
public final class ColossusSurfacePhysics {
    private static final double SEARCH_RADIUS = 56.0;

    /**
     * A continuous sloped walkable strip in boss-local coordinates from {@code (fwd0, right0, y0)} to
     * {@code (fwd1, right1, y1)} with smoothly interpolated half-width and optional sloped side bevels so players
     * approaching from the sides can step cleanly onto the real dragon limb.
     */
    public record SlopedStrip(
            double fwd0, double right0, double y0, double halfWidth0,
            double fwd1, double right1, double y1, double halfWidth1,
            double sideBevelWidth
    ) {
        public double sampleY(double localFwd, double localRight) {
            double df = fwd1 - fwd0;
            double dr = right1 - right0;
            double lenSq = df * df + dr * dr;
            if (lenSq < 1.0E-6) {
                return Double.NaN;
            }
            double t = ((localFwd - fwd0) * df + (localRight - right0) * dr) / lenSq;
            if (t < -0.04 || t > 1.04) {
                return Double.NaN;
            }
            double tc = Mth.clamp(t, 0.0, 1.0);
            double pf = Mth.lerp(tc, fwd0, fwd1);
            double pr = Mth.lerp(tc, right0, right1);
            double lateral = Math.hypot(localFwd - pf, localRight - pr);
            double hw = Mth.lerp(tc, halfWidth0, halfWidth1);
            double baseY = Mth.lerp(tc, y0, y1);
            if (lateral <= hw) {
                return baseY;
            }
            if (sideBevelWidth > 0.05 && lateral <= hw + sideBevelWidth) {
                // Smooth side shoulder sloping down onto the ground along the physical limb edge so approaching
                // from either side of the tail or wings steps naturally up onto the dragon!
                double bevelFrac = 1.0 - (lateral - hw) / sideBevelWidth;
                return baseY * bevelFrac;
            }
            return Double.NaN;
        }
    }

    /** Continuous axis-aligned local deck rectangle (spine, flat flight wings, etc.). */
    public record SlopedDeck(
            double minFwd, double maxFwd,
            double minRight, double maxRight,
            double yAtMinFwd, double yAtMaxFwd
    ) {
        public double sampleY(double localFwd, double localRight) {
            if (localFwd < minFwd || localFwd > maxFwd || localRight < minRight || localRight > maxRight) {
                return Double.NaN;
            }
            double t = (localFwd - minFwd) / Math.max(1.0E-4, maxFwd - minFwd);
            return Mth.lerp(Mth.clamp(t, 0.0, 1.0), yAtMinFwd, yAtMaxFwd);
        }
    }

    /**
     * Solid walkable collision cap over an intact breakable 3D weakpoint (Spine Plate or Dorsal Vent) driven by the
     * client+server synced {@code armorNodeHealthPct(armorSlot) > 0}: players smoothly step UP onto an intact plate
     * instead of clipping inside it, and the instant the plate breaks the bump vanishes!
     */
    public record SolidMound(
            int armorSlot,
            double minFwd, double maxFwd,
            double halfRight,
            double topY,
            double bevel
    ) {
        public double sampleY(double localFwd, double localRight, double baseY) {
            double df = localFwd < minFwd ? (minFwd - localFwd) : (localFwd > maxFwd ? (localFwd - maxFwd) : 0.0);
            double dr = Math.max(0.0, Math.abs(localRight) - halfRight);
            double dist = Math.hypot(df, dr);
            if (dist <= 1.0E-4) {
                return topY;
            }
            if (bevel > 0.05 && dist < bevel) {
                double frac = 1.0 - dist / bevel;
                double floor = Double.isNaN(baseY) ? (topY - 1.4) : baseY;
                return Mth.lerp(frac, floor, topY);
            }
            return Double.NaN;
        }
    }

    private static final List<SolidMound> DOWNED_SPINE_MOUNDS = List.of(
            new SolidMound(4, -5.15, -1.98, 1.86, 7.75, 0.70),
            new SolidMound(5, -1.16, 2.02, 1.94, 8.40, 0.70),
            new SolidMound(6, 3.60, 7.01, 2.02, 9.40, 0.70)
    );

    private static final List<SolidMound> SKY_SPINE_MOUNDS = List.of(
            new SolidMound(4, -5.15, -1.98, 1.86, 7.12, 0.70),
            new SolidMound(5, -1.16, 2.02, 1.94, 7.76, 0.70),
            new SolidMound(6, 3.60, 7.01, 2.02, 8.80, 0.70)
    );

    private static final List<SolidMound> UPRIGHT_VENT_MOUNDS = List.of(
            new SolidMound(11, -5.20, -1.80, 1.95, 15.10, 0.75),
            new SolidMound(12, 2.75, 6.15, 1.95, 16.40, 0.75)
    );

    private final List<SlopedStrip> strips;
    private final List<SlopedDeck> decks;

    public ColossusSurfacePhysics(List<SlopedStrip> strips, List<SlopedDeck> decks) {
        this.strips = List.copyOf(strips);
        this.decks = List.copyOf(decks);
    }

    /**
     * Calibrated directly to the exact cube-rotated GeckoLib 4.9.3 FK mesh of The Molten World-Breaker
     * ({@code scale = 6.2}, {@code downed_spine}):
     * <ul>
     *   <li>Real two-segment sloped tail ({@code fwd = -43.0 -> -24.0 -> -7.5}, {@code Y = 0.25 -> 1.85 -> 5.60})
     *       tightly matching his real tail width &amp; height without floating above it!</li>
     *   <li>Real right &amp; left wings (wrist knuckle {@code ±29.0, Y=0.25} -> elbow {@code ±12.0, Y=5.60} -> shoulder
     *       {@code ±3.6, Y=7.05} + trailing membrane web) so every step matches the visible dragon wing!</li>
     *   <li>Exact-width dorsal spine decks ({@code pelvis/torso ±3.45, Y=5.55..6.45}; {@code chest ±3.95, Y=6.45..7.65}).</li>
     * </ul>
     */
    public static final ColossusSurfacePhysics WORLD_BREAKER_DOWNED = new ColossusSurfacePhysics(
            List.of(
                    // Tail segment 1: spear tip (-43, Y=0.25) -> mid-tail (-24, Y=1.85)
                    new SlopedStrip(-43.0, 0.0, 0.25, 2.2, -24.0, 0.0, 1.85, 1.35, 1.2),
                    // Tail segment 2: mid-tail (-24, Y=1.85) -> pelvis base (-7.5, Y=6.15)
                    new SlopedStrip(-24.0, 0.0, 1.85, 1.35, -7.5, 0.0, 6.15, 2.8, 1.2),
                    // Right Wing outer spar: wrist (+29, Y=0.25) -> elbow (+12, Y=5.60)
                    new SlopedStrip(1.6, 29.0, 0.25, 2.5, 1.5, 12.0, 5.60, 3.0, 1.6),
                    // Right Wing inner shoulder: elbow (+12, Y=5.60) -> chest shoulder (+3.6, Y=7.45)
                    new SlopedStrip(1.5, 12.0, 5.60, 3.6, 2.2, 3.6, 7.45, 3.8, 1.4),
                    // Right Wing trailing membrane web
                    new SlopedStrip(-15.0, 22.0, 1.20, 4.2, -4.0, 10.5, 5.20, 3.6, 1.2),
                    // Left Wing exact mirror
                    new SlopedStrip(1.6, -29.0, 0.25, 2.5, 1.5, -12.0, 5.60, 3.0, 1.6),
                    new SlopedStrip(1.5, -12.0, 5.60, 3.6, 2.2, -3.6, 7.45, 3.8, 1.4),
                    new SlopedStrip(-15.0, -22.0, 1.20, 4.2, -4.0, -10.5, 5.20, 3.6, 1.2),
                    // Neck and head, laid on the downed_spine FK top (+0.25..0.5): without them a rider who walked
                    // past the chest at fwd 10.2 dropped through the visible neck onto the ground.
                    new SlopedStrip(9.8, 0.0, 8.30, 2.3, 13.7, 0.0, 8.45, 2.0, 0.0),
                    new SlopedStrip(13.7, 0.0, 7.68, 2.0, 16.6, 0.0, 7.50, 1.8, 0.0),
                    new SlopedStrip(16.6, 0.0, 6.98, 1.5, 19.0, 0.0, 6.85, 1.3, 0.0),
                    new SlopedStrip(19.0, 0.0, 6.85, 1.3, 22.0, 0.0, 5.75, 1.0, 0.0)
            ),
            List.of(
                    // Exact pelvis-to-torso dorsal scales (width ±3.55, Y 6.15 -> 7.05)
                    new SlopedDeck(-10.8, -1.5, -3.55, 3.55, 6.15, 7.05),
                    // Exact torso-to-chest dorsal scales (width ±4.05, Y 7.05 -> 8.25, extended front lip to 10.2 for dodge rolls)
                    new SlopedDeck(-1.5, 10.2, -4.05, 4.05, 7.05, 8.35)
            )
    );

    /**
     * Calibrated directly to the exact cube-rotated FK of {@code sky_ride_fly} ({@code scale = 6.2}):
     * flush spine ({@code Y = 5.55..7.75}), tail bridge ({@code Y = 2.20..5.55}), and upward-swept dihedral wings
     * ({@code Y = 6.45 -> 8.40 -> 10.80}) putting riders right at the base of both 3D Wing-Pin Locks!
     */
    public static final ColossusSurfacePhysics WORLD_BREAKER_SKY_RIDE = new ColossusSurfacePhysics(
            List.of(
                    // Tail bridge in flight matching exact tail_4..1 FK
                    new SlopedStrip(-25.0, 0.0, 2.20, 1.6, -10.0, 0.0, 5.55, 2.5, 0.0),
                    // Right Wing dihedral sweep (inner shoulder -> Wing-Pin at ±9.0 -> outer wing)
                    new SlopedStrip(0.5, 3.6, 6.45, 4.2, 1.8, 13.5, 8.40, 4.2, 0.0),
                    new SlopedStrip(1.8, 13.5, 8.40, 4.0, 2.2, 23.0, 10.80, 3.6, 0.0),
                    // Left Wing dihedral mirror
                    new SlopedStrip(0.5, -3.6, 6.45, 4.2, 1.8, -13.5, 8.40, 4.2, 0.0),
                    new SlopedStrip(1.8, -13.5, 8.40, 4.0, 2.2, -23.0, 10.80, 3.6, 0.0),
                    // Neck and head on the sky_ride_fly FK top, so a rider who walks forward stays on the dragon
                    // instead of stepping off 25 blocks above the ground.
                    new SlopedStrip(9.0, 0.0, 7.75, 2.3, 12.6, 0.0, 8.95, 2.0, 0.0),
                    new SlopedStrip(12.6, 0.0, 8.90, 2.0, 15.6, 0.0, 9.35, 1.8, 0.0),
                    new SlopedStrip(15.6, 0.0, 9.35, 1.8, 18.6, 0.0, 8.50, 1.4, 0.0),
                    new SlopedStrip(18.6, 0.0, 8.50, 1.4, 21.6, 0.0, 7.65, 1.0, 0.0)
            ),
            List.of(
                    // Exact sky_ride_fly pelvis/torso & chest spine decks
                    new SlopedDeck(-10.8, -1.5, -3.45, 3.45, 5.55, 6.60),
                    new SlopedDeck(-1.5, 9.2, -4.00, 4.00, 6.60, 7.75)
            )
    );

    /**
     * Calibrated directly to the exact cube-rotated standing {@code idle} FK of The Molten World-Breaker:
     * exact-width upright pelvis/torso/chest scales ({@code Y = 12.55..14.75}, {@code ±3.45..±4.05}), tight inner
     * wing shoulder roots ({@code ±3.9..±6.8}), and a 3-segment curved tail ramp tracking his ACTUAL curving standing
     * tail texture ({@code right = -14.0 -> -7.2 -> -2.2 -> 0.0}) instead of empty air straight behind him!
     */
    public static final ColossusSurfacePhysics WORLD_BREAKER_UPRIGHT = new ColossusSurfacePhysics(
            List.of(
                    // 3-segment curved standing tail ramp tightly matching real idle tail_6..tail_1 texture!
                    new SlopedStrip(-36.0, -14.0, 0.20, 2.0, -25.5, -7.2, 5.40, 1.9, 1.2),
                    new SlopedStrip(-25.5, -7.2, 5.40, 1.9, -17.5, -2.2, 9.25, 2.0, 1.2),
                    new SlopedStrip(-17.5, -2.2, 9.25, 2.0, -9.5, 0.0, 12.55, 2.8, 1.2)
            ),
            List.of(
                    // Exact standing pelvis-to-torso scales (width ±3.45, Y 12.55 -> 13.55)
                    new SlopedDeck(-11.0, -1.5, -3.45, 3.45, 12.55, 13.55),
                    // Exact standing torso-to-chest scales (width ±4.05, Y 13.55 -> 14.75)
                    new SlopedDeck(-1.5, 9.2, -4.05, 4.05, 13.55, 14.75),
                    // Tight inner wing-shoulder root ledges (no floating invisible wing decks in empty air!)
                    new SlopedDeck(-1.2, 6.4, 3.9, 6.8, 13.80, 14.30),
                    new SlopedDeck(-1.2, 6.4, -6.8, -3.9, 13.80, 14.30)
            )
    );

    /** Samples the highest continuous walkable local Y at boss-local {@code (localFwd, localRight)}, or {@code NaN}. */
    public double sampleLocalY(double localFwd, double localRight) {
        double best = Double.NaN;
        for (SlopedStrip s : strips) {
            double y = s.sampleY(localFwd, localRight);
            if (!Double.isNaN(y) && (Double.isNaN(best) || y > best)) {
                best = y;
            }
        }
        for (SlopedDeck d : decks) {
            double y = d.sampleY(localFwd, localRight);
            if (!Double.isNaN(y) && (Double.isNaN(best) || y > best)) {
                best = y;
            }
        }
        return best;
    }

    /** Samples world-space walkable surface Y for {@code boss} at world {@code (wx, wz)}, or {@code NaN} if off-body. */
    public static double sampleWorldSurfaceY(LdMob boss, double wx, double wz) {
        return sampleWorldSurfaceY(boss, wx, wz, false);
    }

    /**
     * Samples world-space walkable surface Y for {@code boss} at world {@code (wx, wz)}.
     * When {@code allowClosedUprightBack} is {@code true}, also samples {@link #WORLD_BREAKER_UPRIGHT} while the
     * dragon stands grounded with closed vents so players ALREADY atop his back never fall through his model and can
     * jump off or walk down his tail cleanly on their own!
     */
    public static double sampleWorldSurfaceY(LdMob boss, double wx, double wz, boolean allowClosedUprightBack) {
        ColossusSurfacePhysics surface;
        if (boss.isSkyRideActive()) {
            surface = WORLD_BREAKER_SKY_RIDE;
        } else if (boss.isSpineDowned()) {
            surface = WORLD_BREAKER_DOWNED;
        } else if (!boss.combat().flightControlActive()
                && (boss.isUprightBackWalkable() || allowClosedUprightBack)) {
            surface = WORLD_BREAKER_UPRIGHT;
        } else {
            surface = null;
        }
        if (surface == null) {
            return Double.NaN;
        }
        double dx = wx - boss.getX();
        double dz = wz - boss.getZ();
        double rad = Math.toRadians(boss.yBodyRot);
        double sin = Math.sin(rad);
        double cos = Math.cos(rad);
        // Exact inverse of HitboxPart.worldPos: forward = (-sin, cos), right = (-cos, -sin)
        double localFwd = dx * (-sin) + dz * cos;
        double localRight = dx * (-cos) + dz * (-sin);
        double localY = surface.sampleLocalY(localFwd, localRight);
        // Solid walkable collision over intact 3D Spine Plates & Upright Dorsal Vents so players NEVER clip inside them!
        if (!Double.isNaN(localY)) {
            List<SolidMound> mounds = surface == WORLD_BREAKER_DOWNED ? DOWNED_SPINE_MOUNDS
                    : (surface == WORLD_BREAKER_SKY_RIDE ? SKY_SPINE_MOUNDS
                    : (boss.uprightBackState() == WorldBreakerEncounter.BACK_UPRIGHT_VENTS ? UPRIGHT_VENT_MOUNDS : List.of()));
            for (SolidMound mound : mounds) {
                if (boss.armorNodeHealthPct(mound.armorSlot()) > 0) {
                    double my = mound.sampleY(localFwd, localRight, localY);
                    if (!Double.isNaN(my) && my > localY) {
                        localY = my;
                    }
                }
            }
        }
        return Double.isNaN(localY) ? Double.NaN : (boss.getY() + localY);
    }

    /**
     * Called on BOTH client and server at the tail of {@link Entity#move} for living players: resolves true continuous
     * sloped mesh climbing on the downed dragon, upright standing back/tail riding &amp; voluntary descent (never
     * tossing or dropping riders through his body when a top phase ends!), AND silky-smooth riding during Sky-Ride!
     */
    public static void resolveAfterMove(Entity entity, Vec3 requestedMovement) {
        boolean isRiderPlayer = entity instanceof Player player && !player.isSpectator() && !player.getAbilities().flying;
        boolean isSpineAdd = entity instanceof EmberPyromancerEntity && entity.isAlive();
        if (!isRiderPlayer && !isSpineAdd) {
            return;
        }
        if (entity.level() == null) {
            return;
        }
        long now = entity.level().getGameTime();
        if (captureOnColossus(entity, requestedMovement, isRiderPlayer)) {
            supported(entity).put(entity, now);
            return;
        }
        // Whoever steps, jumps or slides off the dragon lands without fall damage: the fight never punishes leaving
        // the back. Resetting every tick of the drop (server and client alike) keeps the landing at zero distance.
        // The window ends on time only: on the server a falling rider can brush a wing hitbox for a tick and read as
        // "on the ground" in mid-air, which must not cancel the grace for the rest of a 25-block drop.
        Long last = supported(entity).get(entity);
        if (last != null) {
            if (withinFallGrace(last, now)) {
                entity.resetFallDistance();
            } else {
                supported(entity).remove(entity);
            }
        }
    }

    /** How long after leaving a dragon surface a fall still does no damage (5 s covers the 27-block sky-ride drop). */
    public static final int FALL_GRACE_TICKS = 100;

    // One map per logical side: Entity.equals compares ids, so in singleplayer the client's player and the server's
    // player are the same key, and the client's slightly late clock would read the server's mark as "in the future"
    // and drop it, which silently cancelled the grace on the server where fall damage is dealt.
    private static final Map<Entity, Long> SERVER_SUPPORTED = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Entity, Long> CLIENT_SUPPORTED = Collections.synchronizedMap(new WeakHashMap<>());

    private static Map<Entity, Long> supported(Entity entity) {
        return entity.level().isClientSide() ? CLIENT_SUPPORTED : SERVER_SUPPORTED;
    }

    /** Records that {@code entity} stands on a dragon surface now, opening its fall-damage grace from this tick. */
    public static void markSupported(Entity entity) {
        if (entity.level() != null) {
            supported(entity).put(entity, entity.level().getGameTime());
        }
    }

    /** {@code true} while {@code entity} left a dragon surface less than {@link #FALL_GRACE_TICKS} ago. */
    public static boolean inFallGrace(Entity entity) {
        Long last = entity.level() == null ? null : supported(entity).get(entity);
        return last != null && withinFallGrace(last, entity.level().getGameTime());
    }

    /** {@code true} while a fall that began {@code now - lastSupported} ticks after leaving the dragon is forgiven. */
    public static boolean withinFallGrace(long lastSupported, long now) {
        long since = now - lastSupported;
        return since >= 0 && since <= FALL_GRACE_TICKS;
    }

    private static boolean captureOnColossus(Entity entity, Vec3 requestedMovement, boolean isRiderPlayer) {
        AABB box = entity.getBoundingBox().inflate(SEARCH_RADIUS, 36.0, SEARCH_RADIUS);
        List<LdMob> bosses = entity.level().getEntitiesOfClass(LdMob.class, box,
                mob -> mob.isAlive() && !mob.isDeadOrDying()
                        && mob.declaration().render().deathwingEncounter()
                        && (mob.isSpineDowned() || mob.isSkyRideActive() || !mob.combat().flightControlActive()));
        if (bosses.isEmpty()) {
            return false;
        }

        // Intentional jump: let player spring upward cleanly off the dragon's back!
        boolean jumping = isRiderPlayer && requestedMovement.y > 0.14 && entity.getDeltaMovement().y > 0.14;
        double px = entity.getX();
        double py = entity.getY();
        double pz = entity.getZ();

        for (LdMob boss : bosses) {
            boolean skyRide = boss.isSkyRideActive();
            boolean downed = boss.isSpineDowned();
            boolean uprightOpen = !skyRide && !downed && boss.isUprightBackWalkable();
            // When standing upright with closed back vents, NEVER capture players walking on the ground —
            // ONLY keep players ALREADY elevated on his back or descending down his tail supported until they jump off!
            boolean closedUprightRider = !skyRide && !downed && !uprightOpen && py > boss.getY() + 1.35;
            if (!skyRide && !downed && !uprightOpen && !closedUprightRider) {
                continue;
            }
            double surfaceY = sampleWorldSurfaceY(boss, px, pz, closedUprightRider);
            if (Double.isNaN(surfaceY)) {
                continue;
            }
            boolean upright = uprightOpen || closedUprightRider;
            // Capture band:
            // - Sky-Ride: wide vertical tolerance (-2.6 .. +1.25) so rising/descending wings NEVER drop riders!
            // - Closed Upright Back: tight capture ONLY for riders already on or descending his back/tail (-2.15 on high deck, -1.15 descending tail)
            // - Open Upright Back & Tail: generous deck cling (-2.25 .. +1.15) on high deck + natural climb up tail (-1.65)
            // - Grounded Spine: natural climb step-up up to 1.65 blocks below surface + gentle step-down cling (0.55).
            double minCapture = skyRide ? (surfaceY - 2.60)
                    : (closedUprightRider
                    ? (py > boss.getY() + 8.5 ? (surfaceY - 2.25) : (surfaceY - 1.25))
                    : (upright && py > boss.getY() + 8.5 ? (surfaceY - 2.35) : (surfaceY - 2.15)));
            double maxCapture = skyRide ? (surfaceY + 1.25)
                    : (upright ? (surfaceY + 1.20) : (surfaceY + 0.90));
            if (py < minCapture || py > maxCapture) {
                continue;
            }
            // Standing on him counts as support even on a tick read as a jump: on the server, riding up with the
            // rising sky deck looks exactly like a jump, and a real jump off the back deserves the landing grace too.
            markSupported(entity);
            if (jumping && py >= surfaceY - 0.10) {
                continue;
            }
            double targetY = skyRide ? surfaceY : Math.min(surfaceY, py + 0.95);
            entity.setPos(px, targetY, pz);
            Vec3 dm = entity.getDeltaMovement();
            if (dm.y < 0.0) {
                entity.setDeltaMovement(dm.x, 0.0, dm.z);
            }
            entity.setOnGround(true);
            entity.resetFallDistance();
            return true;
        }
        return false;
    }
}
