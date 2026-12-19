package net.ledok.mobs_ld.client.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.ledok.mobs_ld.mob.LdMob;
import net.minecraft.client.Minecraft;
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

import java.util.List;

/**
 * Vanilla-Minecraft blocky 3D VFX renderer dedicated to Krampus and his destructible Present summons.
 *
 * <p>Uses two clean passes matching Minecraft's native block aesthetic (no neon additive domes or fiery ribbons):
 * <ul>
 *   <li>{@link #renderGroundGrid}: crisp {@code 0.25}-block voxel pixel-grid ground telegraphs aligned 1:1 with the
 *       locked server hit shape during windup.</li>
 *   <li>{@link #renderAllBlocks}: real textured Minecraft blocks ({@code PACKED_ICE}, {@code BLUE_ICE},
 *       {@code SNOW_BLOCK}, {@code BIRCH_LOG}, {@code BIRCH_LEAVES}, {@code GOLD_BLOCK}, {@code COAL_BLOCK},
 *       {@code IRON_BLOCK}, colored {@code WOOL}) rendered with world lighting in {@code AFTER_ENTITIES}, matching
 *       {@link net.ledok.mobs_ld.client.renderer.SandstoneSpikesRenderer}.</li>
 * </ul>
 */
public final class KrampusBlockVfxRenderer {
    private static final float PIXEL = 0.25F;
    private static final double MAX_RENDER_DIST = 96.0;
    private static final float TAU = (float) (Math.PI * 2.0);
    private static final float[] WALL_STEPS = {0.0F, 0.34F, 0.64F, 0.86F, 1.0F};
    private static final float[] WALL_WIDTHS = {1.0F, 0.84F, 0.64F, 0.42F};

    private KrampusBlockVfxRenderer() {
    }

    // =========================================================================
    // Pass 1 (AFTER_TRANSLUCENT, via SpellVfxRenderer): Pixelated voxel ground warnings
    // =========================================================================

    static void renderGroundGrid(SpellVfxInstance e, Matrix4f m, VertexConsumer out,
                                 boolean inWindup, float wp, float ap, float cm) {
        if (!inWindup && ap > 0.28F) {
            return;
        }
        float alpha = inWindup
                ? (0.26F + 0.56F * easeInQuad(wp)) * cm
                : (1.0F - clamp01(ap / 0.28F)) * 0.72F * cm;
        if (alpha <= 0.01F) {
            return;
        }
        float fillProgress = inWindup ? easeOutQuad(wp) : 1.0F;
        int fillCol = argb(e.primaryColor, 0.30F * alpha);
        int borderCol = argb(e.secondaryColor, 0.82F * alpha);
        int flashCol = argb(e.secondaryColor, 0.58F * alpha);

        switch (e.kind) {
            case KRAMPUS_BIRCH_SNAP, KRAMPUS_HOOF_KICK, KRAMPUS_SNOWPLOW, KRAMPUS_CHAIN_LASH, KRAMPUS_ICE_WALL -> {
                float halfW = Math.max(0.5F, e.width * 0.5F);
                drawPixelRect(m, out, halfW, e.length, fillProgress, 0.04F,
                        inWindup ? fillCol : flashCol, borderCol);
            }
            case KRAMPUS_BELL_DROP, KRAMPUS_COAL_TOSS, KRAMPUS_ICE_DROP -> {
                drawPixelRing(m, out, 0.0F, e.radius, fillProgress, 0.04F,
                        inWindup ? fillCol : flashCol, borderCol);
            }
            case KRAMPUS_GIFT_POP -> {
                float inner = Math.min(e.width, e.radius * 0.85F);
                drawPixelRing(m, out, inner, e.radius, fillProgress, 0.04F,
                        inWindup ? fillCol : flashCol, borderCol);
            }
            default -> {
            }
        }
    }

    // =========================================================================
    // Pass 2 (AFTER_ENTITIES): Real textured Minecraft blocks with world light
    // =========================================================================

