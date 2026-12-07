package net.ledok.mobs_ld.mob.combat;

import com.mojang.logging.LogUtils;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import java.lang.reflect.Method;
import java.util.UUID;

/** Optional integration with the starting roster of the run that owns a boss. */
final class ArenaPartySize {
    private static final String ARENAS = "net.ledok.arenas_ld.";
    private static final Binding BINDING = bind();

    private ArenaPartySize() {
    }

    static int of(Mob mob) {
        if (BINDING == null || !MobCombat.inArenasRun(mob) || !(mob.level() instanceof ServerLevel level)) {
            return 0;
        }
        try {
            Object dungeon = BINDING.findDungeon().invoke(BINDING.dungeonManager(), mob.getUUID());
            if (dungeon != null) {
                return (int) BINDING.dungeonSize().invoke(dungeon);
            }
            for (var player : level.players()) {
                Object ref = BINDING.findByPlayer().invoke(null, level.getServer(), player.getUUID());
                if (BINDING.raidRef().isInstance(ref)) {
                    Object raid = BINDING.raidRun().invoke(ref);
                    if (mob.getUUID().equals(BINDING.raidBoss().invoke(raid))) {
                        return (int) BINDING.raidSize().invoke(raid);
                    }
                }
            }
        } catch (ReflectiveOperationException | LinkageError error) {
            LogUtils.getLogger().warn("Mobs_LD could not read the Arenas_LD boss party size", error);
        }
        return 0;
    }

    private static Binding bind() {
        if (!FabricLoader.getInstance().isModLoaded("arenas_ld")) {
            return null;
        }
        try {
            Class<?> raidRef = Class.forName(ARENAS + "util.RunIndex$RaidRef");
            Class<?> raid = Class.forName(ARENAS + "raid.run.RaidRun");
            Class<?> dungeon = Class.forName(ARENAS + "dungeon.run.DungeonRun");
            Object manager = Class.forName(ARENAS + "ArenasLdMod").getField("DUNGEON_MANAGER").get(null);
            return new Binding(manager, manager.getClass().getMethod("getRunForEntity", UUID.class),
                    dungeon.getMethod("startPartySize"),
                    Class.forName(ARENAS + "util.RunIndex").getMethod("active",
                            net.minecraft.server.MinecraftServer.class, UUID.class),
                    raidRef, raidRef.getMethod("run"), raid.getMethod("bossUuid"), raid.getMethod("startPartySize"));
        } catch (ReflectiveOperationException | LinkageError error) {
            LogUtils.getLogger().warn("Mobs_LD could not bind to Arenas_LD party sizes", error);
            return null;
        }
    }

    private record Binding(Object dungeonManager, Method findDungeon, Method dungeonSize,
                           Method findByPlayer, Class<?> raidRef, Method raidRun, Method raidBoss, Method raidSize) {
    }
}
