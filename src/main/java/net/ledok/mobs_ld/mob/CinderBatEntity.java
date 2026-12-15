package net.ledok.mobs_ld.mob;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ambient.Bat;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * Flying Bat-based raid attacker ({@code mobs_ld:cinder_bat}) summoned above The Molten World-Breaker's spine,
 * wings during Sky-Ride, and arena storm phases:
 * <ul>
 *   <li>Uses the vanilla Bat model/rig scaled up ({@code 1.45x}) with fiery ember trails and fire immunity.</li>
 *   <li>Orbits its rider, then screeches and draws a burning ring under them for 0.8 s before diving at that spot:
 *       only players still inside the ring are bitten, so a step or a roll always avoids it.</li>
 *   <li>At most {@value #MAX_DIVES_PER_TARGET} rings are marked on one raider at a time; the rest keep circling.</li>
 * </ul>
 */
public class CinderBatEntity extends Bat {
    private UUID ownerBossId;
    private float biteDamage = 7.0F;
    private int biteCooldown = 20;

    public CinderBatEntity(EntityType<? extends Bat> type, Level level) {
        super(type, level);
        this.setResting(false);
        this.xpReward = 3;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Bat.createAttributes()
                .add(Attributes.MAX_HEALTH, 28.0)
                .add(Attributes.ATTACK_DAMAGE, 7.0)
                .add(Attributes.FOLLOW_RANGE, 48.0)
                .add(Attributes.SCALE, 1.45);
    }

    public void configureForBoss(LdMob boss, double maxHp, double atkDamage) {
        this.ownerBossId = boss.getUUID();
        this.biteDamage = (float) Math.max(4.5, atkDamage);
        var hp = getAttribute(Attributes.MAX_HEALTH);
        if (hp != null) {
            hp.setBaseValue(Math.max(16.0, maxHp));
        }
        var atk = getAttribute(Attributes.ATTACK_DAMAGE);
        if (atk != null) {
            atk.setBaseValue(this.biteDamage);
        }
        setHealth((float) Math.max(16.0, maxHp));
        setResting(false);
    }

    @Override
    public boolean fireImmune() {
        return true;
    }

    @Override
    public boolean isResting() {
        return false;
    }

    @Override
    protected void customServerAiStep() {
        if (!(level() instanceof ServerLevel server)) {
            return;
        }
        setResting(false);

        // Discard automatically if the parent boss died or despawned
        if (ownerBossId != null) {
            Entity owner = server.getEntity(ownerBossId);
            if (owner == null || !owner.isAlive() || owner.isRemoved()) {
                discard();
                return;
            }
        }

        if ((tickCount % 4) == 0) {
            server.sendParticles(ParticleTypes.FLAME, getX(), getY() + 0.35, getZ(), 1, 0.25, 0.15, 0.25, 0.01);
        }

        ServerPlayer target = findNearestFighter(server);
        if (target == null) {
            setDeltaMovement(getDeltaMovement().scale(0.9));
            return;
        }

        if (diving > 0) {
            // The dive goes to the marked spot, not to the player: whoever left the ring is safe.
            diving--;
            Vec3 to = diveMark.add(0.0, 0.7, 0.0).subtract(position());
            if (to.length() > 0.2) {
                setDeltaMovement(to.scale(Math.min(0.95, to.length()) / to.length()));
            }
            if (to.length() <= 0.9 || diving <= 0) {
                strikeMark(server);
            }
        } else if (windup > 0) {
            // Screech and hang over the spot it will dive at, with a burning ring drawn on the ground.
            windup--;
            flyToward(diveMark.add(0.0, 3.4, 0.0), 0.30);
            if (windup % 2 == 0) {
                drawMark(server);
            }
            if (windup <= 0) {
                diving = DIVE_MAX_TICKS;
                playSound(SoundEvents.PHANTOM_SWOOP, 1.4F, 1.5F);
            }
        } else {
            double orbitAng = (tickCount * 0.12) + (getId() * 1.1);
            flyToward(new Vec3(target.getX() + Math.cos(orbitAng) * 2.6, target.getY() + 3.2,
                    target.getZ() + Math.sin(orbitAng) * 2.6), 0.34);
            if (biteCooldown > 0) {
                biteCooldown--;
            }
            double dx = target.getX() - getX();
            double dz = target.getZ() - getZ();
            if (biteCooldown <= 0 && dx * dx + dz * dz <= 6.0 * 6.0) {
                if (divesAimedAt(server, target) >= MAX_DIVES_PER_TARGET) {
                    // No stacking: two rings on one raider is the most anyone can read and roll out of.
                    biteCooldown = 6 + random.nextInt(10);
                } else {
                    windup = DIVE_WINDUP_TICKS;
                    diveMark = target.position();
                    diveTargetId = target.getUUID();
                    playSound(SoundEvents.PHANTOM_AMBIENT, 1.3F, 1.7F);
                }
            }
        }

        Vec3 mov = getDeltaMovement();
        if (mov.horizontalDistanceSqr() > 1.0E-4) {
            float yaw = (float) (Mth.atan2(mov.z, mov.x) * (180.0 / Math.PI)) - 90.0F;
            setYRot(Mth.rotLerp(0.35F, getYRot(), yaw));
            yBodyRot = getYRot();
            yHeadRot = getYRot();
        }
    }

    /** Wind-up before the dive (0.8 s): long enough to see the ring and roll or step out of it. */
    public static final int DIVE_WINDUP_TICKS = 16;
    private static final int DIVE_MAX_TICKS = 14;
    /** Radius of the marked ring; only players inside it at the strike are bitten. */
    public static final double BITE_RADIUS = 1.5;

    /** At most this many bat dives are marked on one raider at the same time. */
    public static final int MAX_DIVES_PER_TARGET = 2;

    private int windup;
    private int diving;
    private Vec3 diveMark = Vec3.ZERO;
    private UUID diveTargetId;

    private int divesAimedAt(ServerLevel server, ServerPlayer target) {
        return server.getEntitiesOfClass(CinderBatEntity.class, target.getBoundingBox().inflate(16.0, 10.0, 16.0),
                bat -> bat != this && bat.isAlive() && (bat.windup > 0 || bat.diving > 0)
                        && target.getUUID().equals(bat.diveTargetId)).size();
    }

    private void flyToward(Vec3 desired, double speed) {
        Vec3 delta = desired.subtract(position());
        double len = delta.length();
        if (len > 0.15) {
            setDeltaMovement(getDeltaMovement().lerp(delta.scale(speed / len), 0.24));
        }
    }

    private void drawMark(ServerLevel server) {
        for (int i = 0; i < 8; i++) {
            double a = i * (Math.PI / 4.0) + windup * 0.2;
            server.sendParticles(ParticleTypes.FLAME, diveMark.x + Math.cos(a) * BITE_RADIUS, diveMark.y + 0.12,
                    diveMark.z + Math.sin(a) * BITE_RADIUS, 1, 0.0, 0.0, 0.0, 0.0);
        }
    }

    private void strikeMark(ServerLevel server) {
        diving = 0;
        diveTargetId = null;
        biteCooldown = 36 + random.nextInt(16);
        for (ServerPlayer sp : server.players()) {
            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
            double dx = sp.getX() - diveMark.x;
            double dz = sp.getZ() - diveMark.z;
            if (dx * dx + dz * dz <= BITE_RADIUS * BITE_RADIUS && Math.abs(sp.getY() - diveMark.y) <= 2.0) {
                sp.hurt(server.damageSources().mobAttack(this), biteDamage);
                sp.igniteForSeconds(1.5F);
            }
        }
        playSound(SoundEvents.PHANTOM_BITE, 1.3F, 1.35F);
        server.sendParticles(ParticleTypes.LAVA, diveMark.x, diveMark.y + 0.4, diveMark.z, 4, 0.4, 0.1, 0.4, 0.05);
        // Bounce back up after the strike like a real swooping bat.
        setDeltaMovement(getDeltaMovement().x * -0.5, 0.42, getDeltaMovement().z * -0.5);
    }

    private ServerPlayer findNearestFighter(ServerLevel server) {
        ServerPlayer best = null;
        double bestScore = Double.MAX_VALUE;
        for (ServerPlayer sp : server.players()) {
            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
            double d2 = sp.distanceToSqr(this);
            if (d2 > 54.0 * 54.0) continue;
            // Spread the swarm: a player other bats are already circling counts as farther away, so a pack of bats
            // splits over the raid instead of stacking on one rider.
            int crowding = server.getEntitiesOfClass(CinderBatEntity.class, sp.getBoundingBox().inflate(4.0),
                    bat -> bat != this && bat.isAlive()).size();
            double score = d2 + crowding * 140.0;
            if (score < bestScore) {
                bestScore = score;
                best = sp;
            }
        }
        return best;
    }

    /** Bats never shove riders around on the dragon's back; they only bite. */
    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void pushEntities() {
    }

    @Override
    public boolean isAlliedTo(Entity entity) {
        return entity instanceof LdMob || entity instanceof CinderBatEntity || entity instanceof AshenGuardianEntity
                || entity instanceof EmberPyromancerEntity || entity instanceof DragonArmorNodeEntity
                || entity instanceof WorldBreakerShrineEntity || super.isAlliedTo(entity);
    }

    @Override
    public boolean canAttack(LivingEntity target) {
        return !isAlliedTo(target) && super.canAttack(target);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide() && isAlive() && (tickCount % 5) == 0) {
            level().addParticle(ParticleTypes.SMALL_FLAME,
                    getX() + (random.nextDouble() - 0.5) * 0.45,
                    getY() + 0.25 + random.nextDouble() * 0.25,
                    getZ() + (random.nextDouble() - 0.5) * 0.45,
                    0.0, 0.02, 0.0);
        }
    }

    @Override
    public boolean shouldBeSaved() {
        return ownerBossId == null;
    }
}