    public static void renderAllBlocks(WorldRenderContext context) {
        List<SpellVfxInstance> active = SpellVfxManager.active();
        if (active.isEmpty()) {
            return;
        }
        PoseStack poseStack = context.matrixStack();
        MultiBufferSource consumers = context.consumers();
        ClientLevel world = context.world();
        if (poseStack == null || consumers == null || world == null) {
            return;
        }
        Vec3 cam = context.camera().getPosition();
        float partialTick = context.tickCounter().getGameTimeDeltaPartialTick(false);
        BlockRenderDispatcher brd = Minecraft.getInstance().getBlockRenderer();

        for (SpellVfxInstance e : active) {
            if (!e.kind.isPureBlocky() && !e.kind.hasVanillaBlockAccent()) {
                continue;
            }
            double dx = e.x - cam.x;
            double dy = e.y - cam.y;
            double dz = e.z - cam.z;
            double reach = Math.max(e.radius, e.length);
            double maxDist = Math.max(MAX_RENDER_DIST, reach + 32.0);
            if (dx * dx + dy * dy + dz * dz > maxDist * maxDist) {
                continue;
            }
            // Off screen: skip its blocks, probes and raycasts this frame (audit L24).
            if (context.frustum() != null && !context.frustum().isVisible(new net.minecraft.world.phys.AABB(
                    e.x - reach - 2.0, e.y - 8.0, e.z - reach - 2.0, e.x + reach + 2.0, e.y + 16.0, e.z + reach + 2.0))) {
                continue;
            }
            float age = e.ageSeconds(partialTick);
            if (!e.isCancelled() && (age > e.duration || (e.windupOnly && age >= e.windup))) {
                continue;
            }
            float cm = e.cancelAlpha(partialTick);
            if (cm <= 0.05F) {
                continue;
            }
            boolean inWindup = e.windupOnly || (e.windup > 0.0F && age < e.windup);
            float wp = e.windup > 0.0F ? clamp01(age / e.windup) : 1.0F;
            float activeDuration = Math.max(0.05F, e.duration - e.windup);
            float ap = inWindup ? 0.0F : clamp01((age - e.windup) / activeDuration);
            int light = LevelRenderer.getLightColor(world, BlockPos.containing(e.x, e.y + 0.5, e.z));

            poseStack.pushPose();
            poseStack.translate(e.x - cam.x, e.y - cam.y, e.z - cam.z);
            poseStack.mulPose(Axis.YP.rotationDegrees(-e.yaw));

            if (e.kind.isDragonBlocky()) {
                DragonBlockVfxRenderer.renderBlocks(brd, world, poseStack, consumers, light, e, age,
                        partialTick, inWindup, wp, ap, cm);
                poseStack.popPose();
                continue;
            }
            if (e.kind.isSnowmanBlocky() || e.kind.hasVanillaBlockAccent()) {
                VanillaBlockAccentsRenderer.renderBlocks(brd, world, poseStack, consumers, light, e, age,
                        partialTick, inWindup, wp, ap, cm);
                poseStack.popPose();
                continue;
            }

            switch (e.kind) {
                case KRAMPUS_BIRCH_SNAP -> renderBirchSnap(brd, world, poseStack, consumers, light, e, age, inWindup, wp, ap, cm);
                case KRAMPUS_BELL_DROP -> renderBellDrop(brd, world, poseStack, consumers, light, e, age, inWindup, wp, ap, cm);
                case KRAMPUS_HOOF_KICK -> renderHoofKick(brd, world, poseStack, consumers, light, e, age, inWindup, wp, ap, cm);
                case KRAMPUS_SNOWPLOW -> renderSnowplow(brd, world, poseStack, consumers, light, e, age, inWindup, wp, ap, cm);
                case KRAMPUS_COAL_TOSS -> renderCoalToss(brd, world, poseStack, consumers, light, e, age, partialTick, inWindup, wp, ap, cm);
                case KRAMPUS_CHAIN_LASH -> renderChainLash(brd, world, poseStack, consumers, light, e, age, inWindup, wp, ap, cm);
                case KRAMPUS_ICE_WALL -> renderIceWall(brd, world, poseStack, consumers, light, e, inWindup, wp, ap, cm);
                case KRAMPUS_GIFT_POP -> renderGiftPop(brd, world, poseStack, consumers, light, e, age, inWindup, wp, ap, cm);
                case KRAMPUS_ICE_DROP -> renderIceDrop(brd, world, poseStack, consumers, light, e, age, inWindup, wp, ap, cm);
                default -> {
                }
            }

            poseStack.popPose();
        }
    }

