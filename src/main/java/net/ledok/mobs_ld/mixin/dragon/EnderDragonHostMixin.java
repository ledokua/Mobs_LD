package net.ledok.mobs_ld.mixin.dragon;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.ledok.mobs_ld.mob.behaviour.MobBehaviours;
import net.ledok.mobs_ld.mob.combat.CombatHost;
import net.ledok.mobs_ld.mob.combat.MobCombat;
import net.ledok.mobs_ld.mob.host.dragon.DragonAdapter;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.boss.EnderDragonPart;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies {@link DragonAdapter} to a hosted Ender Dragon. The dragon's AI runs in its own {@code aiStep} (its phase
 * manager), which never calls {@code Mob.serverAiStep} where MobCombatHostMixin ticks the engine, so the engine ticks
 * from here. An untagged dragon never gets a combat: it pays one null check per tick and one tag lookup a second.
 */
@Mixin(EnderDragon.class)
public class EnderDragonHostMixin {
    /**
     * {@link MobBehaviours#generation()} its hosting was last looked at; it is also looked at once a second (one tag
     * lookup) while it has no combat, so a dragon tagged after it spawned is hosted within a second, without a reload.
     */
    @Unique
    private int mobs_ld$generation = -1;

    @Unique
    private EnderDragon mobs_ld$self() {
        return (EnderDragon) (Object) this;
    }

    /**
     * The engine tick, at the head of its AI step (server side): before its phase ticks and flies it, so a phase an
     * ability sets this tick is flown this tick. Never cancels anything.
     */
    @Inject(method = "aiStep()V", at = @At("HEAD"))
    private void mobs_ld$tickEngine(CallbackInfo ci) {
        EnderDragon self = mobs_ld$self();
        if (self.level().isClientSide()) {
            return;
        }
        if (CombatHost.of(self) == null) {
            int generation = MobBehaviours.generation();
            if (generation != mobs_ld$generation || self.tickCount % 20 == 0) {
                mobs_ld$generation = generation;
                DragonAdapter.attachIfHosted(self);
            }
        }
        DragonAdapter.tickEngine(self);
    }

    /** End Crystal healing (1 HP every 10 ticks from its nearest crystal): only with {@code crystal_heal} while hosted. */
    @WrapWithCondition(method = "checkCrystals()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/boss/enderdragon/EnderDragon;setHealth(F)V"))
    private boolean mobs_ld$crystalHeal(EnderDragon self, float health) {
        return DragonAdapter.crystalHeals(self);
    }

    /**
     * Vanilla ends the End's fight when its tracked dragon's death animation finishes, or on {@code /kill}: for a
     * hosted dragon without {@code exit_portal} the fight is only marked over (no vanilla exit portal, gateway or egg).
     * The death itself (animation, experience, removal) is untouched.
     */
    @WrapOperation(method = {"tickDeath()V", "kill()V"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/dimension/end/EndDragonFight;setDragonKilled(Lnet/minecraft/world/entity/boss/enderdragon/EnderDragon;)V"))
    private void mobs_ld$endFight(EndDragonFight fight, EnderDragon dragon, Operation<Void> original) {
        if (!DragonAdapter.endFightOnDeath(fight, dragon)) {
            original.call(fight, dragon);
        }
    }

    /**
     * Every hit on a part reaches the engine through {@code reallyHurt} (LivingEntity.hurt: damage_taken, invulnerable
     * windows, threat, the damage ledger) after vanilla's own part rules (a hit off the head is quartered, sitting
     * phases refuse arrows); with {@code /mobs_ld debug} on, the trace says which part took how much.
     */
    @WrapOperation(method = "hurt(Lnet/minecraft/world/entity/boss/EnderDragonPart;Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/boss/enderdragon/EnderDragon;reallyHurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean mobs_ld$traceHit(EnderDragon self, DamageSource source, float amount, Operation<Boolean> original,
                                     @Local(argsOnly = true) EnderDragonPart part) {
        if (!MobCombat.isDebug() || DragonAdapter.hosted(self) == null) {
            return original.call(self, source, amount);
        }
        float before = self.getHealth();
        boolean hurt = original.call(self, source, amount);
        DragonAdapter.hosted(self).trace(String.format("hit on its %s by %s: %.2f after part rules, health %.1f -> %.1f",
                part.name, source.getMsgId(), amount, before, self.getHealth()));
        return hurt;
    }
}
