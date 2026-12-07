package net.ledok.mobs_ld.mob.host.dragon;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.List;
import java.util.function.Predicate;

/**
 * The dragon's {@code fireball} host option: what happens when its strafe would spit its vanilla fireball.
 * <ul>
 *   <li>{@code "vanilla"} (default): vanilla's fireball;</li>
 *   <li>{@code "off"}: nothing (no fireball, no shoot sound);</li>
 *   <li>an ability name, or a list {@code [{"ability": "shulker_hell", "every": 5}, {"ability": "fireballs"}]}: no
 *       vanilla fireball; the first entry that applies to this shot and can start (it exists, its phase allows it, it is
 *       off cooldown, nothing else runs) starts at the strafe's target. {@code every: N} applies only to every Nth shot
 *       of the fight (counted per dragon from 1, whatever fired); none applies = the shot is skipped.</li>
 * </ul>
 */
public record FireballHook(Mode mode, List<Entry> entries) {
    public static final FireballHook VANILLA = new FireballHook(Mode.VANILLA, List.of());
    public static final FireballHook OFF = new FireballHook(Mode.OFF, List.of());

    public static final Codec<FireballHook> CODEC = Codec.either(Codec.STRING, Entry.CODEC.listOf()).comapFlatMap(
            either -> either.map(FireballHook::named, list -> list.isEmpty()
                    ? DataResult.error(() -> "A fireball hook list needs at least one ability")
                    : DataResult.success(new FireballHook(Mode.ABILITIES, list))),
            hook -> switch (hook.mode) {
                case VANILLA -> Either.left("vanilla");
                case OFF -> Either.left("off");
                case ABILITIES -> hook.entries.size() == 1 && hook.entries.get(0).every() == 0
                        ? Either.left(hook.entries.get(0).ability()) : Either.right(hook.entries);
            });

    public FireballHook {
        entries = List.copyOf(entries);
    }

    private static DataResult<FireballHook> named(String name) {
        return switch (name) {
            case "vanilla" -> DataResult.success(VANILLA);
            case "off" -> DataResult.success(OFF);
            default -> name.isBlank() ? DataResult.error(() -> "A fireball hook names no ability")
                    : DataResult.success(new FireballHook(Mode.ABILITIES, List.of(new Entry(name, 0))));
        };
    }

    /** The abilities it names (validated against the behaviour's). */
    public List<String> abilities() {
        return entries.stream().map(Entry::ability).toList();
    }

    /**
     * For the {@code shot}-th shot (from 1): the first entry that applies to it and that {@code start} manages to start;
     * null when none does (the shot is skipped).
     */
    public String pick(int shot, Predicate<String> start) {
        for (Entry entry : entries) {
            if (entry.every() > 0 && shot % entry.every() != 0) {
                continue;
            }
            if (start.test(entry.ability())) {
                return entry.ability();
            }
        }
        return null;
    }

    public enum Mode {
        VANILLA,
        OFF,
        ABILITIES
    }

    /** One choice: {@code ability}, only on every {@code every}-th shot when above 0. */
    public record Entry(String ability, int every) {
        public static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("ability").forGetter(Entry::ability),
                Codec.intRange(0, 1000).optionalFieldOf("every", 0).forGetter(Entry::every)
        ).apply(i, Entry::new));
    }
}
