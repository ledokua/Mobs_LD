# Krampus (`mobs_ld:krampus`) & Present Summons — Model Hand-off Notes

## Krampus (`krampus`)
- **Hitbox:** `1.8` wide x `3.85` tall, eye height `3.15` blocks (`death_ticks: 52`).
- **Walk speed:** `3.0` blocks per walk cycle (`walk` clip is `1.2s`); melee standoff `2.8` blocks.
- **Rig:** 34 bones under single `root`, including look-at `head` bone and 8 marker bones (`fx_feet`, `fx_basket`, `fx_eye_r`, `fx_eye_l`, `fx_mouth`, `hit_horns`, `hit_rod_tip`, `hit_bells`).
- **Textures:** `256x256` base (`krampus.png`) + emissive glowmask (`krampus_glowmask.png`) + enraged frost-ember Phase 2/3 variant (`krampus_phase2.png`, `krampus_phase2_glowmask.png`).
- **Minecraft-Style Exclusive Combat Kit (19 animations, 8 exclusive textured-block 3D VFX, zero overlap with other bosses):**
  - `birch_switch` (`birch_whip`, `1.65s`): narrow `2.2 x 4.6` birch-twig snap (`krampus_birch_snap` — `BIRCH_LOG` + `BIRCH_LEAVES` + `SNOW_BLOCK`).
  - `bell_toll_slam` (`bell_slam`, `1.90s`): twin left/right brass bell drops (`side=±2.2, offset=3.0, r=2.1`) leaving a SAFE CENTER GAP (`krampus_bell_drop` — giant `GOLD_BLOCK` + `SPRUCE_LOG` alpine bells), `vulnerable` `1.25s..1.85s`.
  - `hoof_back_kick` (`hoof_kick`, `1.65s`): anti-backcamp rear double-hoof kick (`when.behind`, `rotate=180`, `rect 2.6 x 4.6`, `krampus_hoof_kick` — `SNOW_BLOCK` + `COBBLESTONE` + `PACKED_ICE`).
  - `snowplow_trench` (`horn_charge`, `2.50s`): horn-charge snowplow (`dash width=2.2`, wall stagger, `krampus_snowplow` — twin `SNOW_BLOCK` & `PACKED_ICE` snowbanks), `vulnerable` `1.88s..2.45s`.
  - `coal_barrage` (`frost_hurl`, `1.90s`): 3 parabolic `COAL_BLOCK` boulders thrown from Krampus's wicker basket (`fx_basket`) onto `target` + `±3.2` flanks (`krampus_coal_toss`).
  - `chain_snare_yank` (`double_lash`, `2.45s`, P2–P3): linear `13.5m` iron-block chain pull (`krampus_chain_lash` + horizontal inward `pull`) followed by a dodgeable birch snap (`krampus_birch_snap`) and `vulnerable`.
  - `glacier_pincer` / `glacier_pincer_p3` (`krampus_wrath_aoe`, `3.20s`, P2–P3): twin parallel `PACKED_ICE`/`BLUE_ICE` flank walls (`side=±4.0`, center safe!), followed in P3 by a center ice wall (`side=0`, flanks safe!) (`krampus_ice_wall`) and `vulnerable`.
  - `gift_toss_p1/p2/p3` (`gift_toss`, `2.40s`): 3-wave backpack throw launching **6 (P1) / 8 (P2) / 10 (P3)** presents along parabolic arcs (`launch`).

## Destructible Present Summons (`krampus_present_{red,green,blue,cursed}`)
- **Hitbox & Durability:** `0.95` x `1.05..1.3` stationary, knockback-immune, fixed `hits_to_break` durability regardless of weapon power or HP scaling: `blue` = **1 hit** (`10 HP`), `green` = **3 hits** (`15 HP`), `red` & `cursed` = **5 hits** (`20 HP`).
- **Clips (7):** `idle`, `walk`, `spawn` (`1.45s`: `0.00..0.85s` airborne tumble spin synced to `launch.duration` -> `0.85..1.45s` squash-and-stretch landing bounce on the block), `hurt` (`0.4s`), `prime` (`0.8s` loop), `attack` (`0.9s` hold), `death` (`0.75s` hold).
- **Signature Mechanic:** Unbroken presents pop after `15.0s` (`16.0s` red, `17.0s` cursed) to heal Krampus **30% max HP** each + stack **Strength** (up to Strength IV) via `effect` (`on: "summoner"`), emitting a hollow dodgeable ring (`inner 2.4`) before despawning.
