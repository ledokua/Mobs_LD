package net.ledok.mobs_ld.mixin.compat;

import net.ledok.mobs_ld.mob.behaviour.MobBehaviours;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Unique Mobs' ShootGoal shares no goal flags with the scripted attack, so it must yield explicitly. */
@Pseudo
@Mixin(targets = "spookipup.uniquemobs.entity.ai.ShootGoal", remap = false)
abstract class UniqueMobsShootGoalMixin {
    @Unique
    private static final ResourceLocation EMBER_SKELETON = ResourceLocation.fromNamespaceAndPath("unique_mobs", "ember_skeleton");

    @Shadow @Final
    private Mob mob;

    // The target is an optional dependency. Accept both the named and intermediary Goal method names.
    @Inject(method = {"canUse()Z", "canContinueToUse()Z", "method_6264()Z", "method_6266()Z"},
            at = @At("HEAD"), cancellable = true, require = 2)
    private void mobs_ld$useScriptedEmberShot(CallbackInfoReturnable<Boolean> cir) {
        if (!mob.level().isClientSide() && EMBER_SKELETON.equals(BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()))
                && MobBehaviours.forMob(mob) != null) {
            cir.setReturnValue(false);
        }
    }
}
