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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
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
 * <p>Raid players disrupt each Shrine by standing inside its glowing 5.5-block ritual capture ring (faster with more
 * players!) and/or striking its crystal core directly — disrupting it detonates the pillar and blasts golden backlash
 * energy straight back into the dragon!
 */
public class WorldBreakerShrineEntity extends Mob {
    public static final double CAPTURE_RADIUS = 5.5;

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
    private int interactCooldown;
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
        if (interactCooldown > 0) {
            interactCooldown--;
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
        // Count raid players actively standing inside the Shrine's glowing ritual capture ring!
        int capturers = 0;
        for (ServerPlayer player : server.players()) {
            if (!player.isAlive() || player.isSpectator() || player.isCreative()) {
                continue;
            }
            double horiz = Math.hypot(player.getX() - getX(), player.getZ() - getZ());
            double dy = Math.abs(player.getY() - getY());
            if (horiz <= CAPTURE_RADIUS && dy <= 4.0) {
                capturers++;
            }
        }
        entityData.set(DATA_BEING_CAPTURED, capturers > 0);
        if (capturers > 0) {
            // ~4.6s solo, ~2.3s with 3 players!
            float gain = (0.0108F + 0.0055F * Math.min(3, capturers - 1));
            disruptProgress = Mth.clamp(disruptProgress + gain, 0.0F, 1.0F);
            entityData.set(DATA_DISRUPT, disruptProgress);
            if (tickCount % 8 == 0) {
                playSound(SoundEvents.NOTE_BLOCK_CHIME.value(), 1.2F, 0.75F + disruptProgress * 0.95F);
                server.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, getX(), getY() + 2.8, getZ(),
                        8, 1.2, 0.8, 1.2, 0.06);
            }
            if (disruptProgress >= 1.0F) {
                completeDisruption(server);
                return;
            }
        } else if (disruptProgress > 0.0F) {
            // Very slow decay if nobody holds the circle
            disruptProgress = Math.max(0.0F, disruptProgress - 0.0012F);
            entityData.set(DATA_DISRUPT, disruptProgress);
        }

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
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (disrupted || parent == null || parent.isRemoved() || parent.isDeadOrDying()) {
            return InteractionResult.PASS;
        }
        if (!level().isClientSide() && level() instanceof ServerLevel server && interactCooldown <= 0) {
            interactCooldown = 18;
            if (parent.getTarget() == null && !player.isCreative() && !player.isSpectator()) {
                parent.setTarget(player);
            }
            disruptProgress = Mth.clamp(disruptProgress + 0.22F, 0.0F, 1.0F);
            entityData.set(DATA_DISRUPT, disruptProgress);
            playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 1.6F, 1.0F + disruptProgress * 0.7F);
            server.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, getX(), getY() + 3.0, getZ(), 18, 1.0, 0.9, 1.0, 0.09);
            server.sendParticles(ParticleTypes.END_ROD, getX(), getY() + 3.2, getZ(), 10, 0.8, 0.8, 0.8, 0.08);
            if (disruptProgress >= 1.0F) {
                completeDisruption(server);
            }
        }
        return InteractionResult.sidedSuccess(level().isClientSide());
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
        boolean landed = super.hurt(source, amount);
        if (landed && level() instanceof ServerLevel server) {
            if (source.getEntity() instanceof Player player && parent.getTarget() == null
                    && !player.isCreative() && !player.isSpectator()) {
                parent.setTarget(player);
            }
            // Damaging the Shrine crystal also accelerates ritual disruption cleanly!
            float frac = amount / Math.max(1.0F, getMaxHealth());
            disruptProgress = Mth.clamp(disruptProgress + frac, 0.0F, 1.0F);
            entityData.set(DATA_DISRUPT, disruptProgress);
            playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 1.2F, 0.9F + disruptProgress * 0.6F);
            server.sendParticles(ParticleTypes.FLAME, getX(), getY() + 3.2, getZ(), 10, 0.8, 0.8, 0.8, 0.08);
            if (disruptProgress >= 1.0F || getHealth() <= 0.0F) {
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
                player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 200, 1, false, true));
                player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 200, 0, false, true));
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
