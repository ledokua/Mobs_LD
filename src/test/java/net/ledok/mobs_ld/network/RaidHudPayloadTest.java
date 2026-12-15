package net.ledok.mobs_ld.network;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The World-Breaker raid HUD packets survive the wire, and every panel text they name is translated. */
class RaidHudPayloadTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static RegistryFriendlyByteBuf buffer() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(),
                RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
    }

    @Test
    void statePayloadRoundTripsGoalAndTimers() {
        String r = "mobs_ld.raid.molten_world_breaker.";
        RaidHudStatePayload sent = new RaidHudStatePayload(3,
                Component.translatable(r + "header", 3, Component.translatable(r + "stage.core")),
                Component.translatable(r + "objective.conduits", 1, 2).withStyle(ChatFormatting.GOLD),
                0.5F, 0xFFFF7A1A,
                List.of(new RaidHudStatePayload.Timer("soak", Component.translatable(r + "timer.soak"), 60, 84,
                                0xFF3CEBFF, true, true),
                        new RaidHudStatePayload.Timer("valve_charge", Component.translatable(r + "timer.valve_charge"),
                                20, 44, 0xFFA8FFCE, false, false)));
        RegistryFriendlyByteBuf buf = buffer();
        RaidHudStatePayload.CODEC.encode(buf, sent);
        RaidHudStatePayload got = RaidHudStatePayload.CODEC.decode(buf);
        assertEquals(0, buf.readableBytes(), "Nothing may be left unread");
        assertEquals(sent.phase(), got.phase());
        assertEquals(sent.header(), got.header());
        assertEquals(sent.goal(), got.goal());
        assertEquals(sent.progress(), got.progress(), 1.0e-6F);
        assertEquals(sent.color(), got.color());
        assertEquals(sent.timers(), got.timers());
    }

    @Test
    void alertPayloadRoundTripsEveryKind() {
        for (RaidHudAlertPayload.Kind kind : RaidHudAlertPayload.Kind.values()) {
            RaidHudAlertPayload sent = new RaidHudAlertPayload(kind,
                    Component.translatable("mobs_ld.raid.molten_world_breaker.head.soak"),
                    Component.literal("sub"), 0xFF3CEBFF);
            RegistryFriendlyByteBuf buf = buffer();
            RaidHudAlertPayload.CODEC.encode(buf, sent);
            assertEquals(sent, RaidHudAlertPayload.CODEC.decode(buf));
        }
    }

    @Test
    void everyPanelTextIsTranslated() throws Exception {
        String r = "mobs_ld.raid.molten_world_breaker.";
        List<String> keys = new java.util.ArrayList<>(List.of(r + "header"));
        for (String stage : List.of("shackles", "wounded", "spine", "sky_ride", "stagger", "exposed", "core", "heart")) {
            keys.add(r + "stage." + stage);
        }
        for (String timer : List.of("storm_eye", "soak", "tether", "valve", "valve_charge", "back_open",
                "back_descent", "back_reopen", "split")) {
            keys.add(r + "timer." + timer);
        }
        for (String noun : List.of("shrines", "obelisks", "seals")) {
            keys.add(r + "objective.split." + noun);
        }
        for (String lang : List.of("en_us", "uk_ua")) {
            JsonObject json = read("/assets/mobs_ld/lang/" + lang + ".json");
            for (String key : keys) {
                assertTrue(json.has(key), lang + " is missing " + key);
                // A timer label sits beside its seconds on one short bar: too long and it is cut mid-phrase.
                if (key.startsWith(r + "timer.")) {
                    String label = json.get(key).getAsString();
                    assertTrue(label.length() <= net.ledok.mobs_ld.client.RaidHudOverlay.MAX_TIMER_LABEL_CHARS,
                            lang + " " + key + " is too long for its bar: " + label);
                }
            }
        }
    }

    private static JsonObject read(String path) throws Exception {
        InputStream stream = RaidHudPayloadTest.class.getResourceAsStream(path);
        assertNotNull(stream, "Missing resource: " + path);
        try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
