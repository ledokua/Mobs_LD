package net.ledok.mobs_ld.mob.behaviour;

import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import net.ledok.mobs_ld.mob.behaviour.event.HitSpec;
import net.ledok.mobs_ld.mob.behaviour.event.HomingEvent;
import net.ledok.mobs_ld.mob.damage.AttackProfile;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The 2026-12-20 audit's low findings that can be checked without a world (L14, L16, L21, L22). */
class LowFindingsTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static <T> boolean parses(Codec<T> codec, String json) {
        return codec.parse(JsonOps.INSTANCE, JsonParser.parseString(json)).result().isPresent();
    }

    private static <T> boolean parses(MapCodec<T> codec, String json) {
        return parses(codec.codec(), json);
    }

    @Test
    void numbersHaveRanges() {
        assertTrue(parses(Shape.CODEC, "{ \"type\": \"circle\", \"radius\": 40 }"));
        assertFalse(parses(Shape.CODEC, "{ \"type\": \"circle\", \"radius\": 1e9 }"), "millions of points");
        assertFalse(parses(Shape.CODEC, "{ \"type\": \"circle\", \"radius\": -1 }"));
        assertFalse(parses(Shape.CODEC, "{ \"type\": \"rays\", \"count\": 100000, \"length\": 5, \"width\": 1 }"));
        assertTrue(parses(HitSpec.EffectSpec.CODEC, "{ \"id\": \"minecraft:slowness\", \"duration\": 3, \"amplifier\": 1 }"));
        assertFalse(parses(HitSpec.EffectSpec.CODEC, "{ \"id\": \"minecraft:slowness\", \"duration\": -0.05 }"),
                "a negative duration would become infinite");
        assertFalse(parses(HitSpec.EffectSpec.CODEC, "{ \"id\": \"minecraft:slowness\", \"duration\": 3, \"amplifier\": 999 }"));
    }

    @Test
    void anOrbNeedsATrail() {
        String orb = "{ \"at\": 0, \"entity\": \"orb\", \"speed\": 0.3%s }";
        assertFalse(parses(HomingEvent.CODEC, String.format(orb, "")), "invisible damage");
        assertTrue(parses(HomingEvent.CODEC, String.format(orb, ", \"trail\": \"minecraft:flame\"")));
        assertTrue(parses(HomingEvent.CODEC, "{ \"at\": 0, \"entity\": \"minecraft:shulker_bullet\", \"speed\": 0.3 }"));
    }

    @Test
    void noAttackerNeedsADamageType() {
        assertFalse(parses(AttackProfile.Match.CODEC, "{ \"no_attacker\": true }"), "would resize falls and lava");
        assertTrue(parses(AttackProfile.Match.CODEC, "{ \"no_attacker\": true, \"damage_type\": \"minecraft:magic\" }"));
    }

    @Test
    void rayCountWithoutAZone() {
        assertEquals(2, new Shape.Rays(1, 5.0, 1.0, 0.0).rayCount());
        assertEquals(8, new Shape.Rays(7, 5.0, 1.0, 0.0).rayCount());
        assertEquals(8, new Shape.Rays(8, 5.0, 1.0, 0.0).rayCount());
        assertTrue(new Shape.Rays(4, 10.0, 2.0, 0.0).contains(5.0, 0.0));
        assertFalse(new Shape.Rays(4, 10.0, 2.0, 0.0).contains(5.0, 5.0));
    }
}
