package net.ledok.mobs_ld.mob.behaviour;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.ledok.mobs_ld.mob.MobDeclaration;
import net.ledok.mobs_ld.mob.behaviour.event.AbilityEvent;
import net.ledok.mobs_ld.mob.behaviour.event.DashEvent;
import net.ledok.mobs_ld.mob.behaviour.event.FxEvent;
import net.ledok.mobs_ld.mob.behaviour.event.HitEvent;
import net.ledok.mobs_ld.mob.behaviour.event.LeapEvent;
import net.ledok.mobs_ld.mob.behaviour.event.PullEvent;
import net.ledok.mobs_ld.mob.behaviour.event.ShootEvent;
import net.ledok.mobs_ld.mob.behaviour.event.VfxEvent;
import net.ledok.mobs_ld.network.SpellVfxKind;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import software.bernie.geckolib.animation.Animation;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.loading.json.raw.Model;
import software.bernie.geckolib.loading.json.typeadapter.KeyFramesAdapter;
import software.bernie.geckolib.loading.object.BakedAnimations;
import software.bernie.geckolib.loading.object.BakedModelFactory;
import software.bernie.geckolib.loading.object.GeometryTree;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end verification for all 4 Snowman mobs ({@code snowman_shovel}, {@code snowman_mage},
 * {@code snowman_antler}, {@code snowman_thrower}): unique non-repeating kits with ZERO dashes/leaps,
 * tight stall-free 1:1 clip durations, vanilla-block VFX, GeckoLib assets, localization, and a
 * codebase-wide guard ensuring no mob attack code breaks or alters world blocks.
 */
