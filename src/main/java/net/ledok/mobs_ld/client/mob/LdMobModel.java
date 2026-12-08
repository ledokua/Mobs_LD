package net.ledok.mobs_ld.client.mob;

import net.ledok.mobs_ld.mob.LdMob;
import net.ledok.mobs_ld.mob.WorldBreakerEncounter;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.cache.GeckoLibCache;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.model.data.EntityModelData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Generic GeckoLib model for every data-driven mob: files are found by entity id under the contract's paths
 * (docs/models.md), the {@code head} bone gets look-at on top of animations, and marker bones are tracked so their
 * world positions can anchor particles.
 */
public class LdMobModel extends GeoModel<LdMob> {
    private static final String[] MARKER_PREFIXES = {"hit_", "fx_", "proj_", "armor_", "wound_"};

    private final ResourceLocation model;
    private final ResourceLocation texture;
    private final ResourceLocation animations;
    /** Texture per variant suffix, falling back to the base texture when the variant file does not exist. */
    private final Map<String, ResourceLocation> variants = new HashMap<>();

    /** Baked model the marker list was built from; a resource reload bakes a new one. */
    private BakedGeoModel markerSource;
    private List<GeoBone> markers = List.of();

    public LdMobModel(ResourceLocation id) {
        this.model = id.withPath("geo/entity/" + id.getPath() + ".geo.json");
        this.texture = id.withPath("textures/entity/" + id.getPath() + ".png");
        this.animations = id.withPath("animations/entity/" + id.getPath() + ".animation.json");
    }

    public ResourceLocation modelResource() {
        return model;
    }

    public ResourceLocation animationResource() {
        return animations;
    }

    @Override
    public ResourceLocation getModelResource(LdMob mob) {
        return model;
    }

    @Override
    public ResourceLocation getTextureResource(LdMob mob) {
        String variant = mob.isDeadOrDying() ? mob.textureVariant()
                : mob.declaration().render().actionTextures().getOrDefault(mob.currentAction(), mob.textureVariant());
        if (variant.isEmpty()) {
            return texture;
        }
        // Renderers (and this model) are rebuilt on every resource reload, so the cache never goes stale.
        return variants.computeIfAbsent(variant, name -> {
            ResourceLocation candidate = texture.withPath(texture.getPath().replace(".png", "_" + name + ".png"));
            return Minecraft.getInstance().getResourceManager().getResource(candidate).isPresent() ? candidate : texture;
        });
    }

    @Override
    public ResourceLocation getAnimationResource(LdMob mob) {
        return animations;
    }

    @Override
    public void setCustomAnimations(LdMob mob, long instanceId, AnimationState<LdMob> state) {
        boolean suppressHeadTrack = mob.isDeadOrDying() || mob.isSpineDowned() || mob.isSkyRideActive()
                || (!mob.declaration().parts().isEmpty() && !mob.currentAction().isEmpty());
        if (!suppressHeadTrack) {
            GeoBone head = getAnimationProcessor().getBone("head");
            EntityModelData data = state.getData(DataTickets.ENTITY_MODEL_DATA);
            if (head != null && data != null) {
                // Added to whatever the animation set this frame (GeckoLib rewrites every bone each frame). Clamped
                // like vanilla look control, so a body/head yaw mismatch never twists the head round.
                float maxYaw = mob.getMaxHeadYRot();
                float maxPitch = mob.getMaxHeadXRot();
                head.setRotX(head.getRotX() + Mth.clamp(data.headPitch(), -maxPitch, maxPitch) * Mth.DEG_TO_RAD);
                head.setRotY(head.getRotY() + Mth.clamp(data.netHeadYaw(), -maxYaw, maxYaw) * Mth.DEG_TO_RAD);
            }
        }
        for (GeoBone marker : markers()) {
            marker.setTrackingMatrices(true);
        }
        if (mob.declaration().render().deathwingEncounter()) {
            applyWorldBreakerArmorBones(mob, state.getPartialTick());
        }
    }

