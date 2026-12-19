package net.ledok.mobs_ld.mob.host.dragon;

import com.mojang.logging.LogUtils;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.ledok.mobs_ld.entity.threat.StealthCompat;
import net.ledok.mobs_ld.mixin.MobGoalsAccessor;
import net.ledok.mobs_ld.mixin.dragon.EndDragonFightAccessor;
import net.ledok.mobs_ld.mob.behaviour.MobBehaviour;
import net.ledok.mobs_ld.mob.behaviour.MobBehaviours;
import net.ledok.mobs_ld.mob.combat.Clouds;
import net.ledok.mobs_ld.mob.combat.CombatHost;
import net.ledok.mobs_ld.mob.combat.CombatTargets;
import net.ledok.mobs_ld.mob.combat.MobCombat;
import net.ledok.mobs_ld.mob.host.Head;
import net.ledok.mobs_ld.mob.host.HostAdapter;
import net.ledok.mobs_ld.mob.host.HostAdapters;
import net.ledok.mobs_ld.mob.host.HostSpec;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.TickTask;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonPhaseInstance;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhaseManager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Runs the ability engine on the vanilla Ender Dragon ({@code data/minecraft/mob_behaviour/ender_dragon.json}), whose
 * AI is its phase manager inside {@code EnderDragon.aiStep}, which never reaches the mob tick. The file names
 * {@code host.only_tagged}, so only tagged dragons (a datapack's own summon) are hosted; every other dragon never gets
 * a combat and stays fully vanilla. A hosted dragon keeps its entity, model, phases, flight, fireballs, breath, crystal
 * healing and death; the engine adds (EnderDragonHostMixin and the phase mixins apply it):
 * <ul>
 *   <li><b>Tick.</b> The engine, its threat targeting and the dragon's sensing tick from the head of its own
 *       {@code aiStep}, once per server tick ({@link #tickEngine}); a dragon is looked at for hosting on its first tick,
 *       after each reload and once a second ({@link #attachIfHosted}), so one tagged after it spawned is hosted within a
 *       second.</li>
 *   <li><b>Targets.</b> Who it strafes, charges and roars at comes from the engine: its threat target first, else the
 *       nearest player the engine allows ({@link #choosePlayer}, {@link #strafeTarget}); creative and spectating
 *       players, stealthed ones and those the engine refuses never become targets. Before anyone has threat it takes
 *       the nearest player within its follow range as its first target, as vanilla's circling would.</li>
 *   <li><b>Body.</b> {@code movement.style: vanilla}: its own phases fly it all the time, also during abilities. The
 *       {@code dragon_phase} event ({@link #move}) sets a phase from an ability; a strafe or charge may last at most
 *       {@code strafe_timeout} seconds, and beyond {@code leash} blocks from the arena centre it is sent back to its
 *       holding pattern.</li>
 *   <li><b>Keeping it.</b> In the End it becomes the fight's tracked dragon when the fight tracks no live one
 *       ({@code adopt}), and a chunk ticket keeps the chunks around it loaded while it lives there, so it can neither
 *       be taken for a stray nor be saved away in a chunk nobody loads. Its death is vanilla's; only the fight's
 *       bookkeeping is quiet unless {@code exit_portal} is set (no vanilla portal, gateway or egg).</li>
 *   <li><b>Bar.</b> The fight's own bar while it is the tracked dragon (styled by {@code boss.bar}); otherwise the
 *       engine's bar. Never both.</li>
 *   <li><b>Resets</b> keep its health and never walk it home ({@link #resetHeals}, {@link #walksHome}): a million
 *       hit points are the progress of a fight that spans sessions.</li>
 * </ul>
 */
public final class DragonAdapter implements HostAdapter {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final DragonAdapter INSTANCE = new DragonAdapter();
    /** The fight's own bar's look (EndDragonFight.dragonEvent), for parts the behaviour does not set. */
    private static final MobBehaviour.BossBar VANILLA_BAR = new MobBehaviour.BossBar(BossEvent.BossBarColor.PINK,
            BossEvent.BossBarOverlay.PROGRESS);
    /**
     * Keeps the chunks around a hosted dragon in the End loaded: one on its chunk, one on the chunk it is heading for
     * (keyed by its entity id).
     */
    private static final TicketType<Integer> TICKET = TicketType.create("mobs_ld_dragon", Integer::compareTo);
    /** Ticket distance: level 28, so chunks within 3 of the dragon's tick entities (its body spans about 20 blocks). */
    private static final int TICKET_DISTANCE = 5;
    /**
     * Ticket distance while nobody is in the End: level 31, its own chunk entity-ticking and the ring around it loaded
     * (25 chunks instead of up to 2 x 121). Vanilla stops ticking the End's entities 15 s after its last player leaves
     * anyway, so the dragon only needs to stay loaded and saved; when a player comes back, its chunk ticks again and the
     * full tickets return on its next tick.
     */
    private static final int QUIET_TICKET_DISTANCE = 2;
    /**
     * Ticks with no player in the End before the tickets shrink: under vanilla's 300 (when it stops ticking the End's
     * entities, this adapter included), long enough that a quick trip through a portal keeps everything as it was.
     */
    public static final int QUIET_AFTER_TICKS = 200;
    /** How far ahead (ticks of its current velocity) the second ticket goes, so it never flies into an unloaded chunk. */
    private static final double LOOKAHEAD_TICKS = 40.0;
    /** Ticks between first-target looks while it has no target. */
    private static final int FIRST_TARGET_INTERVAL = 10;
    /** Set while {@link #move} hands a strafe its own target, so {@link #strafeTarget} leaves that one alone. */
    private static boolean explicitStrafe;

    private DragonAdapter() {
    }

    /** Call from the mod initializer, before any world (or datapack) loads. */
    public static void register() {
        HostSpec.registerType(DragonHostOptions.TYPE, DragonHostOptions.CODEC);
        HostAdapters.register(EntityType.ENDER_DRAGON, INSTANCE);
        // Every way out of the level releases its ticket; a hosted dragon that is destroyed without vanilla ending its
        // fight (a datapack discarding it) leaves the fight marked over, or vanilla would spawn a fresh, untagged
        // dragon a minute later.
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (!(entity instanceof EnderDragon dragon) || !(CombatHost.of(dragon) instanceof MobCombat combat)
                    || combat.adapter() != INSTANCE) {
                return;
            }
            State state = combat.hostState(State.class, State::new);
            Entity.RemovalReason reason = dragon.getRemovalReason();
            if (reason == null && dragon.isAlive() && level.dimension() == Level.END && hosted(dragon) != null
                    && level.getServer().isRunning()) { // a stopping server unloads every chunk: not a stray (L3)
                // Not removed: it moved into a chunk that is not loaded (a /tp, a flight past every ticket) and the
                // level stopped tracking it. Such an entity is neither ticked nor ever saved until something loads
                // that chunk, so it would be lost at the next restart: keep it loaded where it is, and bring it home.
                strayed(dragon, level, state);
                return;
            }
            state.release();
            EndDragonFight fight = level.getDragonFight();
            if (reason != null && reason.shouldDestroy() && fight != null && dragon.getUUID().equals(fight.getDragonUUID())
                    && !((EndDragonFightAccessor) fight).mobs_ld$dragonKilled()) {
                endFightQuietly(fight, dragon, "it was removed (" + reason + ")");
            }
        });
    }

    /**
     * A hosted dragon left the loaded area without being removed (the level stopped tracking it): a ticket goes on its
     * chunk at once, so the chunk loads, the dragon is tracked, ticked and saved again; beyond its leash it is also
     * teleported back above the arena centre on the next server tick (its ticket moved there first), into its holding
     * pattern. Never kills or discards it.
     */
    private static void strayed(EnderDragon dragon, ServerLevel level, State state) {
        state.pin(level, dragon.chunkPosition(), dragon.getId());
        MobCombat combat = hosted(dragon);
        boolean recall = combat != null && !combat.handedOff() && beyondLeash(dragon, options(combat));
        LOGGER.warn("Mobs_LD: hosted Ender Dragon {} moved into an unloaded chunk at {}: chunk ticket placed{}",
                dragon.getUUID(), dragon.blockPosition().toShortString(), recall ? ", recalling it to the arena centre" : "");
        if (!recall) {
            return;
        }
        level.getServer().tell(new TickTask(level.getServer().getTickCount() + 1, () -> {
            if (dragon.isRemoved() || !dragon.isAlive() || dragon.level() != level) {
                return;
            }
            BlockPos origin = dragon.getFightOrigin();
            double x = origin.getX() + 0.5;
            double z = origin.getZ() + 0.5;
            double y = Mth.clamp(dragon.getY(), level.getMinBuildHeight() + 80.0, level.getMaxBuildHeight() - 16.0);
            state.pin(level, new ChunkPos(BlockPos.containing(x, y, z)), dragon.getId());
            dragon.moveTo(x, y, z, dragon.getYRot(), dragon.getXRot());
            dragon.setDeltaMovement(Vec3.ZERO);
            if (dragon.getPhaseManager().getCurrentPhase().getPhase() != EnderDragonPhase.DYING) {
                dragon.getPhaseManager().setPhase(EnderDragonPhase.HOLDING_PATTERN);
            }
            LOGGER.warn("Mobs_LD: recalled hosted Ender Dragon {} to {}", dragon.getUUID(), dragon.blockPosition().toShortString());
        }));
    }

    /**
     * The combat of a hosted dragon (a behaviour applies to it now), else null: always null for untagged dragons,
     * which never get a combat. Cheap: one field read for them.
     */
    public static MobCombat hosted(Mob dragon) {
        MobCombat combat = CombatHost.of(dragon);
        return combat != null && combat.adapter() == INSTANCE && combat.behaviour() != null ? combat : null;
    }

    /** The host options in effect now for a hosted dragon's combat (the defaults without a dragon host block). */
    public static DragonHostOptions options(MobCombat combat) {
        return combat.hostOptions() instanceof DragonHostOptions options ? options : DragonHostOptions.DEFAULTS;
    }

    /**
     * A dragon without a combat yet: attaches the engine if its type's behaviour applies to it (its tags pass the
     * file's {@code only_tagged}). Called from its AI step on its first tick, after each reload and once a second.
     */
    public static void attachIfHosted(EnderDragon dragon) {
        if (CombatHost.of(dragon) == null && MobBehaviours.forMob(dragon) != null && MobBehaviours.canHost(dragon)) {
            ((CombatHost) dragon).mobs_ld$combatOrCreate();
        }
    }

    /**
     * The engine's tick for a dragon, from the head of its {@code aiStep} (server side, once per tick): what
     * {@code Mob.serverAiStep} does for every other host, which the dragon never reaches. Its sensing (line-of-sight
     * cache) and target selector (threat targeting) tick first, as there. Not while it dies or has NoAI (vanilla's
     * phases stop then too); the death timeline runs from the death tick as for every host.
     */
    public static void tickEngine(EnderDragon dragon) {
        MobCombat combat = CombatHost.of(dragon);
        if (combat == null || combat.adapter() != INSTANCE || dragon.isNoAi() || dragon.isDeadOrDying()) {
            return;
        }
        if (combat.behaviour() != null) {
            boolean off = options(combat).handOff().active(dragon.getTags(), dragon.getHealth());
            if (off != combat.handedOff()) {
                LOGGER.info("Mobs_LD: hosted Ender Dragon {} {} (health {})", dragon.getUUID(),
                        off ? "is handed off to its datapack's death sequence; the engine stands down"
                                : "is back from the hand-off", dragon.getHealth());
                combat.setHandedOff(off);
            }
        } else if (combat.handedOff()) {
            combat.setHandedOff(false);
        }
        if (combat.handedOff()) {
            INSTANCE.tick(dragon); // only the chunk ticket and the End-fight tracking
            return;
        }
        if (combat.behaviour() != null) {
            dragon.getSensing().tick();
            GoalSelector targets = ((MobGoalsAccessor) dragon).mobs_ld$targetSelector();
            if ((dragon.tickCount + dragon.getId()) % 2 != 0 && dragon.tickCount > 1) {
                targets.tickRunningGoals(false);
            } else {
                targets.tick();
            }
        }
        if (INSTANCE.ready(dragon)) {
            combat.tick();
        }
        if (!dragon.isRemoved()) {
            INSTANCE.tick(dragon);
        }
    }

    // --- Targets ---

    /**
     * A vanilla phase looks for its nearest player under {@code conditions} (a holding pattern choosing whom to strafe,
     * a sitting dragon scanning for whom to roar at or charge): for a hosted dragon, the engine's target if it is a
     * player those conditions accept, else the nearest player the engine allows. Unhosted: vanilla's own search.
     */
    public static Player choosePlayer(Level level, TargetingConditions conditions, LivingEntity searcher, double x,
                                      double y, double z, Supplier<Player> vanilla) {
        if (!(searcher instanceof EnderDragon dragon) || !(hosted(dragon) instanceof MobCombat combat) || combat.handedOff()) {
            return vanilla.get();
        }
        if (dragon.getTarget() instanceof Player engine && allowed(combat, dragon, engine) && conditions.test(dragon, engine)) {
            return engine;
        }
        List<Player> allowed = new ArrayList<>();
        for (Player player : level.players()) {
            if (allowed(combat, dragon, player)) {
                allowed.add(player);
            }
        }
        return level.getNearestEntity(allowed, conditions, dragon, x, y, z);
    }

    /**
     * Whom a strafe goes after: for a hosted dragon its engine target (threat top, a taunt, a summon holding aggro)
     * whenever it has one it may attack, else {@code chosen} (vanilla's pick, already filtered by
     * {@link #choosePlayer}; a player the engine refuses is swapped for the nearest allowed one). A strafe a
     * {@code dragon_phase} event starts keeps the event's own target.
     */
    public static LivingEntity strafeTarget(EnderDragon dragon, LivingEntity chosen) {
        MobCombat combat = explicitStrafe ? null : hosted(dragon);
        if (combat == null || combat.handedOff()) {
            return chosen;
        }
        LivingEntity engine = dragon.getTarget();
        if (engine != null && engine != chosen && CombatTargets.isEnemy(dragon, engine) && !combat.refusesTarget(engine)
                && !StealthCompat.isHidden(engine)) {
            combat.trace("strafe aimed at " + engine.getName().getString() + " (threat) instead of "
                    + (chosen == null ? "nobody" : chosen.getName().getString()));
            return engine;
        }
        if (chosen instanceof Player player && !allowed(combat, dragon, player)) {
            // A player vanilla picked past the engine (the one who broke a crystal): the nearest allowed one instead;
            // with nobody else the strafe keeps vanilla's pick (it needs a target), and threat takes over next time.
            LivingEntity nearest = CombatTargets.pick(dragon, MobBehaviour.TargetRule.NEAREST);
            if (nearest != null) {
                return nearest;
            }
        }
        return chosen;
    }

    private static boolean allowed(MobCombat combat, EnderDragon dragon, Player player) {
        return player.isAlive() && !player.isSpectator() && !player.isCreative() && dragon.canAttack(player)
                && combat.mayTarget(player) && !combat.refusesTarget(player) && !StealthCompat.isHidden(player);
    }

    // --- Phase control ---

    /**
     * A {@code dragon_phase} event: sets the vanilla phase that does {@code move} ({@code target} for a strafe or
     * charge). Refused (false) while it dies, for a strafe or charge without a target or beyond its leash, a landing
     * while it already lands or sits, a take-off while it flies, and a breath unless it sits on the portal.
     */
    public static boolean move(EnderDragon dragon, MobCombat combat, DragonMove move, LivingEntity target) {
        EnderDragonPhaseManager phases = dragon.getPhaseManager();
        DragonPhaseInstance current = phases.getCurrentPhase();
        EnderDragonPhase<?> now = current.getPhase();
        if (now == EnderDragonPhase.DYING || dragon.isDeadOrDying() || combat.handedOff()) {
            return false;
        }
        boolean sitting = current.isSitting() && now != EnderDragonPhase.HOVERING;
        State state = combat.hostState(State.class, State::new);
        switch (move) {
            case HOLDING -> phases.setPhase(EnderDragonPhase.HOLDING_PATTERN);
            case STRAFE -> {
                if (target == null || beyondLeash(dragon, options(combat))) {
                    return false;
                }
                phases.setPhase(EnderDragonPhase.STRAFE_PLAYER);
                explicitStrafe = true;
                try {
                    phases.getPhase(EnderDragonPhase.STRAFE_PLAYER).setTarget(target);
                } finally {
                    explicitStrafe = false;
                }
                state.strafeTicks = 0;
            }
            case CHARGE -> {
                if (target == null || beyondLeash(dragon, options(combat))) {
                    return false;
                }
                phases.setPhase(EnderDragonPhase.CHARGING_PLAYER);
                phases.getPhase(EnderDragonPhase.CHARGING_PLAYER).setTarget(target.position());
                state.strafeTicks = 0;
            }
            case LAND -> {
                if (sitting || now == EnderDragonPhase.LANDING_APPROACH || now == EnderDragonPhase.LANDING
                        || combat.shielded()) {
                    return false;
                }
                phases.setPhase(EnderDragonPhase.LANDING_APPROACH);
            }
            case TAKEOFF -> {
                if (!current.isSitting()) {
                    return false;
                }
                phases.setPhase(EnderDragonPhase.TAKEOFF);
            }
            case BREATH -> {
                if (!sitting) {
                    return false;
                }
                phases.setPhase(EnderDragonPhase.SITTING_FLAMING);
            }
        }
        return true;
    }

    private static boolean beyondLeash(EnderDragon dragon, DragonHostOptions options) {
        if (options.leash() <= 0.0) {
            return false;
        }
        BlockPos origin = dragon.getFightOrigin();
        double dx = dragon.getX() - (origin.getX() + 0.5);
        double dz = dragon.getZ() - (origin.getZ() + 0.5);
        return dx * dx + dz * dz > options.leash() * options.leash();
    }

    // --- The fight in the End ---

    /**
     * Makes {@code dragon} the End's tracked fight dragon unless the fight already tracks another dragon that is alive
     * and loaded (an old one saved in a chunk nobody loads does not count): vanilla then keeps its bar on it, follows
     * its health and never takes it for a stray. Never spawns, kills or discards a dragon.
     */
    private static void adopt(EnderDragon dragon, ServerLevel level) {
        EndDragonFight fight = level.getDragonFight();
        if (fight == null) {
            return;
        }
        EndDragonFightAccessor access = (EndDragonFightAccessor) fight;
        UUID tracked = fight.getDragonUUID();
        if (dragon.getUUID().equals(tracked)) {
            if (access.mobs_ld$dragonKilled()) {
                access.mobs_ld$setDragonKilled(false);
                LOGGER.info("Mobs_LD: the End's fight had its dragon {} marked killed while it lives; marked alive again",
                        dragon.getUUID());
            }
            if (dragon.getDragonFight() != fight) {
                dragon.setDragonFight(fight);
            }
            return;
        }
        if (tracked != null && level.getEntity(tracked) instanceof EnderDragon other && other.isAlive()) {
            return; // another live, loaded dragon is the fight's: leave both alone
        }
        access.mobs_ld$setDragonUUID(dragon.getUUID());
        access.mobs_ld$setDragonKilled(false);
        access.mobs_ld$setTicksSinceDragonSeen(0);
        dragon.setDragonFight(fight);
        LOGGER.info("Mobs_LD: hosted Ender Dragon {} at {} is now the End's fight dragon (the fight tracked {})",
                dragon.getUUID(), dragon.blockPosition().toShortString(), tracked == null ? "none" : tracked + ", not loaded or dead");
    }

    /**
     * Vanilla is about to end the fight for {@code dragon} (its death animation finished, or {@code /kill}): exit
     * portal, a new gateway and, on the first kill, the egg. For a hosted dragon without {@code exit_portal} the fight
     * is only marked over (bar hidden), as if vanilla never tracked it; true = handled.
     * <p>
     * With {@code hand_off} tags that holds only when the dragon carries one of them, i.e. the datapack's death
     * sequence (which builds its own exit) really had it. Vanilla can kill it before the datapack sees it: a lethal hit
     * while it sits skips the hold at 1 HP, and vanilla's death phase sets it to 0 when it is over 150 blocks from the
     * portal, within 10 or touching a block. Suppressing vanilla's end then left the End with no exit portal and no
     * egg, so vanilla's end runs instead (logged).
     */
    public static boolean endFightOnDeath(EndDragonFight fight, EnderDragon dragon) {
        MobCombat combat = hosted(dragon);
        if (combat == null || options(combat).exitPortal() || !dragon.getUUID().equals(fight.getDragonUUID())) {
            return false;
        }
        HandOff handOff = options(combat).handOff();
        if (!handOff.tags().isEmpty() && !handOff.tagged(dragon.getTags())) {
            LOGGER.warn("Mobs_LD: hosted Ender Dragon {} died at {} without any of {}: its datapack's death sequence "
                            + "never took it, so vanilla builds the exit portal, gateway and egg instead",
                    dragon.getUUID(), dragon.blockPosition().toShortString(), handOff.tags());
            return false;
        }
        endFightQuietly(fight, dragon, "it died");
        return true;
    }

    private static void endFightQuietly(EndDragonFight fight, EnderDragon dragon, String why) {
        EndDragonFightAccessor access = (EndDragonFightAccessor) fight;
        access.mobs_ld$setDragonKilled(true);
        ServerBossEvent bar = access.mobs_ld$dragonEvent();
        bar.setProgress(0.0F);
        bar.setVisible(false);
        LOGGER.info("Mobs_LD: the End's fight is over for hosted Ender Dragon {} ({}); no vanilla exit portal, gateway or egg",
                dragon.getUUID(), why);
    }

    /** The landing approach, the landing and the sitting phases on the portal (not hovering, not dying). */
    private static boolean landsOrSits(EnderDragonPhase<?> phase) {
        return phase == EnderDragonPhase.LANDING_APPROACH || phase == EnderDragonPhase.LANDING
                || phase == EnderDragonPhase.SITTING_SCANNING || phase == EnderDragonPhase.SITTING_ATTACKING
                || phase == EnderDragonPhase.SITTING_FLAMING;
    }

    /** Whether a crystal's beam may heal {@code dragon}: always unhosted; with {@code crystal_heal} when hosted. */
    public static boolean crystalHeals(EnderDragon dragon) {
        MobCombat combat = hosted(dragon);
        return combat == null || options(combat).crystalHeal();
    }

    // --- Vanilla attack hooks ---

    /**
     * Whether a hosted dragon's strafe plays vanilla's fireball (its shoot sound and the fireball itself): always for an
     * unhosted dragon or {@code fireball: vanilla}. Asked before the sound, with no side effects.
     */
    public static boolean vanillaFireball(EnderDragon dragon) {
        MobCombat combat = hosted(dragon);
        return combat == null || combat.handedOff() || options(combat).fireball().mode() == FireballHook.Mode.VANILLA;
    }

    /**
     * The strafe is about to add its vanilla fireball: true = add it. With {@code fireball: off} nothing happens; with
     * abilities the shot counts, and the first entry that applies to it and can start starts at {@code target}.
     */
    public static boolean onStrafeFireball(EnderDragon dragon, LivingEntity target) {
        MobCombat combat = hosted(dragon);
        if (combat == null || combat.handedOff()) {
            return true;
        }
        FireballHook hook = options(combat).fireball();
        switch (hook.mode()) {
            case VANILLA -> {
                return true;
            }
            case OFF -> {
                combat.trace("strafe fireball: off");
                return false;
            }
            default -> {
            }
        }
        State state = combat.hostState(State.class, State::new);
        int shot = ++state.fireballShots;
        LivingEntity aim = target != null && target.isAlive() ? target : dragon.getTarget();
        String started = hook.pick(shot, name -> combat.startByHost(name, aim));
        combat.trace("strafe fireball #" + shot + (started != null ? ": " + started : ": no ability could start, skipped"));
        return false;
    }

    /**
     * Its sitting breath is about to add vanilla's cloud {@code vanilla}: true = add it. {@code off}: none; a cloud
     * spec: that cloud in its place; an ability: it starts at the dragon's target instead.
     */
    public static boolean onBreathCloud(EnderDragon dragon, Entity vanilla) {
        MobCombat combat = hosted(dragon);
        if (combat == null || combat.handedOff()) {
            return true;
        }
        BreathHook hook = options(combat).breath();
        switch (hook.mode()) {
            case VANILLA -> {
                return true;
            }
            case OFF -> combat.trace("breath cloud: off");
            case CLOUD -> {
                Clouds.spawn(dragon, vanilla.position(), hook.cloud().orElseThrow(), false);
                combat.trace("breath cloud: the host's cloud");
            }
            case ABILITY -> {
                String name = hook.ability().orElseThrow();
                boolean started = combat.startByHost(name, dragon.getTarget());
                combat.trace("breath: " + name + (started ? "" : " could not start"));
            }
        }
        return false;
    }

    // --- HostAdapter ---

    /** It has no attack_damage: R is 1 (its {@code loot_stage:damage_dealt} still scales what it deals). */
    @Override
    public double attackDamageFallback(Mob mob) {
        return 1.0;
    }

    /** A reset starts the {@code fireball} hook's shot count over. */
    @Override
    public void onReset(Mob mob) {
        if (CombatHost.of(mob) instanceof MobCombat combat) {
            combat.hostState(State.class, State::new).fireballShots = 0;
        }
    }

    /** {@code flying_only} abilities wait while it lands, sits or takes off. */
    @Override
    public boolean mayStart(Mob mob, String name) {
        if (!(mob instanceof EnderDragon dragon) || !(hosted(dragon) instanceof MobCombat combat)
                || !options(combat).flyingOnly().contains(name)) {
            return true;
        }
        EnderDragonPhase<?> now = dragon.getPhaseManager().getCurrentPhase().getPhase();
        return now == EnderDragonPhase.HOLDING_PATTERN || now == EnderDragonPhase.STRAFE_PLAYER;
    }

    @Override
    public boolean drivesOwnTick() {
        return true;
    }

    @Override
    public boolean resetHeals() {
        return false;
    }

    @Override
    public boolean walksHome() {
        return false;
    }

    /** Not while it dies (vanilla's DYING phase: a dragon at 0 health held at 1 until its death animation). */
    @Override
    public boolean ready(Mob mob) {
        return !(mob instanceof EnderDragon dragon)
                || dragon.getPhaseManager().getCurrentPhase().getPhase() != EnderDragonPhase.DYING;
    }

    /** Persistent; its follow range raised and its hands emptied at once. */
    @Override
    public void install(Mob mob) {
        if (!(mob instanceof EnderDragon dragon)) {
            return;
        }
        dragon.setPersistenceRequired();
        MobCombat combat = CombatHost.of(dragon);
        DragonHostOptions options = combat == null ? DragonHostOptions.DEFAULTS : options(combat);
        applyFollowRange(dragon, options.followRange());
        if (options.stripTotem()) {
            stripHands(dragon);
        }
        LOGGER.info("Mobs_LD: hosting Ender Dragon {} at {} in {}", dragon.getUUID(), dragon.blockPosition().toShortString(),
                dragon.level().dimension().location());
    }

    private static void applyFollowRange(EnderDragon dragon, double range) {
        AttributeInstance followRange = dragon.getAttribute(Attributes.FOLLOW_RANGE);
        if (followRange != null && followRange.getBaseValue() != range) {
            followRange.setBaseValue(range);
        }
    }

    private static void stripHands(EnderDragon dragon) {
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND}) {
            ItemStack held = dragon.getItemBySlot(slot);
            if (!held.isEmpty()) {
                LOGGER.info("Mobs_LD: removed {} from hosted Ender Dragon {}'s {}", held, dragon.getUUID(), slot.getName());
                dragon.setItemSlot(slot, ItemStack.EMPTY);
            }
        }
    }

    /** Its death phase, or the hand-off would pass now (audit L1: a same-tick kill must not heal it back). */
    @Override
    public boolean standsDownNow(Mob mob) {
        if (!(mob instanceof EnderDragon dragon) || !(CombatHost.of(dragon) instanceof MobCombat combat)
                || combat.behaviour() == null) {
            return false;
        }
        return dragon.isDeadOrDying()
                || dragon.getPhaseManager().getCurrentPhase().getPhase() == EnderDragonPhase.DYING
                || options(combat).handOff().active(dragon.getTags(), dragon.getHealth());
    }

    /**
     * After the engine's tick: the chunk ticket follows it, the leash and strafe watchdog, a first target while it has
     * none; once a second its follow range, hands and the End's fight (adoption). A dragon whose behaviour went away
     * only drops its ticket.
     */
    @Override
    public void tick(Mob mob) {
        if (!(mob instanceof EnderDragon dragon) || !(dragon.level() instanceof ServerLevel level)
                || !(CombatHost.of(dragon) instanceof MobCombat combat)) {
            return;
        }
        State state = combat.hostState(State.class, State::new);
        if (combat.behaviour() == null) {
            state.release();
            return;
        }
        DragonHostOptions options = options(combat);
        boolean inEnd = level.dimension() == Level.END;
        state.emptyTicks = inEnd && level.players().isEmpty() ? state.emptyTicks + 1 : 0;
        state.keepLoaded(dragon, level, inEnd, quiet(state.emptyTicks, dragon.isDeadOrDying()));
        if (!state.started || dragon.tickCount % 20 == 0) {
            state.started = true;
            applyFollowRange(dragon, options.followRange());
            if (options.stripTotem()) {
                stripHands(dragon);
            }
            if (inEnd && options.adopt()) {
                adopt(dragon, level);
            }
        }
        if (combat.handedOff()) {
            return; // its datapack flies it now: no leash, watchdog, landing refusal or first target
        }
        EnderDragonPhaseManager phases = dragon.getPhaseManager();
        EnderDragonPhase<?> now = phases.getCurrentPhase().getPhase();
        boolean outside = beyondLeash(dragon, options);
        if (outside && now != EnderDragonPhase.HOLDING_PATTERN && now != EnderDragonPhase.DYING
                && now != EnderDragonPhase.LANDING_APPROACH && now != EnderDragonPhase.LANDING) {
            phases.setPhase(EnderDragonPhase.HOLDING_PATTERN);
            combat.trace(String.format("beyond its leash (%.0f blocks from the centre, leash %.0f): %s -> holding pattern",
                    Math.hypot(dragon.getX() - dragon.getFightOrigin().getX(), dragon.getZ() - dragon.getFightOrigin().getZ()),
                    options.leash(), now));
            now = EnderDragonPhase.HOLDING_PATTERN;
        }
        if (outside != state.outside) {
            state.outside = outside;
            if (!outside) {
                combat.trace("back inside its leash");
            }
        }
        if (combat.shielded() && landsOrSits(now)) {
            // boss.shield holds: no landing (Stellarity's "invulnerable dragons keep circling"); it flies back up.
            phases.setPhase(EnderDragonPhase.HOLDING_PATTERN);
            combat.trace("shielded: " + now + " -> holding pattern");
            now = EnderDragonPhase.HOLDING_PATTERN;
        }
        if (options.strafeTimeout() > 0.0 && (now == EnderDragonPhase.STRAFE_PLAYER || now == EnderDragonPhase.CHARGING_PLAYER)) {
            if (++state.strafeTicks > Math.round(options.strafeTimeout() * 20.0)) {
                state.strafeTicks = 0;
                phases.setPhase(EnderDragonPhase.HOLDING_PATTERN);
                combat.trace(String.format("%s ran %.0f s: back to its holding pattern", now, options.strafeTimeout()));
            }
        } else {
            state.strafeTicks = 0;
        }
        if (dragon.getTarget() == null && !combat.returning() && dragon.tickCount % FIRST_TARGET_INTERVAL == 0) {
            LivingEntity first = CombatTargets.pick(dragon, MobBehaviour.TargetRule.NEAREST);
            if (first != null && combat.mayTarget(first) && !combat.refusesTarget(first)) {
                dragon.setTarget(first);
                combat.trace("first target: " + first.getName().getString());
            }
        }
    }

    /** The End fight's own bar while this dragon is the fight's tracked dragon; else none (the engine makes its own). */
    @Override
    public ServerBossEvent bossBar(Mob mob) {
        if (mob instanceof EnderDragon dragon && dragon.getDragonFight() instanceof EndDragonFight fight
                && dragon.getUUID().equals(fight.getDragonUUID())) {
            return ((EndDragonFightAccessor) fight).mobs_ld$dragonEvent();
        }
        return null;
    }

    @Override
    public MobBehaviour.BossBar defaultBarStyle() {
        return VANILLA_BAR;
    }

    /** It flies by its phases: no event may make it sink. */
    @Override
    public boolean holdsAltitude() {
        return true;
    }

    /** Its head part, where vanilla's fireballs and breath come from. */
    @Override
    public Optional<Vec3> muzzle(Mob mob, Head head) {
        if (head != Head.CENTER) {
            return Optional.empty();
        }
        return Optional.of(mob instanceof EnderDragon dragon ? dragon.head.getBoundingBox().getCenter() : mob.getEyePosition());
    }

    /** Its head turns with its flight; its look control never runs. */
    @Override
    public void aimHead(Mob mob, Head head, LivingEntity target) {
    }

    @Override
    public ResourceLocation hostType() {
        return DragonHostOptions.TYPE;
    }

    /** {@code /mobs_ld brain}: a dragon's hosting, phase, target, fight and ticket, one line each. */
    public static List<String> describe(EnderDragon dragon) {
        MobCombat combat = hosted(dragon);
        List<String> lines = new ArrayList<>();
        lines.add(dragon.getName().getString() + " " + dragon.getId() + " (" + dragon.getUUID() + "): "
                + (combat == null ? "not hosted (vanilla)" : "hosted") + ", phase "
                + dragon.getPhaseManager().getCurrentPhase().getPhase()
                + String.format(", %.0f blocks from the centre", Math.hypot(dragon.getX() - dragon.getFightOrigin().getX(),
                dragon.getZ() - dragon.getFightOrigin().getZ())));
        LivingEntity target = dragon.getTarget();
        lines.add("target: " + (target == null ? "none" : target.getName().getString())
                + (combat == null ? "" : ", engaged: " + combat.engaged() + ", ability: " + combat.currentAbility()));
        EndDragonFight fight = dragon.level() instanceof ServerLevel level ? level.getDragonFight() : null;
        lines.add("End fight: " + (fight == null ? "none in this level" : "tracks " + fight.getDragonUUID()
                + (dragon.getUUID().equals(fight.getDragonUUID()) ? " (this one)" : "") + ", killed: "
                + ((EndDragonFightAccessor) fight).mobs_ld$dragonKilled()));
        State state = CombatHost.of(dragon) instanceof MobCombat any ? any.hostState(State.class, State::new) : null;
        lines.add("chunk ticket: " + (state == null || state.ticketAt == null ? "none" : "at chunk " + state.ticketAt
                + (state.aheadAt != null && !state.aheadAt.equals(state.ticketAt) ? " and ahead at " + state.aheadAt : "")
                + (state.ticketDistance == QUIET_TICKET_DISTANCE ? " (quiet: nobody in the End)" : ""))
                + ", hands: " + dragon.getMainHandItem() + " / " + dragon.getOffhandItem());
        return lines;
    }

    /**
     * Whether the tickets shrink to the quiet one: nobody in the End for {@link #QUIET_AFTER_TICKS}, and not while it
     * dies (its death runs to the end on the full tickets).
     */
    public static boolean quiet(int emptyTicks, boolean dying) {
        return !dying && emptyTicks >= QUIET_AFTER_TICKS;
    }

    /** Per-dragon state (adapters are shared by every dragon). */
    private static final class State {
        private ServerLevel ticketLevel;
        private ChunkPos ticketAt;
        private ChunkPos aheadAt;
        private int ticketKey;
        private int ticketDistance = TICKET_DISTANCE;
        /** Ticks in a row with no player in the End. */
        private int emptyTicks;
        private boolean started;
        private boolean outside;
        private int strafeTicks;
        /** Strafe shots of this fight so far ({@code fireball} hook's {@code every}). */
        private int fireballShots;

        /**
         * Every tick: tickets on the dragon's chunk and on the chunk {@link #LOOKAHEAD_TICKS} of its flight ahead
         * ({@code wanted}), placed before the old ones go; or none. {@code quiet} (nobody in the End for a while):
         * one small ticket on its own chunk only.
         */
        void keepLoaded(EnderDragon dragon, ServerLevel level, boolean wanted, boolean quiet) {
            if (!wanted) {
                release();
                return;
            }
            if (quiet) {
                set(level, dragon.chunkPosition(), dragon.chunkPosition(), dragon.getId(), QUIET_TICKET_DISTANCE);
                return;
            }
            Vec3 ahead = dragon.position().add(dragon.getDeltaMovement().scale(LOOKAHEAD_TICKS));
            set(level, dragon.chunkPosition(), new ChunkPos(BlockPos.containing(ahead)), dragon.getId(), TICKET_DISTANCE);
        }

        /** One ticket on {@code at} only (a dragon the level stopped tracking, or one being recalled). */
        void pin(ServerLevel level, ChunkPos at, int key) {
            set(level, at, at, key, TICKET_DISTANCE);
        }

        private void set(ServerLevel level, ChunkPos at, ChunkPos ahead, int key, int distance) {
            if (at.equals(ticketAt) && ahead.equals(aheadAt) && level == ticketLevel && key == ticketKey
                    && distance == ticketDistance) {
                return;
            }
            level.getChunkSource().addRegionTicket(TICKET, at, distance, key);
            if (!ahead.equals(at)) {
                level.getChunkSource().addRegionTicket(TICKET, ahead, distance, key);
            }
            // Added first, then the old ones dropped: a chunk both keep (at the same distance) never loses its ticket.
            ServerLevel oldLevel = ticketLevel;
            ChunkPos oldAt = ticketAt;
            ChunkPos oldAhead = aheadAt;
            int oldKey = ticketKey;
            int oldDistance = ticketDistance;
            ticketLevel = level;
            ticketAt = at;
            aheadAt = ahead;
            ticketKey = key;
            ticketDistance = distance;
            if (oldLevel != null) {
                boolean other = oldLevel != level || oldKey != key || oldDistance != distance;
                if (oldAt != null && (other || (!oldAt.equals(at) && !oldAt.equals(ahead)))) {
                    oldLevel.getChunkSource().removeRegionTicket(TICKET, oldAt, oldDistance, oldKey);
                }
                if (oldAhead != null && !oldAhead.equals(oldAt)
                        && (other || (!oldAhead.equals(at) && !oldAhead.equals(ahead)))) {
                    oldLevel.getChunkSource().removeRegionTicket(TICKET, oldAhead, oldDistance, oldKey);
                }
            }
        }

        void release() {
            if (ticketLevel != null) {
                if (ticketAt != null) {
                    ticketLevel.getChunkSource().removeRegionTicket(TICKET, ticketAt, ticketDistance, ticketKey);
                }
                if (aheadAt != null && !aheadAt.equals(ticketAt)) {
                    ticketLevel.getChunkSource().removeRegionTicket(TICKET, aheadAt, ticketDistance, ticketKey);
                }
            }
            ticketLevel = null;
            ticketAt = null;
            aheadAt = null;
        }
    }
}
