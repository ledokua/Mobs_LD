package net.ledok.mobs_ld.client.mob;

import net.ledok.mobs_ld.MobsLdMod;
import net.minecraft.client.model.BatModel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.BatRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.layers.EyesLayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ambient.Bat;

/**
 * The World-Breaker's Cinder Bat: obsidian hide, molten wing veins and burning eyes. The veins and eyes glow in the dark
 * storm so a raider can pick the bats out against the sky.
 */
public class CinderBatRenderer extends BatRenderer {
    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/entity/cinder_bat.png");
    private static final RenderType GLOW = RenderType.eyes(
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/entity/cinder_bat_glowmask.png"));

    public CinderBatRenderer(EntityRendererProvider.Context context) {
        super(context);
        addLayer(new EyesLayer<Bat, BatModel>(this) {
            @Override
            public RenderType renderType() {
                return GLOW;
            }
        });
    }

    @Override
    public ResourceLocation getTextureLocation(Bat bat) {
        return TEXTURE;
    }
}
