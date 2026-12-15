package net.ledok.mobs_ld.mob;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.ledok.mobs_ld.network.RaidHudAlertPayload;
import net.ledok.mobs_ld.network.RaidHudStatePayload;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The World-Breaker's raid HUD, kept quiet: the fight is read from the ground telegraphs and one small panel, never
 * from chat or text across the middle of the screen.
 * <ul>
 *   <li><b>Raid panel</b> ({@link #state}): the phase, the current goal with its progress, and countdown bars for
 *       upcoming and running mechanics (like boss-mod timers), in a compact box at the left edge.</li>
 *   <li><b>Raid warnings</b> ({@link #warning}): only a bell for phase changes and raid-wide mechanics.</li>
 *   <li><b>Personal alerts</b> ({@link #personal}, {@link #hint}): one short line, only for the players a mechanic is
 *       about.</li>
 * </ul>
 * Nothing is ever sent to chat. Players with Mobs_LD on their client get the mod's own HUD ({@link RaidHudStatePayload},
 * {@link RaidHudAlertPayload}); anyone else gets a vanilla boss bar and the action bar. Only players within
 * {@link #RANGE} blocks of the boss see any of it, so a second raid elsewhere is not disturbed.
 */
final class WorldBreakerRaidHud {
    static final double RANGE = 96.0;
    /** Ticks before the bell for the same raid warning may ring again. */
    static final int REPEAT_TICKS = 40;
    /** Ticks between two personal hints to the same player. */
    static final int HINT_TICKS = 60;

    private final LdMob boss;
    /** Vanilla fallback for clients without the mod's HUD. */
    private ServerBossEvent objectiveBar;
    private final Map<String, Long> lastWarning = new HashMap<>();
    private final Map<UUID, Long> lastHint = new HashMap<>();
    /** Players who were sent the custom panel, so they can be told to clear it. */
    private final Set<UUID> panelViewers = new HashSet<>();

    WorldBreakerRaidHud(LdMob boss) {
        this.boss = boss;
    }

    /** Fighters in range: alive, not spectators. */
    List<ServerPlayer> audience(ServerLevel level) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer sp : level.players()) {
            if (sp.isAlive() && !sp.isSpectator() && sp.distanceToSqr(boss) <= RANGE * RANGE) {
                out.add(sp);
            }
        }
        return out;
    }

    static boolean hasCustomHud(ServerPlayer player) {
        return ServerPlayNetworking.canSend(player, RaidHudStatePayload.TYPE)
                && ServerPlayNetworking.canSend(player, RaidHudAlertPayload.TYPE);
    }

    /**
     * Refreshes the raid panel for everyone in range. Called a few times a second. Modded clients get the panel with its
     * timers; the rest get {@code vanillaLine} on a vanilla boss bar. Players who leave range are dropped from the
     * vanilla bar; the custom panel fades by itself when updates stop.
     */
    void state(ServerLevel level, int phase, Component header, Component goal, Component vanillaLine, float progress,
               int argb, BossEvent.BossBarColor vanillaColor, List<RaidHudStatePayload.Timer> timers) {
        float clamped = Math.max(0.0F, Math.min(1.0F, progress));
        List<ServerPlayer> inRange = audience(level);
        List<ServerPlayer> vanilla = new ArrayList<>();
        RaidHudStatePayload payload = new RaidHudStatePayload(phase, header, goal, clamped, argb, timers);
        for (ServerPlayer sp : inRange) {
            if (hasCustomHud(sp)) {
                ServerPlayNetworking.send(sp, payload);
                panelViewers.add(sp.getUUID());
            } else {
                vanilla.add(sp);
            }
        }
        if (objectiveBar == null && vanilla.isEmpty()) {
            return;
        }
        if (objectiveBar == null) {
            objectiveBar = new ServerBossEvent(vanillaLine, vanillaColor, BossEvent.BossBarOverlay.NOTCHED_10);
            objectiveBar.setDarkenScreen(false);
            objectiveBar.setPlayBossMusic(false);
            objectiveBar.setCreateWorldFog(false);
        }
        objectiveBar.setName(vanillaLine);
        objectiveBar.setColor(vanillaColor);
        objectiveBar.setProgress(clamped);
        objectiveBar.setVisible(true);
        for (ServerPlayer sp : new ArrayList<>(objectiveBar.getPlayers())) {
            if (!vanilla.contains(sp)) {
                objectiveBar.removePlayer(sp);
            }
        }
        for (ServerPlayer sp : vanilla) {
            objectiveBar.addPlayer(sp);
        }
    }

    /** Takes the vanilla bar off screen (out of combat); the custom panel fades by itself once updates stop. */
    void hideObjective() {
        if (objectiveBar != null) {
            objectiveBar.setVisible(false);
        }
    }

    /**
     * A raid warning (phase change, raid-wide mechanic): a bell for every fighter in range, nothing more. The same
     * warning {@code id} rings at most once per {@link #REPEAT_TICKS}.
     */
    void warning(ServerLevel level, String id) {
        long now = level.getGameTime();
        Long last = lastWarning.get(id);
        if (last != null && now - last < REPEAT_TICKS) {
            return;
        }
        lastWarning.put(id, now);
        for (ServerPlayer sp : audience(level)) {
            level.playSound(null, sp.getX(), sp.getY(), sp.getZ(), SoundEvents.NOTE_BLOCK_BELL.value(),
                    SoundSource.HOSTILE, 1.0F, 0.7F);
        }
    }

    /**
     * A message for one player only (the target of a mechanic). With a {@code headline}, that short text is shown as a
     * small pulsing alert above the crosshair with a ping, and the message as one line under it.
     */
    void personal(ServerPlayer player, Component message, Component headline) {
        if (hasCustomHud(player)) {
            if (headline != null) {
                ServerPlayNetworking.send(player, new RaidHudAlertPayload(RaidHudAlertPayload.Kind.PERSONAL, headline,
                        message, 0xFFFF5A3C));
            } else {
                ServerPlayNetworking.send(player, new RaidHudAlertPayload(RaidHudAlertPayload.Kind.HINT, message,
                        Component.empty(), 0xFFFFD27A));
            }
        } else {
            player.displayClientMessage(headline != null ? headline : message, true);
        }
        if (headline != null) {
            player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.HOSTILE, 1.0F, 1.2F);
        }
    }

    /** A low-priority hint for one player (why a hit did nothing, where to go), at most every few seconds. */
    void hint(ServerPlayer player, Component message) {
        long now = player.level().getGameTime();
        Long last = lastHint.get(player.getUUID());
        if (last != null && now - last < HINT_TICKS) {
            return;
        }
        lastHint.put(player.getUUID(), now);
        if (hasCustomHud(player)) {
            ServerPlayNetworking.send(player, new RaidHudAlertPayload(RaidHudAlertPayload.Kind.HINT, message,
                    Component.empty(), 0xFFFFD27A));
        } else {
            player.displayClientMessage(message, true);
        }
    }

    /** Removes the panel and the vanilla bar from every screen and forgets the message history (boss gone or reset). */
    void clear() {
        if (objectiveBar != null) {
            objectiveBar.removeAllPlayers();
            objectiveBar.setVisible(false);
        }
        if (boss.level() instanceof ServerLevel level && level.getServer() != null) {
            for (UUID id : panelViewers) {
                ServerPlayer sp = level.getServer().getPlayerList().getPlayer(id);
                if (sp != null && hasCustomHud(sp)) {
                    ServerPlayNetworking.send(sp, RaidHudAlertPayload.clear());
                }
            }
        }
        panelViewers.clear();
        lastWarning.clear();
        lastHint.clear();
    }
}
