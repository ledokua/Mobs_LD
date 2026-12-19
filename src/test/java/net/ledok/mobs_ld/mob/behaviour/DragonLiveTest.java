package net.ledok.mobs_ld.mob.behaviour;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.ledok.mobs_ld.mob.behaviour.event.CloudSpec;
import net.ledok.mobs_ld.mob.behaviour.event.HomingEvent;
import net.ledok.mobs_ld.mob.host.dragon.DragonHostOptions;
import net.ledok.mobs_ld.mob.host.dragon.FireballHook;
import net.ledok.mobs_ld.mob.host.dragon.HandOff;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.BossEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Ender Dragon rework's M4: {@code boss.heal_on_player_kill}, the dragon's {@code hand_off} to a datapack's death
 * sequence, and the live file.
 */
class DragonLiveTest {
    private static final Set<String> STELLARITY_DEATH = Set.of("stellarity.to_portal", "stellarity.at_portal");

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

    private static MobBehaviour live() throws Exception {
        Path file = Path.of(System.getProperty("mobs_ld.projectDir", "."), "docs", "examples", "vanilla_host",
                "ender_dragon_live.json");
        return MobBehaviour.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(Files.readString(file)))
                .getOrThrow(message -> new AssertionError(file + ": " + message));
    }

    private static MobBehaviour shipped() throws Exception {
        try (Reader reader = new InputStreamReader(DragonLiveTest.class.getResourceAsStream(
                "/data/minecraft/mob_behaviour/ender_dragon.json"), StandardCharsets.UTF_8)) {
            return MobBehaviour.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseReader(reader)).getOrThrow();
        }
    }

    @Test
    void healOnKillParses() {
        MobBehaviour.HealOnKill plain = parse("{\"boss\": {\"heal_on_player_kill\": 0.05}}").boss().orElseThrow()
                .healOnPlayerKill().orElseThrow();
        assertEquals(0.05, plain.fraction());
        assertTrue(plain.message().isEmpty() && plain.sound().isEmpty());
        MobBehaviour.HealOnKill full = parse("{\"boss\": {\"heal_on_player_kill\": {\"fraction\": 0.1,"
                + " \"message\": \"k\", \"sound\": \"minecraft:entity.ender_dragon.growl\"}}}").boss().orElseThrow()
                .healOnPlayerKill().orElseThrow();
        assertEquals(Optional.of("k"), full.message());
        assertTrue(full.sound().isPresent());
        assertTrue(parse("{\"boss\": {}}").boss().orElseThrow().healOnPlayerKill().isEmpty(), "off by default");
        assertTrue(MobBehaviour.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(
                "{\"boss\": {\"heal_on_player_kill\": 2}}")).error().isPresent(), "a fraction of max health");
        // 5 % of a million, capped at the max.
        assertEquals(400_000.0F, plain.healed(350_000.0F, 1_000_000.0F), 0.5F);
        assertEquals(1_000_000.0F, plain.healed(990_000.0F, 1_000_000.0F));
    }

    /** The stand-down decision: Stellarity's death tags, or a dragon held at 1 HP after a lethal hit in flight. */
    @Test
    void handOffDecision() {
        HandOff stellarity = new HandOff(List.copyOf(STELLARITY_DEATH), Optional.of(1.0));
        assertFalse(stellarity.active(Set.of("fe.boss", "fe.mob"), 400_000.0F), "fighting");
        assertTrue(stellarity.active(Set.of("fe.boss", "stellarity.to_portal"), 1.0F), "flying to the portal");
        assertTrue(stellarity.active(Set.of("fe.boss", "stellarity.at_portal"), 1.0F), "held at the portal");
        assertTrue(stellarity.active(Set.of("fe.boss"), 1.0F), "the tick before Stellarity tags it");
        assertTrue(stellarity.active(Set.of("fe.boss"), 0.4F));
        assertFalse(stellarity.active(Set.of("fe.boss"), 1.5F));
        assertFalse(HandOff.NONE.active(STELLARITY_DEATH, 0.0F), "off by default");
        assertEquals(HandOff.NONE, DragonHostOptions.DEFAULTS.handOff());
        HandOff tagsOnly = new HandOff(List.of("x"), Optional.empty());
        assertFalse(tagsOnly.active(Set.of(), 0.0F), "health does not count without at_or_below_health");
    }

    /**
     * Audit M1: only a tag proves Stellarity's death sequence had the dragon, so only then is vanilla's exit portal
     * suppressed. A dragon vanilla killed first (sitting, or its death phase) has none and gets vanilla's end.
     */
    @Test
    void onlyAHandOffTagProvesTheDatapackTookTheDeath() {
        HandOff stellarity = new HandOff(List.copyOf(STELLARITY_DEATH), Optional.of(1.0));
        assertTrue(stellarity.tagged(Set.of("fe.boss", "stellarity.at_portal")));
        assertTrue(stellarity.tagged(Set.of("stellarity.to_portal")));
        assertFalse(stellarity.tagged(Set.of("fe.boss", "fe.mob")), "killed by vanilla before Stellarity tagged it");
        assertTrue(stellarity.active(Set.of("fe.boss"), 0.0F), "at 0 HP the engine still stands down");
        assertFalse(HandOff.NONE.tagged(STELLARITY_DEATH), "no tags configured: nothing is proof");
    }

    @Test
    void shippedFileHandsOffButStaysOff() throws Exception {
        MobBehaviour shipped = shipped();
        DragonHostOptions options = (DragonHostOptions) shipped.hostOptions(0).orElseThrow();
        assertEquals(new HandOff(List.of("stellarity.to_portal", "stellarity.at_portal"), Optional.of(1.0)), options.handOff(),
                "even with everything off it never fights Stellarity's death sequence");
        assertEquals(FireballHook.VANILLA, options.fireball());
        assertTrue(shipped.boss().orElseThrow().shield().isEmpty());
        assertTrue(shipped.boss().orElseThrow().healOnPlayerKill().isEmpty());
    }

    @Test
    void liveFileHasEverythingOn() throws Exception {
        MobBehaviour live = live();
        DragonHostOptions options = (DragonHostOptions) live.hostOptions(0).orElseThrow();
        assertEquals(FireballHook.Mode.ABILITIES, options.fireball().mode());
        assertTrue(options.breath().cloud().isPresent());
        assertEquals(1, live.abilities().get("blight").weight());
        assertTrue(options.handOff().active(Set.of("stellarity.at_portal"), 1.0F));
        assertFalse(options.crystalHeal());
        MobBehaviour.Boss boss = live.boss().orElseThrow();
        assertTrue(boss.shield().isPresent() && boss.addsBar().isPresent());
        assertEquals(0.05, boss.healOnPlayerKill().orElseThrow().fraction());
        assertEquals(List.of(1.0, 0.66, 0.5, 0.33, 0.25, 0.15),
                live.phases().stream().map(MobBehaviour.Phase::belowHealth).toList());
        assertTrue(live.phases().get(4).transition().isPresent(), "the crystal revive at 25 %");
        assertEquals(Optional.of(BossEvent.BossBarColor.RED), live.phases().get(5).bar().orElseThrow().color());
        // The placeholders stay at Stellarity's raw numbers: both versions scale them by the dragon's damage_dealt.
        CloudSpec fireballCloud = ((HomingEvent) live.abilities().get("fireballs_1").events().get(0)).impact()
                .orElseThrow().cloud().orElseThrow();
        assertEquals(6.0, fireballCloud.damage());
        assertEquals(6.0, options.breath().cloud().orElseThrow().damage());
        // Ball of Blight was retuned on live feedback (2026-12-09): sprint-fast, a turn limit so a late sidestep dodges it,
        // and sized to almost one-shot a level-55 paladin at the 80 % Eden DR cap.
        HomingEvent blight = (HomingEvent) live.abilities().get("blight").events().get(0);
        assertEquals(300.0, blight.hit().orElseThrow().amount().orElseThrow());
        assertEquals(Optional.of(8.0), blight.turn());
        assertEquals(4.0, ((HomingEvent) live.abilities().get("shulker_hell").events().get(0)).hit().orElseThrow().amount().orElseThrow());
    }

    @Test
    void healLineShips() throws Exception {
        for (String lang : List.of("en_us", "uk_ua")) {
            try (Reader reader = new InputStreamReader(DragonLiveTest.class.getResourceAsStream(
                    "/assets/mobs_ld/lang/" + lang + ".json"), StandardCharsets.UTF_8)) {
                assertTrue(JsonParser.parseReader(reader).getAsJsonObject().has("mobs_ld.boss.healed_on_kill"), lang);
            }
        }
    }

    /** Audit M4: the tickets shrink once the End has been empty a while, never during its death. */
    @Test
    void ticketsShrinkOnlyInAnEmptyEnd() {
        assertFalse(net.ledok.mobs_ld.mob.host.dragon.DragonAdapter.quiet(0, false));
        assertFalse(net.ledok.mobs_ld.mob.host.dragon.DragonAdapter.quiet(
                net.ledok.mobs_ld.mob.host.dragon.DragonAdapter.QUIET_AFTER_TICKS - 1, false));
        assertTrue(net.ledok.mobs_ld.mob.host.dragon.DragonAdapter.quiet(
                net.ledok.mobs_ld.mob.host.dragon.DragonAdapter.QUIET_AFTER_TICKS, false));
        assertFalse(net.ledok.mobs_ld.mob.host.dragon.DragonAdapter.quiet(100000, true), "a dying dragon keeps them");
        assertTrue(net.ledok.mobs_ld.mob.host.dragon.DragonAdapter.QUIET_AFTER_TICKS < 300, "before vanilla stops ticking the End");
    }
}
