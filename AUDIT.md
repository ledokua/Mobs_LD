# Mobs_LD audit: stability round 2 (2026-12-19)

**Audited code:** what the live server runs, Mobs_LD **1.8.1**. Git has no commit for it. It is commit `4692169` (1.8.0)
plus the "Crystals Left" bar fix in `MobCombat.updateBar` / `removeEngineBar`. That tree was rebuilt read-only in a
scratch worktree; line numbers below refer to it.
- **Since then:** `master` (`5903545`) also has the Molten World-Breaker work, which was **not audited** here.

**Scope:** Fabric 1.21.1, Mojang mappings, Java 21, Mixin + MixinExtras, GeckoLib 4. 208 source files, about 33.5k
lines: a data-driven boss engine (JSON abilities) that also hosts the vanilla Wither, Warden and Ender Dragon.
Integrations (DD Loot Stage, Arenas_LD, Spell Engine, Unique Mobs, Stellarity) are optional.

**Method:** five read-only reviews, one per area (combat runtime, behaviour format and reload, host adapters,
mixins/damage/config/commands, client/network). The worst findings were re-checked against the code and the vanilla
1.21.1 sources. Nothing was changed. **Confirmed** = traced in code; **Potential** = plausible, not fully proven.

**Result:** Critical 0, High 0, Medium 7, Low 24.

---

## Critical
None found.

## High
None found.

## Medium

### M1. A dragon death that skips the hand-off leaves the End without an exit portal
- **Status:** fixed in 1.8.2 (see CHANGELOG).
- **Where:** `mob/host/dragon/DragonAdapter.java:406-413` (`endFightOnDeath`), `mixin/dragon/EnderDragonHostMixin.java:75`.
  The documentation claim is in `docs/behaviour.md:1240`.
- **Evidence (Confirmed in vanilla 1.21.1):** two vanilla paths kill the dragon outright instead of holding it at 1 HP:
  - in `EnderDragon.hurt`, the 1 HP hold only applies when it is **not sitting**, so a lethal hit while it sits goes to 0;
  - `DragonDeathPhase.doServerTick` sets health to 0 when the dragon is more than 150 blocks from the portal, within 10
    blocks of it, or colliding.

  Either way it dies without `stellarity.to_portal` / `at_portal`. With `exit_portal: false` (live file),
  `endFightOnDeath` still suppresses vanilla's exit portal, gateway and egg.
- **Impact (Potential):** if Stellarity only builds its exit after its own death sequence, players get no exit portal
  and no dragon loot after that kill. The live leash of 150 makes the 150-block case reachable. The docs say "vanilla's
  hold at 1 HP always applies", which is wrong.
- **Fix:**
  - Suppress vanilla's end only when the dragon was handed off (`combat.handedOff()`, still set at death) or carries a
    hand-off tag. Otherwise let vanilla build the portal and log a warning.
  - Correct the docs.
  - Ask MCP eden whether the 2026-12-08 live kill produced the portal and loot.

### M2. Plain-number summon and homing counts have no upper limit
- **Status:** fixed in 1.8.2 (see CHANGELOG).
- **Where:** `mob/behaviour/event/SummonEvent.java:640-641` (`Count.CODEC`), `:684-685` (`MaxAlive.CODEC`);
  `HomingEvent.java:52` reuses `Count`.
- **Evidence (Confirmed):** `Codec.either(Codec.INT, RANGE)`. The object form is range-checked (0..256, cap ≤1024);
  the plain integer goes straight to `Count.of(n)`.
- **Impact:** a datapack typo such as `"count": 5000` spawns 5000 entities in one tick. A homing `count` of 100000
  queues 100k shots in the static `PENDING` list. Either can freeze or crash the server, and nothing is reported at
  `/reload`.
- **Fix:** use `Codec.intRange(0, 256)` / `intRange(0, 1024)` for the plain forms.

### M3. A broken config file is silently replaced with defaults
- **Status:** fixed in 1.8.2 (see CHANGELOG).
- **Where:** `config/DamageConfig.java:47-61` (`load`), `config/ThreatConfig.java` (`load`, same pattern).
- **Evidence (Confirmed):**
  - `catch (Exception ignored)` falls through to `new DamageConfig()` and `save()`, which overwrites the file with
    defaults and logs nothing.
  - `/mobs_ld damage config` reloads the same way.
  - Values are not range-checked either. A negative cap passes a negative amount into `Player.actuallyHurt`, which
    raises absorption instead of dealing damage. A cap of 0 makes players immune to mobs. `maxThreat ≤ 0` breaks the
    threat clamp.
