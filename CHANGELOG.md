# Changelog

## Unreleased
- **Fixes (1.8.4, audit low findings):**
  - Dragon: a player killed on the tick the dragon took its lethal hit no longer heals it and announces "healed"
    (L1); once handed off, no phase `damage_taken`, add shield or ward can refuse or scale a hit (L2); a server stop
    no longer logs a false "moved into an unloaded chunk" warning (L3); telegraphs fading at the hand-off are removed
    instead of staying on the ground through the death sequence (L4).
  - Warden: the chase fallback waits longer after each failed path search (up to 4 s) instead of three searches
    every 5 ticks (L5).
  - Homing shots: queued shots are dropped when their ability is cancelled (stagger, phase change, reset, hand-off),
    and a shot whose owner died lands no hit and no cloud (L6).
  - A boss that is removed (discarded, despawned) takes its summons with it (L7). A summon saved during its launch
    arc gets its gravity back when loaded (L9). A boss destroyed mid-grab lets go of the players it held, with fall
    protection (L10). A boss reloaded mid-fight inside an Arenas run is no longer reset: Arenas owns the run (L13).
  - Gorefist's Rot Warts drop no loot or XP and are bound to him, like every other boss's adds (L8, LeDok's OK).
  - `hits_to_break` (the Krampus presents): only a player's own blow breaks a hit, meaning a melee swing's target or
    a player's projectile; fire, poison, thorns, sweep and spells do nothing (L11, LeDok's choice).
  - Target checks read the damage ledger only when nothing cheaper decides, and stop at the first hit found (L12).
  - Behaviour files: numbers now have ranges (ability `duration` 0-3600 s, `weight` 0-1,000,000, `global_cooldown`,
    stagger, `leash`, `reset_after`, enrage, movement and chase numbers, shape sizes 0-256, `rays.count` 1-128, effect
    `duration` 0-86400 s and `amplifier` 0-255, effect, cloud and trace radii); a value outside is refused at load
    (L14). An empty hit-track bone counts as not baked (L15). A homing `orb` needs a `trail` (L16). An unknown summon
    id is logged once, not on every cast (L17). Attack profiles: `no_attacker` needs a `damage_type` (L21).
  - `mobs_ld_threat.json` loads at startup, not on the first mob built (L20). Beneficial effects only scan for mobs
    to credit threat on when the patient hit or was hit within 30 s (L22). Rays hit tests allocate nothing; damage
    audit files of the same second get `_2`, `_3`; a telegraph entity removes itself after 5 minutes (L22).
  - Client: NaN, Infinity and huge radii in a `shake` instruction are ignored or clamped (L23). Telegraphs sync their
    countdown once and count down on the client, and are tracked within 160 blocks instead of 1024 (L24). Spell VFX
    are cleared on a dimension change; VFX packets go no further than the server's view distance; Snowman and Krampus
    voxel telegraphs use bigger pixels for big shapes instead of being cut at about 6 blocks; Krampus block VFX off
    screen are skipped (L24).
- **Fix (1.8.3, audit M4): a hosted dragon no longer keeps 240 End chunks ticking while nobody is in the End.** 10 s
  after the last player leaves, its two chunk tickets shrink to one small one on its own chunk (25 chunks loaded,
  enough that it stays loaded and saved); they come back in full as soon as a player is in the End, and never shrink
  while it dies. `/mobs_ld brain` shows "(quiet: nobody in the End)". The End Crystal count for the crystal shield now
  asks for End Crystals only, not every entity in a 512-block box.
- **Fix (1.8.3, audit M5): attack profiles' `hits` and `set` ignored the difficulty.** They are Normal numbers and are
  now scaled like vanilla scales a mob's hit on a player (Hard x1.5, Easy min(n / 2 + 1, n)). `multiply` is unchanged.
  No live effect yet: no profiles ship until Eden Loot's table.
- **Fix (1.8.3, audit M6): big telegraphs cost less on the client.** A zone is drawn with at most 128 cells per side
  (bigger zones get bigger pixels: a 22-block ring now uses 0.5-block pixels), its preview and fill share one terrain
  scan, at most 4096 new floor samples are taken per frame (the rest draw flat for a frame or two), the far part of
  big zones is cached instead of scanned every frame, and the row buffers are reused.
- **Fix (1.8.3, audit M7): screen shake follows the Distortion Effects slider** (0% turns it off), moves to a new
  point once per tick and blends between ticks (it was a new random spot every frame, strobe-like at high FPS), and
  in first person never pushes the camera into a block you are standing against.
