# Krampus (`mobs_ld:krampus`) & Present Summons — Model Hand-off Notes

## Krampus (`krampus`)
- **Hitbox:** `1.8` wide x `3.85` tall, eye height `3.15` blocks (`death_ticks: 52`).
- **Walk speed:** `3.0` blocks per walk cycle (`walk` clip is `1.2s`); melee standoff `2.8` blocks.
- **Rig:** 34 bones under single `root`, including look-at `head` bone and 8 marker bones (`fx_feet`, `fx_basket`, `fx_eye_r`, `fx_eye_l`, `fx_mouth`, `hit_horns`, `hit_rod_tip`, `hit_bells`).
- **Textures:** `256x256` base (`krampus.png`) + emissive glowmask (`krampus_glowmask.png`) + enraged frost-ember Phase 2/3 variant (`krampus_phase2.png`, `krampus_phase2_glowmask.png`).
- **19 Combat & Lifecycle Clips (all 1:1 locked VFX matched, zero player status effects):**
  - Lifecycle (5): `idle`, `walk`, `spawn`, `hurt`, `death`.
  - `birch_whip` (`1.65s`): 0.82s coil windup -> forward lunge cleave at `0.90s` (`cone r=4.5, 120 deg`, `slash_arc`).
  - `bell_slam` (`1.90s`): 0.95s overhead jingle windup -> forward smash at `1.10s` (`circle r=2.8, offset=2.8` — zero rear bleed, `ground_fracture`), `vulnerable` `1.25s..1.85s`.
  - `double_lash` (`2.45s`): two-beat combo — birch cone (`0.90s`, `0.78s` windup) + re-aimed bell counter-cone (`1.75s`, `0.80s` windup), `vulnerable` `1.88s..2.40s`.
  - `hoof_kick` (`1.65s`): anti-backcamp rear double goat-hoof kick (`when.behind`, `rotate=180`, `cone r=4.6, 120 deg`, `0.85s` windup, `slash_arc`).
  - `horn_charge` (`2.50s`): double hoof-paw telegraph (`0.05s..1.00s`) -> bull charge dash (`width=2.0`, `lance_lunge` 1:1 rails, wall stagger), `vulnerable` `1.88s..2.45s`.
  - `goat_leap` (`2.25s`): coiled alpine spring leap (`at=0.70, until=1.45, height=3.2, radius=3.4`, `nova_dome` locked `1.30s` windup, auto-cancels on wall collision), `vulnerable` `1.60s..2.20s`.
  - `winter_gale` (`2.10s`): chest-inhale blizzard breath (`cone r=11.5, 85 deg`, `flame_wave` locked `1.00s` windup + horizontal outward `pull` `lift=0.0`).
  - `ice_spike_line` (`2.30s`): hoof-stomp summoning 4 cascading glacier spires (`offset=3, 6, 9, 12`, `once=true`, `amber_spire` locked `0.90s` windup each).
  - `basket_snatch` (`2.60s`, P2–P3): interactive claw grab (`grab` `at=1.00, until=2.20`, `cone r=4.8, 75 deg`, `madness_grasp` locked `0.92s` windup, `rescue_damage=24.0`, throws forward).
  - `chain_whirlwind` (`2.55s`, P2–P3): 720° spinning bell/chain cyclone (horizontal `orbit` `pull` `lift=0.0` + twin `circle r=5.4` hits with locked `vortex_slash`), `vulnerable` `2.00s..2.52s`.
  - `gift_toss` (`2.40s`): 3-wave backpack throw (`0.55s`, `1.05s`, `1.55s`) launching **6 (P1) / 8 (P2) / 10 (P3)** presents along parabolic arcs (`launch`).
  - `frost_hurl` (`1.90s`): howling sky-cast summoning `each_fighter` icicles (`1.05s` windup, impact `1.20s`, `meteor_strike`).
  - `bell_toll_aoe` (`3.20s`): 3 well-spaced expanding non-overlapping frost rings (`1.05s`, `1.85s`, `2.65s`, `0.90s` windup each, `shockwave_ring`), `vulnerable` `2.72s..3.18s`.
  - `krampus_wrath_aoe` (`3.20s`): used by `krampus_wrath` (6 radial fissures `widen=0.12` + outer shockwave ring `4.5..14.5`, P2–P3) and Phase 3 climax `midnight_bells` (dual rotating 8-ray frost fissure stars `0 deg` -> `22.5 deg`, `vulnerable` `1.40x`).

## Destructible Present Summons (`krampus_present_{red,green,blue,cursed}`)
- **Hitbox & Durability:** `0.95` x `1.05..1.3` stationary, knockback-immune, fixed `hits_to_break` durability regardless of weapon power or HP scaling: `blue` = **1 hit** (`10 HP`), `green` = **3 hits** (`15 HP`), `red` & `cursed` = **5 hits** (`20 HP`).
- **Clips (7):** `idle`, `walk`, `spawn` (`1.45s`: `0.00..0.85s` airborne tumble spin synced to `launch.duration` -> `0.85..1.45s` squash-and-stretch landing bounce on the block), `hurt` (`0.4s`), `prime` (`0.8s` loop), `attack` (`0.9s` hold), `death` (`0.75s` hold).
- **Signature Mechanic:** Unbroken presents pop after `15.0s` (`16.0s` red, `17.0s` cursed) to heal Krampus **30% max HP** each + stack **Strength** (up to Strength IV) via `effect` (`on: "summoner"`), emitting a hollow dodgeable ring (`inner 2.4`) before despawning.
