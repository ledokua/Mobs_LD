package net.ledok.mobs_ld.network;

import net.ledok.mobs_ld.MobsLdMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * The raid boss's live HUD state, sent a few times a second to fighters in range: the phase, the stage name, the current
 * goal with its progress, and the countdown bars of upcoming and running mechanics (in the spirit of WoW boss-mod
 * timers). The client draws it as its own panel and counts the timers down between packets; it hides the panel when
 * packets stop.
 *
 * @param phase    boss phase, 1-based
 * @param header   short stage name ("Leg clamps", "Heart")
 * @param goal     what the raid must do now, with counts
 * @param progress fill of the goal bar, 0..1
 * @param color    ARGB accent colour of the goal bar
 * @param timers   countdown bars, any order (the client sorts them)
 */
public record RaidHudStatePayload(int phase, Component header, Component goal, float progress, int color,
                                  List<Timer> timers) implements CustomPacketPayload {
    public static final Type<RaidHudStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "raid_hud_state"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RaidHudStatePayload> CODEC =
            StreamCodec.of(RaidHudStatePayload::write, RaidHudStatePayload::read);
    private static final int MAX_TIMERS = 8;

    /**
     * One countdown bar.
     *
     * @param id        stable id, so the client keeps a bar's place and its local countdown across packets
     * @param label     what happens when it runs out
     * @param remaining ticks left (or, for a charge, ticks still missing)
     * @param total     ticks of the full bar
     * @param color     ARGB bar colour
     * @param counting  true when the client should count {@code remaining} down by itself between packets; false for
     *                  a bar the server drives (a channel that fills only while players stand in it)
     * @param urgent    the raid must act now (the bar pulses)
     */
    public record Timer(String id, Component label, int remaining, int total, int color, boolean counting,
                        boolean urgent) {
    }

    private static void write(RegistryFriendlyByteBuf buf, RaidHudStatePayload payload) {
        buf.writeVarInt(payload.phase);
        ComponentSerialization.STREAM_CODEC.encode(buf, payload.header);
        ComponentSerialization.STREAM_CODEC.encode(buf, payload.goal);
        buf.writeFloat(payload.progress);
        buf.writeInt(payload.color);
        int count = Math.min(MAX_TIMERS, payload.timers.size());
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            Timer timer = payload.timers.get(i);
            buf.writeUtf(timer.id, 32);
            ComponentSerialization.STREAM_CODEC.encode(buf, timer.label);
            buf.writeVarInt(Math.max(0, timer.remaining));
            buf.writeVarInt(Math.max(1, timer.total));
            buf.writeInt(timer.color);
            buf.writeBoolean(timer.counting);
            buf.writeBoolean(timer.urgent);
        }
    }

    private static RaidHudStatePayload read(RegistryFriendlyByteBuf buf) {
        int phase = buf.readVarInt();
        Component header = ComponentSerialization.STREAM_CODEC.decode(buf);
        Component goal = ComponentSerialization.STREAM_CODEC.decode(buf);
        float progress = buf.readFloat();
        int color = buf.readInt();
        int count = Math.min(MAX_TIMERS, buf.readVarInt());
        List<Timer> timers = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            timers.add(new Timer(buf.readUtf(32), ComponentSerialization.STREAM_CODEC.decode(buf), buf.readVarInt(),
                    buf.readVarInt(), buf.readInt(), buf.readBoolean(), buf.readBoolean()));
        }
        return new RaidHudStatePayload(phase, header, goal, progress, color, timers);
    }

    @Override
    public Type<RaidHudStatePayload> type() {
        return TYPE;
    }
}