- **Fix (1.8.2, audit M1): a dragon that vanilla killed before Stellarity's death sequence took it left the End with no exit portal.** A lethal hit while it sits skips vanilla's hold at 1 HP, and vanilla's death phase sets it to 0 over 150 blocks from (or right at) the portal; it then died without `stellarity.to_portal` / `at_portal`, and `exit_portal: false` still suppressed vanilla's portal, gateway and egg. Now the quiet end needs one of the `hand_off` tags; otherwise vanilla's end runs (logged).
- **Fix (1.8.2, audit M2): a plain-number summon or homing `count` / `max_alive` had no limit** (a typo like `5000` spawned that many in one tick). Plain numbers are 0-256 (`count`) and 0-1024 (`max_alive`); scaled counts are clamped to the same limits.
- **Fix (1.8.2, audit M3): a config file that did not parse was silently replaced with the defaults** (`mobs_ld_damage.json`, `mobs_ld_threat.json`). It is now left untouched, the error is logged (and shown by `/mobs_ld damage config`), and the values loaded before stay in use; out-of-range values (a cap of 0 or below made players immune or healed them) fall back to their defaults, logged.
- Live dragon file: Ball of Blight faster (0.15 -> 0.29 blocks/tick, a bit over sprint speed) with an 8°/tick turn limit so a late sidestep dodges it, life 15 s, `amount` 10 -> 300 (players: too easy to dodge, too weak; LeDok wants it to almost one-shot a level-55 paladin).
- **Fix (1.8.1): the dragon's "Crystals Left" bar never showed.** With a host bar (the End fight's), the bar update dropped the adds bar every tick right after the shield tick made it.
- **The World-Breaker scales with his health, paces his phases cleanly, and keeps the screen clear:**
  - Nothing goes to chat and nothing is written across the middle of the screen any more: phase changes and raid-wide
    mechanics only ring a bell. The raid panel at the left is smaller (about a quarter of the screen, at most three
    goal lines and the three most urgent timers; a long stage name is cut at the frame), the alert for the player a
    mechanic targets is one short headline and at most two lines above the crosshair, and hints are one line.
    Timer labels are short enough to sit beside their seconds ("Get off his back" instead of "Back closing — get
    down"), and text the panel still has to cut ends in "..." instead of half a phrase.
  - Raising his health on a server makes the whole raid tougher with it: one player hit takes at most 2% of his max
    health (never less than 1000), on him, on his armour parts and on his Shrines. Parts, Shrines and adds already take
    their health from his.
  - No hit, however big, skips a phase mechanic: until a mechanic is done his health stops just under the line that
    triggers it (87% in the shackles, above 78% on the spine and in the sky ride, just under each Shrine wave and
    phase 3, above 16% until the chest conduits break).
  - Shrines only fall to damage. Their health is 3.5% of his (12% more per extra player), so it grows with his;
    standing in the ring or clicking them no longer breaks them on a fixed timer. The ring fills as the Shrine loses
    health and flares while it is hit.
  - **Enough attacks for the whole raid:** an **Ember Brand** (a meteor circle, 1.6 s to step or roll out, the same
    damage as his meteor on the back) lands under every fighter he has aimed nothing at for a while: 8 s in phase 1,
    down to 5.5 s in phase 5. Up to three brands a second ripple through a big raid, two circles never land close
    enough to stack, and players under his claws, his current target and riders on his back are left to his other
    attacks. On his back, every rider now gets a meteor (it was three or four at most), each still at most once per
    5.5 s.
  - Everything that heals him is a share of his max health, so it scales with whatever health the server sets:
    Shrines 0.35% per second each, conduits 0.6% of theirs per Shrine, armour parts 4% of theirs.
  - **No attack you cannot get out of:** every zone is now small enough, or warned early enough, to sprint and roll
    out of from its deepest point (about 5 blocks a second plus one roll), and a test checks every attack against that.
    - **Leg Pour** replaces his under-belly flame arcs: he lowers his head under his body and pours magma on the ground
      under each leg in turn (front right, front left, hind left, hind right). Each circle shows 1.4 s ahead, a thin
      strand of magma runs from his mouth to the next one just before it lands, and the middle under his belly stays
      clear.
    - Under-belly Meltdown and Underbelly Inferno burn only the belly (7-7.5 blocks instead of 15-16), Earthbreaker
      slams the two front feet instead of a disc in front of him, the Heart Cataclysm and Magma Ripple centres are a
      little smaller, Judgment, Sun Burst and Crimson Nova warn from their first frame with a slightly smaller centre,
      and the Nova no longer drags players into it.
    - The widest sweeps reach a little less (tail whip, wing gale, triple tail thrash, first claw swipe, first spiral
      breath, first wing breath) or warn earlier (later spiral breaths and wing breaths, second tail thrash).
      Damage is unchanged everywhere.
  - **Escalating Shrine waves, reliable collapse windows, and posture knockdown:** Shrine waves are cleanly spaced and
    strictly grow as the dragon's HP falls (78%: 2 Shrines → 67%: 3 → 56%: 4 → 45%: 5 → 36% Core: 6 Obelisks → 16%
    Finale: 7 Final Seals). Breaking all Shrines in Phases 2, 3, and 5 immediately drops his 1/30 armour and slams him
    flat onto his belly for 18 s so players can climb his tail or wings onto his spine (Phase 4 Obelisks unshield and
    blast both Chest Conduits for 15% HP). During open upright combat in Phases 2, 3, and 5, dealing 5.5% of his max HP
    fills his knockdown meter on the raid panel and buckles him flat for another 18 s spine burn; upright dorsal vents
    remain an optional bonus for riders who choose to stay on his rising back.
  - **Per-player 5.5 s overhead attack limiter:** all player-targeted overhead/ground-spawned drops across adds,
    encounter hazards, and boss `each_fighter` abilities share a hard 5.5 s per-player cooldown; Cinder Bats no longer
    drop belly-nova slag circles, every boss ability fires at most one `each_fighter` drop per cast, and `ready_in` no
    longer bypasses the 16–22 s `sky_barrage` cooldown group.
