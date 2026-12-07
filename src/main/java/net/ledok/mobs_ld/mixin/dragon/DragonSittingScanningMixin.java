package net.ledok.mobs_ld.mixin.dragon;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.ledok.mobs_ld.mob.host.dragon.DragonAdapter;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonSittingScanningPhase;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A dragon sitting on the portal looks for a player by "nearest" twice ({@link DragonAdapter#choosePlayer}): whom to
 * turn to and roar at (within 20 blocks and 10 of its height), and whom to charge as it takes off (within 150). For a
 * hosted dragon the engine's threat target goes first when it fits those limits, and only players the engine allows
 * are found. Both calls are wrapped.
 */
@Mixin(DragonSittingScanningPhase.class)
public class DragonSittingScanningMixin {
    @WrapOperation(method = "doServerTick()V", require = 2, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getNearestPlayer(Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Lnet/minecraft/world/entity/LivingEntity;DDD)Lnet/minecraft/world/entity/player/Player;"))
    private Player mobs_ld$engineTarget(Level level, TargetingConditions conditions, LivingEntity searcher, double x,
                                        double y, double z, Operation<Player> original) {
        return DragonAdapter.choosePlayer(level, conditions, searcher, x, y, z,
                () -> original.call(level, conditions, searcher, x, y, z));
    }
}
