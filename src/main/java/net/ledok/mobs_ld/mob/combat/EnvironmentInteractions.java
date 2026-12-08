package net.ledok.mobs_ld.mob.combat;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

/**
 * Purely read-only, non-griefing environmental interactions for mob attacks.
 *
 * <p>NEVER calls {@code setBlock}, {@code destroyBlock}, or explosions — every interaction only inspects surrounding
 * terrain, water, snow, and walls to produce authentic vanilla-Minecraft block dust, water steam/frost/splash bursts,
 * wall-crash rubble/sounds, and wall-slam reactions.
 */
public final class EnvironmentInteractions {
    private static final ResourceLocation KRAMPUS_FROST = ResourceLocation.fromNamespaceAndPath("mobs_ld", "krampus_frost");
    private static final ResourceLocation STORM_LIGHTNING = ResourceLocation.fromNamespaceAndPath("mobs_ld", "storm_lightning");
    private static final ResourceLocation FRENZIED_FLAME = ResourceLocation.fromNamespaceAndPath("mobs_ld", "frenzied_flame");
    private static final ResourceLocation EMBER_BLIGHT = ResourceLocation.fromNamespaceAndPath("mobs_ld", "ember_blight");
    private static final ResourceLocation CATACLYSM_MAGMA = ResourceLocation.fromNamespaceAndPath("mobs_ld", "cataclysm_magma");

    private EnvironmentInteractions() {
    }

