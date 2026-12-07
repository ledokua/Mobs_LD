package net.ledok.mobs_ld.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.ledok.mobs_ld.MobsLdMod;
import net.ledok.mobs_ld.mob.LdMob;
import net.ledok.mobs_ld.mob.WorldBreakerEncounter;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Farum Azula / Dragonlord Placidusax-inspired multi-layer storm atmosphere for Phases 2–5 of The Molten World-Breaker
 * ({@code mobs_ld:molten_world_breaker}):
 * <ul>
 *   <li>Uses dedicated no-depth-write translucent {@link RenderType}s + explicit {@code endBatch()} flushing AND
 *       temporarily lifts shader fog while rendering the storm skybox cylinder, canopy, and forked sky lightning so the
 *       storm wall &amp; lightning stay 100% crisp and visible at ANY Minecraft render distance (even 4–6 chunks)!</li>
 *   <li>Dynamically fits the storm cylinder radius to the player's active render distance so it never clips behind the
 *       far plane!</li>
 *   <li>Renders a 360° swirling sepia-charcoal storm wall with lightning-lit cloud banks, counter-drifting ground mist,
 *       brooding storm ceiling, organic forked pale-gold sky lightning with thunder, and 76 floating fiery embers.</li>
 * </ul>
 */
public final class WorldBreakerAtmosphere {
    private static final double EFFECT_RADIUS = 112.0;
    private static final int CYLINDER_SEGMENTS = 28;
    private static final int EMBER_COUNT = 76;
    private static final float TAU = (float) (Math.PI * 2.0);

