package net.ledok.mobs_ld.mob.behaviour.event;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.mobs_ld.mob.combat.AbilityRun;
import net.ledok.mobs_ld.mob.combat.SummonBond;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Applies mob effects and/or instant healing without damage: to the mob itself ({@code radius} 0, e.g. a self-buff),
 * to every enemy within {@code radius} blocks (e.g. a roar that slows), to the ability's aim alone
 * ({@code on: aim}, credited to the mob), or to a bound add's live summoner ({@code on: summoner}, e.g. a timed
 * add empowering and healing its boss when left unbroken).
 */
public record EffectEvent(
        double at,
        double radius,
        List<HitSpec.EffectSpec> effects,
        On on,
        double heal,
        double healPercent,
        boolean stackAmplifier,
        int maxAmplifier
) implements AbilityEvent.Instant {
    public EffectEvent(double at, double radius, List<HitSpec.EffectSpec> effects, On on) {
        this(at, radius, effects, on, 0.0, 0.0, false, 4);
    }

    public static final MapCodec<EffectEvent> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.DOUBLE.fieldOf("at").forGetter(EffectEvent::at),
            Codec.doubleRange(0.0, 256.0).optionalFieldOf("radius", 0.0).forGetter(EffectEvent::radius),
            HitSpec.EffectSpec.CODEC.listOf().optionalFieldOf("effects", List.of()).forGetter(EffectEvent::effects),
            On.CODEC.optionalFieldOf("on", On.AROUND).forGetter(EffectEvent::on),
            Codec.doubleRange(0.0, 10000.0).optionalFieldOf("heal", 0.0).forGetter(EffectEvent::heal),
            Codec.doubleRange(0.0, 1.0).optionalFieldOf("heal_percent", 0.0).forGetter(EffectEvent::healPercent),
            Codec.BOOL.optionalFieldOf("stack_amplifier", false).forGetter(EffectEvent::stackAmplifier),
            Codec.intRange(0, 10).optionalFieldOf("max_amplifier", 4).forGetter(EffectEvent::maxAmplifier)
    ).apply(i, EffectEvent::new));

    @Override
    public String type() {
        return "effect";
    }

    @Override
    public void fire(AbilityRun run) {
        if (on == On.AIM) {
            LivingEntity aim = run.aim();
            if (aim != null && aim.isAlive()) {
                applyTo(aim, run.mob(), run.level(), false);
            }
            return;
        }
        if (on == On.SUMMONER) {
            SummonBond bond = SummonBond.of(run.mob());
            if (bond == null) {
                return;
            }
            Entity owner = run.level().getEntity(bond.summoner());
            if (owner instanceof LivingEntity summoner && summoner.isAlive()) {
                applyTo(summoner, run.mob(), run.level(), true);
                emitSummonerTether(run.level(), run.mob(), summoner);
            }
            return;
        }
        if (radius <= 0.0) {
            applyTo(run.mob(), null, run.level(), false);
            return;
        }
        for (LivingEntity victim : run.enemiesNear(new AABB(run.mob().blockPosition()).inflate(radius))) {
            if (victim.distanceToSqr(run.mob()) <= radius * radius) {
                applyTo(victim, run.mob(), run.level(), false);
            }
        }
    }

    private void applyTo(LivingEntity target, Entity source, ServerLevel level, boolean showEmpowerFeedback) {
        float amount = healAmount(target.getMaxHealth(), heal, healPercent);
        if (amount > 0.0F) {
            target.heal(amount);
            if (showEmpowerFeedback) {
                level.sendParticles(ParticleTypes.HEART,
                        target.getX(), target.getY() + target.getBbHeight() * 0.65, target.getZ(),
                        12, target.getBbWidth() * 0.45, target.getBbHeight() * 0.3, target.getBbWidth() * 0.45, 0.02);
            }
        }
        boolean appliedEffect = false;
        for (HitSpec.EffectSpec effect : effects) {
            var resolved = effect.instance();
            if (resolved.isEmpty()) {
                continue;
            }
            MobEffectInstance instance = resolved.get();
            if (stackAmplifier) {
                MobEffectInstance existing = target.getEffect(instance.getEffect());
                if (existing != null) {
                    int stacked = nextAmplifier(existing.getAmplifier(), instance.getAmplifier(), maxAmplifier);
                    int duration = Math.max(existing.getDuration(), instance.getDuration());
                    instance = new MobEffectInstance(instance.getEffect(), duration, stacked,
                            instance.isAmbient(), instance.isVisible(), instance.showIcon());
                }
            }
            if (source != null) {
                target.addEffect(instance, source);
            } else {
                target.addEffect(instance);
            }
            appliedEffect = true;
        }
        if (showEmpowerFeedback && appliedEffect) {
            level.sendParticles(ParticleTypes.ANGRY_VILLAGER,
                    target.getX(), target.getY() + target.getBbHeight() * 0.8, target.getZ(),
                    8, target.getBbWidth() * 0.4, 0.35, target.getBbWidth() * 0.4, 0.02);
        }
    }

    private static void emitSummonerTether(ServerLevel level, Entity add, LivingEntity summoner) {
        Vec3 from = add.position().add(0.0, Math.max(0.5, add.getBbHeight() * 0.55), 0.0);
        Vec3 to = summoner.position().add(0.0, summoner.getBbHeight() * 0.55, 0.0);
        double distance = from.distanceTo(to);
        int steps = Mth.clamp((int) Math.ceil(distance * 2.0), 6, 28);
        for (int s = 0; s <= steps; s++) {
            double t = (double) s / steps;
            double arc = Math.sin(t * Math.PI) * Math.min(2.2, distance * 0.18 + 0.5);
            double x = Mth.lerp(t, from.x, to.x);
            double y = Mth.lerp(t, from.y, to.y) + arc;
            double z = Mth.lerp(t, from.z, to.z);
            level.sendParticles(ParticleTypes.END_ROD, x, y, z, 1, 0.05, 0.05, 0.05, 0.01);
        }
    }

    /** Computes the instant heal amount from optional flat HP and fraction of {@code maxHealth}. */
    public static float healAmount(double maxHealth, double flatHeal, double percentHeal) {
        double total = Math.max(0.0, flatHeal) + Math.max(0.0, maxHealth) * Math.max(0.0, percentHeal);
        return (float) total;
    }

    /** Computes the stacked 0-based amplifier when {@code stack_amplifier} is enabled, capped at {@code maxAmplifier}. */
    public static int nextAmplifier(int existingAmplifier, int specAmplifier, int maxAmplifier) {
        int step = Math.max(1, specAmplifier + 1);
        return Math.min(maxAmplifier, Math.max(existingAmplifier, -1) + step);
    }

    /** Who gets the effects and/or heal. */
    public enum On implements StringRepresentable {
        /** The mob itself ({@code radius} 0) or every enemy within {@code radius} (as effects always worked). */
        AROUND("around"),
        /** The ability's aim (if it is alive); {@code radius} is not used. */
        AIM("aim"),
        /** A bound add's live summoner (resolved from {@link SummonBond}); {@code radius} is not used. */
        SUMMONER("summoner");

        public static final Codec<On> CODEC = StringRepresentable.fromEnum(On::values);
        private final String name;

        On(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }
}
