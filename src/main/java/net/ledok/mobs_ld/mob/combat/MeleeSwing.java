package net.ledok.mobs_ld.mob.combat;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;

/**
 * Which hits are a player's own blows, for {@code hits_to_break} (audit L11): the target of a melee swing (not the
 * others its sweep catches) or a projectile a player shot. Fire, poison, thorns, sweep and spells are not.
 */
public final class MeleeSwing {
    /** The entity the server thread's current {@code Player.attack} is aimed at; null outside a swing. */
    private static final ThreadLocal<Entity> TARGET = new ThreadLocal<>();

    private MeleeSwing() {
    }

    public static void start(Entity target) {
        TARGET.set(target);
    }

    public static void end() {
        TARGET.remove();
    }

    /** Whether {@code source} hitting {@code victim} is a player's own blow. */
    public static boolean isPlayerBlow(DamageSource source, Entity victim) {
        if (!(source.getEntity() instanceof Player) || source.is(DamageTypes.THORNS)) {
            return false;
        }
        Entity direct = source.getDirectEntity();
        if (direct instanceof Projectile) {
            return true;
        }
        return direct == source.getEntity() && source.is(DamageTypes.PLAYER_ATTACK) && TARGET.get() == victim;
    }
}
