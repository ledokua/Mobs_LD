package net.ledok.mobs_ld.mob;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.ledok.mobs_ld.mob.combat.Fighters;
import net.ledok.mobs_ld.network.SpellVfxKind;
import net.ledok.mobs_ld.network.RaidHudStatePayload;
import net.ledok.mobs_ld.network.SpellVfxPayload;
import net.ledok.mobs_ld.registry.ModEntities;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 5-Phase raid encounter controller for The Molten World-Breaker ({@code scale = 6.2}):
 * <ul>
 *   <li><b>Phase 1 (100% -> 78% HP) — Leg Shackles, Spine Siege &amp; Airborne Sky-Ride:</b>
 *       Shatter 4 Elementium Leg Clamps (leaving permanent bleeding wounds {@code wound_leg_*}) to collapse the dragon
 *       for a 40-second Timed Spine Window. Climb his tail/wings via continuous 3D surface collision and shatter 3
 *       Dorsal Spine Plates (solid while intact); breaking the 1st plate lifts riders into the Airborne Sky-Ride to
 *       break 2 Wing-Pin Locks. If the timer expires, he rises with 4 Bleeding Leg Wounds to buckle him again.</li>
 *   <li><b>Phase 2 (78% -> 56% HP) — Split-Raid Shrines, Upright Dorsal Vents &amp; Directional Siege:</b>
 *       Direct hits deal 1/30 damage (with a hard 1000 HP per-hit player cap) until Shrines or Upright Dorsal Vents
 *       are shattered, opening full weakpoint damage and a 15-second Climbable Back-Burn stagger.</li>
 *   <li><b>Phase 3 (56% -> 36% HP) — Superheated Cross-Strafes, Siphon Shrines &amp; Split-Raid Back Siege:</b>
 *       Escalated aerial flame strafes, directional wing-sweep flame breaths, triple tail thrash, frontal claw/jaw
 *       combos, erupting 3D dorsal spikes, and continuous back-mob pressure.</li>
 *   <li><b>Phase 4 (36% -> 16% HP) — Chest Magma Conduits &amp; Siphon Shrines:</b>
 *       Shatter guarding Shrines and 2 Chest Magma Conduits to expose his Molten World-Heart.</li>
 *   <li><b>Phase 5 (16% -> 0% HP) — Final Seals &amp; Exposed Molten World-Heart Finale:</b>
 *       Break the Final Apocalypse Seals or Upright Dorsal Vents, then burn the exposed World-Heart into his
 *       10-second collapse and ash-evaporation death sequence.</li>
 * </ul>
 */
public final class WorldBreakerEncounter {
    public static final int STAGE_SHACKLES = 0;
    public static final int STAGE_SPINE = 1;
    public static final int STAGE_EXPOSED = 2;
    public static final int STAGE_CORE = 3;
    public static final int STAGE_HEART_FINALE = 4;
    public static final int STAGE_WOUNDED_LEGS = 5;
    public static final int STAGE_STAGGER_DOWNED = 6;
    public static final int STAGE_SKY_RIDE = 7;

    public static final float LEG_CLAMP_HP_FRAC = 0.065F;
    public static final float LEG_WOUND_HP_FRAC = 0.042F;
    public static final float SPINE_PLATE_HP_FRAC = 0.080F;
    public static final float WING_PIN_HP_FRAC = 0.045F;
    public static final float CHEST_CONDUIT_HP_FRAC = 0.055F;
    public static final float DORSAL_VENT_HP_FRAC = 0.048F;
    public static final float SHRINE_HP_FRAC = 0.035F;
    /** Dynamic uncapped add scaling directly from boss MAX_HEALTH &amp; ATTACK_DAMAGE! */
    public static final float ADD_HP_FRAC = 0.025F;
    public static final float ADD_ATK_FRAC = 0.30F;

    /** Clean 5-phase HP milestones: P1 (100->78%), P2 (78->56%), P3 (56->36%), P4 (36->16%), P5 Finale (16->0%). */
    public static final float PHASE1_MINI_SHRINE_THRESHOLD = 0.91F;
    public static final float PHASE1_CLAMP_FLOOR = 0.87F;
    public static final float PHASE2_THRESHOLD = 0.78F;
    public static final float SHRINE_WAVE1_THRESHOLD = 0.67F;
    public static final float PHASE3_THRESHOLD = 0.56F;
    public static final float SHRINE_WAVE2_THRESHOLD = 0.45F;
    public static final float PHASE4_CORE_THRESHOLD = 0.36F;
    public static final float HEART_THRESHOLD = 0.16F;

    /**
     * Upright posture-break threshold: dealing this share of his max HP while his armour is open buckles his wounded
     * legs and slams him flat onto his belly ({@link #STAGE_STAGGER_DOWNED}) so players can climb onto his back even
     * between Shrine waves!
     */
    public static final float KNOCKDOWN_DAMAGE_FRAC = 0.055F;

    /** Damage needed during upright combat to buckle the dragon and drop him onto his belly (scales with max HP). */
    public static float knockdownDamageThreshold(float bossMaxHp) {
        return Math.max(100.0F, bossMaxHp * KNOCKDOWN_DAMAGE_FRAC);
    }

    /**
     * Number of Shrines / Obelisks / Final Seals spawned at {@code hpRatio}: strictly escalates as the boss's HP
     * drops across all 6 Shrine waves (78%: 2 -> 67%: 3 -> 56%: 4 -> 45%: 5 -> 36% Core: 6 -> 16% Finale: 7).
     */
    public static int shrineCountForHpRatio(float hpRatio) {
        if (hpRatio > 0.72F) return 2;
        if (hpRatio > 0.60F) return 3;
        if (hpRatio > 0.49F) return 4;
        if (hpRatio > 0.39F) return 5;
        if (hpRatio > 0.22F) return 6;
        return 7;
    }

    /** Ring placement radius for a wave of {@code count} Shrines, widened cleanly as more Shrines spawn. */
    private static double shrineRingRadius(int count) {
        return 24.0 + Math.max(0, count - 2) * 1.6;
    }

    /**
     * Smallest per-hit player damage cap on the boss and his armour nodes (scripted encounter events are never capped).
     * The real cap grows with his max HP: see {@link #maxPlayerHit(float)}.
     */
    public static final float MAX_PLAYER_HIT_DAMAGE = 1000.0F;
    /** One player hit takes at most this share of his max HP, so raising his HP on a server never throttles big hitters. */
    public static final float MAX_PLAYER_HIT_FRAC = 0.02F;
    /** 30x damage reduction whenever a phase's mechanic condition is NOT fulfilled (direct hits deal 1/30 damage!). */
    public static final float ARMORED_DAMAGE_MULTIPLIER = 1.0F / 30.0F;
    public static final float STAGGER_DAMAGE_BONUS = 1.00F;
    public static final float HEART_DAMAGE_BONUS = 1.00F;
    /** Balanced percentage regeneration per live Shrine per second (+0.35%/s each; ground armor nodes are 100% immune!). */
    public static final float SHRINE_REGEN_PCT_PER_SEC = 0.0035F;
    public static final float SHRINE_SHIELD_MULTIPLIER = 0.00F;

    /**
     * Ember Brand: every fighter the boss has aimed nothing at for {@link #brandIdleTicks} gets a meteor of their own,
     * so a raid of 15 has as much to dodge as a raid of 6. Players under his body, his current target and riders on his
     * back are covered by his other attacks and skipped. The circle drawn is {@link #EMBER_BRAND_RADIUS}; the hit is
     * a little smaller, so standing on the rim is safe.
     */
    public static final float EMBER_BRAND_RADIUS = 2.35F;
    public static final double EMBER_BRAND_HIT_RADIUS = 2.20;
    public static final int EMBER_BRAND_WINDUP_TICKS = 32;
    /** New brands per second at most, so a big raid is branded in a ripple rather than all at once. */
    public static final int EMBER_BRANDS_PER_PULSE = 3;
    /** Players this close to him (horizontally) are in reach of his claws, tail and wings already. */
    public static final double EMBER_BRAND_BODY_REACH = 12.0;
    /** Two brands never land closer than this, so circles never stack into a double hit. */
    public static final double EMBER_BRAND_SPACING = 4.8;
    /** The same as his falling meteor on his back: a new attack, not a new damage number. */
    private static final float EMBER_BRAND_DAMAGE = 14.5F;

    /** Ticks without any attack aimed at a fighter before an Ember Brand finds them: 8 s in phase 1, 5.5 s in phase 5. */
    public static int brandIdleTicks(int phaseIndex) {
        return switch (Math.max(0, Math.min(4, phaseIndex))) {
            case 0 -> 160;
            case 1 -> 140;
            case 2 -> 130;
            case 3 -> 120;
            default -> 110;
        };
    }

    /** Whether a fighter has had nothing aimed at them (a personal attack or a brand) for {@code idleTicks}. */
    public static boolean idleForBrand(long now, Long lastPersonalAttack, Long lastBrand, int idleTicks) {
        return (lastPersonalAttack == null || now - lastPersonalAttack >= idleTicks)
                && (lastBrand == null || now - lastBrand >= idleTicks);
    }

    /** Boss health healed per second by {@code liveShrines} Shrines: always a share of his max health, never a flat number. */
    public static float shrineRegenPerSecond(float bossMaxHp, int liveShrines) {
        return bossMaxHp * SHRINE_REGEN_PCT_PER_SEC * Math.max(0, liveShrines);
    }

    public static final int BACK_CLOSED = 0;
    public static final int BACK_UPRIGHT_VENTS = 1;
    public static final int BACK_TAIL_DESCENT = 2;
    public static final int UPRIGHT_BACK_WINDOW_TICKS = 560; // 28s upright mounted weakpoints!
    public static final int TAIL_DESCENT_GRACE_TICKS = 160;  // 8s safe tail descent before scales superheat!

    public static final int SPINE_WINDOW_TICKS = 800;       // 40s to climb via tail/wing stairs & break Spine Plates!
    public static final int SKY_RIDE_TICKS = 480;           // 24s soaring in the sky to shatter 2 Wing-Pin Locks!
    public static final double SKY_RIDE_ALTITUDE = 18.0;
    public static final int STAGGER_DOWNED_TICKS = 360;     // 18s climbable belly-collapse back-burn after Shrines or posture break!
    private static final int TRANSITION_ANIM_TICKS = 44;    // 2.2s for spine_collapse / spine_rise
    private static final int TURN_COOLDOWN_TICKS = 24;      // 1.2s between smooth animated 2-step pivot turns
    private static final int TURN_DURATION_TICKS = 44;      // 2.20s exact match for turn_left / turn_right clips!
    private static final float MAX_TURN_PER_STEP_DEG = 65.0F;
    private static final double LEG_STOMP_PROXIMITY_RADIUS = 7.4;
    private static final double BELLY_CAMP_RADIUS = 9.6;
    private static final double ARCHER_MIN_DIST = 26.0;
    private static final double ARCHER_MAX_DIST = 74.0;
    private static final int MAX_LIVE_ADDS = 40;

    private static final DustParticleOptions CRIMSON_BLOOD =
            new DustParticleOptions(new Vector3f(0.84F, 0.07F, 0.06F), 1.50F);
    private static final DustParticleOptions COOP_CYAN =
            new DustParticleOptions(new Vector3f(0.22F, 0.94F, 1.00F), 1.80F);
    private static final DustParticleOptions COOP_GOLD =
            new DustParticleOptions(new Vector3f(1.00F, 0.86F, 0.28F), 1.60F);
    private static final DustParticleOptions VALVE_EMERALD =
            new DustParticleOptions(new Vector3f(0.18F, 0.96F, 0.55F), 1.75F);
    private static final DustParticleOptions TETHER_EMBER =
            new DustParticleOptions(new Vector3f(1.00F, 0.44F, 0.10F), 1.55F);

    private static final List<String> SINGLE_LEG_STOMP_ABILITIES = List.of(
            "foreleg_crush_right", "foreleg_crush_left", "hind_crush_right", "hind_crush_left");

    /** Exact Blockbench bone names for slots 0..12 synced to {@code LdMobModel} (4 clamps + 3 spine + 2 conduits + 2 wing pins + 2 dorsal vents). */
    public static final List<String> ARMOR_BONE_NAMES = List.of(
            "armor_clamp_fr", "armor_clamp_fl", "armor_clamp_hr", "armor_clamp_hl",
            "armor_spine_rear", "armor_spine_mid", "armor_spine_front",
            "armor_core_r", "armor_core_l",
            "armor_wing_pin_r", "armor_wing_pin_l",
            "armor_vent_rear", "armor_vent_front");

    /** 7 Native Blockbench bleeding wound bones (slots 0..3 legs, 4..6 dorsal spine) revealed as armor shatters! */
    public static final List<String> WOUND_BONE_NAMES = List.of(
            "wound_leg_fr", "wound_leg_fl", "wound_leg_hr", "wound_leg_hl",
            "wound_spine_rear", "wound_spine_mid", "wound_spine_front");

    public static final String HEART_BONE_NAME = "armor_heart_core";
    public static final String DEFAULT_ARMOR_STATE = "100,100,100,100,100,100,100,100,100,0,0,0,0,0,0,0,0";

    public static final List<String> LEG_PART_NAMES = List.of(
            "front_leg_r", "front_leg_l", "hind_leg_r", "hind_leg_l");

    /** Parts where armor is broken &amp; exposed wounds bleed in Phases 2 &amp; 3 (dorsal_spine is ONLY vulnerable during Stagger!). */
    public static final Set<String> EXPOSED_WEAKPOINT_PARTS = Set.of(
            "front_leg_r", "front_leg_l", "hind_leg_r", "hind_leg_l", "head_jaw");

    public static final Set<String> SPINE_HIDDEN_PARTS = Set.of(
            "flank_r", "flank_l", "dorsal_spine", "pelvis_tail_base",
            "tail_mid_a", "tail_mid_b", "tail_spear", "wing_shoulder_r", "wing_shoulder_l", "chest_heart");

    /** During Phase 2/3 Shrine Stagger, ONLY dorsal_spine is pickable &amp; damageable while ramps stay clear! */
    public static final Set<String> STAGGER_HIDDEN_PARTS = Set.of(
            "flank_r", "flank_l", "pelvis_tail_base",
            "tail_mid_a", "tail_mid_b", "tail_spear", "wing_shoulder_r", "wing_shoulder_l", "chest_heart");

    public static final Set<String> CORE_HIDDEN_PARTS = Set.of(
            "neck_mane", "front_leg_r", "front_leg_l", "flank_r", "flank_l", "chest_heart");

    /** Exact GeckoLib 4.9.3 FK-calibrated Leg Clamps ({@code armor_clamp_*}): covers both ankle clamp AND ground paw! */
    public static final List<MobDeclaration.HitboxPart> LEG_CLAMP_SPECS = List.of(
            new MobDeclaration.HitboxPart("clamp_front_r", 8.14, 0.0, 5.04, 3.8F, 4.3F, 1.0F),
            new MobDeclaration.HitboxPart("clamp_front_l", 8.14, 0.0, -5.04, 3.8F, 4.3F, 1.0F),
            new MobDeclaration.HitboxPart("clamp_hind_r", -7.60, 0.0, 4.57, 3.8F, 4.0F, 1.0F),
            new MobDeclaration.HitboxPart("clamp_hind_l", -7.60, 0.0, -4.57, 3.8F, 4.0F, 1.0F)
    );

    /** 3 Sleek Dorsal Spine Plate weakpoints seated flush atop the raised {@code downed_spine} deck ({@code Y = 5.9..10.3}). */
    public static final List<MobDeclaration.HitboxPart> SPINE_PLATE_SPECS = List.of(
            new MobDeclaration.HitboxPart("spine_plate_rear", -3.56, 5.90, 0.0, 3.6F, 2.6F, 1.0F),
            new MobDeclaration.HitboxPart("spine_plate_mid", 0.42, 6.50, 0.0, 3.6F, 2.6F, 1.0F),
            new MobDeclaration.HitboxPart("spine_plate_front", 5.31, 7.50, 0.0, 3.6F, 2.8F, 1.0F)
    );

    /** 2 Stage-4 Chest Magma Conduits spanning melee reach up through exact {@code armor_core_r/l} ({@code Y = 7.4..10.2}). */
    public static final List<MobDeclaration.HitboxPart> CHEST_CONDUIT_SPECS = List.of(
            new MobDeclaration.HitboxPart("chest_conduit_r", 8.21, 0.8, 3.64, 3.6F, 9.4F, 1.0F),
            new MobDeclaration.HitboxPart("chest_conduit_l", 8.21, 0.8, -3.64, 3.6F, 9.4F, 1.0F)
    );

    /** 2 Airborne Sky-Ride Wing-Pin Locks matched 1:1 to exact {@code sky_ride_fly} FK of {@code armor_wing_pin_r/l}! */
    public static final List<MobDeclaration.HitboxPart> WING_PIN_SPECS = List.of(
            new MobDeclaration.HitboxPart("wing_pin_r", 2.70, 6.00, 9.00, 3.8F, 4.2F, 1.0F),
            new MobDeclaration.HitboxPart("wing_pin_l", 2.70, 6.00, -9.00, 3.8F, 4.2F, 1.0F)
    );

    /** 2 Standing Dorsal Volcanic Growths matched 1:1 to flush 3D {@code armor_vent_rear/front} on torso &amp; chest! */
    public static final List<MobDeclaration.HitboxPart> UPRIGHT_VENT_SPECS = List.of(
            new MobDeclaration.HitboxPart("dorsal_vent_rear", -3.49, 12.90, 0.0, 3.6F, 3.2F, 1.0F),
            new MobDeclaration.HitboxPart("dorsal_vent_front", 4.46, 14.15, 0.0, 3.6F, 3.2F, 1.0F)
    );

    private final LdMob boss;
    private int stage = STAGE_SHACKLES;
    private float lockedSpineYaw;
    private final boolean[] clampBroken = new boolean[LEG_CLAMP_SPECS.size()];
    private final boolean[] woundBrokenThisCycle = new boolean[LEG_CLAMP_SPECS.size()];
    private final boolean[] plateBroken = new boolean[SPINE_PLATE_SPECS.size()];
    private final boolean[] conduitBroken = new boolean[CHEST_CONDUIT_SPECS.size()];
    private final boolean[] wingPinBroken = new boolean[WING_PIN_SPECS.size()];
    private final boolean[] dorsalVentBroken = new boolean[UPRIGHT_VENT_SPECS.size()];
    private final DragonArmorNodeEntity[] activeClamps = new DragonArmorNodeEntity[LEG_CLAMP_SPECS.size()];
    private final DragonArmorNodeEntity[] activeWounds = new DragonArmorNodeEntity[LEG_CLAMP_SPECS.size()];
    private final DragonArmorNodeEntity[] activePlates = new DragonArmorNodeEntity[SPINE_PLATE_SPECS.size()];
    private final DragonArmorNodeEntity[] activeConduits = new DragonArmorNodeEntity[CHEST_CONDUIT_SPECS.size()];
    private final DragonArmorNodeEntity[] activeWingPins = new DragonArmorNodeEntity[WING_PIN_SPECS.size()];
    private final DragonArmorNodeEntity[] activeDorsalVents = new DragonArmorNodeEntity[UPRIGHT_VENT_SPECS.size()];

    // Per-Phase Condition Locks (each phase reduces direct boss damage by 30x until its condition is met!)
    private boolean phase2Unlocked;
    private boolean phase3Entered;
    private boolean phase3Unlocked;
    private boolean phase5HeartUnlocked;

    // Upright Mounted Back Siege (optional bonus when riders choose to ride his rising back after Stagger!)
    private int uprightBackState = BACK_CLOSED;
    private int uprightBackTicks;
    private int tailDescentTicks;
    /** Total Shrines spawned in the currently active wave (for HUD progress & proportional backlash damage). */
    private int currentShrineWaveTotal;
    /** Accumulated upright player damage toward the next Posture Knockdown collapse ({@link #KNOCKDOWN_DAMAGE_FRAC}). */
    private float knockdownDamageAccum;
    /** Stage to restore once {@link #STAGE_STAGGER_DOWNED} ends ({@link #STAGE_EXPOSED} or {@link #STAGE_HEART_FINALE}). */
    private int staggerReturnStage = STAGE_EXPOSED;
    private int dorsalValveTicks;
    private int dorsalValveCharge;
    private Vec3 dorsalValvePos = Vec3.ZERO;
    private int uprightBackHazardCooldown = 65;
    private int uprightBackHazardWindup;
    private int uprightBackHazardKind; // 0 = Upright Dorsal Split, 1 = Upright Back Tremor (Shift to cling!)
    private Vec3 uprightBackHazardPos = Vec3.ZERO;
    private final List<BossPartEntity> walkablePlatforms = new ArrayList<>();
    private final List<WorldBreakerShrineEntity> activeShrines = new ArrayList<>();
    private final List<UUID> summonedAdds = new ArrayList<>();

    private boolean phase1MiniShrinesSpawned;
    private boolean shrineWave1Spawned;
    private boolean shrineWave2Spawned;
    private boolean phase3ShrinesSpawned;
    private boolean skyRideTriggered;
    private boolean skyRideWon;
    private boolean skyRideDescending;
    private double skyGroundY;
    private int skyRideTicks;
    private int spineTimerTicks;
    private int staggerTimerTicks;
    private int transitionLockTicks;
    private int regenPausedTicks;
    private boolean wasFlightActive;
    private int turnCooldownTicks = 20;
    private int turnActiveTicks;
    private float turnStartYaw;
    private float turnTargetDelta;
    private int turnDir;
    private int lastAttackedLegSlot = -1;
    private int reactiveStompCooldown = 50;
    private int bellyMeltdownCooldown = 60;
    private int archerCounterCooldown = 140;
    private int flankCounterCooldown = 70;
    private int rearTailCooldown = 65;
    private int skywardBackBreathCooldown = 95;
    private int downedActionTicks;
    private boolean archerToggle;
    private long lastArmorHintAt = Long.MIN_VALUE;
    private String lastSyncedArmorState = "";

    // Single-Spotlight Encounter Event Director: guarantees ZERO overlapping leg, spine, or co-op events!
    private int activeNodeEventSlot = -1;
    private long nextNodeEventAt = 0L;
    private int spineEventCursor = 0;

    // Interactive Co-op Arena Events: 0 = Meteor Soak, 1 = Cooling Rune Valve, 2 = Volatile Ember Tether, 3 = Storm Eye Collapse!
    private int coopEventCooldown = 340;
    private int coopEventIndex = 0;
    private int activeSoakTicks;
    private UUID soakTargetId;
    private Vec3 soakCenter = Vec3.ZERO;
    private int activeValveTicks;
    private int valveChargeTicks;
    private Vec3 valveCenter = Vec3.ZERO;
    private int activeTetherTicks;
    private UUID tetherPlayerA;
    private UUID tetherPlayerB;
    private int activeEyeTicks;

    // Cinematic Fog-Emergence Spawn + Anti-Fleeing Hard-to-Dodge Farum Azula Storm Lightning Punishment!
    private boolean spawnIntroPlayed;
    private int spawnIntroTicks;
    private final Map<UUID, Integer> fleeStrikeTimers = new HashMap<>();
    private final Map<UUID, Vec3> fleeStrikePendingPos = new HashMap<>();
    private final Map<UUID, Integer> fleeStrikeWindup = new HashMap<>();
    public static final double ANTI_FLEE_RADIUS = 44.0;
    public static final double STORM_EYE_SAFE_RADIUS = 20.5;
    /**
     * Storm Eye warning: long enough for a raider at the anti-flee edge (44 blocks) to sprint (~5.6 b/s) back inside
     * the 20.5-block eye with a roll to spare.
     */
    public static final int STORM_EYE_WINDUP_TICKS = 100;
    /** Anti-flee lightning: drawn 3.35 wide, hits only within 3.1 (the hit never leaves the drawn circle). */
    public static final int FLEE_STRIKE_WINDUP_TICKS = 30;
    public static final double FLEE_STRIKE_VISUAL_RADIUS = 3.35;
    public static final double FLEE_STRIKE_HIT_RADIUS = 3.1;
    /** Spine-roll safe rune radius (drawn); wide enough that a whole top team fits without stacking. */
    public static final double SPINE_ANCHOR_RADIUS = 4.5;
    /** Co-op meteor soak: drawn radius, also the radius its failure blast hits. */
    public static final double COOP_SOAK_RADIUS = 4.8;
    /** Co-op mechanic windows (ticks), also the full length of their countdown bars on the raid panel. */
    public static final int COOP_SOAK_TICKS = 84;
    public static final int COOP_TETHER_TICKS = 90;
    public static final int COOP_VALVE_TICKS = 240;
    /** Ticks of standing in the cooling valve (one per player inside, up to 3 a tick) that fire it. */
    public static final int COOP_VALVE_CHARGE_TICKS = 44;
    /** Hard per-player minimum interval (5.5s = 110 ticks) between ANY overhead/ground-spawned add or encounter attack. */
    public static final int MIN_OVERHEAD_ATTACK_INTERVAL_TICKS = 110;
    private final Map<UUID, Long> lastPlayerOverheadAt = new HashMap<>();
    private final Map<UUID, Long> lastBrandAt = new HashMap<>();
    private final List<EmberBrand> emberBrands = new ArrayList<>();

    /** A falling Ember Brand: where it lands and the ticks until it does. */
    private static final class EmberBrand {
        final Vec3 pos;
        int ticks;

        EmberBrand(Vec3 pos, int ticks) {
            this.pos = pos;
            this.ticks = ticks;
        }
    }

    /**
     * Global per-player rate limiter for every overhead/out-of-nowhere hazard (adds, sky drops, meteors, lightning):
     * guarantees no player is targeted by an overhead/ground-spawned attack more than once every 5.5 seconds.
     */
    public boolean tryClaimPlayerOverheadAttack(ServerLevel level, UUID playerId) {
        long now = level.getGameTime();
        Long last = lastPlayerOverheadAt.get(playerId);
        if (last != null && now - last < MIN_OVERHEAD_ATTACK_INTERVAL_TICKS) {
            return false;
        }
        lastPlayerOverheadAt.put(playerId, now);
        return true;
    }

    /** Records an overhead/player-targeted attack (e.g. an {@code each_fighter} ability) against {@code playerId}. */
    public void recordPlayerOverheadAttack(ServerLevel level, UUID playerId) {
        lastPlayerOverheadAt.put(playerId, level.getGameTime());
    }

