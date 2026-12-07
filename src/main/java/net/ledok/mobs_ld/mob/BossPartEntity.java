package net.ledok.mobs_ld.mob;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Lightweight, non-persistent, collision-free sub-hitbox synced every server tick to a parent {@link LdMob}
 * (declared via {@code parts} in {@code mobs_ld/entities/<id>.json}).
 *
 * <p>Unlike a single giant AABB, articulated sub-hitboxes follow a colossal dragon's snout, neck, forelegs, hind
 * legs, wing shoulders, and tail so players attacking anywhere on the visible body land melee swings, arrows,
 * tridents, and spells reliably without ever hitting empty air or getting trapped inside a huge cube.
 */
public class BossPartEntity extends Entity {
    private static final EntityDataAccessor<Integer> DATA_PARENT_ID =
            SynchedEntityData.defineId(BossPartEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_WIDTH =
            SynchedEntityData.defineId(BossPartEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_HEIGHT =
            SynchedEntityData.defineId(BossPartEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<String> DATA_PART_NAME =
            SynchedEntityData.defineId(BossPartEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Boolean> DATA_SOLID =
            SynchedEntityData.defineId(BossPartEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_ATTACKABLE =
            SynchedEntityData.defineId(BossPartEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_SUPPRESSED =
            SynchedEntityData.defineId(BossPartEntity.class, EntityDataSerializers.BOOLEAN);

    @Nullable
    private LdMob parent;
    @Nullable
    private MobDeclaration.HitboxPart spec;

    public BossPartEntity(EntityType<? extends BossPartEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    /** Server-only initialisation immediately after creating the entity for {@code parent}. */
    public void configure(LdMob parent, MobDeclaration.HitboxPart spec) {
        configure(parent, spec, false, true);
    }

    /**
     * Server-only initialisation with independent solid collision (for physical dragon legs or static walkable Spine
     * ramps) and attackability (true for combat hitboxes, false for pure walkable floor slabs).
     */
    public void configure(LdMob parent, MobDeclaration.HitboxPart spec, boolean solid, boolean attackable) {
        this.parent = parent;
        this.spec = spec;
        this.entityData.set(DATA_PARENT_ID, parent.getId());
        this.entityData.set(DATA_WIDTH, Math.max(0.4F, spec.width()));
        this.entityData.set(DATA_HEIGHT, Math.max(0.25F, spec.height()));
        this.entityData.set(DATA_PART_NAME, spec.name());
        this.entityData.set(DATA_SOLID, solid);
        this.entityData.set(DATA_ATTACKABLE, attackable);
        this.refreshDimensions();
        syncToParent();
    }

    public boolean isSolidCollider() {
        return entityData.get(DATA_SOLID);
    }

    /** Server-only: toggles solid physical collision (e.g. solid standing legs vs. non-solid during Spine stage). */
    public void setSolidCollider(boolean solid) {
        if (entityData.get(DATA_SOLID) != solid) {
            entityData.set(DATA_SOLID, solid);
        }
    }

    /** Server-only: temporarily suppresses raycasts when an armor weakpoint or spine deck occupies this space. */
    public void setSuppressed(boolean suppressed) {
        if (entityData.get(DATA_SUPPRESSED) != suppressed) {
            entityData.set(DATA_SUPPRESSED, suppressed);
        }
    }

    /** Server-only: moves this sub-hitbox to its authored offset along the parent's current facing. */
    public void syncToParent() {
        if (parent == null || spec == null) {
            return;
        }
        Vec3 pos = spec.worldPos(parent.position(), parent.yBodyRot);
        this.xo = this.getX();
        this.yo = this.getY();
        this.zo = this.getZ();
        this.setPos(pos.x, pos.y, pos.z);
        this.setYRot(parent.yBodyRot);
        this.setDeltaMovement(Vec3.ZERO);
        this.hasImpulse = false;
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

    public String partName() {
        return entityData.get(DATA_PART_NAME);
    }

    public float damageMultiplier() {
        return spec != null ? spec.damageMultiplier() : 1.0F;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_PARENT_ID, -1);
        builder.define(DATA_WIDTH, 1.0F);
        builder.define(DATA_HEIGHT, 1.0F);
        builder.define(DATA_PART_NAME, "");
        builder.define(DATA_SOLID, false);
        builder.define(DATA_ATTACKABLE, true);
        builder.define(DATA_SUPPRESSED, false);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (DATA_WIDTH.equals(key) || DATA_HEIGHT.equals(key)) {
            this.refreshDimensions();
        }
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return EntityDimensions.scalable(
                Math.max(0.4F, entityData.get(DATA_WIDTH)),
                Math.max(0.25F, entityData.get(DATA_HEIGHT))
        );
    }

    @Override
    public void tick() {
        super.tick();
        this.setDeltaMovement(Vec3.ZERO);
        if (!level().isClientSide()) {
            if (parent == null || parent.isRemoved() || parent.isDeadOrDying()) {
                discard();
            }
        }
    }

    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        this.setPos(x, y, z);
        this.setRot(yRot, xRot);
    }

    @Override
    public boolean isPickable() {
        if (!entityData.get(DATA_ATTACKABLE) || entityData.get(DATA_SUPPRESSED)) {
            return false;
        }
        LdMob owner = parentMob();
        return owner != null && !owner.isDeadOrDying() && !owner.isRemoved();
    }

    @Override
    public boolean isAttackable() {
        return isPickable();
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeCollidedWith() {
        return isSolidCollider();
    }

    @Override
    public boolean isInvisible() {
        return true;
    }

    @Override
    public boolean fireImmune() {
        LdMob owner = parentMob();
        return owner == null || owner.fireImmune();
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        LdMob owner = parentMob();
        return owner == null || owner.isRemoved() || owner.isDeadOrDying() || owner.isInvulnerableTo(source);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide() || parent == null || parent.isRemoved() || parent.isDeadOrDying()) {
            return false;
        }
        if (this.isInvulnerableTo(source)) {
            return false;
        }
        return parent.hurtFromPart(this, source, amount);
    }

    @Override
    public boolean is(Entity entity) {
        return this == entity || (parent != null && parent == entity);
    }

    @Override
    public boolean isAlliedTo(Entity entity) {
        LdMob owner = parentMob();
        return entity == owner || (owner != null && owner.isAlliedTo(entity));
    }

    @Nullable
    @Override
    public ItemStack getPickResult() {
        LdMob owner = parentMob();
        return owner != null ? owner.getPickResult() : null;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag compound) {
        // Non-persistent sub-hitbox: parent spawns fresh parts on tick.
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag compound) {
    }
}
