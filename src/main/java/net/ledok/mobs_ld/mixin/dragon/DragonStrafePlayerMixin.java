package net.ledok.mobs_ld.mixin.dragon;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.ledok.mobs_ld.mob.host.dragon.DragonAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.AbstractDragonPhaseInstance;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonStrafePlayerPhase;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * The strafe of a hosted dragon:
 * <ul>
 *   <li>every strafe gets its target through {@code setTarget} (from the holding pattern, and when a player breaks a
 *       crystal): it strafes its engine target instead ({@link DragonAdapter#strafeTarget}), so threat and taunts steer
 *       its fireballs;</li>
 *   <li>its fireball (the shoot sound and the fireball) goes through the {@code fireball} host option
 *       ({@link DragonAdapter#onStrafeFireball}): vanilla's, none, or an ability at the strafe's target. The strafe
 *       still ends into its holding pattern as vanilla's does.</li>
 * </ul>
 * Extends the phase base class only to read its {@code dragon} field.
 */
@Mixin(DragonStrafePlayerPhase.class)
public abstract class DragonStrafePlayerMixin extends AbstractDragonPhaseInstance {
    @Shadow
    @Nullable
    private LivingEntity attackTarget;

    private DragonStrafePlayerMixin(EnderDragon dragon) {
        super(dragon);
    }

    @ModifyVariable(method = "setTarget(Lnet/minecraft/world/entity/LivingEntity;)V", at = @At("HEAD"), argsOnly = true)
    private LivingEntity mobs_ld$threatTarget(LivingEntity target) {
        return DragonAdapter.strafeTarget(this.dragon, target);
    }

    /** The shoot sound (level event 1017) only plays with vanilla's fireball. */
    @WrapWithCondition(method = "doServerTick()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;levelEvent(Lnet/minecraft/world/entity/player/Player;ILnet/minecraft/core/BlockPos;I)V"))
    private boolean mobs_ld$shootSound(Level level, @Nullable Player player, int event, BlockPos pos, int data) {
        return DragonAdapter.vanillaFireball(this.dragon);
    }

    @WrapOperation(method = "doServerTick()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean mobs_ld$fireball(Level level, Entity fireball, Operation<Boolean> original) {
        if (DragonAdapter.onStrafeFireball(this.dragon, this.attackTarget)) {
            return original.call(level, fireball);
        }
        fireball.discard();
        return false;
    }
}
