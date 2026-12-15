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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * The World-Breaker's Ashen Guardian ({@code mobs_ld:ashen_guardian}): a charred thrall in a blackened helm that
 * guards the Shrines, the healing rifts and the ground flanks. It replaces the vanilla zombie placeholder.
 * <ul>
 *   <li>It never hits on contact. In reach it stops, raises its axe and marks a {@value #CLEAVE_ANGLE_DEG}° cone in
 *       front of it for 0.8 s; only players still inside that cone when the axe falls are hit, so a step to the side,
 *       a step behind it or a roll always avoids the blow.</li>
 *   <li>Guardians spread over the raid: a raider other guardians already crowd counts as farther away, and at most
 *       {@value #MAX_CLEAVES_PER_TARGET} cleaves are aimed at one raider at a time.</li>
 *   <li>It shoves other adds apart (so they don't pile up) but never shoves players.</li>
 * </ul>
 */
public class AshenGuardianEntity extends Zombie {
    /** Wind-up before the cleave (0.8 s): the cone is on the ground for the whole wind-up. */
    public static final int CLEAVE_WINDUP_TICKS = 16;
    /** Reach of the drawn cone, in blocks. */
    public static final double CLEAVE_RADIUS = 3.2;
    /** Full opening of the drawn cone, in degrees. */
    public static final float CLEAVE_ANGLE_DEG = 100.0F;
    /** At most this many guardian cleaves are aimed at one raider at the same time. */
    public static final int MAX_CLEAVES_PER_TARGET = 2;
    /** The hit stays this far inside the drawn rim and edges, so grazing the line is safe. */
    private static final double EDGE_MARGIN = 0.15;
    private static final float EDGE_MARGIN_DEG = 4.0F;
    private static final double START_REACH = 2.6;
    private static int nextVfxId = 975_000;

    private UUID ownerBossId;
    private float cleaveDamage = 9.0F;
    private int cleaveCooldown = 30;
    private int windup;
    private float cleaveYaw;
    private Vec3 cleaveOrigin = Vec3.ZERO;
    private UUID cleaveTargetId;
    private ServerPlayer chased;
    private int retargetCooldown;
    private int repathCooldown;

    public AshenGuardianEntity(EntityType<? extends Zombie> type, Level level) {
        super(type, level);
        this.xpReward = 5;
        setCanPickUpLoot(false);
        setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_AXE));
        setDropChance(EquipmentSlot.MAINHAND, 0.0F);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Zombie.createAttributes()
                .add(Attributes.MAX_HEALTH, 40.0)
                .add(Attributes.MOVEMENT_SPEED, 0.25)
                .add(Attributes.ATTACK_DAMAGE, 8.0)
                .add(Attributes.FOLLOW_RANGE, 40.0)
                // Zombie base (2) plus the netherite helmet the vanilla placeholder wore (3 armour, 3 toughness,
                // 0.1 knockback resistance): its own helm is part of the texture now, so it is as tough as before.
                .add(Attributes.ARMOR, 5.0)
                .add(Attributes.ARMOR_TOUGHNESS, 3.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.1)
                .add(Attributes.SPAWN_REINFORCEMENTS_CHANCE, 0.0)
                .add(Attributes.SCALE, 1.1);
    }

    public void configureForBoss(LdMob boss, double maxHp, double atkDamage) {
        this.ownerBossId = boss.getUUID();
        // The placeholder hit for its attack damage plus an iron sword (+5) on contact; one marked cleave does the same.
        this.cleaveDamage = (float) Math.max(7.0, atkDamage + 5.0);
        var hp = getAttribute(Attributes.MAX_HEALTH);
        if (hp != null) {
            hp.setBaseValue(Math.max(24.0, maxHp));
        }
        var atk = getAttribute(Attributes.ATTACK_DAMAGE);
        if (atk != null) {
            atk.setBaseValue(Math.max(4.0, atkDamage));
        }
        setHealth((float) Math.max(24.0, maxHp));
    }

    @Override
    protected void registerGoals() {
        // No vanilla melee and no vanilla targeting: approach and the marked cleave are driven by customServerAiStep().
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(8, new RandomLookAroundGoal(this));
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
        }

        if (windup > 0) {
            // Rooted for the whole wind-up and facing the cone it drew: the cone never follows the player.
            windup--;
            getNavigation().stop();
            Vec3 v = getDeltaMovement();
            setDeltaMovement(0.0, v.y, 0.0);
            face(cleaveYaw);
            if (windup % 4 == 0) {
                double rad = Math.toRadians(cleaveYaw);
                server.sendParticles(ParticleTypes.SMALL_FLAME, getX() - Math.sin(rad) * 0.6, getY() + 2.3,
                        getZ() + Math.cos(rad) * 0.6, 2, 0.15, 0.15, 0.15, 0.01);
            }
            if (windup == 0) {
                strike(server);
            }
            return;
        }

        if (cleaveCooldown > 0) {
            cleaveCooldown--;
        }
        if (--retargetCooldown <= 0 || chased == null || !isFighter(chased) || !inReachHeight(chased)) {
            retargetCooldown = 10;
            chased = pickTarget(server);
        }
        if (chased == null) {
            setTarget(null);
            return;
        }
        setTarget(chased);
        getLookControl().setLookAt(chased, 30.0F, 30.0F);

        double dx = chased.getX() - getX();
        double dz = chased.getZ() - getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist <= START_REACH && Math.abs(chased.getY() - getY()) <= 1.6 && cleaveCooldown <= 0) {
            if (cleavesAimedAt(server, chased) >= MAX_CLEAVES_PER_TARGET) {
                // No stacking: two cones on one raider is the most anyone can read and roll out of.
                cleaveCooldown = 6 + random.nextInt(10);
                getNavigation().stop();
                return;
            }
            beginCleave(server, chased, dx, dz);
            return;
        }
        if (dist > 1.8) {
            if (--repathCooldown <= 0) {
                repathCooldown = 8;
                getNavigation().moveTo(chased, 1.0);
            }
        } else {
            getNavigation().stop();
        }
    }

    private void beginCleave(ServerLevel server, ServerPlayer target, double dx, double dz) {
        windup = CLEAVE_WINDUP_TICKS;
        cleaveYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        cleaveOrigin = position();
        cleaveTargetId = target.getUUID();
        getNavigation().stop();
        // Arms raised high is the model's half of the tell; the cone on the ground is the other.
        setAggressive(true);
        face(cleaveYaw);
        SpellVfxPayload payload = new SpellVfxPayload(
                nextVfxId++, getId(), SpellVfxKind.DRAGON_CLAW_SLASH,
                cleaveOrigin.x, cleaveOrigin.y, cleaveOrigin.z, cleaveYaw,
                0xFF5A1E, 0xFFE07A, CLEAVE_WINDUP_TICKS / 20.0F, 0.9F,
                (float) CLEAVE_RADIUS, 0.0F, 0.0F, 2.0F, CLEAVE_ANGLE_DEG, 0.0F, (byte) 1, (byte) 0);
        for (ServerPlayer sp : server.players()) {
            if (sp.distanceToSqr(cleaveOrigin) <= 80.0 * 80.0) {
                ServerPlayNetworking.send(sp, payload);
            }
        }
        playSound(SoundEvents.FIRECHARGE_USE, 1.0F, 0.6F);
    }

    private void strike(ServerLevel server) {
        setAggressive(false);
        swing(InteractionHand.MAIN_HAND);
        cleaveCooldown = 34 + random.nextInt(16);
        cleaveTargetId = null;
        for (ServerPlayer sp : server.players()) {
            if (!isFighter(sp)) continue;
            if (inCleave(cleaveOrigin, cleaveYaw, sp.position())) {
                sp.hurt(server.damageSources().mobAttack(this), cleaveDamage);
                sp.igniteForSeconds(1.5F);
            }
        }
        playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.3F, 0.7F);
        double rad = Math.toRadians(cleaveYaw);
        server.sendParticles(ParticleTypes.SWEEP_ATTACK, cleaveOrigin.x - Math.sin(rad) * 1.6, cleaveOrigin.y + 1.0,
                cleaveOrigin.z + Math.cos(rad) * 1.6, 1, 0.0, 0.0, 0.0, 0.0);
    }

    /**
     * True when a player standing at {@code pos} is inside the cone drawn from {@code origin} facing {@code yawDeg}
     * (Minecraft yaw). The hit stays a little inside the drawn rim and edges, so the line on the ground is honest.
     */
    public static boolean inCleave(Vec3 origin, float yawDeg, Vec3 pos) {
        if (Math.abs(pos.y - origin.y) > 2.0) {
            return false;
        }
        double dx = pos.x - origin.x;
        double dz = pos.z - origin.z;
        double d2 = dx * dx + dz * dz;
        double reach = CLEAVE_RADIUS - EDGE_MARGIN;
        if (d2 > reach * reach) {
            return false;
        }
        if (d2 < 0.36) {
            // Standing inside the guardian itself.
            return true;
        }
        double toward = Math.toDegrees(Math.atan2(-dx, dz));
        return Math.abs(Mth.wrapDegrees(toward - yawDeg)) <= CLEAVE_ANGLE_DEG * 0.5F - EDGE_MARGIN_DEG;
    }

    private void face(float yaw) {
        setYRot(yaw);
        yBodyRot = yaw;
        yHeadRot = yaw;
        double rad = Math.toRadians(yaw);
        getLookControl().setLookAt(getX() - Math.sin(rad) * 4.0, getEyeY(), getZ() + Math.cos(rad) * 4.0);
    }

    private int cleavesAimedAt(ServerLevel server, ServerPlayer target) {
        return server.getEntitiesOfClass(AshenGuardianEntity.class, target.getBoundingBox().inflate(8.0, 4.0, 8.0),
                g -> g != this && g.isAlive() && g.windup > 0 && target.getUUID().equals(g.cleaveTargetId)).size();
    }

    private ServerPlayer pickTarget(ServerLevel server) {
        ServerPlayer best = null;
        double bestScore = Double.MAX_VALUE;
        for (ServerPlayer sp : server.players()) {
            if (!isFighter(sp) || !inReachHeight(sp)) continue;
            double d2 = sp.distanceToSqr(this);
            if (d2 > 36.0 * 36.0) continue;
            // Spread over the raid: a player other guardians already crowd counts as farther away.
            int crowding = server.getEntitiesOfClass(AshenGuardianEntity.class, sp.getBoundingBox().inflate(3.0),
                    g -> g != this && g.isAlive()).size();
            double score = d2 + crowding * 40.0;
            if (score < bestScore) {
                bestScore = score;
                best = sp;
            }
        }
        return best;
    }

    private static boolean isFighter(ServerPlayer sp) {
        return sp.isAlive() && !sp.isSpectator() && !sp.isCreative();
    }

    /** Riders up on the dragon are out of a ground guardian's reach; it keeps to the raiders below. */
    private boolean inReachHeight(ServerPlayer sp) {
        return Math.abs(sp.getY() - getY()) <= 6.0;
    }

    /** Pushes other adds apart so they never pile up, but never shoves a raider. */
    @Override
    protected void doPush(Entity entity) {
        if (!(entity instanceof Player)) {
            super.doPush(entity);
        }
    }

    @Override
    public boolean fireImmune() {
        return true;
    }

    @Override
    protected boolean isSunSensitive() {
        return false;
    }

    @Override
    protected boolean convertsInWater() {
        return false;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.HUSK_AMBIENT;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.HUSK_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.HUSK_DEATH;
    }

    @Override
    protected SoundEvent getStepSound() {
        return SoundEvents.HUSK_STEP;
    }

    @Override
    public boolean isAlliedTo(Entity entity) {
        return entity instanceof LdMob || entity instanceof AshenGuardianEntity || entity instanceof CinderBatEntity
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
