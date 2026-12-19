package net.ledok.mobs_ld.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.ledok.mobs_ld.MobsLdMod;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Mob damage caps, persisted to {@code config/mobs_ld_damage.json} (loaded lazily, rewritten so new fields backfill).
 * Off by default: then only an attack profile's own {@code cap_of_target_max_health} caps anything.
 */
public final class DamageConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static DamageConfig instance;
    /** Why the file could not be read at the last load, or null (shown by {@code /mobs_ld damage config}). */
    private static @Nullable String lastError;

    /** Caps every mob's hits on players at the shares below (an attack profile's own cap still wins). */
    public boolean capsEnabled = false;

    /** One hit of a normal mob takes at most this share of the player's max health, before armour. */
    public double capOfTargetMaxHealth = 0.40;

    /** The same for bosses (#c:bosses, or a Mobs_LD behaviour with a boss block). */
    public double bossCapOfTargetMaxHealth = 0.60;

    public static DamageConfig get() {
        if (instance == null) {
            instance = load(path(), null);
        }
        return instance;
    }

    /** Reads the file again ({@code /mobs_ld damage config}); a file that does not parse keeps the current values. */
    public static DamageConfig reload() {
        instance = load(path(), instance);
        return instance;
    }

    /** Why the file could not be read at the last load, or null if it was read (or did not exist). */
    public static @Nullable String lastError() {
        return lastError;
    }

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve(MobsLdMod.MOD_ID + "_damage.json");
    }

    /**
     * The config in {@code path}. A file that does not parse is left untouched and {@code previous} (or the defaults
     * on the first load) is kept; a readable file has out-of-range values replaced by their defaults and is rewritten
     * so new fields backfill.
     */
    static DamageConfig load(Path path, @Nullable DamageConfig previous) {
        ConfigFiles.Result<DamageConfig> read = ConfigFiles.read(path, DamageConfig.class, GSON);
        if (read.error() != null) {
            lastError = read.error();
            ConfigFiles.logUnreadable(path, read.error(), previous != null);
            return previous != null ? previous : new DamageConfig();
        }
        lastError = null;
        DamageConfig cfg = read.config() != null ? read.config() : new DamageConfig();
        cfg.sanitize(path);
        cfg.save(path);
        return cfg;
    }

    /** A cap of 0 would make players immune to mobs and a negative one would heal them: both fall back. */
    private void sanitize(Path path) {
        DamageConfig defaults = new DamageConfig();
        capOfTargetMaxHealth = ConfigFiles.above(path, "capOfTargetMaxHealth", capOfTargetMaxHealth, 0.0, 1.0,
                defaults.capOfTargetMaxHealth);
        bossCapOfTargetMaxHealth = ConfigFiles.above(path, "bossCapOfTargetMaxHealth", bossCapOfTargetMaxHealth, 0.0,
                1.0, defaults.bossCapOfTargetMaxHealth);
    }

    public void save() {
        save(path());
    }

    private void save(Path path) {
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(this));
        } catch (IOException e) {
            ConfigFiles.LOGGER.warn("Mobs_LD: could not write {}: {}", path, e.getMessage());
        }
    }

    private DamageConfig() {
    }
}