- World-Breaker playtest fixes: the neck and head are now walkable when he is downed and in the sky ride (riders no longer drop through the model); leaving the dragon gives 5 s without fall damage; burning from his hits lasts 1.5-3 s instead of up to 8 s, and the fire overlay sits lower while the raid panel is up; raid buffs no longer spray potion particles; spine-plate and wing-node blasts never shove riders off; Cinder Bats mark a ring for 0.8 s before diving at it; at most two pyromancer telegraphs aim at one raider at a time; the frozen "next mechanic" timer is gone and the HUD keeps centred texts clear of the panel.
- Falling off the World-Breaker no longer hurts, also during the sky ride: the grace is kept per side (client and server no longer overwrite each other's timer), riders are marked as standing on him every tick of the ride, and the landing itself is covered too.
- The vanilla green zombies among his adds are replaced by **Ashen Guardians** (`mobs_ld:ashen_guardian`): charred thralls in a blackened helm with a burning visor. They never hit on contact; in reach they stop, raise the axe and mark a 100° cone for 0.8 s, and only players still inside it are hit. They spread over the raid (at most two cleaves on one player at a time) and never shove players. HP, damage and armour match the old placeholder. Cinder Bats likewise mark at most two dive rings on one player at a time; the rest keep circling.
- **The Molten World-Breaker plays as a readable 6-15 player raid:**
  - Its own raid HUD, drawn by the mod instead of vanilla titles and the action bar:
    - a raid panel on the left with the phase and stage, the current goal with a progress bar (clamps 2/4, spine
      window, vents, Heart), and boss-mod countdown bars for running and upcoming mechanics (Storm Eye, meteor soak,
      tether, cooling valve and its charge, next raid mechanic, back open, closing, and reopening);
    - a framed, pulsing alert above the crosshair for the player a mechanic targets (meteor soak, tether, ground rune,
      crouch, spine-roll rune, anti-flee lightning);
    - hints above the hotbar, for example why the armour shrugged a hit off.
    Players without the mod on their client get the same words through a vanilla boss bar and the action bar.
  - Cinder Bats and Ember Pyromancers have their own look. The bats have obsidian hide, molten wing veins and burning
    eyes. The Pyromancers have a charred skull under a crimson hood, a robe over a magma heart, and burning hands;
    their protection is unchanged. The glowing parts stand out in the storm.
  - Every attack can be read and rolled: each hit warns at least 0.9 s at its fastest phase (phase speeds
    0.94 → 1.15, the fast melee combos and the charge keep their own speed), and the anti-flee lightning, Storm Eye and
    soak blast hit only inside the circle they draw. Storm Eye gives 5 s to reach it.
  - Riders are never thrown off his back: once the back closes their hits do nothing and they are told to walk down
    the tail. His turn steps nudge players aside instead of crushing them, and a failed ground rune no longer deals
    damage.
  - On the back: Pyromancers and Cinder Bats do not push riders, Pyromancers do not spawn on a player, bats spread
    over the raid, and the spine-roll safe rune is larger (4.5).
- **Ender Dragon rework M4**: new optional `boss.heal_on_player_kill` (a share of max health when a player dies to the
  boss or its projectiles, clouds and bound adds; message and sound; not while invulnerable, dying or handed off).
  Dragon host option `hand_off` (tags and/or health at or below N): while a datapack's death sequence has the dragon
  (Stellarity's `stellarity.to_portal` / `stellarity.at_portal`, or 1 HP) the engine stands down completely, keeping
  only the chunk ticket and the End-fight tracking; the shipped file sets it. The live file
  `docs/examples/vanilla_host/ender_dragon_live.json` (everything on, 5 % heal on kill) and an inactive per-hit cap
  example `docs/examples/attack_profile/ender_dragon_cap.json`; the live damage table is in docs/behaviour.md.
- **Ender Dragon rework M3 (shield adds)**: new optional `boss.shield` (no damage while entities of a kind stand
  nearby, also ones it never summoned, e.g. pillar End Crystals with `with_base`; optional glow, bar look and hint
  line) and `boss.adds_bar` ("Crystals Left: N", en_us + uk_ua). Summons gain `placement.around: points` (fixed spots,
  distinct random picks), `show_bottom` for End Crystals and a per-add `spawn_fx` (burst, particle ring, sound); non-mob
  summons are tracked as adds. Dragon host option `crystal_heal` (default false: crystals no longer heal a hosted
  dragon); a shielded dragon never lands. The shipped dragon file keeps the shield and revive OFF;
  `docs/examples/vanilla_host/ender_dragon_shield_on.json` and `ender_dragon_all_on.json` switch them on.
- **Ender Dragon rework M2**: new `homing` event (any boss): vanilla projectile entities (dragon fireball, fireballs,
  wither skulls, any projectile; shulker bullets home by their own rules) or a server-drawn `orb`, steered every tick
  (speed ramp, turn rate, lifetime, count and interval, `hit_radius`, `hit` amount x R, impact cloud or burst), owned
  by the mob and removed with it; vanilla impacts never happen. The `cloud` event gains optional `grow`, `reapply`,
  `damage` (amount x R, credited to the mob), `damage_type` and `particle`; `effects` became optional (old files read
  the same). Dragon host options `fireball` (vanilla / off / ability / list with `every`), `breath` (vanilla / off /
  cloud / ability) and `flying_only`. New HostAdapter hooks `attackDamageFallback` (the dragon's R = 1) and `mayStart`,
  off for every other host. The dragon file ships the five Stellarity attacks OFF (vanilla fireball and breath, blight
  weight 0); `docs/examples/vanilla_host/ender_dragon_attacks_on.json` has them on.
- **Fix (dragon M1): a hosted dragon teleported (or flown) into an unloaded chunk vanished.** Vanilla moves a
  teleported mob there without loading the chunk; it is then neither ticked nor saved, and the adapter released its
  ticket when the level stopped tracking it. Now a ticket goes on that chunk at once, a dragon beyond its leash is
  teleported back above the arena centre, and tickets follow both its chunk and where it is heading.
- **Ender Dragon host (rework M1)**: the vanilla Ender Dragon can run a behaviour
  (`data/minecraft/mob_behaviour/ender_dragon.json`, `host.type: mobs_ld:ender_dragon`, only dragons tagged `fe.boss`;
  untagged dragons stay vanilla). The engine ticks from the dragon's own AI step; strafe, roar and charge targets come
  from threat; a leash (150) and a strafe watchdog (20 s) send it back to its holding pattern; a chunk ticket keeps it
  loaded in the End; it is adopted as the End fight's dragon when the fight tracks no live one (its bar becomes the
  boss bar; its death ends the fight without vanilla's exit portal unless `exit_portal`); its hands are emptied (no
  totem); resets keep its health. New `dragon_phase` event (`holding`, `strafe`, `charge`, `land`, `takeoff`,
  `breath`). `/mobs_ld brain` describes dragons. New optional HostAdapter hooks `drivesOwnTick`, `resetHeals`,
  `walksHome` (off for every other host, which reset and tick as before). Placeholder file: a harmless roar.
- **New custom boss: Krampus** (`mobs_ld:krampus`) and **4 themed destructible Present summons** (`krampus_present_red`, `krampus_present_green`, `krampus_present_blue`, `krampus_present_cursed`):
  - Extended `EffectEvent` (`"type": "effect"`) with optional `"on": "summoner"`, `"heal"`, `"heal_percent"`, `"stack_amplifier"`, and `"max_amplifier"` (all off/unchanged by default) so bound timed adds can heal and empower their summoner with visual tether particles when left unbroken.
  - Extended `SummonEvent` (`"type": "summon"`) with optional `"launch"` (`height`, `duration`, `from_up`, `from_forward`, `from_right`, off by default) so thrown `LdMob` summons visibly arc through the air from the boss onto their validated landing blocks.
  - Added optional top-level `"hits_to_break"` (`1..1000`, off by default) on `MobBehaviour` so destructible adds break in an exact number of hits regardless of weapon damage, armour, or mob HP scaling (`krampus_present_blue` & `krampus_present_green` = 1 hit, `krampus_present_red` = 2 hits, rare `krampus_present_cursed` = 3 hits max).
  - Data-driven `LdMob` Alpine winter boss (`mobs_ld/entities/krampus.json`: `540 HP`, `15.0` attack, `0.33` speed, `14` armor, `4` toughness) with GeckoLib 4 model, 19 grounded animations, glowing eyes/chains/bells glowmask, frost-ember Phase 2/3 variant, pre-baked hit tracks (`data/mobs_ld/hit_tracks/krampus.json`), custom `mobs_ld:krampus_frost` damage type (no player status-effect debuff), and 9 exclusive vanilla-Minecraft textured-block 3D VFX (`krampus_birch_snap`, `krampus_bell_drop`, `krampus_hoof_kick`, `krampus_snowplow`, `krampus_coal_toss`, `krampus_chain_lash`, `krampus_ice_wall`, `krampus_ice_drop`, `krampus_gift_pop`) rendered with real world-lit Minecraft blocks and 0.25-block voxel ground grids.
  - Three-phase boss encounter (`100%` / `65%` / `30%` HP, fast aggressive pacing with `boss.recovery: 0.15`, `global_cooldown: 0.3`, `attack_speed` `1.20 → 1.30 → 1.62`, Phase 3 overdrive movement `1.72x` and rapid cooldowns, layered alpine bell/chain/goat/ice boss audio) featuring Krampus's signature **Present Scatter** mechanic: Krampus hurls escalating waves of **6 → 8 → 10** flying timed presents along parabolic arcs (`launch`) breaking in 1 / 2 / rare 3 hits; any unbroken present pops open with blocky wool/ribbon/snow cubes to heal Krampus for **30% of his max HP** and grant a **stacking Strength buff** (up to Strength IV). Paired with a non-overlapping, 100% dodgeable Krampus-only kit: narrow `birch_switch`, center-safe twin-flank `bell_toll_slam`, diagonal `sleigh_bell_zig_zag`, T-cross `frost_stomp_cross`, rear `hoof_back_kick`, snow-heaving `snowplow_trench`, parabolic `coal_barrage`, 3-beat hanging `icicle_anvil_drop`, Phase 2 checkerboard `naughty_coal_wall`, linear iron `chain_snare_yank`, and `glacier_pincer` / `glacier_pincer_p3` packed-ice walls.
- Fixes from review: the Dungeon Creeper's blast applies to every Dungeon Creeper (not only arena-tagged ones, which
  left others inert); Dungeon Zombie and Husk spawn as adults without jockeys, random weapons or pumpkins; Dungeon
  Skeleton and Bogged never drop their bow; Dungeon Spider keeps Mob-level spawn hooks (no effects, no jockey); a plain
  `knock_up` keeps its old knockback-resistance rule (only pull/slam hits use the softened one); `minion_link` backlash
  still counts vulnerable windows, exposure and wards; the "destroy the pillars" hint only shows for add shields.
- Dungeon Bogged and arena-tagged Bogged draw and release three poison arrows along a narrow, telegraphed fan.
- Added combat-only Dungeon Zombie, Husk, Creeper and Spider with a claw sweep, a hunger strike, a repeatable
  arena-tagged blast that leaves terrain intact, and a venomous pounce.
- Idle loops keep their playback time across repeats. Amber Brute's forearms sway smoothly while idle.
- Scripted skeleton shots now draw and release the bow. The Dungeon Skeleton uses the same aimed shot with
  combat-only movement, daylight immunity and its original form in powder snow.
- All eight bosses hold position briefly after attack sequences. Wither stays closer to sword height, and
  hazards at bosses' feet clear sooner.
- With Paladins installed, its Barrier stops Emberroot and Cinder Runt rolls and clips each furnace beam at impact.
- Amethyst Splinters credits the mob that applied it, respects armour, and ticks every 1.5 seconds through refreshes.
- Gorefist gains an amethyst cleaver trail, fissure warnings for overhead chops, and Amethyst Splinters on its
  horizontal sweep. The enrage shell sheds crystals as it retracts.
- The Sand Golem Colossus uses stair-following fissures and a sand crescent. Ground slams briefly apply Sandbound,
  and loose sand falls from the joints during recovery.
- **New custom boss: Nameless King** (`mobs_ld:nameless_king`):
  - Data-driven `LdMob` storm-and-lightning demigod (`mobs_ld/entities/nameless_king.json`: fixed `580 HP`, `14` attack,
    `12` armor, `4` toughness) with GeckoLib 4 model (117 cubes, 9 marker bones), all 16 smoothed `catmullrom`/hit-stop
    animations, emissive golden-rune glowmask, overcharged Phase 2 variant, and pre-baked hit tracks
    (`data/mobs_ld/hit_tracks/nameless_king.json`).
  - Three-phase fight (`data/mobs_ld/mob_behaviour/nameless_king.json`) with `target_slots` (`storm_prey`,
    `thunder_mark`), deceptive delayed Dragonslayer Swordspear combos, orbiting cyclone vortex (`cyclone_spear`),
    sustained howling gale push (`storm_wave`), aerial storm-cloud dive (`sky_dive`), vertical lightning stake,
    updraft-into-sky-bolt `falling_bolt` / 3+ player raid `tempest_judgment`, custom `mobs_ld:storm_lightning` damage
    type, custom `mobs_ld:storm_static` debuff with handcrafted 18×18 HUD icon, and 6 exclusive 3D VFX
    (`spear_arc`, `lightning_bolt`, `storm_gale`, `tempest_cyclone`, `thunder_spear_dive`, `storm_nova`).
- **Interactive player-boss combat engine & custom boss spell upgrades:**
  - Added optional additive `"grab"` (`GrabEvent`, collision-safe lift/hold, periodic ticks, directional throw, and
    teamplay `rescue_damage` break) and `"pull"` (`PullEvent`, `inward`/`outward`/`updraft`/`orbit` spatial force
    fields) ability events, plus optional `pull` and `slam_down` physics on `HitSpec` (existing base-mod bosses
    untouched).
  - Upgraded **Midra** (`madness_grab` now genuinely grabs, lifts, sears, and throws a player with `madness_grasp` 3D
    VFX and teammate `28` damage rescue break; `uppercut_slash` launches into a mid-air `flame_pillar`; `frenzy_burst`
    draws players inward before detonating), **Amber Brute** (`double_rake` hook-in -> air-pop -> ground-spike combo,
    pop-up `crystal_fissure`, clamping `amber_snare`, high-launch `crystal_resonance`), and **Emberroot** (`root_snare` /
    `root_cascade` anti-air root undertow `slam_down`, bouncy `cataclysm_drum`, catapulting burrow eruptions), keeping
    all 4 custom bosses strictly disjoint visually, thematically, and mechanically.
- Emberroot summons Kiln Sprouts that ward him from a distance and Cinder Runts that slash, pounce, and roll.
  Runt rolls recover when they reach the end of the marked lane or hit a wall.
- Summons with `per_type: true` count every type in their pool (`entity` and `alternatives`) against `max_alive`.
- **New custom raid boss: Emberroot** (`mobs_ld:emberroot`):
  - Data-driven `LdMob` charred-wood furnace raid boss built for 3–6 player encounters (`mobs_ld/entities/emberroot.json`:
    `640 HP`, `10` armor, `4` toughness) with GeckoLib 4 model (8 marker bones including live `fx_core`), all 14 original
    animations (`damdge` mapped to `hurt`, arm bracing added to `lazer_attack` and `attack_shoulder`), emissive molten
    glowmask, and overheated Phase 2/3 variant.
  - Three-phase raid fight (`data/mobs_ld/mob_behaviour/emberroot.json`) with secondary `target_slots` (`cinder_prey`
    spread & `ember_mark` lowest-threat), 5 dedicated `min_players: 3` raid-wide mechanics (`root_cascade` 3-wave
    `each_fighter` creeping roots, `cataclysm_drum` 3-ring arena seismic dance + personal eruptions, `subterranean_hunt`
    marking `top_damage` amid `each_fighter` decoy mounds, `furnace_crossfire` 6-ray volcanic cinder star + `30°`
    rotation, and chained `roll_crush_p2 -> roll_crush_follow` with `taunt_wins`), reworked frontline/flank/in-out core
    abilities, solo/duo fallbacks (`max_players: 2`), custom `mobs_ld:ember_blight` damage type, and `cinder_mark` stacks.
  - 6 exclusive vanilla-RPG 3D VFX archetypes (`root_tendrils`, `cinder_eruption` supporting both single chest blasts
    and 6-ray raid stars, `roll_trail`, `burrow_mound`, `drum_tremor`, `rib_furnace`) with zero overlap with Midra or
    Amber Brute, pre-baked hit tracks (`data/mobs_ld/hit_tracks/emberroot.json`), English design doc
    (`docs/design/emberroot.md`), and `en_us` / `uk_ua` localization.
- **Custom boss status effects & pixel-art HUD icons:**
  - Added `BossStatusEffect` (`mobs_ld:frenzied_burn`, `mobs_ld:amber_mire`, `mobs_ld:charred_roots`) with handcrafted
    18×18 Minecraft pixel-art HUD icons (`assets/mobs_ld/textures/mob_effect/*.png`), custom afflicted-entity particles
    (`small_flame`, `falling_honey`, `smoke`), and matching ground `cloud` particles (`CloudEvent`).
- **Smoother Minecraft-style boss animations:**
  - Refined all 45 animation clips across Midra (20), Amber Brute (11), and Emberroot (14) to use hybrid GeckoLib 4
    `catmullrom` splines on flowing motion with crisp `linear` impact hit-stops, eliminated all 205 action-layer
    boundary snaps, and re-baked `hit_tracks/{midra,amber_brute,emberroot}.json`.
- **New custom boss: Amber Brute** (`mobs_ld:amber_brute`):
  - Data-driven `LdMob` woodland/amber colossus (`mobs_ld/entities/amber_brute.json`) with GeckoLib 4 model (`head`
    look-at, 8 marker bones), all 7 original animations plus 4 physics-matched combat clips (`knuckle_sweep`,
    `double_rake`, `tremor_stomp`, `crystal_roar`), warm crystal glowmask, and Phase 2 illuminated-visor variant.
  - Distinct vanilla-RPG two-phase fight (`data/mobs_ld/mob_behaviour/amber_brute.json`): animation-driven left-claw
    and right-knuckle `trace` attacks, heavy fist slams with `vulnerable` fist-pullout openings, cascading 4-spire
    tectonic crystal fault lines (`crystal_fissure`), `each_fighter` amber geode snare traps (`amber_snare`), low
    tumbling amber shard fans (`knuckle_sweep`), boot-stomp + crystal resonance rings, sticky resin puddles, Phase 2
    hardened projectile resistance (`0.75x`), `mobs_ld:amber_shatter` damage type, and `amber_resin` stacks.
  - 6 new restrained vanilla-RPG 3D VFX archetypes (`amber_spire`, `amber_geode_trap`, `ground_fracture`, `shard_spray`,
    `resonance_ring`, `claw_rake`) with zero overlap with Midra's VFX, pre-baked hit tracks
    (`data/mobs_ld/hit_tracks/amber_brute.json`), English design doc (`docs/design/amber_brute.md`), and `en_us` /
    `uk_ua` localization.
- **Custom client-side 3D spell VFX (`"type": "vfx"` ability event & silent telegraph locking):**
  - Optional data-driven `"vfx"` event backed by compact one-shot S2C networking (`mobs_ld:spell_vfx` /
    `mobs_ld:spell_vfx_cancel`) and a shader-safe client-side 3D renderer with 17 procedural spell archetypes
    (`slash_arc`, `lance_lunge`, `sweeping_beam`, `eye_charge`, `meteor_strike`, `magma_fissures`, `nova_dome`,
    `shockwave_ring`, `flame_wave`, `flame_pillar`, `vortex_slash`, `amber_spire`, `amber_geode_trap`,
    `ground_fracture`, `shard_spray`, `resonance_ring`, `claw_rake`) and local client particles — zero server visual
    entities and zero server tick overhead.
  - Hidden telegraphs (`"show": false`) with an explicit `"from"` on `hit` and `dash` now lock their hitboxes / dash
    corridors silently at `from`, allowing `"vfx"` events with `"origin": "locked"` to align pixel-for-pixel with the
    server hitbox (including `each_fighter` + `lead` and dynamic dash length) without drawing flat ground boxes or
    arrows. Off by default; existing shipped mobs are untouched.
- **New custom boss: Midra, Lord of Frenzied Flame** (`mobs_ld:midra`):
  - Data-driven `LdMob` entity (`mobs_ld/entities/midra.json`) with GeckoLib 4 model, 20 animations with client-side
    ember/flame/camera-shake keyframes, emissive glowmask, and Phase 2 incandescent texture + glowmask variant.
  - Three-phase fight (`data/mobs_ld/mob_behaviour/midra.json`) covering all 20 animations with full custom 3D Frenzied
    Flame spell visuals across every attack (no flat ground boxes or arrows): tilted fiery greatsword crescent slashes,
    3D helical lance-lunge dash, Madness Grab, twin-ring 360° whirlwind + rear backlash, Damnation Plunge with 6
    erupting magma fissure curtains, continuous sweeping volumetric Frenzy Beam, plummeting Frenzied Flame meteors
    (`each_fighter`), levitating Frenzied Sun dome detonation, and Meteoric Crater Slam with explicit `vulnerable`
    punish windows.
  - Custom damage type `mobs_ld:frenzied_flame` (`#minecraft:bypasses_shield`, `#spell_engine:evadable`, burning
    feedback) and `frenzy` hit stacks (`+10%` per stack, max 5, 18 s).
  - Pre-baked hit tracks (`data/mobs_ld/hit_tracks/midra.json`), English design doc (`docs/design/midra.md`), and
    `en_us` / `uk_ua` localization.

## 1.7.11
- A creeper running a behaviour never fuses or explodes (nor can it be lit); its attacks are its abilities.
- The Sand Golem Colossus holds its ground-slam pose during recovery and lights its chest ankh. It completes a
  slam or sweep before its first husk call, and calls three husks solo plus one per additional fighter, up to ten.
- Summoned husks take 10% of the Colossus's max health and inherit its attack scaling, bonus armor, and
  DD Loot Stage damage multiplier when available.
- `after_abilities` gates an ability until any named prerequisite finishes in the current fight.
- `/mobs_ld debug preview` outlines locked area-hit zones and shows the impact tick and hit targets for operators.
- The build checks shipped mob clips, ability timing, marker bones, and baked hit-track freshness.

## 1.7.10
- `shoot`: the drawn line stops where the shot would first hit a block (a low wall under the shot's path does not
  cut it).

## 1.7.9
- `telegraph.repeat` and `projectile.directions.step`: lines drawn and fired one after another, clockwise.
- Skull spec `hit_radius`: skulls that hit anything passing within that many blocks of their path.

## 1.7.8
- Telegraphs follow the terrain: each part is laid on the floor under it (stairs, slabs, steps), joined by walls at
  height changes, and left out where the floor is outside the hit's height band (the band is now sent to clients).
- `shoot` event: fires any projectile (arrow, small fireball, ...) down a line drawn on the ground first.
- `telegraph` event: draws a shape that deals nothing (e.g. the paths of a volley).
- `projectile.directions`: skulls fired along fixed directions around the mob (matching a `rays` shape).
- `hover.home`: fly back to the mob's home (an Arenas_LD arena's spawn point).
- Ability `only_tagged`: an ability only mobs with one of these tags may use.

