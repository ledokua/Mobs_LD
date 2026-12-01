package net.ledok.mobs_ld.client.vfx;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Read-only client terrain & environment sampler for vanilla-Minecraft block VFX.
 *
 * <p>Lets block-based attacks hug stairs, slabs, and slopes, sample the actual underfoot {@link BlockState} for
 * matching debris, stop cleanly against solid walls, and react visually to water — without ever modifying any block.
 */
final class WorldTerrainProbe {
    private WorldTerrainProbe() {
    }

    /** Converts a local VFX point (after {@code -yawDeg} Y rotation) into world coordinates. */
    static Vec3 toWorld(double originX, double originY, double originZ, float yawDeg, float localX, float localZ) {
        float rad = yawDeg * (float) (Math.PI / 180.0);
        float cos = Mth.cos(rad);
        float sin = Mth.sin(rad);
        // Matches PoseStack.mulPose(Axis.YP.rotationDegrees(-yawDeg))
        double wx = originX + localX * cos - localZ * sin;
        double wz = originZ + localX * sin + localZ * cos;
        return new Vec3(wx, originY, wz);
    }

    /**
     * Vertical offset from {@code originY} to the actual terrain/fluid surface at local {@code (localX, localZ)}.
     * Clamped safely so overhanging roofs or deep cliffs never warp effects wildly.
     */
    static float surfaceOffsetY(ClientLevel world, double originX, double originY, double originZ,
                                float yawDeg, float localX, float localZ) {
        if (world == null) {
            return 0.0F;
        }
        Vec3 wp = toWorld(originX, originY, originZ, yawDeg, localX, localZ);
        int bx = Mth.floor(wp.x);
        int bz = Mth.floor(wp.z);
        int startY = Mth.floor(originY) + 2;
        int endY = Mth.floor(originY) - 3;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(bx, startY, bz);

        for (int y = startY; y >= endY; y--) {
            pos.setY(y);
            BlockState state = world.getBlockState(pos);
            VoxelShape shape = state.getCollisionShape(world, pos);
            if (!shape.isEmpty()) {
                double top = y + shape.max(Direction.Axis.Y);
                if (top <= originY + 2.15) {
                    return Mth.clamp((float) (top - originY), -2.5F, 2.0F);
                }
                continue;
            }
            FluidState fluid = world.getFluidState(pos);
            if (!fluid.isEmpty()) {
                double top = y + fluid.getHeight(world, pos);
                return Mth.clamp((float) (top - originY), -2.5F, 2.0F);
            }
        }
        return 0.0F;
    }

    /**
     * Samples the actual renderable solid {@link BlockState} directly underfoot at world {@code (wx, wy, wz)},
     * falling back cleanly to {@code fallback} over air, fluids, or invisible blocks. Never modifies any block.
     */
    static BlockState groundStateAt(ClientLevel world, double wx, double wy, double wz, BlockState fallback) {
        if (world == null) {
            return fallback;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(Mth.floor(wx), Mth.floor(wy - 0.15), Mth.floor(wz));
        for (int i = 0; i < 3; i++) {
            BlockState state = world.getBlockState(pos);
            if (!state.isAir()
                    && state.getRenderShape() == RenderShape.MODEL
                    && !state.getCollisionShape(world, pos).isEmpty()) {
                return state;
            }
            pos.move(Direction.DOWN);
        }
        return fallback;
    }

    /** Convenience overload sampling the real ground block at a local VFX point. */
    static BlockState localGroundState(ClientLevel world, SpellVfxInstance e, float localX, float localZ,
                                       float surfOffsetY, BlockState fallback) {
        if (world == null) {
            return fallback;
        }
        Vec3 wp = toWorld(e.x, e.y + surfOffsetY, e.z, e.yaw, localX, localZ);
        return groundStateAt(world, wp.x, wp.y, wp.z, fallback);
    }

    /** True if water sits at or directly beneath local {@code (localX, localZ)}. */
    static boolean isWaterAt(ClientLevel world, SpellVfxInstance e, float localX, float localZ, float surfOffsetY) {
        if (world == null) {
            return false;
        }
        Vec3 wp = toWorld(e.x, e.y + surfOffsetY, e.z, e.yaw, localX, localZ);
        BlockPos pos = BlockPos.containing(wp.x, wp.y - 0.1, wp.z);
        if (world.getFluidState(pos).is(FluidTags.WATER)) {
            return true;
        }
        return world.getFluidState(pos.above()).is(FluidTags.WATER);
    }

    /**
     * Clips a forward lane from {@code (e.x, e.y + 0.85, e.z)} along {@code e.yaw} against solid walls so waves,
     * spikes, and snowplows stop naturally against pillars and dungeon walls instead of poking through them.
     */
    static float clippedLaneLength(ClientLevel world, SpellVfxInstance e, float requestedLength) {
        return clippedLaneLength(world, e.x, e.y, e.z, e.yaw, requestedLength);
    }

    /** Overload allowing arbitrary ray headings (used for multi-ray frost triads). */
    static float clippedLaneLength(ClientLevel world, double originX, double originY, double originZ,
                                   float yawDeg, float requestedLength) {
        if (world == null || requestedLength <= 1.0F) {
            return requestedLength;
        }
        Vec3 start = new Vec3(originX, originY + 0.85, originZ);
        Vec3 end = toWorld(originX, originY + 0.85, originZ, yawDeg, 0.0F, requestedLength);
        BlockHitResult hit = world.clip(new ClipContext(start, end, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, CollisionContext.empty()));
        if (hit.getType() != HitResult.Type.MISS) {
            double dist = Math.hypot(hit.getLocation().x - originX, hit.getLocation().z - originZ);
            return Math.max(1.0F, Math.min(requestedLength, (float) dist));
        }
        return requestedLength;
    }
}
