package net.ledok.mobs_ld.mob.behaviour;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import net.ledok.mobs_ld.mob.LdMob;
import net.ledok.mobs_ld.mob.MobDeclaration;
import net.ledok.mobs_ld.mob.combat.MobCombat;
import net.ledok.mobs_ld.mob.behaviour.event.AbilityEvent;
import net.ledok.mobs_ld.mob.behaviour.event.CloudEvent;
import net.ledok.mobs_ld.mob.behaviour.event.DashEvent;
import net.ledok.mobs_ld.mob.behaviour.event.DespawnEvent;
import net.ledok.mobs_ld.mob.behaviour.event.EffectEvent;
import net.ledok.mobs_ld.mob.behaviour.event.FxEvent;
import net.ledok.mobs_ld.mob.behaviour.event.GrabEvent;
import net.ledok.mobs_ld.mob.behaviour.event.HitEvent;
import net.ledok.mobs_ld.mob.behaviour.event.HitSpec;
import net.ledok.mobs_ld.mob.behaviour.event.LeapEvent;
import net.ledok.mobs_ld.mob.behaviour.event.PullEvent;
import net.ledok.mobs_ld.mob.behaviour.event.SummonEvent;
import net.ledok.mobs_ld.mob.behaviour.event.TraceEvent;
import net.ledok.mobs_ld.mob.behaviour.event.VfxEvent;
import net.ledok.mobs_ld.mob.behaviour.event.VulnerableEvent;
import net.ledok.mobs_ld.network.SpellVfxKind;
import net.ledok.mobs_ld.registry.ModDamageTypes;
import net.ledok.mobs_ld.registry.ModEffects;
import net.minecraft.SharedConstants;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import software.bernie.geckolib.animation.Animation;
import software.bernie.geckolib.animation.keyframe.event.data.CustomInstructionKeyframeData;
import software.bernie.geckolib.animation.keyframe.event.data.ParticleKeyframeData;
import software.bernie.geckolib.animation.keyframe.event.data.SoundKeyframeData;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.loading.json.raw.Model;
import software.bernie.geckolib.loading.json.typeadapter.KeyFramesAdapter;
import software.bernie.geckolib.loading.object.BakedAnimations;
import software.bernie.geckolib.loading.object.BakedModelFactory;
import software.bernie.geckolib.loading.object.GeometryTree;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end verification for Krampus ({@code mobs_ld:krampus}) and his four flying timed Present summons
 * ({@code krampus_present_red}, {@code krampus_present_green}, {@code krampus_present_blue},
 * {@code krampus_present_cursed}): 3 escalating phases (6 -> 8 -> 10 thrown presents with parabolic {@code launch}),
 * 17 abilities with 7 unique dodgeable moves ({@code hoof_kick}, {@code goat_leap}, {@code winter_gale},
 * {@code ice_spike_line}, {@code basket_snatch}, {@code chain_whirlwind}, {@code midnight_bells}), 1:1 hitbox-to-VFX
 * alignment, generous dodge windows, zero player status-effect debuffs, summoner 30% max-HP heal + stacking Strength,
 * GeckoLib model/animation baking (19 Krampus clips + 1.45s fly-and-land present spawn), textures, hit tracks,
 * custom frost damage type, and localization.
 */
