package net.ledok.mobs_ld.mixin.dragon;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.ledok.mobs_ld.mob.host.dragon.DragonAdapter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.AbstractDragonSittingPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonSittingFlamingPhase;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A hosted dragon's sitting breath: the cloud vanilla lays in front of its head goes through the {@code breath} host
 * option ({@link DragonAdapter#onBreathCloud}): vanilla's, none, the host's own cloud in its place, or an ability. The
 * phase keeps its timing (and still discards vanilla's cloud, which then never entered the level, when it ends).
 * Extends the phase base class only to read its {@code dragon} field.
 */
@Mixin(DragonSittingFlamingPhase.class)
public abstract class DragonSittingFlamingMixin extends AbstractDragonSittingPhase {
    private DragonSittingFlamingMixin(EnderDragon dragon) {
        super(dragon);
    }

    @WrapOperation(method = "doServerTick()V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean mobs_ld$breathCloud(Level level, Entity cloud, Operation<Boolean> original) {
        return DragonAdapter.onBreathCloud(this.dragon, cloud) && original.call(level, cloud);
    }
}
