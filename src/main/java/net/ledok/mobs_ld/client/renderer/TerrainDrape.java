package net.ledok.mobs_ld.client.renderer;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The floor under a telegraph, so it can be laid on the terrain instead of one flat sheet: for any point of the zone,
 * the height of the surface a player would stand on there, relative to the zone's own floor (its origin), if that
 * surface lies inside the hit's height band (the band the hit test uses on the server); none otherwise, so floors the
 * hit cannot reach stay bare. Stairs, slabs and other partial blocks count by their exact collision box at that point,
 * fluids by their surface. A surface with something solid right on top of it (inside a wall, under a block) is
 * skipped and the scan goes on below it, so a floor under an overhang is still found.
 *
 * <p>Sampled from the client's own blocks on the zone's pixel grid ({@value #CELL} blocks, coarser for big zones),
 * lazily, once per spot for the zone's life (a telegraph lasts a second or two; terrain changes in that time are not
 * followed). At most {@value #SAMPLES_PER_FRAME} new spots are sampled per frame: a big zone's first frames show the
 * rest flat at its origin's floor while the scan catches up, instead of one long frame (audit M6). One drape serves
 * every entity of a zone (its preview and its fill) through {@link #shared}.
 */
final class TerrainDrape {
    /** Grid step of the samples, the renderer's pixel size. */
    static final float CELL = 0.25F;
    /** New spots sampled per {@link #beginFrame} at most; the others draw flat until their turn. */
    static final int SAMPLES_PER_FRAME = 4096;
    /** Drapes kept for {@link #shared}: enough for every zone of a busy fight; older ones are sampled again. */
    private static final int SHARED = 32;
    private static final java.util.ArrayDeque<TerrainDrape> RECENT = new java.util.ArrayDeque<>();
    private static final float UNKNOWN = Float.MAX_VALUE;
    private static final double EPSILON = 1.0e-3;

    private final Level level;
    private final double originX;
    private final double originZ;
    private final double ground;
    private final double up;
    private final double down;
    private final float cell;
    private final int half;
    private final float[] cache;
    private int budget = SAMPLES_PER_FRAME;
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

    TerrainDrape(Level level, double originX, double ground, double originZ, double up, double down, double reach) {
        this(level, originX, ground, originZ, up, down, reach, CELL);
    }

    TerrainDrape(Level level, double originX, double ground, double originZ, double up, double down, double reach,
                 float cell) {
        this.level = level;
        this.cell = cell;
        this.originX = originX;
        this.originZ = originZ;
        this.ground = ground;
        this.up = up;
        this.down = down;
        this.half = Mth.ceil((reach + 1.0) / cell);
        this.cache = new float[(2 * half) * (2 * half)];
        java.util.Arrays.fill(cache, UNKNOWN);
    }

    /**
     * The drape for that spot, band and grid: the one another entity of the same zone already sampled (its preview and
     * its fill sit at different lifts over one floor), else a new one. Only drapes of {@code level} are kept.
     */
    static TerrainDrape shared(Level level, double originX, double ground, double originZ, double up, double down,
                               double reach, float cell) {
        RECENT.removeIf(old -> old.level != level);
        for (TerrainDrape old : RECENT) {
            if (old.matches(originX, ground, originZ, up, down) && old.cell == cell && old.half >= Mth.ceil((reach + 1.0) / cell)) {
                return old;
            }
        }
        TerrainDrape fresh = new TerrainDrape(level, originX, ground, originZ, up, down, reach, cell);
        if (RECENT.size() >= SHARED) {
            RECENT.removeFirst();
        }
        RECENT.addLast(fresh);
        return fresh;
    }

    /** Whether this drape was sampled for the same spot and band (a zone that follows its mob moves). */
    boolean matches(double originX, double ground, double originZ, double up, double down) {
        return Math.abs(this.originX - originX) < 1.0e-4 && Math.abs(this.ground - ground) < 1.0e-3
                && Math.abs(this.originZ - originZ) < 1.0e-4 && this.up == up && this.down == down;
    }

    /** A new frame: a fresh sampling budget. */
    void beginFrame() {
        budget = SAMPLES_PER_FRAME;
    }

    /** The floor at {@code dx}/{@code dz} blocks (world axes) from the origin, relative to the origin's floor; NaN = none. */
    float at(float dx, float dz) {
        int ix = Mth.floor(dx / cell) + half;
        int iz = Mth.floor(dz / cell) + half;
        if (ix < 0 || iz < 0 || ix >= 2 * half || iz >= 2 * half) {
            if (budget <= 0) {
                return 0.0F;
            }
            budget--;
            return sample(originX + dx, originZ + dz); // past the cached reach: sampled, not kept
        }
        int index = iz * 2 * half + ix;
        float value = cache[index];
        if (value == UNKNOWN) {
            if (budget <= 0) {
                return 0.0F; // sampled on a later frame
            }
            budget--;
            // The centre of the grid cell, so neighbouring points of one cell agree.
            value = sample(originX + (ix - half + 0.5) * cell, originZ + (iz - half + 0.5) * cell);
            cache[index] = value;
        }
        return value;
    }

    /** Floor at an exact position, for isolated effects that do not use the telegraph's grid. */
    float exactAt(double dx, double dz) {
        return sample(originX + dx, originZ + dz);
    }

    private float sample(double x, double z) {
        double top = ground + up;
        double bottom = ground - down;
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        double fx = x - bx;
        double fz = z - bz;
        for (int y = Mth.floor(top); y >= Mth.floor(bottom) - 1; y--) {
            double surface = surface(bx, y, bz, fx, fz);
            if (Double.isNaN(surface)) {
                continue;
            }
            if (surface > top + EPSILON) {
                continue; // above the band (a wall, a ceiling): someone could only stand on it out of reach
            }
            if (surface < bottom - EPSILON) {
                return Float.NaN; // the first floor down is deeper than the band reaches
            }
            if (covered(bx, bz, fx, fz, surface)) {
                continue; // inside a wall or under a block: nobody stands there
            }
            return (float) (surface - ground);
        }
        return Float.NaN;
    }

    /** The top of block {@code y}'s collision box (or fluid) at that point of the column; NaN = nothing there. */
    private double surface(int bx, int y, int bz, double fx, double fz) {
        cursor.set(bx, y, bz);
        VoxelShape shape = level.getBlockState(cursor).getCollisionShape(level, cursor);
        double best = Double.NaN;
        if (!shape.isEmpty()) {
            for (AABB box : shape.toAabbs()) {
                if (fx >= box.minX && fx <= box.maxX && fz >= box.minZ && fz <= box.maxZ
                        && (Double.isNaN(best) || box.maxY > best)) {
                    best = box.maxY;
                }
            }
        }
        if (!Double.isNaN(best)) {
            return y + best;
        }
        FluidState fluid = level.getFluidState(cursor);
        return fluid.isEmpty() ? Double.NaN : y + fluid.getHeight(level, cursor);
    }

    /** Whether a collision box sits right on top of the surface at that point (the surface is not open to stand on). */
    private boolean covered(int bx, int bz, double fx, double fz, double surface) {
        double probe = surface + 0.05;
        int y = Mth.floor(probe);
        cursor.set(bx, y, bz);
        VoxelShape shape = level.getBlockState(cursor).getCollisionShape(level, cursor);
        if (shape.isEmpty()) {
            return false;
        }
        double local = probe - y;
        for (AABB box : shape.toAabbs()) {
            if (fx >= box.minX && fx <= box.maxX && fz >= box.minZ && fz <= box.maxZ
                    && local >= box.minY && local <= box.maxY) {
                return true;
            }
        }
        return false;
    }
}
