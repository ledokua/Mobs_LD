package net.ledok.mobs_ld.mob.behaviour.event;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.ledok.mobs_ld.mob.combat.AbilityRun;
import net.ledok.mobs_ld.mob.host.dragon.DragonAdapter;
import net.ledok.mobs_ld.mob.host.dragon.DragonMove;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.slf4j.Logger;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sets a hosted Ender Dragon's vanilla phase at {@code at}: {@code holding}, {@code strafe} / {@code charge} (at
 * {@code target}), {@code land}, {@code takeoff} or {@code breath} (see {@link DragonMove}). The dragon then flies that
 * phase as vanilla does, also after the ability ends: an ability that wants it to come back sets {@code holding}
 * itself. A move the dragon cannot make right now (no target, beyond its leash, a breath while flying, anything while
 * it dies) is skipped, and the trace says so. On any other mob it does nothing (one log warning per entity type).
 *
 * @param target whom a strafe or charge goes after, read when it fires
 */
public record DragonPhaseEvent(double at, DragonMove phase, EventTarget target) implements AbilityEvent.Instant {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<EntityType<?>> WARNED = ConcurrentHashMap.newKeySet();

    public static final MapCodec<DragonPhaseEvent> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.DOUBLE.fieldOf("at").forGetter(DragonPhaseEvent::at),
            DragonMove.CODEC.fieldOf("phase").forGetter(DragonPhaseEvent::phase),
            EventTarget.CODEC.optionalFieldOf("target", EventTarget.AIM).forGetter(DragonPhaseEvent::target)
    ).apply(i, DragonPhaseEvent::new));

    @Override
    public String type() {
        return "dragon_phase";
    }

    @Override
    public List<String> slots() {
        return target.slots();
    }

    @Override
    public void fire(AbilityRun run) {
        if (!(run.mob() instanceof EnderDragon dragon) || DragonAdapter.hosted(dragon) == null) {
            if (WARNED.add(run.mob().getType())) {
                LOGGER.warn("A dragon_phase event in ability '{}' does nothing on {}: only a hosted Ender Dragon has phases",
                        run.name(), BuiltInRegistries.ENTITY_TYPE.getKey(run.mob().getType()));
            }
            return;
        }
        LivingEntity aim = phase.needsTarget() ? target.resolve(run) : null;
        boolean moved = DragonAdapter.move(dragon, run.combat(), phase, aim);
        run.combat().trace(run.name() + ": dragon_phase " + phase.getSerializedName()
                + (aim != null ? " -> " + aim.getName().getString() : "") + (moved ? "" : " (skipped: not possible now)"));
    }
}
