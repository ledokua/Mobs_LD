package net.ledok.mobs_ld.mixin;

import net.ledok.mobs_ld.mob.behaviour.event.ShootEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractArrow.class)
abstract class DungeonArrowLifetimeMixin extends Projectile {
    @Shadow private int life;
    @Shadow protected boolean inGround;
    @Shadow protected int inGroundTime;

    protected DungeonArrowLifetimeMixin(EntityType<? extends Projectile> type, Level level) {
        super(type, level);
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void mobs_ld$expireDungeonArrow(CallbackInfo ci) {
        if (level().isClientSide() || isRemoved() || !getTags().contains(ShootEvent.DUNGEON_ARROW_TAG)) return;

        // Vanilla ages arrows only in a block. Its persisted counter also lets missed shots expire across unloads.
        if (!inGround) life++;
        if (life >= 60 || inGroundTime >= 20) discard();
    }
}
