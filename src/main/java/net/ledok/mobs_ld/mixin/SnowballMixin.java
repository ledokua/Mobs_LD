package net.ledok.mobs_ld.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.ledok.mobs_ld.mob.combat.SnowballCombat;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Allows vanilla {@link Snowball} entities launched by Mobs_LD's scripted {@code shoot} events (tagged via
 * {@link SnowballCombat}) to deal their authored damage and apply vanilla powder-snow freeze ticks on impact.
 * Untagged player and vanilla Snow Golem snowballs remain 100% unchanged.
 */
@Mixin(Snowball.class)
public abstract class SnowballMixin extends ThrowableItemProjectile {
    protected SnowballMixin(EntityType<? extends ThrowableItemProjectile> type, Level level) {
        super(type, level);
    }

    @WrapOperation(method = "onHitEntity(Lnet/minecraft/world/phys/EntityHitResult;)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean mobs_ld$scriptedSnowballHit(Entity victim, DamageSource source, float amount,
                                                Operation<Boolean> original) {
        if (level().isClientSide()) {
            return original.call(victim, source, amount);
        }
        float customDamage = SnowballCombat.damageOf(this);
        if (customDamage <= 0.0F) {
            return original.call(victim, source, amount);
        }
        boolean landed = original.call(victim, source, Math.max(amount, customDamage));
        if (landed && victim instanceof LivingEntity living && living.isAlive()) {
            int freeze = SnowballCombat.freezeTicksOf(this);
            if (freeze > 0) {
                int extra = living.isInWaterOrRain() ? 35 : 0;
                int cap = living.getTicksRequiredToFreeze() + 30;
                living.setTicksFrozen(Math.min(cap, living.getTicksFrozen() + freeze + extra));
            }
            if (level() instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(ParticleTypes.SNOWFLAKE, living.getX(), living.getY() + 1.0, living.getZ(),
                        8, 0.35, 0.35, 0.35, 0.05);
                serverLevel.playSound(null, living.getX(), living.getY(), living.getZ(),
                        SoundEvents.SNOW_BREAK, SoundSource.HOSTILE, 0.9F, 1.2F);
            }
        }
        return landed;
    }
}
