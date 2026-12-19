package net.ledok.mobs_ld.mob;

import net.ledok.mobs_ld.mob.combat.CombatGoal;
import net.ledok.mobs_ld.mob.combat.CombatHost;
import net.ledok.mobs_ld.mob.combat.MobCombat;
import net.ledok.mobs_ld.registry.ModEntities;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.control.BodyRotationControl;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.Animation;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The one entity class behind every data-driven mob. Its type-specific facts come from its {@link MobDeclaration};
 * its look comes from the GeckoLib assets named after its entity id (docs/models.md).
 *
 * <p>Animation is two GeckoLib controllers: {@code base} loops idle/walk, and {@code action} plays whatever the
 * server last started through {@link #playAction} (an ability clip, a transition) plus the death clip. The action
 * controller runs second, so it overrides every bone its clip keys. The server only syncs <i>which</i> clip and a
 * sequence number; the client never needs animation timing from the server.
 *
 * <p>Its fight runs on the shared ability engine hooks (MobCombatHostMixin and friends), like any vanilla host; the
 * {@link CombatHost} members here only differ in that the combat exists from construction and its cues drive the
 * action layer and texture variant.
 */
public class LdMob extends Monster implements GeoEntity, CombatHost {
    private static final EntityDataAccessor<String> DATA_ACTION =
            SynchedEntityData.defineId(LdMob.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> DATA_ACTION_SEQ =
            SynchedEntityData.defineId(LdMob.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_ACTION_SPEED =
            SynchedEntityData.defineId(LdMob.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_WARD_TARGET =
            SynchedEntityData.defineId(LdMob.class, EntityDataSerializers.INT);
    /** Texture variant suffix ("phase2" -> {@code <mob>_phase2.png}); empty = base texture. */
    private static final EntityDataAccessor<String> DATA_TEXTURE =
            SynchedEntityData.defineId(LdMob.class, EntityDataSerializers.STRING);
    /** Interactive WoW-style raid encounter stage (0 = shackles, 1 = spine, 2 = exposed, 3 = chest cores, 4 = heart finale). */
    private static final EntityDataAccessor<Integer> DATA_ENCOUNTER_STAGE =
            SynchedEntityData.defineId(LdMob.class, EntityDataSerializers.INT);
    /** Packed CSV health percentages (0 = broken/hidden, 1..100 = intact) for the 11 Blockbench armor bones. */
    private static final EntityDataAccessor<String> DATA_ARMOR_STATE =
            SynchedEntityData.defineId(LdMob.class, EntityDataSerializers.STRING);
    /** Synced flag: true while active Volcanic Shrines/Obelisks make the dragon & armor nodes 100% immune. */
    private static final EntityDataAccessor<Boolean> DATA_SHRINES_ACTIVE =
            SynchedEntityData.defineId(LdMob.class, EntityDataSerializers.BOOLEAN);
    /** Synced upright back state: 0 = closed/molten, 1 = upright dorsal weakpoints open, 2 = 8s safe tail descent. */
    private static final EntityDataAccessor<Integer> DATA_BACK_STATE =
            SynchedEntityData.defineId(LdMob.class, EntityDataSerializers.INT);
    /** Synced flag: true when current phase condition is fulfilled (100% full damage unlocked vs 1/30 armored). */
    private static final EntityDataAccessor<Boolean> DATA_STAGE_VULNERABLE =
            SynchedEntityData.defineId(LdMob.class, EntityDataSerializers.BOOLEAN);
    /** Authoritative server body yaw synced directly to clients so 3D armor bones &amp; hitboxes NEVER desync! */
    private static final EntityDataAccessor<Float> DATA_BODY_YAW =
            SynchedEntityData.defineId(LdMob.class, EntityDataSerializers.FLOAT);

    private static final String IDLE = "idle";
    private static final String WALK = "walk";
    /** Fallback base loop for small, fast mobs whose movement clip is a run. */
    private static final String RUN = "run";
    private static final String TURN_LEFT = "turn_left";
    private static final String TURN_RIGHT = "turn_right";
    private static final String DOWNED_SPINE = "downed_spine";
    private static final String SKY_RIDE_FLY = "sky_ride_fly";
    private static final String HURT = "hurt";
    private static final String DEATH = "death";

    /** Shared, immutable animation recipes; GeckoLib compares them by content, so caching just saves garbage. */
    private static final Map<String, RawAnimation> LOOPS = new ConcurrentHashMap<>();
    /** Plays a clip with the loop mode authored in its animation file (loop, hold on last frame, or once). */
    private static final Map<String, RawAnimation> AS_AUTHORED = new ConcurrentHashMap<>();

    private final MobDeclaration declaration;
    private final AnimatableInstanceCache geoCache = GeckoLibUtil.createInstanceCache(this);
    private final MobCombat combat = new MobCombat(this);
    /** Server-only active parabolic throw flight (when summoned with {@code launch}). */
    private LaunchArc launchArc;
    /** Save key: it was saved during a launch arc (its NoGravity came from the arc, not its body). */
    private static final String IN_LAUNCH_ARC = "mobs_ld_in_launch_arc";
    /** Server-only brief touchdown grace ticks after aerial ability flight so winged ground bosses never take fall damage. */
    private int flightGraceTicks;
    /** Server-only articulated sub-hitboxes spawned for colossal bosses with {@code declaration.parts()}. */
    private final List<BossPartEntity> hitboxParts = new ArrayList<>();
    /** Server-only per-tick AoE dedupe so one swing/spell hitting two sub-hitboxes only lands once. */
    private long lastMultipartHitTick = Long.MIN_VALUE;
    private final Set<String> multipartHitKeysThisTick = new HashSet<>();
    /** Server-only WoW Deathwing-style interactive encounter controller (null for regular mobs). */
    private final WorldBreakerEncounter worldBreakerEncounter;

    /** Client: last action sequence the action controller started, so a repeated clip restarts. */
    private int clientActionSeq = -1;
    /** Client: whether the base layer is on its walk loop (walk playback is speed-matched). */
    private boolean walking;
    /** Client: previous frame body yaw & smoothed in-place pivot turn direction (-1 left, 0 still, +1 right). */
    private float clientPrevBodyYaw = Float.NaN;
    private int clientTurnDir;
    private int clientTurnHoldTicks;
    /** Client: per-slot armor health tracking &amp; break-off animation start tick for 17 Blockbench armor/vent/wound slots. */
    private final int[] clientPrevArmorPct = {100, 100, 100, 100, 100, 100, 100, 100, 100, 0, 0, 0, 0, 0, 0, 0, 0};
    private final int[] clientArmorBreakTick = {-1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1};
    /** Client: a hurt flinch is playing for the current hurt flash. */
    private boolean clientHurtPlaying;
    /** Client: world positions of marker bones ({@code hit_/fx_/proj_}) from the last rendered frame. */
    private final Map<String, Vec3> clientMarkerPositions = new HashMap<>();
    /** Client: keyframe effects waiting for the current frame's marker positions (see LdMobRenderer). */
    private final List<Runnable> clientEffects = new ArrayList<>();

    public LdMob(EntityType<? extends LdMob> type, Level level) {
        super(type, level);
        this.declaration = MobDeclarations.of(type);
        if (declaration.render().deathwingEncounter()) {
            this.worldBreakerEncounter = new WorldBreakerEncounter(this);
            this.entityData.set(DATA_ENCOUNTER_STAGE, WorldBreakerEncounter.STAGE_SHACKLES);
            this.entityData.set(DATA_ARMOR_STATE, WorldBreakerEncounter.DEFAULT_ARMOR_STATE);
        } else {
            this.worldBreakerEncounter = null;
        }
        if (declaration.body() == MobDeclaration.Body.FLYING) {
            this.moveControl = new FlyingMoveControl(this, 20, true);
            this.setNoGravity(true);
        } else if (!declaration.parts().isEmpty()) {
            this.moveControl = new ColossalMoveControl(this);
        }
    }

    @Override
    protected BodyRotationControl createBodyControl() {
        if (!MobDeclarations.of(getType()).parts().isEmpty()) {
            return new ColossalBodyControl(this);
        }
        return super.createBodyControl();
    }

    /** Caps ground-walking yaw rate for colossal multipart dragons so walking turns NEVER snap sharply without animation. */
    private static final class ColossalMoveControl extends MoveControl {
        private final LdMob colossal;

        private ColossalMoveControl(LdMob mob) {
            super(mob);
            this.colossal = mob;
        }

        @Override
        protected float rotlerp(float current, float target, float maxTurn) {
            if (colossal.locksBodyRotation()) {
                return current;
            }
            return super.rotlerp(current, target, Math.min(maxTurn, 1.1F));
        }
    }

    /** Prevents vanilla BodyRotationControl from abruptly snapping a colossal dragon's torso without pivot animation. */
    private static final class ColossalBodyControl extends BodyRotationControl {
        private final LdMob colossal;

        private ColossalBodyControl(LdMob mob) {
            super(mob);
            this.colossal = mob;
        }

        @Override
        public void clientTick() {
            if (colossal.level().isClientSide()) {
                // Client yaw is synced authoritatively from DATA_BODY_YAW in tickClientTurnState() so visual bones,
                // server weakpoint hitboxes, and continuous surface collision NEVER desync!
                return;
            }
            if (colossal.isSpineDowned() || colossal.isDeadOrDying()) {
                return;
            }
            if (colossal.worldBreakerEncounter() != null && colossal.worldBreakerEncounter().isTurning()) {
                return;
            }
            if (colossal.locksBodyRotation()) {
                colossal.setYRot(colossal.yBodyRot);
                return;
            }
            float rate = colossal.combat().flightControlActive() ? 2.4F : 1.1F;
            colossal.yBodyRot = Mth.approachDegrees(colossal.yBodyRot, colossal.getYRot(), rate);
        }
    }

    public WorldBreakerEncounter worldBreakerEncounter() {
        return worldBreakerEncounter;
    }

    public int encounterStage() {
        return entityData.get(DATA_ENCOUNTER_STAGE);
    }

    public void setEncounterStage(int stage) {
        entityData.set(DATA_ENCOUNTER_STAGE, stage);
    }

    public void setArmorBoneState(String state) {
        entityData.set(DATA_ARMOR_STATE, state);
    }

    public boolean hasActiveShrinesSynced() {
        return entityData.get(DATA_SHRINES_ACTIVE);
    }

    public void setShrinesActiveSynced(boolean active) {
        if (entityData.get(DATA_SHRINES_ACTIVE) != active) {
            entityData.set(DATA_SHRINES_ACTIVE, active);
        }
    }

    public int uprightBackState() {
        return entityData.get(DATA_BACK_STATE);
    }

    public void setUprightBackState(int state) {
        if (entityData.get(DATA_BACK_STATE) != state) {
            entityData.set(DATA_BACK_STATE, state);
        }
    }

    public boolean isUprightBackWalkable() {
        return declaration.render().deathwingEncounter() && uprightBackState() > 0;
    }

    public boolean isStageVulnerableSynced() {
        return entityData.get(DATA_STAGE_VULNERABLE);
    }

    public void setStageVulnerableSynced(boolean vulnerable) {
        if (entityData.get(DATA_STAGE_VULNERABLE) != vulnerable) {
            entityData.set(DATA_STAGE_VULNERABLE, vulnerable);
        }
    }

    public float syncedBodyYaw() {
        return entityData.get(DATA_BODY_YAW);
    }

    public void setSyncedBodyYaw(float yaw) {
        float prev = entityData.get(DATA_BODY_YAW);
        if (Float.isNaN(prev) || Math.abs(Mth.wrapDegrees(yaw - prev)) > 0.05F) {
            entityData.set(DATA_BODY_YAW, yaw);
        }
    }

    /** Client/server helper: live HP percentage (0 = broken/hidden, 1..100 = intact) of Blockbench armor bone slot {@code 0..8}. */
    public int armorNodeHealthPct(int slot) {
        String raw = entityData.get(DATA_ARMOR_STATE);
        if (raw.isEmpty() || slot < 0) {
            return 100;
        }
        int idx = 0;
        int start = 0;
        int len = raw.length();
        for (int i = 0; i <= len; i++) {
            if (i == len || raw.charAt(i) == ',') {
                if (idx == slot) {
                    try {
                        return Mth.clamp(Integer.parseInt(raw.substring(start, i)), 0, 100);
                    } catch (NumberFormatException ignored) {
                        return 100;
                    }
                }
                idx++;
                start = i + 1;
            }
        }
        return 100;
    }

    /**
     * Client-side normalized break-off animation progress ({@code 0.0 -> 1.0}) when Blockbench armor bone {@code slot}
     * shatters; returns {@code -1.0F} if already finished (bone should stay hidden).
     */
    public float armorBreakAnimProgress(int slot, float partialTick) {
        if (slot < 0 || slot >= clientArmorBreakTick.length) {
            return -1.0F;
        }
        int start = clientArmorBreakTick[slot];
        if (start < 0) {
            return -1.0F;
        }
        float duration = (slot >= 4 && slot < 7) ? 18.0F : 16.0F;
        float progress = ((this.tickCount + partialTick) - start) / duration;
        return progress >= 1.0F ? 1.0F : Math.max(0.0F, progress);
    }

    /** True while collapsed flat (Phase 1 Timed Spine Siege OR Phase 2/3 Shrine Stagger Burn) for players to climb his back. */
    public boolean isSpineDowned() {
        if (!declaration.render().deathwingEncounter()) {
            return false;
        }
        int s = encounterStage();
        return s == WorldBreakerEncounter.STAGE_SPINE || s == WorldBreakerEncounter.STAGE_STAGGER_DOWNED;
    }

    /** True while soaring 18 blocks overhead carrying raid players on his spine &amp; wings during the Sky-Ride Wing-Pin event! */
    public boolean isSkyRideActive() {
        return declaration.render().deathwingEncounter()
                && encounterStage() == WorldBreakerEncounter.STAGE_SKY_RIDE;
    }

    /** True when AI &amp; abilities must keep body yaw strictly frozen at 0 deg/tick (planted fortress, Spine, or Sky-Ride). */
    public boolean locksBodyRotation() {
        if (isSpineDowned() || isSkyRideActive()) {
            return true;
        }
        return worldBreakerEncounter != null && !worldBreakerEncounter.allowsBodyTurn();
    }

    /** Server-only scripted HP drop when raid players shatter an Elementium shackle, spine plate, conduit, or shrine. */
    public void applyScriptedEncounterHealth(float targetHealth) {
        this.setHealth(Mth.clamp(targetHealth, 1.0F, getMaxHealth()));
    }

    @Override
    public boolean isPickable() {
        if (declaration.render().deathwingEncounter()) {
            // Colossal raid boss is ALWAYS struck through his active weakpoint nodes or exposed multipart weakpoints!
            return false;
        }
        return super.isPickable();
    }

    @Override
    protected void doPush(Entity entity) {
        if (!declaration.pushable()) {
            return;
        }
        super.doPush(entity);
    }

    @Override
    public void push(Entity entity) {
        if (!declaration.pushable()) {
            return;
        }
        super.push(entity);
    }

    public MobDeclaration declaration() {
        return declaration;
    }

    @Override
    public boolean isPushable() {
        return declaration.pushable() && super.isPushable();
    }

    public MobCombat combat() {
        return combat;
    }

    @Override
    public MobCombat mobs_ld$combat() {
        return combat;
    }

    @Override
    public MobCombat mobs_ld$combatOrCreate() {
        return combat;
    }

    @Override
    public void mobs_ld$playAction(String clip, double speed) {
        playAction(clip, speed);
    }

    @Override
    public void mobs_ld$stopAction() {
        stopAction();
    }

    @Override
    public void mobs_ld$setVariant(String variant) {
        setTextureVariant(variant);
    }

    @Override
    protected PathNavigation createNavigation(Level level) {
        // Called from the Mob constructor, before our fields are set — read the declaration from the type.
        if (MobDeclarations.of(getType()).body() == MobDeclaration.Body.FLYING) {
            FlyingPathNavigation navigation = new FlyingPathNavigation(this, level);
            navigation.setCanOpenDoors(false);
            navigation.setCanFloat(true);
            return navigation;
        }
        return super.createNavigation(level);
    }

    @Override
    protected void registerGoals() {
        // Runs from the Mob constructor: goals must only reach combat() lazily, once the fields exist.
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new CombatGoal(this));
        // Colossal multipart raid bosses stand planted like WoW world bosses rather than strolling or fidget-spinning.
        if (MobDeclarations.of(getType()).parts().isEmpty()) {
            goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.8));
            goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 12.0F));
            goalSelector.addGoal(7, new RandomLookAroundGoal(this));
        }
        // Initial aggro; once anyone builds threat, the ThreatTargetGoal added by MobThreatMixin takes over. Players
        // the engine gave up on (unreachable, or anyone while walking home) are skipped by TargetingConditionsMixin.
        targetSelector.addGoal(1, new HurtByTargetGoal(this));
        targetSelector.addGoal(2, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    /** Leaves without dying: a puff of smoke, no drops, no {@code on_death}. */
    public void despawnWithPoof() {
        MobCombat.despawnWithPoof(this);
    }

    /**
     * Launches this newly summoned mob along a smooth parabolic arc from {@code start} to {@code end} over
     * {@code durationSeconds}, peaking {@code height} blocks above the straight line before snapping onto the landing
     * block with zero fall damage.
     */
    public void startLaunchArc(Vec3 start, Vec3 end, double height, double durationSeconds) {
        int ticks = Math.max(4, (int) Math.round(durationSeconds * 20.0));
        this.launchArc = new LaunchArc(start, end, height, ticks);
        this.setNoGravity(true);
        this.fallDistance = 0.0F;
        this.setPos(start.x, start.y, start.z);
        this.setDeltaMovement(Vec3.ZERO);
    }

    /** Evaluates a point along a parabolic launch arc at normalized progress {@code progress} in {@code [0, 1]}. */
    public static Vec3 arcPoint(Vec3 start, Vec3 end, double height, double progress) {
        double t = Mth.clamp(progress, 0.0, 1.0);
        double x = Mth.lerp(t, start.x, end.x);
        double z = Mth.lerp(t, start.z, end.z);
        double baseY = Mth.lerp(t, start.y, end.y);
        double lift = 4.0 * height * t * (1.0 - t);
        return new Vec3(x, baseY + lift, z);
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide()) {
            if (launchArc != null) {
                tickLaunchArc();
            } else if (declaration.body() == MobDeclaration.Body.GROUND) {
                if (combat.flightControlActive() || isSkyRideActive()) {
                    this.setNoGravity(true);
                    this.fallDistance = 0.0F;
                    this.flightGraceTicks = 25;
                } else {
                    if (this.isNoGravity()) {
                        this.setNoGravity(false);
                    }
                    if (flightGraceTicks > 0) {
                        this.fallDistance = 0.0F;
                        flightGraceTicks--;
                        if (this.onGround()) {
                            flightGraceTicks = 0;
                        }
                    }
                }
            }
            if (worldBreakerEncounter != null && level() instanceof ServerLevel server) {
                worldBreakerEncounter.tick(server);
            }
            if (!declaration.parts().isEmpty()) {
                setSyncedBodyYaw(this.yBodyRot);
                if (isDeadOrDying() || isRemoved()) {
                    clearHitboxParts();
                } else {
                    tickHitboxParts();
                }
            }
        } else {
            tickClientTurnState();
        }
        if (declaration.render().deathwingEncounter() && isSpineDowned() && !isDeadOrDying()) {
            ColossusClimbableBody.WORLD_BREAKER_SPINE.tickLadderClimb(this);
        }
    }

    private void tickClientTurnState() {
        if (declaration.render().deathwingEncounter()) {
            for (int i = 0; i < clientPrevArmorPct.length; i++) {
                int now = armorNodeHealthPct(i);
                int prev = clientPrevArmorPct[i];
                if (prev > 0 && now == 0) {
                    clientArmorBreakTick[i] = this.tickCount;
                } else if (now > 0) {
                    clientArmorBreakTick[i] = -1;
                }
                clientPrevArmorPct[i] = now;
            }
        }
        if (!declaration.parts().isEmpty() && !isDeadOrDying()) {
            // Lock client 3D model yaw tightly to authoritative server DATA_BODY_YAW so weakpoints, clamps & back
            // collision NEVER drift out of sync with the rendered dragon!
            float serverYaw = syncedBodyYaw();
            if (!Float.isNaN(serverYaw)) {
                float diff = Mth.wrapDegrees(serverYaw - yBodyRot);
                if (Float.isNaN(clientPrevBodyYaw) || Math.abs(diff) > 45.0F) {
                    yBodyRot = serverYaw;
                    yBodyRotO = serverYaw;
                } else if (Math.abs(diff) > 0.02F) {
                    yBodyRot = Mth.wrapDegrees(yBodyRot + diff * 0.60F);
                }
                setYRot(yBodyRot);
            }
        }
        if (Float.isNaN(clientPrevBodyYaw)) {
            clientPrevBodyYaw = yBodyRot;
            clientTurnDir = 0;
            clientTurnHoldTicks = 0;
            return;
        }
        float yawDelta = Mth.wrapDegrees(yBodyRot - clientPrevBodyYaw);
        clientPrevBodyYaw = yBodyRot;
        if (isSpineDowned() || isSkyRideActive() || isDeadOrDying() || walking || !currentAction().isEmpty()) {
            clientTurnDir = 0;
            clientTurnHoldTicks = 0;
            return;
        }
        if (Math.abs(yawDelta) > 0.35F) {
            clientTurnDir = yawDelta > 0.0F ? 1 : -1;
            clientTurnHoldTicks = 8;
        } else if (clientTurnHoldTicks > 0) {
            clientTurnHoldTicks--;
            if (clientTurnHoldTicks == 0) {
                clientTurnDir = 0;
            }
        }
    }

    /** Forwards a hit landed on one of this mob's articulated {@link BossPartEntity} sub-hitboxes cleanly into {@link #hurt}. */
    boolean hurtFromPart(BossPartEntity part, DamageSource source, float amount) {
        if (level().isClientSide() || isDeadOrDying() || isRemoved()) {
            return false;
        }
        if (!recordMultipartHit(source)) {
            return false;
        }
        float stageMult = worldBreakerEncounter != null
                ? worldBreakerEncounter.partDamageMultiplier(part.partName(), source) : 1.0F;
        if (stageMult <= 0.0F) {
            return false;
        }
        float effective = amount * part.damageMultiplier();
        if (worldBreakerEncounter != null && !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            effective = Math.min(effective, WorldBreakerEncounter.maxPlayerHit(getMaxHealth()));
        }
        return super.hurt(source, effective * stageMult);
    }

    @Override
    protected void actuallyHurt(DamageSource source, float amount) {
        if (worldBreakerEncounter == null || source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            super.actuallyHurt(source, amount);
            return;
        }
        float before = getHealth();
        super.actuallyHurt(source, Math.min(amount, WorldBreakerEncounter.maxPlayerHit(getMaxHealth())));
        // Phase floor: damage never takes him past the current phase's mechanic (never heals him either).
        float limit = Math.min(before, getMaxHealth() * worldBreakerEncounter.playerDamageFloor());
        if (limit > 0.0F && getHealth() < limit) {
            setHealth(limit);
        }
        float dealt = before - getHealth();
        if (dealt > 0.0F && source.getEntity() instanceof Player && level() instanceof ServerLevel server) {
            worldBreakerEncounter.onPlayerBossDamage(server, dealt);
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!level().isClientSide()) {
            if (!declaration.parts().isEmpty() && !recordMultipartHit(source)) {
                return false;
            }
            if (worldBreakerEncounter != null) {
                float mult = worldBreakerEncounter.bodyDamageMultiplier(source);
                if (mult <= 0.0F) {
                    return false;
                }
                if (!source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) {
                    amount = Math.min(amount, WorldBreakerEncounter.maxPlayerHit(getMaxHealth()));
                }
                amount *= mult;
            }
        }
        return super.hurt(source, amount);
    }

    private boolean recordMultipartHit(DamageSource source) {
        long now = level().getGameTime();
        if (now != lastMultipartHitTick) {
            lastMultipartHitTick = now;
            multipartHitKeysThisTick.clear();
        }
        Entity direct = source.getDirectEntity();
        Entity attacker = source.getEntity();
        String key = (attacker != null ? attacker.getUUID().toString() : "env")
                + ":" + (direct != null ? direct.getId() : 0)
                + ":" + source.getMsgId();
        return multipartHitKeysThisTick.add(key);
    }

    private void tickHitboxParts() {
        if (!(level() instanceof ServerLevel server)) {
            return;
        }
        List<MobDeclaration.HitboxPart> specs = declaration.parts();
        if (hitboxParts.size() != specs.size()) {
            clearHitboxParts();
            for (MobDeclaration.HitboxPart spec : specs) {
                BossPartEntity part = ModEntities.BOSS_PART.create(server);
                if (part != null) {
                    boolean solid = worldBreakerEncounter != null && worldBreakerEncounter.isSolidStandingPart(spec.name());
                    part.configure(this, spec, solid, true);
                    part.setSuppressed(worldBreakerEncounter != null && worldBreakerEncounter.hidesCombatPart(spec.name()));
                    server.addFreshEntity(part);
                    hitboxParts.add(part);
                }
            }
            return;
        }
        for (int i = 0; i < specs.size(); i++) {
            BossPartEntity part = hitboxParts.get(i);
            MobDeclaration.HitboxPart spec = specs.get(i);
            boolean solid = worldBreakerEncounter != null && worldBreakerEncounter.isSolidStandingPart(spec.name());
            boolean suppressed = worldBreakerEncounter != null && worldBreakerEncounter.hidesCombatPart(spec.name());
            if (part.isRemoved() || part.level() != server) {
                BossPartEntity fresh = ModEntities.BOSS_PART.create(server);
                if (fresh != null) {
                    fresh.configure(this, spec, solid, true);
                    fresh.setSuppressed(suppressed);
                    server.addFreshEntity(fresh);
                    hitboxParts.set(i, fresh);
                }
            } else {
                part.setSolidCollider(solid);
                part.setSuppressed(suppressed);
                part.syncToParent();
            }
        }
    }

    private void clearHitboxParts() {
        for (BossPartEntity part : hitboxParts) {
            if (!part.isRemoved()) {
                part.discard();
            }
        }
        hitboxParts.clear();
    }

    @Override
    public void die(DamageSource damageSource) {
        if (worldBreakerEncounter != null) {
            worldBreakerEncounter.cleanup();
        }
        clearHitboxParts();
        super.die(damageSource);
    }

    @Override
    public void remove(RemovalReason reason) {
        if (worldBreakerEncounter != null) {
            worldBreakerEncounter.cleanup();
        }
        clearHitboxParts();
        super.remove(reason);
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        AABB base = super.getBoundingBoxForCulling();
        if (!declaration.parts().isEmpty() || declaration.render().scale() > 1.5F) {
            double hPad = Math.max(12.0, 14.0 * declaration.render().scale());
            double vPad = Math.max(8.0, 7.0 * declaration.render().scale());
            return base.inflate(hPad, vPad, hPad);
        }
        return base;
    }

    private void tickLaunchArc() {
        if (isDeadOrDying() || isRemoved()) {
            finishLaunchArc(false);
            return;
        }
        launchArc.elapsed++;
        double progress = (double) launchArc.elapsed / launchArc.totalTicks;
        Vec3 next = arcPoint(launchArc.start, launchArc.end, launchArc.height, progress);
        Vec3 delta = next.subtract(position());
        this.fallDistance = 0.0F;
        this.setNoGravity(true);
        this.setDeltaMovement(delta);
        this.setPos(next.x, next.y, next.z);
        this.hasImpulse = true;
        this.hurtMarked = true;
        float spunYaw = Mth.wrapDegrees(getYRot() + 24.0F);
        this.setYRot(spunYaw);
        this.yBodyRot = spunYaw;
        this.yHeadRot = spunYaw;
        if (level() instanceof ServerLevel server && (launchArc.elapsed & 1) == 0) {
            server.sendParticles(ParticleTypes.SNOWFLAKE, next.x, next.y + 0.45, next.z, 2, 0.16, 0.16, 0.16, 0.01);
        }
        if (launchArc.elapsed >= launchArc.totalTicks) {
            finishLaunchArc(true);
        }
    }

    private void finishLaunchArc(boolean landed) {
        Vec3 end = launchArc.end;
        this.launchArc = null;
        this.fallDistance = 0.0F;
        this.setNoGravity(declaration.body() == MobDeclaration.Body.FLYING);
        this.setDeltaMovement(Vec3.ZERO);
        if (landed) {
            this.setPos(end.x, end.y, end.z);
            this.hurtMarked = true;
            if (level() instanceof ServerLevel server) {
                server.sendParticles(ParticleTypes.SNOWFLAKE, end.x, end.y + 0.2, end.z, 10, 0.35, 0.1, 0.35, 0.05);
                server.sendParticles(ParticleTypes.CLOUD, end.x, end.y + 0.12, end.z, 5, 0.28, 0.06, 0.28, 0.03);
            }
        }
    }

    private static final class LaunchArc {
        final Vec3 start;
        final Vec3 end;
        final double height;
        final int totalTicks;
        int elapsed;

        LaunchArc(Vec3 start, Vec3 end, double height, int totalTicks) {
            this.start = start;
            this.end = end;
            this.height = height;
            this.totalTicks = totalTicks;
        }
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_ACTION, "");
        builder.define(DATA_ACTION_SEQ, 0);
        builder.define(DATA_ACTION_SPEED, 1.0F);
        builder.define(DATA_WARD_TARGET, -1);
        builder.define(DATA_TEXTURE, "");
        builder.define(DATA_ENCOUNTER_STAGE, WorldBreakerEncounter.STAGE_EXPOSED);
        builder.define(DATA_ARMOR_STATE, WorldBreakerEncounter.DEFAULT_ARMOR_STATE);
        builder.define(DATA_SHRINES_ACTIVE, false);
        builder.define(DATA_BACK_STATE, 0);
        builder.define(DATA_STAGE_VULNERABLE, false);
        builder.define(DATA_BODY_YAW, Float.NaN);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag compound) {
        super.addAdditionalSaveData(compound);
        if (launchArc != null) {
            compound.putBoolean(IN_LAUNCH_ARC, true); // the arc itself is not saved: see readAdditionalSaveData
        }
        if (worldBreakerEncounter != null) {
            worldBreakerEncounter.save(compound);
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        if (compound.getBoolean(IN_LAUNCH_ARC) && declaration.body() != MobDeclaration.Body.FLYING) {
            // Saved mid-arc: the arc that would have given its gravity back is gone, so it would float forever (L9).
            this.setNoGravity(false);
        }
        if (worldBreakerEncounter != null) {
            worldBreakerEncounter.load(compound);
        }
    }

    // --- Actions (server) ---

    /** Starts {@code clip} on the action layer for every watching client, restarting it if already playing. */
    public void playAction(String clip) {
        playAction(clip, 1.0);
    }

    /** As {@link #playAction(String)}, played {@code speed} times faster (phase attack speed). */
    public void playAction(String clip, double speed) {
        entityData.set(DATA_ACTION_SPEED, (float) speed);
        entityData.set(DATA_ACTION, clip);
        entityData.set(DATA_ACTION_SEQ, entityData.get(DATA_ACTION_SEQ) + 1);
    }

    /** Clears the action layer so idle/walk show through again. */
    public void stopAction() {
        entityData.set(DATA_ACTION, "");
    }

    public String currentAction() {
        return entityData.get(DATA_ACTION);
    }

    /** The protected entity's ID, synced only when the ward connects or breaks. */
    public int wardTargetId() {
        return entityData.get(DATA_WARD_TARGET);
    }

    public void setWardTargetId(int id) {
        entityData.set(DATA_WARD_TARGET, id);
    }

    public void setTextureVariant(String variant) {
        entityData.set(DATA_TEXTURE, variant);
    }

    public String textureVariant() {
        return entityData.get(DATA_TEXTURE);
    }

    // --- Death ---

    /**
     * Normalized ash-disintegration progress ({@code 0.0} before dissolve starts, {@code 1.0} when fully turned to
     * dust) for mobs with {@code render.death_dissolve: true}.
     */
    public float deathDissolveProgress(float partialTick) {
        if (!declaration.render().deathDissolve() || !isDeadOrDying()) {
            return 0.0F;
        }
        float total = Math.max(20.0F, declaration.deathTicks());
        float start = total * (total >= 160.0F ? 0.52F : 0.40F);
        float elapsed = deathTime + partialTick;
        if (elapsed <= start) {
            return 0.0F;
        }
        return Mth.clamp((elapsed - start) / Math.max(1.0F, total - start), 0.0F, 1.0F);
    }

    @Override
    protected void tickDeath() {
        // The on_death timeline (e.g. a bursting add) is ticked just before this by LivingEntityCombatMixin.
        // Vanilla removes the body after 20 ticks; data-driven mobs hold it for their death clip.
        ++deathTime;
        if (declaration.render().deathDissolve() && level().isClientSide()) {
            spawnDeathDissolveDust();
        }
        if (declaration.render().deathwingEncounter() && level() instanceof ServerLevel server) {
            tickCustomDragonDeath(server);
        }
        if (deathTime >= declaration.deathTicks() && !level().isClientSide() && !isRemoved()) {
            if (declaration.render().deathDissolve() && level() instanceof ServerLevel server) {
                // Final drifting veil of ash & golden embers instead of vanilla's sudden white death poof.
                double spread = Math.max(3.5, getBbWidth() * 1.4);
                server.sendParticles(ParticleTypes.WHITE_ASH, getX(), getY() + 1.8, getZ(), 90, spread, 1.6, spread, 0.04);
                server.sendParticles(ParticleTypes.ASH, getX(), getY() + 1.4, getZ(), 90, spread, 1.4, spread, 0.03);
                server.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, getX(), getY() + 1.0, getZ(), 28, spread * 0.85, 0.8, spread * 0.85, 0.03);
                if (declaration.render().deathwingEncounter()) {
                    server.sendParticles(ParticleTypes.END_ROD, getX(), getY() + 4.5, getZ(), 65, 9.5, 4.0, 9.5, 0.14);
                }
            } else {
                level().broadcastEntityEvent(this, (byte) 60); // vanilla death poof particles
            }
            remove(RemovalReason.KILLED);
        }
    }

    /** Custom 10-second multi-beat cataclysmic boss death sequence (World-Heart rupture -> collapse -> ash ascension). */
    private void tickCustomDragonDeath(ServerLevel server) {
        if (deathTime == 1) {
            playSound(net.minecraft.sounds.SoundEvents.ENDER_DRAGON_DEATH, 5.0F, 0.56F);
            playSound(net.minecraft.sounds.SoundEvents.WITHER_DEATH, 4.2F, 0.50F);
        } else if (deathTime == 32) {
            playSound(net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE.value(), 4.5F, 0.45F);
            server.sendParticles(ParticleTypes.LAVA, getX(), getY() + 7.5, getZ(), 56, 6.5, 3.2, 6.5, 0.20);
            server.sendParticles(ParticleTypes.END_ROD, getX(), getY() + 7.5, getZ(), 36, 5.0, 3.0, 5.0, 0.14);
        } else if (deathTime == 66) {
            // Colossal body slams into the arena earth!
            playSound(net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE.value(), 5.0F, 0.36F);
            playSound(net.minecraft.sounds.SoundEvents.LIGHTNING_BOLT_THUNDER, 4.4F, 0.55F);
            if (worldBreakerEncounter != null) {
                worldBreakerEncounter.emitGroundDustBurst(server, 22.0, 72);
            }
        } else if (deathTime == 108) {
            // Ruptured Molten World-Heart discharges blinding golden-crimson light rays!
            playSound(net.minecraft.sounds.SoundEvents.BEACON_DEACTIVATE, 4.4F, 0.60F);
            playSound(net.minecraft.sounds.SoundEvents.ENDER_DRAGON_GROWL, 4.2F, 0.42F);
            server.sendParticles(ParticleTypes.END_ROD, getX(), getY() + 4.8, getZ(), 70, 8.5, 3.8, 8.5, 0.16);
            server.sendParticles(ParticleTypes.FLAME, getX(), getY() + 4.2, getZ(), 54, 8.0, 2.8, 8.0, 0.12);
        } else if (deathTime > 110 && (deathTime % 10) == 0) {
            server.sendParticles(ParticleTypes.END_ROD, getX(), getY() + 3.2, getZ(), 10, 7.5, 2.2, 7.5, 0.08);
        }
    }

    private void spawnDeathDissolveDust() {
        float progress = deathDissolveProgress(0.0F);
        if (progress <= 0.0F) {
            return;
        }
        // Restrained, atmospheric evaporation into drifting ash & soft vapor (never excessive particle spam!).
        double windX = 0.035;
        double windZ = 0.015;
        List<MobDeclaration.HitboxPart> parts = declaration.parts();
        int density = 5 + (int) (progress * 10.0F);
        for (int i = 0; i < density; i++) {
            Vec3 anchor;
            double sx;
            double sy;
            if (!parts.isEmpty() && random.nextFloat() < 0.78F) {
                MobDeclaration.HitboxPart part = parts.get(random.nextInt(parts.size()));
                anchor = part.worldPos(position(), yBodyRot);
                sx = part.width() * 0.55;
                sy = Math.max(0.8, part.height() * 0.35);
            } else {
                anchor = position();
                sx = getBbWidth() * 0.75;
                sy = Math.max(1.0, getBbHeight() * 0.35);
            }
            double px = anchor.x + (random.nextDouble() * 2.0 - 1.0) * sx;
            double py = anchor.y + random.nextDouble() * sy;
            double pz = anchor.z + (random.nextDouble() * 2.0 - 1.0) * sx;
            double vy = 0.04 + random.nextDouble() * (0.075 + progress * 0.045);
            double vx = windX + (random.nextDouble() - 0.5) * 0.02;
            double vz = windZ + (random.nextDouble() - 0.5) * 0.02;
            int roll = random.nextInt(10);
            if (roll < 4) {
                level().addParticle(ParticleTypes.ASH, px, py, pz, vx, vy, vz);
            } else if (roll < 8) {
                level().addParticle(ParticleTypes.WHITE_ASH, px, py, pz, vx * 1.1, vy * 1.15, vz * 1.1);
            } else {
                level().addParticle(ParticleTypes.SMOKE, px, py, pz, vx * 0.7, vy * 0.85, vz * 0.7);
            }
        }
    }

    // --- GeckoLib ---

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        boolean colossal = !MobDeclarations.of(getType()).parts().isEmpty();
        controllers.add(withEffects(new BaseAnimationController(this, colossal ? 8 : 5)
                .setAnimationSpeedHandler(mob -> mob.walking ? MobClientHooks.get().walkSpeed(mob) : 1.0)));
        controllers.add(new AnimationController<>(this, "hurt", 1, this::hurtState));
        // Colossal raid dragons get a silky 5-tick (0.25s) transition blend across all heavy clips & pivot turns.
        controllers.add(withEffects(new AnimationController<>(this, "action", colossal ? 5 : 0, this::actionState)
                .setAnimationSpeedHandler(mob -> mob.isDeadOrDying() ? 1.0 : (double) mob.entityData.get(DATA_ACTION_SPEED))));
    }

    private static AnimationController<LdMob> withEffects(AnimationController<LdMob> controller) {
        return controller
                .setSoundKeyframeHandler(event -> MobClientHooks.get().onSound(event))
                .setParticleKeyframeHandler(event -> MobClientHooks.get().onParticle(event))
                .setCustomInstructionKeyframeHandler(event -> MobClientHooks.get().onInstruction(event));
    }

    private PlayState baseState(AnimationState<LdMob> state) {
        MobClientHooks hooks = MobClientHooks.get();
        if (isSkyRideActive()) {
            String sky = hooks.animation(this, SKY_RIDE_FLY);
            if (sky != null) {
                walking = false;
                return state.setAndContinue(LOOPS.computeIfAbsent(sky,
                        name -> RawAnimation.begin().then(name, BaseAnimationController.LOOP)));
            }
        }
        if (isSpineDowned()) {
            String downed = hooks.animation(this, DOWNED_SPINE);
            if (downed != null) {
                walking = false;
                return state.setAndContinue(LOOPS.computeIfAbsent(downed,
                        name -> RawAnimation.begin().then(name, BaseAnimationController.LOOP)));
            }
        }
        String walk = state.isMoving() ? movementClip(hooks) : null;
        String clip;
        if (walk != null) {
            clip = walk;
        } else if (clientTurnDir < 0 && hooks.animation(this, TURN_LEFT) != null) {
            clip = hooks.animation(this, TURN_LEFT);
        } else if (clientTurnDir > 0 && hooks.animation(this, TURN_RIGHT) != null) {
            clip = hooks.animation(this, TURN_RIGHT);
        } else {
            clip = hooks.animation(this, IDLE);
        }
        walking = walk != null;
        if (clip == null) {
            return PlayState.STOP;
        }
        return state.setAndContinue(LOOPS.computeIfAbsent(clip,
                name -> RawAnimation.begin().then(name, BaseAnimationController.LOOP)));
    }

    private static final class BaseAnimationController extends AnimationController<LdMob> {
        private static final Animation.LoopType LOOP = (mob, controller, animation) -> {
            if (controller instanceof BaseAnimationController base && !base.animatable.walking) {
                base.idleLength = animation.length();
            }
            return true;
        };

        private double idleLength;

        private BaseAnimationController(LdMob mob, int transitionTicks) {
            super(mob, "base", transitionTicks, mob::baseState);
        }

        @Override
        protected double adjustTick(double tick) {
            if (shouldResetTick && idleLength > 0) {
                // GeckoLib resets the clock to the current frame on a loop. Keep the fraction of a tick
                // already spent in the next cycle so the idle pose doesn't hitch at the seam.
                double elapsedInNextCycle = (tick - tickOffset) % idleLength;
                idleLength = 0;
                super.adjustTick(tick);
                tickOffset -= elapsedInNextCycle;
                return elapsedInNextCycle;
            }
            return super.adjustTick(tick);
        }
    }

    /** The walk loop, or the run loop for mobs that only have one. */
    public String movementClip(MobClientHooks hooks) {
        String walk = hooks.animation(this, WALK);
        return walk != null ? walk : hooks.animation(this, RUN);
    }

    /** One flinch per hurt flash; colossal multipart titans never jerk/flinch when hit. */
    private PlayState hurtState(AnimationState<LdMob> state) {
        if (!declaration.parts().isEmpty() || hurtTime <= 0 || isDeadOrDying()) {
            clientHurtPlaying = false;
            return PlayState.STOP;
        }
        String hurt = MobClientHooks.get().animation(this, HURT);
        if (hurt == null) {
            return PlayState.STOP;
        }
        if (!clientHurtPlaying) {
            clientHurtPlaying = true;
            state.getController().forceAnimationReset();
        }
        return state.setAndContinue(authored(hurt));
    }

    private PlayState actionState(AnimationState<LdMob> state) {
        MobClientHooks hooks = MobClientHooks.get();
        if (isDeadOrDying()) {
            String death = hooks.animation(this, DEATH);
            if (death == null) {
                return PlayState.STOP;
            }
            return state.setAndContinue(authored(death));
        }
        String action = currentAction();
        String clip = action.isEmpty() ? null : hooks.animation(this, action);
        if (clip == null) {
            clientActionSeq = entityData.get(DATA_ACTION_SEQ);
            return PlayState.STOP;
        }
        int seq = entityData.get(DATA_ACTION_SEQ);
        if (seq != clientActionSeq) {
            clientActionSeq = seq;
            state.getController().forceAnimationReset();
            return state.setAndContinue(authored(clip));
        }
        if (state.getController().hasAnimationFinished()) {
            // A PLAY_ONCE clip reached its last frame before the server's stopAction packet cleared DATA_ACTION:
            // yield cleanly to base idle/walk instead of bouncing STOPPED -> RUNNING every frame.
            return PlayState.STOP;
        }
        return state.setAndContinue(authored(clip));
    }

    private static RawAnimation authored(String clip) {
        return AS_AUTHORED.computeIfAbsent(clip, name -> RawAnimation.begin().then(name, Animation.LoopType.DEFAULT));
    }

    /** Client: last rendered world position of a marker bone, if it has been rendered yet. */
    public Vec3 markerPosition(String bone) {
        return clientMarkerPositions.get(bone);
    }

    public void setMarkerPosition(String bone, Vec3 position) {
        clientMarkerPositions.put(bone, position);
    }

    /** Client: run {@code effect} once this frame has been drawn and marker positions are current. */
    public void queueClientEffect(Runnable effect) {
        clientEffects.add(effect);
    }

    public void runClientEffects() {
        if (!clientEffects.isEmpty()) {
            List<Runnable> due = List.copyOf(clientEffects);
            clientEffects.clear();
            due.forEach(Runnable::run);
        }
    }
}
