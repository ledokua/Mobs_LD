package net.ledok.mobs_ld.mob;

import net.ledok.mobs_ld.entity.threat.ThreatHolder;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import org.joml.Vector3f;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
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

import java.util.ArrayList;
import java.util.List;

/**
 * Intelligent, destructible Elementium armor weakpoint bolted onto The Molten World-Breaker's native Blockbench bones
 * ({@code armor_clamp_*}, {@code armor_spine_*}, {@code armor_core_*}):
 * <ul>
 *   <li>Strictly {@code width <= 3.8} so vanilla {@code EntitySectionStorage} (2.0-block margin) NEVER drops hits.</li>
 *   <li>Zero floating name tags ({@code setCustomNameVisible(false)}) and Max HP dynamically scaled from the boss's
 *       current {@code MAX_HEALTH} attribute (so server HP tuning scales every phase automatically!).</li>
 *   <li>Each weakpoint runs its own localized defense AI targeting ONLY players fighting around that specific limb,
 *       spine plate, or chest conduit (telegraphed magma novas, seismic stomp rings, seeker craters, and fiery
 *       placeholder Zombie guardians!).</li>
 * </ul>
 */
public class DragonArmorNodeEntity extends Mob {
    public enum Kind {
        LEG_CLAMP(0),
        SPINE_PLATE(1),
        CHEST_CONDUIT(2),
        LEG_WOUND(3),
        WING_PIN(4),
        DORSAL_VENT(5);

        public final int id;

        Kind(int id) {
            this.id = id;
        }

        public static Kind byId(int id) {
            return switch (id) {
                case 1 -> SPINE_PLATE;
                case 2 -> CHEST_CONDUIT;
                case 3 -> LEG_WOUND;
                case 4 -> WING_PIN;
                case 5 -> DORSAL_VENT;
                default -> LEG_CLAMP;
            };
        }
    }

    private static final DustParticleOptions CRIMSON_BLOOD =
            new DustParticleOptions(new Vector3f(0.82F, 0.08F, 0.06F), 1.45F);
    private static final DustParticleOptions CYAN_SOAK =
            new DustParticleOptions(new Vector3f(0.20F, 0.92F, 1.00F), 1.65F);
    private static final DustParticleOptions GOLD_SAFE =
            new DustParticleOptions(new Vector3f(1.00F, 0.84F, 0.25F), 1.50F);
    private static final DustParticleOptions FLAME_WARN =
            new DustParticleOptions(new Vector3f(1.00F, 0.36F, 0.08F), 1.65F);

