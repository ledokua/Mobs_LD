package net.ledok.mobs_ld.mob.behaviour.event;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.mobs_ld.mob.combat.AbilityRun;
import net.ledok.mobs_ld.mob.combat.Clouds;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Leaves a lingering area-effect cloud (like a lingering potion) on the floor under the mob or where its aim target
 * stood: radius, duration and effects, and optionally growth, the reapply interval, damage (amount x R, credited to the
 * mob) and its particle (see {@link CloudSpec}). It only affects players and their summons (see
 * {@code AreaEffectCloudMixin}), never the mob's own side.
 */
public record CloudEvent(double at, Origin origin, CloudSpec cloud) implements AbilityEvent.Instant {
    /** Entity tag marking a cloud that must only touch players' side. */
    public static final String HOSTILE_TAG = "mobs_ld_hostile";

    public static final MapCodec<CloudEvent> CODEC = RecordCodecBuilder.<CloudEvent>mapCodec(i -> i.group(
            Codec.DOUBLE.fieldOf("at").forGetter(CloudEvent::at),
            Origin.CODEC.optionalFieldOf("origin", Origin.SELF).forGetter(CloudEvent::origin),
            CloudSpec.MAP_CODEC.forGetter(CloudEvent::cloud)
    ).apply(i, CloudEvent::new)).validate(event -> event.origin() == Origin.EACH_FIGHTER
            ? DataResult.error(() -> "A cloud's origin is self or target (each_fighter is for hits)")
            : DataResult.success(event));

    public double radius() {
        return cloud.radius();
    }

    public double duration() {
        return cloud.duration();
    }

    public List<HitSpec.EffectSpec> effects() {
        return cloud.effects();
    }

    @Override
    public String type() {
        return "cloud";
    }

    @Override
    public void fire(AbilityRun run) {
        Vec3 at = run.groundAt(origin == Origin.TARGET ? run.aimPosition() : run.mob().position());
        Clouds.spawn(run.mob(), at, cloud, false);
    }
}
