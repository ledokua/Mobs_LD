package net.ledok.mobs_ld.client.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.ledok.mobs_ld.mob.LdMob;
import net.ledok.mobs_ld.network.SpellVfxKind;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * Renders world-lit textured Minecraft blocks for:
 * <ol>
 *   <li>All 4 Snowman mobs ({@link SpellVfxKind#isSnowmanBlocky()}) — 100% pure voxel Minecraft blocks + crisp
 *       pixel-grid ground warnings matching Krampus's vanilla style.</li>
 *   <li>Existing boss & minion VFX ({@link SpellVfxKind#hasVanillaBlockAccent()}) — adds terrain-hugging, wall-aware
 *       real Minecraft blocks (sampled underfoot ground slabs, amber/basalt/magma/copper/sand chunks, frost crusts
 *       over water) so every attack feels grounded in the Minecraft world without ever breaking blocks.</li>
 * </ol>
 */
final class VanillaBlockAccentsRenderer {
    private static final float PIXEL = 0.25F;
    private static final float TAU = (float) (Math.PI * 2.0);
    private static final float[] SPIRE_STEPS = {0.0F, 0.36F, 0.68F, 0.90F, 1.0F};
    private static final float[] SPIRE_WIDTHS = {1.0F, 0.80F, 0.56F, 0.34F};

    private VanillaBlockAccentsRenderer() {
    }

    // =========================================================================
    // Pass 1 (AFTER_TRANSLUCENT): Pixelated voxel ground warnings for Snowmen
    // =========================================================================

    static void renderSnowmanGroundGrid(SpellVfxInstance e, ClientLevel world, Matrix4f m, VertexConsumer out,
                                        boolean inWindup, float wp, float ap, float cm) {
        if (!inWindup && ap > 0.28F) {
            return;
        }
        float alpha = inWindup
                ? (0.24F + 0.54F * easeInQuad(wp)) * cm
                : (1.0F - clamp01(ap / 0.28F)) * 0.68F * cm;
        if (alpha <= 0.01F) {
            return;
        }
        float fill = inWindup ? easeOutQuad(wp) : 1.0F;
        int fillCol = argb(e.primaryColor, 0.28F * alpha);
        int borderCol = argb(e.secondaryColor, 0.80F * alpha);
        int activeFill = inWindup ? fillCol : argb(e.secondaryColor, 0.52F * alpha);

        switch (e.kind) {
            case SNOWMAN_SHOVEL_SLAM, SNOWMAN_BRANCH_ERUPT -> {
                if (isLaneMode(e)) {
                    float len = WorldTerrainProbe.clippedLaneLength(world, e, e.length);
                    drawPixelRect(m, out, Math.max(0.5F, e.width * 0.5F), len, fill, 0.04F, activeFill, borderCol);
                } else if (isConeMode(e)) {
                    drawPixelCone(m, out, e.radius, e.angle, fill, 0.04F, activeFill, borderCol);
                } else {
                    drawPixelRing(m, out, 0.0F, e.radius, fill, 0.04F, activeFill, borderCol);
                }
            }
            case SNOWMAN_ICE_SPIKES -> {
                if (isRaysMode(e)) {
                    int rays = Math.max(2, e.count);
                    float halfW = Math.max(0.45F, e.width * 0.5F);
                    for (int r = 0; r < rays; r++) {
                        float extraDeg = r * (360.0F / rays);
                        float rayYaw = Mth.wrapDegrees(e.yaw + extraDeg);
                        float len = WorldTerrainProbe.clippedLaneLength(world, e.x, e.y, e.z, rayYaw, e.length);
                        Matrix4f rotM = new Matrix4f(m).rotateY((float) Math.toRadians(-extraDeg));
                        drawPixelRect(rotM, out, halfW, len, fill, 0.04F, activeFill, borderCol);
                    }
                } else if (isLaneMode(e)) {
                    float len = WorldTerrainProbe.clippedLaneLength(world, e, e.length);
                    drawPixelRect(m, out, Math.max(0.5F, e.width * 0.5F), len, fill, 0.04F, activeFill, borderCol);
                } else if (isRingMode(e)) {
                    float inner = Math.min(e.width, e.radius * 0.82F);
                    drawPixelRing(m, out, inner, e.radius, fill, 0.04F, activeFill, borderCol);
                } else {
                    drawPixelRing(m, out, 0.0F, e.radius, fill, 0.04F, activeFill, borderCol);
                }
            }
            case SNOWMAN_SNOWBALL_LOB -> {
                drawPixelRing(m, out, 0.0F, e.radius, fill, 0.04F, activeFill, borderCol);
            }
            default -> {
            }
        }
    }

    // =========================================================================
    // Pass 2 (AFTER_ENTITIES): World-lit textured Minecraft blocks
    // =========================================================================

    static void renderBlocks(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose, MultiBufferSource buf,
                             int baseLight, SpellVfxInstance e, float age, float partialTick,
                             boolean inWindup, float wp, float ap, float cm) {
        switch (e.kind) {
            case SNOWMAN_SHOVEL_SLAM -> renderSnowmanShovel(brd, world, pose, buf, baseLight, e, age, inWindup, wp, ap, cm);
            case SNOWMAN_ICE_SPIKES -> renderSnowmanIceSpikes(brd, world, pose, buf, baseLight, e, age, inWindup, wp, ap, cm);
            case SNOWMAN_BRANCH_ERUPT -> renderSnowmanBranchErupt(brd, world, pose, buf, baseLight, e, age, inWindup, wp, ap, cm);
            case SNOWMAN_SNOWBALL_LOB -> renderSnowmanSnowballLob(brd, world, pose, buf, baseLight, e, age, partialTick, inWindup, wp, ap, cm);
            // Upgraded vanilla block accents for all non-vanilla boss/minion effects:
            case AMBER_SPIRE, AMBER_GEODE_TRAP, GROUND_FRACTURE, SHARD_SPRAY, RESONANCE_RING ->
                    renderAmberBlockAccent(brd, world, pose, buf, baseLight, e, age, inWindup, wp, ap, cm);
            case ROOT_TENDRILS, BURROW_MOUND, DRUM_TREMOR, ROLL_TRAIL, CINDER_ERUPTION, RIB_FURNACE ->
                    renderEmberBlockAccent(brd, world, pose, buf, baseLight, e, age, inWindup, wp, ap, cm);
            case METEOR_STRIKE, MAGMA_FISSURES, NOVA_DOME, SHOCKWAVE_RING, FLAME_WAVE, FLAME_PILLAR ->
                    renderMidraBlockAccent(brd, world, pose, buf, baseLight, e, age, inWindup, wp, ap, cm);
            case LIGHTNING_BOLT, THUNDER_SPEAR_DIVE, STORM_NOVA, TEMPEST_CYCLONE, STORM_GALE ->
                    renderStormBlockAccent(brd, world, pose, buf, baseLight, e, age, inWindup, wp, ap, cm);
            case SAND_SWEEP ->
                    renderSandSweepBlocks(brd, world, pose, buf, baseLight, e, age, inWindup, ap, cm);
            default -> {
            }
        }
    }

    // -------------------------------------------------------------------------
    // 1. SNOWMAN_SHOVEL_SLAM — Real underfoot terrain + snow scoop / slam / snowplow
    // -------------------------------------------------------------------------
    private static void renderSnowmanShovel(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose,
                                            MultiBufferSource buf, int light, SpellVfxInstance e, float age,
                                            boolean inWindup, float wp, float ap, float cm) {
        BlockState snow = Blocks.SNOW_BLOCK.defaultBlockState();
        BlockState ground = WorldTerrainProbe.localGroundState(world, e, 0.0F, 0.0F, 0.0F, snow);

        if (isLaneMode(e)) {
            float len = WorldTerrainProbe.clippedLaneLength(world, e, e.length);
            float halfW = Math.max(0.65F, e.width * 0.5F);
            if (inWindup) {
                int pegs = Math.max(3, Math.min(6, Math.round(len / 1.8F)));
                float s = (0.16F + 0.14F * wp) * cm;
                for (int i = 0; i < pegs; i++) {
                    float z = Mth.lerp((i + 0.5F) / pegs, 0.5F, len - 0.4F);
                    float syL = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, -halfW, z);
                    float syR = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, halfW, z);
                    drawBlock(brd, snow, pose, buf, light, -halfW, syL + s * 0.5F, z, s, s, s, 0.0F, 0.0F, 0.0F);
                    drawBlock(brd, snow, pose, buf, light, halfW, syR + s * 0.5F, z, s, s, s, 0.0F, 0.0F, 0.0F);
                }
                return;
            }
            float shrink = (1.0F - easeInQuad(clamp01((ap - 0.60F) / 0.40F))) * cm;
            if (shrink <= 0.05F) {
                return;
            }
            float headZ = len * clamp01(ap * 1.45F);
            int pairs = Math.max(4, Math.min(8, Math.round(len / 1.25F)));
            for (int i = 0; i < pairs; i++) {
                float z = Mth.lerp((i + 0.5F) / pairs, 0.5F, len - 0.35F);
                if (z > headZ) {
                    continue;
                }
                float loc = clamp01((headZ - z) / 2.6F);
                float sz = (0.36F + 0.14F * Math.abs(hashSigned(e.id + i * 11))) * easeOutCubic(loc) * shrink;
                float bx = halfW + 0.18F * easeOutQuad(loc);
                float syL = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, -bx, z);
                float syR = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, bx, z);
                BlockState stL = (i % 2 == 0) ? snow : WorldTerrainProbe.localGroundState(world, e, -bx, z, syL, snow);
                BlockState stR = (i % 2 == 1) ? snow : WorldTerrainProbe.localGroundState(world, e, bx, z, syR, snow);
                drawBlock(brd, stL, pose, buf, light, -bx, syL + sz * 0.45F, z, sz, sz, sz, hashSigned(i * 7) * 20.0F, 0.0F, 14.0F);
                drawBlock(brd, stR, pose, buf, light, bx, syR + sz * 0.45F, z, sz, sz, sz, hashSigned(i * 19) * 20.0F, 0.0F, -14.0F);
            }
            return;
        }

        if (isConeMode(e)) {
            if (inWindup) {
                float s = (0.18F + 0.14F * wp) * cm;
                drawBlock(brd, ground, pose, buf, light, 0.0F, s * 0.45F, 0.85F, s * 1.4F, s * 0.7F, s, 0.0F, 0.0F, 0.0F);
                return;
            }
            float shrink = (1.0F - easeInQuad(clamp01((ap - 0.52F) / 0.48F))) * cm;
            if (shrink <= 0.05F) {
                return;
            }
            float halfRad = (e.angle * 0.5F) * (float) (Math.PI / 180.0);
            int chunks = 9;
            for (int i = 0; i < chunks; i++) {
                float frac = (i / (float) (chunks - 1)) * 2.0F - 1.0F;
                float ang = frac * halfRad * 0.92F;
                float dist = Mth.lerp(easeOutCubic(ap), 0.45F, e.radius * (0.76F + 0.22F * Math.abs(hashSigned(e.id + i * 13))));
                float lx = Mth.sin(ang) * dist;
                float lz = Mth.cos(ang) * dist;
                float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
                float peak = 0.70F + 0.55F * Math.abs(hashSigned(e.id + i * 29));
                float y = sy + Math.max(0.14F, 0.22F + 4.0F * peak * ap * (1.0F - ap));
                float sz = (0.28F + 0.14F * (i % 2)) * shrink;
                BlockState st = (i % 2 == 0) ? snow : WorldTerrainProbe.localGroundState(world, e, lx, lz, sy, ground);
                drawBlock(brd, st, pose, buf, light, lx, y, lz, sz, sz, sz, age * 210.0F + i * 37.0F, age * 250.0F, 0.0F);
            }
            return;
        }

        // Circle overhead shovel slam: heaved terrain ring + snow chunks
        if (inWindup) {
            float s = (0.18F + 0.20F * wp) * cm;
            float jitter = Mth.sin(age * 30.0F) * 0.05F;
            drawBlock(brd, ground, pose, buf, light, jitter, s * 0.38F, -jitter, s * 1.4F, s * 0.65F, s * 1.4F, 15.0F, 0.0F, 0.0F);
            return;
        }
        float shrink = (1.0F - easeInQuad(clamp01((ap - 0.52F) / 0.48F))) * cm;
        if (shrink <= 0.05F) {
            return;
        }
        int pieces = 10;
        for (int i = 0; i < pieces; i++) {
            float ang = i * (TAU / pieces) + hashSigned(e.id + i * 7) * 0.18F;
            float r = Mth.lerp(easeOutCubic(ap), 0.35F, e.radius * 0.90F);
            float lx = Mth.cos(ang) * r;
            float lz = Mth.sin(ang) * r;
            float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
            float peak = 0.65F + 0.55F * (i % 3) * 0.35F;
            float y = sy + Math.max(0.16F, 0.20F + 4.0F * peak * ap * (1.0F - ap));
            float sz = (0.30F + 0.14F * (i % 2)) * shrink;
            BlockState st = (i % 3 == 0) ? snow : WorldTerrainProbe.localGroundState(world, e, lx, lz, sy, ground);
            drawBlock(brd, st, pose, buf, light, lx, y, lz, sz, sz, sz, age * 220.0F + i * 42.0F, age * 190.0F, 0.0F);
        }
        drawWaterFrostCrust(brd, world, pose, buf, light, e, 0.0F, 0.0F, e.radius * 0.65F, shrink);
    }

    // -------------------------------------------------------------------------
    // 2. SNOWMAN_ICE_SPIKES — Terrain-following packed/blue ice lane, glacier ring, or icicle drop
    // -------------------------------------------------------------------------
    private static void renderSnowmanIceSpikes(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose,
                                               MultiBufferSource buf, int light, SpellVfxInstance e, float age,
                                               boolean inWindup, float wp, float ap, float cm) {
        BlockState packed = Blocks.PACKED_ICE.defaultBlockState();
        BlockState blue = Blocks.BLUE_ICE.defaultBlockState();
        BlockState snow = Blocks.SNOW_BLOCK.defaultBlockState();

        if (isRaysMode(e)) {
            int rays = Math.max(2, e.count);
            for (int r = 0; r < rays; r++) {
                float extraDeg = r * (360.0F / rays);
                float rayYaw = Mth.wrapDegrees(e.yaw + extraDeg);
                float len = WorldTerrainProbe.clippedLaneLength(world, e.x, e.y, e.z, rayYaw, e.length);
                int spikes = Math.max(4, Math.min(8, Math.round(len / 1.35F)));
                pose.pushPose();
                pose.mulPose(Axis.YP.rotationDegrees(-extraDeg));
                if (inWindup) {
                    float rise = (0.14F + 0.28F * wp) * cm;
                    for (int i = 0; i < spikes; i++) {
                        float z = Mth.lerp((i + 0.5F) / spikes, 0.8F, Math.max(1.0F, len - 0.4F));
                        float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, rayYaw, 0.0F, z);
                        drawBlock(brd, (i + r) % 2 == 0 ? packed : snow, pose, buf, light,
                                0.0F, sy + rise * 0.5F, z, 0.52F, rise, 0.52F, (i * 23 + r * 40) % 360, 0.0F, 0.0F);
                    }
                } else {
                    float shrink = (1.0F - easeInQuad(clamp01((ap - 0.62F) / 0.38F))) * cm;
                    if (shrink > 0.04F) {
                        float wave = clamp01(ap * 2.5F);
                        for (int i = 0; i < spikes; i++) {
                            float frac = i / (float) Math.max(1, spikes - 1);
                            if (wave < frac * 0.68F) {
                                continue;
                            }
                            float pop = easeOutCubic(clamp01((wave - frac * 0.68F) / 0.32F));
                            float z = Mth.lerp((i + 0.5F) / spikes, 0.8F, Math.max(1.0F, len - 0.4F));
                            float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, rayYaw, 0.0F, z);
                            float tall = e.height * (0.70F + 0.30F * frac) * pop * shrink;
                            drawSteppedSpire(brd, pose, buf, light, 0.0F, sy, z, 0.68F, tall, i * 29.0F + r * 35.0F,
                                    (i + r) % 2 == 0 ? packed : blue, snow);
                        }
                    }
                }
                pose.popPose();
            }
            return;
        }

        if (isLaneMode(e)) {
            float len = WorldTerrainProbe.clippedLaneLength(world, e, e.length);
            int spikes = Math.max(4, Math.min(9, Math.round(len / 1.25F)));
            if (inWindup) {
                float rise = (0.14F + 0.26F * wp) * cm;
                for (int i = 0; i < spikes; i++) {
                    float z = Mth.lerp((i + 0.5F) / spikes, 0.6F, len - 0.4F);
                    float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, 0.0F, z);
                    drawBlock(brd, i % 2 == 0 ? packed : snow, pose, buf, light,
                            0.0F, sy + rise * 0.5F, z, 0.55F, rise, 0.55F, i * 25.0F, 0.0F, 0.0F);
                }
                return;
            }
            float shrink = (1.0F - easeInQuad(clamp01((ap - 0.64F) / 0.36F))) * cm;
            if (shrink <= 0.04F) {
                return;
            }
            float wave = clamp01(ap * 2.4F);
            for (int i = 0; i < spikes; i++) {
                float frac = i / (float) Math.max(1, spikes - 1);
                if (wave < frac * 0.72F) {
                    continue;
                }
                float pop = easeOutCubic(clamp01((wave - frac * 0.72F) / 0.28F));
                float z = Mth.lerp((i + 0.5F) / spikes, 0.6F, len - 0.4F);
                float sx = (i % 2 == 0 ? -0.22F : 0.22F) * Math.min(1.0F, e.width * 0.45F);
                float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, sx, z);
                float tall = e.height * (0.72F + 0.28F * frac) * pop * shrink;
                drawSteppedSpire(brd, pose, buf, light, sx, sy, z, 0.72F, tall, i * 27.0F,
                        i % 2 == 0 ? packed : blue, snow);
                drawWaterFrostCrust(brd, world, pose, buf, light, e, sx, z, 0.65F, pop * shrink);
            }
            return;
        }

        if (isRingMode(e)) {
            float inner = Math.min(e.width, e.radius * 0.82F);
            float midR = (inner + e.radius) * 0.5F;
            int nodes = 10;
            if (inWindup) {
                float h = (0.16F + 0.28F * wp) * cm;
                for (int i = 0; i < nodes; i++) {
                    float ang = i * (TAU / nodes);
                    float lx = Mth.cos(ang) * midR;
                    float lz = Mth.sin(ang) * midR;
                    float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
                    drawBlock(brd, i % 2 == 0 ? packed : blue, pose, buf, light,
                            lx, sy + h * 0.5F, lz, 0.55F, h, 0.55F, ang * 57.3F, 0.0F, 0.0F);
                }
                return;
            }
            float pop = easeOutCubic(clamp01(ap * 4.0F));
            float retreat = ap > 0.62F ? 1.0F - easeInQuad((ap - 0.62F) / 0.38F) : 1.0F;
            float hf = pop * retreat * cm;
            if (hf <= 0.04F) {
                return;
            }
            for (int i = 0; i < nodes; i++) {
                float ang = i * (TAU / nodes) + hashSigned(e.id + i * 11) * 0.12F;
                float r = Mth.lerp(i % 2 == 0 ? 0.38F : 0.72F, inner, e.radius);
                float lx = Mth.cos(ang) * r;
                float lz = Mth.sin(ang) * r;
                float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
                float tall = e.height * (0.78F + 0.26F * (i % 2)) * hf;
                drawSteppedSpire(brd, pose, buf, light, lx, sy, lz, 0.74F, tall, i * 31.0F,
                        i % 3 == 0 ? blue : packed, snow);
                drawWaterFrostCrust(brd, world, pose, buf, light, e, lx, lz, 0.6F, hf);
            }
            return;
        }

        // Targeted overhead Icicle drop onto terrain surface
        float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, 0.0F, 0.0F);
        if (inWindup) {
            float curY = sy + Mth.lerp(easeInQuad(wp), Math.max(3.4F, e.height), 1.25F);
            float shake = Mth.sin(age * 40.0F + e.id) * 0.07F * wp;
            float sc = (0.68F + 0.30F * easeOutQuad(wp)) * cm;
            drawBlock(brd, snow, pose, buf, light, shake, curY + 0.95F * sc, 0.0F, 0.95F * sc, 0.36F * sc, 0.95F * sc, 0.0F, 0.0F, 0.0F);
            drawBlock(brd, packed, pose, buf, light, shake, curY + 0.50F * sc, 0.0F, 0.72F * sc, 0.56F * sc, 0.72F * sc, 20.0F, 0.0F, 0.0F);
            drawBlock(brd, blue, pose, buf, light, shake, curY + 0.05F * sc, 0.0F, 0.40F * sc, 0.46F * sc, 0.40F * sc, 45.0F, 0.0F, 0.0F);
            return;
        }
        float shrink = (1.0F - easeInQuad(clamp01((ap - 0.50F) / 0.50F))) * cm;
        if (shrink <= 0.05F) {
            return;
        }
        drawBlock(brd, packed, pose, buf, light, 0.0F, sy + 0.35F * shrink, 0.0F, 0.80F * shrink, 0.70F * shrink, 0.80F * shrink, 18.0F, 0.0F, 0.0F);
        drawWaterFrostCrust(brd, world, pose, buf, light, e, 0.0F, 0.0F, e.radius * 0.75F, shrink);
        for (int i = 0; i < 8; i++) {
            float ang = i * (TAU / 8.0F) + hashSigned(e.id + i * 13) * 0.22F;
            float d = Mth.lerp(easeOutCubic(ap), 0.3F, e.radius * 0.92F);
            float lx = Mth.cos(ang) * d;
            float lz = Mth.sin(ang) * d;
            float lsy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
            float y = lsy + Math.max(0.14F, 0.20F + 3.4F * (0.65F + 0.35F * (i % 2)) * ap * (1.0F - ap));
            float sz = (0.26F + 0.12F * (i % 2)) * shrink;
            drawBlock(brd, i % 2 == 0 ? blue : packed, pose, buf, light, lx, y, lz, sz, sz, sz,
                    age * 240.0F + i * 40.0F, age * 210.0F, 0.0F);
        }
    }

    // -------------------------------------------------------------------------
    // 3. SNOWMAN_BRANCH_ERUPT — Spruce logs, holly leaves, red berries & real ground blocks
    // -------------------------------------------------------------------------
    private static void renderSnowmanBranchErupt(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose,
                                                 MultiBufferSource buf, int light, SpellVfxInstance e, float age,
                                                 boolean inWindup, float wp, float ap, float cm) {
        BlockState log = Blocks.SPRUCE_LOG.defaultBlockState();
        BlockState leaves = Blocks.SPRUCE_LEAVES.defaultBlockState();
        BlockState berry = Blocks.RED_WOOL.defaultBlockState();
        BlockState ground = WorldTerrainProbe.localGroundState(world, e, 0.0F, 0.0F, 0.0F, Blocks.PODZOL.defaultBlockState());

        if (isLaneMode(e)) {
            float len = WorldTerrainProbe.clippedLaneLength(world, e, e.length);
            float halfW = Math.max(0.55F, e.width * 0.5F);
            boolean hedgeWall = e.length >= 5.0F;
            int posts = Math.max(4, Math.min(9, Math.round(len / (hedgeWall ? 0.95F : 0.85F))));
            if (inWindup) {
                float rise = (0.14F + 0.28F * wp) * cm;
                for (int i = 0; i < posts; i++) {
                    float z = Mth.lerp((i + 0.5F) / posts, 0.4F, Math.max(0.6F, len - 0.35F));
                    float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, 0.0F, z);
                    BlockState g = WorldTerrainProbe.localGroundState(world, e, 0.0F, z, sy, ground);
                    drawBlock(brd, i % 2 == 0 ? log : g, pose, buf, light,
                            0.0F, sy + rise * 0.5F, z, 0.48F, rise, 0.48F, i * 24.0F, 0.0F, 0.0F);
                }
                return;
            }
            float pop = easeOutCubic(clamp01(ap * 4.2F));
            float retreat = ap > 0.60F ? 1.0F - easeInQuad((ap - 0.60F) / 0.40F) : 1.0F;
            float hf = pop * retreat * cm;
            if (hf <= 0.04F) {
                return;
            }
            if (hedgeWall) {
                // Perpendicular spruce-log, spruce-leaf & holly-berry hedge fence rising cleanly across the lane!
                for (int i = 0; i < posts; i++) {
                    float z = Mth.lerp((i + 0.5F) / posts, 0.35F, Math.max(0.6F, len - 0.35F));
                    float sx = ((i % 2 == 0) ? -0.18F : 0.18F) * halfW;
                    float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, sx, z);
                    float tall = e.height * (0.76F + 0.24F * (i % 2)) * hf;
                    drawSteppedSpire(brd, pose, buf, light, sx, sy, z, 0.62F, tall, i * 32.0F, log, leaves);
                    drawBlock(brd, leaves, pose, buf, light, -sx * 1.1F, sy + 0.55F * hf, z,
                            0.52F * hf, 0.62F * hf, 0.52F * hf, i * 19.0F, 0.0F, 0.0F);
                    if (i % 2 == 0) {
                        drawBlock(brd, berry, pose, buf, light, 0.0F, sy + 0.72F * hf, z,
                                0.22F * hf, 0.22F * hf, 0.22F * hf, 0.0F, 0.0F, 0.0F);
                    }
                }
            } else {
                // Short forward/flank branch whip lash: surging spruce limbs & leaves
                float reachZ = len * clamp01(ap * 2.2F);
                for (int i = 0; i < posts; i++) {
                    float z = Mth.lerp((i + 0.5F) / posts, 0.35F, Math.max(0.6F, len - 0.25F));
                    if (z > reachZ) {
                        continue;
                    }
                    float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, 0.0F, z);
                    float tall = e.height * (0.72F + 0.28F * (i / (float) Math.max(1, posts - 1))) * hf;
                    drawSteppedSpire(brd, pose, buf, light, 0.0F, sy, z, 0.52F, tall, i * 28.0F, log, leaves);
                }
            }
            return;
        }

        if (isConeMode(e)) {
            if (inWindup) {
                float s = (0.16F + 0.14F * wp) * cm;
                drawBlock(brd, log, pose, buf, light, -0.55F, s * 0.6F, 0.9F, s, s * 1.5F, s, 0.0F, 0.0F, 22.0F);
                drawBlock(brd, log, pose, buf, light, 0.55F, s * 0.6F, 0.9F, s, s * 1.5F, s, 0.0F, 0.0F, -22.0F);
                return;
            }
            float shrink = (1.0F - easeInQuad(clamp01((ap - 0.50F) / 0.50F))) * cm;
            if (shrink <= 0.05F) {
                return;
            }
            float halfRad = (e.angle * 0.5F) * (float) (Math.PI / 180.0);
            for (int i = 0; i < 9; i++) {
                float frac = (i / 8.0F) * 2.0F - 1.0F;
                float ang = frac * halfRad * 0.92F;
                float dist = Mth.lerp(easeOutCubic(ap), 0.55F, e.radius * (0.76F + 0.22F * (i % 2)));
                float lx = Mth.sin(ang) * dist;
                float lz = Mth.cos(ang) * dist;
                float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
                float y = sy + Math.max(0.18F, 0.35F + 3.0F * (0.55F + 0.35F * (i % 3) * 0.3F) * ap * (1.0F - ap));
                BlockState st = switch (i % 4) {
                    case 0, 1 -> log;
                    case 2 -> leaves;
                    default -> WorldTerrainProbe.localGroundState(world, e, lx, lz, sy, ground);
                };
                float sz = (i % 4 < 2 ? 0.24F : 0.30F) * shrink;
                float lenZ = (i % 4 < 2) ? sz * 2.3F : sz;
                drawBlock(brd, st, pose, buf, light, lx, y, lz, sz, sz, lenZ, age * 210.0F + i * 35.0F, age * 180.0F, 0.0F);
            }
            return;
        }

        // Circle spruce-root snare eruption: jagged spruce root spires + holly leaves + red berries + underfoot earth!
        int roots = 6;
        if (inWindup) {
            float rise = (0.14F + 0.30F * wp) * cm;
            for (int i = 0; i < roots; i++) {
                float ang = i * (TAU / roots);
                float r = e.radius * 0.55F;
                float lx = Mth.cos(ang) * r;
                float lz = Mth.sin(ang) * r;
                float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
                BlockState g = WorldTerrainProbe.localGroundState(world, e, lx, lz, sy, ground);
                drawBlock(brd, i % 2 == 0 ? log : g, pose, buf, light, lx, sy + rise * 0.5F, lz, 0.42F, rise, 0.42F, i * 35.0F, 0.0F, 0.0F);
            }
            return;
        }
        float pop = easeOutCubic(clamp01(ap * 4.2F));
        float retreat = ap > 0.62F ? 1.0F - easeInQuad((ap - 0.62F) / 0.38F) : 1.0F;
        float hf = pop * retreat * cm;
        if (hf <= 0.04F) {
            return;
        }
        for (int i = 0; i < roots; i++) {
            float ang = i * (TAU / roots) + hashSigned(e.id + i * 19) * 0.16F;
            float r = e.radius * (0.45F + 0.35F * (i % 2));
            float lx = Mth.cos(ang) * r;
            float lz = Mth.sin(ang) * r;
            float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
            float tall = e.height * (0.78F + 0.25F * (i % 2)) * hf;
            drawSteppedSpire(brd, pose, buf, light, lx, sy, lz, 0.56F, tall, i * 40.0F, log, leaves);
            // Tiny holly-berry accent cube near root base
            if (i % 2 == 0) {
                drawBlock(brd, berry, pose, buf, light, lx * 0.78F, sy + 0.38F * hf, lz * 0.78F,
                        0.20F * hf, 0.20F * hf, 0.20F * hf, 0.0F, 0.0F, 0.0F);
            }
        }
    }

    // -------------------------------------------------------------------------
    // 4. SNOWMAN_SNOWBALL_LOB — Tumbling voxel snowballs arcing from hands onto terrain
    // -------------------------------------------------------------------------
    private static void renderSnowmanSnowballLob(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose,
                                                 MultiBufferSource buf, int light, SpellVfxInstance e, float age,
                                                 float partialTick, boolean inWindup, float wp, float ap, float cm) {
        BlockState snow = Blocks.SNOW_BLOCK.defaultBlockState();
        BlockState powder = Blocks.POWDER_SNOW.defaultBlockState();

        if (inWindup) {
            if (e.radius >= 2.8F && e.height <= 1.7F) {
                // Close-range snow-cushion peel: chunky snowballs swell around the thrower's feet before popping outward!
                float s = (0.28F + 0.24F * wp) * cm;
                for (int i = 0; i < 4; i++) {
                    float ang = i * (TAU / 4.0F) + age * 4.0F;
                    float lx = Mth.cos(ang) * (0.75F + 0.25F * wp);
                    float lz = Mth.sin(ang) * (0.75F + 0.25F * wp);
                    drawBlock(brd, i % 2 == 0 ? snow : powder, pose, buf, light,
                            lx, 0.45F + 0.35F * wp, lz, s, s, s, age * 180.0F + i * 45.0F, age * 140.0F, 0.0F);
                }
                return;
            }
            // Arc a chunky voxel snowball cluster straight from the thrower's hand marker (fx_weapon)!
            Vec3 launchWorld = resolveMarkerOrFallback(e, world, partialTick, "fx_weapon", 1.25);
            Vec3 rel = launchWorld.subtract(e.x, e.y, e.z);
            float yawRad = e.yaw * (float) (Math.PI / 180.0);
            float cosY = Mth.cos(yawRad);
            float sinY = Mth.sin(yawRad);
            float sx = (float) (rel.x * cosY + rel.z * sinY);
            float sy0 = (float) rel.y;
            float sz = (float) (-rel.x * sinY + rel.z * cosY);
            float landY = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, 0.0F, 0.0F);

            float t = clamp01(wp);
            float arcH = Math.max(2.2F, e.height);
            float bx = Mth.lerp(t, sx, 0.0F);
            float bz = Mth.lerp(t, sz, 0.0F);
            float by = Mth.lerp(t, sy0, landY + 0.35F) + 4.0F * arcH * t * (1.0F - t);
            float sc = (0.58F + 0.16F * t) * cm;
            drawBlock(brd, snow, pose, buf, light, bx, by, bz, sc, sc, sc,
                    age * 240.0F + e.id * 25.0F, age * 300.0F, 0.0F);
            drawBlock(brd, powder, pose, buf, light, bx + 0.24F * sc, by + 0.18F * sc, bz - 0.16F * sc,
                    sc * 0.56F, sc * 0.56F, sc * 0.56F, age * 190.0F, age * 260.0F, 0.0F);
            return;
        }
        float shrink = (1.0F - easeInQuad(clamp01((ap - 0.48F) / 0.52F))) * cm;
        if (shrink <= 0.05F) {
            return;
        }
        int chunks = 9;
        for (int i = 0; i < chunks; i++) {
            float ang = i * (TAU / chunks) + hashSigned(e.id + i * 7) * 0.22F;
            float dist = Mth.lerp(easeOutCubic(ap), 0.25F, e.radius * (0.68F + 0.28F * (i % 2)));
            float lx = Mth.cos(ang) * dist;
            float lz = Mth.sin(ang) * dist;
            float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
            float peak = 0.65F + 0.50F * Math.abs(hashSigned(e.id + i * 19));
            float y = sy + Math.max(0.14F, 0.18F + 4.0F * peak * ap * (1.0F - ap));
            float sz = (0.28F + 0.14F * (i % 2)) * shrink;
            BlockState st = (i % 3 == 0)
                    ? WorldTerrainProbe.localGroundState(world, e, lx, lz, sy, snow)
                    : (i % 2 == 0 ? snow : powder);
            drawBlock(brd, st, pose, buf, light, lx, y, lz, sz, sz, sz,
                    age * 240.0F + i * 40.0F, age * 220.0F + i * 50.0F, 0.0F);
        }
        drawWaterFrostCrust(brd, world, pose, buf, light, e, 0.0F, 0.0F, e.radius * 0.55F, shrink);
    }

    // =========================================================================
    // UPGRADED VANILLA BLOCK ACCENTS FOR EXISTING BOSSES & MINIONS
    // =========================================================================

    private static void renderAmberBlockAccent(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose,
                                               MultiBufferSource buf, int light, SpellVfxInstance e, float age,
                                               boolean inWindup, float wp, float ap, float cm) {
        BlockState amber = Blocks.HONEYCOMB_BLOCK.defaultBlockState();
        BlockState gold = Blocks.RAW_GOLD_BLOCK.defaultBlockState();
        BlockState fallback = Blocks.COBBLESTONE.defaultBlockState();

        if (inWindup) {
            float h = (0.14F + 0.26F * wp) * cm;
            int pts = Math.min(6, Math.max(3, e.count));
            for (int i = 0; i < pts; i++) {
                float ang = i * (TAU / pts);
                float r = e.kind == SpellVfxKind.RESONANCE_RING ? Mth.lerp(0.5F, e.width, e.radius) : e.radius * 0.55F;
                float lx = Mth.cos(ang) * r;
                float lz = Mth.sin(ang) * r;
                float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
                BlockState g = WorldTerrainProbe.localGroundState(world, e, lx, lz, sy, fallback);
                drawBlock(brd, i % 2 == 0 ? amber : g, pose, buf, light, lx, sy + h * 0.45F, lz, 0.46F, h, 0.46F, i * 28.0F, 0.0F, 0.0F);
            }
            return;
        }
        float pop = easeOutCubic(clamp01(ap * 4.0F));
        float retreat = ap > 0.60F ? 1.0F - easeInQuad((ap - 0.60F) / 0.40F) : 1.0F;
        float f = pop * retreat * cm;
        if (f <= 0.05F) {
            return;
        }
        if (e.kind == SpellVfxKind.SHARD_SPRAY) {
            float halfRad = (e.angle * 0.5F) * (float) (Math.PI / 180.0);
            int n = Math.min(10, Math.max(5, e.count));
            for (int i = 0; i < n; i++) {
                float ang = ((i / (float) Math.max(1, n - 1)) * 2.0F - 1.0F) * halfRad;
                float d = Mth.lerp(easeOutCubic(ap), 0.5F, e.length * 0.92F);
                float lx = Mth.sin(ang) * d;
                float lz = Mth.cos(ang) * d;
                float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
                float y = sy + Math.max(0.2F, 0.35F + 3.2F * ap * (1.0F - ap));
                float sz = 0.34F * f;
                drawBlock(brd, i % 2 == 0 ? amber : gold, pose, buf, light, lx, y, lz, sz, sz, sz * 1.4F, age * 210.0F + i * 35.0F, age * 190.0F, 0.0F);
            }
            return;
        }
        int nodes = e.kind == SpellVfxKind.AMBER_SPIRE ? 4 : Math.min(8, Math.max(4, e.count));
        for (int i = 0; i < nodes; i++) {
            float ang = i * (TAU / nodes) + hashSigned(e.id + i * 11) * 0.15F;
            float r = e.kind == SpellVfxKind.RESONANCE_RING
                    ? Mth.lerp(i % 2 == 0 ? 0.35F : 0.72F, e.width, e.radius)
                    : (e.kind == SpellVfxKind.AMBER_SPIRE ? e.radius * 0.25F : e.radius * 0.65F);
            float lx = Mth.cos(ang) * r;
            float lz = Mth.sin(ang) * r;
            float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
            BlockState g = WorldTerrainProbe.localGroundState(world, e, lx, lz, sy, fallback);
            float tall = Math.min(2.6F, e.height * (0.68F + 0.24F * (i % 2))) * f;
            drawSteppedSpire(brd, pose, buf, light, lx, sy, lz, 0.62F, tall, i * 33.0F,
                    i % 3 == 0 ? g : amber, gold);
        }
    }

    private static void renderEmberBlockAccent(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose,
                                               MultiBufferSource buf, int light, SpellVfxInstance e, float age,
                                               boolean inWindup, float wp, float ap, float cm) {
        BlockState basalt = Blocks.BASALT.defaultBlockState();
        BlockState magma = Blocks.MAGMA_BLOCK.defaultBlockState();
        BlockState log = Blocks.DARK_OAK_LOG.defaultBlockState();
        BlockState fallback = Blocks.COARSE_DIRT.defaultBlockState();

        if (e.kind == SpellVfxKind.ROLL_TRAIL || e.kind == SpellVfxKind.CINDER_ERUPTION) {
            float len = WorldTerrainProbe.clippedLaneLength(world, e, e.length);
            float halfW = Math.max(0.75F, e.width * 0.5F);
            float shrink = (inWindup ? (0.35F + 0.35F * wp) : (1.0F - easeInQuad(clamp01((ap - 0.58F) / 0.42F)))) * cm;
            if (shrink <= 0.05F) {
                return;
            }
            int pairs = Math.max(4, Math.min(8, Math.round(len / 2.2F)));
            float reachZ = inWindup ? len * wp : len * clamp01(ap * 1.6F);
            for (int i = 0; i < pairs; i++) {
                float z = Mth.lerp((i + 0.5F) / pairs, 0.7F, len - 0.5F);
                if (z > reachZ) {
                    continue;
                }
                float syL = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, -halfW, z);
                float syR = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, halfW, z);
                BlockState gL = WorldTerrainProbe.localGroundState(world, e, -halfW, z, syL, fallback);
                BlockState gR = WorldTerrainProbe.localGroundState(world, e, halfW, z, syR, fallback);
                float sz = (inWindup ? 0.24F : 0.40F) * shrink;
                drawBlock(brd, i % 2 == 0 ? magma : gL, pose, buf, light, -halfW, syL + sz * 0.45F, z, sz, sz, sz, i * 25.0F, 0.0F, 14.0F);
                drawBlock(brd, i % 2 == 1 ? basalt : gR, pose, buf, light, halfW, syR + sz * 0.45F, z, sz, sz, sz, -i * 25.0F, 0.0F, -14.0F);
            }
            return;
        }

        if (inWindup) {
            float h = (0.16F + 0.28F * wp) * cm;
            int mounds = 6;
            for (int i = 0; i < mounds; i++) {
                float ang = i * (TAU / mounds);
                float r = e.radius * 0.52F;
                float lx = Mth.cos(ang) * r;
                float lz = Mth.sin(ang) * r;
                float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
                BlockState g = WorldTerrainProbe.localGroundState(world, e, lx, lz, sy, fallback);
                drawBlock(brd, i % 2 == 0 ? g : basalt, pose, buf, light, lx, sy + h * 0.45F, lz, 0.52F, h, 0.52F, i * 22.0F, 0.0F, 0.0F);
            }
            return;
        }
        float pop = easeOutCubic(clamp01(ap * 4.2F));
        float retreat = ap > 0.58F ? 1.0F - easeInQuad((ap - 0.58F) / 0.42F) : 1.0F;
        float f = pop * retreat * cm;
        if (f <= 0.05F) {
            return;
        }
        int nodes = e.kind == SpellVfxKind.ROOT_TENDRILS ? 6 : 8;
        for (int i = 0; i < nodes; i++) {
            float ang = i * (TAU / nodes) + hashSigned(e.id + i * 17) * 0.16F;
            float r = e.kind == SpellVfxKind.DRUM_TREMOR
                    ? Mth.lerp(easeOutCubic(ap), Math.max(0.6F, e.width * 0.5F), e.radius * 0.92F)
                    : e.radius * (0.42F + 0.36F * (i % 2));
            float lx = Mth.cos(ang) * r;
            float lz = Mth.sin(ang) * r;
            float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
            BlockState g = WorldTerrainProbe.localGroundState(world, e, lx, lz, sy, fallback);
            if (e.kind == SpellVfxKind.ROOT_TENDRILS) {
                drawSteppedSpire(brd, pose, buf, light, lx, sy, lz, 0.55F, Math.min(2.4F, e.height * 0.85F) * f, i * 37.0F, log, magma);
            } else {
                float sz = (0.36F + 0.14F * (i % 2)) * f;
                float hop = 0.24F + 2.2F * ap * (1.0F - ap);
                drawBlock(brd, i % 3 == 0 ? magma : g, pose, buf, light, lx, sy + hop, lz, sz, sz, sz,
                        age * 180.0F + i * 40.0F, age * 160.0F, 0.0F);
            }
        }
    }

    private static void renderMidraBlockAccent(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose,
                                               MultiBufferSource buf, int light, SpellVfxInstance e, float age,
                                               boolean inWindup, float wp, float ap, float cm) {
        BlockState magma = Blocks.MAGMA_BLOCK.defaultBlockState();
        BlockState blackstone = Blocks.BLACKSTONE.defaultBlockState();
        BlockState glow = Blocks.GLOWSTONE.defaultBlockState();

        if (e.kind == SpellVfxKind.METEOR_STRIKE) {
            float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, 0.0F, 0.0F);
            if (inWindup) {
                float dropY = sy + Mth.lerp(easeInQuad(wp), Math.min(12.0F, Math.max(4.5F, e.height)), 0.75F);
                float ox = 1.6F * (1.0F - wp);
                float oz = -1.6F * (1.0F - wp);
                float sc = (0.78F + 0.25F * wp) * cm;
                drawBlock(brd, magma, pose, buf, light, ox, dropY, oz, sc, sc, sc, age * 210.0F, age * 260.0F, 0.0F);
                drawBlock(brd, blackstone, pose, buf, light, ox + 0.28F * sc, dropY + 0.22F * sc, oz, sc * 0.55F, sc * 0.55F, sc * 0.55F, age * 170.0F, 0.0F, 0.0F);
                return;
            }
            float shrink = (1.0F - easeInQuad(clamp01((ap - 0.50F) / 0.50F))) * cm;
            if (shrink <= 0.05F) {
                return;
            }
            for (int i = 0; i < 8; i++) {
                float ang = i * (TAU / 8.0F);
                float d = Mth.lerp(easeOutCubic(ap), 0.35F, e.radius * 0.90F);
                float lx = Mth.cos(ang) * d;
                float lz = Mth.sin(ang) * d;
                float lsy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
                float y = lsy + Math.max(0.16F, 0.24F + 3.4F * (0.65F + 0.35F * (i % 2)) * ap * (1.0F - ap));
                float sz = 0.34F * shrink;
                BlockState st = i % 3 == 0 ? magma : WorldTerrainProbe.localGroundState(world, e, lx, lz, lsy, blackstone);
                drawBlock(brd, st, pose, buf, light, lx, y, lz, sz, sz, sz, age * 220.0F + i * 35.0F, age * 190.0F, 0.0F);
            }
            return;
        }

        if (inWindup) {
            return;
        }
        float shrink = (1.0F - easeInQuad(clamp01((ap - 0.55F) / 0.45F))) * cm;
        if (shrink <= 0.05F) {
            return;
        }
        int pieces = 8;
        float ringR = (e.kind == SpellVfxKind.SHOCKWAVE_RING)
                ? Mth.lerp(clamp01(ap * 1.8F), e.width, e.radius)
                : Math.min(e.radius, 5.5F) * easeOutCubic(ap);
        for (int i = 0; i < pieces; i++) {
            float ang = i * (TAU / pieces) + hashSigned(e.id + i * 23) * 0.2F;
            float lx = Mth.cos(ang) * Math.max(0.6F, ringR);
            float lz = Mth.sin(ang) * Math.max(0.6F, ringR);
            float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
            float y = sy + Math.max(0.16F, 0.22F + 2.6F * ap * (1.0F - ap));
            float sz = (0.30F + 0.12F * (i % 2)) * shrink;
            BlockState st = switch (i % 3) {
                case 0 -> magma;
                case 1 -> WorldTerrainProbe.localGroundState(world, e, lx, lz, sy, blackstone);
                default -> glow;
            };
            drawBlock(brd, st, pose, buf, light, lx, y, lz, sz, sz, sz, age * 200.0F + i * 45.0F, age * 180.0F, 0.0F);
        }
    }

    private static void renderStormBlockAccent(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose,
                                               MultiBufferSource buf, int light, SpellVfxInstance e, float age,
                                               boolean inWindup, float wp, float ap, float cm) {
        if (inWindup) {
            return;
        }
        float shrink = (1.0F - easeInQuad(clamp01((ap - 0.55F) / 0.45F))) * cm;
        if (shrink <= 0.05F) {
            return;
        }
        BlockState copper = Blocks.OXIDIZED_COPPER.defaultBlockState();
        BlockState stone = Blocks.COBBLESTONE.defaultBlockState();
        int pieces = e.kind == SpellVfxKind.TEMPEST_CYCLONE ? 10 : 7;
        for (int i = 0; i < pieces; i++) {
            float spin = (e.kind == SpellVfxKind.TEMPEST_CYCLONE) ? age * 5.2F : 0.0F;
            float ang = i * (TAU / pieces) + spin + hashSigned(e.id + i * 13) * 0.2F;
            float dist = (e.kind == SpellVfxKind.TEMPEST_CYCLONE)
                    ? Mth.lerp((i % 4) / 3.0F, 0.9F, Math.min(5.2F, e.radius * 0.78F))
                    : Mth.lerp(easeOutCubic(ap), 0.35F, Math.min(5.5F, e.radius * 0.85F));
            float lx = Mth.cos(ang) * dist;
            float lz = Mth.sin(ang) * dist;
            float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
            float lift = (e.kind == SpellVfxKind.TEMPEST_CYCLONE)
                    ? 0.45F + (i % 5) * 0.58F + Mth.sin(age * 6.0F + i) * 0.25F
                    : Math.max(0.16F, 0.22F + 3.2F * ap * (1.0F - ap));
            float sz = (0.28F + 0.12F * (i % 2)) * shrink;
            BlockState st = (i % 4 == 0) ? copper : WorldTerrainProbe.localGroundState(world, e, lx, lz, sy, stone);
            drawBlock(brd, st, pose, buf, light, lx, sy + lift, lz, sz, sz, sz,
                    age * 240.0F + i * 40.0F, age * 210.0F, 0.0F);
        }
    }

    private static void renderSandSweepBlocks(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose,
                                              MultiBufferSource buf, int light, SpellVfxInstance e, float age,
                                              boolean inWindup, float ap, float cm) {
        if (inWindup) {
            return;
        }
        float shrink = (1.0F - easeInQuad(clamp01((ap - 0.48F) / 0.52F))) * cm;
        if (shrink <= 0.05F) {
            return;
        }
        BlockState sand = Blocks.SAND.defaultBlockState();
        BlockState sandstone = Blocks.SANDSTONE.defaultBlockState();
        float halfRad = (e.angle * 0.5F) * (float) (Math.PI / 180.0);
        for (int i = 0; i < 8; i++) {
            float frac = (i / 7.0F) * 2.0F - 1.0F;
            float ang = frac * halfRad * 0.92F;
            float dist = Mth.lerp(easeOutCubic(ap), e.radius * 0.55F, e.radius * 0.98F);
            float lx = Mth.sin(ang) * dist;
            float lz = Mth.cos(ang) * dist;
            float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
            float y = sy + Math.max(0.20F, 0.30F + 2.4F * ap * (1.0F - ap));
            float sz = (0.28F + 0.12F * (i % 2)) * shrink;
            BlockState st = (i % 3 == 0) ? sandstone : WorldTerrainProbe.localGroundState(world, e, lx, lz, sy, sand);
            drawBlock(brd, st, pose, buf, light, lx, y, lz, sz, sz, sz, age * 210.0F + i * 35.0F, age * 180.0F, 0.0F);
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private static boolean isRaysMode(SpellVfxInstance e) {
        return e.angle >= 359.0F && e.count >= 2;
    }

    private static boolean isLaneMode(SpellVfxInstance e) {
        return e.angle >= 120.0F && e.angle < 359.0F && e.length >= 3.2F
                && e.width > 0.3F && e.width < e.length * 0.55F;
    }

    private static boolean isRingMode(SpellVfxInstance e) {
        return e.angle >= 120.0F && e.angle < 359.0F && e.width > 0.6F
                && e.radius > e.width + 0.4F && e.length <= 6.2F && !isLaneMode(e);
    }

    private static boolean isConeMode(SpellVfxInstance e) {
        return e.angle < 120.0F;
    }

    /** Visual-only thin ice slab floating on water surfaces during frost impacts (never alters any world block). */
    static void drawWaterFrostCrust(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose,
                                    MultiBufferSource buf, int light, SpellVfxInstance e,
                                    float lx, float lz, float size, float scale) {
        if (world == null || scale <= 0.1F) {
            return;
        }
        float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
        if (!WorldTerrainProbe.isWaterAt(world, e, lx, lz, sy)) {
            return;
        }
        float w = Math.max(0.45F, size) * scale;
        drawBlock(brd, Blocks.ICE.defaultBlockState(), pose, buf, light,
                lx, sy + 0.05F, lz, w, 0.10F * scale, w, (e.id * 17) % 45, 0.0F, 0.0F);
    }

    private static void drawSteppedSpire(BlockRenderDispatcher brd, PoseStack pose, MultiBufferSource buf, int light,
                                         float x, float baseY, float z, float baseWidth, float totalHeight,
                                         float yawDeg, BlockState body, BlockState cap) {
        if (totalHeight <= 0.08F) {
            return;
        }
        pose.pushPose();
        pose.translate(x, baseY, z);
        pose.mulPose(Axis.YP.rotationDegrees(yawDeg));
        for (int tier = 0; tier < SPIRE_WIDTHS.length; tier++) {
            float w = baseWidth * SPIRE_WIDTHS[tier];
            float y0 = totalHeight * SPIRE_STEPS[tier];
            float h = totalHeight * (SPIRE_STEPS[tier + 1] - SPIRE_STEPS[tier]);
            BlockState st = tier == SPIRE_WIDTHS.length - 1 ? cap : body;
            drawBlock(brd, st, pose, buf, light, 0.0F, y0 + h * 0.5F, 0.0F, w, h, w * 0.90F, 0.0F, 0.0F, 0.0F);
        }
        pose.popPose();
    }

    private static Vec3 resolveMarkerOrFallback(SpellVfxInstance e, ClientLevel world, float partialTick,
                                                String markerName, double yOffset) {
        if (world != null && e.sourceEntityId >= 0) {
            Entity src = world.getEntity(e.sourceEntityId);
            if (src instanceof LdMob mob && mob.isAlive()) {
                Vec3 m = mob.markerPosition(markerName);
                if (m != null) {
                    return m;
                }
                return mob.getPosition(partialTick).add(0.0, yOffset, 0.0);
            }
            if (src != null) {
                return src.getPosition(partialTick).add(0.0, yOffset, 0.0);
            }
        }
        return new Vec3(e.x, e.y + Math.max(2.5, e.height), e.z);
    }

    static void drawBlock(BlockRenderDispatcher brd, BlockState state, PoseStack pose, MultiBufferSource buf,
                          int light, float cx, float cy, float cz, float sx, float sy, float sz,
                          float rotY, float rotX, float rotZ) {
        if (sx <= 0.02F || sy <= 0.02F || sz <= 0.02F) {
            return;
        }
        pose.pushPose();
        pose.translate(cx, cy, cz);
        if (rotY != 0.0F) {
            pose.mulPose(Axis.YP.rotationDegrees(rotY));
        }
        if (rotX != 0.0F) {
            pose.mulPose(Axis.XP.rotationDegrees(rotX));
        }
        if (rotZ != 0.0F) {
            pose.mulPose(Axis.ZP.rotationDegrees(rotZ));
        }
        pose.scale(sx, sy, sz);
        pose.translate(-0.5F, -0.5F, -0.5F);
        brd.renderSingleBlock(state, pose, buf, light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }

    private static void drawPixelRect(Matrix4f m, VertexConsumer out, float halfW, float length,
                                      float fillFrac, float y, int fillCol, int borderCol) {
        float xSpan = Math.max(PIXEL, Math.round(halfW / PIXEL) * PIXEL);
        float zSpan = Math.max(PIXEL, Math.round(length / PIXEL) * PIXEL);
        float fillZ = Math.max(PIXEL, Math.round((zSpan * fillFrac) / PIXEL) * PIXEL);
        quad(m, out, -xSpan, y, 0.0F, xSpan, y, 0.0F, xSpan, y, fillZ, -xSpan, y, fillZ, fillCol);
        float b = PIXEL;
        quad(m, out, -xSpan, y + 0.01F, 0.0F, -xSpan + b, y + 0.01F, 0.0F, -xSpan + b, y + 0.01F, zSpan, -xSpan, y + 0.01F, zSpan, borderCol);
        quad(m, out, xSpan - b, y + 0.01F, 0.0F, xSpan, y + 0.01F, 0.0F, xSpan, y + 0.01F, zSpan, xSpan - b, y + 0.01F, zSpan, borderCol);
        quad(m, out, -xSpan, y + 0.01F, 0.0F, xSpan, y + 0.01F, 0.0F, xSpan, y + 0.01F, b, -xSpan, y + 0.01F, b, borderCol);
        quad(m, out, -xSpan, y + 0.01F, zSpan - b, xSpan, y + 0.01F, zSpan - b, xSpan, y + 0.01F, zSpan, -xSpan, y + 0.01F, zSpan, borderCol);
    }

    private static void drawPixelRing(Matrix4f m, VertexConsumer out, float innerR, float outerR,
                                      float fillFrac, float y, int fillCol, int borderCol) {
        // Bigger pixels for a bigger shape instead of cutting it off at 26 cells (audit L24).
        float px = Math.max(PIXEL, outerR / 26.0F);
        int cells = Math.max(2, (int) Math.ceil(outerR / px));
        float innerSq = innerR * innerR;
        float outerSq = outerR * outerR;
        float activeOuter = Mth.lerp(fillFrac, innerR, outerR);
        float activeSq = activeOuter * activeOuter;
        float borderBandIn = (innerR + px) * (innerR + px);
        float borderBandOut = Math.max(0.0F, outerR - px) * Math.max(0.0F, outerR - px);
        for (int gx = -cells; gx < cells; gx++) {
            float x0 = gx * px;
            float x1 = x0 + px;
            float cx = x0 + px * 0.5F;
            for (int gz = -cells; gz < cells; gz++) {
                float z0 = gz * px;
                float z1 = z0 + px;
                float cz = z0 + px * 0.5F;
                float dSq = cx * cx + cz * cz;
                if (dSq > outerSq || dSq < innerSq) {
                    continue;
                }
                boolean isBorder = dSq >= borderBandOut || (innerR > 0.1F && dSq <= borderBandIn);
                if (isBorder) {
                    quad(m, out, x0, y + 0.01F, z0, x1, y + 0.01F, z0, x1, y + 0.01F, z1, x0, y + 0.01F, z1, borderCol);
                } else if (dSq <= activeSq) {
                    quad(m, out, x0, y, z0, x1, y, z0, x1, y, z1, x0, y, z1, fillCol);
                }
            }
        }
    }

    private static void drawPixelCone(Matrix4f m, VertexConsumer out, float radius, float angleDeg,
                                      float fillFrac, float y, int fillCol, int borderCol) {
        // Bigger pixels for a bigger shape instead of cutting it off at 24 cells (audit L24).
        float px = Math.max(PIXEL, radius / 24.0F);
        int cells = Math.max(2, (int) Math.ceil(radius / px));
        float outerSq = radius * radius;
        float activeSq = (radius * fillFrac) * (radius * fillFrac);
        float borderOutSq = Math.max(0.0F, radius - px) * Math.max(0.0F, radius - px);
        float halfCos = Mth.cos((angleDeg * 0.5F) * (float) (Math.PI / 180.0));
        float edgeCos = Mth.cos(Math.max(0.0F, angleDeg * 0.5F - 6.0F) * (float) (Math.PI / 180.0));
        for (int gx = -cells; gx < cells; gx++) {
            float x0 = gx * px;
            float x1 = x0 + px;
            float cx = x0 + px * 0.5F;
            for (int gz = 0; gz < cells; gz++) {
                float z0 = gz * px;
                float z1 = z0 + px;
                float cz = z0 + px * 0.5F;
                float dSq = cx * cx + cz * cz;
                if (dSq > outerSq || dSq < 0.04F) {
                    continue;
                }
                float cosA = cz / Mth.sqrt(dSq);
                if (cosA < halfCos) {
                    continue;
                }
                boolean isBorder = dSq >= borderOutSq || cosA < edgeCos;
                if (isBorder) {
                    quad(m, out, x0, y + 0.01F, z0, x1, y + 0.01F, z0, x1, y + 0.01F, z1, x0, y + 0.01F, z1, borderCol);
                } else if (dSq <= activeSq) {
                    quad(m, out, x0, y, z0, x1, y, z0, x1, y, z1, x0, y, z1, fillCol);
                }
            }
        }
    }

    private static void quad(Matrix4f m, VertexConsumer out,
                             float x1, float y1, float z1,
                             float x2, float y2, float z2,
                             float x3, float y3, float z3,
                             float x4, float y4, float z4,
                             int col) {
        out.addVertex(m, x1, y1, z1).setColor(col);
        out.addVertex(m, x2, y2, z2).setColor(col);
        out.addVertex(m, x3, y3, z3).setColor(col);
        out.addVertex(m, x4, y4, z4).setColor(col);
    }

    private static int argb(int rgb, float alpha) {
        int a = Mth.clamp(Math.round(alpha * 255.0F), 0, 255);
        return (a << 24) | (rgb & 0x00FFFFFF);
    }

    private static float hashSigned(int seed) {
        int h = seed * 0x27d4eb2d;
        h ^= (h >>> 15);
        h *= 0x85ebca6b;
        return ((h & 0xFFFF) / 32767.5F) - 1.0F;
    }

    private static float clamp01(float v) {
        return Mth.clamp(v, 0.0F, 1.0F);
    }

    private static float easeInQuad(float t) {
        return t * t;
    }

    private static float easeOutQuad(float t) {
        float u = 1.0F - t;
        return 1.0F - u * u;
    }

    private static float easeOutCubic(float t) {
        float u = 1.0F - t;
        return 1.0F - u * u * u;
    }
}
