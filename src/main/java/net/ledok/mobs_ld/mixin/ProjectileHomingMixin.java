package net.ledok.mobs_ld.mixin;

import net.ledok.mobs_ld.mob.combat.HomingShots;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileDeflection;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The one door every projectile's collision goes through (fireballs, skulls, shulker bullets, arrows, throwables):
 * a projectile a {@code homing} event fired never reaches its vanilla impact (a dragon fireball's own breath cloud, a
 * fireball's fire or blast, a bullet's levitation); {@link HomingShots#intercept} deals the shot's own hit and impact
 * instead. Every other projectile pays one map lookup and a tag check, server side only.
 */
@Mixin(Projectile.class)
public class ProjectileHomingMixin {
    @Inject(method = "hitTargetOrDeflectSelf", at = @At("HEAD"), cancellable = true)
    private void mobs_ld$homingImpact(HitResult result, CallbackInfoReturnable<ProjectileDeflection> cir) {
        Projectile self = (Projectile) (Object) this;
        if (!self.level().isClientSide() && HomingShots.intercept(self, result)) {
            cir.setReturnValue(ProjectileDeflection.NONE);
        }
    }
}