class SnowmenMobsTest {
    private static final Map<String, SpellVfxKind> SNOWMEN = Map.of(
            "snowman_shovel", SpellVfxKind.SNOWMAN_SHOVEL_SLAM,
            "snowman_mage", SpellVfxKind.SNOWMAN_ICE_SPIKES,
            "snowman_antler", SpellVfxKind.SNOWMAN_BRANCH_ERUPT,
            "snowman_thrower", SpellVfxKind.SNOWMAN_SNOWBALL_LOB
    );
    private static final List<String> GLOW_SNOWMEN = List.of("snowman_mage", "snowman_antler");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static JsonElement readJson(String path) throws Exception {
        InputStream stream = SnowmenMobsTest.class.getResourceAsStream(path);
        assertNotNull(stream, "Missing resource: " + path);
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader);
        }
    }

    private static BakedAnimations loadAnims(String mob) throws Exception {
        JsonObject animRoot = readJson("/assets/mobs_ld/animations/entity/" + mob + ".animation.json").getAsJsonObject();
        return KeyFramesAdapter.GEO_GSON.fromJson(animRoot.getAsJsonObject("animations"), BakedAnimations.class);
    }

    @Test
    void allFourSnowmanDeclarationsAndModelsShipCleanly() throws Exception {
        for (String mob : SNOWMEN.keySet()) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath("mobs_ld", mob);
            MobDeclaration decl = MobDeclaration.codec(id)
                    .parse(JsonOps.INSTANCE, readJson("/mobs_ld/entities/" + mob + ".json"))
                    .getOrThrow(msg -> new AssertionError(mob + " declaration: " + msg));
            assertTrue(decl.spawnEgg().isPresent(), mob + " must declare spawn egg");
            assertNotNull(SnowmenMobsTest.class.getResourceAsStream(
                    "/assets/mobs_ld/models/item/" + mob + "_spawn_egg.json"), "Missing spawn egg model for " + mob);
            for (ResourceLocation attr : decl.attributes().keySet()) {
                assertTrue(BuiltInRegistries.ATTRIBUTE.containsKey(attr), mob + " unknown attr " + attr);
            }

            // Verify GeckoLib geometry bakes cleanly with fx_weapon marker bone
            Model rawGeo = KeyFramesAdapter.GEO_GSON.fromJson(
                    readJson("/assets/mobs_ld/geo/entity/" + mob + ".geo.json"), Model.class);
            BakedGeoModel baked = BakedModelFactory.DEFAULT_FACTORY
                    .constructGeoModel(GeometryTree.fromModel(rawGeo));
            assertTrue(baked.getBone("root").isPresent(), mob + " missing root bone");
            assertTrue(baked.getBone("head").isPresent(), mob + " missing head bone");
            assertTrue(baked.getBone("fx_weapon").isPresent(), mob + " missing fx_weapon marker bone");

            // Verify GeckoLib animations bake cleanly (all 8 clips)
            BakedAnimations anims = loadAnims(mob);
            assertEquals(8, anims.animations().size(), mob + " must bake all 8 clips");
            for (String clip : List.of("idle", "walk", "attack", "hurt", "death", "spawn")) {
                assertNotNull(anims.getAnimation("animation.mobs_ld." + mob + "." + clip),
                        mob + " missing clip " + clip);
            }

            // Verify 128x128 vanilla-density texture (+ glowmask for mage & antler)
            try (InputStream texStream = SnowmenMobsTest.class.getResourceAsStream(
                    "/assets/mobs_ld/textures/entity/" + mob + ".png")) {
                assertNotNull(texStream, "Missing texture for " + mob);
                BufferedImage img = ImageIO.read(texStream);
                assertEquals(128, img.getWidth(), mob + " texture width");
                assertEquals(128, img.getHeight(), mob + " texture height");
            }
            if (GLOW_SNOWMEN.contains(mob)) {
                try (InputStream glowStream = SnowmenMobsTest.class.getResourceAsStream(
                        "/assets/mobs_ld/textures/entity/" + mob + "_glowmask.png")) {
                    assertNotNull(glowStream, "Missing glowmask for " + mob);
                    BufferedImage glow = ImageIO.read(glowStream);
                    assertEquals(128, glow.getWidth(), mob + " glowmask width");
                    assertEquals(128, glow.getHeight(), mob + " glowmask height");
                }
            }
        }
    }

    @Test
    void allFourSnowmenHaveUniqueDashFreeKitsAndZeroStallDeadTails() throws Exception {
        for (var entry : SNOWMEN.entrySet()) {
            String mob = entry.getKey();
            SpellVfxKind expectedKind = entry.getValue();
            assertTrue(expectedKind.isSnowmanBlocky() && expectedKind.isPureBlocky(),
                    expectedKind + " must be marked as pure blocky snowman VFX");

            MobBehaviour behaviour = MobBehaviour.CODEC.parse(JsonOps.INSTANCE,
                            readJson("/data/mobs_ld/mob_behaviour/" + mob + ".json"))
                    .getOrThrow(msg -> new AssertionError(mob + " behaviour: " + msg));
            BakedAnimations anims = loadAnims(mob);

            assertEquals(3, behaviour.abilities().size(), mob + " should have 3 distinct abilities");
            assertTrue(behaviour.globalCooldown() <= 0.25,
                    mob + " must keep global_cooldown crisp (<= 0.25s) to avoid post-attack stalls");
            assertTrue(behaviour.intro().isPresent(), mob + " intro clip");
            assertTrue(behaviour.onDeath().isPresent(), mob + " death clip");

            boolean usesExpectedVfx = false;
            for (var abEntry : behaviour.abilities().entrySet()) {
                String abName = abEntry.getKey();
                MobBehaviour.Ability ability = abEntry.getValue();
                String clipName = ability.clipOr(abName);
                Animation clip = anims.getAnimation("animation.mobs_ld." + mob + "." + clipName);
                assertNotNull(clip, mob + "/" + abName + " references missing clip " + clipName);
                double clipSeconds = clip.length() / 20.0;
                assertEquals(clipSeconds, ability.duration(), 0.055,
                        mob + "/" + abName + " ability duration must match clip length 1:1 to avoid post-attack freeze");

                double lastActionEnd = 0.0;
                for (AbilityEvent event : ability.events()) {
                    assertFalse(event instanceof DashEvent, mob + "/" + abName + " must NOT repeat dash attacks");
                    assertFalse(event instanceof LeapEvent, mob + "/" + abName + " must NOT repeat leap attacks");
                    if (event instanceof HitEvent || event instanceof ShootEvent) {
                        lastActionEnd = Math.max(lastActionEnd, event.end());
                    }
                    if (event instanceof VfxEvent vfx) {
                        assertEquals(expectedKind, vfx.kind(), mob + " must use its dedicated vanilla block VFX");
                        assertEquals(VfxEvent.VfxOrigin.LOCKED, vfx.origin(), mob + " VFX must lock 1:1 to hit shape");
                        double impact = vfx.at() + vfx.windup();
                        boolean matched = ability.events().stream().anyMatch(other ->
                                other instanceof HitEvent hit && FxEvent.sameMoment(hit.at(), impact)
                                        && hit.begin() <= vfx.at() + 1.0e-6);
                        assertTrue(matched, mob + "/" + abName + " locked VFX has no matching HitEvent at " + impact);
                        usesExpectedVfx = true;
                    }
                    if (event instanceof FxEvent fx && fx.sound().isPresent()) {
                        assertTrue(BuiltInRegistries.SOUND_EVENT.containsKey(fx.sound().get().id()),
                                mob + " unknown sound " + fx.sound().get().id());
                    }
                }
                assertTrue(lastActionEnd > 0.0, mob + "/" + abName + " must deal damage");
                assertTrue(ability.duration() - lastActionEnd <= 0.42,
                        mob + "/" + abName + " post-impact tail too long (" + (ability.duration() - lastActionEnd) + "s)");
            }
            assertTrue(usesExpectedVfx, mob + " must trigger its vanilla-block VFX");
        }

        // Verify signature unique mechanics across all 4 Snowmen:
        MobBehaviour shovel = MobBehaviour.CODEC.parse(JsonOps.INSTANCE,
                readJson("/data/mobs_ld/mob_behaviour/snowman_shovel.json")).getOrThrow();
        assertEquals(2, shovel.abilities().get("snow_heave_twin").events().stream().filter(HitEvent.class::isInstance).count());
        assertEquals(2, shovel.abilities().get("shovel_catapult").events().stream().filter(HitEvent.class::isInstance).count());
        assertEquals(3, shovel.abilities().get("snowbank_crescent").events().stream().filter(HitEvent.class::isInstance).count());

        MobBehaviour mage = MobBehaviour.CODEC.parse(JsonOps.INSTANCE,
                readJson("/data/mobs_ld/mob_behaviour/snowman_mage.json")).getOrThrow();
        assertEquals(MobBehaviour.Movement.Style.KITE, mage.movement().style(), "Mage should kite smoothly between casts");
        List<HitEvent> chevronHits = mage.abilities().get("frost_chevron").events().stream()
                .filter(HitEvent.class::isInstance).map(HitEvent.class::cast).toList();
        assertEquals(2, chevronHits.size(), "frost_chevron fires twin diverging V-lanes");
        assertEquals(Optional.of(-22.0), chevronHits.get(0).rotate());
        assertEquals(Optional.of(22.0), chevronHits.get(1).rotate());
        HitEvent triad = mage.abilities().get("ice_triad_star").events().stream()
                .filter(HitEvent.class::isInstance).map(HitEvent.class::cast).findFirst().orElseThrow();
        assertTrue(triad.shape() instanceof Shape.Rays r && r.count() == 3, "ice_triad_star uses 3-way 120° frost rays");
        assertTrue(mage.abilities().get("chill_vortex_snap").events().stream()
                .anyMatch(e -> e instanceof PullEvent p && p.lift() == 0.0));

        MobBehaviour antler = MobBehaviour.CODEC.parse(JsonOps.INSTANCE,
                readJson("/data/mobs_ld/mob_behaviour/snowman_antler.json")).getOrThrow();
        HitEvent hedge = antler.abilities().get("briar_hedge_wall").events().stream()
                .filter(HitEvent.class::isInstance).map(HitEvent.class::cast).findFirst().orElseThrow();
        assertEquals(Optional.of(90.0), hedge.rotate(), "briar_hedge_wall spawns a perpendicular 90° hedge across the lane");
        assertEquals(2, antler.abilities().get("root_flank_pincer").events().stream().filter(HitEvent.class::isInstance).count());

        MobBehaviour thrower = MobBehaviour.CODEC.parse(JsonOps.INSTANCE,
                readJson("/data/mobs_ld/mob_behaviour/snowman_thrower.json")).getOrThrow();
        assertEquals(MobBehaviour.Movement.Style.KITE, thrower.movement().style(), "Thrower should kite smoothly");
        ShootEvent mortar = thrower.abilities().get("snowball_mortar_volley").events().stream()
                .filter(ShootEvent.class::isInstance).map(ShootEvent.class::cast).findFirst().orElseThrow();
        assertEquals(ResourceLocation.withDefaultNamespace("snowball"), mortar.projectile());
        assertTrue(mortar.gravity(), "snowball_mortar_volley lobs real gravity-arcing vanilla snowballs");
        assertEquals(3, mortar.shots());
        assertTrue(mortar.damage().orElse(0.0) > 0.0);
        HitEvent peel = thrower.abilities().get("snow_cushion_peel").events().stream()
                .filter(HitEvent.class::isInstance).map(HitEvent.class::cast).findFirst().orElseThrow();
        assertTrue(peel.hit().knockback() >= 1.0, "snow_cushion_peel uses high knockback disengage");
    }

    @Test
    void snowmenLocalizedInEnglishAndUkrainian() throws Exception {
        JsonObject en = readJson("/assets/mobs_ld/lang/en_us.json").getAsJsonObject();
        JsonObject uk = readJson("/assets/mobs_ld/lang/uk_ua.json").getAsJsonObject();
        for (String mob : SNOWMEN.keySet()) {
            String entityKey = "entity.mobs_ld." + mob;
            String eggKey = "item.mobs_ld." + mob + "_spawn_egg";
            assertTrue(en.has(entityKey) && !en.get(entityKey).getAsString().isBlank(), "Missing en_us " + entityKey);
            assertTrue(en.has(eggKey) && !en.get(eggKey).getAsString().isBlank(), "Missing en_us " + eggKey);
            assertTrue(uk.has(entityKey) && !uk.get(entityKey).getAsString().isBlank(), "Missing uk_ua " + entityKey);
            assertTrue(uk.has(eggKey) && !uk.get(eggKey).getAsString().isBlank(), "Missing uk_ua " + eggKey);
        }
    }

    @Test
    void noProductionSourceBreaksOrModifiesWorldBlocks() throws IOException {
        Path srcRoot = Path.of(System.getProperty("mobs_ld.projectDir", "."), "src", "main", "java");
        Pattern forbidden = Pattern.compile("\\b(destroyBlock|removeBlock|setBlock|setBlockAndUpdate)\\s*\\(|ExplosionInteraction\\.(MOB|BLOCK|TNT)");
        try (Stream<Path> files = Files.walk(srcRoot)) {
            List<Path> javaFiles = files.filter(p -> p.toString().endsWith(".java")).toList();
            assertFalse(javaFiles.isEmpty());
            for (Path file : javaFiles) {
                String content = Files.readString(file);
                // Strip Javadoc / block comments before scanning for actual calls
                String codeOnly = content.replaceAll("/\\*[\\s\\S]*?\\*/", "").replaceAll("//.*", "");
                assertFalse(forbidden.matcher(codeOnly).find(),
                        "World-modifying or block-breaking call found in " + file);
            }
        }
    }
}
