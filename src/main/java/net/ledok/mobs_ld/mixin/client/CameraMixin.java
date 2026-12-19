package net.ledok.mobs_ld.mixin.client;

import net.ledok.mobs_ld.client.ScreenShake;
import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Nudges the camera by the current {@link ScreenShake} amplitude after vanilla finishes positioning it. */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Invoker("move")
    protected abstract void mobs_ld$move(float distance, float vertical, float horizontal);

    @Inject(method = "setup", at = @At("TAIL"))
    private void mobs_ld$applyScreenShake(
            BlockGetter level,
            Entity entity,
            boolean detached,
            boolean mirror,
            float partialTick,
            CallbackInfo ci
    ) {
        float vertical = ScreenShake.vertical(partialTick);
        float horizontal = ScreenShake.horizontal(partialTick);
        if (vertical == 0.0F && horizontal == 0.0F) {
            return;
        }
        if (!detached) {
            // First person: never push the eye into a block the player is standing against (the view would clip
            // through the wall). Check where it would land; if that is inside a solid block, keep the eye where it is.
            Camera self = (Camera) (Object) this;
            Vec3 from = self.getPosition();
            Vec3 to = from.add(new Vec3(self.getUpVector()).scale(vertical))
                    .add(new Vec3(self.getLeftVector()).scale(horizontal));
            BlockPos at = BlockPos.containing(to);
            if (!at.equals(BlockPos.containing(from)) && !level.getBlockState(at).getCollisionShape(level, at).isEmpty()) {
                return;
            }
        }
        mobs_ld$move(0.0F, vertical, horizontal);
    }
}