    private static final EntityDataAccessor<Integer> DATA_PARENT_ID =
            SynchedEntityData.defineId(DragonArmorNodeEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_NODE_KIND =
            SynchedEntityData.defineId(DragonArmorNodeEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_WIDTH =
            SynchedEntityData.defineId(DragonArmorNodeEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_HEIGHT =
            SynchedEntityData.defineId(DragonArmorNodeEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<String> DATA_BONE_NAME =
            SynchedEntityData.defineId(DragonArmorNodeEntity.class, EntityDataSerializers.STRING);

    @Nullable
    private LdMob parent;
    @Nullable
    private MobDeclaration.HitboxPart anchorSpec;
    private Kind kind = Kind.LEG_CLAMP;
    private int armorSlot = -1;
    private boolean notifiedBreak;

    // Independent localized AI state for this specific leg, spine plate, or chest conduit!
    private int abilityCooldown = 70;
    private int chargeTicks;
    private int chargeTotal = 36;
    private int chaserWavesLeft;
    private Vec3 eventAnchor = Vec3.ZERO;
    private final List<Vec3> pendingVents = new ArrayList<>();

    public DragonArmorNodeEntity(EntityType<? extends DragonArmorNodeEntity> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
        this.setNoAi(true);
        this.xpReward = 0;
        this.setCustomNameVisible(false);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 260.0)
                .add(Attributes.MOVEMENT_SPEED, 0.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
                .add(Attributes.ARMOR, 4.0);
    }

    /** Server-only setup right after spawning for {@code parent} with Max HP scaled from the boss. */
    public void configure(LdMob parent, MobDeclaration.HitboxPart anchorSpec, Kind kind, float maxHp,
                          int armorSlot, String boneName) {
        this.parent = parent;
        this.anchorSpec = anchorSpec;
        this.kind = kind;
        this.armorSlot = armorSlot;
        this.abilityCooldown = 55 + (armorSlot % 4) * 24;
        this.entityData.set(DATA_PARENT_ID, parent.getId());
        this.entityData.set(DATA_NODE_KIND, kind.id);
        this.entityData.set(DATA_WIDTH, Mth.clamp(anchorSpec.width(), 1.2F, 3.8F));
        this.entityData.set(DATA_HEIGHT, Math.max(1.2F, anchorSpec.height()));
        this.entityData.set(DATA_BONE_NAME, boneName);
        var maxHealthAttr = this.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealthAttr != null) {
            maxHealthAttr.setBaseValue(Math.max(20.0, maxHp));
        }
        this.setHealth(Math.max(20.0F, maxHp));
        this.refreshDimensions();
        this.setCustomNameVisible(false);
        this.setCustomName(null);
        syncToParent();
    }

    public void syncToParent() {
        if (parent == null || anchorSpec == null) {
            return;
        }
        Vec3 pos = anchorSpec.worldPos(parent.position(), parent.yBodyRot);
        this.xo = this.getX();
        this.yo = this.getY();
        this.zo = this.getZ();
        this.setPos(pos.x, pos.y, pos.z);
        this.setYRot(parent.yBodyRot);
        this.yBodyRot = parent.yBodyRot;
        this.yHeadRot = parent.yBodyRot;
        this.setDeltaMovement(Vec3.ZERO);
        this.hasImpulse = false;
    }

    public Kind nodeKind() {
        return Kind.byId(entityData.get(DATA_NODE_KIND));
    }

    public String boneName() {
        return entityData.get(DATA_BONE_NAME);
    }

    public int armorSlot() {
        return armorSlot;
    }

    public float healthFraction() {
        float max = Math.max(1.0F, getMaxHealth());
        return Mth.clamp(getHealth() / max, 0.0F, 1.0F);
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
        builder.define(DATA_NODE_KIND, Kind.LEG_CLAMP.id);
        builder.define(DATA_WIDTH, 3.6F);
        builder.define(DATA_HEIGHT, 3.6F);
        builder.define(DATA_BONE_NAME, "");
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (DATA_WIDTH.equals(key) || DATA_HEIGHT.equals(key)) {
            this.refreshDimensions();
        }
    }

    @Override
    public EntityDimensions getDefaultDimensions(Pose pose) {
        return EntityDimensions.scalable(
                Mth.clamp(entityData.get(DATA_WIDTH), 1.2F, 3.8F),
                Math.max(1.2F, entityData.get(DATA_HEIGHT))
        );
    }

    @Override
    public void tick() {
        super.tick();
        this.setDeltaMovement(Vec3.ZERO);
        if (!level().isClientSide()) {
            if (parent == null || parent.isRemoved() || parent.isDeadOrDying()) {
                discard();
                return;
            }
            if (level() instanceof ServerLevel server && parent.combat().engaged() && !parent.combat().invulnerable()) {
                tickNodeIntelligence(server);
            }
        } else if (isAlive()) {
            // Subtle ember glint anchored EXCLUSIVELY on the live animated 3D Blockbench bone (never floating in air!)
            if (tickCount % 18 == 0) {
                LdMob owner = parentMob();
                String bone = boneName();
                Vec3 live = (owner != null && !bone.isEmpty()) ? owner.markerPosition(bone) : null;
                if (live != null) {
                    level().addParticle(nodeKind() == Kind.LEG_CLAMP ? ParticleTypes.SMALL_FLAME : ParticleTypes.LAVA,
                            live.x + (random.nextDouble() - 0.5) * 0.6,
                            live.y + random.nextDouble() * 0.4,
                            live.z + (random.nextDouble() - 0.5) * 0.6,
                            0.0, 0.04, 0.0);
                }
            }
        }
    }

    /**
     * Distinct, high-visibility localized mini-events per leg (0..3), per spine plate (4..6), and per chest conduit (7..8):
     * <ul>
     *   <li>Leg 0 (Front-Right): <b>Cyan-Gold Overload Soak Rune</b> (coop soak -> +15% backlash to node + Strength!).</li>
     *   <li>Leg 1 (Front-Left): <b>Cinder Healing Rift</b> (portal + 2 Ashen Guardians + heals clamp if adds survive!).</li>
     *   <li>Leg 2 (Hind-Right): <b>Safe-Pocket Seismic Ring</b> (clear hollow band 3.6..9.0 -> hug ankle OR step out!).</li>
     *   <li>Leg 3 (Hind-Left): <b>3-Wave Chasing Lava-Trail</b> (sequential tight 2.8-block bursts tracking players!).</li>
     *   <li>Spine 4 (Rear): <b>Rear-Deck Flame Wall Surge</b> (bright crimson-gold flame wall across rear back!).</li>
     *   <li>Spine 5 (Mid): <b>Interactive Cyan Overpressure Vent</b> (plug ring -> Strength II + 14% plate damage!).</li>
     *   <li>Spine 6 (Front): <b>Shoulder Ember Drops + Spine Warden</b> (tight targeted drops + shoulder guard add!).</li>
     * </ul>
     */
    private void tickNodeIntelligence(ServerLevel server) {
        // Spine Plates, Wing-Pins & Upright Dorsal Vents are driven exclusively by WorldBreakerEncounter's clean
        // RPG-Series back/sky minigames (zero conflicting Conduit blasts or overlapping event-slot claims!).
        if (kind == Kind.WING_PIN || kind == Kind.SPINE_PLATE || kind == Kind.DORSAL_VENT) {
            return;
        }
        if (chargeTicks > 0) {
            chargeTicks--;
            if (chargeTicks == 0) {
                fireLocalAbility(server);
            }
            return;
        }
        if (--abilityCooldown > 0) {
            return;
        }
        List<ServerPlayer> local = nearbyFighters(server, 14.0);
        if (local.isEmpty()) {
            abilityCooldown = 20;
            return;
        }
        WorldBreakerEncounter enc = parent != null ? parent.worldBreakerEncounter() : null;
        if (enc != null && !enc.tryClaimNodeEvent(server, this)) {
            abilityCooldown = 15;
            return;
        }
        pendingVents.clear();
        chaserWavesLeft = 0;
        eventAnchor = position();

        if (kind == Kind.LEG_CLAMP || kind == Kind.LEG_WOUND) {
            switch (armorSlot) {
                case 0 -> { // FR Leg: Interactive Cyan-Gold Overload Soak Rune (crisp RPG texture, zero particle spam!)
                    chargeTotal = 72;
                    double ang = parent != null ? Math.toRadians(parent.yBodyRot + 50.0) : 0.0;
                    eventAnchor = position().add(-Math.sin(ang) * 3.8, 0.0, Math.cos(ang) * 3.8);
                    if (enc != null) {
                        enc.sendDragonVfx(server, net.ledok.mobs_ld.network.SpellVfxKind.DRAGON_CALDERA_ERUPT,
                                eventAnchor, 0.0F, 3.6F, 4.1F, 4.4F, 0.0F, 0.0F, 4.0F, (byte) 8, 0x3CEBFF, 0xFFE066);
                    }
                    playSound(SoundEvents.BEACON_ACTIVATE, 1.5F, 1.35F);
                    notifyLocal(local, "mobs_ld.cue.molten_world_breaker.event_leg_soak", ChatFormatting.AQUA);
                }
                case 1 -> { // FL Leg: Cinder Healing Rift Portal + Ashen Guardians!
                    chargeTotal = 46;
                    if (enc != null) {
                        enc.sendDragonVfx(server, net.ledok.mobs_ld.network.SpellVfxKind.DRAGON_STORM_SIGIL,
                                position(), 0.0F, 2.3F, 2.9F, 3.6F, 0.0F, 0.0F, 4.0F, (byte) 1, 0xCC44FF, 0xFF6622);
                    }
                    playSound(SoundEvents.PORTAL_TRIGGER, 1.2F, 0.72F);
                    notifyLocal(local, "mobs_ld.cue.molten_world_breaker.event_leg_rift", ChatFormatting.LIGHT_PURPLE);
                }
                case 2 -> { // HR Leg: Safe-Pocket Hollow Seismic Ring (safe inside <3.6 or outside >9.0)!
                    chargeTotal = 56;
                    if (enc != null) {
                        enc.sendDragonVfx(server, net.ledok.mobs_ld.network.SpellVfxKind.DRAGON_SEISMIC_RIPPLE,
                                position(), 0.0F, 2.8F, 3.4F, 9.0F, 0.0F, 3.6F, 4.0F, (byte) 1, 0xFF5500, 0xFFE066);
                    }
                    playSound(SoundEvents.RAVAGER_ROAR, 1.5F, 0.65F);
                    notifyLocal(local, "mobs_ld.cue.molten_world_breaker.event_leg_ring", ChatFormatting.GOLD);
                }
                default -> { // HL Leg: 2-Wave Chasing Lava-Trail with crisp RPG decals!
                    chargeTotal = 34;
                    chaserWavesLeft = 1;
                    captureChaserTargets(local);
                    if (enc != null) {
                        for (Vec3 v : pendingVents) {
                            enc.sendDragonVfx(server, net.ledok.mobs_ld.network.SpellVfxKind.DRAGON_BELLY_NOVA,
                                    v, 0.0F, 1.7F, 2.3F, 2.9F, 0.0F, 0.0F, 3.5F, (byte) 1, 0xFF4400, 0xFFE066);
                        }
                    }
                    playSound(SoundEvents.LAVA_POP, 1.8F, 0.58F);
                    notifyLocal(local, "mobs_ld.cue.molten_world_breaker.event_leg_chaser", ChatFormatting.RED);
                }
            }
        } else {
            chargeTotal = 50;
            if (enc != null) {
                enc.sendDragonVfx(server, net.ledok.mobs_ld.network.SpellVfxKind.DRAGON_BELLY_NOVA,
                        position(), 0.0F, 2.5F, 3.1F, 6.6F, 0.0F, 0.0F, 4.2F, (byte) 1, 0xFF5500, 0xFFE066);
            }
            playSound(SoundEvents.WITHER_AMBIENT, 1.4F, 0.68F);
        }
        chargeTicks = chargeTotal;
    }

    private void captureChaserTargets(List<ServerPlayer> local) {
        pendingVents.clear();
        for (ServerPlayer sp : local) {
            pendingVents.add(sp.position());
            if (pendingVents.size() >= 3) break;
        }
    }

    private void notifyLocal(List<ServerPlayer> local, String key, ChatFormatting color) {
        // Silent in multiplayer raids — telegraphs are conveyed purely through RPG visuals & sounds!
    }

    private void emitChargeTelegraph(ServerLevel server) {
        if ((chargeTicks & 1) != 0) {
            return;
        }
        float prog = 1.0F - (float) chargeTicks / Math.max(1, chargeTotal);
        if (kind == Kind.LEG_CLAMP || kind == Kind.LEG_WOUND) {
            switch (armorSlot) {
                case 0 -> { // Bright CYAN-GOLD Co-op Soak Circle + rising beacon column!
                    emitRing(server, eventAnchor, 4.2, CYAN_SOAK, 22);
                    emitRing(server, eventAnchor, 4.2 * (1.0 - 0.72 * prog), GOLD_SAFE, 14);
                    server.sendParticles(ParticleTypes.END_ROD, eventAnchor.x, eventAnchor.y + 1.5 + prog * 4.5,
                            eventAnchor.z, 2, 0.4, 1.0, 0.4, 0.02);
                }
                case 1 -> { // Purple-Flame Cinder Rift Portal!
                    emitRing(server, position(), 3.4 * (0.4 + 0.6 * prog), ParticleTypes.PORTAL, 20);
                    emitRing(server, position(), 2.4, ParticleTypes.FLAME, 12);
                }
                case 2 -> { // Unmistakable Hollow Safe-Pocket Ring (inner GOLD safe boundary + outer FLAME danger ring!)
                    emitRing(server, position(), 3.6, GOLD_SAFE, 16);
                    emitRing(server, position(), 9.0, FLAME_WARN, 26);
                    emitRing(server, position(), Mth.lerp(prog, 3.8, 8.8), ParticleTypes.FLAME, 20);
                }
                default -> { // Tight targeted 2.8-block chaser circles directly under each marked player!
                    for (Vec3 v : pendingVents) {
                        emitRing(server, v, 2.8, FLAME_WARN, 16);
                        emitRing(server, v, 2.8 * (0.25 + 0.75 * prog), ParticleTypes.FLAME, 10);
                    }
                }
            }
        } else if (kind == Kind.SPINE_PLATE) {
            if (armorSlot == 4) { // Rear-Deck High-Visibility Flame Wall!
                emitRing(server, position(), 4.6, FLAME_WARN, 24);
                emitRing(server, position().add(0.0, 1.1, 0.0), 4.6 * (0.35 + 0.65 * prog), ParticleTypes.FLAME, 18);
            } else if (armorSlot == 5) { // Mid-Deck BRIGHT CYAN Interactive Overpressure Vent!
                emitRing(server, eventAnchor, 3.4, CYAN_SOAK, 22);
                emitRing(server, eventAnchor.add(0.0, 0.7, 0.0), 3.4 * (1.0 - 0.7 * prog), GOLD_SAFE, 14);
                server.sendParticles(ParticleTypes.END_ROD, eventAnchor.x, eventAnchor.y + 1.2 + prog * 3.5,
                        eventAnchor.z, 3, 0.35, 0.9, 0.35, 0.03);
            } else { // Front-Deck Tight Targeted Ember Circles!
                for (Vec3 v : pendingVents) {
                    emitRing(server, v, 2.4, FLAME_WARN, 16);
                    emitRing(server, v.add(0.0, 0.6, 0.0), 2.4 * prog, ParticleTypes.LAVA, 8);
                }
            }
        } else {
            emitRing(server, position(), 6.8 * (0.35 + 0.65 * prog), FLAME_WARN, 20);
        }
    }

    private void fireLocalAbility(ServerLevel server) {
        WorldBreakerEncounter enc = parent != null ? parent.worldBreakerEncounter() : null;
        if (kind == Kind.LEG_CLAMP || kind == Kind.LEG_WOUND) {
            switch (armorSlot) {
                case 0 -> { // FR Leg: Interactive Cyan-Gold Overload Soak resolution!
                    abilityCooldown = 180;
                    List<ServerPlayer> allNear = nearbyFighters(server, 16.0);
                    List<ServerPlayer> soakers = new ArrayList<>();
                    for (ServerPlayer sp : allNear) {
                        if (Math.hypot(sp.getX() - eventAnchor.x, sp.getZ() - eventAnchor.z) <= 4.6
                                && Math.abs(sp.getY() - eventAnchor.y) <= 4.0) {
                            soakers.add(sp);
                        }
                    }
                    int needed = Math.min(2, Math.max(1, allNear.size()));
                    if (soakers.size() >= needed) {
                        server.sendParticles(ParticleTypes.END_ROD, eventAnchor.x, eventAnchor.y + 1.2, eventAnchor.z, 36, 2.4, 1.4, 2.4, 0.12);
                        playSound(SoundEvents.BEACON_POWER_SELECT, 2.0F, 1.35F);
                        for (ServerPlayer sp : soakers) {
                            sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 160, 0, false, true));
                            sp.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 160, 0, false, true));
                        }
                        // Backlash damages this FR Clamp / Wound by 15% of its Max HP!
                        this.hurt(server.damageSources().magic(), getMaxHealth() * 0.15F);
                    } else {
                        server.sendParticles(ParticleTypes.LAVA, eventAnchor.x, eventAnchor.y + 1.2, eventAnchor.z, 26, 3.2, 1.0, 3.2, 0.16);
                        server.sendParticles(ParticleTypes.FLAME, eventAnchor.x, eventAnchor.y + 1.0, eventAnchor.z, 46, 4.2, 0.8, 4.2, 0.12);
                        playSound(SoundEvents.GENERIC_EXPLODE.value(), 2.2F, 0.68F);
                        damageNear(server, eventAnchor, 9.5, 14.0F, 1.15, 0.42, true);
                    }
                }
                case 1 -> { // FL Leg: Cinder Rift spawns 2 Ashen Guardians + heals clamp if uncontested!
                    abilityCooldown = 215;
                    server.sendParticles(ParticleTypes.PORTAL, getX(), getY() + 1.2, getZ(), 36, 2.0, 1.4, 2.0, 0.25);
                    server.sendParticles(ParticleTypes.FLAME, getX(), getY() + 1.0, getZ(), 28, 2.2, 1.0, 2.2, 0.10);
                    playSound(SoundEvents.BLAZE_SHOOT, 2.0F, 0.58F);
                    if (enc != null) {
                        enc.spawnPlaceholderAdd(server, position().add(0.0, 0.3, 0.0), 2);
                        if (enc.countLiveAddsNear(server, position(), 12.0) >= 2) {
                            this.heal(getMaxHealth() * 0.04F);
                            if (parent != null && parent.worldBreakerEncounter() != null) {
                                parent.worldBreakerEncounter().syncArmorBoneState();
                            }
                        }
                    }
                }
                case 2 -> { // HR Leg: Safe-Pocket Hollow Ring (ONLY hits 3.6 <= dist <= 9.2!)
                    abilityCooldown = 165;
                    emitRing(server, position(), 6.4, ParticleTypes.FLAME, 32);
                    emitRing(server, position(), 6.4, ParticleTypes.LAVA, 18);
                    playSound(SoundEvents.GENERIC_EXPLODE.value(), 2.0F, 0.58F);
                    damageBand(server, position(), 3.6, 9.2, 13.5F, 1.10, 0.45, true);
                }
                default -> { // HL Leg: 3-Wave Chasing Lava-Trail!
                    for (Vec3 v : pendingVents) {
                        server.sendParticles(ParticleTypes.LAVA, v.x, v.y + 0.8, v.z, 14, 1.2, 1.0, 1.2, 0.14);
                        server.sendParticles(ParticleTypes.FLAME, v.x, v.y + 0.5, v.z, 20, 1.4, 0.6, 1.4, 0.08);
                        damageNear(server, v, 2.9, 10.5F, 0.55, 0.30, true);
                    }
                    playSound(SoundEvents.GENERIC_EXPLODE.value(), 1.6F, 0.86F);
                    if (chaserWavesLeft > 0) {
                        chaserWavesLeft--;
                        List<ServerPlayer> local = nearbyFighters(server, 14.0);
                        if (!local.isEmpty()) {
                            captureChaserTargets(local);
                            chargeTotal = 30;
                            chargeTicks = 30;
                            if (enc != null) {
                                for (Vec3 v : pendingVents) {
                                    enc.sendDragonVfx(server, net.ledok.mobs_ld.network.SpellVfxKind.DRAGON_BELLY_NOVA,
                                            v, 0.0F, 1.5F, 2.1F, 2.9F, 0.0F, 0.0F, 3.5F, (byte) 1, 0xFF4400, 0xFFE066);
                                }
                            }
                            return;
                        }
                    }
                    abilityCooldown = 190;
                }
            }
            if (enc != null) {
                enc.releaseNodeEvent(server, this, 210); // Clean 10.5s global breather between leg events!
            }
        } else if (kind == Kind.SPINE_PLATE) {
            if (armorSlot == 4) { // Rear-Deck Flame Surge!
                abilityCooldown = 65;
                server.sendParticles(ParticleTypes.LAVA, getX(), getY() + 1.0, getZ(), 26, 2.8, 1.2, 2.8, 0.14);
                server.sendParticles(ParticleTypes.FLAME, getX(), getY() + 0.8, getZ(), 42, 3.2, 1.0, 3.2, 0.10);
                playSound(SoundEvents.GENERIC_EXPLODE.value(), 1.8F, 0.72F);
                damageNear(server, position(), 4.7, 11.5F, 0.75, 0.30, true);
            } else if (armorSlot == 5) { // Mid-Deck Interactive Cyan Overpressure Vent Plug!
                abilityCooldown = 65;
                List<ServerPlayer> onBack = nearbyFighters(server, 16.0);
                boolean plugged = false;
                for (ServerPlayer sp : onBack) {
                    if (Math.hypot(sp.getX() - eventAnchor.x, sp.getZ() - eventAnchor.z) <= 3.6
                            && Math.abs(sp.getY() - eventAnchor.y) <= 3.5) {
                        plugged = true;
                        break;
                    }
                }
                if (plugged) {
                    server.sendParticles(ParticleTypes.END_ROD, eventAnchor.x, eventAnchor.y + 1.4, eventAnchor.z, 34, 1.8, 2.4, 1.8, 0.12);
                    playSound(SoundEvents.BEACON_POWER_SELECT, 2.0F, 1.45F);
                    for (ServerPlayer sp : onBack) {
                        sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 160, 1, false, true));
                    }
                    this.hurt(server.damageSources().magic(), getMaxHealth() * 0.14F);
                } else {
                    server.sendParticles(ParticleTypes.LAVA, eventAnchor.x, eventAnchor.y + 1.0, eventAnchor.z, 26, 2.6, 1.2, 2.6, 0.16);
                    playSound(SoundEvents.GENERIC_EXPLODE.value(), 1.9F, 0.68F);
                    damageNear(server, eventAnchor, 5.6, 12.0F, 0.90, 0.35, true);
                }
            } else { // Front-Deck Tight Targeted Ember Drops (clean dodge, zero zombie body-blocking on narrow back!)
                abilityCooldown = 65;
                for (Vec3 v : pendingVents) {
                    server.sendParticles(ParticleTypes.LAVA, v.x, v.y + 0.7, v.z, 14, 1.0, 0.8, 1.0, 0.12);
                    server.sendParticles(ParticleTypes.FLAME, v.x, v.y + 0.5, v.z, 20, 1.2, 0.6, 1.2, 0.08);
                    damageNear(server, v, 2.6, 10.5F, 0.55, 0.26, true);
                }
                playSound(SoundEvents.GENERIC_EXPLODE.value(), 1.6F, 0.82F);
            }
            if (enc != null) {
                enc.releaseNodeEvent(server, this, 55); // Brisk 2.75s spacing so his back is always dynamic & dangerous!
            }
        } else {
            abilityCooldown = 190;
            server.sendParticles(ParticleTypes.LAVA, getX(), getY() + 2.0, getZ(), 24, 3.0, 1.2, 3.0, 0.14);
            playSound(SoundEvents.GENERIC_EXPLODE.value(), 1.9F, 0.66F);
            damageNear(server, position(), 6.4, 12.0F, 1.05, 0.38, true);
            if (enc != null) {
                enc.releaseNodeEvent(server, this, 210);
            }
        }
        pendingVents.clear();
    }

    private void damageBand(ServerLevel server, Vec3 center, double innerR, double outerR, float amount,
                            double knockback, double lift, boolean ignite) {
        if (parent == null) {
            return;
        }
        for (ServerPlayer player : server.players()) {
            if (!player.isAlive() || player.isSpectator() || player.isCreative()) {
                continue;
            }
            double dx = player.getX() - center.x;
            double dz = player.getZ() - center.z;
            double horiz = Math.hypot(dx, dz);
            if (horiz >= innerR && horiz <= outerR && Math.abs(player.getY() - center.y) <= 4.2) {
                player.hurt(server.damageSources().mobAttack(parent), amount);
                if (ignite) {
                    player.igniteForSeconds(4.0F);
                }
                double inv = horiz > 0.1 ? 1.0 / horiz : 1.0;
                player.setDeltaMovement((dx * inv) * knockback, lift, (dz * inv) * knockback);
                player.hurtMarked = true;
            }
        }
    }

    private void damageNear(ServerLevel server, Vec3 center, double radius, float amount,
                            double knockback, double lift, boolean ignite) {
        if (parent == null) {
            return;
        }
        for (ServerPlayer player : server.players()) {
            if (!player.isAlive() || player.isSpectator() || player.isCreative()) {
                continue;
            }
            double dx = player.getX() - center.x;
            double dz = player.getZ() - center.z;
            double horiz = Math.hypot(dx, dz);
            double dy = Math.abs(player.getY() - center.y);
            if (horiz <= radius && dy <= 4.2) {
                player.hurt(server.damageSources().mobAttack(parent), amount);
                if (ignite) {
                    player.igniteForSeconds(4.0F);
                }
                double inv = horiz > 0.1 ? 1.0 / horiz : 1.0;
                player.setDeltaMovement(
                        (horiz > 0.1 ? dx * inv : 1.0) * knockback,
                        lift,
                        (horiz > 0.1 ? dz * inv : 0.0) * knockback);
                player.hurtMarked = true;
            }
        }
    }

    private List<ServerPlayer> nearbyFighters(ServerLevel server, double radius) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer sp : server.players()) {
            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) {
                continue;
            }
            double horiz = Math.hypot(sp.getX() - getX(), sp.getZ() - getZ());
            if (horiz <= radius && Math.abs(sp.getY() - getY()) <= 5.5) {
                out.add(sp);
            }
        }
        return out;
    }

    private static void emitRing(ServerLevel server, Vec3 center, double radius,
                                 net.minecraft.core.particles.ParticleOptions particle, int points) {
        for (int i = 0; i < points; i++) {
            double a = (2.0 * Math.PI * i) / points;
            server.sendParticles(particle,
                    center.x + Math.cos(a) * radius,
                    center.y + 0.35,
                    center.z + Math.sin(a) * radius,
                    1, 0.12, 0.10, 0.12, 0.02);
        }
    }

    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        this.setPos(x, y, z);
        this.setRot(yRot, xRot);
    }

    @Override
    protected void actuallyHurt(DamageSource source, float amount) {
        if (!source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            amount = Math.min(amount, WorldBreakerEncounter.MAX_PLAYER_HIT_DAMAGE);
        }
        super.actuallyHurt(source, amount);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide() || parent == null || parent.isRemoved() || parent.isDeadOrDying()) {
            return false;
        }
        if (!source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            if (parent.combat().invulnerable()) {
                return false;
            }
            // Once top objectives are finished, players remaining atop his closed back CANNOT hit armor nodes below!
            if (kind != Kind.DORSAL_VENT && parent.worldBreakerEncounter() != null
                    && parent.worldBreakerEncounter().isAttackerOnClosedBack(source)) {
                playSound(SoundEvents.ANVIL_PLACE, 1.35F, 1.50F);
                if (level() instanceof ServerLevel server) {
                    server.sendParticles(ParticleTypes.CRIT, getX(), getY() + getBbHeight() * 0.5, getZ(),
                            10, 0.7, 0.5, 0.7, 0.14);
                }
                return false;
            }
            // Ground armor elements (clamps/wounds/conduits) stay 100% shielded while Shrines stand alive;
            // Upright DORSAL_VENT weakpoints on his back stay attackable by the top-team during split-raid sieges!
            if (kind != Kind.DORSAL_VENT && parent.worldBreakerEncounter() != null
                    && parent.worldBreakerEncounter().hasActiveShrines()) {
                playSound(SoundEvents.SHIELD_BLOCK, 1.5F, 0.85F);
                if (level() instanceof ServerLevel server) {
                    server.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, getX(), getY() + getBbHeight() * 0.5, getZ(),
                            14, 1.1, 0.9, 1.1, 0.08);
                    server.sendParticles(ParticleTypes.END_ROD, getX(), getY() + getBbHeight() * 0.5, getZ(),
                            8, 0.9, 0.7, 0.9, 0.06);
                }
                return false;
            }
            if (source.is(DamageTypeTags.IS_FIRE) || source.is(DamageTypeTags.IS_FALL)
                    || source.is(DamageTypeTags.IS_DROWNING)) {
                return false;
            }
            Entity attacker = source.getEntity();
            if (attacker == parent || attacker instanceof DragonArmorNodeEntity
                    || attacker instanceof WorldBreakerShrineEntity
                    || (attacker != null && parent.isAlliedTo(attacker))) {
                return false;
            }
        }
        boolean landed = super.hurt(source, amount);
        if (landed) {
            if (parent.worldBreakerEncounter() != null) {
                parent.worldBreakerEncounter().syncArmorBoneState();
                if (kind == Kind.LEG_CLAMP || kind == Kind.LEG_WOUND) {
                    parent.worldBreakerEncounter().noteLegClampAttacked(armorSlot);
                }
            }
            if (source.getEntity() instanceof Player player && parent instanceof ThreatHolder holder) {
                holder.getThreatTable().add(player.getUUID(), Math.max(1.0, amount * 1.15));
                if (parent.getTarget() == null) {
                    parent.setTarget(player);
                }
            }
            if (kind == Kind.LEG_WOUND) {
                playSound(SoundEvents.LAVA_POP, 1.35F, 0.72F + random.nextFloat() * 0.2F);
                if (level() instanceof ServerLevel server) {
                    server.sendParticles(CRIMSON_BLOOD, getX(), getY() + getBbHeight() * 0.45, getZ(), 16, 0.85, 0.75, 0.85, 0.04);
                    server.sendParticles(ParticleTypes.LAVA, getX(), getY() + getBbHeight() * 0.50, getZ(), 6, 0.6, 0.5, 0.6, 0.12);
                }
            } else {
                playSound(SoundEvents.ANVIL_LAND, 0.85F, 1.35F + random.nextFloat() * 0.25F);
                if (level() instanceof ServerLevel server) {
                    var debris = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.OBSIDIAN.defaultBlockState());
                    server.sendParticles(debris, getX(), getY() + getBbHeight() * 0.45, getZ(), 10, 0.7, 0.6, 0.7, 0.14);
                    server.sendParticles(ParticleTypes.FLAME, getX(), getY() + getBbHeight() * 0.50, getZ(), 6, 0.6, 0.5, 0.6, 0.06);
                }
            }
        }
        return landed;
    }

    @Override
    public void die(DamageSource damageSource) {
        if (!level().isClientSide() && !notifiedBreak) {
            notifiedBreak = true;
            if (level() instanceof ServerLevel server) {
                var obs = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.OBSIDIAN.defaultBlockState());
                var mag = new BlockParticleOption(ParticleTypes.BLOCK, Blocks.MAGMA_BLOCK.defaultBlockState());
                double cy = getY() + getBbHeight() * 0.50;
                server.sendParticles(obs, getX(), cy, getZ(), 34, 1.4, 1.0, 1.4, 0.24);
                server.sendParticles(mag, getX(), cy, getZ(), 24, 1.2, 0.9, 1.2, 0.20);
                server.sendParticles(ParticleTypes.LAVA, getX(), cy, getZ(), 18, 1.0, 0.8, 1.0, 0.16);
                server.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, getX(), cy + 0.4, getZ(), 16, 1.2, 0.6, 1.2, 0.06);
            }
            playSound(SoundEvents.IRON_GOLEM_DEATH, 2.4F, 0.62F);
            playSound(SoundEvents.GENERIC_EXPLODE.value(), 2.0F, 0.80F);
            if (parent != null && parent.worldBreakerEncounter() != null) {
                parent.worldBreakerEncounter().onNodeBroken(this, damageSource);
            }
            discard();
        }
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
        return entity == owner || entity instanceof DragonArmorNodeEntity
                || entity instanceof WorldBreakerShrineEntity
                || (owner != null && owner.isAlliedTo(entity));
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag compound) {
    }

    @Override
    public void readAdditionalSaveData(CompoundTag compound) {
    }
}
