package net.ledok.mobs_ld.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.ledok.mobs_ld.MobsLdMod;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Tunables for the aggro/threat system, persisted to {@code config/mobs_ld_threat.json}. Loaded lazily on
 * first access and rewritten so new fields backfill into an existing file.
 */
public final class ThreatConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static volatile ThreatConfig instance;

    /** Threat points generated per point of damage a player deals to a threat-tracking mob. */
    public double threatPerDamage = 1.0;

    /**
     * Multiplier step per taunt level: level N snaps the caster to {@code top * (1 + step * N)}.
     * 0.3 -> level 1 = 1.3x, level 2 = 1.6x, level 3 = 1.9x.
     */
    public double tauntMultiplierStep = 0.3;

    /**
     * Multiplier step per provoke level, same formula as the taunt step. 0.5 -> level 1 = 1.5x, level 2 = 2.0x.
     * Provoke is deliberately stronger so a thrown provoke can override and out-threat an active taunt.
     */
    public double provokeMultiplierStep = 0.5;

    /**
     * Ticks a thrown provoke hard-overrides everything (including an active taunt lock). When this window lapses,
     * a still-active taunt automatically reclaims the mob. 20 ticks = 1 second; 60 = 3 seconds.
     */
    public int provokeOverrideTicks = 60;

    /**
     * When true (and Spell Engine is installed), Spell Engine's AGGRO impact feeds the threat system instead of
     * being undone next tick: SET = a single-mob provoke by the caster, CLEAR = the cleared player's threat and
     * control on that mob are dropped, so it moves to the next player.
     */
    public boolean spellEngineAggro = true;

    /** Provoke amplifier used for Spell Engine AGGRO SET (0 = level 1, i.e. {@code 1 + provokeMultiplierStep}). */
    public int spellEngineAggroAmplifier = 0;

    /** Horizontal radius (blocks) around the taunting player within which mobs are provoked. */
    public double tauntRadius = 10.0;

    /** Threat lost per second while a mob is actively threat-targeting (0 = threat never decays). */
    public double threatDecayPerSecond = 0.0;

    /**
     * Hard ceiling on any single holder's threat against a mob. Far above any legitimate damage total, but a
     * safety rail against pathological/exploited values — kept low enough that taunt multiplication never
     * overflows to {@code Infinity}. Raise only if you genuinely run damage numbers near this.
     */
    public double maxThreat = 1.0e12;

    /**
     * MMO-style summon threat. When true, damage from a player-owned entity (tamed wolf, Spell Engine summon)
     * builds threat for that summon itself, so it can pull and tank mobs; an untargetable summon's threat goes to
     * its owner. When false, summon damage generates no threat at all (players only).
     */
    public boolean summonThreat = true;

    /**
     * Share of a targetable summon's threat that its owner also earns, on top of the summon's own (0.33 = a third).
     * The summon can pull mobs off a player who stays out of the fight, and the owner still draws some aggro for it.
     * Applies to damage, heal, buff and debuff threat; 0 turns it off. Untargetable summons already pass all of
     * their threat to the owner.
     */
    public double summonOwnerThreatShare = 0.33;

    /**
     * Decoys: entity types that pull mobs onto themselves by setting the mob's target (Archers Expansion's Alter Ego
     * does so every second for mobs within 12 blocks). Threat targeting used to take the mob back on the next tick;
     * now a mob whose target becomes a decoy treats it as a provoke from the decoy (out-threats everyone by
     * {@link #provokeMultiplierStep}, holds for {@link #provokeOverrideTicks}, renewed while the decoy keeps it).
     * Empty = decoys get no threat.
     */
    public List<String> decoyEntities = new ArrayList<>(List.of("archers_expansion:alter_ego"));

    /** Archers Expansion's Alter Ego copies spawn with their caster's current health (theirs is 20). */
    public boolean decoyCopiesOwnerHealth = true;

    /**
     * MMO-style heal threat: threat the healer earns per point of health actually restored (overheal earns nothing).
     * Every mob already fighting the healed player or summon, within {@link #healThreatRadius} of it, adds it to the
     * healer, so a healer keeping the tank up draws attention but never pulls mobs that are not in the fight.
     * 0 turns heal threat off. Sources: Spell Engine heal spells and healing potions thrown or drunk by a player.
     */
    public double threatPerHeal = 0.5;

    /** Blocks around the healed (or buffed) entity within which fighting mobs register the heal or buff. */
    public double healThreatRadius = 32.0;

    /**
     * Threat per effect level (amplifier + 1) for a harmful effect a player or summon puts on a mob (Spell Engine
     * debuffs, splash/lingering potions, tipped arrows). Debuffing a mob is attacking it, so it can pull the mob.
     * Only a new application counts: refreshing an effect that is still running earns nothing. 0 = off.
     */
    public double threatPerDebuff = 10.0;

    /**
     * Threat per effect level for a beneficial effect a player or summon puts on another player or summon, credited
     * by every mob already fighting the buffed one (as for heals). Buffs on oneself (own potions, gear, relics) and
     * refreshes of a running effect earn nothing. 0 = off.
     */
    public double threatPerBuff = 5.0;

    /** When true, vanilla (and other mods') mobs also get the threat-targeting goal. This mod's own mobs always do. */
    public boolean affectVanillaMobs = true;

    /** When {@link #affectVanillaMobs} is on, restrict it to hostile {@code Monster}s so passive/neutral mobs are left alone. */
    public boolean vanillaMonstersOnly = true;

    private transient List<String> decoySource;
    private transient Set<EntityType<?>> decoyTypes = Set.of();

    /** Whether {@code entity} is one of {@link #decoyEntities}. */
    public boolean isDecoy(Entity entity) {
        if (decoySource != decoyEntities) {
            Set<EntityType<?>> types = new HashSet<>();
            if (decoyEntities != null) {
                for (String id : decoyEntities) {
                    ResourceLocation key = ResourceLocation.tryParse(id);
                    if (key != null) {
                        BuiltInRegistries.ENTITY_TYPE.getOptional(key).ifPresent(types::add);
                    }
                }
            }
            decoyTypes = types;
            decoySource = decoyEntities;
        }
        return decoyTypes.contains(entity.getType());
    }

    public static synchronized ThreatConfig get() {
        if (instance == null) {
            instance = load(path(), null);
        }
        return instance;
    }

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve(MobsLdMod.MOD_ID + "_threat.json");
    }

    /**
     * The config in {@code path}. A file that does not parse is left untouched and {@code previous} (or the defaults
     * on the first load) is kept; a readable file has out-of-range values replaced by their defaults and is rewritten
     * so new fields backfill.
     */
    static ThreatConfig load(Path path, @Nullable ThreatConfig previous) {
        ConfigFiles.Result<ThreatConfig> read = ConfigFiles.read(path, ThreatConfig.class, GSON);
        if (read.error() != null) {
            ConfigFiles.logUnreadable(path, read.error(), previous != null);
            return previous != null ? previous : new ThreatConfig();
        }
        ThreatConfig cfg = read.config() != null ? read.config() : new ThreatConfig();
        cfg.sanitize(path);
        cfg.save(path);
        return cfg;
    }

    /**
     * Rates, radii and windows below 0 (or not finite), and a {@link #maxThreat} of 0 or less, would break the threat
     * maths (a clamp that zeroes every table, threat that grows when it should decay): each falls back on its own.
     */
    private void sanitize(Path path) {
        ThreatConfig d = new ThreatConfig();
        double big = 1.0e15;
        threatPerDamage = ConfigFiles.range(path, "threatPerDamage", threatPerDamage, 0.0, big, d.threatPerDamage);
        tauntMultiplierStep = ConfigFiles.range(path, "tauntMultiplierStep", tauntMultiplierStep, 0.0, 100.0,
                d.tauntMultiplierStep);
        provokeMultiplierStep = ConfigFiles.range(path, "provokeMultiplierStep", provokeMultiplierStep, 0.0, 100.0,
                d.provokeMultiplierStep);
        provokeOverrideTicks = ConfigFiles.range(path, "provokeOverrideTicks", provokeOverrideTicks, 0, 72000,
                d.provokeOverrideTicks);
        spellEngineAggroAmplifier = ConfigFiles.range(path, "spellEngineAggroAmplifier", spellEngineAggroAmplifier,
                0, 255, d.spellEngineAggroAmplifier);
        tauntRadius = ConfigFiles.range(path, "tauntRadius", tauntRadius, 0.0, 128.0, d.tauntRadius);
        threatDecayPerSecond = ConfigFiles.range(path, "threatDecayPerSecond", threatDecayPerSecond, 0.0, big,
                d.threatDecayPerSecond);
        maxThreat = ConfigFiles.above(path, "maxThreat", maxThreat, 0.0, 1.0e300, d.maxThreat);
        summonOwnerThreatShare = ConfigFiles.range(path, "summonOwnerThreatShare", summonOwnerThreatShare, 0.0, 1.0,
                d.summonOwnerThreatShare);
        threatPerHeal = ConfigFiles.range(path, "threatPerHeal", threatPerHeal, 0.0, big, d.threatPerHeal);
        healThreatRadius = ConfigFiles.range(path, "healThreatRadius", healThreatRadius, 0.0, 128.0,
                d.healThreatRadius);
        threatPerDebuff = ConfigFiles.range(path, "threatPerDebuff", threatPerDebuff, 0.0, big, d.threatPerDebuff);
        threatPerBuff = ConfigFiles.range(path, "threatPerBuff", threatPerBuff, 0.0, big, d.threatPerBuff);
        if (decoyEntities == null) {
            decoyEntities = new ArrayList<>();
        }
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

    private ThreatConfig() {
    }
}
