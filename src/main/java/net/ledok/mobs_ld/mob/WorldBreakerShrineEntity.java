package net.ledok.mobs_ld.mob;

import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Interactive World-of-Warcraft-style Volcanic Ritual Shrine spawned during Phase 3 of The Molten World-Breaker
 * encounter: channels a blazing magma barrier tether into the colossal dragon while periodically summoning fiery
 * Shrine Guardian zombies and dropping dodgeable lava rings.
 *
 * <p>A Shrine only falls to damage: its health is a share of the World-Breaker's own
 * ({@link WorldBreakerEncounter#SHRINE_HP_FRAC}, more with more players), so raising the boss's health on a server
 * raises the Shrines' with it, and no single hit takes more than {@link WorldBreakerEncounter#maxPlayerHit}. The ring on
 * the ground fills as it loses health and flares while it is being hit. Breaking it detonates the pillar and blasts
 * backlash energy into the dragon.
 */
public class WorldBreakerShrineEntity extends Mob {
    public static final double CAPTURE_RADIUS = 5.5;
    /** Ticks the ring keeps flaring after the Shrine was last hit. */
    private static final int UNDER_ATTACK_TICKS = 20;

    private static final EntityDataAccessor<Integer> DATA_PARENT_ID =
            SynchedEntityData.defineId(WorldBreakerShrineEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_DISRUPT =
            SynchedEntityData.defineId(WorldBreakerShrineEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> DATA_BEING_CAPTURED =
            SynchedEntityData.defineId(WorldBreakerShrineEntity.class, EntityDataSerializers.BOOLEAN);

    @Nullable
    private LdMob parent;
    private float disruptProgress;
    private int summonCooldown = 120;
    private int lastHitTick = -1000;
    private boolean disrupted;

    public WorldBreakerShrineEntity(EntityType<? extends WorldBreakerShrineEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
        this.setNoAi(true);
        this.xpReward = 0;
        this.setCustomNameVisible(false);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 200.0)
                .add(Attributes.MOVEMENT_SPEED, 0.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0);
    }

    public void configure(LdMob parent, Vec3 pos, float scaledHp) {
        this.parent = parent;
        this.entityData.set(DATA_PARENT_ID, parent.getId());
        this.entityData.set(DATA_DISRUPT, 0.0F);
        this.entityData.set(DATA_BEING_CAPTURED, false);
        var maxHealthAttr = this.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealthAttr != null) {
            maxHealthAttr.setBaseValue(Math.max(40.0, scaledHp));
        }
        this.setHealth(Math.max(40.0F, scaledHp));
        this.setPos(pos.x, pos.y, pos.z);
        this.setCustomNameVisible(false);
    }

    public float disruptProgress() {
        return entityData.get(DATA_DISRUPT);
    }

    public boolean isBeingCaptured() {
        return entityData.get(DATA_BEING_CAPTURED);
    }

    @Nullable
    public LdMob parentMob() {
        if (parent != null) {
            return parent;
        }
        int id = entityData.get(DATA_PARENT_ID);
        if (id >= 0 && level().getEntity(id) instanceof LdMob resolved) {
            return resolved;
        }
        return null;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_PARENT_ID, -1);
        builder.define(DATA_DISRUPT, 0.0F);
        builder.define(DATA_BEING_CAPTURED, false);
    }

    @Override
    public EntityDimensions getDefaultDimensions(Pose pose) {
        return EntityDimensions.scalable(2.6F, 4.2F);
    }

    @Override
    public void tick() {
        super.tick();
        this.setDeltaMovement(Vec3.ZERO);
        if (level().isClientSide()) {
            tickClientParticles();
            return;
        }
        if (!(level() instanceof ServerLevel server)) {
            return;
        }
        if (parent == null || parent.isRemoved() || parent.isDeadOrDying()) {
            discard();
            return;
        }
        if (disrupted) {
            return;
        }
        // Restrained emerald regeneration pulse along the rendered tether beam (zero particle cloud spam!)
        if (parent.worldBreakerEncounter() != null && parent.worldBreakerEncounter().isRegenActive()
                && (tickCount % 16) == 0) {
            Vec3 from = position().add(0.0, 3.6, 0.0);
            Vec3 to = parent.position().add(0.0, 7.5, 0.0);
            for (int i = 1; i <= 4; i++) {
                Vec3 p = from.lerp(to, i / 5.0);
                server.sendParticles(ParticleTypes.HAPPY_VILLAGER, p.x, p.y, p.z, 1, 0.14, 0.14, 0.14, 0.01);
            }
        }
        // The ring shows how much of its health is gone, and flares while the raid is hitting it.
        disruptProgress = Mth.clamp(1.0F - getHealth() / Math.max(1.0F, getMaxHealth()), 0.0F, 1.0F);
        entityData.set(DATA_DISRUPT, disruptProgress);
        entityData.set(DATA_BEING_CAPTURED, tickCount - lastHitTick <= UNDER_ATTACK_TICKS);

        // Shrine defense: spawns player-count-scaled Guardian Zombies periodically!
        if (--summonCooldown <= 0) {
            summonCooldown = 210;
            if (parent.worldBreakerEncounter() != null) {
                parent.worldBreakerEncounter().spawnPlaceholderAdd(server, position().add(0.0, 0.4, 0.0), 1);
            }
            server.sendParticles(ParticleTypes.LAVA, getX(), getY() + 1.2, getZ(), 8, 1.2, 0.5, 1.2, 0.08);
            playSound(SoundEvents.BLAZE_SHOOT, 1.4F, 0.65F);
        }
    }

    private void tickClientParticles() {
        if (tickCount % 10 != 0) {
            return;
        }
        boolean cap = isBeingCaptured();
        level().addParticle(cap ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.SMALL_FLAME,
                getX() + (random.nextDouble() - 0.5) * 0.9, getY() + 3.4,
                getZ() + (random.nextDouble() - 0.5) * 0.9, 0.0, 0.08, 0.0);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide() || disrupted || parent == null || parent.isRemoved() || parent.isDeadOrDying()) {
            return false;
        }
        if (!source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            if (source.is(DamageTypeTags.IS_FIRE) || source.is(DamageTypeTags.IS_FALL)) {
                return false;
            }
            Entity attacker = source.getEntity();
            if (attacker == parent || attacker instanceof WorldBreakerShrineEntity
                    || attacker instanceof DragonArmorNodeEntity
                    || (attacker != null && parent.isAlliedTo(attacker))) {
                return false;
            }
        }
        if (!source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            // Same per-hit cap as his armour parts: a huge hit still takes several to break a Shrine.
            amount = Math.min(amount, WorldBreakerEncounter.maxPlayerHit(parent.getMaxHealth()));
        }
        boolean landed = super.hurt(source, amount);
        if (landed && level() instanceof ServerLevel server) {
            if (source.getEntity() instanceof Player player && parent.getTarget() == null
                    && !player.isCreative() && !player.isSpectator()) {
                parent.setTarget(player);
            }
            lastHitTick = tickCount;
            disruptProgress = Mth.clamp(1.0F - getHealth() / Math.max(1.0F, getMaxHealth()), 0.0F, 1.0F);
            entityData.set(DATA_DISRUPT, disruptProgress);
            entityData.set(DATA_BEING_CAPTURED, true);
            playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 1.2F, 0.9F + disruptProgress * 0.6F);
            server.sendParticles(ParticleTypes.FLAME, getX(), getY() + 3.2, getZ(), 10, 0.8, 0.8, 0.8, 0.08);
            if (getHealth() <= 0.0F) {
                completeDisruption(server);
            }
        }
        return landed;
    }

    private void completeDisruption(ServerLevel server) {
        if (disrupted) {
            return;
        }
        disrupted = true;
        var obs = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.OBSIDIAN.defaultBlockState());
        server.sendParticles(obs, getX(), getY() + 2.5, getZ(), 38, 1.4, 1.5, 1.4, 0.24);
        server.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, getX(), getY() + 3.0, getZ(), 32, 1.8, 1.4, 1.8, 0.14);
        server.sendParticles(ParticleTypes.LAVA, getX(), getY() + 2.8, getZ(), 22, 1.3, 1.2, 1.3, 0.16);
        // Reward participating players around the disrupted Shrine with Molten Overcharge (Strength II + Speed I)!
        for (ServerPlayer player : server.players()) {
            if (player.isAlive() && !player.isSpectator()
                    && Math.hypot(player.getX() - getX(), player.getZ() - getZ()) <= 12.5) {
                player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 200, 1, false, false, true));
                player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 200, 0, false, false, true));
            }
        }
        // Visible backlash energy stream from Shrine -> Boss!
        if (parent != null) {
            Vec3 from = position().add(0.0, 3.6, 0.0);
            Vec3 to = parent.position().add(0.0, 7.5, 0.0);
            for (int i = 0; i <= 18; i++) {
                Vec3 p = from.lerp(to, i / 18.0);
                server.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, p.x, p.y, p.z, 2, 0.25, 0.25, 0.25, 0.02);
                server.sendParticles(ParticleTypes.FLAME, p.x, p.y, p.z, 2, 0.25, 0.25, 0.25, 0.02);
            }
            if (parent.worldBreakerEncounter() != null) {
                parent.worldBreakerEncounter().onShrineDisrupted(this);
            }
        }
        playSound(SoundEvents.BEACON_DEACTIVATE, 2.6F, 0.72F);
        playSound(SoundEvents.GENERIC_EXPLODE.value(), 2.0F, 0.82F);
        discard();
    }

    @Override
    protected void dropAllDeathLoot(ServerLevel level, DamageSource damageSource) {
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeCollidedWith() {
        return false;
    }

    @Override
    public boolean fireImmune() {
        return true;
    }

    @Override
    public boolean isAlliedTo(Entity entity) {
        LdMob owner = parentMob();
        return entity == owner || entity instanceof WorldBreakerShrineEntity
                || entity instanceof DragonArmorNodeEntity
                || (owner != null && owner.isAlliedTo(entity));
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double dist) {
        return false;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag compound) {
    }

    @Override
    public void readAdditionalSaveData(CompoundTag compound) {
    }
}
