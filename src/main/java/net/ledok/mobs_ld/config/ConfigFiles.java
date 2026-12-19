package net.ledok.mobs_ld.config;

import com.google.gson.Gson;
import com.mojang.logging.LogUtils;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads Mobs_LD's small Gson config files so that a typo never costs an admin their values. A file that does not parse
 * is left exactly as it is (the admin fixes it and reloads) and the caller keeps what it had; before this, a parse
 * error silently fell back to the defaults and wrote them over the file. Values out of range are logged and replaced
 * by that field's default, one by one, so one bad number does not undo the rest.
 */
final class ConfigFiles {
    static final Logger LOGGER = LogUtils.getLogger();

    /**
     * What reading a config file gave: {@code config} null when the file is missing or empty, {@code error} set when
     * it exists but could not be read or parsed.
     */
    record Result<T>(@Nullable T config, @Nullable String error) {
    }

    static <T> Result<T> read(Path path, Class<T> type, Gson gson) {
        if (!Files.exists(path)) {
            return new Result<>(null, null);
        }
        try (Reader reader = Files.newBufferedReader(path)) {
            return new Result<>(gson.fromJson(reader, type), null);
        } catch (Exception e) {
            String message = e.getMessage();
            return new Result<>(null, message == null || message.isBlank() ? e.getClass().getSimpleName() : message);
        }
    }

    /** {@code value} if it is finite and within [min, max], else {@code fallback} (logged). */
    static double range(Path path, String field, double value, double min, double max, double fallback) {
        if (Double.isFinite(value) && value >= min && value <= max) {
            return value;
        }
        LOGGER.warn("Mobs_LD: {} has {} = {}, outside {} .. {}; using {}", path.getFileName(), field, value, min, max,
                fallback);
        return fallback;
    }

    /** {@code value} if it is finite, above {@code min} (exclusive) and at most {@code max}, else {@code fallback}. */
    static double above(Path path, String field, double value, double min, double max, double fallback) {
        if (Double.isFinite(value) && value > min && value <= max) {
            return value;
        }
        LOGGER.warn("Mobs_LD: {} has {} = {}, must be above {} and at most {}; using {}", path.getFileName(), field,
                value, min, max, fallback);
        return fallback;
    }

    /** {@code value} if it is within [min, max], else {@code fallback} (logged). */
    static int range(Path path, String field, int value, int min, int max, int fallback) {
        if (value >= min && value <= max) {
            return value;
        }
        LOGGER.warn("Mobs_LD: {} has {} = {}, outside {} .. {}; using {}", path.getFileName(), field, value, min, max,
                fallback);
        return fallback;
    }

    static void logUnreadable(Path path, String error, boolean hadValues) {
        LOGGER.error("Mobs_LD: {} could not be read and was left untouched; {} until it is fixed: {}", path,
                hadValues ? "the values loaded before stay in use" : "the defaults are used", error);
    }

    private ConfigFiles() {
    }
}
