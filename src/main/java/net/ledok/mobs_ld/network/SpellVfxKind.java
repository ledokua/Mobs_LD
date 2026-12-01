package net.ledok.mobs_ld.network;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;

/**
 * Procedural 3D client-side spell VFX archetypes triggered by {@code vfx} ability events.
 * Wire encoding uses enum ordinal (clamped on decode), so append new kinds at the end to keep protocol stability.
 */
public enum SpellVfxKind implements StringRepresentable {
    /** Curved fiery greatsword crescent slash with optional windup preview arc and tilt. */
    SLASH_ARC("slash_arc"),
    /** Charging lance rings + glowing energy corridor replacing flat ground arrows, bursting into a 3D energy spear. */
    LANCE_LUNGE("lance_lunge"),
    /** Continuous 3D volumetric beam from elevated origin sweeping smoothly across an angular arc. */
    SWEEPING_BEAM("sweeping_beam"),
    /** Swirling blazing corona + counter-rotating arcane rings + converging filaments around a focal point. */
    EYE_CHARGE("eye_charge"),
    /** Rotating arcane ground sigil + blazing descending 3D meteor comet bursting on impact. */
    METEOR_STRIKE("meteor_strike"),
    /** Radiating molten ground cracks erupting into jagged 3D vertical flame curtains along every ray. */
    MAGMA_FISSURES("magma_fissures"),
    /** Contracting charge sphere + glowing perimeter ring exploding into a layered 3D blazing hemisphere dome. */
    NOVA_DOME("nova_dome"),
    /** Expanding 3D rising cylindrical wall of fire & shockwave rings sweeping from inner width to outer radius. */
    SHOCKWAVE_RING("shockwave_ring"),
    /** Traveling 3D curved crescent tsunami of fire surging forward across a cone. */
    FLAME_WAVE("flame_wave"),
    /** Towering rotating vortex column of fire with helical ribbons shooting skyward. */
    FLAME_PILLAR("flame_pillar"),
    /** Full 360-degree spinning double-layered flaming greatsword whirlwind rings. */
    VORTEX_SLASH("vortex_slash"),
    /** Chunky faceted 3D amber crystal stalagmite + side shards bursting up from cracked earth. */
    AMBER_SPIRE("amber_spire"),
    /** Octagonal earthen crack snapping upward into 4 angled amber crystal jaws around a target. */
    AMBER_GEODE_TRAP("amber_geode_trap"),
    /** Radial earthen ground fractures with chunky tilted amber-crust slabs erupting around an impact. */
    GROUND_FRACTURE("ground_fracture"),
    /** Directional fan of chunky tumbling 3D faceted crystal shards launched along parabolic arcs. */
    SHARD_SPRAY("shard_spray"),
    /** Spaced ring of chunky faceted amber crystal spikes erupting across an inner-to-outer band. */
    RESONANCE_RING("resonance_ring"),
    /** Crisp 3-prong physical claw-scratch trails matching a fast melee claw rake. */
    CLAW_RAKE("claw_rake"),
    /** Chunky stepped charred-wood roots with glowing ember tips coiling upward out of cracked soil. */
    ROOT_TENDRILS("root_tendrils"),
    /** Rough volcanic charcoal-and-cinder furnace jet roaring forward from the caster's chest core. */
    CINDER_ERUPTION("cinder_eruption"),
    /** Twin scorched bark-and-ember wheel ruts with tumbling charred splinters along a rolling corridor. */
    ROLL_TRAIL("roll_trail"),
    /** Heaving mound of chunky dark soil clods and glowing cracks churning before an underground ambush. */
    BURROW_MOUND("burrow_mound"),
    /** Concentric blocky ash-and-cinder seismic ground tiles rippling outward from heavy fist drums. */
    DRUM_TREMOR("drum_tremor"),
    /** Roaring cinder-block and heatwave burst erupting out of a split ribcage furnace. */
    RIB_FURNACE("rib_furnace"),
    /** Closing cone of clutching Frenzied Flame tendrils and constricting madness rings for Midra's grab. */
    MADNESS_GRASP("madness_grasp"),
    /** Sleek narrow storm-steel and sunlight-lightning crescent trail for the Nameless King's swordspear swings. */
    SPEAR_ARC("spear_arc"),
    /** Gathering storm-cloud ring discharging a jagged sky-to-earth golden sunlight thunderbolt with ground forks. */
    LIGHTNING_BOLT("lightning_bolt"),
    /** Layered pale-cyan howling wind-shear crescents and storm ribbons surging forward across a cone. */
    STORM_GALE("storm_gale"),
    /** Swirling grey-cyan storm-cloud funnel with orbiting golden static bands for the Nameless King's cyclone. */
    TEMPEST_CYCLONE("tempest_cyclone"),
    /** Elevated storm-cloud halo + crackling cyan-gold plunging lightning streak and impact forks for sky dives. */
    THUNDER_SPEAR_DIVE("thunder_spear_dive"),
    /** Contracting storm-mist updraft sphere erupting into radial golden floor lightning arcs and a cyan wind ring. */
    STORM_NOVA("storm_nova"),
    /** A muted dust crescent following the radius and angle of a broad melee sweep. */
    SAND_SWEEP("sand_sweep"),
    /** Krampus: voxel birch-log/leaves & snow-block splinter snap down a narrow lane. */
    KRAMPUS_BIRCH_SNAP("krampus_birch_snap"),
    /** Krampus: blocky gold-and-spruce alpine bell slamming onto a pixelated snow circle. */
    KRAMPUS_BELL_DROP("krampus_bell_drop"),
    /** Krampus: twin rear hoof kick launching snow, cobblestone, and packed-ice clods backward. */
    KRAMPUS_HOOF_KICK("krampus_hoof_kick"),
    /** Krampus: snowplow horn charge heaving twin packed-ice & snow-block ridges along both rails. */
    KRAMPUS_SNOWPLOW("krampus_snowplow"),
    /** Krampus: tumbling Minecraft coal block arcing from his basket and smashing into coal & snow chunks. */
    KRAMPUS_COAL_TOSS("krampus_coal_toss"),
    /** Krampus: chunky iron-block chain links snapping straight down a narrow lane and reeling back. */
    KRAMPUS_CHAIN_LASH("krampus_chain_lash"),
    /** Krampus: stepped Minecraft packed-ice, blue-ice, and snow-block wall erupting across a rectangle. */
    KRAMPUS_ICE_WALL("krampus_ice_wall"),
    /** Krampus Present: hollow ring burst of real colored wool, gold-ribbon, and snow blocks. */
    KRAMPUS_GIFT_POP("krampus_gift_pop"),
    /** Krampus: hanging stepped blue-ice & packed-ice stalactite anvil dropping onto a pixelated frost circle. */
    KRAMPUS_ICE_DROP("krampus_ice_drop"),
    /** Shovel Snowman: scoops & flings terrain-matched ground blocks + snow clods across a cone, circle, or plow lane. */
    SNOWMAN_SHOVEL_SLAM("snowman_shovel_slam"),
    /** Frost Mage Snowman: stepped packed-ice & blue-ice stalagmites marching along slopes, rings, or overhead drops. */
    SNOWMAN_ICE_SPIKES("snowman_ice_spikes"),
    /** Cursed Antler Snowman: snapping spruce logs, leaves, holly berries & underfoot earth clods across cones, lanes, or roots. */
    SNOWMAN_BRANCH_ERUPT("snowman_branch_erupt"),
    /** Beanie Thrower Snowman: tumbling voxel snow-block snowballs arcing from hand onto a terrain-draped snow splash. */
    SNOWMAN_SNOWBALL_LOB("snowman_snowball_lob");

