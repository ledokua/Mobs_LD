package net.ledok.mobs_ld.mixin;

import net.ledok.mobs_ld.mob.behaviour.MobBehaviours;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.MagmaCube;
import net.minecraft.world.entity.monster.Slime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hosted Magma Cubes deal damage with their marked landing, while retaining their movement and splits. */
@Mixin(Slime.class)
abstract class SlimeContactDamageMixin {
    @Inject(method = "dealDamage", at = @At("HEAD"), cancellable = true)
    private void mobs_ld$skipUnmarkedTouch(LivingEntity victim, CallbackInfo ci) {
        Slime slime = (Slime) (Object) this;
        if (slime instanceof MagmaCube && !slime.level().isClientSide() && MobBehaviours.forMob(slime) != null) {
            ci.cancel();
        }
    }
}
