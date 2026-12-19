package net.ledok.mobs_ld.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Audit M3: a config typo must never wipe an admin's values, and out-of-range values must not break the maths. */
class ConfigFilesTest {
    @TempDir
    Path dir;

    @Test
    void aFileThatDoesNotParseIsLeftAloneAndThePreviousValuesStay() throws Exception {
        Path file = dir.resolve("mobs_ld_damage.json");
        Files.writeString(file, "{ \"capsEnabled\": true, \"capOfTargetMaxHealth\": 0.3 }");
        DamageConfig tuned = DamageConfig.load(file, null);
        assertTrue(tuned.capsEnabled);
        assertEquals(0.3, tuned.capOfTargetMaxHealth);
        assertNull(DamageConfig.lastError());

        String broken = "{ \"capsEnabled\": true, \"capOfTargetMaxHealth\": 0.3, }}";
        Files.writeString(file, broken);
        DamageConfig reloaded = DamageConfig.load(file, tuned);
        assertSame(tuned, reloaded, "the values loaded before stay in use");
        assertEquals(broken, Files.readString(file), "the file is not overwritten");
        assertNotNull(DamageConfig.lastError());

        DamageConfig firstStart = DamageConfig.load(file, null);
        assertEquals(0.40, firstStart.capOfTargetMaxHealth, "a first start with a broken file uses the defaults");
        assertEquals(broken, Files.readString(file));
    }

    @Test
    void outOfRangeCapsFallBackOneByOne() throws Exception {
        Path file = dir.resolve("mobs_ld_damage.json");
        Files.writeString(file, "{ \"capsEnabled\": true, \"capOfTargetMaxHealth\": -0.5, \"bossCapOfTargetMaxHealth\": 0.7 }");
        DamageConfig cfg = DamageConfig.load(file, null);
        assertEquals(0.40, cfg.capOfTargetMaxHealth, "a negative cap would heal players");
        assertEquals(0.7, cfg.bossCapOfTargetMaxHealth, "the valid value is kept");
        Files.writeString(file, "{ \"capOfTargetMaxHealth\": 0 }");
        assertEquals(0.40, DamageConfig.load(file, null).capOfTargetMaxHealth, "0 would make players immune");
    }

    @Test
    void threatConfigIsGuardedTheSameWay() throws Exception {
        Path file = dir.resolve("mobs_ld_threat.json");
        Files.writeString(file, "{ \"maxThreat\": 0, \"threatPerDamage\": 2.5, \"healThreatRadius\": -1, \"decoyEntities\": null }");
        ThreatConfig cfg = ThreatConfig.load(file, null);
        assertEquals(1.0e12, cfg.maxThreat);
        assertEquals(2.5, cfg.threatPerDamage);
        assertEquals(32.0, cfg.healThreatRadius);
        assertNotNull(cfg.decoyEntities);

        Files.writeString(file, "not json at all {");
        assertSame(cfg, ThreatConfig.load(file, cfg));
        assertEquals("not json at all {", Files.readString(file));
    }

    @Test
    void aMissingFileIsWrittenWithTheDefaults() {
        Path file = dir.resolve("mobs_ld_damage.json");
        DamageConfig cfg = DamageConfig.load(file, null);
        assertEquals(0.40, cfg.capOfTargetMaxHealth);
        assertTrue(Files.exists(file));
    }
}
