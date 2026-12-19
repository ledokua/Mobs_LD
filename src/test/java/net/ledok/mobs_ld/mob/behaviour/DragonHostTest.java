package net.ledok.mobs_ld.mob.behaviour;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import net.ledok.mobs_ld.mob.behaviour.event.AbilityEvent;
import net.ledok.mobs_ld.mob.behaviour.event.DragonPhaseEvent;
import net.ledok.mobs_ld.mob.behaviour.event.EventTarget;
import net.ledok.mobs_ld.mob.host.HostAdapter;
import net.ledok.mobs_ld.mob.host.HostAdapters;
import net.ledok.mobs_ld.mob.behaviour.event.CloudEvent;
import net.ledok.mobs_ld.mob.behaviour.event.CloudSpec;
import net.ledok.mobs_ld.mob.behaviour.event.HomingEvent;
import net.ledok.mobs_ld.mob.combat.HomingShots;
import net.ledok.mobs_ld.mob.host.dragon.BreathHook;
import net.ledok.mobs_ld.mob.host.dragon.DragonHostOptions;
import net.ledok.mobs_ld.mob.host.dragon.FireballHook;
import net.ledok.mobs_ld.mob.host.dragon.DragonMove;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Ender Dragon host (rework M1): its shipped file, its host options, the {@code dragon_phase} event, and the
 * adapter hooks it adds, which every other host keeps at their old behaviour.
 */
class DragonHostTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        TestHosts.register();
    }

    private static MobBehaviour load(String path) throws Exception {
        try (Reader reader = new InputStreamReader(DragonHostTest.class.getResourceAsStream(path), StandardCharsets.UTF_8)) {
            JsonElement json = JsonParser.parseReader(reader);
            return MobBehaviour.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow(message -> new AssertionError(path + ": " + message));
        }
    }

    private static String error(String json) {
        return MobBehaviour.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json)).error()
                .map(DataResult.Error::message).orElse("");
    }

    @Test
    void shippedDragonLoads() throws Exception {
        MobBehaviour dragon = load("/data/minecraft/mob_behaviour/ender_dragon.json");
        assertEquals(List.of("fe.boss"), dragon.host().onlyTagged());
        assertTrue(dragon.host().appliesTo(Set.of("fe.mob", "fe.boss", "fe.ender_dragon")), "Stellarity's summon tags");
        assertFalse(dragon.host().appliesTo(Set.of()), "an untagged dragon stays vanilla");
        assertTrue(dragon.baseAttributes().isEmpty(), "only_tagged files set no base stats");
        assertEquals(MobBehaviour.Movement.Style.VANILLA, dragon.movement().style());
        DragonHostOptions options = assertInstanceOf(DragonHostOptions.class, dragon.hostOptions(0).orElseThrow());
        assertEquals(new DragonHostOptions(150.0, 20.0, true, 150.0, true, false, FireballHook.VANILLA,
                BreathHook.VANILLA, List.of("blight"), false, new net.ledok.mobs_ld.mob.host.dragon.HandOff(
                List.of("stellarity.to_portal", "stellarity.at_portal"), java.util.Optional.of(1.0))), options,
                "the defaults, attacks off, handing off to Stellarity's death");
        MobBehaviour.Boss boss = dragon.boss().orElseThrow();
        assertEquals(BossEvent.BossBarColor.PINK, boss.bar().orElseThrow().color());
        assertEquals(0.0, boss.leash(), "the host's own leash, not the engine's walk home");
        assertEquals(MobBehaviour.EngageOn.PLAYERS, boss.engageOn());
        // Shipped OFF: vanilla fireball and breath (Stellarity's rewrites still run), and nothing the engine picks by
        // chance deals damage: every damaging ability has weight 0 and only a host hook could start it.
        dragon.abilities().forEach((name, ability) -> {
            if (ability.weight() > 0) {
                ability.events().forEach(event ->
                        assertTrue(Set.of("fx", "dragon_phase").contains(event.type()), name + ": " + event.type()));
            }
        });
        assertEquals(0, dragon.abilities().get("blight").weight(), "blight is off until the switch");
        assertTrue(dragon.abilities().get("roar").weight() > 0);
        assertEquals(0, dragon.abilities().get("perch").weight(), "phase control only when chained or forced");
        assertEquals(0, dragon.abilities().get("strafe_aim").weight());
    }

    @Test
    void optionsAreValidated() {
        String base = "{\"host\": {\"type\": \"mobs_ld:ender_dragon\", \"only_tagged\": [\"t\"]%s}}";
        MobBehaviour plain = MobBehaviour.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(base.formatted("")))
                .getOrThrow();
        assertEquals(DragonHostOptions.DEFAULTS, plain.hostOptions(0).orElseThrow());
        assertEquals(150.0, DragonHostOptions.DEFAULTS.leash());
        assertEquals(20.0, DragonHostOptions.DEFAULTS.strafeTimeout());
        assertTrue(DragonHostOptions.DEFAULTS.stripTotem());
        assertTrue(DragonHostOptions.DEFAULTS.adopt());
        assertFalse(DragonHostOptions.DEFAULTS.exitPortal(), "no vanilla portal over a datapack's End by default");
        assertEquals("", error(base.formatted(", \"leash\": 0, \"strafe_timeout\": 0, \"exit_portal\": true")));
        assertFalse(error(base.formatted(", \"leash\": -1")).isEmpty());
        assertFalse(error(base.formatted(", \"follow_range\": 0")).isEmpty());
        MobBehaviour phased = MobBehaviour.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(
                "{\"host\": {\"type\": \"mobs_ld:ender_dragon\", \"only_tagged\": [\"t\"]},"
                        + " \"phases\": [{\"below_health\": 1.0}, {\"below_health\": 0.5, \"host\": {\"leash\": 90}}]}")).getOrThrow();
        assertEquals(90.0, ((DragonHostOptions) phased.hostOptions(1).orElseThrow()).leash(), "a phase may override it");
        assertEquals(DragonHostOptions.DEFAULTS.strafeTimeout(), ((DragonHostOptions) phased.hostOptions(1).orElseThrow()).strafeTimeout());
    }

    @Test
    void dragonPhaseEventParses() {
        for (DragonMove move : DragonMove.values()) {
            AbilityEvent event = AbilityEvent.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(
                    "{\"type\": \"dragon_phase\", \"at\": 0.5, \"phase\": \"" + move.getSerializedName() + "\"}")).getOrThrow();
            DragonPhaseEvent phase = assertInstanceOf(DragonPhaseEvent.class, event);
            assertEquals(move, phase.phase());
            assertEquals(EventTarget.AIM, phase.target(), "aims at the ability's aim by default");
            assertEquals(0.5, phase.begin());
        }
        assertTrue(DragonMove.STRAFE.needsTarget() && DragonMove.CHARGE.needsTarget());
        assertFalse(DragonMove.LAND.needsTarget() || DragonMove.BREATH.needsTarget() || DragonMove.HOLDING.needsTarget());
        assertTrue(AbilityEvent.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(
                "{\"type\": \"dragon_phase\", \"at\": 0, \"phase\": \"dive\"}")).error().isPresent(), "unknown phase");
        assertTrue(AbilityEvent.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(
                "{\"type\": \"dragon_phase\", \"at\": 0}")).error().isPresent(), "phase is required");
        // A slot target is validated against target_slots, as for every event.
        assertFalse(error("{\"abilities\": {\"a\": {\"duration\": 1, \"events\": [{\"type\": \"dragon_phase\", \"at\": 0,"
                + " \"phase\": \"strafe\", \"target\": \"slot:missing\"}]}}}").isEmpty());
    }

    /** The hooks M1 adds are off for every other host, so the Wither, the Warden and LdMobs reset and tick as before. */
    @Test
    void otherHostsKeepTheirResetAndTick() {
        for (HostAdapter adapter : List.of(HostAdapter.DEFAULT, HostAdapters.get(EntityType.WITHER),
                HostAdapters.get(EntityType.WARDEN), HostAdapters.get(EntityType.ZOMBIE))) {
            assertFalse(adapter.drivesOwnTick());
            assertTrue(adapter.resetHeals());
            assertTrue(adapter.walksHome());
        }
        HostAdapter dragon = HostAdapters.get(EntityType.ENDER_DRAGON);
        assertTrue(dragon.drivesOwnTick(), "the dragon ticks the engine from its own aiStep");
        assertFalse(dragon.resetHeals(), "a million hit points of progress survive a wipe or a restart");
        assertFalse(dragon.walksHome(), "its holding pattern flies it home");
        assertTrue(dragon.holdsAltitude());
        assertEquals(DragonHostOptions.TYPE, dragon.hostType());
    }

    @Test
    void earlierFilesUseNoDragonPhase() throws Exception {
        for (String path : List.of("/data/minecraft/mob_behaviour/wither.json", "/data/minecraft/mob_behaviour/warden.json",
                "/data/mobs_ld/mob_behaviour/gorefist.json", "/data/mobs_ld/mob_behaviour/rot_wart.json")) {
            load(path).abilities().forEach((name, ability) -> ability.events().forEach(event ->
                    assertFalse(event instanceof DragonPhaseEvent, path + " " + name)));
        }
    }

    // --- M2: homing shots, clouds, the dragon's attack hooks ---

    private static HomingEvent homing(String json) {
        return assertInstanceOf(HomingEvent.class, AbilityEvent.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json))
                .getOrThrow(message -> new AssertionError(json + ": " + message)));
    }

    @Test
    void homingParsesWithDefaults() {
        HomingEvent plain = homing("{\"type\": \"homing\", \"at\": 0.2, \"entity\": \"minecraft:small_fireball\", \"speed\": 0.5}");
        assertEquals(HomingEvent.HomingTarget.AIM, plain.target());
        assertEquals(HomingEvent.AimPoint.BODY, plain.aimPoint());
        assertTrue(plain.turn().isEmpty(), "full homing by default");
        assertEquals(200, plain.lifetimeTicks());
        assertEquals(1, plain.count().roll(4, bound -> 0));
        assertEquals(0.0, plain.hitRadius());
        assertTrue(plain.hit().isEmpty() && plain.impact().isEmpty());
        assertEquals(HomingEvent.Expire.POP, plain.expire());
        assertEquals(0.5, plain.speed().at(0));
        assertEquals(0.5, plain.speed().at(100), "a number is constant");
        HomingEvent orb = homing("{\"type\": \"homing\", \"at\": 0, \"entity\": \"orb\", \"speed\": 0.15,"
                + " \"hit_radius\": 1.5, \"trail\": \"minecraft:dragon_breath\", \"count\": {\"min\": 2, \"per_extra_player\": 1}}");
        assertTrue(orb.entityId().isEmpty(), "an orb is no entity");
        assertEquals(4, orb.count().roll(3, bound -> 0), "2 + 1 per extra player");
        assertTrue(AbilityEvent.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(
                "{\"type\": \"homing\", \"at\": 0, \"entity\": \"Bad Id\", \"speed\": 1}")).error().isPresent());
        assertTrue(AbilityEvent.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(
                "{\"type\": \"homing\", \"at\": 0, \"entity\": \"orb\"}")).error().isPresent(), "speed is required");
    }

    /** Stellarity's fireball: 0.2 blocks per tick, +0.02 every tick, held at 0.8 from tick 30. */
    @Test
    void speedRamp() {
        HomingEvent.Speed ramp = homing("{\"type\": \"homing\", \"at\": 0, \"entity\": \"orb\","
                + " \"trail\": \"minecraft:flame\", \"speed\": {\"start\": 0.2, \"step\": 0.02, \"max\": 0.8}}").speed();
        assertEquals(0.2, ramp.at(0), 1.0e-9);
        assertEquals(0.4, ramp.at(10), 1.0e-9);
        assertEquals(0.8, ramp.at(30), 1.0e-9);
        assertEquals(0.8, ramp.at(500), 1.0e-9);
        HomingEvent.Speed slowing = new HomingEvent.Speed(1.0, -0.1, 0.3);
        assertEquals(0.5, slowing.at(5), 1.0e-9);
        assertEquals(0.3, slowing.at(50), 1.0e-9, "a negative step stops at its floor");
        assertTrue(AbilityEvent.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("{\"type\": \"homing\", \"at\": 0,"
                + " \"entity\": \"orb\", \"speed\": {\"start\": 0.9, \"step\": 0.1, \"max\": 0.5}}")).error().isPresent());
    }

    @Test
    void steeringTurnsAtMostTheTurnRate() {
        Vec3 east = new Vec3(1.0, 0.0, 0.0);
        Vec3 north = new Vec3(0.0, 0.0, -1.0);
        Vec3 turned = HomingShots.steer(east, north, 10.0);
        assertEquals(10.0, Math.toDegrees(Math.acos(turned.dot(east))), 1.0e-6);
        assertEquals(1.0, turned.length(), 1.0e-9);
        assertTrue(turned.z < 0.0, "toward the wanted side");
        assertEquals(north, HomingShots.steer(east, north, 180.0), "full homing snaps onto the target");
        Vec3 small = HomingShots.steer(east, new Vec3(Math.cos(0.05), 0.0, Math.sin(0.05)), 10.0);
        assertEquals(Math.sin(0.05), small.z, 1.0e-9, "within the rate: straight at it");
        Vec3 back = HomingShots.steer(east, new Vec3(-1.0, 0.0, 0.0), 30.0);
        assertEquals(30.0, Math.toDegrees(Math.acos(back.dot(east))), 1.0e-6, "even dead behind");
        // Converges: from pointing away, a 15 degree turn rate reaches the target direction in 12 steps.
        Vec3 dir = east;
        for (int i = 0; i < 12; i++) {
            dir = HomingShots.steer(dir, north, 15.0);
        }
        assertEquals(1.0, dir.dot(north), 1.0e-9);
    }

    @Test
    void oldCloudFilesReadTheSame() {
        CloudEvent old = assertInstanceOf(CloudEvent.class, AbilityEvent.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(
                "{\"type\": \"cloud\", \"at\": 1, \"radius\": 3, \"duration\": 8,"
                        + " \"effects\": [{\"id\": \"minecraft:slowness\", \"duration\": 2}]}")).getOrThrow());
        CloudSpec spec = old.cloud();
        assertEquals(3.0, old.radius());
        assertEquals(8.0, old.duration());
        assertEquals(1, old.effects().size());
        assertEquals(0.0, spec.grow(), "no growth");
        assertTrue(spec.reapply().isEmpty(), "vanilla's reapply");
        assertEquals(20, spec.reapplyTicks());
        assertEquals(0.0, spec.damage(), "no damage");
        assertTrue(spec.particle().isEmpty() && spec.damageType().isEmpty());
        CloudSpec breath = CloudSpec.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(
                "{\"radius\": 3.5, \"grow\": 0.0244, \"duration\": 10, \"reapply\": 0.6, \"damage\": 6,"
                        + " \"particle\": \"minecraft:dragon_breath\"}")).getOrThrow();
        assertEquals(12, breath.reapplyTicks(), "Stellarity's 12 ticks");
        assertEquals(200, breath.durationTicks());
        assertTrue(breath.effects().isEmpty(), "effects are optional now");
    }

    @Test
    void fireballHookPicksByCounter() {
        FireballHook hook = FireballHook.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(
                "[{\"ability\": \"shulker_hell\", \"every\": 5}, {\"ability\": \"fireballs\"}]")).getOrThrow();
        List<String> picked = new ArrayList<>();
        for (int shot = 1; shot <= 10; shot++) {
            picked.add(hook.pick(shot, name -> true));
        }
        assertEquals(List.of("fireballs", "fireballs", "fireballs", "fireballs", "shulker_hell",
                "fireballs", "fireballs", "fireballs", "fireballs", "shulker_hell"), picked, "every 5th is the barrage");
        assertEquals("fireballs", hook.pick(5, name -> !name.equals("shulker_hell")), "on cooldown: the next entry");
        assertNull(hook.pick(3, name -> false), "nothing can start: skipped");
        assertEquals(FireballHook.VANILLA, FireballHook.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("\"vanilla\"")).getOrThrow());
        assertEquals(FireballHook.OFF, FireballHook.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("\"off\"")).getOrThrow());
        FireballHook named = FireballHook.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("\"fireballs\"")).getOrThrow();
        assertEquals(List.of("fireballs"), named.abilities());
        assertTrue(FireballHook.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("[]")).error().isPresent());
        BreathHook cloud = BreathHook.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(
                "{\"radius\": 3.5, \"duration\": 10}")).getOrThrow();
        assertEquals(BreathHook.Mode.CLOUD, cloud.mode());
        assertEquals(BreathHook.Mode.ABILITY, BreathHook.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("\"roar\"")).getOrThrow().mode());
        assertEquals(BreathHook.VANILLA, DragonHostOptions.DEFAULTS.breath());
        assertEquals(FireballHook.VANILLA, DragonHostOptions.DEFAULTS.fireball());
        // A hook naming an ability the file lacks fails the file.
        assertFalse(error("{\"host\": {\"type\": \"mobs_ld:ender_dragon\", \"only_tagged\": [\"t\"], \"fireball\": \"nope\"}}").isEmpty());
        assertFalse(error("{\"host\": {\"type\": \"mobs_ld:ender_dragon\", \"only_tagged\": [\"t\"], \"flying_only\": [\"nope\"]}}").isEmpty());
    }

    /** The "attacks on" sample (docs/examples) differs from the shipped file only in its three switches. */
    @Test
    void attacksOnSampleIsTheShippedFileWithItsSwitches() throws Exception {
        Path sample = Path.of(System.getProperty("mobs_ld.projectDir", "."), "docs", "examples", "vanilla_host",
                "ender_dragon_attacks_on.json");
        MobBehaviour on = MobBehaviour.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(Files.readString(sample)))
                .getOrThrow(message -> new AssertionError(message));
        MobBehaviour off = load("/data/minecraft/mob_behaviour/ender_dragon.json");
        DragonHostOptions options = (DragonHostOptions) on.hostOptions(0).orElseThrow();
        assertEquals(FireballHook.Mode.ABILITIES, options.fireball().mode());
        assertEquals(List.of("shulker_hell", "fireballs_3", "fireballs_2", "fireballs_1"), options.fireball().abilities());
        assertEquals(5, options.fireball().entries().get(0).every());
        CloudSpec breath = options.breath().cloud().orElseThrow();
        assertEquals(3.5, breath.radius());
        assertEquals(0.0244, breath.grow());
        assertEquals(12, breath.reapplyTicks());
        assertEquals(1, on.abilities().get("blight").weight());
        assertEquals(off.abilities().keySet(), on.abilities().keySet());
        assertEquals(off.phases().size(), on.phases().size());
        // HP bands: 1 / 2 / 3 fireballs per strafe; blight from 50 %, every 30 s from 15 %.
        assertTrue(on.phases().get(0).abilities().contains("fireballs_1"));
        assertTrue(on.phases().get(1).abilities().contains("fireballs_2") && !on.phases().get(1).abilities().contains("blight"));
        assertTrue(on.phases().get(2).abilities().contains("blight"));
        assertTrue(on.phases().get(3).abilities().contains("fireballs_3"));
        HomingEvent three = (HomingEvent) on.abilities().get("fireballs_3").events().get(0);
        assertEquals(3, three.count().roll(1, bound -> 0));
        assertEquals(HomingEvent.AimPoint.FEET, three.aimPoint());
        assertEquals(1.0, three.impact().orElseThrow().cloud().orElseThrow().radius());
        HomingEvent bullets = (HomingEvent) on.abilities().get("shulker_hell").events().get(0);
        assertEquals(11, bullets.count().roll(1, bound -> 0));
        HomingEvent blight = (HomingEvent) on.abilities().get("blight").events().get(0);
        assertTrue(blight.entityId().isEmpty());
        assertEquals(1.5, blight.hitRadius());
        assertEquals(10.0, blight.hit().orElseThrow().amount().orElseThrow());
        assertEquals(List.of("blight"), options.flyingOnly());
    }
}