    /**
     * Kicks up authentic vanilla block-dust debris matching the real ground block under an impact zone, or water
     * steam / frost mist / splash if the attack hits water. Never modifies any block.
     */
    public static void onGroundImpact(ServerLevel level, Vec3 origin, double radius, ResourceLocation damageType,
                                      double igniteSeconds) {
        if (level == null || origin == null) {
            return;
        }
        BlockPos surfacePos = BlockPos.containing(origin.x, origin.y - 0.15, origin.z);
        BlockState state = level.getBlockState(surfacePos);
        FluidState fluid = level.getFluidState(surfacePos);
        if (fluid.isEmpty()) {
            fluid = level.getFluidState(surfacePos.above());
        }

        boolean isFrost = KRAMPUS_FROST.equals(damageType);
        boolean isStorm = STORM_LIGHTNING.equals(damageType);
        boolean isFire = igniteSeconds > 0.0 || FRENZIED_FLAME.equals(damageType) || EMBER_BLIGHT.equals(damageType)
                || CATACLYSM_MAGMA.equals(damageType);
        double spread = Mth.clamp(radius * 0.45, 0.3, 2.4);
        int count = Mth.clamp((int) Math.round(6 + radius * 3.0), 6, 22);

        if (!fluid.isEmpty()) {
            if (isFrost) {
                level.sendParticles(ParticleTypes.SNOWFLAKE, origin.x, origin.y + 0.25, origin.z,
                        count, spread, 0.25, spread, 0.06);
                level.sendParticles(ParticleTypes.SPLASH, origin.x, origin.y + 0.15, origin.z,
                        count / 2, spread, 0.15, spread, 0.08);
                level.playSound(null, origin.x, origin.y, origin.z, SoundEvents.GLASS_PLACE, SoundSource.HOSTILE,
                        0.75F, 1.35F);
            } else if (isFire) {
                level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, origin.x, origin.y + 0.3, origin.z,
                        Math.max(4, count / 2), spread * 0.8, 0.25, spread * 0.8, 0.04);
                level.sendParticles(ParticleTypes.CLOUD, origin.x, origin.y + 0.2, origin.z,
                        Math.max(4, count / 2), spread * 0.7, 0.15, spread * 0.7, 0.05);
                level.playSound(null, origin.x, origin.y, origin.z, SoundEvents.FIRE_EXTINGUISH, SoundSource.HOSTILE,
                        0.7F, 1.15F);
            } else if (isStorm) {
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, origin.x, origin.y + 0.3, origin.z,
                        count, spread, 0.35, spread, 0.14);
                level.sendParticles(ParticleTypes.SPLASH, origin.x, origin.y + 0.2, origin.z,
                        count, spread, 0.25, spread, 0.12);
            } else {
                level.sendParticles(ParticleTypes.SPLASH, origin.x, origin.y + 0.2, origin.z,
                        count, spread, 0.2, spread, 0.1);
            }
            return;
        }

        if (!state.isAir() && !state.getCollisionShape(level, surfacePos).isEmpty()) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state),
                    origin.x, origin.y + 0.15, origin.z, count, spread, 0.18, spread, 0.16);
            if (state.is(BlockTags.SNOW) || state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.POWDER_SNOW)) {
                level.sendParticles(ParticleTypes.SNOWFLAKE, origin.x, origin.y + 0.25, origin.z,
                        Math.max(4, count / 2), spread, 0.22, spread, 0.05);
            }
        }
    }

    /**
     * When a dashing mob crashes into a solid wall, sample the real wall block and spray matching block-debris
     * particles plus its authentic vanilla break/hit sound — without breaking the wall.
     */
    public static void onWallCrash(ServerLevel level, Mob mob, Vec3 forward, double halfDepth, double laneWidth,
                                   boolean staggered) {
        if (level == null || mob == null) {
            return;
        }
        double probeDist = halfDepth + 0.65;
        double wx = mob.getX() + forward.x * probeDist;
        double wy = mob.getY() + Math.max(0.5, mob.getBbHeight() * 0.45);
        double wz = mob.getZ() + forward.z * probeDist;
        BlockPos wallPos = BlockPos.containing(wx, wy, wz);
        BlockState wall = level.getBlockState(wallPos);
        if (wall.isAir() || wall.getCollisionShape(level, wallPos).isEmpty()) {
            wallPos = BlockPos.containing(wx, mob.getY() + 0.4, wz);
            wall = level.getBlockState(wallPos);
        }
        if (wall.isAir()) {
            return;
        }
        int particles = staggered ? 28 : 14;
        double spread = Math.max(0.35, laneWidth / 3.2);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, wall),
                mob.getX() + forward.x * halfDepth, wy, mob.getZ() + forward.z * halfDepth,
                particles, spread, mob.getBbHeight() * 0.28, spread, 0.18);
        var soundType = wall.getSoundType();
        level.playSound(null, mob.getX(), mob.getY(), mob.getZ(),
                staggered ? soundType.getBreakSound() : soundType.getHitSound(),
                SoundSource.HOSTILE, staggered ? 1.4F : 0.9F, staggered ? 0.78F : 0.95F);
    }

    /**
     * When heavy knockback shoves a victim into a solid wall right behind them, burst wall-matched debris particles,
     * play the wall block's hit sound, and apply a brief 1s wall-bonk slowness. Never breaks any block.
     */
    public static void onKnockbackWallSlam(ServerLevel level, LivingEntity victim, double pushX, double pushZ,
                                           double knockback) {
        if (level == null || victim == null || knockback < 0.55) {
            return;
        }
        double len = Math.hypot(pushX, pushZ);
        if (len < 1.0e-4) {
            return;
        }
        double nx = pushX / len;
        double nz = pushZ / len;
        double probeDist = victim.getBbWidth() * 0.5 + 1.1;
        double wx = victim.getX() + nx * probeDist;
        double wy = victim.getY() + victim.getBbHeight() * 0.5;
        double wz = victim.getZ() + nz * probeDist;
        BlockPos wallPos = BlockPos.containing(wx, wy, wz);
        BlockState wall = level.getBlockState(wallPos);
        if (wall.isAir() || wall.getCollisionShape(level, wallPos).isEmpty()) {
            return;
        }
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, wall),
                victim.getX() + nx * 0.5, wy, victim.getZ() + nz * 0.5,
                14, 0.35, 0.35, 0.35, 0.16);
        level.playSound(null, victim.getX(), victim.getY(), victim.getZ(),
                wall.getSoundType().getHitSound(), SoundSource.HOSTILE, 1.0F, 0.82F);
        victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 20, 0, false, true, true));
    }

    /**
     * Pure vanilla environmental reactions when an elemental hit connects with a victim standing in water, rain,
     * or snow/ice (e.g., frost chills wet targets with vanilla freeze ticks, fire steams in water, storm sparks).
     */
    public static void onElementalTargetReaction(ServerLevel level, LivingEntity victim, ResourceLocation damageType,
                                                 double igniteSeconds) {
        if (level == null || victim == null) {
            return;
        }
        boolean wet = victim.isInWaterOrRain();
        BlockPos feetPos = BlockPos.containing(victim.getX(), victim.getY() - 0.15, victim.getZ());
        BlockState underfoot = level.getBlockState(feetPos);
        boolean onSnowOrIce = underfoot.is(BlockTags.SNOW) || underfoot.is(BlockTags.ICE)
                || underfoot.is(Blocks.SNOW_BLOCK) || underfoot.is(Blocks.POWDER_SNOW);

        if (KRAMPUS_FROST.equals(damageType)) {
            int bonusFreeze = wet ? 75 : (onSnowOrIce ? 45 : 25);
            int maxFreeze = victim.getTicksRequiredToFreeze() + 40;
            victim.setTicksFrozen(Math.min(maxFreeze, victim.getTicksFrozen() + bonusFreeze));
            if (wet) {
                level.sendParticles(ParticleTypes.SNOWFLAKE, victim.getX(), victim.getY() + 0.9, victim.getZ(),
                        12, 0.45, 0.45, 0.45, 0.05);
                level.playSound(null, victim.getX(), victim.getY(), victim.getZ(),
                        SoundEvents.PLAYER_HURT_FREEZE, SoundSource.HOSTILE, 0.8F, 1.15F);
            }
        } else if (STORM_LIGHTNING.equals(damageType) && wet) {
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, victim.getX(), victim.getY() + 0.9, victim.getZ(),
                    14, 0.5, 0.5, 0.5, 0.16);
            level.sendParticles(ParticleTypes.SPLASH, victim.getX(), victim.getY() + 0.5, victim.getZ(),
                    10, 0.4, 0.3, 0.4, 0.1);
        } else if ((igniteSeconds > 0.0 || FRENZIED_FLAME.equals(damageType) || EMBER_BLIGHT.equals(damageType)
                || CATACLYSM_MAGMA.equals(damageType)) && wet) {
            level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, victim.getX(), victim.getY() + 0.9, victim.getZ(),
                    8, 0.35, 0.35, 0.35, 0.04);
            level.playSound(null, victim.getX(), victim.getY(), victim.getZ(),
                    SoundEvents.FIRE_EXTINGUISH, SoundSource.HOSTILE, 0.65F, 1.25F);
        }
    }
}
