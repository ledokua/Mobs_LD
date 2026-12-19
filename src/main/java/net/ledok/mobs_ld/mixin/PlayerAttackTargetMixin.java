package net.ledok.mobs_ld.mixin;

import net.ledok.mobs_ld.mob.combat.MeleeSwing;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks the entity a player's swing is aimed at, so its sweep hits on others can be told apart ({@link MeleeSwing}). */
@Mixin(Player.class)
public abstract class PlayerAttackTargetMixin {
    @Inject(method = "attack", at = @At("HEAD"))
    private void mobs_ld$swingStarts(Entity target, CallbackInfo ci) {
        MeleeSwing.start(target);
    }

    @Inject(method = "attack", at = @At("RETURN"))
    private void mobs_ld$swingEnds(Entity target, CallbackInfo ci) {
        MeleeSwing.end();
    }
}
