package net.ledok.mobs_ld.mob.behaviour.event;

import com.mojang.datafixers.util.Either;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.mobs_ld.entity.attack.AttackZone;
import net.ledok.mobs_ld.entity.threat.ThreatHolder;
import net.ledok.mobs_ld.entity.threat.ThreatTargetGoal;
import net.ledok.mobs_ld.mixin.MobGoalsAccessor;
import net.ledok.mobs_ld.mob.LdMob;
import net.ledok.mobs_ld.mob.combat.AbilityRun;
import net.ledok.mobs_ld.mob.combat.Fighters;
import net.ledok.mobs_ld.mob.combat.MinionLinks;
import net.ledok.mobs_ld.mob.combat.MobCombat;
import net.ledok.mobs_ld.mob.combat.RuneSpots;
import net.ledok.mobs_ld.mob.combat.SummonBond;
import net.ledok.mobs_ld.mob.combat.SummonStats;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.IntUnaryOperator;

/**
 * Spawns adds. With only the original fields ({@code count} as a number, the offsets, {@code spread},
 * {@code max_alive} as a number) it works as summons always did: {@code count} entities at an offset from the mob
 * (forward/up/right in blocks, along its facing) with up to {@code spread} blocks of random scatter, at {@code at},
 * while fewer than {@code max_alive} of its adds live. Summoned mobs start on the summoner's aim target and are removed
 * when the summoner dies or resets. Spawning happens inside the summoner's own tick, which is how Arenas_LD recognises
 * minions of a run boss.
 *
 * <p>Every other field is optional and off by default (see docs/behaviour.md):
 * <ul>
 *   <li>{@code telegraph}: a rune (a circle) at each add's spot from {@code telegraph.from}, the adds rising at
 *       {@code at}; the wave (how many, where) is decided when the runes appear;</li>
 *   <li>{@code count} / {@code max_alive} as {@link Count} / {@link MaxAlive}: growing with the players fighting the
 *       mob ({@link Fighters});</li>
 *   <li>{@code placement}: spots on valid ground around the mob, its aim or each fighter ({@link Placement},
 *       {@link RuneSpots});</li>
 *   <li>{@code scale}: stats from the summoner's ({@link SummonStats});</li>
 *   <li>{@code loot} / {@code xp} false: the adds drop nothing (tags, so it survives saves);</li>
 *   <li>{@code bound}: the adds leave with their summoner even when it cannot reach them ({@link SummonBond});</li>
 *   <li>{@code target: rune_player}: each add first goes for the player its rune was placed for;</li>
 *   <li>{@code minion_link}: an add that is killed hurts its summoner, and the summoner takes more damage once all
 *       such adds are dead, until it summons again ({@link MinionLink}).</li>
 * </ul>
 *
 * @param maxAlive no more spawn while this many of the summoner's adds are still alive
 */