- **Impact:** one typo while tuning on live wipes every tuned value (caps off, default threat numbers) without a trace.
- **Fix:**
  - Log the parse error and keep the bad file as `.bak` without overwriting it.
  - On reload, keep the previous instance.
  - Clamp caps to (0, 1] and threat values to > 0.

### M4. A hosted dragon's background cost: End chunks ticking 24/7 and a 512-block entity scan
- **Status:** fixed in 1.8.3 (see CHANGELOG).
- **Where:** `DragonAdapter.java:741-748` (`keepLoaded`); `mob/combat/MobCombat.java:2011-2016` (`countShield`, live
  `within: 256`).
- **Evidence (Confirmed):**
  - While the dragon lives in the End, two region tickets keep up to about 2×121 chunks loaded (49 of each
    entity-ticking), even with no player in the End. Vanilla drops its own DRAGON ticket when the End is empty.
  - Every 0.5 s, `level.getEntities(null, box, Entity::isAlive)` builds a list of every loaded entity in a
    512×512×512 box (items, endermen, projectiles) and only then filters for End Crystals.
- **Impact:** a constant tick and memory cost around the clock. It grows with the item and entity clutter left in the
  End after fights. Not a spike, but a permanent background load.
- **Fix:**
  - With no player in the End, keep one non-ticking (level-33) ticket on the dragon's chunk: it stays loaded and saved,
    but stops ticking.
  - Query `getEntities(EntityTypeTest.forClass(EndCrystal.class), box, …)` and centre the box on the fight origin.

### M5. `hits` / `set` attack profiles ignore difficulty scaling
- **Status:** fixed in 1.8.3 (see CHANGELOG).
- **Where:** `mixin/LivingEntityHitMixin.java` (wrap of `LivingEntity.hurt`), `mob/damage/AttackShaping.java`.
- **Evidence (Confirmed):**
  - `Player.hurt` applies difficulty first (Easy `min(f/2+1, f)`, Hard ×1.5), then calls `super.hurt`, where the
    profile replaces the number outright.
  - The docs define `reference_hit` "on Normal".
  - `multiply` is unaffected.
- **Impact:** on Hard every `hits`/`set` profile deals Normal damage (−33%); on Easy it skips the reduction. Not active
  on live today: profiles are a no-op until Eden Loot's table ships.
- **Fix:** scale by the difficulty factor when `source.scalesWithDifficulty()`, or document that `reference_hit` is
  measured at the server's difficulty.

### M6. Telegraph ground rendering has no cell cap and samples terrain heavily (client)
- **Status:** fixed in 1.8.3 (see CHANGELOG).
- **Where:** `client/renderer/AttackZoneVisualRenderer.java:261`, `:334-335`, `:364-365`; `TerrainDrape.java:45-78`.
- **Evidence (Potential; cost estimated, not measured):**
  - Cells per axis are `ceil(2·size/0.25)` with no cap, so a 22-block ring is about 31k cells per frame per entity.
  - Each zone has two entities (preview and fill), each with its own drape.
  - The first frame samples about 24k terrain points (5-8 block-state or shape lookups each).
  - Points beyond 64 blocks are resampled every frame.
- **Impact:** frame hitches when a big AoE appears, and steady CPU load with multi-zone telegraphs (up to 64 per dash
  strip) or several bosses.
- **Fix:** one shared drape per zone, a cell cap (or a bigger pixel for big zones), sampling spread over frames, and
  reused arrays.

### M7. Screen shake ignores accessibility settings and strobes at high frame rates (client)
- **Status:** fixed in 1.8.3 (see CHANGELOG).
- **Where:** `client/ScreenShake.java:36`, `mixin/client/CameraMixin.java:31-34`.
- **Evidence (Confirmed):**
  - Up to 0.32 blocks for 12 ticks.
  - A fresh `Math.random()` every rendered frame, so it gets faster with higher FPS.
  - Not scaled by `screenEffectScale` (Distortion Effects) and no client option.
