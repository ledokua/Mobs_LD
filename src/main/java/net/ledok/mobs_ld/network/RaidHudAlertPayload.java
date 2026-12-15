package net.ledok.mobs_ld.network;

import net.ledok.mobs_ld.MobsLdMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * A one-off message for the raid HUD, only for the player a mechanic is about. The client shows each {@link Kind} in
 * its own small place, so it never fights over vanilla titles or the action bar with other mods.
 *
 * @param kind     where and how it is shown
 * @param title    the main line
 * @param subtitle a second, smaller line (may be empty)
 * @param color    ARGB accent colour (alert frame)
 */
public record RaidHudAlertPayload(Kind kind, Component title, Component subtitle, int color)
        implements CustomPacketPayload {
    public static final Type<RaidHudAlertPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(MobsLdMod.MOD_ID, "raid_hud_alert"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RaidHudAlertPayload> CODEC =
            StreamCodec.of(RaidHudAlertPayload::write, RaidHudAlertPayload::read);

    public enum Kind {
        /** Only for this player: a small framed, pulsing alert just above the crosshair. */
        PERSONAL,
        /** Low-priority hint above the hotbar (why a hit did nothing, where to go). */
        HINT,
        /** The fight is over or the player left: clear everything at once. */
        CLEAR
    }

    public static RaidHudAlertPayload clear() {
        return new RaidHudAlertPayload(Kind.CLEAR, Component.empty(), Component.empty(), 0);
    }

    private static void write(RegistryFriendlyByteBuf buf, RaidHudAlertPayload payload) {
        buf.writeEnum(payload.kind);
        ComponentSerialization.STREAM_CODEC.encode(buf, payload.title);
        ComponentSerialization.STREAM_CODEC.encode(buf, payload.subtitle);
        buf.writeInt(payload.color);
    }

    private static RaidHudAlertPayload read(RegistryFriendlyByteBuf buf) {
        return new RaidHudAlertPayload(buf.readEnum(Kind.class), ComponentSerialization.STREAM_CODEC.decode(buf),
                ComponentSerialization.STREAM_CODEC.decode(buf), buf.readInt());
    }

    @Override
    public Type<RaidHudAlertPayload> type() {
        return TYPE;
    }
}
