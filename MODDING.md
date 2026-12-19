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
`dashAttack` is what an attack out of a dash does: `cut` (through everybody, the usual one), `stab` (two quick stabs),
`slam` (a jump that hits all around), `fire` (leaves burning ground) or `shadowStep` (appears behind the nearest monster).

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

Drops splash on the ground, and make rings on layers whose name starts with `Water`. The sounds are in `core/assets/res/sound/weather`;
the two rain sounds go round and round, so their end must fit their beginning.

## Sounds of a place

The map property `ambience` in Tiled says what a map sounds like. Several are allowed, with commas between them.

| Value | Always there | Now and then |
|---|---|---|
| `village` | a breeze, crickets at night | birds by day, an owl at night |
| `cave` | a deep hum | drops of water |
| `woods` | cold wind | an owl, cracking branches |
| `lake` | waves | a loon, creaking wood |
| `dungeon` | a rumble | chains, a far thud |

Without the property a map is silent. How often and how loud is listed in `environment/Ambience.java`, the files are in
`core/assets/res/sound/ambience`.

The sound of a step goes by the name of the layer under the feet: `...Dirt...` and `Mud...` are dirt, `Path Grass` and
`Ground_grass` are grass, `Ground_Square` is stone, `Boats...` and `Ground_Fishing` are wood, `Water` is water. What a plain
`Ground`, `Path` or `Floors` layer is made of says the map property `footsteps`: `grass` (also without it), `dirt`, `stone`,
`wood` or `water`.

The lines at the bottom of the loading screen are in `core/assets/res/data/tips.json`.

## A map with rooms, puzzles and a story

The pieces below are objects in Tiled. The Awakening Cave uses some of them; all of them are at work in the bigger version of it,
`docs/maps_old/Awakening_Cave_big.tmx`. To play or open that one, copy it to `core/assets/res/maps`.

### Marks

A mark is a word that the game remembers for good, for example `camp` or `gallery`. One thing raises it, others wait for it.
Marks belong to their map; write `awakening_cave#gallery` to ask about another one. Two more can be asked for:
`fragments:3` (the player has that many memories) and `quest:an_id` (the player has taken that quest).

Marks are raised by:

| Object | Property | When |
|---|---|---|
| `Mark` | `mark` | the player steps into it. With `retry` = true one also begins again here after dying |
| `SpawnZone` | `raises` | all its monsters are dead; the zone is then over for good (give it a `totalLimit`) |
| `ThoughtTrigger` | `mark` | the thought was shown |
| `IT_Lever` | `puzzle`, `order` | all levers with the same `puzzle` were pulled in the right `order` (1, 2, 3...). The mark is the name of the puzzle |

These wait for a mark in their property `after` (without it they are there from the beginning):

| Object | What happens |
|---|---|
| `SpawnZone` | its monsters come. `ink` = true lets them crawl out of puddles. A zone with `after` = `gallery_wrong` sends one monster for every mistake in the puzzle `gallery` |
| `IT_Gate` | it opens |
| `IT_InkWall` | one tile of living ink in the way; it melts |
| `Lighting` | it begins to shine. With `near` = 5 only while the player is within 5 tiles |
| `ThoughtTrigger` | it can be heard. `voice` = true makes it the voice of somebody else |
| `KeyHint` | it can be seen |

`GreyZone` takes the colour out of a place `until` its mark is raised (not with graphics on Low).

### Teaching a key

A `KeyHint` shows the player's own key for an `action`: `move`, `attack`, `dash`, `charge`, `cut` (attack during a dash), `lever` or `journal`.
It goes away when the player has *done* it, and does not come back. `text` is the word next to the key, `range` from how many tiles it can
be seen (4), `over` = true lets it float above the player. `after` and `until` are marks.

### Smaller things

- A `Breakable` with `needs` = `charge` breaks only under a charged hit.
- `Breakable` kinds: `small_` or `big_` with `crate_dark`, `crate_light`, `barrel_dark`, `barrel_light`, `blue_vase` or `brown_vase`. The player pushes them by walking (not with `needs`, and not in multiplayer). They stand in their old place when the map is entered again.
- The map property `drips` = true lets drops fall on the `WaterZone`s.
- A `MemoryGate` with `requiredFragment` opens with that one memory. Who has been behind it before may always pass.
- An NPC on a map can have `afterQuest` and `untilQuest`: the person is only there after the first quest and until the second is done.
- `solidArea` and `hurtArea` (`x`, `y`, `width`, `height`, for tiles of 64) for monsters and NPCs: where they stand, which nobody can walk into, and where they can be hit. Without `hurtArea` a box around the middle of `solidArea` is used. Press H in the game to see both (pink line and filled).
- `nuggetChance` (0 to 1) for monsters: how often one leaves a gold nugget, worth 100 coins, besides its coins. Bosses always leave one.
- `standsOnProp: true` for an NPC who stands on a table or a carpet: the shadow is drawn on that, not hidden below it.
- A state of an NPC in `npcs.json` can have `requiredFragmentId` (needs that memory) and `once` (a mark; the state is over when it was heard).
- A quest step can have smaller goals in `before`: `"map#mark=Text|fragments:3=Text"`. The first one that is not reached yet is shown.

**Light.** Put a `Lighting` object just below the foot of what glows, not inside it, or the foot throws a hard shadow.

### Pictures you can draw yourself

The game makes these itself, and uses your file as soon as it exists.

- `res/memories/<fragment id>.png`, 96x56: the painting of a memory. Without one, `unfinished.png` is shown.
- `<picture>_pieces.png` next to the picture of a crate, barrel or vase: what it breaks into. Square cells in a row, up to 16x16 each, without a shadow.
- `res/Interactive/gold_nugget.png`: gold on the ground.

Do not paint a shadow under people, monsters, crates or vases: the game draws it.

### Building the big cave again

`python tools/cave/cave.py install` (needs Python with Pillow) draws `docs/maps_old/Awakening_Cave_big.tmx` again from
`docs/maps_old/Awakening_Cave_rework_source.tmx`. The cave of the game is not touched.

### A new storyline

A person wants something, something is in the way, the player finds a piece of their past, and the person changes in a way one can see.
One quest, one memory and one NPC state with that memory are enough to begin.
