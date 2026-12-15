package net.ledok.mobs_ld.mixin;

import net.ledok.mobs_ld.mob.ColossusSurfacePhysics;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A player who left a walkable colossus (the World-Breaker's back, wings, neck or sky deck) less than
 * {@link ColossusSurfacePhysics#FALL_GRACE_TICKS} ago takes no fall damage on landing. The per-tick reset in
 * {@link ColossusSurfacePhysics#resolveAfterMove} keeps the distance at zero; this catches the landing tick itself.
 */
@Mixin(Player.class)
public abstract class PlayerFallGraceMixin {
    @Inject(method = "causeFallDamage", at = @At("HEAD"), cancellable = true)
    private void mobs_ld$noFallDamageOffTheDragon(float fallDistance, float multiplier, DamageSource source,
                                                  CallbackInfoReturnable<Boolean> cir) {
        if (ColossusSurfacePhysics.inFallGrace((Player) (Object) this)) {
            cir.setReturnValue(false);
        }
    }
}
