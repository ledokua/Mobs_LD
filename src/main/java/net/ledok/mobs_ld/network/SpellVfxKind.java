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
    SNOWMAN_SNOWBALL_LOB("snowman_snowball_lob"),
    /** Molten World-Breaker: clamping twin rows of sculpted obsidian & netherite voxel dragon fangs tearing real ground blocks. */
    DRAGON_MAGMA_CRUNCH("dragon_magma_crunch"),
    /** Molten World-Breaker: sweeping stepped netherite-blackstone pixel reaver blade whipping across the tail arc with torn turf. */
    DRAGON_TAIL_SWEEP("dragon_tail_sweep"),
    /** Molten World-Breaker: layered Minecraft voxel fire-cube torrent roaring out of live fx_mouth over scorched magma tiles. */
    DRAGON_BREATH_STREAM("dragon_breath_stream"),
    /** Molten World-Breaker: hinged split-earth terrain & basalt plates heaving outward over a stepped magma chasm. */
    DRAGON_TECTONIC_RIFT("dragon_tectonic_rift"),
    /** Molten World-Breaker: twin swirling vortex walls of ripped-up real ground blocks and basalt boulders from wingbeats. */
    DRAGON_WING_TEMPEST("dragon_wing_tempest"),
    /** Molten World-Breaker: sculpted stepped obsidian-blackstone volcano crater erupting a towering voxel lava geyser. */
    DRAGON_CALDERA_ERUPT("dragon_caldera_erupt"),
    /** Molten World-Breaker: live aerial fly-by fire stream pouring straight down from flying fx_mouth onto a rolling magma carpet. */
    DRAGON_SKY_NAPALM("dragon_sky_napalm"),
    /** Molten World-Breaker: multi-block composite obsidian-magma Minecraft meteor plunging from the sky and shattering on impact. */
    DRAGON_VOLCANIC_METEOR("dragon_volcanic_meteor"),
    /** Molten World-Breaker: three parallel glowing magma claw-gouge furrows flanked by heaved real ground-block ridges. */
    DRAGON_CLAW_SLASH("dragon_claw_slash"),
    /** Molten World-Breaker: twin closing stepped obsidian-and-magma wing-blade walls clapping together at center. */
    DRAGON_WING_CRUSH("dragon_wing_crush"),
    /** Molten World-Breaker: anti-belly-camping molten caldera press erupting outward beneath his chest and ribs. */
    DRAGON_BELLY_NOVA("dragon_belly_nova"),
    /** Molten World-Breaker: anti-archer RPG target crosshair rune + plunging obsidian-magma lance spears. */
    DRAGON_CINDER_BARRAGE("dragon_cinder_barrage"),
    /** Molten World-Breaker: raid-wide rotating crimson-gold storm octagram calling descending red lightning. */
    DRAGON_STORM_SIGIL("dragon_storm_sigil"),
    /** Molten World-Breaker: Phase 5 Exposed World-Heart apocalyptic golden-crimson cataclysm mandala. */
    DRAGON_HEART_NOVA("dragon_heart_nova"),
    /** Molten World-Breaker: concentric fractured basalt-gold tectonic magma ripple rings. */
    DRAGON_SEISMIC_RIPPLE("dragon_seismic_ripple"),
    /** Molten World-Breaker: alternating cardinal '+' and diagonal 'X' obsidian-magma fissure lanes. */
    DRAGON_CROSS_FISSURE("dragon_cross_fissure"),
    /** Molten World-Breaker: 5-blade feathered fan of razor glowing obsidian wing-scythes with clean safe gaps. */
    DRAGON_OBSIDIAN_BLADE("dragon_obsidian_blade"),
    /** Molten World-Breaker: 360-degree serrated elementium tail-spin cyclone ring with safe inner pocket. */
    DRAGON_TAIL_CYCLONE("dragon_tail_cyclone"),
    /** Molten World-Breaker: 3D jagged obsidian-magma dorsal spikes erupting straight out of his back scales. */
    DRAGON_BACK_SPIKES("dragon_back_spikes"),
    /**
     * Molten World-Breaker: head lowered under his body, a stream of magma poured from his live mouth onto the
     * circle under one leg (drawn first, with its countdown, then a strand, then the pour).
     */
    DRAGON_MAGMA_POUR("dragon_magma_pour");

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

    /** True for the Molten World-Breaker dragon raid boss's volcanic RPG-Series spell VFX. */
    public boolean isDragonBlocky() {
        return switch (this) {
            case DRAGON_MAGMA_CRUNCH, DRAGON_TAIL_SWEEP, DRAGON_BREATH_STREAM,
                 DRAGON_TECTONIC_RIFT, DRAGON_WING_TEMPEST, DRAGON_CALDERA_ERUPT,
                 DRAGON_SKY_NAPALM, DRAGON_VOLCANIC_METEOR, DRAGON_CLAW_SLASH,
                 DRAGON_WING_CRUSH, DRAGON_BELLY_NOVA, DRAGON_CINDER_BARRAGE,
                 DRAGON_STORM_SIGIL, DRAGON_HEART_NOVA, DRAGON_SEISMIC_RIPPLE,
                 DRAGON_CROSS_FISSURE, DRAGON_OBSIDIAN_BLADE, DRAGON_TAIL_CYCLONE,
                 DRAGON_BACK_SPIKES, DRAGON_MAGMA_POUR -> true;
            default -> false;
        };
    }

    /** True for purely block-based Minecraft VFX (Krampus + Snowmen + Dragon) that bypass smooth neon ribbons completely. */
    public boolean isPureBlocky() {
        return isKrampusBlocky() || isSnowmanBlocky() || isDragonBlocky();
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
