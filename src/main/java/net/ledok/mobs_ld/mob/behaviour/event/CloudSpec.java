package net.ledok.mobs_ld.mob.behaviour.event;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Optional;

/**
 * A lingering area-effect cloud: the body of a {@code cloud} event, a {@code homing} shot's impact cloud and the Ender
 * Dragon's {@code breath} hook. Every field added after the first {@code cloud} events is optional and off, so older
 * files make the same cloud as before.
 *
 * @param radius     starting radius, blocks
 * @param duration   seconds it lasts
 * @param effects    effects it puts on players (and their summons) inside it, at vanilla's cadence or {@code reapply}
 * @param grow       blocks its radius changes per tick (negative shrinks; a cloud that shrinks to nothing ends)
 * @param reapply    seconds between two applications to the same victim (effects and damage); empty = vanilla's 1 s
 * @param damage     raw damage per application at level 0 / Normal, times the owner's R (as {@code hit.amount}),
 *                   credited to the owner; 0 = none
 * @param damageType damage type of that damage; empty = {@code minecraft:indirect_magic} (an instant-damage cloud)
 * @param particle   a simple particle type it shows (e.g. {@code minecraft:dragon_breath}); empty = as before (the
 *                   effects' colour, or a boss effect's own particle)
 */
public record CloudSpec(double radius, double duration, List<HitSpec.EffectSpec> effects, double grow,
                        Optional<Double> reapply, double damage, Optional<ResourceLocation> damageType,
                        Optional<SimpleParticleType> particle) {
    /**
     * The fields as they sit in a {@code cloud} event. {@code effects} became optional (an empty list) once damage
     * clouds existed; files that list them read the same.
     */
    public static final MapCodec<CloudSpec> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.doubleRange(0.0, 64.0).fieldOf("radius").forGetter(CloudSpec::radius),
            Codec.doubleRange(0.0, 3600.0).fieldOf("duration").forGetter(CloudSpec::duration),
            HitSpec.EffectSpec.CODEC.listOf().optionalFieldOf("effects", List.of()).forGetter(CloudSpec::effects),
            Codec.doubleRange(-1.0, 1.0).optionalFieldOf("grow", 0.0).forGetter(CloudSpec::grow),
            Codec.doubleRange(0.05, 60.0).optionalFieldOf("reapply").forGetter(CloudSpec::reapply),
            Codec.doubleRange(0.0, 1.0e6).optionalFieldOf("damage", 0.0).forGetter(CloudSpec::damage),
            ResourceLocation.CODEC.optionalFieldOf("damage_type").forGetter(CloudSpec::damageType),
            FxEvent.Particles.TYPE.optionalFieldOf("particle").forGetter(CloudSpec::particle)
    ).apply(i, CloudSpec::new));
    public static final Codec<CloudSpec> CODEC = MAP_CODEC.codec();

    /** Ticks between applications to one victim (vanilla's 20 without {@code reapply}). */
    public int reapplyTicks() {
        return reapply.map(seconds -> Math.max(1, (int) Math.round(seconds * 20.0))).orElse(20);
    }

    /** Lifetime in ticks. */
    public int durationTicks() {
        return (int) Math.round(duration * 20.0);
    }
}
