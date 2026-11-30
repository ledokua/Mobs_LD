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

        assertEquals(Optional.of(13.5), krampus.declaredBase(ResourceLocation.withDefaultNamespace("generic.attack_damage")));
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

        int p1Count = verifyGiftTossWave(krampus, "gift_toss_p1", 6);
        int p2Count = verifyGiftTossWave(krampus, "gift_toss_p2", 8);
        int p3Count = verifyGiftTossWave(krampus, "gift_toss_p3", 10);
        assertTrue(p1Count == 6 && p2Count == 8 && p3Count == 10,
                "Gift waves must escalate 6 -> 8 -> 10 by phase");

        // Verify 1:1 hitbox/reach alignment on every attack.
        MobBehaviour.Ability whip = krampus.abilities().get("birch_whip");
        HitEvent whipHit = whip.events().stream().filter(HitEvent.class::isInstance).map(HitEvent.class::cast).findFirst().orElseThrow();
        assertTrue(whipHit.shape() instanceof Shape.Cone cone && cone.radius() >= whip.range().max(),
                "birch_whip cone must always reach targets in ability range");

        MobBehaviour.Ability slam = krampus.abilities().get("bell_slam");
        HitEvent slamHit = slam.events().stream().filter(HitEvent.class::isInstance).map(HitEvent.class::cast).findFirst().orElseThrow();
        assertTrue(slamHit.shape() instanceof Shape.Circle c && slamHit.offset() >= c.radius(),
                "bell_slam must sit purely in front of Krampus (zero hits behind his back)");

        MobBehaviour.Ability charge = krampus.abilities().get("horn_charge");
        DashEvent chargeDash = charge.events().stream().filter(DashEvent.class::isInstance).map(DashEvent.class::cast).findFirst().orElseThrow();
        assertEquals(Optional.of(2.0), chargeDash.width().blocks());
        assertTrue(charge.events().stream().anyMatch(e -> e instanceof VfxEvent v && v.kind() == SpellVfxKind.LANCE_LUNGE
                && v.origin() == VfxEvent.VfxOrigin.LOCKED && v.windup() >= 0.90),
                "horn_charge uses lance_lunge locked 1:1 rails matching dash width");

        MobBehaviour.Ability volley = krampus.abilities().get("frost_volley");
        assertEquals("frost_hurl", volley.clip());
        HitEvent volleyHit = volley.events().stream().filter(HitEvent.class::isInstance).map(HitEvent.class::cast).findFirst().orElseThrow();
        assertTrue(volleyHit.lead().isEmpty(), "frost_volley locks where players stand without sneaky lead");
        assertTrue(volleyHit.at() - volleyHit.begin() >= 1.0, "frost_volley gives >= 1.0 s dodge window");

        MobBehaviour.Ability wrath = krampus.abilities().get("krampus_wrath");
        HitEvent wrathRays = wrath.events().stream().filter(HitEvent.class::isInstance).map(HitEvent.class::cast).findFirst().orElseThrow();
        assertTrue(wrathRays.shape() instanceof Shape.Rays r && Math.abs(r.widen() - 0.12) < 1.0e-6,
                "krampus_wrath rays widen=0.12 matches MAGMA_FISSURES 1:1");

        MobBehaviour.Ability bells = krampus.abilities().get("bell_toll_aoe");
        List<HitEvent> bellRings = bells.events().stream().filter(HitEvent.class::isInstance).map(HitEvent.class::cast).toList();
        assertEquals(3, bellRings.size());
        for (int i = 0; i < bellRings.size(); i++) {
            assertTrue(bellRings.get(i).at() - bellRings.get(i).begin() >= 0.85, "Each bell ring needs >= 0.85 s windup");
            if (i > 0) {
                assertTrue(bellRings.get(i).at() - bellRings.get(i - 1).at() >= 0.75,
                        "Bell rings must give >= 0.75 s spacing to weave between bands");
                Shape.Ring prev = (Shape.Ring) bellRings.get(i - 1).shape();
                Shape.Ring cur = (Shape.Ring) bellRings.get(i).shape();
                assertTrue(cur.inner() > prev.outer(), "Consecutive bell rings must not overlap");
            }
        }

        // Verify all 7 new unique attacks & their 1:1 mechanics.
        MobBehaviour.Ability kick = krampus.abilities().get("hoof_kick");
        assertNotNull(kick);
        assertTrue(kick.behind().isPresent(), "hoof_kick triggers against players camping behind Krampus");
        HitEvent kickHit = kick.events().stream().filter(HitEvent.class::isInstance).map(HitEvent.class::cast).findFirst().orElseThrow();
        assertEquals(Optional.of(180.0), kickHit.rotate(), "hoof_kick strikes directly behind Krampus");
        assertTrue(kickHit.shape() instanceof Shape.Cone);

        MobBehaviour.Ability leap = krampus.abilities().get("goat_leap");
        assertNotNull(leap);
        LeapEvent leapEvent = leap.events().stream().filter(LeapEvent.class::isInstance).map(LeapEvent.class::cast).findFirst().orElseThrow();
        assertFalse(leapEvent.telegraph().show());
        assertEquals(3.4, leapEvent.radius(), 1.0e-6);
        assertTrue(leapEvent.end() - leapEvent.begin() >= 1.25, "goat_leap gives >= 1.25 s total dodge telegraph");
        assertTrue(leap.events().stream().anyMatch(e -> e instanceof VfxEvent v && v.kind() == SpellVfxKind.NOVA_DOME
                && v.origin() == VfxEvent.VfxOrigin.LOCKED
                && FxEvent.sameMoment(v.at() + v.windup(), leapEvent.end())),
                "goat_leap locks nova_dome 1:1 to leap landing");

        MobBehaviour.Ability gale = krampus.abilities().get("winter_gale");
        assertNotNull(gale);
        HitEvent galeHit = gale.events().stream().filter(HitEvent.class::isInstance).map(HitEvent.class::cast).findFirst().orElseThrow();
        assertTrue(galeHit.shape() instanceof Shape.Cone cone && cone.radius() >= 11.0);
        PullEvent galePush = gale.events().stream().filter(PullEvent.class::isInstance).map(PullEvent.class::cast).findFirst().orElseThrow();
        assertEquals(PullEvent.Mode.OUTWARD, galePush.mode());
        assertEquals(0.0, galePush.lift(), 1.0e-9, "winter_gale pushes horizontally without lifting players");
        assertTrue(gale.events().stream().anyMatch(e -> e instanceof VfxEvent v && v.kind() == SpellVfxKind.FLAME_WAVE
                && v.origin() == VfxEvent.VfxOrigin.LOCKED));

        MobBehaviour.Ability spikes = krampus.abilities().get("ice_spike_line");
        assertNotNull(spikes);
        List<HitEvent> spikeHits = spikes.events().stream().filter(HitEvent.class::isInstance).map(HitEvent.class::cast).toList();
        assertEquals(4, spikeHits.size(), "ice_spike_line erupts in 4 cascading glacier spires");
        assertEquals(List.of(3.0, 6.0, 9.0, 12.0), spikeHits.stream().map(HitEvent::offset).toList());
        for (HitEvent spire : spikeHits) {
            assertTrue(spire.once(), "Overlapping glacier spires only strike each player once");
            assertTrue(spire.at() - spire.begin() >= 0.88);
        }

        MobBehaviour.Ability snatch = krampus.abilities().get("basket_snatch");
        assertNotNull(snatch);
        GrabEvent grab = snatch.events().stream().filter(GrabEvent.class::isInstance).map(GrabEvent.class::cast).findFirst().orElseThrow();
        assertFalse(grab.telegraph().show());
        assertTrue(grab.at() - grab.begin() >= 0.90, "basket_snatch gives >= 0.90 s dodge windup");
        assertTrue(grab.rescueDamage().orElse(0.0) >= 20.0, "Allies can break Krampus's basket grab");
        assertTrue(grab.onCatchMessage().isPresent() && grab.onRescueMessage().isPresent());
        assertTrue(snatch.events().stream().anyMatch(e -> e instanceof VfxEvent v && v.kind() == SpellVfxKind.MADNESS_GRASP
                && v.origin() == VfxEvent.VfxOrigin.LOCKED
                && FxEvent.sameMoment(v.at() + v.windup(), grab.at())),
                "basket_snatch locks madness_grasp 1:1 to grab catch moment");

        MobBehaviour.Ability cyclone = krampus.abilities().get("chain_whirlwind");
        assertNotNull(cyclone);
        PullEvent orbit = cyclone.events().stream().filter(PullEvent.class::isInstance).map(PullEvent.class::cast).findFirst().orElseThrow();
        assertEquals(PullEvent.Mode.ORBIT, orbit.mode());
        assertEquals(0.0, orbit.lift(), 1.0e-9, "chain_whirlwind swirls horizontally with zero lift");
        assertEquals(2, cyclone.events().stream().filter(HitEvent.class::isInstance).count());
        assertEquals(2, cyclone.events().stream().filter(e -> e instanceof VfxEvent v && v.kind() == SpellVfxKind.VORTEX_SLASH).count());

        MobBehaviour.Ability midnight = krampus.abilities().get("midnight_bells");
        assertNotNull(midnight);
        assertTrue(krampus.phases().get(2).abilities().contains("midnight_bells"), "midnight_bells is Krampus's Phase 3 climax");
        List<HitEvent> stars = midnight.events().stream().filter(HitEvent.class::isInstance).map(HitEvent.class::cast).toList();
        assertEquals(2, stars.size());
        assertTrue(stars.get(0).shape() instanceof Shape.Rays r0 && r0.count() == 8 && Math.abs(r0.widen() - 0.12) < 1.0e-6);
        assertTrue(stars.get(1).shape() instanceof Shape.Rays r1 && r1.count() == 8 && Math.abs(r1.widen() - 0.12) < 1.0e-6);
        assertEquals(Optional.of(22.5), stars.get(1).rotate(), "Second 8-ray frost star rotates 22.5 degrees");

        // Check localization + fair combat invariants across all timelines.
        JsonObject enUs = readJson("/assets/mobs_ld/lang/en_us.json").getAsJsonObject();
        JsonObject ukUa = readJson("/assets/mobs_ld/lang/uk_ua.json").getAsJsonObject();
        assertFalse(enUs.has("effect.mobs_ld.krampus_frostbite"), "Removed krampus_frostbite key must not linger in en_us");
        assertFalse(ukUa.has("effect.mobs_ld.krampus_frostbite"), "Removed krampus_frostbite key must not linger in uk_ua");
        for (String key : List.of(
                "entity.mobs_ld.krampus", "item.mobs_ld.krampus_spawn_egg",
                "death.attack.mobs_ld.krampus_frost", "death.attack.mobs_ld.krampus_frost.player",
                "mobs_ld.stacks.naughty_list", "mobs_ld.cue.krampus.phase3",
                "mobs_ld.cue.krampus.hoof_kick", "mobs_ld.cue.krampus.goat_leap",
                "mobs_ld.cue.krampus.winter_gale", "mobs_ld.cue.krampus.ice_spike_line",
                "mobs_ld.cue.krampus.basket_snatch", "mobs_ld.cue.krampus.grab_caught",
                "mobs_ld.cue.krampus.grab_broken", "mobs_ld.cue.krampus.chain_whirlwind",
                "mobs_ld.cue.krampus.midnight_bells")) {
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
                    e instanceof HitEvent || e instanceof TraceEvent || e instanceof LeapEvent || e instanceof GrabEvent
                            || (e instanceof DashEvent d && d.hit().isPresent()));
            for (AbilityEvent event : ability.events()) {
                if (event instanceof FxEvent fx) {
                    fx.sound().ifPresent(s -> assertTrue(BuiltInRegistries.SOUND_EVENT.containsKey(s.id()),
                            "Unknown sound: " + s.id()));
                    fx.message().ifPresent(m -> {
                        assertTrue(enUs.has(m.key()), "en_us missing cue " + m.key());
                        assertTrue(ukUa.has(m.key()), "uk_ua missing cue " + m.key());
                    });
                } else if (event instanceof HitEvent hit) {
                    assertFalse(hit.telegraph().show(), "Krampus uses 3D VFX instead of flat ground boxes");
                    assertFalse(hit.telegraph().arrow(), "Krampus must not draw ground arrows");
                    assertTrue(hit.at() - hit.begin() >= 0.78 - 1.0e-6,
                            "Every hit in " + ability.clip() + " needs >= 0.78 s dodge window, got " + (hit.at() - hit.begin()));
                    // Every hit must have a matching early-locked VFX at the exact same impact moment!
                    boolean hasLockedVfx = ability.events().stream().anyMatch(other ->
                            other instanceof VfxEvent vfx && vfx.origin() == VfxEvent.VfxOrigin.LOCKED
                                    && FxEvent.sameMoment(vfx.at() + vfx.windup(), hit.at())
                                    && FxEvent.sameMoment(vfx.at(), hit.begin()));
                    assertTrue(hasLockedVfx, "Hit at " + hit.at() + " in " + ability.clip()
                            + " must be paired 1:1 with a locked VFX matching its exact windup and impact");
                    if (hit.hit().damageType().filter(id -> id.equals(ModDamageTypes.KRAMPUS_FROST.location())).isPresent()) {
                        frostHits++;
                    }
                    assertTrue(hit.hit().effects().isEmpty(),
                            "Krampus must not inflict status-effect debuffs on players (" + ability.clip() + ")");
                } else if (event instanceof DashEvent dash && dash.hit().isPresent()) {
                    assertFalse(dash.telegraph().show());
                    assertTrue(dash.at() - dash.begin() >= 0.90 - 1.0e-6, "Horn charge needs >= 0.90 s telegraph");
                    assertTrue(dash.hit().get().effects().isEmpty(), "Dash must not inflict status-effect debuffs");
                } else if (event instanceof LeapEvent lp) {
                    assertFalse(lp.telegraph().show());
                    assertTrue(lp.hit().effects().isEmpty(), "Leap must not inflict status-effect debuffs");
                } else if (event instanceof GrabEvent gr) {
                    assertFalse(gr.telegraph().show());
                    gr.onCatchMessage().ifPresent(k -> {
                        assertTrue(enUs.has(k), "en_us missing " + k);
                        assertTrue(ukUa.has(k), "uk_ua missing " + k);
                    });
                    gr.onRescueMessage().ifPresent(k -> {
                        assertTrue(enUs.has(k), "en_us missing " + k);
                        assertTrue(ukUa.has(k), "uk_ua missing " + k);
                    });
                    gr.catchHit().ifPresent(h -> assertTrue(h.effects().isEmpty(), "Grab catch must not apply debuffs"));
                    gr.tickHit().ifPresent(t -> assertTrue(t.hit().effects().isEmpty(), "Grab tick must not apply debuffs"));
                    gr.releaseHit().ifPresent(h -> assertTrue(h.effects().isEmpty(), "Grab release must not apply debuffs"));
                } else if (event instanceof PullEvent pull) {
                    assertEquals(0.0, pull.lift(), 1.0e-9, "Krampus pulls must stay horizontal (no air lift)");
                } else if (event instanceof VulnerableEvent) {
                    vulnerableCount++;
                } else if (event instanceof VfxEvent vfx) {
                    assertTrue(hasDamage, "No VFX on non-damaging ability " + ability.clip());
                    assertEquals(VfxEvent.VfxOrigin.LOCKED, vfx.origin(),
                            "All Krampus combat VFX must lock 1:1 to server hitboxes");
                }
            }
        }
        assertTrue(vulnerableCount >= 8, "Expected fair melee vulnerable windows across expanded kit, got " + vulnerableCount);
        assertTrue(frostHits >= 12, "Expected krampus_frost spell hits across expanded kit, got " + frostHits);
    }

    private static int verifyGiftTossWave(MobBehaviour krampus, String abilityName, int expectedSoloTotal) {
        MobBehaviour.Ability toss = krampus.abilities().get(abilityName);
        assertNotNull(toss, "Missing " + abilityName);
        assertTrue(toss.skipWhenFull(), abilityName + " should set skip_when_full");
        List<SummonEvent> summons = toss.events().stream()
                .filter(SummonEvent.class::isInstance).map(SummonEvent.class::cast).toList();
        assertEquals(3, summons.size(), abilityName + " throws presents in 3 staggered flying bursts");
        int totalSolo = 0;
        for (SummonEvent summon : summons) {
            assertTrue(summon.bound() && summon.perType() && !summon.loot() && !summon.xp(), abilityName);
            assertTrue(summon.minionLink().isPresent(), abilityName + " rewards breaking presents");
            assertTrue(summon.launch().isPresent(), abilityName + " must launch presents along a parabolic arc");
            assertEquals(0.85, summon.launch().get().duration(), 1.0e-6, "Matches 0.85s airborne spin in present spawn clip");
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
                case "krampus_present_blue" -> 1;
                case "krampus_present_green" -> 3;
                case "krampus_present_red", "krampus_present_cursed" -> 5;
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
        for (int expectedHits : List.of(1, 3, 5)) {
            for (float maxHp : new float[]{10.0F, 14.0F, 15.0F, 20.0F, 5400.0F}) {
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
