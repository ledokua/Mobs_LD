package net.ledok.mobs_ld.client.mob;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.ledok.mobs_ld.MobsLdMod;
import net.ledok.mobs_ld.mob.LdMob;
import net.ledok.mobs_ld.mob.WorldBreakerShrineEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * Pure-Minecraft 3D ritual Shrine renderer for {@link WorldBreakerShrineEntity}:
 * sculpted obsidian/blackstone/crying-obsidian altar rising out of the earth, floating rotating molten crystal core,
 * ground ritual capture ring filling from amber-orange to blazing soul-cyan as raid players disrupt it, and a live
 * shimmering energy tether feeding directly into The Molten World-Breaker!
 */
public class WorldBreakerShrineRenderer extends EntityRenderer<WorldBreakerShrineEntity> {
    private static final int FULL_BRIGHT = LightTexture.FULL_BRIGHT;
    private static final ResourceLocation RUNE_CIRCLE_TEX =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_rune_circle.png");
    private static final ResourceLocation SHOCKWAVE_RING_TEX =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_shockwave_ring.png");
    private static final ResourceLocation BEAM_CORE_TEX =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_beam_core.png");

    public WorldBreakerShrineRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 1.6F;
        this.shadowStrength = 0.6F;
    }

    @Override
    public void render(WorldBreakerShrineEntity entity, float yaw, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int packedLight) {
        BlockRenderDispatcher brd = Minecraft.getInstance().getBlockRenderer();
        float time = (entity.tickCount + partialTick) * 0.09F;
        float rise = Mth.clamp((entity.tickCount + partialTick) / 14.0F, 0.0F, 1.0F);
        rise = rise * rise * (3.0F - 2.0F * rise);
        float progress = entity.disruptProgress();
        boolean capturing = entity.isBeingCaptured();
        float shake = (capturing || entity.hurtTime > 0)
                ? Mth.sin(time * 28.0F) * (0.04F + 0.08F * progress) : 0.0F;

        pose.pushPose();
        pose.translate(shake, -3.2F * (1.0F - rise), shake * 0.7F);

        // Stepped volcanic obsidian & blackstone altar base
        drawBlock(brd, pose, buffers, packedLight, Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState(),
                0.0F, 0.35F, 0.0F, 2.6F, 0.70F, 2.6F, 0.0F, 0.0F, 0.0F);
        drawBlock(brd, pose, buffers, packedLight, Blocks.OBSIDIAN.defaultBlockState(),
                0.0F, 1.15F, 0.0F, 1.75F, 1.35F, 1.75F, 0.0F, 45.0F, 0.0F);
        drawBlock(brd, pose, buffers, packedLight, Blocks.CRYING_OBSIDIAN.defaultBlockState(),
                0.0F, 2.10F, 0.0F, 1.25F, 0.90F, 1.25F, 0.0F, 0.0F, 0.0F);

        // 4 outer obsidian ritual obelisk fangs framing the hovering crystal
        for (int i = 0; i < 4; i++) {
            float deg = i * 90.0F + 45.0F;
            float rad = deg * (float) (Math.PI / 180.0);
            float lx = -Mth.sin(rad) * 1.45F;
            float lz = Mth.cos(rad) * 1.45F;
            drawBlock(brd, pose, buffers, packedLight, Blocks.BLACKSTONE.defaultBlockState(),
                    lx, 1.45F, lz, 0.48F, 2.25F, 0.48F, -14.0F, deg, 0.0F);
        }

        // Hovering spinning molten crystal core (shifts brighter & spins faster as raid disrupts it!)
        float spin = (time * (32.0F + 85.0F * progress)) % 360.0F;
        float bob = 3.55F + Mth.sin(time * 2.2F) * 0.24F;
        BlockState coreBlock = capturing
                ? Blocks.SEA_LANTERN.defaultBlockState()
                : Blocks.MAGMA_BLOCK.defaultBlockState();
        drawBlock(brd, pose, buffers, FULL_BRIGHT, coreBlock,
                0.0F, bob, 0.0F, 0.95F, 0.95F, 0.95F, 35.0F, spin, 45.0F);

        // Orbiting rune-stone ring shards around the crystal
        for (int i = 0; i < 4; i++) {
            float a = time * (1.8F + 2.2F * progress) + i * (float) (Math.PI * 0.5);
            float rx = Mth.cos(a) * 1.45F;
            float rz = Mth.sin(a) * 1.45F;
            drawBlock(brd, pose, buffers, FULL_BRIGHT,
                    (i % 2 == 0) ? Blocks.MAGMA_BLOCK.defaultBlockState() : Blocks.OBSIDIAN.defaultBlockState(),
                    rx, bob, rz, 0.34F, 0.34F, 0.34F, spin, -spin, 0.0F);
        }
        pose.popPose();

        // Ground ritual Capture Ring + live shimmering Tether Beam feeding into the colossal dragon!
        renderGroundCaptureRing(pose, buffers, (float) WorldBreakerShrineEntity.CAPTURE_RADIUS, progress, capturing, time);
        LdMob boss = entity.parentMob();
        if (boss != null && boss.isAlive()) {
            Vec3 targetRel = boss.position().add(0.0, 9.5, 0.0).subtract(entity.position());
            renderTetherBeam(pose, buffers, new Vec3(0.0, 3.55, 0.0), targetRel, progress, capturing, time);
        }
    }

    private static void renderGroundCaptureRing(PoseStack pose, MultiBufferSource buffers,
                                                float radius, float progress, boolean capturing, float time) {
        // Crisp RPG-Series textured rotating ritual magic circle on the grass around the Shrine!
        VertexConsumer runeVc = buffers.getBuffer(RenderType.entityTranslucentEmissive(RUNE_CIRCLE_TEX));
        int r = capturing ? 110 : 255;
        int g = capturing ? 235 : 155;
        int b = capturing ? 255 : 68;
        int a = capturing ? 235 : 195;
        pose.pushPose();
        pose.translate(0.0F, 0.08F, 0.0F);
        pose.mulPose(Axis.YP.rotationDegrees(time * (capturing ? 45.0F : 16.0F)));
        Matrix4f m = pose.last().pose();
        runeVc.addVertex(m, -radius, 0.0F, -radius).setColor(r, g, b, a).setUv(0.0F, 0.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
        runeVc.addVertex(m, radius, 0.0F, -radius).setColor(r, g, b, a).setUv(1.0F, 0.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
        runeVc.addVertex(m, radius, 0.0F, radius).setColor(r, g, b, a).setUv(1.0F, 1.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
        runeVc.addVertex(m, -radius, 0.0F, radius).setColor(r, g, b, a).setUv(0.0F, 1.0F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
        pose.popPose();

        // Inner filling disruption progress ring growing cleanly from center -> full radius!
        if (progress > 0.02F) {
            VertexConsumer ringVc = buffers.getBuffer(RenderType.entityTranslucentEmissive(SHOCKWAVE_RING_TEX));
            float innerR = radius * Mth.clamp(progress, 0.12F, 1.0F);
            pose.pushPose();
            pose.translate(0.0F, 0.11F, 0.0F);
            pose.mulPose(Axis.YP.rotationDegrees(-time * 58.0F));
            Matrix4f rm = pose.last().pose();
            ringVc.addVertex(rm, -innerR, 0.0F, -innerR).setColor(95, 245, 255, 240).setUv(0.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            ringVc.addVertex(rm, innerR, 0.0F, -innerR).setColor(95, 245, 255, 240).setUv(1.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            ringVc.addVertex(rm, innerR, 0.0F, innerR).setColor(95, 245, 255, 240).setUv(1.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            ringVc.addVertex(rm, -innerR, 0.0F, innerR).setColor(95, 245, 255, 240).setUv(0.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            pose.popPose();
        }
    }

    private static void renderTetherBeam(PoseStack pose, MultiBufferSource buffers,
                                         Vec3 start, Vec3 end, float progress, boolean capturing, float time) {
        VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucentEmissive(BEAM_CORE_TEX));
        Matrix4f mat = pose.last().pose();
        Vec3 dir = end.subtract(start);
        double len = dir.length();
        if (len < 0.5) {
            return;
        }
        Vec3 u = dir.normalize();
        Vec3 side1 = u.cross(new Vec3(0.0, 1.0, 0.0));
        if (side1.lengthSqr() < 1.0e-4) {
            side1 = new Vec3(1.0, 0.0, 0.0);
        } else {
            side1 = side1.normalize();
        }
        Vec3 side2 = u.cross(side1).normalize();
        float halfW = (0.42F - 0.14F * progress) * (0.88F + 0.22F * Mth.sin(time * 5.0F));
        int r = capturing ? 120 : 255;
        int g = capturing ? 235 : 145;
        int b = capturing ? 255 : 46;
        int a = 215;

        for (Vec3 side : new Vec3[]{side1, side2}) {
            Vec3 o = side.scale(halfW);
            float x0 = (float) (start.x - o.x), y0 = (float) (start.y - o.y), z0 = (float) (start.z - o.z);
            float x1 = (float) (start.x + o.x), y1 = (float) (start.y + o.y), z1 = (float) (start.z + o.z);
            float x2 = (float) (end.x + o.x), y2 = (float) (end.y + o.y), z2 = (float) (end.z + o.z);
            float x3 = (float) (end.x - o.x), y3 = (float) (end.y - o.y), z3 = (float) (end.z - o.z);
            vc.addVertex(mat, x0, y0, z0).setColor(r, g, b, a).setUv(0.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(mat, x1, y1, z1).setColor(r, g, b, a).setUv(1.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(mat, x2, y2, z2).setColor(r, g, b, a).setUv(1.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            vc.addVertex(mat, x3, y3, z3).setColor(r, g, b, a).setUv(0.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, 1.0F, 0.0F);
            // Reverse winding for double-sided visibility from every angle
            vc.addVertex(mat, x3, y3, z3).setColor(r, g, b, a).setUv(0.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, -1.0F, 0.0F);
            vc.addVertex(mat, x2, y2, z2).setColor(r, g, b, a).setUv(1.0F, 1.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, -1.0F, 0.0F);
            vc.addVertex(mat, x1, y1, z1).setColor(r, g, b, a).setUv(1.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, -1.0F, 0.0F);
            vc.addVertex(mat, x0, y0, z0).setColor(r, g, b, a).setUv(0.0F, 0.0F)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0.0F, -1.0F, 0.0F);
        }
    }

    private static void drawBlock(BlockRenderDispatcher brd, PoseStack pose, MultiBufferSource buf,
                                  int light, BlockState state,
                                  float x, float y, float z,
                                  float sx, float sy, float sz,
                                  float rotX, float rotY, float rotZ) {
        pose.pushPose();
        pose.translate(x, y, z);
        if (rotY != 0.0F) pose.mulPose(Axis.YP.rotationDegrees(rotY));
        if (rotX != 0.0F) pose.mulPose(Axis.XP.rotationDegrees(rotX));
        if (rotZ != 0.0F) pose.mulPose(Axis.ZP.rotationDegrees(rotZ));
        pose.scale(sx, sy, sz);
        pose.translate(-0.5F, -0.5F, -0.5F);
        brd.renderSingleBlock(state, pose, buf, light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }

    @Override
    protected boolean shouldShowName(WorldBreakerShrineEntity entity) {
        return false;
    }

    @Override
    public ResourceLocation getTextureLocation(WorldBreakerShrineEntity entity) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
