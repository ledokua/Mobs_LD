package net.ledok.mobs_ld.mob;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.ledok.mobs_ld.network.SpellVfxKind;
import net.ledok.mobs_ld.network.SpellVfxPayload;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * Zone-attacking Volcanic Pyromancer raid add ({@code mobs_ld:ember_pyromancer}) summoned on The Molten World-Breaker's
 * spine and beside Volcanic Shrines:
 * <ul>
 *   <li>Casts crisp, readable RPG-Series telegraphed zone attacks ({@code 1.45s} windup) instead of mindless melee:
 *       alternating a <b>Magma Ripple Circle</b> ({@link SpellVfxKind#DRAGON_SEISMIC_RIPPLE}) and a
 *       <b>Scorching Fissure Lane</b> ({@link SpellVfxKind#DRAGON_OBSIDIAN_BLADE}) aimed straight at its target!</li>
 *   <li>Fire-immune, sun-immune, and dynamically scaled from the parent dragon's Max HP &amp; Attack Damage.</li>
 * </ul>
 */
public class EmberPyromancerEntity extends AbstractSkeleton {
    private static int nextVfxId = 960_000;

    private UUID ownerBossId;
    private float spellDamage = 9.0F;
    private int castCooldown = 55;
    private int castWindup;
    private boolean nextIsLine;
    private Vec3 castOrigin = Vec3.ZERO;
    private float castYaw;

    public EmberPyromancerEntity(EntityType<? extends AbstractSkeleton> type, Level level) {
        super(type, level);
        this.xpReward = 5;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return AbstractSkeleton.createAttributes()
                .add(Attributes.MAX_HEALTH, 36.0)
                .add(Attributes.MOVEMENT_SPEED, 0.24)
                .add(Attributes.ATTACK_DAMAGE, 8.0)
                .add(Attributes.FOLLOW_RANGE, 44.0);
    }

    @Override
    public void reassessWeaponGoal() {
        // Pure zone-caster AI driven by customServerAiStep().
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.BLAZE_AMBIENT;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.SKELETON_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.SKELETON_DEATH;
    }

    @Override
    protected SoundEvent getStepSound() {
        return SoundEvents.SKELETON_STEP;
    }

    public void configureForBoss(LdMob boss, double maxHp, double atkDamage) {
        this.ownerBossId = boss.getUUID();
        this.spellDamage = (float) Math.max(6.0, atkDamage * 1.15);
        var hp = getAttribute(Attributes.MAX_HEALTH);
        if (hp != null) {
            hp.setBaseValue(Math.max(22.0, maxHp));
        }
        var atk = getAttribute(Attributes.ATTACK_DAMAGE);
        if (atk != null) {
            atk.setBaseValue(Math.max(5.0, atkDamage));
        }
        setHealth((float) Math.max(22.0, maxHp));
        setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.GOLDEN_HELMET));
        setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.NETHERITE_CHESTPLATE));
        setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BLAZE_ROD));
        setDropChance(EquipmentSlot.HEAD, 0.0F);
        setDropChance(EquipmentSlot.CHEST, 0.0F);
        setDropChance(EquipmentSlot.MAINHAND, 0.0F);
    }

    @Override
    public boolean fireImmune() {
        return true;
    }

    @Override
    protected boolean isSunBurnTick() {
        return false;
    }

    @Override
    public void performRangedAttack(LivingEntity target, float velocity) {
        // Replaced by crisp RPG-Series zone casting in customServerAiStep().
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (!(level() instanceof ServerLevel server)) {
            return;
        }
        if (ownerBossId != null) {
            Entity owner = server.getEntity(ownerBossId);
            if (owner == null || !owner.isAlive() || owner.isRemoved()) {
                discard();
                return;
            }
            // Active back-deck locomotion: vanilla GroundPathNavigation fails over air on top of the dragon's
            // ColossusSurfacePhysics deck, so steer directly across his curved spine toward/around players while
            // staying strictly on the walkable back surface!
            boolean onBossBack = false;
            if (owner instanceof LdMob boss && (boss.isSpineDowned() || boss.isUprightBackWalkable())) {
                double surfY = ColossusSurfacePhysics.sampleWorldSurfaceY(boss, getX(), getZ());
                if (!Double.isNaN(surfY) && Math.abs(getY() - surfY) <= 3.5) {
                    steerAcrossBossBack(server, boss, surfY);
                    onBossBack = true;
                }
            }
            if (!onBossBack && castWindup <= 0) {
                ServerPlayer groundTarget = findNearestFighter(server);
                if (groundTarget != null && distanceToSqr(groundTarget) > 9.5 * 9.5) {
                    getNavigation().moveTo(groundTarget, 1.05);
                }
            }
        }
        if ((tickCount % 6) == 0) {
            server.sendParticles(ParticleTypes.FLAME, getX(), getY() + 1.5, getZ(), 1, 0.25, 0.25, 0.25, 0.01);
        }

        if (castWindup > 0) {
            getNavigation().stop();
            castWindup--;
            if (castWindup == 0) {
                resolveZoneCast(server);
            }
            return;
        }

        if (castCooldown > 0) {
            castCooldown--;
            return;
        }

        ServerPlayer target = findNearestFighter(server);
        if (target == null) {
            castCooldown = 20;
            return;
        }
        setTarget(target);
        getLookControl().setLookAt(target, 30.0F, 30.0F);

        double dx = target.getX() - getX();
        double dz = target.getZ() - getZ();
        castYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        castWindup = 29; // Clear 1.45s RPG zone telegraph!
        castCooldown = 86 + random.nextInt(24);
        if (nextIsLine) {
            // Tight, unmistakable Scorching Fissure Lane firing straight from the Pyromancer (strictly matches hitbox!)
            castOrigin = position();
            broadcastVfx(server, SpellVfxKind.DRAGON_OBSIDIAN_BLADE, castOrigin, castYaw,
                    1.45F, 2.05F, 0.0F, 10.5F, 1.80F, 2.4F, 0xFF5500, 0xFFE066);
        } else {
            // Tight, crisp Magma Ripple Circle locked beneath the target's feet (radius 2.05 -> hitbox 1.90!)
            castOrigin = target.position();
            broadcastVfx(server, SpellVfxKind.DRAGON_SEISMIC_RIPPLE, castOrigin, castYaw,
                    1.45F, 2.05F, 2.05F, 0.0F, 0.0F, 3.0F, 0xFF4400, 0xFFE066);
        }
        playSound(SoundEvents.BLAZE_SHOOT, 1.5F, 0.75F);
    }

    /** Actively walks &amp; strafes across the dragon's curved spine deck without walking off the edge! */
    private void steerAcrossBossBack(ServerLevel server, LdMob boss, double currentSurfY) {
        if (castWindup > 0) {
            setDeltaMovement(0.0, 0.0, 0.0);
            return;
        }
        ServerPlayer target = findNearestFighter(server);
        double vx = 0.0;
        double vz = 0.0;
        double speed = 0.21;
        if (target != null && Math.abs(target.getY() - getY()) <= 5.5) {
            setTarget(target);
            double dx = target.getX() - getX();
            double dz = target.getZ() - getZ();
            double dist = Math.hypot(dx, dz);
            float faceYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            setYRot(Mth.rotLerp(0.28F, getYRot(), faceYaw));
            yBodyRot = getYRot();
            yHeadRot = getYRot();
            if (dist > 5.2) {
                vx = (dx / dist) * speed;
                vz = (dz / dist) * speed;
            } else if (dist < 2.6 && dist > 0.1) {
                vx = -(dx / dist) * (speed * 0.78);
                vz = -(dz / dist) * (speed * 0.78);
            } else if (dist > 0.1) {
                // Active tactical sideways strafe across the dragon's back!
                double strafeSign = ((getId() + tickCount / 45) % 2 == 0) ? 1.0 : -1.0;
                vx = (-dz / dist) * (speed * 0.72) * strafeSign;
                vz = (dx / dist) * (speed * 0.72) * strafeSign;
            }
        } else {
            // Patrol actively along the spine center even before a player finishes climbing!
            double ang = (tickCount * 0.06) + getId() * 1.3;
            Vec3 patrolTarget = new MobDeclaration.HitboxPart("patrol",
                    Math.sin(ang) * 5.2, boss.isSpineDowned() ? 7.8 : 14.0, Math.cos(ang * 1.4) * 2.4,
                    1.0F, 1.0F, 1.0F).worldPos(boss.position(), boss.yBodyRot);
            double dx = patrolTarget.x - getX();
            double dz = patrolTarget.z - getZ();
            double dist = Math.hypot(dx, dz);
            if (dist > 0.4) {
                vx = (dx / dist) * (speed * 0.75);
                vz = (dz / dist) * (speed * 0.75);
                float faceYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                setYRot(Mth.rotLerp(0.22F, getYRot(), faceYaw));
                yBodyRot = getYRot();
                yHeadRot = getYRot();
            }
        }
        // Edge-safe lookahead: only step if 0.9 blocks ahead stays solidly atop the dragon's back deck!
        double lookX = getX() + vx * 4.5;
        double lookZ = getZ() + vz * 4.5;
        double nextSurf = ColossusSurfacePhysics.sampleWorldSurfaceY(boss, lookX, lookZ);
        if (Double.isNaN(nextSurf) || nextSurf < boss.getY() + (boss.isSpineDowned() ? 5.8 : 11.5)) {
            // Gently steer back toward the spine center instead of walking off the wing/edge!
            Vec3 center = new MobDeclaration.HitboxPart("mid", 0.5, boss.isSpineDowned() ? 7.8 : 14.0, 0.0,
                    1.0F, 1.0F, 1.0F).worldPos(boss.position(), boss.yBodyRot);
            double cdx = center.x - getX();
            double cdz = center.z - getZ();
            double clen = Math.max(0.2, Math.hypot(cdx, cdz));
            vx = (cdx / clen) * (speed * 0.75);
            vz = (cdz / clen) * (speed * 0.75);
        }
        double nextY = ColossusSurfacePhysics.sampleWorldSurfaceY(boss, getX() + vx, getZ() + vz);
        double vy = Double.isNaN(nextY) ? 0.0 : Mth.clamp(nextY - getY(), -0.35, 0.45);
        setDeltaMovement(vx, vy, vz);
        hasImpulse = true;
        setOnGround(true);
        resetFallDistance();
    }

    private void resolveZoneCast(ServerLevel server) {
        playSound(SoundEvents.GENERIC_EXPLODE.value(), 1.6F, 0.85F);
        if (nextIsLine) {
            double rad = Math.toRadians(castYaw);
            double fx = -Math.sin(rad);
            double fz = Math.cos(rad);
            double rx = Math.cos(rad);
            double rz = Math.sin(rad);
            for (ServerPlayer sp : server.players()) {
                if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                if (Math.abs(sp.getY() - castOrigin.y) > 2.4) continue;
                double dx = sp.getX() - castOrigin.x;
                double dz = sp.getZ() - castOrigin.z;
                double along = dx * fx + dz * fz;
                double side = Math.abs(dx * rx + dz * rz);
                // Strictly inside the 1.80-wide glowing visual line (half-width <= 0.85) — ZERO phantom edge hits!
                if (along >= 0.0 && along <= 10.5 && side <= 0.85) {
                    sp.hurt(server.damageSources().mobAttack(this), spellDamage);
                    sp.igniteForSeconds(4.0F);
                }
            }
        } else {
            for (ServerPlayer sp : server.players()) {
                if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                // Strictly inside the 2.05-radius glowing visual circle (<= 1.90) & tight vertical band (<= 2.4)!
                if (Math.hypot(sp.getX() - castOrigin.x, sp.getZ() - castOrigin.z) <= 1.90
                        && Math.abs(sp.getY() - castOrigin.y) <= 2.4) {
                    sp.hurt(server.damageSources().mobAttack(this), spellDamage);
                    sp.igniteForSeconds(4.0F);
                }
            }
        }
        nextIsLine = !nextIsLine;
    }

    private ServerPlayer findNearestFighter(ServerLevel server) {
        ServerPlayer best = null;
        double bestDist2 = 34.0 * 34.0;
        for (ServerPlayer sp : server.players()) {
            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
            double d2 = sp.distanceToSqr(this);
            if (d2 < bestDist2) {
                bestDist2 = d2;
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
    public boolean shouldBeSaved() {
        return ownerBossId == null;
    }
}
