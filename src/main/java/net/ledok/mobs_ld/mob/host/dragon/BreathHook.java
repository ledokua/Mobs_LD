package net.ledok.mobs_ld.mob.host.dragon;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import net.ledok.mobs_ld.mob.behaviour.event.CloudSpec;

import java.util.List;
import java.util.Optional;

/**
 * The dragon's {@code breath} host option: what its breath does while it sits on the portal and flames (vanilla's
 * SITTING_FLAMING lays a 5-block instant-damage cloud in front of its head).
 * <ul>
 *   <li>{@code "vanilla"} (default): vanilla's cloud;</li>
 *   <li>{@code "off"}: no cloud (the breath particles still show);</li>
 *   <li>a cloud spec {@code {"radius": 3.5, "grow": 0.0244, ...}} (as a {@code cloud} event's): that cloud, where
 *       vanilla's would lie, owned by the dragon;</li>
 *   <li>an ability name: no vanilla cloud; that ability starts at the dragon's target if it can (else nothing).</li>
 * </ul>
 */
public record BreathHook(Mode mode, Optional<String> ability, Optional<CloudSpec> cloud) {
    public static final BreathHook VANILLA = new BreathHook(Mode.VANILLA, Optional.empty(), Optional.empty());
    public static final BreathHook OFF = new BreathHook(Mode.OFF, Optional.empty(), Optional.empty());

    public static final Codec<BreathHook> CODEC = Codec.either(Codec.STRING, CloudSpec.CODEC).comapFlatMap(
            either -> either.map(BreathHook::named, cloud -> DataResult.success(
                    new BreathHook(Mode.CLOUD, Optional.empty(), Optional.of(cloud)))),
            hook -> switch (hook.mode) {
                case VANILLA -> Either.left("vanilla");
                case OFF -> Either.left("off");
                case ABILITY -> Either.left(hook.ability.orElse(""));
                case CLOUD -> Either.right(hook.cloud.orElseThrow());
            });

    private static DataResult<BreathHook> named(String name) {
        return switch (name) {
            case "vanilla" -> DataResult.success(VANILLA);
            case "off" -> DataResult.success(OFF);
            default -> name.isBlank() ? DataResult.error(() -> "A breath hook names no ability")
                    : DataResult.success(new BreathHook(Mode.ABILITY, Optional.of(name), Optional.empty()));
        };
    }

    /** The ability it names, if any (validated against the behaviour's). */
    public List<String> abilities() {
        return ability.map(List::of).orElse(List.of());
    }

    public enum Mode {
        VANILLA,
        OFF,
        CLOUD,
        ABILITY
    }
}
