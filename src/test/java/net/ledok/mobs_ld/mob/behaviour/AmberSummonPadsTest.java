package net.ledok.mobs_ld.mob.behaviour;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.ledok.mobs_ld.mob.behaviour.event.SummonEvent;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class AmberSummonPadsTest {
    @Test
    void bothObeliskWavesUseTheAgreedPartyStepsAndKeepTheOverworldCount() throws Exception {
        try (var stream = getClass().getResourceAsStream("/data/mobs_ld/mob_behaviour/amber_brute.json")) {
            assertNotNull(stream);
            JsonObject boss = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            var regular = boss.getAsJsonObject("abilities").getAsJsonObject("raise_monoliths").getAsJsonArray("events");
            var phase = boss.getAsJsonArray("phases").get(1).getAsJsonObject()
                    .getAsJsonObject("transition").getAsJsonArray("events");
            for (var events : java.util.List.of(regular, phase)) {
                JsonObject summon = events.asList().stream().map(event -> event.getAsJsonObject())
                        .filter(event -> event.has("entity")
                                && "mobs_ld:amber_monolith".equals(event.get("entity").getAsString()))
                        .findFirst().orElseThrow();
                SummonEvent event = SummonEvent.CODEC.codec().parse(JsonOps.INSTANCE, summon).getOrThrow();
                assertEquals(3, event.count().roll(1, bound -> 0));
                assertEquals(3, event.maxAlive().at(8));
                SummonEvent.ArenaPads rule = event.arenaPads().orElseThrow();
                int[] expected = {2, 2, 3, 3, 4, 4, 5, 5};
                for (int players = 1; players <= expected.length; players++) {
                    assertEquals(expected[players - 1], rule.count(players));
                }
            }
        }
    }
}
