package net.ledok.mobs_ld.mixin;

import net.minecraft.world.entity.AreaEffectCloud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A cloud's reapply interval (vanilla sets it only from NBT): a cloud spec's {@code reapply}. */
@Mixin(AreaEffectCloud.class)
public interface AreaEffectCloudAccessor {
    @Accessor("reapplicationDelay")
    void mobs_ld$setReapplicationDelay(int ticks);
}
