package net.ledok.mobs_ld.mob.behaviour.event;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.mobs_ld.mob.combat.AbilityRun;
import net.ledok.mobs_ld.mob.combat.Fighters;
import net.ledok.mobs_ld.mob.combat.HomingShots;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;

import java.util.Optional;

/**
 * Fires {@code count} projectiles that the engine steers every tick toward a target (see {@link HomingShots}):
 * vanilla projectile entities (a dragon fireball, a small or large fireball, a wither skull, any projectile id;
 * a shulker bullet homes by its own vanilla rules) or a server-drawn {@code orb} (no entity, only its {@code trail}
 * particles). Each is owned by the mob (kill credit, threat, the damage audit) and removed when the mob dies or is
 * unloaded. It hits on contact, or within {@code hit_radius}, deals {@code hit} (amount x R) and runs its
 * {@code impact}; vanilla's own impact (a dragon fireball's breath cloud, a fireball's fire or blast) never happens.
 *
 * @param entity    projectile entity id, or {@code orb}
 * @param target    {@code aim} (the ability's aim) or {@code nearest} (the enemy nearest the mob when it fires); a
 *                  shot whose target dies or leaves turns to the enemy nearest the mob
 * @param aimPoint  where on the target it steers: {@code body} (the middle) or {@code feet}
 * @param speed     blocks per tick: a number, or a ramp {@code {start, step, max}} (step per tick)
 * @param turn      degrees per tick it may turn; empty = it always flies straight at the target
 * @param lifetime  seconds before it {@code expire}s
 * @param count     shots, as a summon's count ({@code 3} or {@code {"min", "max", "per_extra_player", ...}})
 * @param interval  seconds between two shots (the first fires at {@code at})
 * @param hitRadius blocks around the shot within which an enemy is hit; 0 = only by touching it
 * @param hit       what an enemy it hits takes ({@code amount} x R; knockback is vanilla's hurt push)
 * @param impact    what happens where it ends: a cloud, a burst (explosion puff and bang, nothing broken)
 * @param expire    at the end of its lifetime: {@code pop} (a puff, nothing else) or {@code impact} (its impact there)
 * @param trail     a simple particle drawn on its path every tick (an orb needs one to be seen)
 * @param sound     played at the muzzle for each shot
 */
