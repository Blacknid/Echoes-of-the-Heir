# Modding Echoes of the Heir

Echoes of the Heir supports **Lua mods** via [LuaJ](https://github.com/luaj/luaj). Drop a mod folder
into `/mods` next to the game and it loads automatically at startup. With no `/mods` folder (or an
empty one) the game runs exactly as shipped — modding never changes vanilla behaviour.

Mods can add content and hook the game with **full reflection** over the gameplay classes (entities,
the game panel, AI, tiles, objects). What they **cannot** touch is the account/login system, the
multiplayer and save servers, the encrypted saves, and the cryptographic keys. Those are sealed.

---

## Quick start

```
mods/
  mymod/
    mod.json      <- manifest (id, name, version, entry)
    main.lua      <- your script (the "entry")
    sprites/      <- optional: your own art, referenced by path
    data/         <- created automatically for ModStorage saves (local only)
```

`mod.json`:
```json
{ "id": "mymod", "name": "My Mod", "version": "1.0", "entry": "main.lua" }
```

`main.lua`:
```lua
local Mod = import("ModApi")
Mod.registerMonster{ id = "frost_wisp", name = "Frost Wisp", maxLife = 12, aiBehavior = "ranged_archer" }
Mod.on("update", function(gp) --[[ runs every tick ]] end)
```

A complete, runnable reference mod ships in [`mods/example/`](mods/example/). Start there.

---

## The API

Everything is reached through `import(name)`.

### `import("ModApi")` — the curated high-level API

| Call | What it does |
|---|---|
| `Mod.registerMonster{ ... }` | Add/override a monster. Same fields as `res/data/monsters.json`. Needs an `id`. |
| `Mod.registerItem{ ... }` | Add/override an item (fields as `res/data/items.json`). |
| `Mod.registerNpc{ ... }` | Add/override an NPC (fields as `res/data/npcs.json`). |
| `Mod.registerAI(name, fn)` | Register a named custom AI behaviour (referenced by a monster's `aiBehavior`). |
| `Mod.on(event, fn)` | Register an event callback (see events below). |
| `Mod.setTileDimensions(px)` | Set the world tile size (8–256). Only effective if called at load time, before the world is built. |
| `Mod.modDir()` | Your mod's folder path, for building sprite paths. |
| `Mod.log(msg)` | Print an attributable line to the game log. |

#### Monster attacks

Without an `attackStyle` a monster hurts whoever touches it. With one it is only dangerous while it strikes,
and it can be dodged. Monsters with `aiBehavior` `melee_chase` or `pack_hunter` use it. Times are in ticks
(60 = 1 second), distances in pixels for 64 px tiles; everything but `attackStyle` has a default.

| Field | Meaning |
|---|---|
| `attackStyle` | `burst` (all around it), `breath` (straight ahead) or `lunge` (a leap) |
| `attackWindup`, `attackActive`, `attackRest`, `attackPause` | how long it winds up, hurts, recovers, and waits before the next one |
| `attackRange`, `attackReach`, `attackSpeed` | how near it starts, how far it hits (burst, breath), how fast it leaps |
| `attackSteady` | `true`: only a heavy blow interrupts it |
| `attackSlows` | ticks that a hit slows the player down |
| `attackSheet`, `attackFrames`, `attackStrikeFrame`, `attackRestFrame`, `attackScale`, `attackOffsetY` | its pictures, and the frames (from 0) where the strike and the recovery begin |
| `hurtSheet` + `hurtFrames`, `deathSheet` + `deathFrames` | pictures for being hit and dying |
| `poseRows` | order of the rows in those sheets, e.g. `"down,up,left,right"` |

Any monster can have a `hitSound`, what a blow on it sounds like: `splat`, `metal`, `wood`, `ice` or `ghost`. The sounds
are the files in `res/sound/combat`, replace them with your own `.wav` under the same name.

#### Weapon traits

For items of type `sword`, all optional: `swingSpeed`, `swingReach` and `swingWalk` (walking speed while
swinging) in percent; `piercing` (heavy hits ignore armour), `staggers` (every hit stops an attack),
`burning` (sets monsters on fire) and `shadowStrike` (a shadow repeats the third hit, the dash attack and the spin),
each `true` or left out. The weapon's picture is 32x32 and points to the upper right.

#### People

Optional fields of an NPC: `greetings` (a list of short lines, said when the player walks past), `reactions`, `lightRadius`
in tiles (2 if left out, 0 for no light) and `lightColor` such as `"#FFC878"`. Without a `portrait` the
dialogue shows the NPC's own picture. The marks over their heads follow from the quests.

`reactions` are lines for special moments, for example `"reactions": { "night": ["Good night!"], "hurt": ["You need rest."] }`:
`hurt` (the player has 40% life or less), `withered_tree` and `phantom` (that boss is beaten, said once), `night` and
`rain` (outdoors), and `swing` (the player swings a weapon next to them and there is no monster around).

#### Bosses

In `monsters.json`, `withered_tree` and `phantom` read `maxLife`, `attack`, `defense`, `exp`, `lightRadius` and `lightColor`.

**Balance.** A hit of the player is `strength + attackValue` of the sword (a new game has strength 2), times 1 / 1.15 / 1.6 for
the three swings, minus the monster's `defense`. A hit of a monster is `attack * 12 / (12 + armour)`, where armour is the shield's
`defenseValue` plus dexterity - 1; so armour 6 takes a third off and 12 half, but never all. The player starts with 10 life.
Use these as a guide: small monsters live for 2-3 hits, strong ones for 6-8, and 4-6 hits should kill a player with the gear of that stage.
`attack` is the damage in the first phase; the tree gains 1 with every phase.

### `import("ModStorage")` — local-only saves

```lua
local Store = import("ModStorage")
Store.save("progress", { level = 3, unlocked = {"a","b"} })  -- → mods/<id>/data/progress.json
local p = Store.load("progress")                              -- table, or nil if absent
Store.delete("progress")
```

Saved to **your machine only**, under your mod's own `data/` folder. **Never** uploaded to the save
server — it is a separate path with no connection to the cloud save system. This is the *only*
sanctioned way for a mod to persist data; raw file access is blocked.

### `import("Entities")` and friends — full reflection

`import` also gives you a reflective proxy over gameplay classes. On the proxy you can read/write any
permitted public field and call any permitted public method:

```lua
local Entity = import("Entities")     -- entity.Entity
print(Entity.DIR_UP)                  -- read a static field
local e = Entity.new(gp)              -- reflective constructor
e.maxLife = 50                        -- write a public field
e.speed = 3
```

Built-in aliases: `Entities`/`Entity`, `Player`, `Projectile`, `Particle`, `GamePanel`, `Config`,
`Color`, `InteractiveTile`. Any other class can be imported by its full name
(e.g. `import("object.OBJ_Chest")`) as long as it is not sealed.

### Events

| Event | Fired | Args |
|---|---|---|
| `ready` | Once, after the world is set up | `gp` (GamePanel) |
| `update` | Every fixed simulation tick (60/s) during play | `gp` |
| `break` | When a breakable (crate/vase/…) is destroyed | the tile |
| `mapLoad` | When a map finishes loading | *(reserved)* |

A callback that errors is logged and, after repeated failures, disabled — a broken mod can never
crash or stall the game loop.

---

## Security model — what is sealed, and why

Mods get full reflection over gameplay, but the following are **hard-sealed** and cannot be imported,
invoked, or received from any call. Trying returns an error (for `import`) or `nil` (for a sealed
field/return value):

- **Save server & encrypted saves** — `data.CloudSaveService`, `data.SaveLoad`
- **Multiplayer / networking** — `main.MultiplayerClient`, `main.BleMultiplayerSession`,
  `main.MpMapStreamer`, `main.ServerListManager`, `main.FriendsListManager`
- **Authoritative server** — the whole `server.*` package
- **Authentication / license / transport** — the whole `platform.*` package (License, itch auth,
  BLE, NFC), and `main.Main` (which holds the license key)
- **Crypto & dangerous JDK** — `javax.crypto.*`, `java.security.*`, `java.net.*`,
  `java.lang.reflect.*`, plus `Runtime`, `ProcessBuilder`, `System`, `ClassLoader`, raw `java.io.File`
- **Reachability seal** — even on the (allowed) `GamePanel`, the fields `saveLoad`, `mpClient`,
  `serverList`, `friendsListManager`, `bleSession` read as `nil`, so you cannot hop from a permitted
  object into a sealed one.

The seal is enforced at every reflective touch (import, field get/set, method invoke) **and on every
value returned to Lua**, so a permitted call that hands back a sealed object is neutralized to `nil`.

The sandbox also removes the Lua `io`, `os`, `luajava`, `loadfile`/`dofile`/`load` libraries, so there
is no file, process, or Java-interop escape route outside this API.

### Honest limits

This is **soft** isolation, appropriate for a modding API: it reliably keeps well-behaved and casual
mods away from auth/save/server/crypto internals, and guarantees nothing a mod does can flow into the
save-server upload path or the authoritative simulation (**the server never loads mods at all**). It
is *not* a defence against a determined attacker who already controls the machine and JVM — true hard
isolation would require running mods in a separate process, which is a possible future step.

---

## For maintainers: extending the bridge to more subsystems

This first pass wires the loader end-to-end for a representative slice: **mod monsters**
(`MonsterFactory`), the **per-tick update hook** (`GamePanel.update`), the **break hook**
(`Breakable.spawnDestroyBurst`), and **tile dimensions** (`Config` via `ModLoader.preInit`). Every
other content type and hook extends the same three seams:

1. **New declarative content type** (items, NPCs already have registry methods; add a factory hook):
   in the factory's `create(...)` add, before the vanilla lookup:
   ```java
   if (mod.ModContentRegistry.hasItem(id)) return buildItem(gp, mod.ModContentRegistry.item(id));
   ```
   and expose a `Mod.registerX{...}` in `mod.ModApi` (the shared `register(...)` helper already
   flattens a Lua def table into the `Map<String,String>` shape the factories parse JSON into).

2. **New event hook**: pick the exact engine moment, then fire it guarded:
   ```java
   if (!Headless.isEnabled() && mod.ModEventBus.has("myEvent")) {
       mod.ModEventBus.fire("myEvent", mod.LuaConv.toLua(thing));
   }
   ```
   Add the event name as a constant on `mod.ModEventBus`. `LuaConv.toLua` turns any Java object into a
   reflectable proxy (sealed objects become `nil` automatically).

3. **New safe global knob**: add a setter on `mod.ModApi` that validates its input and stores a pending
   value; apply it from `ModLoader` at the right lifecycle point (config-phase knobs, like tile size,
   must be applied in `preInit()` before the world is sized).

**Never** add an alias in `mod.JavaBridge` or a registry hook for a sealed subsystem, and when adding
a new gameplay field that must not be reachable, add it to `SEALED_FIELDS` in `mod.SecurityGate`.
`SecurityGate` is the single source of truth for the seal — all four enforcement points live there.

## Weather

The map property `weather` in Tiled says what falls on a map:

| Value | Meaning |
|---|---|
| `CLEAR` | always dry (also without the property) |
| `SHOWERS` | dry for 4 to 7 minutes, then 1.5 to 2.5 minutes of rain or sometimes a storm |
| `INDOORS` | dry, but you hear those showers dully from outside |
| `RAIN`, `STORM`, `SNOW` | always that |

Puddles appear by themselves on tile layers whose name starts with `Ground` or `Mud` or contains `Dirt`,
and drops make rings on layers whose name starts with `Water`. The sounds are in `core/assets/res/sound/weather`;
the two rain sounds go round and round, so their end must fit their beginning.