    /**
     * Drives the 10 native sculpted Blockbench armor/heart bones on The Molten World-Breaker using STRICT ABSOLUTE
     * transforms (from {@code getInitialSnapshot()}, never accumulating per frame!):
     * <ul>
     *   <li>Intact leg clamps sit 100% rigid &amp; bolted to the animated feet (zero wobble!), then play a smooth
     *       0.80s crack-and-drop-off animation when shattered.</li>
     *   <li>Intact dorsal spine plates steadily pry open (0 -> 36 deg) as damaged without ever spinning, then launch
     *       dramatically off his back over 0.90s when shattered.</li>
     *   <li>Stage-3 chest conduits flare open until shattered with an outward blast-off animation, revealing the
     *       pulsing Molten World-Heart ({@code armor_heart_core}) for the finale!</li>
     * </ul>
     */
    private void applyWorldBreakerArmorBones(LdMob mob, float partialTick) {
        int stage = mob.encounterStage();
        float time = (mob.tickCount + partialTick) * 0.16F;

        boolean shrinesShielding = mob.hasActiveShrinesSynced();

        // Slots 0..3: 4 Leg Clamps (intact clamps visibly pulse as active targets in Stage 0; broken ones drop off & STOP pulsing!)
        for (int i = 0; i < 4; i++) {
            GeoBone bone = getAnimationProcessor().getBone(WorldBreakerEncounter.ARMOR_BONE_NAMES.get(i));
            if (bone == null) {
                continue;
            }
            var snap = bone.getInitialSnapshot();
            int pct = mob.armorNodeHealthPct(i);
            if (pct > 0) {
                boolean activeTarget = stage == WorldBreakerEncounter.STAGE_SHACKLES && !shrinesShielding;
                float pulse = activeTarget ? (1.04F + 0.11F * Mth.sin(time * 3.6F + i * 1.1F)) : 1.0F;
                bone.setHidden(false);
                bone.setRotX(snap.getRotX());
                bone.setRotY(snap.getRotY());
                bone.setRotZ(snap.getRotZ());
                bone.setPosX(snap.getOffsetX());
                bone.setPosY(snap.getOffsetY());
                bone.setPosZ(snap.getOffsetZ());
                bone.setScaleX(pulse);
                bone.setScaleY(pulse);
                bone.setScaleZ(pulse);
            } else {
                float p = mob.armorBreakAnimProgress(i, partialTick);
                if (p < 0.0F || p >= 1.0F) {
                    bone.setHidden(true);
                } else {
                    float side = (i % 2 == 0) ? 1.0F : -1.0F;
                    float shrink = Mth.clamp(1.0F - p * p, 0.05F, 1.0F);
                    bone.setHidden(false);
                    bone.setRotX(snap.getRotX() + 0.25F * p);
                    bone.setRotY(snap.getRotY());
                    bone.setRotZ(snap.getRotZ() + side * 0.65F * p);
                    bone.setPosX(snap.getOffsetX() + side * 3.6F * p);
                    bone.setPosY(snap.getOffsetY() - 8.0F * p * p);
                    bone.setPosZ(snap.getOffsetZ());
                    bone.setScaleX(shrink);
                    bone.setScaleY(shrink);
                    bone.setScaleZ(shrink);
                }
            }
        }

        // Slots 4..6: 3 Dorsal Spine Plates (ABSOLUTE steady pry 0 -> 36 deg; pulse ONLY when active in Stage 1!)
        for (int i = 4; i < 7; i++) {
            GeoBone bone = getAnimationProcessor().getBone(WorldBreakerEncounter.ARMOR_BONE_NAMES.get(i));
            if (bone == null) {
                continue;
            }
            var snap = bone.getInitialSnapshot();
            int pct = mob.armorNodeHealthPct(i);
            if (pct > 0) {
                float dmg = 1.0F - pct / 100.0F;
                boolean spineActive = stage == WorldBreakerEncounter.STAGE_SPINE && !shrinesShielding;
                float pulse = spineActive ? (1.04F + 0.11F * Mth.sin(time * 3.6F + i * 1.1F)) : 1.0F;
                bone.setHidden(false);
                bone.setRotX(snap.getRotX() + 0.62F * dmg);
                bone.setRotY(snap.getRotY());
                bone.setRotZ(snap.getRotZ());
                bone.setPosX(snap.getOffsetX());
                bone.setPosY(snap.getOffsetY() + 2.6F * dmg);
                bone.setPosZ(snap.getOffsetZ());
                bone.setScaleX(pulse);
                bone.setScaleY(pulse);
                bone.setScaleZ(pulse);
            } else {
                float p = mob.armorBreakAnimProgress(i, partialTick);
                if (p < 0.0F || p >= 1.0F) {
                    bone.setHidden(true);
                } else {
                    float shrink = Mth.clamp(1.0F - p * p * p, 0.05F, 1.0F);
                    bone.setHidden(false);
                    bone.setRotX(snap.getRotX() + 0.62F + 1.55F * p);
                    bone.setRotY(snap.getRotY());
                    bone.setRotZ(snap.getRotZ() + 0.25F * p);
                    bone.setPosX(snap.getOffsetX());
                    bone.setPosY(snap.getOffsetY() + 2.6F + 16.0F * p - 6.0F * p * p);
                    bone.setPosZ(snap.getOffsetZ() + 5.0F * p);
                    bone.setScaleX(shrink);
                    bone.setScaleY(shrink);
                    bone.setScaleZ(shrink);
                }
            }
        }

        // Slots 7..8: 2 Stage-3 Chest Magma Conduits (prominent 3D flare & pulse in Stage 3; outward blast-off on break!)
        for (int i = 7; i < 9; i++) {
            GeoBone bone = getAnimationProcessor().getBone(WorldBreakerEncounter.ARMOR_BONE_NAMES.get(i));
            if (bone == null) {
                continue;
            }
            var snap = bone.getInitialSnapshot();
            int pct = mob.armorNodeHealthPct(i);
            float sign = (i == 7) ? 1.0F : -1.0F;
            if (pct > 0) {
                float dmg = 1.0F - pct / 100.0F;
                boolean coreActive = stage == WorldBreakerEncounter.STAGE_CORE && !shrinesShielding;
                float open = stage >= WorldBreakerEncounter.STAGE_CORE ? (0.18F + 0.28F * dmg) : 0.0F;
                float pulse = coreActive ? (1.06F + 0.11F * Mth.sin(time * 3.4F + i)) : 1.0F;
                bone.setHidden(false);
                bone.setRotX(snap.getRotX());
                bone.setRotY(snap.getRotY() + sign * open);
                bone.setRotZ(snap.getRotZ() + sign * (open * 0.65F));
                bone.setPosX(snap.getOffsetX());
                bone.setPosY(snap.getOffsetY());
                bone.setPosZ(snap.getOffsetZ());
                bone.setScaleX(pulse);
                bone.setScaleY(pulse);
                bone.setScaleZ(pulse);
            } else {
                float p = mob.armorBreakAnimProgress(i, partialTick);
                if (p < 0.0F || p >= 1.0F) {
                    bone.setHidden(true);
                } else {
                    float shrink = Mth.clamp(1.0F - p * p, 0.05F, 1.0F);
                    bone.setHidden(false);
                    bone.setRotX(snap.getRotX());
                    bone.setRotY(snap.getRotY() + sign * (0.40F + 0.90F * p));
                    bone.setRotZ(snap.getRotZ() + sign * (0.30F + 0.75F * p));
                    bone.setPosX(snap.getOffsetX() + sign * 11.0F * p);
                    bone.setPosY(snap.getOffsetY() - 5.0F * p * p);
                    bone.setPosZ(snap.getOffsetZ());
                    bone.setScaleX(shrink);
                    bone.setScaleY(shrink);
                    bone.setScaleZ(shrink);
                }
            }
        }

        // 7 Native Bleeding Wound Bones (slots 0..3 legs, 4..6 dorsal spine): hidden while armor is intact.
        // STRICT ACTIVE-ONLY PULSATION: ONLY currently attackable unbroken leg wounds (STAGE_WOUNDED_LEGS, slots 13..16)
        // or open stagger dorsal scars (STAGE_STAGGER_DOWNED) pulse — every inactive/broken scar stays 100% static!
        for (int i = 0; i < WorldBreakerEncounter.WOUND_BONE_NAMES.size(); i++) {
            GeoBone wound = getAnimationProcessor().getBone(WorldBreakerEncounter.WOUND_BONE_NAMES.get(i));
            if (wound == null) {
                continue;
            }
            boolean exposed = mob.armorNodeHealthPct(i) <= 0;
            wound.setHidden(!exposed);
            if (exposed) {
                boolean activeLegTarget = i < 4 && stage == WorldBreakerEncounter.STAGE_WOUNDED_LEGS
                        && !shrinesShielding && mob.armorNodeHealthPct(13 + i) > 0;
                boolean activeStaggerSpine = i >= 4 && stage == WorldBreakerEncounter.STAGE_STAGGER_DOWNED
                        && !shrinesShielding;
                if (activeLegTarget) {
                    float wave = Mth.sin(time * 3.6F + i * 0.9F);
                    wound.setScaleX(1.22F + 0.14F * wave);
                    wound.setScaleY(1.22F + 0.11F * wave);
                    wound.setScaleZ(1.22F + 0.14F * wave);
                } else if (activeStaggerSpine) {
                    float wave = Mth.sin(time * 3.4F + i * 0.9F);
                    wound.setScaleX(1.08F + 0.11F * wave);
                    wound.setScaleY(1.12F + 0.11F * wave);
                    wound.setScaleZ(1.08F + 0.11F * wave);
                } else {
                    wound.setScaleX(1.0F);
                    wound.setScaleY(1.0F);
                    wound.setScaleZ(1.0F);
                }
            }
        }

        // Slots 9..10: 2 Airborne Sky-Ride Wing-Pin Locks (hidden normally, pulsing on his wings in STAGE_SKY_RIDE!)
        for (int i = 9; i < 11; i++) {
            GeoBone bone = getAnimationProcessor().getBone(WorldBreakerEncounter.ARMOR_BONE_NAMES.get(i));
            if (bone == null) {
                continue;
            }
            var snap = bone.getInitialSnapshot();
            int pct = mob.armorNodeHealthPct(i);
            float sign = (i == 9) ? 1.0F : -1.0F;
            if (pct > 0 && stage == WorldBreakerEncounter.STAGE_SKY_RIDE) {
                float pulse = 1.06F + 0.12F * Mth.sin(time * 3.4F + i);
                bone.setHidden(false);
                bone.setRotX(snap.getRotX());
                bone.setRotY(snap.getRotY());
                bone.setRotZ(snap.getRotZ());
                bone.setPosX(snap.getOffsetX());
                bone.setPosY(snap.getOffsetY());
                bone.setPosZ(snap.getOffsetZ());
                bone.setScaleX(pulse);
                bone.setScaleY(pulse);
                bone.setScaleZ(pulse);
            } else {
                float p = mob.armorBreakAnimProgress(i, partialTick);
                if (p < 0.0F || p >= 1.0F) {
                    bone.setHidden(true);
                } else {
                    float shrink = Mth.clamp(1.0F - p * p, 0.05F, 1.0F);
                    bone.setHidden(false);
                    bone.setRotX(snap.getRotX() + 0.6F * p);
                    bone.setRotY(snap.getRotY());
                    bone.setRotZ(snap.getRotZ() + sign * 1.1F * p);
                    bone.setPosX(snap.getOffsetX() + sign * 10.0F * p);
                    bone.setPosY(snap.getOffsetY() + 12.0F * p - 8.0F * p * p);
                    bone.setPosZ(snap.getOffsetZ());
                    bone.setScaleX(shrink);
                    bone.setScaleY(shrink);
                    bone.setScaleZ(shrink);
                }
            }
        }

        // Slots 11..12: 2 Integrated 3D Sculpted Dorsal Volcanic Growths (armor_vent_rear / armor_vent_front) —
        // organically bolted to torso & chest, bulging & pulsing when upright back weakpoints open, shattering off cleanly!
        boolean uprightVentsOpen = mob.uprightBackState() == WorldBreakerEncounter.BACK_UPRIGHT_VENTS;
        for (int i = 11; i < 13; i++) {
            GeoBone bone = getAnimationProcessor().getBone(WorldBreakerEncounter.ARMOR_BONE_NAMES.get(i));
            if (bone == null) {
                continue;
            }
            var snap = bone.getInitialSnapshot();
            int pct = mob.armorNodeHealthPct(i);
            if (pct > 0 && uprightVentsOpen) {
                float dmg = 1.0F - pct / 100.0F;
                float pulse = 1.04F + 0.11F * Mth.sin(time * 3.4F + i * 1.3F);
                bone.setHidden(false);
                bone.setRotX(snap.getRotX());
                bone.setRotY(snap.getRotY());
                bone.setRotZ(snap.getRotZ());
                bone.setPosX(snap.getOffsetX());
                bone.setPosY(snap.getOffsetY() + 1.4F * dmg);
                bone.setPosZ(snap.getOffsetZ());
                bone.setScaleX(pulse);
                bone.setScaleY(pulse + 0.08F * dmg);
                bone.setScaleZ(pulse);
            } else {
                float p = mob.armorBreakAnimProgress(i, partialTick);
                if (p < 0.0F || p >= 1.0F) {
                    bone.setHidden(true);
                } else {
                    float shrink = Mth.clamp(1.0F - p * p, 0.05F, 1.0F);
                    bone.setHidden(false);
                    bone.setRotX(snap.getRotX() + 0.9F * p);
                    bone.setRotY(snap.getRotY() + 0.7F * p);
                    bone.setRotZ(snap.getRotZ());
                    bone.setPosX(snap.getOffsetX());
                    bone.setPosY(snap.getOffsetY() + 10.0F * p - 6.0F * p * p);
                    bone.setPosZ(snap.getOffsetZ());
                    bone.setScaleX(shrink);
                    bone.setScaleY(shrink);
                    bone.setScaleZ(shrink);
                }
            }
        }

        // Exposed Molten World-Heart Core: shown in Stage 4 Finale, pulsing ONLY once Phase 5 Final Seals break!
        GeoBone heart = getAnimationProcessor().getBone(WorldBreakerEncounter.HEART_BONE_NAME);
        if (heart != null) {
            boolean showHeart = stage >= WorldBreakerEncounter.STAGE_HEART_FINALE;
            heart.setHidden(!showHeart);
            if (showHeart) {
                boolean heartActive = stage == WorldBreakerEncounter.STAGE_HEART_FINALE
                        && mob.isStageVulnerableSynced() && !shrinesShielding;
                float pulse = heartActive ? (1.04F + 0.14F * Mth.sin(time * 3.0F)) : 1.0F;
                heart.setScaleX(pulse);
                heart.setScaleY(pulse);
                heart.setScaleZ(pulse);
            }
        }
    }

    /** Marker bones ({@code hit_/fx_/proj_}) of the current model. */
    public List<GeoBone> markers() {
        BakedGeoModel baked = GeckoLibCache.getBakedModels().get(model);
        if (baked != markerSource) {
            List<GeoBone> found = new ArrayList<>();
            for (GeoBone bone : getAnimationProcessor().getRegisteredBones()) {
                for (String prefix : MARKER_PREFIXES) {
                    if (bone.getName().startsWith(prefix)) {
                        found.add(bone);
                        break;
                    }
                }
            }
            markers = List.copyOf(found);
            markerSource = baked;
        }
        return markers;
    }
}
