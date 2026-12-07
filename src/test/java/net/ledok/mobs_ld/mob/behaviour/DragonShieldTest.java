package net.ledok.mobs_ld.mob.behaviour;

import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import net.ledok.mobs_ld.mob.behaviour.event.AbilityEvent;
import net.ledok.mobs_ld.mob.behaviour.event.SummonEvent;
import net.ledok.mobs_ld.mob.host.dragon.DragonHostOptions;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.BossEvent;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Ender Dragon rework's M3: {@code boss.shield} and its counting rules, {@code boss.adds_bar}, fixed-point
 * summons with their crystal setup and spawn cue, {@code crystal_heal}, and the shipped / sample files.
 */
class DragonShieldTest {
    private static final ResourceLocation CRYSTAL = ResourceLocation.withDefaultNamespace("end_crystal");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        TestHosts.register();
    }

    private static MobBehaviour parse(String json) {
        return MobBehaviour.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json))
                .getOrThrow(message -> new AssertionError(json + ": " + message));
    }

    private static String error(String json) {
        return MobBehaviour.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json)).error()
                .map(DataResult.Error::message).orElse("");
    }

    private static MobBehaviour load(Path file) throws Exception {
        return MobBehaviour.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(Files.readString(file)))
                .getOrThrow(message -> new AssertionError(file + ": " + message));
    }

    private static Path sample(String name) {
        return Path.of(System.getProperty("mobs_ld.projectDir", "."), "docs", "examples", "vanilla_host", name);
    }

    @Test
    void shieldParsesWithDefaults() {
        MobBehaviour.Boss boss = parse("{\"boss\": {\"shield\": {\"entity\": \"minecraft:end_crystal\"}}}").boss().orElseThrow();
        MobBehaviour.Shield shield = boss.shield().orElseThrow();
        assertEquals(CRYSTAL, shield.entity());
        assertEquals(64.0, shield.within());
        assertFalse(shield.summonedOnly() || shield.withBase() || shield.glowing());
        assertTrue(shield.nearPoints().isEmpty() && shield.bar().isEmpty());
        assertEquals(MobBehaviour.Shield.DEFAULT_HINT, shield.hint());
        assertTrue(boss.addsBar().isEmpty());
        assertTrue(parse("{\"boss\": {}}").boss().orElseThrow().shield().isEmpty(), "off by default");
        assertFalse(error("{\"boss\": {\"adds_bar\": {}}}").isEmpty(), "an adds bar needs a shield");
        assertFalse(error("{\"boss\": {\"shield\": {}}}").isEmpty(), "entity is required");
    }

    @Test
    void shieldCountingRules() {
        Vec3 boss = new Vec3(0.0, 100.0, 0.0);
        Vec3 pillar = new Vec3(63.5, 101.0, 0.5);
        MobBehaviour.Shield crystals = new MobBehaviour.Shield(CRYSTAL, 256.0, false, true, List.of(), 4.0, true,
                Optional.empty(), MobBehaviour.Shield.CRYSTALS_HINT);
        assertTrue(crystals.counts(CRYSTAL, false, Optional.of(true), pillar, boss), "a pillar crystal it never summoned");
        assertFalse(crystals.counts(CRYSTAL, false, Optional.of(false), new Vec3(1.0, 60.0, 0.0), boss),
                "a respawn crystal on the exit portal has no base");
        assertFalse(crystals.counts(ResourceLocation.withDefaultNamespace("zombie"), false, Optional.empty(), pillar, boss));
        assertFalse(crystals.counts(CRYSTAL, false, Optional.of(true), new Vec3(300.0, 100.0, 0.0), boss), "out of range");
        MobBehaviour.Shield own = new MobBehaviour.Shield(CRYSTAL, 64.0, true, false, List.of(), 4.0, false,
                Optional.empty(), MobBehaviour.Shield.DEFAULT_HINT);
        assertFalse(own.counts(CRYSTAL, false, Optional.of(true), pillar, pillar), "summoned_only: not its own");
        assertTrue(own.counts(CRYSTAL, true, Optional.of(false), pillar, pillar));
        MobBehaviour.Shield points = new MobBehaviour.Shield(CRYSTAL, 256.0, false, false,
                List.of(new Vec3(63.0, 101.0, 0.0)), 4.0, false, Optional.empty(), MobBehaviour.Shield.DEFAULT_HINT);
        assertTrue(points.counts(CRYSTAL, false, Optional.of(false), pillar, boss), "near a point");
        assertFalse(points.counts(CRYSTAL, false, Optional.of(false), new Vec3(40.0, 101.0, 0.0), boss), "off the points");
    }

    @Test
    void addsBarTitle() {
        MobBehaviour.AddsBar bar = parse("{\"boss\": {\"shield\": {\"entity\": \"minecraft:end_crystal\"}, \"adds_bar\": {}}}")
                .boss().orElseThrow().addsBar().orElseThrow();
        assertEquals(BossEvent.BossBarColor.PURPLE, bar.color());
        assertEquals(BossEvent.BossBarOverlay.PROGRESS, bar.overlay());
        Component name = bar.name(4);
        TranslatableContents contents = assertInstanceOf(TranslatableContents.class, name.getContents());
        assertEquals("mobs_ld.bar.crystals_left", contents.getKey());
        assertEquals("Crystals Left: %s", contents.getFallback());
        assertEquals(4, contents.getArgs()[0]);
        assertEquals("Crystals Left: 4", name.getString(), "the fallback reads without a language file");
    }

    @Test
    void langFilesHaveTheNewKeys() throws Exception {
        for (String lang : List.of("en_us", "uk_ua")) {
            try (Reader reader = new InputStreamReader(DragonShieldTest.class.getResourceAsStream(
                    "/assets/mobs_ld/lang/" + lang + ".json"), StandardCharsets.UTF_8)) {
                var json = JsonParser.parseReader(reader).getAsJsonObject();
                assertTrue(json.has("mobs_ld.bar.crystals_left"), lang);
                assertTrue(json.has(MobBehaviour.Shield.CRYSTALS_HINT), lang);
            }
        }
    }

    @Test
    void pointsAreDistinctAndAtMostAll() {
        List<Vec3> points = List.of(new Vec3(1, 0, 0), new Vec3(2, 0, 0), new Vec3(3, 0, 0), new Vec3(4, 0, 0),
                new Vec3(5, 0, 0));
        Random random = new Random(7);
        for (int n = 0; n <= 7; n++) {
            List<Vec3> picked = SummonEvent.pickPoints(points, n, random::nextInt);
            assertEquals(Math.min(n, points.size()), picked.size());
            assertEquals(picked.size(), new HashSet<>(picked).size(), "distinct");
            assertTrue(points.containsAll(picked));
        }
        Set<Vec3> seen = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            seen.addAll(SummonEvent.pickPoints(points, 1, random::nextInt));
        }
        assertEquals(5, seen.size(), "every point gets picked");
    }

    @Test
    void fixedPointSummonsParse() {
        SummonEvent summon = assertInstanceOf(SummonEvent.class, AbilityEvent.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(
                "{\"type\": \"summon\", \"at\": 0, \"entity\": \"minecraft:end_crystal\", \"count\": 6,"
                        + " \"placement\": {\"around\": \"points\", \"points\": [[63.5, 101, 0.5], [50.5, 106, 36.5]]},"
                        + " \"show_bottom\": true, \"spawn_fx\": {\"burst\": true, \"ring\": \"minecraft:end_rod\"}}")).getOrThrow());
        assertEquals(SummonEvent.Placement.Around.POINTS, summon.placement().orElseThrow().around());
        assertEquals(List.of(new Vec3(63.5, 101.0, 0.5), new Vec3(50.5, 106.0, 36.5)), summon.placement().orElseThrow().points());
        assertEquals(Optional.of(true), summon.setup().showBottom());
        SummonEvent.SpawnFx fx = summon.setup().spawnFx().orElseThrow();
        assertTrue(fx.burst() && fx.ring().isPresent());
        assertEquals(3.0, fx.ringRadius());
        assertTrue(AbilityEvent.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(
                "{\"type\": \"summon\", \"at\": 0, \"entity\": \"minecraft:end_crystal\", \"placement\": {\"around\": \"points\"}}"))
                .error().isPresent(), "points placement without points");
        assertTrue(AbilityEvent.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(
                "{\"type\": \"summon\", \"at\": 0, \"entity\": \"minecraft:end_crystal\", \"placement\": {\"around\": \"points\","
                        + " \"points\": [[1, 2]]}}")).error().isPresent(), "a point is [x, y, z]");
        SummonEvent plain = assertInstanceOf(SummonEvent.class, AbilityEvent.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(
                "{\"type\": \"summon\", \"at\": 0, \"entity\": \"minecraft:zombie\"}")).getOrThrow());
        assertEquals(SummonEvent.Setup.NONE, plain.setup(), "old summons set nothing up");
    }

    @Test
    void crystalHealIsOffForHostedDragons() {
        assertFalse(DragonHostOptions.DEFAULTS.crystalHeal());
        MobBehaviour on = parse("{\"host\": {\"type\": \"mobs_ld:ender_dragon\", \"only_tagged\": [\"t\"], \"crystal_heal\": true}}");
        assertTrue(((DragonHostOptions) on.hostOptions(0).orElseThrow()).crystalHeal());
    }

    /** The shipped file keeps the shield and revive off; the samples switch them on (and nothing else changes). */
    @Test
    void shippedFileAndSamples() throws Exception {
        MobBehaviour shipped;
        try (Reader reader = new InputStreamReader(DragonShieldTest.class.getResourceAsStream(
                "/data/minecraft/mob_behaviour/ender_dragon.json"), StandardCharsets.UTF_8)) {
            shipped = MobBehaviour.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseReader(reader)).getOrThrow();
        }
        assertTrue(shipped.boss().orElseThrow().shield().isEmpty(), "shield off in the jar");
        assertTrue(shipped.phases().stream().allMatch(phase -> phase.transition().isEmpty()), "no revive in the jar");
        for (String name : List.of("ender_dragon_shield_on.json", "ender_dragon_all_on.json")) {
            MobBehaviour on = load(sample(name));
            MobBehaviour.Boss boss = on.boss().orElseThrow();
            MobBehaviour.Shield shield = boss.shield().orElseThrow();
            assertEquals(CRYSTAL, shield.entity());
            assertTrue(shield.withBase() && shield.glowing() && !shield.summonedOnly(), name);
            assertEquals(Optional.of(BossEvent.BossBarColor.WHITE), shield.bar().orElseThrow().color());
            assertTrue(boss.addsBar().isPresent());
            MobBehaviour.Phase revive = on.phases().stream().filter(phase -> phase.belowHealth() == 0.25).findFirst().orElseThrow();
            SummonEvent summon = revive.transition().orElseThrow().events().stream()
                    .filter(SummonEvent.class::isInstance).map(SummonEvent.class::cast).findFirst().orElseThrow();
            assertEquals(CRYSTAL, summon.entity());
            assertEquals(6, summon.count().roll(1, bound -> 0));
            assertEquals(10, summon.placement().orElseThrow().points().size());
            assertEquals(Optional.of(true), summon.setup().showBottom(), "they count for the shield");
            assertEquals(shipped.abilities().keySet(), on.abilities().keySet(), name);
        }
        DragonHostOptions shieldOnly = (DragonHostOptions) load(sample("ender_dragon_shield_on.json")).hostOptions(0).orElseThrow();
        assertEquals(DragonHostOptions.DEFAULTS.fireball(), shieldOnly.fireball(), "the shield sample keeps the attacks off");
    }
}
