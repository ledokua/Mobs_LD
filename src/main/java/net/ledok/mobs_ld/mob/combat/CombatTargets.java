package net.ledok.mobs_ld.mob.combat;

import net.ledok.mobs_ld.entity.threat.StealthCompat;
import net.ledok.mobs_ld.entity.threat.ThreatHolder;
import net.ledok.mobs_ld.entity.threat.ThreatTable;
import net.ledok.mobs_ld.mob.behaviour.MobBehaviour;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Who a mob running a behaviour may hurt and aim at. */
public final class CombatTargets {
    private CombatTargets() {
    }

    /**
     * Hostile to the mob: players and player-owned summons it is allowed to attack, plus whatever it is currently
     * targeting. Other monsters, its own adds and teammates are never hit by its areas.
     */
    public static boolean isEnemy(Mob mob, LivingEntity candidate) {
        if (candidate == mob || !candidate.isAlive() || mob.isAlliedTo(candidate) || !mob.canAttack(candidate)) {
            return false;
        }
        if (candidate instanceof Player || candidate == mob.getTarget()) {
            return true;
        }
        return candidate instanceof OwnableEntity ownable && ownable.getOwner() instanceof Player;
    }

    /** Players the mob could aim at right now: alive, attackable, not stealthed, within its follow range. */
    public static List<LivingEntity> candidates(Mob mob) {
        return candidates(mob, false);
    }

    /**
     * As {@link #candidates(Mob)}; with {@code includeUnreachable}, players the reach rule gave up on count too (an
     * ability with {@code include_unreachable}).
     */
    public static List<LivingEntity> candidates(Mob mob, boolean includeUnreachable) {
        MobCombat combat = CombatHost.of(mob);
        List<LivingEntity> result = new ArrayList<>();
        for (Player player : mob.level().players()) {
            double range = MobCombat.effectiveAggroRange(mob, player);
            if (isEnemy(mob, player) && !StealthCompat.isHidden(player) && mob.distanceToSqr(player) <= range * range
                    && (includeUnreachable || combat == null || !combat.isUnreachable(player))) {
                result.add(player);
            }
        }
        LivingEntity target = mob.getTarget();
        if (target != null && !(target instanceof Player) && isEnemy(mob, target)) {
            result.add(target); // a summon holding aggro is a fair pick too
        }
        return result;
    }

    /** Applies a target rule; null when nobody qualifies. */
    public static LivingEntity pick(Mob mob, MobBehaviour.TargetRule rule) {
        return pick(mob, rule, false);
    }

    /**
     * Applies a target rule; with {@code includeUnreachable}, the rules that choose among players (all but
     * {@code current} and {@code slot:}) may pick players the reach rule gave up on. Null when nobody qualifies.
     */
    public static LivingEntity pick(Mob mob, MobBehaviour.TargetRule rule, boolean includeUnreachable) {
        switch (rule.kind()) {
            case CURRENT -> {
                LivingEntity target = mob.getTarget();
                if (target != null && isEnemy(mob, target)) {
                    return target;
                }
                if (!includeUnreachable) {
                    return null;
                }
                // Abilities with include_unreachable on default 'current' (e.g. anti-cheese ranged attacks on
                // Amber Brute, Emberroot, Krampus, Midra, Nameless King) still resolve the nearest candidate
                // after the mob dropped its melee target to unreachable.
                return candidates(mob, true).stream().min(Comparator.comparingDouble(mob::distanceToSqr)).orElse(null);
            }
            case SLOT -> {
                MobCombat combat = CombatHost.of(mob);
                LivingEntity held = combat == null ? null : combat.slots().target(rule.slot().orElse(""));
                return held != null && isEnemy(mob, held) ? held : null;
            }
            case SUMMONER -> {
                return summoner(mob);
            }
            default -> {
            }
        }
        List<LivingEntity> options = candidates(mob, includeUnreachable);
        if (options.isEmpty()) {
            return null;
        }
        return switch (rule.kind()) {
            case NEAREST -> options.stream().min(Comparator.comparingDouble(mob::distanceToSqr)).orElse(null);
            case FARTHEST -> options.stream().max(Comparator.comparingDouble(mob::distanceToSqr)).orElse(null);
            case RANDOM -> options.get(mob.getRandom().nextInt(options.size()));
            case LOWEST_THREAT -> lowestThreat(mob, options);
            case TOP_DAMAGE -> topDamage(mob, options);
            case CURRENT, SLOT, SUMMONER -> throw new AssertionError();
        };
    }

    /** Resolves a bound add's owner only while it is loaded, alive, and still owns the add. */
    public static Mob summoner(Mob add) {
        SummonBond bond = SummonBond.of(add);
        if (bond == null || !(add.level() instanceof ServerLevel level)) {
            return null;
        }
        Entity owner = level.getEntity(bond.summoner());
        if (!(owner instanceof Mob mob) || !owner.isAlive()) {
            return null;
        }
        MobCombat combat = CombatHost.of(owner);
        return combat != null && combat.ownsSummon(add) ? mob : null;
    }

    /**
     * Among {@code options}, whoever dealt the mob the most damage in the last 10 s (see {@link DamageLedger}); if
     * none of them did, the one with the most threat; null if none has any.
     */
    private static LivingEntity topDamage(Mob mob, List<LivingEntity> options) {
        MobCombat combat = CombatHost.of(mob);
        UUID top = combat == null ? null : combat.topDamage(id -> options.stream().anyMatch(o -> o.getUUID().equals(id)));
        if (top == null) {
            ThreatTable table = ((ThreatHolder) mob).getThreatTable();
            top = table.topHolder(id -> options.stream().anyMatch(o -> o.getUUID().equals(id)));
        }
        for (LivingEntity option : options) {
            if (option.getUUID().equals(top)) {
                return option;
            }
        }
        return null;
    }

    /** The lowest-threat player among {@code options} (0 counts); a tie goes to someone other than the tank. */
    private static LivingEntity lowestThreat(Mob mob, List<LivingEntity> options) {
        ThreatTable table = ((ThreatHolder) mob).getThreatTable();
        List<SlotPicker.Candidate<LivingEntity>> players = new ArrayList<>();
        for (LivingEntity option : options) {
            if (option instanceof Player) {
                players.add(new SlotPicker.Candidate<>(option, true, table.get(option.getUUID()), true, false, 0.0, true));
            }
        }
        return SlotPicker.lowestThreat(players, mob.getTarget(), bound -> mob.getRandom().nextInt(bound));
    }

    /** Horizontal distance between the two bodies' centres. */
    public static double distance(LivingEntity a, LivingEntity b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }
}
