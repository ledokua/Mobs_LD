package net.ledok.mobs_ld.mob.combat;

import net.ledok.mobs_ld.mob.LdMob;
import net.ledok.mobs_ld.mob.behaviour.MobBehaviour;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * The one AI goal of a mob in a behaviour fight: holds still during an ability, stagger or recovery, then tries to
 * start an ability and, failing that, moves according to the behaviour's movement style. Targeting itself stays
 * with the threat system; the ability timeline is ticked by {@link MobCombat}. While a boss walks home after a reset
 * it only holds the movement and look flags, so no vanilla goal takes over the path {@link MobCombat} set.
 *
 * <p>With {@code movement.style: vanilla} the host's own goals move and attack whenever the engine releases the body.
 * {@link MobCombat} picks the next ability itself.
 *
 * <p>The combat is looked up on every use, never held: LdMob adds this goal from inside its constructor, before its
 * combat exists, and a vanilla mob only gets a combat once its type has a behaviour.
 */
public class CombatGoal extends Goal {
    private static final int REPATH_TICKS = 4;
    /** Degrees per tick the mob turns to face its target while standing. */
    private static final float TURN_RATE = 20.0F;
    /** Fallback strafe angles (degrees) when a kiting mob backs into a wall or obstacle. */
    private static final double[] RETREAT_ANGLES = {0.0, 55.0, -55.0, 95.0, -95.0};

    private final Mob mob;
    private int repath;
    private boolean holding;

