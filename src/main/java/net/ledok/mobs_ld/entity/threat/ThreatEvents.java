package net.ledok.mobs_ld.entity.threat;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.ledok.mobs_ld.MobsLdMod;
import net.ledok.mobs_ld.config.ThreatConfig;
import net.ledok.mobs_ld.mob.behaviour.MobBehaviours;
import net.ledok.mobs_ld.registry.ModAttributes;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

import java.util.UUID;

/**
 * Wires damage from players and their summons into the threat tables. Registered once from the mod initializer.
 *
 * <p>Summons are MMO-style threat holders: a player-owned entity that can be attacked (a tamed wolf, a Spell
 * Engine spirit wolf or frost elemental) builds its own threat and can pull and tank the mob. A summon that
 * cannot be targeted (Spell Engine's unattackable turrets, which report {@code isInvulnerable()}) would leave the
 * mob chasing nothing, so its threat is credited to its owner instead. The owner of a targetable summon also earns
 * {@link ThreatConfig#summonOwnerThreatShare} of the summon's threat.
 */
public final class ThreatEvents {
    private static final String MOD_PACKAGE = MobsLdMod.class.getPackageName();
    /** Effect levels that count for buff and debuff threat. */
    private static final int MAX_EFFECT_LEVELS = 5;

    private ThreatEvents() {
    }

