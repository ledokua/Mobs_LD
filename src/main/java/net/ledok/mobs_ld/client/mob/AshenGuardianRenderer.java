package net.ledok.mobs_ld.client.mob;

import net.ledok.mobs_ld.MobsLdMod;
import net.minecraft.client.model.ZombieModel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ZombieRenderer;
import net.minecraft.client.renderer.entity.layers.EyesLayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.monster.Zombie;

/**
 * The World-Breaker's Ashen Guardian: ash-grey cracked skin under a blackened great-helm with a burning visor, a
 * scorched tabard over charred mail, and ember seams. Visor, seams and knuckles glow, so guardians read as the
 * dragon's own and never as stray vanilla zombies.
 */
public class AshenGuardianRenderer extends ZombieRenderer {
    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/entity/ashen_guardian.png");
    private static final RenderType GLOW = RenderType.eyes(
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/entity/ashen_guardian_glowmask.png"));

    public AshenGuardianRenderer(EntityRendererProvider.Context context) {
        super(context);
        addLayer(new EyesLayer<Zombie, ZombieModel<Zombie>>(this) {
            @Override
            public RenderType renderType() {
                return GLOW;
            }
        });
    }

    @Override
    public ResourceLocation getTextureLocation(Zombie entity) {
        return TEXTURE;
    }
}