- **Impact:** motion-sensitive players can't reduce it. It is strobe-like at 144+ FPS. In first person, the camera can
  clip into a wall the player is hugging.
- **Fix:** multiply by `screenEffectScale`, make the noise per tick and interpolate it, and clamp lateral movement in
  first person.

## Low

**Dragon and hosts**
- **L1. [fixed in 1.8.4] Heal on kill can fire on a dragon that was just dealt its lethal hit.** `MobCombat.java:1889`,
  `DragonAdapter.java:204`. The hand-off is only checked at the next `aiStep`, so a same-tick player death heals 5%
  (50,000 HP) and broadcasts "healed". Vanilla resets health to 1 or 0 next tick; the harm is a misleading message.
  **Fix:** an adapter hook that blocks heals in the DYING phase or when the hand-off predicate passes now. *Confirmed.*
- **L2. [fixed in 1.8.4] Phase `damage_taken` ×0, `shieldedByAdds` and summon wards still apply after the hand-off.**
  `MobCombat.java:1201-1266`. Not used by the live file, but a future file could refuse Stellarity's final hit,
  contradicting the docs. **Fix:** return early when `handedOff`. *Potential (latent).*
- **L3. [fixed in 1.8.4] False "strayed" WARN and pin ticket at every server stop.** `DragonAdapter.java:119-124`. During
  `removeTicketsOnClosing` the unload looks like a stray. Harmless but misleading in logs. **Fix:** skip while the
  server is stopping. *Confirmed.*
- **L4. [fixed in 1.8.4] Telegraphs fading at the hand-off stay on the ground during the dragon's death sequence.**
  `MobCombat.java:309-312`: `tick()` returns before `tickFading`. **Fix:** flush `fading` in `setHandedOff(true)`.
  *Confirmed.*
- **L5. [fixed in 1.8.4] Warden chase fallback can run three failed path searches every 5 ticks against an unreachable target.**
  `mob/host/warden/WardenAdapter.java:279-299`. **Fix:** back off after a failure. *Potential (performance).*

**Combat runtime**
- **L6. [fixed in 1.8.4] Homing shots outlive their fight.**
  - Queued shots (`HomingShots.java:105-110`) keep firing after a stagger, phase change or reset.
  - `intercept` (`:265-283`) can still land a hit or cloud on the tick the owner dies.
  - **Fix:** drop the owner's pending shots on cancel or reset, and end the shot when the owner is dead. *Confirmed.*
- **L7. [fixed in 1.8.4] Removing a boss doesn't discard its summons.** `MobCombat.java:1467-1470`: `onRemoved` doesn't call
  `discardSummons()`. Bound adds wait up to 100 ticks for `SummonBond`; unbound adds stay. **Fix:** defer
  `discardSummons()` from `onRemoved`. *Confirmed.*
- **L8. [fixed in 1.8.4] Gorefist's Rot Warts can be farmed for XP and loot, and outlive him.**
  - `data/mobs_ld/mob_behaviour/gorefist.json:223-254`: the summons leave `loot`/`xp`/`bound` at their defaults
    (true/true/false). Every other boss sets `false/false/true`.
  - Combined with L7 and `aliveSummons()` dropping unloaded UUIDs (`MobCombat.java:1641-1649`), warts can escape and
    stall farms.
  - **Fix:** data change only, but Gorefist is frozen, so it needs LeDok's OK. Consider defaulting `bound`/`loot`/`xp`
    to the safe values. *Confirmed.*
- **L9. [fixed in 1.8.4] A summon saved during its launch arc floats forever.** `mob/LdMob.java:180-187`, `:228`. `NoGravity` is saved
  but the arc isn't, so `finishLaunchArc` never runs. **Fix:** restore gravity on load. *Confirmed.*
- **L10. [fixed in 1.8.4] A boss destroyed mid-grab drops held players without fall protection.** `AbilityRun.java:215-223`
  (`abandon` skips `instance.cancel()`), `GrabEvent.java:245-257`. **Fix:** release victims on the destroy path.
  *Confirmed.*
