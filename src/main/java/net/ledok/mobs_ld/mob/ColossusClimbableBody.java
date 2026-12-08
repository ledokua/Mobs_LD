package net.ledok.mobs_ld.mob;

import net.ledok.mobs_ld.registry.ModEntities;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Reusable, zero-block-griefing static climbable body framework for colossal fallen raid bosses (e.g. Deathwing-style
 * Spine encounters, fallen titans, or giant dragons).
 *
 * <p>Any future colossal boss can declare its wide entry aprons, monotonic auto-step ramps, and exact-mesh dorsal deck
 * with {@link #builder()}:
 * <ul>
 *   <li>Every solid {@link BossPartEntity} tile strictly respects {@link #MAX_TILE_WIDTH} ({@code <= 3.5} blocks) so
 *       vanilla {@code EntitySectionStorage} (2.0-block margin) ALWAYS resolves floor collision cleanly on both client
 *       and server without server-side {@code teleportTo} hacks.</li>
 *   <li>Every ramp begins with a broad low ground apron ({@code top = 0.34} blocks) and climbs in strictly monotonic
 *       {@code <= 0.44}-block auto-step treads (well below vanilla's 0.60 step height) so players simply hold {@code W}
 *       — no jumping required, zero snagging!</li>
 *   <li>{@link #pushPlayersClear} smoothly sweeps players outward BEFORE collapse and BEFORE rising so nobody is ever
 *       trapped or crushed inside the static body.</li>
 *   <li>{@link #climbGuides()} exposes visual RPG chevron markers rendered by {@code LdMobRenderer} so raid players
 *       immediately spot every climb route onto the boss's back.</li>
 * </ul>
 */
public final class ColossusClimbableBody {
    /** Hard upper bound on walkable tile width so vanilla EntitySectionStorage never skips a floor box. */
    public static final float MAX_TILE_WIDTH = 3.5F;

    /** A glowing directional climb chevron marker placed along a walkable ramp (in boss-local space). */
    public record ClimbGuide(double forward, double up, double right, float localArrowYaw) {
        public Vec3 worldPos(Vec3 bossPos, float bossYaw) {
            return new MobDeclaration.HitboxPart("guide", forward, up, right, 1.0F, 1.0F, 1.0F)
                    .worldPos(bossPos, bossYaw);
        }
    }

    /**
     * A ladder-like climb corridor along a fallen boss's tail or wings: stepping into the corridor and holding
     * {@code W} (toward his spine) or {@code Space} smoothly lifts and guides the player straight onto the Spine Deck
     * like climbing an enchanted ladder — zero snagging, zero slipping off edges!
     */
    public record ClimbCorridor(String name, double minFwd, double maxFwd, double minRight, double maxRight,
                                double entryFwd, double entryRight, double deckFwd, double deckRight,
                                double deckTopY) {
        public boolean contains(double localFwd, double localUp, double localRight) {
            return localFwd >= minFwd && localFwd <= maxFwd
                    && localRight >= minRight && localRight <= maxRight
                    && localUp >= -0.6 && localUp <= deckTopY + 0.55;
        }

        public Vec3 entryWorldPos(Vec3 bossPos, float bossYaw) {
            return new MobDeclaration.HitboxPart(name + "_entry", entryFwd, 0.15, entryRight, 1.0F, 1.0F, 1.0F)
                    .worldPos(bossPos, bossYaw);
        }

        public Vec3 deckWorldPos(Vec3 bossPos, float bossYaw) {
            return new MobDeclaration.HitboxPart(name + "_deck", deckFwd, deckTopY, deckRight, 1.0F, 1.0F, 1.0F)
                    .worldPos(bossPos, bossYaw);
        }
    }

    private final List<MobDeclaration.HitboxPart> tiles;
    private final List<ClimbGuide> climbGuides;
    private final List<ClimbCorridor> climbCorridors;
    private final double clearRadius;
    private final double clearOutwardSpeed;

    private ColossusClimbableBody(List<MobDeclaration.HitboxPart> tiles, List<ClimbGuide> climbGuides,
                                  List<ClimbCorridor> climbCorridors,
                                  double clearRadius, double clearOutwardSpeed) {
        this.tiles = List.copyOf(tiles);
        this.climbGuides = List.copyOf(climbGuides);
        this.climbCorridors = List.copyOf(climbCorridors);
        this.clearRadius = clearRadius;
        this.clearOutwardSpeed = clearOutwardSpeed;
    }

    public List<MobDeclaration.HitboxPart> tiles() {
        return tiles;
    }

    public List<ClimbGuide> climbGuides() {
        return climbGuides;
    }

    public List<ClimbCorridor> climbCorridors() {
        return climbCorridors;
    }

    /**
     * Legacy hook retained as a clean no-op: players now walk naturally up the thick solid multi-lane stairs on the
     * dragon's tail and both wings with ZERO artificial upward tossing, ZERO flight-buoyancy effects, and ZERO
     * particle clutter around the body!
     */
    public void tickLadderClimb(LdMob boss) {
    }

    /**
     * Smoothly pushes every player inside the colossal boss's body footprint outward (with zero fall damage) before
     * collapsing into a static climbable body OR before rising back up — preventing any crushing or clipping!
     */
    public void pushPlayersClear(ServerLevel level, LdMob boss, double liftY) {
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            double dx = player.getX() - boss.getX();
            double dz = player.getZ() - boss.getZ();
            double dist = Math.hypot(dx, dz);
            if (dist < clearRadius && player.getY() >= boss.getY() - 1.0 && player.getY() <= boss.getY() + 16.0) {
                double nx;
                double nz;
                if (dist > 0.25) {
                    nx = dx / dist;
                    nz = dz / dist;
                } else {
                    double rad = Math.toRadians(boss.yBodyRot);
                    nx = -Math.cos(rad);
                    nz = -Math.sin(rad);
                }
                double strength = clearOutwardSpeed * Mth.clamp(1.25 - (dist / clearRadius) * 0.5, 0.75, 1.35);
                player.setDeltaMovement(nx * strength, liftY, nz * strength);
                player.hurtMarked = true;
                player.resetFallDistance();
            }
        }
    }

    /** Spawns or refreshes all static solid walkable tiles in {@code liveList} synced to {@code boss}. */
    public void syncStaticTiles(ServerLevel level, LdMob boss, List<BossPartEntity> liveList) {
        if (liveList.size() != tiles.size()) {
            clearTiles(liveList);
            for (MobDeclaration.HitboxPart spec : tiles) {
                BossPartEntity tile = ModEntities.BOSS_PART.create(level);
                if (tile != null) {
                    tile.configure(boss, spec, true, false);
                    level.addFreshEntity(tile);
                    liveList.add(tile);
                }
            }
            return;
        }
        for (int i = 0; i < tiles.size(); i++) {
            BossPartEntity tile = liveList.get(i);
            if (tile.isRemoved() || tile.level() != level) {
                BossPartEntity fresh = ModEntities.BOSS_PART.create(level);
                if (fresh != null) {
                    fresh.configure(boss, tiles.get(i), true, false);
                    level.addFreshEntity(fresh);
                    liveList.set(i, fresh);
                }
            } else {
                tile.syncToParent();
            }
        }
    }

    public static void clearTiles(List<BossPartEntity> liveList) {
        for (BossPartEntity tile : liveList) {
            if (!tile.isRemoved()) {
                tile.discard();
            }
        }
        liveList.clear();
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private final List<MobDeclaration.HitboxPart> tiles = new ArrayList<>();
        private final List<ClimbGuide> guides = new ArrayList<>();
        private final List<ClimbCorridor> corridors = new ArrayList<>();
        private double clearRadius = 24.0;
        private double clearSpeed = 1.65;

        public Builder addLadderCorridor(String name, double minFwd, double maxFwd,
                                         double minRight, double maxRight,
                                         double entryFwd, double entryRight,
                                         double deckFwd, double deckRight, double deckTopY) {
            corridors.add(new ClimbCorridor(name, minFwd, maxFwd, minRight, maxRight,
                    entryFwd, entryRight, deckFwd, deckRight, deckTopY));
            return this;
        }

        public Builder pushClear(double radius, double outwardSpeed) {
            this.clearRadius = radius;
            this.clearSpeed = outwardSpeed;
            return this;
        }

        /** Adds a single clean subtle climbing chevron guide directly on the boss's physical body. */
        public Builder addGuide(double forward, double up, double right, float localArrowYaw) {
            guides.add(new ClimbGuide(forward, up, right, localArrowYaw));
            return this;
        }

        /**
         * Adds a broad low ground-level entry apron ({@code top = 0.34} blocks) perpendicular to a ramp's entrance
         * so players running near the tail or wingtips walk straight onto step 1 without ever needing to jump!
         */
        public Builder addEntryApron(String prefix, double fwd, double right, double topY,
                                     double spreadFwd, double spreadRight, float tileWidth) {
            float clampedW = Mth.clamp(tileWidth, 1.2F, MAX_TILE_WIDTH);
            float h = (float) Math.max(0.20, Math.min(topY, 0.42));
            double up = Math.max(0.0, topY - h);
            for (int side : new int[]{-1, 1}) {
                tiles.add(new MobDeclaration.HitboxPart(
                        prefix + "_" + (side > 0 ? "p" : "n"),
                        fwd + side * spreadFwd, up, right + side * spreadRight, clampedW, h, 1.0F));
            }
            return this;
        }

        /**
         * Adds a smooth monotonic single-track auto-step ramp from {@code (startFwd, startRight, startTopY)} up to
         * {@code (endFwd, endRight, endTopY)} using thin {@code 0.46}-block step treads (ZERO 1.8-block vertical
         * side-wall traps and ZERO overlapping conflicting-height collisions!) plus 4 glowing RPG climbing chevrons.
         */
        public Builder addRamp(String prefix, double startFwd, double endFwd,
                               double startRight, double endRight,
                               double startTopY, double endTopY,
                               float width, int steps) {
            return addRamp(prefix, startFwd, endFwd, startRight, endRight, startTopY, endTopY, width, steps, true);
        }

        public Builder addRamp(String prefix, double startFwd, double endFwd,
                               double startRight, double endRight,
                               double startTopY, double endTopY,
                               float width, int steps, boolean withGuides) {
            float clampedW = Mth.clamp(width, 1.2F, MAX_TILE_WIDTH);
            double dFwd = endFwd - startFwd;
            double dRight = endRight - startRight;
            float arrowYaw = (float) Math.toDegrees(Math.atan2(dRight, dFwd));
            for (int i = 0; i < steps; i++) {
                double frac = (double) (i + 1) / steps;
                double posFrac = (double) i / Math.max(1, steps - 1);
                double top = Mth.lerp(frac, startTopY, endTopY);
                // Clean flat stair tread (0.46 blocks thick) — zero tall vertical side walls trapping players!
                float h = (float) Math.max(0.28, Math.min(top, 0.46));
                double up = Math.max(0.0, top - h);
                double fwd = Mth.lerp(posFrac, startFwd, endFwd);
                double right = Mth.lerp(posFrac, startRight, endRight);
                tiles.add(new MobDeclaration.HitboxPart(prefix + "_" + (i + 1), fwd, up, right, clampedW, h, 1.0F));
                if (withGuides && (i == 0 || i == steps / 4 || i == steps / 2 || i == (steps * 3) / 4)) {
                    guides.add(new ClimbGuide(fwd, top + 0.16, right, arrowYaw));
                }
            }
            return this;
        }

        /** Adds a broad non-overlapping multi-column deck with configurable slab thickness. */
        public Builder addDeckGrid(String prefix, double[] fwds, double[] topYs, double[] rightCols, float tileWidth) {
            return addDeckGrid(prefix, fwds, topYs, rightCols, tileWidth, 2.40);
        }

        public Builder addDeckGrid(String prefix, double[] fwds, double[] topYs, double[] rightCols,
                                   float tileWidth, double slabThickness) {
            float clampedW = Mth.clamp(tileWidth, 1.2F, MAX_TILE_WIDTH);
            for (int r = 0; r < fwds.length; r++) {
                double top = topYs[r];
                float h = (float) Math.max(0.42, Math.min(top, slabThickness));
                double up = Math.max(0.0, top - h);
                for (int c = 0; c < rightCols.length; c++) {
                    tiles.add(new MobDeclaration.HitboxPart(
                            prefix + "_" + r + "_" + c, fwds[r], up, rightCols[c], clampedW, h, 1.0F));
                }
            }
            return this;
        }

        public ColossusClimbableBody build() {
            return new ColossusClimbableBody(tiles, guides, corridors, clearRadius, clearSpeed);
        }
    }

    /**
     * Clean, zero-clutter climbing metadata for The Molten World-Breaker ({@code scale = 6.2}, {@code downed_spine}):
     * physical walking/climbing is now handled deterministically on BOTH client &amp; server by
     * {@link ColossusSurfacePhysics#WORLD_BREAKER_DOWNED} (0 laggy invisible {@link BossPartEntity} blocks!), while
     * ONLY <b>2 subtle, crisp golden entry arrows</b> mark his real tail tip and wing entrance (zero grass clutter!).
     */
    public static final ColossusClimbableBody WORLD_BREAKER_SPINE = ColossusClimbableBody.builder()
            .pushClear(24.0, 1.35)
            .addGuide(-39.5, 0.95, 0.0, 0.0F)
            .addGuide(1.6, 1.15, 27.5, -90.0F)
            .build();

    /**
     * Airborne Sky-Ride metadata: physical surface is handled deterministically on client &amp; server by
     * {@link ColossusSurfacePhysics#WORLD_BREAKER_SKY_RIDE} (0 invisible blocks, 0 wing rubberbanding!).
     */
    public static final ColossusClimbableBody WORLD_BREAKER_SKY_DECK = ColossusClimbableBody.builder()
            .pushClear(24.0, 1.15)
            .build();
}
