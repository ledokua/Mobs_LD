package net.ledok.mobs_ld.mob.behaviour;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import net.ledok.mobs_ld.mob.ColossusClimbableBody;
import net.ledok.mobs_ld.mob.ColossusSurfacePhysics;
import net.ledok.mobs_ld.mob.MobDeclaration;
import net.ledok.mobs_ld.mob.WorldBreakerEncounter;
import net.ledok.mobs_ld.mob.behaviour.event.AbilityEvent;
import net.ledok.mobs_ld.mob.behaviour.event.ChainEvent;
import net.ledok.mobs_ld.mob.behaviour.event.ClipEvent;
import net.ledok.mobs_ld.mob.behaviour.event.CloudEvent;
import net.ledok.mobs_ld.mob.behaviour.event.DashEvent;
import net.ledok.mobs_ld.mob.behaviour.event.FxEvent;
import net.ledok.mobs_ld.mob.behaviour.event.GrabEvent;
import net.ledok.mobs_ld.mob.behaviour.event.HitEvent;
import net.ledok.mobs_ld.mob.behaviour.event.HoverEvent;
import net.ledok.mobs_ld.mob.behaviour.event.LeapEvent;
import net.ledok.mobs_ld.mob.behaviour.event.Origin;
import net.ledok.mobs_ld.mob.behaviour.event.PullEvent;
import net.ledok.mobs_ld.mob.behaviour.event.SummonEvent;
import net.ledok.mobs_ld.mob.behaviour.event.VfxEvent;
import net.ledok.mobs_ld.mob.behaviour.event.VulnerableEvent;
import net.ledok.mobs_ld.network.SpellVfxKind;
import net.ledok.mobs_ld.registry.ModDamageTypes;
import net.minecraft.SharedConstants;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end verification for The Molten World-Breaker ({@code mobs_ld:molten_world_breaker}):
 * colossal raid dragon ({@code scale = 6.2}) with 16 articulated full-body multipart hitboxes, fixed Bedrock/GeckoLib 4
 * negative {@code up}/{@code down} per-face UVs, 5 escalating ground-to-air phases, 67 abilities across a strict
 * 4-tier damage hierarchy (Ultimates > Melee > Mid/Aerial > Light Ranged) with shared {@code sky_barrage} cooldown
 * pacing, 19 exclusive volcanic RPG-Series / 3D-block VFX kinds (including erupting dorsal spikes), 89 baked GeckoLib
 * clips across 68 bones, continuous 3D surface climbing with solid intact-plate collision, base + Phase 2 textures
 * and glowmasks, and full EN/UK localization.
 */
class MoltenWorldBreakerBossTest {
    private static final ResourceLocation DRAGON_ID =
            ResourceLocation.fromNamespaceAndPath("mobs_ld", "molten_world_breaker");

