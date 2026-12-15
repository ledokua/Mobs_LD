package net.ledok.mobs_ld.client.mob;

import net.ledok.mobs_ld.MobsLdMod;
import net.ledok.mobs_ld.mob.EmberPyromancerEntity;
import net.minecraft.client.model.SkeletonModel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.SkeletonRenderer;
import net.minecraft.client.renderer.entity.layers.EyesLayer;
import net.minecraft.resources.ResourceLocation;

/**
 * The World-Breaker's Ember Pyromancer: a charred skull under a crimson hood, a robe open over a magma heart, and
 * burning fingertips. Eyes, heart, hems and hands glow, so the casters stand out among the adds on his back.
 */
public class EmberPyromancerRenderer extends SkeletonRenderer<EmberPyromancerEntity> {
    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/entity/ember_pyromancer.png");
    private static final RenderType GLOW = RenderType.eyes(
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/entity/ember_pyromancer_glowmask.png"));

    public EmberPyromancerRenderer(EntityRendererProvider.Context context) {
        super(context);
        addLayer(new EyesLayer<EmberPyromancerEntity, SkeletonModel<EmberPyromancerEntity>>(this) {
            @Override
            public RenderType renderType() {
                return GLOW;
            }
        });
    }

    @Override
    public ResourceLocation getTextureLocation(EmberPyromancerEntity entity) {
        return TEXTURE;
    }
}
