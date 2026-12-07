package net.ledok.mobs_ld.mob.behaviour;

import net.ledok.mobs_ld.mob.host.dragon.DragonAdapter;
import net.ledok.mobs_ld.mob.host.warden.WardenAdapter;
import net.ledok.mobs_ld.mob.host.wither.WitherAdapter;

/**
 * Registers the vanilla host adapters and their host types once per test JVM (a second registration throws, as it
 * should in game), for every test class that parses typed host blocks.
 */
final class TestHosts {
    private static boolean registered;

    private TestHosts() {
    }

    static synchronized void register() {
        if (!registered) {
            registered = true;
            WitherAdapter.register();
            WardenAdapter.register();
            DragonAdapter.register();
        }
    }
}
