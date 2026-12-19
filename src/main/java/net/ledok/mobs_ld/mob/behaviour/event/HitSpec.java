package net.ledok.mobs_ld.mob.behaviour.event;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.mobs_ld.mob.behaviour.MobBehaviour;
import net.ledok.mobs_ld.mob.behaviour.MobBehaviours;
import net.ledok.mobs_ld.mob.combat.AbilityRun;
import net.ledok.mobs_ld.mob.combat.CombatTargets;
import net.ledok.mobs_ld.mob.combat.EnvironmentInteractions;
import net.ledok.mobs_ld.mob.host.HostAdapters;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * What landing a hit does to one victim.
 *
 * <p>The damage is either {@code damage} (a multiplier on the mob's live {@code attack_damage}, the LdMob way) or
 * {@code amount}: absolute raw damage at level 0 on Normal, multiplied at hit time by R = the mob's live
 * {@code attack_damage} / the {@code attack_damage} its behaviour declares in {@code base_attributes} (1 if it declares
 * none). R is 1 for an unscaled mob and carries whatever scales its attack damage (Dungeon Difficulty levels, soft
 * enrage), so a balance sheet can list every hit as one number. Neither set = {@code damage: 1}.
 *
 * @param damage     multiplier on the mob's {@code attack_damage} attribute
 * @param amount     absolute damage at level 0 / Normal (times R); not together with {@code damage}
 * @param damageType damage type id (any datapack's); default: the hitter's usual type ({@code minecraft:mob_attack}
 *                   for ability hits, vanilla's {@code minecraft:wither_skull} for skulls)
 * @param knockback  horizontal push away from the hit origin
 * @param knockUp    upward launch speed (0.4 is about a jump)
 * @param pull       horizontal pull toward the hit origin (e.g. claw hooks, vortex drag); 0 = none
 * @param slamDown   downward spike velocity applied to airborne victims (e.g. lightning bolts, root undertow); 0 = none
 * @param stacks     a landed hit puts one stack on the victim that makes this mob's later hits on them stronger (see
 *                   {@link Stacks}); ability hits only (not skulls)
 * @param ignite     seconds the victim burns once the hit lands (0 = no fire); an existing longer burn is kept
 */
public record HitSpec(Optional<Double> damage, Optional<Double> amount, Optional<ResourceLocation> damageType,
                      List<EffectSpec> effects, double knockback, double knockUp, double pull, double slamDown,
                      Optional<Stacks> stacks, double ignite) {
    public static final HitSpec DEFAULT = new HitSpec(Optional.empty(), Optional.empty(), Optional.empty(), List.of(),
            0.4, 0.0, 0.0, 0.0, Optional.empty(), 0.0);
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<EntityType<?>> NO_ATTACK_DAMAGE = new HashSet<>();
    private static final Set<ResourceLocation> UNKNOWN_TYPES = new HashSet<>();
    private static final ResourceLocation ATTACK_DAMAGE = BuiltInRegistries.ATTRIBUTE.getKey(Attributes.ATTACK_DAMAGE.value());

    public static final Codec<HitSpec> CODEC = RecordCodecBuilder.<HitSpec>create(i -> i.group(
            Codec.DOUBLE.optionalFieldOf("damage").forGetter(HitSpec::damage),
            Codec.doubleRange(0.0, 1.0e6).optionalFieldOf("amount").forGetter(HitSpec::amount),
            ResourceLocation.CODEC.optionalFieldOf("damage_type").forGetter(HitSpec::damageType),
            EffectSpec.CODEC.listOf().optionalFieldOf("effects", List.of()).forGetter(HitSpec::effects),
            Codec.DOUBLE.optionalFieldOf("knockback", 0.4).forGetter(HitSpec::knockback),
            Codec.DOUBLE.optionalFieldOf("knock_up", 0.0).forGetter(HitSpec::knockUp),
            Codec.doubleRange(0.0, 4.0).optionalFieldOf("pull", 0.0).forGetter(HitSpec::pull),
            Codec.doubleRange(0.0, 4.0).optionalFieldOf("slam_down", 0.0).forGetter(HitSpec::slamDown),
            Stacks.CODEC.optionalFieldOf("stacks").forGetter(HitSpec::stacks),
            Codec.doubleRange(0.0, 3600.0).optionalFieldOf("ignite", 0.0).forGetter(HitSpec::ignite)
    ).apply(i, HitSpec::new)).validate(HitSpec::validate);

    private static DataResult<HitSpec> validate(HitSpec spec) {
        return spec.damage.isPresent() && spec.amount.isPresent()
                ? DataResult.error(() -> "A hit sets both 'damage' (x attack_damage) and 'amount' (absolute); use one")
                : DataResult.success(spec);
    }

    /**
     * Damages, debuffs and pushes {@code victim} for the running ability; {@code from} is where the blow came from.
     * The damage is times the stacks this mob's hits have put on the victim ({@link Stacks}); this hit's own stack (if
     * it lands) only counts from the next hit on.
     */
    public void apply(AbilityRun run, LivingEntity victim, Vec3 from) {
        tryApply(run, victim, from);
    }

    /**
     * Same as {@link #apply}, returning {@code true} when the hit landed (not blocked, evaded or invulnerable) and its
     * attached effects were applied.
     */
    public boolean tryApply(AbilityRun run, LivingEntity victim, Vec3 from) {
        Mob mob = run.mob();
        float amount = (float) (rawDamage(mob) * run.combat().stackMultiplier(victim));
        // Ability hits are authored beats that each land at most once per event; vanilla's 10-tick hurt immunity
        // would silently swallow a combo's second blow or a slash right after a trample.
        victim.invulnerableTime = 0;
        Vec3 before = victim.getDeltaMovement();
        boolean marked = victim.hurtMarked;
        DamageSource source = damageSource(mob.level(), mob, mob, () -> mob.damageSources().mobAttack(mob));
        boolean hurt = amount <= 0.0F || victim.hurt(source, amount);
        if (!hurt) {
            return false; // blocked, invulnerable or in damage cooldown: no rider effects either
        }
        // hurt() also shoves the victim by vanilla's fixed 0.4, which knocks a player out of a combo's next beat; the
        // push is exactly the authored one below, so undo vanilla's (keeping a sync another hit already queued).
        victim.setDeltaMovement(before);
        victim.hurtMarked = marked;
        run.combat().trace(String.format("hit %s for %.1f at %.1f blocks (feet %+.1f vs mob)", victim.getName().getString(),
                amount, CombatTargets.distance(mob, victim), victim.getY() - mob.getY()));
        applyEffects(victim, mob);
        EnvironmentInteractions.onElementalTargetReaction(run.level(), victim, damageType.orElse(null), ignite);
        stacks.ifPresent(spec -> run.combat().addStack(victim, spec));
        if (knockback > 0.0 || knockUp > 0.0 || pull > 0.0 || slamDown > 0.0) {
            double dx = victim.getX() - from.x;
            double dz = victim.getZ() - from.z;
            if (dx * dx + dz * dz <= 1.0e-6) {
                // Standing right on the origin (a still target of an `origin: target` slam): push away from the mob.
                dx = victim.getX() - mob.getX();
                dz = victim.getZ() - mob.getZ();
                if (dx * dx + dz * dz <= 1.0e-6) {
                    Vec3 ahead = AbilityRun.forward(mob.getYRot());
                    dx = ahead.x;
                    dz = ahead.z;
                }
            }
            double resist = Math.max(0.0, 1.0 - victim.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE));
            // Pulls and slams still partly move heavily armored players so boss displacement mechanics stay legible.
            double interactiveScale = 0.35 + 0.65 * resist;
            if (knockback > 0.0) {
                victim.knockback(knockback, -dx, -dz);
                EnvironmentInteractions.onKnockbackWallSlam(run.level(), victim, dx, dz, knockback);
            }
            if (pull > 0.0) {
                double dist = Math.hypot(dx, dz);
                if (dist > 1.1) {
                    double step = Math.min(dist - 0.8, pull * interactiveScale);
                    Vec3 motion = victim.getDeltaMovement();
                    victim.setDeltaMovement(
                            motion.x - (dx / dist) * step,
                            motion.y,
                            motion.z - (dz / dist) * step
                    );
                }
            }
            // A plain launch keeps the full knockback-resistance rule it always had (the Wither's and Warden's hits);
            // only hits that also pull or slam use the softened scale, so those mechanics still move heavy players.
            double upScale = pull > 0.0 || slamDown > 0.0 ? interactiveScale : resist;
            if (knockUp > 0.0 && upScale > 0.0) {
                Vec3 motion = victim.getDeltaMovement();
                victim.setDeltaMovement(motion.x, Math.max(motion.y, knockUp * upScale), motion.z);
            }
            if (slamDown > 0.0 && !victim.onGround()) {
                Vec3 motion = victim.getDeltaMovement();
                victim.setDeltaMovement(motion.x, Math.min(motion.y, -slamDown * interactiveScale), motion.z);
            }
            victim.hurtMarked = true; // sync the new velocity to players
        }
        return true;
    }

    /**
     * Puts this hit's effects and fire on {@code victim}, credited to {@code source} (call only once the hit has
     * landed). Fire immunity and Fire Resistance work as for any burn.
     */
    public void applyEffects(LivingEntity victim, Entity source) {
        for (EffectSpec effect : effects) {
            effect.instance().ifPresent(instance -> victim.addEffect(instance, source));
        }
        if (ignite > 0.0) {
            victim.igniteForTicks((int) Math.round(ignite * 20.0));
        }
    }

    /** The raw damage {@code mob} deals with this hit now, before the victim's armour and difficulty scaling. */
    public float rawDamage(Mob mob) {
        if (amount.isPresent()) {
            return (float) (amount.get() * damageScale(mob));
        }
        return (float) (damage.orElse(1.0) * attackDamage(mob));
    }

    /**
     * R: the mob's live {@code attack_damage} over the base its behaviour declares ({@code base_attributes}, else
     * {@code reference_attributes}; 1 when it declares neither, or a non-positive one). Multiplies every
     * {@code amount}.
     */
    public static double damageScale(Mob mob) {
        return damageScale(attackDamage(mob), MobBehaviours.forMob(mob));
    }

    /** R for a mob whose live {@code attack_damage} is {@code attackDamage}, running {@code behaviour} (or none). */
    public static double damageScale(double attackDamage, MobBehaviour behaviour) {
        double declared = behaviour == null ? 0.0 : behaviour.declaredBase(ATTACK_DAMAGE).orElse(0.0);
        return attackDamage / (declared <= 0.0 ? 1.0 : declared);
    }

    /**
     * The source this hit deals: {@code damage_type} with the given entities, or {@code fallback} when it sets none
     * (or names a type the server does not have, reported once).
     */
    public DamageSource damageSource(Level level, Entity direct, Entity causing, Supplier<DamageSource> fallback) {
        if (damageType.isEmpty()) {
            return fallback.get();
        }
        Optional<Holder.Reference<DamageType>> type = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolder(ResourceKey.create(Registries.DAMAGE_TYPE, damageType.get()));
        if (type.isEmpty()) {
            synchronized (UNKNOWN_TYPES) {
                if (UNKNOWN_TYPES.add(damageType.get())) {
                    LOGGER.warn("Mob behaviour hit uses unknown damage type {}; dealing its default type instead",
                            damageType.get());
                }
            }
            return fallback.get();
        }
        return new DamageSource(type.get(), direct, causing);
    }

    /**
     * The mob's attack damage; for mobs without the attribute their host adapter's fallback (the Ender Dragon's 1), else
     * 0 (cow, ghast, bat), with one warning per type.
     */
    private static double attackDamage(Mob mob) {
        AttributeInstance attribute = mob.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attribute != null) {
            return attribute.getValue();
        }
        double fallback = HostAdapters.get(mob.getType()).attackDamageFallback(mob);
        if (fallback > 0.0) {
            return fallback;
        }
        synchronized (NO_ATTACK_DAMAGE) {
            if (NO_ATTACK_DAMAGE.add(mob.getType())) {
                LOGGER.warn("Mob behaviour hits on {} deal no damage: it has no attack_damage attribute (knockback and "
                        + "effects still apply)", BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()));
            }
        }
        return 0.0;
    }

    /**
     * A per-victim stack this hit leaves (the Warden's Sculk Brand): each stack of {@code id} on a player makes this
     * mob's later hits on them {@code per_stack} stronger ({@code 1 + per_stack x stacks}, several ids multiply), at
     * most {@code max} stacks; each new stack restarts the {@code duration} (seconds) of all of them, and they all go
     * when it runs out, or when the mob resets or dies. Only while at least {@code min_players} players fight the mob
     * (0 = always). Not a mob effect: milk and cleanses do not remove it. The victim sees an action-bar line,
     * {@code mobs_ld.stacks.<id>} with the count as its argument.
     */
    public record Stacks(String id, double perStack, int max, double duration, int minPlayers) {
        public static final Codec<Stacks> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("id").forGetter(Stacks::id),
                Codec.doubleRange(0.0, 100.0).fieldOf("per_stack").forGetter(Stacks::perStack),
                Codec.intRange(1, 100).optionalFieldOf("max", 1).forGetter(Stacks::max),
                Codec.doubleRange(0.05, 3600.0).fieldOf("duration").forGetter(Stacks::duration),
                Codec.intRange(0, 64).optionalFieldOf("min_players", 0).forGetter(Stacks::minPlayers)
        ).apply(i, Stacks::new));

        /** The action-bar line's translation key. */
        public String messageKey() {
            return "mobs_ld.stacks." + id;
        }
    }

    /** A mob effect by registry id (any mod's, e.g. {@code spell_engine:bleed}); seconds, 0-based amplifier. */
    public record EffectSpec(ResourceLocation id, double duration, int amplifier) {
        private static final Logger LOGGER = LogUtils.getLogger();
        private static final Set<ResourceLocation> WARNED = new HashSet<>();

        public static final Codec<EffectSpec> CODEC = RecordCodecBuilder.create(i -> i.group(
                ResourceLocation.CODEC.fieldOf("id").forGetter(EffectSpec::id),
                Codec.doubleRange(0.0, 86400.0).fieldOf("duration").forGetter(EffectSpec::duration),
                Codec.intRange(0, 255).optionalFieldOf("amplifier", 0).forGetter(EffectSpec::amplifier)
        ).apply(i, EffectSpec::new));

        /** Resolved at use time, so a datapack may name effects from optional mods; missing ones are skipped. */
        public Optional<MobEffectInstance> instance() {
            Optional<Holder.Reference<MobEffect>> effect = BuiltInRegistries.MOB_EFFECT.getHolder(id);
            if (effect.isEmpty()) {
                synchronized (WARNED) {
                    if (WARNED.add(id)) {
                        LOGGER.warn("Mob behaviour applies unknown effect {}; skipping it", id);
                    }
                }
                return Optional.empty();
            }
            return Optional.of(new MobEffectInstance(effect.get(), (int) Math.round(duration * 20.0), amplifier));
        }
    }
}