- **L11. [fixed in 1.8.4] `hits_to_break` counts any positive damage as one full hit.** `MobCombat.java:1263-1283`: fire, poison,
  thorns and sweep each break one "hit" (the Krampus presents). **Fix:** count only direct player or projectile hits,
  if that is the intent. *Confirmed in code; intent unknown.*
- **L12. [fixed in 1.8.4] Aggro-range checks scan the whole damage ledger even when unnecessary.** `MobCombat.java:773-781`. With the
  1M-HP dragon and dozens of players the ledger reaches about 1-2k entries, scanned from candidate selection, threat
  goals and homing re-targets: about 10^5 comparisons per tick. **Fix:** evaluate `damagedBy` only when the arena or
  engaged rule doesn't already decide. *Confirmed; cost estimated.*
- **L13. [fixed in 1.8.4] A boss reloaded mid-fight inside an Arenas run is reset.** `MobCombat.java:583-589` (`settleLoadedFight`
  ignores `inArenasRun`): full heal, adds discarded. **Fix:** skip in runs, or confirm Arenas aborts runs on restart.
  *Potential (design).*

**Format and data**
- **L14. [fixed in 1.8.4] Many numeric fields have no range.**
  - Where: `duration`, `weight`, `global_cooldown`, stagger, `leash`, `reset_after`, enrage, movement and chase speeds,
    shape sizes, `Rays.count`, effect `duration`/`amplifier`, effect `radius` (`MobBehaviour.java`, `ChaseEvent.java`,
    `Shape.java`, `HitSpec.java:281-282`, `EffectEvent.java:42`).
  - Impact: weights near `Integer.MAX_VALUE` overflow `totalWeight`, so `nextInt(negative)` crashes the tick
    (`MobCombat.java:851-853`). A huge radius builds millions of points. An effect duration rounding to -1 tick becomes
    infinite.
  - **Fix:** `doubleRange` / `intRange` like the newer fields. *Confirmed in codecs.*
- **L15. [fixed in 1.8.4] An empty bone track in a hit-tracks file crashes the entity tick** (`HitTracks.java:41-47`,
  `track[0]` with 0 samples). Needs a malformed baked file. **Fix:** skip empty tracks at load. *Confirmed.*
- **L16. [fixed in 1.8.4] A homing `orb` without `trail` is invisible damage** (`HomingEvent.java:62`). **Fix:** require `trail` for
  orbs. *Confirmed.*
- **L17. [fixed in 1.8.4] An unknown summon id logs a warning on every cast** (`SummonEvent.java:620-626`). **Fix:** warn once per id.
  *Confirmed.*
- **L18. [checked 2026-12-20: AttributeFix 21.1.3 is loaded] The Wither file declares 1711 max HP, above vanilla's 1024 cap** (`wither.json`; the code already warns at
  `MobBehaviours.java:316`). It needs AttributeFix on the server. **Check:** confirm AttributeFix on live and TEST.
  *Potential.*

**Damage, config, effects**
- **L19. [open: waiting for LeDok] "Never lethal" Amethyst Splinters can kill.** `effect/AmethystSplintersEffect.java`: clamped to
  `min(1, health-1)` before `hurt`, then multiplied by damage_dealt and the Arenas tier, because the type isn't in
  `loot_stage:unscaled`. Gorefist only. **Fix:** add the type to `loot_stage:unscaled`. *Potential.*
- **L20. [fixed in 1.8.4] `ThreatConfig` loads lazily on first use, possibly on a worldgen thread** (`MobThreatMixin` `<init>`), and can
  race two loads. **Fix:** call `ThreatConfig.get()` in `onInitialize` like `DamageConfig`. *Potential.*
- **L21. [fixed in 1.8.4] A `no_attacker` profile rule without `damage_type` resizes all environmental damage near that mob type**
  (fall, lava, drowning), with a scan up to 128 blocks per hit (`AttackShaping.shape`). **Fix:** require
  `damage_type` with `no_attacker`. *Confirmed (authoring risk).*
- **L22. [fixed in 1.8.4] Small server costs.**
  - Each new beneficial effect scans a 64³ box for threat mobs (`ThreatEvents.creditFightingMobs`); group buffs
    multiply it.
  - `Shape.Rays.contains` allocates per call (`Shape.java:224-247`).
  - Audit files are named to the second, so a `dump` and `stop` in the same second overwrite each other.
  - `AttackZoneVisualEntity` has no maximum age (it relies on `remove()`).
  - *Confirmed.*

