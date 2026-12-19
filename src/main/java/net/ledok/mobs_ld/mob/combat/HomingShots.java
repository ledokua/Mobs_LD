package net.ledok.mobs_ld.mob.combat;

import com.mojang.logging.LogUtils;
import net.ledok.mobs_ld.mob.behaviour.MobBehaviour;
import net.ledok.mobs_ld.mob.behaviour.event.HitSpec;
import net.ledok.mobs_ld.mob.behaviour.event.HomingEvent;
import net.ledok.mobs_ld.mob.host.Head;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.AbstractHurtingProjectile;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ShulkerBullet;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The shots of {@link HomingEvent}s in flight, kept engine-side (no new entity type) and ticked at the end of every
 * world tick, after the projectiles themselves moved: each one's next velocity is set toward its target (turn rate,
 * speed ramp), proximity hits are checked, and a shot past its lifetime pops. A projectile's vanilla impact is
 * intercepted (ProjectileHomingMixin) and replaced by the shot's own hit and impact.
 *
 * <p>Never leaks: a shot whose owner is dead, removed or unloaded is removed with its projectile; a projectile that
 * vanilla removed (or that unloaded with its chunk) is dropped; projectiles carry {@link #TAG}, so one that comes back
 * from disk without its shot is discarded on load; everything is forgotten when the server stops.
 */
public final class HomingShots {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Marks a projectile this class steers (also on disk, so a reloaded one is recognised and removed). */
    public static final String TAG = "mobs_ld_homing";
    /** An orb is hit by enemies whose body comes this close to its point when it has no {@code hit_radius}. */
    private static final double ORB_TOUCH = 0.3;
    /** Projectile ids already reported as unusable. */
    private static final Set<ResourceLocation> WARNED = new HashSet<>();

    private static final List<Shot> SHOTS = new ArrayList<>();
    private static final Map<Entity, Shot> BY_PROJECTILE = new IdentityHashMap<>();
    private static final List<Pending> PENDING = new ArrayList<>();

    private HomingShots() {
    }

    /** One in-flight shot. */
    private static final class Shot {
        final Mob owner;
        final String ability;
        final HomingEvent spec;
        final Projectile projectile;
        LivingEntity target;
        Vec3 position;
        Vec3 direction;
        int age;

        Shot(Mob owner, String ability, HomingEvent spec, Projectile projectile, LivingEntity target, Vec3 position,
             Vec3 direction) {
            this.owner = owner;
            this.ability = ability;
            this.spec = spec;
            this.projectile = projectile;
            this.target = target;
            this.position = position;
            this.direction = direction;
        }

        Vec3 position() {
            return projectile != null ? projectile.position() : position;
        }
    }

    private record Pending(Mob owner, String ability, HomingEvent spec, LivingEntity target, long fireAt) {
    }

    /**
     * {@code shots} shots of {@code spec} by {@code owner}: the first now, the rest {@code interval} apart (each from
     * the muzzle where the mob is then; they still fire after the ability ends, unless the mob dies or unloads).
     */
    public static void fire(Mob owner, MobCombat combat, String ability, HomingEvent spec, LivingEntity aim, int shots) {
        LivingEntity target = spec.target() == HomingEvent.HomingTarget.NEAREST
                ? CombatTargets.pick(owner, MobBehaviour.TargetRule.NEAREST) : aim;
        long now = owner.level().getGameTime();
        for (int n = 0; n < shots; n++) {
            long delay = Math.round(n * spec.interval() * 20.0);
            if (delay <= 0) {
                launch(owner, ability, spec, target);
            } else {
                PENDING.add(new Pending(owner, ability, spec, target, now + delay));
            }
        }
        combat.trace(String.format("%s: homing %s x%d%s", ability, spec.entity(), shots,
                target != null ? " at " + target.getName().getString() : ""));
    }

    private static void launch(Mob owner, String ability, HomingEvent spec, LivingEntity target) {
        if (!(owner.level() instanceof ServerLevel level) || owner.isRemoved() || !owner.isAlive()) {
            return;
        }
        if (target == null || !valid(owner, target)) {
            target = CombatTargets.pick(owner, MobBehaviour.TargetRule.NEAREST);
        }
        MobCombat combat = CombatHost.of(owner);
        Vec3 from = combat != null ? combat.adapter().muzzle(owner, Head.CENTER).orElse(owner.getEyePosition())
                : owner.getEyePosition();
        Vec3 toward = target != null ? aimPoint(target, spec.aimPoint()) : from.add(AbilityRun.forward(owner.getYRot()));
        Vec3 direction = toward.subtract(from);
        direction = direction.lengthSqr() < 1.0e-6 ? AbilityRun.forward(owner.getYRot()) : direction.normalize();
        double speed = spec.speed().at(0);
        Projectile projectile = null;
        if (spec.entityId().isPresent()) {
            projectile = create(level, owner, spec.entityId().get(), target);
            if (projectile == null) {
                return;
            }
            projectile.moveTo(from.x, from.y, from.z, owner.getYRot(), 0.0F);
            projectile.setOwner(owner);
            if (projectile instanceof AbstractHurtingProjectile hurting) {
                hurting.accelerationPower = 0.0;
            }
            if (!(projectile instanceof ShulkerBullet)) {
                projectile.setNoGravity(true);
                projectile.setDeltaMovement(direction.scale(speed));
            }
            projectile.addTag(TAG);
        }
        Shot shot = new Shot(owner, ability, spec, projectile, target, from, direction);
        SHOTS.add(shot);
        if (projectile != null) {
            BY_PROJECTILE.put(projectile, shot); // before it enters the level, so the load check knows it
            level.addFreshEntity(projectile);
        }
        spec.sound().ifPresent(id -> {
            SoundEvent sound = BuiltInRegistries.SOUND_EVENT.getOptional(id).orElseGet(() -> SoundEvent.createVariableRangeEvent(id));
            level.playSound(null, from.x, from.y, from.z, sound, SoundSource.HOSTILE, 4.0F, 1.0F);
        });
    }

    /** The projectile of {@code id}, aimed at {@code target} if it homes on its own (a shulker bullet); null if none. */
    private static Projectile create(ServerLevel level, Mob owner, ResourceLocation id, LivingEntity target) {
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
        if (type == EntityType.SHULKER_BULLET) {
            return target == null ? null : new ShulkerBullet(level, owner, target, Direction.Axis.Y);
        }
        Entity entity = type == null ? null : type.create(level);
        if (entity instanceof Projectile projectile) {
            return projectile;
        }
        if (entity != null) {
            entity.discard();
        }
        synchronized (WARNED) {
            if (WARNED.add(id)) {
                LOGGER.warn("A homing event fires {}, which is {}; nothing is fired", id,
                        type == null ? "no registered entity" : "not a projectile");
            }
        }
        return null;
    }

    /** End of every world tick: pending shots fire, every shot in {@code level} steers, hits or pops. */
    public static void tick(ServerLevel level) {
        if (!PENDING.isEmpty()) {
            long now = level.getGameTime();
            List<Pending> due = new ArrayList<>();
            for (Iterator<Pending> it = PENDING.iterator(); it.hasNext(); ) {
                Pending pending = it.next();
                if (pending.owner.level() == level && now >= pending.fireAt) {
                    it.remove();
                    due.add(pending);
                } else if (pending.owner.isRemoved()) {
                    it.remove();
                }
            }
            due.forEach(p -> launch(p.owner, p.ability, p.spec, p.target));
        }
        if (SHOTS.isEmpty()) {
            return;
        }
        for (Shot shot : List.copyOf(SHOTS)) {
            Vec3 at = shot.position();
            if (shot.owner.level() != level && (shot.projectile == null || shot.projectile.level() != level)) {
                if (shot.owner.isRemoved()) {
                    end(shot); // its owner left this level for good
                }
                continue;
            }
            if (shot.owner.isRemoved() || !shot.owner.isAlive() || shot.owner.level() != level) {
                end(shot);
                continue;
            }
            if (shot.projectile != null && shot.projectile.isRemoved()) {
                forget(shot);
                continue;
            }
            if (++shot.age > shot.spec.lifetimeTicks()) {
                expire(shot, level, at);
                continue;
            }
            if (shot.target == null || !valid(shot.owner, shot.target)) {
                shot.target = CombatTargets.pick(shot.owner, MobBehaviour.TargetRule.NEAREST);
            }
            if (!(shot.projectile instanceof ShulkerBullet)) {
                if (shot.target != null) {
                    Vec3 wanted = aimPoint(shot.target, shot.spec.aimPoint()).subtract(at);
                    if (wanted.lengthSqr() > 1.0e-6) {
                        shot.direction = steer(shot.direction, wanted.normalize(), shot.spec.turn().orElse(180.0));
                    }
                }
                Vec3 velocity = shot.direction.scale(shot.spec.speed().at(shot.age));
                if (shot.projectile != null) {
                    shot.projectile.setDeltaMovement(velocity);
                    shot.projectile.hurtMarked = true; // send the new velocity to clients
                } else {
                    Vec3 next = at.add(velocity);
                    BlockHitResult wall = level.clip(new ClipContext(at, next, ClipContext.Block.COLLIDER,
                            ClipContext.Fluid.NONE, shot.owner));
                    if (wall.getType() != HitResult.Type.MISS) {
                        impact(shot, level, null, wall.getLocation());
                        continue;
                    }
                    shot.position = next;
                    at = next;
                }
            }
            shot.spec.trail().ifPresent(trail -> level.sendParticles(trail, shot.position().x, shot.position().y,
                    shot.position().z, 2, 0.08, 0.08, 0.08, 0.0));
            double reach = shot.spec.hitRadius() > 0.0 ? shot.spec.hitRadius() : shot.projectile == null ? ORB_TOUCH : -1.0;
            if (reach >= 0.0) {
                Vec3 point = shot.position();
                LivingEntity touched = nearestEnemy(level, shot.owner, point, reach);
                if (touched != null) {
                    impact(shot, level, touched, point);
                }
            }
        }
    }

    /**
     * A projectile's vanilla collision (ProjectileHomingMixin): true = handled, vanilla's hit is skipped. One of ours
     * passes through everything but enemies and ends on an enemy or a block; a tagged one whose shot is gone (it came
     * back from disk) is removed.
     */
    public static boolean intercept(Projectile projectile, HitResult result) {
        Shot shot = BY_PROJECTILE.get(projectile);
        if (shot == null) {
            if (projectile.getTags().contains(TAG)) {
                projectile.discard();
                return true;
            }
            return false;
        }
        ServerLevel level = (ServerLevel) projectile.level();
        if (shot.owner.isRemoved() || !shot.owner.isAlive()) {
            end(shot); // its owner died this tick: no hit, no cloud (audit L6)
            return true;
        }
        if (result instanceof EntityHitResult hit) {
            if (hit.getEntity() instanceof LivingEntity victim && CombatTargets.isEnemy(shot.owner, victim)) {
                impact(shot, level, victim, result.getLocation());
            }
            return true; // its owner, the owner's side and other entities: it flies on
        }
        impact(shot, level, null, result.getLocation());
        return true;
    }

    /** A tagged projectile entered a level: one without its shot (back from disk) is removed. */
    public static void onLoad(Entity entity) {
        if (entity instanceof Projectile && entity.getTags().contains(TAG) && !BY_PROJECTILE.containsKey(entity)) {
            entity.discard();
        }
    }

    /** {@code owner}'s shots not yet fired are dropped: the run that queued them was cancelled or reset (audit L6). */
    public static void dropPending(Mob owner) {
        if (!PENDING.isEmpty()) {
            PENDING.removeIf(pending -> pending.owner == owner);
        }
    }

    /** Server stopped: forget everything (the projectiles went with their levels, and are removed if they come back). */
    public static void clear() {
        SHOTS.clear();
        BY_PROJECTILE.clear();
        PENDING.clear();
    }

    /** The shot ends at {@code point}: its hit on {@code victim} (if any), its impact, and its projectile goes. */
    private static void impact(Shot shot, ServerLevel level, LivingEntity victim, Vec3 point) {
        forget(shot);
        MobCombat combat = CombatHost.of(shot.owner);
        if (victim != null && shot.spec.hit().isPresent()) {
            HitSpec hit = shot.spec.hit().get();
            float amount = hit.rawDamage(shot.owner);
            Entity direct = shot.projectile != null ? shot.projectile : shot.owner;
            DamageSource source = hit.damageSource(level, direct, shot.owner, () -> shot.projectile != null
                    ? level.damageSources().mobProjectile(shot.projectile, shot.owner)
                    : level.damageSources().mobAttack(shot.owner));
            victim.invulnerableTime = 0; // a chain's shots each land, as ability hits do
            boolean landed = amount <= 0.0F || victim.hurt(source, amount);
            if (landed) {
                hit.applyEffects(victim, shot.owner);
            }
            if (combat != null) {
                combat.trace(String.format("%s: homing %s %s %s for %.1f", shot.ability, shot.spec.entity(),
                        landed ? "hit" : "was blocked by", victim.getName().getString(), amount));
            }
        }
        Vec3 ground = victim != null ? victim.position() : point;
        shot.spec.impact().ifPresent(impact -> {
            impact.cloud().ifPresent(cloud -> Clouds.spawn(shot.owner, ground, cloud, true));
            if (impact.burst()) {
                level.sendParticles(ParticleTypes.EXPLOSION, point.x, point.y, point.z, 1, 0.0, 0.0, 0.0, 0.0);
                level.playSound(null, point.x, point.y, point.z, SoundEvents.GENERIC_EXPLODE, SoundSource.HOSTILE, 2.0F,
                        (1.0F + (level.getRandom().nextFloat() - level.getRandom().nextFloat()) * 0.2F) * 0.7F);
            }
        });
        if (shot.projectile != null) {
            shot.projectile.discard();
        }
    }

    /** End of its lifetime: a puff, or its impact with {@code expire: impact}. */
    private static void expire(Shot shot, ServerLevel level, Vec3 at) {
        if (shot.spec.expire() == HomingEvent.Expire.IMPACT) {
            impact(shot, level, null, at);
            return;
        }
        level.sendParticles(ParticleTypes.POOF, at.x, at.y, at.z, 4, 0.1, 0.1, 0.1, 0.02);
        end(shot);
    }

    /** Removes the shot and its projectile, without an impact. */
    private static void end(Shot shot) {
        forget(shot);
        if (shot.projectile != null && !shot.projectile.isRemoved()) {
            shot.projectile.discard();
        }
    }

    private static void forget(Shot shot) {
        SHOTS.remove(shot);
        if (shot.projectile != null) {
            BY_PROJECTILE.remove(shot.projectile);
        }
    }

    private static boolean valid(Mob owner, LivingEntity target) {
        return target.isAlive() && !target.isRemoved() && target.level() == owner.level()
                && CombatTargets.isEnemy(owner, target);
    }

    private static Vec3 aimPoint(LivingEntity target, HomingEvent.AimPoint point) {
        return point == HomingEvent.AimPoint.FEET ? target.position()
                : new Vec3(target.getX(), target.getY(0.5), target.getZ());
    }

    private static LivingEntity nearestEnemy(ServerLevel level, Mob owner, Vec3 point, double reach) {
        LivingEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (LivingEntity candidate : level.getEntitiesOfClass(LivingEntity.class, new AABB(point, point).inflate(reach + 2.0),
                entity -> CombatTargets.isEnemy(owner, entity))) {
            AABB box = candidate.getBoundingBox();
            double dx = Math.max(Math.max(box.minX - point.x, 0.0), point.x - box.maxX);
            double dy = Math.max(Math.max(box.minY - point.y, 0.0), point.y - box.maxY);
            double dz = Math.max(Math.max(box.minZ - point.z, 0.0), point.z - box.maxZ);
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (distance <= reach && distance < bestDistance) {
                best = candidate;
                bestDistance = distance;
            }
        }
        return best;
    }

    /**
     * {@code current} turned toward {@code wanted} (both unit vectors) by at most {@code maxDegrees}, keeping unit
     * length (a rotation in the plane of the two).
     */
    public static Vec3 steer(Vec3 current, Vec3 wanted, double maxDegrees) {
        double dot = Mth.clamp(current.dot(wanted), -1.0, 1.0);
        double angle = Math.acos(dot);
        double max = Math.toRadians(maxDegrees);
        if (angle <= max || angle < 1.0e-6) {
            return wanted;
        }
        double sin = Math.sin(angle);
        if (sin < 1.0e-6) {
            // Pointing straight away: turn about any axis across it.
            Vec3 axis = Math.abs(current.y) < 0.9 ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0);
            Vec3 side = current.cross(axis).normalize();
            return current.scale(Math.cos(max)).add(side.scale(Math.sin(max))).normalize();
        }
        double a = Math.sin(angle - max) / sin;
        double b = Math.sin(max) / sin;
        return current.scale(a).add(wanted.scale(b)).normalize();
    }
}