public record SummonEvent(double at, EntityPool pool, Count count, double forward, double up, double right,
                          double spread, MaxAlive maxAlive, boolean perType, Optional<Runes> telegraph,
                          Optional<Placement> placement, Optional<Scale> scale, boolean loot, boolean xp,
                          boolean bound, AddTarget target, Optional<MinionLink> minionLink, Optional<Launch> launch,
                          Optional<ArenaPads> arenaPads, Setup setup)
        implements AbilityEvent {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Runes without a {@code from} appear this long before the adds rise. */
    private static final double DEFAULT_LEAD = 1.0;
    /** A spot may lie this far below its centre's feet (a player's), so adds do not rise at the foot of a cliff. */
    private static final int RUNE_DROP = 6;
    /** Threat a {@code rune_player} add starts with on its player: one point of damage from anyone else beats it. */
    private static final double RUNE_PLAYER_THREAT = 1.0;

    /** Core positioning and cap fields (split so DFU's 16-field group limit is never exceeded). */
    private record Core(double at, EntityPool pool, Count count, double forward, double up, double right,
                        double spread, MaxAlive maxAlive, boolean perType) {
        private static final MapCodec<Core> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.DOUBLE.fieldOf("at").forGetter(Core::at),
                EntityPool.CODEC.forGetter(Core::pool),
                Count.CODEC.optionalFieldOf("count", Count.of(1)).forGetter(Core::count),
                Codec.DOUBLE.optionalFieldOf("forward", 0.0).forGetter(Core::forward),
                Codec.DOUBLE.optionalFieldOf("up", 0.0).forGetter(Core::up),
                Codec.DOUBLE.optionalFieldOf("right", 0.0).forGetter(Core::right),
                Codec.DOUBLE.optionalFieldOf("spread", 1.0).forGetter(Core::spread),
                MaxAlive.CODEC.optionalFieldOf("max_alive", MaxAlive.of(8)).forGetter(Core::maxAlive),
                Codec.BOOL.optionalFieldOf("per_type", false).forGetter(Core::perType)
        ).apply(i, Core::new));

        private static Core of(SummonEvent e) {
            return new Core(e.at, e.pool, e.count, e.forward, e.up, e.right, e.spread, e.maxAlive, e.perType);
        }
    }

    /** Optional wave, drop, bond, link, and throw-arc rules. */
    private record Rules(Optional<Runes> telegraph, Optional<Placement> placement, Optional<Scale> scale, boolean loot,
                         boolean xp, boolean bound, AddTarget target, Optional<MinionLink> minionLink,
                         Optional<Launch> launch, Optional<ArenaPads> arenaPads) {
        private static final MapCodec<Rules> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Runes.CODEC.optionalFieldOf("telegraph").forGetter(Rules::telegraph),
                Placement.CODEC.optionalFieldOf("placement").forGetter(Rules::placement),
                Scale.CODEC.optionalFieldOf("scale").forGetter(Rules::scale),
                Codec.BOOL.optionalFieldOf("loot", true).forGetter(Rules::loot),
                Codec.BOOL.optionalFieldOf("xp", true).forGetter(Rules::xp),
                Codec.BOOL.optionalFieldOf("bound", false).forGetter(Rules::bound),
                AddTarget.CODEC.optionalFieldOf("target", AddTarget.AIM).forGetter(Rules::target),
                MinionLink.CODEC.optionalFieldOf("minion_link").forGetter(Rules::minionLink),
                Launch.CODEC.optionalFieldOf("launch").forGetter(Rules::launch),
                ArenaPads.CODEC.optionalFieldOf("arena_pads").forGetter(Rules::arenaPads)
        ).apply(i, Rules::new));

        private static Rules of(SummonEvent e) {
            return new Rules(e.telegraph, e.placement, e.scale, e.loot, e.xp, e.bound, e.target, e.minionLink, e.launch, e.arenaPads);
        }
    }

    public static final MapCodec<SummonEvent> CODEC = RecordCodecBuilder.<SummonEvent>mapCodec(i -> i.group(
            Core.CODEC.forGetter(Core::of),
            Rules.CODEC.forGetter(Rules::of),
            Setup.CODEC.forGetter(SummonEvent::setup)
    ).apply(i, (c, r, setup) -> new SummonEvent(c.at, c.pool, c.count, c.forward, c.up, c.right, c.spread, c.maxAlive,
            c.perType, r.telegraph, r.placement, r.scale, r.loot, r.xp, r.bound, r.target, r.minionLink, r.launch,
            r.arenaPads, setup))).validate(event -> event.placement.filter(p -> p.around() == Placement.Around.POINTS && p.points().isEmpty())
            .isPresent() ? DataResult.error(() -> "A summon placed around 'points' needs a 'points' list")
            : DataResult.success(event));

    public SummonEvent(double at, EntityPool pool, Count count, double forward, double up, double right,
                       double spread, MaxAlive maxAlive, boolean perType, Optional<Runes> telegraph,
                       Optional<Placement> placement, Optional<Scale> scale, boolean loot, boolean xp,
                       boolean bound, AddTarget target, Optional<MinionLink> minionLink) {
        this(at, pool, count, forward, up, right, spread, maxAlive, perType, telegraph, placement, scale, loot, xp,
                bound, target, minionLink, Optional.empty(), Optional.empty(), Setup.NONE);
    }

    public SummonEvent(double at, ResourceLocation entity, Count count, double forward, double up, double right,
                       double spread, MaxAlive maxAlive, Optional<Runes> telegraph, Optional<Placement> placement,
                       Optional<Scale> scale, boolean loot, boolean xp, boolean bound, AddTarget target,
                       Optional<MinionLink> minionLink) {
        this(at, new EntityPool(entity, List.of()), count, forward, up, right, spread, maxAlive, false, telegraph,
                placement, scale, loot, xp, bound, target, minionLink, Optional.empty(), Optional.empty(), Setup.NONE);
    }

    public SummonEvent(double at, EntityPool pool, Count count, double forward, double up, double right,
                       double spread, MaxAlive maxAlive, boolean perType, Optional<Runes> telegraph,
                       Optional<Placement> placement, Optional<Scale> scale, boolean loot, boolean xp,
                       boolean bound, AddTarget target, Optional<MinionLink> minionLink, Optional<Launch> launch) {
        this(at, pool, count, forward, up, right, spread, maxAlive, perType, telegraph, placement, scale, loot, xp,
                bound, target, minionLink, launch, Optional.empty(), Setup.NONE);
    }

    public ResourceLocation entity() {
        return pool.primary();
    }

    @Override
    public String type() {
        return "summon";
    }

    @Override
    public double begin() {
        return Math.min(runeStart(telegraph), runeStart(arenaPads.map(ArenaPads::runes)));
    }

    @Override
    public double end() {
        return at;
    }

    private double runeStart(Optional<Runes> runes) {
        return runes.filter(r -> r.telegraph().show())
                .map(r -> r.telegraph().start(at, DEFAULT_LEAD)).orElse(at);
    }

    private Optional<ArenaPads> configuredPads(MobCombat combat) {
        return combat.summonPads().isEmpty() ? Optional.empty() : arenaPads;
    }

    // --- The wave ---

    /**
     * Live summons counted against this event's {@code max_alive}: all adds, or with {@code per_type} only adds of
     * this event's entity types ({@code entity} and its {@code alternatives}).
     */
    private int currentAlive(MobCombat combat) {
        if (!perType) {
            return combat.aliveSummons();
        }
        int alive = 0;
        for (ResourceLocation id : pool.ids()) {
            alive += combat.aliveSummons(id);
        }
        return alive;
    }

    /** How many more adds the summoner may have alive now under {@code max_alive} (for {@code skip_when_full}). */
    public int room(Mob mob, MobCombat combat) {
        Optional<ArenaPads> pads = configuredPads(combat);
        int cap = pads.map(rule -> Math.min(combat.summonPads().size(), rule.count(combat.startingPartySize())))
                .orElseGet(() -> maxAlive.at(maxAlive.scalesWithPlayers() ? Fighters.of(mob).size() : 0));
        return Math.max(0, cap - currentAlive(combat));
    }

    private boolean needsFighters() {
        return count.scalesWithPlayers() || maxAlive.scalesWithPlayers()
                || placement.map(p -> p.around() == Placement.Around.FIGHTERS).orElse(false);
    }

    @Override
    public Instance start(AbilityRun run) {
        List<EntityType<?>> types = pool.resolve();
        if (types.isEmpty()) {
            return new Instance() {
            };
        }
        // With runes the wave is decided as they appear, so they show exactly how many rise and where.
        Optional<ArenaPads> pads = configuredPads(run.combat());
        Optional<Runes> runes = pads.map(ArenaPads::runes).or(() -> telegraph).filter(r -> r.telegraph().show());
        Wave wave = runes.isPresent() ? plan(run, pads) : null;
        AbilityRun.Marker marker = wave == null ? null : drawRunes(run, wave, runes.orElseThrow());
        return new Instance() {
            @Override
            public void finish(AbilityRun run) {
                if (wave != null) {
                    spawnWave(run, types, wave);
                    run.flash(marker);
                } else if (pads.isPresent() || placement.isPresent()) {
                    spawnWave(run, types, plan(run, pads));
                } else {
                    spawnScattered(run, types);
                }
            }

            @Override
            public void cancel(AbilityRun run) {
                run.clear(marker);
            }
        };
    }

    /** Where the summon's offsets put its anchor (the default spawn point). */
    private Vec3 anchor(AbilityRun run) {
        Vec3 ahead = AbilityRun.forward(run.yaw());
        Vec3 side = new Vec3(-ahead.z, 0.0, ahead.x);
        return run.mob().position().add(ahead.scale(forward)).add(side.scale(right)).add(0.0, up, 0.0);
    }

    /** The default: one at a time around the anchor, while there is room (as summons always worked). */
    private void spawnScattered(AbilityRun run, List<EntityType<?>> types) {
        Mob mob = run.mob();
        int fighters = needsFighters() ? Fighters.of(mob).size() : 0;
        int total = count.roll(fighters, bound -> mob.getRandom().nextInt(bound));
        int cap = maxAlive.at(fighters);
        Vec3 anchor = anchor(run);
        for (int n = 0; n < total && currentAlive(run.combat()) < cap; n++) {
            Entity spawned = pickType(types, mob).create(run.level());
            if (spawned == null) {
                return;
            }
            double angle = mob.getRandom().nextDouble() * Math.PI * 2.0;
            double scatter = mob.getRandom().nextDouble() * spread;
            spawned.moveTo(anchor.x + Math.cos(angle) * scatter, anchor.y, anchor.z + Math.sin(angle) * scatter,
                    run.yaw(), 0.0F);
            add(run, spawned, run.aim());
        }
    }

    /**
     * Decides a wave: its size (count, limited to the room under max_alive), then one spot per add: dealt to the
     * fighters in turn ({@link Fighters#deal}) or around the mob / its aim, valid ground per the placement (with the
     * fallback next to the summoner's ground shadow), or the default scatter without a placement.
     */
    private Wave plan(AbilityRun run, Optional<ArenaPads> pads) {
        if (pads.isPresent()) {
            return planPads(run, pads.get());
        }
        Mob mob = run.mob();
        IntUnaryOperator random = bound -> mob.getRandom().nextInt(bound);
        List<Player> fighters = needsFighters() ? Fighters.of(mob) : List.of();
        int rolled = count.roll(fighters.size(), random);
        int cap = maxAlive.at(fighters.size());
        int room = Math.max(0, cap - currentAlive(run.combat()));
        int size = Math.min(rolled, room);
        List<Spot> spots = new ArrayList<>();
        if (size <= 0) {
            run.combat().trace("summon: no room (" + currentAlive(run.combat()) + " alive)");
            return new Wave(spots, cap);
        }
        if (placement.isPresent() && placement.get().around() == Placement.Around.POINTS) {
            for (Vec3 point : pickPoints(placement.get().points(), size, random)) {
                spots.add(new Spot(point, run.aim()));
            }
            run.combat().trace(String.format("summon %d of %d at fixed points (room %d)", spots.size(), rolled, room));
            return new Wave(spots, cap);
        }
        List<LivingEntity> owners = owners(run, size, fighters, random);
        List<Vec3> taken = new ArrayList<>();
        for (LivingEntity owner : owners) {
            Optional<Vec3> spot = placement.isPresent() ? place(run, placement.get(), owner, taken) : scatter(run);
            if (spot.isPresent()) {
                taken.add(spot.get());
                spots.add(new Spot(spot.get(), owner));
            }
        }
        run.combat().trace(String.format("summon %d of %d (room %d, %d fighting)", spots.size(), rolled,
                room, fighters.size()));
        return new Wave(spots, cap);
    }

    private Wave planPads(AbilityRun run, ArenaPads rules) {
        MobCombat combat = run.combat();
        Vec3 home = combat.home();
        int cap = Math.min(combat.summonPads().size(), rules.count(combat.startingPartySize()));
        List<Vec3> free = new ArrayList<>();
        if (home != null) {
            for (BlockPos offset : combat.summonPads()) {
                Vec3 point = Vec3.atBottomCenterOf(BlockPos.containing(home).offset(offset));
                if (validPad(run.level(), point, true)) {
                    free.add(point);
                }
            }
        }
        int count = Math.min(free.size(), Math.max(0, cap - currentAlive(combat)));
        List<Spot> selected = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Vec3 point = free.remove(run.mob().getRandom().nextInt(free.size()));
            selected.add(new Spot(point, run.aim()));
        }
        combat.trace("summon pads: " + selected.size() + " selected out of " + combat.summonPads().size()
                + " for " + combat.startingPartySize() + " starting players");
        return new Wave(selected, cap, true);
    }

    private static boolean validPad(ServerLevel level, Vec3 point, boolean excludePlayers) {
        if (RuneSpots.at(level, point, 3, true, 2).filter(point::equals).isEmpty()) {
            return false;
        }
        AABB volume = new AABB(point.x - 0.5, point.y, point.z - 0.5, point.x + 0.5, point.y + 2.5, point.z + 0.5);
        return level.getEntitiesOfClass(LivingEntity.class, volume, entity -> entity.isAlive()
                && (entity instanceof Player player ? excludePlayers && !player.isSpectator() : true)).isEmpty();
    }

    /** For each add, the player its rune is placed for (and, with {@code rune_player}, whom it goes for first). */
    private List<LivingEntity> owners(AbilityRun run, int size, List<Player> fighters, IntUnaryOperator random) {
        List<LivingEntity> owners = new ArrayList<>(size);
        boolean aroundFighters = placement.map(p -> p.around() == Placement.Around.FIGHTERS).orElse(false);
        if (aroundFighters && !fighters.isEmpty()) {
            List<Player> order = new ArrayList<>(fighters);
            for (int i = order.size() - 1; i > 0; i--) { // who gets the first runes when the room is short: random
                int j = random.applyAsInt(i + 1);
                order.set(i, order.set(j, order.get(i)));
            }
            for (int index : Fighters.deal(size, order.size(), random)) {
                owners.add(order.get(index));
            }
            return owners;
        }
        LivingEntity aim = run.aim();
        for (int i = 0; i < size; i++) {
            owners.add(aim); // nobody fighting yet (a forced test): around the aim
        }
        return owners;
    }

    /** One add's spot per the placement, else next to the summoner's ground shadow; empty over the void. */
    private Optional<Vec3> place(AbilityRun run, Placement rule, LivingEntity owner, List<Vec3> taken) {
        Mob mob = run.mob();
        ServerLevel level = run.level();
        Vec3 point = centre(rule.around(), anchor(run), owner != null && owner.isAlive() ? owner.position() : null,
                run.aimPosition(), run.combat().home());
        boolean projected = rule.around() == Placement.Around.SELF || rule.around() == Placement.Around.HOME;
        Vec3 centre = projected && rule.ground() ? run.groundBelow(point, 0).orElse(null) : point;
        if (centre != null) {
            Optional<Vec3> spot = RuneSpots.around(level, mob.getRandom(), centre, rule.radius().min(),
                    rule.radius().max(), taken, rule.minGap(), rule.clearance(), rule.ground(), RUNE_DROP);
            if (spot.isPresent()) {
                return spot;
            }
        }
        Optional<Vec3> shadow = rule.ground() ? run.groundBelow(mob.position(), 0) : Optional.of(mob.position());
        return shadow.flatMap(floor -> RuneSpots.nearShadow(level, mob.getRandom(), floor, taken, rule.minGap(),
                rule.clearance(), rule.ground(), RUNE_DROP));
    }

    /**
     * {@code n} different points of {@code points}, picked at random (all of them, shuffled, when there are no more);
     * {@code random}: bound -> [0, bound).
     */
    public static List<Vec3> pickPoints(List<Vec3> points, int n, IntUnaryOperator random) {
        List<Vec3> pool = new ArrayList<>(points);
        int take = Math.min(Math.max(0, n), pool.size());
        for (int i = 0; i < take; i++) {
            int j = i + random.applyAsInt(pool.size() - i);
            pool.set(i, pool.set(j, pool.get(i)));
        }
        return List.copyOf(pool.subList(0, take));
    }

    /**
     * The point a placement's spots are rolled around, before a {@code self} or {@code home} centre is laid on the
     * floor: the anchor ({@code self}), the rune's player where it stands ({@code aim}, {@code fighters}; the aim's
     * locked position without one), or the mob's home point (its spawn or arena centre; the anchor until it has one).
     */
    public static Vec3 centre(Placement.Around around, Vec3 anchor, Vec3 owner, Vec3 aimPosition, Vec3 home) {
        return switch (around) {
            case SELF -> anchor;
            case AIM, FIGHTERS -> owner != null ? owner : aimPosition;
            case HOME -> home != null ? home : anchor;
            case POINTS -> anchor; // fixed points are not rolled around a centre
        };
    }

    /** The default spot without a placement: around the anchor, at its height. */
    private Optional<Vec3> scatter(AbilityRun run) {
        Mob mob = run.mob();
        Vec3 anchor = anchor(run);
        double angle = mob.getRandom().nextDouble() * Math.PI * 2.0;
        double scatter = mob.getRandom().nextDouble() * spread;
        return Optional.of(new Vec3(anchor.x + Math.cos(angle) * scatter, anchor.y, anchor.z + Math.sin(angle) * scatter));
    }

    private AbilityRun.Marker drawRunes(AbilityRun run, Wave wave, Runes runes) {
        AttackZone rune = new AttackZone.Circle((float) runes.radius());
        List<AbilityRun.Zone> zones = new ArrayList<>();
        for (Spot spot : wave.spots()) {
            zones.add(new AbilityRun.Zone(spot.position(), run.yaw(), rune));
        }
        return run.telegraph(zones, runes.telegraph(), at);
    }

    /** Raises a decided wave, each add on its spot facing its first target (while still under its max_alive). */
    private void spawnWave(AbilityRun run, List<EntityType<?>> types, Wave wave) {
        for (Spot spot : wave.spots()) {
            if (currentAlive(run.combat()) >= wave.cap()) {
                return;
            }
            if (wave.fixedPads() && !validPad(run.level(), spot.position(), false)) {
                continue;
            }
            Entity spawned = pickType(types, run.mob()).create(run.level());
            if (spawned == null) {
                return;
            }
            LivingEntity first = firstTarget(run, spot.owner());
            Vec3 landing = spot.position();
            float yaw = first == null ? run.yaw()
                    : (float) Math.toDegrees(Math.atan2(-(first.getX() - landing.x), first.getZ() - landing.z));
            if (launch.isPresent()) {
                Launch arc = launch.get();
                Vec3 start = launchOrigin(run, arc);
                spawned.moveTo(start.x, start.y, start.z, yaw, 0.0F);
                add(run, spawned, spot.owner());
                if (spawned instanceof LdMob thrown) {
                    thrown.startLaunchArc(start, landing, arc.height(), arc.duration());
                } else {
                    Vec3 diff = landing.subtract(start);
                    int ticks = Math.max(4, (int) Math.round(arc.duration() * 20.0));
                    spawned.setDeltaMovement(diff.x / ticks, (diff.y + arc.height()) / ticks, diff.z / ticks);
                }
            } else {
                spawned.moveTo(landing.x, landing.y, landing.z, yaw, 0.0F);
                add(run, spawned, spot.owner());
            }
        }
    }

    /** Where a {@code launch} arc originates on the summoner (e.g. Krampus's wicker backpack). */
    private static Vec3 launchOrigin(AbilityRun run, Launch arc) {
        Vec3 ahead = AbilityRun.forward(run.yaw());
        Vec3 side = new Vec3(-ahead.z, 0.0, ahead.x);
        return run.mob().position()
                .add(ahead.scale(arc.fromForward()))
                .add(side.scale(arc.fromRight()))
                .add(0.0, arc.fromUp(), 0.0);
    }

    /** Roll each spot independently. Fixed-type summons leave the original random sequence intact. */
    private static EntityType<?> pickType(List<EntityType<?>> types, Mob mob) {
        return types.size() == 1 ? types.getFirst() : types.get(mob.getRandom().nextInt(types.size()));
    }

    /**
     * Keeps a {@code rune_player} add on its player: vanilla target goals (a wither skeleton's nearest-player goal)
     * would retarget it to whoever is closest within half a second. If the add runs threat targeting (Mobs_LD's
     * goal at priority 0, which every vanilla target goal yields to), the player gets a little threat on its table,
     * so it stays on them until someone builds more (hits it, taunts it). An add without threat targeting (the server's
     * threat config leaves that mob type out) only gets the first target.
     */
    private static void holdFirstTarget(Mob add, LivingEntity player) {
        boolean threatTargeting = ((MobGoalsAccessor) add).mobs_ld$targetSelector().getAvailableGoals().stream()
                .anyMatch(goal -> goal.getGoal() instanceof ThreatTargetGoal);
        if (threatTargeting) {
            ((ThreatHolder) add).getThreatTable().add(player.getUUID(), RUNE_PLAYER_THREAT);
        }
    }

    private LivingEntity firstTarget(AbilityRun run, LivingEntity owner) {
        return target == AddTarget.RUNE_PLAYER && owner != null && owner.isAlive() ? owner : run.aim();
    }

    /**
     * Prepares one add and puts it in the level: finalizeSpawn, its first target, the drop and bond marks (all before
     * it is added, so mods that look at new mobs see them), then, once added, its scaled stats.
     */
    private void add(AbilityRun run, Entity spawned, LivingEntity owner) {
        Mob mob = run.mob();
        ServerLevel level = run.level();
        if (spawned instanceof Mob summoned) {
            summoned.finalizeSpawn(level, level.getCurrentDifficultyAt(summoned.blockPosition()),
                    MobSpawnType.MOB_SUMMONED, null);
            LivingEntity first = firstTarget(run, owner);
            if (first != null) {
                summoned.setTarget(first);
                if (target == AddTarget.RUNE_PLAYER && first == owner) {
                    holdFirstTarget(summoned, first);
                }
            }
            if (!loot) {
                summoned.setCanPickUpLoot(false); // whatever it picked up would vanish with it
            }
        }
        if (!loot) {
            spawned.addTag(SummonBond.NO_LOOT_TAG);
        }
        if (!xp) {
            spawned.addTag(SummonBond.NO_XP_TAG);
        }
        if (bound) {
            SummonBond.bind(spawned, mob);
        }
        if (minionLink.isPresent()) {
            MinionLinks.mark(spawned, mob);
        }
        if (spawned instanceof EndCrystal crystal) {
            setup.showBottom().ifPresent(crystal::setShowBottom);
        }
        LivingEntity living = spawned instanceof LivingEntity entity ? entity : null;
        SummonStats.Targets stats = scale.isPresent() && living != null ? SummonStats.plan(scale.get(), mob, living) : null;
        boolean added = level.addFreshEntity(spawned);
        run.combat().trackSummon(spawned);
        if (added) {
            setup.spawnFx().ifPresent(fx -> fx.play(level, spawned.position()));
        }
        if (added && minionLink.isPresent()) {
            run.combat().trackLinkedSummon(spawned, minionLink.get());
        }
        if (added && stats != null) {
            // Whatever scaled the add inside addFreshEntity (Dungeon Difficulty, Arenas_LD, both synchronous there) is
            // evened out here, once.
            SummonStats.apply(living, stats);
            run.combat().trace("summon " + BuiltInRegistries.ENTITY_TYPE.getKey(spawned.getType())
                    + " scaled to" + describe(" HP", stats.maxHealth())
                    + describe(" attack", stats.attackDamage()) + describe(" armor", stats.armor())
                    + describe(" damage_dealt", stats.damageDealt()));
        }
    }

    private static String describe(String stat, double target) {
        return Double.isNaN(target) ? "" : String.format("%s %.2f", stat, target);
    }

    /** One add of a decided wave: where it rises and the player its rune was placed for (may be null). */
    private record Spot(Vec3 position, LivingEntity owner) {
    }

    /** A decided wave and the max_alive it was decided under. */
    private record Wave(List<Spot> spots, int cap, boolean fixedPads) {
        private Wave(List<Spot> spots, int cap) {
            this(spots, cap, false);
        }
    }

    // --- Data ---

    public record EntityPool(ResourceLocation primary, List<ResourceLocation> alternatives) {
        public static final MapCodec<EntityPool> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                ResourceLocation.CODEC.fieldOf("entity").forGetter(EntityPool::primary),
                ResourceLocation.CODEC.listOf().optionalFieldOf("alternatives", List.of()).forGetter(EntityPool::alternatives)
        ).apply(i, EntityPool::new));

        /** The primary entity id and its alternatives, without repeats. */
        private List<ResourceLocation> ids() {
            List<ResourceLocation> ids = new ArrayList<>();
            ids.add(primary);
            for (ResourceLocation alternative : alternatives) {
                if (!ids.contains(alternative)) {
                    ids.add(alternative);
                }
            }
            return ids;
        }

        private List<EntityType<?>> resolve() {
            List<EntityType<?>> types = new ArrayList<>();
            resolve(primary).ifPresent(types::add);
            for (ResourceLocation alternative : alternatives) {
                resolve(alternative).filter(type -> !types.contains(type)).ifPresent(types::add);
            }
            return types;
        }

        private static final java.util.Set<ResourceLocation> WARNED_UNKNOWN = java.util.concurrent.ConcurrentHashMap.newKeySet();

        private static Optional<EntityType<?>> resolve(ResourceLocation id) {
            Optional<EntityType<?>> type = BuiltInRegistries.ENTITY_TYPE.getOptional(id);
            if (type.isEmpty() && WARNED_UNKNOWN.add(id)) { // once per id, not on every cast (audit L17)
                LOGGER.warn("Mob behaviour summons unknown entity {}", id);
            }
            return type;
        }
    }

    /**
     * How many adds one summon raises: a fixed number, or a random count in [min, max] with optional player bonuses.
     * {@code per_player} counts every fighter and {@code per_extra_player} counts fighters beyond the first.
     * {@code cap} limits the total.
     */
    public record Count(int min, int max, int perExtraPlayer, int perPlayer, int cap) {
        /**
         * The most one roll ever gives, whatever the player bonuses: a plain number above it is refused at load, and a
         * scaled count is clamped to it (a typo such as {@code 5000} used to spawn that many entities in one tick).
         */
        public static final int LIMIT = 256;

        private static final Codec<Count> RANGE = RecordCodecBuilder.<Count>create(i -> i.group(
                Codec.intRange(0, 256).fieldOf("min").forGetter(Count::min),
                Codec.intRange(0, 256).optionalFieldOf("max").forGetter(c -> Optional.of(c.max)),
                Codec.intRange(0, 64).optionalFieldOf("per_extra_player", 0).forGetter(Count::perExtraPlayer),
                Codec.intRange(0, 64).optionalFieldOf("per_player", 0).forGetter(Count::perPlayer),
                Codec.intRange(0, 1024).optionalFieldOf("cap").forGetter(c -> c.cap == Integer.MAX_VALUE
                        ? Optional.empty() : Optional.of(c.cap))
        ).apply(i, (min, max, perExtra, perPlayer, cap) ->
                new Count(min, max.orElse(min), perExtra, perPlayer, cap.orElse(Integer.MAX_VALUE))))
                .validate(c -> c.max < c.min ? DataResult.error(() -> "A summon count's max " + c.max
                        + " is below its min " + c.min) : DataResult.success(c));
        public static final Codec<Count> CODEC = Codec.either(Codec.intRange(0, LIMIT), RANGE).xmap(
                either -> either.map(Count::of, range -> range),
                c -> c.plain() ? Either.left(c.min) : Either.right(c));

        public Count(int min, int max, int perExtraPlayer, int cap) {
            this(min, max, perExtraPlayer, 0, cap);
        }

        /** Always {@code n}, whoever is fighting (a plain number, as summons always took). */
        public static Count of(int n) {
            return new Count(n, n, 0, Integer.MAX_VALUE);
        }

        private boolean plain() {
            return min == max && !scalesWithPlayers() && cap == Integer.MAX_VALUE;
        }

        private boolean scalesWithPlayers() {
            return perExtraPlayer > 0 || perPlayer > 0;
        }

        /** The count for a wave with {@code fighters} players fighting; {@code random}: bound -> [0, bound). */
        public int roll(int fighters, IntUnaryOperator random) {
            int rolled = max > min ? min + random.applyAsInt(max - min + 1) : min;
            long total = (long) rolled + (long) perPlayer * fighters + (long) perExtraPlayer * Fighters.extra(fighters);
            return (int) Math.min(Math.min(cap, LIMIT), total);
        }
    }

    /**
     * How many of the summoner's adds may be alive at once: a fixed number or a base with optional player bonuses.
     * Uses the same scaling fields as {@link Count}. A wave only fills the free room.
     */
    public record MaxAlive(int base, int perExtraPlayer, int perPlayer, int cap) {
        /** The most adds one summoner may ever keep alive (as {@link Count#LIMIT}: refused above it at load, clamped). */
        public static final int LIMIT = 1024;

        private static final Codec<MaxAlive> RANGE = RecordCodecBuilder.<MaxAlive>create(i -> i.group(
                Codec.intRange(0, 1024).fieldOf("base").forGetter(MaxAlive::base),
                Codec.intRange(0, 256).optionalFieldOf("per_extra_player", 0).forGetter(MaxAlive::perExtraPlayer),
                Codec.intRange(0, 256).optionalFieldOf("per_player", 0).forGetter(MaxAlive::perPlayer),
                Codec.intRange(0, 1024).optionalFieldOf("cap").forGetter(m -> m.cap == Integer.MAX_VALUE
                        ? Optional.empty() : Optional.of(m.cap))
        ).apply(i, (base, perExtra, perPlayer, cap) ->
                new MaxAlive(base, perExtra, perPlayer, cap.orElse(Integer.MAX_VALUE))));
        public static final Codec<MaxAlive> CODEC = Codec.either(Codec.intRange(0, LIMIT), RANGE).xmap(
                either -> either.map(MaxAlive::of, range -> range),
                m -> !m.scalesWithPlayers() && m.cap == Integer.MAX_VALUE ? Either.left(m.base) : Either.right(m));

        public MaxAlive(int base, int perExtraPlayer, int cap) {
            this(base, perExtraPlayer, 0, cap);
        }

        public static MaxAlive of(int n) {
            return new MaxAlive(n, 0, Integer.MAX_VALUE);
        }

        private boolean scalesWithPlayers() {
            return perExtraPlayer > 0 || perPlayer > 0;
        }

        /** The limit with {@code fighters} players fighting. */
        public int at(int fighters) {
            long total = (long) base + (long) perPlayer * fighters + (long) perExtraPlayer * Fighters.extra(fighters);
            return (int) Math.min(Math.min(cap, LIMIT), total);
        }
    }

    /** Optional arena override. The pad offsets are supplied by the boss spawner's entity NBT. */
    public record ArenaPads(int base, int playersPerExtra, Runes runes) {
        public static final Codec<ArenaPads> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.intRange(1, 64).fieldOf("base").forGetter(ArenaPads::base),
                Codec.intRange(1, 64).fieldOf("players_per_extra").forGetter(ArenaPads::playersPerExtra),
                Runes.CODEC.fieldOf("telegraph").forGetter(ArenaPads::runes)
        ).apply(i, ArenaPads::new));

        public int count(int startingPlayers) {
            return base + Math.max(0, startingPlayers - 1) / playersPerExtra;
        }
    }

    /** The runes: a telegraph (from, color, style) drawn as a circle {@code radius} blocks wide at each add's spot. */
    public record Runes(Telegraph telegraph, double radius) {
        public static final Codec<Runes> CODEC = RecordCodecBuilder.create(i -> i.group(
                Telegraph.MAP_CODEC.forGetter(Runes::telegraph),
                Codec.doubleRange(0.1, 8.0).optionalFieldOf("radius", 0.9).forGetter(Runes::radius)
        ).apply(i, Runes::new));
    }

    /**
     * Where the adds rise instead of the scatter around the anchor.
     *
     * @param around    {@code self} (the floor under the anchor), {@code aim}, {@code fighters} (each rune is placed for
     *                  one fighting player: one each in turn for two rounds, the rest at random) or {@code home} (the
     *                  floor under the mob's home point: where it first ticked, the arena it walks back to)
     * @param radius    blocks from that centre, rolled per spot
     * @param minGap    least distance between two runes of the wave
     * @param clearance open blocks needed above the floor
     * @param ground    on the floor (scanned down from the centre); false: at the centre's height in open air
     * @param points    with {@code around: points}: the fixed spots ({@code [[x, y, z], ...]}, absolute coordinates in
     *                  the mob's dimension), {@code count} different ones picked at random, used exactly as written
     *                  (no floor scan, gap or clearance check)
     */
    public record Placement(Around around, Radius radius, double minGap, int clearance, boolean ground, List<Vec3> points) {
        private static final Codec<Vec3> POINT = Codec.DOUBLE.listOf().comapFlatMap(
                list -> list.size() == 3 ? DataResult.success(new Vec3(list.get(0), list.get(1), list.get(2)))
                        : DataResult.error(() -> "A point is [x, y, z], got " + list),
                point -> List.of(point.x, point.y, point.z));
        public static final Codec<Placement> CODEC = RecordCodecBuilder.create(i -> i.group(
                Around.CODEC.optionalFieldOf("around", Around.SELF).forGetter(Placement::around),
                Radius.CODEC.optionalFieldOf("radius", new Radius(2.0, 4.0)).forGetter(Placement::radius),
                Codec.doubleRange(0.0, 16.0).optionalFieldOf("min_gap", 1.5).forGetter(Placement::minGap),
                Codec.intRange(1, 16).optionalFieldOf("clearance", 2).forGetter(Placement::clearance),
                Codec.BOOL.optionalFieldOf("ground", true).forGetter(Placement::ground),
                POINT.listOf().optionalFieldOf("points", List.of()).forGetter(Placement::points)
        ).apply(i, Placement::new));

        public Placement {
            points = List.copyOf(points);
        }

        public Placement(Around around, Radius radius, double minGap, int clearance, boolean ground) {
            this(around, radius, minGap, clearance, ground, List.of());
        }

        public enum Around implements StringRepresentable {
            SELF("self"),
            AIM("aim"),
            FIGHTERS("fighters"),
            HOME("home"),
            POINTS("points");

            public static final Codec<Around> CODEC = StringRepresentable.fromEnum(Around::values);
            private final String name;

            Around(String name) {
                this.name = name;
            }

            @Override
            public String getSerializedName() {
                return name;
            }
        }
    }

    /** A distance in blocks: a number or a {@code [min, max]} range, rolled per use. */
    public record Radius(double min, double max) {
        private static final double LIMIT = 32.0;
        public static final Codec<Radius> CODEC = Codec.either(Codec.DOUBLE, Codec.DOUBLE.listOf()).comapFlatMap(
                either -> either.map(value -> check(value, value), range -> range.size() == 2 ? check(range.get(0), range.get(1))
                        : DataResult.error(() -> "A radius range must be [min, max], got " + range)),
                radius -> radius.min == radius.max ? Either.left(radius.min) : Either.right(List.of(radius.min, radius.max)));

        private static DataResult<Radius> check(double min, double max) {
            if (!(min >= 0.0) || !(max <= LIMIT) || max < min) {
                return DataResult.error(() -> "A radius must be a number or [min, max] between 0 and " + LIMIT
                        + ", got [" + min + ", " + max + "]");
            }
            return DataResult.success(new Radius(min, max));
        }
    }

    /**
     * The adds' stats from the summoner's (see {@link SummonStats}); each part left out stays the add's own.
     *
     * @param maxHealth    the add's max health from the summoner's (see {@link StatScale})
     * @param attackDamage the add's attack damage from the summoner's (see {@link StatScale})
     * @param armor        added to the add's own armor
     * @param damageDealt  {@code copy}: the summoner's {@code loot_stage:damage_dealt} (if that mod is installed)
     */
    public record Scale(Optional<StatScale> maxHealth, Optional<StatScale> attackDamage, Optional<ArmorBonus> armor,
                        Optional<DamageDealt> damageDealt) {
        public static final Codec<Scale> CODEC = RecordCodecBuilder.create(i -> i.group(
                StatScale.CODEC.optionalFieldOf("max_health").forGetter(Scale::maxHealth),
                StatScale.CODEC.optionalFieldOf("attack_damage").forGetter(Scale::attackDamage),
                ArmorBonus.CODEC.optionalFieldOf("armor").forGetter(Scale::armor),
                DamageDealt.CODEC.optionalFieldOf("damage_dealt").forGetter(Scale::damageDealt)
        ).apply(i, Scale::new));

        public boolean copiesDamageDealt() {
            return damageDealt.isPresent();
        }
    }

    /**
     * How one stat of an add follows its summoner's: a number is a factor on the add's own value, times the summoner's
     * live value over the base its behaviour declares (the ratio form); {@code {"of_summoner": f}} is the summoner's live
     * value times {@code f}, whatever the add's own value is (e.g. {@code 0.025}: a fortieth of the boss's max health).
     */
    public record StatScale(double factor, boolean ofSummoner) {
        private static final Codec<Double> AMOUNT = Codec.doubleRange(0.0, 1000.0);
        public static final Codec<StatScale> CODEC = Codec.either(AMOUNT, AMOUNT.fieldOf("of_summoner").codec()).xmap(
                either -> either.map(factor -> new StatScale(factor, false), fraction -> new StatScale(fraction, true)),
                scale -> scale.ofSummoner ? Either.right(scale.factor) : Either.left(scale.factor));
    }

    /**
     * Armor added to the add's own: {@code summoner_bonus} (the summoner's armor above its declared base, e.g. what a
     * level gave it) or a fixed number.
     */
    public record ArmorBonus(boolean summonerBonus, double flat) {
        private static final String SUMMONER_BONUS = "summoner_bonus";
        public static final Codec<ArmorBonus> CODEC = Codec.either(Codec.STRING, Codec.doubleRange(-1024.0, 1024.0))
                .comapFlatMap(either -> either.map(
                        name -> SUMMONER_BONUS.equals(name) ? DataResult.success(new ArmorBonus(true, 0.0))
                                : DataResult.error(() -> "Unknown armor rule '" + name + "' (expected summoner_bonus or a number)"),
                        flat -> DataResult.success(new ArmorBonus(false, flat))),
                        bonus -> bonus.summonerBonus ? Either.left(SUMMONER_BONUS) : Either.right(bonus.flat));

        public double bonus(Mob summoner) {
            return summonerBonus ? SummonStats.bonusAboveBase(summoner, Attributes.ARMOR) : flat;
        }
    }

    public enum DamageDealt implements StringRepresentable {
        COPY("copy");

        public static final Codec<DamageDealt> CODEC = StringRepresentable.fromEnum(DamageDealt::values);
        private final String name;

        DamageDealt(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /** Whom each add goes for first. */
    public enum AddTarget implements StringRepresentable {
        /** The summoner's aim (the default). */
        AIM("aim"),
        /** The player its rune was placed for (with {@code placement.around: fighters}); else the aim. */
        RUNE_PLAYER("rune_player");

        public static final Codec<AddTarget> CODEC = StringRepresentable.fromEnum(AddTarget::values);
        private final String name;

        AddTarget(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /**
     * Ties the adds of one summon to their summoner's health ({@link MinionLinks}): {@code death_damage} hurts the
     * summoner when such an add is killed, {@code all_dead} makes it take more damage once every linked add is dead,
     * until it summons linked adds again, and {@code while_alive_heal_per_second} /
     * {@code while_alive_heal_percent_per_second} channel periodic flat or percentage-of-max-HP healing into the
     * summoner while each linked add survives. Adds that vanish without dying (a reset, a bound add leaving) do none
     * of the death effects.
     */
    public record MinionLink(Optional<DeathDamage> deathDamage, Optional<AllDead> allDead,
                             double whileAliveHealPerSecond, double whileAliveHealPercentPerSecond) {
        public static final Codec<MinionLink> CODEC = RecordCodecBuilder.<MinionLink>create(i -> i.group(
                DeathDamage.CODEC.optionalFieldOf("death_damage").forGetter(MinionLink::deathDamage),
                AllDead.CODEC.optionalFieldOf("all_dead").forGetter(MinionLink::allDead),
                Codec.doubleRange(0.0, 200.0).optionalFieldOf("while_alive_heal_per_second", 0.0)
                        .forGetter(MinionLink::whileAliveHealPerSecond),
                Codec.doubleRange(0.0, 1.0).optionalFieldOf("while_alive_heal_percent_per_second", 0.0)
                        .forGetter(MinionLink::whileAliveHealPercentPerSecond)
        ).apply(i, MinionLink::new)).validate(link ->
                link.deathDamage.isEmpty() && link.allDead.isEmpty()
                        && link.whileAliveHealPerSecond <= 0.0 && link.whileAliveHealPercentPerSecond <= 0.0
                        ? DataResult.error(() -> "A minion_link needs death_damage, all_dead, or a while_alive_heal field")
                        : DataResult.success(link));

        /** Whether this link actively heals the summoner while linked adds survive. */
        public boolean healsSummoner() {
            return whileAliveHealPerSecond > 0.0 || whileAliveHealPercentPerSecond > 0.0;
        }

        /** Total HP healed per second for one surviving add on a summoner with {@code summonerMaxHealth}. */
        public double healPerSecondFor(double summonerMaxHealth) {
            return whileAliveHealPerSecond + summonerMaxHealth * whileAliveHealPercentPerSecond;
        }
    }

    /**
     * What a killed add takes off its summoner: {@code of_minion_max_health} of the add's max health, at most
     * {@code cap_of_summoner_max_health} of the summoner's max health (no cap when absent).
     */
    public record DeathDamage(double ofMinionMaxHealth, Optional<Double> capOfSummonerMaxHealth) {
        public static final Codec<DeathDamage> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.doubleRange(0.0, 100.0).fieldOf("of_minion_max_health").forGetter(DeathDamage::ofMinionMaxHealth),
                Codec.doubleRange(0.0, 1.0).optionalFieldOf("cap_of_summoner_max_health")
                        .forGetter(DeathDamage::capOfSummonerMaxHealth)
        ).apply(i, DeathDamage::new));

        public double amount(double minionMaxHealth, double summonerMaxHealth) {
            double amount = minionMaxHealth * ofMinionMaxHealth;
            return capOfSummonerMaxHealth.map(cap -> Math.min(amount, summonerMaxHealth * cap)).orElse(amount);
        }
    }

    /** The summoner's damage taken multiplier once all its linked adds are dead, and until when it lasts. */
    public record AllDead(double damageTaken, Until until) {
        public static final Codec<AllDead> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.doubleRange(0.0, 100.0).fieldOf("damage_taken").forGetter(AllDead::damageTaken),
                Until.CODEC.optionalFieldOf("until", Until.NEXT_SUMMON).forGetter(AllDead::until)
        ).apply(i, AllDead::new));
    }

    public enum Until implements StringRepresentable {
        /** Until the summoner raises linked adds again (or resets, or dies). */
        NEXT_SUMMON("next_summon");

        public static final Codec<Until> CODEC = StringRepresentable.fromEnum(Until::values);
        private final String name;

        Until(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /**
     * Optional parabolic throw arc: spawns each add at the summoner's throw origin ({@code from_up},
     * {@code from_forward}, {@code from_right}) and arcs it {@code height} blocks upward over {@code duration} seconds
     * onto its validated landing spot on the blocks (e.g. Krampus hurling presents out of his backpack).
     */
    public record Launch(double height, double duration, double fromUp, double fromForward, double fromRight) {
        public static final Codec<Launch> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.doubleRange(0.2, 24.0).optionalFieldOf("height", 3.2).forGetter(Launch::height),
                Codec.doubleRange(0.15, 5.0).optionalFieldOf("duration", 0.85).forGetter(Launch::duration),
                Codec.doubleRange(0.0, 12.0).optionalFieldOf("from_up", 2.4).forGetter(Launch::fromUp),
                Codec.doubleRange(-6.0, 6.0).optionalFieldOf("from_forward", -0.35).forGetter(Launch::fromForward),
                Codec.doubleRange(-6.0, 6.0).optionalFieldOf("from_right", 0.0).forGetter(Launch::fromRight)
        ).apply(i, Launch::new));
    }

    /**
     * How each add is set up as it appears; everything optional.
     *
     * @param showBottom an End Crystal shows its bedrock base (true: a pillar crystal, as the dragon's shield counts
     *                   them) or not; empty = the entity's default
     * @param spawnFx    a cue at each add's spot as it appears
     */
    public record Setup(Optional<Boolean> showBottom, Optional<SpawnFx> spawnFx) {
        public static final Setup NONE = new Setup(Optional.empty(), Optional.empty());
        public static final MapCodec<Setup> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.BOOL.optionalFieldOf("show_bottom").forGetter(Setup::showBottom),
                SpawnFx.CODEC.optionalFieldOf("spawn_fx").forGetter(Setup::spawnFx)
        ).apply(i, Setup::new));
    }

    /**
     * A cue at an add's spot as it appears, sent from the server (nothing breaks, nobody is pushed).
     *
     * @param burst      a large explosion puff (vanilla's explosion emitter) and its bang
     * @param ring       a flat ring of this simple particle around the spot
     * @param ringRadius the ring's radius, blocks
     * @param sound      a sound played at the spot
     */
    public record SpawnFx(boolean burst, Optional<SimpleParticleType> ring, double ringRadius,
                          Optional<ResourceLocation> sound) {
        public static final Codec<SpawnFx> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.BOOL.optionalFieldOf("burst", false).forGetter(SpawnFx::burst),
                FxEvent.Particles.TYPE.optionalFieldOf("ring").forGetter(SpawnFx::ring),
                Codec.doubleRange(0.5, 32.0).optionalFieldOf("ring_radius", 3.0).forGetter(SpawnFx::ringRadius),
                ResourceLocation.CODEC.optionalFieldOf("sound").forGetter(SpawnFx::sound)
        ).apply(i, SpawnFx::new));
        private static final int RING_POINTS = 72;

        public void play(ServerLevel level, Vec3 at) {
            if (burst) {
                level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, at.x, at.y, at.z, 1, 0.0, 0.0, 0.0, 0.0);
                level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE, SoundSource.HOSTILE, 4.0F, 0.8F);
            }
            ring.ifPresent(particle -> {
                for (int n = 0; n < RING_POINTS; n++) {
                    double angle = Math.PI * 2.0 * n / RING_POINTS;
                    level.sendParticles(particle, at.x + Math.cos(angle) * ringRadius, at.y,
                            at.z + Math.sin(angle) * ringRadius, 1, 0.0, 0.0, 0.0, 0.0);
                }
            });
            sound.ifPresent(id -> level.playSound(null, at.x, at.y, at.z, BuiltInRegistries.SOUND_EVENT.getOptional(id)
                    .orElseGet(() -> SoundEvent.createVariableRangeEvent(id)), SoundSource.HOSTILE, 4.0F, 1.0F));
        }
    }
}
