package net.ledok.mobs_ld.mob.combat;

import com.mojang.logging.LogUtils;
import net.ledok.mobs_ld.effect.BossStatusEffect;
import net.ledok.mobs_ld.mixin.AreaEffectCloudAccessor;
import net.ledok.mobs_ld.mob.behaviour.event.CloudEvent;
import net.ledok.mobs_ld.mob.behaviour.event.CloudSpec;
import net.ledok.mobs_ld.mob.behaviour.event.HitSpec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Spawns the clouds of {@link CloudSpec} (vanilla {@link AreaEffectCloud}s: vanilla look, growth and effect cadence,
 * owned by the mob, touching only players' side) and deals their {@code damage}: engine-side, from the server's world
 * tick, so it is amount x R credited to the owner (kill credit, threat, the damage audit, DD Loot Stage's dealer
 * scaling). A cloud deals nothing more once it or its owner is gone; nothing is saved, so a cloud reloaded from disk
 * only keeps its effects until it runs out.
 */
public final class Clouds {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** How far below an impact the floor is looked for. */
    private static final int FLOOR_SCAN = 8;
    private static final List<Damaging> DAMAGING = new ArrayList<>();
    private static final Set<ResourceLocation> UNKNOWN_TYPES = new HashSet<>();

    private Clouds() {
    }

    /**
     * A cloud of {@code spec} owned by {@code owner}, at {@code point} (on the floor under it with {@code onFloor}:
     * scanned from 2 blocks above, at most {@value #FLOOR_SCAN} down; the point itself over the void).
     */
    public static AreaEffectCloud spawn(Mob owner, Vec3 point, CloudSpec spec, boolean onFloor) {
        ServerLevel level = (ServerLevel) owner.level();
        Vec3 at = onFloor ? groundBelow(level, point, 2, FLOOR_SCAN).orElse(point) : point;
        AreaEffectCloud cloud = new AreaEffectCloud(level, at.x, at.y, at.z);
        cloud.setOwner(owner);
        cloud.setRadius((float) spec.radius());
        cloud.setDuration(spec.durationTicks());
        cloud.setWaitTime(0);
        if (spec.grow() != 0.0) {
            cloud.setRadiusPerTick((float) spec.grow());
        }
        spec.reapply().ifPresent(seconds -> ((AreaEffectCloudAccessor) cloud).mobs_ld$setReapplicationDelay(spec.reapplyTicks()));
        cloud.addTag(CloudEvent.HOSTILE_TAG);
        boolean particleSet = false;
        if (spec.particle().isPresent()) {
            cloud.setParticle(spec.particle().get());
            particleSet = true;
        }
        for (HitSpec.EffectSpec effect : spec.effects()) {
            Optional<MobEffectInstance> instance = effect.instance();
            instance.ifPresent(cloud::addEffect);
            if (!particleSet && instance.isPresent() && instance.get().getEffect().value() instanceof BossStatusEffect boss) {
                cloud.setParticle(boss.cloudParticle());
                particleSet = true;
            }
        }
        level.addFreshEntity(cloud);
        if (spec.damage() > 0.0) {
            float amount = (float) (spec.damage() * HitSpec.damageScale(owner));
            DAMAGING.add(new Damaging(cloud, owner, amount, spec.damageType(), spec.reapplyTicks()));
        }
        return cloud;
    }

    /** From the end of each world tick: every damage cloud in {@code level} hurts the enemies inside it that are due. */
    public static void tick(ServerLevel level) {
        if (DAMAGING.isEmpty()) {
            return;
        }
        long now = level.getGameTime();
        for (Iterator<Damaging> it = DAMAGING.iterator(); it.hasNext(); ) {
            Damaging entry = it.next();
            if (entry.cloud.level() != level) {
                continue;
            }
            if (entry.cloud.isRemoved() || entry.owner.isRemoved() || !entry.owner.isAlive()) {
                it.remove();
                continue;
            }
            float radius = entry.cloud.getRadius();
            if (radius <= 0.0F) {
                continue;
            }
            entry.lastHit.values().removeIf(at -> now - at >= entry.reapplyTicks);
            for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class, entry.cloud.getBoundingBox(),
                    candidate -> CombatTargets.isEnemy(entry.owner, candidate))) {
                double dx = victim.getX() - entry.cloud.getX();
                double dz = victim.getZ() - entry.cloud.getZ();
                if (dx * dx + dz * dz > radius * radius || entry.lastHit.containsKey(victim.getUUID())) {
                    continue;
                }
                entry.lastHit.put(victim.getUUID(), now);
                boolean landed = victim.hurt(entry.source(level), entry.amount);
                if (CombatHost.of(entry.owner) instanceof MobCombat combat) {
                    combat.trace(String.format("cloud %s %s for %.1f", landed ? "hit" : "was blocked by",
                            victim.getName().getString(), entry.amount));
                }
            }
        }
    }

    /** Server stopped: forget everything (the clouds themselves went with their levels). */
    public static void clear() {
        DAMAGING.clear();
    }

    /**
     * The first floor under a point, as {@link AbilityRun#groundBelow(Vec3, int)} but for any level and scan depth:
     * scanned block by block from {@code fromAbove} blocks above it down {@code scan} blocks; the surface of a fluid
     * counts. Empty over the void or a deeper drop.
     */
    public static Optional<Vec3> groundBelow(ServerLevel level, Vec3 point, int fromAbove, int scan) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(Mth.floor(point.x), 0, Mth.floor(point.z));
        int top = Mth.floor(point.y) + fromAbove;
        int bottom = Math.max(level.getMinBuildHeight(), top - scan);
        boolean fluidAbove = !level.getFluidState(cursor.setY(top + 1)).isEmpty();
        for (int y = top; y >= bottom; y--) {
            cursor.setY(y);
            double surface = Double.NEGATIVE_INFINITY;
            VoxelShape collision = level.getBlockState(cursor).getCollisionShape(level, cursor);
            if (!collision.isEmpty()) {
                surface = y + collision.max(Direction.Axis.Y);
            }
            FluidState fluid = level.getFluidState(cursor);
            if (!fluid.isEmpty() && !fluidAbove) {
                double fluidTop = y + fluid.getHeight(level, cursor);
                if (fluidTop <= point.y + 1.0e-3) {
                    surface = Math.max(surface, fluidTop);
                }
            }
            if (surface > Double.NEGATIVE_INFINITY) {
                return Optional.of(new Vec3(point.x, surface, point.z));
            }
            fluidAbove = !fluid.isEmpty();
        }
        return Optional.empty();
    }

    private static final class Damaging {
        private final AreaEffectCloud cloud;
        private final Mob owner;
        private final float amount;
        private final Optional<ResourceLocation> damageType;
        private final int reapplyTicks;
        private final Map<UUID, Long> lastHit = new HashMap<>();

        Damaging(AreaEffectCloud cloud, Mob owner, float amount, Optional<ResourceLocation> damageType, int reapplyTicks) {
            this.cloud = cloud;
            this.owner = owner;
            this.amount = amount;
            this.damageType = damageType;
            this.reapplyTicks = reapplyTicks;
        }

        /** {@code damage_type} by the cloud, caused by its owner; else instant damage's indirect magic. */
        DamageSource source(ServerLevel level) {
            if (damageType.isPresent()) {
                Optional<Holder.Reference<DamageType>> type = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                        .getHolder(ResourceKey.create(Registries.DAMAGE_TYPE, damageType.get()));
                if (type.isPresent()) {
                    return new DamageSource(type.get(), cloud, owner);
                }
                synchronized (UNKNOWN_TYPES) {
                    if (UNKNOWN_TYPES.add(damageType.get())) {
                        LOGGER.warn("A cloud uses unknown damage type {}; dealing indirect magic instead", damageType.get());
                    }
                }
            }
            return level.damageSources().indirectMagic(cloud, owner);
        }
    }
}