    /**
     * Returns {@code true} only when every nearby active fighter has had at least
     * {@value #MIN_OVERHEAD_ATTACK_INTERVAL_TICKS} ticks (5.5s) since their last overhead/player-spawned attack.
     */
    public boolean canStartDragonOverhead(ServerLevel level) {
        long now = level.getGameTime();
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) {
                continue;
            }
            if (sp.distanceToSqr(boss) > 96.0 * 96.0) {
                continue;
            }
            Long last = lastPlayerOverheadAt.get(sp.getUUID());
            if (last != null && now - last < MIN_OVERHEAD_ATTACK_INTERVAL_TICKS) {
                return false;
            }
        }
        return true;
    }

    // Escalating 3-Beat Spine Minigame + 2-Beat Sky-Ride Wing Minigame + Standing Anti-Body-Climb Burn
    private int backHazardCooldown = 60;
    private int backHazardWindup;
    // 0 = Left/Right Dorsal Lava Split, 1 = Spine Roll + Cyan Anchor, 2 = Sky-Ride Wing Fire,
    // 3 = Spine Centerline Magma Fissure, 4 = Sky-Ride Crosswind Gust (Crouch [Shift] to hold!)
    private int spineBeatKind;
    private int spineCycleIndex;
    private boolean spineSplitRight;
    private Vec3 spineRollAnchor = Vec3.ZERO;
    private Vec3 spineFissureOrigin = Vec3.ZERO;
    private final List<Vec3> backHazardSpots = new ArrayList<>();
    private boolean bellyToggle;
    private static int nextEncounterVfxId = 900_000;

    // Ground-Team Split-Raid Mechanics while Top Team fights atop his Spine / Wings / Sky-Ride!
    private int groundSigilCooldown = 90;
    private int groundSigilWindup;
    private Vec3 groundSigilPos = Vec3.ZERO;
    private int groundHazardCooldown = 70;
    private int groundHazardWindup;
    private int groundHazardKind; // 0 = Targeted Ground Lava Pools / Sky Meteors, 1 = Hollow Ground Ring / Sky Lightning
    private final List<Vec3> groundHazardSpots = new ArrayList<>();
    private int groundRiftCooldown = 200;
    private int continuousBackMobCooldown = 110;

    /** Objective bar, raid warnings and personal hints (all encounter text goes through it). */
    private final WorldBreakerRaidHud hud;

    public WorldBreakerEncounter(LdMob boss) {
        this.boss = boss;
        this.hud = new WorldBreakerRaidHud(boss);
    }

    public int stage() {
        return stage;
    }

    public boolean isSpineDowned() {
        return stage == STAGE_SPINE || stage == STAGE_STAGGER_DOWNED;
    }

    public boolean isSkyRideActive() {
        return stage == STAGE_SKY_RIDE;
    }

    /** True whenever an active top-of-boss weakpoint phase is open (Spine Plates, Stagger Spine, Wing Pins, or Upright Vents). */
    public boolean hasActiveTopWeakpoints() {
        return stage == STAGE_SPINE || stage == STAGE_STAGGER_DOWNED || stage == STAGE_SKY_RIDE
                || uprightBackState == BACK_UPRIGHT_VENTS;
    }

    /**
     * True when all top objectives are finished/closed AND the attacker is standing elevated atop the dragon's back:
     * players are NEVER forcibly thrown off, but cannot damage the boss from up there and must jump/descend themselves!
     */
    public boolean isAttackerOnClosedBack(DamageSource source) {
        if (hasActiveTopWeakpoints() || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return false;
        }
        Entity attacker = source.getEntity();
        if (attacker == null) {
            return false;
        }
        double dy = attacker.getY() - boss.getY();
        double horiz = Math.hypot(attacker.getX() - boss.getX(), attacker.getZ() - boss.getZ());
        return dy >= 7.5 && horiz <= 26.0;
    }

    /** True while active Shrines / Obelisks are regenerating the boss (ALL phases — boss & armor nodes are immune!). */
    public boolean isRegenActive() {
        return regenPausedTicks <= 0 && hasActiveShrines();
    }

    public int countLiveShrinesPublic() {
        return countLiveShrines();
    }

    /** Broadcasts a crisp RPG-Series textured {@link SpellVfxPayload} decal to nearby players (replaces cheap particle rings!). */
    public void sendDragonVfx(ServerLevel level, SpellVfxKind kind, Vec3 pos, float yaw,
                              float windupSec, float durationSec, float radius, float length,
                              float width, float height, byte count, int primaryColor, int secondaryColor) {
        int id = nextEncounterVfxId++;
        SpellVfxPayload payload = new SpellVfxPayload(
                id, boss.getId(), kind, pos.x, pos.y, pos.z, yaw,
                primaryColor, secondaryColor, windupSec, durationSec,
                radius, length, width, height, 360.0F, 0.0F, count, (byte) 0);
        for (ServerPlayer sp : level.players()) {
            if (sp.distanceToSqr(pos) <= 112.0 * 112.0) {
                ServerPlayNetworking.send(sp, payload);
            }
        }
    }

    public boolean isHeartExposed() {
        return stage == STAGE_HEART_FINALE;
    }

    /**
     * True while playing spine_collapse / spine_rise OR downed on his belly OR airborne Sky-Ride
     * so MobCombat never piles noisy boss abilities on top of clean Spine/Sky-Ride set-pieces!
     */
    public boolean blocksAbilityStart() {
        return transitionLockTicks > 0 || turnActiveTicks > 0 || stage == STAGE_SPINE
                || stage == STAGE_STAGGER_DOWNED || stage == STAGE_SKY_RIDE;
    }

    /** True while performing a smooth server-driven 2-step monumental pivot turn ({@code turn_left} / {@code turn_right}). */
    public boolean isTurning() {
        return turnActiveTicks > 0;
    }

    /**
     * Single-Spotlight Mutex for {@link DragonArmorNodeEntity} mini-events: ensures at most ONE leg, spine plate,
     * or chest conduit runs its telegraph at a time and NEVER overlaps with boss casts, flight, shrines, or co-op rings!
     */
    public boolean tryClaimNodeEvent(ServerLevel level, DragonArmorNodeEntity node) {
        if (transitionLockTicks > 0 || turnActiveTicks > 0 || stage == STAGE_SKY_RIDE || boss.combat().flightControlActive()
                || activeSoakTicks > 0 || activeValveTicks > 0 || activeTetherTicks > 0) {
            return false;
        }
        long now = level.getGameTime();
        if (activeNodeEventSlot >= 0) {
            if (isNodeSlotAlive(activeNodeEventSlot)) {
                return false;
            }
            activeNodeEventSlot = -1;
        }
        if (now < nextNodeEventAt) {
            return false;
        }
        int slot = node.armorSlot();
        if (node.nodeKind() == DragonArmorNodeEntity.Kind.SPINE_PLATE) {
            if (stage != STAGE_SPINE) {
                return false;
            }
            // Rotate smoothly across remaining intact spine plates so players see one crisp event at a time!
            int preferred = pickNextLiveSpineSlot();
            if (preferred >= 0 && slot != preferred) {
                return false;
            }
            activeNodeEventSlot = slot;
            spineEventCursor = (spineEventCursor + 1) % SPINE_PLATE_SPECS.size();
            return true;
        }
        // Leg Clamps / Bleeding Leg Wounds / Chest Conduits: never overlap with boss abilities or active Shrines!
        if (boss.combat().inAbility() || !boss.combat().globalReady() || hasActiveShrines()) {
            return false;
        }
        if ((node.nodeKind() == DragonArmorNodeEntity.Kind.LEG_CLAMP
                || node.nodeKind() == DragonArmorNodeEntity.Kind.LEG_WOUND)
                && lastAttackedLegSlot >= 0 && lastAttackedLegSlot < 4
                && isNodeSlotAlive(lastAttackedLegSlot) && slot != lastAttackedLegSlot) {
            return false;
        }
        activeNodeEventSlot = slot;
        // Brief 1.0s breather so the spotlight leg event reads cleanly without slowing combat cadence!
        boss.combat().delayGlobalCooldown(20);
        return true;
    }

    /** Releases the single-spotlight mutex once a node's mini-event resolves or the node shatters. */
    public void releaseNodeEvent(ServerLevel level, DragonArmorNodeEntity node, int cooldownTicks) {
        if (activeNodeEventSlot == node.armorSlot()) {
            activeNodeEventSlot = -1;
            if (cooldownTicks > 0) {
                nextNodeEventAt = Math.max(nextNodeEventAt, level.getGameTime() + cooldownTicks);
            }
        }
    }

    private boolean isNodeSlotAlive(int slot) {
        DragonArmorNodeEntity candidate = null;
        if (slot >= 0 && slot < 4) {
            candidate = stage == STAGE_WOUNDED_LEGS ? activeWounds[slot] : activeClamps[slot];
        } else if (slot >= 4 && slot < 7) {
            candidate = activePlates[slot - 4];
        } else if (slot >= 7 && slot < 9) {
            candidate = activeConduits[slot - 7];
        } else if (slot >= 9 && slot < 11) {
            candidate = activeWingPins[slot - 9];
        }
        return candidate != null && candidate.isAlive() && !candidate.isRemoved();
    }

    private int pickNextLiveSpineSlot() {
        for (int offset = 0; offset < SPINE_PLATE_SPECS.size(); offset++) {
            int idx = (spineEventCursor + offset) % SPINE_PLATE_SPECS.size();
            DragonArmorNodeEntity p = activePlates[idx];
            if (p != null && p.isAlive() && !p.isRemoved()) {
                return 4 + idx;
            }
        }
        return -1;
    }

    public boolean hasActiveShrines() {
        for (WorldBreakerShrineEntity s : activeShrines) {
            if (s != null && s.isAlive() && !s.isRemoved()) {
                return true;
            }
        }
        return false;
    }

    public boolean allowsBodyTurn() {
        // Ground turns are driven exclusively by our smooth S-curve 2-step Pivot Turn (zero sharp vanilla snaps);
        // aerial fly-bys allow smooth banking turns in the air!
        return !isSpineDowned() && !isSkyRideActive() && transitionLockTicks <= 0
                && turnActiveTicks <= 0 && boss.combat().flightControlActive();
    }

    public boolean isSolidStandingPart(String partName) {
        // NEVER make standing combat hitboxes solid colliders — players must NOT stand on invisible leg boxes
        // outside climbable phases! Climbing uses ColossusSurfacePhysics strictly in Spine / Sky-Ride stages.
        return false;
    }

    /**
     * Per-hit cap for a boss with {@code bossMaxHp}: 2% of his max HP, never below {@link #MAX_PLAYER_HIT_DAMAGE}.
     * At the default 3400 HP this is the old flat 1000; at 1 000 000 HP a 10 000 hit lands in full.
     */
    public static float maxPlayerHit(float bossMaxHp) {
        return Math.max(MAX_PLAYER_HIT_DAMAGE, bossMaxHp * MAX_PLAYER_HIT_FRAC);
    }

    /** Floors sit this far under an HP-driven threshold, so float rounding can never leave him hovering just above it. */
    private static final float FLOOR_BELOW_THRESHOLD = 0.001F;

    /**
     * Lowest share of his max HP that player damage can take him to right now. Past it only the phase's own mechanic
     * moves him on (its scripted HP drop), so a raid of huge hitters can never chip through his armour past the
     * shackles, the spine or the cores, nor blow through several shrine waves with one burst. 0 in the finale.
     */
    public float playerDamageFloor() {
        return playerDamageFloor(stage, shrineWave1Spawned, phase3Entered, shrineWave2Spawned,
                staggerReturnStage == STAGE_HEART_FINALE);
    }

    /** {@link #playerDamageFloor()} for a given stage and shrine-wave progress (static so it can be tested). */
    public static float playerDamageFloor(int stage, boolean wave1Spawned, boolean phase3Entered,
                                          boolean wave2Spawned, boolean staggerReturnHeart) {
        return switch (stage) {
            // Phase 1 moves on only through broken shackles (to 87%) and spine plates (to just under 78%).
            case STAGE_SHACKLES -> PHASE1_CLAMP_FLOOR;
            case STAGE_WOUNDED_LEGS, STAGE_SPINE, STAGE_SKY_RIDE -> PHASE2_THRESHOLD + 0.012F;
            // Phases 2 and 3 are HP-driven: stop just under the next threshold so its wave or phase starts first.
            case STAGE_EXPOSED -> nextExposedFloor(wave1Spawned, phase3Entered, wave2Spawned);
            case STAGE_STAGGER_DOWNED -> staggerReturnHeart
                    ? 0.0F
                    : nextExposedFloor(wave1Spawned, phase3Entered, wave2Spawned);
            // Phase 4 moves on only through broken chest cores (the last one drops him under 16%).
            case STAGE_CORE -> HEART_THRESHOLD + 0.02F;
            default -> 0.0F;
        };
    }

    private static float nextExposedFloor(boolean wave1Spawned, boolean phase3Entered, boolean wave2Spawned) {
        if (!wave1Spawned) return SHRINE_WAVE1_THRESHOLD - FLOOR_BELOW_THRESHOLD;
        if (!phase3Entered) return PHASE3_THRESHOLD - FLOOR_BELOW_THRESHOLD;
        if (!wave2Spawned) return SHRINE_WAVE2_THRESHOLD - FLOOR_BELOW_THRESHOLD;
        return PHASE4_CORE_THRESHOLD - FLOOR_BELOW_THRESHOLD;
    }

    /**
     * Called whenever a player deals actual post-mitigation HP damage to the boss: fills his upright Posture /
     * Knockdown meter so dealing {@link #KNOCKDOWN_DAMAGE_FRAC} (5.5% max HP) during open upright combat buckles
     * his legs and drops him flat onto his belly for an 18-second climbable Spine Burn!
     */
    public void onPlayerBossDamage(ServerLevel level, float actualDamage) {
        if (actualDamage <= 0.0F || boss.isDeadOrDying() || hasActiveShrines()
                || transitionLockTicks > 0 || boss.combat().flightControlActive()) {
            return;
        }
        if ((stage != STAGE_EXPOSED && stage != STAGE_HEART_FINALE) || !isStageConditionFulfilled()) {
            return;
        }
        knockdownDamageAccum += actualDamage;
        float threshold = knockdownDamageThreshold(boss.getMaxHealth());
        if (knockdownDamageAccum >= threshold) {
            knockdownDamageAccum = 0.0F;
            // Only collapse if the hit did not already push him into the next Shrine wave or Phase 4 Core!
            float hpRatio = boss.getHealth() / Math.max(1.0F, boss.getMaxHealth());
            boolean aboutToTriggerWave = stage == STAGE_EXPOSED
                    && ((!shrineWave1Spawned && hpRatio <= SHRINE_WAVE1_THRESHOLD)
                    || (!phase3Entered && hpRatio <= PHASE3_THRESHOLD)
                    || (!shrineWave2Spawned && hpRatio <= SHRINE_WAVE2_THRESHOLD)
                    || hpRatio <= PHASE4_CORE_THRESHOLD);
            if (!aboutToTriggerWave && hpRatio > 0.015F) {
                enterStaggerDownedStage(level, stage);
            }
        }
    }

    public float wingPinMaxHp() {
        return Math.max(70.0F, boss.getMaxHealth() * WING_PIN_HP_FRAC);
    }

    public float legClampMaxHp() {
        return Math.max(80.0F, boss.getMaxHealth() * LEG_CLAMP_HP_FRAC);
    }

    public float legWoundMaxHp() {
        return Math.max(60.0F, boss.getMaxHealth() * LEG_WOUND_HP_FRAC);
    }

    public float spinePlateMaxHp() {
        return Math.max(95.0F, boss.getMaxHealth() * SPINE_PLATE_HP_FRAC);
    }

    public float chestConduitMaxHp() {
        return Math.max(80.0F, boss.getMaxHealth() * CHEST_CONDUIT_HP_FRAC);
    }

    public float shrineMaxHp() {
        return Math.max(60.0F, boss.getMaxHealth() * SHRINE_HP_FRAC);
    }

    /**
     * Health of one Shrine for a boss with {@code bossMaxHp} and {@code players} fighters: a share of his own health
     * (never a flat number), more with more players, so raising his health on a server raises the Shrines' with it.
     */
    public static float scaledShrineHp(float bossMaxHp, int players) {
        return Math.max(60.0F, bossMaxHp * SHRINE_HP_FRAC) * (1.0F + 0.12F * Math.max(0, players - 1));
    }

    public float dorsalVentMaxHp() {
        return Math.max(70.0F, boss.getMaxHealth() * DORSAL_VENT_HP_FRAC);
    }

    /** True when the current phase's mechanic condition is fulfilled and full 100% damage is unlocked (else 1/30!). */
    public boolean isStageConditionFulfilled() {
        if (hasActiveShrines()) {
            return false;
        }
        if (stage == STAGE_STAGGER_DOWNED) {
            return true;
        }
        if (stage == STAGE_EXPOSED) {
            return phase3Entered ? phase3Unlocked : phase2Unlocked;
        }
        if (stage == STAGE_HEART_FINALE) {
            return phase5HeartUnlocked;
        }
        return false;
    }

    public void noteLegClampAttacked(int slot) {
        if (slot >= 0 && slot < 4) {
            lastAttackedLegSlot = slot;
        }
    }

    public boolean hidesCombatPart(String partName) {
        if (stage == STAGE_SHACKLES) {
            int idx = LEG_PART_NAMES.indexOf(partName);
            return (idx >= 0 && !clampBroken[idx]) || "chest_heart".equals(partName);
        }
        if (stage == STAGE_WOUNDED_LEGS) {
            int idx = LEG_PART_NAMES.indexOf(partName);
            return (idx >= 0 && !woundBrokenThisCycle[idx]) || "chest_heart".equals(partName);
        }
        if (stage == STAGE_SPINE || stage == STAGE_SKY_RIDE) {
            return SPINE_HIDDEN_PARTS.contains(partName);
        }
        if (stage == STAGE_STAGGER_DOWNED) {
            return STAGGER_HIDDEN_PARTS.contains(partName);
        }
        if (stage == STAGE_CORE) {
            return CORE_HIDDEN_PARTS.contains(partName);
        }
        if (stage == STAGE_EXPOSED) {
            return "chest_heart".equals(partName);
        }
        return false;
    }

    /** Server tick called every tick from {@link LdMob#tick()}. */
    public void tick(ServerLevel level) {
        if (boss.isDeadOrDying() || boss.isRemoved()) {
            cleanup();
            return;
        }
        pruneDeadShrinesAndAdds(level);
        boss.setShrinesActiveSynced(hasActiveShrines());
        boss.setUprightBackState(uprightBackState);
        boss.setStageVulnerableSynced(isStageConditionFulfilled());

        // Cinematic Fog-Emergence Spawn: flies straight out of the swirling Farum Azula fog perimeter on spawn!
        if (!spawnIntroPlayed && boss.tickCount <= 2) {
            spawnIntroPlayed = true;
            spawnIntroTicks = 84;
            transitionLockTicks = Math.max(transitionLockTicks, 84);
            boss.playAction("spawn_descend", 1.0);
            boss.playSound(SoundEvents.LIGHTNING_BOLT_THUNDER, 4.5F, 0.52F);
            boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 4.2F, 0.48F);
            raidWarning(level, "pull");
        }
        if (spawnIntroTicks > 0) {
            spawnIntroTicks--;
            if (spawnIntroTicks == 64 || spawnIntroTicks == 44) {
                boss.playSound(SoundEvents.ENDER_DRAGON_FLAP, 4.0F, 0.52F);
            } else if (spawnIntroTicks == 23) {
                // Colossal 4-paw touchdown shockwave emerging from the storm fog!
                emitGroundDustBurst(level, 19.0, 68);
                boss.playSound(SoundEvents.GENERIC_EXPLODE.value(), 4.5F, 0.42F);
                boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 4.5F, 0.46F);
            }
        }

        if (transitionLockTicks > 0) {
            transitionLockTicks--;
            if (transitionLockTicks == 0) {
                boss.stopAction();
            }
        }
        if (regenPausedTicks > 0) {
            regenPausedTicks--;
        }

        // Heavy takeoff & landing dust shockwaves whenever aerial flight begins or ends!
        boolean nowFlight = boss.combat().flightControlActive();
        if (nowFlight && !wasFlightActive) {
            emitGroundDustBurst(level, 13.5, 44);
        } else if (!nowFlight && wasFlightActive) {
            emitGroundDustBurst(level, 15.0, 56);
        }
        wasFlightActive = nowFlight;

        float hpRatio = boss.getHealth() / Math.max(1.0F, boss.getMaxHealth());

        // NOTE: Stage 0 (STAGE_SHACKLES) never locks remaining clamps behind surprise mid-clamps Shrines —
        // players can ALWAYS shatter all 4 Leg Clamps (1/4 -> 4/4) cleanly into Spine Collapse, while Shrines/Obelisks
        // drive Phases 2, 3, 4 & 5!
        // Admin / burst fallback if boss HP is pushed manually below Phase 2 threshold while still in Phase 1
        if ((stage == STAGE_SHACKLES || stage == STAGE_WOUNDED_LEGS || stage == STAGE_SPINE)
                && hpRatio <= PHASE2_THRESHOLD - 0.025F) {
            markAllBroken(clampBroken);
            markAllBroken(plateBroken);
            enterExposedStage(level, false);
        }

        // Phase 2 -> Phase 3 transition lock (56% HP): re-hardens 30x crust + spawns escalating Siphon Shrines (4)!
        if (stage == STAGE_EXPOSED && !phase3Entered && hpRatio <= PHASE3_THRESHOLD && boss.combat().engaged()) {
            phase3Entered = true;
            phase3Unlocked = false;
            phase3ShrinesSpawned = true;
            knockdownDamageAccum = 0.0F;
            int count = shrineCountForHpRatio(hpRatio);
            spawnShrineWave(level, count, shrineRingRadius(count), "phase3");
        }

        // Phase 2 (67%: 3 Shrines) & Phase 3 (45%: 5 Shrines) escalating Shrine Waves — breaking all Shrines collapses the dragon!
        if (stage == STAGE_EXPOSED && !hasActiveShrines() && boss.combat().engaged()) {
            if (!shrineWave1Spawned && hpRatio <= SHRINE_WAVE1_THRESHOLD) {
                shrineWave1Spawned = true;
                phase2Unlocked = false;
                knockdownDamageAccum = 0.0F;
                int count = shrineCountForHpRatio(hpRatio);
                spawnShrineWave(level, count, shrineRingRadius(count), "shrines");
            } else if (!shrineWave2Spawned && phase3Entered && hpRatio <= SHRINE_WAVE2_THRESHOLD) {
                shrineWave2Spawned = true;
                phase3Unlocked = false;
                knockdownDamageAccum = 0.0F;
                int count = shrineCountForHpRatio(hpRatio);
                spawnShrineWave(level, count, shrineRingRadius(count), "shrines");
            }
        }
        if ((stage == STAGE_EXPOSED || (stage == STAGE_STAGGER_DOWNED && staggerReturnStage == STAGE_EXPOSED))
                && hpRatio <= PHASE4_CORE_THRESHOLD) {
            clearShrines();
            enterCoreStage(level);
        }
        if (stage == STAGE_CORE && hpRatio <= HEART_THRESHOLD - 0.02F) {
            markAllBroken(conduitBroken);
            enterHeartFinaleStage(level);
        }

        // Keep a live aggro target at all times while engaged so Phase 4 & Phase 5 NEVER stall out!
        if (boss.combat().engaged() && (boss.getTarget() == null || !boss.getTarget().isAlive())) {
            reacquireLiveTarget(level);
        }

        // Phase 1 Timed Spine Window countdown (paused during Sky-Ride!)
        if (stage == STAGE_SPINE && boss.combat().engaged()) {
            if (spineTimerTicks > 0) {
                spineTimerTicks--;
                if (spineTimerTicks == 420) {
                    // Mid-spine reinforcement wave keeps his back lively & challenging!
                    int players = countActiveFighters(level);
                    Vec3 spineMid = new MobDeclaration.HitboxPart("spine_reinf", 0.5, 8.2, 0.0, 1.0F, 1.0F, 1.0F)
                            .worldPos(boss.position(), boss.yBodyRot);
                    spawnCinderBats(level, spineMid.add(0.0, 2.5, 0.0), 2 + players / 2);
                    spawnBackPyromancers(level, true, 2 + players / 2);
                } else if (spineTimerTicks == 100) {
                    boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 3.0F, 0.52F);
                } else if (spineTimerTicks == 0) {
                    enterWoundedLegsStage(level, false);
                }
            }
        }

        // Phase 1 Airborne Sky-Ride Wing-Pin Set-Piece!
        if (stage == STAGE_SKY_RIDE) {
            tickSkyRide(level);
        }

        // Phase 2/3/5 Collapse 18-second Climbable Back-Burn timer!
        if (stage == STAGE_STAGGER_DOWNED) {
            if (level.getGameTime() % 12L == 0L) {
                // Subtle golden-crimson beacon along his exposed downed spine so climbing players spot the hit zone instantly!
                Vec3 spineGlow = new MobDeclaration.HitboxPart("stagger_glow", 0.4, 7.6, 0.0, 1.0F, 1.0F, 1.0F)
                        .worldPos(boss.position(), boss.yBodyRot);
                level.sendParticles(ParticleTypes.FLAME, spineGlow.x, spineGlow.y, spineGlow.z, 6, 1.4, 0.5, 1.4, 0.03);
                level.sendParticles(ParticleTypes.END_ROD, spineGlow.x, spineGlow.y + 0.6, spineGlow.z, 3, 1.1, 0.6, 1.1, 0.02);
            }
            if (staggerTimerTicks > 0) {
                staggerTimerTicks--;
                if (staggerTimerTicks == 0) {
                    exitStagger(level);
                }
            }
        }

        tickPhaseRegeneration(level, hpRatio);
        tickBleedingWounds(level);
        tickUprightBackSiege(level);
        tickEmberBrands(level);
        tickBackAndBodyHazards(level);
        tickGroundSupportDuringBackPhase(level);
        tickContinuousBackMobs(level);
        tickAntiKitingStorm(level);
        tickCoopEvents(level, hpRatio);
        tickSmoothPivotTurn(level);
        tickObjectiveBar(level);
        if (reactiveStompCooldown > 0) {
            reactiveStompCooldown--;
        }
        if (bellyMeltdownCooldown > 0) {
            bellyMeltdownCooldown--;
        }
        if (archerCounterCooldown > 0) {
            archerCounterCooldown--;
        }
        if (flankCounterCooldown > 0) {
            flankCounterCooldown--;
        }
        if (rearTailCooldown > 0) {
            rearTailCooldown--;
        }
        if (skywardBackBreathCooldown > 0) {
            skywardBackBreathCooldown--;
        }
        if (downedActionTicks > 0) {
            downedActionTicks--;
            if (downedActionTicks == 0 && isSpineDowned() && !boss.combat().inAbility()) {
                boss.stopAction();
            }
        }
        if (turnCooldownTicks > 0 && turnActiveTicks <= 0) {
            turnCooldownTicks--;
        }

        switch (stage) {
            case STAGE_SHACKLES -> {
                ColossusClimbableBody.clearTiles(walkablePlatforms);
                clearWounds();
                clearPlates();
                clearConduits();
                clearWingPins();
                clearShrines();
                syncNodes(level, LEG_CLAMP_SPECS, clampBroken, activeClamps,
                        DragonArmorNodeEntity.Kind.LEG_CLAMP, legClampMaxHp(), 0, ARMOR_BONE_NAMES);
            }
            case STAGE_WOUNDED_LEGS -> {
                ColossusClimbableBody.clearTiles(walkablePlatforms);
                clearClamps();
                clearPlates();
                clearConduits();
                clearWingPins();
                syncNodes(level, LEG_CLAMP_SPECS, woundBrokenThisCycle, activeWounds,
                        DragonArmorNodeEntity.Kind.LEG_WOUND, legWoundMaxHp(), 0, WOUND_BONE_NAMES);
            }
            case STAGE_SPINE -> {
                clearClamps();
                clearWounds();
                clearConduits();
                clearWingPins();
                clearShrines();
                lockDownedOrientation();
                ColossusClimbableBody.WORLD_BREAKER_SPINE.syncStaticTiles(level, boss, walkablePlatforms);
                syncNodes(level, SPINE_PLATE_SPECS, plateBroken, activePlates,
                        DragonArmorNodeEntity.Kind.SPINE_PLATE, spinePlateMaxHp(), 4, ARMOR_BONE_NAMES);
            }
            case STAGE_SKY_RIDE -> {
                clearClamps();
                clearWounds();
                clearPlates();
                clearConduits();
                clearShrines();
                lockDownedOrientation();
                ColossusClimbableBody.WORLD_BREAKER_SKY_DECK.syncStaticTiles(level, boss, walkablePlatforms);
                syncNodes(level, WING_PIN_SPECS, wingPinBroken, activeWingPins,
                        DragonArmorNodeEntity.Kind.WING_PIN, wingPinMaxHp(), 9, ARMOR_BONE_NAMES);
            }
            case STAGE_STAGGER_DOWNED -> {
                clearClamps();
                clearWounds();
                clearPlates();
                clearConduits();
                clearWingPins();
                lockDownedOrientation();
                ColossusClimbableBody.WORLD_BREAKER_SPINE.syncStaticTiles(level, boss, walkablePlatforms);
            }
            case STAGE_EXPOSED -> {
                clearClamps();
                clearWounds();
                clearPlates();
                clearConduits();
                clearWingPins();
                ColossusClimbableBody.clearTiles(walkablePlatforms);
            }
            case STAGE_CORE -> {
                clearClamps();
                clearWounds();
                clearPlates();
                clearWingPins();
                ColossusClimbableBody.clearTiles(walkablePlatforms);
                syncNodes(level, CHEST_CONDUIT_SPECS, conduitBroken, activeConduits,
                        DragonArmorNodeEntity.Kind.CHEST_CONDUIT, chestConduitMaxHp(), 7, ARMOR_BONE_NAMES);
            }
            case STAGE_HEART_FINALE -> {
                clearClamps();
                clearWounds();
                clearPlates();
                clearConduits();
                clearWingPins();
                ColossusClimbableBody.clearTiles(walkablePlatforms);
                if (level.getGameTime() % 16L == 0L) {
                    Vec3 heart = new MobDeclaration.HitboxPart("heart", 8.76, 8.2, 0.0, 2.0F, 2.0F, 1.0F)
                            .worldPos(boss.position(), boss.yBodyRot);
                    level.sendParticles(ParticleTypes.DRIPPING_LAVA, heart.x, heart.y, heart.z, 2, 0.7, 0.5, 0.7, 0.0);
                }
            }
        }
        syncArmorBoneState();
    }

    private void lockDownedOrientation() {
        boss.setYRot(lockedSpineYaw);
        boss.yBodyRot = lockedSpineYaw;
        boss.yHeadRot = lockedSpineYaw;
    }

    /**
     * Clean, meaningful, RPG-Series textured Dorsal Spine Minigame &amp; Standing Anti-Body-Camping Defense:
     * <ul>
     *   <li><b>Standing Upright:</b> Incandescent scales immediately scorch &amp; hurl away anyone climbing onto his
     *       legs or back while he stands upright!</li>
     *   <li><b>Downed Spine ({@code STAGE_SPINE} / {@code STAGE_STAGGER_DOWNED}) — Crystal-Clear 2-Beat WoW Deathwing Cycle:</b>
     *       <ul>
     *         <li><b>Beat A (Dorsal Lava Split):</b> Lights up either the LEFT or RIGHT half of his back with crisp
     *             RPG {@code DRAGON_BELLY_NOVA} decals (1.7s windup) -> step cleanly to the opposite half!</li>
     *         <li><b>Beat B (Spine Roll + Cyan Anchor):</b> Places an unmistakable glowing CYAN ANCHOR RUNE
     *             ({@code dragon_soak_circle.png}, 2.4s windup) beside his active Spine Plate -> stand inside to cling
     *             safely &amp; gain Strength II + Haste II, or get hurled sideways off his back!</li>
     *       </ul>
     *   </li>
     *   <li><b>Airborne Sky-Ride ({@code STAGE_SKY_RIDE}):</b> Every 5.0s places one clean RPG {@code DRAGON_BELLY_NOVA}
     *       wing flare (1.5s dodge window) beneath airborne riders — zero particle clutter!</li>
     * </ul>
     */
    private void tickBackAndBodyHazards(ServerLevel level) {
        if (!boss.combat().engaged() || boss.isDeadOrDying()) {
            backHazardWindup = 0;
            backHazardSpots.clear();
            return;
        }
        // 1) Standing Upright: NEVER burn or fling riders off his back once top finishes — players stay safely on top
        //    (unable to damage him from up there) until they jump off or walk down his tail on their own!
        if (!isSpineDowned() && !isSkyRideActive()) {
            backHazardWindup = 0;
            backHazardSpots.clear();
            return;
        }

        // 2) Resolve active RPG-textured Spine / Sky-Ride Minigame beat (ZERO flinging/tossing players off his back!)
        if (backHazardWindup > 0) {
            backHazardWindup--;
            // During Beat D (downed_meteor_roar), spray rising magma fireballs straight upward from his lifted jaws!
            if (spineBeatKind == 5 && backHazardWindup >= 16 && (backHazardWindup & 1) == 0) {
                Vec3 skyMouth = new MobDeclaration.HitboxPart("sky_mouth", 14.5, 9.8, 0.0, 1.0F, 1.0F, 1.0F)
                        .worldPos(boss.position(), boss.yBodyRot);
                level.sendParticles(ParticleTypes.LAVA, skyMouth.x, skyMouth.y, skyMouth.z, 6, 0.8, 0.8, 0.8, 0.45);
                level.sendParticles(ParticleTypes.FLAME, skyMouth.x, skyMouth.y + 1.0, skyMouth.z, 10, 0.9, 1.8, 0.9, 0.32);
            }
            if (backHazardWindup == 0) {
                if (spineBeatKind == 1) {
                    // Beat B: Spine Roll Surge — standing inside the Cyan Anchor grants Strength II + Haste II;
                    // outside takes volcanic surge damage WITHOUT flinging the player off his back!
                    boss.playSound(SoundEvents.ENDER_DRAGON_FLAP, 3.6F, 0.46F);
                    for (ServerPlayer sp : level.players()) {
                        if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                        double horiz = Math.hypot(sp.getX() - boss.getX(), sp.getZ() - boss.getZ());
                        double dy = sp.getY() - boss.getY();
                        if (horiz > 24.0 || dy < 4.2 || dy > 13.5) continue;
                        // Safe zone is a touch larger than the drawn rune: standing on its rim always counts.
                        if (Math.hypot(sp.getX() - spineRollAnchor.x, sp.getZ() - spineRollAnchor.z)
                                <= SPINE_ANCHOR_RADIUS + 0.2) {
                            sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 160, 1, false, false, true));
                            sp.addEffect(new MobEffectInstance(MobEffects.DIG_SPEED, 160, 1, false, false, true));
                        } else {
                            sp.hurt(level.damageSources().mobAttack(boss), 13.0F);
                            sp.igniteForSeconds(2.0F);
                        }
                    }
                    backHazardCooldown = spineCadenceTicks();
                } else if (spineBeatKind == 3) {
                    // Beat C: Spine Centerline Magma Fissure erupts lengthwise down the middle of his back (zero knock-off!)
                    double rad = Math.toRadians(boss.yBodyRot);
                    double fx = -Math.sin(rad);
                    double fz = Math.cos(rad);
                    double rx = Math.cos(rad);
                    double rz = Math.sin(rad);
                    for (ServerPlayer sp : level.players()) {
                        if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                        if (Math.abs(sp.getY() - spineFissureOrigin.y) > 2.8) continue;
                        double dx = sp.getX() - spineFissureOrigin.x;
                        double dz = sp.getZ() - spineFissureOrigin.z;
                        double along = dx * fx + dz * fz;
                        double side = Math.abs(dx * rx + dz * rz);
                        // Tight hitbox (half-width <= 1.05 strictly inside 2.20-wide glowing lane!)
                        if (along >= 0.0 && along <= 16.5 && side <= 1.05) {
                            sp.hurt(level.damageSources().mobAttack(boss), 14.0F);
                            sp.igniteForSeconds(2.0F);
                        }
                    }
                    boss.playSound(SoundEvents.GENERIC_EXPLODE.value(), 2.8F, 0.66F);
                    backHazardCooldown = spineCadenceTicks();
                } else if (spineBeatKind == 4) {
                    // Sky-Ride Beat 2: Aerial Crosswind Surge — crouching [Shift] grants Speed I; standing takes windburn (zero blow-off!)
                    boss.playSound(SoundEvents.ENDER_DRAGON_FLAP, 3.8F, 0.50F);
                    for (ServerPlayer sp : level.players()) {
                        if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                        double horiz = Math.hypot(sp.getX() - boss.getX(), sp.getZ() - boss.getZ());
                        double dy = sp.getY() - boss.getY();
                        if (horiz > 28.0 || dy < 4.2 || dy > 14.0) continue;
                        if (sp.isShiftKeyDown()) {
                            sp.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 100, 0, false, false, true));
                        } else {
                            sp.hurt(level.damageSources().mobAttack(boss), 11.0F);
                            sp.igniteForSeconds(1.5F);
                        }
                    }
                    backHazardCooldown = 80;
                } else if (spineBeatKind == 5) {
                    // Beat D: Skyward Meteor Breath onto his back! Falling 3D volcanic meteors slam down on riders!
                    for (Vec3 spot : backHazardSpots) {
                        level.sendParticles(ParticleTypes.LAVA, spot.x, spot.y + 0.6, spot.z, 14, 1.1, 0.7, 1.1, 0.14);
                        level.sendParticles(ParticleTypes.FLAME, spot.x, spot.y + 0.5, spot.z, 18, 1.2, 0.5, 1.2, 0.09);
                        for (ServerPlayer sp : level.players()) {
                            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                            if (Math.hypot(sp.getX() - spot.x, sp.getZ() - spot.z) <= 2.20
                                    && Math.abs(sp.getY() - spot.y) <= 2.8) {
                                sp.hurt(level.damageSources().mobAttack(boss), 14.5F);
                                sp.igniteForSeconds(2.0F);
                            }
                        }
                    }
                    boss.playSound(SoundEvents.GENERIC_EXPLODE.value(), 2.8F, 0.62F);
                    backHazardSpots.clear();
                    backHazardCooldown = spineCadenceTicks() + 18;
                } else {
                    // Beat A (3D Erupting Dorsal Spikes) or Sky-Ride Beat 1 (Targeted Wing Fire Flare)
                    // Tight hitboxes strictly inside their glowing 2.05-radius decals — ZERO knock-off!
                    double hitR = spineBeatKind == 2 ? 1.90 : 1.95;
                    for (Vec3 spot : backHazardSpots) {
                        for (ServerPlayer sp : level.players()) {
                            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                            if (Math.hypot(sp.getX() - spot.x, sp.getZ() - spot.z) <= hitR
                                    && Math.abs(sp.getY() - spot.y) <= 3.0) {
                                sp.hurt(level.damageSources().mobAttack(boss), 13.5F);
                                sp.igniteForSeconds(2.0F);
                            }
                        }
                    }
                    boss.playSound(spineBeatKind == 0 ? SoundEvents.DEEPSLATE_BREAK : SoundEvents.GENERIC_EXPLODE.value(),
                            2.8F, 0.62F);
                    backHazardSpots.clear();
                    backHazardCooldown = spineBeatKind == 2 ? 115 : spineCadenceTicks();
                }
            }
            return;
        }
        if (--backHazardCooldown > 0) {
            return;
        }
        List<ServerPlayer> riders = new ArrayList<>();
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
            double horiz = Math.hypot(sp.getX() - boss.getX(), sp.getZ() - boss.getZ());
            double dy = sp.getY() - boss.getY();
            if (horiz <= 26.0 && dy >= 4.2 && dy <= 13.5) {
                riders.add(sp);
            }
        }
        if (riders.isEmpty()) {
            backHazardCooldown = 25;
            return;
        }
        backHazardSpots.clear();
        if (isSkyRideActive()) {
            if ((spineCycleIndex++ % 2) == 0) {
                // Sky-Ride Beat 1: Targeted Wing Fire Flare (strictly >= 5.5s per-player rate limit!)
                spineBeatKind = 2;
                for (int i = 0; i < riders.size(); i++) {
                    ServerPlayer sp = riders.get(i);
                    if (!tryClaimPlayerOverheadAttack(level, sp.getUUID())) continue;
                    Vec3 p = sp.position();
                    backHazardSpots.add(p);
                    sendDragonVfx(level, SpellVfxKind.DRAGON_BELLY_NOVA, p, boss.yBodyRot,
                            1.45F, 2.1F, 2.05F, 0.0F, 0.0F, 2.8F, (byte) 1, 0xFF5500, 0xFFE066);
                    hud.personal(sp, zoneOnYou(), null);
                }
                if (backHazardSpots.isEmpty()) {
                    backHazardCooldown = 30;
                    return;
                }
                backHazardWindup = 29;
                boss.playSound(SoundEvents.BLAZE_SHOOT, 2.2F, 0.56F);
            } else {
                // Sky-Ride Beat 2: Aerial Crosswind Gust (crouch [Shift] to hold solidly on the wing!)
                spineBeatKind = 4;
                spineSplitRight = !spineSplitRight;
                backHazardWindup = 36; // 1.80s crisp reaction window!
                Vec3 deckCenter = new MobDeclaration.HitboxPart("gust_center", 1.0, 8.20, 0.0, 1.0F, 1.0F, 1.0F)
                        .worldPos(boss.position(), boss.yBodyRot);
                sendDragonVfx(level, SpellVfxKind.DRAGON_WING_TEMPEST, deckCenter,
                        boss.yBodyRot + (spineSplitRight ? 90.0F : -90.0F),
                        1.80F, 2.35F, 18.0F, 0.0F, 0.0F, 4.0F, (byte) 1, 0xFFB84D, 0xFFE066);
                boss.playSound(SoundEvents.ENDER_DRAGON_FLAP, 3.2F, 0.62F);
                warnRiders(level, riders, "mobs_ld.raid.molten_world_breaker.head.crouch",
                        Component.translatable("mobs_ld.cue.molten_world_breaker.sky_crosswind_warn")
                                .withStyle(ChatFormatting.YELLOW));
            }
            return;
        }
        int step = spineCycleIndex++ % 4;
        if (step == 0) {
            // Beat A: 3D Erupting Dorsal Spikes bursting out of his scales along LEFT or RIGHT half where players run!
            spineBeatKind = 0;
            spineSplitRight = !spineSplitRight;
            backHazardWindup = 32; // Crisp 1.60s trembling spike telegraph -> violent eruption!
            double sideR = spineSplitRight ? 2.30 : -2.30;
            for (double f : new double[]{-4.2, 0.8, 5.4}) {
                double u = f < -1.5 ? 6.75 : (f < 2.5 ? 7.35 : 8.05);
                Vec3 spot = new MobDeclaration.HitboxPart("spine_spikes", f, u, sideR, 1.0F, 1.0F, 1.0F)
                        .worldPos(boss.position(), boss.yBodyRot);
                backHazardSpots.add(spot);
                sendDragonVfx(level, SpellVfxKind.DRAGON_BACK_SPIKES, spot, boss.yBodyRot,
                        1.60F, 2.65F, 2.05F, 0.0F, 0.0F, 3.5F, (byte) 1, 0xFF4400, 0xFFE066);
            }
            boss.playSound(SoundEvents.STONE_BREAK, 2.6F, 0.55F);
            Component split = Component.translatable(spineSplitRight
                    ? "mobs_ld.cue.molten_world_breaker.spine_split_right"
                    : "mobs_ld.cue.molten_world_breaker.spine_split_left").withStyle(ChatFormatting.YELLOW);
            for (ServerPlayer sp : riders) {
                hud.personal(sp, split, null);
            }
        } else if (step == 1) {
            // Beat D: Animated Skyward Meteor Roar! Dragon lifts his downed head straight up, shoots fireballs skyward,
            // and 3D volcanic meteors rain down onto riders (strictly >= 5.5s per-player rate limit!)
            // One meteor per rider (each at most once per 5.5 s), however many stand on his back.
            for (int i = 0; i < riders.size(); i++) {
                ServerPlayer sp = riders.get(i);
                if (!tryClaimPlayerOverheadAttack(level, sp.getUUID())) continue;
                Vec3 p = sp.position();
                backHazardSpots.add(p);
                sendDragonVfx(level, SpellVfxKind.DRAGON_VOLCANIC_METEOR, p, boss.yBodyRot,
                        1.75F, 2.55F, 2.35F, 0.0F, 0.0F, 20.0F, (byte) 1, 0xFF4400, 0xFFE066);
                hud.personal(sp, zoneOnYou(), null);
            }
            if (backHazardSpots.isEmpty()) {
                backHazardCooldown = 30;
                return;
            }
            spineBeatKind = 5;
            backHazardWindup = 35; // 1.75s animated skyward roar + falling meteor windup!
            boss.playAction("downed_meteor_roar", 1.0);
            downedActionTicks = 68; // 3.40s exact clip duration!
            boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 3.4F, 0.52F);
            boss.playSound(SoundEvents.BLAZE_SHOOT, 2.8F, 0.48F);
        } else if (step == 2) {
            // Beat C: Tight Spine Centerline Magma Fissure (width 2.20 -> wide crystal-clear left/right safe rims!)
            spineBeatKind = 3;
            backHazardWindup = 32; // Clear 1.60s dodge!
            spineFissureOrigin = new MobDeclaration.HitboxPart("spine_fissure", -6.5, 6.80, 0.0, 1.0F, 1.0F, 1.0F)
                    .worldPos(boss.position(), boss.yBodyRot);
            sendDragonVfx(level, SpellVfxKind.DRAGON_OBSIDIAN_BLADE, spineFissureOrigin, boss.yBodyRot,
                    1.60F, 2.25F, 0.0F, 16.5F, 2.20F, 2.6F, (byte) 1, 0xFF5500, 0xFFE066);
            boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 2.8F, 0.60F);
            Component fissure = Component.translatable("mobs_ld.cue.molten_world_breaker.spine_center_fissure")
                    .withStyle(ChatFormatting.YELLOW);
            for (ServerPlayer sp : riders) {
                hud.personal(sp, fissure, null);
            }
        } else {
            // Beat B: Deathwing Spine Roll + Unmistakable Cyan Anchor Safe-Zone beside active Spine Plate!
            spineBeatKind = 1;
            spineSplitRight = !spineSplitRight;
            backHazardWindup = 46; // Generous 2.30s to step inside the glowing Cyan Anchor Rune!
            double plateFwd = 0.4;
            double plateUp = 7.20;
            for (int i = 0; i < SPINE_PLATE_SPECS.size(); i++) {
                if (!plateBroken[i]) {
                    plateFwd = SPINE_PLATE_SPECS.get(i).forward();
                    plateUp = SPINE_PLATE_SPECS.get(i).up() + 0.35;
                    break;
                }
            }
            spineRollAnchor = new MobDeclaration.HitboxPart("roll_anchor", plateFwd, plateUp,
                    spineSplitRight ? 1.9 : -1.9, 1.0F, 1.0F, 1.0F).worldPos(boss.position(), boss.yBodyRot);
            // Wide anchor (4.5) so a full top team fits without piling onto one block.
            sendDragonVfx(level, SpellVfxKind.DRAGON_CALDERA_ERUPT, spineRollAnchor, boss.yBodyRot,
                    2.30F, 2.95F, (float) SPINE_ANCHOR_RADIUS, 0.0F, 0.0F, 4.0F, (byte) 8, 0x3CEBFF, 0xFFE066);
            boss.playSound(SoundEvents.BEACON_ACTIVATE, 2.8F, 1.35F);
            boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 3.0F, 0.52F);
            warnRiders(level, riders, "mobs_ld.raid.molten_world_breaker.head.anchor",
                    Component.translatable("mobs_ld.cue.molten_world_breaker.spine_roll_warn")
                            .withStyle(ChatFormatting.AQUA));
        }
    }

    /** Clean >= 5.5s Spine Minigame cadence (124 -> 116 -> 110 ticks) so back hazards NEVER feel spammy! */
    private int spineCadenceTicks() {
        int broken = countBroken(plateBroken);
        return broken >= 2 ? 110 : (broken == 1 ? 116 : 124);
    }

    /**
     * Split-Raid Ground Team Mechanics during Spine Siege, Shrine Stagger &amp; Airborne Sky-Ride:
     * keeps every player who stayed on the arena floor actively engaged with zero text spam:
     * <ul>
     *   <li><b>Interactive Cyan-Gold Ground Overload Sigils:</b> Soaking a ground sigil fires an energy beam up to his
     *       back, blasting active Spine Plates / Wing-Pins for 12–14% HP, extending the top window, and buffing both
     *       teams; ignoring it erupts across the ground &amp; summons flank adds!</li>
     *   <li><b>Ground-Only Boss Hazards:</b> Magma eruption pools, hollow seismic rings, falling sky-meteors &amp;
     *       lightning strikes targeted strictly at ground-level fighters (never hitting top riders!).</li>
     *   <li><b>Volcanic Ground Rifts:</b> Periodically reinforces ground Pyromancers &amp; Guardians for the ground team.</li>
     * </ul>
     */
    private void tickGroundSupportDuringBackPhase(ServerLevel level) {
        if ((!isSpineDowned() && !isSkyRideActive()) || !boss.combat().engaged() || boss.isDeadOrDying()) {
            groundSigilWindup = 0;
            groundHazardWindup = 0;
            groundHazardSpots.clear();
            return;
        }
        double groundRefY = isSkyRideActive() ? skyGroundY : boss.getY();
        List<ServerPlayer> groundFighters = new ArrayList<>();
        List<ServerPlayer> topRiders = new ArrayList<>();
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
            double horiz = Math.hypot(sp.getX() - boss.getX(), sp.getZ() - boss.getZ());
            if (horiz > 76.0) continue;
            if (sp.getY() <= groundRefY + 3.8) {
                groundFighters.add(sp);
            } else if (horiz <= 28.0 && sp.getY() >= boss.getY() + 4.2) {
                topRiders.add(sp);
            }
        }

        // 1) Active Cyan-Gold Ground Overload Sigil (links ground team directly to top team!)
        if (groundSigilWindup > 0) {
            groundSigilWindup--;
            if ((groundSigilWindup % 5) == 0) {
                level.sendParticles(ParticleTypes.END_ROD, groundSigilPos.x, groundSigilPos.y + 1.8, groundSigilPos.z,
                        2, 0.45, 1.4, 0.45, 0.03);
            }
            if (groundSigilWindup == 0) {
                List<ServerPlayer> soakers = new ArrayList<>();
                for (ServerPlayer sp : groundFighters) {
                    if (Math.hypot(sp.getX() - groundSigilPos.x, sp.getZ() - groundSigilPos.z) <= 4.8
                            && Math.abs(sp.getY() - groundSigilPos.y) <= 3.6) {
                        soakers.add(sp);
                    }
                }
                if (!soakers.isEmpty()) {
                    Vec3 beamTarget = boss.position().add(0.0, 8.2, 0.0);
                    for (int i = 0; i <= 18; i++) {
                        Vec3 p = groundSigilPos.add(0.0, 1.0, 0.0).lerp(beamTarget, i / 18.0);
                        level.sendParticles(i % 2 == 0 ? ParticleTypes.END_ROD : ParticleTypes.SOUL_FIRE_FLAME,
                                p.x, p.y, p.z, 2, 0.25, 0.25, 0.25, 0.04);
                    }
                    boss.playSound(SoundEvents.BEACON_POWER_SELECT, 3.2F, 1.38F);
                    for (ServerPlayer sp : soakers) {
                        sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 140, 0, false, false, true));
                        sp.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 140, 0, false, false, true));
                        sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 140, 0, false, false, true));
                    }
                    for (ServerPlayer rider : topRiders) {
                        rider.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 140, 1, false, false, true));
                        rider.addEffect(new MobEffectInstance(MobEffects.DIG_SPEED, 140, 1, false, false, true));
                    }
                    if (stage == STAGE_SPINE) {
                        spineTimerTicks = Math.min(SPINE_WINDOW_TICKS, spineTimerTicks + 60);
                        for (DragonArmorNodeEntity plate : activePlates) {
                            if (plate != null && plate.isAlive()) {
                                plate.hurt(level.damageSources().magic(), plate.getMaxHealth() * 0.12F);
                                break;
                            }
                        }
                    } else if (stage == STAGE_SKY_RIDE) {
                        skyRideTicks = Math.min(SKY_RIDE_TICKS, skyRideTicks + 60);
                        for (DragonArmorNodeEntity pin : activeWingPins) {
                            if (pin != null && pin.isAlive()) {
                                pin.hurt(level.damageSources().magic(), pin.getMaxHealth() * 0.14F);
                                break;
                            }
                        }
                    } else if (stage == STAGE_STAGGER_DOWNED) {
                        staggerTimerTicks = Math.min(STAGGER_DOWNED_TICKS, staggerTimerTicks + 40);
                        float floor = staggerReturnStage == STAGE_HEART_FINALE
                                ? 1.0F
                                : boss.getMaxHealth() * (playerDamageFloor() + 0.01F);
                        boss.applyScriptedEncounterHealth(Math.min(boss.getHealth(),
                                Math.max(floor, boss.getHealth() - boss.getMaxHealth() * 0.015F)));
                    }
                } else {
                    level.sendParticles(ParticleTypes.LAVA, groundSigilPos.x, groundSigilPos.y + 1.0, groundSigilPos.z,
                            28, 3.2, 1.0, 3.2, 0.16);
                    level.sendParticles(ParticleTypes.FLAME, groundSigilPos.x, groundSigilPos.y + 0.8, groundSigilPos.z,
                            40, 4.0, 0.8, 4.0, 0.12);
                    boss.playSound(SoundEvents.GENERIC_EXPLODE.value(), 2.8F, 0.62F);
                    // An unsoaked sigil costs the raid time and adds, never undrawn damage: nobody stood in its
                    // drawn rune, so a blast wider than the rune would hit people who did nothing wrong.
                    spawnPlaceholderAdd(level, groundSigilPos, 2);
                    if (stage == STAGE_SPINE && spineTimerTicks > 60) {
                        spineTimerTicks -= 40;
                    } else if (stage == STAGE_SKY_RIDE && skyRideTicks > 60) {
                        skyRideTicks -= 40;
                    }
                }
                groundSigilCooldown = 145;
            }
        } else if (!groundFighters.isEmpty() && --groundSigilCooldown <= 0) {
            double sideSign = level.random.nextBoolean() ? 1.0 : -1.0;
            double ang = Math.toRadians(boss.yBodyRot + sideSign * (68.0 + level.random.nextDouble() * 44.0));
            double dist = 13.0 + level.random.nextDouble() * 5.0;
            double sx = boss.getX() - Math.sin(ang) * dist;
            double sz = boss.getZ() + Math.cos(ang) * dist;
            double sy = findGroundY(level, sx, groundRefY, sz);
            groundSigilPos = new Vec3(sx, sy, sz);
            groundSigilWindup = 72; // 3.6s crisp cyan-gold ground soak!
            sendDragonVfx(level, SpellVfxKind.DRAGON_CALDERA_ERUPT, groundSigilPos, 0.0F,
                    3.6F, 4.2F, 4.5F, 0.0F, 0.0F, 4.4F, (byte) 8, 0x3CEBFF, 0xFFE066);
            boss.playSound(SoundEvents.BEACON_ACTIVATE, 2.8F, 1.32F);
            Component sigil = Component.translatable("mobs_ld.raid.molten_world_breaker.hint.ground_sigil")
                    .withStyle(ChatFormatting.AQUA);
            Component sigilHead = Component.translatable("mobs_ld.raid.molten_world_breaker.head.ground_sigil")
                    .withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD);
            for (ServerPlayer sp : groundFighters) {
                hud.personal(sp, sigil, sigilHead);
            }
        }

        // 2) Ground-Only Boss Hazards (targeted strictly at ground fighters, zero phantom hits on top riders!)
        if (groundHazardWindup > 0) {
            groundHazardWindup--;
            if (groundHazardWindup == 0) {
                if (isSkyRideActive() && groundHazardKind == 1) {
                    // Sky-Ride Ground Lightning Strikes!
                    for (Vec3 spot : groundHazardSpots) {
                        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
                        if (bolt != null) {
                            bolt.moveTo(spot.x, spot.y, spot.z);
                            bolt.setVisualOnly(true);
                            level.addFreshEntity(bolt);
                        }
                        for (ServerPlayer sp : groundFighters) {
                            if (Math.hypot(sp.getX() - spot.x, sp.getZ() - spot.z) <= 3.1
                                    && Math.abs(sp.getY() - spot.y) <= 3.4) {
                                sp.hurt(level.damageSources().lightningBolt(), 14.5F);
                                sp.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 45, 0, false, false, true));
                            }
                        }
                    }
                    boss.playSound(SoundEvents.LIGHTNING_BOLT_IMPACT, 3.0F, 0.72F);
                } else if (!isSkyRideActive() && groundHazardKind == 1) {
                    // Downed Spine Hollow Ground Seismic Ring (hits 10.5..21.5 on ground ONLY!)
                    boss.playSound(SoundEvents.GENERIC_EXPLODE.value(), 2.8F, 0.56F);
                    for (ServerPlayer sp : groundFighters) {
                        double horiz = Math.hypot(sp.getX() - boss.getX(), sp.getZ() - boss.getZ());
                        if (horiz >= 10.5 && horiz <= 21.5 && Math.abs(sp.getY() - groundRefY) <= 3.2) {
                            sp.hurt(level.damageSources().mobAttack(boss), 13.5F);
                            sp.igniteForSeconds(2.0F);
                            double dx = sp.getX() - boss.getX();
                            double dz = sp.getZ() - boss.getZ();
                            double inv = horiz > 0.2 ? 1.0 / horiz : 1.0;
                            sp.setDeltaMovement(dx * inv * 0.85, 0.36, dz * inv * 0.85);
                            sp.hurtMarked = true;
                        }
                    }
                } else {
                    // Targeted Ground Magma Pools (Spine/Stagger) OR Falling Sky-Fire Meteors (Sky-Ride)
                    double hitR = isSkyRideActive() ? 3.25 : 3.05;
                    float dmg = isSkyRideActive() ? 14.0F : 12.5F;
                    for (Vec3 spot : groundHazardSpots) {
                        level.sendParticles(ParticleTypes.LAVA, spot.x, spot.y + 0.7, spot.z, 14, 1.3, 0.8, 1.3, 0.14);
                        level.sendParticles(ParticleTypes.FLAME, spot.x, spot.y + 0.5, spot.z, 18, 1.5, 0.5, 1.5, 0.08);
                        for (ServerPlayer sp : groundFighters) {
                            if (Math.hypot(sp.getX() - spot.x, sp.getZ() - spot.z) <= hitR
                                    && Math.abs(sp.getY() - spot.y) <= 3.0) {
                                sp.hurt(level.damageSources().mobAttack(boss), dmg);
                                sp.igniteForSeconds(2.0F);
                            }
                        }
                    }
                    boss.playSound(SoundEvents.GENERIC_EXPLODE.value(), 2.4F, 0.70F);
                }
                groundHazardSpots.clear();
                groundHazardCooldown = 130;
            }
        } else if (!groundFighters.isEmpty() && --groundHazardCooldown <= 0) {
            groundHazardSpots.clear();
            groundHazardKind = (groundHazardKind + 1) % 2;
            int maxTargets = Math.min(5, groundFighters.size());
            if (isSkyRideActive() && groundHazardKind == 1) {
                for (int i = 0; i < maxTargets; i++) {
                    ServerPlayer sp = groundFighters.get(i);
                    if (!tryClaimPlayerOverheadAttack(level, sp.getUUID())) continue;
                    Vec3 p = sp.position();
                    Vec3 gp = new Vec3(p.x, findGroundY(level, p.x, groundRefY, p.z), p.z);
                    groundHazardSpots.add(gp);
                    sendDragonVfx(level, SpellVfxKind.DRAGON_STORM_SIGIL, gp, 0.0F,
                            1.45F, 2.05F, 3.2F, 0.0F, 0.0F, 24.0F, (byte) 1, 0xFF3800, 0xFFE066);
                }
                if (groundHazardSpots.isEmpty()) {
                    groundHazardCooldown = 30;
                } else {
                    groundHazardWindup = 29;
                    boss.playSound(SoundEvents.LIGHTNING_BOLT_THUNDER, 2.8F, 0.72F);
                }
            } else if (!isSkyRideActive() && groundHazardKind == 1) {
                groundHazardWindup = 40; // 2.0s hollow seismic ring around ground flanks
                sendDragonVfx(level, SpellVfxKind.DRAGON_SEISMIC_RIPPLE, boss.position(), 0.0F,
                        2.0F, 2.6F, 21.5F, 0.0F, 10.5F, 3.2F, (byte) 1, 0xFF5500, 0xFFE066);
                boss.playSound(SoundEvents.RAVAGER_ROAR, 2.4F, 0.60F);
            } else {
                int wTicks = isSkyRideActive() ? 33 : 31;
                float r = isSkyRideActive() ? 3.4F : 3.2F;
                float wind = wTicks / 20.0F;
                for (int i = 0; i < maxTargets; i++) {
                    ServerPlayer sp = groundFighters.get(i);
                    if (!tryClaimPlayerOverheadAttack(level, sp.getUUID())) continue;
                    Vec3 p = sp.position();
                    Vec3 gp = new Vec3(p.x, findGroundY(level, p.x, groundRefY, p.z), p.z);
                    groundHazardSpots.add(gp);
                    sendDragonVfx(level, SpellVfxKind.DRAGON_BELLY_NOVA, gp, 0.0F,
                            wind, wind + 0.65F, r, 0.0F, 0.0F, 3.2F, (byte) 1, 0xFF4400, 0xFFE066);
                }
                if (groundHazardSpots.isEmpty()) {
                    groundHazardCooldown = 30;
                } else {
                    groundHazardWindup = wTicks;
                    boss.playSound(SoundEvents.BLAZE_SHOOT, 2.2F, 0.56F);
                }
            }
        }

        // 3) Periodic Ground Siege Rift reinforcements when ground players are active below
        if (!groundFighters.isEmpty() && --groundRiftCooldown <= 0) {
            groundRiftCooldown = 240;
            int desiredGroundAdds = Math.min(8, 2 + groundFighters.size());
            if (countLiveAddsNear(level, new Vec3(boss.getX(), groundRefY, boss.getZ()), 26.0) < desiredGroundAdds) {
                double ang = Math.toRadians(boss.yBodyRot + (level.random.nextBoolean() ? 95.0 : -95.0));
                double dist = 15.0 + level.random.nextDouble() * 4.0;
                double rx = boss.getX() - Math.sin(ang) * dist;
                double rz = boss.getZ() + Math.cos(ang) * dist;
                double ry = findGroundY(level, rx, groundRefY, rz);
                Vec3 riftPos = new Vec3(rx, ry, rz);
                sendDragonVfx(level, SpellVfxKind.DRAGON_STORM_SIGIL, riftPos, 0.0F,
                        0.8F, 1.8F, 3.2F, 0.0F, 0.0F, 4.0F, (byte) 1, 0xCC44FF, 0xFF6622);
                spawnPlaceholderAdd(level, riftPos, 2);
                boss.playSound(SoundEvents.PORTAL_TRIGGER, 1.8F, 0.72F);
            }
        }
    }

    /**
     * Continuous Back-Mob Pressure Spawner: keeps the dragon's back steadily populated with swooping Cinderwing Bats
     * and moving Volcanic Pyromancers throughout EVERY top phase (Spine, Stagger, Sky-Ride, Upright Vents) AND
     * harasses players who linger on his closed back — never waiting for rare one-off waves!
     */
    private void tickContinuousBackMobs(ServerLevel level) {
        if (!boss.combat().engaged() || boss.isDeadOrDying() || boss.combat().flightControlActive()) {
            return;
        }
        boolean topPhaseOpen = isSpineDowned() || isSkyRideActive() || uprightBackState == BACK_UPRIGHT_VENTS;
        if (!topPhaseOpen) {
            // Closed back: no adds are sent after riders who stayed up. Their hits already do nothing there, so they
            // are only reminded (throttled) to walk down the tail to the ground objectives.
            if (uprightBackState == BACK_CLOSED && level.getGameTime() % 40L == 0L) {
                Component hint = Component.translatable("mobs_ld.raid.molten_world_breaker.hint.closed_back")
                        .withStyle(ChatFormatting.GOLD);
                for (ServerPlayer sp : level.players()) {
                    if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                    if (sp.getY() >= boss.getY() + 8.5
                            && Math.hypot(sp.getX() - boss.getX(), sp.getZ() - boss.getZ()) <= 24.0) {
                        hud.hint(sp, hint);
                    }
                }
            }
            return;
        }
        if (--continuousBackMobCooldown > 0) {
            return;
        }
        pruneDeadShrinesAndAdds(level);
        int players = countActiveFighters(level);
        double backY = isSpineDowned() ? (boss.getY() + 6.4)
                : (isSkyRideActive() ? (boss.getY() + 7.2) : (boss.getY() + 13.4));
        int liveBackBats = 0;
        int liveBackPyros = 0;
        for (UUID id : summonedAdds) {
            Entity e = level.getEntity(id);
            if (e == null || !e.isAlive() || e.isRemoved()) continue;
            if (Math.hypot(e.getX() - boss.getX(), e.getZ() - boss.getZ()) <= 26.0 && e.getY() >= backY - 3.5) {
                if (e instanceof CinderBatEntity) liveBackBats++;
                else if (e instanceof EmberPyromancerEntity) liveBackPyros++;
            }
        }
        Vec3 spawnAnchor = new MobDeclaration.HitboxPart("cont_back", 0.5, backY - boss.getY() + 1.8, 0.0, 1.0F, 1.0F, 1.0F)
                .worldPos(boss.position(), boss.yBodyRot);

        if (isSkyRideActive()) {
            continuousBackMobCooldown = 140; // Every 7.0s steady swooping Cinderwing Bats in Sky-Ride!
            int targetBats = Math.min(6, 3 + players / 2);
            if (liveBackBats < targetBats) {
                spawnCinderBats(level, spawnAnchor.add(0.0, 2.0, 0.0), Math.min(2, targetBats - liveBackBats));
            }
        } else {
            continuousBackMobCooldown = 160; // Every 8.0s steady bats + moving back pyromancers (balanced, zero clutter!)
            int targetBats = Math.min(5, 2 + players / 2);
            int targetPyros = Math.min(5, 2 + players / 2);
            if (liveBackBats < targetBats) {
                spawnCinderBats(level, spawnAnchor.add(0.0, 1.8, 0.0), Math.min(2, targetBats - liveBackBats));
            }
            if (liveBackPyros < targetPyros) {
                spawnBackPyromancers(level, isSpineDowned(), Math.min(2, targetPyros - liveBackPyros));
                level.sendParticles(ParticleTypes.FLAME, spawnAnchor.x, spawnAnchor.y, spawnAnchor.z, 12, 2.2, 0.5, 2.2, 0.04);
            }
        }
    }

    /**
     * Anti-Fleeing / Anti-Kiting Farum Azula Storm Punishment: any fighter who runs past {@code 28} blocks from the
     * dragon during combat gets relentlessly hunted by fast, hard-to-dodge crimson storm lightning ({@code 0.50s}
     * windup!), Slowness II, and an inward storm pull back toward the arena!
     */
    private void tickAntiKitingStorm(ServerLevel level) {
        if (!boss.combat().engaged() || boss.isDeadOrDying() || isSpineDowned() || isSkyRideActive()
                || boss.combat().flightControlActive() || spawnIntroTicks > 0) {
            fleeStrikeWindup.clear();
            fleeStrikePendingPos.clear();
            return;
        }
        // Resolve active hard-to-dodge fleeing lightning windups!
        Iterator<Map.Entry<UUID, Integer>> wit = fleeStrikeWindup.entrySet().iterator();
        while (wit.hasNext()) {
            Map.Entry<UUID, Integer> entry = wit.next();
            int rem = entry.getValue() - 1;
            if (rem > 0) {
                entry.setValue(rem);
                continue;
            }
            UUID pid = entry.getKey();
            Vec3 strikeAt = fleeStrikePendingPos.remove(pid);
            wit.remove();
            if (strikeAt == null) continue;
            // Visual crimson-gold lightning bolt + thunder!
            LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
            if (bolt != null) {
                bolt.moveTo(strikeAt.x, strikeAt.y, strikeAt.z);
                bolt.setVisualOnly(true);
                level.addFreshEntity(bolt);
            }
            for (ServerPlayer sp : level.players()) {
                if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                if (Math.hypot(sp.getX() - strikeAt.x, sp.getZ() - strikeAt.z) <= FLEE_STRIKE_HIT_RADIUS
                        && Math.abs(sp.getY() - strikeAt.y) <= 5.0) {
                    double dist = Math.hypot(sp.getX() - boss.getX(), sp.getZ() - boss.getZ());
                    float dmg = dist > 38.0 ? 28.0F : 22.0F;
                    sp.hurt(level.damageSources().lightningBolt(), dmg);
                    sp.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 55, 1, false, false, true));
                    // Drag fleeing player firmly inward back toward the boss!
                    Vec3 inward = boss.position().subtract(sp.position());
                    double hLen = Math.max(0.2, Math.hypot(inward.x, inward.z));
                    sp.setDeltaMovement((inward.x / hLen) * 0.62, 0.28, (inward.z / hLen) * 0.62);
                    sp.hurtMarked = true;
                }
            }
        }

        // Scan fighters fleeing outside ANTI_FLEE_RADIUS (28 blocks)!
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
            UUID pid = sp.getUUID();
            double dist = Math.hypot(sp.getX() - boss.getX(), sp.getZ() - boss.getZ());
            if (dist <= ANTI_FLEE_RADIUS || dist > 112.0) {
                fleeStrikeTimers.remove(pid);
                continue;
            }
            if (fleeStrikeWindup.containsKey(pid)) {
                continue;
            }
            int t = fleeStrikeTimers.getOrDefault(pid, 40) - 1;
            if (t <= 0) {
                if (!tryClaimPlayerOverheadAttack(level, pid)) {
                    fleeStrikeTimers.put(pid, 20);
                    continue;
                }
                // 1.5 s dodge-rollable lightning lock, only for players who left the arena (past 44 blocks).
                fleeStrikePendingPos.put(pid, sp.position());
                fleeStrikeWindup.put(pid, FLEE_STRIKE_WINDUP_TICKS);
                fleeStrikeTimers.put(pid, 120);
                float windupSec = FLEE_STRIKE_WINDUP_TICKS / 20.0F;
                sendDragonVfx(level, SpellVfxKind.DRAGON_STORM_SIGIL, sp.position(), 0.0F,
                        windupSec, windupSec + 0.6F, (float) FLEE_STRIKE_VISUAL_RADIUS, 0.0F, 0.0F, 26.0F,
                        (byte) 1, 0xFF2800, 0xFFE066);
                hud.personal(sp, Component.translatable("mobs_ld.cue.molten_world_breaker.flee_smite")
                                .withStyle(ChatFormatting.RED),
                        Component.translatable("mobs_ld.raid.molten_world_breaker.head.return")
                                .withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
            } else {
                fleeStrikeTimers.put(pid, t);
            }
        }
    }

    /**
     * Upright Mounted Back Siege (Phases 2–5) + Interactive Dorsal Steam Pressure Valve + 8-Second Safe Tail Descent:
     * <ul>
     *   <li>When the dragon rises OR periodically in Phases 2–5, 2 <b>Dorsal Magma Vents</b> erupt on his upright
     *       standing back ({@code Y = 13.35..14.55}) for 28s: top-team players stay on his back or climb his tail to
     *       shatter them &amp; plug the interactive cyan Dorsal Pressure Valve while Cinderwing Bats &amp; back tremors
     *       pressure them — simultaneously while ground-team fights the dragon &amp; ground adds below!</li>
     *   <li>When all Dorsal Vents shatter or expire, they vanish and trigger an <b>8-second Safe Tail Descent</b>
     *       ({@code BACK_TAIL_DESCENT}) with downward tail arrows before upright molten scales superheat!</li>
     * </ul>
     */
    private void tickUprightBackSiege(ServerLevel level) {
        if (!boss.combat().engaged() || boss.isDeadOrDying() || isSpineDowned() || isSkyRideActive()
                || boss.combat().flightControlActive()) {
            if (isSpineDowned() || isSkyRideActive()) {
                clearDorsalVents();
                uprightBackState = BACK_CLOSED;
                uprightBackTicks = 0;
                tailDescentTicks = 0;
                dorsalValveTicks = 0;
            }
            return;
        }
        if (uprightBackState == BACK_UPRIGHT_VENTS) {
            syncNodes(level, UPRIGHT_VENT_SPECS, dorsalVentBroken, activeDorsalVents,
                    DragonArmorNodeEntity.Kind.DORSAL_VENT, dorsalVentMaxHp(), 11, ARMOR_BONE_NAMES);
            // Keep standing dorsal riders safely anchored during upright attacks/turns
            for (ServerPlayer sp : level.players()) {
                if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                double surf = ColossusSurfacePhysics.sampleWorldSurfaceY(boss, sp.getX(), sp.getZ());
                if (!Double.isNaN(surf) && sp.getY() >= surf - 2.2 && sp.getY() <= surf + 1.4) {
                    sp.resetFallDistance();
                }
            }
            // Interactive Dorsal Pressure Valve on his upright spine (plug for 2s to blast vents & empower top-team!)
            if (dorsalValveTicks > 0) {
                dorsalValveTicks--;
                dorsalValvePos = new MobDeclaration.HitboxPart("dorsal_valve", 0.4, 13.85, 0.0, 1.0F, 1.0F, 1.0F)
                        .worldPos(boss.position(), boss.yBodyRot);
                int inside = 0;
                List<ServerPlayer> pluggers = new ArrayList<>();
                for (ServerPlayer sp : level.players()) {
                    if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                    if (Math.hypot(sp.getX() - dorsalValvePos.x, sp.getZ() - dorsalValvePos.z) <= 3.6
                            && Math.abs(sp.getY() - dorsalValvePos.y) <= 3.2) {
                        inside++;
                        pluggers.add(sp);
                    }
                }
                if (inside > 0) {
                    dorsalValveCharge += Math.min(3, inside);
                } else if (dorsalValveCharge > 0) {
                    dorsalValveCharge--;
                }
                if (dorsalValveCharge >= 36) {
                    dorsalValveTicks = 0;
                    dorsalValveCharge = 0;
                    boss.playSound(SoundEvents.BEACON_POWER_SELECT, 3.2F, 1.40F);
                    for (ServerPlayer sp : pluggers) {
                        sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 180, 1, false, false, true));
                        sp.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 140, 1, false, false, true));
                        sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 140, 0, false, false, true));
                    }
                    for (DragonArmorNodeEntity vent : activeDorsalVents) {
                        if (vent != null && vent.isAlive()) {
                            vent.hurt(level.damageSources().magic(), vent.getMaxHealth() * 0.30F);
                        }
                    }
                }
            }
            // Active attacks aimed specifically at players riding his upright back!
            if (uprightBackHazardWindup > 0) {
                uprightBackHazardWindup--;
                if (uprightBackHazardWindup == 0) {
                    if (uprightBackHazardKind == 1) {
                        // Upright Back Tremor: crouching [Shift] grants Strength I; standing takes magma shock (ZERO flinging off!)
                        boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 3.4F, 0.50F);
                        for (ServerPlayer sp : level.players()) {
                            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                            double dy = sp.getY() - boss.getY();
                            if (Math.hypot(sp.getX() - boss.getX(), sp.getZ() - boss.getZ()) > 16.0 || dy < 10.5) continue;
                            if (sp.isShiftKeyDown()) {
                                sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 100, 0, false, false, true));
                            } else {
                                sp.hurt(level.damageSources().mobAttack(boss), 12.5F);
                                sp.igniteForSeconds(2.0F);
                            }
                        }
                    } else {
                        boss.playSound(SoundEvents.DEEPSLATE_BREAK, 2.8F, 0.58F);
                        for (ServerPlayer sp : level.players()) {
                            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                            // Strictly inside the 2.15-radius 3D erupting spike zone (<= 2.00) & tight vertical band (<= 3.0)!
                            if (Math.hypot(sp.getX() - uprightBackHazardPos.x, sp.getZ() - uprightBackHazardPos.z) <= 2.00
                                    && Math.abs(sp.getY() - uprightBackHazardPos.y) <= 3.0) {
                                sp.hurt(level.damageSources().mobAttack(boss), 14.0F);
                                sp.igniteForSeconds(2.0F);
                            }
                        }
                    }
                    uprightBackHazardCooldown = 115;
                }
            } else if (--uprightBackHazardCooldown <= 0) {
                List<ServerPlayer> topRiders = new ArrayList<>();
                for (ServerPlayer sp : level.players()) {
                    if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                    double dy = sp.getY() - boss.getY();
                    if (Math.hypot(sp.getX() - boss.getX(), sp.getZ() - boss.getZ()) <= 16.0 && dy >= 10.5) {
                        topRiders.add(sp);
                    }
                }
                if (topRiders.isEmpty()) {
                    uprightBackHazardCooldown = 35;
                } else if ((level.random.nextInt(3) == 0)) {
                    uprightBackHazardKind = 1;
                    uprightBackHazardWindup = 34; // 1.70s crouch warning!
                    Vec3 mid = new MobDeclaration.HitboxPart("tremor", 0.4, 14.6, 0.0, 1.0F, 1.0F, 1.0F)
                            .worldPos(boss.position(), boss.yBodyRot);
                    sendDragonVfx(level, SpellVfxKind.DRAGON_SEISMIC_RIPPLE, mid, boss.yBodyRot,
                            1.70F, 2.25F, 4.4F, 0.0F, 0.0F, 2.8F, (byte) 1, 0xFF6600, 0xFFE066);
                    boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 3.0F, 0.54F);
                    warnRiders(level, topRiders, "mobs_ld.raid.molten_world_breaker.head.crouch",
                            Component.translatable("mobs_ld.cue.molten_world_breaker.upright_tremor_warn")
                                    .withStyle(ChatFormatting.YELLOW));
                } else {
                    // Area-based alternating LEFT/RIGHT 3D Dorsal Spike strip on his standing back (clean dodge-roll zone!)
                    uprightBackHazardKind = 0;
                    uprightBackHazardWindup = 32; // 1.60s trembling 3D obsidian-magma spikes!
                    spineSplitRight = !spineSplitRight;
                    double sideR = spineSplitRight ? 2.15 : -2.15;
                    uprightBackHazardPos = new MobDeclaration.HitboxPart("up_spike", 0.4, 13.75, sideR, 1.0F, 1.0F, 1.0F)
                            .worldPos(boss.position(), boss.yBodyRot);
                    sendDragonVfx(level, SpellVfxKind.DRAGON_BACK_SPIKES, uprightBackHazardPos, boss.yBodyRot,
                            1.60F, 2.65F, 2.25F, 0.0F, 0.0F, 3.5F, (byte) 1, 0xFF4400, 0xFFE066);
                    boss.playSound(SoundEvents.STONE_BREAK, 2.4F, 0.56F);
                }
            }

            if (--uprightBackTicks <= 0) {
                beginTailDescentGrace(level, false);
            }
            return;
        }
        if (uprightBackState == BACK_TAIL_DESCENT) {
            if (--tailDescentTicks <= 0) {
                uprightBackState = BACK_CLOSED;
                // Nobody is thrown off: whoever stayed up simply deals no damage until they walk down the tail.
                warnRiders(level, backRiders(level), "mobs_ld.raid.molten_world_breaker.head.back_closed",
                        Component.translatable("mobs_ld.raid.molten_world_breaker.hint.closed_back")
                                .withStyle(ChatFormatting.GOLD));
            }
            return;
        }
        // Upright Dorsal Vents only open as an optional bonus when riders choose to stay on his back as he rises
        // from a collapse — never randomly while everyone is grounded 14 blocks below!
    }

    private void openUprightBackSiege(ServerLevel level, boolean liftingFromDowned) {
        for (int i = 0; i < dorsalVentBroken.length; i++) {
            dorsalVentBroken[i] = false;
        }
        clearDorsalVents();
        uprightBackState = BACK_UPRIGHT_VENTS;
        uprightBackTicks = UPRIGHT_BACK_WINDOW_TICKS;
        tailDescentTicks = 0;
        uprightBackHazardCooldown = 55;
        uprightBackHazardWindup = 0;
        if (liftingFromDowned) {
            liftRidersOntoStandingBack(level);
        }
        syncNodes(level, UPRIGHT_VENT_SPECS, dorsalVentBroken, activeDorsalVents,
                DragonArmorNodeEntity.Kind.DORSAL_VENT, dorsalVentMaxHp(), 11, ARMOR_BONE_NAMES);
        // Spawn an interactive cyan Dorsal Pressure Valve right between the 2 upright vents!
        dorsalValvePos = new MobDeclaration.HitboxPart("dorsal_valve", 0.4, 13.85, 0.0, 1.0F, 1.0F, 1.0F)
                .worldPos(boss.position(), boss.yBodyRot);
        dorsalValveTicks = 280;
        dorsalValveCharge = 0;
        sendDragonVfx(level, SpellVfxKind.DRAGON_CALDERA_ERUPT, dorsalValvePos, boss.yBodyRot,
                13.5F, 14.0F, 3.4F, 0.0F, 0.0F, 3.8F, (byte) 8, 0x3CEBFF, 0xA8FFCE);

        // Simultaneous Split-Raid Pressure: plenty of swooping Cinderwing Bats + moving Back Pyromancers atop his
        // standing back while Ground Pyromancers pressure teammates below!
        int players = countActiveFighters(level);
        Vec3 topPos = dorsalValvePos.add(0.0, 2.6, 0.0);
        spawnCinderBats(level, topPos, 3 + players);
        spawnBackPyromancers(level, false, 2 + players / 2);
        spawnZonePyromancers(level, boss.position().add(10.0, 0.2, 0.0), 2 + players / 2);

        boss.playSound(SoundEvents.BEACON_ACTIVATE, 3.2F, 1.15F);
    }

    private void liftRidersOntoStandingBack(ServerLevel level) {
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
            double dy = sp.getY() - boss.getY();
            double horiz = Math.hypot(sp.getX() - boss.getX(), sp.getZ() - boss.getZ());
            if (horiz <= 18.0 && dy >= 5.0 && dy <= 13.5) {
                double targetY = ColossusSurfacePhysics.sampleWorldSurfaceY(boss, sp.getX(), sp.getZ(), true);
                if (Double.isNaN(targetY)) {
                    targetY = boss.getY() + 14.6;
                }
                sp.teleportTo(sp.getX(), targetY + 0.15, sp.getZ());
                sp.resetFallDistance();
                sp.setOnGround(true);
            }
        }
    }

    private void beginTailDescentGrace(ServerLevel level, boolean brokenByPlayers) {
        clearDorsalVents();
        dorsalValveTicks = 0;
        dorsalValveCharge = 0;
        uprightBackHazardWindup = 0;
        uprightBackState = BACK_TAIL_DESCENT;
        tailDescentTicks = TAIL_DESCENT_GRACE_TICKS;
        raidWarning(level, "descend");
        boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 3.4F, 0.56F);
    }

    private void clearDorsalVents() { clearNodeArray(activeDorsalVents); }

    /**
     * Subtle, clean lava drips from shattered leg clamps &amp; spine wounds (zero noisy particle clouds!).
     */
    private void tickBleedingWounds(ServerLevel level) {
        if ((level.getGameTime() % 16L) != 0L) {
            return;
        }
        if (!isSpineDowned() && !isSkyRideActive()) {
            for (int i = 0; i < LEG_CLAMP_SPECS.size(); i++) {
                if (!clampBroken[i]) continue;
                Vec3 leg = LEG_CLAMP_SPECS.get(i).worldPos(boss.position(), boss.yBodyRot);
                level.sendParticles(ParticleTypes.DRIPPING_LAVA, leg.x, leg.y + 2.2, leg.z, 1, 0.5, 0.3, 0.5, 0.0);
            }
        }
        for (int i = 0; i < SPINE_PLATE_SPECS.size(); i++) {
            if (!plateBroken[i]) continue;
            MobDeclaration.HitboxPart sp = SPINE_PLATE_SPECS.get(i);
            double upY = isSpineDowned() ? sp.up() : (sp.up() + 4.8);
            Vec3 back = new MobDeclaration.HitboxPart("sp_bleed", sp.forward(), upY, 0.0, 1.0F, 1.0F, 1.0F)
                    .worldPos(boss.position(), boss.yBodyRot);
            level.sendParticles(ParticleTypes.DRIPPING_LAVA, back.x, back.y + 0.3, back.z, 1, 0.6, 0.2, 0.6, 0.0);
        }
    }

    /**
     * Interactive Co-op &amp; Arena Events across Phases 2–4:
     * <ul>
     *   <li><b>Co-op Meteor Soak Ring (Phases 2–4):</b> Marks 1 random player with a towering CYAN-GOLD rune ring
     *       (4.2s) — teammates rush IN to share the soak -> golden triumph burst + Strength II + 3% backlash to boss!</li>
     *   <li><b>Interactive Cooling Rune Valve (Phases 2–4):</b> Opens a glowing emerald volcanic vent on the arena
     *       floor (12s) — stand inside for 2.2s to trigger a Cooling Surge that freezes Phase 3/4 boss regeneration
     *       for 12s, grants Strength II + Haste II + Resistance I, and deals chilling thermal shock!</li>
     *   <li><b>Volatile Ember Tether (Phases 3–4, 2+ players):</b> Links 2 random players with a glowing fiery chain
     *       (4.5s) — move {@code >= 12} blocks apart to snap it cleanly for Speed II + sparks, or both explode!</li>
     * </ul>
     */
    private void tickCoopEvents(ServerLevel level, float hpRatio) {
        if (isSpineDowned() || isSkyRideActive() || !boss.combat().engaged()) {
            activeSoakTicks = 0;
            activeValveTicks = 0;
            valveChargeTicks = 0;
            activeTetherTicks = 0;
            activeEyeTicks = 0;
            return;
        }
        // Active Storm Eye Collapse ("Stay Close" anti-fleeing event): collapse within 20.5 blocks of the boss!
        if (activeEyeTicks > 0) {
            activeEyeTicks--;
            if (activeEyeTicks == 0) {
                resolveStormEyeCollapse(level);
            }
            return;
        }
        // Active Co-op Meteor Soak tick (rendered via crisp RPG dragon_soak_circle decal — zero dust ring spam!)
        if (activeSoakTicks > 0) {
            activeSoakTicks--;
            if (activeSoakTicks == 0) {
                resolveCoopSoak(level);
            }
            return;
        }
        // Active Interactive Cooling Rune Valve tick (rendered via crisp RPG decal — zero dust ring spam!)
        if (activeValveTicks > 0) {
            activeValveTicks--;
            int insideCount = 0;
            List<ServerPlayer> ventPlayers = new ArrayList<>();
            for (ServerPlayer sp : level.players()) {
                if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                if (Math.hypot(sp.getX() - valveCenter.x, sp.getZ() - valveCenter.z) <= 4.6
                        && Math.abs(sp.getY() - valveCenter.y) <= 3.5) {
                    insideCount++;
                    ventPlayers.add(sp);
                }
            }
            if (insideCount > 0) {
                valveChargeTicks += Math.min(3, insideCount);
            } else if (valveChargeTicks > 0) {
                valveChargeTicks--;
            }
            if (valveChargeTicks >= COOP_VALVE_CHARGE_TICKS) {
                resolveCoolingValve(level, ventPlayers);
                activeValveTicks = 0;
                valveChargeTicks = 0;
            }
            return;
        }
        // Active Volatile Ember Tether tick
        if (activeTetherTicks > 0) {
            activeTetherTicks--;
            ServerPlayer a = tetherPlayerA != null && level.getEntity(tetherPlayerA) instanceof ServerPlayer pa
                    && pa.isAlive() ? pa : null;
            ServerPlayer b = tetherPlayerB != null && level.getEntity(tetherPlayerB) instanceof ServerPlayer pb
                    && pb.isAlive() ? pb : null;
            if (a == null || b == null) {
                activeTetherTicks = 0;
                return;
            }
            double dist = a.position().distanceTo(b.position());
            if (dist >= 12.0) {
                // Cleanly snapped the fiery tether! Reward both players!
                activeTetherTicks = 0;
                Vec3 mid = a.position().lerp(b.position(), 0.5).add(0.0, 1.2, 0.0);
                level.sendParticles(ParticleTypes.END_ROD, mid.x, mid.y, mid.z, 26, 1.8, 0.8, 1.8, 0.14);
                boss.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 2.2F, 1.45F);
                a.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 120, 1, false, false, true));
                b.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 120, 1, false, false, true));
                return;
            }
            if ((activeTetherTicks & 1) == 0) {
                Vec3 p0 = a.position().add(0.0, 1.1, 0.0);
                Vec3 p1 = b.position().add(0.0, 1.1, 0.0);
                for (int i = 0; i <= 14; i++) {
                    Vec3 p = p0.lerp(p1, i / 14.0);
                    level.sendParticles(i % 3 == 0 ? ParticleTypes.FLAME : TETHER_EMBER,
                            p.x, p.y, p.z, 1, 0.08, 0.08, 0.08, 0.01);
                }
            }
            if (activeTetherTicks == 0) {
                for (ServerPlayer sp : List.of(a, b)) {
                    sp.hurt(level.damageSources().mobAttack(boss), 16.0F);
                    sp.igniteForSeconds(2.0F);
                    level.sendParticles(ParticleTypes.LAVA, sp.getX(), sp.getY() + 1.0, sp.getZ(), 18, 1.2, 0.8, 1.2, 0.14);
                }
                boss.playSound(SoundEvents.GENERIC_EXPLODE.value(), 2.4F, 0.72F);
            }
            return;
        }

        // Launch arena-wide interactive events across ALL 5 phases with zero visual overlap!
        // While Phase 3/4 Shrines regenerate the boss, ONLY the interactive Cooling Rune Valve may spawn to help counter regen!
        boolean regenValveOnly = hasActiveShrines() && isRegenActive();
        if (activeNodeEventSlot >= 0 || (hasActiveShrines() && !regenValveOnly)
                || boss.combat().inAbility() || !boss.combat().globalReady()
                || boss.combat().flightControlActive()) {
            return;
        }
        if (--coopEventCooldown > 0) {
            return;
        }
        List<ServerPlayer> fighters = new ArrayList<>();
        boolean anyFleeing = false;
        for (ServerPlayer sp : level.players()) {
            if (sp.isAlive() && !sp.isSpectator() && !sp.isCreative()
                    && sp.distanceToSqr(boss) <= 84.0 * 84.0) {
                fighters.add(sp);
                if (Math.hypot(sp.getX() - boss.getX(), sp.getZ() - boss.getZ()) > 23.0) {
                    anyFleeing = true;
                }
            }
        }
        if (fighters.isEmpty()) {
            coopEventCooldown = 60;
            return;
        }
        // In Phase 1 (Leg Clamps / Wounded Legs), fire the "Storm Eye Collapse" event to keep the raid fighting close!
        if (stage == STAGE_SHACKLES || stage == STAGE_WOUNDED_LEGS) {
            if (!anyFleeing && level.random.nextFloat() < 0.35F) {
                coopEventCooldown = 140;
                return;
            }
            coopEventCooldown = 480;
            startStormEyeEvent(level);
            return;
        }
        coopEventCooldown = 500; // Clean 25s spacing between spotlight co-op raid events!
        boss.combat().delayGlobalCooldown(24);
        int pick = regenValveOnly ? 1 : (anyFleeing ? 3 : (coopEventIndex++ % 4));
        if (pick == 2 && (fighters.size() < 2 || hpRatio > PHASE3_THRESHOLD + 0.05F)) {
            pick = 3;
        }
        if (pick == 3) {
            startStormEyeEvent(level);
        } else if (pick == 2) {
            int ia = level.random.nextInt(fighters.size());
            int ib = (ia + 1 + level.random.nextInt(fighters.size() - 1)) % fighters.size();
            ServerPlayer pa = fighters.get(ia);
            ServerPlayer pb = fighters.get(ib);
            tetherPlayerA = pa.getUUID();
            tetherPlayerB = pb.getUUID();
            activeTetherTicks = COOP_TETHER_TICKS; // 4.5s to run >= 12 blocks apart!
            boss.playSound(SoundEvents.CHAIN_BREAK, 2.8F, 0.65F);
            // Only the chained pair needs to act; tell them by name, mid-screen.
            hud.personal(pa, Component.translatable("mobs_ld.cue.molten_world_breaker.event_coop_tether")
                            .withStyle(ChatFormatting.GOLD),
                    Component.translatable("mobs_ld.raid.molten_world_breaker.head.tether", pb.getName())
                            .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
            hud.personal(pb, Component.translatable("mobs_ld.cue.molten_world_breaker.event_coop_tether")
                            .withStyle(ChatFormatting.GOLD),
                    Component.translatable("mobs_ld.raid.molten_world_breaker.head.tether", pa.getName())
                            .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        } else if (pick == 1) {
            double ang = Math.toRadians(boss.yBodyRot + (level.random.nextBoolean() ? 65.0 : -65.0));
            double dist = 17.0 + level.random.nextDouble() * 5.0;
            double vx = boss.getX() - Math.sin(ang) * dist;
            double vz = boss.getZ() + Math.cos(ang) * dist;
            double vy = findGroundY(level, vx, boss.getY(), vz);
            valveCenter = new Vec3(vx, vy, vz);
            activeValveTicks = COOP_VALVE_TICKS; // 12s window to step in & channel for 2.2s!
            valveChargeTicks = 0;
            sendDragonVfx(level, SpellVfxKind.DRAGON_CALDERA_ERUPT, valveCenter, 0.0F,
                    11.5F, 12.0F, 4.4F, 0.0F, 0.0F, 4.0F, (byte) 8, 0x2EE888, 0xA8FFCE);
            boss.playSound(SoundEvents.BEACON_ACTIVATE, 3.0F, 1.45F);
        } else {
            ServerPlayer picked = fighters.get(level.random.nextInt(fighters.size()));
            soakTargetId = picked.getUUID();
            soakCenter = picked.position();
            activeSoakTicks = COOP_SOAK_TICKS; // 4.2s to rush into the cyan-gold RPG soak rune!
            sendDragonVfx(level, SpellVfxKind.DRAGON_CALDERA_ERUPT, soakCenter, 0.0F,
                    4.2F, 4.8F, 4.8F, 0.0F, 0.0F, 4.2F, (byte) 8, 0x3CEBFF, 0xFFE066);
            boss.playSound(SoundEvents.BEACON_ACTIVATE, 3.0F, 1.25F);
            hud.personal(picked, Component.translatable("mobs_ld.raid.molten_world_breaker.hint.soak_target")
                            .withStyle(ChatFormatting.AQUA),
                    Component.translatable("mobs_ld.raid.molten_world_breaker.head.soak")
                            .withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
        }
    }

    private void startStormEyeEvent(ServerLevel level) {
        // 5 s to gather inside the glowing 20-block Storm Eye around the dragon (reachable from the arena edge).
        activeEyeTicks = STORM_EYE_WINDUP_TICKS;
        float windupSec = STORM_EYE_WINDUP_TICKS / 20.0F;
        sendDragonVfx(level, SpellVfxKind.DRAGON_CALDERA_ERUPT, boss.position(), 0.0F,
                windupSec, windupSec + 0.6F, (float) STORM_EYE_SAFE_RADIUS, 0.0F, 0.0F, 6.0F, (byte) 8,
                0x3CEBFF, 0xFFE066);
        boss.playSound(SoundEvents.LIGHTNING_BOLT_THUNDER, 4.0F, 0.62F);
        boss.playSound(SoundEvents.BEACON_ACTIVATE, 3.2F, 1.30F);
        raidWarning(level, "storm_eye");
    }

    private void resolveStormEyeCollapse(ServerLevel level) {
        boss.playSound(SoundEvents.LIGHTNING_BOLT_IMPACT, 4.2F, 0.58F);
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
            double dist = Math.hypot(sp.getX() - boss.getX(), sp.getZ() - boss.getZ());
            if (dist > 112.0) continue;
            if (dist <= STORM_EYE_SAFE_RADIUS) {
                sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 120, 0, false, false, true));
                sp.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 120, 0, false, false, true));
            } else {
                // Outside the Storm Eye: blasted by Farum Azula lightning & hurled back toward the dragon!
                sendDragonVfx(level, SpellVfxKind.DRAGON_STORM_SIGIL, sp.position(), 0.0F,
                        0.05F, 0.85F, 3.8F, 0.0F, 0.0F, 28.0F, (byte) 1, 0xFF2800, 0xFFE066);
                LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
                if (bolt != null) {
                    bolt.moveTo(sp.getX(), sp.getY(), sp.getZ());
                    bolt.setVisualOnly(true);
                    level.addFreshEntity(bolt);
                }
                sp.hurt(level.damageSources().lightningBolt(), 26.0F);
                sp.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 1, false, false, true));
                Vec3 inward = boss.position().subtract(sp.position());
                double hLen = Math.max(0.2, Math.hypot(inward.x, inward.z));
                sp.setDeltaMovement((inward.x / hLen) * 0.92, 0.36, (inward.z / hLen) * 0.92);
                sp.hurtMarked = true;
            }
        }
    }

    private void resolveCoolingValve(ServerLevel level, List<ServerPlayer> activators) {
        regenPausedTicks = 240; // Freeze Phase 3 & 4 boss & conduit regeneration for 12 seconds!
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, valveCenter.x, valveCenter.y + 1.4, valveCenter.z, 48, 3.2, 2.2, 3.2, 0.16);
        level.sendParticles(ParticleTypes.CLOUD, valveCenter.x, valveCenter.y + 2.0, valveCenter.z, 36, 3.6, 2.0, 3.6, 0.10);
        level.sendParticles(ParticleTypes.END_ROD, boss.getX(), boss.getY() + 6.5, boss.getZ(), 40, 5.5, 3.0, 5.5, 0.12);
        boss.playSound(SoundEvents.BEACON_POWER_SELECT, 3.4F, 1.45F);
        boss.playSound(SoundEvents.LAVA_EXTINGUISH, 3.2F, 0.65F);
        for (ServerPlayer sp : level.players()) {
            if (sp.isAlive() && !sp.isSpectator() && !sp.isCreative()
                    && sp.distanceToSqr(boss) <= 72.0 * 72.0) {
                sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 200, 1, false, false, true));
                sp.addEffect(new MobEffectInstance(MobEffects.DIG_SPEED, 200, 1, false, false, true));
                if (activators.contains(sp)) {
                    sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 200, 0, false, false, true));
                }
            }
        }
        if (stage == STAGE_EXPOSED || stage == STAGE_HEART_FINALE) {
            float floor = stage == STAGE_EXPOSED ? boss.getMaxHealth() * (playerDamageFloor() + 0.01F) : 1.0F;
            boss.applyScriptedEncounterHealth(Math.min(boss.getHealth(),
                    Math.max(floor, boss.getHealth() - boss.getMaxHealth() * 0.025F)));
        }
    }

    /**
     * Balanced percentage-based Shrine Regeneration across ALL phases while any Shrine / Obelisk stands alive
     * ({@code +0.35%} max HP per live Shrine per second — e.g. 2 Shrines = {@code 0.70%/s}, 3 Shrines = {@code 1.05%/s}),
     * while both the dragon and ALL of his armor elements are 100% immune until Shrines are broken!
     */
    private void tickPhaseRegeneration(ServerLevel level, float hpRatio) {
        if (!boss.combat().engaged() || boss.isDeadOrDying() || !isRegenActive()) {
            return;
        }
        long now = level.getGameTime();
        if ((now % 20L) != 0L) {
            return;
        }
        int liveShrines = countLiveShrines();
        if (liveShrines <= 0) {
            return;
        }
        float maxHp = boss.getMaxHealth();
        float pctHeal = shrineRegenPerSecond(maxHp, liveShrines);
        float cap = stage == STAGE_SHACKLES ? maxHp
                : (stage == STAGE_HEART_FINALE ? maxHp * (HEART_THRESHOLD + 0.06F)
                : (stage == STAGE_CORE ? maxHp * (PHASE4_CORE_THRESHOLD + 0.06F)
                : (hpRatio <= PHASE3_THRESHOLD + 0.02F ? maxHp * (PHASE3_THRESHOLD + 0.10F) : maxHp * (PHASE2_THRESHOLD + 0.06F))));
        if (boss.getHealth() < cap) {
            boss.applyScriptedEncounterHealth(Math.min(cap, boss.getHealth() + pctHeal));
        }
        if (stage == STAGE_CORE) {
            float conduitHeal = chestConduitMaxHp() * (0.006F * liveShrines);
            for (DragonArmorNodeEntity conduit : activeConduits) {
                if (conduit != null && conduit.isAlive() && !conduit.isRemoved()) {
                    conduit.heal(conduitHeal);
                }
            }
        }
    }

    /** Heavy ground-impact / takeoff / landing dust &amp; stone-debris shockwave ring beneath the colossus! */
    public void emitGroundDustBurst(ServerLevel level, double radius, int count) {
        BlockPos under = BlockPos.containing(boss.getX(), boss.getY() - 0.5, boss.getZ());
        var groundState = level.getBlockState(under);
        if (groundState.isAir()) {
            groundState = Blocks.BASALT.defaultBlockState();
        }
        BlockParticleOption debris = new BlockParticleOption(ParticleTypes.BLOCK, groundState);
        double gy = findGroundY(level, boss.getX(), boss.getY(), boss.getZ());
        for (int i = 0; i < count; i++) {
            double ang = (Math.PI * 2.0 * i) / Math.max(1, count) + level.random.nextDouble() * 0.15;
            double r = radius * (0.35 + level.random.nextDouble() * 0.70);
            double px = boss.getX() + Math.cos(ang) * r;
            double pz = boss.getZ() + Math.sin(ang) * r;
            level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, px, gy + 0.35, pz, 1, 0.35, 0.25, 0.35, 0.06);
            if ((i & 1) == 0) {
                level.sendParticles(debris, px, gy + 0.55, pz, 2, 0.45, 0.55, 0.45, 0.18);
            }
        }
        level.sendParticles(ParticleTypes.CLOUD, boss.getX(), gy + 0.6, boss.getZ(),
                Math.max(12, count / 2), radius * 0.55, 0.45, radius * 0.55, 0.09);
    }

    /**
     * Phase 1 Sky-Ride Set-Piece: breaking the 1st Spine Plate triggers a smooth aerial lift (18 blocks up)
     * carrying riders ALREADY standing on his solid continuous-height {@link ColossusClimbableBody#WORLD_BREAKER_SKY_DECK}
     * while two Wing-Pin Locks ({@code armor_wing_pin_r/l}) ignite on both wings!
     * ZERO flight/Slow-Falling buffs, ZERO tossing ground players up, ZERO rescue teleports — if a player falls off,
     * they wait on the ground until he lands!
     */
    private void enterSkyRideStage(ServerLevel level) {
        boss.combat().cancelRunningAbility();
        stage = STAGE_SKY_RIDE;
        skyRideTicks = SKY_RIDE_TICKS;
        skyRideWon = false;
        skyRideDescending = false;
        skyGroundY = boss.getY();
        transitionLockTicks = 0;
        activeNodeEventSlot = -1;
        turnActiveTicks = 0;
        lockedSpineYaw = boss.yBodyRot;
        for (int i = 0; i < wingPinBroken.length; i++) {
            wingPinBroken[i] = false;
        }
        boss.setEncounterStage(STAGE_SKY_RIDE);
        boss.stopAction();
        boss.setNoGravity(true);
        boss.setDeltaMovement(Vec3.ZERO);
        clearPlates();
        // Seamless continuous-height 66-tile solid deck (spine + both full wings + tail) — riders stay right on his back!
        ColossusClimbableBody.WORLD_BREAKER_SKY_DECK.syncStaticTiles(level, boss, walkablePlatforms);
        syncNodes(level, WING_PIN_SPECS, wingPinBroken, activeWingPins,
                DragonArmorNodeEntity.Kind.WING_PIN, wingPinMaxHp(), 9, ARMOR_BONE_NAMES);

        emitGroundDustBurst(level, 15.5, 44);
        groundSigilCooldown = 75;
        groundSigilWindup = 0;
        groundHazardCooldown = 55;
        groundHazardWindup = 0;
        groundHazardSpots.clear();
        groundRiftCooldown = 180;
        // Summon swooping Cinderwing Bats atop his wings AND ground flank guards for teammates below!
        int skyFighters = countActiveFighters(level);
        spawnCinderBats(level, boss.position().add(0.0, 11.5, 0.0), 4 + skyFighters);
        Vec3 skyGroundFlank = new MobDeclaration.HitboxPart("sky_ground_flank", 0.0, 0.2, 13.0, 1.0F, 1.0F, 1.0F)
                .worldPos(new Vec3(boss.getX(), skyGroundY, boss.getZ()), boss.yBodyRot);
        spawnZonePyromancers(level, skyGroundFlank, 2 + skyFighters / 2);
        boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 4.2F, 0.48F);
        boss.playSound(SoundEvents.ENDER_DRAGON_FLAP, 4.0F, 0.52F);
        raidWarning(level, "sky_ride");
    }

    private void tickSkyRide(ServerLevel level) {
        boss.setNoGravity(true);
        boss.setDeltaMovement(Vec3.ZERO);
        double targetY = skyRideDescending ? skyGroundY : (skyGroundY + SKY_RIDE_ALTITUDE);
        double curY = boss.getY();
        // NOTE: Continuous client+server riding physics is handled deterministically by ColossusSurfacePhysics inside
        // Entity.move() — ZERO 20Hz server teleportTo resets, ZERO invisible-block rubberbanding!
        if (!skyRideDescending) {
            if (curY < targetY - 0.05) {
                double dy = Math.min(0.28, targetY - curY);
                boss.setPos(boss.getX(), curY + dy, boss.getZ());
            }
            // Every tick of the ride, not only the climb: the server must know who stands on him, so a rider who
            // steps off the wing lands without fall damage.
            keepServerRidersSafe(level);
            if ((level.getGameTime() % 20L) == 0L) {
                boss.playSound(SoundEvents.ENDER_DRAGON_FLAP, 3.2F, 0.56F);
            }
            if (skyRideTicks > 0) {
                skyRideTicks--;
                if (skyRideTicks == 0) {
                    skyRideWon = false;
                    skyRideDescending = true;
                    clearWingPins();
                    boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 4.0F, 0.45F);
                }
            }
        } else {
            double step = Math.min(skyRideWon ? 0.78 : 0.48, Math.max(0.0, curY - skyGroundY));
            if (step > 0.05) {
                boss.setPos(boss.getX(), curY - step, boss.getZ());
                keepServerRidersSafe(level);
            } else {
                boss.setPos(boss.getX(), skyGroundY, boss.getZ());
                finishSkyRide(level, skyRideWon);
            }
        }
    }

    private void keepServerRidersSafe(ServerLevel level) {
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
            double surf = ColossusSurfacePhysics.sampleWorldSurfaceY(boss, sp.getX(), sp.getZ());
            if (!Double.isNaN(surf) && sp.getY() >= surf - 2.6 && sp.getY() <= surf + 1.4) {
                sp.resetFallDistance();
                sp.setOnGround(true);
                ColossusSurfacePhysics.markSupported(sp);
            }
        }
    }

    private void finishSkyRide(ServerLevel level, boolean won) {
        boss.setNoGravity(false);
        clearWingPins();
        emitGroundDustBurst(level, won ? 18.0 : 15.0, won ? 64 : 44);
        boss.playSound(SoundEvents.GENERIC_EXPLODE.value(), 4.0F, 0.42F);
        if (won) {
            float maxHp = boss.getMaxHealth();
            float floor = maxHp * (PHASE2_THRESHOLD + 0.02F);
            boss.applyScriptedEncounterHealth(Math.max(floor, boss.getHealth() - maxHp * 0.045F));
            // Empower riders who stayed on his back and shattered both Wing-Pins (no artificial teleporting or tossing!).
            for (ServerPlayer sp : level.players()) {
                if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                double horiz = Math.hypot(sp.getX() - boss.getX(), sp.getZ() - boss.getZ());
                if (horiz <= 26.0 && sp.getY() >= skyGroundY + 4.5) {
                    sp.resetFallDistance();
                    sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 240, 1, false, false, true));
                    sp.addEffect(new MobEffectInstance(MobEffects.DIG_SPEED, 240, 1, false, false, true));
                }
            }
            // Crashes down cleanly into STAGE_SPINE with a fresh 40s window to finish the remaining Spine Plates!
            stage = STAGE_SPINE;
            spineTimerTicks = SPINE_WINDOW_TICKS;
            transitionLockTicks = 24;
            activeNodeEventSlot = -1;
            nextNodeEventAt = level.getGameTime() + 100;
            boss.setEncounterStage(STAGE_SPINE);
            boss.playAction("spine_collapse", 1.0);
            ColossusClimbableBody.WORLD_BREAKER_SPINE.syncStaticTiles(level, boss, walkablePlatforms);
            syncNodes(level, SPINE_PLATE_SPECS, plateBroken, activePlates,
                    DragonArmorNodeEntity.Kind.SPINE_PLATE, spinePlateMaxHp(), 4, ARMOR_BONE_NAMES);
        } else {
            // Timed out without breaking Wing-Pins: touch down UPRIGHT with "land" (NEVER belly-collapse / spine_rise!)
            enterWoundedLegsStage(level, true);
        }
    }

    private void resolveCoopSoak(ServerLevel level) {
        List<ServerPlayer> allFighters = new ArrayList<>();
        List<ServerPlayer> inside = new ArrayList<>();
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
            if (sp.distanceToSqr(boss) <= 84.0 * 84.0) {
                allFighters.add(sp);
                if (Math.hypot(sp.getX() - soakCenter.x, sp.getZ() - soakCenter.z) <= COOP_SOAK_RADIUS + 0.2
                        && Math.abs(sp.getY() - soakCenter.y) <= 4.5) {
                    inside.add(sp);
                }
            }
        }
        int needed = Math.min(2, Math.max(1, allFighters.size()));
        if (inside.size() >= needed) {
            level.sendParticles(ParticleTypes.END_ROD, soakCenter.x, soakCenter.y + 1.4, soakCenter.z, 44, 2.8, 1.8, 2.8, 0.14);
            boss.playSound(SoundEvents.BEACON_POWER_SELECT, 3.0F, 1.35F);
            for (ServerPlayer sp : inside) {
                sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 160, 1, false, false, true));
                sp.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 120, 1, false, false, true));
            }
            if (stage == STAGE_EXPOSED || stage == STAGE_HEART_FINALE) {
                float floor = stage == STAGE_EXPOSED ? boss.getMaxHealth() * (playerDamageFloor() + 0.01F) : 1.0F;
                boss.applyScriptedEncounterHealth(Math.min(boss.getHealth(),
                        Math.max(floor, boss.getHealth() - boss.getMaxHealth() * 0.03F)));
            }
        } else {
            level.sendParticles(ParticleTypes.LAVA, soakCenter.x, soakCenter.y + 1.2, soakCenter.z, 32, 2.8, 1.4, 2.8, 0.18);
            level.sendParticles(ParticleTypes.FLAME, soakCenter.x, soakCenter.y + 1.0, soakCenter.z, 48, 3.6, 1.0, 3.6, 0.14);
            boss.playSound(SoundEvents.GENERIC_EXPLODE.value(), 3.2F, 0.62F);
            for (ServerPlayer sp : allFighters) {
                // The failed meteor lands exactly on its drawn circle, never wider.
                if (Math.hypot(sp.getX() - soakCenter.x, sp.getZ() - soakCenter.z) <= COOP_SOAK_RADIUS
                        && Math.abs(sp.getY() - soakCenter.y) <= 4.5) {
                    sp.hurt(level.damageSources().mobAttack(boss), 17.5F);
                    sp.igniteForSeconds(2.5F);
                }
            }
        }
    }

    public int countLiveAddsNear(ServerLevel level, Vec3 pos, double radius) {
        int count = 0;
        double r2 = radius * radius;
        for (UUID id : summonedAdds) {
            Entity e = level.getEntity(id);
            if (e != null && e.isAlive() && !e.isRemoved() && e.position().distanceToSqr(pos) <= r2) {
                count++;
            }
        }
        return count;
    }

    /**
     * Priority Encounter Director hook invoked by {@link net.ledok.mobs_ld.mob.combat.CombatGoal} RIGHT BEFORE
     * {@code MobCombat.tryStartAbility()}:
     * <ol>
     *   <li><b>Smooth Monumental Pivot Turn:</b> When the target circles {@code >= 48°} off his nose and he isn't
     *       busy, initiates a silky S-curve eased 2.20s ({@code turn_left}/{@code turn_right}) 2-step turn!</li>
     *   <li><b>Strict Proximity-Only Leg Stomps:</b> Scans all 4 paws ({@code LEG_CLAMP_SPECS}) for live players
     *       actually running near that specific paw ({@code <= 7.4} blocks) and hoists THAT exact leg — NEVER
     *       stomping randomly into empty air!</li>
     * </ol>
     *
     * @return {@code true} if a smooth turn or targeted leg stomp took control this tick
     */
    public boolean tryStartPriorityReactiveAction(ServerLevel level) {
        if (isSpineDowned() || isSkyRideActive() || transitionLockTicks > 0 || turnActiveTicks > 0
                || !boss.combat().engaged() || boss.combat().busy() || boss.combat().recovering()
                || boss.combat().flightControlActive()) {
            return false;
        }
        // 1) Reactive 360-degree directional defense BEFORE pivot turning so EVERY side of the dragon punishes players
        //    with bespoke full-body animations (back skyward meteors, underbelly breath, right/left wing sweep + breath,
        //    triple tail thrash, proximity leg stomps, and paced anti-archer counter)!
        if (boss.combat().globalReady() && activeNodeEventSlot < 0) {
            var behaviour = boss.combat().behaviour();
            if (behaviour != null) {
                double rad = Math.toRadians(boss.yBodyRot);
                double sin = Math.sin(rad);
                double cos = Math.cos(rad);
                boolean bellyCamper = false;
                boolean backRider = false;
                int rightFlankCount = 0;
                int leftFlankCount = 0;
                int rearCount = 0;
                ServerPlayer rightTarget = null;
                ServerPlayer leftTarget = null;
                ServerPlayer rearTarget = null;
                ServerPlayer backTarget = null;
                for (ServerPlayer sp : level.players()) {
                    if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                    double dx = sp.getX() - boss.getX();
                    double dz = sp.getZ() - boss.getZ();
                    double horiz = Math.hypot(dx, dz);
                    double dy = sp.getY() - boss.getY();
                    if (horiz > 30.0) continue;
                    if (dy >= 10.5 && dy <= 18.5 && horiz <= 18.0) {
                        backRider = true;
                        if (backTarget == null) backTarget = sp;
                        continue;
                    }
                    if (dy > 6.8 || dy < -3.5) continue;
                    if (horiz <= BELLY_CAMP_RADIUS) {
                        bellyCamper = true;
                    }
                    // Exact inverse of HitboxPart.worldPos: forward = (-sin, cos), right = (-cos, -sin)
                    double localFwd = dx * (-sin) + dz * cos;
                    double localRight = dx * (-cos) + dz * (-sin);
                    if (localRight >= 5.2 && localRight <= 24.0 && Math.abs(localFwd) <= 16.0) {
                        rightFlankCount++;
                        if (rightTarget == null) rightTarget = sp;
                    } else if (localRight <= -5.2 && localRight >= -24.0 && Math.abs(localFwd) <= 16.0) {
                        leftFlankCount++;
                        if (leftTarget == null) leftTarget = sp;
                    }
                    if (localFwd <= -5.5 && localFwd >= -26.0 && Math.abs(localRight) <= 15.0) {
                        rearCount++;
                        if (rearTarget == null) rearTarget = sp;
                    }
                }

                // 1a) Standing Back Riders -> Skyward Meteor Breath (cranes neck straight up, rains meteors onto back!)
                if (backRider && skywardBackBreathCooldown <= 0
                        && boss.combat().isGroupReady("sky_barrage") && canStartDragonOverhead(level)) {
                    var skyBreath = behaviour.abilities().get("skyward_back_meteor_breath");
                    if (skyBreath != null) {
                        skywardBackBreathCooldown = 320;
                        boss.combat().start("skyward_back_meteor_breath", skyBreath,
                                backTarget != null ? backTarget : boss.getTarget());
                        return true;
                    }
                }
                // 1b) Anti-Belly-Camping Counter: wide head-under-belly flame torch vs molten belly blast!
                if (bellyCamper && bellyMeltdownCooldown <= 0) {
                    String bellyAb = bellyToggle ? "underbelly_meltdown" : "underbelly_head_torch";
                    bellyToggle = !bellyToggle;
                    var picked = behaviour.abilities().get(bellyAb);
                    if (picked == null) {
                        picked = behaviour.abilities().get("underbelly_meltdown");
                        bellyAb = "underbelly_meltdown";
                    }
                    if (picked != null) {
                        bellyMeltdownCooldown = 80;
                        boss.combat().start(bellyAb, picked, boss.getTarget());
                        return true;
                    }
                }
                // 1c) Right / Left Flank Wing Sweep -> Turn & Side Flame Breath!
                if (flankCounterCooldown <= 0 && (rightFlankCount > 0 || leftFlankCount > 0)) {
                    boolean hitRight = rightFlankCount > leftFlankCount
                            || (rightFlankCount == leftFlankCount && level.random.nextBoolean());
                    String flankAb = hitRight ? "right_wing_sweep_breath" : "left_wing_sweep_breath";
                    var picked = behaviour.abilities().get(flankAb);
                    if (picked != null) {
                        flankCounterCooldown = 90;
                        LivingEntity flankTarget = hitRight ? rightTarget : leftTarget;
                        boss.combat().start(flankAb, picked, flankTarget != null ? flankTarget : boss.getTarget());
                        return true;
                    }
                }
                // 1d) Rear Tail Cluster -> 3-Hit Animated Triple Tail Thrash Combo!
                if (rearCount > 0 && rearTailCooldown <= 0) {
                    var tailCombo = behaviour.abilities().get("triple_tail_thrash");
                    if (tailCombo != null) {
                        rearTailCooldown = 85;
                        boss.combat().start("triple_tail_thrash", tailCombo,
                                rearTarget != null ? rearTarget : boss.getTarget());
                        return true;
                    }
                }
                // 1e) Strict proximity-driven single-leg stomp: ONLY stomps a leg when players are actually near THAT paw!
                if (reactiveStompCooldown <= 0) {
                    int[] pawCounts = new int[4];
                    int bestCount = 0;
                    for (int i = 0; i < 4; i++) {
                        Vec3 foot = LEG_CLAMP_SPECS.get(i).worldPos(boss.position(), boss.yBodyRot);
                        int c = 0;
                        for (ServerPlayer sp : level.players()) {
                            if (sp.isAlive() && !sp.isSpectator() && !sp.isCreative()
                                    && Math.hypot(sp.getX() - foot.x, sp.getZ() - foot.z) <= LEG_STOMP_PROXIMITY_RADIUS
                                    && Math.abs(sp.getY() - foot.y) <= 4.2) {
                                c++;
                            }
                        }
                        pawCounts[i] = c;
                        if (c > bestCount) {
                            bestCount = c;
                        }
                    }
                    if (bestCount > 0) {
                        int chosenSlot;
                        if (lastAttackedLegSlot >= 0 && lastAttackedLegSlot < 4 && pawCounts[lastAttackedLegSlot] > 0) {
                            chosenSlot = lastAttackedLegSlot;
                        } else {
                            List<Integer> tied = new ArrayList<>(4);
                            for (int i = 0; i < 4; i++) {
                                if (pawCounts[i] == bestCount) {
                                    tied.add(i);
                                }
                            }
                            chosenSlot = tied.get(level.random.nextInt(tied.size()));
                        }
                        String abilityName = SINGLE_LEG_STOMP_ABILITIES.get(chosenSlot);
                        var ability = behaviour.abilities().get(abilityName);
                        if (ability != null) {
                            lastAttackedLegSlot = -1;
                            reactiveStompCooldown = 65;
                            boss.combat().start(abilityName, ability, boss.getTarget());
                            return true;
                        }
                    } else {
                        lastAttackedLegSlot = -1;
                        reactiveStompCooldown = 10;
                    }
                }
                // 1f) Rare Anti-Archer Counter (17s cooldown & >= 26 blocks away; respects shared sky_barrage & 5.5s player overhead cap!)
                if (archerCounterCooldown <= 0 && boss.combat().isGroupReady("sky_barrage")
                        && canStartDragonOverhead(level)) {
                    ServerPlayer archer = null;
                    for (ServerPlayer sp : level.players()) {
                        if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                        double h = Math.hypot(sp.getX() - boss.getX(), sp.getZ() - boss.getZ());
                        if (h >= ARCHER_MIN_DIST && h <= ARCHER_MAX_DIST) {
                            archer = sp;
                            break;
                        }
                    }
                    if (archer != null) {
                        boolean allowStorm = stage == STAGE_EXPOSED || stage == STAGE_CORE || stage == STAGE_HEART_FINALE;
                        String counterName = (allowStorm && archerToggle) ? "sky_lightning_hunt" : "archer_cinder_barrage";
                        archerToggle = !archerToggle;
                        var counter = behaviour.abilities().get(counterName);
                        if (counter != null) {
                            archerCounterCooldown = 340;
                            boss.combat().start(counterName, counter, archer);
                            return true;
                        }
                    }
                }
            }
        }
        // 2) Smooth monumental 2-step pivot turn whenever his target has moved >= 32° off-center!
        if (turnCooldownTicks <= 0 && !boss.combat().inAbility()) {
            LivingEntity target = boss.getTarget();
            if (target != null && target.isAlive()) {
                double dx = target.getX() - boss.getX();
                double dz = target.getZ() - boss.getZ();
                if (dx * dx + dz * dz >= 16.0) {
                    float desiredYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                    float diff = Mth.wrapDegrees(desiredYaw - boss.yBodyRot);
                    if (Math.abs(diff) >= 32.0F) {
                        startSmoothPivotTurn(diff);
                        return true;
                    }
                    turnCooldownTicks = 12;
                }
            }
        }
        return false;
    }

    private void startSmoothPivotTurn(float rawDiff) {
        float clamped = Mth.clamp(rawDiff, -MAX_TURN_PER_STEP_DEG, MAX_TURN_PER_STEP_DEG);
        this.turnStartYaw = boss.yBodyRot;
        this.turnTargetDelta = clamped;
        this.turnDir = clamped >= 0.0F ? 1 : -1;
        this.turnActiveTicks = TURN_DURATION_TICKS;
        this.turnCooldownTicks = TURN_COOLDOWN_TICKS;
        boss.getNavigation().stop();
        boss.playAction(this.turnDir < 0 ? "turn_left" : "turn_right", 1.0);
        boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 2.2F, 0.56F);
    }

    private void tickSmoothPivotTurn(ServerLevel level) {
        if (isSpineDowned() || isSkyRideActive() || transitionLockTicks > 0 || !boss.combat().engaged()) {
            if (turnActiveTicks > 0) {
                turnActiveTicks = 0;
                boss.stopAction();
            }
            return;
        }
        if (turnActiveTicks <= 0) {
            return;
        }
        boss.getNavigation().stop();
        int elapsed = TURN_DURATION_TICKS - turnActiveTicks + 1;
        double u = Mth.clamp(elapsed / (double) TURN_DURATION_TICKS, 0.0, 1.0);
        // Smooth S-curve cosine easing (0 deg/tick velocity at start AND end — zero sharp snapping!)
        double eased = 0.5 - 0.5 * Math.cos(Math.PI * u);
        float prevYaw = boss.yBodyRot;
        float yaw = turnStartYaw + (float) (turnTargetDelta * eased);
        boss.setYRot(yaw);
        boss.yBodyRot = yaw;
        boss.yHeadRot = yaw;
        float deltaYaw = Mth.wrapDegrees(yaw - prevYaw);
        if (!isSpineDowned() && !isSkyRideActive() && !boss.combat().flightControlActive()
                && Math.abs(deltaYaw) > 0.001F) {
            rotateUprightRidersWithYaw(level, deltaYaw);
        }

        // Heavy synchronized diagonal footstep impacts at t = 1.10s (tick 22) and t = 1.90s (tick 38)!
        if (elapsed == 22) {
            crushSteppingFeet(level, true);
        } else if (elapsed == 38) {
            crushSteppingFeet(level, false);
        }

        turnActiveTicks--;
        if (turnActiveTicks == 0) {
            boss.stopAction();
        }
    }

    private void crushSteppingFeet(ServerLevel level, boolean firstStep) {
        // Turning left (turnDir < 0): Step 1 plants FR(0)+HL(3), Step 2 plants FL(1)+HR(2); mirror for right turn!
        boolean useFrHl = (turnDir < 0) == firstStep;
        int[] indices = useFrHl ? new int[]{0, 3} : new int[]{1, 2};
        for (int idx : indices) {
            Vec3 p = LEG_CLAMP_SPECS.get(idx).worldPos(boss.position(), boss.yBodyRot);
            level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, p.x, p.y + 0.35, p.z, 14, 2.0, 0.35, 2.0, 0.05);
            level.sendParticles(ParticleTypes.CLOUD, p.x, p.y + 0.25, p.z, 6, 1.6, 0.25, 1.6, 0.04);
            for (ServerPlayer sp : level.players()) {
                if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) {
                    continue;
                }
                double dx = sp.getX() - p.x;
                double dz = sp.getZ() - p.z;
                double dist = Math.hypot(dx, dz);
                // A turn is movement, not an attack: it has no telegraph, so a planted paw only nudges players out
                // from under it (no damage, no launch) instead of hitting them without warning.
                if (dist <= 3.0 && Math.abs(sp.getY() - p.y) <= 2.8) {
                    double inv = dist > 0.1 ? 1.0 / dist : 1.0;
                    sp.setDeltaMovement((dist > 0.1 ? dx * inv : 1.0) * 0.45, 0.12, (dist > 0.1 ? dz * inv : 0.0) * 0.45);
                    sp.hurtMarked = true;
                }
            }
        }
        boss.playSound(SoundEvents.RAVAGER_STEP, 3.0F, 0.52F);
    }

    /** Carries riders standing on his upright dorsal deck or tail ramp smoothly around his pivot yaw delta! */
    private void rotateUprightRidersWithYaw(ServerLevel level, float deltaYawDeg) {
        double rad = Math.toRadians(deltaYawDeg);
        double cos = Math.cos(rad);
        double sin = Math.sin(rad);
        double bx = boss.getX();
        double bz = boss.getZ();
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
            double dy = sp.getY() - boss.getY();
            if (dy < 2.0 || dy > 18.0) continue;
            double dx = sp.getX() - bx;
            double dz = sp.getZ() - bz;
            if (dx * dx + dz * dz > 46.0 * 46.0) continue;
            double surf = ColossusSurfacePhysics.sampleWorldSurfaceY(boss, sp.getX(), sp.getZ(), true);
            if (Double.isNaN(surf) || sp.getY() < surf - 2.6 || sp.getY() > surf + 2.0) continue;
            // Forward = (-sin(yaw), cos(yaw)), so +deltaYaw rotates (dx, dz) by (dx*cos - dz*sin, dx*sin + dz*cos)
            double nx = bx + (dx * cos - dz * sin);
            double nz = bz + (dx * sin + dz * cos);
            double newSurf = ColossusSurfacePhysics.sampleWorldSurfaceY(boss, nx, nz, true);
            double ny = Double.isNaN(newSurf) ? sp.getY() : Math.max(sp.getY(), newSurf);
            sp.teleportTo(nx, ny, nz);
            sp.resetFallDistance();
            sp.setOnGround(true);
        }
    }

    public void syncArmorBoneState() {
        StringBuilder sb = new StringBuilder(76);
        for (int i = 0; i < 4; i++) appendSlot(sb, i, clampBroken[i], activeClamps[i]);
        for (int i = 0; i < 3; i++) appendSlot(sb, 4 + i, plateBroken[i], activePlates[i]);
        for (int i = 0; i < 2; i++) appendSlot(sb, 7 + i, conduitBroken[i], activeConduits[i]);
        for (int i = 0; i < 2; i++) {
            boolean hidePin = stage != STAGE_SKY_RIDE || wingPinBroken[i];
            appendSlot(sb, 9 + i, hidePin, activeWingPins[i]);
        }
        for (int i = 0; i < 2; i++) {
            boolean hideVent = uprightBackState != BACK_UPRIGHT_VENTS || dorsalVentBroken[i];
            appendSlot(sb, 11 + i, hideVent, activeDorsalVents[i]);
        }
        for (int i = 0; i < 4; i++) {
            boolean hideWound = stage != STAGE_WOUNDED_LEGS || woundBrokenThisCycle[i];
            appendSlot(sb, 13 + i, hideWound, activeWounds[i]);
        }
        String packed = sb.toString();
        if (!packed.equals(lastSyncedArmorState)) {
            lastSyncedArmorState = packed;
            boss.setArmorBoneState(packed);
        }
    }

    private static void appendSlot(StringBuilder sb, int index, boolean broken, DragonArmorNodeEntity live) {
        if (index > 0) sb.append(',');
        if (broken) sb.append('0');
        else if (live != null && live.isAlive()) sb.append(Mth.clamp(Mth.ceil(live.healthFraction() * 100.0F), 1, 100));
        else sb.append("100");
    }

    /**
     * Phase-Condition Damage Gating on articulated {@link BossPartEntity} hits:
     * <ul>
     *   <li>While ANY phase's mechanic condition is NOT fulfilled, direct attacks on the dragon deal <b>30× LESS damage</b>
     *       ({@link #ARMORED_DAMAGE_MULTIPLIER} = {@code 1/30}) with metallic sparks &amp; a clear live objective cue!</li>
     *   <li>Once the current phase condition IS met, hitting exposed weakpoints deals full {@code 100%} damage!</li>
     * </ul>
     */
    public float partDamageMultiplier(String partName, DamageSource source) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return 1.0F;
        }
        // Once top objectives are finished, players staying atop his closed back are NEVER flung off,
        // but cannot deal ANY damage from up there — they must jump off or walk down his tail!
        if (isAttackerOnClosedBack(source)) {
            deflectArmorHit(source, "", -1);
            return 0.0F;
        }
        if (hasActiveShrines()) {
            deflectArmorHit(source, "mobs_ld.cue.molten_world_breaker.shrines_shield", countLiveShrines());
            return ARMORED_DAMAGE_MULTIPLIER;
        }
        if (stage == STAGE_STAGGER_DOWNED) {
            boolean onBack = source.getEntity() != null && source.getEntity().getY() - boss.getY() >= 4.2;
            if ("dorsal_spine".equals(partName) || (onBack && "neck_mane".equals(partName))) {
                return STAGGER_DAMAGE_BONUS;
            }
            deflectArmorHit(source, "mobs_ld.cue.molten_world_breaker.armor_stagger_spine", -1);
            return ARMORED_DAMAGE_MULTIPLIER;
        }
        if (stage == STAGE_EXPOSED) {
            boolean unlocked = phase3Entered ? phase3Unlocked : phase2Unlocked;
            if (!unlocked) {
                deflectArmorHit(source, "mobs_ld.cue.molten_world_breaker.armor_phase_condition", -1);
                return ARMORED_DAMAGE_MULTIPLIER;
            }
            if (EXPOSED_WEAKPOINT_PARTS.contains(partName)) {
                return 1.0F;
            }
            deflectArmorHit(source, "mobs_ld.cue.molten_world_breaker.armor_exposed_weakpoints", -1);
            return ARMORED_DAMAGE_MULTIPLIER;
        }
        if (stage == STAGE_HEART_FINALE) {
            if (!phase5HeartUnlocked) {
                deflectArmorHit(source, "mobs_ld.cue.molten_world_breaker.armor_phase5_seals", -1);
                return ARMORED_DAMAGE_MULTIPLIER;
            }
            if ("chest_heart".equals(partName)) {
                return HEART_DAMAGE_BONUS;
            }
            deflectArmorHit(source, "mobs_ld.cue.molten_world_breaker.armor_heart_only", -1);
            return ARMORED_DAMAGE_MULTIPLIER;
        }
        return bodyDamageMultiplier(source);
    }

    public float bodyDamageMultiplier(DamageSource source) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return 1.0F;
        }
        if (isAttackerOnClosedBack(source)) {
            deflectArmorHit(source, "", -1);
            return 0.0F;
        }
        if (hasActiveShrines()) {
            deflectArmorHit(source, "mobs_ld.cue.molten_world_breaker.shrines_shield", countLiveShrines());
            return ARMORED_DAMAGE_MULTIPLIER;
        }
        if (stage == STAGE_STAGGER_DOWNED) {
            deflectArmorHit(source, "mobs_ld.cue.molten_world_breaker.armor_stagger_spine", -1);
            return ARMORED_DAMAGE_MULTIPLIER;
        }
        if (stage == STAGE_EXPOSED) {
            boolean unlocked = phase3Entered ? phase3Unlocked : phase2Unlocked;
            deflectArmorHit(source, unlocked
                    ? "mobs_ld.cue.molten_world_breaker.armor_exposed_weakpoints"
                    : "mobs_ld.cue.molten_world_breaker.armor_phase_condition", -1);
            return ARMORED_DAMAGE_MULTIPLIER;
        }
        if (stage == STAGE_HEART_FINALE) {
            deflectArmorHit(source, phase5HeartUnlocked
                    ? "mobs_ld.cue.molten_world_breaker.armor_heart_only"
                    : "mobs_ld.cue.molten_world_breaker.armor_phase5_seals", -1);
            return ARMORED_DAMAGE_MULTIPLIER;
        }
        String key;
        int remaining;
        if (stage == STAGE_SHACKLES) {
            key = "mobs_ld.cue.molten_world_breaker.armor_shackles";
            remaining = LEG_CLAMP_SPECS.size() - countBroken(clampBroken);
        } else if (stage == STAGE_WOUNDED_LEGS) {
            key = "mobs_ld.cue.molten_world_breaker.armor_wounds";
            remaining = LEG_CLAMP_SPECS.size() - countBroken(woundBrokenThisCycle);
        } else if (stage == STAGE_SPINE) {
            key = "mobs_ld.cue.molten_world_breaker.armor_spine";
            remaining = SPINE_PLATE_SPECS.size() - countBroken(plateBroken);
        } else if (stage == STAGE_SKY_RIDE) {
            key = "mobs_ld.cue.molten_world_breaker.armor_wing_pins";
            remaining = WING_PIN_SPECS.size() - countBroken(wingPinBroken);
        } else {
            key = "mobs_ld.cue.molten_world_breaker.armor_core";
            remaining = CHEST_CONDUIT_SPECS.size() - countBroken(conduitBroken);
        }
        deflectArmorHit(source, key, remaining);
        return ARMORED_DAMAGE_MULTIPLIER;
    }

    private void deflectArmorHit(DamageSource source, String key, int remaining) {
        // Say why the hit did (almost) nothing and what to do instead, right where the attacker is looking.
        hintAttacker(source, key.isEmpty()
                ? Component.translatable("mobs_ld.raid.molten_world_breaker.hint.closed_back")
                        .withStyle(ChatFormatting.GOLD)
                : Component.translatable(key, Math.max(0, remaining)).withStyle(ChatFormatting.GOLD));
        if (boss.level() instanceof ServerLevel server) {
            long now = server.getGameTime();
            if (now - lastArmorHintAt >= 18L) {
                lastArmorHintAt = now;
                boss.playSound(SoundEvents.ANVIL_PLACE, 1.35F, 1.45F + boss.getRandom().nextFloat() * 0.2F);
                Entity attacker = source.getEntity();
                Vec3 sparkAt = attacker != null
                        ? attacker.position().lerp(boss.position().add(0.0, 5.0, 0.0), 0.45)
                        : boss.position().add(0.0, 5.5, 0.0);
                server.sendParticles(ParticleTypes.CRIT, sparkAt.x, sparkAt.y, sparkAt.z, 12, 0.6, 0.5, 0.6, 0.16);
            }
        }
    }

    public void onNodeBroken(DragonArmorNodeEntity node, DamageSource source) {
        if (!(boss.level() instanceof ServerLevel level) || boss.isDeadOrDying() || boss.isRemoved()) {
            return;
        }
        releaseNodeEvent(level, node, 60);
        float maxHp = boss.getMaxHealth();
        if (node.nodeKind() == DragonArmorNodeEntity.Kind.LEG_CLAMP && stage == STAGE_SHACKLES) {
            markNodeSlot(activeClamps, clampBroken, node);
            int broken = countBroken(clampBroken);
            int total = LEG_CLAMP_SPECS.size();
            if (broken >= total) {
                clearShrines();
                boss.applyScriptedEncounterHealth(Math.min(boss.getHealth(), maxHp * PHASE1_CLAMP_FLOOR));
                enterSpineStage(level, true);
                raidWarning(level, "spine");
            } else {
                float targetHp = Math.max(maxHp * (PHASE1_CLAMP_FLOOR + 0.015F), boss.getHealth() - maxHp * 0.035F);
                boss.applyScriptedEncounterHealth(targetHp);
            }
            boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 3.2F, 0.56F);
        } else if (node.nodeKind() == DragonArmorNodeEntity.Kind.LEG_WOUND && stage == STAGE_WOUNDED_LEGS) {
            markNodeSlot(activeWounds, woundBrokenThisCycle, node);
            int broken = countBroken(woundBrokenThisCycle);
            int total = LEG_CLAMP_SPECS.size();
            if (broken >= total) {
                enterSpineStage(level, false);
            }
            boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 3.2F, 0.52F);
        } else if (node.nodeKind() == DragonArmorNodeEntity.Kind.SPINE_PLATE && stage == STAGE_SPINE) {
            markNodeSlot(activePlates, plateBroken, node);
            int broken = countBroken(plateBroken);
            int total = SPINE_PLATE_SPECS.size();
            if (broken >= total) {
                // Phase 1 COMPLETE right at 70% HP! Enter Phase 2 (Placidusax Sky-Storm & Shrines)!
                boss.applyScriptedEncounterHealth(maxHp * (PHASE2_THRESHOLD - 0.008F));
                enterExposedStage(level, true);
            } else {
                // Proportional Phase 1 spine HP drop (87% -> 78% across 3 plates = ~3.0% per plate!)
                float targetHp = Math.max(maxHp * (PHASE2_THRESHOLD + 0.012F),
                        maxHp * (PHASE1_CLAMP_FLOOR - broken * 0.030F));
                boss.applyScriptedEncounterHealth(Math.min(boss.getHealth(), targetHp));
                if (!skyRideTriggered && broken == 1) {
                    // Dramatic Sky-Ride Set-Piece: tearing off his 1st Spine Plate lifts him & the raid into the clouds!
                    skyRideTriggered = true;
                    enterSkyRideStage(level);
                }
            }
            boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 3.5F, 0.48F);
        } else if (node.nodeKind() == DragonArmorNodeEntity.Kind.WING_PIN && stage == STAGE_SKY_RIDE) {
            markNodeSlot(activeWingPins, wingPinBroken, node);
            int broken = countBroken(wingPinBroken);
            int total = WING_PIN_SPECS.size();
            if (broken >= total) {
                skyRideWon = true;
                skyRideDescending = true;
                boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 4.0F, 0.42F);
            } else {
                boss.playSound(SoundEvents.ANVIL_LAND, 3.2F, 0.58F);
            }
        } else if (node.nodeKind() == DragonArmorNodeEntity.Kind.CHEST_CONDUIT && stage == STAGE_CORE) {
            markNodeSlot(activeConduits, conduitBroken, node);
            int broken = countBroken(conduitBroken);
            int total = CHEST_CONDUIT_SPECS.size();
            if (broken >= total) {
                clearShrines();
                boss.applyScriptedEncounterHealth(maxHp * (HEART_THRESHOLD - 0.005F));
                enterHeartFinaleStage(level);
            } else {
                float targetHp = Math.max(maxHp * (HEART_THRESHOLD + 0.02F), boss.getHealth() - maxHp * 0.05F);
                boss.applyScriptedEncounterHealth(targetHp);
            }
            boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 3.8F, 0.44F);
        } else if (node.nodeKind() == DragonArmorNodeEntity.Kind.DORSAL_VENT && uprightBackState == BACK_UPRIGHT_VENTS) {
            markNodeSlot(activeDorsalVents, dorsalVentBroken, node);
            int broken = countBroken(dorsalVentBroken);
            int total = UPRIGHT_VENT_SPECS.size();
            boss.playSound(SoundEvents.GENERIC_EXPLODE.value(), 3.6F, 0.52F);
            if (broken >= total) {
                // Breaking BOTH optional Upright Dorsal Vents triggers a bonus Dorsal Overload (extra boss/conduit damage
                // & Strength II for top riders) and opens the 8-second Safe Tail Descent!
                overloadActiveShrines(level);
                if (stage == STAGE_EXPOSED) {
                    if (phase3Entered) phase3Unlocked = true;
                    else phase2Unlocked = true;
                    float floor = maxHp * (playerDamageFloor() + 0.015F);
                    boss.applyScriptedEncounterHealth(Math.max(floor, boss.getHealth() - maxHp * 0.035F));
                } else if (stage == STAGE_CORE) {
                    for (DragonArmorNodeEntity c : activeConduits) {
                        if (c != null && c.isAlive()) {
                            c.hurt(level.damageSources().magic(), c.getMaxHealth() * 0.30F);
                        }
                    }
                } else if (stage == STAGE_HEART_FINALE) {
                    phase5HeartUnlocked = true;
                    boss.applyScriptedEncounterHealth(Math.max(1.0F, boss.getHealth() - maxHp * 0.025F));
                    raidWarning(level, "heart_open");
                }
                for (ServerPlayer rider : backRiders(level)) {
                    rider.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 180, 1, false, false, true));
                    rider.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 180, 0, false, false, true));
                }
                beginTailDescentGrace(level, true);
            }
        }
        syncArmorBoneState();
    }

    public void onShrineDisrupted(WorldBreakerShrineEntity shrine) {
        if (!(boss.level() instanceof ServerLevel level) || boss.isDeadOrDying() || boss.isRemoved()) {
            return;
        }
        activeShrines.remove(shrine);
        float maxHp = boss.getMaxHealth();
        int waveSize = Math.max(1, currentShrineWaveTotal);
        if (stage == STAGE_EXPOSED) {
            // Proportional backlash (~4% HP spread cleanly across the entire Shrine wave, staying well above the next wave!)
            float floor = maxHp * (nextExposedFloor(shrineWave1Spawned, phase3Entered, shrineWave2Spawned) + 0.02F);
            float drop = maxHp * (0.04F / waveSize);
            boss.applyScriptedEncounterHealth(Math.min(boss.getHealth(), Math.max(floor, boss.getHealth() - drop)));
        } else if (stage == STAGE_HEART_FINALE) {
            float floor = maxHp * 0.12F;
            float drop = maxHp * (0.028F / waveSize);
            boss.applyScriptedEncounterHealth(Math.min(boss.getHealth(), Math.max(floor, boss.getHealth() - drop)));
        }
        int rem = countLiveShrines();
        if (rem <= 0) {
            knockdownDamageAccum = 0.0F;
            if (stage == STAGE_EXPOSED) {
                if (phase3Entered) phase3Unlocked = true;
                else phase2Unlocked = true;
                // Breaking ALL Shrines in Phase 2/3 ALWAYS unlocks 100% damage AND immediately collapses the dragon
                // onto his belly for 18s so the raid can climb his flat tail/wings straight onto his back!
                enterStaggerDownedStage(level, STAGE_EXPOSED);
            } else if (stage == STAGE_CORE) {
                // Breaking ALL Phase 4 Obelisks unshields both Chest Magma Conduits immediately & blasts them for 15% HP!
                for (DragonArmorNodeEntity conduit : activeConduits) {
                    if (conduit != null && conduit.isAlive()) {
                        conduit.hurt(level.damageSources().magic(), conduit.getMaxHealth() * 0.15F);
                    }
                }
                emitGroundDustBurst(level, 14.0, 44);
                boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 3.8F, 0.48F);
            } else if (stage == STAGE_HEART_FINALE) {
                // Breaking ALL Phase 5 Final Seals unlocks his Molten World-Heart AND immediately collapses him for 18s!
                phase5HeartUnlocked = true;
                raidWarning(level, "heart_open");
                enterStaggerDownedStage(level, STAGE_HEART_FINALE);
            } else {
                boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 3.6F, 0.50F);
            }
        }
    }

    /** Counts live survival/adventure raiders currently contesting the boss (always >= 1). */
    public int countActiveFighters(ServerLevel level) {
        int count = 0;
        for (ServerPlayer sp : level.players()) {
            if (sp.isAlive() && !sp.isSpectator() && !sp.isCreative()
                    && sp.distanceToSqr(boss) <= 96.0 * 96.0) {
                count++;
            }
        }
        return Math.max(1, count);
    }

    private void reacquireLiveTarget(ServerLevel level) {
        ServerPlayer nearest = null;
        double bestDist2 = 96.0 * 96.0;
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
            double d2 = sp.distanceToSqr(boss);
            if (d2 < bestDist2) {
                bestDist2 = d2;
                nearest = sp;
            }
        }
        if (nearest != null) {
            boss.setTarget(nearest);
        }
    }

    public void spawnCinderBats(ServerLevel level, Vec3 center, int count) {
        pruneDeadShrinesAndAdds(level);
        int players = countActiveFighters(level);
        int dynamicCap = Math.min(MAX_LIVE_ADDS, 12 + players * 4);
        int toSpawn = Math.min(Math.max(1, count), dynamicCap - summonedAdds.size());
        if (toSpawn <= 0) return;
        double playerHpMult = 1.0 + 0.14 * Math.max(0, players - 1);
        double batHp = Math.max(18.0, boss.getMaxHealth() * (ADD_HP_FRAC * 0.65) * playerHpMult);
        double batAtk = Math.max(5.0, boss.getAttributeValue(Attributes.ATTACK_DAMAGE) * (ADD_ATK_FRAC * 0.85));
        for (int i = 0; i < toSpawn; i++) {
            CinderBatEntity bat = ModEntities.CINDER_BAT.create(level);
            if (bat == null) continue;
            double ang = (Math.PI * 2.0 * i) / Math.max(1, toSpawn) + boss.getRandom().nextDouble() * 0.6;
            double rad = 3.0 + boss.getRandom().nextDouble() * 4.0;
            bat.setPos(center.x + Math.cos(ang) * rad, center.y + 1.5 + boss.getRandom().nextDouble() * 2.5, center.z + Math.sin(ang) * rad);
            bat.configureForBoss(boss, batHp, batAtk);
            level.addFreshEntity(bat);
            summonedAdds.add(bat.getUUID());
        }
    }

    /** Spawns moving Volcanic Pyromancers cleanly spread across the dragon's downed OR standing dorsal spine! */
    public void spawnBackPyromancers(ServerLevel level, boolean downed, int count) {
        pruneDeadShrinesAndAdds(level);
        int players = countActiveFighters(level);
        int dynamicCap = Math.min(MAX_LIVE_ADDS, 12 + players * 4);
        int toSpawn = Math.min(Math.max(1, count), dynamicCap - summonedAdds.size());
        if (toSpawn <= 0) return;
        double playerHpMult = 1.0 + 0.14 * Math.max(0, players - 1);
        double pyroHp = Math.max(24.0, boss.getMaxHealth() * (ADD_HP_FRAC * 0.85) * playerHpMult);
        double pyroAtk = Math.max(6.0, boss.getAttributeValue(Attributes.ATTACK_DAMAGE) * ADD_ATK_FRAC);
        double[][] spots = {
                {-4.4, -1.9}, {-4.2, 1.9}, {0.4, -2.0}, {0.8, 2.0}, {4.6, -2.1}, {4.8, 2.1}
        };
        int spawned = 0;
        int first = boss.getRandom().nextInt(spots.length);
        for (int i = 0; i < spots.length && spawned < toSpawn; i++) {
            double[] slot = spots[(first + i) % spots.length];
            double up = downed ? (slot[0] < 0.0 ? 6.75 : (slot[0] < 3.0 ? 7.15 : 7.95))
                    : (slot[0] < 0.0 ? 13.20 : (slot[0] < 3.0 ? 13.75 : 14.55));
            Vec3 pos = new MobDeclaration.HitboxPart("back_pyro", slot[0], up, slot[1], 1.0F, 1.0F, 1.0F)
                    .worldPos(boss.position(), boss.yBodyRot);
            // Never drop an add onto a rider or onto another add: the deck is narrow and piles push people off.
            if (backSpotCrowded(level, pos)) continue;
            EmberPyromancerEntity pyro = ModEntities.EMBER_PYROMANCER.create(level);
            if (pyro == null) continue;
            spawned++;
            pyro.setPos(pos.x, pos.y + 0.10, pos.z);
            pyro.configureForBoss(boss, pyroHp, pyroAtk);
            if (boss.getTarget() != null) pyro.setTarget(boss.getTarget());
            level.addFreshEntity(pyro);
            summonedAdds.add(pyro.getUUID());
        }
    }

    /** A back spawn spot is crowded when a player stands within 3 blocks of it or another add within 2. */
    private boolean backSpotCrowded(ServerLevel level, Vec3 pos) {
        for (ServerPlayer sp : level.players()) {
            if (sp.isAlive() && !sp.isSpectator() && sp.position().distanceToSqr(pos) <= 3.0 * 3.0) {
                return true;
            }
        }
        for (UUID id : summonedAdds) {
            Entity e = level.getEntity(id);
            if (e != null && e.isAlive() && e.position().distanceToSqr(pos) <= 2.0 * 2.0) {
                return true;
            }
        }
        return false;
    }

    public void spawnZonePyromancers(ServerLevel level, Vec3 center, int count) {
        pruneDeadShrinesAndAdds(level);
        int players = countActiveFighters(level);
        int dynamicCap = Math.min(MAX_LIVE_ADDS, 12 + players * 4);
        int toSpawn = Math.min(Math.max(1, count), dynamicCap - summonedAdds.size());
        if (toSpawn <= 0) return;
        double playerHpMult = 1.0 + 0.14 * Math.max(0, players - 1);
        double pyroHp = Math.max(24.0, boss.getMaxHealth() * (ADD_HP_FRAC * 0.90) * playerHpMult);
        double pyroAtk = Math.max(6.0, boss.getAttributeValue(Attributes.ATTACK_DAMAGE) * ADD_ATK_FRAC);
        for (int i = 0; i < toSpawn; i++) {
            EmberPyromancerEntity pyro = ModEntities.EMBER_PYROMANCER.create(level);
            if (pyro == null) continue;
            double ang = boss.getRandom().nextDouble() * Math.PI * 2.0;
            double rad = 1.4 + boss.getRandom().nextDouble() * 2.0;
            pyro.setPos(center.x + Math.cos(ang) * rad, center.y + 0.35, center.z + Math.sin(ang) * rad);
            pyro.configureForBoss(boss, pyroHp, pyroAtk);
            if (boss.getTarget() != null) pyro.setTarget(boss.getTarget());
            level.addFreshEntity(pyro);
            summonedAdds.add(pyro.getUUID());
        }
    }

    public void spawnPlaceholderAdd(ServerLevel level, Vec3 pos, int count) {
        pruneDeadShrinesAndAdds(level);
        int players = countActiveFighters(level);
        int dynamicCap = Math.min(MAX_LIVE_ADDS, 12 + players * 4);
        int room = dynamicCap - summonedAdds.size();
        // Scale both spawned guardian count AND guardian HP dynamically with active player count!
        int scaledCount = Math.max(1, count + (players >= 2 ? (players - 1) / 2 : 0));
        int toSpawn = Math.min(scaledCount, room);
        if (toSpawn <= 0) return;
        double playerHpMult = 1.0 + 0.14 * Math.max(0, players - 1);
        double addHp = Math.max(24.0, boss.getMaxHealth() * ADD_HP_FRAC * playerHpMult);
        double addAtk = Math.max(4.0, boss.getAttributeValue(Attributes.ATTACK_DAMAGE) * ADD_ATK_FRAC);
        for (int i = 0; i < toSpawn; i++) {
            int kindRoll = i % 3;
            if (kindRoll == 0) {
                // Zone-Attacking Volcanic Pyromancer casting telegraphed RPG circles & fissure lanes!
                EmberPyromancerEntity pyro = ModEntities.EMBER_PYROMANCER.create(level);
                if (pyro != null) {
                    double ang = boss.getRandom().nextDouble() * Math.PI * 2.0;
                    double rad = 1.6 + boss.getRandom().nextDouble() * 2.0;
                    pyro.setPos(pos.x + Math.cos(ang) * rad, pos.y + 0.25, pos.z + Math.sin(ang) * rad);
                    pyro.configureForBoss(boss, addHp * 0.90, addAtk);
                    if (boss.getTarget() != null) pyro.setTarget(boss.getTarget());
                    level.addFreshEntity(pyro);
                    summonedAdds.add(pyro.getUUID());
                    continue;
                }
            } else if (kindRoll == 1) {
                // Swooping Cinderwing Bat harassing players from the air!
                CinderBatEntity bat = ModEntities.CINDER_BAT.create(level);
                if (bat != null) {
                    double ang = boss.getRandom().nextDouble() * Math.PI * 2.0;
                    double rad = 2.0 + boss.getRandom().nextDouble() * 2.2;
                    bat.setPos(pos.x + Math.cos(ang) * rad, pos.y + 3.8, pos.z + Math.sin(ang) * rad);
                    bat.configureForBoss(boss, addHp * 0.65, addAtk * 0.85);
                    level.addFreshEntity(bat);
                    summonedAdds.add(bat.getUUID());
                    continue;
                }
            }
            // Ashen Guardian: a melee thrall whose every swing is a marked cone (replaces the vanilla zombie).
            AshenGuardianEntity guard = ModEntities.ASHEN_GUARDIAN.create(level);
            if (guard == null) continue;
            double ang = boss.getRandom().nextDouble() * Math.PI * 2.0;
            double rad = 1.4 + boss.getRandom().nextDouble() * 1.8;
            guard.setPos(pos.x + Math.cos(ang) * rad, pos.y + 0.25, pos.z + Math.sin(ang) * rad);
            guard.configureForBoss(boss, addHp, addAtk);
            level.addFreshEntity(guard);
            summonedAdds.add(guard.getUUID());
        }
    }

    /** Raises a ring of Shrines (with guards) around the dragon and rings the raid bell for {@code warnId}. */
    private void spawnShrineWave(ServerLevel level, int count, double radius, String warnId) {
        clearShrines();
        currentShrineWaveTotal = Math.max(1, count);
        int players = countActiveFighters(level);
        float shrineHp = scaledShrineHp(boss.getMaxHealth(), players);
        int guardsPerShrine = (count >= 5) ? 1 : ((stage == STAGE_CORE || stage == STAGE_EXPOSED) ? 2 : 1);
        double baseAngle = Math.toRadians(boss.yBodyRot + (count == 1 ? 0.0 : (count == 2 ? 90.0 : 30.0)));
        for (int i = 0; i < count; i++) {
            double ang = baseAngle + i * (Math.PI * 2.0 / count);
            double sx = boss.getX() - Math.sin(ang) * radius;
            double sz = boss.getZ() + Math.cos(ang) * radius;
            double sy = findGroundY(level, sx, boss.getY(), sz);
            Vec3 shrinePos = new Vec3(sx, sy, sz);
            WorldBreakerShrineEntity shrine = ModEntities.WORLD_BREAKER_SHRINE.create(level);
            if (shrine != null) {
                shrine.configure(boss, shrinePos, shrineHp);
                level.addFreshEntity(shrine);
                activeShrines.add(shrine);
                // Guard each Shrine with player-scaled Ashen Guardians!
                spawnPlaceholderAdd(level, shrinePos, guardsPerShrine);
            }
        }
        raidWarning(level, warnId);
        boss.playSound(SoundEvents.BEACON_ACTIVATE, 3.6F, 0.65F);
    }

    /**
     * Lands the falling Ember Brands, then once a second brands up to {@link #EMBER_BRANDS_PER_PULSE} idle fighters
     * (the longest idle first): a meteor circle on the ground under each, {@link #EMBER_BRAND_WINDUP_TICKS} to step or
     * roll out.
     */
    private void tickEmberBrands(ServerLevel level) {
        Iterator<EmberBrand> it = emberBrands.iterator();
        while (it.hasNext()) {
            EmberBrand brand = it.next();
            if (--brand.ticks > 0) {
                continue;
            }
            it.remove();
            Vec3 spot = brand.pos;
            level.sendParticles(ParticleTypes.LAVA, spot.x, spot.y + 0.6, spot.z, 10, 1.0, 0.6, 1.0, 0.12);
            level.sendParticles(ParticleTypes.FLAME, spot.x, spot.y + 0.5, spot.z, 14, 1.1, 0.4, 1.1, 0.08);
            for (ServerPlayer sp : level.players()) {
                if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
                if (Math.hypot(sp.getX() - spot.x, sp.getZ() - spot.z) <= EMBER_BRAND_HIT_RADIUS
                        && Math.abs(sp.getY() - spot.y) <= 2.8) {
                    sp.hurt(level.damageSources().mobAttack(boss), EMBER_BRAND_DAMAGE);
                    sp.igniteForSeconds(1.5F);
                }
            }
            level.playSound(null, spot.x, spot.y, spot.z, SoundEvents.GENERIC_EXPLODE.value(),
                    net.minecraft.sounds.SoundSource.HOSTILE, 1.6F, 0.72F);
        }
        if (!boss.combat().engaged() || boss.isDeadOrDying() || transitionLockTicks > 0
                || level.getGameTime() % 20L != 0L) {
            return;
        }
        long now = level.getGameTime();
        int idleTicks = brandIdleTicks(boss.combat().phase());
        LivingEntity target = boss.getTarget();
        List<ServerPlayer> idle = new ArrayList<>();
        for (Player player : Fighters.of(boss)) {
            if (!(player instanceof ServerPlayer sp) || sp == target) continue;
            double horiz = Math.hypot(sp.getX() - boss.getX(), sp.getZ() - boss.getZ());
            if (horiz <= 26.0 && sp.getY() >= boss.getY() + 3.5) continue;          // on his back: its own beats
            if (horiz <= EMBER_BRAND_BODY_REACH && Math.abs(sp.getY() - boss.getY()) <= 6.0) continue; // under his claws
            if (idleForBrand(now, lastPlayerOverheadAt.get(sp.getUUID()), lastBrandAt.get(sp.getUUID()), idleTicks)) {
                idle.add(sp);
            }
        }
        idle.sort(java.util.Comparator.comparingLong(sp -> Math.max(
                lastPlayerOverheadAt.getOrDefault(sp.getUUID(), Long.MIN_VALUE / 2),
                lastBrandAt.getOrDefault(sp.getUUID(), Long.MIN_VALUE / 2))));
        int placed = 0;
        for (ServerPlayer sp : idle) {
            if (placed >= EMBER_BRANDS_PER_PULSE) break;
            lastBrandAt.put(sp.getUUID(), now);
            // On the ground under them: the scan starts just above their feet, so a roof or a tree overhead is ignored.
            double groundY = sp.onGround() ? sp.getY() : findGroundY(level, sp.getX(), sp.getY() - 11.0, sp.getZ());
            Vec3 spot = new Vec3(sp.getX(), groundY, sp.getZ());
            boolean covered = false;
            for (EmberBrand other : emberBrands) {
                if (other.pos.distanceToSqr(spot) < EMBER_BRAND_SPACING * EMBER_BRAND_SPACING) {
                    covered = true; // already inside a falling circle: one is enough
                    break;
                }
            }
            if (covered) continue;
            emberBrands.add(new EmberBrand(spot, EMBER_BRAND_WINDUP_TICKS));
            float windup = EMBER_BRAND_WINDUP_TICKS / 20.0F;
            sendDragonVfx(level, SpellVfxKind.DRAGON_VOLCANIC_METEOR, spot, boss.yBodyRot,
                    windup, windup + 0.8F, EMBER_BRAND_RADIUS, 0.0F, 0.0F, 20.0F, (byte) 1, 0xFF4400, 0xFFE066);
            hud.personal(sp, zoneOnYou(), null);
            placed++;
        }
    }

    private static double findGroundY(ServerLevel level, double x, double refY, double z) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(Mth.floor(x), 0, Mth.floor(z));
        int top = Math.min(level.getMaxBuildHeight() - 2, Mth.floor(refY) + 12);
        int bottom = Math.max(level.getMinBuildHeight() + 1, Mth.floor(refY) - 16);
        for (int y = top; y >= bottom; y--) {
            cursor.setY(y);
            if (!level.getBlockState(cursor).getCollisionShape(level, cursor).isEmpty()) {
                return y + 1.0;
            }
        }
        return refY;
    }

    private void enterSpineStage(ServerLevel level, boolean firstCollapse) {
        boss.combat().cancelRunningAbility();
        stage = STAGE_SPINE;
        spineTimerTicks = SPINE_WINDOW_TICKS;
        transitionLockTicks = TRANSITION_ANIM_TICKS;
        activeNodeEventSlot = -1;
        nextNodeEventAt = level.getGameTime() + 40; // Fast 2.0s ramp-up so his back erupts briskly!
        backHazardCooldown = 45;
        backHazardWindup = 0;
        backHazardSpots.clear();
        groundSigilCooldown = 90;
        groundSigilWindup = 0;
        groundHazardCooldown = 65;
        groundHazardWindup = 0;
        groundHazardSpots.clear();
        groundRiftCooldown = 210;
        spineEventCursor = 0;
        turnActiveTicks = 0;
        lockedSpineYaw = boss.yBodyRot;
        boss.setEncounterStage(STAGE_SPINE);
        boss.playAction("spine_collapse", 1.0);
        clearClamps();
        clearWounds();
        clearShrines();
        clearWingPins();
        clearDorsalVents();
        uprightBackState = BACK_CLOSED;
        ColossusClimbableBody.WORLD_BREAKER_SPINE.syncStaticTiles(level, boss, walkablePlatforms);
        syncNodes(level, SPINE_PLATE_SPECS, plateBroken, activePlates,
                DragonArmorNodeEntity.Kind.SPINE_PLATE, spinePlateMaxHp(), 4, ARMOR_BONE_NAMES);
        // Spawn swooping Cinderwing Bats & moving Back Pyromancers atop his spine PLUS Ground Flank Squad below!
        int players = countActiveFighters(level);
        Vec3 spineTop = new MobDeclaration.HitboxPart("spine_adds", 0.5, 8.2, 0.0, 1.0F, 1.0F, 1.0F)
                .worldPos(boss.position(), boss.yBodyRot);
        spawnCinderBats(level, spineTop.add(0.0, 2.5, 0.0), 3 + players);
        spawnBackPyromancers(level, true, 3 + players);
        Vec3 groundFlankR = new MobDeclaration.HitboxPart("ground_flank_r", 10.0, 0.2, 11.5, 1.0F, 1.0F, 1.0F)
                .worldPos(boss.position(), boss.yBodyRot);
        Vec3 groundFlankL = new MobDeclaration.HitboxPart("ground_flank_l", 10.0, 0.2, -11.5, 1.0F, 1.0F, 1.0F)
                .worldPos(boss.position(), boss.yBodyRot);
        spawnZonePyromancers(level, groundFlankR, 1 + players / 2);
        spawnPlaceholderAdd(level, groundFlankL, 1 + players / 2);
        emitGroundDustBurst(level, 16.5, 64);
        boss.playSound(SoundEvents.GENERIC_EXPLODE.value(), 4.0F, 0.42F);
    }

    private void enterWoundedLegsStage(ServerLevel level, boolean fromSkyLanding) {
        boss.combat().cancelRunningAbility();
        stage = STAGE_WOUNDED_LEGS;
        // When descending cleanly from Sky-Ride timeout, play upright "land" (NEVER belly-down spine_rise!).
        transitionLockTicks = fromSkyLanding ? 30 : TRANSITION_ANIM_TICKS;
        activeNodeEventSlot = -1;
        turnActiveTicks = 0;
        nextNodeEventAt = level.getGameTime() + 140;
        boss.setEncounterStage(STAGE_WOUNDED_LEGS);
        boss.playAction(fromSkyLanding ? "land" : "spine_rise", 1.0);
        raidWarning(level, "wounded");
        clearPlates();
        ColossusClimbableBody.clearTiles(walkablePlatforms);
        // Never fling players off his back — carry standing riders gently upward (unable to hit him from up there!).
        liftRidersOntoStandingBack(level);
        for (int i = 0; i < woundBrokenThisCycle.length; i++) {
            woundBrokenThisCycle[i] = false;
        }
        syncNodes(level, LEG_CLAMP_SPECS, woundBrokenThisCycle, activeWounds,
                DragonArmorNodeEntity.Kind.LEG_WOUND, legWoundMaxHp(), 0, WOUND_BONE_NAMES);
        emitGroundDustBurst(level, 14.0, 44);
        boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 4.0F, 0.46F);
    }

    private void enterStaggerDownedStage(ServerLevel level, int returnStage) {
        boss.combat().cancelRunningAbility();
        staggerReturnStage = returnStage;
        stage = STAGE_STAGGER_DOWNED;
        staggerTimerTicks = STAGGER_DOWNED_TICKS;
        transitionLockTicks = TRANSITION_ANIM_TICKS;
        knockdownDamageAccum = 0.0F;
        groundSigilCooldown = 70;
        groundSigilWindup = 0;
        groundHazardCooldown = 55;
        groundHazardWindup = 0;
        groundHazardSpots.clear();
        groundRiftCooldown = 180;
        turnActiveTicks = 0;
        lockedSpineYaw = boss.yBodyRot;
        clearDorsalVents();
        uprightBackState = BACK_CLOSED;
        boss.setEncounterStage(STAGE_STAGGER_DOWNED);
        boss.playAction("spine_collapse", 1.0);
        raidWarning(level, "stagger");
        ColossusClimbableBody.WORLD_BREAKER_SPINE.syncStaticTiles(level, boss, walkablePlatforms);
        int players = countActiveFighters(level);
        Vec3 staggerTop = new MobDeclaration.HitboxPart("stagger_adds", 0.5, 8.2, 0.0, 1.0F, 1.0F, 1.0F)
                .worldPos(boss.position(), boss.yBodyRot);
        spawnCinderBats(level, staggerTop.add(0.0, 2.5, 0.0), 2 + players);
        spawnBackPyromancers(level, true, 2 + players / 2);
        Vec3 groundFlank = new MobDeclaration.HitboxPart("stagger_ground", 11.0, 0.2, 11.0, 1.0F, 1.0F, 1.0F)
                .worldPos(boss.position(), boss.yBodyRot);
        spawnZonePyromancers(level, groundFlank, 1 + players / 2);
        emitGroundDustBurst(level, 16.5, 64);
        boss.playSound(SoundEvents.GENERIC_EXPLODE.value(), 4.0F, 0.44F);
        boss.playSound(SoundEvents.ENDER_DRAGON_GROWL, 3.8F, 0.48F);
    }

    private void exitStagger(ServerLevel level) {
        boss.combat().cancelRunningAbility();
        int resume = staggerReturnStage == STAGE_HEART_FINALE ? STAGE_HEART_FINALE : STAGE_EXPOSED;
        stage = resume;
        transitionLockTicks = TRANSITION_ANIM_TICKS;
        boss.setEncounterStage(resume);
        boss.playAction("spine_rise", 1.0);
        ColossusClimbableBody.clearTiles(walkablePlatforms);
        emitGroundDustBurst(level, 14.5, 48);
        // Optional bonus: if riders stayed on his back as he rises, lift them smoothly and open 2 bonus Dorsal Vents!
        if (!backRiders(level).isEmpty()) {
            openUprightBackSiege(level, true);
        } else {
            uprightBackState = BACK_CLOSED;
        }
        raidWarning(level, "stagger_end");
        boss.playSound(SoundEvents.ENDER_DRAGON_FLAP, 3.6F, 0.56F);
    }

    private void enterExposedStage(ServerLevel level, boolean playRise) {
        if (stage == STAGE_EXPOSED) return;
        boss.combat().cancelRunningAbility();
        boolean wasDowned = isSpineDowned();
        stage = STAGE_EXPOSED;
        phase2Unlocked = false;
        knockdownDamageAccum = 0.0F;
        boss.setEncounterStage(STAGE_EXPOSED);
        if (playRise) {
            transitionLockTicks = TRANSITION_ANIM_TICKS;
            boss.playAction("spine_rise", 1.0);
        }
        clearClamps();
        clearWounds();
        clearPlates();
        clearWingPins();
        clearDorsalVents();
        uprightBackState = BACK_CLOSED;
        ColossusClimbableBody.clearTiles(walkablePlatforms);
        if (wasDowned && !backRiders(level).isEmpty()) {
            liftRidersOntoStandingBack(level);
        }
        // Phase 2 starts with 2 Shrines (escalating 2 -> 3 -> 4 -> 5 -> 6 -> 7 as HP drops); breaking them collapses the boss!
        int count = shrineCountForHpRatio(boss.getHealth() / Math.max(1.0F, boss.getMaxHealth()));
        spawnShrineWave(level, count, shrineRingRadius(count), "phase2");
        level.sendParticles(ParticleTypes.LAVA, boss.getX(), boss.getY() + 6.5, boss.getZ(), 50, 8.0, 2.5, 8.0, 0.16);
        boss.playSound(SoundEvents.WITHER_SPAWN, 3.6F, 0.54F);
    }

    private void enterCoreStage(ServerLevel level) {
        if (stage == STAGE_CORE) return;
        boolean wasDowned = isSpineDowned();
        stage = STAGE_CORE;
        transitionLockTicks = 0;
        turnActiveTicks = 0;
        knockdownDamageAccum = 0.0F;
        activeNodeEventSlot = -1;
        nextNodeEventAt = level.getGameTime() + 140;
        bellyMeltdownCooldown = 40;
        archerCounterCooldown = 50;
        reactiveStompCooldown = 35;
        boss.stopAction();
        boss.setEncounterStage(STAGE_CORE);
        reacquireLiveTarget(level);
        clearClamps();
        clearWounds();
        clearPlates();
        clearWingPins();
        clearDorsalVents();
        uprightBackState = BACK_CLOSED;
        ColossusClimbableBody.clearTiles(walkablePlatforms);
        if (wasDowned && !backRiders(level).isEmpty()) {
            liftRidersOntoStandingBack(level);
        }
        syncNodes(level, CHEST_CONDUIT_SPECS, conduitBroken, activeConduits,
                DragonArmorNodeEntity.Kind.CHEST_CONDUIT, chestConduitMaxHp(), 7, ARMOR_BONE_NAMES);
        int count = shrineCountForHpRatio(PHASE4_CORE_THRESHOLD);
        spawnShrineWave(level, count, shrineRingRadius(count), "phase4");
        boss.playSound(SoundEvents.WITHER_SPAWN, 3.8F, 0.46F);
    }

    private void enterHeartFinaleStage(ServerLevel level) {
        if (stage == STAGE_HEART_FINALE) return;
        stage = STAGE_HEART_FINALE;
        // Clear ALL encounter locks & stale cooldowns so Phase 5 immediately erupts with relentless attacks!
        transitionLockTicks = 0;
        turnActiveTicks = 0;
        knockdownDamageAccum = 0.0F;
        activeNodeEventSlot = -1;
        bellyMeltdownCooldown = 30;
        archerCounterCooldown = 35;
        reactiveStompCooldown = 25;
        boss.stopAction();
        boss.setEncounterStage(STAGE_HEART_FINALE);
        reacquireLiveTarget(level);
        clearClamps();
        clearWounds();
        clearPlates();
        clearConduits();
        clearDorsalVents();
        uprightBackState = BACK_CLOSED;
        ColossusClimbableBody.clearTiles(walkablePlatforms);
        clearShrines();
        // Phase 5 Finale: 7 Final Apocalypse Seals lock his Heart; breaking all 7 collapses him & exposes the World-Heart!
        phase5HeartUnlocked = false;
        int count = shrineCountForHpRatio(HEART_THRESHOLD);
        spawnShrineWave(level, count, shrineRingRadius(count), "phase5");
        // Summon a final scaled wave of mixed Pyromancers, Cinderwing Bats & Guardians as the World-Heart erupts!
        spawnPlaceholderAdd(level, boss.position(), 3);
        level.sendParticles(ParticleTypes.LAVA, boss.getX(), boss.getY() + 7.5, boss.getZ(), 28, 5.0, 2.5, 5.0, 0.14);
        boss.playSound(SoundEvents.GENERIC_EXPLODE.value(), 4.0F, 0.40F);
    }

    private void syncNodes(ServerLevel level, List<MobDeclaration.HitboxPart> specs, boolean[] broken,
                           DragonArmorNodeEntity[] live, DragonArmorNodeEntity.Kind kind, float maxHp,
                           int slotBase, List<String> boneNames) {
        for (int i = 0; i < specs.size(); i++) {
            if (broken[i]) {
                if (live[i] != null && !live[i].isRemoved()) live[i].discard();
                live[i] = null;
                continue;
            }
            DragonArmorNodeEntity node = live[i];
            if (node == null || node.isRemoved() || node.level() != level) {
                DragonArmorNodeEntity fresh = ModEntities.DRAGON_ARMOR_NODE.create(level);
                if (fresh != null) {
                    int slot = slotBase + i;
                    String bone = slot < boneNames.size() ? boneNames.get(slot) : "";
                    fresh.configure(boss, specs.get(i), kind, maxHp, slot, bone);
                    level.addFreshEntity(fresh);
                    live[i] = fresh;
                }
            } else {
                node.syncToParent();
            }
        }
    }

    public void reset() {
        cleanup();
        boss.setNoGravity(false);
        stage = STAGE_SHACKLES;
        phase1MiniShrinesSpawned = false;
        shrineWave1Spawned = false;
        shrineWave2Spawned = false;
        phase3ShrinesSpawned = false;
        skyRideTriggered = false;
        skyRideWon = false;
        skyRideDescending = false;
        skyGroundY = 0.0;
        skyRideTicks = 0;
        spineTimerTicks = 0;
        staggerTimerTicks = 0;
        transitionLockTicks = 0;
        regenPausedTicks = 0;
        wasFlightActive = false;
        activeNodeEventSlot = -1;
        nextNodeEventAt = 0L;
        spineEventCursor = 0;
        coopEventCooldown = 360;
        coopEventIndex = 0;
        activeSoakTicks = 0;
        activeValveTicks = 0;
        valveChargeTicks = 0;
        activeTetherTicks = 0;
        activeEyeTicks = 0;
        spawnIntroTicks = 0;
        fleeStrikeTimers.clear();
        fleeStrikePendingPos.clear();
        fleeStrikeWindup.clear();
        lastPlayerOverheadAt.clear();
        lastBrandAt.clear();
        emberBrands.clear();
        soakTargetId = null;
        tetherPlayerA = null;
        tetherPlayerB = null;
        turnActiveTicks = 0;
        turnCooldownTicks = 20;
        turnStartYaw = 0.0F;
        turnTargetDelta = 0.0F;
        turnDir = 0;
        lastAttackedLegSlot = -1;
        reactiveStompCooldown = 50;
        bellyMeltdownCooldown = 60;
        archerCounterCooldown = 140;
        flankCounterCooldown = 70;
        rearTailCooldown = 65;
        skywardBackBreathCooldown = 95;
        downedActionTicks = 0;
        archerToggle = false;
        backHazardCooldown = 60;
        backHazardWindup = 0;
        spineBeatKind = 0;
        spineCycleIndex = 0;
        spineSplitRight = false;
        spineRollAnchor = Vec3.ZERO;
        spineFissureOrigin = Vec3.ZERO;
        backHazardSpots.clear();
        groundSigilCooldown = 90;
        groundSigilWindup = 0;
        groundSigilPos = Vec3.ZERO;
        groundHazardCooldown = 70;
        groundHazardWindup = 0;
        groundHazardKind = 0;
        groundHazardSpots.clear();
        groundRiftCooldown = 200;
        continuousBackMobCooldown = 110;
        bellyToggle = false;
        phase2Unlocked = false;
        phase3Entered = false;
        phase3Unlocked = false;
        phase5HeartUnlocked = false;
        uprightBackState = BACK_CLOSED;
        uprightBackTicks = 0;
        tailDescentTicks = 0;
        currentShrineWaveTotal = 0;
        knockdownDamageAccum = 0.0F;
        staggerReturnStage = STAGE_EXPOSED;
        dorsalValveTicks = 0;
        dorsalValveCharge = 0;
        uprightBackHazardCooldown = 65;
        uprightBackHazardWindup = 0;
        boss.setShrinesActiveSynced(false);
        boss.setUprightBackState(BACK_CLOSED);
        boss.setStageVulnerableSynced(false);
        boss.setEncounterStage(STAGE_SHACKLES);
        for (int i = 0; i < clampBroken.length; i++) clampBroken[i] = false;
        for (int i = 0; i < woundBrokenThisCycle.length; i++) woundBrokenThisCycle[i] = false;
        for (int i = 0; i < plateBroken.length; i++) plateBroken[i] = false;
        for (int i = 0; i < conduitBroken.length; i++) conduitBroken[i] = false;
        for (int i = 0; i < wingPinBroken.length; i++) wingPinBroken[i] = false;
        for (int i = 0; i < dorsalVentBroken.length; i++) dorsalVentBroken[i] = false;
        lastSyncedArmorState = "";
        syncArmorBoneState();
    }

    public void cleanup() {
        hud.clear();
        clearClamps();
        clearWounds();
        clearPlates();
        clearConduits();
        clearWingPins();
        clearDorsalVents();
        ColossusClimbableBody.clearTiles(walkablePlatforms);
        clearShrines();
        clearAdds();
    }

    private void clearClamps() { clearNodeArray(activeClamps); }
    private void clearWounds() { clearNodeArray(activeWounds); }
    private void clearPlates() { clearNodeArray(activePlates); }
    private void clearConduits() { clearNodeArray(activeConduits); }
    private void clearWingPins() { clearNodeArray(activeWingPins); }

    private static void clearNodeArray(DragonArmorNodeEntity[] arr) {
        for (int i = 0; i < arr.length; i++) {
            if (arr[i] != null && !arr[i].isRemoved()) arr[i].discard();
            arr[i] = null;
        }
    }

    /** Removes every Shrine cleanly on phase change, new wave, or reset. */
    private void clearShrines() {
        for (WorldBreakerShrineEntity s : activeShrines) {
            if (s != null && !s.isRemoved()) s.discard();
        }
        activeShrines.clear();
        currentShrineWaveTotal = 0;
    }

    /** Visibly shatters all live Shrines/Seals when the top team completes an Upright Dorsal Vent overload! */
    private void overloadActiveShrines(ServerLevel level) {
        if (activeShrines.isEmpty()) {
            return;
        }
        for (WorldBreakerShrineEntity s : activeShrines) {
            if (s != null && !s.isRemoved()) {
                level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, s.getX(), s.getY() + 2.8, s.getZ(), 28, 1.4, 1.2, 1.4, 0.12);
                level.sendParticles(ParticleTypes.END_ROD, s.getX(), s.getY() + 3.2, s.getZ(), 18, 1.1, 1.0, 1.1, 0.10);
                s.discard();
            }
        }
        activeShrines.clear();
        boss.playSound(SoundEvents.BEACON_DEACTIVATE, 3.2F, 0.72F);
    }

    /** Saves persistent raid-progression flags to NBT so world reloads never reset mid-fight boss progress! */
    public void save(CompoundTag root) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("stage", stage);
        tag.putFloat("lockedSpineYaw", lockedSpineYaw);
        tag.putInt("clampMask", packMask(clampBroken));
        tag.putInt("plateMask", packMask(plateBroken));
        tag.putInt("conduitMask", packMask(conduitBroken));
        tag.putBoolean("phase2Unlocked", phase2Unlocked);
        tag.putBoolean("phase3Entered", phase3Entered);
        tag.putBoolean("phase3Unlocked", phase3Unlocked);
        tag.putBoolean("phase5HeartUnlocked", phase5HeartUnlocked);
        tag.putBoolean("skyRideTriggered", skyRideTriggered);
        tag.putBoolean("phase1MiniShrinesSpawned", phase1MiniShrinesSpawned);
        tag.putBoolean("shrineWave1Spawned", shrineWave1Spawned);
        tag.putBoolean("shrineWave2Spawned", shrineWave2Spawned);
        tag.putBoolean("phase3ShrinesSpawned", phase3ShrinesSpawned);
        tag.putFloat("knockdownDamageAccum", knockdownDamageAccum);
        tag.putInt("staggerReturnStage", staggerReturnStage);
        tag.putBoolean("spawnIntroPlayed", spawnIntroPlayed);
        root.put("mobs_ld_wb", tag);
    }

    /** Restores raid-progression flags on world reload, landing safely out of transient midair/stagger states. */
    public void load(CompoundTag root) {
        if (!root.contains("mobs_ld_wb")) {
            return;
        }
        CompoundTag tag = root.getCompound("mobs_ld_wb");
        int savedStage = tag.getInt("stage");
        int savedReturn = tag.contains("staggerReturnStage") ? tag.getInt("staggerReturnStage") : STAGE_EXPOSED;
        staggerReturnStage = savedReturn == STAGE_HEART_FINALE ? STAGE_HEART_FINALE : STAGE_EXPOSED;
        // Settle transient states (Sky-Ride or Stagger-Downed) cleanly onto grounded equivalent on reload
        if (savedStage == STAGE_SKY_RIDE) {
            savedStage = STAGE_WOUNDED_LEGS;
        } else if (savedStage == STAGE_STAGGER_DOWNED) {
            savedStage = staggerReturnStage;
        }
        stage = Mth.clamp(savedStage, STAGE_SHACKLES, STAGE_WOUNDED_LEGS);
        lockedSpineYaw = tag.getFloat("lockedSpineYaw");
        unpackMask(tag.getInt("clampMask"), clampBroken);
        unpackMask(tag.getInt("plateMask"), plateBroken);
        unpackMask(tag.getInt("conduitMask"), conduitBroken);
        phase2Unlocked = tag.getBoolean("phase2Unlocked");
        phase3Entered = tag.getBoolean("phase3Entered");
        phase3Unlocked = tag.getBoolean("phase3Unlocked");
        phase5HeartUnlocked = tag.getBoolean("phase5HeartUnlocked");
        skyRideTriggered = tag.getBoolean("skyRideTriggered");
        phase1MiniShrinesSpawned = tag.getBoolean("phase1MiniShrinesSpawned");
        shrineWave1Spawned = tag.getBoolean("shrineWave1Spawned");
        shrineWave2Spawned = tag.getBoolean("shrineWave2Spawned");
        phase3ShrinesSpawned = tag.getBoolean("phase3ShrinesSpawned");
        knockdownDamageAccum = Math.max(0.0F, tag.getFloat("knockdownDamageAccum"));
        spawnIntroPlayed = tag.getBoolean("spawnIntroPlayed");
        if (stage == STAGE_SPINE) {
            spineTimerTicks = SPINE_WINDOW_TICKS;
        }
        boss.setEncounterStage(stage);
        boss.setStageVulnerableSynced(isStageConditionFulfilled());
        lastSyncedArmorState = "";
        syncArmorBoneState();
    }

    private static int packMask(boolean[] arr) {
        int m = 0;
        for (int i = 0; i < arr.length; i++) {
            if (arr[i]) m |= (1 << i);
        }
        return m;
    }

    private static void unpackMask(int mask, boolean[] arr) {
        for (int i = 0; i < arr.length; i++) {
            arr[i] = (mask & (1 << i)) != 0;
        }
    }

    /** Human-readable live diagnostic status for {@code /mobs_ld wb status}. */
    public String debugStatusSummary() {
        float hpPct = 100.0F * boss.getHealth() / Math.max(1.0F, boss.getMaxHealth());
        return String.format(
                "WB[stage=%d, hp=%.1f%%, unlocked=%s, shrines=%d, backState=%d, clamps=%d/4, plates=%d/3, conduits=%d/2, vents=%d/2, adds=%d]",
                stage, hpPct, isStageConditionFulfilled(), countLiveShrines(), uprightBackState,
                countBroken(clampBroken), countBroken(plateBroken), countBroken(conduitBroken),
                countBroken(dorsalVentBroken), summonedAdds.size());
    }

    /** Operator QA helper for {@code /mobs_ld wb stage <name>} to inspect any phase or set-piece directly in-game! */
    public boolean forceDebugStage(ServerLevel level, String target) {
        float maxHp = boss.getMaxHealth();
        return switch (target.toLowerCase(java.util.Locale.ROOT)) {
            case "shackles", "phase1" -> {
                reset();
                boss.applyScriptedEncounterHealth(maxHp);
                yield true;
            }
            case "spine" -> {
                markAllBroken(clampBroken);
                boss.applyScriptedEncounterHealth(maxHp * PHASE1_CLAMP_FLOOR);
                enterSpineStage(level, true);
                yield true;
            }
            case "sky_ride", "skyride" -> {
                markAllBroken(clampBroken);
                plateBroken[0] = true;
                skyRideTriggered = true;
                boss.applyScriptedEncounterHealth(maxHp * 0.84F);
                enterSkyRideStage(level);
                yield true;
            }
            case "phase2" -> {
                markAllBroken(clampBroken);
                markAllBroken(plateBroken);
                boss.applyScriptedEncounterHealth(maxHp * (PHASE2_THRESHOLD - 0.01F));
                enterExposedStage(level, false);
                yield true;
            }
            case "phase3" -> {
                markAllBroken(clampBroken);
                markAllBroken(plateBroken);
                stage = STAGE_EXPOSED;
                phase2Unlocked = true;
                phase3Entered = true;
                phase3Unlocked = false;
                phase3ShrinesSpawned = true;
                shrineWave1Spawned = true;
                knockdownDamageAccum = 0.0F;
                boss.setEncounterStage(STAGE_EXPOSED);
                boss.applyScriptedEncounterHealth(maxHp * (PHASE3_THRESHOLD - 0.01F));
                int count = shrineCountForHpRatio(PHASE3_THRESHOLD);
                spawnShrineWave(level, count, shrineRingRadius(count), "phase3");
                yield true;
            }
            case "phase4", "core" -> {
                markAllBroken(clampBroken);
                markAllBroken(plateBroken);
                for (int i = 0; i < conduitBroken.length; i++) conduitBroken[i] = false;
                boss.applyScriptedEncounterHealth(maxHp * (PHASE4_CORE_THRESHOLD - 0.01F));
                enterCoreStage(level);
                yield true;
            }
            case "phase5", "heart" -> {
                markAllBroken(clampBroken);
                markAllBroken(plateBroken);
                markAllBroken(conduitBroken);
                boss.applyScriptedEncounterHealth(maxHp * (HEART_THRESHOLD - 0.01F));
                enterHeartFinaleStage(level);
                yield true;
            }
            case "upright_back", "back" -> {
                openUprightBackSiege(level, false);
                yield true;
            }
            case "tail_descent", "descend" -> {
                beginTailDescentGrace(level, true);
                yield true;
            }
            case "unlock" -> {
                overloadActiveShrines(level);
                phase2Unlocked = true;
                phase3Unlocked = true;
                phase5HeartUnlocked = true;
                boss.setStageVulnerableSynced(isStageConditionFulfilled());
                yield true;
            }
            default -> false;
        };
    }

    private void clearAdds() {
        if (boss.level() instanceof ServerLevel server) {
            for (UUID id : summonedAdds) {
                Entity e = server.getEntity(id);
                if (e != null && !e.isRemoved()) e.discard();
            }
        }
        summonedAdds.clear();
    }

    private void pruneDeadShrinesAndAdds(ServerLevel level) {
        activeShrines.removeIf(s -> s == null || s.isRemoved() || !s.isAlive());
        Iterator<UUID> it = summonedAdds.iterator();
        while (it.hasNext()) {
            Entity e = level.getEntity(it.next());
            if (e == null || e.isRemoved() || !e.isAlive()) it.remove();
        }
    }

    private int countLiveShrines() {
        int n = 0;
        for (WorldBreakerShrineEntity s : activeShrines) {
            if (s != null && s.isAlive() && !s.isRemoved()) n++;
        }
        return n;
    }

    private static void markNodeSlot(DragonArmorNodeEntity[] live, boolean[] broken, DragonArmorNodeEntity node) {
        for (int i = 0; i < live.length; i++) {
            if (live[i] == node) {
                broken[i] = true;
                live[i] = null;
                return;
            }
        }
        // Fallback by armorSlot offset in case reference identity differed during reload/kill
        int raw = node.armorSlot();
        int idx = switch (node.nodeKind()) {
            case LEG_CLAMP, LEG_WOUND -> raw;
            case SPINE_PLATE -> raw - 4;
            case CHEST_CONDUIT -> raw - 7;
            case WING_PIN -> raw - 9;
            case DORSAL_VENT -> raw - 11;
        };
        if (idx >= 0 && idx < broken.length) {
            broken[idx] = true;
            if (idx < live.length) {
                live[idx] = null;
            }
        }
    }

    private static void markAllBroken(boolean[] arr) {
        for (int i = 0; i < arr.length; i++) arr[i] = true;
    }

    private static int countBroken(boolean[] arr) {
        int n = 0;
        for (boolean b : arr) if (b) n++;
        return n;
    }

    /**
     * A raid-wide mechanic or phase change: only a bell for the fighters in range. What to do is on the raid panel and
     * drawn on the ground; nothing goes to chat or across the middle of the screen.
     */
    private void raidWarning(ServerLevel level, String id) {
        hud.warning(level, id);
    }

    /** Players riding the dragon (downed spine, sky deck or standing back), the audience of back mechanics. */
    private List<ServerPlayer> backRiders(ServerLevel level) {
        List<ServerPlayer> riders = new ArrayList<>();
        for (ServerPlayer sp : level.players()) {
            if (!sp.isAlive() || sp.isSpectator() || sp.isCreative()) continue;
            double horiz = Math.hypot(sp.getX() - boss.getX(), sp.getZ() - boss.getZ());
            double dy = sp.getY() - boss.getY();
            if (horiz <= 28.0 && dy >= 4.2 && dy <= 18.5) {
                riders.add(sp);
            }
        }
        return riders;
    }

    /** Tells each rider about a back mechanic: the short headline mid-screen, the explanation on the action bar. */
    private void warnRiders(ServerLevel level, List<ServerPlayer> riders, String headlineKey, Component details) {
        Component headline = Component.translatable(headlineKey).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
        for (ServerPlayer sp : riders) {
            hud.personal(sp, details, headline);
        }
    }

    /**
     * Refreshes the raid panel twice a second: the phase and stage, what the raid must do right now with its progress
     * or timer, and countdown bars for the mechanics that are running or coming. Hidden outside combat.
     */
    private void tickObjectiveBar(ServerLevel level) {
        if (!boss.combat().engaged() || boss.isDeadOrDying()) {
            hud.hideObjective();
            return;
        }
        if (level.getGameTime() % 10L != 0L) {
            return;
        }
        String o = "mobs_ld.raid.molten_world_breaker.objective.";
        String r = "mobs_ld.raid.molten_world_breaker.";
        Component text;
        float progress;
        String stageKey;
        net.minecraft.world.BossEvent.BossBarColor color = net.minecraft.world.BossEvent.BossBarColor.BLUE;
        int argb = 0xFF4FB6FF;
        int liveShrines = countLiveShrines();
        switch (stage) {
            case STAGE_SHACKLES -> {
                int broken = countBroken(clampBroken);
                text = Component.translatable(o + "clamps", broken, LEG_CLAMP_SPECS.size());
                progress = broken / (float) LEG_CLAMP_SPECS.size();
                stageKey = "shackles";
                argb = 0xFFFFB347;
            }
            case STAGE_WOUNDED_LEGS -> {
                int broken = countBroken(woundBrokenThisCycle);
                text = Component.translatable(o + "wounds", broken, LEG_CLAMP_SPECS.size());
                progress = broken / (float) LEG_CLAMP_SPECS.size();
                color = net.minecraft.world.BossEvent.BossBarColor.RED;
                stageKey = "wounded";
                argb = 0xFFFF4A3A;
            }
            case STAGE_SPINE -> {
                text = Component.translatable(o + "spine", countBroken(plateBroken), SPINE_PLATE_SPECS.size(),
                        Mth.ceil(spineTimerTicks / 20.0F));
                progress = spineTimerTicks / (float) SPINE_WINDOW_TICKS;
                color = net.minecraft.world.BossEvent.BossBarColor.YELLOW;
                stageKey = "spine";
                argb = 0xFFFFD84A;
            }
            case STAGE_SKY_RIDE -> {
                text = Component.translatable(o + "sky_ride", countBroken(wingPinBroken), WING_PIN_SPECS.size(),
                        Mth.ceil(skyRideTicks / 20.0F));
                progress = skyRideTicks / (float) SKY_RIDE_TICKS;
                color = net.minecraft.world.BossEvent.BossBarColor.WHITE;
                stageKey = "sky_ride";
                argb = 0xFFBFE8FF;
            }
            case STAGE_STAGGER_DOWNED -> {
                text = Component.translatable(o + "stagger", Mth.ceil(staggerTimerTicks / 20.0F));
                progress = staggerTimerTicks / (float) STAGGER_DOWNED_TICKS;
                color = net.minecraft.world.BossEvent.BossBarColor.GREEN;
                stageKey = "stagger";
                argb = 0xFF6BFF7A;
            }
            case STAGE_CORE -> {
                stageKey = "core";
                if (liveShrines > 0) {
                    int total = Math.max(liveShrines, currentShrineWaveTotal);
                    int broken = Math.max(0, total - liveShrines);
                    text = Component.translatable(o + "obelisks", broken, total);
                    progress = broken / (float) total;
                    color = net.minecraft.world.BossEvent.BossBarColor.PURPLE;
                    argb = 0xFFB36BFF;
                } else {
                    text = Component.translatable(o + "conduits", countBroken(conduitBroken), CHEST_CONDUIT_SPECS.size());
                    progress = countBroken(conduitBroken) / (float) CHEST_CONDUIT_SPECS.size();
                    argb = 0xFFFF7A1A;
                }
            }
            case STAGE_HEART_FINALE -> {
                stageKey = "heart";
                if (phase5HeartUnlocked && liveShrines <= 0) {
                    float knockProg = Mth.clamp(knockdownDamageAccum / knockdownDamageThreshold(boss.getMaxHealth()), 0.0F, 1.0F);
                    text = Component.translatable(o + "heart", Math.round(knockProg * 100.0F));
                    progress = knockProg;
                    color = net.minecraft.world.BossEvent.BossBarColor.RED;
                    argb = 0xFFFF3355;
                } else {
                    int total = Math.max(Math.max(1, liveShrines), currentShrineWaveTotal);
                    int broken = Math.max(0, total - liveShrines);
                    text = Component.translatable(o + "seals", broken, total);
                    progress = broken / (float) total;
                    color = net.minecraft.world.BossEvent.BossBarColor.PURPLE;
                    argb = 0xFFB36BFF;
                }
            }
            default -> {
                stageKey = "exposed";
                boolean unlocked = isStageConditionFulfilled();
                if (unlocked) {
                    float knockProg = Mth.clamp(knockdownDamageAccum / knockdownDamageThreshold(boss.getMaxHealth()), 0.0F, 1.0F);
                    text = Component.translatable(o + "weakpoints", Math.round(knockProg * 100.0F));
                    progress = knockProg;
                    color = net.minecraft.world.BossEvent.BossBarColor.GREEN;
                    argb = 0xFF6BFF7A;
                } else if (liveShrines > 0) {
                    int total = Math.max(liveShrines, currentShrineWaveTotal);
                    int broken = Math.max(0, total - liveShrines);
                    text = Component.translatable(o + "shrines", broken, total);
                    progress = broken / (float) total;
                    color = net.minecraft.world.BossEvent.BossBarColor.PURPLE;
                    argb = 0xFFB36BFF;
                } else {
                    text = Component.translatable(o + "vents", countBroken(dorsalVentBroken), UPRIGHT_VENT_SPECS.size());
                    progress = countBroken(dorsalVentBroken) / (float) UPRIGHT_VENT_SPECS.size();
                    argb = 0xFF3CEBFF;
                }
            }
        }

        // Countdown bars, like a WoW boss mod: what is running now and what comes next.
        List<RaidHudStatePayload.Timer> timers = new ArrayList<>();
        String t = r + "timer.";
        if (activeEyeTicks > 0) {
            timers.add(new RaidHudStatePayload.Timer("storm_eye", Component.translatable(t + "storm_eye"),
                    activeEyeTicks, STORM_EYE_WINDUP_TICKS, 0xFF7FD4FF, true, true));
        }
        if (activeSoakTicks > 0) {
            timers.add(new RaidHudStatePayload.Timer("soak", Component.translatable(t + "soak"),
                    activeSoakTicks, COOP_SOAK_TICKS, 0xFF3CEBFF, true, true));
        }
        if (activeTetherTicks > 0) {
            timers.add(new RaidHudStatePayload.Timer("tether", Component.translatable(t + "tether"),
                    activeTetherTicks, COOP_TETHER_TICKS, 0xFFFF9A3C, true, true));
        }
        if (activeValveTicks > 0) {
            timers.add(new RaidHudStatePayload.Timer("valve", Component.translatable(t + "valve"),
                    activeValveTicks, COOP_VALVE_TICKS, 0xFF2EE888, true, false));
            timers.add(new RaidHudStatePayload.Timer("valve_charge", Component.translatable(t + "valve_charge"),
                    Math.max(0, COOP_VALVE_CHARGE_TICKS - valveChargeTicks), COOP_VALVE_CHARGE_TICKS, 0xFFA8FFCE,
                    false, false));
        }
        // No "next mechanic" clock: its cooldown only runs while he is idle, so it froze mid-fight and lied.
        // The back clocks stand still while he flies, so the client must not run them on by itself then.
        boolean backClockRuns = !boss.combat().flightControlActive();
        if (uprightBackState == BACK_UPRIGHT_VENTS) {
            timers.add(new RaidHudStatePayload.Timer("back_open", Component.translatable(t + "back_open"),
                    uprightBackTicks, UPRIGHT_BACK_WINDOW_TICKS, 0xFF3CEBFF, backClockRuns, false));
        } else if (uprightBackState == BACK_TAIL_DESCENT) {
            timers.add(new RaidHudStatePayload.Timer("back_descent", Component.translatable(t + "back_descent"),
                    tailDescentTicks, TAIL_DESCENT_GRACE_TICKS, 0xFFFF5A3C, backClockRuns, true));
        }

        int phase = Math.max(1, Math.min(5, boss.combat().phase() + 1));
        Component header = Component.translatable(r + "header", phase,
                Component.translatable(r + "stage." + stageKey));
        // Clients without the mod's HUD read it all from one vanilla boss bar, so the back window rides along there.
        MutableComponent line = text.copy();
        if (uprightBackState == BACK_UPRIGHT_VENTS) {
            line.append(Component.translatable(o + "back_open", Mth.ceil(uprightBackTicks / 20.0F)));
        } else if (uprightBackState == BACK_TAIL_DESCENT) {
            line.append(Component.translatable(o + "back_descent", Mth.ceil(tailDescentTicks / 20.0F)));
        }
        hud.state(level, phase, header, text, line, progress, argb, color, timers);
    }

    private static Component zoneOnYou() {
        return Component.translatable("mobs_ld.raid.molten_world_breaker.hint.zone_on_you").withStyle(ChatFormatting.RED);
    }

    /** Explains to an attacker why a hit was shrugged off, on their action bar (throttled per player). */
    private void hintAttacker(DamageSource source, Component message) {
        if (source.getEntity() instanceof ServerPlayer player) {
            hud.hint(player, message);
        }
    }
}