    public static final Codec<SpellVfxKind> CODEC = StringRepresentable.fromEnum(SpellVfxKind::values);
    private static final SpellVfxKind[] VALUES = values();

    private final String name;

    SpellVfxKind(String name) {
        this.name = name;
    }

    /** True for Krampus's vanilla-Minecraft blocky VFX (real textured blocks + crisp voxel ground grids). */
    public boolean isKrampusBlocky() {
        return switch (this) {
            case KRAMPUS_BIRCH_SNAP, KRAMPUS_BELL_DROP, KRAMPUS_HOOF_KICK, KRAMPUS_SNOWPLOW,
                 KRAMPUS_COAL_TOSS, KRAMPUS_CHAIN_LASH, KRAMPUS_ICE_WALL, KRAMPUS_GIFT_POP,
                 KRAMPUS_ICE_DROP -> true;
            default -> false;
        };
    }

    /** True for the 4 Snowman mobs' vanilla-Minecraft blocky VFX (real textured blocks + terrain-draped voxel grids). */
    public boolean isSnowmanBlocky() {
        return switch (this) {
            case SNOWMAN_SHOVEL_SLAM, SNOWMAN_ICE_SPIKES, SNOWMAN_BRANCH_ERUPT, SNOWMAN_SNOWBALL_LOB -> true;
            default -> false;
        };
    }

    /** True for purely block-based Minecraft VFX (Krampus + Snowmen) that bypass smooth neon ribbons completely. */
    public boolean isPureBlocky() {
        return isKrampusBlocky() || isSnowmanBlocky();
    }

    /**
     * True for existing boss VFX that receive additional real Minecraft textured-block world geometry (heaved ground
     * slabs, amber/basalt/magma/ice/stone chunks, swirling debris) so every attack feels natively Minecraft.
     */
    public boolean hasVanillaBlockAccent() {
        return switch (this) {
            case METEOR_STRIKE, MAGMA_FISSURES, NOVA_DOME, SHOCKWAVE_RING, FLAME_WAVE, FLAME_PILLAR,
                 AMBER_SPIRE, AMBER_GEODE_TRAP, GROUND_FRACTURE, SHARD_SPRAY, RESONANCE_RING,
                 ROOT_TENDRILS, CINDER_ERUPTION, ROLL_TRAIL, BURROW_MOUND, DRUM_TREMOR, RIB_FURNACE,
                 LIGHTNING_BOLT, STORM_GALE, TEMPEST_CYCLONE, THUNDER_SPEAR_DIVE, STORM_NOVA,
                 SAND_SWEEP -> true;
            default -> false;
        };
    }

    @Override
    public String getSerializedName() {
        return name;
    }

    public static SpellVfxKind byId(int id) {
        if (id < 0 || id >= VALUES.length) {
            return SLASH_ARC;
        }
        return VALUES[id];
    }
}