public record HomingEvent(double at, String entity, HomingTarget target, AimPoint aimPoint, Speed speed,
                          Optional<Double> turn, double lifetime, SummonEvent.Count count, double interval,
                          double hitRadius, Optional<HitSpec> hit, Optional<Impact> impact, Expire expire,
                          Optional<SimpleParticleType> trail, Optional<ResourceLocation> sound) implements AbilityEvent.Instant {
    /** The {@code entity} that is no entity: a point the server moves and draws. */
    public static final String ORB = "orb";

    public static final MapCodec<HomingEvent> CODEC = RecordCodecBuilder.<HomingEvent>mapCodec(i -> i.group(
            Codec.DOUBLE.fieldOf("at").forGetter(HomingEvent::at),
            Codec.STRING.fieldOf("entity").forGetter(HomingEvent::entity),
            HomingTarget.CODEC.optionalFieldOf("target", HomingTarget.AIM).forGetter(HomingEvent::target),
            AimPoint.CODEC.optionalFieldOf("aim_point", AimPoint.BODY).forGetter(HomingEvent::aimPoint),
            Speed.CODEC.fieldOf("speed").forGetter(HomingEvent::speed),
            Codec.doubleRange(0.0, 180.0).optionalFieldOf("turn").forGetter(HomingEvent::turn),
            Codec.doubleRange(0.05, 120.0).optionalFieldOf("lifetime", 10.0).forGetter(HomingEvent::lifetime),
            SummonEvent.Count.CODEC.optionalFieldOf("count", SummonEvent.Count.of(1)).forGetter(HomingEvent::count),
            Codec.doubleRange(0.0, 60.0).optionalFieldOf("interval", 0.0).forGetter(HomingEvent::interval),
            Codec.doubleRange(0.0, 16.0).optionalFieldOf("hit_radius", 0.0).forGetter(HomingEvent::hitRadius),
            HitSpec.CODEC.optionalFieldOf("hit").forGetter(HomingEvent::hit),
            Impact.CODEC.optionalFieldOf("impact").forGetter(HomingEvent::impact),
            Expire.CODEC.optionalFieldOf("expire", Expire.POP).forGetter(HomingEvent::expire),
            FxEvent.Particles.TYPE.optionalFieldOf("trail").forGetter(HomingEvent::trail),
            ResourceLocation.CODEC.optionalFieldOf("sound").forGetter(HomingEvent::sound)
    ).apply(i, HomingEvent::new)).validate(HomingEvent::validate);

    private static DataResult<HomingEvent> validate(HomingEvent event) {
        if (!event.entity.equals(ORB) && ResourceLocation.tryParse(event.entity) == null) {
            return DataResult.error(() -> "A homing event's entity '" + event.entity + "' is no entity id (or 'orb')");
        }
        if (event.entity.equals(ORB) && event.trail.isEmpty()) {
            // An orb is drawn only by its trail: without one it is invisible damage (audit L16).
            return DataResult.error(() -> "A homing 'orb' needs a \"trail\" particle, or nobody can see it coming");
        }
        return DataResult.success(event);
    }

    @Override
    public String type() {
        return "homing";
    }

    /** The projectile entity id; empty for an orb. */
    public Optional<ResourceLocation> entityId() {
        return entity.equals(ORB) ? Optional.empty() : Optional.ofNullable(ResourceLocation.tryParse(entity));
    }

    /** Lifetime in ticks (at least 1). */
    public int lifetimeTicks() {
        return Math.max(1, (int) Math.round(lifetime * 20.0));
    }

    @Override
    public void fire(AbilityRun run) {
        int fighters = Fighters.of(run.mob()).size();
        int shots = count.roll(fighters, bound -> run.mob().getRandom().nextInt(bound));
        HomingShots.fire(run.mob(), run.combat(), run.name(), this, run.aim(), shots);
    }

    /** Whom the shots go after. */
    public enum HomingTarget implements StringRepresentable {
        AIM("aim"),
        NEAREST("nearest");

        public static final Codec<HomingTarget> CODEC = StringRepresentable.fromEnum(HomingTarget::values);
        private final String name;

        HomingTarget(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /** Where on the target a shot steers. */
    public enum AimPoint implements StringRepresentable {
        BODY("body"),
        FEET("feet");

        public static final Codec<AimPoint> CODEC = StringRepresentable.fromEnum(AimPoint::values);
        private final String name;

        AimPoint(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /** What a shot does at the end of its lifetime. */
    public enum Expire implements StringRepresentable {
        POP("pop"),
        IMPACT("impact");

        public static final Codec<Expire> CODEC = StringRepresentable.fromEnum(Expire::values);
        private final String name;

        Expire(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /**
     * A shot's speed in blocks per tick: {@code start}, plus {@code step} every tick it flies, up to {@code max}. A
     * plain number is a constant speed.
     */
    public record Speed(double start, double step, double max) {
        private static final Codec<Speed> RAMP = RecordCodecBuilder.<Speed>create(i -> i.group(
                Codec.doubleRange(0.0, 8.0).fieldOf("start").forGetter(Speed::start),
                Codec.doubleRange(-1.0, 1.0).optionalFieldOf("step", 0.0).forGetter(Speed::step),
                Codec.doubleRange(0.0, 8.0).optionalFieldOf("max").forGetter(s -> Optional.of(s.max))
        ).apply(i, (start, step, max) -> new Speed(start, step, max.orElse(step >= 0.0 ? 8.0 : 0.0)))).validate(speed ->
                speed.step >= 0.0 ? (speed.max < speed.start ? DataResult.error(() -> "A speed ramp's max " + speed.max
                        + " is below its start " + speed.start) : DataResult.success(speed)) : DataResult.success(speed));
        public static final Codec<Speed> CODEC = Codec.either(Codec.doubleRange(0.0, 8.0), RAMP).xmap(
                either -> either.map(Speed::constant, ramp -> ramp),
                speed -> speed.step == 0.0 && speed.start == speed.max ? Either.left(speed.start) : Either.right(speed));

        public static Speed constant(double speed) {
            return new Speed(speed, 0.0, speed);
        }

        /** The speed {@code ticks} ticks after launch: the ramp, held at {@code max} (or at its floor, slowing down). */
        public double at(int ticks) {
            double raw = start + step * ticks;
            return step >= 0.0 ? Math.min(max, raw) : Math.max(max, raw);
        }
    }

    /**
     * Where a shot ends (on an enemy, a block, or at the end of its life with {@code expire: impact}).
     *
     * @param cloud a cloud on the floor under the point (see {@link CloudSpec})
     * @param burst an explosion puff and bang (nothing broken, nobody pushed)
     */
    public record Impact(Optional<CloudSpec> cloud, boolean burst) {
        public static final Codec<Impact> CODEC = RecordCodecBuilder.create(i -> i.group(
                CloudSpec.CODEC.optionalFieldOf("cloud").forGetter(Impact::cloud),
                Codec.BOOL.optionalFieldOf("burst", false).forGetter(Impact::burst)
        ).apply(i, Impact::new));
    }
}