class KrampusBossTest {
    private static final ResourceLocation KRAMPUS_ID = ResourceLocation.fromNamespaceAndPath("mobs_ld", "krampus");
    private static final List<String> PRESENTS = List.of(
            "krampus_present_red", "krampus_present_green", "krampus_present_blue", "krampus_present_cursed");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        ModEffects.register();
    }

    private static JsonElement readJson(String path) throws Exception {
        InputStream stream = KrampusBossTest.class.getResourceAsStream(path);
        assertNotNull(stream, "Missing resource: " + path);
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader);
        }
    }

    @Test
    void krampusAndPresentDeclarationsShipCleanly() throws Exception {
        MobDeclaration krampus = MobDeclaration.codec(KRAMPUS_ID)
                .parse(JsonOps.INSTANCE, readJson("/mobs_ld/entities/krampus.json"))
                .getOrThrow(msg -> new AssertionError("krampus declaration: " + msg));
        assertEquals(1.8F, krampus.width());
        assertEquals(3.85F, krampus.height());
        assertEquals(3.15F, krampus.eyeHeight().orElseThrow());
        assertEquals(52, krampus.deathTicks());
        assertTrue(krampus.spawnEgg().isPresent());
        assertEquals(3.0, krampus.render().walkBlocksPerCycle());
        for (ResourceLocation attr : krampus.attributes().keySet()) {
            assertTrue(BuiltInRegistries.ATTRIBUTE.containsKey(attr), "Unknown attribute: " + attr);
        }
        assertNotNull(KrampusBossTest.class.getResourceAsStream("/assets/mobs_ld/models/item/krampus_spawn_egg.json"));

        ResourceLocation kbRes = ResourceLocation.withDefaultNamespace("generic.knockback_resistance");
        ResourceLocation maxHp = ResourceLocation.withDefaultNamespace("generic.max_health");
        for (String present : PRESENTS) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath("mobs_ld", present);
            MobDeclaration decl = MobDeclaration.codec(id)
                    .parse(JsonOps.INSTANCE, readJson("/mobs_ld/entities/" + present + ".json"))
                    .getOrThrow(msg -> new AssertionError(present + " declaration: " + msg));
            assertEquals(MobDeclaration.Body.GROUND, decl.body(), present);
            assertEquals(1.0, decl.attributes().getOrDefault(kbRes, 0.0), present + " must resist knockback");
            double hp = decl.attributes().getOrDefault(maxHp, 0.0);
            assertTrue(hp >= 10.0 && hp <= 24.0, present + " HP must stay balanced for minion_link, got " + hp);
            assertTrue(decl.spawnEgg().isPresent(), present + " must declare spawn egg");
            assertNotNull(KrampusBossTest.class.getResourceAsStream(
                    "/assets/mobs_ld/models/item/" + present + "_spawn_egg.json"), "Missing spawn egg model: " + present);
        }
    }

    @Test
    void krampusBehaviourHasEscalatingFlyingPresents1To1HitboxesAndFairDodgeWindows() throws Exception {
        MobBehaviour krampus = MobBehaviour.CODEC.parse(JsonOps.INSTANCE,
                        readJson("/data/mobs_ld/mob_behaviour/krampus.json"))
                .getOrThrow(msg -> new AssertionError("krampus behaviour: " + msg));

        assertEquals(Optional.of(15.0), krampus.declaredBase(ResourceLocation.withDefaultNamespace("generic.attack_damage")));
        assertTrue(krampus.hitsToBreak().isEmpty(), "Krampus himself uses normal HP damage, not hits_to_break");
        assertEquals(2.8, krampus.movement().distance(), 1.0e-6, "Standoff distance stays well inside melee reach");
        assertTrue(krampus.intro().isPresent() && krampus.intro().get().invulnerable());
        assertTrue(krampus.onDeath().isPresent());
        assertTrue(krampus.stagger().isPresent(), "Wall-crashed horn charge should stagger Krampus");

        // 3 escalating phases: 6 presents (P1) -> 8 presents (P2) -> 10 presents (P3).
        assertEquals(3, krampus.phases().size());
        assertEquals(List.of(1.0, 0.65, 0.3), krampus.phases().stream().map(MobBehaviour.Phase::belowHealth).toList());
        assertEquals(Optional.of("phase2"), krampus.phases().get(1).texture());
        assertEquals(Optional.of("phase2"), krampus.phases().get(2).texture());
        assertTrue(krampus.phases().get(1).transition().orElseThrow().invulnerable());
        assertTrue(krampus.phases().get(2).transition().orElseThrow().invulnerable());
        assertTrue(krampus.phases().get(2).attackSpeed() >= 1.6, "Phase 3 enters high-speed frenzy overdrive");
        assertTrue(krampus.phases().get(2).movement().orElseThrow().speed()
                > krampus.phases().get(1).movement().orElseThrow().speed(),
                "Phase 3 runs noticeably faster than Phase 2");

        int p1Count = verifyGiftTossWave(krampus, "gift_toss_p1", 6);
        int p2Count = verifyGiftTossWave(krampus, "gift_toss_p2", 8);
        int p3Count = verifyGiftTossWave(krampus, "gift_toss_p3", 10);
        assertTrue(p1Count == 6 && p2Count == 8 && p3Count == 10,
                "Gift waves must escalate 6 -> 8 -> 10 by phase");

        // Verify 1:1 hitbox alignment & relentless low-delay aggressive boss pacing.
        assertTrue(krampus.boss().orElseThrow().recovery() <= 0.2, "Krampus stays aggressive with minimal post-attack freeze");
        assertTrue(krampus.globalCooldown() <= 0.35, "Krampus chains attacks quickly with low global cooldown");

        MobBehaviour.Ability birch = krampus.abilities().get("birch_switch");
        assertNotNull(birch);
        HitEvent birchHit = birch.events().stream().filter(HitEvent.class::isInstance).map(HitEvent.class::cast).findFirst().orElseThrow();
        assertTrue(birchHit.shape() instanceof Shape.Rectangle r && r.length() >= birch.range().max(),
                "birch_switch rectangle must cover full melee range");
        assertTrue(birch.events().stream().anyMatch(e -> e instanceof VfxEvent v && v.kind() == SpellVfxKind.KRAMPUS_BIRCH_SNAP));

        MobBehaviour.Ability bellSlam = krampus.abilities().get("bell_toll_slam");
        assertNotNull(bellSlam);
        List<HitEvent> twinBells = bellSlam.events().stream().filter(HitEvent.class::isInstance).map(HitEvent.class::cast).toList();
        assertEquals(2, twinBells.size(), "bell_toll_slam drops two side-by-side bells leaving a center safe gap");
        assertEquals(-2.2, twinBells.get(0).side(), 1.0e-6);
        assertEquals(2.2, twinBells.get(1).side(), 1.0e-6);
        assertTrue(bellSlam.events().stream().anyMatch(e -> e instanceof VfxEvent v && v.kind() == SpellVfxKind.KRAMPUS_BELL_DROP));

        MobBehaviour.Ability kick = krampus.abilities().get("hoof_back_kick");
        assertNotNull(kick);
        assertTrue(kick.behind().isPresent(), "hoof_back_kick punishes players camping behind Krampus");
        HitEvent kickHit = kick.events().stream().filter(HitEvent.class::isInstance).map(HitEvent.class::cast).findFirst().orElseThrow();
        assertEquals(Optional.of(180.0), kickHit.rotate(), "hoof_back_kick strikes directly behind Krampus");
        assertTrue(kickHit.shape() instanceof Shape.Rectangle);
        assertTrue(kick.events().stream().anyMatch(e -> e instanceof VfxEvent v && v.kind() == SpellVfxKind.KRAMPUS_HOOF_KICK));

        MobBehaviour.Ability plow = krampus.abilities().get("snowplow_trench");
        assertNotNull(plow);
        DashEvent plowDash = plow.events().stream().filter(DashEvent.class::isInstance).map(DashEvent.class::cast).findFirst().orElseThrow();
        assertEquals(Optional.of(2.2), plowDash.width().blocks());
        assertTrue(plow.events().stream().anyMatch(e -> e instanceof VfxEvent v && v.kind() == SpellVfxKind.KRAMPUS_SNOWPLOW
                && v.origin() == VfxEvent.VfxOrigin.LOCKED && v.windup() >= 0.90),
                "snowplow_trench uses blocky snowplow VFX locked 1:1 to dash corridor");

        MobBehaviour.Ability coal = krampus.abilities().get("coal_barrage");
        assertNotNull(coal);
        List<HitEvent> coalHits = coal.events().stream().filter(HitEvent.class::isInstance).map(HitEvent.class::cast).toList();
        assertEquals(3, coalHits.size(), "coal_barrage hurls 3 parabolic coal blocks from Krampus's basket");
        assertTrue(coal.events().stream().anyMatch(e -> e instanceof VfxEvent v && v.kind() == SpellVfxKind.KRAMPUS_COAL_TOSS));

        MobBehaviour.Ability chain = krampus.abilities().get("chain_snare_yank");
        assertNotNull(chain);
        PullEvent chainPull = chain.events().stream().filter(PullEvent.class::isInstance).map(PullEvent.class::cast).findFirst().orElseThrow();
        assertEquals(PullEvent.Mode.INWARD, chainPull.mode());
        assertEquals(0.0, chainPull.lift(), 1.0e-9, "chain_snare_yank pulls horizontally with zero air lift");
        assertTrue(chain.events().stream().anyMatch(e -> e instanceof VfxEvent v && v.kind() == SpellVfxKind.KRAMPUS_CHAIN_LASH));

        MobBehaviour.Ability pincerP2 = krampus.abilities().get("glacier_pincer");
        assertNotNull(pincerP2);
        List<HitEvent> wallsP2 = pincerP2.events().stream().filter(HitEvent.class::isInstance).map(HitEvent.class::cast).toList();
        assertEquals(2, wallsP2.size(), "glacier_pincer raises two parallel outer packed-ice walls (center safe)");
        assertEquals(-4.0, wallsP2.get(0).side(), 1.0e-6);
        assertEquals(4.0, wallsP2.get(1).side(), 1.0e-6);

        MobBehaviour.Ability pincerP3 = krampus.abilities().get("glacier_pincer_p3");
        assertNotNull(pincerP3);
        assertTrue(krampus.phases().get(2).abilities().contains("glacier_pincer_p3"), "Phase 3 upgrades to flanks-then-center ice walls");
        List<HitEvent> wallsP3 = pincerP3.events().stream().filter(HitEvent.class::isInstance).map(HitEvent.class::cast).toList();
        assertEquals(3, wallsP3.size(), "glacier_pincer_p3 raises outer walls first, then center wall");
        assertEquals(0.0, wallsP3.get(2).side(), 1.0e-6);

        // Verify the 4 new stall-eliminating unique Minecraft attacks + boss audio density.
        assertNotNull(krampus.abilities().get("sleigh_bell_zig_zag"));
        assertNotNull(krampus.abilities().get("frost_stomp_cross"));
        MobBehaviour.Ability icicle = krampus.abilities().get("icicle_anvil_drop");
        assertNotNull(icicle);
        assertTrue(icicle.events().stream().anyMatch(e -> e instanceof VfxEvent v && v.kind() == SpellVfxKind.KRAMPUS_ICE_DROP));
        assertNotNull(krampus.abilities().get("naughty_coal_wall"));
        assertFalse(krampus.abilities().get("birch_switch").noRepeat(),
                "birch_switch stays repeatable as melee fallback so Krampus never stalls in close range");

        // Check localization + fair combat invariants across all timelines.
        JsonObject enUs = readJson("/assets/mobs_ld/lang/en_us.json").getAsJsonObject();
        JsonObject ukUa = readJson("/assets/mobs_ld/lang/uk_ua.json").getAsJsonObject();
        assertFalse(enUs.has("effect.mobs_ld.krampus_frostbite"), "Removed krampus_frostbite key must not linger in en_us");
        assertFalse(ukUa.has("effect.mobs_ld.krampus_frostbite"), "Removed krampus_frostbite key must not linger in uk_ua");
        for (String key : List.of(
                "entity.mobs_ld.krampus", "item.mobs_ld.krampus_spawn_egg",
                "death.attack.mobs_ld.krampus_frost", "death.attack.mobs_ld.krampus_frost.player",
                "mobs_ld.stacks.naughty_list", "mobs_ld.cue.krampus.phase3",
                "mobs_ld.cue.krampus.bell_toll_slam", "mobs_ld.cue.krampus.sleigh_bell_zig_zag",
                "mobs_ld.cue.krampus.frost_stomp_cross", "mobs_ld.cue.krampus.hoof_kick",
                "mobs_ld.cue.krampus.horn_charge", "mobs_ld.cue.krampus.coal_barrage",
                "mobs_ld.cue.krampus.icicle_anvil_drop", "mobs_ld.cue.krampus.naughty_coal_wall",
                "mobs_ld.cue.krampus.chain_snare_yank", "mobs_ld.cue.krampus.glacier_pincer",
                "mobs_ld.cue.krampus.glacier_pincer_p3")) {
            assertTrue(enUs.has(key), "en_us missing " + key);
            assertTrue(ukUa.has(key), "uk_ua missing " + key);
        }
        for (String present : PRESENTS) {
            for (String key : List.of("entity.mobs_ld." + present, "item.mobs_ld." + present + "_spawn_egg")) {
                assertTrue(enUs.has(key), "en_us missing " + key);
                assertTrue(ukUa.has(key), "uk_ua missing " + key);
            }
        }

        for (Optional<MobBehaviour.Ability> lifecycle : List.of(krampus.intro(), krampus.onDeath())) {
            for (AbilityEvent event : lifecycle.orElseThrow().events()) {
                assertFalse(event instanceof VfxEvent, "intro/on_death must not emit VFX");
                assertFalse(event instanceof HitEvent, "intro/on_death must not deal damage");
                assertFalse(event instanceof CloudEvent, "intro/on_death must not spawn clouds");
            }
        }

        List<MobBehaviour.Ability> combatTimelines = new ArrayList<>(krampus.abilities().values());
        krampus.phases().forEach(p -> p.transition().ifPresent(combatTimelines::add));

        int vulnerableCount = 0;
        int frostHits = 0;
        for (MobBehaviour.Ability ability : combatTimelines) {
            boolean hasDamage = ability.events().stream().anyMatch(e ->
                    e instanceof HitEvent || e instanceof TraceEvent || (e instanceof DashEvent d && d.hit().isPresent()));
            for (AbilityEvent event : ability.events()) {
                assertFalse(event instanceof GrabEvent, "Krampus must not duplicate Midra's grab");
                assertFalse(event instanceof LeapEvent, "Krampus must not duplicate Midra/Nameless King leaps");
                if (event instanceof FxEvent fx) {
                    fx.sound().ifPresent(s -> assertTrue(BuiltInRegistries.SOUND_EVENT.containsKey(s.id()),
                            "Unknown sound: " + s.id()));
                    fx.message().ifPresent(m -> {
                        assertTrue(enUs.has(m.key()), "en_us missing cue " + m.key());
                        assertTrue(ukUa.has(m.key()), "uk_ua missing cue " + m.key());
                    });
                } else if (event instanceof HitEvent hit) {
                    assertFalse(hit.telegraph().show(), "Krampus uses blocky Minecraft VFX instead of flat ground boxes");
                    assertFalse(hit.telegraph().arrow(), "Krampus must not draw ground arrows");
                    assertFalse(hit.shape() instanceof Shape.Rays, "Krampus must not duplicate radial star rays");
                    assertTrue(hit.at() - hit.begin() >= 0.78 - 1.0e-6,
                            "Every hit in " + ability.clip() + " needs >= 0.78 s dodge window, got " + (hit.at() - hit.begin()));
                    boolean hasLockedVfx = ability.events().stream().anyMatch(other ->
                            other instanceof VfxEvent vfx && vfx.origin() == VfxEvent.VfxOrigin.LOCKED
                                    && FxEvent.sameMoment(vfx.at() + vfx.windup(), hit.at())
                                    && FxEvent.sameMoment(vfx.at(), hit.begin()));
                    assertTrue(hasLockedVfx, "Hit at " + hit.at() + " in " + ability.clip()
                            + " must be paired 1:1 with a locked Minecraft-block VFX matching its exact windup and impact");
                    if (hit.hit().damageType().filter(id -> id.equals(ModDamageTypes.KRAMPUS_FROST.location())).isPresent()) {
                        frostHits++;
                    }
                    assertTrue(hit.hit().effects().isEmpty(),
                            "Krampus must not inflict status-effect debuffs on players (" + ability.clip() + ")");
                } else if (event instanceof DashEvent dash && dash.hit().isPresent()) {
                    assertFalse(dash.telegraph().show());
                    assertTrue(dash.at() - dash.begin() >= 0.90 - 1.0e-6, "Snowplow charge needs >= 0.90 s telegraph");
                    assertTrue(dash.hit().get().effects().isEmpty(), "Dash must not inflict status-effect debuffs");
                } else if (event instanceof PullEvent pull) {
                    assertEquals(0.0, pull.lift(), 1.0e-9, "Krampus pulls must stay horizontal (no air lift)");
                } else if (event instanceof VulnerableEvent) {
                    vulnerableCount++;
                } else if (event instanceof VfxEvent vfx) {
                    assertTrue(hasDamage, "No VFX on non-damaging ability " + ability.clip());
                    assertEquals(VfxEvent.VfxOrigin.LOCKED, vfx.origin(),
                            "All Krampus combat VFX must lock 1:1 to server hitboxes");
                    assertTrue(vfx.kind().isKrampusBlocky(),
                            "Krampus must exclusively use his own Minecraft-block VFX, not " + vfx.kind());
                }
            }
        }
        assertTrue(vulnerableCount >= 5, "Expected fair melee vulnerable windows, got " + vulnerableCount);
        assertTrue(frostHits >= 8, "Expected krampus_frost spell hits across coal & ice walls, got " + frostHits);
    }

    private static int verifyGiftTossWave(MobBehaviour krampus, String abilityName, int expectedSoloTotal) {
        MobBehaviour.Ability toss = krampus.abilities().get(abilityName);
        assertNotNull(toss, "Missing " + abilityName);
        assertTrue(toss.skipWhenFull(), abilityName + " should set skip_when_full");
        List<SummonEvent> summons = toss.events().stream()
                .filter(SummonEvent.class::isInstance).map(SummonEvent.class::cast).toList();
        assertEquals(3, summons.size(), abilityName + " throws presents in 3 staggered flying bursts");
        int totalSolo = 0;
        for (int i = 0; i < summons.size(); i++) {
            SummonEvent summon = summons.get(i);
            assertTrue(summon.bound() && !summon.perType() && !summon.loot() && !summon.xp(), abilityName);
            assertTrue(summon.minionLink().isPresent(), abilityName + " rewards breaking presents");
            assertTrue(summon.launch().isPresent(), abilityName + " must launch presents along a parabolic arc");
            assertEquals(0.85, summon.launch().get().duration(), 1.0e-6, "Matches 0.85s airborne spin in present spawn clip");
            ResourceLocation cursedId = ResourceLocation.fromNamespaceAndPath("mobs_ld", "krampus_present_cursed");
            boolean hasCursed = summon.entity().equals(cursedId) || summon.pool().alternatives().contains(cursedId);
            if (i < 2) {
                assertFalse(hasCursed, abilityName + " burst " + i + " must only roll 1-hit & 2-hit presents so 3-hit stays rare");
            } else {
                assertTrue(hasCursed, abilityName + " burst 3 includes rare 3-hit cursed present");
            }
            totalSolo += summon.count().min();
        }
        assertEquals(expectedSoloTotal, totalSolo, abilityName + " solo wave size");
        return totalSolo;
    }

    @Test
    void summonLaunchCodecAndParabolicArcMathWorkCleanly() {
        JsonElement json = JsonParser.parseString(
                "{\"height\": 3.6, \"duration\": 0.85, \"from_up\": 2.5, \"from_forward\": -0.35, \"from_right\": 0.4}");
        SummonEvent.Launch launch = SummonEvent.Launch.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        assertEquals(3.6, launch.height(), 1.0e-9);
        assertEquals(0.85, launch.duration(), 1.0e-9);
        assertEquals(2.5, launch.fromUp(), 1.0e-9);
        assertEquals(-0.35, launch.fromForward(), 1.0e-9);
        assertEquals(0.4, launch.fromRight(), 1.0e-9);

        Vec3 start = new Vec3(0.0, 2.5, 0.0);
        Vec3 end = new Vec3(8.0, 0.0, 6.0);
        Vec3 p0 = LdMob.arcPoint(start, end, 4.0, 0.0);
        Vec3 pMid = LdMob.arcPoint(start, end, 4.0, 0.5);
        Vec3 p1 = LdMob.arcPoint(start, end, 4.0, 1.0);
        assertEquals(start.x, p0.x, 1.0e-6);
        assertEquals(start.y, p0.y, 1.0e-6);
        assertEquals(start.z, p0.z, 1.0e-6);
        assertEquals(4.0, pMid.x, 1.0e-6);
        assertEquals(1.25 + 4.0, pMid.y, 1.0e-6, "Apex rises exact height blocks above linear midpoint");
        assertEquals(3.0, pMid.z, 1.0e-6);
        assertEquals(end.x, p1.x, 1.0e-6);
        assertEquals(end.y, p1.y, 1.0e-6);
        assertEquals(end.z, p1.z, 1.0e-6);
    }

    @Test
    void allFourPresentsHealSummonerBy30PercentAndStackStrengthIfUnbroken() throws Exception {
        JsonObject enUs = readJson("/assets/mobs_ld/lang/en_us.json").getAsJsonObject();
        JsonObject ukUa = readJson("/assets/mobs_ld/lang/uk_ua.json").getAsJsonObject();
        ResourceLocation strengthId = ResourceLocation.withDefaultNamespace("strength");

        for (String present : PRESENTS) {
            MobBehaviour behaviour = MobBehaviour.CODEC.parse(JsonOps.INSTANCE,
                            readJson("/data/mobs_ld/mob_behaviour/" + present + ".json"))
                    .getOrThrow(msg -> new AssertionError(present + " behaviour: " + msg));

            int expectedHits = switch (present) {
                case "krampus_present_blue", "krampus_present_green" -> 1;
                case "krampus_present_red" -> 2;
                case "krampus_present_cursed" -> 3;
                default -> throw new AssertionError("Unexpected present: " + present);
            };
            assertEquals(Optional.of(expectedHits), behaviour.hitsToBreak(),
                    present + " must break in exactly " + expectedHits + " hit(s)");

            assertEquals(MobBehaviour.Movement.Style.STATIONARY, behaviour.movement().style(), present);
            assertEquals(MobBehaviour.TargetRule.Kind.SUMMONER, behaviour.movement().follow().kind(), present);
            assertEquals(1.45, behaviour.intro().orElseThrow().duration(), 1.0e-6,
                    present + " intro matches 0.85s flight + 0.60s landing bounce");

            for (Optional<MobBehaviour.Ability> lifecycle : List.of(behaviour.intro(), behaviour.onDeath())) {
                for (AbilityEvent event : lifecycle.orElseThrow().events()) {
                    assertFalse(event instanceof VfxEvent, present + " intro/death must not emit VFX");
                    assertFalse(event instanceof HitEvent, present + " intro/death must not deal damage");
                }
            }

            MobBehaviour.Ability empower = behaviour.abilities().get("gift_empower");
            assertNotNull(empower, present + " missing gift_empower");
            assertEquals(0, empower.weight(), present + " gift_empower must only trigger via fuse");
            assertTrue(empower.forceAfter().orElse(0.0) >= 15.0,
                    present + " fuse must give fair break window for 6-10 present waves");
            assertTrue(empower.events().stream().anyMatch(DespawnEvent.class::isInstance), present + " despawns after popping");

            EffectEvent summonerEmpower = empower.events().stream()
                    .filter(EffectEvent.class::isInstance).map(EffectEvent.class::cast).findFirst().orElseThrow();
            assertEquals(EffectEvent.On.SUMMONER, summonerEmpower.on(), present);
            assertEquals(0.30, summonerEmpower.healPercent(), 1.0e-9, present + " must heal Krampus for 30% max HP");
            assertTrue(summonerEmpower.stackAmplifier(), present + " Strength buff must stack across unbroken presents");
            assertTrue(summonerEmpower.effects().stream().anyMatch(e -> e.id().equals(strengthId)),
                    present + " must grant minecraft:strength to Krampus");

            HitEvent burst = empower.events().stream()
                    .filter(HitEvent.class::isInstance).map(HitEvent.class::cast).findFirst().orElseThrow();
            assertTrue(burst.shape() instanceof Shape.Ring, present + " must use hollow ring so melee attackers have a safe interior");
            Shape.Ring ring = (Shape.Ring) burst.shape();
            assertTrue(ring.inner() >= 2.4 && ring.outer() <= 6.2, present + " ring bounds");
            assertTrue(burst.at() - burst.begin() >= 1.2 - 1.0e-6, present + " burst needs >= 1.2 s telegraph");
            assertTrue(burst.hit().effects().isEmpty(), present + " burst must not inflict player status debuffs");
            assertTrue(empower.events().stream().anyMatch(e -> e instanceof VfxEvent v && v.kind() == SpellVfxKind.KRAMPUS_GIFT_POP),
                    present + " must use blocky Minecraft KRAMPUS_GIFT_POP VFX");

            for (MobBehaviour.Ability ab : behaviour.abilities().values()) {
                for (AbilityEvent ev : ab.events()) {
                    if (ev instanceof FxEvent fx) {
                        fx.sound().ifPresent(s -> assertTrue(BuiltInRegistries.SOUND_EVENT.containsKey(s.id()),
                                "Unknown sound in " + present + ": " + s.id()));
                        fx.message().ifPresent(m -> {
                            assertTrue(enUs.has(m.key()), "en_us missing " + m.key());
                            assertTrue(ukUa.has(m.key()), "uk_ua missing " + m.key());
                        });
                    } else if (ev instanceof EffectEvent eff) {
                        for (HitSpec.EffectSpec spec : eff.effects()) {
                            assertTrue(BuiltInRegistries.MOB_EFFECT.containsKey(spec.id()),
                                    "Unknown effect in " + present + ": " + spec.id());
                        }
                    }
                }
            }
        }
    }

    @Test
    void effectEventSummonerHealAndStackingCodecAndMathWorkCleanly() {
        JsonElement legacy = JsonParser.parseString(
                "{\"type\":\"effect\",\"at\":1.0,\"effects\":[{\"id\":\"minecraft:glowing\",\"duration\":5}]}");
        EffectEvent decodedLegacy = (EffectEvent) AbilityEvent.CODEC.parse(JsonOps.INSTANCE, legacy).getOrThrow();
        assertEquals(EffectEvent.On.AROUND, decodedLegacy.on());
        assertEquals(0.0, decodedLegacy.heal());
        assertEquals(0.0, decodedLegacy.healPercent());
        assertFalse(decodedLegacy.stackAmplifier());
        assertEquals(4, decodedLegacy.maxAmplifier());

        JsonElement healOnly = JsonParser.parseString(
                "{\"type\":\"effect\",\"at\":1.0,\"on\":\"summoner\",\"heal_percent\":0.30}");
        EffectEvent decodedHeal = (EffectEvent) AbilityEvent.CODEC.parse(JsonOps.INSTANCE, healOnly).getOrThrow();
        assertEquals(EffectEvent.On.SUMMONER, decodedHeal.on());
        assertEquals(0.30, decodedHeal.healPercent(), 1.0e-9);
        assertTrue(decodedHeal.effects().isEmpty());

        JsonElement badPercent = JsonParser.parseString(
                "{\"type\":\"effect\",\"at\":1.0,\"on\":\"summoner\",\"heal_percent\":1.5}");
        DataResult<AbilityEvent> badResult = AbilityEvent.CODEC.parse(JsonOps.INSTANCE, badPercent);
        assertTrue(badResult.error().isPresent(), "heal_percent > 1.0 must fail validation");

        assertEquals(162.0F, EffectEvent.healAmount(540.0, 0.0, 0.30), 1.0e-4F);
        assertEquals(172.0F, EffectEvent.healAmount(540.0, 10.0, 0.30), 1.0e-4F);
        assertEquals(1, EffectEvent.nextAmplifier(0, 0, 3));
        assertEquals(2, EffectEvent.nextAmplifier(1, 0, 3));
        assertEquals(3, EffectEvent.nextAmplifier(2, 0, 3));
        assertEquals(3, EffectEvent.nextAmplifier(3, 0, 3));
        assertEquals(2, EffectEvent.nextAmplifier(0, 1, 3));
        assertEquals(3, EffectEvent.nextAmplifier(2, 1, 3));
    }

    @Test
    void hitsToBreakBreaksInExactHitCountsAcrossScaledAndNonDivisibleMaxHealth() {
        for (int expectedHits : List.of(1, 2, 3)) {
            for (float maxHp : new float[]{10.0F, 12.0F, 14.0F, 15.0F, 5400.0F}) {
                float health = maxHp;
                int hits = 0;
                while (health > 0.0F && hits < 20) {
                    float dmg = MobCombat.fixedHitDamage(health, maxHp, expectedHits);
                    assertTrue(dmg > 0.0F, "Every hit must deal positive damage");
                    health -= dmg;
                    hits++;
                }
                assertEquals(expectedHits, hits,
                        "maxHp=" + maxHp + " must die on exact hit #" + expectedHits);
                assertEquals(0.0F, health, 1.0e-5F, "Final hit must leave zero HP sliver");
                assertTrue(MobCombat.fixedHitStep(maxHp, expectedHits) > 0.0F);
            }
        }

        // Validation rejects hits_to_break < 1.
        JsonElement bad = JsonParser.parseString("{\"hits_to_break\": 0}");
        assertTrue(MobBehaviour.CODEC.parse(JsonOps.INSTANCE, bad).error().isPresent(),
                "hits_to_break=0 must fail codec validation");
    }

    @Test
    void krampusFrostDamageTypeShipsAndFrostbiteDebuffIsRemoved() throws Exception {
        JsonObject type = readJson("/data/mobs_ld/damage_type/krampus_frost.json").getAsJsonObject();
        assertEquals("mobs_ld.krampus_frost", type.get("message_id").getAsString());
        assertEquals("when_caused_by_living_non_player", type.get("scaling").getAsString());
        assertEquals("freezing", type.get("effects").getAsString());

        for (String tag : List.of("/data/minecraft/tags/damage_type/bypasses_shield.json",
                "/data/spell_engine/tags/damage_type/evadable.json")) {
            JsonObject file = readJson(tag).getAsJsonObject();
            assertFalse(file.get("replace").getAsBoolean(), tag);
            assertTrue(file.getAsJsonArray("values").contains(new JsonPrimitive("mobs_ld:krampus_frost")), tag);
        }
        assertFalse(readJson("/data/loot_stage/tags/damage_type/unscaled.json").toString().contains("krampus_frost"));
        assertEquals(ResourceKey.create(Registries.DAMAGE_TYPE,
                        ResourceLocation.fromNamespaceAndPath("mobs_ld", "krampus_frost")),
                ModDamageTypes.KRAMPUS_FROST);
        assertFalse(BuiltInRegistries.MOB_EFFECT.containsKey(
                ResourceLocation.fromNamespaceAndPath("mobs_ld", "krampus_frostbite")),
                "krampus_frostbite debuff must be removed");
        assertNull(KrampusBossTest.class.getResourceAsStream(
                "/assets/mobs_ld/textures/mob_effect/krampus_frostbite.png"),
                "Removed krampus_frostbite HUD icon must not ship");
    }

    @Test
    void geckoLibModelsAnimationsTexturesAndHitTracksBakeCleanly() throws Exception {
        Model rawKrampus = KeyFramesAdapter.GEO_GSON.fromJson(
                readJson("/assets/mobs_ld/geo/entity/krampus.geo.json"), Model.class);
        BakedGeoModel bakedKrampus = BakedModelFactory.DEFAULT_FACTORY.constructGeoModel(GeometryTree.fromModel(rawKrampus));
        assertEquals(1, bakedKrampus.topLevelBones().size(), "Krampus must have a single root bone");

        Set<String> bones = collectBones(bakedKrampus);
        assertEquals(34, bones.size(), "34 Krampus bones (excluding hidden hitbox)");
        assertFalse(bones.contains("hitbox"), "Hidden hitbox bone must not be exported");
        Set<String> markers = Set.of("fx_feet", "fx_basket", "fx_eye_r", "fx_eye_l", "fx_mouth",
                "hit_horns", "hit_rod_tip", "hit_bells");
        assertTrue(bones.contains("root") && bones.contains("head") && bones.containsAll(markers));

        JsonObject animRoot = readJson("/assets/mobs_ld/animations/entity/krampus.animation.json").getAsJsonObject();
        BakedAnimations bakedAnims = KeyFramesAdapter.GEO_GSON.fromJson(
                animRoot.getAsJsonObject("animations"), BakedAnimations.class);
        assertEquals(19, bakedAnims.animations().size(), "All 19 upgraded Krampus clips must bake");

        for (Animation anim : bakedAnims.animations().values()) {
            for (ParticleKeyframeData pk : anim.keyFrames().particles()) {
                ParticleType<?> ptype = BuiltInRegistries.PARTICLE_TYPE.get(ResourceLocation.parse(pk.getEffect()));
                assertTrue(ptype instanceof SimpleParticleType, "Bad particle " + pk.getEffect() + " in " + anim.name());
                assertTrue(markers.contains(pk.getLocator()), "Bad locator " + pk.getLocator() + " in " + anim.name());
            }
            for (SoundKeyframeData sk : anim.keyFrames().sounds()) {
                assertTrue(BuiltInRegistries.SOUND_EVENT.containsKey(ResourceLocation.parse(sk.getSound())),
                        "Unknown sound keyframe " + sk.getSound());
            }
            for (CustomInstructionKeyframeData ik : anim.keyFrames().customInstructions()) {
                String text = ik.getInstructions().trim();
                assertTrue(text.startsWith("shake(") && text.endsWith(");"), "Expected shake(...); got " + text);
            }
        }

        for (String tex : List.of("krampus.png", "krampus_glowmask.png",
                "krampus_phase2.png", "krampus_phase2_glowmask.png")) {
            try (InputStream s = KrampusBossTest.class.getResourceAsStream("/assets/mobs_ld/textures/entity/" + tex)) {
                assertNotNull(s, "Missing texture: " + tex);
                BufferedImage img = ImageIO.read(s);
                assertEquals(256, img.getWidth(), tex);
                assertEquals(256, img.getHeight(), tex);
            }
        }

        JsonObject tracks = readJson("/data/mobs_ld/hit_tracks/krampus.json").getAsJsonObject();
        assertEquals(1, tracks.get("version").getAsInt());
        assertEquals(20, tracks.get("rate").getAsInt());
        assertEquals(19, tracks.getAsJsonObject("clips").size());

        for (String present : PRESENTS) {
            Model rawP = KeyFramesAdapter.GEO_GSON.fromJson(
                    readJson("/assets/mobs_ld/geo/entity/" + present + ".geo.json"), Model.class);
            BakedGeoModel bakedP = BakedModelFactory.DEFAULT_FACTORY.constructGeoModel(GeometryTree.fromModel(rawP));
            assertEquals(1, bakedP.topLevelBones().size(), present + " single root");
            Set<String> pbones = collectBones(bakedP);
            assertTrue(pbones.containsAll(Set.of("root", "box", "lid", "fx_core", "fx_top")), present + " core bones");

            JsonObject pAnimRoot = readJson("/assets/mobs_ld/animations/entity/" + present + ".animation.json").getAsJsonObject();
            BakedAnimations pAnims = KeyFramesAdapter.GEO_GSON.fromJson(
                    pAnimRoot.getAsJsonObject("animations"), BakedAnimations.class);
            assertEquals(7, pAnims.animations().size(), present + " 7 clips");
            for (Animation anim : pAnims.animations().values()) {
                for (ParticleKeyframeData pk : anim.keyFrames().particles()) {
                    ParticleType<?> ptype = BuiltInRegistries.PARTICLE_TYPE.get(ResourceLocation.parse(pk.getEffect()));
                    assertTrue(ptype instanceof SimpleParticleType, present + " particle " + pk.getEffect());
                    assertTrue(pbones.contains(pk.getLocator()), present + " locator " + pk.getLocator());
                }
            }
            for (String suffix : List.of(".png", "_glowmask.png")) {
                String path = "/assets/mobs_ld/textures/entity/" + present + suffix;
                try (InputStream s = KrampusBossTest.class.getResourceAsStream(path)) {
                    assertNotNull(s, "Missing " + path);
                    BufferedImage img = ImageIO.read(s);
                    assertEquals(128, img.getWidth(), path);
                    assertEquals(128, img.getHeight(), path);
                }
            }
        }
    }

    private static Set<String> collectBones(BakedGeoModel model) {
        Set<String> names = new HashSet<>();
        Deque<GeoBone> open = new ArrayDeque<>(model.topLevelBones());
        while (!open.isEmpty()) {
            GeoBone bone = open.removeFirst();
            names.add(bone.getName());
            open.addAll(bone.getChildBones());
        }
        return names;
    }
}