    private static final ResourceLocation TEX_STORM_CLOUDS =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_storm_clouds.png");
    private static final ResourceLocation TEX_GROUND_MIST =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_ground_mist.png");
    private static final ResourceLocation TEX_SKY_LIGHTNING =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_sky_lightning.png");
    private static final ResourceLocation TEX_EMBER_MOTE =
            ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "textures/vfx/dragon_ember_mote.png");

    private static final RenderType RT_STORM_CLOUDS = createStormLayer("mobs_ld_storm_clouds", TEX_STORM_CLOUDS, false);
    private static final RenderType RT_GROUND_MIST = createStormLayer("mobs_ld_ground_mist", TEX_GROUND_MIST, false);
    private static final RenderType RT_SKY_LIGHTNING = createStormLayer("mobs_ld_sky_lightning", TEX_SKY_LIGHTNING, true);
    private static final RenderType RT_EMBER_MOTE = createStormLayer("mobs_ld_ember_mote", TEX_EMBER_MOTE, true);

    private static RenderType createStormLayer(String name, ResourceLocation texture, boolean additive) {
        return RenderType.create(
                name,
                DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP,
                VertexFormat.Mode.QUADS,
                1536,
                false,
                !additive,
                RenderType.CompositeState.builder()
                        .setShaderState(RenderStateShard.POSITION_COLOR_TEX_LIGHTMAP_SHADER)
                        .setTextureState(new RenderStateShard.TextureStateShard(texture, true, false))
                        .setTransparencyState(additive
                                ? RenderStateShard.LIGHTNING_TRANSPARENCY
                                : RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                        .setCullState(RenderStateShard.NO_CULL)
                        .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
                        .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                        .setLightmapState(RenderStateShard.LIGHTMAP)
                        .createCompositeState(false)
        );
    }

    private static float intensity;
    private static float prevIntensity;
    private static float lightningFlash;
    private static float prevLightningFlash;
    private static double arenaX;
    private static double arenaY;
    private static double arenaZ;
    private static boolean hasArenaCenter;
    private static float stormTime;
    private static float prevStormTime;
    private static int nextBoltTicks = 20;
    private static int lastStormTier = -1;
    private static final List<SkyBolt> BOLTS = new ArrayList<>();
    private static final List<EmberMote> EMBERS = new ArrayList<>();

    private WorldBreakerAtmosphere() {
    }

    public static void reset() {
        intensity = 0.0F;
        prevIntensity = 0.0F;
        lightningFlash = 0.0F;
        prevLightningFlash = 0.0F;
        hasArenaCenter = false;
        stormTime = 0.0F;
        prevStormTime = 0.0F;
        nextBoltTicks = 20;
        lastStormTier = -1;
        BOLTS.clear();
        EMBERS.clear();
    }

    public static float intensity(float partialTick) {
        return Mth.lerp(partialTick, prevIntensity, intensity);
    }

    public static float lightningFlash(float partialTick) {
        return Mth.lerp(partialTick, prevLightningFlash, lightningFlash);
    }

    public static void tick(Minecraft client) {
        prevIntensity = intensity;
        prevLightningFlash = lightningFlash;
        prevStormTime = stormTime;
        stormTime += 0.05F;
        lightningFlash = Math.max(0.0F, lightningFlash - 0.11F);

        ClientLevel level = client.level;
        if (level == null || client.player == null || client.isPaused()) {
            if (level == null) {
                reset();
            }
            return;
        }

        Iterator<SkyBolt> it = BOLTS.iterator();
        while (it.hasNext()) {
            SkyBolt b = it.next();
            b.age++;
            if (b.age >= b.maxAge) {
                it.remove();
            }
        }

        // Locate nearest Molten World-Breaker (ACTIVE FROM SPAWN across ALL 5 phases + clears smoothly during custom death!)
        LdMob stormBoss = null;
        double bestDistSq = EFFECT_RADIUS * EFFECT_RADIUS;
        Vec3 playerPos = client.player.position();
        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof LdMob mob) || mob.isRemoved()) {
                continue;
            }
            if (!mob.declaration().render().deathwingEncounter()) {
                continue;
            }
            if (!mob.isAlive() && !mob.isDeadOrDying()) {
                continue;
            }
            double d2 = mob.position().distanceToSqr(playerPos);
            if (d2 < bestDistSq) {
                bestDistSq = d2;
                stormBoss = mob;
            }
        }

        float target = 0.0F;
        int currentTier = -1;
        if (stormBoss != null) {
            double dist = Math.sqrt(bestDistSq);
            float distFade = Mth.clamp((float) (1.0 - Math.max(0.0, dist - 60.0) / (EFFECT_RADIUS - 60.0)), 0.0F, 1.0F);
            if (stormBoss.isDeadOrDying()) {
                // Custom Death Storm Clearing: brief golden flash as heart ruptures, then storm parts cleanly!
                float dt = stormBoss.deathTime / Math.max(20.0F, (float) stormBoss.declaration().deathTicks());
                float deathFade = dt < 0.48F ? 1.0F : Mth.clamp(1.0F - (dt - 0.48F) / 0.50F, 0.0F, 1.0F);
                target = deathFade * distFade;
                if (stormBoss.deathTime == 66 || stormBoss.deathTime == 108) {
                    lightningFlash = 1.0F;
                }
            } else {
                float hpRatio = stormBoss.getHealth() / Math.max(1.0F, stormBoss.getMaxHealth());
                int st = stormBoss.encounterStage();
                boolean spawning = "spawn_descend".equals(stormBoss.currentAction());
                float stageDepth;
                if (spawning) {
                    // Dramatic swirling fog perimeter as he emerges flying OUT of the fog on spawn!
                    stageDepth = 0.78F;
                    currentTier = 0;
                } else if (st == WorldBreakerEncounter.STAGE_HEART_FINALE || hpRatio <= WorldBreakerEncounter.HEART_THRESHOLD) {
                    stageDepth = 1.00F;
                    currentTier = 5;
                } else if (st == WorldBreakerEncounter.STAGE_CORE || hpRatio <= WorldBreakerEncounter.PHASE4_CORE_THRESHOLD) {
                    stageDepth = 0.90F;
                    currentTier = 4;
                } else if (hpRatio <= WorldBreakerEncounter.PHASE3_THRESHOLD) {
                    stageDepth = 0.78F;
                    currentTier = 3;
                } else if (st == WorldBreakerEncounter.STAGE_EXPOSED
                        || st == WorldBreakerEncounter.STAGE_STAGGER_DOWNED
                        || hpRatio <= WorldBreakerEncounter.PHASE2_THRESHOLD) {
                    stageDepth = 0.64F;
                    currentTier = 2;
                } else {
                    // Phase 1: atmospheric swirling ash-mist perimeter right from the start, thickening each phase!
                    stageDepth = 0.40F;
                    currentTier = 1;
                }
                target = stageDepth * distFade;
            }
            // Anchor the storm eye between the boss and player so the storm wall stays framed at ANY render distance!
            double desiredX = Mth.lerp(0.35, stormBoss.getX(), playerPos.x);
            double desiredY = Math.min(stormBoss.getY(), playerPos.y);
            double desiredZ = Mth.lerp(0.35, stormBoss.getZ(), playerPos.z);
            if (!hasArenaCenter) {
                arenaX = desiredX;
                arenaY = desiredY;
                arenaZ = desiredZ;
                hasArenaCenter = true;
            } else {
                arenaX = Mth.lerp(0.06, arenaX, desiredX);
                arenaY = Mth.lerp(0.05, arenaY, desiredY);
                arenaZ = Mth.lerp(0.06, arenaZ, desiredZ);
            }
        }

        // Dramatic phase-shift lightning surge whenever the fog thickens to a higher phase!
        if (currentTier > lastStormTier && lastStormTier >= 0 && stormBoss != null && !stormBoss.isDeadOrDying()) {
            float wallR = effectiveWallRadius(client);
            RandomSource rand = level.random;
            double ang = rand.nextDouble() * Math.PI * 2.0;
            spawnSkyBolt(level, rand, ang, wallR * 0.80, false);
            spawnSkyBolt(level, rand, ang + 2.1, wallR * 0.82, true);
            lightningFlash = 0.95F;
        }
        if (currentTier >= 0) {
            lastStormTier = currentTier;
        } else if (stormBoss == null) {
            lastStormTier = -1;
        }

        if (intensity < target) {
            intensity = Math.min(target, intensity + 0.028F);
        } else if (intensity > target) {
            intensity = Math.max(target, intensity - 0.022F);
            if (intensity <= 0.005F) {
                hasArenaCenter = false;
                EMBERS.clear();
            }
        }

        if (intensity < 0.05F) {
            return;
        }

        RandomSource rand = level.random;
        if (EMBERS.isEmpty()) {
            for (int i = 0; i < EMBER_COUNT; i++) {
                EMBERS.add(EmberMote.spawnRandom(rand, playerPos));
            }
        }
        for (EmberMote m : EMBERS) {
            m.prevX = m.x;
            m.prevY = m.y;
            m.prevZ = m.z;
            double dx = m.x - arenaX;
            double dz = m.z - arenaZ;
            double len = Math.max(4.0, Math.hypot(dx, dz));
            double tangX = -dz / len;
            double tangZ = dx / len;
            m.x += tangX * m.windSpeed + m.driftX;
            m.y += m.riseSpeed;
            m.z += tangZ * m.windSpeed + m.driftZ;
            m.phase += m.flickerSpeed;
            if (m.y > playerPos.y + 19.0 || m.y < playerPos.y - 3.5
                    || Math.hypot(m.x - playerPos.x, m.z - playerPos.z) > 38.0) {
                m.respawn(rand, playerPos);
            }
        }

        if (stormBoss == null || intensity < 0.18F) {
            return;
        }

        // Sparse drifting storm ash flakes
        if ((level.getGameTime() % 3L) == 0L) {
            for (int i = 0; i < 2; i++) {
                double px = playerPos.x + (rand.nextDouble() - 0.5) * 36.0;
                double py = playerPos.y + 1.5 + rand.nextDouble() * 14.0;
                double pz = playerPos.z + (rand.nextDouble() - 0.5) * 36.0;
                level.addParticle(i == 0 ? ParticleTypes.WHITE_ASH : ParticleTypes.ASH,
                        px, py, pz, 0.04, -0.02, 0.02);
            }
        }

        // Crack organic branched pale-ivory/gold sky lightning right inside the storm wall!
        if (--nextBoltTicks <= 0) {
            nextBoltTicks = (int) Mth.lerp(intensity, 44.0F, 18.0F) + rand.nextInt(18);
            float wallR = effectiveWallRadius(client);
            double ang = rand.nextDouble() * Math.PI * 2.0;
            spawnSkyBolt(level, rand, ang, wallR * (0.76 + rand.nextDouble() * 0.16), false);
            if (rand.nextFloat() < 0.45F) {
                spawnSkyBolt(level, rand, ang + (rand.nextBoolean() ? 0.55 : -0.55) + (rand.nextDouble() - 0.5) * 0.35,
                        wallR * (0.80 + rand.nextDouble() * 0.14), true);
            }
        }
    }

    private static float effectiveWallRadius(Minecraft client) {
        float renderDist = client != null && client.gameRenderer != null
                ? client.gameRenderer.getRenderDistance()
                : 96.0F;
        // Dynamically fits well INSIDE the far clip plane even at 4-6 chunks render distance!
        return Mth.clamp(renderDist * 0.52F, 36.0F, 56.0F);
    }

    private static void spawnSkyBolt(ClientLevel level, RandomSource rand, double ang, double dist, boolean quiet) {
        double bx = arenaX + Math.cos(ang) * dist;
        double bz = arenaZ + Math.sin(ang) * dist;
        double by = arenaY + 2.0 + rand.nextDouble() * 10.0;
        float height = 30.0F + rand.nextFloat() * 18.0F;
        float halfW = 7.5F + rand.nextFloat() * 4.5F;
        float rollDeg = (rand.nextFloat() - 0.5F) * 26.0F;
        boolean mirror = rand.nextBoolean();
        if (BOLTS.size() >= 6) {
            BOLTS.removeFirst();
        }
        BOLTS.add(new SkyBolt(bx, by, bz, (float) ang, halfW, height, rollDeg, mirror, 11 + rand.nextInt(6)));
        if (!quiet) {
            lightningFlash = Math.min(1.0F, 0.50F + 0.45F * intensity);
            level.playLocalSound(bx, by + 14.0, bz, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER,
                    0.46F + 0.28F * intensity, 0.58F + rand.nextFloat() * 0.24F, false);
        }
    }

    public static void render(WorldRenderContext context) {
        float partialTick = context.tickCounter().getGameTimeDeltaPartialTick(false);
        float s = intensity(partialTick);
        if (s <= 0.01F || !hasArenaCenter) {
            return;
        }
        PoseStack pose = context.matrixStack();
        MultiBufferSource consumers = context.consumers();
        if (pose == null || consumers == null) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        float wallR = effectiveWallRadius(client);
        float mistR = wallR * 0.72F;
        Camera camera = context.camera();
        Vec3 cam = camera.getPosition();
        float time = Mth.lerp(partialTick, prevStormTime, stormTime);
        float flash = lightningFlash(partialTick);

        // Temporarily lift terrain fog distance ONLY while drawing the Farum Azula storm skybox cylinder, canopy,
        // and sky lightning bolts so they NEVER get washed out at low render distances — then restore exact fog!
        float prevFogStart = RenderSystem.getShaderFogStart();
        float prevFogEnd = RenderSystem.getShaderFogEnd();
        RenderSystem.setShaderFogStart(240.0F);
        RenderSystem.setShaderFogEnd(512.0F);
        try {
            // 1) Towering 360° Farum Azula Storm Cyclone Wall (with localized lightning-lit cloud banks!)
            renderStormWallCylinder(pose, consumers, cam, s, flash,
                    wallR, -6.0F, 52.0F, time * 0.015F, 2.0F, 0.92F, RT_STORM_CLOUDS, true);
            flush(consumers, RT_STORM_CLOUDS);

            // 2) Overhead Brooding Swirling Storm Cloud Canopy
            renderOverheadStormCanopy(pose, consumers, cam, s, time, flash, wallR);
            flush(consumers, RT_STORM_CLOUDS);

            // 3) Inner Counter-Drifting Billowing Ground Mist Band hugging the outer floor
            renderStormWallCylinder(pose, consumers, cam, s, flash,
                    mistR, -2.5F, 15.0F, -time * 0.022F, 3.0F, 0.74F, RT_GROUND_MIST, false);
            flush(consumers, RT_GROUND_MIST);

            // 4) Branched Pale-Ivory / Warm-Gold Forked Sky Lightning Bolts inside the storm wall
            if (!BOLTS.isEmpty()) {
                renderSkyBolts(pose, consumers, cam, partialTick, s);
                flush(consumers, RT_SKY_LIGHTNING);
            }
        } finally {
            RenderSystem.setShaderFogStart(prevFogStart);
            RenderSystem.setShaderFogEnd(prevFogEnd);
        }

        // 5) Crisp Fiery-Orange Floating Farum Azula Embers drifting across the foreground & midground!
        if (!EMBERS.isEmpty()) {
            renderFloatingEmbers(pose, consumers, camera, cam, partialTick, s);
            flush(consumers, RT_EMBER_MOTE);
        }
    }

    private static void flush(MultiBufferSource consumers, RenderType type) {
        if (consumers instanceof MultiBufferSource.BufferSource bufferSource) {
            bufferSource.endBatch(type);
        }
    }

    private static void renderStormWallCylinder(PoseStack pose, MultiBufferSource consumers, Vec3 cam,
                                                float s, float flash,
                                                float radius, float yBotOff, float yTopOff,
                                                float uScroll, float uRepeat, float alphaScale,
                                                RenderType rt, boolean reactToBolts) {
        VertexConsumer vc = consumers.getBuffer(rt);
        pose.pushPose();
        pose.translate((float) (arenaX - cam.x), (float) (arenaY - cam.y), (float) (arenaZ - cam.z));
        Matrix4f m = pose.last().pose();
        int baseAlpha = Mth.clamp((int) (s * alphaScale * 255.0F), 1, 255);

        for (int i = 0; i < CYLINDER_SEGMENTS; i++) {
            float a0 = TAU * i / CYLINDER_SEGMENTS;
            float a1 = TAU * (i + 1) / CYLINDER_SEGMENTS;
            float aMid = (a0 + a1) * 0.5F;
            float x0 = Mth.cos(a0) * radius;
            float z0 = Mth.sin(a0) * radius;
            float x1 = Mth.cos(a1) * radius;
            float z1 = Mth.sin(a1) * radius;
            float u0 = uScroll + (i / (float) CYLINDER_SEGMENTS) * uRepeat;
            float u1 = uScroll + ((i + 1) / (float) CYLINDER_SEGMENTS) * uRepeat;

            float localGlow = flash * 0.25F;
            if (reactToBolts && !BOLTS.isEmpty()) {
                for (SkyBolt b : BOLTS) {
                    float dAng = Math.abs(Mth.wrapDegrees((float) Math.toDegrees(aMid - b.angleRad)));
                    if (dAng < 40.0F) {
                        float proximity = 1.0F - dAng / 40.0F;
                        float life = 1.0F - Mth.clamp(b.age / (float) b.maxAge, 0.0F, 1.0F);
                        localGlow = Math.max(localGlow, proximity * proximity * life * 0.95F);
                    }
                }
            }
            int r = Mth.clamp((int) (210 + 45 * localGlow), 0, 255);
            int g = Mth.clamp((int) (200 + 50 * localGlow), 0, 255);
            int b = Mth.clamp((int) (178 + 56 * localGlow), 0, 255);
            emitQuad(vc, m,
                    x1, yTopOff, z1, u1, 0.0F,
                    x0, yTopOff, z0, u0, 0.0F,
                    x0, yBotOff, z0, u0, 1.0F,
                    x1, yBotOff, z1, u1, 1.0F, r, g, b, baseAlpha);
        }
        pose.popPose();
    }

    private static void renderOverheadStormCanopy(PoseStack pose, MultiBufferSource consumers, Vec3 cam,
                                                  float s, float time, float flash, float wallR) {
        VertexConsumer vc = consumers.getBuffer(RT_STORM_CLOUDS);
        pose.pushPose();
        pose.translate((float) (arenaX - cam.x), (float) (arenaY + 46.0 - cam.y), (float) (arenaZ - cam.z));
        pose.mulPose(Axis.YP.rotationDegrees(time * 2.4F));
        Matrix4f m = pose.last().pose();
        int r = Mth.clamp((int) (192 + 60 * flash), 0, 255);
        int g = Mth.clamp((int) (182 + 58 * flash), 0, 255);
        int b = Mth.clamp((int) (160 + 52 * flash), 0, 255);
        int alpha = Mth.clamp((int) (s * 212.0F), 1, 255);
        float innerR = 10.0F;
        float outerR = wallR * 1.25F;
        for (int i = 0; i < CYLINDER_SEGMENTS; i++) {
            float a0 = TAU * i / CYLINDER_SEGMENTS;
            float a1 = TAU * (i + 1) / CYLINDER_SEGMENTS;
            float u0 = (i / (float) CYLINDER_SEGMENTS) * 2.0F;
            float u1 = ((i + 1) / (float) CYLINDER_SEGMENTS) * 2.0F;
            float ix0 = Mth.cos(a0) * innerR, iz0 = Mth.sin(a0) * innerR;
            float ix1 = Mth.cos(a1) * innerR, iz1 = Mth.sin(a1) * innerR;
            float ox0 = Mth.cos(a0) * outerR, oz0 = Mth.sin(a0) * outerR;
            float ox1 = Mth.cos(a1) * outerR, oz1 = Mth.sin(a1) * outerR;
            emitQuad(vc, m,
                    ix0, 8.0F, iz0, u0, 0.14F,
                    ix1, 8.0F, iz1, u1, 0.14F,
                    ox1, -5.0F, oz1, u1, 0.86F,
                    ox0, -5.0F, oz0, u0, 0.86F, r, g, b, alpha);
        }
        pose.popPose();
    }

    private static void renderSkyBolts(PoseStack pose, MultiBufferSource consumers, Vec3 cam,
                                       float partialTick, float s) {
        VertexConsumer vc = consumers.getBuffer(RT_SKY_LIGHTNING);
        for (SkyBolt b : BOLTS) {
            float t = Mth.clamp((b.age + partialTick) / b.maxAge, 0.0F, 1.0F);
            float flicker = t < 0.16F ? 1.0F
                    : (t < 0.30F ? 0.55F : (t < 0.44F ? 0.96F : (1.0F - (t - 0.44F) / 0.56F)));
            int alpha = Mth.clamp((int) (flicker * s * 250.0F), 1, 255);
            double dx = cam.x - b.x;
            double dz = cam.z - b.z;
            float faceYaw = (float) Math.toDegrees(Math.atan2(dx, dz));
            float u0 = b.mirror ? 1.0F : 0.0F;
            float u1 = b.mirror ? 0.0F : 1.0F;

            pose.pushPose();
            pose.translate((float) (b.x - cam.x), (float) (b.y - cam.y), (float) (b.z - cam.z));
            pose.mulPose(Axis.YP.rotationDegrees(faceYaw));
            pose.mulPose(Axis.ZP.rotationDegrees(b.rollDeg));
            Matrix4f m = pose.last().pose();
            emitQuad(vc, m,
                    -b.halfW, b.height, 0.0F, u0, 0.0F,
                    b.halfW, b.height, 0.0F, u1, 0.0F,
                    b.halfW, 0.0F, 0.0F, u1, 1.0F,
                    -b.halfW, 0.0F, 0.0F, u0, 1.0F, 255, 246, 218, alpha);
            pose.popPose();
        }
    }

    private static void renderFloatingEmbers(PoseStack pose, MultiBufferSource consumers, Camera camera,
                                             Vec3 cam, float partialTick, float s) {
        VertexConsumer vc = consumers.getBuffer(RT_EMBER_MOTE);
        Quaternionf camRot = camera.rotation();
        for (EmberMote e : EMBERS) {
            double ex = Mth.lerp(partialTick, e.prevX, e.x);
            double ey = Mth.lerp(partialTick, e.prevY, e.y);
            double ez = Mth.lerp(partialTick, e.prevZ, e.z);
            float pulse = 0.65F + 0.35F * Mth.sin(e.phase + partialTick * e.flickerSpeed);
            int alpha = Mth.clamp((int) (s * pulse * 240.0F), 1, 255);
            float sz = e.size * (0.85F + 0.25F * pulse);

            pose.pushPose();
            pose.translate((float) (ex - cam.x), (float) (ey - cam.y), (float) (ez - cam.z));
            pose.mulPose(camRot);
            Matrix4f m = pose.last().pose();
            emitQuad(vc, m,
                    -sz, sz, 0.0F, 0.0F, 0.0F,
                    sz, sz, 0.0F, 1.0F, 0.0F,
                    sz, -sz, 0.0F, 1.0F, 1.0F,
                    -sz, -sz, 0.0F, 0.0F, 1.0F, 255, 165, 76, alpha);
            pose.popPose();
        }
    }

    private static void emitQuad(VertexConsumer vc, Matrix4f m,
                                 float x0, float y0, float z0, float u0, float v0,
                                 float x1, float y1, float z1, float u1, float v1,
                                 float x2, float y2, float z2, float u2, float v2,
                                 float x3, float y3, float z3, float u3, float v3,
                                 int r, int g, int b, int a) {
        vc.addVertex(m, x0, y0, z0).setColor(r, g, b, a).setUv(u0, v0).setLight(LightTexture.FULL_BRIGHT);
        vc.addVertex(m, x1, y1, z1).setColor(r, g, b, a).setUv(u1, v1).setLight(LightTexture.FULL_BRIGHT);
        vc.addVertex(m, x2, y2, z2).setColor(r, g, b, a).setUv(u2, v2).setLight(LightTexture.FULL_BRIGHT);
        vc.addVertex(m, x3, y3, z3).setColor(r, g, b, a).setUv(u3, v3).setLight(LightTexture.FULL_BRIGHT);
    }

    private static final class SkyBolt {
        final double x;
        final double y;
        final double z;
        final float angleRad;
        final float halfW;
        final float height;
        final float rollDeg;
        final boolean mirror;
        final int maxAge;
        int age;

        SkyBolt(double x, double y, double z, float angleRad, float halfW, float height,
                float rollDeg, boolean mirror, int maxAge) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.angleRad = angleRad;
            this.halfW = halfW;
            this.height = height;
            this.rollDeg = rollDeg;
            this.mirror = mirror;
            this.maxAge = maxAge;
        }
    }

    private static final class EmberMote {
        double x, y, z;
        double prevX, prevY, prevZ;
        double windSpeed, riseSpeed, driftX, driftZ;
        float size, phase, flickerSpeed;

        static EmberMote spawnRandom(RandomSource rand, Vec3 center) {
            EmberMote m = new EmberMote();
            m.respawn(rand, center);
            m.y = center.y + rand.nextDouble() * 16.0;
            m.prevY = m.y;
            return m;
        }

        void respawn(RandomSource rand, Vec3 center) {
            double ang = rand.nextDouble() * Math.PI * 2.0;
            double dist = 4.0 + rand.nextDouble() * 32.0;
            this.x = center.x + Math.cos(ang) * dist;
            this.z = center.z + Math.sin(ang) * dist;
            this.y = center.y - 1.0 + rand.nextDouble() * 4.5;
            this.prevX = this.x;
            this.prevY = this.y;
            this.prevZ = this.z;
            this.windSpeed = 0.03 + rand.nextDouble() * 0.05;
            this.riseSpeed = 0.025 + rand.nextDouble() * 0.045;
            this.driftX = (rand.nextDouble() - 0.5) * 0.02;
            this.driftZ = (rand.nextDouble() - 0.5) * 0.02;
            this.size = 0.085F + rand.nextFloat() * 0.115F;
            this.phase = rand.nextFloat() * TAU;
            this.flickerSpeed = 0.14F + rand.nextFloat() * 0.18F;
        }
    }
}
