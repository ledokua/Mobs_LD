package net.ledok.mobs_ld.mob.combat;

import net.minecraft.world.entity.Entity;

/**
 * Lightweight tag protocol for vanilla {@code minecraft:snowball} entities launched by {@code ShootEvent},
 * giving scripted snowman snowball volleys real configurable damage and vanilla powder-snow freeze ticks
 * without altering ordinary player or vanilla snow-golem snowballs or breaking any world blocks.
 */
public final class SnowballCombat {
    public static final String NO_BLOCK_BREAK_TAG = "mobs_ld_no_block_break";
    private static final String DAMAGE_PREFIX = "mobs_ld_snowball_dmg:";
    private static final String FREEZE_PREFIX = "mobs_ld_snowball_frz:";

    private SnowballCombat() {
    }

    public static void tagShot(Entity projectile, double damage, int freezeTicks) {
        projectile.addTag(NO_BLOCK_BREAK_TAG);
        if (damage > 0.0) {
            int tenths = Math.max(1, (int) Math.round(damage * 10.0));
            projectile.addTag(DAMAGE_PREFIX + tenths);
        }
        if (freezeTicks > 0) {
            projectile.addTag(FREEZE_PREFIX + freezeTicks);
        }
    }

    public static float damageOf(Entity projectile) {
        for (String tag : projectile.getTags()) {
            if (tag.startsWith(DAMAGE_PREFIX)) {
                try {
                    return Integer.parseInt(tag.substring(DAMAGE_PREFIX.length())) / 10.0F;
                } catch (NumberFormatException ignored) {
                    return 0.0F;
                }
            }
        }
        return 0.0F;
    }

    public static int freezeTicksOf(Entity projectile) {
        for (String tag : projectile.getTags()) {
            if (tag.startsWith(FREEZE_PREFIX)) {
                try {
                    return Integer.parseInt(tag.substring(FREEZE_PREFIX.length()));
                } catch (NumberFormatException ignored) {
                    return 0;
                }
            }
        }
        return 0;
    }

    public static boolean blocksProtected(Entity projectile) {
        return projectile.getTags().contains(NO_BLOCK_BREAK_TAG);
    }
}