    // -------------------------------------------------------------------------
    // 1. KRAMPUS_BIRCH_SNAP — Snapping birch-wood twigs & snow chunks along narrow lane
    // -------------------------------------------------------------------------
    private static void renderBirchSnap(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose, MultiBufferSource buf, int light,
                                        SpellVfxInstance e, float age, boolean inWindup, float wp, float ap, float cm) {
        float halfW = Math.max(0.5F, e.width * 0.5F);
        float len = WorldTerrainProbe.clippedLaneLength(world, e, e.length);
        if (inWindup) {
            float s = (0.14F + 0.12F * wp) * cm;
            int markers = 4;
            for (int i = 0; i < markers; i++) {
                float z = Mth.lerp((i + 0.5F) / markers, 0.4F, len - 0.3F);
                float side = (i % 2 == 0 ? 1.0F : -1.0F) * (halfW - 0.18F);
                float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, side, z);
                float jitter = Mth.sin(age * 28.0F + i * 2.1F) * 0.04F;
                drawBlock(brd, Blocks.BIRCH_LOG.defaultBlockState(), pose, buf, light,
                        side + jitter, sy + s * 0.5F, z, s, s * 1.4F, s, i * 25.0F, 0.0F, side > 0 ? -15.0F : 15.0F);
            }
            return;
        }
        float shrink = (1.0F - easeInQuad(clamp01((ap - 0.45F) / 0.55F))) * cm;
        if (shrink <= 0.05F) {
            return;
        }
        int pieces = 10;
        for (int i = 0; i < pieces; i++) {
            float frac = i / (float) (pieces - 1);
            float z = Mth.lerp(easeOutQuad(ap), 0.3F + frac * len * 0.45F, 0.5F + frac * len * 0.96F);
            float x = hashSigned(e.id + i * 17) * halfW * 0.85F;
            float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, x, z);
            float peak = 0.65F + 0.75F * Math.abs(hashSigned(e.id + i * 31));
            float y = sy + Math.max(0.14F, 0.25F + 4.0F * peak * ap * (1.0F - ap));
            BlockState state = switch (i % 3) {
                case 0 -> Blocks.BIRCH_LOG.defaultBlockState();
                case 1 -> Blocks.BIRCH_LEAVES.defaultBlockState();
                default -> WorldTerrainProbe.localGroundState(world, e, x, z, sy, Blocks.SNOW_BLOCK.defaultBlockState());
            };
            float sz = (i % 3 == 0 ? 0.24F : 0.28F) * shrink;
            float lenZ = i % 3 == 0 ? sz * 2.4F : sz;
            drawBlock(brd, state, pose, buf, light, x, y, z, sz, sz, lenZ,
                    age * 220.0F + i * 40.0F, age * 190.0F + i * 55.0F, 0.0F);
        }
    }

    // -------------------------------------------------------------------------
    // 2. KRAMPUS_BELL_DROP — Giant blocky gold-and-spruce alpine bell slamming down
    // -------------------------------------------------------------------------
    private static void renderBellDrop(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose, MultiBufferSource buf, int light,
                                       SpellVfxInstance e, float age, boolean inWindup, float wp, float ap, float cm) {
        float sy0 = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, 0.0F, 0.0F);
        if (inWindup) {
            // Overhead rattling blocky Minecraft alpine bell telegraphing exact drop point.
            float dropY = sy0 + Mth.lerp(easeInQuad(wp), Math.max(2.6F, e.height), 1.35F);
            float wobble = Mth.sin(age * 36.0F) * (8.0F + 14.0F * wp);
            float sc = (0.72F + 0.28F * easeOutQuad(wp)) * cm;
            drawAlpineBell(brd, pose, buf, light, dropY, sc, wobble);
            return;
        }
        float shrink = (1.0F - easeInQuad(clamp01((ap - 0.55F) / 0.45F))) * cm;
        if (shrink <= 0.05F) {
            return;
        }
        // Slammed bell resting on the actual terrain surface with crisp squash bounce.
        float bounceY = ap < 0.22F ? Mth.sin((ap / 0.22F) * (float) Math.PI) * 0.25F : 0.0F;
        drawAlpineBell(brd, pose, buf, light, sy0 + 0.05F + bounceY, shrink, 0.0F);

        // Ring of kicked-up actual ground & gold blocks scattering out to exact circle radius.
        int debris = 8;
        for (int i = 0; i < debris; i++) {
            float ang = i * (TAU / debris) + hashSigned(e.id + i) * 0.22F;
            float dist = Mth.lerp(easeOutCubic(ap), 0.55F, e.radius * 0.92F);
            float lx = Mth.cos(ang) * dist;
            float lz = Mth.sin(ang) * dist;
            float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
            float y = sy + Math.max(0.14F, 0.22F + 3.2F * (0.55F + 0.35F * (i % 2)) * ap * (1.0F - ap));
            float sz = (i % 3 == 0 ? 0.28F : 0.36F) * shrink;
            BlockState st = i % 3 == 0 ? Blocks.GOLD_BLOCK.defaultBlockState()
                    : WorldTerrainProbe.localGroundState(world, e, lx, lz, sy, Blocks.SNOW_BLOCK.defaultBlockState());
            drawBlock(brd, st, pose, buf, light, lx, y, lz,
                    sz, sz, sz, age * 210.0F + i * 45.0F, age * 170.0F + i * 33.0F, 0.0F);
        }
    }

    private static void drawAlpineBell(BlockRenderDispatcher brd, PoseStack pose, MultiBufferSource buf, int light,
                                       float baseY, float scale, float swingDeg) {
        pose.pushPose();
        pose.translate(0.0F, baseY, 0.0F);
        pose.mulPose(Axis.ZP.rotationDegrees(swingDeg));
        // Wooden spruce yoke on top
        drawBlock(brd, Blocks.SPRUCE_LOG.defaultBlockState(), pose, buf, light,
                0.0F, 1.05F * scale, 0.0F, 0.95F * scale, 0.22F * scale, 0.26F * scale, 0.0F, 0.0F, 0.0F);
        // Upper gold bell crown
        drawBlock(brd, Blocks.GOLD_BLOCK.defaultBlockState(), pose, buf, light,
                0.0F, 0.72F * scale, 0.0F, 0.62F * scale, 0.44F * scale, 0.62F * scale, 0.0F, 0.0F, 0.0F);
        // Lower flared gold bell rim
        drawBlock(brd, Blocks.GOLD_BLOCK.defaultBlockState(), pose, buf, light,
                0.0F, 0.32F * scale, 0.0F, 0.88F * scale, 0.38F * scale, 0.88F * scale, 0.0F, 0.0F, 0.0F);
        // Dark iron clapper peeking out underneath
        drawBlock(brd, Blocks.IRON_BLOCK.defaultBlockState(), pose, buf, light,
                0.0F, 0.10F * scale, 0.0F, 0.26F * scale, 0.22F * scale, 0.26F * scale, 0.0F, 0.0F, 0.0F);
        pose.popPose();
    }

    // -------------------------------------------------------------------------
    // 3. KRAMPUS_HOOF_KICK — Double goat-hoof snow & terrain-matched clod kick backward
    // -------------------------------------------------------------------------
    private static void renderHoofKick(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose, MultiBufferSource buf, int light,
                                       SpellVfxInstance e, float age, boolean inWindup, float wp, float ap, float cm) {
        float halfW = Math.max(0.6F, e.width * 0.5F);
        float len = WorldTerrainProbe.clippedLaneLength(world, e, e.length);
        if (inWindup) {
            float s = (0.20F + 0.18F * wp) * cm;
            float jitter = Mth.sin(age * 32.0F) * 0.05F;
            BlockState g = WorldTerrainProbe.localGroundState(world, e, 0.0F, 0.65F, 0.0F, Blocks.SNOW_BLOCK.defaultBlockState());
            drawBlock(brd, g, pose, buf, light,
                    -halfW * 0.45F, s * 0.45F, 0.65F + jitter, s * 1.1F, s * 0.85F, s * 1.4F, 0.0F, 0.0F, 0.0F);
            drawBlock(brd, g, pose, buf, light,
                    halfW * 0.45F, s * 0.45F, 0.65F - jitter, s * 1.1F, s * 0.85F, s * 1.4F, 0.0F, 0.0F, 0.0F);
            return;
        }
        float shrink = (1.0F - easeInQuad(clamp01((ap - 0.50F) / 0.50F))) * cm;
        if (shrink <= 0.05F) {
            return;
        }
        int clods = 10;
        for (int i = 0; i < clods; i++) {
            float laneSide = (i % 2 == 0 ? -1.0F : 1.0F) * (halfW * 0.48F) + hashSigned(e.id + i * 19) * 0.35F;
            float speed = 0.72F + 0.32F * Math.abs(hashSigned(e.id + i * 23));
            float z = Mth.lerp(easeOutCubic(ap), 0.35F, len * speed);
            float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, laneSide, z);
            float peak = 0.75F + 0.65F * (i % 3) * 0.35F;
            float y = sy + Math.max(0.16F, 0.24F + 4.0F * peak * ap * (1.0F - ap));
            float sz = (0.28F + 0.14F * (i % 2)) * shrink;
            BlockState st = switch (i % 3) {
                case 0 -> Blocks.SNOW_BLOCK.defaultBlockState();
                case 1 -> Blocks.PACKED_ICE.defaultBlockState();
                default -> WorldTerrainProbe.localGroundState(world, e, laneSide, z, sy, Blocks.COBBLESTONE.defaultBlockState());
            };
            drawBlock(brd, st, pose, buf, light, laneSide, y, z, sz, sz, sz,
                    age * 240.0F + i * 50.0F, age * 280.0F + i * 35.0F, 0.0F);
        }
    }

    // -------------------------------------------------------------------------
    // 4. KRAMPUS_SNOWPLOW — Twin snow & terrain ridges heaved aside along charge lane
    // -------------------------------------------------------------------------
    private static void renderSnowplow(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose, MultiBufferSource buf, int light,
                                       SpellVfxInstance e, float age, boolean inWindup, float wp, float ap, float cm) {
        float halfW = Math.max(0.75F, e.width * 0.5F);
        float len = WorldTerrainProbe.clippedLaneLength(world, e, e.length);
        if (inWindup) {
            int pegs = Math.max(3, Math.min(8, Math.round(len / 2.2F)));
            float s = (0.14F + 0.14F * wp) * cm;
            for (int i = 0; i < pegs; i++) {
                float z = Mth.lerp((i + 0.5F) / pegs, 0.6F, len - 0.5F);
                float syL = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, -halfW, z);
                float syR = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, halfW, z);
                drawBlock(brd, Blocks.SNOW_BLOCK.defaultBlockState(), pose, buf, light,
                        -halfW, syL + s * 0.5F, z, s, s, s, 0.0F, 0.0F, 0.0F);
                drawBlock(brd, Blocks.SNOW_BLOCK.defaultBlockState(), pose, buf, light,
                        halfW, syR + s * 0.5F, z, s, s, s, 0.0F, 0.0F, 0.0F);
            }
            return;
        }
        float shrink = (1.0F - easeInQuad(clamp01((ap - 0.62F) / 0.38F))) * cm;
        if (shrink <= 0.05F) {
            return;
        }
        float headZ = len * clamp01(ap * 1.45F);
        int pairs = Math.max(4, Math.min(10, Math.round(len / 1.5F)));
        for (int i = 0; i < pairs; i++) {
            float z = Mth.lerp((i + 0.5F) / pairs, 0.6F, len - 0.4F);
            if (z > headZ) {
                continue;
            }
            float localAge = clamp01((headZ - z) / 3.0F);
            float rise = easeOutCubic(localAge) * shrink;
            float sz = (0.48F + 0.18F * Math.abs(hashSigned(e.id + i * 11))) * rise;
            float bankX = halfW + 0.25F * easeOutQuad(localAge);
            float syL = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, -bankX, z);
            float syR = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, bankX, z);
            BlockState stL = i % 2 == 0 ? Blocks.SNOW_BLOCK.defaultBlockState()
                    : WorldTerrainProbe.localGroundState(world, e, -bankX, z, syL, Blocks.PACKED_ICE.defaultBlockState());
            BlockState stR = i % 2 == 1 ? Blocks.SNOW_BLOCK.defaultBlockState()
                    : WorldTerrainProbe.localGroundState(world, e, bankX, z, syR, Blocks.PACKED_ICE.defaultBlockState());
            drawBlock(brd, stL, pose, buf, light, -bankX, syL + sz * 0.48F, z, sz, sz * 1.15F, sz * 1.1F,
                    hashSigned(i * 13) * 18.0F, 0.0F, 14.0F);
            drawBlock(brd, stR, pose, buf, light, bankX, syR + sz * 0.48F, z, sz, sz * 1.15F, sz * 1.1F,
                    hashSigned(i * 29) * 18.0F, 0.0F, -14.0F);
        }
        if (ap < 0.72F) {
            float spray = 0.32F * shrink;
            float syH = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, 0.0F, headZ);
            for (int side = -1; side <= 1; side += 2) {
                drawBlock(brd, Blocks.SNOW_BLOCK.defaultBlockState(), pose, buf, light,
                        side * (halfW * 0.85F + 0.3F * Mth.sin(age * 20.0F)),
                        syH + 0.95F + 0.35F * Mth.cos(age * 24.0F + side),
                        headZ, spray, spray, spray, age * 260.0F, age * 220.0F, 0.0F);
            }
        }
    }

    // -------------------------------------------------------------------------
    // 5. KRAMPUS_COAL_TOSS — Spinning Minecraft COAL_BLOCK arcing from basket onto target
    // -------------------------------------------------------------------------
    private static void renderCoalToss(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose,
                                       MultiBufferSource buf, int light, SpellVfxInstance e, float age,
                                       float partialTick, boolean inWindup, float wp, float ap, float cm) {
        if (inWindup) {
            // Resolve launch origin from Krampus's live wicker basket marker bone, converted to local VFX space.
            Vec3 launchWorld = resolveLaunchOrigin(e, world, partialTick);
            Vec3 rel = launchWorld.subtract(e.x, e.y, e.z);
            float yawRad = e.yaw * (float) (Math.PI / 180.0);
            float cosY = Mth.cos(yawRad);
            float sinY = Mth.sin(yawRad);
            // Inverse of pose.mulPose(Axis.YP.rotationDegrees(-e.yaw))
            float sx = (float) (rel.x * cosY + rel.z * sinY);
            float sy = (float) rel.y;
            float sz = (float) (-rel.x * sinY + rel.z * cosY);

            float t = clamp01(wp);
            float arcH = Math.max(3.6F, e.height);
            float bx = Mth.lerp(t, sx, 0.0F);
            float bz = Mth.lerp(t, sz, 0.0F);
            float by = Mth.lerp(t, sy, 0.45F) + 4.0F * arcH * t * (1.0F - t);
            float sc = (0.72F + 0.20F * t) * cm;
            drawBlock(brd, Blocks.COAL_BLOCK.defaultBlockState(), pose, buf, light,
                    bx, by, bz, sc, sc, sc, age * 220.0F + e.id * 30.0F, age * 310.0F, age * 140.0F);
            return;
        }
        float shrink = (1.0F - easeInQuad(clamp01((ap - 0.50F) / 0.50F))) * cm;
        if (shrink <= 0.05F) {
            return;
        }
        int chunks = 7;
        for (int i = 0; i < chunks; i++) {
            float ang = i * (TAU / chunks) + hashSigned(e.id + i * 7) * 0.25F;
            float dist = Mth.lerp(easeOutCubic(ap), 0.25F, e.radius * (0.65F + 0.30F * (i % 2)));
            float peak = 0.70F + 0.50F * Math.abs(hashSigned(e.id + i * 19));
            float y = Math.max(0.14F, 0.20F + 4.0F * peak * ap * (1.0F - ap));
            float sz = (i % 3 == 0 ? 0.30F : 0.38F) * shrink;
            BlockState st = i % 3 == 0 ? Blocks.SNOW_BLOCK.defaultBlockState() : Blocks.COAL_BLOCK.defaultBlockState();
            drawBlock(brd, st, pose, buf, light, Mth.cos(ang) * dist, y, Mth.sin(ang) * dist,
                    sz, sz, sz, age * 240.0F + i * 45.0F, age * 210.0F + i * 60.0F, 0.0F);
        }
    }

    private static Vec3 resolveLaunchOrigin(SpellVfxInstance e, ClientLevel world, float partialTick) {
        if (e.sourceEntityId >= 0) {
            Entity src = world.getEntity(e.sourceEntityId);
            if (src instanceof LdMob mob && mob.isAlive()) {
                Vec3 basket = mob.markerPosition("fx_basket");
                if (basket != null) {
                    return basket;
                }
                return mob.getPosition(partialTick).add(0.0, 2.6, 0.0);
            }
            if (src != null) {
                return src.getPosition(partialTick).add(0.0, 2.4, 0.0);
            }
        }
        return new Vec3(e.x, e.y + Math.max(4.5, e.height), e.z);
    }

    // -------------------------------------------------------------------------
    // 6. KRAMPUS_CHAIN_LASH — Chunky linked iron-block chain shooting down a narrow lane
    // -------------------------------------------------------------------------
    private static void renderChainLash(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose, MultiBufferSource buf, int light,
                                        SpellVfxInstance e, float age, boolean inWindup, float wp, float ap, float cm) {
        float maxLen = WorldTerrainProbe.clippedLaneLength(world, e, e.length);
        if (inWindup) {
            float h = (0.28F + 0.34F * wp) * cm;
            float sy0 = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, 0.0F, 0.9F);
            float sy1 = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, 0.0F, maxLen - 0.5F);
            drawBlock(brd, Blocks.IRON_BLOCK.defaultBlockState(), pose, buf, light,
                    0.0F, sy0 + h * 0.5F, 0.9F, 0.32F, h, 0.32F, 0.0F, 0.0F, 0.0F);
            drawBlock(brd, Blocks.IRON_BLOCK.defaultBlockState(), pose, buf, light,
                    0.0F, sy1 + h * 0.5F, maxLen - 0.5F, 0.38F, h, 0.38F, 45.0F, 0.0F, 0.0F);
            return;
        }
        float extend;
        if (ap < 0.28F) {
            extend = easeOutCubic(ap / 0.28F);
        } else if (ap < 0.72F) {
            extend = 1.0F;
        } else {
            extend = 1.0F - easeInQuad((ap - 0.72F) / 0.28F);
        }
        float curLen = maxLen * extend;
        if (curLen <= 0.4F) {
            return;
        }
        int links = Math.max(3, Math.round(curLen / 0.85F));
        float chainY = Math.max(0.95F, e.height);
        for (int i = 0; i < links; i++) {
            float z = Mth.lerp((i + 0.5F) / links, 0.45F, curLen);
            float sag = Mth.sin((i / (float) Math.max(1, links - 1)) * (float) Math.PI) * 0.14F * (1.0F - extend * 0.5F);
            boolean flat = (i & 1) == 0;
            BlockState st = flat ? Blocks.IRON_BLOCK.defaultBlockState() : Blocks.DEEPSLATE_BRICKS.defaultBlockState();
            float sx = flat ? 0.36F : 0.18F;
            float sy = flat ? 0.18F : 0.36F;
            drawBlock(brd, st, pose, buf, light, 0.0F, chainY - sag, z,
                    sx * cm, sy * cm, 0.68F * cm, 0.0F, 0.0F, Mth.sin(age * 16.0F + i) * 6.0F);
        }
        drawBlock(brd, Blocks.IRON_BLOCK.defaultBlockState(), pose, buf, light,
                0.0F, chainY, curLen, 0.56F * cm, 0.56F * cm, 0.56F * cm, 45.0F, 0.0F, 0.0F);
    }

    // -------------------------------------------------------------------------
    // 7. KRAMPUS_ICE_WALL — Stepped Minecraft PACKED_ICE / BLUE_ICE / SNOW_BLOCK wall
    // -------------------------------------------------------------------------
    private static void renderIceWall(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose, MultiBufferSource buf, int light,
                                      SpellVfxInstance e, boolean inWindup, float wp, float ap, float cm) {
        float halfW = Math.max(0.8F, e.width * 0.5F);
        float len = WorldTerrainProbe.clippedLaneLength(world, e, e.length);
        int cols = Math.max(4, Math.min(11, Math.round(len / 1.35F)));
        if (inWindup) {
            float rise = (0.14F + 0.36F * easeInQuad(wp)) * cm;
            for (int i = 0; i < cols; i++) {
                float z = Mth.lerp((i + 0.5F) / cols, 0.5F, len - 0.5F);
                float x = hashSigned(e.id + i * 17) * halfW * 0.55F;
                float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, x, z);
                BlockState st = i % 2 == 0 ? Blocks.PACKED_ICE.defaultBlockState() : Blocks.SNOW_BLOCK.defaultBlockState();
                drawBlock(brd, st, pose, buf, light, x, sy + rise * 0.5F, z,
                        halfW * 0.85F, rise, 0.92F, hashSigned(i * 23) * 8.0F, 0.0F, 0.0F);
            }
            return;
        }
        float pop = easeOutCubic(clamp01(ap * 4.5F));
        float retreat = ap > 0.68F ? 1.0F - easeInQuad((ap - 0.68F) / 0.32F) : 1.0F;
        float hFactor = pop * retreat * cm;
        if (hFactor <= 0.04F) {
            return;
        }
        for (int i = 0; i < cols; i++) {
            float z = Mth.lerp((i + 0.5F) / cols, 0.55F, len - 0.55F);
            float side = (i % 2 == 0 ? -1.0F : 1.0F) * halfW * 0.36F;
            float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, side, z);
            float tallH = e.height * (0.82F + 0.28F * Math.abs(hashSigned(e.id + i * 31))) * hFactor;
            float baseW = Math.min(1.15F, e.width * 0.48F);
            pose.pushPose();
            pose.translate(0.0F, sy, 0.0F);
            drawSteppedIceSpire(brd, pose, buf, light, side, z, baseW, tallH, (i * 19) % 35 - 17,
                    i % 3 == 0 ? Blocks.BLUE_ICE.defaultBlockState() : Blocks.PACKED_ICE.defaultBlockState());
            float lowH = tallH * 0.56F;
            drawSteppedIceSpire(brd, pose, buf, light, -side * 0.95F, z + 0.25F, baseW * 0.76F, lowH,
                    (i * 29) % 35 - 17, Blocks.SNOW_BLOCK.defaultBlockState());
            pose.popPose();
            VanillaBlockAccentsRenderer.drawWaterFrostCrust(brd, world, pose, buf, light, e, side, z, baseW, hFactor);
        }
    }

    private static void drawSteppedIceSpire(BlockRenderDispatcher brd, PoseStack pose, MultiBufferSource buf, int light,
                                            float x, float z, float baseWidth, float totalHeight, float yawDeg,
                                            BlockState body) {
        if (totalHeight <= 0.08F) {
            return;
        }
        pose.pushPose();
        pose.translate(x, 0.0F, z);
        pose.mulPose(Axis.YP.rotationDegrees(yawDeg));
        for (int tier = 0; tier < WALL_WIDTHS.length; tier++) {
            float w = baseWidth * WALL_WIDTHS[tier];
            float y0 = totalHeight * WALL_STEPS[tier];
            float h = totalHeight * (WALL_STEPS[tier + 1] - WALL_STEPS[tier]);
            BlockState st = tier == WALL_WIDTHS.length - 1 ? Blocks.SNOW_BLOCK.defaultBlockState() : body;
            drawBlock(brd, st, pose, buf, light, 0.0F, y0 + h * 0.5F, 0.0F, w, h, w * 0.90F, 0.0F, 0.0F, 0.0F);
        }
        pose.popPose();
    }

    // -------------------------------------------------------------------------
    // 8. KRAMPUS_GIFT_POP — Hollow ring burst of real gift-wrap wool, gold ribbon, and snow blocks
    // -------------------------------------------------------------------------
    private static void renderGiftPop(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose, MultiBufferSource buf, int light,
                                      SpellVfxInstance e, float age, boolean inWindup, float wp, float ap, float cm) {
        float innerR = Math.min(e.width, e.radius * 0.85F);
        float outerR = e.radius;
        BlockState wrap = giftWrapBlock(e.primaryColor);
        if (inWindup) {
            float midR = (innerR + outerR) * 0.5F;
            int nodes = 8;
            float sz = (0.18F + 0.16F * wp) * cm;
            for (int i = 0; i < nodes; i++) {
                float ang = i * (TAU / nodes);
                float lx = Mth.cos(ang) * midR;
                float lz = Mth.sin(ang) * midR;
                float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
                float bob = sy + 0.15F + Math.abs(Mth.sin(age * 18.0F + i)) * 0.22F * wp;
                drawBlock(brd, i % 2 == 0 ? wrap : Blocks.GOLD_BLOCK.defaultBlockState(), pose, buf, light,
                        lx, bob, lz, sz, sz, sz, age * 120.0F + i * 45.0F, 0.0F, 0.0F);
            }
            return;
        }
        float shrink = (1.0F - easeInQuad(clamp01((ap - 0.52F) / 0.48F))) * cm;
        if (shrink <= 0.05F) {
            return;
        }
        int pieces = 12;
        for (int i = 0; i < pieces; i++) {
            float ang = i * (TAU / pieces) + hashSigned(e.id + i * 13) * 0.18F;
            float r = Mth.lerp(easeOutCubic(ap), innerR, outerR * 0.96F);
            float lx = Mth.cos(ang) * r;
            float lz = Mth.sin(ang) * r;
            float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
            float peak = 0.85F + 0.55F * (i % 3) * 0.35F;
            float y = sy + Math.max(0.16F, 0.22F + 4.0F * peak * ap * (1.0F - ap));
            float sz = (0.30F + 0.12F * (i % 2)) * shrink;
            BlockState st = switch (i % 3) {
                case 0 -> wrap;
                case 1 -> Blocks.GOLD_BLOCK.defaultBlockState();
                default -> Blocks.SNOW_BLOCK.defaultBlockState();
            };
            drawBlock(brd, st, pose, buf, light, lx, y, lz,
                    sz, sz, sz, age * 250.0F + i * 35.0F, age * 210.0F + i * 50.0F, 0.0F);
        }
    }

    // -------------------------------------------------------------------------
    // 9. KRAMPUS_ICE_DROP — Hanging stepped BLUE_ICE / PACKED_ICE icicle anvil slamming down
    // -------------------------------------------------------------------------
    private static void renderIceDrop(BlockRenderDispatcher brd, ClientLevel world, PoseStack pose, MultiBufferSource buf, int light,
                                      SpellVfxInstance e, float age, boolean inWindup, float wp, float ap, float cm) {
        float sy0 = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, 0.0F, 0.0F);
        if (inWindup) {
            float topY = Math.max(3.6F, e.height);
            float curY = sy0 + Mth.lerp(easeInQuad(wp), topY, 1.55F);
            float shake = Mth.sin(age * 42.0F + e.id) * 0.08F * wp;
            float sc = (0.72F + 0.30F * easeOutQuad(wp)) * cm;
            drawBlock(brd, Blocks.SNOW_BLOCK.defaultBlockState(), pose, buf, light,
                    shake, curY + 1.15F * sc, 0.0F, 1.15F * sc, 0.42F * sc, 1.15F * sc, 0.0F, 0.0F, 0.0F);
            drawBlock(brd, Blocks.PACKED_ICE.defaultBlockState(), pose, buf, light,
                    shake, curY + 0.62F * sc, 0.0F, 0.88F * sc, 0.68F * sc, 0.88F * sc, 15.0F, 0.0F, 0.0F);
            drawBlock(brd, Blocks.BLUE_ICE.defaultBlockState(), pose, buf, light,
                    shake, curY + 0.05F * sc, 0.0F, 0.48F * sc, 0.56F * sc, 0.48F * sc, 45.0F, 0.0F, 0.0F);
            return;
        }
        float shrink = (1.0F - easeInQuad(clamp01((ap - 0.50F) / 0.50F))) * cm;
        if (shrink <= 0.05F) {
            return;
        }
        drawBlock(brd, Blocks.PACKED_ICE.defaultBlockState(), pose, buf, light,
                0.0F, sy0 + 0.42F * shrink, 0.0F, 0.95F * shrink, 0.85F * shrink, 0.95F * shrink, 18.0F, 0.0F, 0.0F);
        VanillaBlockAccentsRenderer.drawWaterFrostCrust(brd, world, pose, buf, light, e, 0.0F, 0.0F, e.radius * 0.78F, shrink);
        int shards = 8;
        for (int i = 0; i < shards; i++) {
            float ang = i * (TAU / shards) + hashSigned(e.id + i * 11) * 0.22F;
            float dist = Mth.lerp(easeOutCubic(ap), 0.35F, e.radius * 0.94F);
            float lx = Mth.cos(ang) * dist;
            float lz = Mth.sin(ang) * dist;
            float sy = WorldTerrainProbe.surfaceOffsetY(world, e.x, e.y, e.z, e.yaw, lx, lz);
            float peak = 0.72F + 0.48F * (i % 3) * 0.35F;
            float y = sy + Math.max(0.16F, 0.22F + 4.0F * peak * ap * (1.0F - ap));
            float sz = (0.30F + 0.14F * (i % 2)) * shrink;
            BlockState st = switch (i % 3) {
                case 0 -> Blocks.BLUE_ICE.defaultBlockState();
                case 1 -> Blocks.PACKED_ICE.defaultBlockState();
                default -> WorldTerrainProbe.localGroundState(world, e, lx, lz, sy, Blocks.SNOW_BLOCK.defaultBlockState());
            };
            drawBlock(brd, st, pose, buf, light, lx, y, lz,
                    sz, sz, sz, age * 230.0F + i * 40.0F, age * 260.0F + i * 35.0F, 0.0F);
        }
    }

    private static BlockState giftWrapBlock(int primaryRgb) {
        int r = (primaryRgb >> 16) & 0xFF;
        int g = (primaryRgb >> 8) & 0xFF;
        int b = primaryRgb & 0xFF;
        if (r > 160 && g < 110 && b < 110) {
            return Blocks.RED_WOOL.defaultBlockState();
        }
        if (g > 130 && r < 110) {
            return Blocks.GREEN_WOOL.defaultBlockState();
        }
        if (b > 160 && r < 140) {
            return Blocks.LIGHT_BLUE_WOOL.defaultBlockState();
        }
        return Blocks.COAL_BLOCK.defaultBlockState();
    }

    // =========================================================================
    // Block & voxel pixel-grid primitives
    // =========================================================================

    private static void drawBlock(BlockRenderDispatcher brd, BlockState state, PoseStack pose, MultiBufferSource buf,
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

    /** Crisp 0.25-block voxel tile rectangle on the floor matching AttackZoneVisualRenderer's pixelated look. */
    private static void drawPixelRect(Matrix4f m, VertexConsumer out, float halfW, float length,
                                      float fillFrac, float y, int fillCol, int borderCol) {
        float xSpan = Math.max(PIXEL, Math.round(halfW / PIXEL) * PIXEL);
        float zSpan = Math.max(PIXEL, Math.round(length / PIXEL) * PIXEL);
        float fillZ = Math.max(PIXEL, Math.round((zSpan * fillFrac) / PIXEL) * PIXEL);
        // Translucent pixelated fill progressing along the lane
        quad(m, out, -xSpan, y, 0.0F, xSpan, y, 0.0F, xSpan, y, fillZ, -xSpan, y, fillZ, fillCol);
        // Crisp 0.25-block voxel perimeter frame showing the exact locked hitbox boundary from frame 0
        float b = PIXEL;
        quad(m, out, -xSpan, y + 0.01F, 0.0F, -xSpan + b, y + 0.01F, 0.0F,
                -xSpan + b, y + 0.01F, zSpan, -xSpan, y + 0.01F, zSpan, borderCol);
        quad(m, out, xSpan - b, y + 0.01F, 0.0F, xSpan, y + 0.01F, 0.0F,
                xSpan, y + 0.01F, zSpan, xSpan - b, y + 0.01F, zSpan, borderCol);
        quad(m, out, -xSpan, y + 0.01F, 0.0F, xSpan, y + 0.01F, 0.0F,
                xSpan, y + 0.01F, b, -xSpan, y + 0.01F, b, borderCol);
        quad(m, out, -xSpan, y + 0.01F, zSpan - b, xSpan, y + 0.01F, zSpan - b,
                xSpan, y + 0.01F, zSpan, -xSpan, y + 0.01F, zSpan, borderCol);
    }

    /** Crisp 0.25-block voxel rasterized circle or hollow ring matching Minecraft's square-pixel grid. */
    private static void drawPixelRing(Matrix4f m, VertexConsumer out, float innerR, float outerR,
                                      float fillFrac, float y, int fillCol, int borderCol) {
        // Bigger pixels for a bigger shape instead of cutting it off at 28 cells (audit L24).
        float px = Math.max(PIXEL, outerR / 28.0F);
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