## 1.7.7
- `hit.ignite`: seconds the victim burns once a hit lands (ability hits and skulls).
- `config/mobs_ld_damage.json` is written at startup.

## 1.7.6
- **Attack profiles** (`data/<ns>/mobs_ld/attack_profiles/*.json`): resize any mob's hits on players before
  `loot_stage:damage_dealt` and the Arenas tier scale them.
  - Actions: `hits` × a reference hit, `multiply`, `set`, `ignore`.
  - Matches: damage type or tag, direct entity, ability, or a hit with no attacker near a mob of the type.
- **Hit caps** (`config/mobs_ld_damage.json`, off by default; a profile can set its own): one mob hit takes at most a
  share of the player's max health. The cap applies after damage scaling and before armour.
- `/mobs_ld damage config` reloads the caps.
- Shipped with no profiles and caps off, so nothing changes until a server adds a profile table.

## 1.7.5
- `/mobs_ld damage audit start|stop|dump|status|attributes`: records every hit on a player, grouped by dealer, damage
  type, projectile and ability. It writes the raw amount, the share of max health, the health taken and the dealer's
  stats to `mobs_ld/damage_audit/*.json`, and lists the mob types without `loot_stage:damage_dealt`.
- `/mobs_ld debug` also writes its trace to the server log.

