package net.ledok.mobs_ld.mixin.dragon;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.ledok.mobs_ld.mob.host.dragon.DragonAdapter;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonHoldingPatternPhase;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The holding pattern picks whom to strafe by "nearest" ({@link DragonAdapter#choosePlayer}): for a hosted dragon the
 * engine's threat target goes first, and only players the engine allows are found. The landing approach's search (only
 * which side it comes in from) stays vanilla. The searching dragon is the call's own argument, so an unhosted dragon
 * pays one type check and a field read.
 */
@Mixin(DragonHoldingPatternPhase.class)
public class DragonHoldingPatternMixin {
    @WrapOperation(method = "findNewTarget()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getNearestPlayer(Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Lnet/minecraft/world/entity/LivingEntity;DDD)Lnet/minecraft/world/entity/player/Player;"))
    private Player mobs_ld$engineTarget(Level level, TargetingConditions conditions, LivingEntity searcher, double x,
                                        double y, double z, Operation<Player> original) {
        return DragonAdapter.choosePlayer(level, conditions, searcher, x, y, z,
                () -> original.call(level, conditions, searcher, x, y, z));
    }
}
