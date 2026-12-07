package net.ledok.mobs_ld.mixin;

import net.ledok.mobs_ld.mob.ColossusSurfacePhysics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Deterministic client+server continuous 3D surface collision hook for walkable colossal bosses
 * ({@link ColossusSurfacePhysics}). Eliminates networked invisible-block rubberbanding during sloped tail/wing
 * climbing and airborne Sky-Ride flight.
 */
@Mixin(Entity.class)
public abstract class EntitySurfacePhysicsMixin {
    @Inject(method = "move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V", at = @At("TAIL"))
    private void mobs_ld$resolveColossusSurface(MoverType type, Vec3 movement, CallbackInfo ci) {
        ColossusSurfacePhysics.resolveAfterMove((Entity) (Object) this, movement);
    }
}