**Client and network**
- **L23. [fixed in 1.8.4] A NaN or Infinity in an animation `shake` instruction breaks the camera or shakes the whole level.**
  `client/mob/LdMobClientHooks.java:142` passes values unchecked to `ScreenShake`. Needs a bad asset, not a packet.
  **Fix:** `isFinite` guards and a radius clamp. *Confirmed.*
- **L24. [fixed in 1.8.4] Smaller client and network issues.**
  - **Per-tick sync to distant players:** each telegraph fill entity re-syncs entity data every tick
    (`AttackZoneDisplay.java:49-50`) to players within a 64-chunk tracking range (`ModEntities.java:28`). Clients only
    render within about 32 blocks. Fix: sync the start tick once and use a range of about 8 chunks.
  - **Spell VFX across dimensions:** they survive a dimension change and draw at old coordinates
    (`SpellVfxManager.java:42-45`). Fix: clear on a level switch like the other renderers.
  - **VFX broadcast radius:** 80 blocks (`ModNetworking.java:14`). Where entity tracking is shorter, windups cancel
    themselves.
  - **Voxel telegraph caps:** Snowman and Krampus telegraphs are capped at about 6-7 blocks
    (`VanillaBlockAccentsRenderer.java:954`, `:985`; `KrampusBlockVfxRenderer.java:691`). Current data is smaller.
  - **Per-frame terrain probes and raycasts:** recomputed for static effects, and no frustum culling in
    `KrampusBlockVfxRenderer.renderAllBlocks`.
  - *Confirmed / potential as noted in each review.*

---

## Checked and clean
- **Security:** there are no client-to-server packets. All commands need op level 2. AttackPreview needs op plus
  opt-in. Payload lists are bounded (64), and enum ordinals are clamped.
- **Client/server split:** no common or server class references `net.minecraft.client.*`. `CameraMixin` is
  client-only, and the entrypoints are split.
- **Reload safety:** parsing runs on the server thread and one bad file is skipped. Mobs look up their behaviour every
  tick. Phase indices are clamped. A removed behaviour makes the mob inert. Every shipped behaviour key is read by a
  codec, and every id resolves.
- **Static state:** HomingShots, Clouds and ListenWindows are cleared on server stop. The `SourcedEffect` WeakHashMap
  is server-only. The damage audit is bounded and written on stop.
- **Dragon:**
  - ticket set and release on every removal reason and on dimension change;
  - no path duplicates or discards the dragon;
  - EndDragonFight UUID handling;
  - the recall pins the target chunk before teleporting.
- **Wither and Warden:** head and skull logic, mixin ordinals, Brain hold, dig lock, and creative/spectator players
  excluded from targeting.
- **Duplication and inventory:** no item or inventory code. Loot-less summons can't pick up items, so player drops
  aren't eaten.
- **Compat mixins** checked against the live jars (Spell Engine 1.10.9, Archers Expansion, Unique Mobs `ShootGoal`):
  targets and `require` counts hold.

## Coverage and limits
- **Read in full:**
  - `mob/combat`, `mob/behaviour` (plus every shipped data file, key by key);
  - `mob/host` with the dragon, warden and wither mixins;
  - all top-level and compat mixins, `mob/damage`, `config`, `effect`, `command`, `entity`, `registry`;
  - `client`, `network`.
- **Skimmed only:** the pure-math helpers (`SlotPicker`, `AbilityChoice`, `DashLane`, `BeamLane`, `RuneSpots`,
  `HeadCadence`, …), the geometry of individual VFX renderers, `HitTrackBaker` and `LdMobModel` internals, and the
  runtime logic of a few events (`VfxEvent`, `FxEvent`, `GrabEvent`, `PullEvent`, `ListenEvent`, `TraceEvent`,
  `LeapEvent`, `HoverEvent`; their codecs were checked).
- **Not covered:**
  - Stellarity's datapack logic (M1's consequence depends on it);
  - the Molten World-Breaker code on `master`;
  - other mods' jars beyond the compat targets.
- **No runtime testing:** performance figures are estimates from code, not profiles. A spark profile during a live
  dragon fight would size M4, M6 and L12.
