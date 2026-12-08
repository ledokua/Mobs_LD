package net.ledok.mobs_ld.client.mob;

import com.mojang.blaze3d.vertex.PoseStack;
import net.ledok.mobs_ld.mob.BossPartEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;

/**
 * Invisible renderer for {@link BossPartEntity} sub-hitboxes. Skips rendering completely during normal play,
 * while remaining visible to {@code F3+B} hitbox debug inspection.
 */
public class BossPartRenderer extends EntityRenderer<BossPartEntity> {
    public BossPartRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.0F;
        this.shadowStrength = 0.0F;
    }

    @Override
    public boolean shouldRender(BossPartEntity entity, Frustum frustum, double camX, double camY, double camZ) {
        return Minecraft.getInstance().getEntityRenderDispatcher().shouldRenderHitBoxes()
                && super.shouldRender(entity, frustum, camX, camY, camZ);
    }

    @Override
    public void render(BossPartEntity entity, float yaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int packedLight) {
        // Sub-hitbox has no mesh; EntityRenderDispatcher draws its wireframe when F3+B is enabled.
    }

    @Override
    public ResourceLocation getTextureLocation(BossPartEntity entity) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
