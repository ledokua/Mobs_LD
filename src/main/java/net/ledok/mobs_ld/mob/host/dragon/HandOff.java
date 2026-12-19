package net.ledok.mobs_ld.mob.host.dragon;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * The dragon's {@code hand_off} host option: when a datapack's own death sequence has the dragon (Stellarity: at 0-1
 * HP it tags it {@code stellarity.to_portal}, makes it invulnerable and flies it to the portal, then tags it
 * {@code stellarity.at_portal} and holds it there for the final hit), the engine stands down so it never fights that
 * script: no abilities, hooks or {@code dragon_phase}, no leash, watchdog or landing refusal, no shield, glow or bar
 * override, no heal on kill. Only the chunk ticket and the End-fight tracking stay. It is checked every tick.
 *
 * @param tags            the dragon carries any of these entity tags
 * @param atOrBelowHealth or its health is at or below this many points (vanilla holds a dragon that took a lethal hit
 *                        in flight at 1 HP); empty = health does not count
 */
public record HandOff(List<String> tags, Optional<Double> atOrBelowHealth) {
    public static final HandOff NONE = new HandOff(List.of(), Optional.empty());

    public static final Codec<HandOff> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.listOf().optionalFieldOf("tags", List.of()).forGetter(HandOff::tags),
            Codec.doubleRange(0.0, 1.0e9).optionalFieldOf("at_or_below_health").forGetter(HandOff::atOrBelowHealth)
    ).apply(i, HandOff::new));

    public HandOff {
        tags = List.copyOf(tags);
    }

    /**
     * Whether a dragon with entity tags {@code carried} carries one of {@link #tags}: proof that the datapack's death
     * sequence really took it (health alone is not: vanilla can kill a sitting dragon, or end its death phase, before
     * the datapack sees it).
     */
    public boolean tagged(Collection<String> carried) {
        for (String tag : tags) {
            if (carried.contains(tag)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a dragon with entity tags {@code carried} and {@code health} is handed off now. */
    public boolean active(Collection<String> carried, float health) {
        return tagged(carried) || atOrBelowHealth.isPresent() && health <= atOrBelowHealth.get();
    }
}