    private static final List<String> ULTIMATE_ABILITIES = List.of(
            "crimson_nova_collapse", "apocalypse_sun_burst", "world_breaker_judgment");
    private static final List<String> MELEE_ABILITIES = List.of(
            "molten_jaw_crunch", "claw_rend_combo", "wing_crush_clap", "elementium_tail_whip",
            "underbelly_meltdown", "volcanic_whirlwind_tail",
            "underbelly_head_torch", "ground_charge_lunge", "molten_fang_barrage",
            "claw_pincer_slam", "wing_shield_bash", "back_shake_inferno",
            "foreleg_crush_right", "foreleg_crush_left", "hind_crush_right", "hind_crush_left",
            "right_wing_sweep_breath", "left_wing_sweep_breath", "triple_tail_thrash",
            "frontal_claw_jaw_combo");
    private static final List<String> MID_AERIAL_ABILITIES = List.of(
            "low_flame_flyby", "placidusax_ruin_beams", "placidusax_lightning_spear",
            "sweeping_dragonfire", "wing_buffet_gale", "world_heart_cataclysm",
            "magma_ring_ripple", "inferno_cross_fissure",
            "deep_breath_cross_strafe", "deep_breath_return",
            "orbital_flame_circle", "orbital_flame_arc_2", "neck_whip_flamethrower",
            "wing_slam_shockline", "cinder_spiral_breath", "earthbreaker_stomp_wave",
            "chest_furnace_beam", "dual_wing_tornadoes", "sky_dive_cataclysm",
            "cataclysm_triple_beam", "apocalypse_underbelly_inferno", "final_orbit_apocalypse",
            "aerial_hover_barrage", "aerial_wing_shockwave", "aerial_lightning_rain",
            "aerial_tail_slam_dive", "aerial_ruin_laser_sweep", "aerial_caldera_bombing",
            "scorched_earth_drag", "twin_helix_beams", "aerial_spiral_dive", "aerial_crossfire_strafe",
            "skyward_back_meteor_breath");
    private static final List<String> RANGED_ABILITIES = List.of(
            "tectonic_plate_shatter", "underbelly_slag_drip", "volcanic_meteor_salvo",
            "archer_cinder_barrage", "sky_lightning_hunt", "obsidian_shard_fan",
            "basalt_boulder_toss", "storm_lance_crossfire", "obelisk_chain_lightning",
            "ember_comet_rain", "molten_tail_catapult");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static JsonElement readJson(String path) throws Exception {
        InputStream stream = MoltenWorldBreakerBossTest.class.getResourceAsStream(path);
        assertNotNull(stream, "Missing resource: " + path);
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader);
        }
    }

    @Test
    void dragonDeclarationHasColossalScaleAndFullBodyMultipartHitboxes() throws Exception {
        MobDeclaration dragon = MobDeclaration.codec(DRAGON_ID)
                .parse(JsonOps.INSTANCE, readJson("/mobs_ld/entities/molten_world_breaker.json"))
                .getOrThrow(msg -> new AssertionError("dragon declaration: " + msg));
        // Compact core anchor (<= 3.0) lets players walk freely underneath his 7.6-block-tall belly between all 4 legs!
        assertTrue(dragon.width() <= 3.0F && dragon.height() <= 3.0F,
                "Core anchor must stay compact so players can walk freely underneath the dragon's colossal belly");
        assertEquals(MobDeclaration.Body.GROUND, dragon.body());
        assertTrue(dragon.fireImmune(), "Molten raid dragon must be fire immune");
        assertFalse(dragon.pushable(), "Colossal raid boss must resist collision pushes");
        assertTrue(dragon.trackingRange() >= 128, "Colossal boss needs wide tracking range");
        assertEquals(200, dragon.deathTicks(), "10-second epic collapse + ash-disintegration death duration");
        assertTrue(dragon.render().deathDissolve(), "Dragon must crumble into wind-swept ash on death");
        assertTrue(dragon.render().deathwingEncounter(), "Dragon must enable multi-stage interactive Deathwing encounter");
        assertTrue(dragon.render().scale() >= 6.0F, "Dragon must render at monumental 6.2x world-event raid scale");
        assertTrue(dragon.attributes().get(ResourceLocation.withDefaultNamespace("generic.movement_speed")) <= 0.18,
                "Monumental boss must move with slow, weighty inertia");
        assertTrue(dragon.spawnEgg().isPresent());

        // Full-body articulated multipart hitboxes — ALL strictly <= 3.8 wide (vanilla EntitySectionStorage safe!)
        // and ALL damageMultiplier == 1.0F (weakpoints unlock where hits penetrate instead of artificial bonus multipliers!)
        List<MobDeclaration.HitboxPart> parts = dragon.parts();
        assertEquals(16, parts.size(), "Dragon must declare 16 full-body articulated multipart hitboxes (including chest_heart)");
        for (MobDeclaration.HitboxPart part : parts) {
            assertTrue(part.width() <= 3.85F, "Part " + part.name() + " width must stay <= 3.85 for EntitySectionStorage");
            assertEquals(1.0F, part.damageMultiplier(), 1.0e-5F,
                    "Part " + part.name() + " must use 1.0x pure weakpoint-only gating (no bonus multiplier)");
        }
        assertTrue(parts.stream().anyMatch(p -> p.name().equals("chest_heart")),
                "Dragon must declare dedicated chest_heart weakpoint hitbox for Phase 4 finale");
        assertTrue(parts.stream().anyMatch(p -> p.name().equals("dorsal_spine")),
                "Dragon must declare dorsal_spine weakpoint hitbox");
        double maxForward = parts.stream().mapToDouble(MobDeclaration.HitboxPart::forward).max().orElse(0.0);
        double minForward = parts.stream().mapToDouble(MobDeclaration.HitboxPart::forward).min().orElse(0.0);
        double maxRight = parts.stream().mapToDouble(MobDeclaration.HitboxPart::right).max().orElse(0.0);
        double minRight = parts.stream().mapToDouble(MobDeclaration.HitboxPart::right).min().orElse(0.0);
        assertTrue(maxForward >= 18.0, "Head/snout sub-hitbox must reach >= 18.0 blocks forward at 6.2x scale");
        assertTrue(minForward <= -34.0, "Tail spearhead sub-hitbox must reach <= -34.0 blocks backward at 6.2x scale");
        assertTrue(maxRight >= 12.5 && minRight <= -12.5, "Wing shoulder sub-hitboxes must span both flanks");
        assertTrue(parts.stream().anyMatch(p -> p.up() <= 0.05 && p.forward() > 2.5),
                "Front leg hitboxes must sit on the ground for melee players");
        assertTrue(parts.stream().anyMatch(p -> p.up() <= 0.05 && p.forward() < -2.5),
                "Hind leg hitboxes must sit on the ground for melee players");

        // Verify HitboxPart.worldPos yaw rotation math (yaw=0 faces +Z; yaw=90 faces -X)
        MobDeclaration.HitboxPart head = parts.stream().filter(p -> p.name().equals("head_jaw")).findFirst().orElseThrow();
        Vec3 atYaw0 = head.worldPos(new Vec3(10.0, 64.0, 20.0), 0.0F);
        assertEquals(10.0, atYaw0.x, 1.0e-5);
        assertEquals(64.0 + head.up(), atYaw0.y, 1.0e-5);
        assertEquals(20.0 + head.forward(), atYaw0.z, 1.0e-5);
        Vec3 atYaw90 = head.worldPos(new Vec3(10.0, 64.0, 20.0), 90.0F);
        assertEquals(10.0 - head.forward(), atYaw90.x, 1.0e-5);
        assertEquals(20.0, atYaw90.z, 1.0e-5);

        for (ResourceLocation attr : dragon.attributes().keySet()) {
            assertTrue(BuiltInRegistries.ATTRIBUTE.containsKey(attr), "Unknown attribute: " + attr);
        }
        assertNotNull(MoltenWorldBreakerBossTest.class.getResourceAsStream(
                "/assets/mobs_ld/models/item/molten_world_breaker_spawn_egg.json"));
    }

    @Test
    void dragonBehaviourHas19UniqueAbilitiesActiveFlyBysAndStrictMeleeGreaterThanRangedDamage() throws Exception {
        MobBehaviour dragon = MobBehaviour.CODEC.parse(JsonOps.INSTANCE,
                        readJson("/data/mobs_ld/mob_behaviour/molten_world_breaker.json"))
                .getOrThrow(msg -> new AssertionError("dragon behaviour: " + msg));

        assertEquals(Optional.of(22.0),
                dragon.declaredBase(ResourceLocation.withDefaultNamespace("generic.attack_damage")));
        assertEquals(5, dragon.phases().size());
        assertEquals(List.of(1.0, 0.78, 0.56, 0.36, 0.16),
                dragon.phases().stream().map(MobBehaviour.Phase::belowHealth).toList());
        assertEquals(Optional.empty(), dragon.phases().get(1).texture());
        assertEquals(Optional.of("phase2"), dragon.phases().get(2).texture());
        assertEquals(Optional.of("phase2"), dragon.phases().get(3).texture());
        assertEquals(Optional.of("phase2"), dragon.phases().get(4).texture());
        assertEquals("roar", dragon.phases().get(2).transition().orElseThrow().clip(),
                "Phase 3 transition must play roar");
        assertEquals("core_overload", dragon.phases().get(3).transition().orElseThrow().clip(),
                "Phase 4 transition must play core_overload");
        assertEquals("roar", dragon.phases().get(4).transition().orElseThrow().clip(),
                "Phase 5 finale transition must play roar");
        assertTrue(dragon.phases().get(0).attackSpeed() >= 0.90 && dragon.phases().get(0).attackSpeed() <= 1.0,
                "Phase 1 must be active while still feeling monumental");
        assertTrue(dragon.phases().get(4).attackSpeed() > dragon.phases().get(3).attackSpeed());
        assertTrue(dragon.phases().get(3).attackSpeed() > dragon.phases().get(2).attackSpeed());
        assertTrue(dragon.movement().distance() >= 30.0, "WoW raid boss should stay mostly planted in place");
        assertTrue(dragon.movement().reachHeight().orElse(16.0) <= 6.0,
                "Ground attack vertical reach must stay <= 6.0 so floor stomps never phantom-hit riders 14 blocks up on his standing back");
        assertTrue(dragon.boss().orElseThrow().recovery() <= 0.50);
        assertTrue(dragon.globalCooldown() >= 0.95 && dragon.globalCooldown() <= 1.35,
                "Global cooldown must stay brisk (0.95-1.35s) for relentless raid activity without overlapping telegraphs");
        assertTrue(dragon.targetSlots().containsKey("wing_prey"));
        assertTrue(dragon.targetSlots().containsKey("sky_prey"));

        assertEquals(67, dragon.abilities().size(),
                "Expected 67 iconic escalating raid dragon abilities across all 5 phases (for 1-hour raid pacing)");
        assertEquals(67, ULTIMATE_ABILITIES.size() + MELEE_ABILITIES.size() + MID_AERIAL_ABILITIES.size() + RANGED_ABILITIES.size(),
                "All 67 abilities must belong to an explicit 4-tier damage hierarchy");
        assertTrue(dragon.phases().get(0).abilities().size() >= 21,
                "Phase 1 must be richly populated (>= 21 abilities) so players cannot cruise through it");
        assertTrue(dragon.phases().get(4).abilities().size() >= 57,
                "Phase 5 finale must bring his full catastrophic arsenal (>= 57 abilities)");
        assertEquals(0, dragon.abilities().get("deep_breath_return").weight(),
                "deep_breath_return must only trigger via chain from deep_breath_cross_strafe");
        assertEquals(0, dragon.abilities().get("orbital_flame_arc_2").weight(),
                "orbital_flame_arc_2 must only trigger via chain from circling orbital flame passes");
        // All 4 single-leg stomps MUST have weight=0 so MobCombat NEVER stomps randomly — triggered ONLY by proximity!
        for (String stomp : List.of("foreleg_crush_right", "foreleg_crush_left", "hind_crush_right", "hind_crush_left")) {
            assertEquals(0, dragon.abilities().get(stomp).weight(),
                    stomp + " must have weight=0 so it only triggers when players are actually near that leg");
        }

        // Phase 1 stays super clean & rich: proximity single-leg stomps, belly meltdown, head-under torch, ground lunge,
        // boulder toss, archer barrage, jaw, breath & fly-by!
        assertTrue(dragon.phases().get(0).abilities().containsAll(
                        List.of("foreleg_crush_right", "foreleg_crush_left",
                                "hind_crush_right", "hind_crush_left", "molten_jaw_crunch",
                                "underbelly_meltdown", "underbelly_head_torch", "ground_charge_lunge",
                                "basalt_boulder_toss", "archer_cinder_barrage",
                                "underbelly_slag_drip", "sweeping_dragonfire", "low_flame_flyby")),
                "Phase 1 must include proximity single-leg stomps, head-under torch, ground lunge, boulder toss, belly meltdown, archer barrage & fly-by");
        assertEquals("stomp_front_r", dragon.abilities().get("foreleg_crush_right").clip());
        assertEquals("stomp_front_l", dragon.abilities().get("foreleg_crush_left").clip());
        assertEquals("stomp_hind_r", dragon.abilities().get("hind_crush_right").clip());
        assertEquals("stomp_hind_l", dragon.abilities().get("hind_crush_left").clip());
        assertEquals("belly_meltdown", dragon.abilities().get("underbelly_meltdown").clip());
        assertEquals("head_under_breath", dragon.abilities().get("underbelly_head_torch").clip());
        assertEquals("drake_lunge", dragon.abilities().get("ground_charge_lunge").clip());
        assertEquals("claw_hurl", dragon.abilities().get("basalt_boulder_toss").clip());
        assertEquals("cobra_torch", dragon.abilities().get("neck_whip_flamethrower").clip());
        assertEquals("wing_hammer", dragon.abilities().get("wing_slam_shockline").clip());
        assertEquals("spiral_breath", dragon.abilities().get("cinder_spiral_breath").clip());
        assertEquals("double_snap", dragon.abilities().get("molten_fang_barrage").clip());
        assertEquals("double_foreleg_slam", dragon.abilities().get("earthbreaker_stomp_wave").clip());
        assertEquals("sky_barrage", dragon.abilities().get("storm_lance_crossfire").clip());
        assertEquals("chest_cannon", dragon.abilities().get("chest_furnace_beam").clip());
        assertEquals("wing_vortex", dragon.abilities().get("dual_wing_tornadoes").clip());
        assertEquals("thunder_howl", dragon.abilities().get("obelisk_chain_lightning").clip());
        assertEquals("triple_ruin_beams", dragon.abilities().get("cataclysm_triple_beam").clip());
        assertEquals("belly_inferno", dragon.abilities().get("apocalypse_underbelly_inferno").clip());
        assertEquals("archer_volley", dragon.abilities().get("archer_cinder_barrage").clip());
        assertEquals("storm_call", dragon.abilities().get("sky_lightning_hunt").clip());
        assertEquals("heart_cataclysm", dragon.abilities().get("world_heart_cataclysm").clip());
        assertEquals("seismic_ripple", dragon.abilities().get("magma_ring_ripple").clip());
        assertEquals("cross_fissure", dragon.abilities().get("inferno_cross_fissure").clip());
        assertEquals("wing_scythe", dragon.abilities().get("obsidian_shard_fan").clip());
        assertEquals("tail_cyclone", dragon.abilities().get("volcanic_whirlwind_tail").clip());
        assertEquals("pincer_crush", dragon.abilities().get("claw_pincer_slam").clip());
        assertEquals("wing_wall_bash", dragon.abilities().get("wing_shield_bash").clip());
        assertEquals("back_tremor", dragon.abilities().get("back_shake_inferno").clip());
        assertEquals("nova_implode", dragon.abilities().get("crimson_nova_collapse").clip());
        assertEquals("solar_supernova", dragon.abilities().get("apocalypse_sun_burst").clip());
        assertEquals("judgment_slam", dragon.abilities().get("world_breaker_judgment").clip());
        assertEquals("jaw_plow", dragon.abilities().get("scorched_earth_drag").clip());
        assertEquals("helix_beams", dragon.abilities().get("twin_helix_beams").clip());
        assertEquals("sky_roar_rain", dragon.abilities().get("ember_comet_rain").clip());
        assertEquals("tail_whip", dragon.abilities().get("molten_tail_catapult").clip());
        assertEquals("wing_sweep_breath_r", dragon.abilities().get("right_wing_sweep_breath").clip());
        assertEquals("wing_sweep_breath_l", dragon.abilities().get("left_wing_sweep_breath").clip());
        assertEquals("tail_triple_lash", dragon.abilities().get("triple_tail_thrash").clip());
        assertEquals("frontal_assault_combo", dragon.abilities().get("frontal_claw_jaw_combo").clip());
        assertEquals("skyward_meteor_roar", dragon.abilities().get("skyward_back_meteor_breath").clip());
        // All 13 targeted each_fighter barrage abilities share the "sky_barrage" cooldown group with long cooldown & low weight!
        for (String skyAb : List.of("underbelly_slag_drip", "volcanic_meteor_salvo", "archer_cinder_barrage",
                "sky_lightning_hunt", "basalt_boulder_toss", "storm_lance_crossfire", "obelisk_chain_lightning",
                "ember_comet_rain", "molten_tail_catapult", "skyward_back_meteor_breath",
                "aerial_hover_barrage", "aerial_lightning_rain", "aerial_caldera_bombing")) {
            MobBehaviour.Ability ab = dragon.abilities().get(skyAb);
            assertEquals(Optional.of("sky_barrage"), ab.cooldownGroup(),
                    skyAb + " must belong to shared 'sky_barrage' cooldown group to prevent targeted player spam");
            assertTrue(ab.weight() <= 5, skyAb + " weight must stay low (<= 5) so animated area attacks dominate");
            assertTrue(ab.cooldown().min() >= 14.0, skyAb + " cooldown must be >= 14.0s to prevent player-targeted spam");
        }
        // Underbelly fire-breath must cover a wide area underneath his colossal belly!
        assertTrue(dragon.abilities().get("underbelly_head_torch").events().stream()
                .filter(HitEvent.class::isInstance).map(HitEvent.class::cast)
                .anyMatch(h -> h.shape() instanceof Shape.Cone c && c.radius() >= 19.0 && c.angle() >= 160.0),
                "underbelly_head_torch must cover wide underbelly flame arcs (radius >= 19, angle >= 160)");
        assertTrue(dragon.abilities().get("underbelly_meltdown").events().stream()
                .filter(HitEvent.class::isInstance).map(HitEvent.class::cast)
                .anyMatch(h -> h.shape() instanceof Shape.Circle c && c.radius() >= 14.5),
                "underbelly_meltdown must cover wide underbelly radius (>= 14.5)");

        // Distant fly-out -> smooth aerial bank -> classic fire-strafe fly-bys spaced cleanly (22-34s)!
        assertTrue(dragon.abilities().get("low_flame_flyby").cooldown().min() >= 20.0);
        assertTrue(dragon.abilities().get("low_flame_flyby").duration() >= 8.0);
        assertTrue(dragon.abilities().get("low_flame_flyby").events().stream()
                .anyMatch(e -> e instanceof HoverEvent h && h.retreatTo().orElse(0.0) >= 40.0),
                "low_flame_flyby must fly far out (>= 40 blocks) before banking back into its fire strafe");
        assertTrue(dragon.abilities().get("deep_breath_cross_strafe").events().stream()
                .anyMatch(e -> e instanceof HoverEvent h && h.retreatTo().orElse(0.0) >= 44.0),
                "deep_breath_cross_strafe must fly far out (>= 44 blocks) before banking back");

        // Placidusax Ruin Beams (2 clean beams) & impactful Lightning Spear (>= 20s) unlocked in Phases 2-4,
        // and ALL mouth attacks anchored at real 6.2x snout (>= 16 blocks)!
        assertTrue(dragon.phases().get(1).abilities().containsAll(
                        List.of("placidusax_ruin_beams", "placidusax_lightning_spear", "low_flame_flyby")),
                "Phase 2 must unlock Placidusax Ruin Beams, rare Lightning Spear & Distant Fly-By");
        assertEquals(2, dragon.abilities().get("placidusax_ruin_beams").events().stream()
                .filter(HitEvent.class::isInstance).count(),
                "Placidusax Ruin Beams must fire 2 clear, well-separated jaw lasers (no crisscrossing clutter)");
        assertTrue(dragon.abilities().get("placidusax_lightning_spear").cooldown().min() >= 20.0,
                "Lightning Spear cooldown must stay >= 20s so lightning stays special and impactful");
        assertTrue(dragon.phases().get(2).abilities().containsAll(
                        List.of("placidusax_ruin_beams", "placidusax_lightning_spear", "deep_breath_cross_strafe")),
                "Phase 3 must include Placidusax spells & cross-strafe");
        assertTrue(dragon.phases().get(3).abilities().containsAll(
                        List.of("deep_breath_cross_strafe", "volcanic_meteor_salvo", "placidusax_ruin_beams",
                                "underbelly_meltdown", "archer_cinder_barrage", "sky_lightning_hunt")),
                "Phase 4 must include cross-strafe, meteors, beams, belly meltdown, archer barrage & storm hunt");
        assertTrue(dragon.phases().get(4).abilities().containsAll(
                        List.of("world_heart_cataclysm", "underbelly_meltdown", "sky_lightning_hunt",
                                "archer_cinder_barrage", "placidusax_ruin_beams", "deep_breath_cross_strafe")),
                "Phase 5 finale must include world_heart_cataclysm and full active combat suite");
        for (String mouthAb : List.of("molten_jaw_crunch", "sweeping_dragonfire", "placidusax_ruin_beams")) {
            assertTrue(dragon.abilities().get(mouthAb).events().stream()
                    .filter(HitEvent.class::isInstance).map(HitEvent.class::cast)
                    .allMatch(h -> h.offset() >= 16.0),
                    mouthAb + " hits must originate at his 6.2x snout (offset >= 16.0), never his torso");
        }

        // Strict 4-tier dramatic damage hierarchy: ULTIMATE (49-64) > MELEE (32-43) > MID/AERIAL (21-30) > LIGHT RANGED (12.5-19)!
        double minUltimate = minHitAmount(dragon, ULTIMATE_ABILITIES);
        double maxUltimate = maxHitAmount(dragon, ULTIMATE_ABILITIES);
        double maxMelee = maxHitAmount(dragon, MELEE_ABILITIES);
        double minMelee = minHitAmount(dragon, MELEE_ABILITIES);
        double maxMid = maxHitAmount(dragon, MID_AERIAL_ABILITIES);
        double minMid = minHitAmount(dragon, MID_AERIAL_ABILITIES);
        double maxRanged = maxHitAmount(dragon, RANGED_ABILITIES);
        double minRanged = minHitAmount(dragon, RANGED_ABILITIES);
        assertTrue(minUltimate > maxMelee,
                "Every ultimate attack (min " + minUltimate + ") must hit harder than melee attacks (max " + maxMelee + ")");
        assertTrue(minMelee > maxMid,
                "Every melee attack (min " + minMelee + ") must hit harder than mid/fly-by attacks (max " + maxMid + ")");
        assertTrue(minMid > maxRanged,
                "Every mid/fly-by attack (min " + minMid + ") must hit harder than light ranged attacks (max " + maxRanged + ")");
        assertTrue(maxUltimate >= 60.0 && minRanged <= 13.0,
                "Expected dramatic power contrast between light chip (" + minRanged + ") and Ultimates (" + maxUltimate + ")");

        // Verify signature unique raid mechanics
        MobBehaviour.Ability tail = dragon.abilities().get("elementium_tail_whip");
        assertTrue(tail.behind().isPresent(), "Tail whip must punish camping on flanks or behind the dragon");
        assertTrue(tail.behind().orElseThrow().angle() >= 220.0,
                "Tail whip must cover both flanks and rear (>= 220 deg)");
        assertEquals("belly_drip", dragon.abilities().get("underbelly_slag_drip").clip(),
                "Underbelly slag drip must use bespoke belly_drip animation");

        MobBehaviour.Ability breath = dragon.abilities().get("sweeping_dragonfire");
        assertEquals(3, breath.events().stream().filter(HitEvent.class::isInstance).count(),
                "Sweeping dragonfire must sweep across 3 clean, well-spaced cone slices");

        MobBehaviour.Ability buffet = dragon.abilities().get("wing_buffet_gale");
        assertTrue(buffet.events().stream().anyMatch(e -> e instanceof PullEvent p && p.mode() == PullEvent.Mode.OUTWARD),
                "Wing buffet must push players outward cleanly");

        // Verify true aerial flame fly-bys & circling flame orbits (takeoff -> fly_breath/fly_orbit_burn/fly_wing_strafe + dash + DRAGON_SKY_NAPALM + rolling fire hits)
        for (String flyby : List.of("low_flame_flyby", "deep_breath_cross_strafe", "deep_breath_return",
                "orbital_flame_circle", "orbital_flame_arc_2", "final_orbit_apocalypse", "aerial_crossfire_strafe")) {
            MobBehaviour.Ability ab = dragon.abilities().get(flyby);
            assertNotNull(ab, "Missing fly-by ability " + flyby);
            assertTrue(ab.events().stream().anyMatch(HoverEvent.class::isInstance), flyby + " must control altitude with hover");
            assertTrue(ab.events().stream().anyMatch(DashEvent.class::isInstance), flyby + " must soar across arena with aerial dash");
            assertTrue(ab.clip().equals("fly_breath") || ab.clip().equals("fly_orbit_burn") || ab.clip().equals("fly_wing_strafe")
                    || ab.events().stream().anyMatch(e -> e instanceof ClipEvent c
                            && (c.clip().equals("fly_breath") || c.clip().equals("fly_orbit_burn") || c.clip().equals("fly_wing_strafe"))),
                    flyby + " must play fly_breath, fly_orbit_burn, or fly_wing_strafe open-jaw strafing animation");
            assertTrue(ab.events().stream().anyMatch(e -> e instanceof VfxEvent v
                    && v.kind() == SpellVfxKind.DRAGON_SKY_NAPALM),
                    flyby + " must use live DRAGON_SKY_NAPALM aerial fire carpet");
            assertTrue(ab.events().stream().filter(HitEvent.class::isInstance).count() >= 10,
                    flyby + " must lay >= 10 rolling ground dragonfire hits across the long flight path");
        }
        assertTrue(dragon.abilities().get("deep_breath_cross_strafe").events().stream()
                .anyMatch(e -> e instanceof ChainEvent c && c.to().equals("deep_breath_return")),
                "Phase 3 double strafe must chain into return pass");
        assertTrue(dragon.abilities().get("orbital_flame_circle").events().stream()
                .anyMatch(e -> e instanceof ChainEvent c && c.to().equals("orbital_flame_arc_2")),
                "Circling orbital flame pass must chain into orbital_flame_arc_2");
        assertTrue(dragon.abilities().get("final_orbit_apocalypse").events().stream()
                .anyMatch(e -> e instanceof ChainEvent c && c.to().equals("orbital_flame_arc_2")),
                "Phase 5 final_orbit_apocalypse must chain into orbital_flame_arc_2");

        JsonObject enUs = readJson("/assets/mobs_ld/lang/en_us.json").getAsJsonObject();
        JsonObject ukUa = readJson("/assets/mobs_ld/lang/uk_ua.json").getAsJsonObject();
        for (String key : List.of(
                "entity.mobs_ld.molten_world_breaker",
                "entity.mobs_ld.dragon_armor_node",
                "entity.mobs_ld.world_breaker_shrine",
                "entity.mobs_ld.cinder_bat",
                "entity.mobs_ld.ember_pyromancer",
                "item.mobs_ld.molten_world_breaker_spawn_egg",
                "death.attack.mobs_ld.cataclysm_magma",
                "death.attack.mobs_ld.cataclysm_magma.player",
                "mobs_ld.stacks.sundered_armor",
                "mobs_ld.cue.molten_world_breaker.armor_shackles",
                "mobs_ld.cue.molten_world_breaker.armor_spine",
                "mobs_ld.cue.molten_world_breaker.armor_core",
                "mobs_ld.cue.molten_world_breaker.ruin_beams",
                "mobs_ld.cue.molten_world_breaker.lightning_spear",
                "mobs_ld.cue.molten_world_breaker.storm_pillars",
                "mobs_ld.cue.molten_world_breaker.spine_timer_warn",
                "mobs_ld.cue.molten_world_breaker.spine_timeout",
                "mobs_ld.cue.molten_world_breaker.wound_broken",
                "mobs_ld.cue.molten_world_breaker.all_wounds_broken",
                "mobs_ld.cue.molten_world_breaker.armor_wounds",
                "mobs_ld.cue.molten_world_breaker.shrine_stagger_down",
                "mobs_ld.cue.molten_world_breaker.shrine_stagger_rise",
                "mobs_ld.cue.molten_world_breaker.stomp_right",
                "mobs_ld.cue.molten_world_breaker.stomp_left",
                "mobs_ld.cue.molten_world_breaker.stomp_hind_right",
                "mobs_ld.cue.molten_world_breaker.stomp_hind_left",
                "mobs_ld.cue.molten_world_breaker.phase1_shrines",
                "mobs_ld.cue.molten_world_breaker.phase4_obelisk",
                "mobs_ld.cue.molten_world_breaker.shrines_spawned",
                "mobs_ld.cue.molten_world_breaker.shrines_shield",
                "mobs_ld.cue.molten_world_breaker.shrine_broken",
                "mobs_ld.cue.molten_world_breaker.all_shrines_broken",
                "mobs_ld.cue.molten_world_breaker.clamp_broken",
                "mobs_ld.cue.molten_world_breaker.all_clamps_broken",
                "mobs_ld.cue.molten_world_breaker.plate_broken",
                "mobs_ld.cue.molten_world_breaker.all_plates_broken",
                "mobs_ld.cue.molten_world_breaker.core_broken",
                "mobs_ld.cue.molten_world_breaker.all_cores_broken",
                "mobs_ld.cue.molten_world_breaker.event_leg_soak",
                "mobs_ld.cue.molten_world_breaker.event_soak_win",
                "mobs_ld.cue.molten_world_breaker.event_leg_rift",
                "mobs_ld.cue.molten_world_breaker.event_leg_ring",
                "mobs_ld.cue.molten_world_breaker.event_leg_chaser",
                "mobs_ld.cue.molten_world_breaker.event_spine_rear_wave",
                "mobs_ld.cue.molten_world_breaker.event_spine_mid_vent",
                "mobs_ld.cue.molten_world_breaker.event_vent_win",
                "mobs_ld.cue.molten_world_breaker.event_spine_front_drops",
                "mobs_ld.cue.molten_world_breaker.event_coop_soak",
                "mobs_ld.cue.molten_world_breaker.event_coop_soak_win",
                "mobs_ld.cue.molten_world_breaker.event_coop_tether",
                "mobs_ld.cue.molten_world_breaker.event_tether_snap",
                "mobs_ld.cue.molten_world_breaker.event_cooling_valve",
                "mobs_ld.cue.molten_world_breaker.event_valve_win",
                "mobs_ld.cue.molten_world_breaker.phase3_regen_shrines",
                "mobs_ld.cue.molten_world_breaker.boss_regen_active",
                "mobs_ld.cue.molten_world_breaker.sky_ride_start",
                "mobs_ld.cue.molten_world_breaker.wing_pin_broken",
                "mobs_ld.cue.molten_world_breaker.sky_ride_win",
                "mobs_ld.cue.molten_world_breaker.sky_ride_fail",
                "mobs_ld.cue.molten_world_breaker.armor_wing_pins",
                "mobs_ld.cue.molten_world_breaker.armor_exposed_weakpoints",
                "mobs_ld.cue.molten_world_breaker.armor_stagger_spine",
                "mobs_ld.cue.molten_world_breaker.armor_heart_only",
                "mobs_ld.cue.molten_world_breaker.belly_meltdown",
                "mobs_ld.cue.molten_world_breaker.archer_barrage",
                "mobs_ld.cue.molten_world_breaker.storm_hunt",
                "mobs_ld.cue.molten_world_breaker.heart_cataclysm",
                "mobs_ld.cue.molten_world_breaker.phase5_finale",
                "mobs_ld.cue.molten_world_breaker.seismic_ripple",
                "mobs_ld.cue.molten_world_breaker.cross_fissure",
                "mobs_ld.cue.molten_world_breaker.obsidian_fan",
                "mobs_ld.cue.molten_world_breaker.tail_cyclone",
                "mobs_ld.cue.molten_world_breaker.molten_hide_burn",
                "mobs_ld.cue.molten_world_breaker.underbelly_torch",
                "mobs_ld.cue.molten_world_breaker.charge_lunge",
                "mobs_ld.cue.molten_world_breaker.boulder_toss",
                "mobs_ld.cue.molten_world_breaker.orbital_circle",
                "mobs_ld.cue.molten_world_breaker.orbital_return",
                "mobs_ld.cue.molten_world_breaker.cobra_torch",
                "mobs_ld.cue.molten_world_breaker.wing_hammer",
                "mobs_ld.cue.molten_world_breaker.spiral_breath",
                "mobs_ld.cue.molten_world_breaker.fang_barrage",
                "mobs_ld.cue.molten_world_breaker.earthbreaker_slam",
                "mobs_ld.cue.molten_world_breaker.storm_crossfire",
                "mobs_ld.cue.molten_world_breaker.chest_cannon",
                "mobs_ld.cue.molten_world_breaker.wing_vortex",
                "mobs_ld.cue.molten_world_breaker.sky_dive",
                "mobs_ld.cue.molten_world_breaker.chain_lightning",
                "mobs_ld.cue.molten_world_breaker.triple_beams",
                "mobs_ld.cue.molten_world_breaker.belly_inferno",
                "mobs_ld.cue.molten_world_breaker.final_orbit",
                "mobs_ld.cue.molten_world_breaker.spine_split_left",
                "mobs_ld.cue.molten_world_breaker.spine_split_right",
                "mobs_ld.cue.molten_world_breaker.spine_roll_warn",
                "mobs_ld.cue.molten_world_breaker.spine_roll_saved",
                "mobs_ld.cue.molten_world_breaker.spine_center_fissure",
                "mobs_ld.cue.molten_world_breaker.sky_crosswind_warn",
                "mobs_ld.cue.molten_world_breaker.sky_crosswind_saved",
                "mobs_ld.cue.molten_world_breaker.spawn_fog",
                "mobs_ld.cue.molten_world_breaker.flee_smite",
                "mobs_ld.cue.molten_world_breaker.event_storm_eye",
                "mobs_ld.cue.molten_world_breaker.event_storm_eye_win",
                "mobs_ld.cue.molten_world_breaker.aerial_barrage",
                "mobs_ld.cue.molten_world_breaker.aerial_wing_clap",
                "mobs_ld.cue.molten_world_breaker.aerial_lightning",
                "mobs_ld.cue.molten_world_breaker.aerial_tail_drop",
                "mobs_ld.cue.molten_world_breaker.aerial_ruin_sweep",
                "mobs_ld.cue.molten_world_breaker.aerial_bomb_run",
                "mobs_ld.cue.molten_world_breaker.armor_phase_condition",
                "mobs_ld.cue.molten_world_breaker.armor_phase5_seals",
                "mobs_ld.cue.molten_world_breaker.phase2_condition_start",
                "mobs_ld.cue.molten_world_breaker.phase5_seals_spawn",
                "mobs_ld.cue.molten_world_breaker.phase5_heart_open",
                "mobs_ld.cue.molten_world_breaker.upright_vents_open",
                "mobs_ld.cue.molten_world_breaker.dorsal_vent_broken",
                "mobs_ld.cue.molten_world_breaker.dorsal_valve_win",
                "mobs_ld.cue.molten_world_breaker.upright_tremor_warn",
                "mobs_ld.cue.molten_world_breaker.dorsal_vents_cleared_descend",
                "mobs_ld.cue.molten_world_breaker.dorsal_vents_closed_descend",
                "mobs_ld.cue.molten_world_breaker.tail_descent_end",
                "mobs_ld.cue.molten_world_breaker.pincer_crush",
                "mobs_ld.cue.molten_world_breaker.wing_wall_bash",
                "mobs_ld.cue.molten_world_breaker.back_tremor",
                "mobs_ld.cue.molten_world_breaker.nova_implode",
                "mobs_ld.cue.molten_world_breaker.solar_supernova",
                "mobs_ld.cue.molten_world_breaker.judgment_slam",
                "mobs_ld.cue.molten_world_breaker.jaw_plow",
                "mobs_ld.cue.molten_world_breaker.helix_beams",
                "mobs_ld.cue.molten_world_breaker.aerial_spiral_dive",
                "mobs_ld.cue.molten_world_breaker.aerial_wing_strafe",
                "mobs_ld.cue.molten_world_breaker.ember_comet_rain",
                "mobs_ld.cue.molten_world_breaker.tail_catapult",
                "mobs_ld.node.molten_world_breaker.wing_pin",
                "mobs_ld.node.molten_world_breaker.dorsal_vent")) {
            assertTrue(enUs.has(key), "en_us missing " + key);
            assertTrue(ukUa.has(key), "uk_ua missing " + key);
        }

        // Intro & death stay clean lifecycle timelines (zero text popups for large multiplayer raids!)
        for (Optional<MobBehaviour.Ability> lifecycle : List.of(dragon.intro(), dragon.onDeath())) {
            for (AbilityEvent event : lifecycle.orElseThrow().events()) {
                assertFalse(event instanceof VfxEvent);
                assertFalse(event instanceof HitEvent);
                assertFalse(event instanceof CloudEvent);
                if (event instanceof FxEvent fx) {
                    assertTrue(fx.message().isEmpty(), "World-Breaker raid boss must emit zero text popups");
                }
            }
        }

        List<MobBehaviour.Ability> combatTimelines = new ArrayList<>(dragon.abilities().values());
        dragon.phases().forEach(p -> p.transition().ifPresent(combatTimelines::add));
        int magmaHits = 0;
        int vulnerableCount = 0;
        Set<SpellVfxKind> usedKinds = new HashSet<>();
        for (MobBehaviour.Ability ability : combatTimelines) {
            boolean isFlyby = ability.events().stream().anyMatch(e -> e instanceof VfxEvent v
                    && v.kind() == SpellVfxKind.DRAGON_SKY_NAPALM);
            for (AbilityEvent event : ability.events()) {
                assertFalse(event instanceof GrabEvent, "Dragon must not duplicate Midra's grab");
                assertFalse(event instanceof LeapEvent, "Dragon uses true flight, not leaps");
                assertFalse(event instanceof SummonEvent, "Pure raid dragon uses zero add spam");
                if (event instanceof FxEvent fx) {
                    fx.sound().ifPresent(s -> assertTrue(BuiltInRegistries.SOUND_EVENT.containsKey(s.id()),
                            "Unknown sound: " + s.id()));
                    assertTrue(fx.message().isEmpty(),
                            "World-Breaker ability '" + ability.clip() + "' must emit zero text popups");
                } else if (event instanceof HitEvent hit) {
                    assertFalse(hit.telegraph().show(), "Dragon uses 100% bespoke Minecraft-block VFX, no generic telegraphs");
                    if (!isFlyby || !(hit.shape() instanceof Shape.Rectangle)) {
                        assertTrue(hit.at() - hit.begin() >= 0.78 - 1.0e-6,
                                "Non-flyby hit in " + ability.clip() + " needs >= 0.78s dodge window");
                        boolean hasLockedVfx = ability.events().stream().anyMatch(other ->
                                other instanceof VfxEvent vfx && vfx.origin() == VfxEvent.VfxOrigin.LOCKED
                                        && FxEvent.sameMoment(vfx.at() + vfx.windup(), hit.at())
                                        && FxEvent.sameMoment(vfx.at(), hit.begin()));
                        assertTrue(hasLockedVfx, "Hit at " + hit.at() + " in " + ability.clip()
                                + " must pair 1:1 with locked dragon VFX");
                    }
                    if (hit.hit().damageType().filter(id -> id.equals(ModDamageTypes.CATACLYSM_MAGMA.location())).isPresent()) {
                        magmaHits++;
                    }
                    assertTrue(hit.hit().effects().isEmpty(), "Dragon relies on pure skill dodging, no status debuffs");
                } else if (event instanceof VfxEvent vfx) {
                    assertEquals(VfxEvent.VfxOrigin.LOCKED, vfx.origin());
                    assertTrue(vfx.kind().isDragonBlocky(), "Dragon uses exclusively dragon volcanic block VFX");
                    usedKinds.add(vfx.kind());
                } else if (event instanceof VulnerableEvent) {
                    vulnerableCount++;
                }
            }
        }
        assertEquals(19, usedKinds.size(), "All 19 distinct bespoke RPG dragon VFX kinds must be used");
        assertTrue(magmaHits >= 35, "Expected rich cataclysm_magma hit variety, got " + magmaHits);
        assertTrue(vulnerableCount >= 6, "Expected fair raid burn windows, got " + vulnerableCount);

        // Exhaustive pre-release reachability, phase integrity, event-timing & clip-existence audit across all 62 abilities!
        JsonObject animRoot = readJson("/assets/mobs_ld/animations/entity/molten_world_breaker.animation.json").getAsJsonObject();
        JsonObject animMap = animRoot.getAsJsonObject("animations");
        String animPrefix = "animation.mobs_ld.molten_world_breaker.";
        Set<String> reachable = new HashSet<>();
        for (int i = 0; i < dragon.phases().size(); i++) {
            MobBehaviour.Phase phase = dragon.phases().get(i);
            Set<String> phaseSet = new HashSet<>(phase.abilities());
            assertEquals(phase.abilities().size(), phaseSet.size(), "Phase " + (i + 1) + " must have no duplicate abilities");
            for (String abName : phaseSet) {
                assertTrue(dragon.abilities().containsKey(abName), "Phase " + (i + 1) + " references unknown ability " + abName);
                reachable.add(abName);
            }
            for (String readyKey : phase.readyIn().keySet()) {
                assertTrue(phaseSet.contains(readyKey), "Phase " + (i + 1) + " ready_in '" + readyKey + "' must be in phase abilities");
            }
            phase.transition().ifPresent(tr -> assertTrue(animMap.has(animPrefix + tr.clip()),
                    "Phase transition missing baked clip: " + tr.clip()));
        }
        for (var entry : dragon.abilities().entrySet()) {
            String abName = entry.getKey();
            MobBehaviour.Ability ab = entry.getValue();
            assertTrue(animMap.has(animPrefix + ab.clip()), "Ability " + abName + " missing baked clip: " + ab.clip());
            for (AbilityEvent ev : ab.events()) {
                assertTrue(ev.begin() <= ab.duration() + 1.0e-5,
                        "Ability " + abName + " has event beginning at " + ev.begin() + " > duration " + ab.duration());
                if (!(ev instanceof VfxEvent)) {
                    assertTrue(ev.end() <= ab.duration() + 1.0e-5,
                            "Ability " + abName + " has event ending at " + ev.end() + " > duration " + ab.duration());
                }
                if (ev instanceof ClipEvent ce) {
                    assertTrue(animMap.has(animPrefix + ce.clip()),
                            "Ability " + abName + " references missing event clip: " + ce.clip());
                } else if (ev instanceof ChainEvent ch) {
                    assertTrue(dragon.abilities().containsKey(ch.to()),
                            "Ability " + abName + " chains to unknown ability: " + ch.to());
                    reachable.add(ch.to());
                }
            }
        }
        assertEquals(dragon.abilities().keySet(), reachable,
                "Every one of the 62 abilities must be reachable from Phases 1-5 or a chain event");
    }

    @Test
    void cataclysmMagmaDamageTypeAndTagsShipCleanly() throws Exception {
        JsonObject type = readJson("/data/mobs_ld/damage_type/cataclysm_magma.json").getAsJsonObject();
        assertEquals("mobs_ld.cataclysm_magma", type.get("message_id").getAsString());
        assertEquals("when_caused_by_living_non_player", type.get("scaling").getAsString());
        assertEquals("burning", type.get("effects").getAsString());

        for (String tag : List.of("/data/minecraft/tags/damage_type/bypasses_shield.json",
                "/data/spell_engine/tags/damage_type/evadable.json")) {
            JsonObject file = readJson(tag).getAsJsonObject();
            assertFalse(file.get("replace").getAsBoolean(), tag);
            assertTrue(file.getAsJsonArray("values").contains(new JsonPrimitive("mobs_ld:cataclysm_magma")), tag);
        }
        assertEquals(ResourceKey.create(Registries.DAMAGE_TYPE,
                        ResourceLocation.fromNamespaceAndPath("mobs_ld", "cataclysm_magma")),
                ModDamageTypes.CATACLYSM_MAGMA);
    }

    @Test
    void geckoLibDragonModelWingUvsAnimationsAndTexturesBakeCleanly() throws Exception {
        JsonObject geoJson = readJson("/assets/mobs_ld/geo/entity/molten_world_breaker.geo.json").getAsJsonObject();

        // Regression guard: EVERY per-face up/down UV in Bedrock/GeckoLib 4 MUST have negative uv_size
        // so flat wing membranes (wing_web_inner, wing_web_arm, wing_web1..4) and tail spearhead NEVER flip 180 deg!
        int checkedUpDownFaces = 0;
        int checkedWingMembranes = 0;
        JsonArray geoBones = geoJson.getAsJsonArray("minecraft:geometry")
                .get(0).getAsJsonObject().getAsJsonArray("bones");
        for (JsonElement boneEl : geoBones) {
            JsonObject boneObj = boneEl.getAsJsonObject();
            String bname = boneObj.get("name").getAsString();
            if (!boneObj.has("cubes")) {
                continue;
            }
            for (JsonElement cubeEl : boneObj.getAsJsonArray("cubes")) {
                JsonObject cube = cubeEl.getAsJsonObject();
                JsonObject uv = cube.getAsJsonObject("uv");
                for (String face : List.of("up", "down")) {
                    if (uv.has(face)) {
                        JsonArray sz = uv.getAsJsonObject(face).getAsJsonArray("uv_size");
                        assertTrue(sz.get(0).getAsDouble() < 0.0 && sz.get(1).getAsDouble() < 0.0,
                                "Bone " + bname + " face '" + face + "' must have negative Bedrock uv_size, got " + sz);
                        checkedUpDownFaces++;
                    }
                }
                if (bname.startsWith("wing_") && cube.getAsJsonArray("size").get(1).getAsDouble() < 0.2) {
                    assertTrue(uv.has("up") && uv.has("down"), "Wing membrane in " + bname + " must map both up & down");
                    checkedWingMembranes++;
                }
            }
        }
        assertTrue(checkedUpDownFaces >= 400, "Expected >= 400 checked up/down faces, got " + checkedUpDownFaces);
        assertEquals(12, checkedWingMembranes, "Expected all 12 wing membrane planes (6 per wing) with valid Bedrock UVs");

        Model raw = KeyFramesAdapter.GEO_GSON.fromJson(geoJson, Model.class);
        BakedGeoModel baked = BakedModelFactory.DEFAULT_FACTORY.constructGeoModel(GeometryTree.fromModel(raw));
        assertEquals(1, baked.topLevelBones().size(), "Dragon must have a single root bone");

        Set<String> bones = collectBones(baked);
        assertEquals(68, bones.size(), "Expected 68 dragon bones (47 base + 14 breakable armor/heart/wing-pins/dorsal-vents + 7 bleeding wounds)");
        assertTrue(bones.containsAll(Set.of(
                "root", "body_master", "torso", "chest", "head", "jaw", "tongue",
                "fx_mouth", "fx_core", "fx_feet", "fx_tail_tip",
                "wing_shoulder_r", "wing_shoulder_l", "tail_1", "tail_6",
                "armor_clamp_fr", "armor_clamp_fl", "armor_clamp_hr", "armor_clamp_hl",
                "armor_spine_rear", "armor_spine_mid", "armor_spine_front",
                "armor_core_r", "armor_core_l", "armor_heart_core",
                "armor_wing_pin_r", "armor_wing_pin_l",
                "armor_vent_rear", "armor_vent_front",
                "wound_leg_fr", "wound_leg_fl", "wound_leg_hr", "wound_leg_hl",
                "wound_spine_rear", "wound_spine_mid", "wound_spine_front")));

        JsonObject animRoot = readJson("/assets/mobs_ld/animations/entity/molten_world_breaker.animation.json")
                .getAsJsonObject();
        BakedAnimations bakedAnims = KeyFramesAdapter.GEO_GSON.fromJson(
                animRoot.getAsJsonObject("animations"), BakedAnimations.class);
        assertEquals(89, bakedAnims.animations().size(), "All 89 dragon animation clips must bake");
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.wing_sweep_breath_r"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.wing_sweep_breath_l"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.tail_triple_lash"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.frontal_assault_combo"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.skyward_meteor_roar"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.downed_meteor_roar"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.back_tremor"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.pincer_crush"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.jaw_plow"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.sky_roar_rain"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.wing_wall_bash"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.nova_implode"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.helix_beams"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.fly_corkscrew"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.fly_wing_strafe"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.solar_supernova"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.judgment_slam"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.spawn_descend"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.fly_hover_barrage"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.fly_storm_hover"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.fly_wing_clap"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.fly_tail_drop"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.fly_ruin_sweep"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.fly_bomb_run"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.fly_breath"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.fly_orbit_burn"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.head_under_breath"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.drake_lunge"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.claw_hurl"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.cobra_torch"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.wing_hammer"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.spiral_breath"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.double_snap"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.double_foreleg_slam"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.sky_barrage"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.chest_cannon"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.wing_vortex"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.thunder_howl"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.triple_ruin_beams"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.belly_inferno"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.claw_rend"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.wing_crush"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.turn_left"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.turn_right"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.downed_spine"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.spine_collapse"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.spine_rise"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.stomp_front_r"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.stomp_front_l"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.stomp_hind_r"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.stomp_hind_l"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.core_overload"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.ruin_beams"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.lightning_spear"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.belly_drip"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.sky_ride_fly"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.belly_meltdown"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.archer_volley"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.storm_call"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.heart_cataclysm"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.seismic_ripple"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.cross_fissure"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.wing_scythe"));
        assertTrue(bakedAnims.animations().containsKey("animation.mobs_ld.molten_world_breaker.tail_cyclone"));

        for (Animation anim : bakedAnims.animations().values()) {
            for (SoundKeyframeData sk : anim.keyFrames().sounds()) {
                assertTrue(BuiltInRegistries.SOUND_EVENT.containsKey(ResourceLocation.parse(sk.getSound())),
                        "Unknown sound keyframe " + sk.getSound());
            }
            for (CustomInstructionKeyframeData ik : anim.keyFrames().customInstructions()) {
                String text = ik.getInstructions().trim();
                assertTrue(text.startsWith("shake(") && text.endsWith(");"), "Expected shake(...); got " + text);
            }
        }

        for (String tex : List.of(
                "molten_world_breaker.png",
                "molten_world_breaker_glowmask.png",
                "molten_world_breaker_phase2.png",
                "molten_world_breaker_phase2_glowmask.png")) {
            try (InputStream s = MoltenWorldBreakerBossTest.class.getResourceAsStream(
                    "/assets/mobs_ld/textures/entity/" + tex)) {
                assertNotNull(s, "Missing texture: " + tex);
                BufferedImage img = ImageIO.read(s);
                assertEquals(512, img.getWidth(), tex);
                assertEquals(512, img.getHeight(), tex);
            }
        }

        // Verify all 25 crisp RPG-Series & Farum Azula Placidusax VFX/Storm textures ship cleanly!
        for (String vfxTex : List.of(
                "dragon_rune_circle.png",
                "dragon_soak_circle.png",
                "dragon_shockwave_ring.png",
                "dragon_fissure_lane.png",
                "dragon_slash_arc.png",
                "dragon_flame_wave.png",
                "dragon_climb_chevron.png",
                "dragon_beam_core.png",
                "dragon_lightning_bolt.png",
                "dragon_spear_pillar.png",
                "dragon_fire_plume.png",
                "dragon_slag_glob.png",
                "dragon_belly_nova.png",
                "dragon_cinder_barrage.png",
                "dragon_magma_lance.png",
                "dragon_storm_sigil.png",
                "dragon_heart_cataclysm.png",
                "dragon_storm_clouds.png",
                "dragon_ground_mist.png",
                "dragon_sky_lightning.png",
                "dragon_ember_mote.png",
                "dragon_seismic_ripple.png",
                "dragon_cross_fissure.png",
                "dragon_obsidian_blade.png",
                "dragon_tail_cyclone.png")) {
            try (InputStream s = MoltenWorldBreakerBossTest.class.getResourceAsStream(
                    "/assets/mobs_ld/textures/vfx/" + vfxTex)) {
                assertNotNull(s, "Missing RPG VFX texture: " + vfxTex);
                BufferedImage img = ImageIO.read(s);
                assertTrue(img.getWidth() >= 64 && img.getHeight() >= 64, vfxTex);
            }
        }
    }

    @Test
    void deathwingEncounterNodesAndWalkableSpineRampsArePlayerFriendly() {
        assertEquals(17, WorldBreakerEncounter.DEFAULT_ARMOR_STATE.split(",").length,
                "Synced armor state must pack 17 slots (4 clamps + 3 spine + 2 conduits + 2 wing pins + 2 dorsal vents + 4 leg wounds)");
        assertEquals(13, WorldBreakerEncounter.ARMOR_BONE_NAMES.size(),
                "13 native Blockbench armor bones must map to synced armor slots (4 clamps + 3 spine plates + 2 conduits + 2 wing pins + 2 dorsal vents)");
        assertEquals(7, WorldBreakerEncounter.WOUND_BONE_NAMES.size(),
                "7 native Blockbench bleeding wound bones must map to shattered clamps (0..3) & spine plates (4..6)");
        assertEquals(1.0F, WorldBreakerEncounter.STAGGER_DAMAGE_BONUS, 1.0e-5F,
                "Weakpoint stagger must use 1.0x pure weakpoint gating without bonus multipliers");
        assertEquals(1.0F, WorldBreakerEncounter.HEART_DAMAGE_BONUS, 1.0e-5F,
                "Exposed heart must use 1.0x pure weakpoint gating without bonus multipliers");
        // Dynamic uncapped boss-HP & attack scaling fractions verified (including adds!)
        assertTrue(WorldBreakerEncounter.LEG_CLAMP_HP_FRAC > 0.04F && WorldBreakerEncounter.LEG_CLAMP_HP_FRAC <= 0.12F);
        assertTrue(WorldBreakerEncounter.LEG_WOUND_HP_FRAC > 0.02F && WorldBreakerEncounter.LEG_WOUND_HP_FRAC < WorldBreakerEncounter.LEG_CLAMP_HP_FRAC);
        assertTrue(WorldBreakerEncounter.SPINE_PLATE_HP_FRAC > 0.05F && WorldBreakerEncounter.SPINE_PLATE_HP_FRAC <= 0.15F);
        assertTrue(WorldBreakerEncounter.WING_PIN_HP_FRAC > 0.03F && WorldBreakerEncounter.WING_PIN_HP_FRAC <= 0.10F);
        assertTrue(WorldBreakerEncounter.CHEST_CONDUIT_HP_FRAC > 0.04F && WorldBreakerEncounter.CHEST_CONDUIT_HP_FRAC <= 0.12F);
        assertTrue(WorldBreakerEncounter.SHRINE_HP_FRAC > 0.02F && WorldBreakerEncounter.SHRINE_HP_FRAC <= 0.08F);
        assertTrue(WorldBreakerEncounter.ADD_HP_FRAC >= 0.02F && WorldBreakerEncounter.ADD_ATK_FRAC >= 0.25F);

        assertEquals(2, WorldBreakerEncounter.WING_PIN_SPECS.size(), "Sky-Ride must expose 2 Wing-Pin Locks");
        assertTrue(WorldBreakerEncounter.WING_PIN_SPECS.get(0).right() > 0.0, "wing_pin_r must have positive right (+9.42)");
        assertTrue(WorldBreakerEncounter.WING_PIN_SPECS.get(1).right() < 0.0, "wing_pin_l must have negative right (-9.42)");
        assertEquals(1.0F / 30.0F, WorldBreakerEncounter.ARMORED_DAMAGE_MULTIPLIER, 1.0e-5F,
                "Direct hits before a phase condition is fulfilled must deal exactly 1/30 (30x reduced) damage");
        assertEquals(2, WorldBreakerEncounter.UPRIGHT_VENT_SPECS.size(),
                "Standing Upright Back Siege must open 2 dorsal magma vents atop his standing back");
        assertFalse(WorldBreakerEncounter.EXPOSED_WEAKPOINT_PARTS.contains("dorsal_spine"),
                "Standing exposed weakpoints must NOT allow damaging dorsal_spine from his closed back");
        for (MobDeclaration.HitboxPart vent : WorldBreakerEncounter.UPRIGHT_VENT_SPECS) {
            assertTrue(vent.up() >= 12.2, "Standing dorsal vent " + vent.name() + " must sit flush on 6.2x upright back");
            assertTrue(vent.width() <= 3.85F, "Dorsal vent width must stay EntitySectionStorage safe");
        }
        assertEquals(1000.0F, WorldBreakerEncounter.MAX_PLAYER_HIT_DAMAGE, 1.0e-5F,
                "Player hits must cap strictly at 1000 HP per single hit (without capping scripted event drops)");
        assertEquals(0.0F, WorldBreakerEncounter.SHRINE_SHIELD_MULTIPLIER, 1.0e-5F,
                "Active Shrines must make the boss & armor nodes 100% immune until shattered");
        assertTrue(WorldBreakerEncounter.SHRINE_REGEN_PCT_PER_SEC >= 0.002F
                        && WorldBreakerEncounter.SHRINE_REGEN_PCT_PER_SEC <= 0.01F,
                "Active Shrines must heal the boss by a balanced percentage of max HP per second");
        assertTrue(WorldBreakerEncounter.ANTI_FLEE_RADIUS >= 40.0 && WorldBreakerEncounter.ANTI_FLEE_RADIUS <= 52.0,
                "Anti-fleeing Farum Azula storm lightning must only punish true fleeing far outside his 58-block body");
        assertTrue(WorldBreakerEncounter.STORM_EYE_SAFE_RADIUS >= 16.0 && WorldBreakerEncounter.STORM_EYE_SAFE_RADIUS <= 24.0,
                "Storm Eye Collapse event must pull the raid close to the boss");
        assertNotNull(net.ledok.mobs_ld.registry.ModEntities.CINDER_BAT, "Flying Cinderwing Bat raid add must be registered");
        assertNotNull(net.ledok.mobs_ld.registry.ModEntities.EMBER_PYROMANCER, "Zone-casting Volcanic Pyromancer add must be registered");
        assertTrue(ColossusClimbableBody.WORLD_BREAKER_SKY_DECK.tiles().isEmpty(),
                "Sky-Ride must use continuous ColossusSurfacePhysics with ZERO invisible solid entity blocks");

        assertEquals(4, WorldBreakerEncounter.LEG_CLAMP_SPECS.size(), "Stage 0 must bolt 4 Elementium leg clamps");
        for (MobDeclaration.HitboxPart clamp : WorldBreakerEncounter.LEG_CLAMP_SPECS) {
            assertEquals(0.0, clamp.up(), 1.0e-5, "Leg clamp " + clamp.name() + " must sit on ground level for melee");
            assertTrue(clamp.width() >= 3.4F && clamp.width() <= 3.85F,
                    "Leg clamp width must stay <= 3.85 so vanilla EntitySectionStorage never drops swings");
        }

        assertEquals(3, WorldBreakerEncounter.SPINE_PLATE_SPECS.size(), "Stage 1 must bolt 3 dorsal spine plates");
        for (MobDeclaration.HitboxPart plate : WorldBreakerEncounter.SPINE_PLATE_SPECS) {
            assertTrue(plate.up() >= 5.6, "Spine plate " + plate.name() + " must rest flush atop the 6.2x Spine Deck");
            assertTrue(plate.width() >= 3.4F && plate.width() <= 3.85F, "Spine plate must stay EntitySectionStorage safe");
        }

        assertEquals(2, WorldBreakerEncounter.CHEST_CONDUIT_SPECS.size(), "Stage 3 must open 2 chest magma conduits");
        for (MobDeclaration.HitboxPart conduit : WorldBreakerEncounter.CHEST_CONDUIT_SPECS) {
            assertTrue(conduit.up() <= 1.0, "Chest conduit must reach low enough for melee players beneath his chest");
            assertTrue(conduit.height() >= 7.0F, "Chest conduit hitbox must span up to the glowing 6.2x chest bone");
            assertTrue(conduit.width() <= 3.85F, "Chest conduit must stay EntitySectionStorage safe");
        }

        // Bytecode-verified GeckoLib left/right alignment: right = +x_bb * scale/16 (breaking right clamp hides armor_clamp_fr/hr!)
        assertTrue(WorldBreakerEncounter.LEG_CLAMP_SPECS.get(0).right() > 0.0, "clamp_front_r must have positive right (+5.04)");
        assertTrue(WorldBreakerEncounter.LEG_CLAMP_SPECS.get(1).right() < 0.0, "clamp_front_l must have negative right (-5.04)");
        assertTrue(WorldBreakerEncounter.LEG_CLAMP_SPECS.get(2).right() > 0.0, "clamp_hind_r must have positive right (+4.57)");
        assertTrue(WorldBreakerEncounter.LEG_CLAMP_SPECS.get(3).right() < 0.0, "clamp_hind_l must have negative right (-4.57)");
        assertTrue(WorldBreakerEncounter.CHEST_CONDUIT_SPECS.get(0).right() > 0.0, "chest_conduit_r must have positive right (+3.64)");
        assertTrue(WorldBreakerEncounter.CHEST_CONDUIT_SPECS.get(1).right() < 0.0, "chest_conduit_l must have negative right (-3.64)");

        // Verify true continuous 3D surface physics (ZERO invisible entity blocks, ONLY 2 subtle entry arrows!)
        ColossusClimbableBody body = ColossusClimbableBody.WORLD_BREAKER_SPINE;
        assertTrue(body.tiles().isEmpty(),
                "Downed Spine must use continuous ColossusSurfacePhysics with ZERO invisible entity tiles");
        assertEquals(2, body.climbGuides().size(),
                "Expected ONLY 2 clean subtle entry arrows (tail tip & right wing) — no yellow arrow sprawl on grass!");
        assertTrue(body.climbCorridors().isEmpty(),
                "Zero artificial ladder/tossing corridors — continuous 3D surface physics handles climbing naturally!");

        // Verify continuous smooth 3D surface physics for WORLD_BREAKER_DOWNED (exact FK tail + bevel + both wings + spine)
        ColossusSurfacePhysics downed = ColossusSurfacePhysics.WORLD_BREAKER_DOWNED;
        double prevTailY = -0.01;
        for (double fwd = -43.0; fwd <= -7.5; fwd += 1.0) {
            double y = downed.sampleLocalY(fwd, 0.0);
            assertFalse(Double.isNaN(y), "Tail centerline must stay continuously solid at fwd=" + fwd);
            assertTrue(y >= prevTailY - 1.0e-5, "Tail must climb smoothly & monotonically up toward spine");
            prevTailY = y;
        }
        assertTrue(prevTailY >= 6.00 && prevTailY <= 6.60, "Tail must meet raised dorsal spine deck cleanly (~6.15)");
        // Side bevel on tail lets players walk on cleanly from either flank
        double tailSideY = downed.sampleLocalY(-24.0, 2.0);
        assertFalse(Double.isNaN(tailSideY), "Tail side bevel must support side-approach climbing");
        assertTrue(tailSideY > 0.0 && tailSideY < downed.sampleLocalY(-24.0, 0.0),
                "Tail side bevel must slope smoothly downward from tail center to ground");
        // Both wings climb continuously from ground wrist (+/-29.0) to chest shoulder (+/-3.6) onto the spine!
        for (double sign : new double[]{1.0, -1.0}) {
            double prevWingY = -0.01;
            for (double r = 29.0; r >= 4.0; r -= 2.0) {
                double y = downed.sampleLocalY(1.6, sign * r);
                assertFalse(Double.isNaN(y), "Wing must stay continuously solid at right=" + (sign * r));
                assertTrue(y >= prevWingY - 1.0e-5, "Wing must rise smoothly toward spine");
                prevWingY = y;
            }
            assertTrue(prevWingY >= 7.10, "Wing must meet raised dorsal spine smoothly");
        }
        double spineMidY = downed.sampleLocalY(0.0, 0.0);
        assertTrue(spineMidY >= 6.95 && spineMidY <= 7.60, "Raised dorsal spine deck must prevent sinking into torso texture");
        assertTrue(Double.isNaN(downed.sampleLocalY(30.0, 30.0)), "Far off-body point must return NaN");

        // Verify continuous smooth 3D surface physics for WORLD_BREAKER_SKY_RIDE (raised FK spine + untouched dihedral wings)
        ColossusSurfacePhysics sky = ColossusSurfacePhysics.WORLD_BREAKER_SKY_RIDE;
        assertTrue(sky.sampleLocalY(0.0, 0.0) >= 6.45 && sky.sampleLocalY(0.0, 0.0) <= 7.10, "Sky-Ride spine deck must match raised FK back");
        assertTrue(sky.sampleLocalY(1.8, 19.5) >= 8.00, "Sky-Ride right wing must stay solid past Wing-Pin Lock");
        assertTrue(sky.sampleLocalY(1.8, -19.5) >= 8.00, "Sky-Ride left wing must stay solid past Wing-Pin Lock");
        assertTrue(sky.sampleLocalY(-24.0, 0.0) >= 2.00, "Sky-Ride tail bridge must stay solid");
        assertTrue(Double.isNaN(sky.sampleLocalY(1.0, 29.0)), "Falling past wingtip must return NaN");

        // Verify continuous smooth 3D standing back & real curved tail ramp (WORLD_BREAKER_UPRIGHT)
        ColossusSurfacePhysics upright = ColossusSurfacePhysics.WORLD_BREAKER_UPRIGHT;
        double[][] curvedTailPts = {
                {-36.0, -14.0}, {-30.5, -10.5}, {-25.5, -7.2}, {-21.5, -4.7}, {-17.5, -2.2}, {-13.5, -1.1}, {-9.5, 0.0}
        };
        double prevUpTailY = -0.01;
        for (double[] pt : curvedTailPts) {
            double y = upright.sampleLocalY(pt[0], pt[1]);
            assertFalse(Double.isNaN(y), "Curved standing tail ramp must stay solid at fwd=" + pt[0] + " right=" + pt[1]);
            assertTrue(y >= prevUpTailY - 1.0e-5, "Curved standing tail ramp must climb monotonically up to pelvis");
            prevUpTailY = y;
        }
        assertTrue(prevUpTailY >= 12.40, "Standing tail ramp must meet raised 6.2x upright pelvis cleanly (>= 12.40)");
        assertTrue(upright.sampleLocalY(0.0, 0.0) >= 13.45 && upright.sampleLocalY(0.0, 0.0) <= 14.20,
                "Raised standing dorsal deck must sit cleanly atop real idle torso/chest scales");
        assertTrue(upright.sampleLocalY(2.0, 5.5) >= 13.00, "Standing right wing root must support riders");
        assertTrue(upright.sampleLocalY(2.0, -5.5) >= 13.00, "Standing left wing root must support riders");
        assertTrue(Double.isNaN(upright.sampleLocalY(2.0, 10.5)), "Empty air far past standing torso must NOT have invisible ledges");
        assertTrue(Double.isNaN(upright.sampleLocalY(30.0, 30.0)), "Off-body standing point must return NaN");
    }

    private static double minHitAmount(MobBehaviour behaviour, List<String> names) {
        return names.stream()
                .flatMap(n -> behaviour.abilities().get(n).events().stream())
                .filter(HitEvent.class::isInstance)
                .map(HitEvent.class::cast)
                .mapToDouble(h -> h.hit().amount().orElseThrow())
                .min().orElseThrow();
    }

    private static double maxHitAmount(MobBehaviour behaviour, List<String> names) {
        return names.stream()
                .flatMap(n -> behaviour.abilities().get(n).events().stream())
                .filter(HitEvent.class::isInstance)
                .map(HitEvent.class::cast)
                .mapToDouble(h -> h.hit().amount().orElseThrow())
                .max().orElseThrow();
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
