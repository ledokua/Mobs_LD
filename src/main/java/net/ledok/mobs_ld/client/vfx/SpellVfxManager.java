package net.ledok.mobs_ld.client.vfx;

import net.ledok.mobs_ld.network.SpellVfxPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Client-side lifecycle manager for active procedural 3D spell effects.
 * Enforces a hard active cap so large boss encounters never degrade frame rate, and clears cleanly on disconnect.
 */
public final class SpellVfxManager {
    private static final int MAX_ACTIVE = 128;
    private static final List<SpellVfxInstance> ACTIVE = new ArrayList<>();

    private SpellVfxManager() {
    }

    public static void spawn(SpellVfxPayload payload) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != lastLevel) {
            ACTIVE.clear(); // they belonged to the level before
            lastLevel = level;
        }
        if (ACTIVE.size() >= MAX_ACTIVE) {
            ACTIVE.removeFirst();
        }
        ACTIVE.add(new SpellVfxInstance(payload));
    }

    public static void cancel(int id) {
        for (SpellVfxInstance effect : ACTIVE) {
            if (effect.id == id) {
                effect.beginCancel();
                return;
            }
        }
    }

    private static ClientLevel lastLevel;

    public static void tick(Minecraft client) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        ClientLevel level = client.level;
        if (level == null || level != lastLevel) {
            // A new level (a dimension change): effects of the old one would draw at its coordinates here (L24).
            ACTIVE.clear();
            lastLevel = level;
            return;
        }
        if (client.isPaused()) {
            return;
        }
        Iterator<SpellVfxInstance> it = ACTIVE.iterator();
        while (it.hasNext()) {
            if (!it.next().tick(level)) {
                it.remove();
            }
        }
    }

    public static void reset() {
        ACTIVE.clear();
        lastLevel = null;
    }

    static List<SpellVfxInstance> active() {
        return ACTIVE;
    }
}