    public static void register() {
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamageTaken, damageTaken, blocked) -> {
            if (damageTaken <= 0.0f || !(entity instanceof Mob mob) || !(entity instanceof ThreatHolder holder)) {
                return;
            }
            if (!shouldThreatTarget(mob)) {
                return; // mob has no threat goal (e.g. a passive vanilla mob) — don't bother tracking it
            }
            LivingEntity attacker = threatSource(source.getEntity());
            if (attacker != null) {
                double threat = damageTaken * ThreatConfig.get().threatPerDamage * threatMultiplier(attacker);
                addThreat(holder.getThreatTable(), attacker, threat);
            }
        });
    }

    /**
     * Credits {@code healed} points of health restored to {@code patient} by {@code healer} (a player, a summon or
     * the owner of an untargetable one, as for damage) to every mob already fighting the patient: its threat table
     * has the patient on it, or it is targeting the patient. Called by the heal hooks (Spell Engine, potions).
     */
    public static void onHeal(Entity healer, LivingEntity patient, float healed) {
        ThreatConfig cfg = ThreatConfig.get();
        if (healed <= 0.0F || cfg.threatPerHeal <= 0.0 || patient.level().isClientSide()) {
            return;
        }
        LivingEntity source = threatSource(healer);
        if (source == null) {
            return;
        }
        creditFightingMobs(patient, source, healed * cfg.threatPerHeal * threatMultiplier(source));
    }

    /**
     * Buff and debuff threat for an effect newly put on {@code target} by {@code applier} (see
     * LivingEntityEffectThreatMixin): a harmful effect on a threat-tracking mob credits the applier on that mob; a
     * beneficial one credits the applier on every mob fighting the target, like a heal. This mod's own taunt and
     * provoke effects run their own threat rules and are skipped.
     */
    public static void onEffectAdded(LivingEntity target, MobEffectInstance effect, Entity applier) {
        if (applier == null || target.level().isClientSide()
                || effect.getEffect().unwrapKey().map(key -> key.location().getNamespace().equals(MobsLdMod.MOD_ID)).orElse(false)) {
            return;
        }
        LivingEntity source = threatSource(applier);
        if (source == null || source == target) {
            return; // self-buffs from the player's own gear or potions are not a play for aggro
        }
        ThreatConfig cfg = ThreatConfig.get();
        // Capped: a command-given amplifier 255 must not hand out hundreds of levels' worth of threat.
        double levels = Math.min(Math.max(effect.getAmplifier(), 0) + 1, MAX_EFFECT_LEVELS);
        MobEffectCategory category = effect.getEffect().value().getCategory();
        if (category == MobEffectCategory.HARMFUL && cfg.threatPerDebuff > 0.0 && target instanceof Mob mob
                && target instanceof ThreatHolder holder && shouldThreatTarget(mob)) {
            addThreat(holder.getThreatTable(), source, cfg.threatPerDebuff * levels * threatMultiplier(source));
        } else if (category == MobEffectCategory.BENEFICIAL && cfg.threatPerBuff > 0.0) {
            creditFightingMobs(target, source, cfg.threatPerBuff * levels * threatMultiplier(source));
        }
    }

    /** Ticks since its last hit given or taken within which a creature still counts as fighting. */
    private static final int COMBAT_WINDOW = 600;

    /** Hit something or was hit by something within the last 30 s (vanilla's own timestamps, no scan). */
    static boolean recentlyInCombat(LivingEntity entity) {
        int now = entity.tickCount;
        // The timestamps, not the references: vanilla forgets who hurt it after 5 s, but keeps when.
        return now - entity.getLastHurtByMobTimestamp() < COMBAT_WINDOW
                || now - entity.getLastHurtMobTimestamp() < COMBAT_WINDOW;
    }

    /** Adds {@code threat} for {@code source} on every mob near {@code patient} that is already fighting it. */
    private static void creditFightingMobs(LivingEntity patient, LivingEntity source, double threat) {
        if (!recentlyInCombat(patient)) {
            return; // nobody can be fighting it: skip the box scan (audit L22, group buffs out of combat)
        }
        UUID patientId = patient.getUUID();
        AABB around = patient.getBoundingBox().inflate(ThreatConfig.get().healThreatRadius);
        for (Mob mob : patient.level().getEntitiesOfClass(Mob.class, around, Mob::isAlive)) {
            if (!(mob instanceof ThreatHolder holder) || !shouldThreatTarget(mob)) {
                continue;
            }
            ThreatTable table = holder.getThreatTable();
            if (table.get(patientId) > 0.0 || mob.getTarget() == patient) {
                addThreat(table, source, threat);
            }
        }
    }

    /**
     * Whether {@code mob} should run the threat-targeting goal. This mod's own mobs always do, and so does any mob
     * its type's behaviour applies to (the ability engine aims by threat; see {@link MobBehaviours#forMob}); other
     * vanilla and modded mobs are gated by config. Called once per mob at construction (see MobThreatMixin) and on every threat event.
     */
    public static boolean shouldThreatTarget(Mob mob) {
        if (mob.getClass().getName().startsWith(MOD_PACKAGE) || MobBehaviours.forMob(mob) != null) {
            return true; // our own mobs and behaviour hosts: always threat-aware
        }
        ThreatConfig cfg = ThreatConfig.get();
        if (!cfg.affectVanillaMobs) {
            return false;
        }
        return !cfg.vanillaMonstersOnly || mob instanceof Monster;
    }

    /**
     * Who earns the threat for damage dealt by {@code attacker}: the player, a targetable player-owned summon
     * itself, or the owner of an untargetable one. Null for anything else (wild mobs, unowned entities).
     */
    private static LivingEntity threatSource(Entity attacker) {
        if (attacker instanceof Player player) {
            return player.isSpectator() ? null : player;
        }
        if (!ThreatConfig.get().summonThreat
                || !(attacker instanceof LivingEntity summon)
                || !(attacker instanceof OwnableEntity ownable)
                || !(ownable.getOwner() instanceof Player owner)
                || owner.isSpectator()) {
            return null;
        }
        return summon.canBeSeenAsEnemy() ? summon : owner;
    }

    /**
     * Adds {@code threat} for {@code source} and, when the source is a player-owned summon, the configured share of it
     * for the owner too ({@link ThreatConfig#summonOwnerThreatShare}).
     */
    private static void addThreat(ThreatTable table, LivingEntity source, double threat) {
        table.add(source.getUUID(), threat);
        double share = ThreatConfig.get().summonOwnerThreatShare;
        if (share > 0.0 && !(source instanceof Player) && source instanceof OwnableEntity ownable
                && ownable.getOwner() instanceof Player owner && !owner.isSpectator()) {
            table.add(owner.getUUID(), threat * share);
        }
    }

    /** Threat scaling from the {@code mobs_ld:threat_multiplier} attribute (1.0 if absent, e.g. on summons). */
    private static double threatMultiplier(LivingEntity entity) {
        AttributeInstance instance = entity.getAttribute(ModAttributes.THREAT_MULTIPLIER);
        return instance == null ? 1.0 : instance.getValue();
    }
}
