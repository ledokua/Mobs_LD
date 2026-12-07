package net.ledok.mobs_ld.mixin.dragon;

import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.UUID;

/**
 * The End fight's tracked dragon and its bar, for the dragon adapter: it adopts a hosted dragon as the fight's dragon
 * (vanilla only does that for a dragon it spawned itself or finds while scanning), marks the fight over without
 * vanilla's portal, and uses the fight's own bar as the boss bar.
 */
@Mixin(EndDragonFight.class)
public interface EndDragonFightAccessor {
    @Accessor("dragonUUID")
    void mobs_ld$setDragonUUID(UUID dragonUUID);

    @Accessor("dragonKilled")
    boolean mobs_ld$dragonKilled();

    @Accessor("dragonKilled")
    void mobs_ld$setDragonKilled(boolean dragonKilled);

    @Accessor("ticksSinceDragonSeen")
    void mobs_ld$setTicksSinceDragonSeen(int ticks);

    @Accessor("dragonEvent")
    ServerBossEvent mobs_ld$dragonEvent();
}