## 1.7.1 - 1.7.4
- `summon.minion_link`:
  - a killed add hurts its summoner, credited to the add's killer;
  - once all linked adds are dead, the summoner takes extra damage until its next summon.
- `chain.if_ready`: hand over to the next ability only if it could start on its own.
- `stagger.recover`: a no-ability window after a stagger.
- Wither: Grave Call comes only after a full Soul Rush sequence; a wall stagger cancels it.
- Threat:
  - summon damage shares threat with the summon's owner;
  - mrpg_lib stealth (Infiltrator's Vanish) drops threat;
  - Alter Ego decoys hold aggro as provokes and copy the caster's health.

## 1.7 - Warden rework (M1 - M3)
- The engine can host Brain-driven mobs through a host adapter. The Warden is hosted only in Arenas_LD runs
  (`host.only_tagged`); world Wardens stay vanilla.
- New: the `clip`, `vulnerable` and `listen` events, `rays` and `ring` shapes, widening lanes, `each_fighter` hits with
  lead, `hit.stacks`, `when.behind`, `top_damage` targeting, player-count limits, cooldown groups, and the
  `mobs_ld:warden_sonic` damage type.
- The Warden's P1-P3 kit with the Sonic Boom Circle.

## 1.6 - Wither rework (R1)
- Ability engine runs on any vanilla mob (vanilla hosts, host adapters, `base_attributes`, `movement.style: vanilla`).
- Wither: three-head targeting with target slots, skull volleys, Soul Rush dashes, Grave Call summons. Its spawn blast
  has its own unscaled damage type.
- Summon extensions: runes, placement, scaling from the summoner, bound adds, no-loot adds.

## 1.5 and earlier
- Threat system (MMO-style aggro, taunts and provokes, Spell Engine AGGRO compat).
- Data-driven mob foundation on GeckoLib 4: entity declarations, the behaviour JSON format, phases and boss rules,
  `trace` hit tracks, chase and chain. Gorefist and Rot Wart.
