package net.ledok.mobs_ld.mob.host.dragon;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.mobs_ld.MobsLdMod;
import net.ledok.mobs_ld.mob.host.HostOptions;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * The Ender Dragon's {@code host} options ({@code "type": "mobs_ld:ender_dragon"}). They apply only to a hosted
 * dragon (one its file's {@code only_tagged} lets in); every other dragon is fully vanilla whatever they say. The
 * defaults are the world boss's (the dragon had no hosted behaviour before), not vanilla's. Phases may override any
 * of them.
 *
 * @param leash         horizontal distance from the fight origin (0, 0) beyond which it is sent home: back to its
 *                      holding pattern, whose path nodes circle the centre (vanilla's outer ring is 60 blocks out), and
 *                      no strafe or charge may start out there; 0 = no leash
 * @param strafeTimeout seconds it may stay in one strafe or charge before it is sent back to its holding pattern
 *                      (vanilla's strafe can circle forever while it never gets a line of sight); 0 = no limit
 * @param stripTotem    true (default) = whatever it holds in either hand is removed (a summoned dragon may carry a
 *                      Totem of Undying in its main hand)
 * @param followRange   base {@code generic.follow_range} it gets when the engine attaches (vanilla 16): threat
 *                      targeting, its first target and abilities only reach players within it; set on that dragon only
 * @param adopt         true (default) = a hosted dragon in the End becomes the End's tracked fight dragon when the
 *                      fight tracks no live, loaded dragon (so vanilla keeps its bar and never takes it for a stray)
 * @param exitPortal    false (default) = when an adopted dragon dies, the End's fight is only marked over: no vanilla
 *                      exit portal, gateway or egg (a datapack's own End builds those); true = vanilla's
 * @param fireball      what its strafe's fireball becomes (see {@link FireballHook}); vanilla's by default
 * @param breath        what its breath cloud becomes while it sits and flames (see {@link BreathHook}); vanilla's by
 *                      default
 * @param flyingOnly    abilities it only picks while it circles or strafes (never while landing, sitting or taking
 *                      off); none by default
 * @param crystalHeal   true = vanilla's End Crystal healing (1 HP every half second from the nearest crystal within
 *                      32 blocks); false (default) = crystals never heal a hosted dragon (their beam still shows)
 * @param handOff       when a datapack's death sequence has it, the engine stands down (see {@link HandOff}); none by
 *                      default
 */
public record DragonHostOptions(double leash, double strafeTimeout, boolean stripTotem, double followRange,
                                boolean adopt, boolean exitPortal, FireballHook fireball, BreathHook breath,
                                List<String> flyingOnly, boolean crystalHeal, HandOff handOff) implements HostOptions {
    public static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "ender_dragon");
    /** A hosted dragon whose file has no (dragon) host block. */
    public static final DragonHostOptions DEFAULTS = new DragonHostOptions(150.0, 20.0, true, 150.0, true, false,
            FireballHook.VANILLA, BreathHook.VANILLA, List.of(), false, HandOff.NONE);

    public static final MapCodec<DragonHostOptions> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.doubleRange(0.0, 4096.0).optionalFieldOf("leash", DEFAULTS.leash()).forGetter(DragonHostOptions::leash),
            Codec.doubleRange(0.0, 3600.0).optionalFieldOf("strafe_timeout", DEFAULTS.strafeTimeout()).forGetter(DragonHostOptions::strafeTimeout),
            Codec.BOOL.optionalFieldOf("strip_totem", DEFAULTS.stripTotem()).forGetter(DragonHostOptions::stripTotem),
            Codec.doubleRange(1.0, 2048.0).optionalFieldOf("follow_range", DEFAULTS.followRange()).forGetter(DragonHostOptions::followRange),
            Codec.BOOL.optionalFieldOf("adopt", DEFAULTS.adopt()).forGetter(DragonHostOptions::adopt),
            Codec.BOOL.optionalFieldOf("exit_portal", DEFAULTS.exitPortal()).forGetter(DragonHostOptions::exitPortal),
            FireballHook.CODEC.optionalFieldOf("fireball", FireballHook.VANILLA).forGetter(DragonHostOptions::fireball),
            BreathHook.CODEC.optionalFieldOf("breath", BreathHook.VANILLA).forGetter(DragonHostOptions::breath),
            Codec.STRING.listOf().optionalFieldOf("flying_only", List.of()).forGetter(DragonHostOptions::flyingOnly),
            Codec.BOOL.optionalFieldOf("crystal_heal", DEFAULTS.crystalHeal()).forGetter(DragonHostOptions::crystalHeal),
            HandOff.CODEC.optionalFieldOf("hand_off", HandOff.NONE).forGetter(DragonHostOptions::handOff)
    ).apply(i, DragonHostOptions::new));

    public DragonHostOptions {
        flyingOnly = List.copyOf(flyingOnly);
    }

    /** Every ability the options name: the hooks' and {@code flying_only} (validated against the behaviour's). */
    @Override
    public List<String> abilities() {
        List<String> names = new ArrayList<>(fireball.abilities());
        names.addAll(breath.abilities());
        names.addAll(flyingOnly);
        return names;
    }

    @Override
    public ResourceLocation type() {
        return TYPE;
    }
}
