package net.ledok.mobs_ld.mob;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.ledok.mobs_ld.network.SpellVfxKind;
import net.ledok.mobs_ld.network.SpellVfxPayload;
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
 *   <li>Actively hunts and swoops at survival players (prioritizing players climbing or fighting on the dragon's back!),
 *       dealing snappy melee bites AND periodic telegraphed RPG fire-dive zones ({@link SpellVfxKind#DRAGON_BELLY_NOVA}).</li>
 * </ul>
 */
public class CinderBatEntity extends Bat {
    private static int nextVfxId = 940_000;

    private UUID ownerBossId;
    private float biteDamage = 7.0F;
    private int biteCooldown = 20;
    private int zoneCooldown = 85;
    private int zoneWindup;
    private Vec3 pendingZonePos = Vec3.ZERO;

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

        // Resolve telegraphed RPG fire-dive zone if winding up
        if (zoneWindup > 0) {
            zoneWindup--;
            // Swoop toward the marked zone while winding up!
            Vec3 toZone = pendingZonePos.add(0.0, 1.2, 0.0).subtract(position());
            if (toZone.lengthSqr() > 0.25) {
                Vec3 dir = toZone.normalize();
                setDeltaMovement(getDeltaMovement().lerp(dir.scale(0.46), 0.22));
            }
            if (zoneWindup == 0) {
                resolveFireDiveZone(server);
            }
        }

        ServerPlayer target = findNearestFighter(server);
        if (target == null) {
            setDeltaMovement(getDeltaMovement().scale(0.9));
            return;
        }

        if (zoneWindup <= 0) {
            // Orbit briefly above the target's head, then dive in to bite!
            double hoverY = biteCooldown <= 4 ? (target.getY() + 1.05) : (target.getY() + 3.4);
            double orbitAng = (tickCount * 0.12) + (getId() * 1.1);
            double orbitR = biteCooldown <= 4 ? 0.4 : 2.6;
            Vec3 desired = new Vec3(
                    target.getX() + Math.cos(orbitAng) * orbitR,
                    hoverY,
                    target.getZ() + Math.sin(orbitAng) * orbitR
            );
            Vec3 delta = desired.subtract(position());
            double len = delta.length();
            if (len > 0.15) {
                double speed = biteCooldown <= 4 ? 0.44 : 0.34;
                Vec3 vel = delta.scale(speed / len);
                setDeltaMovement(getDeltaMovement().lerp(vel, 0.24));
            }
        }

        Vec3 mov = getDeltaMovement();
        if (mov.horizontalDistanceSqr() > 1.0E-4) {
            float yaw = (float) (Mth.atan2(mov.z, mov.x) * (180.0 / Math.PI)) - 90.0F;
            setYRot(Mth.rotLerp(0.35F, getYRot(), yaw));
            yBodyRot = getYRot();
            yHeadRot = getYRot();
        }

        if (biteCooldown > 0) {
            biteCooldown--;
        }
        if (biteCooldown <= 0 && distanceToSqr(target) <= 2.35 * 2.35) {
            biteCooldown = 26;
            target.hurt(server.damageSources().mobAttack(this), biteDamage);
            target.igniteForSeconds(2.5F);
            playSound(SoundEvents.PHANTOM_BITE, 1.3F, 1.35F);
            server.sendParticles(ParticleTypes.LAVA, target.getX(), target.getY() + 1.1, target.getZ(), 5, 0.3, 0.3, 0.3, 0.08);
            // Bounce up briefly after biting so it feels like a real swooping bat!
            setDeltaMovement(getDeltaMovement().x * -0.5, 0.42, getDeltaMovement().z * -0.5);
        }

        if (zoneCooldown > 0) {
            zoneCooldown--;
        } else if (zoneWindup <= 0 && distanceToSqr(target) <= 18.0 * 18.0) {
            zoneCooldown = 110 + random.nextInt(30);
            zoneWindup = 26; // Clean 1.30s RPG telegraph!
            pendingZonePos = target.position();
            // Tight 1.85-radius fire-dive zone (hitbox 1.70 strictly inside visual!) so back fights stay crystal clear!
            broadcastVfx(server, SpellVfxKind.DRAGON_BELLY_NOVA, pendingZonePos, getYRot(),
                    1.30F, 1.85F, 1.85F, 0.0F, 0.0F, 2.4F, 0xFF5500, 0xFFE066);
            playSound(SoundEvents.BAT_AMBIENT, 1.6F, 0.72F);
        }
    }

    private void resolveFireDiveZone(ServerLevel server) {
        playSound(SoundEvents.BLAZE_SHOOT, 1.4F, 0.92F);
        server.sendParticles(ParticleTypes.FLAME, pendingZonePos.x, pendingZonePos.y + 0.5, pendingZonePos.z, 14, 0.9, 0.4, 0.9, 0.08);
        for (ServerPlayer sp : server.players()) {
            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
            if (Math.hypot(sp.getX() - pendingZonePos.x, sp.getZ() - pendingZonePos.z) <= 1.70
                    && Math.abs(sp.getY() - pendingZonePos.y) <= 2.4) {
                sp.hurt(server.damageSources().mobAttack(this), biteDamage * 1.25F);
                sp.igniteForSeconds(3.5F);
            }
        }
    }

    private ServerPlayer findNearestFighter(ServerLevel server) {
        ServerPlayer best = null;
        double bestScore = Double.MAX_VALUE;
        for (ServerPlayer sp : server.players()) {
            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
            double d2 = sp.distanceToSqr(this);
            if (d2 > 54.0 * 54.0) continue;
            // Slightly prefer elevated riders standing on the dragon's spine/wings!
            double score = d2 - (sp.getY() > getY() - 6.0 ? 25.0 : 0.0);
            if (score < bestScore) {
                bestScore = score;
                best = sp;
            }
        }
        return best;
    }

    private void broadcastVfx(ServerLevel server, SpellVfxKind kind, Vec3 pos, float yaw,
                              float windupSec, float durationSec, float radius, float length,
                              float width, float height, int primary, int secondary) {
        SpellVfxPayload payload = new SpellVfxPayload(
                nextVfxId++, getId(), kind, pos.x, pos.y, pos.z, yaw,
                primary, secondary, windupSec, durationSec,
                radius, length, width, height, 360.0F, 0.0F, (byte) 1, (byte) 0);
        for (ServerPlayer sp : server.players()) {
            if (sp.distanceToSqr(pos) <= 96.0 * 96.0) {
                ServerPlayNetworking.send(sp, payload);
            }
        }
    }

    @Override
    public boolean isAlliedTo(Entity entity) {
        return entity instanceof LdMob || entity instanceof CinderBatEntity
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