    public CombatGoal(Mob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        MobCombat combat = CombatHost.of(mob);
        if (combat == null || combat.behaviour() == null) {
            return false;
        }
        return combat.returning() || combat.busy()
                || (combat.engaged() && combat.movement().style() != MobBehaviour.Movement.Style.VANILLA);
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void stop() {
        repath = 0;
        holding = false;
        mob.getNavigation().stop();
    }

    @Override
    public void tick() {
        MobCombat combat = CombatHost.of(mob);
        if (combat == null || combat.returning()) {
            repath = 0;
            holding = false;
            return;
        }
        if (combat.busy() || (mob instanceof LdMob ld && ld.worldBreakerEncounter() != null
                && ld.worldBreakerEncounter().isTurning())) {
            // Reset repath/holding while locked in an ability or smooth pivot turn so the very first free tick
            // immediately recomputes a fresh path instead of stalling on stale counters.
            repath = 0;
            holding = false;
            mob.getNavigation().stop();
            return;
        }
        MobBehaviour.Movement movement = combat.movement();
        if (movement.style() == MobBehaviour.Movement.Style.VANILLA) {
            return; // an ability just ended; the goal stops at the next goal update and the host's own AI resumes
        }
        if (mob instanceof LdMob ld && ld.worldBreakerEncounter() != null
                && mob.level() instanceof ServerLevel server
                && ld.worldBreakerEncounter().tryStartPriorityReactiveAction(server)) {
            repath = 0;
            holding = false;
            mob.getNavigation().stop();
            return;
        }
        if (combat.tryStartAbility()) {
            repath = 0;
            holding = false;
            mob.getNavigation().stop();
            return;
        }
        LivingEntity follow = CombatTargets.pick(mob, movement.follow());
        if (follow == null && combat.engaged() && movement.follow().kind() == MobBehaviour.TargetRule.Kind.CURRENT) {
            // If an engaged mob/boss temporarily lost its main target (e.g. after a long dash + roll separation,
            // or a solo cheeser marked unreachable out of melee reach), recover the nearest opponent so the mob
            // closes into ranged-ability range instead of standing frozen on the spot.
            follow = CombatTargets.pick(mob, MobBehaviour.TargetRule.NEAREST,
                    MobCombat.inArenasRun(mob) || combat.isBoss());
            if (follow != null && combat.mayTarget(follow) && !combat.refusesTarget(follow)) {
                mob.setTarget(follow);
            }
        }
        if (follow == null) {
            repath = 0;
            holding = false;
            mob.getNavigation().stop();
            return;
        }
        if (!(mob instanceof LdMob ld && ld.locksBodyRotation())) {
            float lookRate = (mob instanceof LdMob ld && !ld.declaration().parts().isEmpty()) ? 2.5F : 30.0F;
            mob.getLookControl().setLookAt(follow, lookRate, lookRate);
        }
        double distance = CombatTargets.distance(mob, follow);
        switch (movement.style()) {
            case STANDOFF -> {
                double height = follow.getY() - mob.getY();
                boolean summonerOutOfReach = movement.follow().kind() == MobBehaviour.TargetRule.Kind.SUMMONER
                        && (height > combat.reachUp() || height < -combat.reachDown()
                        || !mob.getSensing().hasLineOfSight(follow));
                // Hysteresis eliminates stop/start stutter when the target hovers near movement.distance.
                double approachCutoff = holding
                        ? movement.distance() + 0.35
                        : Math.max(0.5, movement.distance() - 0.15);
                if (distance > approachCutoff || summonerOutOfReach) {
                    approach(follow, movement);
                } else {
                    hold(follow, movement);
                }
            }
            case KITE -> {
                double retreatCutoff = holding ? movement.distance() - 1.5 : movement.distance() - 0.6;
                double approachCutoff = holding ? movement.distance() + 1.5 : movement.distance() + 0.6;
                if (distance < retreatCutoff) {
                    retreat(follow, movement);
                } else if (distance > approachCutoff) {
                    approach(follow, movement);
                } else {
                    hold(follow, movement);
                }
            }
            case STATIONARY -> hold(follow, movement);
            case VANILLA -> {
                // returned above
            }
        }
    }

    private void approach(LivingEntity follow, MobBehaviour.Movement movement) {
        if (mob instanceof LdMob ld && ld.worldBreakerEncounter() != null && ld.locksBodyRotation()) {
            // Colossal World-Breaker turns via his smooth animated 2-step turn_left/turn_right pivot rather than
            // vanilla MoveControl walking snaps whenever his target is off-nose!
            double dx = follow.getX() - mob.getX();
            double dz = follow.getZ() - mob.getZ();
            if (dx * dx + dz * dz >= 16.0) {
                float desiredYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                if (Math.abs(Mth.wrapDegrees(desiredYaw - mob.yBodyRot)) >= 32.0F) {
                    mob.getNavigation().stop();
                    return;
                }
            }
        }
        holding = false;
        if (--repath <= 0 || mob.getNavigation().isDone()) {
            repath = REPATH_TICKS;
            double speed = movement.speed();
            if (movement.hoverHeight().isPresent()) {
                if (mob.getNavigation().moveTo(follow.getX(), follow.getY() + movement.hoverHeight().get(), follow.getZ(), speed)) {
                    return;
                }
            } else if (mob.getNavigation().moveTo(follow, speed)) {
                return;
            }
            // Long-range / arena floor-modifier fallback: vanilla PathNavigation refuses paths beyond FOLLOW_RANGE
            // or across tricky floor hazards. Step toward intermediate waypoints so the boss keeps chasing smoothly.
            Vec3 delta = follow.position().subtract(mob.position());
            double horiz = Math.hypot(delta.x, delta.z);
            if (horiz > 2.0) {
                double inv = 1.0 / horiz;
                for (double step : new double[]{20.0, 12.0, 6.0}) {
                    double d = Math.min(step, horiz);
                    double wx = mob.getX() + delta.x * inv * d;
                    double wy = movement.hoverHeight().map(h -> follow.getY() + h)
                            .orElseGet(() -> Mth.lerp(d / horiz, mob.getY(), follow.getY()));
                    double wz = mob.getZ() + delta.z * inv * d;
                    if (mob.getNavigation().moveTo(wx, wy, wz, speed)) {
                        return;
                    }
                }
                double direct = Math.min(4.0, horiz);
                double wy = movement.hoverHeight().map(h -> follow.getY() + h)
                        .orElseGet(() -> Mth.lerp(direct / horiz, mob.getY(), follow.getY()));
                mob.getMoveControl().setWantedPosition(
                        mob.getX() + delta.x * inv * direct,
                        wy,
                        mob.getZ() + delta.z * inv * direct,
                        speed);
                repath = 1;
            }
        }
    }

    private void retreat(LivingEntity follow, MobBehaviour.Movement movement) {
        holding = false;
        if (--repath <= 0 || mob.getNavigation().isDone()) {
            repath = REPATH_TICKS;
            Vec3 away = mob.position().subtract(follow.position()).multiply(1.0, 0.0, 1.0);
            if (away.lengthSqr() < 1.0e-4) {
                away = new Vec3(1.0, 0.0, 0.0);
            } else {
                away = away.normalize();
            }
            double targetY = follow.getY() + movement.hoverHeight().orElse(0.0);
            double stepDist = Math.max(3.0, movement.distance());
            for (double deg : RETREAT_ANGLES) {
                Vec3 dir = deg == 0.0 ? away : rotateY(away, deg);
                Vec3 spot = deg == 0.0
                        ? follow.position().add(dir.scale(movement.distance()))
                        : mob.position().add(dir.scale(Math.min(5.0, stepDist)));
                if (mob.getNavigation().moveTo(spot.x, targetY, spot.z, movement.speed())) {
                    return;
                }
            }
        }
    }

    private static Vec3 rotateY(Vec3 v, double degrees) {
        double rad = Math.toRadians(degrees);
        double cos = Math.cos(rad);
        double sin = Math.sin(rad);
        return new Vec3(v.x * cos - v.z * sin, 0.0, v.x * sin + v.z * cos);
    }

    /** Stand still and square up to the target, so frontal abilities start facing it. */
    private void hold(LivingEntity follow, MobBehaviour.Movement movement) {
        holding = true;
        mob.getNavigation().stop();
        repath = 0;
        double dx = follow.getX() - mob.getX();
        double dz = follow.getZ() - mob.getZ();
        if (dx * dx + dz * dz > 1.0e-4 && !(mob instanceof LdMob ld && ld.locksBodyRotation())) {
            // Colossal multipart raid bosses turn with slow, monumental pivot-stepping instead of vanilla spinning.
            float rate = (mob instanceof LdMob ld && !ld.declaration().parts().isEmpty()) ? 0.75F : TURN_RATE;
            float yaw = Mth.approachDegrees(mob.getYRot(), (float) Math.toDegrees(Math.atan2(-dx, dz)), rate);
            mob.setYRot(yaw);
            mob.yBodyRot = yaw;
            mob.yHeadRot = yaw;
        }
        if (movement.hoverHeight().isPresent()) {
            double dy = follow.getY() + movement.hoverHeight().get() - mob.getY();
            if (Math.abs(dy) > 0.25) {
                Vec3 velocity = mob.getDeltaMovement();
                mob.setDeltaMovement(velocity.x, Mth.clamp(dy * 0.16, -0.22, 0.22), velocity.z);
            }
        }
    }
}
